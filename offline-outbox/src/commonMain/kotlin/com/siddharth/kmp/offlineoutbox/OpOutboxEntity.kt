package com.siddharth.kmp.offlineoutbox

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey

// Append-only operation-log row. `seq` autoincrements to give a strict insertion (FIFO) order that is
// independent of wall-clock ties; `id` is a caller-opaque UUID used as the server idempotency key.
// `entityId` and `baseVersion` (schema v3) let a sync engine keep FIFO per entity and send the version a
// change was based on; both default to "none" so an op that does not care about them is unchanged.
@Entity(tableName = "op_outbox")
data class OpOutboxEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val id: String,
    val type: String,
    val payload: String,
    val attempts: Int,
    val status: String,
    val lastError: String?,
    val createdAtMs: Long,
    @ColumnInfo(defaultValue = "''") val entityId: String = "",
    @ColumnInfo(defaultValue = "0") val baseVersion: Long = 0,
)
