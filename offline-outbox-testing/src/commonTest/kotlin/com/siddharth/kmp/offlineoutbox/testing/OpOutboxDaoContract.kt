package com.siddharth.kmp.offlineoutbox.testing

import com.siddharth.kmp.offlineoutbox.OpOutboxDao
import com.siddharth.kmp.offlineoutbox.OpOutboxEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What every [OpOutboxDao] must do, written once. [InMemoryOpOutboxDaoContractTest] runs it against the fake and
 * the JVM test source set runs it against a real Room 3 database, so the fake cannot drift from the queries.
 */
abstract class OpOutboxDaoContract {
    protected abstract fun newDao(): OpOutboxDao

    protected open fun close() = Unit

    private lateinit var dao: OpOutboxDao

    @BeforeTest
    fun open() {
        dao = newDao()
    }

    @AfterTest
    fun shutdown() = close()

    private fun row(
        id: String,
        type: String = "op",
        status: String = "PENDING",
        entityId: String = "",
        baseVersion: Long = 0,
        attempts: Int = 0,
    ) = OpOutboxEntity(
        id = id,
        type = type,
        payload = "payload-$id",
        attempts = attempts,
        status = status,
        lastError = null,
        createdAtMs = 1_000,
        entityId = entityId,
        baseVersion = baseVersion,
    )

    private suspend fun insertAll(vararg rows: OpOutboxEntity) = rows.forEach { dao.insert(it) }

    private fun ids(rows: List<OpOutboxEntity>) = rows.map { it.id }

    @Test
    fun insert_assigns_a_growing_seq_whatever_seq_the_caller_passed() =
        runTest {
            dao.insert(row("a").copy(seq = 500))
            dao.insert(row("b").copy(seq = 0))

            val a = assertNotNull(dao.seqOf("a"))
            val b = assertNotNull(dao.seqOf("b"))
            assertTrue(b > a, "seq must grow: a=$a b=$b")
        }

    @Test
    fun seqOf_an_unknown_id_is_null() =
        runTest {
            assertNull(dao.seqOf("nope"))
        }

    @Test
    fun pending_returns_only_pending_rows_oldest_first() =
        runTest {
            insertAll(row("a"), row("b", status = "DEAD"), row("c"))

            assertEquals(listOf("a", "c"), ids(dao.pending()))
        }

    @Test
    fun pendingLimit_takes_the_oldest_pending_rows() =
        runTest {
            insertAll(row("a"), row("b", status = "DEAD"), row("c"), row("d"))

            assertEquals(listOf("a", "c"), ids(dao.pendingLimit(2)))
        }

    @Test
    fun observeLive_excludes_dead_rows_and_observeAll_keeps_them() =
        runTest {
            insertAll(row("a"), row("b", status = "DEAD"), row("c"))

            assertEquals(listOf("a", "c"), ids(dao.observeLive().first()))
            assertEquals(listOf("a", "b", "c"), ids(dao.observeAll().first()))
        }

    @Test
    fun dead_returns_only_dead_rows_oldest_first() =
        runTest {
            insertAll(row("a", status = "DEAD"), row("b"), row("c", status = "DEAD"))

            assertEquals(listOf("a", "c"), ids(dao.dead()))
        }

    @Test
    fun delete_removes_one_row_and_an_unknown_id_changes_nothing() =
        runTest {
            insertAll(row("a"), row("b"))

            dao.delete("a")
            dao.delete("nope")

            assertEquals(listOf("b"), ids(dao.observeAll().first()))
        }

    @Test
    fun deleteAll_removes_live_and_dead_rows_and_the_table_still_accepts_inserts() =
        runTest {
            insertAll(row("a"), row("b", status = "DEAD"))

            dao.deleteAll()
            assertTrue(dao.observeAll().first().isEmpty())

            dao.insert(row("c"))
            assertEquals(listOf("c"), ids(dao.observeAll().first()))
        }

    @Test
    fun recordFailure_adds_an_attempt_and_keeps_the_error_and_the_status() =
        runTest {
            insertAll(row("a", attempts = 2))

            dao.recordFailure("a", "offline")

            val a = dao.pending().single()
            assertEquals(3, a.attempts)
            assertEquals("offline", a.lastError)
        }

    @Test
    fun markDead_adds_an_attempt_and_moves_the_row_to_dead() =
        runTest {
            insertAll(row("a", attempts = 2))

            dao.markDead("a", "rejected")

            assertTrue(dao.pending().isEmpty())
            val a = dao.dead().single()
            assertEquals(3, a.attempts)
            assertEquals("rejected", a.lastError)
        }

    @Test
    fun deadLetter_moves_the_row_to_dead_without_charging_an_attempt() =
        runTest {
            insertAll(row("a", attempts = 2))

            dao.deadLetter("a", "stale")

            val a = dao.dead().single()
            assertEquals(2, a.attempts)
            assertEquals("stale", a.lastError)
        }

    @Test
    fun requeue_returns_a_dead_row_to_pending_with_no_attempts_and_no_error() =
        runTest {
            insertAll(row("a", attempts = 4, status = "DEAD"))
            dao.recordFailure("a", "boom")

            dao.requeue("a")

            val a = dao.pending().single()
            assertEquals(0, a.attempts)
            assertNull(a.lastError)
        }

    @Test
    fun deleteLaterOfTypes_drops_only_later_pending_rows_of_that_entity_and_those_types() =
        runTest {
            insertAll(
                row("first", type = "rename", entityId = "t1"),
                row("later-rename", type = "rename", entityId = "t1"),
                row("later-note", type = "note", entityId = "t1"),
                row("other-entity", type = "rename", entityId = "t2"),
                row("later-dead", type = "rename", entityId = "t1", status = "DEAD"),
            )

            val dropped = dao.deleteLaterOfTypes("t1", dao.seqOf("first")!!, listOf("rename"))

            assertEquals(1, dropped)
            assertEquals(listOf("first", "later-note", "other-entity", "later-dead"), ids(dao.observeAll().first()))
        }

    @Test
    fun rebase_moves_only_pending_rows_of_the_entity_from_the_given_version() =
        runTest {
            insertAll(
                row("a", entityId = "t1", baseVersion = 1),
                row("b", entityId = "t1", baseVersion = 2),
                row("c", entityId = "t2", baseVersion = 1),
                row("d", entityId = "t1", baseVersion = 1, status = "DEAD"),
            )

            dao.rebase("t1", from = 1, to = 9)

            val byId = dao.observeAll().first().associate { it.id to it.baseVersion }
            assertEquals(mapOf("a" to 9L, "b" to 2L, "c" to 1L, "d" to 1L), byId)
        }

    @Test
    fun rebaseAll_moves_every_pending_row_of_the_entity() =
        runTest {
            insertAll(
                row("a", entityId = "t1", baseVersion = 1),
                row("b", entityId = "t1", baseVersion = 2),
                row("c", entityId = "t2", baseVersion = 1),
                row("d", entityId = "t1", baseVersion = 1, status = "DEAD"),
            )

            dao.rebaseAll("t1", to = 9)

            val byId = dao.observeAll().first().associate { it.id to it.baseVersion }
            assertEquals(mapOf("a" to 9L, "b" to 9L, "c" to 1L, "d" to 1L), byId)
        }

    @Test
    fun entitiesWithPending_lists_each_entity_once_for_pending_rows_of_the_given_types() =
        runTest {
            insertAll(
                row("a", type = "rename", entityId = "t1"),
                row("b", type = "rename", entityId = "t1"),
                row("c", type = "note", entityId = "t2"),
                row("d", type = "rename", entityId = "t3", status = "DEAD"),
            )

            assertEquals(listOf("t1"), dao.entitiesWithPending(listOf("rename")))
        }
}
