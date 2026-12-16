// Count input pieces: the product name comes from the task, "1 unit" is singular, the number can be typed, and the
// plus and minus buttons repeat while held.
package dev.outboxdemo.dropins

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.outboxdemo.ui.theme.DesignTokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** "Count cooking oil" is "Cooking oil"; "Check butter 500 g, out of stock" is "Butter 500 g". */
fun productOf(title: String): String =
    title
        .replace(Regex("^(Recount|Count|Check)\\s+", RegexOption.IGNORE_CASE), "")
        .replace(Regex(",?\\s*out of stock$", RegexOption.IGNORE_CASE), "")
        .trim()
        .replaceFirstChar { it.uppercase() }
        .ifEmpty { title }

/** "1 unit", "12 units". */
fun unitsText(n: Int) = if (n == 1) "1 unit" else "$n units"

/** A square +/- button: one step on tap, then repeating after a short hold. */
@Composable
fun RepeatStepButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onStep: () -> Unit,
) {
    val step by rememberUpdatedState(onStep)
    val on by rememberUpdatedState(enabled)
    val scope = rememberCoroutineScope()
    Surface(
        color = if (enabled) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = DesignTokens.Shape.button,
        modifier =
            Modifier
                .size(52.dp)
                .semantics {
                    contentDescription = description
                    role = Role.Button
                }.pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        if (!on) return@detectTapGestures
                        step()
                        var job: Job? = null
                        job =
                            scope.launch {
                                delay(450)
                                while (on) {
                                    step()
                                    delay(70)
                                }
                            }
                        tryAwaitRelease()
                        job.cancel()
                    })
                },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = if (enabled) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.outline)
        }
    }
}

/** The big number. Tap it to type a number; Done keeps it. */
@Composable
fun TypeableCount(
    qty: Int,
    enabled: Boolean,
    onChange: (Int) -> Unit,
) {
    var typing by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    if (typing) {
        OutlinedTextField(
            value = text,
            onValueChange = { v -> text = v.filter { it.isDigit() }.take(5) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions =
                KeyboardActions(onDone = {
                    text.toIntOrNull()?.let(onChange)
                    typing = false
                }),
            textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center),
            shape = DesignTokens.Shape.button,
            modifier = Modifier.size(width = 120.dp, height = 72.dp).focusRequester(focus),
        )
        androidx.compose.runtime.LaunchedEffect(Unit) { focus.requestFocus() }
    } else {
        Text(
            "$qty",
            style = MaterialTheme.typography.displaySmall,
            modifier =
                Modifier
                    .clickable(enabled = enabled, onClickLabel = "Type a number") {
                        text = qty.toString()
                        typing = true
                    }.semantics { contentDescription = unitsText(qty) + " seen. Tap to type a number" },
        )
    }
}
