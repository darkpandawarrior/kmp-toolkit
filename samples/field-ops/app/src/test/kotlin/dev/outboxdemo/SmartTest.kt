package dev.outboxdemo

import dev.outboxdemo.smart.SimulatedShelfCheck
import dev.outboxdemo.smart.aisleOf
import dev.outboxdemo.smart.shiftSummary
import dev.outboxdemo.smart.suggestNext
import dev.outboxdemo.smart.walkOrder
import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import dev.storeops.core.domain.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartTest {
    private val now = 1_796_617_800_000L
    private val h = 3_600_000L

    private fun task(
        id: String,
        location: String,
        priority: Priority,
        dueAt: Long,
        kind: TaskKind = TaskKind.SHELF_COUNT,
        status: TaskStatus = TaskStatus.ASSIGNED,
    ) = StoreTask(id, "s", kind, "Task $id", location, priority, dueAt, "Asia/Kolkata", status, 1, "Asha", emptyList())

    @Test
    fun overdueBeatsPriorityAndPriorityBeatsDueTime() {
        val overdueLow = task("a", "Aisle 1", Priority.LOW, now - h)
        val soonHigh = task("b", "Aisle 2", Priority.HIGH, now + h)
        assertEquals("a", suggestNext(listOf(soonHigh, overdueLow), now, null)?.task?.id)
        val overdueHigh = task("c", "Aisle 3", Priority.HIGH, now - 2 * h)
        assertEquals("c", suggestNext(listOf(overdueLow, overdueHigh), now, null)?.task?.id)
    }

    @Test
    fun theNearerAisleWinsWhenEverythingElseTies() {
        val far = task("far", "Aisle 14", Priority.MEDIUM, now - h)
        val near = task("near", "Aisle 6, bay A", Priority.MEDIUM, now - h)
        val last = task("last", "Aisle 5, bay A", Priority.MEDIUM, now - 5 * h, status = TaskStatus.SUBMITTED)
        val s = suggestNext(listOf(far, near), now, last)!!
        assertEquals("near", s.task.id)
        assertTrue(s.reason, s.reason.startsWith("Overdue 1 h") && s.reason.contains("next aisle"))
    }

    @Test
    fun nothingOpenGivesNoSuggestion() {
        assertNull(suggestNext(listOf(task("x", "Aisle 1", Priority.LOW, now, status = TaskStatus.APPROVED)), now, null))
    }

    @Test
    fun walkOrderGoesFrontToBackAndDoneLast() {
        val ids =
            walkOrder(
                listOf(
                    task("a12", "Aisle 12", Priority.LOW, now),
                    task("done", "Aisle 1", Priority.LOW, now, status = TaskStatus.SUBMITTED),
                    task("front", "Front end-cap 3", Priority.LOW, now),
                    task("a3", "Aisle 3", Priority.LOW, now),
                ),
            ).map { it.id }
        assertEquals(listOf("front", "a3", "a12", "done"), ids)
        assertEquals(0, aisleOf("Front end-cap 3"))
        assertNull(aisleOf("Backroom"))
    }

    @Test
    fun theShiftSummaryNamesPriceChangesAndPromoRisk() {
        val tasks =
            listOf(
                task("p1", "Aisle 7", Priority.HIGH, now - h, TaskKind.PRICE_CHANGE),
                task("p2", "Aisle 12", Priority.LOW, now + h, TaskKind.PRICE_CHANGE),
                task("promo", "Front", Priority.HIGH, now + 2 * h, TaskKind.PROMO_SETUP),
            )
        val text = shiftSummary(tasks, now)!!
        assertTrue(text, text.startsWith("2 price changes left · promo at risk if not started by "))
        assertNull(shiftSummary(emptyList(), now))
    }

    @Test
    fun theSimulatedShelfCheckIsRepeatableAndARetakeIsClean() {
        val check = SimulatedShelfCheck()
        assertEquals(check.check("task-4", 0), check.check("task-4", 0))
        assertFalse(check.check("task-4", 0).complete)
        assertTrue(check.check("task-4", 1).complete)
    }
}
