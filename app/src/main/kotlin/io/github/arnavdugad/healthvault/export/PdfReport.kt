package io.github.arnavdugad.healthvault.export

import androidx.compose.ui.graphics.asImageBitmap
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.lab.Series
import io.github.arnavdugad.healthvault.ui.Format
import java.io.OutputStream

/** Lays out A4 pages in points. Text stays text in the file, so it can be searched, copied and read aloud. */
class PdfReport(private val context: Context, private val footer: String) {
    private val doc = PdfDocument()
    private var page: PdfDocument.Page? = null
    private var number = 0
    var y = 0f; private set
    val left = 46f; val right = 595f - 46f; val width = right - left; private val bottom = 842f - 58f
    private val font = context.resources.getFont(R.font.anek_latin)
    private fun paint(size: Float, weight: Int, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = font; fontVariationSettings = "'wght' $weight"; this.color = color }
    val body = paint(10f, 420, INK); val strong = paint(10f, 620, INK); val small = paint(8.2f, 420, SOFT); val title = paint(23f, 640, INK); val head = paint(13f, 640, TEAL)
    private val line = Paint().apply { color = RULE; strokeWidth = 0.7f }
    val canvas: Canvas get() = page!!.canvas

    init { newPage() }
    private fun newPage() { finishPage(); page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, ++number).create()); y = 46f }
    private fun finishPage() { page?.let { p -> p.canvas.drawLine(left, 842f - 44f, right, 842f - 44f, line); p.canvas.drawText(footer, left, 842f - 30f, small); val n = "$number"; p.canvas.drawText(n, right - small.measureText(n), 842f - 30f, small); doc.finishPage(p) }; page = null }
    fun need(h: Float) { if (y + h > bottom) newPage() }
    fun gap(h: Float) { y += h }

    private fun layout(t: CharSequence, p: TextPaint, w: Float, align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL) = StaticLayout.Builder.obtain(t, 0, t.length, p, w.toInt().coerceAtLeast(10)).setAlignment(align).setLineSpacing(1.5f, 1f).setIncludePad(false).build()
    fun text(t: String, p: TextPaint = body, x: Float = left, w: Float = right - x, after: Float = 4f) {
        if (t.isBlank()) return
        val l = layout(t, p, w)
        for (i in 0 until l.lineCount) { val h = (l.getLineBottom(i) - l.getLineTop(i)).toFloat(); need(h); canvas.drawText(t, l.getLineStart(i), l.getLineVisibleEnd(i), x, y - l.getLineTop(i) + l.getLineBaseline(i), p); y += h }
        y += after
    }
    fun heading(t: String) { need(70f); y += 12f; text(t, head, after = 3f); canvas.drawLine(left, y, right, y, line); y += 8f }

    /** Cells wrap; the first row repeats at the top of a new page. */
    fun table(columns: List<Float>, header: List<String>, rows: List<List<String>>, strongColumn: Int = -1) {
        val total = columns.sum(); val w = columns.map { it / total * width }
        fun draw(cells: List<String>, p: TextPaint, rule: Boolean) {
            val ls = cells.mapIndexed { i, c -> layout(c, if (i == strongColumn && p !== small) strong else p, w[i] - 8f) }; val h = ls.maxOf { it.height } + 8f
            if (y + h > bottom) { newPage(); if (p !== small) draw(header, small, true) }
            var x = left; ls.forEachIndexed { i, l -> canvas.save(); canvas.translate(x, y + 4f); l.draw(canvas); canvas.restore(); x += w[i] }; y += h
            if (rule) canvas.drawLine(left, y, right, y, line)
        }
        need(44f); draw(header, small, true); rows.forEach { draw(it, body, true) }; y += 6f
    }

    fun chart(name: String, s: Series) {
        val pts = s.points; if (pts.size < 2) return
        need(150f); text(name + (s.unit?.let { " (${io.github.arnavdugad.healthvault.core.lab.Units.shown(it)})" } ?: ""), strong, after = 4f)
        val r = RectF(left + 34f, y, right - 8f, y + 96f)
        val values = pts.map { it.value } + pts.mapNotNull { it.low } + pts.mapNotNull { it.high }
        var lo = values.min(); var hi = values.max(); val pad = ((hi - lo) * 0.14).coerceAtLeast(hi * 0.02 + 1e-6); lo -= pad; hi += pad
        val t0 = pts.first().point.date.toEpochDay(); val span = (pts.last().point.date.toEpochDay() - t0).coerceAtLeast(1)
        fun px(i: Int) = r.left + (pts[i].point.date.toEpochDay() - t0).toFloat() / span * r.width()
        fun py(v: Double) = r.bottom - ((v - lo) / (hi - lo)).toFloat() * r.height()
        val band = Paint().apply { color = 0x1F0B6B5F }
        pts.forEachIndexed { i, p -> if (p.low != null || p.high != null) { val a = if (i == 0) r.left else (px(i - 1) + px(i)) / 2; val b = if (i == pts.lastIndex) r.right else (px(i) + px(i + 1)) / 2; canvas.drawRect(a, py(p.high ?: hi), b, py(p.low ?: lo), band) } }
        for (v in listOf(lo + pad, hi - pad)) { canvas.drawLine(r.left, py(v), r.right, py(v), line); val t = Format.number(v); canvas.drawText(t, r.left - small.measureText(t) - 5f, py(v) + 3f, small) }
        val path = Path(); pts.forEachIndexed { i, p -> if (i == 0) path.moveTo(px(i), py(p.value)) else path.lineTo(px(i), py(p.value)) }
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.6f; color = TEAL; strokeJoin = Paint.Join.ROUND })
        pts.forEachIndexed { i, p -> canvas.drawCircle(px(i), py(p.value), 2.6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TEAL }) }
        val a = Format.date(pts.first().point.date); val b = Format.date(pts.last().point.date); canvas.drawText(a, r.left, r.bottom + 12f, small); canvas.drawText(b, r.right - small.measureText(b), r.bottom + 12f, small)
        y = r.bottom + 26f
    }

    fun write(out: OutputStream) { finishPage(); try { doc.writeTo(out) } finally { doc.close() } }
    fun abandon() { finishPage(); doc.close() }

    companion object { const val INK = 0xFF14211F.toInt(); const val SOFT = 0xFF5B6B68.toInt(); const val TEAL = 0xFF0B6B5F.toInt(); const val RULE = 0xFFD9E2E0.toInt() }
}

/** Pictures of the first pages of a PDF this app has just written. Files from outside go to the isolated reader instead. */
fun preview(f: java.io.File, pages: Int, width: Int): List<androidx.compose.ui.graphics.ImageBitmap> = android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> android.graphics.pdf.PdfRenderer(fd).use { r ->
    (0 until minOf(pages, r.pageCount)).map { i -> r.openPage(i).use { p -> val b = android.graphics.Bitmap.createBitmap(width, width * p.height / p.width, android.graphics.Bitmap.Config.ARGB_8888); b.eraseColor(android.graphics.Color.WHITE); p.render(b, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); b.asImageBitmap() } } } }
