package dev.outboxdemo.scan

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Flags the analyzer thread reads. The screen flips them; nothing here is Compose state. */
class ScanGate {
    /** True while the analyzer should look for a barcode. Off while a result is on screen. */
    val scanning = AtomicBoolean(true)

    /** Set by "Read price label": the next frame is kept for text recognition. */
    val grabFrame = AtomicBoolean(false)
}

private fun Bitmap.rotated(degrees: Int): Bitmap {
    if (degrees == 0) return this
    return Bitmap.createBitmap(this, 0, 0, width, height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
}

/**
 * Full-bleed CameraX preview with an ImageAnalysis use case running the bundled ML Kit barcode
 * scanner on each frame (latest frame only, so a slow frame never queues up behind others).
 * [onBarcode] gets the read plus the upright frame it came from; [onFrame] gets a grabbed frame.
 * Both are called on the main thread.
 */
@Composable
fun CameraScan(
    gate: ScanGate,
    onBarcode: (BarcodeRead, Bitmap) -> Unit,
    onFrame: (Bitmap) -> Unit,
    onCameraError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val owner = context as LifecycleOwner
    val main = remember { Handler(Looper.getMainLooper()) }
    val preview = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember { newBarcodeScanner() }

    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener(
            {
                try {
                    val p = future.get()
                    provider = p
                    val previewUseCase = Preview.Builder().build().also { it.surfaceProvider = preview.surfaceProvider }
                    val analysis =
                        ImageAnalysis
                            .Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                    analysis.setAnalyzer(executor) { proxy ->
                        val rotation = proxy.imageInfo.rotationDegrees
                        val media = proxy.image
                        when {
                            media == null -> proxy.close()
                            gate.grabFrame.compareAndSet(true, false) -> {
                                val bmp = proxy.toBitmap().rotated(rotation)
                                proxy.close()
                                main.post { onFrame(bmp) }
                            }
                            !gate.scanning.get() -> proxy.close()
                            else ->
                                scanner
                                    .process(InputImage.fromMediaImage(media, rotation))
                                    .addOnSuccessListener { codes ->
                                        val read = codes.firstRead()
                                        if (read != null && gate.scanning.compareAndSet(true, false)) {
                                            onBarcode(read, proxy.toBitmap().rotated(rotation))
                                        }
                                    }.addOnCompleteListener { proxy.close() }
                        }
                    }
                    p.unbindAll()
                    p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, previewUseCase, analysis)
                } catch (e: Exception) {
                    onCameraError(e.message ?: "The camera could not start.")
                }
            },
            ContextCompat.getMainExecutor(context),
        )
        onDispose {
            provider?.unbindAll()
            executor.shutdown()
            scanner.close()
        }
    }
    AndroidView(factory = { preview }, modifier = modifier)
}
