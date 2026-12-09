package dev.storeops.core.sync

import dev.storeops.core.domain.AdjustmentReason
import dev.storeops.core.domain.ReserveStock
import dev.storeops.core.domain.StockAdjustment
import dev.storeops.core.domain.StockCount
import kotlinx.coroutines.CancellationException
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** What a phone may say about a reservation. Until the server answers it is "not confirmed yet", never "done". */
sealed interface ReservationState {
    data object NotConfirmedYet : ReservationState

    data object Confirmed : ReservationState

    data class Rejected(val reason: String) : ReservationState
}

data class StockSyncReport(
    val sent: Int = 0,
    val accepted: Int = 0,
    val suspect: Int = 0,
    val confirmed: Int = 0,
    val rejected: Int = 0,
    /** Device clock minus server clock, as the server measured it. Null when nothing reached the server. */
    val clockOffsetMillis: Long? = null,
    val error: String? = null,
)

/**
 * The phone's side of stock. Facts and intents are queued with their own opId and the device clock at the moment
 * of the act. Nothing here is refused locally, and nothing is shown as done before the server says so, except
 * facts, which already happened.
 *
 * ponytail: in memory only. The real thing writes the op in the same transaction as the local change, like the
 * task outbox, so an app kill does not lose it. This class is the logic, not the storage.
 */
class StockDesk(
    private val deviceId: String,
    private val clock: Clock,
    @OptIn(ExperimentalUuidApi::class)
    private val newId: () -> String = { Uuid.random().toString() },
) {
    private val pending = ArrayList<StockOp>()
    private val answers = LinkedHashMap<String, StockOpResult>()
    private val reservationIds = HashSet<String>()

    /** A removal is a delta of minus [qty]. Returns the opId. */
    fun removeStock(
        sku: String,
        qty: Int,
        reason: AdjustmentReason,
        actor: String,
        taskId: String? = null,
    ): String = adjust(sku, -qty, reason, actor, taskId)

    fun adjust(
        sku: String,
        delta: Int,
        reason: AdjustmentReason,
        actor: String,
        taskId: String? = null,
    ): String = enqueue(StockOp.Adjust(newId(), StockAdjustment(sku, delta, reason, clock.nowMillis(), actor, taskId)))

    /** What I see on the shelf now. An observation, not a delta. */
    fun count(
        sku: String,
        observedQty: Int,
        actor: String,
        taskId: String? = null,
    ): String = enqueue(StockOp.Count(newId(), StockCount(sku, observedQty, clock.nowMillis(), actor, taskId)))

    fun reserve(
        sku: String,
        qty: Int,
        actor: String,
    ): String {
        val op = StockOp.Reserve(newId(), ReserveStock(sku, qty, actor))
        reservationIds += op.opId
        return enqueue(op)
    }

    fun pendingOps(): List<StockOp> = pending.toList()

    /**
     * For a process that exits between commands (the Ravi desk client): puts back what it kept on disk, the queued
     * ops and the answers already received. A phone app would restore from its database instead.
     */
    fun restore(
        pendingOps: List<StockOp>,
        answered: Map<String, StockOpResult>,
    ) {
        pending += pendingOps
        answers.putAll(answered)
        for (op in pendingOps) if (op is StockOp.Reserve) reservationIds += op.opId
    }

    /** The server's answer to one op, or null while it is still waiting to be sent. */
    fun answer(opId: String): StockOpResult? = answers[opId]

    /** Null when [opId] is not a reservation made on this phone. */
    fun reservationState(opId: String): ReservationState? {
        if (opId !in reservationIds) return null
        return when (val a = answers[opId]) {
            null -> ReservationState.NotConfirmedYet
            is StockOpResult.Confirmed -> ReservationState.Confirmed
            is StockOpResult.Rejected -> ReservationState.Rejected(a.reason)
            // Cannot happen: Duplicate is unwrapped before it is stored. Safe default if it ever does.
            else -> ReservationState.NotConfirmedYet
        }
    }

    /**
     * Sends everything queued, in order. On a failure nothing is dropped: the same opIds go again next time and
     * the server answers Duplicate with its first answer. An answer is only stored once it has arrived, so a lost
     * answer never turns into a guess.
     */
    suspend fun sync(api: StockApi): StockSyncReport {
        val batch = pending.toList()
        if (batch.isEmpty()) return StockSyncReport()
        val response =
            try {
                api.pushStock(StockSyncRequest(deviceId, clock.nowMillis(), batch))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return StockSyncReport(error = e.message ?: "sync failed")
            }
        if (response.results.size != batch.size) {
            return StockSyncReport(error = "server answered ${response.results.size} results for ${batch.size} ops")
        }
        var report = StockSyncReport(sent = batch.size, clockOffsetMillis = response.clockOffsetMillis)
        for ((op, raw) in batch.zip(response.results)) {
            val result = if (raw is StockOpResult.Duplicate) raw.original else raw
            answers[op.opId] = result
            report =
                when (result) {
                    is StockOpResult.Accepted ->
                        report.copy(accepted = report.accepted + 1, suspect = report.suspect + if (result.suspect) 1 else 0)
                    is StockOpResult.Confirmed -> report.copy(confirmed = report.confirmed + 1)
                    is StockOpResult.Rejected -> report.copy(rejected = report.rejected + 1)
                    is StockOpResult.Duplicate -> report
                }
        }
        val sent = batch.map { it.opId }.toSet()
        pending.removeAll { it.opId in sent }
        return report
    }

    private fun enqueue(op: StockOp): String {
        pending += op
        return op.opId
    }
}
