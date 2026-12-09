// Real shelf photos: a CameraX capture saved as a JPEG in app storage, the photo shown as the thumbnail, and an
// on-device check (Gemini Nano sentence plus ML Kit labels). The evidence row still carries only the SHA-256 of
// the JPEG, so it stays a local write plus an outbox op. Photos taken before this build have no file and fall back
// to the old placeholder and simulated check.
package dev.outboxdemo.dropins

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import dev.outboxdemo.ui.components.minTouchTarget
import dev.outboxdemo.ui.theme.DesignTokens
import dev.outboxdemo.ui.theme.store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/** Where the JPEGs live: app-private storage, one file per SHA-256. */
object ShelfPhotoStore {
    private fun dir(context: Context) = File(context.filesDir, "shelf").apply { mkdirs() }

    fun file(
        context: Context,
        sha: String,
    ) = File(dir(context), "$sha.jpg")

    private fun analysisFile(
        context: Context,
        sha: String,
    ) = File(dir(context), "$sha.txt")

    fun exists(
        context: Context,
        sha: String,
    ) = file(context, sha).isFile

    /** Writes [jpeg] under its own hash and returns the hash and size. */
    fun save(
        context: Context,
        jpeg: ByteArray,
    ): Pair<String, Long> {
        val sha = MessageDigest.getInstance("SHA-256").digest(jpeg).joinToString("") { "%02x".format(it) }
        file(context, sha).writeBytes(jpeg)
        return sha to jpeg.size.toLong()
    }

    fun load(
        context: Context,
        sha: String,
    ): Bitmap? = runCatching { BitmapFactory.decodeFile(file(context, sha).path) }.getOrNull()

    fun cachedAnalysis(
        context: Context,
        sha: String,
    ): ShelfAnalysis? =
        runCatching {
            val lines = analysisFile(context, sha).takeIf { it.isFile }?.readLines() ?: return null
            ShelfAnalysis(
                description = lines.firstOrNull { it.startsWith("D|") }?.drop(2),
                labels = lines.filter { it.startsWith("L|") }.mapNotNull { l -> l.drop(2).split('|').takeIf { it.size == 2 }?.let { ShelfLabel(it[0], it[1].toInt()) } },
                note = lines.firstOrNull { it.startsWith("N|") }?.drop(2),
            )
        }.getOrNull()

    fun cacheAnalysis(
        context: Context,
        sha: String,
        a: ShelfAnalysis,
    ) {
        runCatching {
            val text =
                buildList {
                    a.description?.let { add("D|" + it.replace('\n', ' ')) }
                    a.labels.forEach { add("L|${it.name.replace('|', ' ')}|${it.percent}") }
                    a.note?.let { add("N|$it") }
                }.joinToString("\n")
            analysisFile(context, sha).writeText(text)
        }
    }
}

private const val MAX_EDGE = 1600

/** Upright, at most 1600 px on the long edge, JPEG quality 85. */
private fun ImageProxy.toShelfJpeg(): ByteArray {
    val upright = toBitmap().let { b -> if (imageInfo.rotationDegrees == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(imageInfo.rotationDegrees.toFloat()) }, true) }
    val scale = MAX_EDGE.toFloat() / maxOf(upright.width, upright.height)
    val sized = if (scale < 1f) Bitmap.createScaledBitmap(upright, (upright.width * scale).toInt(), (upright.height * scale).toInt(), true) else upright
    return ByteArrayOutputStream().also { sized.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
}

/**
 * Full-screen camera with one shutter button. [onCaptured] gets the SHA-256 and size of the saved JPEG. Permission
 * flow: explain, ask, and send to settings if Android will not ask again.
 */
@Composable
fun PhotoCaptureScreen(
    taskTitle: String?,
    onBack: () -> Unit,
    onCaptured: (sha: String, sizeBytes: Long) -> Unit,
) {
    val context = LocalContext.current
    val owner = context as? LifecycleOwner
    val scope = rememberCoroutineScope()
    var granted by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by remember { mutableStateOf(false) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            granted = it
            asked = true
        }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    val preview = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }

    BackHandler(onBack = onBack)
    DisposableEffect(granted, owner) {
        var provider: ProcessCameraProvider? = null
        if (granted && owner != null) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener(
                {
                    try {
                        val p = future.get()
                        provider = p
                        val use = Preview.Builder().build().also { it.surfaceProvider = preview.surfaceProvider }
                        p.unbindAll()
                        p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, use, capture)
                    } catch (e: Exception) {
                        error = e.message ?: "The camera could not start."
                    }
                },
                ContextCompat.getMainExecutor(context),
            )
        }
        onDispose { provider?.unbindAll() }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (granted && error == null) {
            AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
            Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(DesignTokens.Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.m)) {
                Text(taskTitle ?: "Shelf photo", color = Color.White, style = MaterialTheme.typography.labelLarge)
                Button(
                    onClick = {
                        if (!busy) {
                            busy = true
                            capture.takePicture(
                                ContextCompat.getMainExecutor(context),
                                object : ImageCapture.OnImageCapturedCallback() {
                                    override fun onCaptureSuccess(image: ImageProxy) {
                                        scope.launch {
                                            val saved =
                                                try {
                                                    withContext(Dispatchers.Default) { ShelfPhotoStore.save(context, image.toShelfJpeg()) }
                                                } catch (e: Exception) {
                                                    null
                                                } finally {
                                                    image.close()
                                                }
                                            busy = false
                                            if (saved != null) onCaptured(saved.first, saved.second) else error = "The photo could not be saved."
                                        }
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        busy = false
                                        error = exception.message ?: "The photo could not be taken."
                                    }
                                },
                            )
                        }
                    },
                    enabled = !busy,
                    shape = DesignTokens.Shape.button,
                    modifier = Modifier.minTouchTarget().size(width = 160.dp, height = 56.dp),
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary) else Text("Take photo")
                }
            }
        } else {
            val permanentlyDenied = !granted && asked && (context.findComponentActivity()?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) != true)
            Column(Modifier.fillMaxSize().padding(horizontal = DesignTokens.Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Outlined.PhotoCamera, contentDescription = null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(48.dp))
                Text(
                    error ?: if (permanentlyDenied) "Camera access is off" else "Allow the camera to take a shelf photo",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = DesignTokens.Spacing.m),
                )
                Text(
                    "The photo is saved on this phone and checked here. It is not sent anywhere until you sync.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = DesignTokens.Spacing.m),
                )
                if (error == null) {
                    if (permanentlyDenied) {
                        Button(shape = DesignTokens.Shape.button, onClick = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }, modifier = Modifier.minTouchTarget()) { Text("Open settings") }
                    } else {
                        Button(shape = DesignTokens.Shape.button, onClick = { launcher.launch(Manifest.permission.CAMERA) }, modifier = Modifier.minTouchTarget()) { Text("Allow camera") }
                    }
                }
            }
        }
        IconButton(onClick = onBack, modifier = Modifier.statusBarsPadding().padding(DesignTokens.Spacing.s).minTouchTarget()) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = Color.White)
        }
    }
}

private fun Context.findComponentActivity(): androidx.activity.ComponentActivity? =
    when (this) {
        is androidx.activity.ComponentActivity -> this
        is android.content.ContextWrapper -> baseContext.findComponentActivity()
        else -> null
    }

/** True if a real JPEG exists for this photo. Photos from before this build, or from sync, have none. */
@Composable
fun hasRealShelfPhoto(sha: String): Boolean {
    val context = LocalContext.current
    return remember(sha) { ShelfPhotoStore.exists(context, sha) }
}

/** The saved photo, cropped to fill. Call only when [hasRealShelfPhoto] is true. */
@Composable
fun RealShelfPhoto(
    sha: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, sha) { value = withContext(Dispatchers.IO) { ShelfPhotoStore.load(context, sha) } }
    bitmap?.let { Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier) }
}

/** The result row under a real photo: the Gemini Nano sentence, the labels, and a quiet note when Nano is missing. */
@Composable
fun RealPhotoCheck(
    sha: String,
    canRetake: Boolean,
    onRetake: () -> Unit,
) {
    val context = LocalContext.current
    val analysis by produceState<ShelfAnalysis?>(null, sha) {
        value =
            ShelfPhotoStore.cachedAnalysis(context, sha) ?: withContext(Dispatchers.Default) {
                val bmp = ShelfPhotoStore.load(context, sha)
                if (bmp == null) {
                    ShelfAnalysis(null, emptyList(), null)
                } else {
                    val labels = labelShelf(bmp)
                    val (text, note) = describeShelf(context, bmp)
                    ShelfAnalysis(text, labels, note).also { ShelfPhotoStore.cacheAnalysis(context, sha, it) }
                }
            }
    }
    val a = analysis
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = DesignTokens.Shape.roundedMd, modifier = Modifier.fillMaxWidth().animateContentSize()) {
        Column(Modifier.padding(DesignTokens.Spacing.m), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.s)) {
                if (a == null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = MaterialTheme.store.synced.fg, modifier = Modifier.size(18.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.xs)) {
                    Text(if (a == null) "Checking on this phone" else "Checked on this phone", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (a != null) {
                        a.description?.let { Text("On this phone: $it", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
                        if (a.labels.isNotEmpty()) Text(a.labelLine, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.store.synced.fg, fontWeight = FontWeight.SemiBold)
                        if (a.description == null && a.labels.isEmpty() && a.note == null) Text("Nothing recognised in this photo. Try a closer, brighter shot.", style = MaterialTheme.typography.bodyMedium)
                        a.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            if (a != null) {
                OutlinedButton(onClick = onRetake, enabled = canRetake, shape = DesignTokens.Shape.button, modifier = Modifier.minTouchTarget()) { Text("Retake") }
            }
        }
    }
}
