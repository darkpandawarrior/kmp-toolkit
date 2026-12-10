package com.siddharth.kmp.offlineoutbox.testing

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.siddharth.kmp.offlineoutbox.OpOutboxDao
import com.siddharth.kmp.offlineoutbox.OutboxDatabase
import com.siddharth.kmp.offlineoutbox.SubmitDraftDao
import java.io.File

// The same contract the fakes pass, against the real Room 3 DAOs on real SQLite (the bundled driver, the one
// the module ships). A fake that disagreed with a query would pass its own tests and still mislead an app's.
private fun openDatabase(): Pair<OutboxDatabase, File> {
    val file = File.createTempFile("outbox-contract-", ".db").also { it.deleteOnExit() }
    val db =
        Room
            .databaseBuilder<OutboxDatabase>(name = file.path)
            .setDriver(BundledSQLiteDriver())
            .build()
    return db to file
}

class RoomOpOutboxDaoContractTest : OpOutboxDaoContract() {
    private var open: Pair<OutboxDatabase, File>? = null

    override fun newDao(): OpOutboxDao = openDatabase().also { open = it }.first.opOutboxDao()

    override fun close() {
        open?.let { (db, file) ->
            db.close()
            file.delete()
        }
    }
}

class RoomSubmitDraftDaoContractTest : SubmitDraftDaoContract() {
    private var open: Pair<OutboxDatabase, File>? = null

    override fun newDao(): SubmitDraftDao = openDatabase().also { open = it }.first.submitDraftDao()

    override fun close() {
        open?.let { (db, file) ->
            db.close()
            file.delete()
        }
    }
}
