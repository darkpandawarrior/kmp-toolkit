package dev.storeops.core.domain

// Domain model for a field-store task app. Pure Kotlin: no Android, no Room, no java.time.

enum class TaskKind { PRICE_CHANGE, PLANOGRAM_RESET, PROMO_SETUP, SHELF_COUNT, OUT_OF_STOCK_CHECK }

enum class Priority(val rank: Int) { HIGH(0), MEDIUM(1), LOW(2) }

enum class TaskStatus {
    ASSIGNED,
    IN_PROGRESS,
    SUBMITTED,
    APPROVED,
    REJECTED,
    ESCALATED,
    ;

    /** Still moving. APPROVED and ESCALATED are end states in this model. */
    val isOpen: Boolean get() = this == ASSIGNED || this == IN_PROGRESS || this == SUBMITTED || this == REJECTED
}

/**
 * One task for one store. [version] is owned by the server: the device never bumps it.
 * [dueAt] is epoch millis; [dueTimeZone] is the store's zone id (for example "Asia/Kolkata"),
 * kept next to the instant so "due 10:30" is shown in store time, not phone time.
 */
data class StoreTask(
    val id: String,
    val storeId: String,
    val kind: TaskKind,
    val title: String,
    val location: String,
    val priority: Priority,
    val dueAt: Long,
    val dueTimeZone: String,
    val status: TaskStatus,
    val version: Long,
    val assignee: String,
    val steps: List<String>,
) {
    fun isOverdue(now: Long): Boolean = status.isOpen && dueAt < now
}

enum class UploadState { PENDING, UPLOADING, UPLOADED, FAILED }

/** What a person recorded while doing the task. Append-only: nothing here is edited after the fact. */
sealed interface Evidence {
    data class Photo(
        val localId: String,
        val sha256: String,
        val sizeBytes: Long,
        val uploadState: UploadState,
    ) : Evidence

    data class BarcodeScan(
        val code: String,
        val symbology: String,
    ) : Evidence

    /** An OBSERVATION of what is on the shelf at [observedAt]. Not a delta. */
    data class ShelfCount(
        val sku: String,
        val observedQty: Int,
        val observedAt: Long,
    ) : Evidence

    data class Note(
        val text: String,
    ) : Evidence
}

/** One evidence record with who and when. [evidenceId] is a UUID made on the device. */
data class EvidenceItem(
    val evidenceId: String,
    val taskId: String,
    val deviceId: String,
    val createdAt: Long,
    val evidence: Evidence,
)
