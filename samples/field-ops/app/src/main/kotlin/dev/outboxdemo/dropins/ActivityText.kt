package dev.outboxdemo.dropins

import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.sync.OpKind

/** A verb for an Activity row. The log keeps no payload, so a status change reads the task's current status. */
fun activityVerb(
    kind: OpKind,
    status: TaskStatus?,
): String =
    when (kind) {
        OpKind.TRANSITION ->
            when (status) {
                TaskStatus.IN_PROGRESS -> "Started"
                TaskStatus.SUBMITTED, TaskStatus.APPROVED -> "Completed"
                else -> "Updated"
            }
        OpKind.ADD_PHOTO -> "Photo added to"
        OpKind.ADD_BARCODE_SCAN -> "Scan added to"
        OpKind.ADD_SHELF_COUNT -> "Counted"
        OpKind.ADD_NOTE -> "Note added to"
    }
