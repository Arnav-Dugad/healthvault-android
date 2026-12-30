package io.github.arnavdugad.healthvault.core.scan

import kotlin.math.max
import kotlin.math.min

enum class ScanFilter { ORIGINAL, CLEAN, GRAY, INK }

/** Works on ARGB pixels in place. The untouched photo is always stored next to the result. */
object Enhance {
    fun apply(px: IntArray, w: Int, h: Int, filter: ScanFilter) {
        if (filter == ScanFilter.ORIGINAL) return
        // The paper is the brightest thing in every neighbourhood. Dividing by it takes shadows and yellow light away.
        val b = max(16, max(w, h) / 48); val gw = (w + b - 1) / b; val gh = (h + b - 1) / b
        val bg = Array(3) { FloatArray(gw * gh) }
        val hist = Array(3) { IntArray(256) }
        for (gy in 0 until gh) for (gx in 0 until gw) {
            hist.forEach { it.fill(0) }; var n = 0
            for (y in gy * b until min(h, gy * b + b) step 2) for (x in gx * b until min(w, gx * b + b) step 2) { val p = px[y * w + x]; hist[0][p shr 16 and 255]++; hist[1][p shr 8 and 255]++; hist[2][p and 255]++; n++ }
            for (c in 0..2) { var left = n / 12; var v = 255; while (v > 0) { left -= hist[c][v]; if (left < 0) break; v-- }; bg[c][gy * gw + gx] = v.toFloat() }
        }
        for (c in 0..2) bg[c] = smooth(widen(bg[c], gw, gh), gw, gh)
        for (y in 0 until h) {
            val fy = ((y - b / 2f) / b).coerceIn(0f, gh - 1f); val y0 = fy.toInt(); val y1 = min(gh - 1, y0 + 1); val ty = fy - y0
            for (x in 0 until w) {
                val fx = ((x - b / 2f) / b).coerceIn(0f, gw - 1f); val x0 = fx.toInt(); val x1 = min(gw - 1, x0 + 1); val tx = fx - x0
                val i = y * w + x; val p = px[i]; var out = 0
                for (c in 0..2) {
                    val m = bg[c]
                    val base = (m[y0 * gw + x0] * (1 - tx) + m[y0 * gw + x1] * tx) * (1 - ty) + (m[y1 * gw + x0] * (1 - tx) + m[y1 * gw + x1] * tx) * ty
                    val v = (p shr (16 - 8 * c) and 255) / max(base, 40f)
                    out = out shl 8 or (curve(v) * 255f + 0.5f).toInt().coerceIn(0, 255)
                }
                if (filter != ScanFilter.CLEAN) {
                    var l = ((out shr 16 and 255) * 77 + (out shr 8 and 255) * 150 + (out and 255) * 29) shr 8
                    if (filter == ScanFilter.INK) l = ((l - 150) * 4).coerceIn(0, 255)
                    out = l * 0x010101
                }
                px[i] = out or (0xff shl 24)
            }
        }
    }

    private fun curve(v: Float): Float { val t = ((v - 0.12f) / 0.80f).coerceIn(0f, 1f); return t * t * (3 - 2 * t) * 0.45f + t * 0.55f }

    /** A block full of text or a dark logo borrows the paper colour of its neighbours. */
    private fun widen(s: FloatArray, w: Int, h: Int) = FloatArray(s.size) { i -> val x = i % w; val y = i / w; var m = 0f; for (yy in max(0, y - 1)..min(h - 1, y + 1)) for (xx in max(0, x - 1)..min(w - 1, x + 1)) m = max(m, s[yy * w + xx]); m }
    private fun smooth(s: FloatArray, w: Int, h: Int) = FloatArray(s.size) { i -> val x = i % w; val y = i / w; var a = 0f; var n = 0; for (yy in max(0, y - 1)..min(h - 1, y + 1)) for (xx in max(0, x - 1)..min(w - 1, x + 1)) { a += s[yy * w + xx]; n++ }; a / n }

    /** Difference hash of a 9 × 8 grey thumbnail. Near-identical pages differ in only a few bits. */
    fun dHash(gray9x8: IntArray): Long { var h = 0L; for (y in 0..7) for (x in 0..7) h = h shl 1 or if (gray9x8[y * 9 + x] > gray9x8[y * 9 + x + 1]) 1L else 0L; return h }
    fun hamming(a: Long, b: Long) = java.lang.Long.bitCount(a xor b)
}
