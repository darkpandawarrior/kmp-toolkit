package dev.outboxdemo

import androidx.room.withTransaction
import dev.outboxdemo.outbox.OpOutboxEntity
import dev.storeops.core.domain.EvidenceItem
import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.domain.UploadState
import dev.storeops.core.sync.ConflictPolicy
import dev.storeops.core.sync.LocalStore
import dev.storeops.core.sync.Op
import dev.storeops.core.sync.OpKind
import dev.storeops.core.sync.OpPayloads
import dev.storeops.core.sync.OutboxEntry
import dev.storeops.core.sync.OutboxStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Room implementation of [LocalStore]. Every method that changes more than one table runs inside
 * db.withTransaction, so the task row, the evidence row, the outbox row and the cursor move together.
 */
class RoomLocalStore(
    private val db: StoreDatabase,
) : LocalStore {
    private val dao = db.storeDao()
    private val outbox = db.opOutboxDao()

    override fun observeTasks(): Flow<List<StoreTask>> =
        dao.observeTasks().map { rows -> rows.map { it.toTask() }.sortedWith(compareBy({ it.priority.rank }, { it.dueAt }, { it.id })) }

    override fun observeTask(id: String): Flow<StoreTask?> = dao.observeTask(id).map { it?.toTask() }

    override fun observeEvidence(taskId: String): Flow<List<EvidenceItem>> =
        dao.observeEvidence(taskId).map { rows -> rows.mapNotNull { it.toItem() } }

    override fun observeOutbox(): Flow<List<OutboxEntry>> = outbox.observeAll().map { rows -> rows.map { it.toEntry() } }

    override suspend fun getTask(id: String): StoreTask? = dao.getTask(id)?.toTask()

    override suspend fun applyLocalChange(
        task: StoreTask,
        op: Op,
        evidence: EvidenceItem?,
    ) = db.withTransaction {
        dao.upsertTask(task.toRow())
        if (evidence != null) dao.insertEvidence(evidence.toRow())
        outbox.insert(op.toRow())
    }

    override suspend fun pendingOps(limit: Int): List<Op> = outbox.pendingLimit(limit).map { it.toEntry().op }

    override suspend fun markApplied(
        op: Op,
        newVersion: Long,
    ) = db.withTransaction {
        outbox.delete(op.opId)
        if (ConflictPolicy.needsVersionCheck(op.kind)) {
            outbox.rebase(op.entityId, op.baseVersion, newVersion)
            val task = dao.getTask(op.entityId)
            if (task != null && task.version == op.baseVersion) dao.setVersion(task.id, newVersion)
        }
    }

    override suspend fun resolveConflict(
        op: Op,
        serverTask: StoreTask,
    ): Int =
        db.withTransaction {
            val seq = outbox.seqOf(op.opId)
            outbox.delete(op.opId)
            val dropped = if (seq != null) outbox.deleteLaterTransitions(op.entityId, seq) else 0
            outbox.rebaseAll(op.entityId, serverTask.version)
            dao.upsertTask(serverTask.toRow())
            dropped
        }

    override suspend fun recordTransientFailure(
        opId: String,
        error: String,
    ) = outbox.recordFailure(opId, error)

    override suspend fun deadLetter(
        opId: String,
        reason: String,
    ) = outbox.deadLetter(opId, reason)

    override suspend fun requeueDeadLetter(opId: String) = outbox.requeue(opId)

    override suspend fun cursor(): String? = dao.cursor()

    override suspend fun resetCursor() = dao.clearCursor()

    override suspend fun applyServerChanges(
        upserts: List<StoreTask>,
        tombstones: List<String>,
        evidence: List<EvidenceItem>,
        nextCursor: String,
    ) = db.withTransaction {
        val guarded = outbox.guardedEntities().toSet()
        for (t in upserts) if (t.id !in guarded) dao.upsertTask(t.toRow())
        if (tombstones.isNotEmpty()) {
            dao.deleteEvidenceFor(tombstones)
            dao.deleteTasks(tombstones)
        }
        for (e in evidence) dao.insertEvidence(e.toRow())
        dao.saveCursor(CursorRow(cursor = nextCursor))
    }

    override suspend fun evidenceWithUploadState(state: UploadState): List<EvidenceItem> =
        dao.photosWithState(state.name).mapNotNull { it.toItem() }

    override suspend fun updatePhotoUploadState(
        evidenceId: String,
        state: UploadState,
    ) = dao.setUploadState(evidenceId, state.name)

    // ---- mapping ----

    private fun TaskRow.toTask() =
        StoreTask(
            id = id,
            storeId = storeId,
            kind = TaskKind.valueOf(kind),
            title = title,
            location = location,
            priority = Priority.valueOf(priority),
            dueAt = dueAt,
            dueTimeZone = dueTimeZone,
            status = TaskStatus.valueOf(status),
            version = version,
            assignee = assignee,
            steps = if (steps.isEmpty()) emptyList() else steps.split("\n"),
        )

    private fun StoreTask.toRow() =
        TaskRow(id, storeId, kind.name, title, location, priority.name, dueAt, dueTimeZone, status.name, version, assignee, steps.joinToString("\n"))

    private fun EvidenceItem.toRow(): EvidenceRow {
        val photo = evidence as? dev.storeops.core.domain.Evidence.Photo
        return EvidenceRow(
            evidenceId = evidenceId,
            taskId = taskId,
            kind = OpPayloads.kindFor(evidence).name,
            payload = OpPayloads.encodeEvidence(this),
            createdAt = createdAt,
            uploadState = photo?.uploadState?.name,
        )
    }

    private fun EvidenceRow.toItem(): EvidenceItem? =
        OpPayloads.decodeEvidence(taskId, OpKind.valueOf(kind), payload, uploadState?.let { UploadState.valueOf(it) } ?: UploadState.PENDING)

    private fun Op.toRow() =
        OpOutboxEntity(
            id = opId, type = kind.name, payload = payload, attempts = attempts, status = "PENDING",
            lastError = null, createdAtMs = createdAt, entityId = entityId, baseVersion = baseVersion,
        )

    private fun OpOutboxEntity.toEntry() =
        OutboxEntry(
            op = Op(id, entityId, OpKind.valueOf(type), baseVersion, payload, createdAtMs, attempts),
            status = OutboxStatus.valueOf(status),
            lastError = lastError,
        )
}
