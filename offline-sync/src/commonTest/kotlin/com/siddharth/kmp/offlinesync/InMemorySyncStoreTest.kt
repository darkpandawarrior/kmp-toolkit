package com.siddharth.kmp.offlinesync

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

// The store contract, stated as tests on the in-memory reference.
class InMemorySyncStoreTest {
    private val store = newStore()
    private val doc = Doc("d1", "One", "me", 1)

    private fun op(
        id: String,
        kind: String = RENAME,
        base: Long = 1,
    ) = Op(id, "d1", kind, base, "p", 10)

    @Test
    fun aLocalChangeWritesEntityAttachmentAndOutboxTogether() =
        runTest {
            store.applyLocalChange(doc, op("o1", NOTE), Note("o1", "d1", "hi", 10, "me"))

            assertEquals(doc, store.entity("d1"))
            assertEquals(listOf("hi"), store.observeAttachments("d1").first().map { it.text })
            assertEquals(listOf("o1"), store.pendingOps(10).map { it.opId })
        }

    @Test
    fun markAppliedMovesTheLocalVersionAndTheLaterOpsOfThatEntity() =
        runTest {
            store.applyLocalChange(doc, op("o1"))
            store.applyLocalChange(doc, op("o2"))

            store.markApplied(op("o1"), newVersion = 2)

            assertEquals(2L, store.entity("d1")!!.version)
            assertEquals(listOf("o2"), store.pendingOps(10).map { it.opId })
            assertEquals(2L, store.pendingOps(10).single().baseVersion)
        }

    @Test
    fun markAppliedOfAnAppendOnlyOpLeavesVersionsAlone() =
        runTest {
            store.applyLocalChange(doc, op("o1", NOTE))
            store.applyLocalChange(doc, op("o2"))

            store.markApplied(op("o1", NOTE), newVersion = 5)

            assertEquals(1L, store.entity("d1")!!.version)
            assertEquals(1L, store.pendingOps(10).single().baseVersion)
        }

    @Test
    fun resolveConflictKeepsTheServerCopyAndRebasesWhatSurvives() =
        runTest {
            store.applyLocalChange(doc, op("o1"))
            store.applyLocalChange(doc, op("o2", NOTE))
            store.applyLocalChange(doc, op("o3"))
            val server = doc.copy(title = "Theirs", version = 4)

            val dropped = store.resolveConflict(op("o1"), server)

            assertEquals(1, dropped)
            assertEquals(server, store.entity("d1"))
            val left = store.pendingOps(10)
            assertEquals(listOf("o2"), left.map { it.opId })
            assertEquals(4L, left.single().baseVersion)
        }

    @Test
    fun deadLettersLeaveThePendingListAndComeBackOnRequeue() =
        runTest {
            store.applyLocalChange(doc, op("o1"))
            store.recordTransientFailure("o1", "boom")
            store.deadLetter("o1", "gave up")

            assertEquals(emptyList(), store.pendingOps(10))
            val dead = store.observeOutbox().first().single()
            assertEquals(OutboxStatus.DEAD, dead.status)
            assertEquals("gave up", dead.lastError)
            assertEquals(1, dead.op.attempts)

            store.requeueDeadLetter("o1")

            val back = store.pendingOps(10).single()
            assertEquals(0, back.attempts)
        }

    @Test
    fun anAttachmentIsNeverOverwrittenAndATombstoneRemovesTheEntityWithItsAttachments() =
        runTest {
            store.applyServerChanges(listOf(doc), emptyList(), listOf(Note("n1", "d1", "first", 1, "x")), "1")
            store.applyServerChanges(emptyList(), emptyList(), listOf(Note("n1", "d1", "changed", 2, "x")), "2")
            assertEquals(
                "first",
                store
                    .observeAttachments("d1")
                    .first()
                    .single()
                    .text,
            )

            store.applyServerChanges(emptyList(), listOf("d1"), emptyList(), "3")

            assertNull(store.entity("d1"))
            assertEquals(emptyList(), store.observeAttachments("d1").first())
            assertEquals("3", store.cursor())
        }
}
