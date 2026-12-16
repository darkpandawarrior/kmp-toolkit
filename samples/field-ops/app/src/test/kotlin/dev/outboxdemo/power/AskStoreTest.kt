package dev.outboxdemo.power

import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import dev.storeops.core.domain.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AskStoreTest {
    private val now = 1_796_617_800_000L
    private val h = 3_600_000L

    private fun t(
        n: Int,
        loc: String,
        due: Long,
        status: TaskStatus = TaskStatus.ASSIGNED,
        who: String = "Asha K.",
        steps: List<String> = listOf("Count"),
    ) = StoreTask("task-$n", "s", TaskKind.SHELF_COUNT, "Task $n", loc, Priority.MEDIUM, due, "Asia/Kolkata", status, 1, who, steps)

    private val facts =
        StoreFacts(
            tasks =
                listOf(
                    t(1, "Aisle 7, bay B", now - 2 * h, steps = listOf("Photo of the bay")),
                    t(2, "Aisle 5, bay A", now + h),
                    t(3, "Aisle 12, chilled wall", now - h, who = "Ravi M.", status = TaskStatus.APPROVED),
                    t(4, "Aisle 5, bay C", now + 2 * h, status = TaskStatus.IN_PROGRESS),
                ),
            waitingToSync = 3,
            now = now,
        )

    @Test fun overdueListsOnlyOpenLateTasks() {
        val a = AskStore.answer("What's overdue?", facts)
        assertEquals("1 overdue task.", a.headline)
        assertTrue(a.lines.single().startsWith("Task 1"))
    }

    @Test fun aisleFiveShowsTwoTasks() {
        val a = AskStore.answer("what's left in aisle 5", facts)
        assertEquals("2 tasks left in aisle 5.", a.headline)
        assertTrue(a.lines.any { it.contains("in progress") })
    }

    @Test fun syncQuestionReportsCount() {
        assertEquals("3 changes waiting to sync.", AskStore.answer("Anything waiting to sync?", facts).headline)
        assertTrue(AskStore.answer("anything pending", facts.copy(waitingToSync = 0)).headline.startsWith("Nothing is waiting"))
    }

    @Test fun personQuestionUsesAssigneeAndPlainStatus() {
        val a = AskStore.answer("What did Ravi do?", facts)
        assertEquals("Ravi has 1 task.", a.headline)
        assertEquals("Task 3: approved", a.lines.single())
    }

    @Test fun photoQuestionFindsStepsThatNeedPhotos() {
        val a = AskStore.answer("which tasks need photos", facts)
        assertEquals("1 task needs a photo.", a.headline)
    }

    @Test fun unknownQuestionGivesHelpAndLabelIsFixed() {
        val a = AskStore.answer("tell me a joke", facts)
        assertTrue(a.headline.startsWith("I can answer"))
        assertEquals("Answered from today's tasks", a.label)
    }
}
