package com.siddharth.kmp.offlineoutbox

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Room-backed [OpOutbox]. The replay semantics (dead-letter on permanent/exhausted, stop-on-transient
 * to preserve order) live here; the DAO only moves rows. Payload is an opaque string — the caller
 * serializes before [enqueue] and deserializes inside its `send`, so this stays transport-agnostic.
 */
class RoomOpOutbox(
    private val dao: OpOutboxDao,
) : OpOutbox {
    override suspend fun enqueue(
        type: String,
        payload: String,
    ): String = enqueue(type, payload, entityId = "", baseVersion = 0)

    @OptIn(ExperimentalUuidApi::class)
    override suspend fun enqueue(
        type: String,
        payload: String,
        entityId: String,
        baseVersion: Long,
    ): String {
        val id = Uuid.random().toString()
        dao.insert(
            OpOutboxEntity(
                id = id,
                type = type,
                payload = payload,
                attempts = 0,
                status = OpStatus.PENDING.name,
                lastError = null,
                createdAtMs = epochMillis(),
                entityId = entityId,
                baseVersion = baseVersion,
            ),
        )
        RoomChangeBus.notify(TABLE)
        return id
    }

    override fun pending(): Flow<List<OpEntry>> = dao.observeLive().map { rows -> rows.map { it.toEntry() } }

    override suspend fun deadLetters(): List<OpEntry> = dao.dead().map { it.toEntry() }

    override suspend fun replay(
        maxAttempts: Int,
        isPermanent: (Throwable) -> Boolean,
        send: suspend (OpEntry) -> Unit,
    ) {
        for (row in dao.pending()) {
            // replay works from a snapshot, so a discard() or clear() that lands while an earlier op is in
            // flight must still stop this one; the snapshot alone would send it after the user gave up on it.
            if (dao.seqOf(row.id) != null && !deliver(row, maxAttempts, isPermanent, send)) return
        }
    }

    /** Send one op and record the outcome. Returns false when replay must stop to preserve FIFO order. */
    private suspend fun deliver(
        row: OpOutboxEntity,
        maxAttempts: Int,
        isPermanent: (Throwable) -> Boolean,
        send: suspend (OpEntry) -> Unit,
    ): Boolean {
        val result = runCatching { send(row.toEntry()) }
        val error = result.exceptionOrNull()
        // Server rejected it (retrying changes nothing) or it exhausted transient retries: dead-letter it
        // and keep draining the rest of the queue instead of stalling behind it.
        val dead = error != null && (isPermanent(error) || row.attempts + 1 >= maxAttempts)
        when {
            error == null -> dao.delete(row.id)
            dead -> dao.markDead(row.id, error.message)
            // Transient (offline / server down): record the attempt and stop to preserve FIFO order;
            // the next trigger resumes from this same op.
            else -> dao.recordFailure(row.id, error.message)
        }
        RoomChangeBus.notify(TABLE)
        return error == null || dead
    }

    override suspend fun requeue(id: String) {
        dao.requeue(id)
        RoomChangeBus.notify(TABLE)
    }

    override suspend fun discard(id: String) {
        dao.delete(id)
        RoomChangeBus.notify(TABLE)
    }

    override suspend fun clear() {
        dao.deleteAll()
        RoomChangeBus.notify(TABLE)
    }

    private fun OpOutboxEntity.toEntry(): OpEntry =
        OpEntry(
            id = id,
            type = type,
            payload = payload,
            attempts = attempts,
            status = OpStatus.valueOf(status),
            lastError = lastError,
            createdAtMs = createdAtMs,
            entityId = entityId,
            baseVersion = baseVersion,
        )

    private companion object {
        const val TABLE = "op_outbox"
    }
}
