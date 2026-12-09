// On-device AI helpers. Everything here runs on the phone and never throws: a failure becomes a quiet "not
// available" result, so a phone without Gemini Nano (or without AICore at all) still works.
package dev.outboxdemo.dropins

import android.content.Context
import android.graphics.Bitmap
import com.google.common.util.concurrent.ListenableFuture
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.imagedescription.ImageDescriberOptions
import com.google.mlkit.genai.imagedescription.ImageDescription
import com.google.mlkit.genai.imagedescription.ImageDescriptionRequest
import com.google.mlkit.genai.summarization.Summarization
import com.google.mlkit.genai.summarization.SummarizationRequest
import com.google.mlkit.genai.summarization.SummarizerOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private val direct = Executor { it.run() }

private suspend fun <T> ListenableFuture<T>.awaitResult(): T =
    suspendCancellableCoroutine { c ->
        addListener({
            try {
                c.resume(get())
            } catch (e: Throwable) {
                c.resumeWithException(e.cause ?: e)
            }
        }, direct)
        c.invokeOnCancellation { cancel(false) }
    }

/** One label with its confidence as a whole percent. */
data class ShelfLabel(
    val name: String,
    val percent: Int,
)

/** [description] is Gemini Nano's sentence, or null with a quiet [note] saying why not. */
data class ShelfAnalysis(
    val description: String?,
    val labels: List<ShelfLabel>,
    val note: String?,
) {
    val labelLine: String get() = labels.joinToString(" · ") { "${it.name} ${it.percent}%" }
}

const val GEMINI_UNAVAILABLE = "Gemini Nano not available on this phone"
private const val GEMINI_NOT_READY = "Gemini Nano is not downloaded on this phone yet"
private const val GENAI_TIMEOUT_MS = 30_000L

/** Top labels from the bundled ML Kit labeler. Empty if it fails. */
suspend fun labelShelf(bitmap: Bitmap): List<ShelfLabel> {
    val labeler = runCatching { ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.55f).build()) }.getOrNull() ?: return emptyList()
    return try {
        suspendCancellableCoroutine<List<ShelfLabel>> { c ->
            labeler
                .process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { list -> c.resume(list.sortedByDescending { it.confidence }.take(3).map { ShelfLabel(it.text, (it.confidence * 100).toInt()) }) }
                .addOnFailureListener { c.resume(emptyList()) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        emptyList()
    } finally {
        runCatching { labeler.close() }
    }
}

/** Gemini Nano's one-sentence description, or null plus the reason to show. Never throws. */
suspend fun describeShelf(
    context: Context,
    bitmap: Bitmap,
): Pair<String?, String?> {
    val client = runCatching { ImageDescription.getClient(ImageDescriberOptions.builder(context).build()) }.getOrNull() ?: return null to GEMINI_UNAVAILABLE
    return try {
        when (client.checkFeatureStatus().awaitResult()) {
            FeatureStatus.AVAILABLE -> {
                val result = withTimeoutOrNull(GENAI_TIMEOUT_MS) { client.runInference(ImageDescriptionRequest.builder(bitmap).build()).awaitResult() }
                val text = result?.description?.trim().orEmpty()
                if (text.isNotEmpty()) text to null else null to GEMINI_UNAVAILABLE
            }
            FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING -> null to GEMINI_NOT_READY
            else -> null to GEMINI_UNAVAILABLE
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        null to GEMINI_UNAVAILABLE
    } finally {
        runCatching { client.close() }
    }
}

/** Gemini Nano summary of [text], or null if the feature is not available on this phone. Never throws. */
suspend fun summariseOnDevice(
    context: Context,
    text: String,
): String? {
    val client =
        runCatching {
            Summarization.getClient(
                SummarizerOptions
                    .builder(context)
                    .setInputType(SummarizerOptions.InputType.ARTICLE)
                    .setOutputType(SummarizerOptions.OutputType.THREE_BULLETS)
                    .setLanguage(SummarizerOptions.Language.ENGLISH)
                    .build(),
            )
        }.getOrNull() ?: return null
    return try {
        if (client.checkFeatureStatus().awaitResult() != FeatureStatus.AVAILABLE) {
            null
        } else {
            withTimeoutOrNull(GENAI_TIMEOUT_MS) { client.runInference(SummarizationRequest.builder(text).build()).awaitResult() }
                ?.summary
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        null
    } finally {
        runCatching { client.close() }
    }
}
