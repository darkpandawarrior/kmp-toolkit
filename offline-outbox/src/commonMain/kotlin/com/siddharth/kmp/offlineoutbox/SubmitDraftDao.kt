package com.siddharth.kmp.offlineoutbox

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * The queries on the `submit_drafts` table. Not annotated `@Dao`, for the reason given on [OpOutboxDao]: an app
 * that lists its own `@Dao interface AppDraftDao : SubmitDraftDao` gets `AppDraftDao_Impl` in its own package
 * rather than a second `SubmitDraftDao_Impl` colliding with this library's. [StandaloneSubmitDraftDao] is the
 * one [OutboxDatabase] owns.
 */
interface SubmitDraftDao {
    @Query("SELECT * FROM submit_drafts WHERE formKey = :formKey ORDER BY createdAt DESC")
    fun observeByFormKey(formKey: String): Flow<List<SubmitDraftEntity>>

    @Upsert
    suspend fun upsert(entity: SubmitDraftEntity)

    @Query(
        "UPDATE submit_drafts SET status = :status, updatedAt = :now WHERE formKey = :formKey AND uniqueKey = :uniqueKey",
    )
    suspend fun updateStatus(
        formKey: String,
        uniqueKey: String,
        status: String,
        now: Long,
    )

    @Query(
        "UPDATE submit_drafts SET status = :status, errorMessage = :error, updatedAt = :now WHERE formKey = :formKey AND uniqueKey = :uniqueKey",
    )
    suspend fun updateStatusWithError(
        formKey: String,
        uniqueKey: String,
        status: String,
        error: String,
        now: Long,
    )

    @Query("DELETE FROM submit_drafts WHERE formKey = :formKey")
    suspend fun deleteByFormKey(formKey: String)
}

/** The [SubmitDraftDao] that [OutboxDatabase] owns. */
@Dao
interface StandaloneSubmitDraftDao : SubmitDraftDao
