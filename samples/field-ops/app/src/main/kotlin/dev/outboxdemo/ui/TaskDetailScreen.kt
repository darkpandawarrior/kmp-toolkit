package dev.outboxdemo.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pin
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import dev.outboxdemo.ui.components.ConnectivityPill
import dev.outboxdemo.ui.components.OfflineNotice
import kotlinx.coroutines.launch
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import dev.storeops.core.domain.Priority
import dev.storeops.core.domain.UploadState
import kotlin.random.Random
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PinDrop
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.outboxdemo.BannerState
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import dev.outboxdemo.RowSync
import dev.outboxdemo.dropins.RealPhotoCheck
import dev.outboxdemo.dropins.RepeatStepButton
import dev.outboxdemo.dropins.TypeableCount
import dev.outboxdemo.dropins.productOf
import dev.outboxdemo.dropins.unitsText
import dev.outboxdemo.dropins.proofGap
import dev.outboxdemo.dropins.VoiceCountRow
import dev.outboxdemo.dropins.RealShelfPhoto
import dev.outboxdemo.dropins.hasRealShelfPhoto
import dev.outboxdemo.smart.SimulatedShelfCheck
import dev.outboxdemo.smart.lastKnownCount
import kotlinx.coroutines.delay
import dev.outboxdemo.ui.components.ConnectivityBanner
import dev.outboxdemo.ui.components.Pill
import dev.outboxdemo.ui.components.PriorityMark
import dev.outboxdemo.ui.components.rememberReducedMotion
import dev.outboxdemo.ui.components.showsPill
import dev.outboxdemo.ui.components.StatusPill
import dev.outboxdemo.ui.components.StepState
import dev.outboxdemo.ui.components.StepRail
import dev.outboxdemo.ui.components.TimelineStep
import dev.outboxdemo.ui.components.SyncIndicator
import dev.outboxdemo.ui.components.UploadChip
import dev.outboxdemo.ui.components.minTouchTarget
import dev.outboxdemo.ui.theme.CodeStyle
import dev.outboxdemo.ui.theme.DesignTokens
import dev.outboxdemo.ui.theme.store
import dev.storeops.core.domain.Evidence
import dev.storeops.core.domain.EvidenceItem
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import dev.storeops.core.domain.TaskStateMachine
import dev.storeops.core.domain.TaskStatus

data class DetailActions(
    val onBack: () -> Unit,
    val onAdvance: () -> Unit,
    val onAddPhoto: () -> Unit,
    val onScan: () -> Unit,
    val onSaveCount: (sku: String, qty: Int) -> Unit,
    val onSaveNote: (text: String) -> Unit = {},
    val showBack: Boolean = true,
    val onOpenSync: () -> Unit = {},
)

/** The product for a count task, taken from the task title. A real app would list the SKUs of the bay. */
private fun sampleSku(task: StoreTask) = productOf(task.title)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskDetailScreen(
    task: StoreTask?,
    evidence: List<EvidenceItem>,
    sync: RowSync,
    banner: BannerState,
    conflictNotice: String?,
    snackbar: SnackbarHostState,
    actions: DetailActions,
) {
    val now by rememberNow()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    // Ticks are local to this screen. Task steps are a read-only checklist in :core, there is no step op yet.
    var ticked by rememberSaveable(task?.id) { mutableStateOf(setOf<Int>()) }
    val blocker = if (task != null && task.status == TaskStatus.IN_PROGRESS) proofGap(task, ticked.size, evidence).label() else null
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            LargeTopAppBar(
                title = { Text(task?.title ?: "Task", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    if (actions.showBack) {
                        IconButton(onClick = actions.onBack, Modifier.minTouchTarget()) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = { Box(Modifier.padding(end = DesignTokens.Spacing.s)) { ConnectivityPill(banner, actions.onOpenSync) } },
                scrollBehavior = scroll,
                colors =
                    TopAppBarDefaults.largeTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
            )
        },
        bottomBar = {
            if (task != null) {
                BottomAction(task, task.status == TaskStatus.IN_PROGRESS, actions.onAdvance, { sheetOpen = true }, actions.onOpenSync, blocker)
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OfflineNotice()
            if (task == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("This task is no longer on your list.", style = MaterialTheme.typography.bodyLarge)
                }
                return@Column
            }
            val canAddEvidence = task.status == TaskStatus.IN_PROGRESS
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = DesignTokens.Spacing.screenHorizontal, vertical = DesignTokens.Spacing.s),
                verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.l),
            ) {
                Header(task, sync, now)
                if (conflictNotice != null && sync == RowSync.NEEDS_ATTENTION) ConflictNote(conflictNotice)
                ProgressCard(task)
                EvidenceSection(task, evidence, canAddEvidence) { sheetOpen = true }
                StepsCard(task, ticked) { ticked = it }
                Box(Modifier.size(DesignTokens.Spacing.s))
            }
        }
    }
    if (sheetOpen && task != null) AddEvidenceSheet(task, evidence, actions) { sheetOpen = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(
    task: StoreTask,
    sync: RowSync,
    now: Long,
) {
    val late = task.isLate(now)
    Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
        Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m), verticalAlignment = Alignment.CenterVertically) {
            KindTile(task, 36.dp)
            Text(kindLabel(task.kind), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
            Icon(Icons.Outlined.PinDrop, contentDescription = "Location", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(task.location, style = MaterialTheme.typography.bodyLarge)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
            Icon(Icons.Outlined.Schedule, contentDescription = "Due time", modifier = Modifier.size(18.dp), tint = if (late) MaterialTheme.store.attention.fg else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                dueLine(task, now),
                style = MaterialTheme.typography.bodyLarge,
                color = if (late) MaterialTheme.store.attention.fg else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (late) FontWeight.SemiBold else null,
            )
        }
        if (task.priority == Priority.HIGH || task.status.showsPill() || sync != RowSync.SYNCED) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m),
                verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.xs),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                PriorityMark(task.priority)
                StatusPill(task.status)
                SyncIndicator(sync)
            }
        }
    }
}

@Composable
private fun ConflictNote(message: String) {
    val tone = MaterialTheme.store.attention
    Surface(color = tone.bg, shape = DesignTokens.Shape.roundedMd) {
        Row(Modifier.padding(DesignTokens.Spacing.l), horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = tone.fg)
            Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.xs)) {
                Text("Your manager reassigned this task, your change was not applied", style = MaterialTheme.typography.titleSmall, color = tone.fg)
                Text(message, style = MaterialTheme.typography.bodyMedium, color = tone.fg)
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = DesignTokens.Shape.roundedMd,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(DesignTokens.Spacing.l), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

/** Where the task is in its life, drawn with the toolkit's StepTimeline. */
@Composable
private fun ProgressCard(task: StoreTask) {
    fun step(
        title: String,
        subtitle: String?,
        state: StepState,
    ) = TimelineStep(title, subtitle, state, emptyList())

    val s = task.status
    val steps =
        listOf(
            step("Assigned", null, if (s == TaskStatus.ASSIGNED) StepState.ACTIVE else StepState.DONE),
            step(
                "In progress",
                null,
                when (s) {
                    TaskStatus.ASSIGNED -> StepState.PENDING
                    TaskStatus.IN_PROGRESS -> StepState.ACTIVE
                    else -> StepState.DONE
                },
            ),
            step(
                "Done",
                if (s == TaskStatus.REJECTED) "Sent back" else null,
                when (s) {
                    TaskStatus.ASSIGNED, TaskStatus.IN_PROGRESS -> StepState.PENDING
                    TaskStatus.REJECTED -> StepState.ERROR
                    else -> StepState.DONE
                },
            ),
            step(
                "Approved",
                when (s) {
                    TaskStatus.SUBMITTED -> "Waiting"
                    TaskStatus.ESCALATED -> "Escalated"
                    else -> null
                },
                when (s) {
                    TaskStatus.APPROVED -> StepState.DONE
                    TaskStatus.SUBMITTED -> StepState.ACTIVE
                    TaskStatus.ESCALATED -> StepState.ERROR
                    else -> StepState.PENDING
                },
            ),
        )
    val reduced = rememberReducedMotion()
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = DesignTokens.Shape.roundedMd) {
        StepRail(steps, Modifier.padding(horizontal = DesignTokens.Spacing.s, vertical = DesignTokens.Spacing.l), reducedMotion = reduced)
    }
}

@Composable
private fun StepsCard(
    task: StoreTask,
    ticked: Set<Int>,
    onTicked: (Set<Int>) -> Unit,
) {
    SectionCard("Steps") {
        Column {
            task.steps.forEachIndexed { i, step ->
                val on = i in ticked
                Row(
                    Modifier
                        .fillMaxWidth()
                        .minTouchTarget()
                        .clickable(role = Role.Checkbox, onClickLabel = if (on) "Untick step" else "Tick step") {
                            onTicked(if (on) ticked - i else ticked + i)
                        }.semantics(mergeDescendants = true) { contentDescription = "Step ${i + 1}: $step, ${if (on) "done" else "not done"}" },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m),
                ) {
                    Icon(
                        if (on) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    )
                    Text(step, style = MaterialTheme.typography.bodyLarge, color = if (on) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
private fun EvidenceCard(content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = DesignTokens.Shape.roundedMd,
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(Modifier.padding(DesignTokens.Spacing.m), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) { content() }
    }
}

/** Evidence is a list of cards. Adding is one small button that opens a sheet, so the page stays calm. */
@Composable
private fun EvidenceSection(
    task: StoreTask,
    evidence: List<EvidenceItem>,
    enabled: Boolean,
    onAdd: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Evidence", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (enabled) {
                FilledTonalButton(onClick = onAdd, modifier = Modifier.minTouchTarget(), shape = DesignTokens.Shape.button, contentPadding = PaddingValues(horizontal = 14.dp)) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Box(Modifier.size(6.dp))
                    Text("Add")
                }
            }
        }
        val photos = evidence.filter { it.evidence is Evidence.Photo }
        val scans = evidence.filter { it.evidence is Evidence.BarcodeScan }
        val counts = evidence.filter { it.evidence is Evidence.ShelfCount }
        if (evidence.isEmpty()) {
            Text(
                when (task.status) {
                    TaskStatus.ASSIGNED, TaskStatus.REJECTED -> "Start the task to add photos, scans and counts."
                    TaskStatus.IN_PROGRESS -> "Nothing added yet. Tap Add for a photo, a scan or a count."
                    else -> "No evidence was added."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        photos.forEachIndexed { i, item ->
            EvidenceCard {
                PhotoTile(i + 1, item, task.location.substringBefore(","))
                val sha = (item.evidence as Evidence.Photo).sha256
                if (hasRealShelfPhoto(sha)) RealPhotoCheck(sha, enabled, onAdd) else PhotoCheck(item.evidenceId, task.id, i, enabled, onAdd)
            }
        }
        scans.forEach { item ->
            val scan = item.evidence as Evidence.BarcodeScan
            EvidenceCard {
                Row(Modifier.fillMaxWidth().minTouchTarget(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
                    Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        Text(scan.code, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text("${scan.symbology} \u00B7 scanned ${clockTime(item.createdAt)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        evidence.filter { it.evidence is Evidence.Note }.forEach { item ->
            EvidenceCard {
                Column(Modifier.fillMaxWidth().padding(vertical = DesignTokens.Spacing.xs)) {
                    Text((item.evidence as Evidence.Note).text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Text("Note \u00B7 ${clockTime(item.createdAt)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (counts.isNotEmpty()) {
            EvidenceCard {
                counts.sortedByDescending { it.createdAt }.forEach { item ->
                    val c = item.evidence as Evidence.ShelfCount
                    Row(Modifier.fillMaxWidth().minTouchTarget(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
                        Icon(Icons.Outlined.Pin, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text("${unitsText(c.observedQty)} seen", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                            Text("${c.sku} \u00B7 counted ${clockTime(c.observedAt)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/** Progressive disclosure: the three ways to add evidence live in a sheet, opened by the Add button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddEvidenceSheet(
    task: StoreTask,
    evidence: List<EvidenceItem>,
    actions: DetailActions,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState()
    val scope = rememberCoroutineScope()
    var counting by remember { mutableStateOf(false) }

    fun closeThen(action: () -> Unit) {
        action()
        scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.padding(horizontal = DesignTokens.Spacing.l).padding(bottom = DesignTokens.Spacing.xl), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.xs)) {
            Text(if (counting) "Count the shelf" else "Add evidence", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = DesignTokens.Spacing.s))
            if (!counting) {
                SheetOption(Icons.Outlined.PhotoCamera, "Photo", "Take a photo of the shelf") { closeThen(actions.onAddPhoto) }
                SheetOption(Icons.Outlined.QrCodeScanner, "Scan", "Scan a product barcode") { closeThen(actions.onScan) }
                SheetOption(Icons.Outlined.Pin, "Count", "Say how many units you see") { counting = true }
            } else {
                ShelfCount(task, evidence, true, actions.onSaveNote) { sku, qty -> closeThen { actions.onSaveCount(sku, qty) } }
            }
        }
    }
}

@Composable
private fun SheetOption(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.titleMedium) },
        supportingContent = { Text(subtitle) },
        leadingContent = {
            Box(Modifier.size(44.dp).clip(DesignTokens.Shape.button).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clip(DesignTokens.Shape.roundedMd).clickable(role = Role.Button, onClick = onClick).minTouchTarget(),
    )
}

@Composable
private fun PhotoTile(
    number: Int,
    item: EvidenceItem,
    place: String,
) {
    val photo = item.evidence as Evidence.Photo
    Box(
        Modifier
            .fillMaxWidth()
            .height(132.dp)
            .clip(DesignTokens.Shape.roundedMd)
            .semantics { contentDescription = "Photo $number of the shelf, ${uploadWord(photo.uploadState)}" },
    ) {
        if (hasRealShelfPhoto(photo.sha256)) RealShelfPhoto(photo.sha256, Modifier.fillMaxSize()) else ShelfThumbnail(photo.sha256.hashCode(), Modifier.fillMaxSize())
        UploadChip(photo.uploadState, Modifier.align(Alignment.TopEnd).padding(6.dp))
        Text(
            "$place \u00B7 ${clockTime(item.createdAt).removeSuffix(" am").removeSuffix(" pm")}",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 8.dp, vertical = 5.dp),
        )
    }
}

/**
 * "Checked on this phone" row under a photo. The result comes from [ShelfCheck]; today that is a simulated one,
 * so no image is read. Accept and Retake only change this screen: a retake adds another photo.
 */
@Composable
private fun PhotoCheck(
    photoId: String,
    taskId: String,
    attempt: Int,
    canRetake: Boolean,
    onRetake: () -> Unit,
) {
    val check = remember { SimulatedShelfCheck() }
    val reduced = rememberReducedMotion()
    var checking by remember(photoId) { mutableStateOf(true) }
    var decision by rememberSaveable(photoId) { mutableIntStateOf(0) }
    LaunchedEffect(photoId) {
        if (!reduced) delay(900)
        checking = false
    }
    val result = remember(taskId, attempt) { check.check(taskId, attempt) }
    val tone = if (result.complete) MaterialTheme.store.synced else MaterialTheme.store.pending
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = DesignTokens.Shape.roundedMd, modifier = Modifier.fillMaxWidth().animateContentSize()) {
        Column(Modifier.padding(DesignTokens.Spacing.m), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
                if (checking) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = tone.fg, modifier = Modifier.size(18.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(if (checking) "Checking on this phone" else "Checked on this phone", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!checking) Text(result.summary, style = MaterialTheme.typography.bodyMedium, color = tone.fg, fontWeight = FontWeight.SemiBold)
                }
            }
            if (!checking) {
                when (decision) {
                    1 -> Text("Accepted", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.store.synced.fg)
                    2 -> Text("Replaced by a new photo", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else ->
                        Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
                            FilledTonalButton(onClick = { decision = 1 }, modifier = Modifier.minTouchTarget(), shape = DesignTokens.Shape.button) { Text("Accept") }
                            OutlinedButton(
                                onClick = {
                                    decision = 2
                                    onRetake()
                                },
                                enabled = canRetake,
                                shape = DesignTokens.Shape.button,
                                modifier = Modifier.minTouchTarget(),
                            ) { Text("Retake") }
                        }
                }
            }
        }
    }
}

private fun uploadWord(state: UploadState) =
    when (state) {
        UploadState.PENDING -> "waiting to upload"
        UploadState.UPLOADING -> "uploading"
        UploadState.UPLOADED -> "uploaded"
        UploadState.FAILED -> "upload failed"
    }

/**
 * A believable stand-in for a shelf photo, drawn on a Canvas: a wall, three planks and rows of muted product
 * blocks. The [seed] (from the photo hash) makes each one different. Simulated: no camera is used.
 */
@Composable
private fun ShelfThumbnail(
    seed: Int,
    modifier: Modifier = Modifier,
) {
    val palette = listOf(0xFFB5543F, 0xFFD9A441, 0xFF4F7F9C, 0xFF7A9A5B, 0xFFC7B8A0, 0xFF8A6FA8, 0xFFE0E0D8).map(::Color)
    Canvas(modifier) {
        val rnd = Random(seed)
        drawRect(Brush.verticalGradient(listOf(Color(0xFFE9E4DA), Color(0xFFD5CEC0))))
        val planks = listOf(0.30f, 0.57f, 0.84f)
        planks.forEachIndexed { row, plankY ->
            val y = size.height * plankY
            var x = 6.dp.toPx()
            val gap = 3.dp.toPx()
            while (x < size.width - 10.dp.toPx()) {
                val w = (10 + rnd.nextInt(14)).dp.toPx()
                val h = (size.height * (0.12f + rnd.nextFloat() * 0.10f)).coerceAtMost(y - 4.dp.toPx())
                val c = palette[(rnd.nextInt(palette.size) + row) % palette.size]
                drawRoundRect(c.copy(alpha = 0.85f), topLeft = Offset(x, y - h), size = Size(w, h), cornerRadius = CornerRadius(2.dp.toPx()))
                // a small label band on each block
                drawRect(Color.White.copy(alpha = 0.55f), topLeft = Offset(x + 2.dp.toPx(), y - h * 0.55f), size = Size(w - 4.dp.toPx(), h * 0.18f))
                x += w + gap
            }
            drawRect(Color(0xFF8C8577), topLeft = Offset(0f, y), size = Size(size.width, 4.dp.toPx()))
            drawRect(Color.Black.copy(alpha = 0.08f), topLeft = Offset(0f, y + 4.dp.toPx()), size = Size(size.width, 3.dp.toPx()))
        }
    }
}

@Composable
private fun ShelfCount(
    task: StoreTask,
    evidence: List<EvidenceItem>,
    enabled: Boolean,
    onNote: (String) -> Unit,
    onSave: (String, Int) -> Unit,
) {
    val sku = sampleSku(task)
    val counts = evidence.mapNotNull { it.evidence as? Evidence.ShelfCount }.sortedBy { it.observedAt }
    val last = lastKnownCount(task, counts.map { it.observedQty to it.observedAt })
    var qty by rememberSaveable(task.id) { mutableIntStateOf(last.qty) }
    var note by rememberSaveable(task.id) { mutableStateOf<String?>(null) }
    Text(sku, style = MaterialTheme.typography.bodyLarge)
    VoiceCountRow { heard ->
        heard.count?.let { qty = it }
        note = heard.note
    }
    note?.let { Text("Note: $it", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
        Text(
            "Last counted ${last.qty} \u00B7 ${last.whenText}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        AssistChip(
            onClick = {
                qty = last.qty
                onSave(sku, last.qty)
            },
            enabled = enabled,
            label = { Text("Same as last") },
            leadingIcon = { Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) },
            modifier = Modifier.minTouchTarget(),
        )
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = DesignTokens.Shape.roundedMd, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(DesignTokens.Spacing.s), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            RepeatStepButton(Icons.Outlined.Remove, "One less", enabled && qty > 0) { if (qty > 0) qty-- }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TypeableCount(qty, enabled) { qty = it }
                Text(if (qty == 1) "unit seen" else "units seen", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            RepeatStepButton(Icons.Outlined.Add, "One more", enabled) { if (qty < 99_999) qty++ }
        }
    }
    FilledTonalButton(
        onClick = {
            note?.let(onNote)
            onSave(sku, qty)
        },
        enabled = enabled,
        shape = DesignTokens.Shape.button,
        modifier = Modifier.fillMaxWidth().minTouchTarget(),
    ) { Text("Save count of $qty") }
}

/** One primary action that follows the task's state, plus an overflow for the rest. */
@Composable
private fun BottomAction(
    task: StoreTask,
    canAddEvidence: Boolean,
    onAdvance: () -> Unit,
    onAddEvidence: () -> Unit,
    onOpenSync: () -> Unit,
    blocker: String? = null,
) {
    val haptic = LocalHapticFeedback.current
    var menuOpen by remember { mutableStateOf(false) }
    // True only after the person taps "Mark complete" on this screen, so reopening a finished task stays quiet.
    var celebrate by remember { mutableStateOf(false) }
    val finished = celebrate && task.status == TaskStatus.SUBMITTED
    val reduced = dev.outboxdemo.ui.components.rememberReducedMotion()
    val checkProgress = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(finished) {
        if (finished) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            checkProgress.animateTo(1f, androidx.compose.animation.core.tween(if (reduced) 0 else 520))
        } else {
            checkProgress.snapTo(0f)
        }
    }
    val doneTone = MaterialTheme.store.synced
    val container by androidx.compose.animation.animateColorAsState(if (finished) doneTone.fg else MaterialTheme.colorScheme.primary, androidx.compose.animation.core.tween(if (reduced) 0 else 300), label = "done-bg")
    val canMove = TaskStateMachine.deviceMoves(task.status).isNotEmpty()
    val label =
        when (task.status) {
            TaskStatus.ASSIGNED -> "Start task"
            TaskStatus.REJECTED -> "Redo task"
            TaskStatus.IN_PROGRESS -> "Mark complete"
            TaskStatus.SUBMITTED -> "Waiting for approval"
            TaskStatus.APPROVED -> "Approved"
            TaskStatus.ESCALATED -> "Escalated"
        }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
        Row(
            Modifier.navigationBarsPadding().padding(horizontal = DesignTokens.Spacing.l, vertical = DesignTokens.Spacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s),
        ) {
            Button(
                onClick = {
                    if (task.status == TaskStatus.IN_PROGRESS) celebrate = true
                    haptic.performHapticFeedback(if (task.status == TaskStatus.IN_PROGRESS) HapticFeedbackType.Confirm else HapticFeedbackType.ContextClick)
                    onAdvance()
                },
                enabled = canMove && blocker == null,
                modifier = Modifier.weight(1f).minTouchTarget(),
                shape = DesignTokens.Shape.button,
                colors =
                    androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = container,
                        disabledContainerColor = if (finished) container else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                        disabledContentColor = if (finished) androidx.compose.ui.graphics.Color.White else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                    ),
            ) {
                if (finished) {
                    DrawnCheck(checkProgress.value, androidx.compose.ui.graphics.Color.White)
                    Text("Done. Waiting for approval", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp))
                } else {
                    if (!canMove) Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(18.dp))
                    Text(blocker ?: label, style = MaterialTheme.typography.labelLarge)
                }
            }
            Box {
                IconButton(onClick = { menuOpen = true }, Modifier.minTouchTarget()) { Icon(Icons.Outlined.MoreVert, contentDescription = "More actions") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Add evidence") },
                        enabled = canAddEvidence,
                        onClick = {
                            menuOpen = false
                            onAddEvidence()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Show sync activity") },
                        onClick = {
                            menuOpen = false
                            onOpenSync()
                        },
                    )
                }
            }
        }
    }
}

/** A check mark that draws itself, stroke by stroke, as [progress] goes from 0 to 1. */
@Composable
private fun DrawnCheck(
    progress: Float,
    color: androidx.compose.ui.graphics.Color,
) {
    androidx.compose.foundation.Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val path =
            androidx.compose.ui.graphics.Path().apply {
                moveTo(w * 0.15f, w * 0.55f)
                lineTo(w * 0.40f, w * 0.78f)
                lineTo(w * 0.85f, w * 0.26f)
            }
        val measure = androidx.compose.ui.graphics.PathMeasure().apply { setPath(path, false) }
        val part = androidx.compose.ui.graphics.Path()
        measure.getSegment(0f, measure.length * progress, part, true)
        drawPath(
            part,
            color,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.12f, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round),
        )
    }
}
