// A mic button for the Count input. Android SpeechRecognizer with EXTRA_PREFER_OFFLINE, a rationale before the first
// RECORD_AUDIO prompt, and the live partial transcript. Hidden when the phone has no recogniser.
package dev.outboxdemo.dropins

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.outboxdemo.ui.components.minTouchTarget
import dev.outboxdemo.ui.theme.DesignTokens

private fun errorText(code: Int) =
    when (code) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Nothing heard. Tap the mic and say the number."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone access is off."
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "Offline speech is not installed for this language."
        else -> "Voice input did not work. Use the buttons instead."
    }

/** Mic button and transcript line. [onHeard] gets the parsed count and note. Renders nothing without a recogniser. */
@Composable
fun VoiceCountRow(onHeard: (VoiceCount) -> Unit) {
    val context = LocalContext.current
    val available = remember { SpeechRecognizer.isRecognitionAvailable(context) }
    if (!available) return
    var listening by remember { mutableStateOf(false) }
    var partial by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var rationale by remember { mutableStateOf(false) }
    val recognizer = remember { runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull() }

    DisposableEffect(recognizer) {
        recognizer?.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit

                override fun onBeginningOfSpeech() = Unit

                override fun onRmsChanged(rmsdB: Float) = Unit

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() = Unit

                override fun onEvent(eventType: Int, params: Bundle?) = Unit

                override fun onPartialResults(partialResults: Bundle?) {
                    partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                }

                override fun onError(error: Int) {
                    listening = false
                    message = errorText(error)
                }

                override fun onResults(results: Bundle?) {
                    listening = false
                    val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    // The recogniser lists alternatives; take the first one that holds a number.
                    val parsed = heard.firstNotNullOfOrNull { parseVoiceCount(it) }
                    if (parsed != null) {
                        message = null
                        onHeard(parsed)
                    } else {
                        message = "Heard “${heard.firstOrNull().orEmpty()}”. No number found. Try again."
                    }
                }
            },
        )
        onDispose {
            runCatching { recognizer?.destroy() }
        }
    }

    fun start() {
        partial = ""
        message = null
        listening = true
        val intent =
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        runCatching { recognizer?.startListening(intent) }.onFailure {
            listening = false
            message = "Voice input did not start."
        }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) start() else message = "Microphone access is off. Turn it on in the phone settings to count by voice." }
    fun hasMic(c: Context) = c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = DesignTokens.Shape.roundedMd, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(DesignTokens.Spacing.s), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
            FilledTonalButton(
                onClick = {
                    when {
                        listening -> {
                            runCatching { recognizer?.stopListening() }
                        }
                        hasMic(context) -> start()
                        else -> rationale = true
                    }
                },
                shape = DesignTokens.Shape.button,
                modifier = Modifier.minTouchTarget(),
            ) {
                Icon(if (listening) Icons.Outlined.MicOff else Icons.Outlined.Mic, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                Text(if (listening) "Stop" else "Say it")
            }
            Column(Modifier.weight(1f)) {
                val line = if (listening) partial.ifEmpty { "Listening" } else message ?: "Say a number, like “twelve, two damaged”."
                Text(line, style = MaterialTheme.typography.bodyMedium, color = if (listening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (rationale) {
        AlertDialog(
            onDismissRequest = { rationale = false },
            title = { Text("Count by voice") },
            text = { Text("The microphone is used only while you tap Say it. Speech is turned into text on this phone where it can be, and no audio is saved.") },
            confirmButton = {
                TextButton(onClick = {
                    rationale = false
                    launcher.launch(Manifest.permission.RECORD_AUDIO)
                }) { Text("Allow microphone") }
            },
            dismissButton = { TextButton(onClick = { rationale = false }) { Text("Not now") } },
        )
    }
}
