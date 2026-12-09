package com.siddharth.kmp.offlinesync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * A [SyncStore] held in memory. It is the reference for what the contract means and the double to use in
 * tests and previews; a real app persists the same behaviour (see [OutboxLog] for the outbox half).
 *
 * Every method changes one immutable snapshot with a single atomic update, so the all-or-nothing rule of
 * the contract holds by construction.
 */
class InMemorySyncStore<E : Any, A : Any>(
    private val policy: ConflictPolicy,
    private val idOf: (E) -> String,
    private val versionOf: (E) -> Long,
    private val withVersion: (E, Long) -> E,
    private val attachmentIdOf: (A) -> String,
    /** The id of the entity an attachment belongs to. A tombstone removes its attachments too. */
    private val attachmentOwnerOf: (A) -> String,
) : SyncStore<E, A> {
    private data class Row(
        val seq: Long,
        val op: Op,
        val status: OutboxStatus,
        val lastError: String?,
    )

    private data class Snapshot<E, A>(
        val entities: Map<String, E> = emptyMap(),
        val attachments: Map<String, A> = emptyMap(),
        val rows: List<Row> = emptyList(),
        val cursor: String? = null,
        val nextSeq: Long = 1,
    )

    private val snapshot = MutableStateFlow(Snapshot<E, A>())

    fun observeEntities(): Flow<List<E>> = snapshot.map { it.entities.values.toList() }

    fun entity(id: String): E? = snapshot.value.entities[id]

    fun observeAttachments(ownerId: String): Flow<List<A>> =
        snapshot.map { s -> s.attachments.values.filter { attachmentOwnerOf(it) == ownerId } }

    /** The app's own write: the optimistic [entity], an optional [attachment], and the [op] that will carry it. One atomic step. */
    fun applyLocalChange(
        entity: E,
        op: Op,
        attachment: A? = null,
    ) {
        snapshot.update { s ->
            s.copy(
                entities = s.entities + (idOf(entity) to entity),
                attachments = if (attachment != null) s.attachments + (attachmentIdOf(attachment) to attachment) else s.attachments,
                rows = s.rows + Row(s.nextSeq, op, OutboxStatus.PENDING, null),
                nextSeq = s.nextSeq + 1,
            )
        }
    }

    override fun observeOutbox(): Flow<List<OutboxEntry>> = snapshot.map { s -> s.rows.map { OutboxEntry(it.op, it.status, it.lastError) } }

    override suspend fun pendingOps(limit: Int): List<Op> =
        snapshot.value.rows
            .filter { it.status == OutboxStatus.PENDING }
            .take(limit)
            .map { it.op }

    override suspend fun markApplied(
        op: Op,
        newVersion: Long,
    ) {
        snapshot.update { s ->
            val rows = s.rows.filterNot { it.op.opId == op.opId }
            if (!policy.needsVersionCheck(op.kind)) return@update s.copy(rows = rows)
            val local = s.entities[op.entityId]
            s.copy(
                rows = rebase(rows, op.entityId, newVersion) { it == op.baseVersion },
                entities =
                    if (local != null && versionOf(local) == op.baseVersion) {
                        s.entities + (op.entityId to withVersion(local, newVersion))
                    } else {
                        s.entities
                    },
            )
        }
    }

    override suspend fun resolveConflict(
        op: Op,
        serverEntity: E,
    ): Int {
        var dropped = 0
        snapshot.update { s ->
            val seq = s.rows.firstOrNull { it.op.opId == op.opId }?.seq
            val later =
                s.rows.filter {
                    seq != null &&
                        it.op.entityId == op.entityId &&
                        it.status == OutboxStatus.PENDING &&
                        policy.needsVersionCheck(it.op.kind) &&
                        it.seq > seq
                }
            dropped = later.size
            val kept = s.rows.filterNot { it.op.opId == op.opId || it in later }
            s.copy(
                rows = rebase(kept, op.entityId, versionOf(serverEntity)) { true },
                entities = s.entities + (idOf(serverEntity) to serverEntity),
            )
        }
        return dropped
    }

    override suspend fun recordTransientFailure(
        opId: String,
        error: String,
    ) = changeRow(opId) { it.copy(op = it.op.copy(attempts = it.op.attempts + 1), lastError = error) }

    override suspend fun deadLetter(
        opId: String,
        reason: String,
    ) = changeRow(opId) { it.copy(status = OutboxStatus.DEAD, lastError = reason) }

    override suspend fun requeueDeadLetter(opId: String) =
        changeRow(opId) { it.copy(status = OutboxStatus.PENDING, op = it.op.copy(attempts = 0), lastError = null) }

    override suspend fun cursor(): String? = snapshot.value.cursor

    override suspend fun resetCursor() = snapshot.update { it.copy(cursor = null) }

    override suspend fun applyServerChanges(
        upserts: List<E>,
        tombstones: List<String>,
        attachments: List<A>,
        nextCursor: String,
    ) {
        snapshot.update { s ->
            val guarded =
                s.rows
                    .filter { it.status == OutboxStatus.PENDING && policy.needsVersionCheck(it.op.kind) }
                    .map { it.op.entityId }
                    .toSet()
            var entities = s.entities
            for (e in upserts) if (idOf(e) !in guarded) entities = entities + (idOf(e) to e)
            val gone = tombstones.toSet()
            entities = entities - gone
            val kept = s.attachments.filterValues { attachmentOwnerOf(it) !in gone }
            val added = attachments.filter { attachmentIdOf(it) !in kept }.associateBy(attachmentIdOf)
            s.copy(entities = entities, attachments = kept + added, cursor = nextCursor)
        }
    }

    private fun changeRow(
        opId: String,
        change: (Row) -> Row,
    ) = snapshot.update { s -> s.copy(rows = s.rows.map { if (it.op.opId == opId) change(it) else it }) }

    private fun rebase(
        rows: List<Row>,
        entityId: String,
        to: Long,
        from: (Long) -> Boolean,
    ): List<Row> =
        rows.map {
            if (it.op.entityId == entityId && it.status == OutboxStatus.PENDING && from(it.op.baseVersion)) {
                it.copy(op = it.op.copy(baseVersion = to))
            } else {
                it
            }
        }
}
