package dev.outboxdemo.dropins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandoverTest {
    @Test
    fun quietShift() {
        val text = buildHandoverText(HandoverFacts("6:00 pm", 8, 8, emptyList(), 0, 0, 0))
        assertTrue(text.contains("Done: 8 of 8 tasks."))
        assertTrue(text.contains("Overdue: none."))
        assertTrue(text.contains("Waiting to sync: nothing"))
        assertTrue(text.contains("Set aside: nothing."))
        assertTrue(text.contains("Recounts opened: none."))
    }

    @Test
    fun busyShift() {
        val text = buildHandoverText(HandoverFacts("6:00 pm", 3, 9, listOf("A", "B", "C", "D"), 1, 2, 1))
        assertTrue(text.contains("Overdue: 4. A; B; C; and 1 more."))
        assertTrue(text.contains("Waiting to sync: 1 change saved"))
        assertTrue(text.contains("Set aside: 2 changes"))
        assertTrue(text.contains("Recounts opened: 1."))
        assertEquals(false, text.contains("—"))
    }
}
