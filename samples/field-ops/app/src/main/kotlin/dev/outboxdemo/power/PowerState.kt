package dev.outboxdemo.power

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * What the manager said, kept on the phone. The server owns the status (approved, sent back). It has no field
 * for the reason or the approver's name, so the demo keeps those here. A real server would send them with the task.
 */
object PowerState {
    const val MANAGER = "Meera"
    val sentBackReason = MutableStateFlow<Map<String, String>>(emptyMap())
    val approvedBy = MutableStateFlow<Map<String, String>>(emptyMap())

    fun approved(taskId: String) = approvedBy.update { it + (taskId to MANAGER) }

    fun sentBack(
        taskId: String,
        reason: String,
    ) = sentBackReason.update { it + (taskId to reason) }

    fun reset() {
        sentBackReason.value = emptyMap()
        approvedBy.value = emptyMap()
    }
}
