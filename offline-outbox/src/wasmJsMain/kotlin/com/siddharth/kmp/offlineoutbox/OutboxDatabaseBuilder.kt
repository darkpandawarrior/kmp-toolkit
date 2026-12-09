package com.siddharth.kmp.offlineoutbox

import androidx.room3.Room
import androidx.sqlite.driver.web.WebWorkerSQLiteDriver
import kotlinx.coroutines.Dispatchers

/**
 * The browser build. [driver] talks to a Web Worker that you supply (Room 3 ships no default worker); the
 * database lives in the Origin Private File System under [name].
 */
fun buildOutboxDatabase(
    driver: WebWorkerSQLiteDriver,
    name: String = "offline_outbox.db",
): OutboxDatabase =
    Room
        .databaseBuilder<OutboxDatabase>(name = name)
        .setDriver(driver)
        .setQueryCoroutineContext(Dispatchers.Default)
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
        .build()
