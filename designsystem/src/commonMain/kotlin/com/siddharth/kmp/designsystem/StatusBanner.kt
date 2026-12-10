package com.siddharth.kmp.designsystem

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * A banner that tells the user where things stand: connected or offline, syncing, saved, needs attention. Built on
 * [StatusTone], so it speaks the same five-way vocabulary as [StatusPill]:
 *
 * | Use for | [tone] | Default word |
 * |---|---|---|
 * | information | [StatusTone.Info] | Info |
 * | done, saved, synced | [StatusTone.Success] | Success |
 * | needs attention, will retry | [StatusTone.Warning] | Warning |
 * | failed | [StatusTone.Danger] | Error |
 * | offline, waiting, syncing | [StatusTone.Neutral] | Status |
 *
 * The look follows the field-ops outbox strip: a bordered `surfaceContainerHigh` card, a tinted tile that carries
 * the glyph and pulses while [busy], and a short headline over the message. Status is always glyph plus word, never
 * colour alone: the headline is [title], or the tone's default word when there is none. The tile tint is the pure
 * tone at 14%, and the headline and glyph are shifted toward `onSurface` ([asLabelOn]) so they clear 4.5:1 in light
 * and dark, the same rule [StatusPill] meets.
 *
 * Optional pieces:
 *  - [actionLabel] with [onAction]: one text button under the message ("Retry", "View queue"). Pass both or neither.
 *  - [onDismiss]: a close button at the top end, labelled [dismissLabel]. The banner does not hide itself; the caller
 *    owns whether it is shown.
 *  - [badge]: a small chip on the tone's tint for a count or a countdown ("3 pending", "Retry in 5 s").
 *
 * Accessibility: the banner is one merged node that reads headline then message; the action and dismiss stay
 * separate, focusable buttons with a 48dp touch target. It is a live region, so a banner that appears or changes is
 * announced: assertively for [StatusTone.Danger], politely for the rest. The pulse stops under reduced motion.
 *
 * The strings are parameters and default to English because this library bundles no string resources.
 */
@Composable
fun StatusBanner(
    message: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
    title: String? = null,
    icon: ImageVector? = tone.defaultGlyph(),
    busy: Boolean = false,
    badge: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    dismissLabel: String = "Dismiss",
    onDismiss: (() -> Unit)? = null,
    reducedMotion: Boolean = LocalReducedMotion.current,
) {
    require((actionLabel == null) == (onAction == null)) { "actionLabel and onAction go together" }
    val ink = tone.color.asLabelOn(MaterialTheme.colorScheme.onSurface)
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {
                    liveRegion = if (tone == StatusTone.Danger) LiveRegionMode.Assertive else LiveRegionMode.Polite
                },
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = DesignTokens.Shape.card,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(DesignTokens.Spacing.l),
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m),
        ) {
            if (icon != null) GlyphTile(icon, tone, ink, busy && !reducedMotion)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
                    Text(
                        text = title ?: tone.defaultWord(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ink,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (badge != null) Badge(badge, tone, ink)
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (actionLabel != null && onAction != null) {
                    TextButton(
                        onClick = onAction,
                        modifier = Modifier.minTouchTarget(),
                        // No side padding, so the label lines up with the message above it.
                        contentPadding = PaddingValues(horizontal = 0.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = ink),
                    ) { Text(actionLabel, fontWeight = FontWeight.SemiBold) }
                }
            }
            if (onDismiss != null) {
                IconButton(onClick = onDismiss, modifier = Modifier.minTouchTarget()) {
                    Icon(Icons.Filled.Close, contentDescription = dismissLabel, modifier = Modifier.size(DesignTokens.Size.icon))
                }
            }
        }
    }
}

/** The tinted tile that carries the glyph. Pulses while [pulse], the way the outbox strip's cloud tile does. */
@Composable
private fun GlyphTile(
    glyph: ImageVector,
    tone: StatusTone,
    ink: Color,
    pulse: Boolean,
) {
    val scale =
        if (pulse) {
            rememberInfiniteTransition(label = "banner-pulse")
                .animateFloat(
                    initialValue = 0.92f,
                    targetValue = 1.1f,
                    animationSpec = infiniteRepeatable(tween(PULSE_MS), RepeatMode.Reverse),
                    label = "scale",
                ).value
        } else {
            1f
        }
    Box(
        modifier =
            Modifier
                .size(DesignTokens.Size.monogramLg)
                .scale(scale)
                .clip(DesignTokens.Shape.chip)
                .background(tone.color.copy(alpha = TINT_ALPHA)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(glyph, contentDescription = null, tint = ink, modifier = Modifier.size(DesignTokens.Size.iconLg))
    }
}

@Composable
private fun Badge(
    text: String,
    tone: StatusTone,
    ink: Color,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = ink,
        maxLines = 1,
        modifier =
            Modifier
                .clip(DesignTokens.Shape.chip)
                .background(tone.color.copy(alpha = TINT_ALPHA))
                .padding(horizontal = DesignTokens.Spacing.s, vertical = DesignTokens.Spacing.xs),
    )
}

private const val TINT_ALPHA = 0.14f
private const val PULSE_MS = 550

private fun StatusTone.defaultGlyph(): ImageVector =
    when (this) {
        StatusTone.Info, StatusTone.Neutral -> Icons.Filled.Info
        StatusTone.Success -> Icons.Filled.CheckCircle
        StatusTone.Warning, StatusTone.Danger -> Icons.Filled.Warning
    }

private fun StatusTone.defaultWord(): String =
    when (this) {
        StatusTone.Info -> "Info"
        StatusTone.Success -> "Success"
        StatusTone.Warning -> "Warning"
        StatusTone.Danger -> "Error"
        StatusTone.Neutral -> "Status"
    }
