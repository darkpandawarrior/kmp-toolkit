package dev.outboxdemo.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.outboxdemo.scan.BarcodeRead
import dev.outboxdemo.scan.CameraScan
import dev.outboxdemo.scan.Catalogue
import dev.outboxdemo.scan.LabelParser
import dev.outboxdemo.scan.LabelReading
import dev.outboxdemo.scan.SampleLabel
import dev.outboxdemo.scan.ScanGate
import dev.outboxdemo.scan.Sku
import dev.outboxdemo.scan.formatRupees
import dev.outboxdemo.scan.newBarcodeScanner
import dev.outboxdemo.scan.newTextRecognizer
import dev.outboxdemo.scan.read
import dev.outboxdemo.scan.readText
import dev.outboxdemo.ui.components.minTouchTarget
import dev.outboxdemo.ui.theme.DesignTokens
import dev.outboxdemo.ui.theme.store
import dev.storeops.core.domain.StoreTask
import dev.storeops.core.domain.TaskKind
import kotlinx.coroutines.launch

/** What the person is looking at after a scan: a barcode, a label price, or both. */
private data class Outcome(
    val read: BarcodeRead?,
    val label: LabelReading?,
    val image: Bitmap?,
    val labelSku: Sku?,
)

private fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

/**
 * Live barcode scan. Camera, scan frame, result sheet. Nothing is saved until the person taps
 * "Add to task", because evidence is append-only.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraScanScreen(
    task: StoreTask?,
    onBack: () -> Unit,
    onSave: (code: String, symbology: String) -> Unit,
    onCreatePriceFix: (sku: Sku, labelPaise: Long) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val gate = remember { ScanGate() }
    val recognizer = remember { newTextRecognizer() }
    val sampleScanner = remember { newBarcodeScanner() }
    DisposableEffect(Unit) {
        onDispose {
            recognizer.close()
            sampleScanner.close()
        }
    }

    var granted by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            granted = it
            asked = true
        }
    // Coming back from system settings: pick up a permission change without leaving the screen.
    DisposableEffect(activity) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    granted = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                }
            }
        val lifecycle = (activity as? androidx.lifecycle.LifecycleOwner)?.lifecycle
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }

    var outcome by remember { mutableStateOf<Outcome?>(null) }
    var busy by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var lastSku by remember { mutableStateOf<Sku?>(null) }
    val checksPrices = task == null || task.kind == TaskKind.PRICE_CHANGE

    fun show(o: Outcome) {
        gate.scanning.set(false)
        outcome = o
        busy = false
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
    }

    fun dismissResult() {
        outcome = null
        gate.scanning.set(true)
    }

    suspend fun readLabel(bitmap: Bitmap): LabelReading = LabelParser.parse(recognizer.readText(bitmap))

    fun systemSkuFor(label: LabelReading?): Sku? = label?.nameLine?.let { Catalogue.findByName(it) } ?: lastSku

    BackHandler(onBack = onBack)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (granted && cameraError == null) {
            CameraScan(
                gate = gate,
                onBarcode = { read, frame ->
                    val sku = Catalogue.find(read.code)
                    lastSku = sku
                    show(Outcome(read, null, frame, sku))
                },
                onFrame = { frame ->
                    scope.launch {
                        val label = readLabel(frame)
                        show(Outcome(null, label, frame, systemSkuFor(label)))
                    }
                },
                onCameraError = { cameraError = it },
                modifier = Modifier.fillMaxSize(),
            )
            ScanFrame()
        } else {
            PermissionPanel(
                granted = granted,
                cameraError = cameraError,
                asked = asked,
                canAskAgain = activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true,
                onAllow = { launcher.launch(Manifest.permission.CAMERA) },
                onOpenSettings = {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                },
            )
        }

        Row(Modifier.statusBarsPadding().padding(DesignTokens.Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.minTouchTarget()) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text("Scan a barcode", style = MaterialTheme.typography.titleMedium, color = Color.White)
        }

        BottomPanel(
            modifier = Modifier.align(Alignment.BottomCenter),
            taskTitle = task?.title,
            cameraOn = granted && cameraError == null,
            busy = busy,
            showLabelButton = checksPrices,
            onReadLabel = {
                busy = true
                gate.grabFrame.set(true)
            },
            onSample = {
                busy = true
                gate.scanning.set(false)
                scope.launch {
                    val bitmap = SampleLabel.render()
                    val read = sampleScanner.read(bitmap)
                    val label = readLabel(bitmap)
                    val sku = read?.let { Catalogue.find(it.code) }
                    if (sku != null) lastSku = sku
                    show(Outcome(read, label, bitmap, sku ?: systemSkuFor(label)))
                }
            },
        )
    }

    outcome?.let { o ->
        ModalBottomSheet(onDismissRequest = ::dismissResult, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            ResultSheet(
                outcome = o,
                canCheckPrice = checksPrices && o.label == null && o.image != null,
                forTask = task != null,
                onCheckPrice = {
                    val image = o.image ?: return@ResultSheet
                    scope.launch {
                        val label = readLabel(image)
                        outcome = o.copy(label = label, labelSku = o.labelSku ?: systemSkuFor(label))
                    }
                },
                onSave = { r ->
                    onSave(r.code, r.symbology)
                    onBack()
                },
                onAgain = ::dismissResult,
                onFix = { sku, paise ->
                    onCreatePriceFix(sku, paise)
                    onBack()
                },
            )
        }
    }
}

@Composable
private fun ScanFrame() {
    val primary = MaterialTheme.colorScheme.primaryContainer
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width * 0.78f
        val h = w * 0.55f
        val topLeft = Offset((size.width - w) / 2f, size.height * 0.30f)
        val frame = RoundRect(topLeft.x, topLeft.y, topLeft.x + w, topLeft.y + h, CornerRadius(24.dp.toPx()))
        val scrim =
            Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
                addRoundRect(frame)
            }
        drawPath(scrim, Color.Black.copy(alpha = 0.55f))
        drawRoundRect(primary, topLeft, Size(w, h), CornerRadius(24.dp.toPx()), style = Stroke(width = 3.dp.toPx()))
    }
}

@Composable
private fun PermissionPanel(
    granted: Boolean,
    cameraError: String?,
    asked: Boolean,
    canAskAgain: Boolean,
    onAllow: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    // Never asked: explain first. Asked and Android will still ask again: soft denial.
    // Asked and Android will not ask again: only system settings can turn it on.
    val permanentlyDenied = !granted && asked && !canAskAgain
    val (title, body) =
        when {
            cameraError != null -> "The camera is not available" to "$cameraError You can still try a sample label below."
            permanentlyDenied -> "Camera access is off" to "Turn it on in the phone settings to scan labels. You can still try a sample label below."
            asked -> "Camera access is needed to scan" to "Scanning reads the barcode on the shelf label. Nothing is recorded or sent until you add it to the task."
            else -> "Allow the camera to scan labels" to "The camera reads the barcode and price on a shelf label. Pictures stay on this phone and are not saved."
        }
    Column(
        Modifier.fillMaxSize().padding(horizontal = DesignTokens.Spacing.xl).padding(bottom = 180.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Outlined.PhotoCamera, contentDescription = null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(48.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(top = DesignTokens.Spacing.m))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = DesignTokens.Spacing.m))
        if (cameraError == null) {
            if (permanentlyDenied) {
                Button(onClick = onOpenSettings, modifier = Modifier.minTouchTarget()) { Text("Open settings") }
            } else {
                Button(onClick = onAllow, modifier = Modifier.minTouchTarget()) { Text("Allow camera") }
            }
        }
    }
}

@Composable
private fun BottomPanel(
    taskTitle: String?,
    cameraOn: Boolean,
    busy: Boolean,
    showLabelButton: Boolean,
    onReadLabel: () -> Unit,
    onSample: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .navigationBarsPadding()
            .padding(DesignTokens.Spacing.l),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s),
    ) {
        Text(
            if (cameraOn) "Hold the barcode inside the frame" else "No camera needed for a sample",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(if (taskTitle != null) "For: $taskTitle" else "Look up a product. Nothing is added to a task.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            if (showLabelButton && cameraOn) {
                FilledTonalButton(onClick = onReadLabel, enabled = !busy, modifier = Modifier.weight(1f).minTouchTarget()) { Text("Read price label") }
            }
            OutlinedButton(onClick = onSample, enabled = !busy, modifier = Modifier.weight(1f).minTouchTarget()) { Text("Try a sample label") }
            if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun ResultSheet(
    outcome: Outcome,
    canCheckPrice: Boolean,
    forTask: Boolean,
    onCheckPrice: () -> Unit,
    onSave: (BarcodeRead) -> Unit,
    onAgain: () -> Unit,
    onFix: (Sku, Long) -> Unit,
) {
    Column(
        Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = DesignTokens.Spacing.xl).padding(bottom = DesignTokens.Spacing.l),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m),
    ) {
        val read = outcome.read
        if (read != null) {
            val name = outcome.labelSku?.name ?: "Not in this store's catalogue"
            Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (outcome.labelSku != null) Icons.Outlined.CheckCircle else Icons.Outlined.LinkOff,
                    contentDescription = null,
                    tint = if (outcome.labelSku != null) MaterialTheme.store.synced.fg else MaterialTheme.store.pending.fg,
                )
                Text("${read.symbology} ${read.code} · $name", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Text("Price label", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }

        outcome.label?.let { PriceCheck(it, outcome.labelSku) }
        val fixSku = outcome.labelSku
        val onLabel = outcome.label?.pricePaise
        if (fixSku != null && onLabel != null && onLabel != fixSku.systemPricePaise) {
            Button(
                onClick = { onFix(fixSku, onLabel) },
                shape = DesignTokens.Shape.button,
                modifier = Modifier.fillMaxWidth().minTouchTarget(),
            ) { Text("Create price-fix task") }
        }

        outcome.image?.let {
            Image(
                it.asImageBitmap(),
                contentDescription = "The image that was read",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().height(140.dp).background(Color.White, RoundedCornerShape(12.dp)),
            )
        }

        if (canCheckPrice) {
            OutlinedButton(onClick = onCheckPrice, modifier = Modifier.fillMaxWidth().minTouchTarget()) { Text("Check the price on the label") }
        }
        if (read != null) {
            Button(onClick = { onSave(read) }, modifier = Modifier.fillMaxWidth().minTouchTarget()) { Text(if (forTask) "Add to task" else "Keep in recent scans") }
        }
        TextButton(onClick = onAgain, modifier = Modifier.fillMaxWidth().minTouchTarget()) { Text("Scan again") }
    }
}

@Composable
private fun PriceCheck(
    label: LabelReading,
    sku: Sku?,
) {
    val onLabel = label.pricePaise
    if (onLabel == null) {
        Text("No price found. Hold the label flat and steady, then try again.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val system = sku?.systemPricePaise
    val mismatch = system != null && system != onLabel
    val tone = if (system == null) MaterialTheme.store.duplicate else if (mismatch) MaterialTheme.store.attention else MaterialTheme.store.synced
    val text =
        buildString {
            append("Price on label ${formatRupees(onLabel)}")
            if (system != null) append(" · system price ${formatRupees(system)} · ${if (mismatch) "mismatch" else "matches"}")
            else append(" · no system price to compare")
        }
    Row(
        Modifier.fillMaxWidth().background(tone.bg, RoundedCornerShape(12.dp)).padding(DesignTokens.Spacing.m),
        horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (mismatch) Icons.Outlined.WarningAmber else Icons.Outlined.CheckCircle, contentDescription = null, tint = tone.fg)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = tone.fg, fontWeight = FontWeight.Medium)
    }
}
