package io.github.arnavdugad.healthvault.ocr

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import io.github.arnavdugad.healthvault.core.lab.PageLayout
import io.github.arnavdugad.healthvault.core.lab.Word
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Reads text on the phone. The models ship inside the app, so this works from the first start without a network. */
@Singleton
class Ocr @Inject constructor() {
    private val latin by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val hindi by lazy { TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build()) }

    suspend fun read(bitmap: Bitmap, withHindi: Boolean): PageLayout {
        val text = (if (withHindi) hindi else latin).process(InputImage.fromBitmap(bitmap, 0)).await()
        val s = WIDTH / bitmap.width
        val lines = text.textBlocks.flatMap(Text.TextBlock::getLines)
        val words = lines.flatMap { it.elements }.mapNotNull { e -> e.boundingBox?.let { b -> Word(e.text, b.left * s, b.top * s, b.right * s, b.bottom * s, e.confidence.takeIf { it > 0f } ?: 0.9f) } }
        val tilt = lines.filter { it.text.length > 6 }.map { it.angle }.sorted().let { if (it.isEmpty()) 0f else it[it.size / 2] }
        val page = PageLayout(WIDTH, bitmap.height * s, words)
        return if (kotlin.math.abs(tilt) < 12) page.deskewed(tilt) else page
    }

    companion object { /** Positions are stored as if every page were this wide. */ const val WIDTH = 1000f }
}

suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c -> addOnSuccessListener { c.resume(it) }; addOnFailureListener { c.resumeWithException(it) }; addOnCanceledListener { c.cancel() } }
