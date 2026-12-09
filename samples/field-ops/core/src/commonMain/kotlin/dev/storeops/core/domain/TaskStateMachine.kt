package dev.storeops.core.domain

enum class Actor { DEVICE, SERVER }

enum class IllegalReason { NOT_A_VALID_MOVE, SERVER_ONLY }

sealed interface TransitionResult {
    data class Allowed(val from: TaskStatus, val to: TaskStatus) : TransitionResult

    data class Illegal(val from: TaskStatus, val to: TaskStatus, val reason: IllegalReason) : TransitionResult {
        val message: String
            get() =
                when (reason) {
                    IllegalReason.NOT_A_VALID_MOVE -> "A task cannot go from $from to $to."
                    IllegalReason.SERVER_ONLY -> "Only the server can move a task to $to."
                }
    }
}

/**
 * ASSIGNED -> IN_PROGRESS -> SUBMITTED -> APPROVED | REJECTED, REJECTED -> IN_PROGRESS,
 * any open state -> ESCALATED. APPROVED, REJECTED and ESCALATED are decided by the server
 * (the manager side), never by the phone. Pure function, no I/O.
 */
object TaskStateMachine {
    private val moves: Map<TaskStatus, Set<TaskStatus>> =
        mapOf(
            TaskStatus.ASSIGNED to setOf(TaskStatus.IN_PROGRESS, TaskStatus.ESCALATED),
            TaskStatus.IN_PROGRESS to setOf(TaskStatus.SUBMITTED, TaskStatus.ESCALATED),
            TaskStatus.SUBMITTED to setOf(TaskStatus.APPROVED, TaskStatus.REJECTED, TaskStatus.ESCALATED),
            TaskStatus.REJECTED to setOf(TaskStatus.IN_PROGRESS, TaskStatus.ESCALATED),
            TaskStatus.APPROVED to emptySet(),
            TaskStatus.ESCALATED to emptySet(),
        )

    private val serverOnly = setOf(TaskStatus.APPROVED, TaskStatus.REJECTED, TaskStatus.ESCALATED)

    fun transition(
        from: TaskStatus,
        to: TaskStatus,
        actor: Actor,
    ): TransitionResult =
        when {
            to !in moves.getValue(from) -> TransitionResult.Illegal(from, to, IllegalReason.NOT_A_VALID_MOVE)
            actor == Actor.DEVICE && to in serverOnly -> TransitionResult.Illegal(from, to, IllegalReason.SERVER_ONLY)
            else -> TransitionResult.Allowed(from, to)
        }

    /** Moves the phone may ask for from [from]. Drives which buttons the UI shows. */
    fun deviceMoves(from: TaskStatus): Set<TaskStatus> = moves.getValue(from) - serverOnly
}
