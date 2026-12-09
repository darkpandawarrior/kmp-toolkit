@file:OptIn(ExperimentalWasmJsInterop::class)

package com.siddharth.kmp.offlineoutbox

import androidx.sqlite.driver.web.WebWorkerSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.w3c.dom.Worker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

private fun sqliteWorker(): Worker = js("""new Worker(new URL("sqlite-wasm-worker/worker.js", import.meta.url))""")

// Real Room 3, real SQLite (sqlite-wasm in a Web Worker), real OPFS. The commonTest fakes cannot say whether
// a row survives a reopen in a browser; this can.
class OutboxWebTest {
    @Test
    fun anOpWrittenInTheBrowserSurvivesClosingAndReopeningTheDatabase() =
        runTest {
            val file = "outbox-web-${Clock.System.now().toEpochMilliseconds()}.db"
            val steps = mutableListOf<String>()
            try {
                // Real time, not the test scheduler's virtual time: the worker answers on the real clock.
                withContext(Dispatchers.Default) {
                    withTimeout(20.seconds) {
                        // One worker for the app's lifetime: the OPFS pool belongs to it.
                        val worker = sqliteWorker()
                        val driver = WebWorkerSQLiteDriver(worker)
                        steps += "worker"
                        val first = buildOutboxDatabase(driver, file)
                        RoomOpOutbox(first.opOutboxDao()).enqueue("rename", "payload", entityId = "task-1", baseVersion = 3)
                        steps += "enqueued"
                        first.close()
                        steps += "closed"

                        val second = buildOutboxDatabase(driver, file)
                        val live = RoomOpOutbox(second.opOutboxDao()).pending().first()
                        steps += "reopened"
                        second.close()
                        worker.terminate() // the OPFS pool is one-per-origin: the next test's worker needs it
                        delay(500)

                        assertEquals(1, live.size)
                        assertEquals("task-1", live.single().entityId)
                        assertEquals(3L, live.single().baseVersion)
                    }
                }
            } catch (e: TimeoutCancellationException) {
                fail("stuck after $steps: $e")
            }
        }

    @Test
    fun anOpSurvivesTerminatingTheWorkerAndStartingANewOne() =
        runTest {
            val file = "outbox-web-restart-${Clock.System.now().toEpochMilliseconds()}.db"
            val steps = mutableListOf<String>()
            try {
                withContext(Dispatchers.Default) {
                    withTimeout(30.seconds) {
                        // The browser's own restart: the worker dies, the OPFS file stays, a new worker installs
                        // the pool again and finds the row.
                        val firstWorker = sqliteWorker()
                        val first = buildOutboxDatabase(WebWorkerSQLiteDriver(firstWorker), file)
                        RoomOpOutbox(first.opOutboxDao()).enqueue("rename", "payload", entityId = "task-9", baseVersion = 7)
                        first.close()
                        firstWorker.terminate()
                        steps += "first worker terminated"
                        delay(500) // the browser releases the pool's file handles asynchronously

                        val secondWorker = sqliteWorker()
                        val second = buildOutboxDatabase(WebWorkerSQLiteDriver(secondWorker), file)
                        val live = RoomOpOutbox(second.opOutboxDao()).pending().first()
                        steps += "reopened"
                        second.close()
                        secondWorker.terminate()
                        delay(500)

                        assertEquals("task-9", live.single().entityId)
                        assertEquals(7L, live.single().baseVersion)
                    }
                }
            } catch (e: TimeoutCancellationException) {
                fail("stuck after $steps: $e")
            }
        }
}
