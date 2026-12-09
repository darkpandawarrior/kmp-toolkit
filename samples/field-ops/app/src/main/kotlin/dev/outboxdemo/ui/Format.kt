package dev.outboxdemo.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.RemoveShoppingCart
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.ui.graphics.vector.ImageVector
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

fun kindIcon(kind: TaskKind): ImageVector =
    when (kind) {
        TaskKind.PRICE_CHANGE -> Icons.Outlined.Sell
        TaskKind.PLANOGRAM_RESET -> Icons.Outlined.ViewModule
        TaskKind.PROMO_SETUP -> Icons.Outlined.Campaign
        TaskKind.SHELF_COUNT -> Icons.Outlined.Inventory2
        TaskKind.OUT_OF_STOCK_CHECK -> Icons.Outlined.RemoveShoppingCart
    }

fun kindLabel(kind: TaskKind): String =
    when (kind) {
        TaskKind.PRICE_CHANGE -> "Price change"
        TaskKind.PLANOGRAM_RESET -> "Shelf layout"
        TaskKind.PROMO_SETUP -> "Promotion"
        TaskKind.SHELF_COUNT -> "Stock count"
        TaskKind.OUT_OF_STOCK_CHECK -> "Out-of-stock check"
    }

/** Clock time in the store's zone, for example "10:30 am". */
fun clockTime(
    millis: Long,
    zone: String = "Asia/Kolkata",
): String = timeFormat.format(Instant.ofEpochMilli(millis).atZone(ZoneId.of(zone))).lowercase(Locale.ENGLISH)

/** Finished on the phone (waiting for review) or approved. */
fun StoreTask.isDone(): Boolean = status == dev.storeops.core.domain.TaskStatus.SUBMITTED || status == dev.storeops.core.domain.TaskStatus.APPROVED

/** Overdue and still to be done. A task finished on the phone is not late any more. */
fun StoreTask.isLate(now: Long): Boolean = !isDone() && isOverdue(now)

private fun dayOffset(
    millis: Long,
    now: Long,
    zone: String,
): Long {
    val z = ZoneId.of(zone)
    val a = Instant.ofEpochMilli(millis).atZone(z).toLocalDate()
    val b = Instant.ofEpochMilli(now).atZone(z).toLocalDate()
    return a.toEpochDay() - b.toEpochDay()
}

/**
 * Short due text. Late: "16 h overdue". Within 3 hours: "Due in 40 min". Otherwise a clock time:
 * "Due 1:10 pm", "Due tomorrow, 9:00 am".
 */
fun dueLine(
    task: StoreTask,
    now: Long,
): String {
    val t = clockTime(task.dueAt, task.dueTimeZone)
    val ahead = task.dueAt - now
    return when {
        task.isLate(now) && now - task.dueAt < 60_000 -> "Due now"
        task.isLate(now) -> "${shortAge(now - task.dueAt)} overdue"
        ahead in 0 until 3 * 3_600_000L && !task.isDone() -> "Due in ${relativeAhead(ahead)}"
        dayOffset(task.dueAt, now, task.dueTimeZone) == 1L -> "Due tomorrow, $t"
        else -> "Due $t"
    }
}

/** "40 min", "1 h 20 min", "2 h". Rounds minutes up so "in 0 min" never shows. */
private fun relativeAhead(millis: Long): String {
    val mins = ((millis + 59_999) / 60_000).coerceAtLeast(1)
    val h = mins / 60
    val m = mins % 60
    return when {
        h == 0L -> "$m min"
        m == 0L -> "$h h"
        else -> "$h h $m min"
    }
}

/** The "next due" time for the Today card, for example "1:10 pm". Null when nothing open is still ahead. */
fun nextDueClock(
    tasks: List<StoreTask>,
    now: Long,
): String? =
    tasks
        .filter { !it.isDone() && it.status.isOpen && it.dueAt > now }
        .minByOrNull { it.dueAt }
        ?.let { clockTime(it.dueAt, it.dueTimeZone) }

/** "5 min", "2 h", "1 d". */
fun shortAge(millis: Long): String {
    val s = millis / 1000
    return when {
        s < 5 -> "just now"
        s < 60 -> "$s sec"
        s < 3600 -> "${s / 60} min"
        s < 86_400 -> "${s / 3600} h"
        else -> "${s / 86_400} d"
    }
}

fun opKindLabel(kind: dev.storeops.core.sync.OpKind): String =
    when (kind) {
        dev.storeops.core.sync.OpKind.TRANSITION -> "Status change"
        dev.storeops.core.sync.OpKind.ADD_PHOTO -> "Photo"
        dev.storeops.core.sync.OpKind.ADD_BARCODE_SCAN -> "Barcode scan"
        dev.storeops.core.sync.OpKind.ADD_SHELF_COUNT -> "Shelf count"
        dev.storeops.core.sync.OpKind.ADD_NOTE -> "Note"
    }

/** "Change to", "Photo on", ... the front half of a sentence in the sync log. */
fun opVerb(kind: dev.storeops.core.sync.OpKind): String =
    when (kind) {
        dev.storeops.core.sync.OpKind.TRANSITION -> "Change to"
        dev.storeops.core.sync.OpKind.ADD_PHOTO -> "Photo on"
        dev.storeops.core.sync.OpKind.ADD_BARCODE_SCAN -> "Scan on"
        dev.storeops.core.sync.OpKind.ADD_SHELF_COUNT -> "Count on"
        dev.storeops.core.sync.OpKind.ADD_NOTE -> "Note on"
    }
