// Drain shape (FIFO, stop on transient, dead-letter on permanent or too many attempts) follows
// kmp-toolkit offline-outbox RoomOpOutbox.replay and Doori's MilesSubmitSyncer.drain. Owner's own code.
// Added here: batches, per-op typed results, backoff with jitter, conflict handling, change-feed pull.
package dev.storeops.core.sync

import dev.storeops.core.domain.StoreTask
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.min
import kotlin.random.Random

data class SyncConfig(
    val batchSize: Int = 20,
    /** An op is dead-lettered once its attempts count goes above this. */
    val maxAttempts: Int = 5,
    val baseBackoffMillis: Long = 2_000,
    val maxBackoffMillis: Long = 60_000,
    val pullLimit: Int = 50,
)

/** What the user sees about sync. Always plain numbers and one error line. */
data class SyncHealth(
    val outboxDepth: Int,
    /** Age of the oldest op still waiting, or null when nothing is waiting. */
    val oldestPendingAgeMillis: Long?,
    val lastSuccessfulSyncAt: Long?,
    val deadLetters: Int,
    val lastError: String?,
) {
    companion object {
        fun compute(
            entries: List<OutboxEntry>,
            now: Long,
            lastSuccessfulSyncAt: Long?,
            lastError: String?,
        ): SyncHealth {
            val pending = entries.filter { it.status == OutboxStatus.PENDING }
            return SyncHealth(
                outboxDepth = pending.size,
                oldestPendingAgeMillis = pending.minOfOrNull { it.op.createdAt }?.let { now - it },
                lastSuccessfulSyncAt = lastSuccessfulSyncAt,
                deadLetters = entries.count { it.status == OutboxStatus.DEAD },
                lastError = lastError,
            )
        }
    }
}

/** Things the UI can show. [message] is plain language for the person holding the phone. */
sealed interface SyncEvent {
    val message: String

    /** One line of the sync log: what the server said about one op. */
    data class OpSent(
        val opId: String,
        val entityId: String,
        val kind: OpKind,
        val result: String,
        val attempts: Int,
    ) : SyncEvent {
        override val message get() = "${opId.take(8)} ${kind.name} -> $result"
    }

    data class ConflictResolved(
        val taskId: String,
        val droppedLocalOps: Int,
        override val message: String,
    ) : SyncEvent

    data class OpDeadLettered(
        val opId: String,
        val entityId: String,
        val reason: String,
        override val message: String,
    ) : SyncEvent

    data class SyncFailed(
        val retryAt: Long,
        override val message: String,
    ) : SyncEvent

    data class PulledChanges(
        val tasks: Int,
        val removed: Int,
        val evidence: Int,
    ) : SyncEvent {
        override val message get() = "Pulled $tasks task(s), $removed removed, $evidence evidence"
    }
}

sealed interface StopReason {
    data class BackingOff(val until: Long) : StopReason

    data class TransientFailure(val message: String, val retryAt: Long) : StopReason
}

data class DrainResult(
    val applied: Int = 0,
    val duplicates: Int = 0,
    val conflicts: Int = 0,
    val deadLettered: Int = 0,
    val stopped: StopReason? = null,
)

data class PullResult(
    val pages: Int = 0,
    val upserts: Int = 0,
    val tombstones: Int = 0,
    val evidence: Int = 0,
    val failure: String? = null,
)

data class SyncResult(
    val drain: DrainResult,
    /** Null when the pull was skipped because the push stopped. */
    val pull: PullResult?,
)

class SyncEngine(
    private val store: LocalStore,
    private val api: RemoteApi,
    private val clock: Clock,
    /** Returns [0, 1). Injected so tests are deterministic. */
    private val random: () -> Double = { Random.nextDouble() },
    private val config: SyncConfig = SyncConfig(),
) {
    private data class State(
        val lastSuccessAt: Long? = null,
        val lastError: String? = null,
        val consecutiveFailures: Int = 0,
        val nextAttemptAt: Long = 0,
    )

    private val lock = Mutex()
    private val state = MutableStateFlow(State())
    private val _events = MutableSharedFlow<SyncEvent>(extraBufferCapacity = 128)
    val events: SharedFlow<SyncEvent> = _events.asSharedFlow()

    val health: Flow<SyncHealth> =
        combine(store.observeOutbox(), state) { entries, s ->
            SyncHealth.compute(entries, clock.nowMillis(), s.lastSuccessAt, s.lastError)
        }

    suspend fun healthNow(): SyncHealth = health.first()

    /** Push. Respects the backoff window unless [force]. */
    suspend fun drainOnce(force: Boolean = false): DrainResult = lock.withLock { drain(force) }

    /** Pull every page after the saved cursor. */
    suspend fun pullOnce(): PullResult = lock.withLock { pull() }

    /** Push, then pull. The pull is skipped if the push stopped, because the server is not healthy. */
    suspend fun syncNow(force: Boolean = false): SyncResult =
        lock.withLock {
            val d = drain(force)
            SyncResult(d, if (d.stopped == null) pull() else null)
        }

    /** Equal jitter: half the exponential delay, plus a random share of the other half. */
    fun backoffMillis(failures: Int): Long {
        val exp = min(config.maxBackoffMillis, config.baseBackoffMillis * (1L shl min(failures - 1, 20).coerceAtLeast(0)))
        val half = exp / 2
        return half + (half * random()).toLong()
    }

    private suspend fun drain(force: Boolean): DrainResult {
        val now = clock.nowMillis()
        val s = state.value
        if (!force && now < s.nextAttemptAt) return DrainResult(stopped = StopReason.BackingOff(s.nextAttemptAt))
        var out = DrainResult()
        while (true) {
            val batch = selectBatch(store.pendingOps(config.batchSize * LOOKAHEAD), config.batchSize)
            if (batch.isEmpty()) break
            val results =
                try {
                    api.push(batch)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return out.copy(stopped = transientFailure(batch.first(), e.message ?: "push failed"))
                }
            if (results.size != batch.size) {
                return out.copy(stopped = transientFailure(batch.first(), "push answered ${results.size} results for ${batch.size} ops"))
            }
            for ((op, result) in batch.zip(results)) {
                when (result) {
                    is OpResult.Applied -> {
                        store.markApplied(op, result.newVersion)
                        emit(SyncEvent.OpSent(op.opId, op.entityId, op.kind, "APPLIED v${result.newVersion}", op.attempts))
                        out = out.copy(applied = out.applied + 1)
                    }
                    is OpResult.Duplicate -> {
                        store.markApplied(op, result.appliedVersion)
                        emit(SyncEvent.OpSent(op.opId, op.entityId, op.kind, "DUPLICATE", op.attempts))
                        out = out.copy(duplicates = out.duplicates + 1)
                    }
                    is OpResult.Conflict -> {
                        val dropped = store.resolveConflict(op, result.serverTask)
                        emit(SyncEvent.OpSent(op.opId, op.entityId, op.kind, "CONFLICT", op.attempts))
                        emit(SyncEvent.ConflictResolved(op.entityId, dropped, conflictMessage(op, result.serverTask, dropped)))
                        out = out.copy(conflicts = out.conflicts + 1)
                    }
                    is OpResult.Rejected ->
                        if (result.permanent) {
                            deadLetter(op, result.reason)
                            out = out.copy(deadLettered = out.deadLettered + 1)
                        } else {
                            return out.copy(stopped = transientFailure(op, result.reason))
                        }
                }
            }
        }
        if (out.applied + out.duplicates + out.conflicts + out.deadLettered > 0) markSuccess()
        return out
    }

    /**
     * FIFO per entity. A status change moves the task to a new version, so once one is in the batch the later
     * ops for that task wait for the next batch, after the phone has learned the new version. Ops for other
     * tasks are not held up. The first op is always taken, so the queue always moves.
     */
    private fun selectBatch(
        pending: List<Op>,
        size: Int,
    ): List<Op> {
        val waiting = HashSet<String>()
        val batch = ArrayList<Op>()
        for (op in pending) {
            if (batch.size >= size) break
            if (op.entityId in waiting) continue
            batch += op
            if (ConflictPolicy.needsVersionCheck(op.kind)) waiting += op.entityId
        }
        return batch
    }

    private suspend fun deadLetter(
        op: Op,
        reason: String,
    ) {
        store.deadLetter(op.opId, reason)
        // The phone's optimistic copy is now wrong; the next pull must re-read the server's version.
        if (ConflictPolicy.needsVersionCheck(op.kind)) store.resetCursor()
        emit(SyncEvent.OpSent(op.opId, op.entityId, op.kind, "DEAD: $reason", op.attempts))
        emit(SyncEvent.OpDeadLettered(op.opId, op.entityId, reason, "A change could not be sent and was set aside: $reason"))
    }

    /** Only the op that stalled the queue is charged an attempt. Returns why the drain stopped. */
    private suspend fun transientFailure(
        head: Op,
        message: String,
    ): StopReason {
        store.recordTransientFailure(head.opId, message)
        val failures = state.value.consecutiveFailures + 1
        val retryAt = clock.nowMillis() + backoffMillis(failures)
        state.update { it.copy(consecutiveFailures = failures, nextAttemptAt = retryAt, lastError = message) }
        emit(SyncEvent.OpSent(head.opId, head.entityId, head.kind, "RETRY: $message", head.attempts + 1))
        if (head.attempts + 1 > config.maxAttempts) {
            deadLetter(head, "gave up after ${head.attempts + 1} attempts: $message")
        }
        emit(SyncEvent.SyncFailed(retryAt, "Sync paused: $message. Will retry."))
        return StopReason.TransientFailure(message, retryAt)
    }

    private suspend fun pull(): PullResult {
        var cursor = store.cursor()
        var out = PullResult()
        while (true) {
            val page =
                try {
                    api.pull(cursor, config.pullLimit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val message = e.message ?: "pull failed"
                    val failures = state.value.consecutiveFailures + 1
                    val retryAt = clock.nowMillis() + backoffMillis(failures)
                    state.update { it.copy(consecutiveFailures = failures, nextAttemptAt = retryAt, lastError = message) }
                    emit(SyncEvent.SyncFailed(retryAt, "Could not fetch changes: $message. Will retry."))
                    return out.copy(failure = message)
                }
            store.applyServerChanges(page.upserts, page.tombstones, page.evidence, page.nextCursor)
            cursor = page.nextCursor
            out =
                out.copy(
                    pages = out.pages + 1,
                    upserts = out.upserts + page.upserts.size,
                    tombstones = out.tombstones + page.tombstones.size,
                    evidence = out.evidence + page.evidence.size,
                )
            if (!page.hasMore) break
        }
        if (out.upserts + out.tombstones + out.evidence > 0) {
            emit(SyncEvent.PulledChanges(out.upserts, out.tombstones, out.evidence))
        }
        markSuccess()
        return out
    }

    private fun markSuccess() {
        state.update { it.copy(lastSuccessAt = clock.nowMillis(), lastError = null, consecutiveFailures = 0, nextAttemptAt = 0) }
    }

    private fun emit(event: SyncEvent) {
        _events.tryEmit(event)
    }

    private fun conflictMessage(
        op: Op,
        server: StoreTask,
        dropped: Int,
    ): String {
        val wanted = OpPayloads.decodeTransition(op.payload)?.name ?: op.kind.name
        val more = if (dropped > 0) " $dropped later change(s) to this task were dropped too." else ""
        return "\"${server.title}\" was changed by someone else (now ${server.status}, assigned to ${server.assignee}) " +
            "before your change to $wanted reached the server. We kept the server's version.$more"
    }

    private companion object {
        const val LOOKAHEAD = 5
    }
}
