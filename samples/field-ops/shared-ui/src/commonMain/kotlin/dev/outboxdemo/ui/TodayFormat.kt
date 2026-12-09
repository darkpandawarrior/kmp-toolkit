package dev.outboxdemo.ui

import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import dev.storeops.core.domain.TaskStatus

fun kindLabel(kind: TaskKind): String =
    when (kind) {
        TaskKind.PRICE_CHANGE -> "Price change"
        TaskKind.PLANOGRAM_RESET -> "Shelf layout"
        TaskKind.PROMO_SETUP -> "Promotion"
        TaskKind.SHELF_COUNT -> "Stock count"
        TaskKind.OUT_OF_STOCK_CHECK -> "Out-of-stock check"
    }

fun statusLabel(status: TaskStatus): String =
    when (status) {
        TaskStatus.ASSIGNED -> "To do"
        TaskStatus.IN_PROGRESS -> "In progress"
        TaskStatus.SUBMITTED -> "Done, waiting for review"
        TaskStatus.APPROVED -> "Approved"
        TaskStatus.REJECTED -> "Sent back"
        TaskStatus.ESCALATED -> "Passed to a manager"
    }

fun StoreTask.isDone(): Boolean = status == TaskStatus.SUBMITTED || status == TaskStatus.APPROVED

// All demo tasks are in the Kolkata store zone (UTC+5:30, no daylight saving), so the clock time is plain arithmetic.
// ponytail: the Android Format.kt uses java.time; a real multi-zone app would use kotlinx-datetime here.
private fun clockTime(millis: Long): String {
    val minuteOfDay = (((millis + 19_800_000L) / 60_000L) % 1440L).toInt()
    val h24 = minuteOfDay / 60
    val h12 = if (h24 % 12 == 0) 12 else h24 % 12
    val m = (minuteOfDay % 60).toString().padStart(2, '0')
    return "$h12:$m ${if (h24 < 12) "am" else "pm"}"
}

/** "16 h overdue", "Due in 40 min", or "Due 1:10 pm". */
fun dueLine(
    task: StoreTask,
    now: Long,
): String {
    val ahead = task.dueAt - now
    return when {
        task.isDone() -> "Due ${clockTime(task.dueAt)}"
        ahead < 60_000 && ahead > -60_000 -> "Due now"
        ahead < 0 -> {
            val mins = -ahead / 60_000
            if (mins < 60) "$mins min overdue" else "${mins / 60} h overdue"
        }
        ahead < 3 * 3_600_000L -> "Due in ${(ahead + 59_999) / 60_000} min"
        else -> "Due ${clockTime(task.dueAt)}"
    }
}
