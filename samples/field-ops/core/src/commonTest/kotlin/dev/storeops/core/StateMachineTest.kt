package dev.storeops.core

import dev.storeops.core.domain.Actor
import dev.storeops.core.domain.IllegalReason
import dev.storeops.core.domain.TaskStateMachine
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.domain.TaskStatus.APPROVED
import dev.storeops.core.domain.TaskStatus.ASSIGNED
import dev.storeops.core.domain.TaskStatus.ESCALATED
import dev.storeops.core.domain.TaskStatus.IN_PROGRESS
import dev.storeops.core.domain.TaskStatus.REJECTED
import dev.storeops.core.domain.TaskStatus.SUBMITTED
import dev.storeops.core.domain.TransitionResult
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

class StateMachineTest {
    private fun ok(from: TaskStatus, to: TaskStatus, actor: Actor) = TaskStateMachine.transition(from, to, actor) is TransitionResult.Allowed

    @Test
    fun legalMovesAreAllowed() {
        assertTrue(ok(ASSIGNED, IN_PROGRESS, Actor.DEVICE))
        assertTrue(ok(IN_PROGRESS, SUBMITTED, Actor.DEVICE))
        assertTrue(ok(REJECTED, IN_PROGRESS, Actor.DEVICE))
        assertTrue(ok(SUBMITTED, APPROVED, Actor.SERVER))
        assertTrue(ok(SUBMITTED, REJECTED, Actor.SERVER))
    }

    @Test
    fun illegalMovesReturnATypedResultWithAReason() {
        val skip = TaskStateMachine.transition(ASSIGNED, SUBMITTED, Actor.DEVICE) as TransitionResult.Illegal
        assertEquals(IllegalReason.NOT_A_VALID_MOVE, skip.reason)
        val back = TaskStateMachine.transition(APPROVED, IN_PROGRESS, Actor.SERVER) as TransitionResult.Illegal
        assertEquals(IllegalReason.NOT_A_VALID_MOVE, back.reason)
        val self = TaskStateMachine.transition(SUBMITTED, SUBMITTED, Actor.SERVER)
        assertTrue(self is TransitionResult.Illegal)
        assertTrue(skip.message.contains("ASSIGNED") && skip.message.contains("SUBMITTED"))
    }

    @Test
    fun theDeviceCannotApproveRejectOrEscalate() {
        for (to in listOf(APPROVED, REJECTED, ESCALATED)) {
            val from = if (to == ESCALATED) IN_PROGRESS else SUBMITTED
            val r = TaskStateMachine.transition(from, to, Actor.DEVICE) as TransitionResult.Illegal
            assertEquals(IllegalReason.SERVER_ONLY, r.reason)
        }
    }

    @Test
    fun everyOpenStateCanBeEscalatedByTheServerAndEndStatesCannot() {
        for (open in TaskStatus.entries.filter { it.isOpen }) assertTrue(ok(open, ESCALATED, Actor.SERVER), "$open")
        assertTrue(!ok(APPROVED, ESCALATED, Actor.SERVER))
        assertTrue(!ok(ESCALATED, IN_PROGRESS, Actor.SERVER))
    }

    @Test
    fun deviceMovesDriveTheButtons() {
        assertEquals(setOf(IN_PROGRESS), TaskStateMachine.deviceMoves(ASSIGNED))
        assertEquals(setOf(SUBMITTED), TaskStateMachine.deviceMoves(IN_PROGRESS))
        assertEquals(emptySet<TaskStatus>(), TaskStateMachine.deviceMoves(SUBMITTED))
        assertEquals(setOf(IN_PROGRESS), TaskStateMachine.deviceMoves(REJECTED))
    }
}
