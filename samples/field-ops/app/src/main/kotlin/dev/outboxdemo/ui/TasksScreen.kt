package dev.outboxdemo.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import dev.outboxdemo.RowSync
import dev.outboxdemo.smart.aisleHeading
import dev.outboxdemo.smart.walkOrder
import dev.outboxdemo.ui.components.OfflineNotice
import dev.outboxdemo.ui.components.StoreTopBar
import dev.outboxdemo.ui.components.minTouchTarget
import dev.outboxdemo.ui.components.rememberReducedMotion
import dev.outboxdemo.ui.theme.DesignTokens
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskStatus
import kotlinx.coroutines.delay

internal enum class TaskFilter(val label: String) {
    ALL("All"),
    OVERDUE("Overdue"),
    NEEDS_EVIDENCE("Needs evidence"),
    WAITING("Waiting to sync"),
}

/** True when a swipe can start this task. */
internal fun StoreTask.canStart() = status == TaskStatus.ASSIGNED || status == TaskStatus.REJECTED

/**
 * Tasks is the control surface: search, one row of filters with counts, a sort menu, sticky section headers,
 * pull to refresh and swipe to start. Everything is a rule on the local data.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TasksScreen(
    state: TodayState,
    snackbar: SnackbarHostState,
    onOpenTask: (String) -> Unit,
    onSwipeStart: (StoreTask) -> Unit,
    onRefresh: () -> Unit,
    onOpenSync: () -> Unit,
    onOpenDemoControls: () -> Unit,
) {
    val now by rememberNow()
    val reduced = rememberReducedMotion()
    var query by rememberSaveable { mutableStateOf("") }
    var filterName by rememberSaveable { mutableStateOf(TaskFilter.ALL.name) }
    var byRoute by rememberSaveable { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    val filter = TaskFilter.valueOf(filterName)
    LaunchedEffect(refreshing) {
        if (refreshing) {
            delay(if (reduced) 200 else 900)
            refreshing = false
        }
    }

    val matchesQuery =
        remember(state.tasks, query) {
            val q = query.trim().lowercase()
            state.tasks.filter { q.isEmpty() || it.title.lowercase().contains(q) || it.location.lowercase().contains(q) || kindLabel(it.kind).lowercase().contains(q) || it.steps.any { s -> s.lowercase().contains(q) } }
        }

    fun inFilter(
        t: StoreTask,
        f: TaskFilter,
    ) = when (f) {
        TaskFilter.ALL -> true
        TaskFilter.OVERDUE -> t.isLate(now)
        TaskFilter.NEEDS_EVIDENCE -> t.status == TaskStatus.IN_PROGRESS
        TaskFilter.WAITING -> (state.rowSync[t.id] ?: RowSync.SYNCED) != RowSync.SYNCED
    }
    val counts = TaskFilter.entries.associateWith { f -> matchesQuery.count { inFilter(it, f) } }
    val shownTasks = matchesQuery.filter { inFilter(it, filter) }
    val grouped: Map<String, List<StoreTask>> =
        remember(shownTasks, now, byRoute) {
            if (byRoute) {
                walkOrder(shownTasks).groupBy { if (it.isDone() || !it.status.isOpen) "Done" else aisleHeading(it.location) }
            } else {
                val order = Section.entries
                shownTasks
                    .groupBy { t ->
                        when {
                            t.isDone() || t.status == TaskStatus.ESCALATED -> Section.DONE
                            t.isLate(now) -> Section.OVERDUE
                            t.dueAt - now < 14 * 3_600_000L -> Section.TODAY
                            else -> Section.LATER
                        }
                    }.toList()
                    .sortedBy { order.indexOf(it.first) }
                    .associate { it.first.title to it.second }
            }
        }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            StoreTopBar(
                "Tasks",
                "Store 0142",
                state.banner,
                onOpenSync,
                onOpenDemoControls,
                extraActions = {
                    Box {
                        IconButton(onClick = { sortOpen = true }, Modifier.minTouchTarget()) {
                            Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = "Sort tasks, now ${if (byRoute) "by route" else "by due time"}")
                        }
                        DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("By due time") },
                                leadingIcon = { if (!byRoute) Icon(Icons.Outlined.Check, contentDescription = "Selected") },
                                onClick = {
                                    byRoute = false
                                    sortOpen = false
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("By route (fewer steps)") },
                                leadingIcon = { if (byRoute) Icon(Icons.Outlined.Check, contentDescription = "Selected") },
                                onClick = {
                                    byRoute = true
                                    sortOpen = false
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OfflineNotice()
            if (state.loading) {
                LoadingList()
            } else {
                PullToRefreshBox(
                    isRefreshing = refreshing,
                    onRefresh = {
                        refreshing = true
                        onRefresh()
                    },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = DesignTokens.Spacing.xl),
                        verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m),
                    ) {
                        item(key = "search") {
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                placeholder = { Text("Search tasks, aisles, products") },
                                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (query.isNotEmpty()) {
                                        IconButton(onClick = { query = "" }, Modifier.minTouchTarget()) { Icon(Icons.Outlined.Close, contentDescription = "Clear search") }
                                    }
                                },
                                shape = DesignTokens.Shape.roundedMd,
                                colors =
                                    OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                    ),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = DesignTokens.Spacing.screenHorizontal),
                            )
                        }
                        item(key = "filters") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = DesignTokens.Spacing.screenHorizontal),
                                horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s),
                            ) {
                                items(TaskFilter.entries.toList(), key = { it.name }) { f ->
                                    FilterChip(
                                        selected = filter == f,
                                        onClick = { filterName = f.name },
                                        label = { Text("${f.label} ${counts[f] ?: 0}") },
                                        modifier = Modifier.minTouchTarget(),
                                    )
                                }
                            }
                        }
                        if (shownTasks.isEmpty()) {
                            item(key = "empty") { FilterEmpty(filter, query) }
                        }
                        grouped.forEach { (title, list) ->
                            stickyHeader(key = "h-$title") {
                                Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                                    SectionHeader(title, list.size, title == Section.OVERDUE.title, Modifier.padding(horizontal = DesignTokens.Spacing.screenHorizontal, vertical = DesignTokens.Spacing.xs))
                                }
                            }
                            items(list, key = { it.id }) { task ->
                                SwipeRow(task, state, now, Modifier.animateItem().padding(horizontal = DesignTokens.Spacing.screenHorizontal), onOpenTask, onSwipeStart)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeRow(
    task: StoreTask,
    state: TodayState,
    now: Long,
    modifier: Modifier,
    onOpenTask: (String) -> Unit,
    onSwipeStart: (StoreTask) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val card: @Composable () -> Unit = {
        TaskCard(task, state.rowSync[task.id] ?: RowSync.SYNCED, now, state.selectedId == task.id, Modifier) { onOpenTask(task.id) }
    }
    if (!task.canStart()) {
        Box(modifier) { card() }
        return
    }
    val swipe =
        rememberSwipeToDismissBoxState(
            confirmValueChange = { value ->
                if (value == SwipeToDismissBoxValue.StartToEnd) {
                    haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                    onSwipeStart(task)
                }
                // Always snap back: the start happens after the Undo window, so the row never jumps.
                false
            },
        )
    SwipeToDismissBox(
        state = swipe,
        modifier = modifier,
        enableDismissFromEndToStart = false,
        backgroundContent = {
            Row(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer, DesignTokens.Shape.roundedMd).padding(horizontal = DesignTokens.Spacing.xl),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s),
            ) {
                Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(24.dp))
                Text("Start", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        },
    ) { card() }
}

@Composable
private fun FilterEmpty(
    filter: TaskFilter,
    query: String,
) {
    val (title, body) =
        when {
            query.isNotBlank() -> "No match for “${query.trim()}”" to "Try a title, an aisle number or a product name."
            filter == TaskFilter.OVERDUE -> "Nothing overdue" to "You are on time. Nice."
            filter == TaskFilter.NEEDS_EVIDENCE -> "No task needs evidence" to "Tasks you have started and not finished show here."
            filter == TaskFilter.WAITING -> "Everything is synced" to "Changes saved on this phone show here until they are sent."
            else -> "No tasks right now" to "New tasks from your manager show up here. They are kept on this phone, so you can work without signal."
        }
    Column(
        Modifier.fillMaxWidth().padding(DesignTokens.Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.AutoMirrored.Outlined.Assignment, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
