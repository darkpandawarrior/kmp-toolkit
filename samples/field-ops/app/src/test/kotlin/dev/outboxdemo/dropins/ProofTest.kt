package dev.outboxdemo.dropins

import dev.storeops.core.domain.Evidence
import dev.storeops.core.domain.EvidenceItem
import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.domain.UploadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProofTest {
    private fun task(kind: TaskKind) = StoreTask("t", "s", kind, "T", "Aisle 1", Priority.MEDIUM, 0, "Asia/Kolkata", TaskStatus.IN_PROGRESS, 1, "A", listOf("a", "b", "c"))

    private fun photo() = EvidenceItem("e1", "t", "d", 0, Evidence.Photo("l", "sha", 1, UploadState.PENDING))

    @Test fun twoStepsAndAPhotoLeft() = assertEquals("2 steps and 1 photo left", proofGap(task(TaskKind.PLANOGRAM_RESET), 1, emptyList()).label())

    @Test fun oneStepLeft() = assertEquals("1 step left", proofGap(task(TaskKind.PLANOGRAM_RESET), 2, listOf(photo())).label())

    @Test fun allDone() = assertNull(proofGap(task(TaskKind.PLANOGRAM_RESET), 3, listOf(photo())).label())

    @Test fun countTaskNeedsACount() = assertEquals("3 steps and 1 count left", proofGap(task(TaskKind.SHELF_COUNT), 0, emptyList()).label())

    @Test fun priceChangeNeedsAScan() = assertEquals("1 scan left", proofGap(task(TaskKind.PRICE_CHANGE), 3, emptyList()).label())
}
