package dev.outboxdemo

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkInfo
import androidx.work.WorkerParameters
import dev.storeops.core.sync.StopReason
import dev.storeops.core.sync.SyncResult
import kotlinx.coroutines.CancellationException

/**
 * How the worker reaches the engine without a DI framework. The engine, the database and the fake server all
 * live in [DemoViewModel], so the ViewModel registers one sync lambda here and clears it when it dies.
 * The lambda returns null when it cannot run right now (phone switched to Offline).
 *
 * ponytail: ceiling. In a cold process started by WorkManager nothing is registered, so the worker asks to
 * retry. A production app builds the engine in Application, where a cold worker finds it.
 */
object SyncRunner {
    @Volatile
    var run: (suspend (force: Boolean) -> SyncResult?)? = null
}

enum class SyncOutcome { SUCCESS, RETRY }

/** True when the server was healthy: nothing paused the push and the pull did not fail. Dead letters are not retried. */
fun SyncResult.isHealthy(): Boolean =
    when (drain.stopped) {
        is StopReason.BackingOff, is StopReason.TransientFailure -> false
        null -> pull?.failure == null
    }

/** The whole worker decision, kept free of Android types so it is unit tested on the JVM. Never throws except to cancel. */
suspend fun runSyncOnce(
    runner: (suspend (force: Boolean) -> SyncResult?)?,
    force: Boolean,
): SyncOutcome {
    if (runner == null) return SyncOutcome.RETRY
    return try {
        if (runner(force)?.isHealthy() == true) SyncOutcome.SUCCESS else SyncOutcome.RETRY
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        SyncOutcome.RETRY
    }
}

class SyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        when (runSyncOnce(SyncRunner.run, inputData.getBoolean(KEY_FORCE, false))) {
            SyncOutcome.SUCCESS -> Result.success()
            SyncOutcome.RETRY -> Result.retry()
        }

    /** Only used below Android 12, where expedited work runs as a short foreground service. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Background sync", NotificationManager.IMPORTANCE_LOW))
        val notification =
            NotificationCompat
                .Builder(applicationContext, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("Sending your changes")
                .setOngoing(true)
                .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_FORCE = "force"
        private const val CHANNEL = "sync"
        private const val NOTIFICATION_ID = 41
    }
}

/** The one line on the Activity screen. Plain words, no raw state names. */
fun backgroundSyncLine(
    oneTime: List<WorkInfo.State>,
    periodic: List<WorkInfo.State>,
): String =
    when {
        WorkInfo.State.RUNNING in oneTime -> "Background sync: sending changes now"
        oneTime.any { it == WorkInfo.State.ENQUEUED || it == WorkInfo.State.BLOCKED } ->
            "Background sync: scheduled · next run when online"
        periodic.any { it == WorkInfo.State.ENQUEUED || it == WorkInfo.State.RUNNING } ->
            "Background sync: scheduled · checks about every 15 minutes when online"
        else -> "Background sync: not scheduled"
    }
