package io.github.arnavdugad.healthvault.core.lab

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** One recognised word and where it stood on the page. */
@Serializable
data class Word(val text: String, val x0: Float, val y0: Float, val x1: Float, val y1: Float, val conf: Float = 1f) {
    val h get() = y1 - y0
    val cx get() = (x0 + x1) / 2
    val cy get() = (y0 + y1) / 2
}

@Serializable
data class Box(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
    operator fun plus(o: Box) = Box(min(x0, o.x0), min(y0, o.y0), max(x1, o.x1), max(y1, o.y1))
}

data class Line(val words: List<Word>) {
    val text = words.joinToString(" ") { it.text }
    val y0 = words.minOf { it.y0 }
    val y1 = words.maxOf { it.y1 }
    val cy = words.map { it.cy }.average().toFloat()
    val h = words.map { it.h }.sorted()[words.size / 2]
    val x0 = words.first().x0
    val x1 = words.last().x1
}

@Serializable
data class PageLayout(val width: Float, val height: Float, val words: List<Word>) {
    /** Words grouped into visual lines, top to bottom, each left to right. */
    fun lines(): List<Line> {
        val all = words.filter { it.text.isNotBlank() }; if (all.isEmpty()) return emptyList()
        // A dash is only as tall as its stroke. Such marks join the line they stand in once the lines are known.
        val usual = all.filter { w -> w.text.any(Char::isLetterOrDigit) }.map { it.h }.sorted().let { if (it.isEmpty()) 0f else it[it.size / 2] }
        val (marks, solid) = all.partition { w -> w.h < usual * 0.5f && w.text.none(Char::isLetterOrDigit) }
        val open = ArrayList<MutableList<Word>>()
        val centres = ArrayList<Float>()
        for (w in solid.sortedBy { it.cy }) {
            var best = -1; var bestD = Float.MAX_VALUE
            for (i in max(0, open.size - 6) until open.size) {
                val d = abs(centres[i] - w.cy)
                val ref = min(open[i].last().h, w.h)
                if (d < ref * 0.55f && d < bestD) { best = i; bestD = d }
            }
            if (best < 0) { open += mutableListOf(w); centres += w.cy }
            else { open[best] += w; centres[best] = open[best].map { it.cy }.average().toFloat() }
        }
        val spans = open.map { l -> l.minOf { it.y0 } to l.maxOf { it.y1 } }
        for (w in marks) {
            val i = spans.indices.filter { w.cy >= spans[it].first - 1 && w.cy <= spans[it].second + 1 }.minByOrNull { abs(centres[it] - w.cy) }
            if (i == null) open += mutableListOf(w) else open[i] += w.copy(y0 = spans[i].first, y1 = spans[i].second)
        }
        return open.map { Line(it.sortedBy(Word::x0)) }.sortedBy { it.cy }
    }

    fun text(): String = lines().joinToString("\n") { it.text }

    /** Undoes a slight tilt of a photographed page so that table rows line up again. */
    fun deskewed(degrees: Float): PageLayout {
        if (abs(degrees) < 0.3f) return this
        val a = Math.toRadians(-degrees.toDouble()); val c = cos(a).toFloat(); val s = sin(a).toFloat()
        val ox = width / 2; val oy = height / 2
        return copy(words = words.map { w ->
            val x = w.cx - ox; val y = w.cy - oy
            val nx = x * c - y * s + ox; val ny = x * s + y * c + oy
            val hw = (w.x1 - w.x0) / 2; val hh = w.h / 2
            w.copy(x0 = nx - hw, x1 = nx + hw, y0 = ny - hh, y1 = ny + hh)
        })
    }
}
