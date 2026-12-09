package dev.outboxdemo

import androidx.work.WorkInfo
import dev.storeops.core.sync.DrainResult
import dev.storeops.core.sync.PullResult
import dev.storeops.core.sync.StopReason
import dev.storeops.core.sync.SyncResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The worker's decision, without Android: success when the outbox drained and the pull worked, retry otherwise.
 * (TestListenableWorkerBuilder needs Robolectric, which is not set up here.)
 */
class SyncWorkerTest {
    private val drained = SyncResult(DrainResult(applied = 2), PullResult(pages = 1))

    @Test
    fun aDrainedOutboxIsSuccess() = runTest { assertEquals(SyncOutcome.SUCCESS, runSyncOnce({ drained }, force = false)) }

    @Test
    fun deadLettersAloneAreNotRetried() =
        runTest { assertEquals(SyncOutcome.SUCCESS, runSyncOnce({ SyncResult(DrainResult(deadLettered = 1), PullResult()) }, false)) }

    @Test
    fun switchedToOfflineIsRetry() = runTest { assertEquals(SyncOutcome.RETRY, runSyncOnce({ null }, force = false)) }

    @Test
    fun aTransientFailureIsRetry() =
        runTest {
            val failed = SyncResult(DrainResult(stopped = StopReason.TransientFailure("offline", 10)), null)
            assertEquals(SyncOutcome.RETRY, runSyncOnce({ failed }, force = false))
        }

    @Test
    fun theEnginesOwnBackoffWindowIsRetry() =
        runTest { assertEquals(SyncOutcome.RETRY, runSyncOnce({ SyncResult(DrainResult(stopped = StopReason.BackingOff(10)), null) }, false)) }

    @Test
    fun aFailedPullIsRetry() =
        runTest { assertEquals(SyncOutcome.RETRY, runSyncOnce({ SyncResult(DrainResult(), PullResult(failure = "timeout")) }, false)) }

    @Test
    fun anExceptionNeverEscapesTheWorker() = runTest { assertEquals(SyncOutcome.RETRY, runSyncOnce({ error("boom") }, false)) }

    @Test
    fun noEngineInTheProcessIsRetry() = runTest { assertEquals(SyncOutcome.RETRY, runSyncOnce(null, false)) }

    @Test
    fun theForceFlagReachesTheEngine() =
        runTest {
            var seen: Boolean? = null
            runSyncOnce({ force -> seen = force; drained }, force = true)
            assertEquals(true, seen)
        }

    @Test
    fun theStatusLineUsesPlainWords() {
        assertEquals("Background sync: sending changes now", backgroundSyncLine(listOf(WorkInfo.State.RUNNING), emptyList()))
        assertEquals("Background sync: scheduled · next run when online", backgroundSyncLine(listOf(WorkInfo.State.ENQUEUED), emptyList()))
        assertEquals(
            "Background sync: scheduled · checks about every 15 minutes when online",
            backgroundSyncLine(listOf(WorkInfo.State.SUCCEEDED), listOf(WorkInfo.State.ENQUEUED)),
        )
        assertEquals("Background sync: not scheduled", backgroundSyncLine(emptyList(), emptyList()))
    }
}
