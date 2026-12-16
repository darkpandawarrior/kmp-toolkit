package dev.storeops.desk

import dev.storeops.core.sync.StockOp
import dev.storeops.core.sync.StockOpResult
import dev.storeops.remote.Json
import dev.storeops.remote.WireCodec
import java.io.File

/** One thing Ravi did, kept so `status` can say what became of it. */
data class RaviLine(
    val opId: String,
    val text: String,
    val doneAt: Long,
)

/**
 * What the laptop remembers between commands, in one JSON file (`.ravi/state.json`). A real phone would keep this
 * in its database. The file is plain text on purpose, so you can open it and see the queue.
 */
data class RaviState(
    val offline: Boolean = false,
    /** How far Ravi's clock is ahead of the real one. Set with `clock +3h` to show a wrong phone clock. */
    val skewMillis: Long = 0,
    val pending: List<StockOp> = emptyList(),
    val answers: Map<String, StockOpResult> = emptyMap(),
    val lines: List<RaviLine> = emptyList(),
) {
    fun toJson(): String =
        Json.write(
            mapOf(
                "offline" to offline,
                "skewMillis" to skewMillis,
                "pending" to pending.map { WireCodec.stockOp(it) },
                "answers" to answers.mapValues { WireCodec.stockResult(it.value) },
                "lines" to lines.map { mapOf("opId" to it.opId, "text" to it.text, "doneAt" to it.doneAt) },
            ),
        )

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromJson(text: String): RaviState {
            val m = Json.parse(text) as Map<String, Any?>
            return RaviState(
                offline = m["offline"] as Boolean,
                skewMillis = (m["skewMillis"] as Number).toLong(),
                pending = (m["pending"] as List<Map<String, Any?>>).map { WireCodec.stockOp(it) },
                answers = (m["answers"] as Map<String, Map<String, Any?>>).mapValues { WireCodec.stockResult(it.value) },
                lines = (m["lines"] as List<Map<String, Any?>>).map { RaviLine(it["opId"] as String, it["text"] as String, (it["doneAt"] as Number).toLong()) },
            )
        }

        fun load(file: File): RaviState = if (file.exists()) fromJson(file.readText()) else RaviState()
    }

    fun save(file: File) {
        file.parentFile?.mkdirs()
        // Write beside, then rename, so a crash never leaves half a file.
        val tmp = File(file.path + ".tmp")
        tmp.writeText(toJson())
        tmp.renameTo(file)
    }
}
