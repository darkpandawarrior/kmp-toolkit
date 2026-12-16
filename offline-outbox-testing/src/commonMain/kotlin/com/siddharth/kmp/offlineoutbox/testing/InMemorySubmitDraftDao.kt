package com.siddharth.kmp.offlineoutbox.testing

import com.siddharth.kmp.offlineoutbox.SubmitDraftDao
import com.siddharth.kmp.offlineoutbox.SubmitDraftEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * An in-memory [SubmitDraftDao], so a test can drive `RoomSubmitOutbox` on every target without a database.
 * Rows are keyed by `(formKey, uniqueKey)`, [upsert] replaces a row with the same key, and
 * [observeByFormKey] orders newest-first by `createdAt`, as the real query does.
 *
 * Held to the real Room 3 DAO by the same contract suite as [InMemoryOpOutboxDao].
 */
class InMemorySubmitDraftDao : SubmitDraftDao {
    private val rows = MutableStateFlow<List<SubmitDraftEntity>>(emptyList())

    override fun observeByFormKey(formKey: String): Flow<List<SubmitDraftEntity>> =
        rows.map { list -> list.filter { it.formKey == formKey }.sortedByDescending { it.createdAt } }

    override suspend fun upsert(entity: SubmitDraftEntity) =
        rows.update { list -> list.filterNot { it.formKey == entity.formKey && it.uniqueKey == entity.uniqueKey } + entity }

    override suspend fun updateStatus(
        formKey: String,
        uniqueKey: String,
        status: String,
        now: Long,
    ) = change(formKey, uniqueKey) { it.copy(status = status, updatedAt = now) }

    override suspend fun updateStatusWithError(
        formKey: String,
        uniqueKey: String,
        status: String,
        error: String,
        now: Long,
    ) = change(formKey, uniqueKey) { it.copy(status = status, errorMessage = error, updatedAt = now) }

    override suspend fun deleteByFormKey(formKey: String) = rows.update { list -> list.filterNot { it.formKey == formKey } }

    private fun change(
        formKey: String,
        uniqueKey: String,
        edit: (SubmitDraftEntity) -> SubmitDraftEntity,
    ) = rows.update { list -> list.map { if (it.formKey == formKey && it.uniqueKey == uniqueKey) edit(it) else it } }
}
