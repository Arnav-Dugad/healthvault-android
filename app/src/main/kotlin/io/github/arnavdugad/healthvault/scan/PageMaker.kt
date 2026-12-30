package io.github.arnavdugad.healthvault.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import io.github.arnavdugad.healthvault.core.scan.Enhance
import io.github.arnavdugad.healthvault.core.scan.Quad
import io.github.arnavdugad.healthvault.core.scan.QuadDetector
import io.github.arnavdugad.healthvault.core.scan.ScanFilter
import io.github.arnavdugad.healthvault.data.repo.ScannedPage
import io.github.arnavdugad.healthvault.data.vault.FileVault
import io.github.arnavdugad.healthvault.data.vault.Stored
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import javax.inject.Inject

/** One photographed page and what was decided about it. The photo itself is never changed. */
data class Shot(val original: Stored, val quad: Quad, val turn: Int = 0, val filter: ScanFilter = ScanFilter.CLEAN, val preview: Bitmap? = null) { val id get() = original.name }

/** From photo to page: cut out, straighten, even out the light. */
class PageMaker @Inject constructor(private val vault: FileVault) {
    suspend fun keep(jpeg: ByteArray): Shot = withContext(Dispatchers.Default) { val small = decode(jpeg, 900); val stored = withContext(Dispatchers.IO) { vault.put { it.write(jpeg) } }; Shot(stored, find(small)?.takeIf { it.area() > 0.1f } ?: Quad.FULL) }
    fun drop(s: Shot) = vault.delete(s.original.name)
    suspend fun photo(s: Shot, side: Int): Bitmap = withContext(Dispatchers.Default) { decode(vault.open(s.original.name).use { it.readBytes() }, side) }

    private fun decode(b: ByteArray, side: Int): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(b))) { d, i, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; val k = side.toFloat() / maxOf(i.size.width, i.size.height); if (k < 1) d.setTargetSize((i.size.width * k).toInt(), (i.size.height * k).toInt()) }.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }

    private fun find(b: Bitmap): Quad? { val k = 320f / maxOf(b.width, b.height); val w = (b.width * k).toInt(); val h = (b.height * k).toInt(); val s = Bitmap.createScaledBitmap(b, w, h, true); val px = IntArray(w * h); s.getPixels(px, 0, w, 0, 0, w, h)
        return QuadDetector.detect(ByteArray(w * h) { val p = px[it]; (((p shr 16 and 255) * 77 + (p shr 8 and 255) * 150 + (p and 255) * 29) shr 8).toByte() }, w, h) }

    /** [side] limits the longer edge of the result. 2300 is about 200 dots per inch on A4, enough to read small print. */
    suspend fun render(s: Shot, side: Int): Bitmap = withContext(Dispatchers.Default) {
        val src = photo(s, if (side > 1500) 3600 else side * 3 / 2); val q = s.quad.points.map { it.x * src.width to it.y * src.height }
        fun len(a: Int, b: Int) = kotlin.math.hypot(q[a].first - q[b].first, q[a].second - q[b].second)
        val w0 = maxOf(len(0, 1), len(3, 2)); val h0 = maxOf(len(0, 3), len(1, 2)); val k = minOf(1f, side / maxOf(w0, h0)); val w = (w0 * k).toInt().coerceAtLeast(16); val h = (h0 * k).toInt().coerceAtLeast(16)
        val flat = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val m = Matrix().apply { setPolyToPoly(q.flatMap { listOf(it.first, it.second) }.toFloatArray(), 0, floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat()), 0, 4) }
        Canvas(flat).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)); src.recycle()
        if (s.filter != ScanFilter.ORIGINAL) { val px = IntArray(w * h); flat.getPixels(px, 0, w, 0, 0, w, h); Enhance.apply(px, w, h, s.filter); flat.setPixels(px, 0, w, 0, 0, w, h) }
        if (s.turn % 360 == 0) flat else Bitmap.createBitmap(flat, 0, 0, w, h, Matrix().apply { postRotate(s.turn.toFloat()) }, true)
    }
    suspend fun finish(s: Shot): ScannedPage { val b = render(s, 2300); return withContext(Dispatchers.IO) { ScannedPage(s.original, vault.put { b.compress(Bitmap.CompressFormat.JPEG, if (s.filter == ScanFilter.INK) 78 else 86, it) }) }.also { b.recycle() } }
}
