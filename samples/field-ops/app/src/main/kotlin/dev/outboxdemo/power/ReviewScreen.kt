package dev.outboxdemo.power

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.outboxdemo.DemoViewModel
import dev.storeops.core.domain.Evidence
import dev.storeops.core.domain.EvidenceItem
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Round12 = RoundedCornerShape(12.dp)
private val reasonChips = listOf("Retake photo", "Recount", "Wrong item")

/** Manager mode. Reads the server (the manager's side), so what shows here is what the server holds. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReviewScreen(
    vm: DemoViewModel,
    onBack: () -> Unit,
) {
    val server = vm.server
    var waiting by remember { mutableStateOf<List<StoreTask>>(emptyList()) }
    var evidence by remember { mutableStateOf<List<EvidenceItem>>(emptyList()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        while (true) {
            waiting = server.allTasks().filter { it.status == TaskStatus.SUBMITTED }.sortedBy { it.dueAt }
            evidence = server.allEvidence()
            delay(700)
        }
    }

    ReviewContent(
        waiting = waiting,
        evidence = evidence,
        onBack = onBack,
        onApprove = { task ->
            scope.launch {
                if (server.approve(task.id)) PowerState.approved(task.id)
                vm.syncNow()
            }
        },
        onSendBack = { task, reason ->
            scope.launch {
                if (server.reject(task.id)) PowerState.sentBack(task.id, reason)
                vm.syncNow()
            }
        },
    )
}

/** The manager review list on plain values, so a screenshot test can render it without a view model. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReviewContent(
    waiting: List<StoreTask>,
    evidence: List<EvidenceItem>,
    onBack: () -> Unit,
    onApprove: (StoreTask) -> Unit,
    onSendBack: (StoreTask, String) -> Unit,
) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Review", style = MaterialTheme.typography.titleLarge)
                Text("Viewing as ${PowerState.MANAGER}, store manager", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onBack) { Text("Back to associate") }
        }
        if (waiting.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Nothing waiting for approval. Complete a task on the associate side, then come back.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(waiting, key = { it.id }) { task ->
                    ReviewCard(
                        task = task,
                        evidence = evidence.filter { it.taskId == task.id }.sortedBy { it.createdAt },
                        onApprove = { onApprove(task) },
                        onSendBack = { reason -> onSendBack(task, reason) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewCard(
    task: StoreTask,
    evidence: List<EvidenceItem>,
    onApprove: () -> Unit,
    onSendBack: (String) -> Unit,
) {
    var sending by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf("") }
    val time = SimpleDateFormat("h:mm a", Locale.ENGLISH)
    Card(shape = Round12, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(task.title, style = MaterialTheme.typography.titleMedium)
            Text("${task.location}. Done by ${evidence.firstOrNull()?.let(::who) ?: task.assignee}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (evidence.isEmpty()) Text("No photo, count or note was added.", style = MaterialTheme.typography.bodyMedium)
            for (e in evidence) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (val ev = e.evidence) {
                        is Evidence.Photo -> {
                            // Placeholder thumbnail: the demo has no real image yet. Colour comes from the photo's hash.
                            val hue = (ev.sha256.takeLast(6).toLongOrNull(16) ?: 0L) % 360
                            Box(Modifier.size(56.dp).background(Color.hsv(hue.toFloat(), 0.35f, 0.85f), Round12), contentAlignment = Alignment.Center) { Text("Photo", style = MaterialTheme.typography.labelSmall) }
                            Text("Photo, ${ev.sizeBytes / 1000} KB", style = MaterialTheme.typography.bodyMedium)
                        }
                        is Evidence.ShelfCount -> Text("Count: ${ev.observedQty} of ${ev.sku}", style = MaterialTheme.typography.bodyMedium)
                        is Evidence.Note -> Text("Note: ${ev.text}", style = MaterialTheme.typography.bodyMedium)
                        is Evidence.BarcodeScan -> Text("Scanned ${ev.code}", style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("${who(e)}, ${time.format(Date(e.createdAt))}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (!sending) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onApprove, shape = Round12) { Text("Approve") }
                    OutlinedButton(onClick = { sending = true }, shape = Round12) { Text("Send back") }
                }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (r in reasonChips) AssistChip(onClick = { onSendBack(r) }, label = { Text(r) }, shape = Round12)
                }
                OutlinedTextField(custom, { custom = it }, label = { Text("Or write a reason") }, singleLine = true, shape = Round12, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onSendBack(custom.trim()) }, enabled = custom.isNotBlank(), shape = Round12) { Text("Send back") }
                    TextButton(onClick = { sending = false }) { Text("Cancel") }
                }
            }
        }
    }
}

private fun who(e: EvidenceItem) = if (e.deviceId == "this-phone") "Asha K." else e.deviceId
