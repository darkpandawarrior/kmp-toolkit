package com.siddharth.kmp.offlineoutbox.testing

import com.siddharth.kmp.offlineoutbox.OpOutboxDao
import com.siddharth.kmp.offlineoutbox.OpOutboxEntity
import com.siddharth.kmp.offlineoutbox.OpStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * An in-memory [OpOutboxDao], so a test can drive `RoomOpOutbox` or `OutboxLog` on every target without a
 * database. It models the table the real DAO queries: `seq` is assigned on insert and only ever grows (as
 * SQLite AUTOINCREMENT does, even after [deleteAll]), `status` moves PENDING to DEAD, and every read orders by
 * `seq`.
 *
 * A contract suite holds it to the real Room 3 DAO: the same cases run against this class and against a real
 * SQLite database, so a behaviour the two disagree on fails a build here rather than in an app.
 *
 * An app that lists its own `@Dao` subinterface of [OpOutboxDao] in its database can still pass this where
 * the interface is expected. It is not thread-safe beyond what [MutableStateFlow] gives, and a test is one writer.
 */
@Suppress("TooManyFunctions")
class InMemoryOpOutboxDao : OpOutboxDao {
    private val rows = MutableStateFlow<List<OpOutboxEntity>>(emptyList())
    private var nextSeq = 1L

    override suspend fun insert(entity: OpOutboxEntity) {
        val assigned = entity.copy(seq = nextSeq++)
        rows.update { it + assigned }
    }

    override suspend fun pending(): List<OpOutboxEntity> = rows.value.filter { it.status == PENDING }.sortedBy { it.seq }

    override fun observeLive(): Flow<List<OpOutboxEntity>> = rows.map { list -> list.filter { it.status != DEAD }.sortedBy { it.seq } }

    override suspend fun dead(): List<OpOutboxEntity> = rows.value.filter { it.status == DEAD }.sortedBy { it.seq }

    override suspend fun delete(id: String) {
        rows.update { list -> list.filterNot { it.id == id } }
    }

    override suspend fun deleteAll() {
        rows.value = emptyList()
    }

    override suspend fun recordFailure(
        id: String,
        error: String?,
    ) = change(id) { it.copy(attempts = it.attempts + 1, lastError = error) }

    override suspend fun markDead(
        id: String,
        error: String?,
    ) = change(id) { it.copy(status = DEAD, attempts = it.attempts + 1, lastError = error) }

    override suspend fun requeue(id: String) = change(id) { it.copy(status = PENDING, attempts = 0, lastError = null) }

    override fun observeAll(): Flow<List<OpOutboxEntity>> = rows.map { list -> list.sortedBy { it.seq } }

    override suspend fun pendingLimit(limit: Int): List<OpOutboxEntity> = pending().take(limit)

    override suspend fun seqOf(id: String): Long? = rows.value.firstOrNull { it.id == id }?.seq

    override suspend fun deleteLaterOfTypes(
        entityId: String,
        seq: Long,
        types: List<String>,
    ): Int {
        val doomed = rows.value.filter { it.entityId == entityId && it.status == PENDING && it.type in types && it.seq > seq }
        rows.update { it - doomed.toSet() }
        return doomed.size
    }

    override suspend fun rebase(
        entityId: String,
        from: Long,
        to: Long,
    ) = rows.update { list ->
        list.map { if (it.entityId == entityId && it.status == PENDING && it.baseVersion == from) it.copy(baseVersion = to) else it }
    }

    override suspend fun rebaseAll(
        entityId: String,
        to: Long,
    ) = rows.update { list ->
        list.map { if (it.entityId == entityId && it.status == PENDING) it.copy(baseVersion = to) else it }
    }

    override suspend fun entitiesWithPending(types: List<String>): List<String> =
        rows.value
            .filter { it.status == PENDING && it.type in types }
            .map { it.entityId }
            .distinct()

    override suspend fun deadLetter(
        id: String,
        error: String?,
    ) = change(id) { it.copy(status = DEAD, lastError = error) }

    private fun change(
        id: String,
        edit: (OpOutboxEntity) -> OpOutboxEntity,
    ) = rows.update { list -> list.map { if (it.id == id) edit(it) else it } }

    private companion object {
        val PENDING = OpStatus.PENDING.name
        val DEAD = OpStatus.DEAD.name
    }
}
