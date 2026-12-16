package dev.storeops.core

import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.scenario.LineState
import dev.storeops.core.scenario.RecountView
import dev.storeops.core.scenario.ScenarioController
import dev.storeops.core.scenario.ScenarioFrame
import dev.storeops.core.scenario.ScenarioKind
import dev.storeops.core.scenario.ScenarioPlayer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

private suspend fun ScenarioPlayer.playAll(): List<ScenarioFrame> {
    val frames = mutableListOf(frame())
    while (canNext) frames += next()
    return frames
}

class ScenarioPlayerTest {
    @Test
    fun lastUnitsBothRemovalsAreAcceptedAndTheShelfGoesToMinusOne() =
        runTest {
            val frames = ScenarioPlayer.create(ScenarioKind.LAST_UNITS).playAll()
            assertEquals(listOf(3, 3, 3, 3, 1, -1, -1), frames.map { it.shelf.onHand })
            val end = frames.last()
            assertEquals(LineState.ACCEPTED, end.phones[0].lines.single().state)
            assertEquals(LineState.ACCEPTED, end.phones[1].lines.single().state)
            assertTrue(end.atEnd)
        }

    @Test
    fun lastUnitsEachPhoneSeesOnlyItsOwnRemovalUntilItSyncs() =
        runTest {
            val frames = ScenarioPlayer.create(ScenarioKind.LAST_UNITS).playAll()
            // After Ravi removes (step 3): both phones show 1 although the server still says 3.
            assertEquals(listOf(1, 1), frames[3].phones.map { it.shelf })
            assertEquals(3, frames[3].shelf.onHand)
            // After Asha syncs (step 5): her phone learns the server's figure. Ravi's phone is stale until it syncs.
            assertEquals(-1, frames[5].phones[0].shelf)
            assertEquals(1, frames[5].phones[1].shelf)
        }

    @Test
    fun lastUnitsDoneTimesStayAsTheyWereSaid() =
        runTest {
            val end = ScenarioPlayer.create(ScenarioKind.LAST_UNITS).playAll().last()
            assertEquals("10:02", end.phones[0].lines.single().time)
            assertEquals("10:30", end.phones[1].lines.single().time)
            assertEquals("15:05", end.time)
        }

    @Test
    fun lastUnitsOpensOneRecountAndAddsItToTodayOnTheLastStep() =
        runTest {
            val frames = ScenarioPlayer.create(ScenarioKind.LAST_UNITS).playAll()
            assertNull(frames[3].recount)
            assertEquals("Recount butter 500 g, system shows -1", frames[5].recount?.title)
            assertFalse(frames[5].addRecountToToday)
            assertTrue(frames[6].addRecountToToday)
        }

    @Test
    fun reserveTheServerDecidesInArrivalOrderNotAskingOrder() =
        runTest {
            val frames = ScenarioPlayer.create(ScenarioKind.RESERVE).playAll()
            // Asha asked first (step 2) but Ravi arrived first (step 4).
            assertEquals(LineState.NOT_CONFIRMED_YET, frames[3].phones[0].lines.single().state)
            assertEquals(LineState.NOT_CONFIRMED_YET, frames[3].phones[1].lines.single().state)
            assertEquals(LineState.CONFIRMED, frames[4].phones[1].lines.single().state)
            val ashaEnd = frames[5].phones[0].lines.single()
            assertEquals(LineState.NOT_CONFIRMED, ashaEnd.state)
            assertEquals("Only 1 left, not confirmed", ashaEnd.status)
            assertEquals(2, frames[5].shelf.held)
            assertNull(frames[5].recount)
        }

    @Test
    fun wrongClockCountIsKeptMarkedNeedsReviewAndNotUsedAsTheLatestCount() =
        runTest {
            val frames = ScenarioPlayer.create(ScenarioKind.WRONG_CLOCK).playAll()
            val end = frames.last()
            val ravi = end.phones[1].lines.single()
            assertEquals(LineState.NEEDS_REVIEW, ravi.state)
            assertEquals("13:30", ravi.time)
            assertEquals("The phone clock is 3 h ahead of the server", ravi.note)
            // The shelf is still Asha's count of 2, not Ravi's 4.
            assertEquals(2, end.shelf.onHand)
            assertEquals(1, end.shelf.reviewNotes.size)
            assertTrue(end.shelf.reviewNotes.single().contains("Ravi's count of 4"))
            assertEquals("3 h ahead", end.phones[1].clockNote)
        }

    @Test
    fun theFirstStepOfEveryScenarioStartsAtThreeOnTheShelf() =
        runTest {
            for (kind in ScenarioKind.entries) {
                val start = ScenarioPlayer.create(kind).frame()
                assertEquals(0, start.step)
                assertEquals(3, start.shelf.onHand)
                assertEquals("10:00", start.time)
            }
        }

    @Test
    fun restartGivesAFreshServerAndPhones() =
        runTest {
            val p = ScenarioPlayer.create(ScenarioKind.LAST_UNITS)
            p.playAll()
            val again = p.restart()
            assertEquals(0, again.step)
            assertEquals(3, again.shelf.onHand)
            assertTrue(again.phones.all { it.lines.isEmpty() })
            assertNull(again.recount)
        }

    @Test
    fun everyStepHasAPlainOneLineExplanation() =
        runTest {
            for (kind in ScenarioKind.entries) {
                for (f in ScenarioPlayer.create(kind).playAll()) {
                    assertTrue(f.explanation.isNotBlank() && !f.explanation.contains('\n'), "${kind} step ${f.step}")
                    assertFalse(f.explanation.contains('—'), "no em dash")
                }
            }
        }

    @Test
    fun theServerCanAddATaskOnceAndAPhoneWouldGetItOnItsNextPull() =
        runTest {
            val clock = TestClock()
            val server = newServer(clock)
            val task =
                StoreTask("task-recount-butter", "store-014", TaskKind.SHELF_COUNT, "Recount butter 500 g", "Aisle 12", Priority.HIGH, clock.now, "Asia/Kolkata", TaskStatus.ASSIGNED, 1, "Asha K.", listOf("Count it"))
            assertTrue(server.addTask(task))
            assertFalse(server.addTask(task))
            val page = server.pull(null, 100)
            assertEquals(1, page.upserts.count { it.id == "task-recount-butter" })
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ScenarioControllerTest {
    @Test
    fun autoPlayWalksToTheEndAndSendsTheRecountOnce() {
        val sent = mutableListOf<RecountView>()
        val scope = TestScope(StandardTestDispatcher())
        val c = ScenarioController(scope, autoDelayMillis = 1000) { sent += it }
        scope.runTest {
            c.open(ScenarioKind.LAST_UNITS)
            advanceUntilIdle()
            assertEquals(0, c.frame.value?.step)
            c.toggleAuto()
            advanceTimeBy(3500)
            assertTrue(c.auto.value)
            assertTrue((c.frame.value?.step ?: 0) in 1..5)
            advanceTimeBy(10_000)
            advanceUntilIdle()
            assertEquals(6, c.frame.value?.step)
            assertFalse(c.auto.value)
            assertEquals(1, sent.size)
            assertNotNull(sent.single().title)
        }
    }

    @Test
    fun nextStopsAtTheEndAndRestartGoesBackToStart() {
        val scope = TestScope(StandardTestDispatcher())
        val c = ScenarioController(scope)
        scope.runTest {
            c.open(ScenarioKind.WRONG_CLOCK)
            advanceUntilIdle()
            repeat(10) { c.next() }
            advanceUntilIdle()
            assertEquals(4, c.frame.value?.step)
            c.restart()
            advanceUntilIdle()
            assertEquals(0, c.frame.value?.step)
        }
    }
}
