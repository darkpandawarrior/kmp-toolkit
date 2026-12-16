// Adapted from the owner's Doori repo (patterns only, new code for this app):
//   Doori/app/src/gms/kotlin/com/mileway/MlKitBarcodeDecoder.kt
//   Doori/core/ai/.../MlKitTextRecognizer.kt (lazy client, never throws on failure)
// Both use the BUNDLED ML Kit models: no Play services, no model download, works offline.
package dev.outboxdemo.scan

import android.graphics.Bitmap
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** A barcode read: the raw digits and a plain name for the symbology. */
data class BarcodeRead(
    val code: String,
    val symbology: String,
)

fun symbologyName(format: Int): String =
    when (format) {
        Barcode.FORMAT_EAN_13 -> "EAN-13"
        Barcode.FORMAT_EAN_8 -> "EAN-8"
        Barcode.FORMAT_UPC_A -> "UPC-A"
        Barcode.FORMAT_UPC_E -> "UPC-E"
        Barcode.FORMAT_CODE_128 -> "Code 128"
        Barcode.FORMAT_CODE_39 -> "Code 39"
        Barcode.FORMAT_QR_CODE -> "QR"
        else -> "Barcode"
    }

fun newBarcodeScanner(): BarcodeScanner =
    BarcodeScanning.getClient(
        BarcodeScannerOptions
            .Builder()
            .setBarcodeFormats(
                Barcode.FORMAT_EAN_13,
                Barcode.FORMAT_EAN_8,
                Barcode.FORMAT_UPC_A,
                Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_CODE_128,
                Barcode.FORMAT_CODE_39,
                Barcode.FORMAT_QR_CODE,
            ).build(),
    )

fun newTextRecognizer(): TextRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

fun List<Barcode>.firstRead(): BarcodeRead? =
    firstNotNullOfOrNull { b -> (b.rawValue ?: b.displayValue)?.let { BarcodeRead(it, symbologyName(b.format)) } }

/** The sample-label path: the SAME scanner and recognizer, fed a bitmap instead of a camera frame. */
suspend fun BarcodeScanner.read(bitmap: Bitmap): BarcodeRead? =
    suspendCancellableCoroutine { cont ->
        process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { cont.resume(it.firstRead()) }
            .addOnFailureListener { cont.resume(null) }
    }

suspend fun TextRecognizer.readText(
    bitmap: Bitmap,
    rotationDegrees: Int = 0,
): String =
    suspendCancellableCoroutine { cont ->
        process(InputImage.fromBitmap(bitmap, rotationDegrees))
            .addOnSuccessListener { cont.resume(it.text) }
            .addOnFailureListener { cont.resume("") }
    }
