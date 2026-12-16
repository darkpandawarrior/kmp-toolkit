// Idempotency by opId follows the owner's first FakeServer in this repo (app/.../FakeServer.kt), grown into
// a task server: version checks, state machine, change log with cursor and tombstones, and demo hooks.
package dev.storeops.core.fake

import dev.storeops.core.domain.Actor
import dev.storeops.core.domain.Evidence
import dev.storeops.core.domain.EvidenceItem
import dev.storeops.core.domain.DeviceClockReading
import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.ReconciliationTask
import dev.storeops.core.domain.StockLevel
import dev.storeops.core.domain.StockRecord
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import dev.storeops.core.domain.TaskStateMachine
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.domain.TransitionResult
import dev.storeops.core.domain.UploadState
import dev.storeops.core.sync.ChangePage
import dev.storeops.core.sync.Clock
import dev.storeops.core.sync.ClockPolicy
import dev.storeops.core.sync.ConflictPolicy
import dev.storeops.core.sync.Op
import dev.storeops.core.sync.OpKind
import dev.storeops.core.sync.OpPayloads
import dev.storeops.core.sync.OpResult
import dev.storeops.core.sync.RemoteApi
import dev.storeops.core.sync.RemoteUnavailable
import dev.storeops.core.sync.StockApi
import dev.storeops.core.sync.StockSyncRequest
import dev.storeops.core.sync.StockSyncResponse
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * In-memory stand-in for the real backend. Deterministic: same clock, same data. It enforces the rules the real
 * server would: dedupe by opId, version check on status changes, the state machine, an append-only change log
 * with a growing cursor, and tombstones for removed tasks.
 */
class FakeStoreServer(
    private val clock: Clock,
    val storeId: String = "store-014",
    private val timeZone: String = "Asia/Kolkata",
    /**
     * Where the seed's "day" starts, given now. The default is midnight in India. The demo app passes
     * `{ now -> now - 9 hours }` so the seed always has some overdue tasks and some due in the next hours.
     */
    private val seedDayStart: (now: Long) -> Long = { now -> ((now + 19_800_000L) / 86_400_000L) * 86_400_000L - 19_800_000L },
    clockPolicy: ClockPolicy = ClockPolicy(),
) : RemoteApi, StockApi {
    private enum class ChangeType { TASK, TOMBSTONE, EVIDENCE }

    private data class Change(val seq: Long, val type: ChangeType, val id: String)

    private val lock = Mutex()
    private val tasks = LinkedHashMap<String, StoreTask>()
    private val evidence = LinkedHashMap<String, EvidenceItem>()
    private val appliedOps = HashMap<String, Long>()
    private val log = ArrayList<Change>()
    private var seq = 0L
    private var online = true
    private var failuresLeft = 0
    private var failureMessage = "simulated 503"
    private var lastBatch: List<Op> = emptyList()
    private var managerEdits = 0

    // Declared before init: seed() uses them.
    private val stock = StockLedger(clockPolicy)
    private val bornAt = HashMap<String, Long>()

    init {
        seed()
    }

    // ---- RemoteApi ----

    override suspend fun push(batch: List<Op>): List<OpResult> =
        lock.withLock {
            if (!online) throw RemoteUnavailable("offline")
            if (failuresLeft > 0) {
                failuresLeft--
                throw RemoteUnavailable(failureMessage)
            }
            if (batch.isNotEmpty()) lastBatch = batch
            batch.map { apply(it) }
        }

    override suspend fun pull(
        cursor: String?,
        limit: Int,
    ): ChangePage =
        lock.withLock {
            if (!online) throw RemoteUnavailable("offline")
            val after = cursor?.toLongOrNull() ?: 0L
            val entries = log.filter { it.seq > after }
            val page = entries.take(limit)
            val upserts = LinkedHashMap<String, StoreTask>()
            val tombstones = LinkedHashSet<String>()
            val ev = LinkedHashMap<String, EvidenceItem>()
            for (c in page) {
                when (c.type) {
                    ChangeType.TASK -> tasks[c.id]?.let { upserts[c.id] = it }
                    ChangeType.TOMBSTONE -> tombstones += c.id
                    ChangeType.EVIDENCE -> evidence[c.id]?.let { ev[c.id] = it }
                }
            }
            // A task removed later in the log must not come back as an upsert in the same page.
            tombstones.forEach { upserts.remove(it) }
            ChangePage(
                upserts = upserts.values.toList(),
                tombstones = tombstones.toList(),
                evidence = ev.values.toList(),
                nextCursor = (page.lastOrNull()?.seq ?: after).toString(),
                hasMore = entries.size > page.size,
            )
        }

    /** Stock facts and reservations. Same offline and failure switches as [push]. See [StockLedger]. */
    override suspend fun pushStock(request: StockSyncRequest): StockSyncResponse =
        lock.withLock {
            if (!online) throw RemoteUnavailable("offline")
            if (failuresLeft > 0) {
                failuresLeft--
                throw RemoteUnavailable(failureMessage)
            }
            stock.handle(request, clock.nowMillis()) { bornAt[it] }
        }

    private fun apply(op: Op): OpResult {
        appliedOps[op.opId]?.let { return OpResult.Duplicate(it) }
        val task = tasks[op.entityId] ?: return OpResult.Rejected("task ${op.entityId} does not exist", permanent = true)
        if (ConflictPolicy.needsVersionCheck(op.kind)) {
            if (op.baseVersion != task.version) return OpResult.Conflict(task)
            val to = OpPayloads.decodeTransition(op.payload) ?: return OpResult.Rejected("malformed payload", permanent = true)
            return when (val check = TaskStateMachine.transition(task.status, to, Actor.DEVICE)) {
                is TransitionResult.Illegal -> OpResult.Rejected(check.message, permanent = true)
                is TransitionResult.Allowed -> {
                    val next = task.copy(status = to, version = task.version + 1)
                    tasks[task.id] = next
                    record(ChangeType.TASK, task.id)
                    appliedOps[op.opId] = next.version
                    OpResult.Applied(next.version)
                }
            }
        }
        // Append-only evidence: no version check. Refused only on a closed task.
        if (task.status == TaskStatus.APPROVED || task.status == TaskStatus.ESCALATED) {
            return OpResult.Rejected("task is ${task.status}, it takes no more evidence", permanent = true)
        }
        val item = OpPayloads.decodeEvidence(op) ?: return OpResult.Rejected("malformed payload", permanent = true)
        if (item.evidenceId !in evidence) {
            val stored = (item.evidence as? Evidence.Photo)?.let { item.copy(evidence = it.copy(uploadState = UploadState.UPLOADED)) } ?: item
            evidence[item.evidenceId] = stored
            record(ChangeType.EVIDENCE, item.evidenceId)
        }
        appliedOps[op.opId] = task.version
        return OpResult.Applied(task.version)
    }

    private fun record(
        type: ChangeType,
        id: String,
    ) {
        seq++
        log += Change(seq, type, id)
    }

    // ---- Demo hooks ----

    suspend fun setOnline(value: Boolean) = lock.withLock { online = value }

    suspend fun isOnline(): Boolean = lock.withLock { online }

    /** The next [count] pushes throw a transient error. */
    suspend fun failNextPush(
        count: Int = 1,
        message: String = "simulated 503",
    ) = lock.withLock {
        failuresLeft = count
        failureMessage = message
    }

    /** A manager changes the task: version goes up and it is reassigned. Any phone with the old version now conflicts. */
    suspend fun simulateManagerEdit(taskId: String): Boolean =
        lock.withLock {
            val t = tasks[taskId] ?: return@withLock false
            managerEdits++
            val who = if (managerEdits % 2 == 1) "Ravi M." else "Asha K."
            tasks[taskId] = t.copy(version = t.version + 1, assignee = who)
            record(ChangeType.TASK, taskId)
            true
        }

    /**
     * A task created on the server side, for example the recount that a negative shelf asks for. The phone gets it
     * on its next pull. Returns false when a task with this id exists already, so adding twice is harmless.
     */
    suspend fun addTask(task: StoreTask): Boolean =
        lock.withLock {
            if (tasks.containsKey(task.id)) return@withLock false
            tasks[task.id] = task
            bornAt[task.id] = clock.nowMillis()
            record(ChangeType.TASK, task.id)
            true
        }

    /** Sends the last pushed batch again with the same opIds. Every answer should be Duplicate. */
    suspend fun replayLastBatch(): List<OpResult> = lock.withLock { lastBatch.map { apply(it) } }

    suspend fun approve(taskId: String): Boolean = managerDecision(taskId, TaskStatus.APPROVED)

    suspend fun reject(taskId: String): Boolean = managerDecision(taskId, TaskStatus.REJECTED)

    /** Overdue work the server gives up on. Server only. */
    suspend fun escalate(taskId: String): Boolean = managerDecision(taskId, TaskStatus.ESCALATED)

    private suspend fun managerDecision(
        taskId: String,
        to: TaskStatus,
    ): Boolean =
        lock.withLock {
            val t = tasks[taskId] ?: return@withLock false
            if (TaskStateMachine.transition(t.status, to, Actor.SERVER) !is TransitionResult.Allowed) return@withLock false
            tasks[taskId] = t.copy(status = to, version = t.version + 1)
            record(ChangeType.TASK, taskId)
            true
        }

    /** The task is removed from the store's plan. Phones get a tombstone. */
    suspend fun cancelTask(taskId: String): Boolean =
        lock.withLock {
            if (tasks.remove(taskId) == null) return@withLock false
            record(ChangeType.TOMBSTONE, taskId)
            true
        }

    /** Back to the seed data. The log restarts, so a phone must reset its cursor too. */
    suspend fun reset() =
        lock.withLock {
            tasks.clear()
            bornAt.clear()
            stock.clear()
            evidence.clear()
            appliedOps.clear()
            log.clear()
            seq = 0
            lastBatch = emptyList()
            managerEdits = 0
            failuresLeft = 0
            online = true
            seed()
        }

    // ---- Inspection (tests and the demo) ----

    suspend fun task(id: String): StoreTask? = lock.withLock { tasks[id] }

    suspend fun allTasks(): List<StoreTask> = lock.withLock { tasks.values.toList() }

    suspend fun allEvidence(): List<EvidenceItem> = lock.withLock { evidence.values.toList() }

    /** Latest shelf count per SKU by observedAt, from every device. */
    suspend fun currentShelfCounts(): Map<String, EvidenceItem> = lock.withLock { ConflictPolicy.latestShelfCounts(evidence.values) }

    suspend fun appliedOpCount(): Int = lock.withLock { appliedOps.size }

    suspend fun currentCursor(): String = lock.withLock { seq.toString() }

    // ---- Stock (see StockLedger) ----

    /** The shelf held [qty] when the demo began. A trusted count from the server itself. */
    suspend fun seedStock(
        sku: String,
        qty: Int,
    ) = lock.withLock { stock.seed(sku, qty, clock.nowMillis()) }

    suspend fun stockLevel(sku: String): StockLevel = lock.withLock { stock.level(sku) }

    /** Every count and delta for the SKU in arrival order, with the device done-time kept as sent. */
    suspend fun stockHistory(sku: String): List<StockRecord> = lock.withLock { stock.history(sku) }

    suspend fun reconciliationTasks(): List<ReconciliationTask> = lock.withLock { stock.reconciliationTasks() }

    /** Facts whose done-time looked wrong. Kept, not used as the latest count. */
    suspend fun stockReviewQueue(): List<StockRecord> = lock.withLock { stock.reviewQueue() }

    suspend fun deviceClock(deviceId: String): DeviceClockReading? = lock.withLock { stock.clockReading(deviceId) }

    // ---- Seed: eight tasks for one store, across every kind ----

    private fun seed() {
        val now = clock.nowMillis()
        val day = 86_400_000L
        val h = 3_600_000L
        val m = 60_000L
        val dayStart = seedDayStart(now)

        fun t(
            n: Int,
            kind: TaskKind,
            title: String,
            location: String,
            priority: Priority,
            due: Long,
            steps: List<String>,
        ) = StoreTask("task-$n", storeId, kind, title, location, priority, due, timeZone, TaskStatus.ASSIGNED, 1, "Asha K.", steps)

        val seeds =
            listOf(
                t(
                    1, TaskKind.PRICE_CHANGE, "Change cereal shelf prices (12 items)", "Aisle 7, bay B",
                    Priority.HIGH, dayStart - day + 17 * h,
                    listOf("Print the new labels", "Replace labels on bay B", "Scan each new label", "Photo of the finished bay"),
                ),
                t(
                    2, TaskKind.OUT_OF_STOCK_CHECK, "Check butter 500 g, out of stock", "Aisle 12, chilled wall",
                    Priority.HIGH, dayStart + 8 * h + 30 * m,
                    listOf("Look on the shelf and in the chiller", "Scan the barcode of what is left", "Note if the backroom has stock"),
                ),
                t(
                    3, TaskKind.PROMO_SETUP, "Set up biscuit offer, 2 for 99", "Front end-cap 3",
                    Priority.HIGH, dayStart + 10 * h + 30 * m,
                    listOf("Build the display", "Fix the offer sign", "Scan the display barcode", "Photo of the display"),
                ),
                t(
                    4, TaskKind.SHELF_COUNT, "Count cooking oil", "Aisle 5, bay A",
                    Priority.MEDIUM, dayStart + 11 * h + 30 * m,
                    listOf("Count each oil SKU", "Enter what you see", "Note any damaged bottles"),
                ),
                t(
                    5, TaskKind.PLANOGRAM_RESET, "Reset snacks bay to plan v14", "Aisle 9, bays C to E",
                    Priority.MEDIUM, dayStart + 14 * h,
                    listOf("Clear the bay", "Place items as per the plan", "Scan the end label", "Photo of the finished bay"),
                ),
                t(
                    6, TaskKind.PRICE_CHANGE, "Remove old dairy dessert labels", "Aisle 12, bay F",
                    Priority.LOW, dayStart + 17 * h,
                    listOf("Remove old labels", "Check the new labels are in place"),
                ),
                t(
                    7, TaskKind.SHELF_COUNT, "Count laundry detergent", "Aisle 3, bay D",
                    Priority.MEDIUM, dayStart + 9 * h,
                    listOf("Count each SKU", "Enter what you see"),
                ),
                t(
                    8, TaskKind.OUT_OF_STOCK_CHECK, "Check baby diapers, out of stock", "Aisle 14, bay A",
                    Priority.LOW, dayStart + day + 9 * h,
                    listOf("Check the shelf", "Check the backroom", "Add a note"),
                ),
            )
        for (s in seeds) {
            tasks[s.id] = s
            bornAt[s.id] = now
            record(ChangeType.TASK, s.id)
        }
    }
}
