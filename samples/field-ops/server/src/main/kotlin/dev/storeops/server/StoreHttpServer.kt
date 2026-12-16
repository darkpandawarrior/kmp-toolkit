package dev.storeops.server

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.ReconciliationStatus
import dev.storeops.core.domain.ReconciliationTask
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.sync.RemoteUnavailable
import dev.storeops.remote.Json
import dev.storeops.remote.WireCodec
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.Executors

/** The SKU the demo is about. The server starts with [SHELF_AT_START] of it on the shelf. */
const val DEMO_SKU = "butter-500g"
const val SHELF_AT_START = 3

/**
 * The fake store server behind the sync contract, on plain HTTP (JDK only). It adds no rules of its own: every
 * decision is [FakeStoreServer]'s, the same code the phone demo and the tests use. One process, in memory, no
 * login. Pass port 0 to take any free port (tests do).
 */
class StoreHttpServer(
    private val store: FakeStoreServer,
    port: Int,
    private val log: (String) -> Unit = {},
) {
    private val http = HttpServer.create(InetSocketAddress(port), 0)
    val port: Int get() = http.address.port

    init {
        route("/health", "GET") { _ -> mapOf("ok" to true, "serverNow" to System.currentTimeMillis(), "cursor" to store.currentCursor()) }
        route("/v1/ops", "POST") { ex ->
            val ops = body(ex).let { m -> (m["ops"] as List<*>).map { WireCodec.op(it as Map<String, Any?>) } }
            mapOf("results" to store.push(ops).map { WireCodec.opResult(it) })
        }
        route("/v1/changes", "GET") { ex ->
            val q = query(ex)
            WireCodec.changePage(store.pull(q["cursor"]?.ifBlank { null }, q["limit"]?.toIntOrNull() ?: 50))
        }
        // Reservations are the headline, but the same endpoint takes every stock op (removals, counts, holds).
        for (path in listOf("/v1/stock/reserve", "/v1/stock/sync")) {
            route(path, "POST") { ex ->
                val answer = store.pushStock(WireCodec.stockRequest(body(ex)))
                raiseRecountTasks()
                WireCodec.stockResponse(answer)
            }
        }
        route("/v1/stock/status", "GET") { ex ->
            val sku = query(ex)["sku"] ?: DEMO_SKU
            val level = store.stockLevel(sku)
            mapOf(
                "sku" to sku,
                "onHand" to level.onHand,
                "reserved" to level.reserved,
                "available" to level.available,
                "recounts" to store.reconciliationTasks().filter { it.sku == sku && it.status == ReconciliationStatus.OPEN }.map { recountTitle(it) },
                "review" to store.stockReviewQueue().filter { it.sku == sku }.map { "${it.actor}: ${it.kind.name.lowercase()} ${it.value} - ${it.suspectReason}" },
                "history" to store.stockHistory(sku).map { "${it.actor.padEnd(5)} ${it.kind.name.lowercase()} ${it.value} (arrival ${it.arrival})${if (it.suspect) " NEEDS REVIEW" else ""}" },
            )
        }
        route("/v1/admin/reset", "POST") { _ ->
            store.reset()
            store.seedStock(DEMO_SKU, SHELF_AT_START)
            mapOf("ok" to true)
        }
    }

    /** A negative shelf asks for a recount. Put it on the task list so every phone gets it on its next pull. */
    private suspend fun raiseRecountTasks() {
        for (t in store.reconciliationTasks().filter { it.status == ReconciliationStatus.OPEN }) {
            store.addTask(
                StoreTask(
                    id = "task-recount-${t.sku}",
                    storeId = store.storeId,
                    kind = TaskKind.SHELF_COUNT,
                    title = recountTitle(t),
                    location = "Aisle 12, chilled wall",
                    priority = Priority.HIGH,
                    dueAt = System.currentTimeMillis() + 3_600_000L,
                    dueTimeZone = "Asia/Kolkata",
                    status = TaskStatus.ASSIGNED,
                    version = 1,
                    assignee = "Asha K.",
                    steps = listOf("Go to the chilled wall", "Count the butter 500 g", "Enter what you see"),
                ),
            )
        }
    }

    private fun recountTitle(t: ReconciliationTask): String = "Recount ${if (t.sku == DEMO_SKU) "butter 500 g" else t.sku}, system shows ${t.onHandWhenRaised}"

    fun start() {
        http.executor = Executors.newFixedThreadPool(4)
        http.start()
    }

    fun stop() {
        http.stop(0)
        (http.executor as? java.util.concurrent.ExecutorService)?.shutdownNow()
    }

    private fun route(
        path: String,
        method: String,
        handler: suspend (HttpExchange) -> Map<String, Any?>,
    ) {
        http.createContext(path) { ex ->
            var status = 200
            val out =
                try {
                    if (ex.requestMethod != method) {
                        status = 405
                        mapOf("error" to "use $method")
                    } else {
                        runBlocking { handler(ex) }
                    }
                } catch (e: RemoteUnavailable) {
                    status = 503
                    mapOf("error" to (e.message ?: "unavailable"))
                } catch (e: Exception) {
                    status = 400
                    mapOf("error" to (e.message ?: e::class.simpleName))
                }
            val bytes = Json.write(out).toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(status, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
            log("${ex.requestMethod} ${ex.requestURI.path} -> $status")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun body(ex: HttpExchange): Map<String, Any?> = Json.parse(ex.requestBody.readBytes().toString(Charsets.UTF_8)) as Map<String, Any?>

    private fun query(ex: HttpExchange): Map<String, String> =
        ex.requestURI.rawQuery.orEmpty().split("&").filter { it.contains('=') }.associate {
            val (k, v) = it.split("=", limit = 2)
            URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
        }
}
