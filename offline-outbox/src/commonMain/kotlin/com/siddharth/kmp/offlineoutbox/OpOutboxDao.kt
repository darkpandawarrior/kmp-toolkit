package com.siddharth.kmp.offlineoutbox

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

/**
 * The queries on the `op_outbox` table. Deliberately NOT annotated `@Dao`: Room generates one `<Name>_Impl` per
 * `@Dao` interface per database that lists it, in the interface's own package, so an app that listed this
 * interface in its own `@Database` produced a second `OpOutboxDao_Impl` beside the one in this library's jar,
 * and the Android dex merge failed with "defined multiple times". An app declares its own subinterface
 * instead, and Room generates the implementation under the app's name:
 *
 * ```
 * @Dao interface AppOutboxDao : OpOutboxDao
 *
 * @Database(entities = [OpOutboxEntity::class /* , your own */], version = 1)
 * abstract class AppDb : RoomDatabase() { abstract fun outbox(): AppOutboxDao }
 * ```
 *
 * Room reads the inherited `@Query` and `@Insert` methods from here. [StandaloneOpOutboxDao] is this
 * library's own such subinterface, for [OutboxDatabase].
 *
 * 17 functions on purpose: the original nine plus the entity-aware queries a sync engine needs. Splitting a DAO
 * would split one table across two interfaces for no gain.
 */
@Suppress("TooManyFunctions")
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

    /** Remove every row, live and dead. */
    @Query("DELETE FROM op_outbox")
    suspend fun deleteAll()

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

    // ---- entity-aware queries, used by a sync engine (see the offline-sync module) ----

    /** Every op, live and dead, oldest-first. */
    @Query("SELECT * FROM op_outbox ORDER BY seq ASC")
    fun observeAll(): Flow<List<OpOutboxEntity>>

    /** At most [limit] PENDING ops, oldest-first. */
    @Query("SELECT * FROM op_outbox WHERE status = 'PENDING' ORDER BY seq ASC LIMIT :limit")
    suspend fun pendingLimit(limit: Int): List<OpOutboxEntity>

    @Query("SELECT seq FROM op_outbox WHERE id = :id")
    suspend fun seqOf(id: String): Long?

    /** Drop PENDING ops of [entityId] queued after [seq] whose type is in [types]. Returns how many. */
    @Query("DELETE FROM op_outbox WHERE entityId = :entityId AND status = 'PENDING' AND type IN (:types) AND seq > :seq")
    suspend fun deleteLaterOfTypes(
        entityId: String,
        seq: Long,
        types: List<String>,
    ): Int

    /** Move PENDING ops of [entityId] based on version [from] onto version [to]. */
    @Query("UPDATE op_outbox SET baseVersion = :to WHERE entityId = :entityId AND status = 'PENDING' AND baseVersion = :from")
    suspend fun rebase(
        entityId: String,
        from: Long,
        to: Long,
    )

    /** Move every PENDING op of [entityId] onto version [to]. */
    @Query("UPDATE op_outbox SET baseVersion = :to WHERE entityId = :entityId AND status = 'PENDING'")
    suspend fun rebaseAll(
        entityId: String,
        to: Long,
    )

    /** Entities that still have a PENDING op of one of [types]; a pull must not overwrite them. */
    @Query("SELECT DISTINCT entityId FROM op_outbox WHERE status = 'PENDING' AND type IN (:types)")
    suspend fun entitiesWithPending(types: List<String>): List<String>

    /** Dead-letter without charging another attempt (the server said no; it is not a retry). */
    @Query("UPDATE op_outbox SET status = 'DEAD', lastError = :error WHERE id = :id")
    suspend fun deadLetter(
        id: String,
        error: String?,
    )
}

/** The [OpOutboxDao] that [OutboxDatabase] owns. An app with its own database extends [OpOutboxDao] itself. */
@Dao
interface StandaloneOpOutboxDao : OpOutboxDao
