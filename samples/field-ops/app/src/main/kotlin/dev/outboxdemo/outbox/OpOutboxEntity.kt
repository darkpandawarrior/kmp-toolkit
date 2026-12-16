// Copied from kmp-toolkit: offline-outbox/src/commonMain/kotlin/com/siddharth/kmp/offlineoutbox/OpOutboxEntity.kt
// Package line changed; entityId and baseVersion columns added for per-entity ordering and version checks.
// Owner's own code.
package dev.outboxdemo.outbox

import androidx.room.Entity
import androidx.room.PrimaryKey

// Append-only operation-log row. `seq` autoincrements to give a strict insertion (FIFO) order that is
// independent of wall-clock ties; `id` is a caller-opaque UUID used as the server idempotency key.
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
    val entityId: String = "",
    val baseVersion: Long = 0,
)
