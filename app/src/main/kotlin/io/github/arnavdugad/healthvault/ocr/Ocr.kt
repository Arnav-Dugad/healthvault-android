package io.github.arnavdugad.healthvault.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import io.github.arnavdugad.healthvault.core.lab.*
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

    /** Reads a page, then looks again at the cells of a result table that came back empty or garbled. */
    suspend fun read(bitmap: Bitmap, withHindi: Boolean): PageLayout {
        val (page, tilt) = once(bitmap, withHindi)
        val gaps = parser.gaps(page).take(MAX_GAPS)
        return if (gaps.isEmpty()) page else runCatching { closer(bitmap, page, gaps, tilt) }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it; page }
    }

    private suspend fun once(bitmap: Bitmap, withHindi: Boolean): Pair<PageLayout, Float> {
        val text = (if (withHindi) hindi else latin).process(InputImage.fromBitmap(bitmap, 0)).await()
        val s = WIDTH / bitmap.width
        val lines = text.textBlocks.flatMap(Text.TextBlock::getLines)
        val words = lines.flatMap { it.elements }.mapNotNull { e -> e.boundingBox?.let { b -> Word(e.text, b.left * s, b.top * s, b.right * s, b.bottom * s, (e.confidence.takeIf { it > 0f } ?: 0.9f).coerceAtMost(SEEN)) } }
        val tilt = lines.filter { it.text.length > 6 }.map { it.angle }.sorted().let { if (it.isEmpty()) 0f else it[it.size / 2] }
        val page = PageLayout(WIDTH, bitmap.height * s, words)
        return if (kotlin.math.abs(tilt) in 0.3f..12f) page.deskewed(tilt) to tilt else page to 0f
    }

    /**
     * Small signs that stand alone, "%" above all, are often skipped by text recognition. Each doubtful cell is enlarged and set
     * right behind its value, so that it reads like ordinary text ("29.7 %"), and all of them are read again together.
     */
    private suspend fun closer(source: Bitmap, page: PageLayout, gaps: List<Gap>, tilt: Float): PageLayout {
        val s = source.width / WIDTH
        // Places are kept for a straight page. The picture is still tilted, so it is turned the same way first.
        val straight = if (tilt == 0f) source else Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).also { b -> Canvas(b).run { drawColor(Color.WHITE); rotate(-tilt, source.width / 2f, source.height / 2f); drawBitmap(source, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG)) } }
        val zoom = 2f; val rowH = 110; val wide = (WIDTH * 0.62f * s * zoom).toInt().coerceAtMost(2600)
        val sheet = Bitmap.createBitmap(wide, rowH * gaps.size + 40, Bitmap.Config.ARGB_8888); val cuts = ArrayList<Float>()
        try {
            val c = Canvas(sheet).apply { drawColor(Color.WHITE) }; val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            fun put(b: Box, x: Float, row: Int): Float { val h = (b.y1 - b.y0) * s; val k = ((rowH - 34) / h).coerceAtMost(zoom * 1.4f); val from = Rect((b.x0 * s).toInt().coerceAtLeast(0), (b.y0 * s).toInt().coerceAtLeast(0), (b.x1 * s).toInt().coerceAtMost(straight.width), (b.y1 * s).toInt().coerceAtMost(straight.height)); if (from.isEmpty) return x
                val y = 20f + row * rowH; c.drawBitmap(straight, from, RectF(x, y, x + from.width() * k, y + from.height() * k), paint); return x + from.width() * k }
            gaps.forEachIndexed { i, g -> val cell = ink(straight, g.cell, s)
                val v = g.value; val start = if (g.kind == Gap.Kind.UNIT && v != null) put(v.copy(x0 = v.x0 - 3, x1 = v.x1 + 3, y0 = g.cell.y0, y1 = g.cell.y1), 30f, i) + 14f else 30f
                cuts += start; if (cell != null) put(cell, start, i) }
            val seen = once(sheet, false).first; val f = sheet.width / WIDTH; val extra = ArrayList<Word>(); val gone = HashSet<Word>()
            gaps.forEachIndexed { i, g ->
                val row = seen.words.filter { (it.cy * f - 20) / rowH in i.toFloat()..(i + 0.98f) && it.cx * f > cuts[i] - 8 }.sortedBy { it.x0 }; val text = row.joinToString(" ") { it.text }.trim(); val cell = ink(straight, g.cell, s)
                val good = when (g.kind) {
                    Gap.Kind.UNIT -> (Units.canonical(text) ?: UnitRepair.repair(text, g.analyte))?.takeIf { it in g.analyte.units }?.let { text }
                        // Seen but not read: one sign, about as wide as tall, for a test that is reported in percent. Marked for checking by the parser.
                        ?: SIGN.takeIf { "%" in g.analyte.units && cell != null && (cell.x1 - cell.x0) in (cell.y1 - cell.y0) * 0.25f..(cell.y1 - cell.y0) * 1.1f }
                    Gap.Kind.RANGE -> text.takeIf { RefRange.parse(it)?.hasBounds == true }
                    Gap.Kind.VALUE -> text.takeIf { it.any(Char::isDigit) && it.length <= 14 }
                } ?: return@forEachIndexed
                val at = cell ?: g.cell; val conf = if (good == SIGN) 0.5f else row.minOfOrNull { it.conf }?.coerceAtMost(0.8f) ?: 0.5f
                page.words.filterTo(gone) { it.cx in at.x0..at.x1 && it.cy in at.y0..at.y1 }
                extra += Word(good, at.x0, g.cell.y0 + (g.cell.y1 - g.cell.y0) * 0.2f, at.x1, g.cell.y1 - (g.cell.y1 - g.cell.y0) * 0.2f, conf)
            }
            return if (extra.isEmpty()) page else page.copy(words = page.words.filterNot { it in gone } + extra)
        } finally { sheet.recycle(); if (straight !== source) straight.recycle() }
    }

    /** The printed part of a cell, or null when the cell is blank. Table lines at its edges do not count. */
    private fun ink(b: Bitmap, cell: Box, s: Float): Box? {
        val x = (cell.x0 * s).toInt().coerceIn(0, b.width - 1); val y = (cell.y0 * s).toInt().coerceIn(0, b.height - 1); val w = ((cell.x1 - cell.x0) * s).toInt().coerceIn(1, b.width - x); val h = ((cell.y1 - cell.y0) * s).toInt().coerceIn(1, b.height - y)
        val px = IntArray(w * h); b.getPixels(px, 0, w, x, y, w, h); val g = IntArray(px.size) { val p = px[it]; ((p shr 16 and 255) * 77 + (p shr 8 and 255) * 150 + (p and 255) * 29) shr 8 }
        val paper = g.sortedArray()[g.size * 4 / 5]; val dark = paper - 55; val m = h / 6
        val cols = (0 until w).filter { i -> val n = (m until h - m).count { g[it * w + i] < dark }; n >= 2 && n < (h - 2 * m) * 0.96 }; if (cols.size < 3) return null
        val gap = h * 1.2; var last = cols[0]; val end = cols.takeWhile { i -> (i - last < gap).also { last = i } }.last()
        return Box((x + cols[0]) / s - 2, cell.y0, (x + end) / s + 2, cell.y1)
    }
    private val parser by lazy { LabParser() }

    companion object { /** Positions are stored as if every page were this wide. */ const val WIDTH = 1000f; private const val MAX_GAPS = 40; private const val SIGN = "%%"
        /** Nothing read from a picture counts as certain. Only text taken from a file itself has a confidence of 1. */ private const val SEEN = 0.99f }
}

suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c -> addOnSuccessListener { c.resume(it) }; addOnFailureListener { c.resumeWithException(it) }; addOnCanceledListener { c.cancel() } }
