package com.siddharth.kmp.offlinesync

import kotlinx.coroutines.flow.Flow

/** Wall-clock source. A `fun interface` so tests move time by hand. */
fun interface Clock {
    fun nowMillis(): Long
}

/**
 * One logged change. [opId] is the idempotency key: the server must answer a repeat of the same [opId]
 * with [OpResult.Duplicate]. [kind] names the operation and is the key [ConflictPolicy] looks up.
 * [baseVersion] is the entity version the change was made against. [attempts] counts transient failures.
 */
data class Op(
    val opId: String,
    val entityId: String,
    val kind: String,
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

/** What the server said about one [Op]. [E] is the entity type the server owns. */
sealed interface OpResult<out E> {
    data class Applied(
        val newVersion: Long,
    ) : OpResult<Nothing>

    /** The server already applied this opId. [appliedVersion] is the version that first application made. */
    data class Duplicate(
        val appliedVersion: Long,
    ) : OpResult<Nothing>

    /** The write was based on a stale version. The server's current copy is [serverEntity]. */
    data class Conflict<out E>(
        val serverEntity: E,
    ) : OpResult<E>

    /** Refused. [permanent] true means retrying changes nothing and the op is dead-lettered. */
    data class Rejected(
        val reason: String,
        val permanent: Boolean,
    ) : OpResult<Nothing>
}

/**
 * One page of the server's change feed. [attachments] are append-only records (evidence, notes, photos)
 * that ride beside the entities; use `Nothing` for [A] when there are none.
 */
data class ChangePage<out E, out A>(
    val upserts: List<E>,
    val tombstones: List<String>,
    val attachments: List<A>,
    val nextCursor: String,
    val hasMore: Boolean,
)

/** Thrown by a [RemoteApi] when the network or server is down. Always treated as transient. */
class RemoteUnavailable(
    message: String,
) : Exception(message)

interface RemoteApi<E : Any, A : Any> {
    /** Ops are applied in list order. Returns one result per op, same order. Throws on transient failure. */
    suspend fun push(batch: List<Op>): List<OpResult<E>>

    /** Changes after [cursor] (null = from the start). */
    suspend fun pull(
        cursor: String?,
        limit: Int,
    ): ChangePage<E, A>
}

/**
 * The phone's side of sync: the outbox and the pull cursor, plus the writes the engine makes to the
 * entity tables when the server answers. An app adds its own reads and its own `applyLocalChange`.
 *
 * Implementations MUST make [markApplied], [resolveConflict] and [applyServerChanges] each one transaction:
 * all of it commits or none of it does. An outbox row and an entity row that disagree after a crash is the
 * bug this contract exists to prevent.
 */
interface SyncStore<E : Any, A : Any> {
    /** Pending and dead-lettered ops, oldest first. */
    fun observeOutbox(): Flow<List<OutboxEntry>>

    /** Oldest pending ops first, at most [limit]. Dead-lettered ops are not returned. */
    suspend fun pendingOps(limit: Int): List<Op>

    /**
     * The server applied [op]. One transaction: remove it from the outbox; for a version-checked op, move
     * the local entity and the later pending ops of the same entity from baseVersion to [newVersion].
     */
    suspend fun markApplied(
        op: Op,
        newVersion: Long,
    )

    /**
     * The server refused [op] as stale. One transaction: drop [op] and every later pending version-checked
     * op of the same entity, rebase the remaining ones (append-only) onto the server version, and write
     * [serverEntity] over the local row. Returns how many OTHER ops were dropped.
     */
    suspend fun resolveConflict(
        op: Op,
        serverEntity: E,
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
     * One transaction: upsert entities, delete tombstoned ones (and their attachments), insert attachments
     * that are not already stored (never overwrite), and save [nextCursor]. An entity that still has a
     * pending version-checked op is not overwritten; the push will settle it.
     */
    suspend fun applyServerChanges(
        upserts: List<E>,
        tombstones: List<String>,
        attachments: List<A>,
        nextCursor: String,
    )
}
