package dev.storeops.core.fake

import dev.storeops.core.domain.Evidence
import dev.storeops.core.domain.EvidenceItem
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.UploadState
import dev.storeops.core.sync.ConflictPolicy
import dev.storeops.core.sync.LocalStore
import dev.storeops.core.sync.Op
import dev.storeops.core.sync.OutboxEntry
import dev.storeops.core.sync.OutboxStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * A LocalStore in memory, for JVM tests and previews. Each mutating call builds the next state and swaps it in
 * with one assignment, so it is all-or-nothing like the Room version. The Room version is the real one.
 */
class InMemoryLocalStore : LocalStore {
    private data class Row(val seq: Long, val op: Op, val status: OutboxStatus, val lastError: String?)

    private data class State(
        val tasks: Map<String, StoreTask> = emptyMap(),
        val evidence: Map<String, EvidenceItem> = emptyMap(),
        val rows: List<Row> = emptyList(),
        val cursor: String? = null,
        val nextSeq: Long = 1,
    )

    private val state = MutableStateFlow(State())

    override fun observeTasks(): Flow<List<StoreTask>> =
        state.map { s -> s.tasks.values.sortedWith(compareBy({ it.priority.rank }, { it.dueAt }, { it.id })) }

    override fun observeTask(id: String): Flow<StoreTask?> = state.map { it.tasks[id] }

    override fun observeEvidence(taskId: String): Flow<List<EvidenceItem>> =
        state.map { s -> s.evidence.values.filter { it.taskId == taskId }.sortedBy { it.createdAt } }

    override fun observeOutbox(): Flow<List<OutboxEntry>> = state.map { s -> s.rows.map { OutboxEntry(it.op, it.status, it.lastError) } }

    override suspend fun getTask(id: String): StoreTask? = state.value.tasks[id]

    override suspend fun applyLocalChange(
        task: StoreTask,
        op: Op,
        evidence: EvidenceItem?,
    ) {
        state.update { s ->
            s.copy(
                tasks = s.tasks + (task.id to task),
                evidence = if (evidence != null) s.evidence + (evidence.evidenceId to evidence) else s.evidence,
                rows = s.rows + Row(s.nextSeq, op, OutboxStatus.PENDING, null),
                nextSeq = s.nextSeq + 1,
            )
        }
    }

    override suspend fun pendingOps(limit: Int): List<Op> = state.value.rows.filter { it.status == OutboxStatus.PENDING }.take(limit).map { it.op }

    override suspend fun markApplied(
        op: Op,
        newVersion: Long,
    ) {
        state.update { s ->
            val versionChecked = ConflictPolicy.needsVersionCheck(op.kind)
            val rows = s.rows.filter { it.op.opId != op.opId }.map { r ->
                if (versionChecked && r.status == OutboxStatus.PENDING && r.op.entityId == op.entityId && r.op.baseVersion == op.baseVersion) {
                    r.copy(op = r.op.copy(baseVersion = newVersion))
                } else {
                    r
                }
            }
            val task = s.tasks[op.entityId]
            val tasks =
                if (versionChecked && task != null && task.version == op.baseVersion) s.tasks + (task.id to task.copy(version = newVersion)) else s.tasks
            s.copy(rows = rows, tasks = tasks)
        }
    }

    override suspend fun resolveConflict(
        op: Op,
        serverTask: StoreTask,
    ): Int {
        var dropped = 0
        state.update { s ->
            var d = 0
            val own = s.rows.firstOrNull { it.op.opId == op.opId }
            val rows =
                s.rows.mapNotNull { r ->
                    when {
                        r.op.opId == op.opId -> null
                        r.status == OutboxStatus.PENDING && r.op.entityId == op.entityId && own != null && r.seq > own.seq &&
                            ConflictPolicy.needsVersionCheck(r.op.kind) -> {
                            d++
                            null
                        }
                        r.status == OutboxStatus.PENDING && r.op.entityId == op.entityId -> r.copy(op = r.op.copy(baseVersion = serverTask.version))
                        else -> r
                    }
                }
            dropped = d
            s.copy(rows = rows, tasks = s.tasks + (serverTask.id to serverTask))
        }
        return dropped
    }

    override suspend fun recordTransientFailure(
        opId: String,
        error: String,
    ) = state.update { s ->
        s.copy(rows = s.rows.map { if (it.op.opId == opId) it.copy(op = it.op.copy(attempts = it.op.attempts + 1), lastError = error) else it })
    }

    override suspend fun deadLetter(
        opId: String,
        reason: String,
    ) = state.update { s ->
        s.copy(rows = s.rows.map { if (it.op.opId == opId) it.copy(status = OutboxStatus.DEAD, lastError = reason) else it })
    }

    override suspend fun requeueDeadLetter(opId: String) =
        state.update { s ->
            s.copy(rows = s.rows.map { if (it.op.opId == opId) it.copy(status = OutboxStatus.PENDING, lastError = null, op = it.op.copy(attempts = 0)) else it })
        }

    override suspend fun cursor(): String? = state.value.cursor

    override suspend fun resetCursor() = state.update { it.copy(cursor = null) }

    override suspend fun applyServerChanges(
        upserts: List<StoreTask>,
        tombstones: List<String>,
        evidence: List<EvidenceItem>,
        nextCursor: String,
    ) {
        state.update { s ->
            val guarded =
                s.rows.filter { it.status == OutboxStatus.PENDING && ConflictPolicy.needsVersionCheck(it.op.kind) }.map { it.op.entityId }.toSet()
            var tasks = s.tasks
            for (t in upserts) if (t.id !in guarded) tasks = tasks + (t.id to t)
            for (id in tombstones) tasks = tasks - id
            var ev = s.evidence
            for (e in evidence) if (e.evidenceId !in ev) ev = ev + (e.evidenceId to e)
            ev = ev.filterValues { it.taskId !in tombstones }
            s.copy(tasks = tasks, evidence = ev, cursor = nextCursor)
        }
    }

    override suspend fun evidenceWithUploadState(state: UploadState): List<EvidenceItem> =
        this.state.value.evidence.values.filter { (it.evidence as? Evidence.Photo)?.uploadState == state }

    override suspend fun updatePhotoUploadState(
        evidenceId: String,
        state: UploadState,
    ) = this.state.update { s ->
        val item = s.evidence[evidenceId]
        val photo = item?.evidence as? Evidence.Photo
        if (item == null || photo == null) s else s.copy(evidence = s.evidence + (evidenceId to item.copy(evidence = photo.copy(uploadState = state))))
    }
}
