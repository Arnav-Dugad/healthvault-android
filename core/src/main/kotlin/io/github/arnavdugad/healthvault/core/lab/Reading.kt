package io.github.arnavdugad.healthvault.core.lab

/** Brings together the text a PDF carries and the text seen on a picture of the same page. */
object Reading {
    /**
     * Whether a page's own text should be checked against its picture: when there is hardly any, when it stands on the first page,
     * where names are often drawn, or when it holds no table of results. Scanners add hidden text of their own, and that can be poor.
     */
    fun doubtful(own: PageLayout?, number: Int) = own == null || number == 0 || own.words.size < 40 || own.words.count { Units.canonical(it.text) != null } < 3

    fun combine(own: PageLayout?, seen: PageLayout): PageLayout {
        if (own == null || own.words.isEmpty()) return seen
        if (seen.words.isEmpty()) return own
        // Hidden text that does not say what the page shows is thrown away as a whole.
        if (agreement(own, seen).let { it != null && it < TRUST }) return seen
        val k = own.width / seen.width
        val more = seen.words.map { it.copy(x0 = it.x0 * k, y0 = it.y0 * k, x1 = it.x1 * k, y1 = it.y1 * k) }.filter { w -> own.words.none { o -> w.x0 < o.x1 && w.x1 > o.x0 && w.y0 < o.y1 && w.y1 > o.y0 } }
        return own.copy(words = own.words + more)
    }

    /** The share of a page's own longer words that can also be seen on it. Null when there are too few to tell. */
    fun agreement(own: PageLayout, seen: PageLayout): Double? {
        val a = own.words.mapNotNull { token(it.text) }; if (a.size < 8) return null
        val b = seen.words.mapNotNull { token(it.text) }.toSet(); val run = seen.words.joinToString("") { token(it.text, 1).orEmpty() }
        return a.count { it in b || it in run }.toDouble() / a.size
    }
    private fun token(s: String, min: Int = 4) = s.lowercase().filter(Char::isLetterOrDigit).takeIf { it.length >= min }
    private const val TRUST = 0.8
}
