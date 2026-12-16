package dev.outboxdemo.alive

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.storeops.core.domain.StoreTask
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Local reminders on WorkManager with a delay. No exact alarms, so no permission. No network needed, so they fire offline. */
object AliveReminders {
    private const val TAG = "alive-remind"

    private fun name(taskId: String) = "alive-remind-$taskId"

    fun schedule(context: Context, task: StoreTask, delayMillis: Long) {
        val req =
            OneTimeWorkRequestBuilder<AliveReminderWorker>()
                .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf("id" to task.id, "title" to task.title, "loc" to task.location, "due" to task.dueAt))
                .addTag(TAG)
                .build()
        WorkManager.getInstance(context).enqueueUniqueWork(name(task.id), ExistingWorkPolicy.REPLACE, req)
    }

    fun cancel(context: Context, taskId: String) {
        WorkManager.getInstance(context).cancelUniqueWork(name(taskId))
    }

    fun cancelAll(context: Context) {
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG)
    }
}

class AliveReminderWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString("id") ?: return Result.success()
        // A task finished since the reminder was set needs no reminder. Unknown to a fresh process: remind anyway.
        val alive = Alive.current
        if (alive != null && alive.latestTasks.isNotEmpty() && !alive.isOpenTask(id)) return Result.success()
        AliveNotifier.postReminder(applicationContext, id, inputData.getString("title").orEmpty(), inputData.getString("loc").orEmpty(), inputData.getLong("due", 0L))
        return Result.success()
    }
}

/**
 * Handles Start, Snooze and Retry from a notification, with no screen and no network. Registered at runtime by [Alive]
 * (so no manifest entry): it lives as long as the demo process, which also holds the in-memory demo server.
 */
class AliveActionReceiver(
    private val app: Context,
) : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getStringExtra(AliveNotifier.EXTRA_TASK)
        val channel = intent.getStringExtra(AliveNotifier.EXTRA_CHANNEL) ?: AliveNotifier.CH_REMINDERS
        val id = if (taskId != null) AliveNotifier.idFor(taskId) else AliveNotifier.STUCK_ID
        val alive = Alive.current
        val pending = goAsync()
        val ran =
            alive?.launch {
                try {
                    val text =
                        when (intent.action) {
                            AliveNotifier.ACTION_START ->
                                when (val r = alive.startFromNotification(taskId.orEmpty())) {
                                    is AliveDirector.StartOutcome.Started -> "Started: ${r.title}. Saved on this phone, sends when online."
                                    is AliveDirector.StartOutcome.AlreadyStarted -> "${r.title} is already started"
                                    AliveDirector.StartOutcome.Unavailable -> "Couldn't start it. Open the app to continue."
                                }
                            AliveNotifier.ACTION_SNOOZE ->
                                alive.snooze(taskId.orEmpty())?.let { "Snoozed. We'll remind you at ${SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(it))}" }
                                    ?: "Couldn't snooze it. Open the app to continue."
                            AliveNotifier.ACTION_RETRY ->
                                if (alive.retryNow()) "Retrying now. Changes send as soon as HQ answers." else "Still offline. We'll send them when you're back online."
                            else -> return@launch
                        }
                    AliveNotifier.result(app, id, channel, text)
                } finally {
                    pending.finish()
                }
            } == true
        if (!ran) {
            AliveNotifier.result(app, id, channel, "Open the app to continue.")
            pending.finish()
        }
    }
}
