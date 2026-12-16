package com.siddharth.kmp.offlineoutbox

import androidx.room3.ConstructedBy
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection

// A Room @Database is closed — a library cannot splice its @Dao/@Entity into a host app's own
// @Database. So this module ships its OWN tiny database and its own per-platform builder (own .db
// file); a consumer runs this ALONGSIDE its own database, never inside it. Two independent outbox
// shapes live here: SubmitDraftEntity (keyed draft store) and OpOutboxEntity (FIFO operation log).
@Database(
    entities = [SubmitDraftEntity::class, OpOutboxEntity::class],
    version = 3,
    exportSchema = false,
)
@ConstructedBy(OutboxDatabaseConstructor::class)
abstract class OutboxDatabase : RoomDatabase() {
    abstract fun submitDraftDao(): StandaloneSubmitDraftDao

    abstract fun opOutboxDao(): StandaloneOpOutboxDao
}

// v2 adds the op_outbox table (the operation-log outbox shape). Additive — leaves submit_drafts
// untouched. Registered on every platform builder via addMigrations; never fallbackToDestructive.
val MIGRATION_1_2: Migration =
    object : Migration(1, 2) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.runSql(
                "CREATE TABLE IF NOT EXISTS `op_outbox` (" +
                    "`seq` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`id` TEXT NOT NULL, " +
                    "`type` TEXT NOT NULL, " +
                    "`payload` TEXT NOT NULL, " +
                    "`attempts` INTEGER NOT NULL, " +
                    "`status` TEXT NOT NULL, " +
                    "`lastError` TEXT, " +
                    "`createdAtMs` INTEGER NOT NULL)",
            )
        }
    }

// v3 adds entityId and baseVersion to op_outbox. Additive: existing rows get the column defaults ('' and 0),
// which is exactly what a v2 op meant (no entity, no version check).
val MIGRATION_2_3: Migration =
    object : Migration(2, 3) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.runSql("ALTER TABLE `op_outbox` ADD COLUMN `entityId` TEXT NOT NULL DEFAULT ''")
            connection.runSql("ALTER TABLE `op_outbox` ADD COLUMN `baseVersion` INTEGER NOT NULL DEFAULT 0")
        }
    }

@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object OutboxDatabaseConstructor : RoomDatabaseConstructor<OutboxDatabase> {
    override fun initialize(): OutboxDatabase
}
