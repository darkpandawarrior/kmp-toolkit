package dev.storeops.core.sync

import dev.storeops.core.domain.Evidence
import dev.storeops.core.domain.EvidenceItem

enum class DataKind { TASK_STATUS, SHELF_COUNT, EVIDENCE, REFERENCE_DATA }

enum class ConflictRule {
    /** The server owns the value. A write carries the version it was based on; a stale write loses. */
    SERVER_OWNED_VERSION_CHECK,

    /** Every observation is kept. The "current" value per SKU is the latest by observedAt. Nobody is overwritten. */
    KEEP_ALL_LATEST_BY_OBSERVED_AT,

    /** Only ever added. Nothing to conflict with. */
    APPEND_ONLY,

    /** The server's copy replaces the phone's copy. The phone never writes it. */
    SERVER_WINS,
}

/** The conflict policy per kind of data, as code. Both the engine and the fake server read it. */
object ConflictPolicy {
    fun dataKind(kind: OpKind): DataKind =
        when (kind) {
            OpKind.TRANSITION -> DataKind.TASK_STATUS
            OpKind.ADD_SHELF_COUNT -> DataKind.SHELF_COUNT
            OpKind.ADD_PHOTO, OpKind.ADD_BARCODE_SCAN, OpKind.ADD_NOTE -> DataKind.EVIDENCE
        }

    fun rule(kind: DataKind): ConflictRule =
        when (kind) {
            DataKind.TASK_STATUS -> ConflictRule.SERVER_OWNED_VERSION_CHECK
            DataKind.SHELF_COUNT -> ConflictRule.KEEP_ALL_LATEST_BY_OBSERVED_AT
            DataKind.EVIDENCE -> ConflictRule.APPEND_ONLY
            DataKind.REFERENCE_DATA -> ConflictRule.SERVER_WINS
        }

    fun needsVersionCheck(kind: OpKind): Boolean = rule(dataKind(kind)) == ConflictRule.SERVER_OWNED_VERSION_CHECK

    /** Latest observation per SKU by observedAt; a tie goes to the larger evidenceId so every device agrees. */
    fun latestShelfCounts(items: Collection<EvidenceItem>): Map<String, EvidenceItem> {
        val out = LinkedHashMap<String, EvidenceItem>()
        for (item in items) {
            val e = item.evidence as? Evidence.ShelfCount ?: continue
            val current = out[e.sku]
            if (current == null || newer(item, current)) out[e.sku] = item
        }
        return out
    }

    private fun newer(
        a: EvidenceItem,
        b: EvidenceItem,
    ): Boolean {
        val x = (a.evidence as Evidence.ShelfCount).observedAt
        val y = (b.evidence as Evidence.ShelfCount).observedAt
        return x > y || (x == y && a.evidenceId > b.evidenceId)
    }
}
