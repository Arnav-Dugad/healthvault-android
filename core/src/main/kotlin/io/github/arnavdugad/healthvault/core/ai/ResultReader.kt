package io.github.arnavdugad.healthvault.core.ai

import io.github.arnavdugad.healthvault.core.lab.*
import io.github.arnavdugad.healthvault.core.util.Fuzzy

/**
 * Lets the language model read a page of results and brings its answer together with [LabParser].
 * The two make different mistakes: the parser loses rows it does not recognise, the model may pick the wrong column.
 * Nothing the model writes is believed until it has been found on the page.
 */
object ResultReader {
    data class Row(val name: String, val value: String, val unit: String, val range: String)

    const val PROMPT = """You read laboratory reports exactly. The page is given as text, line by line, with | between columns.
Write one line for every measured result printed on the page: test name|value|unit|reference range
Copy character by character. Repair a unit only where text recognition clearly damaged it: 1043/uL is 10^3/uL, 96 or o as the unit of a percentage is %, pg/dL for iron is µg/dL. Leave a field empty when the page does not print it.
When a page shows several dates or earlier results side by side, take the newest result only.
Skip headings, methods, explanations, risk tables and dates. Never invent a value. Finish with END."""

    fun ask(page: PageLayout) = "PAGE:\n" + PageText.of(page)

    /** Takes what can be used. A line that is not a result is skipped, however the model came to write it. */
    fun parse(out: String): List<Row> = out.lineSequence().takeWhile { it.trim() != "END" }.map { it.trim().trim('|', ' ', '-', '*') to it }.filter { it.first.contains('|') }.mapNotNull { (_, raw) ->
        val c = raw.trim().trimStart('-', '*', ' ').split('|').map { it.trim() }; val v = c.getOrElse(1) { "" }
        Row(c[0], v, c.getOrElse(2) { "" }, c.drop(3).joinToString(" ").trim()).takeIf { it.name.count(Char::isLetter) >= 1 && v.isNotEmpty() && v.length <= 40 && !it.name.equals("test name", true) }
    }.distinct().take(80).toList()

    private class Spot(val line: Line, val box: Box)

    fun merge(rules: List<LabFinding>, rows: List<Row>, page: PageLayout, number: Int, registry: AnalyteRegistry = AnalyteRegistry.default, sex: Sex? = null): List<LabFinding> {
        val lines = page.lines(); val here = rules.filter { it.page == number }; val out = LinkedHashMap<Int, LabFinding>(); rules.forEachIndexed { i, f -> out[i] = f }
        val used = HashSet<Int>(); val added = ArrayList<LabFinding>(); val exact = page.words.isNotEmpty() && page.words.all { it.conf >= 1f }
        for (r in rows) {
            val spot = place(r, lines) ?: continue; val value = LabParser.read(r.value) ?: continue
            fun over(b: Box) = b.y0 < spot.line.y1 - spot.line.h * 0.3f && b.y1 > spot.line.y0 + spot.line.h * 0.3f
            val specimen = here.minByOrNull { kotlin.math.abs(it.box.y0 - spot.line.y0) }?.specimen ?: rules.lastOrNull { it.page < number }?.specimen ?: Specimen.BLOOD
            val m = registry.match(r.name, specimen) ?: registry.match(r.name, if (specimen == Specimen.BLOOD) Specimen.URINE else Specimen.BLOOD)?.takeIf { it.score >= 0.97 }
            val i = rules.indices.firstOrNull { rules[it].page == number && it !in used && over(rules[it].box) } ?: rules.indices.firstOrNull { rules[it].page == number && it !in used && m != null && rules[it].analyte == m.analyte }
            if (i != null) { used += i; out[i] = join(out.getValue(i), r, value, m, lines, spot, exact, sex) }
            else if (rules.none { it.analyte != null && it.analyte == m?.analyte && it.value == value.number } && here.none { over(it.box) }) fresh(r, value, m, specimen, lines, spot, number, rules, sex)?.let { added += it }
        }
        return (out.values + added.distinctBy { (it.analyte?.code ?: it.printedName) + it.valueText }).sortedWith(compareBy({ it.page }, { it.box.y0 }))
    }

    private fun join(f: LabFinding, r: Row, v: LabParser.Read, m: AnalyteMatch?, lines: List<Line>, spot: Spot, exact: Boolean, sex: Sex?): LabFinding {
        val same = if (f.value != null) v.number == f.value else plain(v.text) == plain(f.valueText)
        if (!same) {
            // Text taken from the file itself, read from its own column with a unit and a range that fit: here the parser knows better.
            if (exact && f.analyte != null && f.range?.hasBounds == true && Units.canonical(f.unit) in f.analyte.units) return f
            return f.copy(confidence = f.confidence * 0.6, warnings = f.warnings + LabWarning.AI_DIFFERS)
        }
        var x = if (exact) f.copy(warnings = f.warnings - LabWarning.DECIMAL_CHECK) else f
        if (x.analyte == null && m != null && m.score >= 0.97) x = x.copy(analyte = m.analyte)
        else if (m != null && x.analyte == m.analyte && m.score >= 0.9) x = x.copy(warnings = x.warnings - LabWarning.NAME_UNSURE)
        val own = Units.canonical(x.unit); val seen = Units.canonical(r.unit); val units = x.analyte?.units.orEmpty()
        if (own != null && own == seen) x = x.copy(warnings = x.warnings - LabWarning.UNIT_FIXED)
        else if (seen != null && seen in units && (own == null || own !in units)) x = x.copy(unit = seen, warnings = x.warnings - LabWarning.UNIT_UNKNOWN + if (onPage(r.unit, lines, spot)) emptySet() else setOf(LabWarning.UNIT_FIXED))
        if (x.range?.hasBounds != true) range(r, lines, spot, sex)?.let { x = x.copy(range = it, warnings = x.warnings - LabWarning.NO_RANGE) }
        // Two independent readings that agree are worth more than either of them.
        return x.copy(confidence = 1 - (1 - x.confidence) * 0.4)
    }

    private fun fresh(r: Row, v: LabParser.Read, m: AnalyteMatch?, specimen: Specimen, lines: List<Line>, spot: Spot, number: Int, rules: List<LabFinding>, sex: Sex?): LabFinding? {
        val unit = Units.canonical(r.unit); val ref = range(r, lines, spot, sex); val known = m != null && m.score >= 0.9
        // Without a known name there must be more to go by than a word next to a number.
        if (!known && (unit == null || ref?.hasBounds != true)) return null
        if (known && m.analyte.numeric && v.number == null) return null
        // A heading with the first value of its table, or a value that is already there under its proper name.
        if (!known && rules.any { it.value == v.number && Units.same(it.unit, unit) }) return null
        val near = rules.filter { it.page == number }.minByOrNull { kotlin.math.abs(it.box.y0 - spot.line.y0) }
        val warn = buildSet { add(LabWarning.AI_ONLY); if (!known) add(LabWarning.NAME_UNSURE); if (ref == null) add(LabWarning.NO_RANGE); if (m?.analyte?.units?.isNotEmpty() == true && unit !in m.analyte.units) add(LabWarning.UNIT_UNKNOWN) }
        return LabFinding(r.name, m?.analyte, m?.analyte?.specimen ?: specimen, v.text, v.number, v.comparator, (unit ?: r.unit).ifBlank { null }, ref, v.flag, null, near?.section, near?.date ?: rules.firstOrNull()?.date, number, spot.box, spot.line.text, 0.6 * (m?.score ?: 0.8), warn)
    }

    /** The line that holds the value and, on it or next to it, the name. Null when the page does not say so. */
    private fun place(r: Row, lines: List<Line>): Spot? {
        val want = words(r.name); if (want.isEmpty()) return null; val number = NUM.find(r.value)?.value?.replace(",", ""); val text = plain(r.value)
        fun holds(l: Line) = if (number != null) l.words.any { w -> NUM.findAll(w.text).any { it.value.replace(",", "") == number } } else text.length >= 2 && text in plain(l.text)
        fun hits(l: Line?): Set<Int> { val w = l?.let { words(it.text) } ?: return emptySet(); return want.indices.filter { i -> w.any { near(want[i], it) } }.toSet() }
        return lines.indices.filter { holds(lines[it]) }.mapNotNull { i ->
            val l = lines[i]; val own = hits(l); val up = lines.getOrNull(i - 1)?.takeIf { l.cy - it.cy < l.h * 2.2f }; val down = lines.getOrNull(i + 1)?.takeIf { it.cy - l.cy < l.h * 2.2f }
            val all = own + hits(up) + hits(down); val score = (own.size + 0.6 * (all.size - own.size)) / want.size
            if (score < 0.55) null else { var b = Box(l.x0, l.y0, l.x1, l.y1); if (own.size < want.size) listOfNotNull(up, down).filter { hits(it).any { h -> h !in own } }.forEach { b += Box(it.x0, it.y0, it.x1, it.y1) }; score to Spot(l, b) }
        }.maxByOrNull { it.first }?.second
    }

    /** A range counts only when each of its numbers stands in this row or in the lines that continue it. */
    private fun range(r: Row, lines: List<Line>, spot: Spot, sex: Sex?): RefRange? {
        val x = RefRange.parse(r.range, sex) ?: return null; val i = lines.indexOf(spot.line); val around = lines.subList(maxOf(0, i - 1), minOf(lines.size, i + 5)).flatMap { l -> NUM.findAll(l.text).map { it.value } }.toSet()
        return x.takeIf { NUM.findAll(r.range).all { it.value in around } && (x.hasBounds || r.range.count(Char::isLetter) in 3..60) }
    }
    private fun onPage(unit: String, lines: List<Line>, spot: Spot): Boolean { val u = plain(unit); return u.isNotEmpty() && u in plain(spot.line.text) }

    private val NUM = Regex("\\d+(?:,\\d+)*(?:\\.\\d+)?")
    private fun plain(s: String) = s.lowercase().filterNot(Char::isWhitespace)
    private fun words(s: String) = s.lowercase().replace("haem", "hem").split(Regex("[^a-z0-9]+")).filter { it.length >= 2 || it.any(Char::isDigit) }
    private fun near(a: String, b: String) = a == b || a.length >= 4 && b.length >= 4 && Fuzzy.similarity(a, b) >= 0.78 || a.length >= 5 && a in b || b.length >= 5 && b in a
}
