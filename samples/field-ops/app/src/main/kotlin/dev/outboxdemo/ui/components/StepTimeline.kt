// Copied from the owner's kmp-toolkit: kmp-toolkit/designsystem/src/commonMain/kotlin/com/siddharth/kmp/designsystem/StepTimeline.kt
// Changed: package, ImmutableList -> List, no LocalReducedMotion (plain parameter), DesignTokens import.
package dev.outboxdemo.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.outboxdemo.ui.theme.DesignTokens

/** The lifecycle state of a single timeline node. */
enum class StepState { PENDING, ACTIVE, DONE, ERROR }

/**
 * One node in a [StepTimeline]: a titled step with an optional subtitle, its [state], and an
 * ordered [payload] of key/value rows revealed beneath the step.
 */
@Immutable
data class TimelineStep(
    val title: String,
    val subtitle: String?,
    val state: StepState,
    val payload: List<Pair<String, String>>,
)

/**
 * A vertical, connected timeline. Each step renders a coloured node joined by a rail to the next;
 * ACTIVE pulses in the primary colour, DONE shows a check, ERROR shows a cross, PENDING is muted.
 * Any step's payload key/value rows render inline beneath its title.
 *
 * Extracted from PaymentsLab-KMP's `core/designsystem/StepTimeline.kt` (backlog #30) — the
 * payment-domain step mapping (`StepMapper.kt`) stayed app-side; this file is domain-free.
 */
@Composable
fun StepTimeline(
    steps: List<TimelineStep>,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        steps.forEachIndexed { index, step ->
            StepTimelineRow(
                step = step,
                isFirst = index == 0,
                isLast = index == steps.lastIndex,
                reducedMotion = reducedMotion,
            )
        }
    }
}

@Composable
private fun StepTimelineRow(
    step: TimelineStep,
    isFirst: Boolean,
    isLast: Boolean,
    reducedMotion: Boolean,
) {
    val nodeColor = step.state.nodeColor()
    val railColor = MaterialTheme.colorScheme.outlineVariant

    // Merged so a screen reader reads one item per step: "<state>, <title>, <subtitle>".
    Row(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }) {
        // Rail + node gutter.
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(NodeGutterWidth),
        ) {
            Box(
                modifier =
                    Modifier
                        .width(RailWidth)
                        .height(DesignTokens.Spacing.s)
                        .background(if (isFirst) Color.Transparent else railColor),
            )
            StepNode(state = step.state, color = nodeColor, reducedMotion = reducedMotion)
            Box(
                modifier =
                    Modifier
                        .width(RailWidth)
                        .weight(1f)
                        .background(if (isLast) Color.Transparent else railColor),
            )
        }

        Spacer(Modifier.width(DesignTokens.Spacing.m))

        // Step content.
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .padding(bottom = if (isLast) 0.dp else DesignTokens.Spacing.l),
        ) {
            Text(
                text = step.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color =
                    if (step.state == StepState.PENDING) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
            )
            if (step.subtitle != null) {
                Text(
                    text = step.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = DesignTokens.Spacing.xs),
                )
            }
            if (step.payload.isNotEmpty()) {
                StepPayload(
                    entries = step.payload,
                    modifier = Modifier.padding(top = DesignTokens.Spacing.s),
                )
            }
        }
    }
}

@Composable
private fun StepNode(
    state: StepState,
    color: Color,
    reducedMotion: Boolean,
) {
    val animatedColor by animateColorAsState(color, label = "nodeColor")

    Box(contentAlignment = Alignment.Center) {
        if (state == StepState.ACTIVE && reducedMotion) {
            // Static halo: the active state stays visible without the infinite pulse.
            Box(
                modifier =
                    Modifier
                        .size(NodeSize)
                        .scale(STATIC_HALO_SCALE)
                        .clip(CircleShape)
                        .background(animatedColor.copy(alpha = 0.22f)),
            )
        } else if (state == StepState.ACTIVE) {
            // Pulsing halo behind the active node.
            val transition = rememberInfiniteTransition(label = "activePulse")
            val pulse by transition.animateFloat(
                initialValue = 0.9f,
                targetValue = 1.7f,
                animationSpec =
                    infiniteRepeatable(
                        animation = tween(durationMillis = 1100),
                        repeatMode = RepeatMode.Reverse,
                    ),
                label = "pulseScale",
            )
            Box(
                modifier =
                    Modifier
                        .size(NodeSize)
                        .scale(pulse)
                        .clip(CircleShape)
                        .background(animatedColor.copy(alpha = 0.22f)),
            )
        }
        Box(
            modifier =
                Modifier
                    .size(NodeSize)
                    .clip(CircleShape)
                    .background(animatedColor),
            contentAlignment = Alignment.Center,
        ) {
            when (state) {
                StepState.DONE ->
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = DONE_DESCRIPTION,
                        tint = Color.White,
                        modifier = Modifier.size(NodeIconSize),
                    )
                StepState.ERROR ->
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = ERROR_DESCRIPTION,
                        tint = Color.White,
                        modifier = Modifier.size(NodeIconSize),
                    )
                StepState.ACTIVE ->
                    Box(
                        modifier =
                            Modifier
                                .semantics { contentDescription = ACTIVE_DESCRIPTION }
                                .size(NodeInnerDotSize)
                                .clip(CircleShape)
                                .background(Color.White),
                    )
                StepState.PENDING -> Box(Modifier.size(NodeInnerDotSize).semantics { contentDescription = PENDING_DESCRIPTION })
            }
        }
    }
}

@Composable
private fun StepPayload(
    entries: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(DesignTokens.Shape.badge)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(DesignTokens.Spacing.m),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.xs),
    ) {
        entries.forEach { (key, value) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = key,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(2f),
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(3f),
                )
            }
        }
    }
}

@Composable
private fun StepState.nodeColor(): Color =
    when (this) {
        StepState.PENDING -> MaterialTheme.colorScheme.surfaceVariant
        StepState.ACTIVE -> MaterialTheme.colorScheme.primary
        StepState.DONE -> TimelineSuccessColor
        StepState.ERROR -> TimelineDangerColor
    }

// Contrast: the original 0xFF1E9E6A was 3.41:1 against the white check (fails WCAG AA 4.5:1 for a
// 14dp glyph). 0xFF178057 is 4.93:1; the danger red was already 4.87:1.
// PaymentsLab-KMP's StepTimeline read app-tuned `StatusColors.Success`/`.Danger` (same
// package, internal to that module). StatusColors stays app-side (GatewayStatusBadge, which is
// branded, still needs the full 5-tone set) — these two literal values are copied here so the
// timeline node colours are unchanged. Promote to a shared semantic-color token if a 3rd
// StepTimeline-shaped consumer needs the same tones.
private val TimelineSuccessColor = Color(0xFF178057)
private val TimelineDangerColor = Color(0xFFCE3B3B)

private const val STATIC_HALO_SCALE = 1.3f
private const val DONE_DESCRIPTION = "Done"
private const val ERROR_DESCRIPTION = "Failed"
private const val ACTIVE_DESCRIPTION = "In progress"
private const val PENDING_DESCRIPTION = "Pending"

private val NodeGutterWidth = 24.dp
private val NodeSize = 20.dp
private val NodeInnerDotSize = 8.dp
private val NodeIconSize = 14.dp
private val RailWidth = 2.dp

/**
 * The same steps laid out left to right, for places where the vertical [StepTimeline] is too tall.
 * Added for this app: it reuses the timeline's node, colours and [StepState]. Only the layout is new.
 */
@Composable
fun StepRail(
    steps: List<TimelineStep>,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
) {
    Row(modifier = modifier.fillMaxWidth()) {
        steps.forEachIndexed { index, step ->
            val rail = MaterialTheme.colorScheme.outlineVariant
            Column(
                modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).height(RailWidth).background(if (index == 0) Color.Transparent else rail))
                    StepNode(state = step.state, color = step.state.nodeColor(), reducedMotion = reducedMotion)
                    Box(Modifier.weight(1f).height(RailWidth).background(if (index == steps.lastIndex) Color.Transparent else rail))
                }
                Text(
                    text = step.title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (step.state == StepState.ACTIVE) FontWeight.Bold else FontWeight.Medium,
                    color = if (step.state == StepState.PENDING) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = DesignTokens.Spacing.s),
                    maxLines = 1,
                )
                if (step.subtitle != null && step.state != StepState.DONE) {
                    Text(
                        text = step.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 2.dp),
                    )
                }
            }
        }
    }
}
