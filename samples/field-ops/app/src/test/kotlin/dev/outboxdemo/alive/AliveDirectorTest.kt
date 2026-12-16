package dev.outboxdemo.alive

import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.sync.Clock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AliveDirectorTest {
    private val clock = Clock { 1_000_000_000L }
    private val online = MutableStateFlow(true)
    private val server = FakeStoreServer(clock, seedDayStart = { it - 9 * AliveDirector.HOUR })
    private var syncs = 0
    private val notified = ArrayList<HqArrival>()
    private val director = AliveDirector(server, online, { syncs++ }, { emptySet() }, now = { 5_000L }, notify = { notified += it })

    /** What the phone would hold after a pull: a copy of every server task. */
    private suspend fun phoneAfterPull(): List<StoreTask> = server.allTasks()

    @Test
    fun hqTaskIsHighPriorityDueInTwoHoursAndArrivesOnlyThroughThePull() =
        runBlocking {
            val before = phoneAfterPull()
            director.onTasks(before)
            val id = director.sendHqTask()
            val task = server.task(id)!!
            assertEquals(Priority.HIGH, task.priority)
            assertEquals(5_000L + 2 * AliveDirector.HOUR, task.dueAt)
            assertEquals(1, syncs)
            // Not pulled yet: no banner, no notification.
            director.onTasks(before)
            assertNull(director.hqBanner.value)
            assertTrue(notified.isEmpty())
            director.onTasks(phoneAfterPull())
            assertEquals(id, director.hqBanner.value?.taskId)
            assertEquals(1, notified.size)
            // The same list again does not notify twice.
            director.onTasks(phoneAfterPull())
            assertEquals(1, notified.size)
        }

    @Test
    fun hqTaskWhileOfflineWaitsOnTheServerAndDoesNotAskForASync() =
        runBlocking {
            online.value = false
            director.sendHqTask()
            assertEquals(0, syncs)
            assertNotNull(server.task("hq-1"))
        }

    @Test
    fun coworkerStartsPhotosThenCompletesOneTask() =
        runBlocking {
            val seedPhone = phoneAfterPull()
            director.onTasks(seedPhone)
            assertTrue(director.coworkerStep())
            val id = server.allTasks().single { it.status == TaskStatus.IN_PROGRESS }.id
            assertTrue(director.coworkerStep())
            assertTrue(director.coworkerStep())
            assertEquals(TaskStatus.SUBMITTED, server.task(id)!!.status)
            assertEquals(1, server.allEvidence().size)
            assertEquals(3, syncs)
            // The phone has not pulled: the strip stays empty.
            director.onTasks(seedPhone)
            assertTrue(director.feed.value.isEmpty())
            director.onTasks(phoneAfterPull())
            val lines = director.feed.value.map { it.text }
            assertEquals(3, lines.size)
            assertTrue(lines[0].contains("completed"))
            assertTrue(lines[2].contains("started"))
        }

    @Test
    fun whileOfflineTheServerKeepsChangingAndTheBurstArrivesOnReconnect() =
        runBlocking {
            val seedPhone = phoneAfterPull()
            director.onTasks(seedPhone)
            online.value = false
            server.setOnline(false)
            repeat(3) { assertTrue(director.coworkerStep()) }
            assertEquals(0, syncs)
            assertFalse("server link is set back to what the phone says", server.isOnline())
            director.onTasks(seedPhone)
            assertTrue(director.feed.value.isEmpty())
            online.value = true
            server.setOnline(true)
            director.onTasks(phoneAfterPull())
            assertEquals(3, director.feed.value.size)
        }

    @Test
    fun coworkerLeavesTasksThePersonTouchedAlone() =
        runBlocking {
            val all = server.allTasks().map { it.id }.toSet()
            val d = AliveDirector(server, online, {}, { all }, now = { 5_000L })
            assertFalse(d.coworkerStep())
        }

    @Test
    fun aTaskDisappearingMeansResetAndClearsWhatWasInFlight() =
        runBlocking {
            director.onTasks(phoneAfterPull())
            director.coworkerStep()
            director.onTasks(phoneAfterPull())
            assertEquals(1, director.feed.value.size)
            director.onTasks(phoneAfterPull().drop(1))
            assertTrue(director.feed.value.isEmpty())
        }

    @Test
    fun agoTextIsPlain() {
        assertEquals("just now", agoText(30_000))
        assertEquals("2 min ago", agoText(130_000))
        assertEquals("1 h ago", agoText(3_700_000))
    }

    // ---- Notifications: reminders, actions, stuck sync ----

    private val reminders = ArrayList<Pair<String, Long>>()
    private val cancelled = ArrayList<String>()
    private val stuck = ArrayList<Pair<Int, Long>>()
    private var pendingTimes = emptyList<Long>()
    private var started = ArrayList<String>()
    private val phone = MutableStateFlow<List<StoreTask>>(emptyList())

    private fun rich() =
        AliveDirector(
            server, online, { syncs++ }, { emptySet() }, now = { 5_000L },
            startTask = { id ->
                started += id
                phone.value = phone.value.map { if (it.id == id) it.copy(status = TaskStatus.IN_PROGRESS, version = it.version + 1) else it }
                d2.onTasks(phone.value)
                true
            },
            scheduleReminder = { t, delay -> reminders += t.id to delay },
            cancelReminder = { cancelled += it },
            pendingOpTimes = { pendingTimes },
            notifyStuck = { n, age -> stuck += n to age },
        )

    private lateinit var d2: AliveDirector

    private fun task(id: String, due: Long, status: TaskStatus = TaskStatus.ASSIGNED) =
        StoreTask(id, "s", dev.storeops.core.domain.TaskKind.SHELF_COUNT, "Count laundry detergent", "Aisle 3", Priority.MEDIUM, due, "Asia/Kolkata", status, 1, "Asha K.", emptyList())

    @Test
    fun reminderIsScheduledThirtyMinutesBeforeDueOnceAndCancelledWhenDone() {
        d2 = rich()
        val t = task("t1", 5_000L + 2 * AliveDirector.HOUR)
        d2.onTasks(listOf(t))
        d2.onTasks(listOf(t))
        assertEquals(listOf("t1" to 90 * 60_000L), reminders)
        d2.onTasks(listOf(t.copy(status = TaskStatus.SUBMITTED)))
        assertEquals(listOf("t1"), cancelled)
    }

    @Test
    fun noReminderWhenTheThirtyMinuteMarkHasPassed() {
        d2 = rich()
        d2.onTasks(listOf(task("t1", 5_000L + 10 * 60_000L)))
        assertTrue(reminders.isEmpty())
    }

    @Test
    fun remindInOneMinuteUsesTheMostUrgentOpenTask() {
        d2 = rich()
        d2.onTasks(listOf(task("late", 9_000_000L), task("early", 8_000_000L), task("done", 1_000L, TaskStatus.SUBMITTED)))
        reminders.clear()
        assertEquals("early", d2.remindInOneMinute()?.id)
        assertEquals(listOf("early" to 60_000L), reminders)
    }

    @Test
    fun startActionWritesThroughTheLocalPathAndWorksOffline() =
        runBlocking {
            online.value = false
            d2 = rich()
            phone.value = listOf(task("t1", 9_000_000L))
            d2.onTasks(phone.value)
            val r = d2.startFromNotification("t1")
            assertEquals(AliveDirector.StartOutcome.Started("Count laundry detergent"), r)
            assertEquals(listOf("t1"), started)
            assertEquals(0, syncs)
            // Second tap: already started, no second write.
            assertEquals(AliveDirector.StartOutcome.AlreadyStarted("Count laundry detergent"), d2.startFromNotification("t1"))
            assertEquals(1, started.size)
            assertEquals(AliveDirector.StartOutcome.Unavailable, d2.startFromNotification("nope"))
        }

    @Test
    fun snoozeSchedulesFifteenMinutes() {
        d2 = rich()
        d2.onTasks(listOf(task("t1", 9_000_000L)))
        reminders.clear()
        assertEquals(5_000L + 15 * 60_000L, d2.snooze("t1"))
        assertEquals(listOf("t1" to 15 * 60_000L), reminders)
        assertNull(d2.snooze("nope"))
    }

    @Test
    fun stuckAlertFiresOnceAfterTwoHoursAndRearmsWhenTheQueueEmpties() {
        d2 = rich()
        pendingTimes = listOf(5_000L - 2 * AliveDirector.HOUR, 4_000L)
        assertTrue(d2.checkStuck())
        assertFalse(d2.checkStuck())
        assertEquals(listOf(2 to 2 * AliveDirector.HOUR), stuck)
        pendingTimes = emptyList()
        assertFalse(d2.checkStuck())
        pendingTimes = listOf(5_000L - 3 * AliveDirector.HOUR)
        assertTrue(d2.checkStuck())
    }

    @Test
    fun youngPendingOpsDoNotAlertButTheDemoButtonForcesIt() {
        d2 = rich()
        pendingTimes = listOf(4_000L)
        assertFalse(d2.checkStuck())
        d2.simulateStuckSync()
        assertEquals(listOf(1 to 2 * AliveDirector.HOUR), stuck)
        d2.retryNow()
        assertEquals(1, syncs)
    }

    @Test
    fun plainWords() {
        assertEquals("is due in 30 min", dueText(1_800_000L, 0))
        assertEquals("is due in 2 h", dueText(7_200_000L, 0))
        assertEquals("is overdue", dueText(0, 10))
        assertEquals("3 changes haven't reached HQ for 2 h", stuckText(3, 2 * AliveDirector.HOUR))
        assertEquals("1 change hasn't reached HQ for 5 min", stuckText(1, 300_000))
    }
}
