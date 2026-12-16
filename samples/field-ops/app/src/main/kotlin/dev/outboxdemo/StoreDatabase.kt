package dev.outboxdemo

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import dev.outboxdemo.outbox.OpOutboxDao
import dev.outboxdemo.outbox.OpOutboxEntity
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "task")
data class TaskRow(
    @PrimaryKey val id: String,
    val storeId: String,
    val kind: String,
    val title: String,
    val location: String,
    val priority: String,
    val dueAt: Long,
    val dueTimeZone: String,
    val status: String,
    val version: Long,
    val assignee: String,
    /** Checklist lines joined with a newline. */
    val steps: String,
)

/** Append-only. [payload] is the same string the outbox op carries (see OpPayloads.encodeEvidence). */
@Entity(tableName = "evidence")
data class EvidenceRow(
    @PrimaryKey val evidenceId: String,
    val taskId: String,
    val kind: String,
    val payload: String,
    val createdAt: Long,
    /** Only for photos. Local state, never sent. */
    val uploadState: String?,
)

@Entity(tableName = "sync_cursor")
data class CursorRow(
    @PrimaryKey val id: Int = 1,
    val cursor: String?,
)

@Dao
interface StoreDao {
    @Query("SELECT * FROM task")
    fun observeTasks(): Flow<List<TaskRow>>

    @Query("SELECT * FROM task WHERE id = :id")
    fun observeTask(id: String): Flow<TaskRow?>

    @Query("SELECT * FROM task WHERE id = :id")
    suspend fun getTask(id: String): TaskRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(row: TaskRow)

    @Query("UPDATE task SET version = :version WHERE id = :id")
    suspend fun setVersion(
        id: String,
        version: Long,
    )

    @Query("DELETE FROM task WHERE id IN (:ids)")
    suspend fun deleteTasks(ids: List<String>)

    @Query("DELETE FROM evidence WHERE taskId IN (:ids)")
    suspend fun deleteEvidenceFor(ids: List<String>)

    @Query("SELECT * FROM evidence WHERE taskId = :taskId ORDER BY createdAt, evidenceId")
    fun observeEvidence(taskId: String): Flow<List<EvidenceRow>>

    /** Never overwrites: evidence is append-only. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEvidence(row: EvidenceRow)

    @Query("SELECT * FROM evidence WHERE kind = 'ADD_PHOTO' AND uploadState = :state")
    suspend fun photosWithState(state: String): List<EvidenceRow>

    @Query("UPDATE evidence SET uploadState = :state WHERE evidenceId = :id AND kind = 'ADD_PHOTO'")
    suspend fun setUploadState(
        id: String,
        state: String,
    )

    @Query("SELECT cursor FROM sync_cursor WHERE id = 1")
    suspend fun cursor(): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveCursor(row: CursorRow)

    @Query("DELETE FROM sync_cursor")
    suspend fun clearCursor()
}

// One database holds tasks, evidence, the cursor AND the outbox, so one transaction covers all of them.
@Database(
    entities = [TaskRow::class, EvidenceRow::class, CursorRow::class, OpOutboxEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class StoreDatabase : RoomDatabase() {
    abstract fun storeDao(): StoreDao

    abstract fun opOutboxDao(): OpOutboxDao
}
