// Copied from the owner's Doori: Doori/core/ui/src/commonMain/kotlin/com/mileway/core/ui/components/SparklineChart.kt
// Changed: package; size comes from the caller; soft area fill under the line and a dot on the last point.
package dev.outboxdemo.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke

/** A small line chart for one series, scaled to its own min and max. Draws nothing for fewer than 2 points. */
@Composable
fun SparklineChart(
    values: List<Float>,
    color: Color,
    modifier: Modifier = Modifier,
    strokeWidthDp: Float = 2.5f,
) {
    if (values.size < 2) return
    val min = values.min()
    val max = values.max()
    val range = (max - min).takeIf { it > 0f } ?: 1f
    Canvas(modifier) {
        val pad = strokeWidthDp * density * 2
        val stepX = (size.width - pad * 2) / (values.size - 1)
        fun point(i: Int) = Offset(pad + i * stepX, pad + (size.height - pad * 2) - ((values[i] - min) / range) * (size.height - pad * 2))
        val line = Path().apply { values.indices.forEach { i -> point(i).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } } }
        val area = Path().apply {
            addPath(line)
            lineTo(point(values.lastIndex).x, size.height)
            lineTo(point(0).x, size.height)
            close()
        }
        drawPath(area, color.copy(alpha = 0.14f))
        drawPath(line, color, style = Stroke(width = strokeWidthDp * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(color, radius = strokeWidthDp * density * 1.8f, center = point(values.lastIndex))
    }
}
