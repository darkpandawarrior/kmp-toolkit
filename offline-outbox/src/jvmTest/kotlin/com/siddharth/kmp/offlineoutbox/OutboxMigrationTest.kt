package com.siddharth.kmp.offlineoutbox

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

// Real SQLite, real Room 3: a database file written by the v2 schema (by Room 2, which this module used
// before) must open under v3 with its rows intact and the two new columns at their defaults. The
// fake-DAO tests cannot prove that.
class OutboxMigrationTest {
    @Test
    fun a_v2_file_migrates_to_v3_keeping_rows_and_defaulting_the_new_columns() =
        runBlocking {
            val file = File.createTempFile("outbox-v2-", ".db").also { it.deleteOnExit() }
            val seed = BundledSQLiteDriver().open(file.path)
            seed.execSQL(
                "CREATE TABLE IF NOT EXISTS `submit_drafts` (`formKey` TEXT NOT NULL, `uniqueKey` TEXT NOT NULL, " +
                    "`payloadJson` TEXT NOT NULL, `status` TEXT NOT NULL, `errorMessage` TEXT, " +
                    "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`formKey`, `uniqueKey`))",
            )
            seed.execSQL(
                "CREATE TABLE IF NOT EXISTS `op_outbox` (`seq` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`id` TEXT NOT NULL, `type` TEXT NOT NULL, `payload` TEXT NOT NULL, `attempts` INTEGER NOT NULL, " +
                    "`status` TEXT NOT NULL, `lastError` TEXT, `createdAtMs` INTEGER NOT NULL)",
            )
            seed.execSQL(
                "INSERT INTO op_outbox (id, type, payload, attempts, status, createdAtMs) VALUES ('old', 'op', 'P', 2, 'PENDING', 5)",
            )
            // What Room 2.8 leaves in a file it created: the master table with the identity hash of the v2 schema.
            seed.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
            seed.execSQL("INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES (42, 'hash-written-by-room-2')")
            seed.execSQL("PRAGMA user_version = 2")
            seed.close()

            val db =
                Room
                    .databaseBuilder<OutboxDatabase>(name = file.path)
                    .setDriver(BundledSQLiteDriver())
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
            try {
                val outbox = RoomOpOutbox(db.opOutboxDao())
                outbox.enqueue("rename", "new", entityId = "task-1", baseVersion = 3)

                val live = outbox.pending().first()

                assertEquals(listOf("old", "rename"), live.map { if (it.id == "old") it.id else it.type })
                val old = live.first { it.id == "old" }
                assertEquals(2, old.attempts)
                assertEquals("", old.entityId)
                assertEquals(0L, old.baseVersion)
                val fresh = live.first { it.type == "rename" }
                assertEquals("task-1", fresh.entityId)
                assertEquals(3L, fresh.baseVersion)
            } finally {
                db.close()
            }
        }
}
