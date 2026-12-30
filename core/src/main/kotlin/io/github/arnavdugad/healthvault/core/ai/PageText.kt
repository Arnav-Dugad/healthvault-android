package io.github.arnavdugad.healthvault.core.ai

import io.github.arnavdugad.healthvault.core.lab.Line
import io.github.arnavdugad.healthvault.core.lab.PageLayout
import io.github.arnavdugad.healthvault.core.lab.Units

/** Turns a page into plain lines for the model, with | where the page has a gap between columns. */
object PageText {
    fun of(line: Line): String = buildString { line.words.forEachIndexed { i, w -> if (i > 0) append(if (w.x0 - line.words[i - 1].x1 > line.h * 1.1f) " | " else " "); append(w.text) } }
    fun of(page: PageLayout, max: Int = 8000): String = page.lines().joinToString("\n") { of(it) }.take(max)

    /** Pages that can hold a table of results. Covers, explanations and advice pages are not worth the model's time. */
    fun hasResults(page: PageLayout): Boolean { val l = page.lines(); return l.count { x -> x.words.any { w -> w.text.any(Char::isDigit) } && x.words.any { w -> Units.canonical(w.text) != null } } >= 2 || l.any { HEAD.containsMatchIn(it.text) } }
    private val HEAD = Regex("(investigation|test|parameter).{0,40}(result|value|observed)", RegexOption.IGNORE_CASE)
}
