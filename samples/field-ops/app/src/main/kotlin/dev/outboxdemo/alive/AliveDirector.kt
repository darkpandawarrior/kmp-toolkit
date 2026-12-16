package dev.outboxdemo.alive

import dev.storeops.core.domain.Evidence
import dev.storeops.core.domain.EvidenceItem
import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.domain.UploadState
import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.sync.Op
import dev.storeops.core.sync.OpKind
import dev.storeops.core.sync.OpPayloads
import dev.storeops.core.sync.OpResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

/** One line of the "Store is busy" strip. */
data class FeedLine(val id: String, val text: String, val at: Long)

/** A task HQ pushed, after it landed on the phone through a normal pull. */
data class HqArrival(val taskId: String, val title: String, val dueAt: Long)

private data class PendingFeed(val taskId: String, val minVersion: Long, val text: String, val at: Long)

/**
 * Makes the demo world move without the user touching anything. SIMULATED: a timer on the phone drives the
 * in-process fake server (see DEMO_NOTES.md). Everything the phone shows still arrives through its normal pull:
 * a line is shown only once the phone holds the newer task version.
 */
class AliveDirector(
    private val server: FakeStoreServer,
    val online: StateFlow<Boolean>,
    private val syncNow: () -> Unit,
    private val touchedByUser: () -> Set<String>,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val notify: (HqArrival) -> Unit = {},
    private val nextInterval: () -> Long = { Random.nextLong(35_000, 60_001) },
    private val hqDelayMillis: Long = 25_000,
    /** Starts the task through the phone's own repository path. True when the task was found and the write began. */
    private val startTask: (String) -> Boolean = { false },
    private val scheduleReminder: (StoreTask, Long) -> Unit = { _, _ -> },
    private val cancelReminder: (String) -> Unit = {},
    /** createdAt of every op still waiting to be sent. */
    private val pendingOpTimes: () -> List<Long> = { emptyList() },
    private val notifyStuck: (count: Int, ageMillis: Long) -> Unit = { _, _ -> },
    private val stuckAfterMillis: Long = 2 * HOUR,
) {
    /** Newest first. */
    val feed = MutableStateFlow<List<FeedLine>>(emptyList())

    /** The latest HQ task, until the person opens or dismisses it. */
    val hqBanner = MutableStateFlow<HqArrival?>(null)

    /** A task the person asked to open from the notification. Today screen consumes it. */
    val openRequest = MutableStateFlow<String?>(null)

    /** Ids on the phone right now. The Today screen uses it to ignore a stale notification tap. */
    val knownIds = MutableStateFlow<Set<String>>(emptySet())

    /** A sync-problem notification tap asks for the Activity screen. */
    val openSyncRequest = MutableStateFlow(false)

    private var scope: CoroutineScope? = null
    private var job: Job? = null
    private val pendingFeed = ArrayList<PendingFeed>()
    private val pendingHq = LinkedHashMap<String, HqArrival>()
    private var hqCount = 0
    private var opCount = 0
    private var autoHqSent = false
    private var seenIds = emptySet<String>()
    private val scheduledReminders = HashMap<String, Long>()
    private var stuckAlerted = false

    /** The tasks the phone holds, as of the last pull. */
    @Volatile
    var latestTasks: List<StoreTask> = emptyList()
        private set

    // The coworker's current job: which task, and which step is next (0 start, 1 photo, 2 complete).
    private var currentTask: String? = null
    private var step = 0

    fun start(
        scope: CoroutineScope,
        tasks: StateFlow<List<StoreTask>>,
    ) {
        this.scope = scope
        job =
            scope.launch {
                launch { tasks.collect { onTasks(it) } }
                launch {
                    delay(hqDelayMillis)
                    online.first { it }
                    if (!autoHqSent) {
                        autoHqSent = true
                        sendHqTask()
                    }
                }
                launch {
                    while (isActive) {
                        delay(nextInterval())
                        coworkerStep()
                    }
                }
                launch {
                    while (isActive) {
                        delay(60_000)
                        checkStuck()
                    }
                }
            }
    }

    /** Runs [block] on the director's scope. The notification action receiver uses it. */
    fun launch(block: suspend CoroutineScope.() -> Unit): Boolean = scope?.launch(block = block) != null

    fun isOpenTask(id: String): Boolean = latestTasks.firstOrNull { it.id == id }?.status in OPEN

    fun stop() {
        job?.cancel()
    }

    /** The "Send a task from HQ" button. Works offline too: the task waits on the server until the phone reconnects. */
    fun sendHqTaskNow() {
        scope?.launch { sendHqTask() }
    }

    fun dismissBanner() {
        hqBanner.value = null
    }

    fun requestOpen(taskId: String?) {
        openRequest.value = taskId
    }

    /** Creates a High-priority task on the server and asks the phone to pull. Returns the new task id. */
    suspend fun sendHqTask(): String {
        val n = ++hqCount
        val (title, place) = HQ_TASKS[(n - 1) % HQ_TASKS.size]
        val due = now() + 2 * HOUR
        val id = "hq-$n"
        val task =
            StoreTask(
                id = id, storeId = server.storeId, kind = TaskKind.PROMO_SETUP, title = title, location = place,
                priority = Priority.HIGH, dueAt = due, dueTimeZone = "Asia/Kolkata", status = TaskStatus.ASSIGNED,
                version = 1, assignee = "Asha K.",
                steps = listOf("Collect the display kit", "Build the display", "Photo of the finished display"),
            )
        pendingHq[id] = HqArrival(id, title, due)
        server.addTask(task)
        if (online.value) syncNow()
        return id
    }

    /** Called with every new list of tasks the phone holds. Shows what has really arrived. */
    fun onTasks(tasks: List<StoreTask>) {
        val ids = tasks.map { it.id }.toSet()
        // A task that was here and is gone means a reset (or a removal). Forget everything in flight.
        if (seenIds.any { it !in ids }) {
            feed.value = emptyList()
            hqBanner.value = null
            pendingFeed.clear()
            pendingHq.clear()
            currentTask = null
            step = 0
            scheduledReminders.keys.forEach(cancelReminder)
            scheduledReminders.clear()
            stuckAlerted = false
        }
        seenIds = ids
        latestTasks = tasks
        scheduleDueSoonReminders(tasks)
        knownIds.value = ids
        val versions = tasks.associate { it.id to it.version }

        val ready = pendingFeed.filter { (versions[it.taskId] ?: 0L) >= it.minVersion }
        if (ready.isNotEmpty()) {
            pendingFeed.removeAll(ready.toSet())
            feed.value = (ready.reversed().map { FeedLine("${it.taskId}-${it.at}-${it.text.hashCode()}", it.text, it.at) } + feed.value).take(20)
        }
        pendingHq.keys.filter { it in ids }.forEach { id ->
            val arrival = pendingHq.remove(id) ?: return@forEach
            hqBanner.value = arrival
            notify(arrival)
        }
    }

    /** A local reminder 30 min before each open task is due. Cancelled when the task is done. Same due time: left alone. */
    private fun scheduleDueSoonReminders(tasks: List<StoreTask>) {
        val t = now()
        for (task in tasks) {
            val fireIn = task.dueAt - REMIND_BEFORE - t
            if (task.status in OPEN && fireIn > 0) {
                if (scheduledReminders[task.id] != task.dueAt) {
                    scheduledReminders[task.id] = task.dueAt
                    scheduleReminder(task, fireIn)
                }
            } else if (scheduledReminders.remove(task.id) != null) {
                cancelReminder(task.id)
            }
        }
    }

    /** Demo button: a reminder for the most urgent open task in one minute, so it fires during the demo. */
    fun remindInOneMinute(): StoreTask? {
        val task = latestTasks.filter { it.status in OPEN }.minWithOrNull(compareBy<StoreTask> { it.priority.rank }.thenBy { it.dueAt }) ?: return null
        scheduleReminder(task, 60_000)
        return task
    }

    sealed interface StartOutcome {
        data class Started(val title: String) : StartOutcome
        data class AlreadyStarted(val title: String) : StartOutcome
        data object Unavailable : StartOutcome
    }

    /** The notification "Start" action: the same local write and outbox op as the Start button. Needs no network. */
    suspend fun startFromNotification(taskId: String): StartOutcome {
        val task = latestTasks.firstOrNull { it.id == taskId } ?: return StartOutcome.Unavailable
        if (task.status == TaskStatus.IN_PROGRESS) return StartOutcome.AlreadyStarted(task.title)
        if (task.status != TaskStatus.ASSIGNED || !startTask(taskId)) return StartOutcome.Unavailable
        repeat(30) {
            if (latestTasks.any { it.id == taskId && it.status == TaskStatus.IN_PROGRESS }) return StartOutcome.Started(task.title)
            delay(100)
        }
        return StartOutcome.Unavailable
    }

    /** The notification "Snooze 15 min" action: another local reminder. Returns when it will fire, or null if the task is gone. */
    fun snooze(taskId: String): Long? {
        val task = latestTasks.firstOrNull { it.id == taskId } ?: return null
        scheduleReminder(task, SNOOZE)
        return now() + SNOOZE
    }

    /** The "Retry now" action. True when the phone is online and the sync was asked for. */
    fun retryNow(): Boolean {
        stuckAlerted = false
        if (online.value) syncNow()
        return online.value
    }

    /** Alerts once when the oldest waiting op is older than the threshold. [forced] is the demo button. */
    fun checkStuck(forced: Boolean = false): Boolean {
        val times = pendingOpTimes()
        val age = if (times.isEmpty()) 0L else now() - times.min()
        val stuck = forced || (times.isNotEmpty() && age >= stuckAfterMillis)
        if (!stuck) {
            stuckAlerted = false
            return false
        }
        if (stuckAlerted && !forced) return false
        stuckAlerted = true
        // Forced with nothing waiting: the count (3) and the 2 h age are simulated.
        notifyStuck(if (times.isEmpty()) 3 else times.size, if (forced) maxOf(age, stuckAfterMillis) else age)
        return true
    }

    fun simulateStuckSync() {
        checkStuck(forced = true)
    }

    /** One coworker move on the server: start, then photo, then complete, on a task the person has not touched. */
    suspend fun coworkerStep(): Boolean {
        val who = WHO[opCount % WHO.size]
        val task =
            currentTask?.let { server.task(it) }
                ?: server.allTasks()
                    .filter { it.status == TaskStatus.ASSIGNED && !it.id.startsWith("hq-") && it.id !in touchedByUser() }
                    .maxByOrNull { it.priority.rank }
                    ?.also { currentTask = it.id; step = 0 }
                ?: return false
        val text: String
        val minVersion: Long
        when (step) {
            0 -> {
                val r = send(op(task.id, OpKind.TRANSITION, task.version, OpPayloads.transition(TaskStatus.IN_PROGRESS))) ?: return false
                text = "$who started ${task.title}"
                minVersion = (r as? OpResult.Applied)?.newVersion ?: return reset()
            }
            1 -> {
                val item = EvidenceItem("alive-ev-${++opCount}", task.id, "$who-phone".lowercase(), now(), Evidence.Photo("alive-${opCount}", "0".repeat(64), 180_000, UploadState.UPLOADED))
                send(op(task.id, OpKind.ADD_PHOTO, task.version, OpPayloads.encodeEvidence(item))) ?: return false
                text = "$who added a photo to ${task.title}"
                minVersion = task.version
            }
            else -> {
                val r = send(op(task.id, OpKind.TRANSITION, task.version, OpPayloads.transition(TaskStatus.SUBMITTED))) ?: return false
                text = "$who completed ${task.title}"
                minVersion = (r as? OpResult.Applied)?.newVersion ?: return reset()
            }
        }
        opCount++
        pendingFeed += PendingFeed(task.id, minVersion, text, now())
        if (step >= 2) { currentTask = null; step = 0 } else step++
        if (online.value) syncNow()
        return true
    }

    private fun reset(): Boolean {
        currentTask = null
        step = 0
        return false
    }

    private fun op(id: String, kind: OpKind, base: Long, payload: String) = Op("alive-${++opCount}-${now()}", id, kind, base, payload, now())

    /**
     * Pushes one coworker op through the server's own push path. While the phone is offline the phone does not talk
     * to the server, so the server is opened for this one call and set back to what the phone says.
     */
    private suspend fun send(op: Op): OpResult? {
        val wasOffline = !online.value
        if (wasOffline) server.setOnline(true)
        return try {
            server.push(listOf(op)).firstOrNull()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } finally {
            if (wasOffline) server.setOnline(online.value)
        }
    }

    companion object {
        const val HOUR = 3_600_000L
        const val REMIND_BEFORE = 30 * 60_000L
        const val SNOOZE = 15 * 60_000L
        val OPEN = setOf(TaskStatus.ASSIGNED, TaskStatus.IN_PROGRESS)
        val WHO = listOf("Ravi", "Meera", "Imran")
        val HQ_TASKS =
            listOf(
                "Promo: set up festive end-cap, Aisle 4" to "Aisle 4, end-cap",
                "Promo: build the sweets gift-pack display" to "Front of store",
                "Promo: set up the tea 2-for-1 shelf strip" to "Aisle 9, bay A",
            )
    }
}

/** "just now", "2 min ago". Plain words. */
fun agoText(millis: Long): String {
    val min = millis / 60_000
    return when {
        min < 1 -> "just now"
        min < 60 -> "$min min ago"
        else -> "${min / 60} h ago"
    }
}

/** "is due in 30 min", "is due in 2 h", "is overdue". */
fun dueText(
    dueAt: Long,
    now: Long,
): String {
    val diff = dueAt - now
    if (diff <= 0) return "is overdue"
    val min = (diff + 30_000) / 60_000
    return if (min < 60) "is due in $min min" else "is due in ${min / 60} h"
}

/** "5 min", "2 h". */
fun durationText(millis: Long): String {
    val min = millis / 60_000
    return if (min < 60) "${maxOf(min, 1)} min" else "${min / 60} h"
}

fun stuckText(
    count: Int,
    ageMillis: Long,
): String = if (count == 1) "1 change hasn't reached HQ for ${durationText(ageMillis)}" else "$count changes haven't reached HQ for ${durationText(ageMillis)}"
