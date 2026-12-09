package dev.outboxdemo

import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.sync.Clock
import dev.storeops.core.sync.Op
import dev.storeops.core.sync.OpKind
import dev.storeops.core.sync.OpPayloads
import dev.storeops.core.sync.OpResult
import dev.storeops.core.sync.RemoteUnavailable
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FlakyNetworkTest {
    private val clock = Clock { 1_700_000_000_000L }

    private fun op(taskId: String, version: Long) =
        Op("op-1", taskId, OpKind.TRANSITION, version, OpPayloads.transition(TaskStatus.IN_PROGRESS), 1L)

    @Test
    fun lostReplyThenRetryIsDuplicateAndAppliesOnce() =
        runBlocking {
            val server = FakeStoreServer(clock)
            val task = server.allTasks().first { it.status == TaskStatus.ASSIGNED }
            val flaky = FlakyNetwork().apply { enabled = true }
            val api = FakeRemoteApi(server, flaky = flaky, pause = {})
            val batch = listOf(op(task.id, task.version))

            try {
                api.push(batch)
                fail("the first push after switching on must lose its reply")
            } catch (e: RemoteUnavailable) {
                // expected: the server applied it, the phone does not know
            }
            assertEquals(1, server.appliedOpCount())
            assertEquals(task.version + 1, server.task(task.id)!!.version)

            // Retry until a reply gets through. Whatever the dice say, the server must never apply it twice.
            var answer: OpResult? = null
            repeat(50) { if (answer == null) answer = runCatching { api.push(batch).single() }.getOrNull() }
            assertTrue("expected Duplicate, got $answer", answer is OpResult.Duplicate)
            assertEquals(1, server.appliedOpCount())
            assertEquals(task.version + 1, server.task(task.id)!!.version)
        }

    @Test
    fun switchedOffNeverFails() =
        runBlocking {
            val server = FakeStoreServer(clock)
            val task = server.allTasks().first { it.status == TaskStatus.ASSIGNED }
            val api = FakeRemoteApi(server, flaky = FlakyNetwork(), pause = {})
            assertTrue(api.push(listOf(op(task.id, task.version))).single() is OpResult.Applied)
        }
}
