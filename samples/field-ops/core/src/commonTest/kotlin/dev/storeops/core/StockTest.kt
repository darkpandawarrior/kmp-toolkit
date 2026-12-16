package dev.storeops.core

import dev.storeops.core.domain.AdjustmentReason
import dev.storeops.core.domain.ReconciliationKind
import dev.storeops.core.domain.ReconciliationStatus
import dev.storeops.core.domain.StockLevel
import dev.storeops.core.domain.StockRecordKind
import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.sync.RemoteUnavailable
import dev.storeops.core.sync.ReservationState
import dev.storeops.core.sync.StockApi
import dev.storeops.core.sync.StockDesk
import dev.storeops.core.sync.StockOpResult
import dev.storeops.core.sync.StockSyncRequest
import dev.storeops.core.sync.StockSyncResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE

/** One server with its own clock, and phones whose clocks may be wrong. Time moves by hand, for all of them. */
private class StockWorld {
    val serverClock = TestClock()
    val server = FakeStoreServer(serverClock)
    private val phones = mutableListOf<StockPhone>()

    /** [skewMillis] is how far this phone's clock is ahead of the server's (negative: behind). */
    fun phone(
        name: String,
        skewMillis: Long = 0,
    ): StockPhone = StockPhone(name, TestClock(serverClock.now + skewMillis), server).also { phones += it }

    fun advance(millis: Long) {
        serverClock.advance(millis)
        phones.forEach { it.clock.advance(millis) }
    }
}

private class StockPhone(
    val name: String,
    val clock: TestClock,
    private val server: StockApi,
) {
    private var n = 0
    val desk = StockDesk(name, clock, newId = { "$name-op-${++n}" })

    suspend fun sync() = desk.sync(server)
}

/** Passes the request to the real server, then loses the answer on the way back. Once. */
private class LosesTheAnswer(private val inner: StockApi) : StockApi {
    private var armed = true

    override suspend fun pushStock(request: StockSyncRequest): StockSyncResponse {
        val response = inner.pushStock(request)
        if (armed) {
            armed = false
            throw RemoteUnavailable("answer lost")
        }
        return response
    }
}

private fun StockDesk.suspectReason(opId: String): String? = (answer(opId) as StockOpResult.Accepted).suspectReason

class StockTest {
    // ---- facts: removals and counts are never refused ----

    @Test
    fun bothOfflineRemovalsOfTheLastUnitsAreAcceptedAndOpenARecount() = runTest {
        val w = StockWorld()
        w.server.seedStock("butter", 2)
        val asha = w.phone("asha")
        val ravi = w.phone("ravi")
        w.advance(5 * MINUTE)
        val ashaRemoval = asha.desk.removeStock("butter", 2, AdjustmentReason.REMOVED, "Asha K.")
        w.advance(MINUTE)
        val raviRemoval = ravi.desk.removeStock("butter", 1, AdjustmentReason.REMOVED, "Ravi M.")
        w.advance(10 * MINUTE)

        asha.sync()
        assertEquals(0, w.server.stockLevel("butter").onHand)
        assertTrue(w.server.reconciliationTasks().isEmpty())

        ravi.sync()
        assertEquals(-1, w.server.stockLevel("butter").onHand)
        assertEquals(StockOpResult.Accepted(), asha.desk.answer(ashaRemoval))
        assertEquals(StockOpResult.Accepted(), ravi.desk.answer(raviRemoval))
        val tasks = w.server.reconciliationTasks()
        assertEquals(1, tasks.size)
        assertEquals("butter", tasks[0].sku)
        assertEquals(ReconciliationKind.RECOUNT, tasks[0].kind)
        assertEquals(ReconciliationStatus.OPEN, tasks[0].status)
        assertEquals(-1, tasks[0].onHandWhenRaised)

        // Someone counts the shelf after the task was raised. The count settles it.
        w.advance(MINUTE)
        asha.desk.count("butter", 0, "Asha K.")
        asha.sync()
        assertEquals(0, w.server.stockLevel("butter").onHand)
        assertEquals(ReconciliationStatus.RESOLVED, w.server.reconciliationTasks()[0].status)
    }

    @Test
    fun theLongerOfflinePersonActedFirstButOrderDoesNotChangeTheFacts() = runTest {
        class Outcome(
            val level: StockLevel,
            val actorsInArrivalOrder: List<String>,
            val ashaDoneAt: Long,
            val raviDoneAt: Long,
            val tasks: Int,
            val answers: List<StockOpResult?>,
        )

        suspend fun play(ashaSyncsFirst: Boolean): Outcome {
            val w = StockWorld()
            w.server.seedStock("butter", 3)
            val asha = w.phone("asha")
            val ravi = w.phone("ravi")
            w.advance(5 * MINUTE)
            val a = asha.desk.removeStock("butter", 1, AdjustmentReason.REMOVED, "Asha K.")
            w.advance(25 * MINUTE)
            val r = ravi.desk.removeStock("butter", 1, AdjustmentReason.REMOVED, "Ravi M.")
            w.advance(MINUTE)
            if (ashaSyncsFirst) {
                asha.sync()
                ravi.sync()
            } else {
                ravi.sync()
                asha.sync()
            }
            val history = w.server.stockHistory("butter")
            return Outcome(
                level = w.server.stockLevel("butter"),
                actorsInArrivalOrder = history.map { it.actor },
                ashaDoneAt = history.first { it.actor == "Asha K." }.doneAt,
                raviDoneAt = history.first { it.actor == "Ravi M." }.doneAt,
                tasks = w.server.reconciliationTasks().size,
                answers = listOf(asha.desk.answer(a), ravi.desk.answer(r)),
            )
        }

        val ashaFirst = play(ashaSyncsFirst = true)
        val raviFirst = play(ashaSyncsFirst = false)

        // Asha acted first but was offline longer, so Ravi's change reached the server first in the second run.
        assertEquals(listOf("server", "Asha K.", "Ravi M."), ashaFirst.actorsInArrivalOrder)
        assertEquals(listOf("server", "Ravi M.", "Asha K."), raviFirst.actorsInArrivalOrder)
        // Same stock either way, both removals counted, nobody lost anything, no recount needed.
        assertEquals(1, ashaFirst.level.onHand)
        assertEquals(ashaFirst.level, raviFirst.level)
        assertEquals(0, ashaFirst.tasks)
        assertEquals(0, raviFirst.tasks)
        assertEquals(listOf<StockOpResult?>(StockOpResult.Accepted(), StockOpResult.Accepted()), raviFirst.answers)
        // The done-times stay as the people recorded them, for audit.
        assertTrue(raviFirst.ashaDoneAt < raviFirst.raviDoneAt)
        assertEquals(ashaFirst.ashaDoneAt, raviFirst.ashaDoneAt)
    }

    @Test
    fun aRetriedRemovalIsAppliedOnce() = runTest {
        val w = StockWorld()
        w.server.seedStock("butter", 5)
        val asha = w.phone("asha")
        w.advance(MINUTE)
        val removal = asha.desk.removeStock("butter", 2, AdjustmentReason.REMOVED, "Asha K.")

        val first = asha.desk.sync(LosesTheAnswer(w.server))
        assertEquals("answer lost", first.error)
        assertEquals(1, asha.desk.pendingOps().size)
        assertNull(asha.desk.answer(removal))
        assertEquals(3, w.server.stockLevel("butter").onHand)

        val second = asha.sync()
        assertNull(second.error)
        assertEquals(1, second.accepted)
        assertEquals(StockOpResult.Accepted(), asha.desk.answer(removal))
        assertTrue(asha.desk.pendingOps().isEmpty())
        assertEquals(3, w.server.stockLevel("butter").onHand)
        assertEquals(1, w.server.stockHistory("butter").count { it.kind == StockRecordKind.DELTA })
    }

    @Test
    fun aCountAfterRemovalsResetsTheBaseline() = runTest {
        val w = StockWorld()
        w.server.seedStock("butter", 5)
        val asha = w.phone("asha")
        val ravi = w.phone("ravi")
        w.advance(MINUTE)
        asha.desk.removeStock("butter", 2, AdjustmentReason.REMOVED, "Asha K.")
        w.advance(MINUTE)
        ravi.desk.removeStock("butter", 1, AdjustmentReason.REMOVED, "Ravi M.")
        w.advance(MINUTE)
        asha.sync()
        ravi.sync()
        assertEquals(2, w.server.stockLevel("butter").onHand)

        // Ravi finds more in the backroom and counts 4. The count is the new baseline.
        w.advance(MINUTE)
        val count = ravi.desk.count("butter", 4, "Ravi M.")
        ravi.sync()
        val afterCount = w.server.stockLevel("butter")
        assertEquals(4, afterCount.onHand)
        assertEquals(count, afterCount.baselineOpId)
        assertEquals(0, afterCount.appliedDeltas)
        assertEquals(2, afterCount.absorbedDeltas)

        // A removal after the count is applied on top of it.
        w.advance(MINUTE)
        asha.desk.removeStock("butter", 1, AdjustmentReason.DAMAGED, "Asha K.")
        asha.sync()
        val end = w.server.stockLevel("butter")
        assertEquals(3, end.onHand)
        assertEquals(1, end.appliedDeltas)
        assertTrue(w.server.reconciliationTasks().isEmpty())
    }

    // ---- intents: the server decides, in arrival order ----

    @Test
    fun reservationsAreDecidedInServerArrivalOrder() = runTest {
        val w = StockWorld()
        w.server.seedStock("butter", 3)
        val asha = w.phone("asha")
        val ravi = w.phone("ravi")
        w.advance(MINUTE)
        val ashaReservation = asha.desk.reserve("butter", 2, "Asha K.")
        w.advance(20 * MINUTE)
        val raviReservation = ravi.desk.reserve("butter", 2, "Ravi M.")
        assertEquals(ReservationState.NotConfirmedYet, asha.desk.reservationState(ashaReservation))
        assertEquals(ReservationState.NotConfirmedYet, ravi.desk.reservationState(raviReservation))
        assertNull(asha.desk.reservationState("not-a-reservation"))

        // Asha asked first and was offline longer. Ravi reaches the server first, so Ravi wins.
        w.advance(MINUTE)
        ravi.sync()
        asha.sync()
        assertEquals(ReservationState.Confirmed, ravi.desk.reservationState(raviReservation))
        assertEquals(ReservationState.Rejected("only 1 left"), asha.desk.reservationState(ashaReservation))
        val level = w.server.stockLevel("butter")
        assertEquals(3, level.onHand)
        assertEquals(2, level.reserved)
        assertEquals(1, level.available)
        assertEquals(1, w.server.stockHistory("butter").size)

        // What is really left can still be reserved.
        val ashaAgain = asha.desk.reserve("butter", 1, "Asha K.")
        asha.sync()
        assertEquals(ReservationState.Confirmed, asha.desk.reservationState(ashaAgain))
        assertEquals(0, w.server.stockLevel("butter").available)
    }

    @Test
    fun aRetriedReservationKeepsItsFirstAnswer() = runTest {
        val w = StockWorld()
        w.server.seedStock("butter", 2)
        val asha = w.phone("asha")
        w.advance(MINUTE)
        val reservation = asha.desk.reserve("butter", 2, "Asha K.")

        assertEquals("answer lost", asha.desk.sync(LosesTheAnswer(w.server)).error)
        assertEquals(ReservationState.NotConfirmedYet, asha.desk.reservationState(reservation))

        // The server now has nothing left to give. A re-decision would say "only 0 left". It must repeat Confirmed.
        asha.sync()
        assertEquals(ReservationState.Confirmed, asha.desk.reservationState(reservation))
        assertEquals(2, w.server.stockLevel("butter").reserved)
    }

    // ---- clocks: done-time is for audit, the server's offset orders things ----

    @Test
    fun aSuspectDeviceClockDoesNotWinTheLatestCount() = runTest {
        val w = StockWorld()
        w.server.seedStock("butter", 5)
        val asha = w.phone("asha", skewMillis = 3 * HOUR)
        val ravi = w.phone("ravi")
        w.advance(10 * MINUTE)
        val ashaCount = asha.desk.count("butter", 9, "Asha K.")
        w.advance(10 * MINUTE)
        val raviCount = ravi.desk.count("butter", 4, "Ravi M.")
        w.advance(MINUTE)
        ravi.sync()
        asha.sync()

        // By raw done-time Asha's count is the newest of all. It is flagged, kept, and not used.
        val counts = w.server.stockHistory("butter").filter { it.kind == StockRecordKind.COUNT }
        assertEquals(ashaCount, counts.maxByOrNull { it.doneAt }!!.opId)
        assertNotNull(asha.desk.suspectReason(ashaCount))
        assertNull(ravi.desk.suspectReason(raviCount))
        val level = w.server.stockLevel("butter")
        assertEquals(4, level.onHand)
        assertEquals(raviCount, level.baselineOpId)
        assertEquals(listOf(ashaCount), w.server.stockReviewQueue().map { it.opId })
        assertEquals(3 * HOUR, w.server.deviceClock("asha")!!.offsetMillis)
        assertEquals(0L, w.server.deviceClock("ravi")!!.offsetMillis)
    }

    @Test
    fun aCountAndARemovalInTheSameMinuteUseServerOffsetOrdering() = runTest {
        val w = StockWorld()
        val start = w.serverClock.now
        w.server.seedStock("butter", 5)
        val asha = w.phone("asha", skewMillis = 5 * MINUTE)
        val ravi = w.phone("ravi")
        w.advance(10_000)
        val removal = asha.desk.removeStock("butter", 1, AdjustmentReason.REMOVED, "Asha K.")
        w.advance(10_000)
        val count = ravi.desk.count("butter", 4, "Ravi M.")
        w.advance(MINUTE)
        ravi.sync()
        asha.sync()

        val history = w.server.stockHistory("butter")
        val removalRecord = history.first { it.opId == removal }
        val countRecord = history.first { it.opId == count }
        // On the raw phone clocks the removal looks like it came after the count. It did not.
        assertTrue(removalRecord.doneAt > countRecord.doneAt)
        assertEquals(start + 10_000, removalRecord.effectiveAt)
        assertEquals(start + 20_000, countRecord.effectiveAt)
        val level = w.server.stockLevel("butter")
        assertEquals(4, level.onHand)
        assertEquals(0, level.appliedDeltas)
        assertEquals(1, level.absorbedDeltas)
        assertTrue(w.server.reconciliationTasks().isEmpty())
        assertEquals(5 * MINUTE, w.server.deviceClock("asha")!!.offsetMillis)
    }

    @Test
    fun aDoneTimeBeforeTheTaskExistedIsFlagged() = runTest {
        val w = StockWorld()
        w.server.seedStock("butter", 5)
        val ravi = w.phone("ravi")
        w.advance(MINUTE)
        ravi.clock.advance(-HOUR)
        val count = ravi.desk.count("butter", 9, "Ravi M.", taskId = "task-4")
        ravi.clock.advance(HOUR)
        ravi.sync()

        assertEquals("the done-time is before the task existed", ravi.desk.suspectReason(count))
        assertEquals(5, w.server.stockLevel("butter").onHand)
    }

    @Test
    fun aFutureDoneTimeIsFlaggedButTheFactStillCounts() = runTest {
        val w = StockWorld()
        w.server.seedStock("butter", 5)
        val ravi = w.phone("ravi")
        w.advance(MINUTE)
        ravi.clock.advance(HOUR)
        val removal = ravi.desk.removeStock("butter", 1, AdjustmentReason.REMOVED, "Ravi M.")
        ravi.clock.advance(-HOUR)
        ravi.sync()

        assertEquals("the done-time is in the future", ravi.desk.suspectReason(removal))
        assertEquals(4, w.server.stockLevel("butter").onHand)
        val record = w.server.stockReviewQueue().single()
        assertEquals(w.serverClock.now, record.effectiveAt)
    }

    @Test
    fun aClockThatJumpsBetweenSyncsFlagsTheBatch() = runTest {
        val w = StockWorld()
        w.server.seedStock("butter", 5)
        val ravi = w.phone("ravi")
        w.advance(MINUTE)
        val first = ravi.desk.count("butter", 5, "Ravi M.")
        ravi.sync()
        assertNull(ravi.desk.suspectReason(first))

        // Someone changes the phone's clock by ten minutes. Not enough to be "far off", enough to be a jump.
        ravi.clock.advance(10 * MINUTE)
        val second = ravi.desk.adjust("butter", -1, AdjustmentReason.DAMAGED, "Ravi M.")
        ravi.sync()
        assertEquals("the device clock moved 10 min since its last sync", ravi.desk.suspectReason(second))
        assertEquals(4, w.server.stockLevel("butter").onHand)
    }

    @Test
    fun aLateRemovalThatContradictsTheLatestCountOpensARecount() = runTest {
        val w = StockWorld()
        w.server.seedStock("butter", 5)
        val asha = w.phone("asha")
        val ravi = w.phone("ravi")
        w.advance(MINUTE)
        asha.desk.removeStock("butter", 1, AdjustmentReason.REMOVED, "Asha K.")
        w.advance(9 * MINUTE)
        ravi.desk.count("butter", 5, "Ravi M.")
        w.advance(MINUTE)
        ravi.sync()
        assertTrue(w.server.reconciliationTasks().isEmpty())

        // Asha's earlier removal arrives late. The count says 5, the book says 4. Nobody is blamed, someone recounts.
        asha.sync()
        assertEquals(5, w.server.stockLevel("butter").onHand)
        val task = w.server.reconciliationTasks().single()
        assertEquals(ReconciliationStatus.OPEN, task.status)
        assertTrue(task.reason.contains("contradicts"))
    }

    // ---- the network ----

    @Test
    fun aSyncThatCannotReachTheServerKeepsEverythingQueued() = runTest {
        val w = StockWorld()
        w.server.seedStock("butter", 3)
        val asha = w.phone("asha")
        w.advance(MINUTE)
        val removal = asha.desk.removeStock("butter", 1, AdjustmentReason.REMOVED, "Asha K.")
        val reservation = asha.desk.reserve("butter", 1, "Asha K.")

        w.server.setOnline(false)
        assertEquals("offline", asha.sync().error)
        assertEquals(2, asha.desk.pendingOps().size)
        assertEquals(ReservationState.NotConfirmedYet, asha.desk.reservationState(reservation))

        w.server.setOnline(true)
        val report = asha.sync()
        assertEquals(2, report.sent)
        assertEquals(StockOpResult.Accepted(), asha.desk.answer(removal))
        assertEquals(ReservationState.Confirmed, asha.desk.reservationState(reservation))
        assertTrue(asha.desk.pendingOps().isEmpty())
    }
}
