package dev.storeops.remote

import dev.storeops.core.domain.AdjustmentReason
import dev.storeops.core.domain.Evidence
import dev.storeops.core.domain.EvidenceItem
import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.ReserveStock
import dev.storeops.core.domain.StockAdjustment
import dev.storeops.core.domain.StockCount
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.domain.UploadState
import dev.storeops.core.sync.ChangePage
import dev.storeops.core.sync.Op
import dev.storeops.core.sync.OpKind
import dev.storeops.core.sync.OpResult
import dev.storeops.core.sync.StockOp
import dev.storeops.core.sync.StockOpResult
import dev.storeops.core.sync.StockSyncRequest
import dev.storeops.core.sync.StockSyncResponse

/**
 * The sync contract on the wire. Every core type that crosses the network has an encode and a decode here, in plain
 * JSON maps. Contract:
 *   POST /v1/ops                 {"ops":[Op]}                          -> {"results":[OpResult]}
 *   GET  /v1/changes?cursor=&limit=                                    -> ChangePage
 *   POST /v1/stock/reserve       StockSyncRequest (any stock ops)      -> StockSyncResponse
 *   GET  /health                                                       -> {"ok":true,...}
 */
object WireCodec {
    // ---- Ops and their results ----

    fun op(o: Op): Map<String, Any?> =
        mapOf("opId" to o.opId, "entityId" to o.entityId, "kind" to o.kind.name, "baseVersion" to o.baseVersion, "payload" to o.payload, "createdAt" to o.createdAt, "attempts" to o.attempts)

    fun op(m: Map<String, Any?>): Op = Op(m.str("opId"), m.str("entityId"), OpKind.valueOf(m.str("kind")), m.long("baseVersion"), m.str("payload"), m.long("createdAt"), m.int("attempts"))

    fun opResult(r: OpResult): Map<String, Any?> =
        when (r) {
            is OpResult.Applied -> mapOf("t" to "applied", "newVersion" to r.newVersion)
            is OpResult.Duplicate -> mapOf("t" to "duplicate", "appliedVersion" to r.appliedVersion)
            is OpResult.Conflict -> mapOf("t" to "conflict", "serverTask" to task(r.serverTask))
            is OpResult.Rejected -> mapOf("t" to "rejected", "reason" to r.reason, "permanent" to r.permanent)
        }

    fun opResult(m: Map<String, Any?>): OpResult =
        when (val t = m.str("t")) {
            "applied" -> OpResult.Applied(m.long("newVersion"))
            "duplicate" -> OpResult.Duplicate(m.long("appliedVersion"))
            "conflict" -> OpResult.Conflict(task(m.obj("serverTask")))
            "rejected" -> OpResult.Rejected(m.str("reason"), m.bool("permanent"))
            else -> error("unknown op result '$t'")
        }

    // ---- Tasks, evidence and the change feed ----

    fun task(t: StoreTask): Map<String, Any?> =
        mapOf(
            "id" to t.id, "storeId" to t.storeId, "kind" to t.kind.name, "title" to t.title, "location" to t.location,
            "priority" to t.priority.name, "dueAt" to t.dueAt, "dueTimeZone" to t.dueTimeZone, "status" to t.status.name,
            "version" to t.version, "assignee" to t.assignee, "steps" to t.steps,
        )

    fun task(m: Map<String, Any?>): StoreTask =
        StoreTask(
            m.str("id"), m.str("storeId"), TaskKind.valueOf(m.str("kind")), m.str("title"), m.str("location"),
            Priority.valueOf(m.str("priority")), m.long("dueAt"), m.str("dueTimeZone"), TaskStatus.valueOf(m.str("status")),
            m.long("version"), m.str("assignee"), m.list("steps").map { it as String },
        )

    fun evidence(e: EvidenceItem): Map<String, Any?> {
        val base = linkedMapOf<String, Any?>("evidenceId" to e.evidenceId, "taskId" to e.taskId, "deviceId" to e.deviceId, "createdAt" to e.createdAt)
        when (val x = e.evidence) {
            is Evidence.Photo -> base.putAll(mapOf("type" to "photo", "localId" to x.localId, "sha256" to x.sha256, "sizeBytes" to x.sizeBytes, "uploadState" to x.uploadState.name))
            is Evidence.BarcodeScan -> base.putAll(mapOf("type" to "barcode", "code" to x.code, "symbology" to x.symbology))
            is Evidence.ShelfCount -> base.putAll(mapOf("type" to "shelfCount", "sku" to x.sku, "observedQty" to x.observedQty, "observedAt" to x.observedAt))
            is Evidence.Note -> base.putAll(mapOf("type" to "note", "text" to x.text))
        }
        return base
    }

    fun evidence(m: Map<String, Any?>): EvidenceItem {
        val e: Evidence =
            when (val t = m.str("type")) {
                "photo" -> Evidence.Photo(m.str("localId"), m.str("sha256"), m.long("sizeBytes"), UploadState.valueOf(m.str("uploadState")))
                "barcode" -> Evidence.BarcodeScan(m.str("code"), m.str("symbology"))
                "shelfCount" -> Evidence.ShelfCount(m.str("sku"), m.int("observedQty"), m.long("observedAt"))
                "note" -> Evidence.Note(m.str("text"))
                else -> error("unknown evidence type '$t'")
            }
        return EvidenceItem(m.str("evidenceId"), m.str("taskId"), m.str("deviceId"), m.long("createdAt"), e)
    }

    fun changePage(p: ChangePage): Map<String, Any?> =
        mapOf(
            "upserts" to p.upserts.map { task(it) }, "tombstones" to p.tombstones, "evidence" to p.evidence.map { evidence(it) },
            "nextCursor" to p.nextCursor, "hasMore" to p.hasMore,
        )

    fun changePage(m: Map<String, Any?>): ChangePage =
        ChangePage(
            m.list("upserts").map { task(it.asObj()) }, m.list("tombstones").map { it as String },
            m.list("evidence").map { evidence(it.asObj()) }, m.str("nextCursor"), m.bool("hasMore"),
        )

    // ---- Stock ----

    fun stockOp(o: StockOp): Map<String, Any?> =
        when (o) {
            is StockOp.Adjust ->
                o.adjustment.let {
                    mapOf("t" to "adjust", "opId" to o.opId, "sku" to it.sku, "delta" to it.delta, "reason" to it.reason.name, "doneAt" to it.doneAt, "actor" to it.actor, "taskId" to it.taskId)
                }
            is StockOp.Count ->
                o.count.let {
                    mapOf("t" to "count", "opId" to o.opId, "sku" to it.sku, "observedQty" to it.observedQty, "doneAt" to it.doneAt, "actor" to it.actor, "taskId" to it.taskId)
                }
            is StockOp.Reserve -> o.reserve.let { mapOf("t" to "reserve", "opId" to o.opId, "sku" to it.sku, "qty" to it.qty, "actor" to it.actor) }
        }

    fun stockOp(m: Map<String, Any?>): StockOp =
        when (val t = m.str("t")) {
            "adjust" -> StockOp.Adjust(m.str("opId"), StockAdjustment(m.str("sku"), m.int("delta"), AdjustmentReason.valueOf(m.str("reason")), m.long("doneAt"), m.str("actor"), m.strOrNull("taskId")))
            "count" -> StockOp.Count(m.str("opId"), StockCount(m.str("sku"), m.int("observedQty"), m.long("doneAt"), m.str("actor"), m.strOrNull("taskId")))
            "reserve" -> StockOp.Reserve(m.str("opId"), ReserveStock(m.str("sku"), m.int("qty"), m.str("actor")))
            else -> error("unknown stock op '$t'")
        }

    fun stockResult(r: StockOpResult): Map<String, Any?> =
        when (r) {
            is StockOpResult.Accepted -> mapOf("t" to "accepted", "suspectReason" to r.suspectReason)
            is StockOpResult.Confirmed -> mapOf("t" to "confirmed", "reservationId" to r.reservationId)
            is StockOpResult.Rejected -> mapOf("t" to "rejected", "reason" to r.reason)
            is StockOpResult.Duplicate -> mapOf("t" to "duplicate", "original" to stockResult(r.original))
        }

    fun stockResult(m: Map<String, Any?>): StockOpResult =
        when (val t = m.str("t")) {
            "accepted" -> StockOpResult.Accepted(m.strOrNull("suspectReason"))
            "confirmed" -> StockOpResult.Confirmed(m.str("reservationId"))
            "rejected" -> StockOpResult.Rejected(m.str("reason"))
            "duplicate" -> StockOpResult.Duplicate(stockResult(m.obj("original")))
            else -> error("unknown stock result '$t'")
        }

    fun stockRequest(r: StockSyncRequest): Map<String, Any?> = mapOf("deviceId" to r.deviceId, "deviceClockAt" to r.deviceClockAt, "ops" to r.ops.map { stockOp(it) })

    fun stockRequest(m: Map<String, Any?>): StockSyncRequest = StockSyncRequest(m.str("deviceId"), m.long("deviceClockAt"), m.list("ops").map { stockOp(it.asObj()) })

    fun stockResponse(r: StockSyncResponse): Map<String, Any?> = mapOf("results" to r.results.map { stockResult(it) }, "serverNow" to r.serverNow, "clockOffsetMillis" to r.clockOffsetMillis)

    fun stockResponse(m: Map<String, Any?>): StockSyncResponse = StockSyncResponse(m.list("results").map { stockResult(it.asObj()) }, m.long("serverNow"), m.long("clockOffsetMillis"))
}

// ---- Typed reads from a parsed JSON map ----

@Suppress("UNCHECKED_CAST")
internal fun Any?.asObj(): Map<String, Any?> = this as? Map<String, Any?> ?: error("expected a JSON object")

internal fun Map<String, Any?>.str(k: String): String = this[k] as? String ?: error("missing text field '$k'")

internal fun Map<String, Any?>.strOrNull(k: String): String? = this[k] as? String

internal fun Map<String, Any?>.long(k: String): Long = (this[k] as? Number)?.toLong() ?: error("missing number field '$k'")

internal fun Map<String, Any?>.int(k: String): Int = long(k).toInt()

internal fun Map<String, Any?>.bool(k: String): Boolean = this[k] as? Boolean ?: error("missing true/false field '$k'")

internal fun Map<String, Any?>.list(k: String): List<Any?> = this[k] as? List<Any?> ?: error("missing list field '$k'")

internal fun Map<String, Any?>.obj(k: String): Map<String, Any?> = this[k].asObj()
