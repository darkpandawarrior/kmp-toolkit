package dev.outboxdemo

import org.junit.Assert.assertEquals
import org.junit.Test

class FakeServerTest {
    @Test
    fun firstDeliveryIsAppliedSecondIsDuplicate() {
        val s = FakeServer()
        assertEquals(ServerAnswer.APPLIED, s.receive("op-1", "a"))
        assertEquals(ServerAnswer.DUPLICATE, s.receive("op-1", "a"))
    }

    @Test
    fun duplicateDoesNotChangeWhatTheServerStored() {
        val s = FakeServer()
        s.receive("op-1", "a")
        s.receive("op-1", "different payload")
        assertEquals(listOf("op-1"), s.appliedOrder)
    }

    @Test
    fun serverSeesOpsInTheOrderTheyWereSent() {
        val s = FakeServer()
        listOf("op-1", "op-2", "op-3").forEach { s.receive(it, "x") }
        assertEquals(listOf("op-1", "op-2", "op-3"), s.appliedOrder)
    }

    @Test
    fun replayingAWholeBatchIsAllDuplicates() {
        val s = FakeServer()
        val batch = listOf("op-1", "op-2", "op-3")
        batch.forEach { s.receive(it, "x") }
        val answers = batch.map { s.receive(it, "x") }
        assertEquals(List(3) { ServerAnswer.DUPLICATE }, answers)
        assertEquals(batch, s.appliedOrder)
    }
}
