package dev.storeops.core.domain

// Scarce stock. Two kinds of thing arrive from a phone:
//   FACTS   (removed 2 from the shelf, counted 5): they already happened, so the server never refuses them.
//   INTENTS (reserve 2 for a customer): they promise the future, so the server decides, in arrival order.
// Done-times are for audit. They never decide a conflict. See CORE.md, "Scarce stock and clocks".

enum class AdjustmentReason { REMOVED, DAMAGED, RESTOCKED, FOUND, OTHER }

/**
 * A change in quantity that already happened. [delta] is negative for a removal. [doneAt] is the DEVICE clock
 * at the moment of the act. [taskId], when set, is the task the work was done under.
 */
data class StockAdjustment(
    val sku: String,
    val delta: Int,
    val reason: AdjustmentReason,
    val doneAt: Long,
    val actor: String,
    val taskId: String? = null,
)

/** An OBSERVATION: [observedQty] seen at [doneAt] (device clock). Not a delta. */
data class StockCount(
    val sku: String,
    val observedQty: Int,
    val doneAt: Long,
    val actor: String,
    val taskId: String? = null,
)

/** An intent: hold [qty] of [sku] for a customer. The server may say no. */
data class ReserveStock(
    val sku: String,
    val qty: Int,
    val actor: String,
)

enum class StockRecordKind { COUNT, DELTA }

/**
 * One stored fact. [doneAt] is what the device said. [effectiveAt] is the server's best estimate of when it
 * happened on the SERVER's clock (doneAt minus the device offset), or the arrival time if the done-time is
 * suspect. [arrival] is the server's arrival order. A non-null [suspectReason] means: flagged for review.
 */
data class StockRecord(
    val opId: String,
    val deviceId: String,
    val sku: String,
    val kind: StockRecordKind,
    /** The observed quantity for a COUNT, the signed change for a DELTA. */
    val value: Int,
    val reason: AdjustmentReason?,
    val actor: String,
    val doneAt: Long,
    val effectiveAt: Long,
    val receivedAt: Long,
    val arrival: Long,
    val suspectReason: String?,
) {
    val suspect: Boolean get() = suspectReason != null
}

/**
 * Stock for one SKU: the latest trusted count plus the deltas after it. [onHand] may be negative.
 * [available] is [onHand] minus confirmed reservations, also allowed to go below zero.
 * [absorbedDeltas] are deltas done before the latest count: kept, not applied again.
 */
data class StockLevel(
    val sku: String,
    val onHand: Int,
    val reserved: Int,
    val available: Int,
    val baselineOpId: String?,
    val appliedDeltas: Int,
    val absorbedDeltas: Int,
)

enum class ReconciliationKind { RECOUNT }

enum class ReconciliationStatus { OPEN, RESOLVED }

/** Work for a person: go and count the shelf. Negative or inconsistent stock raises one. It is not an error. */
data class ReconciliationTask(
    val id: String,
    val sku: String,
    val kind: ReconciliationKind,
    val reason: String,
    val raisedAt: Long,
    val onHandWhenRaised: Int,
    val status: ReconciliationStatus,
)

data class Reservation(
    val reservationId: String,
    val deviceId: String,
    val sku: String,
    val qty: Int,
    val actor: String,
)

/** What the server last learned about a device clock. [offsetMillis] = device clock minus server clock. */
data class DeviceClockReading(
    val deviceId: String,
    val offsetMillis: Long,
    val measuredAt: Long,
)
