package dev.outboxdemo.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.outboxdemo.ui.components.Pill
import dev.outboxdemo.ui.components.minTouchTarget
import dev.outboxdemo.ui.components.rememberReducedMotion
import dev.outboxdemo.ui.theme.DesignTokens
import dev.outboxdemo.ui.theme.Tone
import dev.outboxdemo.ui.theme.store
import dev.storeops.core.scenario.ArrowView
import dev.storeops.core.scenario.LineState
import dev.storeops.core.scenario.PhoneView
import dev.storeops.core.scenario.ScenarioController
import dev.storeops.core.scenario.ScenarioFrame
import dev.storeops.core.scenario.ScenarioKind
import dev.storeops.core.scenario.ShelfView
import kotlinx.coroutines.delay

private val ArrowGap = 88.dp

/**
 * Two phones, one shelf, stepped through. Everything on screen is read from the real core: each step runs real
 * StockDesk calls against a real FakeStoreServer (see ScenarioPlayer in :core).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScenarioScreen(
    controller: ScenarioController,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onOpenToday: () -> Unit,
) {
    val frame by controller.frame.collectAsState()
    val kind by controller.kind.collectAsState()
    val auto by controller.auto.collectAsState()
    DisposableEffect(controller) { onDispose { controller.stopAuto() } }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Two people, last units", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, Modifier.minTouchTarget()) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to today's tasks")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            frame?.let { StepBar(it, auto, controller) }
        },
    ) { inner ->
        Column(Modifier.padding(inner).fillMaxSize()) {
            KindChips(kind, onPick = controller::open)
            val f = frame
            if (f == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Setting up the shelf", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Diagram(f, onOpenToday)
            }
        }
    }
}

@Composable
private fun KindChips(
    selected: ScenarioKind,
    onPick: (ScenarioKind) -> Unit,
) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = DesignTokens.Spacing.screenHorizontal),
        horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s),
    ) {
        for (k in ScenarioKind.entries) {
            FilterChip(selected = k == selected, onClick = { onPick(k) }, label = { Text(k.tabLabel) })
        }
    }
}

@Composable
private fun Diagram(
    f: ScenarioFrame,
    onOpenToday: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sideBySide = maxWidth >= 600.dp
        val pad = PaddingValues(horizontal = DesignTokens.Spacing.screenHorizontal, vertical = DesignTokens.Spacing.s)
        if (sideBySide) {
            Row(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PhonePane(f.phones[0], f.arrow?.phone == 0, Modifier.weight(1f))
                FlowArrow(f.arrow, 0, f.step, vertical = false, Modifier.width(ArrowGap).height(96.dp))
                ShelfCard(f.shelf, f, onOpenToday, Modifier.weight(1.1f))
                FlowArrow(f.arrow, 1, f.step, vertical = false, Modifier.width(ArrowGap).height(96.dp))
                PhonePane(f.phones[1], f.arrow?.phone == 1, Modifier.weight(1f))
            }
        } else {
            // Both phones side by side on top, the shelf under them, so all three fit one phone screen.
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad)) {
                Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
                    PhonePane(f.phones[0], f.arrow?.phone == 0, Modifier.weight(1f), compact = true)
                    PhonePane(f.phones[1], f.arrow?.phone == 1, Modifier.weight(1f), compact = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
                    FlowArrow(f.arrow, 0, f.step, vertical = true, Modifier.weight(1f).height(40.dp), phoneFirst = true)
                    FlowArrow(f.arrow, 1, f.step, vertical = true, Modifier.weight(1f).height(40.dp), phoneFirst = true)
                }
                ShelfCard(f.shelf, f, onOpenToday, Modifier.fillMaxWidth(), compact = true)
            }
        }
    }
}

// ---- The two phones ----

@Composable
private fun PhonePane(
    p: PhoneView,
    active: Boolean,
    modifier: Modifier,
    compact: Boolean = false,
) {
    val s = MaterialTheme.store
    val body = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium
    Card(
        modifier = modifier,
        shape = DesignTokens.Shape.roundedLg,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(if (active) 2.dp else 1.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            Modifier.padding(if (compact) DesignTokens.Spacing.s else DesignTokens.Spacing.m),
            verticalArrangement = Arrangement.spacedBy(if (compact) DesignTokens.Spacing.xs else DesignTokens.Spacing.s),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (compact) p.name else "${p.name}'s phone",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (p.online) Pill("Online", s.synced, icon = Icons.Outlined.CloudDone) else Pill("Offline", s.pending, icon = Icons.Outlined.CloudOff)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                Text("Clock ${p.clock}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (p.clockNote != null && !compact) Pill("Clock ${p.clockNote}", s.attention, icon = Icons.Outlined.WarningAmber)
            }
            if (p.clockNote != null && compact) Pill("Clock ${p.clockNote}", s.attention, icon = Icons.Outlined.WarningAmber)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.xs)) {
                Text("Butter", style = body, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AnimatedNumber(p.shelf, MaterialTheme.typography.titleLarge)
                Text(p.shelfLabel, style = body, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (p.lines.isEmpty()) {
                Text("Nothing done yet", style = body, color = MaterialTheme.colorScheme.outline)
            }
            for (line in p.lines) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("${line.text} at ${line.time}", style = body)
                    Pill(line.status, line.state.tone())
                    line.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}

@Composable
private fun LineState.tone(): Tone {
    val s = MaterialTheme.store
    return when (this) {
        LineState.WAITING, LineState.NOT_CONFIRMED_YET -> s.pending
        LineState.ACCEPTED, LineState.CONFIRMED -> s.synced
        LineState.NOT_CONFIRMED, LineState.NEEDS_REVIEW -> s.attention
    }
}

// ---- The shelf on the server ----

@Composable
private fun ShelfCard(
    shelf: ShelfView,
    f: ScenarioFrame,
    onOpenToday: () -> Unit,
    modifier: Modifier,
    compact: Boolean = false,
) {
    val s = MaterialTheme.store
    Card(
        modifier = modifier,
        shape = DesignTokens.Shape.roundedLg,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(
            Modifier.padding(if (compact) DesignTokens.Spacing.m else DesignTokens.Spacing.l).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (compact) DesignTokens.Spacing.xs else DesignTokens.Spacing.s),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("The shelf, as the server sees it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(shelf.product, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
                AnimatedNumber(
                    shelf.onHand,
                    MaterialTheme.typography.headlineSmall.copy(fontSize = if (compact) 32.sp else 40.sp, lineHeight = if (compact) 38.sp else 46.sp),
                )
                Text("on shelf", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.padding(bottom = 6.dp))
            }
            AnimatedVisibility(shelf.held > 0) {
                Pill("${shelf.held} held for customers", s.active)
            }
            for (note in shelf.reviewNotes) {
                Surface(color = s.attention.bg, shape = DesignTokens.Shape.button) {
                    Row(Modifier.padding(DesignTokens.Spacing.s), horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = s.attention.fg, modifier = Modifier.size(18.dp))
                        Text(note, style = MaterialTheme.typography.bodySmall, color = s.attention.fg)
                    }
                }
            }
            AnimatedVisibility(f.recount != null, enter = fadeIn(tween(DesignTokens.Motion.DELIBERATE)), exit = fadeOut()) {
                val recount = f.recount
                if (recount != null) {
                    // A banner: icon, title and one short line on the left, the Open Today button on the right.
                    val added = f.atEnd && f.kind == ScenarioKind.LAST_UNITS
                    Surface(color = s.pending.bg, shape = DesignTokens.Shape.roundedMd, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.padding(horizontal = DesignTokens.Spacing.m, vertical = DesignTokens.Spacing.xs),
                            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Assignment, contentDescription = null, tint = s.pending.fg, modifier = Modifier.size(20.dp))
                            Column(Modifier.weight(1f)) {
                                Text(recount.title, style = MaterialTheme.typography.titleSmall, color = s.pending.fg)
                                Text(
                                    if (added) "Added to the Today list." else "A person has to go and count.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = s.pending.fg,
                                )
                            }
                            if (added) TextButton(onClick = onOpenToday, Modifier.minTouchTarget()) { Text("Open Today") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimatedNumber(
    value: Int,
    style: TextStyle,
) {
    val reduced = rememberReducedMotion()
    val bad = MaterialTheme.store.attention.fg
    AnimatedContent(
        targetState = value,
        transitionSpec = {
            if (reduced) {
                ContentTransform(EnterTransition.None, ExitTransition.None)
            } else {
                val up = targetState > initialState
                (slideInVertically(tween(DesignTokens.Motion.DELIBERATE)) { if (up) it else -it } + fadeIn(tween(DesignTokens.Motion.STANDARD))) togetherWith
                    (slideOutVertically(tween(DesignTokens.Motion.DELIBERATE)) { if (up) -it else it } + fadeOut(tween(DesignTokens.Motion.QUICK)))
            }
        },
        label = "number",
    ) { n ->
        Text(
            n.toString(),
            style = style,
            color = if (n < 0) bad else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { contentDescription = "$n" },
        )
    }
}

// ---- The arrows ----

/**
 * A line between a phone and the shelf. When that phone is talking in this step, a dot travels to the server and
 * a second dot comes back with the answer. Phone 0 is on the start side, phone 1 on the end side.
 */
@Composable
private fun FlowArrow(
    arrow: ArrowView?,
    phone: Int,
    step: Int,
    vertical: Boolean,
    modifier: Modifier,
    // True when this phone is at the top or start of the line. Phone 1 is on the far side unless both sit on top.
    phoneFirst: Boolean = phone == 0,
) {
    val active = arrow != null && arrow.phone == phone
    val reduced = rememberReducedMotion()
    val progress = remember(step, active) { Animatable(if (active && !reduced) 0f else 2f) }
    LaunchedEffect(step, active) {
        if (active && !reduced) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(800, easing = LinearEasing))
            delay(200)
            progress.animateTo(2f, tween(600, easing = LinearEasing))
        } else {
            progress.snapTo(2f)
        }
    }
    val line = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    val out = MaterialTheme.colorScheme.primary
    val back = MaterialTheme.store.synced.fg
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val inset = 4.dp.toPx()
            // "phone end" and "server end" of the line. Phone 1 sits on the opposite side of the shelf from phone 0.
            val (phoneEnd, serverEnd) =
                if (vertical) {
                    val x = size.width / 2
                    if (phoneFirst) Offset(x, inset) to Offset(x, size.height - inset) else Offset(x, size.height - inset) to Offset(x, inset)
                } else {
                    val y = size.height / 2
                    if (phoneFirst) Offset(inset, y) to Offset(size.width - inset, y) else Offset(size.width - inset, y) to Offset(inset, y)
                }
            drawLine(
                color = line,
                start = phoneEnd,
                end = serverEnd,
                strokeWidth = if (active) 3.dp.toPx() else 2.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = if (active) null else PathEffect.dashPathEffect(floatArrayOf(10f, 10f)),
            )
            // Arrow head at the server end.
            val dir = (serverEnd - phoneEnd).let { it / it.getDistance() }
            val side = Offset(-dir.y, dir.x)
            val tip = serverEnd
            val headLen = 10.dp.toPx()
            val headWide = 6.dp.toPx()
            for (sign in listOf(-1f, 1f)) {
                drawLine(line, tip, tip - dir * headLen + side * (headWide * sign), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            }
            val t = progress.value
            if (active && t < 2f) {
                val going = t <= 1f
                val at = if (going) t else t - 1f
                val from = if (going) phoneEnd else serverEnd
                val to = if (going) serverEnd else phoneEnd
                val pos = Offset(from.x + (to.x - from.x) * at, from.y + (to.y - from.y) * at)
                drawCircle(if (going) out else back, radius = 7.dp.toPx(), center = pos)
            }
        }
        if (active) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = DesignTokens.Shape.badge) {
                Text(
                    arrow.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

// ---- The step bar ----

@Composable
private fun StepBar(
    f: ScenarioFrame,
    auto: Boolean,
    controller: ScenarioController,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
        Column(
            // The bar sits under the gesture bar, so its content is lifted by the navigation bar inset.
            Modifier.navigationBarsPadding().padding(horizontal = DesignTokens.Spacing.screenHorizontal, vertical = DesignTokens.Spacing.m),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s),
        ) {
            Text(
                "Step ${f.step} of ${f.stepCount} · ${f.time} · ${f.heading}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            LinearProgressIndicator(progress = { f.step.toFloat() / f.stepCount }, modifier = Modifier.fillMaxWidth())
            Text(f.explanation, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.heightIn(min = 56.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s), modifier = Modifier.fillMaxWidth()) {
                val pad = PaddingValues(horizontal = 8.dp)
                OutlinedButton(onClick = controller::restart, Modifier.weight(1f).minTouchTarget(), contentPadding = pad) {
                    Text("Start over", maxLines = 1)
                }
                FilledTonalButton(onClick = controller::toggleAuto, Modifier.weight(1f).minTouchTarget(), contentPadding = pad) {
                    Icon(if (auto) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(if (auto) "Pause" else "Auto-play", maxLines = 1, modifier = Modifier.padding(start = 4.dp))
                }
                Button(onClick = controller::next, Modifier.weight(1f).minTouchTarget(), enabled = !f.atEnd && !auto, contentPadding = pad) {
                    Text(if (f.atEnd) "Done" else "Next", maxLines = 1)
                }
            }
        }
    }
}
