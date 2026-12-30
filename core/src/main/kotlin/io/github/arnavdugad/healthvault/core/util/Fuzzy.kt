package io.github.arnavdugad.healthvault.core.util

import kotlin.math.max
import kotlin.math.min

object Fuzzy {
    /** Optimal string alignment distance: insert, delete, replace and swap of neighbours each cost one. */
    fun distance(a: String, b: String): Int {
        if (a == b) return 0
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = min(min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = min(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }

    fun similarity(a: String, b: String): Double = if (a.isEmpty() && b.isEmpty()) 1.0 else 1.0 - distance(a, b).toDouble() / max(a.length, b.length)

    /** How well two person names agree, ignoring titles, order and initials. */
    fun nameSimilarity(a: String, b: String): Double {
        val x = nameTokens(a); val y = nameTokens(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        val (small, large) = if (x.size <= y.size) x to y else y to x
        val left = large.toMutableList()
        var sum = 0.0
        for (t in small) {
            val best = left.maxByOrNull { score(t, it) } ?: break
            sum += score(t, best); left.remove(best)
        }
        // A lone first name is a weaker match than a full name.
        val coverage = small.size.toDouble() / large.size
        return sum / small.size * (0.8 + 0.2 * coverage)
    }

    private fun score(a: String, b: String) = if ((a.length == 1 || b.length == 1) && a[0] == b[0]) 0.8 else similarity(a, b).let { if (it < 0.7) 0.0 else it }

    private val TITLES = setOf("mr", "mrs", "ms", "miss", "dr", "master", "baby", "smt", "shri", "sri", "kumari", "km", "mstr", "prof", "of")
    fun nameTokens(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{M} ]"), " ").split(' ').filter { it.isNotBlank() && it !in TITLES }
}
