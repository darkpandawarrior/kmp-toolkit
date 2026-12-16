// Proof-gated Complete: the button stays off until every step is ticked and the evidence this kind of task needs
// is on the phone. It says what is left, and a short check animation plays when the task is completed.
package dev.outboxdemo.dropins

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.storeops.core.domain.Evidence
import dev.storeops.core.domain.EvidenceItem
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import kotlinx.coroutines.delay

/** What is still missing before a task can be completed. */
data class ProofGap(
    val steps: Int,
    val photos: Int,
    val counts: Int,
    val scans: Int,
) {
    val none: Boolean get() = steps + photos + counts + scans == 0

    /** "2 steps and 1 photo left", or null when nothing is left. */
    fun label(): String? {
        val parts =
            buildList {
                if (steps > 0) add(if (steps == 1) "1 step" else "$steps steps")
                if (photos > 0) add(if (photos == 1) "1 photo" else "$photos photos")
                if (counts > 0) add(if (counts == 1) "1 count" else "$counts counts")
                if (scans > 0) add(if (scans == 1) "1 scan" else "$scans scans")
            }
        if (parts.isEmpty()) return null
        val text = if (parts.size == 1) parts[0] else parts.dropLast(1).joinToString(", ") + " and " + parts.last()
        return "$text left"
    }
}

/** The one piece of evidence each kind of task needs. A price change needs a scan, a count task a count, the rest a photo. */
fun proofGap(
    task: StoreTask,
    stepsTicked: Int,
    evidence: List<EvidenceItem>,
): ProofGap {
    fun have(f: (Evidence) -> Boolean) = evidence.count { f(it.evidence) }
    return ProofGap(
        steps = (task.steps.size - stepsTicked).coerceAtLeast(0),
        photos = if (task.kind == TaskKind.PLANOGRAM_RESET || task.kind == TaskKind.PROMO_SETUP || task.kind == TaskKind.OUT_OF_STOCK_CHECK) (1 - have { it is Evidence.Photo }).coerceAtLeast(0) else 0,
        counts = if (task.kind == TaskKind.SHELF_COUNT) (1 - have { it is Evidence.ShelfCount }).coerceAtLeast(0) else 0,
        scans = if (task.kind == TaskKind.PRICE_CHANGE) (1 - have { it is Evidence.BarcodeScan }).coerceAtLeast(0) else 0,
    )
}

/** A green check that pops in over the screen and fades. Calls [onDone] when it has played. */
@Composable
fun CompletionCheck(onDone: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
        delay(350)
        onDone()
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(104.dp).scale(0.6f + 0.4f * progress.value).alpha(if (progress.value < 1f) progress.value else 1f).background(MaterialTheme.colorScheme.primary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Check, contentDescription = "Task completed", tint = Color.White, modifier = Modifier.size(64.dp))
        }
    }
}
