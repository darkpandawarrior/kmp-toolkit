// Copied and trimmed from the owner's kmp-toolkit:
//   kmp-toolkit/designsystem/src/commonMain/kotlin/com/siddharth/kmp/designsystem/Skeleton.kt
// Changed: package, DesignTokens import, no LocalReducedMotion (a plain parameter instead).
package dev.outboxdemo.ui.components

import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dev.outboxdemo.ui.theme.DesignTokens

/** A shimmering placeholder block. Decorative: hidden from accessibility. */
@Composable
fun SkeletonBlock(
    modifier: Modifier = Modifier,
    shape: Shape = DesignTokens.Shape.chip,
) {
    val base = Modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh).clearAndSetSemantics { }
    val highlight = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
    val transition = rememberInfiniteTransition(label = "skeleton")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
        label = "skeletonShimmer",
    )
    Box(
        modifier.then(base).drawWithContent {
            drawContent()
            val w = size.width
            val x = -w + progress * 2f * w
            drawRect(
                Brush.linearGradient(
                    colors = listOf(Color.Transparent, highlight, Color.Transparent),
                    start = Offset(x, 0f),
                    end = Offset(x + w, size.height),
                ),
            )
        },
    )
}

/** A list-row shaped skeleton: a round avatar and [lines] text bars (the last one shorter). */
@Composable
fun SkeletonRow(
    modifier: Modifier = Modifier,
    lines: Int = 2,
) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m),
    ) {
        SkeletonBlock(Modifier.size(40.dp), CircleShape)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
            repeat(lines.coerceAtLeast(1)) { i ->
                val last = i == lines - 1 && lines > 1
                SkeletonBlock(Modifier.fillMaxWidth(if (last) 0.6f else 1f).height(12.dp))
            }
        }
    }
}
