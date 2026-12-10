package com.siddharth.kmp.offlineoutbox

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Fake OpOutboxDao — models the append-only log in memory (auto-incrementing seq, status/attempts
// transitions) so RoomOpOutbox's replay logic is exercised on every target without a real DB.
private class FakeOpOutboxDao : OpOutboxDao {
    private val rows = MutableStateFlow<List<OpOutboxEntity>>(emptyList())
    private var nextSeq = 1L

    override suspend fun insert(entity: OpOutboxEntity) {
        rows.value = rows.value + entity.copy(seq = nextSeq++)
    }

    override suspend fun pending(): List<OpOutboxEntity> = rows.value.filter { it.status == OpStatus.PENDING.name }.sortedBy { it.seq }

    override fun observeLive(): Flow<List<OpOutboxEntity>> =
        rows.map { list -> list.filter { it.status != OpStatus.DEAD.name }.sortedBy { it.seq } }

    override suspend fun dead(): List<OpOutboxEntity> = rows.value.filter { it.status == OpStatus.DEAD.name }.sortedBy { it.seq }

    override suspend fun delete(id: String) {
        rows.value = rows.value.filterNot { it.id == id }
    }

    override suspend fun deleteAll() {
        rows.value = emptyList()
    }

    override suspend fun recordFailure(
        id: String,
        error: String?,
    ) {
        rows.value = rows.value.map { if (it.id == id) it.copy(attempts = it.attempts + 1, lastError = error) else it }
    }

    override suspend fun markDead(
        id: String,
        error: String?,
    ) {
        rows.value =
            rows.value.map {
                if (it.id == id) it.copy(status = OpStatus.DEAD.name, attempts = it.attempts + 1, lastError = error) else it
            }
    }

    override suspend fun requeue(id: String) {
        rows.value =
            rows.value.map {
                if (it.id == id) it.copy(status = OpStatus.PENDING.name, attempts = 0, lastError = null) else it
            }
    }

    override fun observeAll(): Flow<List<OpOutboxEntity>> = rows.map { list -> list.sortedBy { it.seq } }

    override suspend fun pendingLimit(limit: Int): List<OpOutboxEntity> = pending().take(limit)

    override suspend fun seqOf(id: String): Long? = rows.value.firstOrNull { it.id == id }?.seq

    override suspend fun deleteLaterOfTypes(
        entityId: String,
        seq: Long,
        types: List<String>,
    ): Int {
        val doomed = rows.value.filter { it.entityId == entityId && it.status == "PENDING" && it.type in types && it.seq > seq }
        rows.value = rows.value - doomed.toSet()
        return doomed.size
    }

    override suspend fun rebase(
        entityId: String,
        from: Long,
        to: Long,
    ) {
        rows.value =
            rows.value.map {
                if (it.entityId == entityId && it.status == "PENDING" && it.baseVersion == from) it.copy(baseVersion = to) else it
            }
    }

    override suspend fun rebaseAll(
        entityId: String,
        to: Long,
    ) {
        rows.value = rows.value.map { if (it.entityId == entityId && it.status == "PENDING") it.copy(baseVersion = to) else it }
    }

    override suspend fun entitiesWithPending(types: List<String>): List<String> =
        rows.value
            .filter { it.status == "PENDING" && it.type in types }
            .map { it.entityId }
            .distinct()

    override suspend fun deadLetter(
        id: String,
        error: String?,
    ) {
        rows.value = rows.value.map { if (it.id == id) it.copy(status = OpStatus.DEAD.name, lastError = error) else it }
    }
}

private class Transient : RuntimeException("offline")

private class Permanent : RuntimeException("400 rejected")

class RoomOpOutboxTest {
    @Test
    fun replay_drains_oldest_first_and_deletes_on_success() =
        runTest {
            val outbox = RoomOpOutbox(FakeOpOutboxDao())
            outbox.enqueue("op", "A")
            outbox.enqueue("op", "B")
            outbox.enqueue("op", "C")

            val sent = mutableListOf<String>()
            outbox.replay { sent += it.payload }

            assertEquals(listOf("A", "B", "C"), sent)
            assertTrue(outbox.pending().first().isEmpty())
        }

    @Test
    fun replay_stops_at_first_transient_failure_preserving_order() =
        runTest {
            val outbox = RoomOpOutbox(FakeOpOutboxDao())
            outbox.enqueue("op", "A")
            outbox.enqueue("op", "B")

            val sent = mutableListOf<String>()
            outbox.replay(isPermanent = { false }) { entry ->
                sent += entry.payload
                if (entry.payload == "A") throw Transient()
            }

            // A failed transiently → replay stopped; B never attempted; both still live, A's attempts bumped.
            assertEquals(listOf("A"), sent)
            val live = outbox.pending().first()
            assertEquals(listOf("A", "B"), live.map { it.payload })
            assertEquals(1, live.first { it.payload == "A" }.attempts)
            assertTrue(outbox.deadLetters().isEmpty())
        }

    @Test
    fun replay_dead_letters_permanent_failure_and_continues() =
        runTest {
            val outbox = RoomOpOutbox(FakeOpOutboxDao())
            outbox.enqueue("op", "A")
            outbox.enqueue("op", "B")

            val sent = mutableListOf<String>()
            outbox.replay(isPermanent = { it is Permanent }) { entry ->
                sent += entry.payload
                if (entry.payload == "A") throw Permanent()
            }

            // A rejected → dead-lettered, replay continued to B (delivered + deleted).
            assertEquals(listOf("A", "B"), sent)
            assertEquals(listOf("A"), outbox.deadLetters().map { it.payload })
            assertTrue(outbox.pending().first().isEmpty())
        }

    @Test
    fun replay_dead_letters_after_max_attempts_exhausted() =
        runTest {
            val outbox = RoomOpOutbox(FakeOpOutboxDao())
            outbox.enqueue("op", "A")

            // maxAttempts=3: a persistently-transient op dies on its 3rd failure rather than looping forever.
            repeat(3) {
                outbox.replay(maxAttempts = 3, isPermanent = { false }) { throw Transient() }
            }

            assertTrue(outbox.pending().first().isEmpty())
            assertEquals(listOf("A"), outbox.deadLetters().map { it.payload })
        }

    @Test
    fun requeue_revives_a_dead_letter() =
        runTest {
            val outbox = RoomOpOutbox(FakeOpOutboxDao())
            val id = outbox.enqueue("op", "A")
            outbox.replay(isPermanent = { true }) { throw Permanent() }
            assertEquals(1, outbox.deadLetters().size)

            outbox.requeue(id)

            assertEquals(listOf("A"), outbox.pending().first().map { it.payload })
            assertTrue(outbox.deadLetters().isEmpty())
        }

    @Test
    fun discard_removes_a_pending_op_and_leaves_the_rest() =
        runTest {
            val outbox = RoomOpOutbox(FakeOpOutboxDao())
            outbox.enqueue("op", "A")
            val b = outbox.enqueue("op", "B")
            outbox.enqueue("op", "C")

            outbox.discard(b)

            assertEquals(listOf("A", "C"), outbox.pending().first().map { it.payload })
        }

    @Test
    fun a_discarded_op_never_drains() =
        runTest {
            val outbox = RoomOpOutbox(FakeOpOutboxDao())
            outbox.enqueue("op", "A")
            val b = outbox.enqueue("op", "B")
            outbox.enqueue("op", "C")
            outbox.discard(b)

            val sent = mutableListOf<String>()
            outbox.replay { sent += it.payload }

            assertEquals(listOf("A", "C"), sent)
        }

    @Test
    fun discard_removes_a_dead_letter() =
        runTest {
            val outbox = RoomOpOutbox(FakeOpOutboxDao())
            val id = outbox.enqueue("op", "A")
            outbox.replay(isPermanent = { true }) { throw Permanent() }
            assertEquals(1, outbox.deadLetters().size)

            outbox.discard(id)

            assertTrue(outbox.deadLetters().isEmpty())
            assertTrue(outbox.pending().first().isEmpty())
        }

    @Test
    fun discard_of_an_unknown_id_changes_nothing() =
        runTest {
            val outbox = RoomOpOutbox(FakeOpOutboxDao())
            outbox.enqueue("op", "A")

            outbox.discard("no-such-id")

            assertEquals(listOf("A"), outbox.pending().first().map { it.payload })
        }

    @Test
    fun clear_empties_pending_and_dead_letters() =
        runTest {
            val outbox = RoomOpOutbox(FakeOpOutboxDao())
            outbox.enqueue("op", "dies")
            outbox.replay(isPermanent = { true }) { throw Permanent() }
            outbox.enqueue("op", "B")
            outbox.enqueue("op", "C")
            assertEquals(1, outbox.deadLetters().size)

            outbox.clear()

            assertTrue(outbox.pending().first().isEmpty())
            assertTrue(outbox.deadLetters().isEmpty())
        }

    @Test
    fun a_cleared_outbox_drains_nothing_and_still_accepts_new_ops() =
        runTest {
            val outbox = RoomOpOutbox(FakeOpOutboxDao())
            outbox.enqueue("op", "A")
            outbox.clear()

            val sent = mutableListOf<String>()
            outbox.replay { sent += it.payload }
            assertTrue(sent.isEmpty())

            outbox.enqueue("op", "fresh")
            outbox.replay { sent += it.payload }
            assertEquals(listOf("fresh"), sent)
        }

    @Test
    fun a_discard_during_replay_stops_the_ops_not_yet_sent() =
        runTest {
            val outbox = RoomOpOutbox(FakeOpOutboxDao())
            outbox.enqueue("op", "A")
            val b = outbox.enqueue("op", "B")
            outbox.enqueue("op", "C")

            val sent = mutableListOf<String>()
            outbox.replay { entry ->
                sent += entry.payload
                if (entry.payload == "A") outbox.discard(b)
            }

            assertEquals(listOf("A", "C"), sent)
        }

    @Test
    fun a_clear_during_replay_stops_the_ops_not_yet_sent() =
        runTest {
            val outbox = RoomOpOutbox(FakeOpOutboxDao())
            outbox.enqueue("op", "A")
            outbox.enqueue("op", "B")

            val sent = mutableListOf<String>()
            outbox.replay { entry ->
                sent += entry.payload
                outbox.clear()
            }

            assertEquals(listOf("A"), sent)
            assertTrue(outbox.pending().first().isEmpty())
        }

    @Test
    fun enqueue_with_entity_keeps_entityId_and_baseVersion_on_the_entry() =
        runTest {
            val outbox = RoomOpOutbox(FakeOpOutboxDao())
            outbox.enqueue("rename", "x", entityId = "task-7", baseVersion = 4)
            outbox.enqueue("plain", "y")

            val live = outbox.pending().first()

            assertEquals("task-7", live[0].entityId)
            assertEquals(4L, live[0].baseVersion)
            // The two-argument enqueue is unchanged: no entity, no version.
            assertEquals("", live[1].entityId)
            assertEquals(0L, live[1].baseVersion)
        }

    @Test
    fun a_conflict_drops_later_guarded_ops_of_the_same_entity_only() =
        runTest {
            val dao = FakeOpOutboxDao()
            val outbox = RoomOpOutbox(dao)
            val first = outbox.enqueue("rename", "1", entityId = "t1", baseVersion = 1)
            outbox.enqueue("rename", "2", entityId = "t1", baseVersion = 1)
            outbox.enqueue("note", "3", entityId = "t1", baseVersion = 1)
            outbox.enqueue("rename", "4", entityId = "t2", baseVersion = 1)

            val dropped = dao.deleteLaterOfTypes("t1", dao.seqOf(first)!!, listOf("rename"))
            dao.rebaseAll("t1", 9)

            assertEquals(1, dropped)
            val live = outbox.pending().first()
            assertEquals(listOf("1", "3", "4"), live.map { it.payload })
            assertEquals(listOf(9L, 9L, 1L), live.map { it.baseVersion })
            assertEquals(listOf("t1", "t2"), dao.entitiesWithPending(listOf("rename")))
        }
}
