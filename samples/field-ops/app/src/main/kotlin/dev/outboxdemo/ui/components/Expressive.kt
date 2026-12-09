package dev.outboxdemo.ui.components

// Expressive shape language, drawn by hand. The resolved material3 is 1.4.0, where MaterialShapes, the
// wavy progress indicators and LoadingIndicator are not public, and graphics-shapes is not resolvable
// offline. So: a smooth "cookie" outline from a polar curve, and a Canvas sine-wave progress bar.
// When material3 1.5 is on the BOM these can be swapped for MaterialShapes and LinearWavyProgressIndicator.
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.storeops.core.domain.TaskKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** A rounded lobed outline: radius = 1 + amplitude * cos(lobes * angle), scaled to fit the box. */
class CookieShape(private val lobes: Int, private val amplitude: Float, private val rotationDegrees: Float = 0f) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = Path()
        val steps = 240
        val fit = 1f / (1f + amplitude)
        val rot = rotationDegrees * PI.toFloat() / 180f
        for (i in 0..steps) {
            val a = i * 2f * PI.toFloat() / steps
            val r = fit * (1f + amplitude * cos(lobes * a))
            val x = size.width / 2f * (1f + r * cos(a + rot))
            val y = size.height / 2f * (1f + r * sin(a + rot))
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }
}

private val priceShape = CookieShape(lobes = 9, amplitude = 0.06f)
private val planogramShape = CookieShape(lobes = 4, amplitude = 0.16f, rotationDegrees = 45f)
private val promoShape = CookieShape(lobes = 8, amplitude = 0.10f)
private val countShape = CookieShape(lobes = 6, amplitude = 0.08f)
private val stockShape = CookieShape(lobes = 5, amplitude = 0.08f, rotationDegrees = -90f)
private val burstShape = CookieShape(lobes = 10, amplitude = 0.09f)
private val scanShape = CookieShape(lobes = 12, amplitude = 0.05f)

fun kindShape(kind: TaskKind): Shape =
    when (kind) {
        TaskKind.PRICE_CHANGE -> priceShape
        TaskKind.PLANOGRAM_RESET -> planogramShape
        TaskKind.PROMO_SETUP -> promoShape
        TaskKind.SHELF_COUNT -> countShape
        TaskKind.OUT_OF_STOCK_CHECK -> stockShape
    }

fun softBurstShape(): Shape = burstShape

fun scanActionShape(): Shape = scanShape

/**
 * A squiggle progress bar: the done part is a sine wave that drifts, the rest is a flat track.
 * The wave stands still when reduced motion is on.
 */
@Composable
fun WavyProgressBar(
    progress: Float,
    color: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    still: Boolean = rememberReducedMotion(),
) {
    val phase =
        if (still) {
            0f
        } else {
            val t = rememberInfiniteTransition(label = "wave")
            t.animateFloat(0f, 2f * PI.toFloat(), infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "phase").value
        }
    Canvas(modifier.fillMaxWidth().height(16.dp)) {
        val stroke = 5.dp.toPx()
        val amp = 3.dp.toPx()
        val wave = 22.dp.toPx()
        val midY = size.height / 2f
        val doneX = (size.width * progress.coerceIn(0f, 1f))
        val inset = stroke / 2f
        drawLine(trackColor, Offset(max(doneX, inset), midY), Offset(size.width - inset, midY), stroke, StrokeCap.Round)
        if (doneX > inset) {
            val p = Path()
            var x = inset
            p.moveTo(x, midY + amp * sin(phase - x / wave * 2f * PI.toFloat()))
            while (x < doneX) {
                x = (x + 2f).coerceAtMost(doneX)
                p.lineTo(x, midY + amp * sin(phase - x / wave * 2f * PI.toFloat()))
            }
            drawPath(p, color, style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}

/** A tiny wobbling ring that turns while something is syncing. Static when reduced motion is on. */
@Composable
fun WavySpinner(
    color: Color,
    modifier: Modifier = Modifier,
    diameter: Dp = 16.dp,
    still: Boolean = rememberReducedMotion(),
) {
    val phase =
        if (still) {
            0f
        } else {
            val t = rememberInfiniteTransition(label = "spin")
            t.animateFloat(0f, 2f * PI.toFloat(), infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart), label = "p").value
        }
    Canvas(modifier.size(diameter)) {
        val stroke = 2.dp.toPx()
        val base = size.minDimension / 2f - stroke - 1f
        val path = Path()
        val steps = 90
        for (i in 0..steps) {
            val a = i * 2f * PI.toFloat() / steps
            val r = base + 1.2f * sin(6f * a + phase * 2f)
            val x = size.width / 2f + r * cos(a + phase)
            val y = size.height / 2f + r * sin(a + phase)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, color, style = Stroke(stroke))
    }
}

@Composable
fun rememberCookie(
    lobes: Int,
    amplitude: Float,
): Shape = remember(lobes, amplitude) { CookieShape(lobes, amplitude) }
