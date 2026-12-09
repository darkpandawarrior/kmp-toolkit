package dev.storeops.remote

import dev.storeops.core.sync.ChangePage
import dev.storeops.core.sync.Op
import dev.storeops.core.sync.OpResult
import dev.storeops.core.sync.RemoteApi
import dev.storeops.core.sync.RemoteUnavailable
import dev.storeops.core.sync.StockApi
import dev.storeops.core.sync.StockSyncRequest
import dev.storeops.core.sync.StockSyncResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The sync contract over plain HTTP (see [WireCodec]). Any failure to reach the server, or a 4xx/5xx answer, is
 * a [RemoteUnavailable]: the engine keeps the work queued and tries again, the same as for the in-process fake.
 *
 * [baseUrl] is `http://10.0.2.2:8080` from an Android emulator (10.0.2.2 is the emulator's name for the laptop).
 */
class HttpRemoteApi(
    private val baseUrl: String,
    private val connectTimeoutMillis: Int = 3_000,
    private val readTimeoutMillis: Int = 10_000,
) : RemoteApi, StockApi {
    override suspend fun push(batch: List<Op>): List<OpResult> {
        val body = call("POST", "/v1/ops", mapOf("ops" to batch.map { WireCodec.op(it) }))
        return body.list("results").map { WireCodec.opResult(it.asObj()) }
    }

    override suspend fun pull(
        cursor: String?,
        limit: Int,
    ): ChangePage = WireCodec.changePage(call("GET", "/v1/changes?cursor=${URLEncoder.encode(cursor.orEmpty(), "UTF-8")}&limit=$limit", null))

    override suspend fun pushStock(request: StockSyncRequest): StockSyncResponse =
        WireCodec.stockResponse(call("POST", "/v1/stock/reserve", WireCodec.stockRequest(request)))

    /** The server's own view of one SKU, for a status line. Throws [RemoteUnavailable] when it cannot be reached. */
    suspend fun stockStatus(sku: String): Map<String, Any?> = call("GET", "/v1/stock/status?sku=${URLEncoder.encode(sku, "UTF-8")}", null)

    suspend fun health(): Map<String, Any?> = call("GET", "/health", null)

    suspend fun reset(): Map<String, Any?> = call("POST", "/v1/admin/reset", emptyMap<String, Any?>())

    private suspend fun call(
        method: String,
        path: String,
        body: Map<String, Any?>?,
    ): Map<String, Any?> =
        withContext(Dispatchers.IO) {
            val c = URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
            try {
                c.requestMethod = method
                c.connectTimeout = connectTimeoutMillis
                c.readTimeout = readTimeoutMillis
                c.setRequestProperty("Accept", "application/json")
                if (body != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(Json.write(body).toByteArray(Charsets.UTF_8)) }
                }
                val code = c.responseCode
                if (code !in 200..299) throw RemoteUnavailable("the server answered $code")
                Json.parse(c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }).asObj()
            } catch (e: IOException) {
                throw RemoteUnavailable("cannot reach the server at $baseUrl (${e.message})")
            } finally {
                c.disconnect()
            }
        }
}
