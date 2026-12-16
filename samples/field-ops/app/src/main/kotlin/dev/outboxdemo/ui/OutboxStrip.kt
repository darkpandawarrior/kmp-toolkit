package dev.outboxdemo.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.outboxdemo.OutboxToken
import dev.outboxdemo.OutboxUi
import dev.outboxdemo.ResultKind
import dev.outboxdemo.ui.components.rememberCookie
import dev.outboxdemo.ui.components.rememberReducedMotion
import dev.outboxdemo.ui.theme.DesignTokens
import dev.outboxdemo.ui.theme.Tone
import dev.outboxdemo.ui.theme.store
import dev.storeops.core.sync.OpKind
import kotlinx.coroutines.delay

private fun OpKind.icon(): ImageVector =
    when (this) {
        OpKind.TRANSITION -> Icons.Outlined.TaskAlt
        OpKind.ADD_PHOTO -> Icons.Outlined.PhotoCamera
        OpKind.ADD_BARCODE_SCAN -> Icons.Outlined.QrCodeScanner
        OpKind.ADD_SHELF_COUNT -> Icons.Outlined.Inventory2
        OpKind.ADD_NOTE -> Icons.Outlined.EditNote
    }

private fun OpKind.word(): String =
    when (this) {
        OpKind.TRANSITION -> "Status change"
        OpKind.ADD_PHOTO -> "Photo"
        OpKind.ADD_BARCODE_SCAN -> "Scan"
        OpKind.ADD_SHELF_COUNT -> "Shelf count"
        OpKind.ADD_NOTE -> "Note"
    }

/**
 * Every pending change as a small token. While a send runs the tokens float up into the cloud, and each one gets
 * a result chip when the server answers. Reads only what the engine already exposes.
 */
@Composable
fun OutboxStrip(
    ui: OutboxUi,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val visible = ui.tokens.isNotEmpty()
    val colors = MaterialTheme.store
    // Keep the last content on screen while the card fades out.
    val shown = remember { arrayOf(ui) }
    if (visible) shown[0] = ui
    val u = shown[0]
    var now by remember { mutableLongStateOf(WallClock.now()) }
    LaunchedEffect(u.retryAt) {
        while (u.retryAt > WallClock.now()) {
            now = WallClock.now()
            delay(250)
        }
        now = WallClock.now()
    }
    val retryIn = if (!u.syncing && u.retryAt > now) ((u.retryAt - now + 999) / 1000).toInt() else 0
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(if (reduced) 0 else DesignTokens.Motion.STANDARD)),
        exit = fadeOut(tween(if (reduced) 0 else DesignTokens.Motion.DELIBERATE)),
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = DesignTokens.Shape.roundedLg,
            modifier = Modifier.fillMaxWidth().animateContentSize().semantics { contentDescription = "Outbox. ${counterLine(u)}" },
        ) {
            Column(Modifier.padding(DesignTokens.Spacing.l), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Outbox", style = MaterialTheme.typography.titleMedium)
                        Text(
                            when {
                                u.syncing -> "Sending now"
                                retryIn > 0 -> "Network hiccup. Trying again in $retryIn s"
                                u.waiting > 0 -> "${u.waiting} waiting to send"
                                else -> "All answered"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    CloudTile(u.syncing, if (u.syncing) colors.active else colors.pending, reduced)
                }
                val phase =
                    if (u.syncing && !reduced) {
                        rememberInfiniteTransition(label = "float").animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart), label = "phase").value
                    } else {
                        0f
                    }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
                    u.tokens.forEachIndexed { i, t -> TokenView(t, u.syncing, retryIn, ((phase + i * 0.2f) % 1f), reduced) }
                }
                Text(counterLine(u), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                if (u.repeats > 0) {
                    Text(
                        "Already had it: the reply was lost, the server ignored the repeat.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.duplicate.fg,
                    )
                }
            }
        }
    }
}

private fun counterLine(u: OutboxUi) = "${u.sent} sent · ${u.repeats} repeats ignored · ${u.doubled} doubled"

@Composable
private fun CloudTile(
    syncing: Boolean,
    tone: Tone,
    reduced: Boolean,
) {
    val pulse =
        if (syncing && !reduced) {
            rememberInfiniteTransition(label = "cloud").animateFloat(0.92f, 1.1f, infiniteRepeatable(tween(550), RepeatMode.Reverse), label = "pulse").value
        } else {
            1f
        }
    Box(Modifier.size(44.dp).scale(pulse).clip(DesignTokens.Shape.button).background(tone.bg), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.CloudUpload, contentDescription = null, tint = tone.fg)
    }
}

@Composable
private fun TokenView(
    t: OutboxToken,
    syncing: Boolean,
    retryIn: Int,
    phase: Float,
    reduced: Boolean,
) {
    val colors = MaterialTheme.store
    val floating = syncing && t.result == null
    val rise = with(LocalDensity.current) { 22.dp.toPx() }
    val chip: Pair<String, Tone>? =
        when {
            t.result == ResultKind.APPLIED -> "Applied" to colors.synced
            t.result == ResultKind.ALREADY -> "Already had it" to colors.duplicate
            t.result == ResultKind.NEEDS_YOU -> "Needs you" to colors.attention
            !syncing && retryIn > 0 -> "Retry in $retryIn s" to colors.pending
            else -> null
        }
    Column(Modifier.width(92.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .size(48.dp)
                .graphicsLayer {
                    if (floating && !reduced) {
                        translationY = -phase * rise
                        alpha = 1f - phase * 0.6f
                    }
                }.clip(DesignTokens.Shape.button)
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(t.kind.icon(), contentDescription = t.kind.word(), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Box(
                Modifier.align(Alignment.BottomEnd).size(16.dp).clip(rememberCookie(8, 0.12f)).background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Text(t.author.initial, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary)
            }
        }
        Text(t.kind.word(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        val lastChip = remember { arrayOf<Pair<String, Tone>?>(null) }
        if (chip != null) lastChip[0] = chip
        val alpha by androidx.compose.animation.core.animateFloatAsState(if (chip != null) 1f else 0f, tween(if (reduced) 0 else DesignTokens.Motion.DELIBERATE), label = "chip")
        Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) {
            val (text, tone) = lastChip[0] ?: ("" to colors.synced)
            if (text.isNotEmpty()) {
                Text(
                    text,
                    style = MaterialTheme.typography.labelSmall,
                    color = tone.fg,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.graphicsLayer { this.alpha = alpha }.clip(DesignTokens.Shape.chip).background(tone.bg).padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }
        }
    }
}
