package dev.outboxdemo.alive

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.outboxdemo.MainActivity

/**
 * Every notification the demo posts. Three channels, made once at app start. Task notifications carry two offline
 * actions (Start, Snooze 15 min) handled by [AliveActionReceiver], and a tap opens that task.
 */
object AliveNotifier {
    const val EXTRA_TASK = "alive.openTask"
    const val EXTRA_SCREEN = "alive.openScreen"
    const val SCREEN_ACTIVITY = "activity"
    const val EXTRA_CHANNEL = "alive.channel"
    const val ACTION_START = "dev.outboxdemo.alive.START"
    const val ACTION_SNOOZE = "dev.outboxdemo.alive.SNOOZE"
    const val ACTION_RETRY = "dev.outboxdemo.alive.RETRY"

    const val CH_TASKS = "new_tasks"
    const val CH_REMINDERS = "reminders"
    const val CH_SYNC = "sync_problems"
    private const val GROUP = "alive.tasks"
    private const val SUMMARY_ID = 7000
    const val STUCK_ID = 7001

    private val activeTasks = LinkedHashMap<Int, String>()

    fun idFor(taskId: String) = taskId.hashCode()

    /** Created once at app start. Creating a channel again is a no-op. */
    fun createChannels(context: Context) {
        val m = context.getSystemService(NotificationManager::class.java) ?: return
        m.createNotificationChannel(NotificationChannel(CH_TASKS, "New tasks", NotificationManager.IMPORTANCE_HIGH))
        m.createNotificationChannel(NotificationChannel(CH_REMINDERS, "Reminders", NotificationManager.IMPORTANCE_DEFAULT))
        m.createNotificationChannel(NotificationChannel(CH_SYNC, "Sync problems", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun allowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun open(context: Context, code: Int, extra: (Intent) -> Unit): PendingIntent {
        // Single top, so the running activity gets the tap through onNewIntent and keeps its phone database.
        val i = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP).also(extra)
        return PendingIntent.getActivity(context, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun action(context: Context, action: String, taskId: String?, channel: String, code: Int): PendingIntent {
        val i = Intent(action).setPackage(context.packageName).putExtra(EXTRA_TASK, taskId).putExtra(EXTRA_CHANNEL, channel)
        return PendingIntent.getBroadcast(context, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    @SuppressLint("MissingPermission")
    private fun post(context: Context, id: Int, n: android.app.Notification): Boolean =
        try {
            NotificationManagerCompat.from(context).notify(id, n)
            true
        } catch (e: SecurityException) {
            false
        }

    /** The HQ push. True when posted; false when the person denied notifications (the in-app banner still shows). */
    fun postHq(context: Context, arrival: HqArrival): Boolean = postTask(context, CH_TASKS, arrival.taskId, "New task from HQ", arrival.title)

    /** "Count laundry detergent is due in 30 min · Aisle 3". */
    fun postReminder(context: Context, taskId: String, title: String, location: String, dueAt: Long): Boolean =
        postTask(context, CH_REMINDERS, taskId, "Reminder", "$title ${dueText(dueAt, System.currentTimeMillis())} · $location")

    private fun postTask(context: Context, channel: String, taskId: String, heading: String, text: String): Boolean {
        if (!allowed(context)) return false
        val id = idFor(taskId)
        val n =
            NotificationCompat.Builder(context, channel)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(heading)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(if (channel == CH_TASKS) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setGroup(GROUP)
                .setContentIntent(open(context, id) { it.putExtra(EXTRA_TASK, taskId) })
                .addAction(0, "Start", action(context, ACTION_START, taskId, channel, id))
                .addAction(0, "Snooze 15 min", action(context, ACTION_SNOOZE, taskId, channel, id + 1))
                .build()
        val ok = post(context, id, n)
        if (ok) {
            synchronized(activeTasks) { activeTasks[id] = text }
            refreshSummary(context)
        }
        return ok
    }

    /** With two or more task notifications up, one summary groups them. */
    private fun refreshSummary(context: Context) {
        val lines = synchronized(activeTasks) { activeTasks.values.toList() }
        val compat = NotificationManagerCompat.from(context)
        if (lines.size < 2) {
            compat.cancel(SUMMARY_ID)
            return
        }
        val style = NotificationCompat.InboxStyle().also { s -> lines.forEach(s::addLine) }
        post(
            context, SUMMARY_ID,
            NotificationCompat.Builder(context, CH_TASKS)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("${lines.size} tasks need you")
                .setStyle(style)
                .setGroup(GROUP)
                .setGroupSummary(true)
                .setAutoCancel(true)
                .setContentIntent(open(context, SUMMARY_ID) { })
                .build(),
        )
    }

    /** "3 changes haven't reached HQ for 2 h", on Sync problems, with Retry now. A tap opens the Activity screen. */
    fun postStuck(context: Context, count: Int, ageMillis: Long): Boolean {
        if (!allowed(context)) return false
        val n =
            NotificationCompat.Builder(context, CH_SYNC)
                .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
                .setContentTitle("Sync problem")
                .setContentText(stuckText(count, ageMillis))
                .setAutoCancel(true)
                .setContentIntent(open(context, STUCK_ID) { it.putExtra(EXTRA_SCREEN, SCREEN_ACTIVITY) })
                .addAction(0, "Retry now", action(context, ACTION_RETRY, null, CH_SYNC, STUCK_ID))
                .build()
        return post(context, STUCK_ID, n)
    }

    /** Replaces a notification with its result, and lets it go after a few seconds. Leaves the group. */
    fun result(context: Context, id: Int, channel: String, text: String) {
        synchronized(activeTasks) { activeTasks.remove(id) }
        val n =
            NotificationCompat.Builder(context, channel)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(text)
                .setOnlyAlertOnce(true)
                .setTimeoutAfter(5_000)
                .setAutoCancel(true)
                .build()
        if (allowed(context)) post(context, id, n)
        refreshSummary(context)
    }

    /** Shared-phone hygiene: the next person must not see the last person's notifications. To be called on handover. */
    fun clearNotificationsForUser(context: Context) {
        NotificationManagerCompat.from(context).cancelAll()
        synchronized(activeTasks) { activeTasks.clear() }
        AliveReminders.cancelAll(context)
    }
}

fun clearNotificationsForUser(context: Context) = AliveNotifier.clearNotificationsForUser(context)
