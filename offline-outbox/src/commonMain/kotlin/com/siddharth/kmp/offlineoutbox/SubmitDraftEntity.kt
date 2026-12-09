package com.siddharth.kmp.offlineoutbox

import androidx.room3.Entity

// Durable draft row. Composite PK: (formKey, uniqueKey), idempotent upsert.
@Entity(tableName = "submit_drafts", primaryKeys = ["formKey", "uniqueKey"])
data class SubmitDraftEntity(
    val formKey: String,
    val uniqueKey: String,
    val payloadJson: String,
    val status: String,
    val errorMessage: String?,
    val createdAt: Long,
    val updatedAt: Long,
)
