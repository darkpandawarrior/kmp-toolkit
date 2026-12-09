package dev.outboxdemo

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dev.storeops.core.sync.SyncResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit

/**
 * Schedules sync with WorkManager, so it runs when the app is in the background and when the process was killed
 * (not when the user force-stops the app). The work itself is [SyncWorker].
 *
 * - After a local write: unique work "sync-now", expedited, needs network. APPEND_OR_REPLACE queues one more run
 *   behind a run in progress, so a write made mid-sync is not missed.
 * - Back online or manual "Sync now": same name, REPLACE with force, so a run waiting in backoff does not delay it.
 * - Every 15 minutes: unique periodic "sync-periodic", the backstop when a push is lost.
 */
class SyncScheduler(
    private val work: WorkManager,
    sync: suspend (force: Boolean) -> SyncResult?,
) {
    init {
        SyncRunner.run = sync
        val backstop =
            PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(CONNECTED)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
        work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, backstop)
        syncNow()
    }

    /** Call after any local write. Respects the engine's backoff window. */
    fun onLocalWrite() = enqueue(force = false, ExistingWorkPolicy.APPEND_OR_REPLACE)

    /** Manual "sync now", and the phone coming back online. Ignores the engine's backoff window. */
    fun syncNow() = enqueue(force = true, ExistingWorkPolicy.REPLACE)

    /** Drop the in-process hook when the ViewModel dies. Queued work then asks to retry until the app is open again. */
    fun close() {
        SyncRunner.run = null
    }

    /** What the Activity screen says about background sync. */
    val statusLine: Flow<String> =
        combine(states(ONE_TIME), states(PERIODIC)) { one, periodic -> backgroundSyncLine(one, periodic) }

    private fun states(name: String) = work.getWorkInfosForUniqueWorkFlow(name).map { list -> list.map(WorkInfo::state) }

    private fun enqueue(
        force: Boolean,
        policy: ExistingWorkPolicy,
    ) {
        val request =
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(CONNECTED)
                .setInputData(Data.Builder().putBoolean(SyncWorker.KEY_FORCE, force).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                // Over quota the work still runs, just not as an expedited job.
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
        work.enqueueUniqueWork(ONE_TIME, policy, request)
    }

    private companion object {
        const val ONE_TIME = "sync-now"
        const val PERIODIC = "sync-periodic"
        val CONNECTED = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    }
}
