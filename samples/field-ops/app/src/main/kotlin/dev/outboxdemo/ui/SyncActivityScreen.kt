package dev.outboxdemo.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import dev.outboxdemo.ui.components.StoreTopBar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.outboxdemo.BannerState
import dev.outboxdemo.OpLogEntry
import dev.outboxdemo.dropins.activityVerb
import dev.outboxdemo.ui.components.ConnectivityBanner
import dev.outboxdemo.ui.components.Pill
import dev.outboxdemo.ui.components.ResultChip
import dev.outboxdemo.ui.components.minTouchTarget
import dev.outboxdemo.ui.theme.CodeStyle
import dev.outboxdemo.ui.theme.DesignTokens
import dev.outboxdemo.ui.theme.store
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.sync.OutboxEntry
import dev.storeops.core.sync.OutboxStatus
import dev.storeops.core.sync.SyncHealth

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SyncActivityScreen(
    health: SyncHealth?,
    log: List<OpLogEntry>,
    outbox: List<OutboxEntry>,
    tasks: List<StoreTask>,
    banner: BannerState,
    backgroundSync: String,
    snackbar: SnackbarHostState,
    onBack: (() -> Unit)?,
    onRetry: (String) -> Unit,
    onOpenDemoTools: () -> Unit = {},
    onOpenTask: (String) -> Unit = {},
) {
    val now by rememberNow()
    val titles = tasks.associate { it.id to it.title }
    val byId = tasks.associateBy { it.id }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { StoreTopBar("Activity", "Sync and changes", banner, {}, onOpenDemoTools, onBack = onBack) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = DesignTokens.Spacing.screenHorizontal, vertical = DesignTokens.Spacing.s),
                verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m),
            ) {
                item(key = "health") { HealthCard(health, now, backgroundSync) }
                val dead = outbox.filter { it.status == OutboxStatus.DEAD }
                if (dead.isNotEmpty()) {
                    item(key = "dead-h") { Text("Needs attention", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.store.attention.fg) }
                    items(dead, key = { "dead-" + it.op.opId }) { e -> DeadLetterRow(e, titles[e.op.entityId], onRetry) }
                }
                item(key = "log-h") { Text("Recent activity", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (log.isEmpty()) {
                    item(key = "empty") {
                        Column(Modifier.fillMaxWidth().padding(DesignTokens.Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
                            Icon(Icons.Outlined.History, contentDescription = null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(40.dp))
                            Text("Nothing sent yet", style = MaterialTheme.typography.titleMedium)
                            Text("Each change you make is listed here once the server has answered it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    items(log, key = { "${it.opId}-${it.result}-${it.replay}-${log.indexOf(it)}" }) { e -> Box(Modifier.animateItem()) { LogRow(e, titles[e.entityId], byId[e.entityId]?.status) { onOpenTask(e.entityId) } } }
                }
                item(key = "legend") { Legend() }
                item(key = "demo") { DemoToolsItem(onOpenDemoTools) }
                item(key = "end") { Column(Modifier.size(DesignTokens.Spacing.xl)) {} }
            }
        }
    }
}

/** Demo controls live here, at the bottom, so the main screens carry no debug controls. */
@Composable
private fun DemoToolsItem(onClick: () -> Unit) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = DesignTokens.Shape.roundedMd,
        modifier = Modifier.fillMaxWidth().minTouchTarget(),
    ) {
        Row(Modifier.padding(DesignTokens.Spacing.l), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
            Icon(Icons.Outlined.Build, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                Text("Demo tools", style = MaterialTheme.typography.titleSmall)
                Text("Go offline, simulate a manager edit, replay a batch", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HealthCard(
    health: SyncHealth?,
    now: Long,
    backgroundSync: String,
) {
    val s = MaterialTheme.store
    val waiting = health?.outboxDepth ?: 0
    val oldest = health?.oldestPendingAgeMillis?.let { shortAge(it) } ?: "None"
    val last = health?.lastSuccessfulSyncAt?.let { if (now - it < 5_000) "Now" else shortAge(now - it) } ?: "Never"
    val dead = health?.deadLetters ?: 0
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = DesignTokens.Shape.roundedLg,
    ) {
        Column(Modifier.padding(DesignTokens.Spacing.l), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
            Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
                Metric("Waiting", waiting.toString(), if (waiting > 0) s.pending.fg else MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                Metric("Oldest", oldest, if (waiting > 0) s.pending.fg else MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                Metric("Last sync", last, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                Metric("Needs attention", dead.toString(), if (dead > 0) s.attention.fg else MaterialTheme.colorScheme.onSurface, Modifier.weight(1.25f))
            }
            Text(backgroundSync, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val err = health?.lastError
            if (err != null) {
                Pill("Last problem: $err", s.attention, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Metric(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = valueColor, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Legend() {
    val s = MaterialTheme.store
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), shape = DesignTokens.Shape.roundedMd) {
        Column(Modifier.padding(DesignTokens.Spacing.l), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
            Text("What the answers mean", style = MaterialTheme.typography.titleSmall)
            LegendLine(s.synced, "APPLIED", "The server accepted the change.")
            LegendLine(s.duplicate, "DUPLICATE", "Already applied, ignored safely. Sending twice does no harm.")
            LegendLine(s.attention, "CONFLICT", "Someone changed the task first, so the server's version was kept.")
        }
    }
}

@Composable
private fun LegendLine(
    tone: dev.outboxdemo.ui.theme.Tone,
    name: String,
    text: String,
) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
        Box(Modifier.width(104.dp)) { Pill(name, tone, Modifier.padding(top = 1.dp)) }
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun LogRow(
    e: OpLogEntry,
    title: String?,
    status: dev.storeops.core.domain.TaskStatus?,
    onClick: () -> Unit,
) {
    val outcome =
        when (e.result.substringBefore(":").substringBefore(" ")) {
            "APPLIED" -> "sent"
            "DUPLICATE" -> "server already had it"
            "CONFLICT" -> "not applied"
            "RETRY" -> "will retry"
            else -> "not accepted"
        }
    Card(
        onClick = onClick,
        enabled = title != null,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = DesignTokens.Shape.roundedMd,
        modifier = Modifier.animateContentSize(),
    ) {
        Row(Modifier.padding(DesignTokens.Spacing.m), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("${activityVerb(e.kind, status)} \u2018${title ?: "task"}\u2019 \u00B7 $outcome", style = MaterialTheme.typography.titleSmall)
                Text(
                    (e.author?.let { "by ${it.first} \u00B7 " } ?: "") + "op ${e.opId.take(8)} \u00B7 " + (if (e.replay) "sent again" else if (e.attempts == 0) "1st try" else "${e.attempts + 1} tries"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
            ResultChip(e.result)
        }
    }
}

@Composable
private fun DeadLetterRow(
    e: OutboxEntry,
    title: String?,
    onRetry: (String) -> Unit,
) {
    val tone = MaterialTheme.store.attention
    Card(colors = CardDefaults.cardColors(containerColor = tone.bg), shape = DesignTokens.Shape.roundedMd) {
        Row(Modifier.padding(DesignTokens.Spacing.m), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
            Column(Modifier.weight(1f)) {
                Text(title ?: "Task", style = MaterialTheme.typography.titleSmall, color = tone.fg)
                Text(e.lastError ?: "Set aside after repeated failures", style = MaterialTheme.typography.bodyMedium, color = tone.fg)
            }
            OutlinedButton(onClick = { onRetry(e.op.opId) }, Modifier.minTouchTarget(), shape = DesignTokens.Shape.button) { Text("Retry") }
        }
    }
}
