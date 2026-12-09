package dev.outboxdemo.power

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.outboxdemo.DemoViewModel
import dev.outboxdemo.ui.WallClock
import dev.storeops.core.domain.StoreTask

/** "Ask the store": questions answered from the local task list and sync state. Deterministic, nothing invented. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AskSheet(
    vm: DemoViewModel,
    onDismiss: () -> Unit,
) {
    val tasks by vm.tasks.collectAsState()
    val depth by vm.depth.collectAsState()
    AskSheet(tasks, depth, onDismiss)
}

/** The sheet on plain values, so a screenshot test can render it without a view model. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AskSheet(
    tasks: List<StoreTask>,
    depth: Int,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf<StoreAnswer?>(null) }
    fun ask(q: String) {
        text = q
        answer = AskStore.answer(q, StoreFacts(tasks, depth, WallClock.now()))
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Ask the store", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Ask about today's work") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { ask(text) }, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) { Text("Ask") }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (s in AskStore.suggestions) AssistChip(onClick = { ask(s) }, label = { Text(s) }, shape = RoundedCornerShape(12.dp))
            }
            answer?.let { a ->
                Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(a.headline, style = MaterialTheme.typography.titleMedium)
                        for (l in a.lines) Text(l, style = MaterialTheme.typography.bodyMedium)
                        Text(a.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
