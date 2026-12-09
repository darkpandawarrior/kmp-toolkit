package dev.outboxdemo

import android.app.Application
import dev.outboxdemo.scan.Catalogue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.work.WorkManager
import dev.storeops.core.domain.AdjustmentReason
import dev.storeops.core.domain.EvidenceItem
import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import dev.storeops.core.domain.TaskStateMachine
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.scenario.RecountView
import dev.storeops.core.scenario.ScenarioController
import dev.storeops.core.sync.ActionResult
import dev.storeops.core.sync.Clock
import dev.storeops.core.sync.OpKind
import dev.storeops.core.sync.OpResult
import dev.storeops.core.sync.OutboxEntry
import dev.storeops.core.sync.OutboxStatus
import dev.storeops.core.sync.StockDesk
import dev.storeops.core.sync.StoreRepository
import dev.storeops.core.sync.SyncEngine
import dev.storeops.core.sync.SyncEvent
import dev.storeops.core.sync.SyncHealth
import dev.storeops.remote.HttpRemoteApi
import java.util.concurrent.atomic.AtomicBoolean
import android.content.Context
import dev.outboxdemo.dropins.JournalingRemoteApi
import dev.outboxdemo.dropins.ServerJournal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One line of the sync activity screen. [replay] is true for the "replay last batch" demo. */
data class OpLogEntry(
    val opId: String,
    val entityId: String,
    val kind: OpKind,
    val result: String,
    val attempts: Int,
    val replay: Boolean = false,
    val author: Person? = null,
)

/** One barcode the person scanned. The product name is sample data, picked from the code. */
data class RecentScan(
    val code: String,
    val symbology: String,
    val product: String,
    val at: Long,
)

/** What the connectivity banner shows. */
sealed interface BannerState {
    data object Hidden : BannerState

    data class Offline(val pending: Int) : BannerState

    data class Syncing(val pending: Int) : BannerState

    data object Synced : BannerState
}

/** The small cloud icon on each task row. */
enum class RowSync { SAVED_ON_PHONE, SYNCING, SYNCED, NEEDS_ATTENTION }

/**
 * Wires the core to Room and the fake server, and exposes what the screens need.
 * The business rules live in :core. This class only turns core flows into UI state.
 */
class DemoViewModel(
    app: Application,
) : AndroidViewModel(app) {
    private val clock = Clock { System.currentTimeMillis() }

    // The fake server lives in memory, so a force-stop wipes it. The phone's database is kept across launches; the
    // accepted ops are journaled and replayed into the fresh fake server (see dropins/ServerJournal.kt), and the seed
    // is anchored to the time of the first launch so the same tasks come back. Reset demo wipes and re-seeds on purpose.
    private val prefs = app.getSharedPreferences("store_demo", Context.MODE_PRIVATE)
    private val journal = ServerJournal(File(app.filesDir, "server-journal.txt"))
    private val restoring = prefs.contains(SEED_ANCHOR) && app.getDatabasePath(DB_NAME).exists()
    private val seedAnchor =
        AtomicLong(
            if (restoring) {
                prefs.getLong(SEED_ANCHOR, 0)
            } else {
                (System.currentTimeMillis() - 9 * HOUR).also { prefs.edit().putLong(SEED_ANCHOR, it).apply() }
            },
        )
    private val db =
        run {
            if (!restoring) {
                app.deleteDatabase(DB_NAME)
                journal.clear()
            }
            Room
                .databaseBuilder(app, StoreDatabase::class.java, DB_NAME)
                .fallbackToDestructiveMigration(true)
                .build()
        }

    // Seed due times are anchored to "now minus 9 hours" at the first launch, so the list has some overdue and some upcoming tasks.
    internal val server = FakeStoreServer(clock, seedDayStart = { seedAnchor.get() })
    private val useLaptop = AtomicBoolean(false)
    private val flakyNetwork = FlakyNetwork()
    private val profilePrefs = ProfilePrefs(app)
    private val laptopApi = HttpRemoteApi(LAPTOP_URL)
    private val engine =
        SyncEngine(RoomLocalStore(db), SwitchableRemoteApi(JournalingRemoteApi(FakeRemoteApi(server, flaky = flakyNetwork), journal), laptopApi, useLaptop::get), clock)

    // Asha's stock changes for the live two-device demo. Saved on the phone first, sent with the next sync.
    // In memory only: a real phone would write them to its database in the same transaction.
    private val ashaDesk = StockDesk("asha-phone", clock)

    /** Stock changes saved on the phone and not yet sent to the laptop server. */
    val stockWaiting = MutableStateFlow(0)

    /** True while the phone talks to the server on the laptop instead of the built-in one. Off at launch. */
    val laptopServer = MutableStateFlow(false)

    val online = MutableStateFlow(true)

    /** Demo tools "Flaky network": pushes sometimes fail or lose their reply, and every call is slower. */
    val flaky = MutableStateFlow(false)

    /** Who holds the phone. Saved, so it survives a restart. */
    val person = MutableStateFlow(profilePrefs.person)
    val themeChoice = MutableStateFlow(profilePrefs.theme)
    val wallpaperColours = MutableStateFlow(profilePrefs.wallpaperColours)

    /** Who made each change, keyed by op id. The wire format has no author, so this lives only on the phone. */
    private val authors = MutableStateFlow<Map<String, Person>>(emptyMap())

    private data class Resolved(val opId: String, val kind: OpKind, val author: Person, val result: ResultKind)

    private val resolved = MutableStateFlow<List<Resolved>>(emptyList())
    private val appliedIds = HashSet<String>()
    private val counters = MutableStateFlow(Triple(0, 0, 0))
    private val retryAt = MutableStateFlow(0L)

    /** True while a push or pull is running. */
    val syncing = MutableStateFlow(false)
    val canReplay = MutableStateFlow(false)

    /** The last conflict explanation, in plain words. The UI shows it and calls [dismissConflictNotice]. */
    val conflictNotice = MutableStateFlow<String?>(null)

    /** Tasks that lost a conflict and have not been acknowledged yet. */
    val conflictedTasks = MutableStateFlow<Set<String>>(emptySet())

    /** Newest first. */
    val opLog = MutableStateFlow<List<OpLogEntry>>(emptyList())

    private val messageChannel = Channel<String>(Channel.BUFFERED)

    /** One-shot texts for the snackbar. */
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    // The worker calls this. It runs on Main like the old in-process loop did, so StockDesk stays single-threaded.
    private val scheduler =
        SyncScheduler(WorkManager.getInstance(app)) { force ->
            // Switched to Offline: do not call the server, so no op is charged a failed attempt. The worker retries.
            if (!online.value) return@SyncScheduler null
            withContext(Dispatchers.Main.immediate) {
                syncing.value = true
                try {
                    // Stock first, so the recount task it may open is in the pull that follows.
                    sendStockToLaptop()
                    engine.syncNow(force)
                } finally {
                    syncing.value = false
                }
            }
        }

    /** One plain line about WorkManager, for the Activity screen. */
    val backgroundSync: StateFlow<String> =
        scheduler.statusLine.stateIn(viewModelScope, SharingStarted.Eagerly, "Background sync: not scheduled")

    private val repo =
        StoreRepository(RoomLocalStore(db), engine, clock, deviceId = "this-phone", onLocalWrite = { scheduler.onLocalWrite() })

    val tasks: StateFlow<List<StoreTask>> = repo.tasks.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val health: StateFlow<SyncHealth?> = repo.health.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val depth: StateFlow<Int> = repo.health.map { it.outboxDepth }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val outbox: StateFlow<List<OutboxEntry>> = repo.outbox.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The task the person finished last. The "suggested next" rule uses its aisle. */
    val lastDoneId = MutableStateFlow<String?>(null)

    /** The task the person looked at last. The manager-edit demo hook targets it. */
    val lastOpenedTaskId = MutableStateFlow<String?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val banner: StateFlow<BannerState> =
        combine(online, syncing, depth) { on, sy, d -> Triple(on, sy, d) }
            .let { flow ->
                var owesDoneMessage = false
                flow.transformLatest { (on, sy, d) ->
                    when {
                        !on -> {
                            owesDoneMessage = true
                            emit(BannerState.Offline(d))
                        }
                        d > 0 -> {
                            owesDoneMessage = true
                            emit(BannerState.Syncing(d))
                        }
                        // Everything is sent but the pull is still running: keep showing "Syncing" until it ends.
                        owesDoneMessage && sy -> Unit
                        owesDoneMessage -> {
                            owesDoneMessage = false
                            emit(BannerState.Synced)
                            delay(3_500)
                            emit(BannerState.Hidden)
                        }
                        else -> emit(BannerState.Hidden)
                    }
                }
            }.stateIn(viewModelScope, SharingStarted.Eagerly, BannerState.Hidden)

    /** Per task: what the little cloud icon says. */
    val rowSync: StateFlow<Map<String, RowSync>> =
        combine(outbox, syncing, online, conflictedTasks) { entries, sy, on, conflicted ->
            val byTask = entries.groupBy { it.op.entityId }
            val ids = byTask.keys + conflicted
            ids.associateWith { id ->
                val list = byTask[id].orEmpty()
                when {
                    id in conflicted || list.any { it.status == OutboxStatus.DEAD } -> RowSync.NEEDS_ATTENTION
                    list.isNotEmpty() && sy && on -> RowSync.SYNCING
                    list.isNotEmpty() -> RowSync.SAVED_ON_PHONE
                    else -> RowSync.SYNCED
                }
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** The live Outbox strip, built from the engine's own flows and events. No second sync loop. */
    val outboxUi: StateFlow<OutboxUi> =
        combine(outbox, resolved, authors, syncing, combine(retryAt, counters) { r, c -> r to c }) { entries, done, who, sy, (retry, c) ->
            val pending = entries.filter { it.status == OutboxStatus.PENDING }
            val doneIds = done.map { it.opId }.toSet()
            val tokens =
                done.map { OutboxToken(it.opId, it.kind, it.author, it.result) } +
                    pending.filter { it.op.opId !in doneIds }.map { OutboxToken(it.op.opId, it.op.kind, who[it.op.opId] ?: Person.ASHA, null) }
            OutboxUi(tokens, sy, retry, c.first, c.second, c.third, pending.size)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, OutboxUi())

    private val uploadLock = Mutex()
    private var retryNudge: kotlinx.coroutines.Job? = null

    fun evidence(taskId: String): StateFlow<List<EvidenceItem>> =
        repo.evidence(taskId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        if (restoring) {
            // Before the first sync: bring the fresh server back to where it was, and make the next pull read it from the start.
            runBlocking(Dispatchers.IO) {
                server.push(journal.load())
                db.storeDao().clearCursor()
            }
            viewModelScope.launch {
                val waiting = withContext(Dispatchers.IO) { db.opOutboxDao().observeAll().first().size }
                if (waiting > 0) say("Restored $waiting ${if (waiting == 1) "change" else "changes"} waiting to sync")
            }
        }
        // Pin each new change to whoever held the phone when it was written. A hand-over never touches old ones.
        viewModelScope.launch {
            outbox.collect { entries ->
                authors.update { known ->
                    val fresh = entries.filter { it.op.opId !in known }
                    if (fresh.isEmpty()) known else known + fresh.associate { it.op.opId to person.value }
                }
            }
        }
        dev.outboxdemo.alive.Alive.start(app, viewModelScope, server, online, this) { scheduler.syncNow() }
        viewModelScope.launch {
            repo.events.collect { e ->
                when (e) {
                    is SyncEvent.OpSent -> {
                        if (e.result.startsWith("APPLIED")) canReplay.value = true
                        val who = authors.value[e.opId] ?: person.value
                        opLog.update { listOf(OpLogEntry(e.opId, e.entityId, e.kind, e.result, e.attempts, author = who)) + it }
                        val kind =
                            when {
                                e.result.startsWith("APPLIED") -> ResultKind.APPLIED
                                e.result == "DUPLICATE" -> ResultKind.ALREADY
                                e.result.startsWith("RETRY") -> null
                                else -> ResultKind.NEEDS_YOU
                            }
                        if (kind != null) noteResult(Resolved(e.opId, e.kind, who, kind))
                    }
                    is SyncEvent.ConflictResolved -> {
                        // The engine's own message names raw statuses. The screen gets a plainer one built from the task row.
                        val task = repo.task(e.taskId).first()
                        conflictNotice.value =
                            if (task == null) {
                                e.message
                            } else {
                                "\"${task.title}\" is now with ${task.assignee.trimEnd('.')}. We kept the server's version and set your change aside." +
                                    if (e.droppedLocalOps > 0) " ${e.droppedLocalOps} later change(s) you made to it were set aside too." else ""
                            }
                        conflictedTasks.update { it + e.taskId }
                        say("Your manager reassigned this task, your change was not applied.")
                    }
                    is SyncEvent.OpDeadLettered -> say(e.message)
                    is SyncEvent.SyncFailed -> {
                        say(e.message)
                        retryAt.value = e.retryAt
                        // WorkManager's own retry waits 30 s. Ask the same scheduler to run when the engine's window opens.
                        retryNudge?.cancel()
                        retryNudge =
                            viewModelScope.launch {
                                delay((e.retryAt - clock.nowMillis()).coerceAtLeast(0) + 150)
                                if (online.value) scheduler.syncNow()
                            }
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun noteResult(r: Resolved) {
        val (sent, repeats, doubled) = counters.value
        counters.value =
            when (r.result) {
                ResultKind.APPLIED -> Triple(sent + 1, repeats, if (!appliedIds.add(r.opId)) doubled + 1 else doubled)
                ResultKind.ALREADY -> Triple(sent + 1, repeats + 1, doubled)
                ResultKind.NEEDS_YOU -> counters.value
            }
        resolved.update { it.filter { x -> x.opId != r.opId } + r }
        viewModelScope.launch {
            delay(if (r.result == ResultKind.NEEDS_YOU) 30_000 else 9_000)
            resolved.update { it.filter { x -> x.opId != r.opId } }
        }
    }

    fun setFlaky(on: Boolean) {
        flakyNetwork.enabled = on
        flaky.value = on
        say(if (on) "Flaky network on. Some sends will fail or lose their reply." else "Flaky network off.")
    }

    fun setTheme(choice: ThemeChoice) {
        profilePrefs.theme = choice
        themeChoice.value = choice
    }

    fun setWallpaperColours(on: Boolean) {
        profilePrefs.wallpaperColours = on
        wallpaperColours.value = on
    }

    /** Hand the shared phone to the other person. Their unsent changes keep their author. */
    fun handOver() {
        val next = if (person.value == Person.ASHA) Person.RAVI else Person.ASHA
        profilePrefs.person = next
        person.value = next
        say("Phone handed to ${next.first}. Changes already waiting keep their author.")
    }

    private fun say(text: String) {
        messageChannel.trySend(text)
    }

    /** The one move the phone may make next (start, then submit). */
    fun advance(task: StoreTask) {
        val next = TaskStateMachine.deviceMoves(task.status).firstOrNull { it != TaskStatus.ESCALATED } ?: return
        viewModelScope.launch {
            val r = repo.changeStatus(task.id, next)
            if (r !is ActionResult.NotAllowed && next == TaskStatus.SUBMITTED) lastDoneId.value = task.id
            if (r is ActionResult.NotAllowed) say(r.message) else say(savedText(if (next == TaskStatus.SUBMITTED) "Task completed" else "Task started"))
        }
    }

    private fun savedText(what: String) =
        if (online.value) "$what. Sending it now." else "$what. Saved on this phone, will sync."

    fun addNote(
        taskId: String,
        text: String,
    ) = viewModelScope.launch { repo.addNote(taskId, text) }

    fun addShelfCount(
        taskId: String,
        sku: String,
        qty: Int,
    ) = viewModelScope.launch {
        when (val r = repo.addShelfCount(taskId, sku, qty)) {
            is ActionResult.NotAllowed -> say(r.message)
            else -> say(savedText("Count of $qty saved"))
        }
    }

    /** Scans from the Scan tab and from task pages, newest first. */
    val recentScans = MutableStateFlow<List<RecentScan>>(emptyList())

    /** Adds a real scan (camera or sample label) to the Scan tab's recent list. */
    fun recordScan(
        code: String,
        symbology: String,
    ) {
        val product = Catalogue.find(code)?.name ?: "Not in this store's catalogue"
        recentScans.value = (listOf(RecentScan(code, symbology, product, System.currentTimeMillis())) + recentScans.value).take(20)
    }

    /** Records a real scan (camera or sample label) as BarcodeScan evidence. */
    fun addBarcodeScan(
        taskId: String,
        code: String,
        symbology: String,
    ) = viewModelScope.launch {
            recordScan(code, symbology)
            when (val r = repo.addBarcodeScan(taskId, code, symbology)) {
                is ActionResult.NotAllowed -> say(r.message)
                else -> say(savedText("Scan saved"))
            }
        }

    /**
     * Records a photo. With [sha256] and [sizeBytes] from a real capture (see dropins.ShelfPhotoStore) that is what is
     * saved; without them it invents a hash and a size. The simulated upload runs when the phone is online.
     */
    fun addPhoto(
        taskId: String,
        sha256: String? = null,
        sizeBytes: Long = 240_000,
    ) = viewModelScope.launch {
            val hash = sha256 ?: System.nanoTime().toString(16).padStart(64, '0')
            when (val r = repo.addPhoto(taskId, hash, sizeBytes)) {
                is ActionResult.NotAllowed -> say(r.message)
                else -> {
                    say(savedText("Photo saved"))
                    uploadPendingPhotos()
                }
            }
        }

    private suspend fun uploadPendingPhotos() {
        online.first { it }
        uploadLock.withLock { repo.runSimulatedPhotoUploads { delay(1_200) } }
    }

    fun setOnline(value: Boolean) {
        online.value = value
        viewModelScope.launch {
            server.setOnline(value)
            // After the server is reachable again, or the worker would hit it still offline and back off.
            if (value) scheduler.syncNow()
        }
        if (value) viewModelScope.launch { uploadPendingPhotos() }
    }

    /** Asha takes [qty] butter off the shelf. Saved here first; it goes to the laptop server with the next sync. */
    fun removeButter(qty: Int = 2) {
        ashaDesk.removeStock(BUTTER, qty, AdjustmentReason.REMOVED, "Asha")
        stockWaiting.value = ashaDesk.pendingOps().size
        say("Saved on this phone: removed $qty butter. It is sent when the phone is online.")
        scheduler.onLocalWrite()
    }

    private suspend fun sendStockToLaptop() {
        if (!useLaptop.get() || ashaDesk.pendingOps().isEmpty()) return
        val report = ashaDesk.sync(laptopApi)
        stockWaiting.value = ashaDesk.pendingOps().size
        if (report.error != null) return
        val shelf = runCatching { laptopApi.stockStatus(BUTTER)["onHand"] }.getOrNull()
        say("Sent to the laptop server: ${report.accepted} accepted." + (if (shelf != null) " The shelf there shows $shelf." else ""))
    }

    /**
     * Switches between the built-in server and the one on the laptop. The phone's database is cleared and filled
     * again from the new server, so work still waiting to be sent must go first: switching would lose it.
     */
    fun setLaptopServer(on: Boolean) {
        if (on == useLaptop.get()) return
        if (depth.value > 0) {
            say("Send the waiting changes first, then switch servers.")
            return
        }
        viewModelScope.launch {
            useLaptop.set(on)
            laptopServer.value = on
            withContext(Dispatchers.IO) { db.clearAllTables() }
            canReplay.value = false
            opLog.value = emptyList()
            conflictNotice.value = null
            conflictedTasks.value = emptySet()
            lastOpenedTaskId.value = null
            lastDoneId.value = null
            scheduler.syncNow()
            say(if (on) "Syncing with the laptop server. If it is not running, changes wait on the phone." else "Back to the built-in server.")
        }
    }

    fun syncNow() = scheduler.syncNow()

    fun retryDeadLetter(opId: String) = viewModelScope.launch { repo.retryDeadLetter(opId) }

    fun dismissConflictNotice() {
        conflictNotice.value = null
        conflictedTasks.value = emptySet()
    }

    fun opened(taskId: String?) {
        lastOpenedTaskId.value = taskId
    }

    // ---- demo hooks (the fake server's manager side) ----

    /** The task a manager edit would hit: the one just opened, else the first one in progress, else the first open one. */
    fun managerEditTarget(): StoreTask? {
        val all = tasks.value
        return all.firstOrNull { it.id == lastOpenedTaskId.value && it.status.isOpen }
            ?: all.firstOrNull { it.status == TaskStatus.IN_PROGRESS }
            ?: all.firstOrNull { it.status.isOpen }
    }

    fun simulateManagerEdit() {
        val target = managerEditTarget() ?: return
        viewModelScope.launch {
            server.simulateManagerEdit(target.id)
            say("A manager edited \"${target.title}\" on the server. Finish it on this phone to see the conflict.")
        }
    }

    fun failNextPush() =
        viewModelScope.launch {
            server.failNextPush(1)
            say("The next send will fail once. Watch the retry.")
        }

    /** Sends the same ops again with the same opIds. The server must answer Duplicate for each. */
    fun replayLastBatch() {
        viewModelScope.launch {
            val results = server.replayLastBatch()
            val original = opLog.value.filter { !it.replay && !it.result.startsWith("RETRY") }.take(results.size).reversed()
            val rows =
                results.mapIndexed { i, r ->
                    val src = original.getOrNull(i)
                    OpLogEntry(
                        opId = src?.opId ?: "replay",
                        entityId = src?.entityId.orEmpty(),
                        kind = src?.kind ?: OpKind.TRANSITION,
                        result = r.label(),
                        attempts = 0,
                        replay = true,
                    )
                }
            opLog.update { rows.reversed() + it }
            val dup = results.count { it is OpResult.Duplicate }
            val noun = if (results.size == 1) "change" else "changes"
            say(
                if (dup == results.size) {
                    "Sent ${if (results.size == 1) "it" else "${results.size} changes"} again: the server said it already had ${if (results.size == 1) "it" else "them"}."
                } else {
                    "Sent ${results.size} $noun again. DUPLICATE for $dup of ${results.size}; the rest were not applied the first time either."
                },
            )
        }
    }

    /** The two-people scenarios play against their own server. Only the recount they open lands in the real list. */
    val scenario = ScenarioController(viewModelScope, onRecount = ::addRecountToToday)

    private suspend fun addRecountToToday(recount: RecountView) {
        if (useLaptop.get()) {
            say("The laptop server keeps its own task list, so this recount stays in the story.")
            return
        }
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
        if (server.addTask(task)) {
            scheduler.syncNow()
            say("Recount added to Today.")
        }
    }

    /**
     * A red price mismatch becomes a High-priority task at the top of Today. The built-in server gets the task the way a
     * manager's assignment would arrive, and the phone saves it at once (no waiting for a sync), so it shows offline too.
     */
    fun createPriceFix(
        sku: String,
        labelPaise: Long,
        systemPaise: Long,
    ) = viewModelScope.launch {
        fun rs(p: Long) = if (p % 100 == 0L) "Rs ${p / 100}" else "Rs %d.%02d".format(p / 100, p % 100)
        val task =
            StoreTask(
                id = "task-pricefix-${sku.hashCode().toUInt().toString(16)}-$labelPaise",
                storeId = server.storeId,
                kind = TaskKind.PRICE_CHANGE,
                title = "Fix price: $sku, label ${rs(labelPaise)}, system ${rs(systemPaise)}",
                location = "Where you scanned it",
                priority = Priority.HIGH,
                dueAt = clock.nowMillis() - 60_000,
                dueTimeZone = "Asia/Kolkata",
                status = TaskStatus.ASSIGNED,
                version = 1,
                assignee = "You",
                steps = listOf("Check the shelf label", "Correct the label to ${rs(systemPaise)}", "Scan the label again"),
            )
        if (useLaptop.get()) {
            say("The laptop server keeps its own task list, so the price-fix task is not added.")
            return@launch
        }
        if (server.addTask(task)) {
            withContext(Dispatchers.IO) { RoomLocalStore(db).applyServerChanges(listOf(task), emptyList(), emptyList(), db.storeDao().cursor() ?: "0") }
            scheduler.syncNow()
            say("Price-fix task added to the top of Today.")
        } else {
            say("That price-fix task is already on Today.")
        }
    }

    fun resetDemo() {
        viewModelScope.launch {
            seedAnchor.set(System.currentTimeMillis() - 9 * HOUR)
            prefs.edit().putLong(SEED_ANCHOR, seedAnchor.get()).apply()
            journal.clear()
            server.reset()
            dev.outboxdemo.power.PowerState.reset()
            withContext(Dispatchers.IO) { db.clearAllTables() }
            canReplay.value = false
            opLog.value = emptyList()
            resolved.value = emptyList()
            counters.value = Triple(0, 0, 0)
            appliedIds.clear()
            conflictNotice.value = null
            conflictedTasks.value = emptySet()
            lastOpenedTaskId.value = null
            lastDoneId.value = null
            recentScans.value = emptyList()
            if (!online.value && !useLaptop.get()) {
                // The worker does not call the server while Offline is on, so the list would stay empty. The seed is
                // the demo's own data, not a network call: pull it once now, then put the server back to Offline.
                engine.pullOnce()
                server.setOnline(false)
                say("Demo reset. The seeded tasks are on the phone. Go online to sync.")
            } else {
                scheduler.syncNow()
                say("Demo reset. Fresh tasks are on their way.")
            }
        }
    }

    private fun OpResult.label() =
        when (this) {
            is OpResult.Applied -> "APPLIED v$newVersion"
            is OpResult.Duplicate -> "DUPLICATE"
            is OpResult.Conflict -> "CONFLICT"
            is OpResult.Rejected -> "REJECTED"
        }

    override fun onCleared() {
        scheduler.close()
        db.close()
    }

    private companion object {
        const val DB_NAME = "storeops.db"
        private const val SEED_ANCHOR = "seedAnchor"

        /** 10.0.2.2 is how an Android emulator names the laptop it runs on. */
        const val LAPTOP_URL = "http://10.0.2.2:8080"
        const val BUTTER = "butter-500g"
        const val HOUR = 3_600_000L
    }
}
