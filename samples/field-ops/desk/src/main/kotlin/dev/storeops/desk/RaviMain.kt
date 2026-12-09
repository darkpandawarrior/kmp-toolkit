package dev.storeops.desk

import dev.storeops.core.domain.AdjustmentReason
import dev.storeops.core.fake.InMemoryLocalStore
import dev.storeops.core.sync.Clock
import dev.storeops.core.sync.StockDesk
import dev.storeops.core.sync.StockOp
import dev.storeops.core.sync.StockOpResult
import dev.storeops.core.sync.SyncEngine
import dev.storeops.remote.HttpRemoteApi
import kotlinx.coroutines.runBlocking
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.system.exitProcess

private val HELP = """Ravi, the second device, on the laptop. Every command is one line:

  ravi offline              lose signal: changes are saved here and not sent
  ravi online               get signal back
  ravi remove butter 2      take 2 off the shelf (saved here first)
  ravi count butter 4       say what is on the shelf now
  ravi reserve butter 2     ask the server to hold 2 for a customer
  ravi clock +3h            make this device clock 3 h fast (also -30m, or 0 to fix it)
  ravi sync                 send what is waiting, if online
  ravi status               what is waiting here, and what the server says
  ravi forget               clear Ravi's saved state

Server: ${'$'}STORE_SERVER or http://localhost:8080. State: ${'$'}RAVI_STATE or .ravi/state.json."""

fun main(args: Array<String>) {
    if (args.isEmpty() || args[0] in setOf("help", "-h", "--help")) {
        println(HELP)
        return
    }
    val url = System.getenv("STORE_SERVER") ?: "http://localhost:8080"
    val file = File(System.getenv("RAVI_STATE") ?: ".ravi/state.json")
    val out = Ravi(url, file, System.currentTimeMillis()).run(args.toList())
    println(out)
    if (out.startsWith("Error")) exitProcess(1)
}

/** One command against the saved state. Returns what to print. Kept apart from [main] so a test can call it. */
class Ravi(
    private val serverUrl: String,
    private val file: File,
    private val nowMillis: Long,
    private val api: HttpRemoteApi = HttpRemoteApi(serverUrl, connectTimeoutMillis = 2_000),
) {
    private var state = RaviState.load(file)
    private val clock = Clock { nowMillis + state.skewMillis }
    private val desk = StockDesk("ravi-laptop", clock).also { it.restore(state.pending, state.answers) }
    private val fmt = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

    private fun time(millis: Long) = fmt.format(Instant.ofEpochMilli(millis))

    private fun sku(word: String) = if (word.equals("butter", ignoreCase = true)) "butter-500g" else word

    fun run(args: List<String>): String {
        val out =
            when (args[0]) {
                "offline" -> {
                    state = state.copy(offline = true)
                    "Ravi is offline. Changes are saved here and not sent."
                }
                "online" -> {
                    state = state.copy(offline = false)
                    "Ravi is online. Run: ravi sync"
                }
                "remove" -> record(args, "Removed") { s, q -> desk.removeStock(s, q, AdjustmentReason.REMOVED, "Ravi") }
                "count" -> record(args, "Counted") { s, q -> desk.count(s, q, "Ravi") }
                "reserve" -> record(args, "Hold") { s, q -> desk.reserve(s, q, "Ravi") }
                "clock" -> setClock(args.getOrNull(1))
                "sync" -> sync()
                "status" -> status()
                "forget" -> {
                    file.delete()
                    state = RaviState()
                    return "Ravi's saved state is cleared."
                }
                else -> return "Error: unknown command '${args[0]}'. Run: ravi help"
            }
        if (!out.startsWith("Error")) persist()
        return out
    }

    private fun persist() {
        state = state.copy(pending = desk.pendingOps(), answers = state.lines.mapNotNull { l -> desk.answer(l.opId)?.let { l.opId to it } }.toMap())
        state.save(file)
    }

    private fun record(
        args: List<String>,
        verb: String,
        act: (String, Int) -> String,
    ): String {
        val qty = args.getOrNull(2)?.toIntOrNull() ?: return "Error: usage: ravi ${args[0]} butter 2"
        val s = sku(args.getOrNull(1) ?: return "Error: usage: ravi ${args[0]} butter 2")
        val id = act(s, qty)
        val at = clock.nowMillis()
        state = state.copy(lines = state.lines + RaviLine(id, "$verb $qty $s", at))
        val where = if (state.offline) "offline" else "waiting to send"
        return "Saved on Ravi's laptop: $verb $qty $s at ${time(at)} ($where). Run: ravi sync"
    }

    private fun setClock(arg: String?): String {
        val m = Regex("([+-]?)(\\d+)([hm])").matchEntire(arg ?: "0")
        val millis =
            when {
                arg == "0" -> 0L
                m == null -> return "Error: usage: ravi clock +3h | -30m | 0"
                else -> (if (m.groupValues[1] == "-") -1 else 1) * m.groupValues[2].toLong() * (if (m.groupValues[3] == "h") 3_600_000L else 60_000L)
            }
        state = state.copy(skewMillis = millis)
        return if (millis == 0L) "Ravi's clock is right again." else "Ravi's clock now reads ${time(clock.nowMillis())} (${millis / 60_000} min off). New changes are stamped with it."
    }

    private fun sync(): String {
        if (state.offline) return "Ravi is offline. ${desk.pendingOps().size} change(s) are waiting here and nothing was sent. Run: ravi online"
        if (desk.pendingOps().isEmpty()) return "Nothing is waiting. Run: ravi status"
        val report = runBlocking { desk.sync(api) }
        if (report.error != null) return "Could not reach the server (${report.error}). The ${desk.pendingOps().size} change(s) are still saved here."
        // The task side of the same server, through the core SyncEngine, so the recount shows up here too.
        val tasks = runBlocking { SyncEngine(InMemoryLocalStore(), api, clock).also { it.syncNow(force = true) }.healthNow() }
        val bits = listOf("accepted" to report.accepted, "confirmed" to report.confirmed, "not confirmed" to report.rejected, "needs review" to report.suspect).filter { it.second > 0 }
        return "Sent ${report.sent}: " + bits.joinToString(", ") { "${it.second} ${it.first}" } + (if (tasks.lastError != null) "" else ".") + "\n" + describeAnswers()
    }

    private fun describeAnswers(): String =
        state.lines.takeLast(5).joinToString("\n") { "  ${it.text} at ${time(it.doneAt)}: ${describe(desk.answer(it.opId), it)}" }

    private fun describe(
        a: StockOpResult?,
        l: RaviLine,
    ): String =
        when (a) {
            null -> if (desk.pendingOps().any { it.opId == l.opId && it is StockOp.Reserve }) "not confirmed yet" else "waiting to send"
            is StockOpResult.Accepted -> if (a.suspect) "needs review (${a.suspectReason?.replace("device clock", "this clock")})" else "accepted"
            is StockOpResult.Confirmed -> "confirmed"
            is StockOpResult.Rejected -> "${a.reason}, not confirmed"
            is StockOpResult.Duplicate -> "accepted"
        }

    private fun status(): String {
        val mine = if (state.lines.isEmpty()) "  nothing yet" else describeAnswers()
        val server =
            try {
                val s = runBlocking { api.stockStatus("butter-500g") }
                "Server: butter 500 g has ${s["onHand"]} on the shelf, ${s["reserved"]} held.\n" +
                    (s["recounts"] as List<*>).joinToString("") { "  Task: $it\n" } +
                    (s["review"] as List<*>).joinToString("") { "  Needs review: $it\n" }
            } catch (e: Exception) {
                "Server: not reachable at $serverUrl.\n"
            }
        val link = if (state.offline) "offline" else "online"
        return "Ravi ($link, clock ${time(clock.nowMillis())}, ${desk.pendingOps().size} waiting):\n$mine\n$server".trimEnd()
    }
}
