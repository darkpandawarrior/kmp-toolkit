// One-tap shift handover note on Today. The facts come from real local state: tasks, the outbox depth and the
// dead letters. Written by Gemini Nano (ML Kit GenAI Summarization) when the phone has it, otherwise built from a
// fixed template. The sheet says which one.
package dev.outboxdemo.dropins

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.outboxdemo.ui.TodayState
import dev.outboxdemo.ui.clockTime
import dev.outboxdemo.ui.components.minTouchTarget
import dev.outboxdemo.ui.isDone
import dev.outboxdemo.ui.isLate
import dev.outboxdemo.ui.theme.DesignTokens
import dev.storeops.core.domain.StoreTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the handover says. All of it is read from the phone, none of it is invented. */
data class HandoverFacts(
    val timeText: String,
    val done: Int,
    val total: Int,
    val overdueTitles: List<String>,
    val waitingToSync: Int,
    val setAside: Int,
    val recounts: Int,
)

fun handoverFacts(
    tasks: List<StoreTask>,
    now: Long,
    waitingToSync: Int,
    setAside: Int,
): HandoverFacts =
    HandoverFacts(
        timeText = clockTime(now),
        done = tasks.count { it.isDone() },
        total = tasks.size,
        overdueTitles = tasks.filter { it.isLate(now) }.sortedBy { it.dueAt }.map { it.title },
        waitingToSync = waitingToSync,
        setAside = setAside,
        recounts = tasks.count { it.id.startsWith("task-recount") },
    )

private fun plural(
    n: Int,
    one: String,
    many: String = "${one}s",
) = if (n == 1) "1 $one" else "$n $many"

/** The deterministic note. Also the input Gemini Nano is asked to summarise. */
fun buildHandoverText(f: HandoverFacts): String =
    buildString {
        appendLine("Shift handover, Store 0142, ${f.timeText}")
        appendLine("Done: ${f.done} of ${plural(f.total, "task")}.")
        if (f.overdueTitles.isEmpty()) {
            appendLine("Overdue: none.")
        } else {
            appendLine("Overdue: ${f.overdueTitles.size}. ${f.overdueTitles.take(3).joinToString("; ")}${if (f.overdueTitles.size > 3) "; and ${f.overdueTitles.size - 3} more" else ""}.")
        }
        appendLine(if (f.waitingToSync == 0) "Waiting to sync: nothing, everything has reached the server." else "Waiting to sync: ${plural(f.waitingToSync, "change")} saved on this phone.")
        appendLine(if (f.setAside == 0) "Set aside: nothing." else "Set aside: ${plural(f.setAside, "change")} that failed after several tries and need a retry.")
        append(if (f.recounts == 0) "Recounts opened: none." else "Recounts opened: ${f.recounts}.")
    }

/** "Handover note" button for Today. Opens the sheet. */
@Composable
fun HandoverEntry(
    state: TodayState,
    now: Long,
    deadLetters: Int,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, shape = DesignTokens.Shape.button, modifier = modifier.fillMaxWidth().minTouchTarget()) {
        Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp).padding(end = 0.dp))
        Text("Handover note", modifier = Modifier.padding(start = 8.dp))
    }
    if (open) {
        val facts = remember(state.tasks, now / 60_000, state.pendingCount, deadLetters) { handoverFacts(state.tasks, now, state.pendingCount, deadLetters) }
        HandoverSheet(facts) { open = false }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HandoverSheet(
    facts: HandoverFacts,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val template = remember(facts) { buildHandoverText(facts) }
    var fromNano by remember { mutableStateOf(false) }
    var trying by remember { mutableStateOf(true) }
    val text by produceState(template, template) {
        val nano = withContext(Dispatchers.Default) { summariseOnDevice(context, template) }
        trying = false
        if (nano != null) {
            fromNano = true
            value = nano
        }
    }
    val copied = rememberCoroutineScope()
    var copiedFlag by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = DesignTokens.Spacing.l).padding(bottom = DesignTokens.Spacing.xl), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
            Text("Handover note", style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
                if (trying) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Text(
                    if (fromNano) "Written on this phone by Gemini Nano" else if (trying) "Built from today's tasks. Checking for Gemini Nano" else "Built from today's tasks",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = DesignTokens.Shape.roundedMd, modifier = Modifier.fillMaxWidth()) {
                Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(DesignTokens.Spacing.m).verticalScroll(rememberScrollState()))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Handover note", text))
                        copiedFlag = true
                    },
                    shape = DesignTokens.Shape.button,
                    modifier = Modifier.weight(1f).minTouchTarget(),
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(if (copiedFlag) "Copied" else "Copy", modifier = Modifier.padding(start = 8.dp))
                }
                FilledTonalButton(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Shift handover").putExtra(Intent.EXTRA_TEXT, text)
                        runCatching { context.startActivity(Intent.createChooser(send, "Share handover note").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    },
                    shape = DesignTokens.Shape.button,
                    modifier = Modifier.weight(1f).minTouchTarget(),
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Share", modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}
