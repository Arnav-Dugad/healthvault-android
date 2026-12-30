package io.github.arnavdugad.healthvault.core.lab

import io.github.arnavdugad.healthvault.core.util.Dates
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class LabWarning { NAME_UNSURE, UNIT_UNKNOWN, UNIT_FIXED, NO_RANGE, OCR_FIXED, DECIMAL_CHECK, CONFLICT, NO_HEADER, AI_DIFFERS, AI_ONLY }

/** One result as printed. Nothing in here is filled in when the page did not say it. */
data class LabFinding(
    val printedName: String,
    val analyte: Analyte?,
    val specimen: Specimen,
    val valueText: String,
    val value: Double?,
    val comparator: String?,
    val unit: String?,
    val range: RefRange?,
    val printedFlag: String?,
    val method: String?,
    val section: String?,
    val date: LocalDate?,
    val page: Int,
    val box: Box,
    val sourceText: String,
    val confidence: Double,
    val warnings: Set<LabWarning>,
) {
    val status get() = range?.status(value, comparator, valueText) ?: RangeStatus.UNKNOWN
}

/** A cell of a result table that is empty or unreadable although the table has a column for it. Worth a second, closer look. */
data class Gap(val kind: Kind, val cell: Box, val value: Box?, val analyte: Analyte) { enum class Kind { UNIT, RANGE, VALUE } }

/**
 * Reads result tables by where the words stand on the page, not by the order a PDF or an OCR engine lists them.
 * That order is often wrong: it pairs one test's value with the next test's range.
 */
class LabParser(private val registry: AnalyteRegistry = AnalyteRegistry.default) {

    private enum class Col { NAME, RESULT, UNIT, REF, METHOD, OTHER }
    private data class Head(val col: Col, val x0: Float, val x1: Float) { val cx get() = (x0 + x1) / 2 }
    private enum class Mode { NONE, TABLE, REMARK }

    private class Row(var name: String, val cells: MutableMap<Col, String>, val page: Int, var box: Box, var last: Line, val specimen: Specimen, val section: String?, val date: LocalDate?, val conf: Float) {
        var method: String? = null
        var inMethod = false
        val source = StringBuilder()
    }

    /** Cells on this page that recognition left empty or garbled. */
    fun gaps(page: PageLayout): List<Gap> { val g = ArrayList<Gap>(); parse(listOf(page), null, g); return g }

    fun parse(pages: List<PageLayout>, sex: Sex? = null): List<LabFinding> = parse(pages, sex, null)

    private fun parse(pages: List<PageLayout>, sex: Sex?, gaps: MutableList<Gap>?): List<LabFinding> {
        val out = ArrayList<LabFinding>()
        var heads: List<Head>? = null
        var mode = Mode.NONE
        var specimen = Specimen.BLOOD
        var section: String? = null
        var date: LocalDate? = null
        var sexSeen = sex
        val anyHeader = pages.any { p -> p.lines().any { header(it, p.width) != null } }

        pages.forEachIndexed { pageIndex, page ->
            var row: Row? = null
            var pending: Line? = null
            fun close() { row?.let { r -> finish(r, sexSeen)?.let(out::add) }; row = null }
            val lines = page.lines()
            collected(lines)?.let { date = it }
            for (line in lines) {
                if (sexSeen == null) sexSeen = sexOf(line.text)
                val h = header(line, page.width)
                if (h != null) { close(); heads = h; mode = Mode.TABLE; pending = null; continue }
                val columns = heads
                if (columns == null) {
                    specimenOf(line.text)?.let { specimen = it; section = line.text.trim() }
                    if (!anyHeader) loose(line, pageIndex, specimen, section, date, sexSeen)?.let(out::add)
                    continue
                }
                val cells = split(line, columns, page.width)
                val name = cells[Col.NAME].orEmpty().trim()
                val resultText = cells[Col.RESULT].orEmpty().trim()
                val value = if (resultText.isEmpty()) null else readValue(resultText)
                val lower = name.lowercase()

                if (STOP.containsMatchIn(lower)) { close(); mode = Mode.REMARK; pending = null; continue }
                if (METHOD.containsMatchIn(lower) && value == null) {
                    row?.let { it.method = name.replace(METHOD, "").trim(' ', ':', '-', '(', ')').ifEmpty { null }; it.inMethod = true }
                    continue
                }
                if (gaps != null) look(line, cells, columns, value, page.width, specimen, gaps)
                if (value == null) {
                    val title = name.ifEmpty { line.text }
                    val heading = specimenOf(title)
                    if (heading != null && title.split(' ').size <= 8 && (mode != Mode.REMARK || SECTION.containsMatchIn(title))) { close(); specimen = heading; section = name.ifEmpty { line.text }.trim(); mode = Mode.TABLE; continue }
                    if (mode == Mode.REMARK) continue
                    val r = row
                    if (r != null && line.cy - r.last.cy < line.h * 2.4f) {
                        if (name.isNotEmpty() && !r.inMethod) wrapName(r, name)
                        cells[Col.UNIT]?.let { u -> if (Units.canonical(r.cells[Col.UNIT].orEmpty() + " " + u) != null || Units.canonical(r.cells[Col.UNIT]) == null && r.cells[Col.UNIT] != null) r.cells[Col.UNIT] = (r.cells[Col.UNIT].orEmpty() + " " + u).trim() }
                        cells[Col.REF]?.let { t -> r.cells[Col.REF] = (r.cells[Col.REF].orEmpty() + " " + t).trim() }
                        r.last = line; r.source.append('\n').append(line.text)
                        if (name.isNotEmpty() || cells.containsKey(Col.REF)) r.box += boxOf(line)
                        pending = if (name.isNotEmpty()) line else null
                    } else { close(); pending = if (name.isNotEmpty()) line else null }
                    continue
                }
                // A value without a name belongs to the name printed just above it.
                var printed = name
                var box = boxOf(line)
                if (printed.isEmpty()) {
                    val p = pending
                    if (p == null || line.cy - p.cy > line.h * 1.8f) continue
                    printed = split(p, columns, page.width)[Col.NAME].orEmpty(); box += boxOf(p)
                }
                val found = find(printed, specimen); val m = found?.first
                val unitOk = Units.canonical(cells[Col.UNIT]) != null || Units.canonical(value.unit) != null
                val refOk = cells[Col.REF]?.let { RefRange.parse(it)?.hasBounds } == true
                val accept = when (mode) {
                    Mode.REMARK -> m != null && m.score >= 0.9 && value.number != null && (unitOk || refOk)
                    else -> m != null || printed.count(Char::isLetter) >= 2 && printed.split(' ').size <= 9 && (value.number != null && unitOk || value.number == null && cells[Col.REF]?.let { like(value.text, it) } == true) && !printed.contains(" : ")
                }
                if (!accept) { if (mode == Mode.TABLE) close(); pending = null; continue }
                close(); mode = Mode.TABLE
                row = Row(printed, cells.toMutableMap(), pageIndex, box, line, found?.second ?: specimen, section, date, line.words.minOf { it.conf }).also { it.source.append(line.text) }
                pending = null
            }
            close()
        }
        return dedupe(out)
    }

    private fun look(line: Line, cells: Map<Col, String>, heads: List<Head>, value: Value?, width: Float, specimen: Specimen, out: MutableList<Gap>) {
        val m = find(cells[Col.NAME].orEmpty().trim().ifEmpty { return }, specimen)?.first?.takeIf { it.score >= 0.9 } ?: return
        fun cell(c: Col): Box? { val i = heads.indexOfFirst { it.col == c }; if (i < 0) return null; val pad = width * 0.012f; return Box(heads[i].x0 - pad, line.y0 - line.h * 0.35f, (heads.getOrNull(i + 1)?.x0 ?: (width * 0.985f)) - pad, line.y1 + line.h * 0.35f).takeIf { it.x1 - it.x0 > width * 0.03f } }
        if (value == null) { if (m.score >= 0.97 && cells[Col.RESULT] == null) cell(Col.RESULT)?.let { out += Gap(Gap.Kind.VALUE, it, null, m.analyte) }; return }
        val at = cell(Col.RESULT); val seen = line.words.filter { w -> at != null && w.cx in at.x0..at.x1 }.takeIf { it.isNotEmpty() }?.let { l -> Box(l.first().x0, l.minOf { it.y0 }, l.last().x1, l.maxOf { it.y1 }) }
        if (m.analyte.units.isNotEmpty() && (Units.canonical(cells[Col.UNIT]) ?: Units.canonical(value.unit)) !in m.analyte.units) cell(Col.UNIT)?.let { out += Gap(Gap.Kind.UNIT, it, seen, m.analyte) }
        if (m.analyte.numeric && RefRange.parse(cells[Col.REF].orEmpty())?.hasBounds != true && cells[Col.REF].orEmpty().count(Char::isLetter) < 6) cell(Col.REF)?.let { out += Gap(Gap.Kind.RANGE, it, seen, m.analyte) }
    }

    /** Summary pages mix samples: a name that only exists for the other specimen still counts when it is exact. */
    private fun find(name: String, s: Specimen): Pair<AnalyteMatch, Specimen>? {
        registry.match(name, s)?.let { return it to s }
        val other = if (s == Specimen.BLOOD) Specimen.URINE else Specimen.BLOOD
        return registry.match(name, other)?.takeIf { it.score >= 0.97 && it.analyte.numeric && AnalyteRegistry.normalise(name).length > 5 }?.let { it to other }
    }

    /** "Not detected" next to a reference of "Not Detected": a finding, even when the test has no entry in the registry. */
    private fun like(value: String, ref: String) = ref.trim().split(' ').size <= 3 && QUAL.containsMatchIn(ref.trim().lowercase()) && QUAL.containsMatchIn(value.lowercase())

    private fun wrapName(r: Row, more: String) {
        val joined = "${r.name} $more"
        val now = registry.match(r.name, r.specimen); val then = registry.match(joined, r.specimen)
        val openBracket = r.name.count { it == '(' } > r.name.count { it == ')' }
        if (then != null && then.score >= 0.9 && (now == null || then.score >= now.score - 0.05 || openBracket) || openBracket || now == null && more.first().let { it == '(' || it.isLowerCase() } || then != null && then.analyte == now?.analyte && more.startsWith("(")) r.name = joined
        else r.inMethod = true
    }

    private fun finish(r: Row, sex: Sex?): LabFinding? {
        val v = readValue(r.cells[Col.RESULT].orEmpty()) ?: return null
        val m = registry.match(r.name, r.specimen)
        val warnings = LinkedHashSet<LabWarning>()
        var unitText = r.cells[Col.UNIT]?.trim()?.ifEmpty { null } ?: v.unit
        var refText = r.cells[Col.REF]
        // Without a unit column, "0-20 mg/dL" may still name the unit after the range.
        if (unitText == null && refText != null) Regex("[\\d.]\\s*([%a-zA-Zµμ/][^\\d\\s]*(?:/\\S+)?)$").find(refText)?.groupValues?.get(1)?.let { if (Units.canonical(it) != null) unitText = it }
        // OCR sometimes glues unit and range into one cell.
        if (refText == null && unitText != null) Regex("^(.*?[a-zA-Z%³/][^\\s]*)\\s+([<>≤≥]?\\s*\\d.*)$").find(unitText!!)?.let { g -> if (Units.canonical(g.groupValues[1]) != null) { unitText = g.groupValues[1]; refText = g.groupValues[2] } }
        var guessed = false
        // Only print that was recognised from a picture is ever repaired. Text taken from the file itself is exact.
        if (r.conf < 1f && m != null && unitText != null && Units.canonical(unitText) !in m.analyte.units) UnitRepair.repair(unitText, m.analyte)?.let { unitText = it; guessed = true }
        if (r.conf < 1f) refText = refText?.let(::mend)
        val range = RefRange.parse(refText, sex)
        var c = (m?.score ?: 0.55) * (0.6 + 0.4 * r.conf)
        val known = Units.canonical(unitText)
        if (m == null || m.score < 0.9) warnings += LabWarning.NAME_UNSURE
        if (guessed) { warnings += LabWarning.UNIT_FIXED; c *= 0.92 }
        if (unitText != null && known == null) { warnings += LabWarning.UNIT_UNKNOWN; c *= 0.9 }
        if (m != null && m.analyte.numeric && m.analyte.units.isNotEmpty()) {
            if (known == null && m.analyte.unit.isNotEmpty()) { warnings += LabWarning.UNIT_UNKNOWN; c *= 0.85 }
            else if (known != null && known !in m.analyte.units) { warnings += LabWarning.UNIT_UNKNOWN; c *= 0.7 }
        }
        if (range == null) warnings += LabWarning.NO_RANGE
        if (v.fixed) { warnings += LabWarning.OCR_FIXED; c *= 0.75 }
        val n = v.number
        if (n != null && n > 0 && range != null && m?.analyte?.numeric != false) {
            val hi = range.high; val lo = range.low
            // Ten times out is the signature of a lost decimal point. The user decides.
            if (hi != null && hi > 0 && n >= hi * 8 || lo != null && lo > 0 && n * 8 <= lo) { warnings += LabWarning.DECIMAL_CHECK; c *= 0.6 }
        }
        return LabFinding(clean(r.name), m?.analyte, r.specimen, v.text, n, v.comparator, unitText?.trim(), range, v.flag, r.method, r.section, r.date, r.page, r.box, r.source.toString(), c.coerceIn(0.0, 1.0), warnings)
    }

    /** "0.02-0. 1" and "0.8- | 2.0" are ranges with a torn number or a table line in them. */
    private fun mend(s: String) = s.replace(Regex("[|¦]"), " ").replace(Regex("(?<=\\d)\\.\\s+(?=\\d)"), ".").replace(Regex("(?<=\\d)\\s+\\.(?=\\d)"), ".").replace(Regex("(?<=\\d)[lI](?=$|\\s)"), "1").replace(Regex("\\s+"), " ").trim().let { m -> if (RefRange.parse(m)?.hasBounds == true) m else s }

    private fun clean(s: String) = s.replace(Regex("\\s+"), " ").trim(' ', '.', ',', ':', '-')

    /** The same number on a summary page and on the detail page is one result. Different numbers are both kept and marked. */
    private fun dedupe(all: List<LabFinding>): List<LabFinding> {
        fun id(f: LabFinding) = "${f.specimen}|${f.analyte?.code ?: AnalyteRegistry.normalise(f.printedName)}|${f.date}"
        val kept = all.groupBy { id(it) + "|" + (f(it)) }.values.map { same -> same.maxBy { it.confidence + (if (it.method != null) 0.05 else 0.0) + (if (it.range?.hasBounds == true) 0.03 else 0.0) } }
        val clash = kept.groupBy(::id).filterValues { it.size > 1 }.keys
        return kept.sortedWith(compareBy({ it.page }, { it.box.y0 })).map { if (id(it) in clash) it.copy(warnings = it.warnings + LabWarning.CONFLICT, confidence = it.confidence * 0.8) else it }
    }
    private fun f(x: LabFinding) = x.value?.let { (x.comparator ?: "") + it } ?: x.valueText.lowercase().filterNot(Char::isWhitespace)

    // ---- columns -------------------------------------------------------------------------------------------------

    private fun header(line: Line, width: Float): List<Head>? {
        if (line.words.size > 16) return null
        val heads = ArrayList<Head>()
        var i = 0
        while (i < line.words.size) {
            val w = line.words[i]; val t = w.text.lowercase().trim('.', ':', ',', '(', ')', '*')
            val col = when (t) {
                "investigation", "investigations", "test", "tests", "parameter", "parameters", "description", "analyte", "particulars", "examination", "testname" -> Col.NAME
                "result", "results", "value", "values", "observed", "reading", "finding", "findings" -> Col.RESULT
                "unit", "units" -> Col.UNIT
                "reference", "ref", "bio", "biological", "normal", "range", "interval" -> Col.REF
                "method", "methodology", "technology" -> Col.METHOD
                "trends", "trend", "previous", "history", "flag", "status", "remarks" -> Col.OTHER
                else -> null
            }
            if (col != null) {
                // "Bio. Ref. Interval" is one heading.
                var j = i
                while (j + 1 < line.words.size && line.words[j + 1].x0 - line.words[j].x1 < w.h * 1.1f) j++
                if (heads.none { it.col == col } || col == Col.OTHER) heads += Head(col, w.x0, line.words[j].x1)
                i = j + 1
            } else i++
        }
        val name = heads.firstOrNull { it.col == Col.NAME } ?: return null
        val result = heads.firstOrNull { it.col == Col.RESULT } ?: return null
        if (result.x0 - name.x0 < width * 0.08f || heads.size < 3 && line.words.size > 4) return null
        return heads.sortedBy { it.x0 }
    }

    private fun split(line: Line, heads: List<Head>, width: Float): Map<Col, String> {
        val tol = width * 0.018f
        val cells = ArrayList<MutableList<Word>>()
        for (w in line.words) {
            val prev = cells.lastOrNull()?.last()
            val atHead = heads.any { it.col != Col.NAME && abs(it.x0 - w.x0) <= tol }
            val gap = if (prev == null) 0f else w.x0 - prev.x1
            if (prev == null || gap > max(line.h, w.h) * 1.05f || atHead && gap > 0 && column(cells.last(), heads) != column(listOf(w), heads)) cells += mutableListOf(w) else cells.last() += w
        }
        val out = LinkedHashMap<Col, String>()
        val ref = heads.firstOrNull { it.col == Col.REF }
        val more = heads.any { it.col == Col.OTHER }
        for (c in cells) {
            var col = column(c, heads)
            // Summary pages print earlier results right of the range. They are not part of it.
            if (col == Col.REF && more && ref != null && c.first().x0 > ref.x1) col = Col.OTHER
            val t = c.joinToString(" ") { it.text }; out[col] = out[col]?.let { "$it $t" } ?: t
        }
        return out
    }

    private fun column(cell: List<Word>, heads: List<Head>): Col {
        val x0 = cell.first().x0; val x1 = cell.last().x1; val cx = (x0 + x1) / 2
        return heads.minBy { h -> if (h.col == Col.NAME) abs(x0 - h.x0) else min(abs(x0 - h.x0), min(abs(cx - h.cx), abs(x1 - h.x1)) + 2f) }.col
    }

    private fun boxOf(l: Line) = Box(l.x0, l.y0, l.x1, l.y1)

    // ---- values --------------------------------------------------------------------------------------------------

    internal data class Value(val text: String, val number: Double?, val comparator: String?, val unit: String?, val flag: String?, val fixed: Boolean)

    internal fun readValue(raw: String): Value? {
        var t = raw.trim().replace(Regex("[■▮█|]"), " ").replace(Regex("\\s+"), " ").trim()
        var flag: String? = null
        FLAG_BEFORE.find(t)?.let { flag = it.groupValues[1].ifEmpty { it.groupValues[2] }; t = t.substring(it.range.last + 1).trim() }
        FLAG_AFTER.find(t)?.let { flag = it.groupValues[1]; t = t.substring(0, it.range.first).trim() }
        t = t.trim('*', ' ')
        if (t.isEmpty()) return null
        if (Dates.findAll(t).isNotEmpty()) return null
        Regex("^(\\d+\\s*-\\s*\\d+)\\s*(\\S.*)?$").find(t)?.let { m -> return Value(m.groupValues[1].replace(" ", ""), null, null, m.groupValues[2].ifBlank { null }, flag, false) }
        var fixed = false
        fun number(s: String): Value? {
            val m = NUMBER.find(s) ?: return null
            val digits = m.groupValues[2]
            val n = when {
                Regex("\\d{1,3}(,\\d{2,3})+(\\.\\d+)?").matches(digits) -> digits.replace(",", "")
                digits.contains(',') -> { fixed = true; digits.replace(',', '.') }
                else -> digits
            }.toDoubleOrNull() ?: return null
            val rest = m.groupValues[3].trim()
            // "1.8Z8" is not 1.8. What follows a number must be a unit, or stand apart from it.
            val glued = rest.isNotEmpty() && !m.groupValues[0].substringBeforeLast(m.groupValues[3]).last().isWhitespace()
            if (rest.isNotEmpty() && Units.canonical(rest) == null && (glued || !rest.contains('/') && rest.length > 8)) return null
            val cmp = m.groupValues[1].replace("≤", "<=").replace("≥", ">=").ifEmpty { null }
            return Value((cmp?.let { "$it " } ?: "") + digits, n, cmp, rest.ifEmpty { null }, flag, fixed)
        }
        number(t)?.let { return it }
        val first = t.substringBefore(' ')
        if (first.any(Char::isDigit) && first.all { it.isDigit() || it in "OolISB.,<>" }) {
            val repaired = first.map { when (it) { 'O', 'o' -> '0'; 'l', 'I' -> '1'; 'S' -> '5'; 'B' -> '8'; else -> it } }.joinToString("")
            fixed = true
            number((repaired + t.substring(first.length)).trim())?.let { return it }
        }
        Regex("^(\\d+)\\s*\\.\\s*(\\d+)(.*)$").find(t)?.let { m -> fixed = true; number("${m.groupValues[1]}.${m.groupValues[2]}${m.groupValues[3]}")?.let { return it } }
        val q = t.lowercase()
        if (QUAL.containsMatchIn(q) && t.split(' ').size <= 5) {
            val unit = Regex("\\s([/I|l]\\s?[hl]?\\s?pf)$", RegexOption.IGNORE_CASE).find(t)
            return Value((unit?.let { t.substring(0, it.range.first) } ?: t).trim(), null, null, unit?.groupValues?.get(1), flag, false)
        }
        return null
    }

    /** For pages without a recognisable table heading: name, value, unit and range must all be on one line. */
    private fun loose(line: Line, page: Int, specimen: Specimen, section: String?, date: LocalDate?, sex: Sex?): LabFinding? {
        val w = line.words
        val at = w.indexOfFirst { NUMBER.matches(it.text) }
        if (at < 1 || w.size > 16) return null
        val name = w.subList(0, at).joinToString(" ") { it.text }.trim(' ', ':', '-', '.')
        val m = registry.match(name, specimen) ?: return null
        if (m.score < 0.9) return null
        val v = readValue(w[at].text) ?: return null
        val rest = w.drop(at + 1)
        val take = (min(2, rest.size) downTo 1).firstOrNull { Units.canonical(rest.take(it).joinToString(" ") { x -> x.text }) != null } ?: 0
        val unit = rest.take(take).joinToString(" ") { it.text }.ifEmpty { null }
        val ref = RefRange.parse(rest.drop(take).joinToString(" ") { it.text }.trim('(', ')', '[', ']', ' '), sex)
        if (m.analyte.numeric && m.analyte.unit.isNotEmpty() && Units.canonical(unit) !in m.analyte.units) return null
        if (unit == null && ref?.hasBounds != true) return null
        return LabFinding(name, m.analyte, specimen, v.text, v.number, v.comparator, unit, ref, v.flag, null, section, date, page, boxOf(line), line.text,
            m.score * 0.8 * (0.6 + 0.4 * w.minOf { it.conf }), buildSet { add(LabWarning.NO_HEADER); if (ref == null) add(LabWarning.NO_RANGE) })
    }

    /** A value as printed, taken apart. */
    data class Read(val text: String, val number: Double?, val comparator: String?, val unit: String?, val flag: String?)

    companion object {
        fun read(raw: String): Read? = plain.readValue(raw)?.let { Read(it.text, it.number, it.comparator, it.unit, it.flag) }

        private val plain by lazy { LabParser() }
        private val STOP = Regex("^\\W*(remarks?|comments?|interpretations?|notes?|clinical (significance|use|utility)|please note|end of report|disclaimer|checked by|verified by|reference ?:|adapted from|criteria)\\b")
        private val METHOD = Regex("^\\W*method(ology)?\\b\\s*[:\\-]?")
        private val SECTION = Regex("^\\W*(ha?ematology|biochemistry|clinical pathology|immunology|serology|urine)", RegexOption.IGNORE_CASE)
        private val NUMBER = Regex("^(<=|>=|<|>|≤|≥)?\\s*(\\d[\\d,]*(?:\\.\\d+)?)(?![\\d.])\\s*(.*)$")
        private val FLAG_BEFORE = Regex("^\\(?(HH|LL|H|L|High|Low|\\*+|▲|▼|↑|↓)\\)?(?=\\s+[<>≤≥]?\\d)\\s*|^(HH|LL|H|L)(?=\\d+(?:\\.\\d+)?$)", RegexOption.IGNORE_CASE)
        private val FLAG_AFTER = Regex("(?<=\\d)\\s+\\(?(HH|LL|H|L|High|Low|\\*+|▲|▼|↑|↓)\\)?$", RegexOption.IGNORE_CASE)
        private val QUAL = Regex("^(negative|positive|nil|absent|present|traces?|normal|clear|slightly|turbid|hazy|cloudy|pale|yellow|straw|colou?rless|amber|reddish|non.?reactive|reactive|not detected|detected|occasional|few|many|plenty|none|not seen|seen|\\+{1,4}|[1-4]\\+|acidic|alkaline|neutral|light|dark)")
        private val URINE = Regex("\\b(urine|clinical pathology)\\b", RegexOption.IGNORE_CASE)
        private val BLOOD = Regex("\\b(ha?ematology|biochemistry|immunology|serology|hormones?|endocrinology|serum|plasma|whole blood|blood count|lipid|liver|kidney|thyroid|iron stud\\w+|diabetes|vitamins?|cardiac|pancreas|calcium and bone)\\b", RegexOption.IGNORE_CASE)

        private fun specimenOf(text: String): Specimen? = when {
            METHOD.containsMatchIn(text.lowercase()) -> null
            URINE.containsMatchIn(text) -> Specimen.URINE
            BLOOD.containsMatchIn(text) -> Specimen.BLOOD
            else -> null
        }

        fun sexOf(text: String): Sex? {
            val m = Regex("(?:sex|gender|age|years?|yrs?|\\bY\\b)[^A-Za-z]{0,12}(?:[A-Za-z/ ]{0,10}?)\\b(male|female|m|f)\\b", RegexOption.IGNORE_CASE).find(text) ?: Regex("^\\W*(male|female)\\s*/", RegexOption.IGNORE_CASE).find(text) ?: return null
            return if (m.groupValues[1].lowercase().startsWith("f")) Sex.FEMALE else Sex.MALE
        }

        private val COLLECTED = Regex("(sample )?(collected|collection|drawn)\\b", RegexOption.IGNORE_CASE)
        private val REPORTED = Regex("(reported|report date|examin\\.? date|registered|received|report on|test date|\\bdate\\b)", RegexOption.IGNORE_CASE)

        /** The day the sample was taken, or failing that the day it was reported. */
        fun collected(lines: List<Line>): LocalDate? {
            for (label in listOf(COLLECTED, REPORTED)) for ((i, l) in lines.withIndex()) for (m in label.findAll(l.text)) {
                Dates.findAll(l.text).firstOrNull { it.first.first > m.range.last }?.let { return it.second }
                // Label on one line with its date right beneath it.
                lines.getOrNull(i + 1)?.takeIf { it.y0 - l.y1 < l.h * 2 }?.let { n -> Dates.first(n.text)?.let { return it } }
            }
            return null
        }
    }
}
