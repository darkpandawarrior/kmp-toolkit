package dev.outboxdemo

import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.sync.Clock
import dev.storeops.core.sync.Op
import dev.storeops.core.sync.OpKind
import dev.storeops.core.sync.OpPayloads
import dev.storeops.core.sync.OpResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The two demo hooks the screen leans on: "Simulate manager edit" must cause a CONFLICT, "Replay" must be all DUPLICATE. */
class DemoHooksTest {
    private val server = FakeStoreServer(Clock { 1_796_617_800_000L })

    private fun complete(
        opId: String,
        baseVersion: Long,
    ) = Op(opId, "task-4", OpKind.TRANSITION, baseVersion, OpPayloads.transition(TaskStatus.IN_PROGRESS), 0)

    @Test
    fun aManagerEditMakesTheNextOfflineChangeConflict() =
        runTest {
            assertTrue(server.simulateManagerEdit("task-4"))
            val result = server.push(listOf(complete("op-1", baseVersion = 1))).single()
            assertTrue(result is OpResult.Conflict)
            assertEquals(2L, (result as OpResult.Conflict).serverTask.version)
            assertEquals(TaskStatus.ASSIGNED, server.task("task-4")?.status)
        }

    @Test
    fun withoutAManagerEditTheSameChangeIsApplied() =
        runTest {
            val result = server.push(listOf(complete("op-1", baseVersion = 1))).single()
            assertEquals(OpResult.Applied(2), result)
        }

    @Test
    fun replayingTheLastBatchIsAllDuplicate() =
        runTest {
            server.push(listOf(complete("op-1", baseVersion = 1)))
            assertEquals(listOf(OpResult.Duplicate(2)), server.replayLastBatch())
        }
}
