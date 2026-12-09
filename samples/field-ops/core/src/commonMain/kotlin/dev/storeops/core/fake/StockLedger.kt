package dev.storeops.core.fake

import dev.storeops.core.domain.AdjustmentReason
import dev.storeops.core.domain.DeviceClockReading
import dev.storeops.core.domain.ReconciliationKind
import dev.storeops.core.domain.ReconciliationStatus
import dev.storeops.core.domain.ReconciliationTask
import dev.storeops.core.domain.Reservation
import dev.storeops.core.domain.StockLevel
import dev.storeops.core.domain.StockRecord
import dev.storeops.core.domain.StockRecordKind
import dev.storeops.core.sync.ClockPolicy
import dev.storeops.core.sync.StockOp
import dev.storeops.core.sync.StockOpResult
import dev.storeops.core.sync.StockSyncRequest
import dev.storeops.core.sync.StockSyncResponse
import kotlin.math.abs

/**
 * The server's stock book. Not thread-safe by itself: [FakeStoreServer] calls it under its own lock, so every
 * request is decided one at a time, in the order it arrived.
 *
 * Facts (adjustments, counts) are always kept. Intents (reservations) are decided here, first come first served.
 * Ordering of a count against a delta uses [StockRecord.effectiveAt] (device done-time corrected by the device's
 * measured clock offset), and the arrival number when that ties. A raw device clock never decides anything.
 */
class StockLedger(private val policy: ClockPolicy) {
    /** Everything the server holds about one request, so helpers do not need long parameter lists. */
    private class Arrival(
        val deviceId: String,
        val deviceClockAt: Long,
        val offset: Long,
        val serverNow: Long,
        val clockProblem: String?,
        val bornAt: (String) -> Long?,
    )

    private val records = LinkedHashMap<String, MutableList<StockRecord>>()
    private val results = HashMap<String, StockOpResult>()
    private val reservations = ArrayList<Reservation>()
    private val tasks = LinkedHashMap<String, ReconciliationTask>()
    private val offsets = HashMap<String, DeviceClockReading>()
    private var arrivalSeq = 0L
    private var taskSeq = 0

    fun clear() {
        records.clear()
        results.clear()
        reservations.clear()
        tasks.clear()
        offsets.clear()
        arrivalSeq = 0
        taskSeq = 0
    }

    /** A trusted starting count made by the server itself (what the shelf held when the demo began). */
    fun seed(
        sku: String,
        qty: Int,
        now: Long,
    ) {
        records.getOrPut(sku) { ArrayList() }.add(
            StockRecord(
                opId = "seed-$sku-${++arrivalSeq}",
                deviceId = "server",
                sku = sku,
                kind = StockRecordKind.COUNT,
                value = qty,
                reason = null,
                actor = "server",
                doneAt = now,
                effectiveAt = now,
                receivedAt = now,
                arrival = arrivalSeq,
                suspectReason = null,
            ),
        )
    }

    fun handle(
        request: StockSyncRequest,
        serverNow: Long,
        bornAt: (String) -> Long?,
    ): StockSyncResponse {
        val offset = request.deviceClockAt - serverNow
        val previous = offsets[request.deviceId]
        offsets[request.deviceId] = DeviceClockReading(request.deviceId, offset, serverNow)
        val arrival = Arrival(request.deviceId, request.deviceClockAt, offset, serverNow, clockProblem(offset, previous), bornAt)
        return StockSyncResponse(request.ops.map { apply(it, arrival) }, serverNow, offset)
    }

    // ---- Inspection ----

    fun level(sku: String): StockLevel {
        val list = records[sku].orEmpty()
        val base = latestTrustedCount(list)
        val applied = list.filter { it.kind == StockRecordKind.DELTA && (base == null || isAfter(it, base)) }
        val onHand = (base?.value ?: 0) + applied.sumOf { it.value }
        val reserved = reservations.filter { it.sku == sku }.sumOf { it.qty }
        val deltas = list.count { it.kind == StockRecordKind.DELTA }
        return StockLevel(sku, onHand, reserved, onHand - reserved, base?.opId, applied.size, deltas - applied.size)
    }

    fun history(sku: String): List<StockRecord> = records[sku].orEmpty().toList()

    fun reviewQueue(): List<StockRecord> = records.values.flatten().filter { it.suspect }.sortedBy { it.arrival }

    fun reconciliationTasks(): List<ReconciliationTask> = tasks.values.toList()

    fun clockReading(deviceId: String): DeviceClockReading? = offsets[deviceId]

    fun reservationsFor(sku: String): List<Reservation> = reservations.filter { it.sku == sku }

    // ---- Deciding ----

    private fun apply(
        op: StockOp,
        a: Arrival,
    ): StockOpResult {
        results[op.opId]?.let { return StockOpResult.Duplicate(it) }
        val result: StockOpResult =
            when (op) {
                is StockOp.Adjust -> {
                    val x = op.adjustment
                    recordFact(op.opId, x.sku, StockRecordKind.DELTA, x.delta, x.reason, x.actor, x.doneAt, x.taskId, a)
                }
                is StockOp.Count -> {
                    val x = op.count
                    recordFact(op.opId, x.sku, StockRecordKind.COUNT, x.observedQty, null, x.actor, x.doneAt, x.taskId, a)
                }
                is StockOp.Reserve -> reserve(op, a)
            }
        results[op.opId] = result
        return result
    }

    private fun recordFact(
        opId: String,
        sku: String,
        kind: StockRecordKind,
        value: Int,
        reason: AdjustmentReason?,
        actor: String,
        doneAt: Long,
        taskId: String?,
        a: Arrival,
    ): StockOpResult {
        if (sku.isBlank()) return StockOpResult.Rejected("the sku is blank")
        if (kind == StockRecordKind.COUNT && value < 0) return StockOpResult.Rejected("a count cannot be below zero")
        val suspect = judge(doneAt, taskId, a)
        val record =
            StockRecord(
                opId = opId,
                deviceId = a.deviceId,
                sku = sku,
                kind = kind,
                value = value,
                reason = reason,
                actor = actor,
                doneAt = doneAt,
                // A done-time we do not trust is replaced by the arrival time: the act cannot be later than that.
                effectiveAt = if (suspect == null) doneAt - a.offset else a.serverNow,
                receivedAt = a.serverNow,
                arrival = ++arrivalSeq,
                suspectReason = suspect,
            )
        records.getOrPut(sku) { ArrayList() }.add(record)
        afterFact(record)
        return StockOpResult.Accepted(suspect)
    }

    /** Null when the done-time is believable. Otherwise the reason it is not. */
    private fun judge(
        doneAt: Long,
        taskId: String?,
        a: Arrival,
    ): String? {
        a.clockProblem?.let { return it }
        // The act cannot have happened after the moment the device sent it.
        if (doneAt > a.deviceClockAt + policy.toleranceMillis) return "the done-time is in the future"
        val born = taskId?.let { a.bornAt(it) }
        if (born != null && doneAt - a.offset < born - policy.toleranceMillis) return "the done-time is before the task existed"
        return null
    }

    private fun clockProblem(
        offset: Long,
        previous: DeviceClockReading?,
    ): String? =
        when {
            abs(offset) > policy.maxOffsetMillis ->
                "the device clock is ${abs(offset) / MINUTE} min ${if (offset > 0) "ahead of" else "behind"} the server"
            previous != null && abs(offset - previous.offsetMillis) > policy.toleranceMillis ->
                "the device clock moved ${abs(offset - previous.offsetMillis) / MINUTE} min since its last sync"
            else -> null
        }

    private fun afterFact(record: StockRecord) {
        val list = records.getValue(record.sku)
        val base = latestTrustedCount(list)
        if (record.kind == StockRecordKind.COUNT && base?.opId == record.opId) resolveTasks(record.sku, record.effectiveAt)
        if (record.kind == StockRecordKind.DELTA && base != null && !isAfter(record, base)) checkLateDelta(record, base, list)
        val onHand = level(record.sku).onHand
        if (onHand < 0) raise(record.sku, "stock is $onHand, below zero: please count the shelf", record.receivedAt, onHand)
    }

    /**
     * A removal done BEFORE the latest count arrived late. It is not applied again (the count already saw its
     * effect). But if the count agreed with the book without it and disagrees with it, the two contradict each
     * other, so a person must recount.
     */
    private fun checkLateDelta(
        late: StockRecord,
        base: StockRecord,
        list: List<StockRecord>,
    ) {
        val previous = list.filter { it.kind == StockRecordKind.COUNT && !it.suspect && isAfter(base, it) }.maxWithOrNull(ORDER) ?: return
        val between = list.filter { it.kind == StockRecordKind.DELTA && isAfter(it, previous) && !isAfter(it, base) }.sumOf { it.value }
        val expected = previous.value + between
        if (expected != base.value && expected - late.value == base.value) {
            raise(late.sku, "a late change contradicts the latest count: expected $expected, counted ${base.value}", late.receivedAt, level(late.sku).onHand)
        }
    }

    private fun raise(
        sku: String,
        reason: String,
        now: Long,
        onHand: Int,
    ) {
        if (tasks.values.any { it.sku == sku && it.status == ReconciliationStatus.OPEN }) return
        val id = "recount-${++taskSeq}"
        tasks[id] = ReconciliationTask(id, sku, ReconciliationKind.RECOUNT, reason, now, onHand, ReconciliationStatus.OPEN)
    }

    /** A trusted count taken after the task was raised settles it. A count taken before it does not. */
    private fun resolveTasks(
        sku: String,
        countedAt: Long,
    ) {
        for (t in tasks.values.toList()) {
            if (t.sku == sku && t.status == ReconciliationStatus.OPEN && countedAt >= t.raisedAt) {
                tasks[t.id] = t.copy(status = ReconciliationStatus.RESOLVED)
            }
        }
    }

    private fun reserve(
        op: StockOp.Reserve,
        a: Arrival,
    ): StockOpResult {
        val r = op.reserve
        if (r.qty <= 0) return StockOpResult.Rejected("the quantity must be above zero")
        val available = level(r.sku).available
        if (r.qty > available) return StockOpResult.Rejected("only ${maxOf(0, available)} left")
        reservations += Reservation(op.opId, a.deviceId, r.sku, r.qty, r.actor)
        return StockOpResult.Confirmed(op.opId)
    }

    private fun latestTrustedCount(list: List<StockRecord>): StockRecord? =
        list.filter { it.kind == StockRecordKind.COUNT && !it.suspect }.maxWithOrNull(ORDER)

    /** True when [a] happened after [b] by corrected time, with arrival order breaking a tie. */
    private fun isAfter(
        a: StockRecord,
        b: StockRecord,
    ): Boolean = a.effectiveAt > b.effectiveAt || (a.effectiveAt == b.effectiveAt && a.arrival > b.arrival)

    private companion object {
        const val MINUTE = 60_000L
        val ORDER: Comparator<StockRecord> = compareBy<StockRecord>({ it.effectiveAt }, { it.arrival })
    }
}
