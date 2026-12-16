package dev.outboxdemo

import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import dev.storeops.core.domain.TaskStateMachine
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.fake.InMemoryLocalStore
import dev.storeops.core.scenario.RecountView
import dev.storeops.core.scenario.ScenarioController
import dev.storeops.core.sync.ChangePage
import dev.storeops.core.sync.Clock
import dev.storeops.core.sync.Op
import dev.storeops.core.sync.OpResult
import dev.storeops.core.sync.OutboxEntry
import dev.storeops.core.sync.RemoteApi
import dev.storeops.core.sync.StoreRepository
import dev.storeops.core.sync.SyncEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.ExperimentalTime

private const val HOUR = 3_600_000L

/** The in-process fake server, with a short pause so "sending" is visible on screen. Same idea as the Android app's FakeRemoteApi. */
private class PausedApi(private val server: FakeStoreServer) : RemoteApi {
    override suspend fun push(batch: List<Op>): List<OpResult> {
        delay(400)
        return server.push(batch)
    }

    override suspend fun pull(
        cursor: String?,
        limit: Int,
    ): ChangePage {
        delay(400)
        return server.pull(cursor, limit)
    }
}

/**
 * What the shared screens talk to: the real :core sync stack (StoreRepository, SyncEngine, FakeStoreServer) over an
 * in-memory phone store. The Android app does the same wiring in DemoViewModel, with Room underneath.
 */
@OptIn(ExperimentalTime::class)
class AppModel(
    private val scope: CoroutineScope,
    scenarioAutoDelayMillis: Long = 2600,
) {
    val online = MutableStateFlow(true)
    val syncing = MutableStateFlow(false)

    private val clock = Clock { kotlin.time.Clock.System.now().toEpochMilliseconds() }

    // Seed due times are anchored to "now minus 9 hours", as on Android, so the list has overdue and upcoming tasks.
    private val server = FakeStoreServer(clock, seedDayStart = { now -> now - 9 * HOUR })
    private val store = InMemoryLocalStore()
    private val engine = SyncEngine(store, PausedApi(server), clock)
    private val repo =
        StoreRepository(store, engine, clock, deviceId = "this-phone", onLocalWrite = { if (online.value) sync() })

    val tasks: StateFlow<List<StoreTask>> = repo.tasks.stateIn(scope, SharingStarted.Eagerly, emptyList())
    val outbox: StateFlow<List<OutboxEntry>> = repo.outbox.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Changes saved on the phone and not yet sent. */
    val pending: StateFlow<Int> = repo.health.map { it.outboxDepth }.stateIn(scope, SharingStarted.Eagerly, 0)

    val scenario = ScenarioController(scope, autoDelayMillis = scenarioAutoDelayMillis, onRecount = ::addRecountToToday)

    init {
        sync()
    }

    fun setOnline(value: Boolean) {
        online.value = value
        scope.launch {
            server.setOnline(value)
            if (value) sync()
        }
    }

    fun syncNow() {
        if (online.value) sync()
    }

    private fun sync() {
        scope.launch {
            syncing.value = true
            try {
                repo.syncNow(force = true)
            } finally {
                syncing.value = false
            }
        }
    }

    /** The one move the phone may make next: start, then submit. */
    fun advance(task: StoreTask) {
        val next = TaskStateMachine.deviceMoves(task.status).firstOrNull { it != TaskStatus.ESCALATED } ?: return
        scope.launch { repo.changeStatus(task.id, next) }
    }

    // The recount the scenario opens lands in the real list, as on Android.
    private suspend fun addRecountToToday(recount: RecountView) {
        val task =
            StoreTask(
                id = "task-recount-butter",
                storeId = server.storeId,
                kind = TaskKind.SHELF_COUNT,
                title = recount.title,
                location = "Aisle 12, chilled wall",
                priority = Priority.HIGH,
                dueAt = clock.nowMillis() + HOUR,
                dueTimeZone = "Asia/Kolkata",
                status = TaskStatus.ASSIGNED,
                version = 1,
                assignee = "Asha K.",
                steps = listOf("Go to the chilled wall", "Count the butter 500 g", "Enter what you see"),
            )
        if (server.addTask(task) && online.value) sync()
    }
}
