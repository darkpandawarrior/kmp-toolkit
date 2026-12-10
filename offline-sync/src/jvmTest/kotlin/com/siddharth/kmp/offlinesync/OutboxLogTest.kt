package com.siddharth.kmp.offlinesync

import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.siddharth.kmp.offlineoutbox.OpOutboxDao
import com.siddharth.kmp.offlineoutbox.OpOutboxEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@Entity(tableName = "docs")
data class DocRow(
    @PrimaryKey val id: String,
    val title: String,
    val version: Long,
)

@Dao
interface DocDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: DocRow)

    @Query("SELECT * FROM docs WHERE id = :id")
    suspend fun get(id: String): DocRow?
}

// The app's own DAO over :offline-outbox's queries. Listing OpOutboxDao itself in an @Database would make Room
// generate a second OpOutboxDao_Impl next to the library's; extending it generates HostOutboxDao_Impl here.
@Dao
interface HostOutboxDao : OpOutboxDao

// An app-style database: its own entity table AND :offline-outbox's entity and DAO in one @Database, which
// is what makes "entity write plus outbox row in one transaction" possible.
@Database(entities = [DocRow::class, OpOutboxEntity::class], version = 1, exportSchema = false)
abstract class HostDb : RoomDatabase() {
    abstract fun docs(): DocDao

    abstract fun outbox(): HostOutboxDao
}

class OutboxLogTest {
    private fun open(): HostDb {
        val file = File.createTempFile("host-", ".db").also { it.deleteOnExit() }
        return Room.databaseBuilder(name = file.path, factory = { HostDb_Impl() }).setDriver(BundledSQLiteDriver()).build()
    }

    private fun op(
        id: String,
        kind: String,
        entity: String = "d1",
        base: Long = 1,
    ) = Op(id, entity, kind, base, "p", 10)

    private fun inDb(block: suspend (HostDb, OutboxLog) -> Unit) =
        runBlocking {
            val db = open()
            try {
                block(db, OutboxLog(db.outbox(), testPolicy))
            } finally {
                db.close()
            }
        }

    @Test
    fun anEntityRowAndItsOutboxRowCommitTogether() =
        inDb { db, log ->
            db.useWriterConnection {
                it.immediateTransaction {
                    db.docs().upsert(DocRow("d1", "One", 1))
                    log.append(op("o1", RENAME))
                }
            }

            assertEquals("One", db.docs().get("d1")!!.title)
            assertEquals(listOf("o1"), log.pending(10).map { it.opId })
        }

    @Test
    fun aCrashBeforeCommitLeavesNeitherTheEntityRowNorTheOutboxRow() =
        inDb { db, log ->
            assertFailsWith<IllegalStateException> {
                db.useWriterConnection {
                    it.immediateTransaction {
                        db.docs().upsert(DocRow("d1", "lost", 1))
                        log.append(op("o1", RENAME))
                        error("crash before commit")
                    }
                }
            }

            assertNull(db.docs().get("d1"))
            assertEquals(emptyList(), log.pending(10))
        }

    @Test
    fun markAppliedRemovesTheOpAndMovesLaterOpsOfThatEntityOnly() =
        inDb { _, log ->
            log.append(op("o1", RENAME))
            log.append(op("o2", RENAME))
            log.append(op("o3", RENAME, entity = "d2"))

            log.markApplied(op("o1", RENAME), newVersion = 2)

            val left = log.pending(10).associate { it.opId to it.baseVersion }
            assertEquals(mapOf("o2" to 2L, "o3" to 1L), left)
        }

    @Test
    fun aConflictDropsLaterVersionCheckedOpsKeepsAppendOnlyOnesAndRebasesThem() =
        inDb { _, log ->
            log.append(op("o1", RENAME))
            log.append(op("o2", NOTE))
            log.append(op("o3", RENAME))

            val dropped = log.dropAfterConflict(op("o1", RENAME), serverVersion = 5)

            assertEquals(1, dropped)
            val left = log.pending(10)
            assertEquals(listOf("o2"), left.map { it.opId })
            assertEquals(5L, left.single().baseVersion)
        }

    @Test
    fun guardedEntitiesAreTheOnesWithAVersionCheckedOpWaiting() =
        inDb { _, log ->
            log.append(op("o1", RENAME, entity = "d1"))
            log.append(op("o2", NOTE, entity = "d2"))

            assertEquals(setOf("d1"), log.guardedEntities())
        }

    @Test
    fun failuresCountAttemptsAndADeadLetterLeavesThePendingListUntilRequeued() =
        inDb { _, log ->
            log.append(op("o1", RENAME))
            log.recordTransientFailure("o1", "503")
            log.deadLetter("o1", "gave up")

            assertEquals(emptyList(), log.pending(10))
            val dead = log.observe().first().single()
            assertEquals(OutboxStatus.DEAD, dead.status)
            assertEquals("gave up", dead.lastError)
            assertEquals(1, dead.op.attempts)

            log.requeue("o1")

            val back = log.observe().first().single()
            assertEquals(OutboxStatus.PENDING, back.status)
            assertEquals(0, back.op.attempts)
            assertNotNull(log.pending(1).singleOrNull())
        }
}
