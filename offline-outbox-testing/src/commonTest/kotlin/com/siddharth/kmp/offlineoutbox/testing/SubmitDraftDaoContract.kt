package com.siddharth.kmp.offlineoutbox.testing

import com.siddharth.kmp.offlineoutbox.SubmitDraftDao
import com.siddharth.kmp.offlineoutbox.SubmitDraftEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What every [SubmitDraftDao] must do. Run against the fake and, on the JVM, against a real Room 3 database. */
abstract class SubmitDraftDaoContract {
    protected abstract fun newDao(): SubmitDraftDao

    protected open fun close() = Unit

    private lateinit var dao: SubmitDraftDao

    @BeforeTest
    fun open() {
        dao = newDao()
    }

    @AfterTest
    fun shutdown() = close()

    private fun draft(
        formKey: String,
        uniqueKey: String,
        createdAt: Long = 1,
        payload: String = "p",
    ) = SubmitDraftEntity(formKey, uniqueKey, payload, "PENDING", null, createdAt, createdAt)

    @Test
    fun upsert_replaces_a_row_with_the_same_key_and_keeps_other_keys() =
        runTest {
            dao.upsert(draft("form", "k1", payload = "old"))
            dao.upsert(draft("form", "k2"))
            dao.upsert(draft("form", "k1", payload = "new"))

            val rows = dao.observeByFormKey("form").first()
            assertEquals(setOf("k1" to "new", "k2" to "p"), rows.map { it.uniqueKey to it.payloadJson }.toSet())
            assertEquals(2, rows.size)
        }

    @Test
    fun observeByFormKey_returns_only_that_form_newest_first() =
        runTest {
            dao.upsert(draft("form", "old", createdAt = 1))
            dao.upsert(draft("form", "new", createdAt = 5))
            dao.upsert(draft("other", "x", createdAt = 9))

            assertEquals(listOf("new", "old"), dao.observeByFormKey("form").first().map { it.uniqueKey })
        }

    @Test
    fun updateStatus_changes_status_and_updatedAt_of_one_row() =
        runTest {
            dao.upsert(draft("form", "k1"))
            dao.upsert(draft("form", "k2"))

            dao.updateStatus("form", "k1", "SUBMITTED", now = 77)

            val byKey = dao.observeByFormKey("form").first().associateBy { it.uniqueKey }
            assertEquals("SUBMITTED", byKey.getValue("k1").status)
            assertEquals(77L, byKey.getValue("k1").updatedAt)
            assertEquals("PENDING", byKey.getValue("k2").status)
        }

    @Test
    fun updateStatusWithError_records_the_error() =
        runTest {
            dao.upsert(draft("form", "k1"))

            dao.updateStatusWithError("form", "k1", "FAILED", "network down", now = 5)

            val row = dao.observeByFormKey("form").first().single()
            assertEquals("FAILED", row.status)
            assertEquals("network down", row.errorMessage)
        }

    @Test
    fun deleteByFormKey_removes_that_form_only() =
        runTest {
            dao.upsert(draft("form", "k1"))
            dao.upsert(draft("other", "k2"))

            dao.deleteByFormKey("form")

            assertTrue(dao.observeByFormKey("form").first().isEmpty())
            assertEquals(1, dao.observeByFormKey("other").first().size)
        }
}
