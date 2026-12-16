package dev.outboxdemo.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.outboxdemo.AppModel
import dev.outboxdemo.ui.components.Pill
import dev.outboxdemo.ui.components.minTouchTarget
import dev.outboxdemo.ui.theme.DesignTokens
import dev.outboxdemo.ui.theme.store
import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskStatus
import kotlin.time.ExperimentalTime

/** Today's tasks from the real core: tap Start or Mark complete, go offline, and watch the changes wait, then send. */
@OptIn(ExperimentalTime::class)
@Composable
fun TodayScreen(
    model: AppModel,
    onOpenScenario: () -> Unit,
) {
    val tasks by model.tasks.collectAsState()
    val online by model.online.collectAsState()
    val pending by model.pending.collectAsState()
    val syncing by model.syncing.collectAsState()
    val outbox by model.outbox.collectAsState()
    val waitingIds = outbox.map { it.op.entityId }.toSet()
    val now = kotlin.time.Clock.System.now().toEpochMilliseconds()
    // Soonest due first. A finished task keeps its place, so the list does not jump under the finger.
    val sorted = tasks.sortedBy { it.dueAt }

    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = DesignTokens.Spacing.screenHorizontal),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m),
    ) {
        Column(Modifier.padding(top = DesignTokens.Spacing.m)) {
            Text("Today", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Store 014 · ${tasks.count { !it.isDone() }} to do, ${tasks.count { it.isDone() }} done",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ConnectionCard(online, syncing, pending, onToggle = model::setOnline, onSync = model::syncNow)
        ScenarioEntry(onOpenScenario)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
            items(sorted, key = { it.id }) { task ->
                TaskCard(task, now, waiting = task.id in waitingIds, onAdvance = { model.advance(task) })
            }
        }
    }
}

@Composable
private fun ConnectionCard(
    online: Boolean,
    syncing: Boolean,
    pending: Int,
    onToggle: (Boolean) -> Unit,
    onSync: () -> Unit,
) {
    val s = MaterialTheme.store
    val tone = if (online) s.synced else s.pending
    Surface(color = tone.bg, shape = DesignTokens.Shape.roundedLg, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(DesignTokens.Spacing.l),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m),
        ) {
            Icon(if (online) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff, contentDescription = null, tint = tone.fg, modifier = Modifier.size(28.dp))
            Column(Modifier.weight(1f)) {
                Text(if (online) "Online" else "Offline", style = MaterialTheme.typography.titleMedium, color = tone.fg)
                Text(
                    when {
                        pending == 1 -> "1 change waiting to sync"
                        pending > 1 -> "$pending changes waiting to sync"
                        online && syncing -> "Syncing"
                        online -> "All changes sent"
                        else -> "Changes are saved on this phone"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = tone.fg,
                )
            }
            if (online && pending > 0) TextButton(onClick = onSync, Modifier.minTouchTarget()) { Text("Sync now") }
            Switch(checked = online, onCheckedChange = onToggle, modifier = Modifier.semantics { contentDescription = "Online" })
        }
    }
}

@Composable
private fun ScenarioEntry(onOpen: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = DesignTokens.Shape.roundedLg,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
    ) {
        Row(
            Modifier.padding(DesignTokens.Spacing.l),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m),
        ) {
            Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text("Two people, last units", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Watch two phones go for the last 2 units on the shelf",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TaskCard(
    task: StoreTask,
    now: Long,
    waiting: Boolean,
    onAdvance: () -> Unit,
) {
    val s = MaterialTheme.store
    Card(
        shape = DesignTokens.Shape.roundedLg,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(DesignTokens.Spacing.l), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
                Icon(Icons.AutoMirrored.Outlined.Assignment, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(task.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${kindLabel(task.kind)} · ${task.location}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                val late = !task.isDone() && task.dueAt < now
                Pill(statusLabel(task.status), if (task.isDone()) s.synced else s.active)
                if (task.priority == Priority.HIGH && !task.isDone()) Pill("High priority", s.attention)
                Text(
                    dueLine(task, now),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (late) s.attention.fg else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                when {
                    waiting -> Pill("Saved on phone", s.pending, icon = Icons.Outlined.CloudOff)
                    task.isDone() -> Pill("Sent", s.synced, icon = Icons.Outlined.CloudDone)
                    else -> Text("")
                }
                when (task.status) {
                    TaskStatus.ASSIGNED -> OutlinedButton(onClick = onAdvance, Modifier.minTouchTarget(), shape = DesignTokens.Shape.button) { Text("Start") }
                    TaskStatus.IN_PROGRESS -> Button(onClick = onAdvance, Modifier.minTouchTarget(), shape = DesignTokens.Shape.button) { Text("Mark complete") }
                    else -> Unit
                }
            }
        }
    }
}
