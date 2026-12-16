// Op and outbox shape follow kmp-toolkit offline-outbox (OpOutbox / OpEntry: opId as idempotency key,
// FIFO, dead-letter) and the opId idea in Doori. Owner's own code, reshaped for typed ops.
package dev.storeops.core.sync

import dev.storeops.core.domain.EvidenceItem
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.UploadState
import kotlinx.coroutines.flow.Flow

fun interface Clock {
    fun nowMillis(): Long
}

enum class OpKind { TRANSITION, ADD_PHOTO, ADD_BARCODE_SCAN, ADD_SHELF_COUNT, ADD_NOTE }

/** One logged change. [opId] is the idempotency key. [attempts] counts transient failures so far. */
data class Op(
    val opId: String,
    val entityId: String,
    val kind: OpKind,
    val baseVersion: Long,
    val payload: String,
    val createdAt: Long,
    val attempts: Int = 0,
)

enum class OutboxStatus { PENDING, DEAD }

data class OutboxEntry(
    val op: Op,
    val status: OutboxStatus,
    val lastError: String?,
)

sealed interface OpResult {
    data class Applied(val newVersion: Long) : OpResult

    /** The server already applied this opId. [appliedVersion] is the version that first application made. */
    data class Duplicate(val appliedVersion: Long) : OpResult

    data class Conflict(val serverTask: StoreTask) : OpResult

    data class Rejected(val reason: String, val permanent: Boolean) : OpResult
}

data class ChangePage(
    val upserts: List<StoreTask>,
    val tombstones: List<String>,
    val evidence: List<EvidenceItem>,
    val nextCursor: String,
    val hasMore: Boolean,
)

/** Thrown by a RemoteApi when the network or server is down. Always treated as transient. */
class RemoteUnavailable(message: String) : Exception(message)

interface RemoteApi {
    /** Ops are applied in list order. Returns one result per op, same order. Throws on transient failure. */
    suspend fun push(batch: List<Op>): List<OpResult>

    /** Changes after [cursor] (null = from the start). */
    suspend fun pull(
        cursor: String?,
        limit: Int,
    ): ChangePage
}

/**
 * The phone's database. The task table is the single source of truth for the UI.
 * Implementations MUST make [applyLocalChange], [applyServerChanges], [markApplied] and
 * [resolveConflict] each one transaction: all of it commits or none of it does.
 */
interface LocalStore {
    fun observeTasks(): Flow<List<StoreTask>>

    fun observeTask(id: String): Flow<StoreTask?>

    fun observeEvidence(taskId: String): Flow<List<EvidenceItem>>

    /** Pending and dead-lettered ops, oldest first. */
    fun observeOutbox(): Flow<List<OutboxEntry>>

    suspend fun getTask(id: String): StoreTask?

    /** Write [task] (the optimistic copy), append [evidence] if given, and append [op]. One transaction. */
    suspend fun applyLocalChange(
        task: StoreTask,
        op: Op,
        evidence: EvidenceItem? = null,
    )

    /** Oldest pending ops first, at most [limit]. Dead-lettered ops are not returned. */
    suspend fun pendingOps(limit: Int): List<Op>

    /**
     * The server applied [op]. One transaction: remove it from the outbox; for a version-checked op, move the
     * local task and the later pending ops of the same entity from baseVersion to [newVersion].
     */
    suspend fun markApplied(
        op: Op,
        newVersion: Long,
    )

    /**
     * The server refused [op] as stale. One transaction: drop [op] and every later pending version-checked op of
     * the same entity, rebase the remaining ones (append-only evidence) onto the server version, and write
     * [serverTask] over the local row. Returns how many OTHER ops were dropped.
     */
    suspend fun resolveConflict(
        op: Op,
        serverTask: StoreTask,
    ): Int

    /** Add one to the attempt count and keep the error text. */
    suspend fun recordTransientFailure(
        opId: String,
        error: String,
    )

    suspend fun deadLetter(
        opId: String,
        reason: String,
    )

    suspend fun requeueDeadLetter(opId: String)

    suspend fun cursor(): String?

    suspend fun resetCursor()

    /**
     * One transaction: upsert tasks, delete tombstoned tasks (and their evidence), insert evidence that is not
     * already stored (never overwrite), and save [nextCursor]. A task that still has a pending version-checked op
     * is not overwritten; the push will settle it.
     */
    suspend fun applyServerChanges(
        upserts: List<StoreTask>,
        tombstones: List<String>,
        evidence: List<EvidenceItem>,
        nextCursor: String,
    )

    suspend fun evidenceWithUploadState(state: UploadState): List<EvidenceItem>

    suspend fun updatePhotoUploadState(
        evidenceId: String,
        state: UploadState,
    )
}
