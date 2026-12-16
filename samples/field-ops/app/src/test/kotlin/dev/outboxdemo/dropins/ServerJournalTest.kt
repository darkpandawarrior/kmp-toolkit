package dev.outboxdemo.dropins

import dev.storeops.core.fake.FakeStoreServer
import dev.storeops.core.sync.Op
import dev.storeops.core.sync.OpKind
import dev.storeops.core.sync.OpPayloads
import dev.storeops.core.domain.TaskStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ServerJournalTest {
    private val clock = dev.storeops.core.sync.Clock { 1_000_000_000_000L }

    private fun server() = FakeStoreServer(clock, seedDayStart = { 1_000_000_000_000L - 9 * 3_600_000L })

    @Test
    fun opsRoundTripThroughTheJournalFile() {
        val f = File.createTempFile("journal", ".txt")
        val j = ServerJournal(f)
        val op = Op("op 1", "t-1", OpKind.TRANSITION, 3, "line one\nline two | x", 99)
        j.append(listOf(op))
        assertEquals(listOf(op), j.load())
        j.clear()
        assertTrue(j.load().isEmpty())
    }

    @Test
    fun replayingTheJournalRestoresTheServerAfterARestart() =
        runBlocking {
            val before = server()
            val first = before.pull(null, 100).upserts.first()
            val op = Op("op-start", first.id, OpKind.TRANSITION, first.version, OpPayloads.transition(TaskStatus.IN_PROGRESS), 1)
            val f = File.createTempFile("journal", ".txt")
            val api = JournalingRemoteApi(object : dev.storeops.core.sync.RemoteApi {
                override suspend fun push(batch: List<Op>) = before.push(batch)

                override suspend fun pull(cursor: String?, limit: Int) = before.pull(cursor, limit)
            }, ServerJournal(f))
            api.push(listOf(op))
            // New process: a fresh server, then the journal.
            val after = server()
            assertEquals(TaskStatus.ASSIGNED, after.pull(null, 100).upserts.first { it.id == first.id }.status)
            after.push(ServerJournal(f).load())
            val restored = after.pull(null, 100).upserts.first { it.id == first.id }
            assertEquals(TaskStatus.IN_PROGRESS, restored.status)
            assertEquals(before.pull(null, 100).upserts.first { it.id == first.id }.version, restored.version)
        }
}
