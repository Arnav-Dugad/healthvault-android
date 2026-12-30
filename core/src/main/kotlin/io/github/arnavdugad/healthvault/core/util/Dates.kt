package io.github.arnavdugad.healthvault.core.util

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Reads the date spellings found on Indian reports. Numeric dates are day first. */
object Dates {
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val NUMERIC = Regex("(?<!\\d)(\\d{1,2})\\s?([/.-])\\s?(\\d{1,2})\\s?\\2\\s?(\\d{4}|\\d{2})(?!\\d)")
    private val ISO = Regex("(?<!\\d)(\\d{4})-(\\d{1,2})-(\\d{1,2})(?!\\d)")
    private val NAMED = Regex("(?<!\\d)(\\d{1,2})(?:st|nd|rd|th)?[\\s/.,-]*(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*[\\s/.,'-]*(\\d{4}|\\d{2})(?!\\d)", RegexOption.IGNORE_CASE)
    private val NAMED_US = Regex("\\b(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\s+(\\d{1,2})(?:st|nd|rd|th)?,?\\s+(\\d{4})(?!\\d)", RegexOption.IGNORE_CASE)

    fun findAll(text: String): List<Pair<IntRange, LocalDate>> {
        val out = ArrayList<Pair<IntRange, LocalDate>>()
        ISO.findAll(text).forEach { m -> of(m.groupValues[1], m.groupValues[2].toInt(), m.groupValues[3].toInt())?.let { out += m.range to it } }
        NUMERIC.findAll(text).forEach { m ->
            val a = m.groupValues[1].toInt(); val b = m.groupValues[3].toInt()
            // Day first, unless that is impossible (12/29/2026 is only valid the other way round).
            (of(m.groupValues[4], b, a) ?: of(m.groupValues[4], a, b))?.let { out += m.range to it }
        }
        NAMED.findAll(text).forEach { m -> of(m.groupValues[3], MONTHS.indexOf(m.groupValues[2].lowercase()) + 1, m.groupValues[1].toInt())?.let { out += m.range to it } }
        NAMED_US.findAll(text).forEach { m -> of(m.groupValues[3], MONTHS.indexOf(m.groupValues[1].lowercase()) + 1, m.groupValues[2].toInt())?.let { out += m.range to it } }
        return out.sortedBy { it.first.first }
    }

    fun first(text: String): LocalDate? = findAll(text).firstOrNull()?.second

    private fun of(year: String, month: Int, day: Int): LocalDate? {
        val y = year.toInt().let { if (year.length <= 2) (if (it > 69) 1900 else 2000) + it else it }
        return if (y in 1900..2100) runCatching { LocalDate.of(y, month, day) }.getOrNull() else null
    }

    fun month(name: String): Int? = MONTHS.indexOfFirst { name.length >= 3 && name.lowercase().startsWith(it) && FULL[MONTHS.indexOf(it)].startsWith(name.lowercase().let { n -> if (n == "sept") "sep" else n }) }.takeIf { it >= 0 }?.plus(1)
    private val FULL = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")

    fun format(d: LocalDate, pattern: String = "dd/MM/yyyy", locale: Locale = Locale.ENGLISH): String = d.format(DateTimeFormatter.ofPattern(pattern, locale))
}
