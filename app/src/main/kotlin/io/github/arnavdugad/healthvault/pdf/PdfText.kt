package io.github.arnavdugad.healthvault.pdf

import android.annotation.SuppressLint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.graphics.pdf.models.selection.PageSelection
import android.graphics.pdf.models.selection.SelectionBoundary
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import io.github.arnavdugad.healthvault.core.lab.PageLayout
import io.github.arnavdugad.healthvault.core.lab.Word
import io.github.arnavdugad.healthvault.ocr.Ocr

/**
 * Takes the words out of a PDF instead of reading a picture of it. "%", "/" and "µ" are then exact, not guessed.
 * Runs in the isolated process, so what crosses over is plain text.
 */
internal object PdfText {
    private const val MAX_WORDS = 4000; private const val MAX_LETTERS = 40_000

    @SuppressLint("NewApi") // Android 14 has the same functions in an updatable system part, from extension 13 on.
    fun read(pdf: ParcelFileDescriptor, page: Int): String? = when {
        Build.VERSION.SDK_INT >= 35 -> PdfRenderer(pdf).use { r -> if (page !in 0 until r.pageCount) null else r.openPage(page).use { p -> words(p.width, p.height, p.textContents.joinToString("") { it.text }, p::selectContent) } }
        SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13 -> PdfRendererPreV(pdf).use { r -> if (page !in 0 until r.pageCount) null else r.openPage(page).use { p -> words(p.width, p.height, p.textContents.joinToString("") { it.text }, p::selectContent) } }
        else -> null
    }

    /**
     * Letter by letter, each with its own place. The page's running text cannot be used for this: on some pages its count of letters
     * drifts away from the places, and cells that touch in the file run together although they stand apart on the page.
     */
    @SuppressLint("NewApi")
    private fun words(width: Int, height: Int, text: String, select: (SelectionBoundary, SelectionBoundary) -> PageSelection?): String? {
        if (text.isBlank()) return null
        val out = StringBuilder("$width\t$height\n"); var n = 0; val word = StringBuilder(); var box: RectF? = null; var last: RectF? = null; var tall = 0f
        fun end() { box?.let { b -> if (word.isNotBlank()) { out.append(b.left).append('\t').append(b.top).append('\t').append(b.right).append('\t').append(b.bottom).append('\t').append(word).append('\n'); n++ } }; word.clear(); box = null; last = null; tall = 0f }
        var i = 0; var none = 0
        while (i < MAX_LETTERS && n < MAX_WORDS && (i < text.length || none < 80)) {
            val c = select(SelectionBoundary(i), SelectionBoundary(i + 1))?.selectedTextContents?.firstOrNull(); i++
            val s = c?.text?.filterNot { it.isWhitespace() || it.isISOControl() || it == '\u00a0' || it == '\ufffe' }.orEmpty(); val r = c?.bounds?.firstOrNull()
            if (s.isEmpty() || r == null) { none++; end(); continue }; none = 0
            val l = last; val h = maxOf(tall, r.height(), 4f)
            if (l != null && (r.left - l.right > h * 0.5f || r.left < l.left - h * 0.5f || kotlin.math.abs(r.centerY() - box!!.centerY()) > h * 0.8f)) end()
            word.append(s); tall = maxOf(tall, r.height()); last = RectF(r); box = (box ?: RectF(r)).apply { union(r) }
        }
        end()
        return if (n == 0) null else out.toString()
    }

    fun parse(raw: String): PageLayout? {
        val l = raw.lineSequence().iterator(); if (!l.hasNext()) return null
        val (w, h) = l.next().split('\t').map { it.toFloat() }; val s = Ocr.WIDTH / w; val words = ArrayList<Word>()
        while (l.hasNext()) { val c = l.next().split('\t', limit = 5); if (c.size == 5) words += Word(c[4], c[0].toFloat() * s, c[1].toFloat() * s, c[2].toFloat() * s, c[3].toFloat() * s) }
        return PageLayout(Ocr.WIDTH, h * s, words).takeIf { words.isNotEmpty() }
    }
}
