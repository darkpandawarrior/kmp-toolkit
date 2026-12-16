// Small "smart" helpers for the field app. Every one is a plain rule on data that is already on the phone.
// They are heuristics standing in for a future model: the screens call them through these signatures, so a
// learned ranker or an on-device vision model can replace the body without touching the UI.
// The ShelfCheck shape follows the owner's kmp-toolkit ai / ai-mlkit pattern (an interface plus a swappable
// implementation); here the only implementation is SimulatedShelfCheck.
package dev.outboxdemo.smart

import dev.outboxdemo.ui.clockTime
import dev.outboxdemo.ui.isDone
import dev.outboxdemo.ui.isLate
import dev.outboxdemo.ui.shortAge
import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import dev.storeops.core.domain.TaskStatus
import kotlin.math.abs
import kotlin.random.Random

/** Aisle number from a location such as "Aisle 7, bay B". The front of the store counts as aisle 0. Null if unknown. */
fun aisleOf(location: String): Int? {
    val m = Regex("""Aisle\s+(\d+)""", RegexOption.IGNORE_CASE).find(location)
    return when {
        m != null -> m.groupValues[1].toInt()
        location.contains("front", ignoreCase = true) -> 0
        else -> null
    }
}

/** One recommended task and the reason, written from the data. */
data class Suggestion(
    val task: StoreTask,
    val reason: String,
)

private const val DUE_BUCKET_MILLIS = 30 * 60_000L

/**
 * Picks the task to do next. Order: overdue first, then priority, then who is due soonest (in 30 minute
 * steps), then the shortest walk from [lastDone]'s aisle. Pure function: the same data gives the same answer.
 */
fun suggestNext(
    tasks: List<StoreTask>,
    now: Long,
    lastDone: StoreTask?,
): Suggestion? {
    val lastAisle = lastDone?.let { aisleOf(it.location) }

    fun walk(t: StoreTask): Int {
        val a = aisleOf(t.location)
        return if (lastAisle == null || a == null) Int.MAX_VALUE else abs(a - lastAisle)
    }

    val pick =
        tasks
            .filter { it.status.isOpen && !it.isDone() }
            .minWithOrNull(
                compareBy<StoreTask> { if (it.isLate(now)) 0 else 1 }
                    .thenBy { it.priority.rank }
                    .thenBy { it.dueAt / DUE_BUCKET_MILLIS }
                    .thenBy { walk(it) }
                    .thenBy { it.dueAt },
            ) ?: return null
    val parts = mutableListOf<String>()
    parts += if (pick.isLate(now)) "Overdue ${shortAge(now - pick.dueAt)}" else "Due ${clockTime(pick.dueAt, pick.dueTimeZone)}"
    if (pick.priority == Priority.HIGH) parts += "High priority"
    when (walk(pick)) {
        0 -> parts += "same aisle as your last task"
        1 -> parts += "next aisle from your last task"
    }
    return Suggestion(pick, parts.joinToString(" · "))
}

/** Open tasks sorted so the person walks the store once: front first, then by aisle, then by bay. Done tasks last. */
fun walkOrder(tasks: List<StoreTask>): List<StoreTask> =
    tasks.sortedWith(
        compareBy<StoreTask> { if (it.isDone() || !it.status.isOpen) 1 else 0 }
            .thenBy { aisleOf(it.location) ?: Int.MAX_VALUE }
            .thenBy { it.location }
            .thenBy { it.dueAt },
    )

/** "Front of store" or "Aisle 7", the heading for a group in walk order. */
fun aisleHeading(location: String): String =
    when (val a = aisleOf(location)) {
        null -> "Elsewhere"
        0 -> "Front of store"
        else -> "Aisle $a"
    }

/** Assumed time to set up a promotion. A made-up number: a real app would learn it from past tasks. */
private const val PROMO_SETUP_MINUTES = 60

/**
 * One line for the top of the shift, made by a template from the open tasks:
 * "2 price changes left · promo at risk if not started by 12:40". Null when there is nothing worth saying.
 */
fun shiftSummary(
    tasks: List<StoreTask>,
    now: Long,
): String? {
    val open = tasks.filter { it.status.isOpen && !it.isDone() }
    val parts = mutableListOf<String>()
    val prices = open.count { it.kind == TaskKind.PRICE_CHANGE }
    if (prices > 0) parts += if (prices == 1) "1 price change left" else "$prices price changes left"
    val promo = open.filter { it.kind == TaskKind.PROMO_SETUP && it.status == TaskStatus.ASSIGNED }.minByOrNull { it.dueAt }
    if (promo != null) {
        val latestStart = promo.dueAt - PROMO_SETUP_MINUTES * 60_000L
        parts += if (latestStart > now) "promo at risk if not started by ${clockTime(latestStart, promo.dueTimeZone)}" else "promo is at risk, start it now"
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")?.replaceFirstChar { it.uppercase() }
}

/** The last known count for a shelf-count task, and when it was taken. */
data class LastCount(
    val qty: Int,
    val whenText: String,
)

/**
 * The count to start the stepper at. Uses the newest count on this phone; if there is none, a seeded count from
 * "yesterday evening" (simulated history: the demo has no earlier shifts).
 */
fun lastKnownCount(
    task: StoreTask,
    thisShift: List<Pair<Int, Long>>,
): LastCount {
    val latest = thisShift.maxByOrNull { it.second }
    return if (latest != null) {
        LastCount(latest.first, "today ${clockTime(latest.second, task.dueTimeZone)}")
    } else {
        LastCount(6 + Random(task.id.hashCode()).nextInt(14), "yesterday 6:10 pm")
    }
}

/** What an on-device shelf check found. */
data class ShelfCheckResult(
    val facingsSeen: Int,
    val facingsExpected: Int,
    val gapAt: String?,
) {
    val complete: Boolean get() = gapAt == null && facingsSeen >= facingsExpected

    val summary: String
        get() = if (complete) "$facingsSeen of $facingsExpected facings · no gaps" else "$facingsSeen of $facingsExpected facings · 1 gap at $gapAt"
}

/** Looks at a shelf photo on the phone. A real one would run an on-device vision model (for example ML Kit). */
interface ShelfCheck {
    fun check(
        taskId: String,
        attempt: Int,
    ): ShelfCheckResult
}

/** Deterministic stand-in: no image is read. The first photo of a task shows one gap, a retake shows none. */
class SimulatedShelfCheck : ShelfCheck {
    override fun check(
        taskId: String,
        attempt: Int,
    ): ShelfCheckResult {
        val rnd = Random(taskId.hashCode())
        val expected = 10 + rnd.nextInt(5)
        val bay = 1 + rnd.nextInt(4)
        return if (attempt == 0) ShelfCheckResult(expected - 1, expected, "bay $bay") else ShelfCheckResult(expected, expected, null)
    }
}
