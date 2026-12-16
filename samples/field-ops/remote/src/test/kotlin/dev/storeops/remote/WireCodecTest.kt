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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Writes to text and reads back, so the test covers the JSON as well as the field mapping. */
private fun <T> through(
    value: T,
    encode: (T) -> Map<String, Any?>,
    decode: (Map<String, Any?>) -> T,
): T = decode(Json.parse(Json.write(encode(value))).asObj())

class WireCodecTest {
    private val task =
        StoreTask("task-1", "store-014", TaskKind.SHELF_COUNT, "Count \"oil\"\nline two", "Aisle 5, bay A", Priority.HIGH, 1_796_617_800_000L, "Asia/Kolkata", TaskStatus.ASSIGNED, 3, "Asha K.", listOf("Count", "Enter é"))

    @Test
    fun jsonRoundTripsTextWithQuotesNewlinesAndUnicode() {
        val v = mapOf("a" to "he said \"hi\"\n\ttab \\ slash é \u0001", "b" to listOf(1L, -2L, 2.5, true, false, null), "c" to emptyMap<String, Any?>())
        assertEquals(v, Json.parse(Json.write(v)))
    }

    @Test
    fun jsonRejectsGarbageInsteadOfGuessing() {
        assertThrows(IllegalArgumentException::class.java) { Json.parse("{\"a\":1} x") }
        assertThrows(IllegalArgumentException::class.java) { Json.parse("{\"a\" 1}") }
    }

    @Test
    fun opAndEveryOpResultRoundTrip() {
        val op = Op("op-1", "task-1", OpKind.TRANSITION, 3, "to=DONE", 1_796_617_800_000L, 2)
        assertEquals(op, through(op, { WireCodec.op(it) }, { WireCodec.op(it) }))
        val results = listOf(OpResult.Applied(4), OpResult.Duplicate(4), OpResult.Conflict(task), OpResult.Rejected("no", true))
        for (r in results) assertEquals(r, through(r, { WireCodec.opResult(it) }, { WireCodec.opResult(it) }))
    }

    @Test
    fun aChangePageWithEveryEvidenceKindRoundTrips() {
        val ev =
            listOf(
                Evidence.Photo("local-1", "ab".repeat(32), 1234, UploadState.UPLOADED),
                Evidence.BarcodeScan("8901234567890", "EAN_13"),
                Evidence.ShelfCount("butter-500g", 3, 1_796_617_800_000L),
                Evidence.Note("a note"),
            ).mapIndexed { i, e -> EvidenceItem("e$i", "task-1", "device-a", 1_796_617_800_000L + i, e) }
        val page = ChangePage(listOf(task), listOf("task-9"), ev, "12", true)
        assertEquals(page, through(page, { WireCodec.changePage(it) }, { WireCodec.changePage(it) }))
    }

    @Test
    fun stockRequestsAndAnswersRoundTrip() {
        val ops =
            listOf(
                StockOp.Adjust("a", StockAdjustment("butter-500g", -2, AdjustmentReason.REMOVED, 100, "Ravi", null)),
                StockOp.Count("b", StockCount("butter-500g", 4, 200, "Ravi", "task-1")),
                StockOp.Reserve("c", ReserveStock("butter-500g", 2, "Ravi")),
            )
        val req = StockSyncRequest("ravi", 300, ops)
        assertEquals(req, through(req, { WireCodec.stockRequest(it) }, { WireCodec.stockRequest(it) }))
        val answers = listOf(StockOpResult.Accepted(null), StockOpResult.Accepted("clock"), StockOpResult.Confirmed("c"), StockOpResult.Rejected("only 1 left"), StockOpResult.Duplicate(StockOpResult.Confirmed("c")))
        val res = StockSyncResponse(answers, 400, -5)
        assertEquals(res, through(res, { WireCodec.stockResponse(it) }, { WireCodec.stockResponse(it) }))
    }
}
