package dev.outboxdemo.power

import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What "Ask the store" may look at. All local: the task list and the number of changes waiting to sync. */
data class StoreFacts(
    val tasks: List<StoreTask>,
    val waitingToSync: Int,
    val now: Long,
)

/** The computed answer. [lines] are facts only. The wording around them is fixed, nothing is invented. */
data class StoreAnswer(
    val headline: String,
    val lines: List<String>,
    val label: String = ANSWER_LABEL,
) {
    fun asText(): String = (listOf(headline) + lines).joinToString("\n")

    companion object {
        const val ANSWER_LABEL = "Answered from today's tasks"
    }
}

/** Deterministic intent matcher plus formatter. No model, no network, so it cannot make anything up. */
object AskStore {
    val suggestions =
        listOf("What's overdue?", "What's left in aisle 5?", "Anything waiting to sync?", "Which tasks need photos?")

    private val aisleRe = Regex("""aisle\s*(\d+)""")

    fun answer(
        question: String,
        facts: StoreFacts,
    ): StoreAnswer {
        val q = question.lowercase(Locale.ROOT).trim()
        val aisle = aisleRe.find(q)?.groupValues?.get(1)
        val person = facts.tasks.map { it.assignee }.distinct().firstOrNull { name -> q.contains(firstName(name).lowercase(Locale.ROOT)) }
        return when {
            q.isBlank() -> help()
            aisle != null -> inAisle(aisle, facts)
            person != null && (q.contains("did") || q.contains("done") || q.contains("doing") || q.contains("has")) -> byPerson(person, facts)
            q.contains("overdue") || q.contains("late") || q.contains("behind") -> overdue(facts)
            q.contains("sync") || q.contains("waiting") || q.contains("pending") || q.contains("upload") -> sync(facts)
            q.contains("photo") || q.contains("picture") -> needPhotos(facts)
            else -> help()
        }
    }

    private fun help() =
        StoreAnswer(
            "I can answer about what is overdue, what is left in an aisle, what is waiting to sync, who did what, and which tasks need photos.",
            emptyList(),
        )

    private fun overdue(f: StoreFacts): StoreAnswer {
        val list = f.tasks.filter { it.isOverdue(f.now) }.sortedBy { it.dueAt }
        if (list.isEmpty()) return StoreAnswer("Nothing is overdue.", emptyList())
        return StoreAnswer("${list.size} overdue ${plural(list.size, "task")}.", list.map { "${it.title}, due ${dueText(it)}" })
    }

    private fun inAisle(
        aisle: String,
        f: StoreFacts,
    ): StoreAnswer {
        val inAisle = f.tasks.filter { Regex("""aisle\s*$aisle\b""", RegexOption.IGNORE_CASE).containsMatchIn(it.location) }
        val open = inAisle.filter { it.status.isOpen && it.status != TaskStatus.SUBMITTED }
        if (inAisle.isEmpty()) return StoreAnswer("There are no tasks in aisle $aisle.", emptyList())
        if (open.isEmpty()) return StoreAnswer("Aisle $aisle is done. Nothing left.", emptyList())
        return StoreAnswer("${open.size} ${plural(open.size, "task")} left in aisle $aisle.", open.map { "${it.title}, ${it.location}, ${statusWord(it.status)}" })
    }

    private fun sync(f: StoreFacts): StoreAnswer =
        if (f.waitingToSync == 0) {
            StoreAnswer("Nothing is waiting to sync. Everything on this phone has been sent.", emptyList())
        } else {
            StoreAnswer("${f.waitingToSync} ${plural(f.waitingToSync, "change")} waiting to sync.", listOf("They are saved on this phone and go out when the signal is back."))
        }

    private fun byPerson(
        person: String,
        f: StoreFacts,
    ): StoreAnswer {
        val mine = f.tasks.filter { it.assignee == person }
        val name = firstName(person)
        if (mine.isEmpty()) return StoreAnswer("$name has no tasks today.", emptyList())
        return StoreAnswer(
            "$name has ${mine.size} ${plural(mine.size, "task")}.",
            mine.map { "${it.title}: ${statusWord(it.status)}" },
        )
    }

    private fun needPhotos(f: StoreFacts): StoreAnswer {
        val list = f.tasks.filter { it.status.isOpen && it.steps.any { s -> s.contains("photo", ignoreCase = true) } }
        if (list.isEmpty()) return StoreAnswer("No open task needs a photo.", emptyList())
        return StoreAnswer("${list.size} ${plural(list.size, "task")} ${if (list.size == 1) "needs" else "need"} a photo.", list.map { "${it.title}, ${it.location}" })
    }

    private fun firstName(full: String) = full.substringBefore(' ').trimEnd('.')

    private fun plural(
        n: Int,
        word: String,
    ) = if (n == 1) word else word + "s"

    private fun dueText(t: StoreTask): String =
        runCatching {
            DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH).withZone(ZoneId.of(t.dueTimeZone)).format(Instant.ofEpochMilli(t.dueAt))
        }.getOrDefault("earlier")
}

/** Plain words for a status. Never the enum name. */
fun statusWord(s: TaskStatus): String =
    when (s) {
        TaskStatus.ASSIGNED -> "not started"
        TaskStatus.IN_PROGRESS -> "in progress"
        TaskStatus.SUBMITTED -> "waiting for approval"
        TaskStatus.APPROVED -> "approved"
        TaskStatus.REJECTED -> "sent back"
        TaskStatus.ESCALATED -> "escalated"
    }
