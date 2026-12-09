package dev.outboxdemo.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.outboxdemo.BannerState
import dev.outboxdemo.Person
import dev.outboxdemo.RowSync
import dev.outboxdemo.ThemeChoice
import dev.outboxdemo.alive.BusyStripContent
import dev.outboxdemo.alive.FeedLine
import dev.outboxdemo.alive.HqArrival
import dev.outboxdemo.alive.HqBanner
import dev.outboxdemo.dropins.CompletionCheck
import dev.outboxdemo.dropins.HandoverEntry
import dev.outboxdemo.dropins.HandoverSheet
import dev.outboxdemo.dropins.handoverFacts
import dev.outboxdemo.dropins.PhotoCaptureScreen
import dev.outboxdemo.power.AskSheet
import dev.outboxdemo.power.PowerOverlay
import dev.outboxdemo.power.ReviewContent
import dev.outboxdemo.ui.AddEvidenceSheet
import dev.outboxdemo.ui.DemoControls
import dev.outboxdemo.ui.DemoControlsSheet
import dev.outboxdemo.ui.DetailActions
import dev.outboxdemo.ui.OutboxStrip
import dev.outboxdemo.ui.ProfileSheet
import dev.outboxdemo.ui.ProfileState
import dev.outboxdemo.ui.ScanScreen
import dev.outboxdemo.ui.SyncActivityScreen
import dev.outboxdemo.ui.TaskDetailScreen
import dev.outboxdemo.ui.TasksScreen
import dev.outboxdemo.ui.TodayScreen
import dev.outboxdemo.ui.TodayState
import dev.outboxdemo.ui.WallClock
import dev.outboxdemo.ui.components.ConnectivityBanner
import dev.outboxdemo.ui.components.LocalNotice
import dev.outboxdemo.ui.components.LocalProfile
import dev.outboxdemo.ui.components.ProfileChip
import dev.outboxdemo.ui.theme.StoreTheme
import dev.storeops.core.domain.TaskStatus
import dev.storeops.core.sync.SyncHealth
import java.util.TimeZone
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The parity reference for outbox-demo: a Roborazzi baseline of every screen as it looks today, light and dark.
 *
 * When the app moves into kmp-toolkit as samples/field-ops, this same suite moves with it and must stay green. A
 * visual change that comes from the toolkit theme is a separate, reviewed commit that re-records these files with
 * the before and after side by side.
 *
 *   ./gradlew :app:recordRoborazziDebug   record (a deliberate act)
 *   ./gradlew :app:verifyRoborazziDebug   the gate
 *
 * The clock ([WallClock]) is pinned to [NOW] and the zone to the store's, so the files are identical on every run.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xhdpi")
abstract class ScreenBaselines(
    private val dark: Boolean,
) {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var zone: TimeZone

    @Before
    fun pinTime() {
        zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(ZONE))
        WallClock.source = { NOW }
    }

    @After
    fun restore() {
        TimeZone.setDefault(zone)
        WallClock.source = System::currentTimeMillis
    }

    /** Renders [content] in the app theme and records or verifies one file named for the screen and the scheme. */
    private fun shoot(
        name: String,
        screen: Boolean = false,
        before: () -> Unit = {},
        content: @Composable () -> Unit,
    ) {
        val tag = if (dark) "dark" else "light"
        rule.setContent {
            StoreTheme(dark = dark) {
                Surface(Modifier.fillMaxSize()) { content() }
            }
        }
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(1_000)
        before()
        rule.mainClock.advanceTimeBy(1_000)
        val file = "screenshots/$name-$tag.png"
        if (screen) captureScreenRoboImage(file) else rule.onRoot().captureRoboImage(file)
    }

    private val snackbar get() = SnackbarHostState()

    private fun todayState(
        banner: BannerState = BannerState.Hidden,
        tasks: List<dev.storeops.core.domain.StoreTask> = TASKS,
        loading: Boolean = false,
        conflict: String? = null,
        outbox: dev.outboxdemo.OutboxUi = dev.outboxdemo.OutboxUi(),
        pending: Int = 0,
    ) = TodayState(
        tasks = tasks,
        rowSync = ROW_SYNC,
        banner = banner,
        pendingCount = pending,
        oldestPendingMillis = if (pending > 0) 9 * 60_000L else null,
        online = banner !is BannerState.Offline,
        syncing = banner is BannerState.Syncing,
        loading = loading,
        conflictNotice = conflict,
        lastDone = TASKS.first { it.id == "task-6" },
        outbox = outbox,
        deadLetters = 0,
    )

    @Composable
    private fun WithProfile(content: @Composable () -> Unit) {
        val chip = remember { ProfileChip("A") {} }
        CompositionLocalProvider(LocalProfile provides chip, content = content)
    }

    // ---- Today ----

    @Test
    fun today() = shoot("today") {
        WithProfile {
            TodayScreen(todayState(), snackbar, {}, {}, {}, {}, {})
        }
    }

    @Test
    fun todayOfflineWithOutbox() = shoot("today-offline-outbox") {
        WithProfile {
            CompositionLocalProvider(LocalNotice provides BannerState.Offline(3)) {
                TodayScreen(todayState(BannerState.Offline(3), outbox = OUTBOX_WAITING, pending = 3), snackbar, {}, {}, {}, {}, {})
            }
        }
    }

    @Test
    fun todaySyncing() = shoot("today-syncing") {
        WithProfile { TodayScreen(todayState(BannerState.Syncing(3), outbox = OUTBOX_SYNCING, pending = 3), snackbar, {}, {}, {}, {}, {}) }
    }

    @Test
    fun todayConflict() = shoot("today-conflict") {
        WithProfile {
            TodayScreen(todayState(conflict = "Your manager changed Check butter 500 g first, so your change was not applied."), snackbar, {}, {}, {}, {}, {})
        }
    }

    @Test
    fun todayLoading() = shoot("today-loading") { WithProfile { TodayScreen(todayState(tasks = emptyList(), loading = true), snackbar, {}, {}, {}, {}, {}) } }

    @Test
    fun todayEmpty() = shoot("today-empty") { WithProfile { TodayScreen(todayState(tasks = emptyList()), snackbar, {}, {}, {}, {}, {}) } }

    @Test
    fun handoverNoteSheet() = shoot("handover-note-sheet", screen = true) { HandoverSheet(handoverFacts(TASKS, NOW, 3, 1), {}) }

    // ---- Tasks ----

    @Test
    fun tasks() = shoot("tasks") {
        WithProfile { TasksScreen(todayState(outbox = OUTBOX_WAITING, pending = 3), snackbar, {}, {}, {}, {}, {}) }
    }

    // ---- Task detail ----

    private fun detail(
        id: String,
        sync: RowSync = RowSync.SYNCED,
        banner: BannerState = BannerState.Hidden,
        notice: String? = null,
        evidence: List<dev.storeops.core.domain.EvidenceItem> = EVIDENCE.filter { it.taskId == id },
    ): @Composable () -> Unit =
        {
            WithProfile {
                TaskDetailScreen(
                    task = TASKS.first { it.id == id },
                    evidence = evidence,
                    sync = sync,
                    banner = banner,
                    conflictNotice = notice,
                    snackbar = snackbar,
                    actions = DetailActions({}, {}, {}, {}, { _, _ -> }),
                )
            }
        }

    @Test
    fun taskDetailInProgressWithEvidence() = shoot("task-detail-in-progress", content = detail("task-2", RowSync.SAVED_ON_PHONE, BannerState.Offline(2)))

    @Test
    fun taskDetailAssigned() = shoot("task-detail-assigned", content = detail("task-1"))

    @Test
    fun taskDetailSubmitted() = shoot("task-detail-submitted", content = detail("task-3", RowSync.SYNCING, BannerState.Syncing(1)))

    @Test
    fun taskDetailConflict() =
        shoot("task-detail-conflict", content = detail("task-7", RowSync.NEEDS_ATTENTION, notice = "Your manager reassigned this task, your change was not applied."))

    @Test
    fun addEvidenceSheet() =
        shoot("add-evidence-sheet", screen = true) {
            AddEvidenceSheet(TASKS.first { it.id == "task-2" }, EVIDENCE, DetailActions({}, {}, {}, {}, { _, _ -> }), {})
        }

    // ---- Activity (sync) ----

    @Test
    fun syncActivity() = shoot("sync-activity") {
        WithProfile {
            SyncActivityScreen(
                health = SyncHealth(outboxDepth = 2, oldestPendingAgeMillis = 22 * 60_000L, lastSuccessfulSyncAt = NOW - 25 * 60_000L, deadLetters = 1, lastError = "Server unreachable"),
                log = OP_LOG,
                outbox = OUTBOX_ENTRIES,
                tasks = TASKS,
                banner = BannerState.Offline(2),
                backgroundSync = "Background sync: next check in about 15 min",
                snackbar = snackbar,
                onBack = null,
                onRetry = {},
            )
        }
    }

    // ---- Scan ----

    @Test
    fun scan() = shoot("scan") { WithProfile { ScanScreen(RECENT_SCANS, BannerState.Hidden, snackbar, {}, {}, {}) } }

    @Test
    fun scanEmpty() = shoot("scan-empty") { WithProfile { ScanScreen(emptyList(), BannerState.Hidden, snackbar, {}, {}, {}) } }

    // ---- Sheets ----

    @Test
    fun profileSheet() = shoot("profile-sheet", screen = true) {
        ProfileSheet(ProfileState(Person.ASHA, ThemeChoice.SYSTEM, false, 3, {}, {}, {}), {})
    }

    @Test
    fun demoControlsSheet() = shoot("demo-controls-sheet", screen = true) {
        DemoControlsSheet(
            DemoControls(
                online = true,
                managerTarget = "Check butter 500 g, out of stock",
                canReplay = true,
                onOnline = {},
                onManagerEdit = {},
                onFailNext = {},
                onReplay = {},
                onReset = {},
                stockWaiting = 2,
            ),
            {},
        )
    }

    @Test
    fun askTheStoreSheet() = shoot("ask-the-store-sheet", screen = true) {
        AskSheet(TASKS, 3, {})
    }

    // ---- Manager review and the Today overlay ----

    @Test
    fun managerReview() = shoot("manager-review") {
        ReviewContent(
            waiting = TASKS.filter { it.id == "task-3" || it.id == "task-2" }.map { it.copy(status = TaskStatus.SUBMITTED) },
            evidence = EVIDENCE.map { if (it.taskId == "task-2") it else it },
            onBack = {},
            onApprove = {},
            onSendBack = { _, _ -> },
        )
    }

    @Test
    fun managerReviewEmpty() = shoot("manager-review-empty") { ReviewContent(emptyList(), emptyList(), {}, {}, { _, _ -> }) }

    @Test
    fun powerOverlay() = shoot("power-overlay") {
        Box(Modifier.fillMaxSize()) {
            PowerOverlay(
                sentBack = listOf(TASKS.first { it.id == "task-8" }),
                approved = listOf(TASKS.first { it.id == "task-6" }),
                reasons = mapOf("task-8" to "Retake photo"),
                approvers = mapOf("task-6" to "Meera"),
                onManager = {},
                onAsk = {},
                onOpenTask = {},
            )
        }
    }

    // ---- Components that carry the offline story ----

    @Test
    fun outboxStrip() = shoot("outbox-strip") {
        Column(Modifier.padding(16.dp)) {
            OutboxStrip(OUTBOX_WAITING)
            OutboxStrip(OUTBOX_SYNCING)
            OutboxStrip(OUTBOX_RESULTS)
        }
    }

    @Test
    fun connectivityBanners() = shoot("connectivity-banners") {
        Column {
            ConnectivityBanner(BannerState.Offline(3))
            ConnectivityBanner(BannerState.Syncing(3))
            ConnectivityBanner(BannerState.Synced)
        }
    }

    @Test
    fun hqBannerAndBusyStrip() = shoot("hq-banner-busy-strip") {
        Column(Modifier.padding(16.dp)) {
            HqBanner(HqArrival("task-9", "Restock festive gift packs", NOW + 2 * 3_600_000L), {}, {})
            BusyStripContent(
                online = true,
                feed = listOf(FeedLine("f1", "Ravi finished Reset snacks bay", NOW - 4 * 60_000L), FeedLine("f2", "Meera approved Count laundry detergent", NOW - 9 * 60_000L)),
                now = NOW,
            )
            BusyStripContent(online = false, feed = emptyList(), now = NOW)
        }
    }

    @Test
    fun handoverEntry() = shoot("handover-entry") {
        Column(Modifier.padding(16.dp)) { HandoverEntry(todayState(), NOW, 0) }
    }

    @Test
    fun completionCheck() = shoot("completion-check", before = { rule.mainClock.advanceTimeBy(600) }) { CompletionCheck {} }

    @Test
    fun shelfPhotoPermission() = shoot("shelf-photo-permission") { PhotoCaptureScreen("Check butter 500 g, out of stock", {}, { _, _ -> }) }
}

class ScreenBaselinesLight : ScreenBaselines(dark = false)

class ScreenBaselinesDark : ScreenBaselines(dark = true)
