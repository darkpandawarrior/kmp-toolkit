// The built-in fake server lives in memory, so a force-stop used to wipe it and the phone's database with it.
// To keep work across a process kill, the accepted ops are written to a small journal on the phone and replayed into
// the fresh fake server at launch, so the server and the phone's saved database agree again. The phone's own database
// (tasks, evidence, outbox) is kept as is. ponytail: a real app talks to a real server; this only makes the stand-in
// behave like one.
package dev.outboxdemo.dropins

import dev.storeops.core.sync.ChangePage
import dev.storeops.core.sync.Op
import dev.storeops.core.sync.OpKind
import dev.storeops.core.sync.OpResult
import dev.storeops.core.sync.RemoteApi
import java.io.File
import java.util.Base64

class ServerJournal(
    private val file: File,
) {
    fun append(ops: List<Op>) {
        if (ops.isEmpty()) return
        runCatching { file.appendText(ops.joinToString("") { encodeOp(it) + "\n" }) }
    }

    fun load(): List<Op> = runCatching { if (file.isFile) file.readLines().mapNotNull { decodeOp(it) } else emptyList() }.getOrDefault(emptyList())

    fun clear() {
        runCatching { file.delete() }
    }
}

private fun b64(s: String) = Base64.getEncoder().encodeToString(s.toByteArray())

private fun unb64(s: String) = String(Base64.getDecoder().decode(s))

fun encodeOp(op: Op): String = listOf(b64(op.opId), b64(op.entityId), op.kind.name, op.baseVersion.toString(), b64(op.payload), op.createdAt.toString()).joinToString(" ")

fun decodeOp(line: String): Op? =
    runCatching {
        val p = line.split(' ')
        Op(unb64(p[0]), unb64(p[1]), OpKind.valueOf(p[2]), p[3].toLong(), unb64(p[4]), p[5].toLong())
    }.getOrNull()

/** Passes everything through and journals the ops the server applied for the first time. */
class JournalingRemoteApi(
    private val inner: RemoteApi,
    private val journal: ServerJournal,
) : RemoteApi {
    override suspend fun push(batch: List<Op>): List<OpResult> {
        val results = inner.push(batch)
        journal.append(batch.filterIndexed { i, _ -> results.getOrNull(i) is OpResult.Applied })
        return results
    }

    override suspend fun pull(
        cursor: String?,
        limit: Int,
    ): ChangePage = inner.pull(cursor, limit)
}
