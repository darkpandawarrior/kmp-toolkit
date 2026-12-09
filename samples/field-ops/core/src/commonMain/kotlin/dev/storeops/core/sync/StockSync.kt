package dev.storeops.core.sync

import dev.storeops.core.domain.ReserveStock
import dev.storeops.core.domain.StockAdjustment
import dev.storeops.core.domain.StockCount

/** One queued stock change on a phone. [opId] is the idempotency key, as for [Op]. */
sealed interface StockOp {
    val opId: String

    data class Adjust(override val opId: String, val adjustment: StockAdjustment) : StockOp

    data class Count(override val opId: String, val count: StockCount) : StockOp

    data class Reserve(override val opId: String, val reserve: ReserveStock) : StockOp
}

/** What the server said about one [StockOp]. */
sealed interface StockOpResult {
    /**
     * A fact was recorded. The server does not refuse facts. [suspectReason] is set when the done-time looked
     * wrong: the fact is kept and flagged for review, and a suspect count is not used as the latest count.
     */
    data class Accepted(val suspectReason: String? = null) : StockOpResult {
        val suspect: Boolean get() = suspectReason != null
    }

    /** A reservation was granted. */
    data class Confirmed(val reservationId: String) : StockOpResult

    /** An intent was refused ("only 1 left"), or the input is nonsense (a count below zero). */
    data class Rejected(val reason: String) : StockOpResult

    /** This opId was already decided. [original] is that first answer, repeated, so a retry never flips it. */
    data class Duplicate(val original: StockOpResult) : StockOpResult
}

/** The sync request carries the device clock so the server can measure the offset. */
data class StockSyncRequest(
    val deviceId: String,
    /** The device clock when it sent this request. */
    val deviceClockAt: Long,
    val ops: List<StockOp>,
)

data class StockSyncResponse(
    /** One result per op, same order. */
    val results: List<StockOpResult>,
    val serverNow: Long,
    /** Device clock minus server clock, as measured on this request. */
    val clockOffsetMillis: Long,
)

interface StockApi {
    /** Ops are decided in list order, requests in arrival order. Throws [RemoteUnavailable] when offline. */
    suspend fun pushStock(request: StockSyncRequest): StockSyncResponse
}

/**
 * How much clock error the server tolerates. [toleranceMillis] covers network delay and small drift.
 * A device whose clock is more than [maxOffsetMillis] from the server, or whose offset moved by more than
 * [toleranceMillis] since its last sync, has its done-times flagged.
 */
data class ClockPolicy(
    val toleranceMillis: Long = 120_000,
    val maxOffsetMillis: Long = 900_000,
)
