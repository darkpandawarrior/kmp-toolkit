package dev.outboxdemo

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.vector.ImageVector
import dev.outboxdemo.ui.ScanScreen
import dev.outboxdemo.ui.TasksScreen
import dev.outboxdemo.ui.components.LocalNotice
import dev.outboxdemo.ui.components.rememberReducedMotion
import dev.outboxdemo.ui.rememberNow
import dev.outboxdemo.ui.isLate
import dev.outboxdemo.ui.theme.store
import dev.storeops.core.domain.StoreTask
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.outboxdemo.ui.DemoControls
import dev.outboxdemo.ui.DemoControlsSheet
import dev.outboxdemo.ui.DetailActions
import dev.outboxdemo.dropins.CompletionCheck
import dev.outboxdemo.dropins.PhotoCaptureScreen
import dev.outboxdemo.ui.CameraScanScreen
import dev.outboxdemo.ui.ScenarioScreen
import dev.outboxdemo.ui.SyncActivityScreen
import dev.outboxdemo.ui.TaskDetailScreen
import dev.outboxdemo.ui.TodayScreen
import dev.outboxdemo.ui.TodayState
import dev.outboxdemo.ui.theme.DesignTokens
import dev.outboxdemo.ui.theme.StoreTheme
import dev.outboxdemo.ThemeChoice
import dev.outboxdemo.ui.ProfileSheet
import dev.outboxdemo.ui.ProfileState
import dev.outboxdemo.ui.components.LocalProfile
import dev.outboxdemo.ui.components.ProfileChip
import androidx.compose.foundation.isSystemInDarkTheme
import dev.storeops.core.domain.TaskStatus

class MainActivity : ComponentActivity() {
    private val vm: DemoViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val choice by vm.themeChoice.collectAsState()
            val wallpaper by vm.wallpaperColours.collectAsState()
            val dark = when (choice) {
                ThemeChoice.SYSTEM -> isSystemInDarkTheme()
                ThemeChoice.LIGHT -> false
                ThemeChoice.DARK -> true
            }
            StoreTheme(dark = dark, wallpaperColours = wallpaper) { App(vm) }
        }
    }
}

/** The four top-level destinations. Kept as names so the choice survives rotation without a navigation library. */
private enum class Dest(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    TODAY("Today", Icons.Outlined.Home, Icons.Filled.Home),
    TASKS("Tasks", Icons.AutoMirrored.Outlined.FactCheck, Icons.AutoMirrored.Filled.FactCheck),
    SCAN("Scan", Icons.Outlined.QrCodeScanner, Icons.Filled.QrCodeScanner),
    ACTIVITY("Activity", Icons.Outlined.Sync, Icons.Filled.Sync),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(vm: DemoViewModel) {
    var tabName by rememberSaveable { mutableStateOf(Dest.TODAY.name) }
    var openTask by rememberSaveable { mutableStateOf<String?>(null) }
    var showControls by rememberSaveable { mutableStateOf(false) }
    var showScenario by rememberSaveable { mutableStateOf(false) }
    // The camera screen is open when this is true. scanTaskId is the task the scan is for, or null for a plain lookup.
    var showCamera by rememberSaveable { mutableStateOf(false) }
    var scanTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    // The shelf photo camera is open for this task when non-null.
    var photoTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    var celebrate by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val tab = Dest.valueOf(tabName)

    val tasks by vm.tasks.collectAsState()
    val online by vm.online.collectAsState()
    val syncing by vm.syncing.collectAsState()
    val depth by vm.depth.collectAsState()
    val banner by vm.banner.collectAsState()
    val rowSync by vm.rowSync.collectAsState()
    val health by vm.health.collectAsState()
    val backgroundSync by vm.backgroundSync.collectAsState()
    val outbox by vm.outbox.collectAsState()
    val log by vm.opLog.collectAsState()
    val canReplay by vm.canReplay.collectAsState()
    val notice by vm.conflictNotice.collectAsState()
    val lastDoneId by vm.lastDoneId.collectAsState()
    val laptop by vm.laptopServer.collectAsState()
    val stockWaiting by vm.stockWaiting.collectAsState()
    val recentScans by vm.recentScans.collectAsState()
    val outboxUi by vm.outboxUi.collectAsState()
    val person by vm.person.collectAsState()
    val flaky by vm.flaky.collectAsState()
    val themeChoice by vm.themeChoice.collectAsState()
    val wallpaper by vm.wallpaperColours.collectAsState()
    var showProfile by rememberSaveable { mutableStateOf(false) }
    val now by rememberNow()
    val reduced = rememberReducedMotion()

    LaunchedEffect(Unit) {
        vm.messages.collect {
            snackbar.currentSnackbarData?.dismiss()
            // Outcomes of the demo tools carry a shortcut to the Activity tab, where the answers are listed.
            val toActivity = it.startsWith("Sent ") && it.contains("again") || it.startsWith("A manager edited")
            if (toActivity) {
                if (snackbar.showSnackbar(it, actionLabel = "Open activity", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                    openTask = null
                    tabName = Dest.ACTIVITY.name
                }
            } else {
                snackbar.showSnackbar(it)
            }
        }
    }

    // The offline explanation is a full banner only once, at the first offline write. After that the pill says it.
    var noticeSeen by rememberSaveable { mutableStateOf(false) }
    var noticeShowing by remember { mutableStateOf(false) }
    val offlineWithPending = banner is BannerState.Offline && (banner as BannerState.Offline).pending > 0
    LaunchedEffect(offlineWithPending) {
        if (offlineWithPending && !noticeSeen) {
            noticeSeen = true
            noticeShowing = true
            try {
                delay(6_000)
            } finally {
                noticeShowing = false
            }
        }
    }

    // Width of 600 dp or more (tablet, foldable, landscape): the rail shows, and list and detail sit side by side.
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val sidePaneSnackbar = remember { SnackbarHostState() }
    BackHandler(enabled = openTask != null && !wide) { openTask = null }
    BackHandler(enabled = tab != Dest.TODAY && (openTask == null || wide)) { tabName = Dest.TODAY.name }

    val openScanner: (String?) -> Unit = {
        scanTaskId = it
        showCamera = true
    }
    val openSync = {
        openTask = null
        tabName = Dest.ACTIVITY.name
    }
    val onOpenTask: (String) -> Unit = {
        openTask = it
        if (wide) tabName = Dest.TASKS.name
    }
    // A swipe can report more than once while the row settles, so only one pending start per task is allowed.
    var pendingStart by remember { mutableStateOf<String?>(null) }
    val onSwipeStart: (StoreTask) -> Unit = { t ->
        if (pendingStart == null) {
            pendingStart = t.id
            scope.launch {
                try {
                    snackbar.currentSnackbarData?.dismiss()
                    val r = snackbar.showSnackbar("Starting \u2018${t.title}\u2019", actionLabel = "Undo", duration = SnackbarDuration.Short)
                    if (r != SnackbarResult.ActionPerformed) vm.advance(t)
                } finally {
                    pendingStart = null
                }
            }
        }
    }
    val todayState =
        TodayState(
            tasks = tasks,
            rowSync = rowSync,
            banner = banner,
            pendingCount = depth,
            oldestPendingMillis = health?.oldestPendingAgeMillis,
            online = online,
            syncing = syncing,
            loading = tasks.isEmpty() && health?.lastSuccessfulSyncAt == null,
            conflictNotice = notice,
            lastDone = tasks.firstOrNull { it.id == lastDoneId },
            selectedId = if (wide) openTask else null,
            outbox = outboxUi,
            person = person,
            deadLetters = health?.deadLetters ?: 0,
        )

    val detail: @Composable (String) -> Unit = { id ->
        val task = tasks.firstOrNull { it.id == id }
        val evidence by remember(id) { vm.evidence(id) }.collectAsState()
        LaunchedEffect(id) { vm.opened(id) }
        TaskDetailScreen(
            task = task,
            evidence = evidence,
            sync = rowSync[id] ?: RowSync.SYNCED,
            banner = banner,
            conflictNotice = notice,
            snackbar = if (wide) sidePaneSnackbar else snackbar,
            actions =
                DetailActions(
                    onBack = { openTask = null },
                    onAdvance = {
                        task?.let {
                            vm.advance(it)
                            if (it.status == TaskStatus.IN_PROGRESS) {
                                // Completed: show the check, go back to Today, where the next suggestion slides in.
                                celebrate = true
                                openTask = null
                                tabName = Dest.TODAY.name
                            }
                        }
                    },
                    onAddPhoto = { photoTaskId = id },
                    onScan = { openScanner(id) },
                    onSaveCount = { sku, qty -> vm.addShelfCount(id, sku, qty) },
                    onSaveNote = { vm.addNote(id, it) },
                    showBack = !wide,
                    onOpenSync = openSync,
                ),
        )
    }
    val tasksList: @Composable () -> Unit = {
        TasksScreen(
            state = todayState,
            snackbar = snackbar,
            onOpenTask = onOpenTask,
            onSwipeStart = onSwipeStart,
            onRefresh = vm::syncNow,
            onOpenSync = openSync,
            onOpenDemoControls = { showControls = true },
        )
    }
    val needsAttention = (health?.deadLetters ?: 0) > 0
    val overdueCount = tasks.count { it.isLate(now) }

    CompositionLocalProvider(
        LocalNotice provides (if (noticeShowing) banner else BannerState.Hidden),
        LocalProfile provides ProfileChip(person.initial) { showProfile = true },
    ) {
        // Detail takes the whole phone screen (no bar), like a pushed page. Container-like fade-through: the list fades and
        // shrinks a little, the detail grows in.
        AnimatedContent(
            targetState = if (wide) null else openTask,
            transitionSpec = {
                if (reduced) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else if (targetState != null) {
                    (fadeIn(tween(DesignTokens.Motion.STANDARD, delayMillis = 60)) + scaleIn(tween(DesignTokens.Motion.STANDARD, delayMillis = 60), initialScale = 0.92f)) togetherWith
                        fadeOut(tween(DesignTokens.Motion.QUICK))
                } else {
                    fadeIn(tween(DesignTokens.Motion.STANDARD)) togetherWith
                        (fadeOut(tween(DesignTokens.Motion.QUICK)) + scaleOut(tween(DesignTokens.Motion.STANDARD), targetScale = 0.92f))
                }
            },
            label = "detail",
        ) { phoneTask ->
            if (phoneTask != null) {
                detail(phoneTask)
            } else {
                NavigationSuiteScaffold(
                    navigationSuiteItems = {
                        Dest.entries.forEach { d ->
                            item(
                                selected = tab == d,
                                onClick = {
                                    tabName = d.name
                                    if (!wide) openTask = null
                                },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            when {
                                                d == Dest.TASKS && overdueCount > 0 -> Badge(containerColor = MaterialTheme.store.attention.fg) { Text(overdueCount.toString()) }
                                                d == Dest.ACTIVITY && (depth > 0 || needsAttention) ->
                                                    Badge(containerColor = if (needsAttention) MaterialTheme.store.attention.fg else MaterialTheme.store.pending.fg)
                                            }
                                        },
                                    ) {
                                        Icon(if (tab == d) d.selectedIcon else d.icon, contentDescription = d.label + badgeWord(d, overdueCount, depth, needsAttention))
                                    }
                                },
                                label = { Text(d.label) },
                            )
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    // Shared axis (X) between destinations: slide a little and fade, direction follows the tab order.
                    AnimatedContent(
                        targetState = tab,
                        transitionSpec = {
                            if (reduced) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                                (slideInHorizontally(tween(DesignTokens.Motion.STANDARD)) { dir * it / 10 } + fadeIn(tween(DesignTokens.Motion.STANDARD, delayMillis = 60))) togetherWith
                                    (slideOutHorizontally(tween(DesignTokens.Motion.STANDARD)) { -dir * it / 10 } + fadeOut(tween(DesignTokens.Motion.QUICK)))
                            }
                        },
                        label = "tab",
                    ) { current ->
                        when (current) {
                            Dest.TODAY ->
                                TodayScreen(
                                    state = todayState,
                                    snackbar = snackbar,
                                    onOpenTask = onOpenTask,
                                    onStartTask = { t ->
                                        if (t.status != TaskStatus.IN_PROGRESS) vm.advance(t)
                                        onOpenTask(t.id)
                                    },
                                    onOpenSync = openSync,
                                    onOpenDemoControls = { showControls = true },
                                    onDismissConflict = vm::dismissConflictNotice,
                                    onSeeAll = { tabName = Dest.TASKS.name },
                                )
                            Dest.TASKS ->
                                if (wide) {
                                    Row(Modifier.fillMaxSize()) {
                                        Box(Modifier.weight(0.42f)) { tasksList() }
                                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        Box(Modifier.weight(0.58f)) { openTask?.let { detail(it) } ?: PickATask() }
                                    }
                                } else {
                                    tasksList()
                                }
                            Dest.SCAN ->
                                ScanScreen(
                                    recent = recentScans,
                                    banner = banner,
                                    snackbar = snackbar,
                                    onScan = { openScanner(null) },
                                    onOpenSync = openSync,
                                    onOpenDemoControls = { showControls = true },
                                )
                            Dest.ACTIVITY ->
                                SyncActivityScreen(
                                    health = health,
                                    log = log,
                                    outbox = outbox,
                                    tasks = tasks,
                                    banner = banner,
                                    backgroundSync = backgroundSync,
                                    snackbar = snackbar,
                                    onBack = null,
                                    onRetry = { vm.retryDeadLetter(it) },
                                    onOpenDemoTools = { showControls = true },
                                    onOpenTask = onOpenTask,
                                )
                        }
                    }
                }
            }
        }
    }

    if (showCamera) {
        val id = scanTaskId
        val task = id?.let { tid -> tasks.firstOrNull { it.id == tid } }
        if (id != null && task == null) {
            showCamera = false
            scanTaskId = null
        } else {
            val close = {
                showCamera = false
                scanTaskId = null
            }
            CameraScanScreen(
                task = task,
                onBack = close,
                onSave = { code, symbology ->
                    if (id != null) vm.addBarcodeScan(id, code, symbology) else vm.recordScan(code, symbology)
                },
                onCreatePriceFix = { sku, paise -> vm.createPriceFix(sku.name, paise, sku.systemPricePaise) },
            )
        }
    }

    if (celebrate) CompletionCheck { celebrate = false }
    photoTaskId?.let { pid ->
        PhotoCaptureScreen(
            taskTitle = tasks.firstOrNull { it.id == pid }?.title,
            onBack = { photoTaskId = null },
            onCaptured = { sha, size ->
                vm.addPhoto(pid, sha, size)
                photoTaskId = null
            },
        )
    }

    if (showProfile) {
        ProfileSheet(
            ProfileState(
                person = person,
                theme = themeChoice,
                wallpaperColours = wallpaper,
                waiting = depth,
                onTheme = vm::setTheme,
                onWallpaperColours = vm::setWallpaperColours,
                onHandOver = vm::handOver,
            ),
            onDismiss = { showProfile = false },
        )
    }

    if (showControls) {
        DemoControlsSheet(
            controls =
                DemoControls(
                    online = online,
                    managerTarget = vm.managerEditTarget()?.title,
                    canReplay = canReplay,
                    onOnline = vm::setOnline,
                    onManagerEdit = {
                        showControls = false
                        vm.simulateManagerEdit()
                    },
                    onFailNext = { vm.failNextPush() },
                    onReplay = {
                        showControls = false
                        vm.replayLastBatch()
                    },
                    onReset = vm::resetDemo,
                    laptopServer = laptop,
                    onLaptopServer = vm::setLaptopServer,
                    stockWaiting = stockWaiting,
                    onRemoveButter = { vm.removeButter() },
                    flaky = flaky,
                    onFlaky = vm::setFlaky,
                    onPlayScenario = {
                        showControls = false
                        if (vm.scenario.frame.value == null) vm.scenario.open()
                        showScenario = true
                    },
                ),
            onDismiss = { showControls = false },
        )
    }

    dev.outboxdemo.power.PowerLayer(vm, snackbar, tab == Dest.TODAY) { openTask = it }

    // The two-people story covers the whole screen, above the tabs. Back closes it.
    if (showScenario) {
        BackHandler { showScenario = false }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            ScenarioScreen(
                controller = vm.scenario,
                snackbar = snackbar,
                onBack = { showScenario = false },
                onOpenToday = {
                    showScenario = false
                    tabName = Dest.TODAY.name
                },
            )
        }
    }
}

private fun badgeWord(
    d: Dest,
    overdue: Int,
    depth: Int,
    attention: Boolean,
) = when {
    d == Dest.TASKS && overdue > 0 -> ", $overdue overdue"
    d == Dest.ACTIVITY && attention -> ", needs attention"
    d == Dest.ACTIVITY && depth > 0 -> ", changes waiting"
    else -> ""
}

@Composable
private fun PickATask() {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.AutoMirrored.Outlined.Assignment, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
            Text("Pick a task", style = MaterialTheme.typography.titleMedium)
            Text(
                "Its steps, photos and counts show here, so you can stay on the list.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
