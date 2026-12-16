package com.siddharth.kmp.offlinesync

import com.siddharth.kmp.offlineoutbox.OpOutboxDao
import com.siddharth.kmp.offlineoutbox.OpOutboxEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * The outbox half of a [SyncStore], on top of `:offline-outbox`'s [OpOutboxDao]. An app's own `SyncStore`
 * delegates to it for every outbox method and adds the entity-table writes beside each call, inside ONE
 * Room transaction of the app's database (list [OpOutboxEntity] and an app-owned `@Dao` subinterface of
 * [OpOutboxDao] in the app's `@Database`; [OpOutboxDao] says why not the interface itself). The log never
 * opens a transaction itself: it cannot know which other tables the caller's transaction must cover.
 */
class OutboxLog(
    private val dao: OpOutboxDao,
    private val policy: ConflictPolicy,
) {
    fun observe(): Flow<List<OutboxEntry>> = dao.observeAll().map { rows -> rows.map { it.toEntry() } }

    /** Append [op] as PENDING. Call it in the same transaction as the entity write it belongs to. */
    suspend fun append(op: Op) = dao.insert(op.toRow())

    suspend fun pending(limit: Int): List<Op> = dao.pendingLimit(limit).map { it.toEntry().op }

    /** The server applied [op]: remove it and, if it was version-checked, move its entity's later ops to [newVersion]. */
    suspend fun markApplied(
        op: Op,
        newVersion: Long,
    ) {
        dao.delete(op.opId)
        if (policy.needsVersionCheck(op.kind)) dao.rebase(op.entityId, op.baseVersion, newVersion)
    }

    /**
     * The server refused [op] as stale: drop it and the later version-checked ops of its entity, and move the
     * rest onto [serverVersion]. Returns how many OTHER ops were dropped.
     */
    suspend fun dropAfterConflict(
        op: Op,
        serverVersion: Long,
    ): Int {
        val seq = dao.seqOf(op.opId)
        dao.delete(op.opId)
        val kinds = policy.versionCheckedKinds
        val dropped = if (seq != null && kinds.isNotEmpty()) dao.deleteLaterOfTypes(op.entityId, seq, kinds) else 0
        dao.rebaseAll(op.entityId, serverVersion)
        return dropped
    }

    /** Entities with a version-checked op still waiting. A pull must not overwrite these. */
    suspend fun guardedEntities(): Set<String> {
        val kinds = policy.versionCheckedKinds
        return if (kinds.isEmpty()) emptySet() else dao.entitiesWithPending(kinds).toSet()
    }

    suspend fun recordTransientFailure(
        opId: String,
        error: String,
    ) = dao.recordFailure(opId, error)

    suspend fun deadLetter(
        opId: String,
        reason: String,
    ) = dao.deadLetter(opId, reason)

    suspend fun requeue(opId: String) = dao.requeue(opId)

    private fun Op.toRow() =
        OpOutboxEntity(
            id = opId,
            type = kind,
            payload = payload,
            attempts = attempts,
            status = OutboxStatus.PENDING.name,
            lastError = null,
            createdAtMs = createdAt,
            entityId = entityId,
            baseVersion = baseVersion,
        )

    private fun OpOutboxEntity.toEntry() =
        OutboxEntry(
            op = Op(id, entityId, type, baseVersion, payload, createdAtMs, attempts),
            status = OutboxStatus.valueOf(status),
            lastError = lastError,
        )
}
