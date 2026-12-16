package dev.outboxdemo.screens

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.outboxdemo.alive.AliveNotifier
import dev.outboxdemo.alive.HqArrival
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Notifications are not pixels, so the screenshot baselines cannot pin them. This does: the three channels,
 * and the offline actions on each kind of notification. It moves into samples/field-ops with the app.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class NotificationParityTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val manager get() = app.getSystemService(NotificationManager::class.java)

    @Test
    fun threeChannelsWithTheirImportance() {
        AliveNotifier.createChannels(app)
        val byId = manager.notificationChannels.associateBy { it.id }
        assertEquals(setOf("new_tasks", "reminders", "sync_problems"), byId.keys)
        assertEquals("New tasks", byId.getValue("new_tasks").name)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, byId.getValue("new_tasks").importance)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, byId.getValue("reminders").importance)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, byId.getValue("sync_problems").importance)
    }

    @Test
    fun hqPushCarriesStartAndSnooze() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        AliveNotifier.createChannels(app)
        assertTrue(AliveNotifier.postHq(app, HqArrival("task-9", "Restock festive gift packs", NOW)))
        val n = shadowOf(manager).getNotification(AliveNotifier.idFor("task-9"))
        assertEquals("New task from HQ", n.extras.getString("android.title"))
        assertEquals(listOf("Start", "Snooze 15 min"), n.actions.map { it.title.toString() })
    }

    @Test
    fun stuckSyncAlertOffersRetryNow() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        AliveNotifier.createChannels(app)
        assertTrue(AliveNotifier.postStuck(app, 3, 2 * 3_600_000L))
        val n = shadowOf(manager).getNotification(AliveNotifier.STUCK_ID)
        assertEquals("Sync problem", n.extras.getString("android.title"))
        assertEquals(listOf("Retry now"), n.actions.map { it.title.toString() })
        assertEquals("sync_problems", n.channelId)
    }
}
