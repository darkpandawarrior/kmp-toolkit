package dev.outboxdemo.power

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.outboxdemo.DemoViewModel
import dev.outboxdemo.ui.components.minTouchTarget
import dev.outboxdemo.ui.theme.DesignTokens
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskStatus

private val Round12 = RoundedCornerShape(12.dp)

/**
 * The one call site in MainActivity. Adds, on top of the app: "Ask the store", a "View as manager" switch with the
 * Review screen, and the "Sent back" / "Approved by Meera" cards on Today. Nothing here touches :core.
 */
@Composable
fun PowerLayer(
    vm: DemoViewModel,
    snackbar: SnackbarHostState,
    onToday: Boolean,
    onOpenTask: (String) -> Unit,
) {
    var manager by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val tasks by vm.tasks.collectAsState()
    val reasons by PowerState.sentBackReason.collectAsState()
    val approvers by PowerState.approvedBy.collectAsState()

    // Tell the associate when Meera approves, once per task.
    val approvedIds = tasks.filter { it.status == TaskStatus.APPROVED && it.id in approvers }.map { it.id }
    LaunchedEffect(approvedIds.toSet()) {
        val latest = tasks.lastOrNull { it.id in approvedIds } ?: return@LaunchedEffect
        snackbar.showSnackbar("Approved by ${PowerState.MANAGER}: ${latest.title}")
    }

    if (manager) {
        BackHandler { manager = false }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            ReviewScreen(vm, onBack = { manager = false })
        }
        return
    }
    if (!onToday) return

    PowerOverlay(
        sentBack = tasks.filter { it.status == TaskStatus.REJECTED },
        approved = tasks.filter { it.status == TaskStatus.APPROVED && it.id in approvers }.take(1),
        reasons = reasons,
        approvers = approvers,
        onManager = { manager = true },
        onAsk = { asking = true },
        onOpenTask = onOpenTask,
    )
    if (asking) AskSheet(vm, onDismiss = { asking = false })
}

/** The overlay on Today: sent-back and approved cards plus the two buttons. Plain values, so a screenshot test can render it. */
@Composable
fun PowerOverlay(
    sentBack: List<StoreTask>,
    approved: List<StoreTask>,
    reasons: Map<String, String>,
    approvers: Map<String, String>,
    onManager: () -> Unit,
    onAsk: () -> Unit,
    onOpenTask: (String) -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (t in sentBack) {
                val reason = reasons[t.id]?.replaceFirstChar { it.lowercase() } ?: "please redo it"
                NoticeCard("Sent back: $reason", t.title, "Open", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer) { onOpenTask(t.id) }
            }
            for (t in approved) {
                NoticeCard("Approved by ${approvers[t.id]}", t.title, "Open", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer) { onOpenTask(t.id) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                FilledTonalButton(onClick = onManager, shape = Round12, modifier = Modifier.minTouchTarget()) { Text("View as manager") }
                FilledTonalButton(onClick = onAsk, shape = Round12, modifier = Modifier.minTouchTarget()) { Text("Ask the store") }
            }
        }
    }
}

@Composable
private fun NoticeCard(
    title: String,
    subtitle: String,
    action: String,
    container: androidx.compose.ui.graphics.Color,
    content: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().background(container, Round12).clickable(onClick = onClick).padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = content)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = content, maxLines = 1)
        }
        TextButton(onClick = onClick) { Text(action) }
    }
}
