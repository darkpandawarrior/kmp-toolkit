// The tinted pill (fg text on a soft fill) follows Doori's StatusChip:
//   Doori/core/ui/src/commonMain/kotlin/com/mileway/core/ui/components/StatusChip.kt
// Rewritten for this app's tones (StoreColors) and given an optional leading icon.
package dev.outboxdemo.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.outboxdemo.RowSync
import dev.outboxdemo.ui.theme.DesignTokens
import dev.outboxdemo.ui.theme.Tone
import dev.outboxdemo.ui.theme.store
import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.domain.UploadState

/** A small tinted pill. */
@Composable
fun Pill(
    label: String,
    tone: Tone,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    Surface(modifier = modifier, color = tone.bg, shape = DesignTokens.Shape.badge) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, tint = tone.fg, modifier = Modifier.size(14.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = tone.fg)
        }
    }
}

/** True when the status is worth a pill. A task that was simply assigned shows nothing. */
fun TaskStatus.showsPill(): Boolean = this != TaskStatus.ASSIGNED

@Composable
fun StatusPill(
    status: TaskStatus,
    modifier: Modifier = Modifier,
) {
    val s = MaterialTheme.store
    when (status) {
        TaskStatus.ASSIGNED -> Unit
        TaskStatus.IN_PROGRESS -> Pill("In progress", s.active, modifier)
        TaskStatus.SUBMITTED -> Pill("Waiting for approval", s.pending, modifier, Icons.Outlined.HourglassTop)
        TaskStatus.APPROVED -> Pill("Approved", s.synced, modifier, Icons.Outlined.CheckCircle)
        TaskStatus.REJECTED -> Pill("Sent back", s.attention, modifier)
        TaskStatus.ESCALATED -> Pill("Escalated", s.attention, modifier)
    }
}

/** Only high priority is marked: a small coral dot and the word. Medium and low show nothing. */
@Composable
fun PriorityMark(
    priority: Priority,
    modifier: Modifier = Modifier,
) {
    if (priority != Priority.HIGH) return
    val tone = MaterialTheme.store.attention
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(tone.fg))
        Text("High", style = MaterialTheme.typography.labelMedium, color = tone.fg)
    }
}

/**
 * Cloud icon and a short label, only when the task is NOT fully synced: saved on the phone, syncing, or
 * needs attention. A synced task shows nothing, because "all fine" is not news. Changes crossfade.
 */
@Composable
fun SyncIndicator(
    state: RowSync,
    modifier: Modifier = Modifier,
) {
    val s = MaterialTheme.store
    val reduced = rememberReducedMotion()
    Crossfade(state, modifier, animationSpec = tween(if (reduced) 0 else DesignTokens.Motion.STANDARD), label = "rowSync") { current ->
        val shown =
            when (current) {
                RowSync.SAVED_ON_PHONE -> Triple(Icons.Outlined.CloudOff, "Saved on phone", s.pending)
                RowSync.SYNCING -> Triple(Icons.Outlined.CloudUpload, "Syncing", s.active)
                RowSync.NEEDS_ATTENTION -> Triple(Icons.Outlined.WarningAmber, "Needs attention", s.attention)
                RowSync.SYNCED -> null
            }
        if (shown != null) {
            val (icon, label, tone) = shown
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(icon, contentDescription = null, tint = tone.fg, modifier = Modifier.size(16.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, color = tone.fg)
            }
        }
    }
}

@Composable
fun UploadChip(
    state: UploadState,
    modifier: Modifier = Modifier,
) {
    val s = MaterialTheme.store
    when (state) {
        UploadState.PENDING -> Pill("Waiting", s.pending, modifier, Icons.Outlined.CloudOff)
        UploadState.UPLOADING -> Pill("Uploading", s.active, modifier, Icons.Outlined.CloudUpload)
        UploadState.UPLOADED -> Pill("Uploaded", s.synced, modifier, Icons.Outlined.CloudDone)
        UploadState.FAILED -> Pill("Failed", s.attention, modifier, Icons.Outlined.WarningAmber)
    }
}

/** The result of one op as the server answered it. */
@Composable
fun ResultChip(
    result: String,
    modifier: Modifier = Modifier,
) {
    val s = MaterialTheme.store
    val head = result.substringBefore(":").substringBefore(" ")
    when (head) {
        "APPLIED" -> Pill("APPLIED", s.synced, modifier)
        "DUPLICATE" -> Pill("DUPLICATE", s.duplicate, modifier)
        "CONFLICT" -> Pill("CONFLICT", s.attention, modifier)
        "RETRY" -> Pill("RETRY", s.pending, modifier)
        "DEAD" -> Pill("DEAD LETTER", s.attention, modifier)
        else -> Pill(head, s.duplicate, modifier)
    }
}
