// Copied from kmp-toolkit: offline-outbox/src/commonMain/kotlin/com/siddharth/kmp/offlineoutbox/OpOutboxDao.kt
// Package line changed; queries below the toolkit ones (store-ops section) were added. Owner's own code.
package dev.outboxdemo.outbox

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface OpOutboxDao {
    @Insert
    suspend fun insert(entity: OpOutboxEntity)

    /** PENDING ops, oldest-first — the replay drain order. */
    @Query("SELECT * FROM op_outbox WHERE status = 'PENDING' ORDER BY seq ASC")
    suspend fun pending(): List<OpOutboxEntity>

    /** Live (non-dead) ops, oldest-first — the observable queue for UI. */
    @Query("SELECT * FROM op_outbox WHERE status != 'DEAD' ORDER BY seq ASC")
    fun observeLive(): Flow<List<OpOutboxEntity>>

    @Query("SELECT * FROM op_outbox WHERE status = 'DEAD' ORDER BY seq ASC")
    suspend fun dead(): List<OpOutboxEntity>

    @Query("DELETE FROM op_outbox WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE op_outbox SET attempts = attempts + 1, lastError = :error WHERE id = :id")
    suspend fun recordFailure(
        id: String,
        error: String?,
    )

    @Query("UPDATE op_outbox SET status = 'DEAD', attempts = attempts + 1, lastError = :error WHERE id = :id")
    suspend fun markDead(
        id: String,
        error: String?,
    )

    @Query("UPDATE op_outbox SET status = 'PENDING', attempts = 0, lastError = NULL WHERE id = :id")
    suspend fun requeue(id: String)

    // ---- store-ops additions: entity-aware queries used by RoomLocalStore ----

    @Query("SELECT * FROM op_outbox ORDER BY seq ASC")
    fun observeAll(): Flow<List<OpOutboxEntity>>

    @Query("SELECT * FROM op_outbox WHERE status = 'PENDING' ORDER BY seq ASC LIMIT :limit")
    suspend fun pendingLimit(limit: Int): List<OpOutboxEntity>

    @Query("SELECT seq FROM op_outbox WHERE id = :id")
    suspend fun seqOf(id: String): Long?

    /** Later status changes for the same task, dropped after a conflict. Returns how many. */
    @Query("DELETE FROM op_outbox WHERE entityId = :entityId AND status = 'PENDING' AND type = 'TRANSITION' AND seq > :seq")
    suspend fun deleteLaterTransitions(
        entityId: String,
        seq: Long,
    ): Int

    @Query("UPDATE op_outbox SET baseVersion = :to WHERE entityId = :entityId AND status = 'PENDING' AND baseVersion = :from")
    suspend fun rebase(
        entityId: String,
        from: Long,
        to: Long,
    )

    @Query("UPDATE op_outbox SET baseVersion = :to WHERE entityId = :entityId AND status = 'PENDING'")
    suspend fun rebaseAll(
        entityId: String,
        to: Long,
    )

    @Query("SELECT DISTINCT entityId FROM op_outbox WHERE status = 'PENDING' AND type = 'TRANSITION'")
    suspend fun guardedEntities(): List<String>

    /** Dead-letter without charging another attempt (the server said no, it is not a retry). */
    @Query("UPDATE op_outbox SET status = 'DEAD', lastError = :error WHERE id = :id")
    suspend fun deadLetter(
        id: String,
        error: String?,
    )
}
