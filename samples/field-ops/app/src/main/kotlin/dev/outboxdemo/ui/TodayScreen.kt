package dev.outboxdemo.ui

import dev.outboxdemo.dropins.HandoverEntry
import dev.outboxdemo.ui.components.WavyProgressBar
import dev.outboxdemo.ui.components.kindShape
import dev.outboxdemo.ui.components.softBurstShape
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material3.Button
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import dev.storeops.core.domain.Priority
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PinDrop
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import dev.outboxdemo.ui.components.StoreTopBar
import dev.outboxdemo.ui.components.OfflineNotice
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.outboxdemo.BannerState
import dev.outboxdemo.RowSync
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.saveable.rememberSaveable
import dev.outboxdemo.smart.Suggestion
import dev.outboxdemo.smart.aisleHeading
import dev.outboxdemo.smart.shiftSummary
import dev.outboxdemo.smart.walkOrder
import dev.outboxdemo.smart.suggestNext
import dev.outboxdemo.ui.components.ConnectivityBanner
import dev.outboxdemo.ui.components.PriorityMark
import dev.outboxdemo.ui.components.SparklineChart
import dev.outboxdemo.ui.components.pressScale
import dev.outboxdemo.ui.components.rememberReducedMotion
import dev.outboxdemo.ui.components.showsPill
import dev.outboxdemo.ui.components.SkeletonRow
import dev.outboxdemo.ui.components.StatusPill
import dev.outboxdemo.ui.components.SyncIndicator
import dev.outboxdemo.ui.components.minTouchTarget
import dev.outboxdemo.ui.theme.DesignTokens
import dev.outboxdemo.ui.theme.store
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskStatus
import kotlinx.coroutines.delay

/** What the Today screen needs, as plain values. Keeps the composable previewable and easy to test. */
data class TodayState(
    val tasks: List<StoreTask>,
    val rowSync: Map<String, RowSync>,
    val banner: BannerState,
    val pendingCount: Int,
    val oldestPendingMillis: Long?,
    val online: Boolean,
    val syncing: Boolean,
    val loading: Boolean,
    val conflictNotice: String?,
    val lastDone: StoreTask? = null,
    val selectedId: String? = null,
    val outbox: dev.outboxdemo.OutboxUi = dev.outboxdemo.OutboxUi(),
    val person: dev.outboxdemo.Person = dev.outboxdemo.Person.ASHA,
    val deadLetters: Int = 0,
)

internal enum class Section(val title: String) { OVERDUE("Overdue"), TODAY("Due today"), LATER("Later"), DONE("Done") }

/** Today is a calm glance: progress, one suggestion, the shift line and at most three urgent tasks. */
@Composable
fun TodayScreen(
    state: TodayState,
    snackbar: SnackbarHostState,
    onOpenTask: (String) -> Unit,
    onStartTask: (StoreTask) -> Unit,
    onOpenSync: () -> Unit,
    onOpenDemoControls: () -> Unit,
    onDismissConflict: () -> Unit,
    onSeeAll: () -> Unit = {},
) {
    val now by rememberNow()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { StoreTopBar("Store 0142", "Morning shift \u00B7 ${state.person.first}", state.banner, onOpenSync, onOpenDemoControls) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OfflineNotice()
            AnimatedVisibility(visible = state.conflictNotice != null) {
                Box(Modifier.padding(horizontal = DesignTokens.Spacing.screenHorizontal, vertical = DesignTokens.Spacing.s)) {
                    ConflictCard(state.conflictNotice.orEmpty(), onDismissConflict)
                }
            }
            when {
                state.loading -> LoadingList()
                state.tasks.isEmpty() -> EmptyState()
                else -> TodayGlance(state, now, onOpenTask, onStartTask, onSeeAll, onOpenSync)
            }
        }
    }
}

@Composable
private fun TodayGlance(
    state: TodayState,
    now: Long,
    onOpenTask: (String) -> Unit,
    onStartTask: (StoreTask) -> Unit,
    onSeeAll: () -> Unit,
    onOpenSync: () -> Unit = {},
) {
    val summary = remember(state.tasks, now) { shiftSummary(state.tasks, now) }
    val suggestion = remember(state.tasks, now, state.lastDone) { suggestNext(state.tasks, now, state.lastDone) }
    val urgent =
        remember(state.tasks, now, suggestion) {
            state.tasks
                .filter { it.status.isOpen && !it.isDone() && it.id != suggestion?.task?.id }
                .sortedWith(compareBy<StoreTask> { if (it.isLate(now)) 0 else 1 }.thenBy { it.priority.rank }.thenBy { it.dueAt })
                .take(3)
        }
    val openCount = state.tasks.count { it.status.isOpen && !it.isDone() }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = DesignTokens.Spacing.screenHorizontal, vertical = DesignTokens.Spacing.s),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m),
    ) {
        item(key = "alive") { dev.outboxdemo.alive.AliveSection(onOpenTask, onOpenSync) }
        item(key = "summary") { SummaryCard(state.tasks, now, state.pendingCount, state.oldestPendingMillis, state.online, summary) }
        item(key = "outbox") { OutboxStrip(state.outbox, Modifier.animateItem()) }
        item(key = "handover") { HandoverEntry(state, now, state.deadLetters) }
        if (suggestion != null) item(key = "next") { DoNextCard(suggestion, Modifier.animateItem(), onStartTask) }
        if (urgent.isNotEmpty()) {
            item(key = "urgent-h") {
                Row(Modifier.fillMaxWidth().animateItem(), verticalAlignment = Alignment.CenterVertically) {
                    SectionHeader("Needs you soon", openCount, false, Modifier.weight(1f))
                    TextButton(onClick = onSeeAll, Modifier.minTouchTarget()) { Text("See all tasks") }
                }
            }
            items(urgent, key = { it.id }) { task ->
                TaskCard(task, state.rowSync[task.id] ?: RowSync.SYNCED, now, state.selectedId == task.id, Modifier.animateItem()) { onOpenTask(task.id) }
            }
        }
        item(key = "end") { Spacer(Modifier.height(DesignTokens.Spacing.s)) }
    }
}



/** One recommended task, why, and a one-tap start. The ranking is a plain rule today (see smart/Smart.kt). */
@Composable
internal fun DoNextCard(
    suggestion: Suggestion,
    modifier: Modifier,
    onStart: (StoreTask) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val task = suggestion.task
    val starting = task.status != TaskStatus.IN_PROGRESS
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
        shape = DesignTokens.Shape.roundedLg,
        modifier = modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(Modifier.padding(DesignTokens.Spacing.l), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(28.dp).clip(softBurstShape()).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(16.dp))
                }
                Text("Suggested next", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            AnimatedContent(task.id, transitionSpec = { (slideInVertically(tween(DesignTokens.Motion.STANDARD)) { it / 3 } + fadeIn(tween(DesignTokens.Motion.STANDARD))) togetherWith fadeOut(tween(DesignTokens.Motion.QUICK)) }, label = "next") { _ ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(task.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                    Text(suggestion.reason, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Button(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                    onStart(task)
                },
                modifier = Modifier.fillMaxWidth().minTouchTarget(),
                shape = DesignTokens.Shape.button,
            ) { Text(if (starting) "Start" else "Continue") }
        }
    }
}

@Composable
internal fun SectionHeader(
    title: String,
    count: Int,
    alert: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.padding(top = DesignTokens.Spacing.s).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = if (alert) MaterialTheme.store.attention.fg else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("$count", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
    }
}

/** Sample data for the card: share of tasks finished on time, last 7 days. The demo has no history, so it is seeded. */
private val OnTimeLast7Days = listOf(71f, 78f, 74f, 82f, 85f, 83f, 88f)

@Composable
private fun SummaryCard(
    tasks: List<StoreTask>,
    now: Long,
    pending: Int,
    oldestPendingMillis: Long?,
    online: Boolean,
    summary: String?,
) {
    val done = tasks.count { it.isDone() }
    val overdue = tasks.count { it.isLate(now) }
    val reduced = rememberReducedMotion()
    val progress by animateFloatAsState(
        if (tasks.isEmpty()) 0f else done.toFloat() / tasks.size,
        tween(if (reduced) 0 else DesignTokens.Motion.DELIBERATE, easing = DesignTokens.Motion.standardEasing),
        label = "progress",
    )
    val onCard = MaterialTheme.colorScheme.onPrimaryContainer
    val alert = MaterialTheme.store.attention.fg
    val nextDue = nextDueClock(tasks, now)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        shape = DesignTokens.Shape.roundedLg,
        modifier = Modifier.animateContentSize(),
    ) {
        Column(Modifier.padding(DesignTokens.Spacing.l), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "$done of ${tasks.size} tasks done" }) {
                    Text("Today", style = MaterialTheme.typography.labelLarge, color = onCard.copy(alpha = 0.75f))
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row {
                            AnimatedContent(
                                targetState = done,
                                transitionSpec = {
                                    if (reduced) {
                                        EnterTransition.None togetherWith ExitTransition.None
                                    } else {
                                        val up = targetState > initialState
                                        (slideInVertically(tween(DesignTokens.Motion.DELIBERATE)) { if (up) it else -it } + fadeIn()) togetherWith
                                            (slideOutVertically(tween(DesignTokens.Motion.DELIBERATE)) { if (up) -it else it } + fadeOut())
                                    }
                                },
                                label = "done-count",
                            ) { n -> Text("$n", style = MaterialTheme.typography.displaySmall, color = onCard) }
                            Text(" of ${tasks.size}", style = MaterialTheme.typography.displaySmall, color = onCard)
                        }
                        Text("done", style = MaterialTheme.typography.titleMedium, color = onCard, modifier = Modifier.padding(bottom = 6.dp))
                    }
                }
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "On-time rate 88 percent over the last 7 days" }) {
                    Text("88%", style = MaterialTheme.typography.titleLarge, color = onCard)
                    SparklineChart(OnTimeLast7Days, MaterialTheme.colorScheme.primary, Modifier.size(width = 92.dp, height = 34.dp))
                    Text("On time, 7 days", style = MaterialTheme.typography.labelSmall, color = onCard.copy(alpha = 0.75f), modifier = Modifier.padding(top = 4.dp))
                }
            }
            val still = rememberReducedMotion()
            WavyProgressBar(progress, MaterialTheme.colorScheme.primary, onCard.copy(alpha = 0.16f), Modifier.fillMaxWidth(), still)
            Text(
                buildAnnotatedString {
                    if (overdue > 0) withStyle(SpanStyle(color = alert, fontWeight = FontWeight.SemiBold)) { append("$overdue overdue") } else append("Nothing overdue")
                    if (nextDue != null) append(" \u00B7 next due $nextDue")
                },
                style = MaterialTheme.typography.bodyMedium,
                color = onCard,
            )
            if (summary != null) {
                Row(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "Shift summary: $summary" },
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = onCard, modifier = Modifier.padding(top = 2.dp).size(16.dp))
                    Text(summary, style = MaterialTheme.typography.bodyMedium, color = onCard)
                }
            }
            if (pending > 0) {
                val tone = if (online) MaterialTheme.store.active else MaterialTheme.store.pending
                Row(
                    Modifier.fillMaxWidth().clip(DesignTokens.Shape.badge).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)).padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(if (online) Icons.Outlined.CloudUpload else Icons.Outlined.CloudOff, contentDescription = null, tint = tone.fg, modifier = Modifier.size(16.dp))
                    Text(
                        "$pending waiting to send" + (oldestPendingMillis?.let { " \u00B7 oldest ${shortAge(it)}" } ?: ""),
                        style = MaterialTheme.typography.labelMedium,
                        color = tone.fg,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskCard(
    task: StoreTask,
    sync: RowSync,
    now: Long,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val overdue = task.isLate(now)
    val source = remember { MutableInteractionSource() }
    val hasBadges = task.status.showsPill() || sync != RowSync.SYNCED
    Card(
        onClick = onClick,
        interactionSource = source,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = DesignTokens.Shape.roundedMd,
        modifier = modifier.fillMaxWidth().minTouchTarget().pressScale(source).animateContentSize(),
    ) {
        Column(Modifier.padding(DesignTokens.Spacing.l), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
            Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m), verticalAlignment = Alignment.Top) {
                KindTile(task)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        task.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (task.isDone()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Outlined.PinDrop, contentDescription = "Location", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(task.location, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(
                            Icons.Outlined.Schedule,
                            contentDescription = "Due time",
                            modifier = Modifier.size(16.dp),
                            tint = if (overdue) MaterialTheme.store.attention.fg else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            dueLine(task, now),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (overdue) MaterialTheme.store.attention.fg else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (overdue) FontWeight.SemiBold else null,
                        )
                        Spacer(Modifier.weight(1f))
                        PriorityMark(task.priority)
                    }
                }
            }
            if (hasBadges) {
                FlowRow(
                    Modifier.padding(start = 52.dp),
                    horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m),
                    verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.xs),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusPill(task.status)
                    SyncIndicator(sync)
                }
            }
        }
    }
}

@Composable
internal fun KindTile(
    task: StoreTask,
    size: androidx.compose.ui.unit.Dp = 40.dp,
) {
    Box(
        Modifier.size(size).clip(kindShape(task.kind)).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(kindIcon(task.kind), contentDescription = kindLabel(task.kind), tint = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

@Composable
internal fun ConflictCard(
    message: String,
    onDismiss: () -> Unit,
) {
    val tone = MaterialTheme.store.attention
    Surface(color = tone.bg, shape = DesignTokens.Shape.roundedMd) {
        Row(Modifier.padding(start = DesignTokens.Spacing.l, top = DesignTokens.Spacing.m, bottom = DesignTokens.Spacing.m, end = DesignTokens.Spacing.xs), horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = tone.fg, modifier = Modifier.padding(top = 2.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.xs)) {
                Text("Your manager reassigned this task, your change was not applied", style = MaterialTheme.typography.titleSmall, color = tone.fg)
                Text(message, style = MaterialTheme.typography.bodyMedium, color = tone.fg)
            }
            IconButton(onClick = onDismiss, Modifier.minTouchTarget()) {
                Icon(Icons.Outlined.Close, contentDescription = "Dismiss message", tint = tone.fg)
            }
        }
    }
}

@Composable
internal fun LoadingList() {
    Column(
        Modifier.fillMaxSize().padding(DesignTokens.Spacing.l).semantics { contentDescription = "Loading tasks" },
        verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.xl),
    ) {
        repeat(5) { SkeletonRow(lines = 3) }
    }
}

@Composable
internal fun EmptyState() {
    Column(
        Modifier.fillMaxSize().padding(DesignTokens.Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.AutoMirrored.Outlined.Assignment, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.outline)
        Text("No tasks right now", style = MaterialTheme.typography.titleMedium)
        Text(
            "New tasks from your manager show up here. They are kept on this phone, so you can work without signal.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Wall-clock "now" that refreshes every 30 seconds, so overdue labels stay right. */
@Composable
internal fun rememberNow(): androidx.compose.runtime.State<Long> {
    val now = remember { mutableLongStateOf(WallClock.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now.longValue = WallClock.now()
        }
    }
    return remember { object : androidx.compose.runtime.State<Long> { override val value get() = now.longValue } }
}
