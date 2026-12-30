package io.github.arnavdugad.healthvault.core.scan

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class Pt(val x: Float, val y: Float) { fun dist(o: Pt) = hypot(x - o.x, y - o.y) }

/** Corners from the top left, clockwise. Values are fractions of the image, so they fit any resolution. */
data class Quad(val tl: Pt, val tr: Pt, val br: Pt, val bl: Pt, val score: Float = 1f) {
    val points get() = listOf(tl, tr, br, bl)
    fun distance(o: Quad) = points.zip(o.points).maxOf { (a, b) -> a.dist(b) }
    fun lerp(o: Quad, t: Float) = points.zip(o.points).map { (a, b) -> Pt(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t) }.let { Quad(it[0], it[1], it[2], it[3], o.score) }
    fun isConvex(): Boolean { val p = points; var s = 0; for (i in 0..3) { val a = p[i]; val b = p[(i + 1) % 4]; val c = p[(i + 2) % 4]; val z = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x); s += if (z > 0) 1 else -1 }; return abs(s) == 4 }
    fun area(): Float { val p = points; var a = 0f; for (i in 0..3) { val q = p[(i + 1) % 4]; a += p[i].x * q.y - q.x * p[i].y }; return abs(a) / 2 }
    companion object {
        val FULL = Quad(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f), Pt(0f, 1f), 0f)
        fun inset(d: Float) = Quad(Pt(d, d), Pt(1 - d, d), Pt(1 - d, 1 - d), Pt(d, 1 - d), 0f)
    }
}

/** Finds a sheet of paper in a small grey picture: edges, then straight lines, then the best four of them. */
object QuadDetector {
    private class L(val rho: Double, val theta: Double, val votes: Int)

    fun detect(gray: ByteArray, w: Int, h: Int): Quad? {
        if (w < 32 || h < 32 || gray.size < w * h) return null
        val g = blur(blur(FloatArray(w * h) { (gray[it].toInt() and 0xff).toFloat() }, w, h), w, h)
        val mag = FloatArray(w * h); val dir = FloatArray(w * h)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val gx = g[i - w + 1] + 2 * g[i + 1] + g[i + w + 1] - g[i - w - 1] - 2 * g[i - 1] - g[i + w - 1]
            val gy = g[i + w - 1] + 2 * g[i + w] + g[i + w + 1] - g[i - w - 1] - 2 * g[i - w] - g[i - w + 1]
            mag[i] = hypot(gx, gy); dir[i] = atan2(gy, gx)
        }
        val sample = mag.filterIndexed { i, _ -> i % 7 == 0 }.sorted()
        val threshold = max(sample[(sample.size * 0.90).toInt()], 14f)
        val edge = BooleanArray(w * h)
        for (y in 2 until h - 2) for (x in 2 until w - 2) {
            val i = y * w + x; val m = mag[i]
            if (m < threshold) continue
            // Keep only the ridge of each edge.
            val dx = cos(dir[i]).roundToInt(); val dy = sin(dir[i]).roundToInt()
            if (m >= mag[i + dy * w + dx] && m >= mag[i - dy * w - dx]) edge[i] = true
        }
        val diag = sqrt((w * w + h * h).toDouble()); val bins = 180; val rhos = (2 * diag).toInt() + 1
        val acc = IntArray(bins * rhos)
        val cs = DoubleArray(bins) { cos(it * PI / bins) }; val sn = DoubleArray(bins) { sin(it * PI / bins) }
        for (y in 2 until h - 2) for (x in 2 until w - 2) {
            val i = y * w + x; if (!edge[i]) continue
            var t = Math.toDegrees(dir[i].toDouble()); if (t < 0) t += 180.0
            val c = t.roundToInt()
            for (d in -5..5) { val b = (c + d + 180) % 180; acc[b * rhos + (x * cs[b] + y * sn[b] + diag).roundToInt().coerceIn(0, rhos - 1)]++ }
        }
        val need = (min(w, h) * 0.16).toInt()
        val lines = ArrayList<L>()
        val order = acc.indices.filter { acc[it] >= need }.sortedByDescending { acc[it] }
        for (i in order) {
            val t = (i / rhos) * PI / bins; val r = i % rhos - diag
            if (lines.any { o -> near(o, r, t, w, h) }) continue
            lines += L(r, t, acc[i]); if (lines.size >= 24) break
        }
        fun vertical(l: L) = abs(cos(l.theta)) > 0.71
        val v = lines.filter(::vertical).take(9); val hz = lines.filterNot(::vertical).take(9)
        var best: Quad? = null; var bestScore = 0f
        for (a in v.indices) for (b in a + 1 until v.size) for (c in hz.indices) for (d in c + 1 until hz.size) {
            val p = listOf(cross(v[a], hz[c]), cross(v[a], hz[d]), cross(v[b], hz[c]), cross(v[b], hz[d]))
            if (p.any { it == null }) continue
            val q = order(p.map { it!! }) ?: continue
            if (q.points.any { it.x < -w * 0.04f || it.y < -h * 0.04f || it.x > w * 1.04f || it.y > h * 1.04f }) continue
            val n = Quad(Pt(q.tl.x / w, q.tl.y / h), Pt(q.tr.x / w, q.tr.y / h), Pt(q.br.x / w, q.br.y / h), Pt(q.bl.x / w, q.bl.y / h))
            val area = n.area(); if (area < 0.05f || !n.isConvex()) continue
            val top = q.tl.dist(q.tr); val bottom = q.bl.dist(q.br); val left = q.tl.dist(q.bl); val right = q.tr.dist(q.br)
            if (min(top, bottom) / max(top, bottom) < 0.45f || min(left, right) / max(left, right) < 0.45f) continue
            // Paper is lighter than what it lies on, all the way round. Dark sheets on light ground count a little less.
            val s = listOf(q.tl to q.tr, q.tr to q.br, q.br to q.bl, q.bl to q.tl).map { (f, t) -> support(edge, dir, w, h, f, t) }
            fun rate(x: List<Float>) = x.min() * 0.5f + x.average().toFloat() * 0.5f
            val score = max(rate(s.map { it.first }), rate(s.map { it.second }) * 0.8f) * (0.62f + 0.38f * sqrt(area))
            if (score > bestScore) { val even = score * evenness(g, w, h, q); if (even > bestScore) { bestScore = even; best = n.copy(score = even) } }
        }
        return best?.takeIf { bestScore > 0.34f }?.let { q -> val c = q.points.map { Pt(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) }; Quad(c[0], c[1], c[2], c[3], bestScore) }
    }

    private fun near(o: L, r: Double, t: Double, w: Int, h: Int): Boolean {
        var dt = abs(o.theta - t); var rr = r
        if (dt > PI / 2) { dt = PI - dt; rr = -r }
        return dt < 0.14 && abs(o.rho - rr) < min(w, h) * 0.05
    }
    private fun cross(a: L, b: L): Pt? {
        val d = cos(a.theta) * sin(b.theta) - sin(a.theta) * cos(b.theta); if (abs(d) < 0.3) return null
        return Pt(((a.rho * sin(b.theta) - b.rho * sin(a.theta)) / d).toFloat(), ((b.rho * cos(a.theta) - a.rho * cos(b.theta)) / d).toFloat())
    }
    fun order(p: List<Pt>): Quad? {
        if (p.size != 4) return null
        val tl = p.minBy { it.x + it.y }; val br = p.maxBy { it.x + it.y }; val rest = p.filter { it !== tl && it !== br }
        if (rest.size != 2) return null
        val tr = rest.maxBy { it.x - it.y }; val bl = rest.first { it !== tr }
        return Quad(tl, tr, br, bl)
    }
    /** 1 for one evenly lit sheet, less when parts of the inside are much darker than the rest. Print covers only a little. */
    private fun evenness(g: FloatArray, w: Int, h: Int, q: Quad): Float {
        val v = FloatArray(196); var n = 0
        for (i in 0..13) for (j in 0..13) { val s = (i + 0.5f) / 14; val t = (j + 0.5f) / 14
            val x = (q.tl.x * (1 - s) + q.tr.x * s) * (1 - t) + (q.bl.x * (1 - s) + q.br.x * s) * t; val y = (q.tl.y * (1 - s) + q.tr.y * s) * (1 - t) + (q.bl.y * (1 - s) + q.br.y * s) * t
            v[n++] = g[y.toInt().coerceIn(0, h - 1) * w + x.toInt().coerceIn(0, w - 1)] }
        v.sort(); val bright = v[156]; return 1f - 0.9f * (v.count { it < bright * 0.62f } / 196f - 0.12f).coerceAtLeast(0f)
    }
    /** How much of the side a-b lies on an edge: with the lighter part inside, and with the darker part inside. */
    private fun support(edge: BooleanArray, dir: FloatArray, w: Int, h: Int, a: Pt, b: Pt): Pair<Float, Float> {
        val n = max(8, (a.dist(b) / 2).toInt()); var hit = 0; var dark = 0; var seen = 0; val len = a.dist(b).coerceAtLeast(1f); val nx = -(b.y - a.y) / len; val ny = (b.x - a.x) / len
        for (i in 0..n) {
            val x = (a.x + (b.x - a.x) * i / n).roundToInt(); val y = (a.y + (b.y - a.y) * i / n).roundToInt()
            if (x !in 3 until w - 3 || y !in 3 until h - 3) continue
            seen++; var f = false; var g = false
            for (dy in -2..2) for (dx in -2..2) { val i2 = (y + dy) * w + x + dx; if (edge[i2]) { val d = cos(dir[i2]) * nx + sin(dir[i2]) * ny; if (d > 0.8f) f = true else if (d < -0.8f) g = true } }
            if (f) hit++; if (g) dark++
        }
        return if (seen < n / 3) 0f to 0f else hit.toFloat() / seen to dark.toFloat() / seen
    }
    private fun blur(s: FloatArray, w: Int, h: Int): FloatArray {
        val t = s.copyOf(); val o = s.copyOf()
        for (y in 0 until h) for (x in 1 until w - 1) { val i = y * w + x; t[i] = (s[i - 1] + 2 * s[i] + s[i + 1]) / 4 }
        for (y in 1 until h - 1) for (x in 0 until w) { val i = y * w + x; o[i] = (t[i - w] + 2 * t[i] + t[i + w]) / 4 }
        return o
    }
}
