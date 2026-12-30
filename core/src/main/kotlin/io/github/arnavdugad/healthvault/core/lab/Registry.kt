package io.github.arnavdugad.healthvault.core.lab

import io.github.arnavdugad.healthvault.core.util.Fuzzy

enum class LabGroup { BLOOD, LIVER, KIDNEY, HEART, SUGAR, THYROID, VITAMINS, BONE, INFLAMMATION, PANCREAS, URINE, OTHER }
enum class Specimen { BLOOD, URINE }

data class Analyte(
    val code: String,
    val name: String,
    val shortName: String,
    val group: LabGroup,
    val specimen: Specimen,
    val unit: String,
    val numeric: Boolean,
    val aliases: List<String>,
    val units: List<String>,
)

/** The outcome of matching a printed test name. [score] is 1.0 for an exact alias and lower for a fuzzy one. */
data class AnalyteMatch(val analyte: Analyte, val score: Double)

/** Knows test names, never what a "normal" value is: ranges only ever come from the report itself. */
class AnalyteRegistry(val analytes: List<Analyte>, learned: Map<String, String> = emptyMap()) {
    private val byCode = analytes.associateBy { it.code }
    private val index = Specimen.entries.associateWith { s ->
        HashMap<String, Analyte>().apply { analytes.filter { it.specimen == s }.forEach { a -> a.aliases.forEach { putIfAbsent(normalise(it), a) } }
            analytes.filter { it.specimen == s }.forEach { a -> a.aliases.map { bare(normalise(it)) }.filter(String::isNotBlank).forEach { putIfAbsent(it, a) } } }
    }
    private val tight = index.mapValues { (_, m) -> HashMap<String, Analyte>().apply { m.forEach { (k, a) -> if (k.length >= 9) putIfAbsent(k.filterNot(Char::isWhitespace), a) } } }
    private val taught = learned.mapKeys { normalise(it.key) }

    operator fun get(code: String?): Analyte? = code?.let(byCode::get)

    fun match(printed: String, specimen: Specimen = Specimen.BLOOD): AnalyteMatch? {
        val key = normalise(printed)
        if (key.isEmpty()) return null
        taught[key]?.let(byCode::get)?.let { return AnalyteMatch(it, 1.0) }
        val names = index.getValue(specimen)
        // "Cholesterol : HDL" is a ratio, "Cholesterol - HDL" is HDL itself.
        if (HDL_RATIO.containsMatchIn(printed)) byCode[if (key.contains("ldl")) "LHR" else "CHR"]?.let { return AnalyteMatch(it, 1.0) }
        names[key]?.let { return AnalyteMatch(it, 1.0) }
        val bare = bare(key)
        names[bare]?.let { return AnalyteMatch(it, 0.97) }
        // Narrow columns tear words apart: "Cre atinine Ratio".
        if (bare.length >= 10) tight.getValue(specimen)[bare.filterNot(Char::isWhitespace)]?.let { return AnalyteMatch(it, 0.95) }
        // "Hemoglobin (Hb)" and the like: try the words outside, then inside the brackets.
        val outside = normalise(printed.replace(Regex("\\([^)]*\\)?"), " "))
        names[outside]?.let { return AnalyteMatch(it, 0.93) }
        Regex("\\(([^)]*)\\)").findAll(printed).forEach { m -> names[normalise(m.groupValues[1])]?.let { return AnalyteMatch(it, 0.9) } }
        // OCR slips. Short names such as T3/T4 are one letter apart from each other, so they must match exactly.
        if (bare.length < 6) return null
        var best: Analyte? = null
        var bestScore = 0.0
        var second = 0.0
        for ((alias, a) in names) {
            if (alias.length < 6 || kotlin.math.abs(alias.length - bare.length) > 3) continue
            if (digits(alias) != digits(bare)) continue
            if (short(alias) != short(bare)) continue
            val s = Fuzzy.similarity(alias, bare)
            if (s > bestScore) { if (best != a) second = bestScore; best = a; bestScore = s } else if (a != best && s > second) second = s
        }
        return best?.takeIf { bestScore >= 0.84 && bestScore - second > 0.03 }?.let { AnalyteMatch(it, bestScore * 0.9) }
    }

    /** "Rh factor" is not "RA factor": words of up to three letters carry the meaning and are never guessed. */
    private fun short(s: String) = s.split(' ').filter { it.length <= 3 }.sorted()
    private fun digits(s: String) = s.filter(Char::isDigit)

    companion object {
        private val NOISE = setOf("serum", "plasma", "s", "blood", "method", "whole", "edta", "level", "levels", "test", "calculated", "spot", "sample")
        private val HDL_RATIO = Regex("^\\W*(s\\W+)?(total |tc|chol|ldl)[a-z. ]*[:/]\\s*hdl", RegexOption.IGNORE_CASE)
        private fun bare(s: String) = s.split(' ').filterNot { it in NOISE }.joinToString(" ")

        fun normalise(s: String): String = s.lowercase()
            .replace("haem", "hem").replace("leuco", "leuko").replace("hbalc", "hba1c").replace("hbaic", "hba1c")
            .replace(Regex("[^a-z0-9]+"), " ").trim()

        val default: AnalyteRegistry by lazy { load() }

        fun load(learned: Map<String, String> = emptyMap()): AnalyteRegistry {
            val rows = AnalyteRegistry::class.java.getResourceAsStream("/lab/analytes.tsv")!!.bufferedReader().useLines { lines ->
                lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
                    val c = line.split('\t')
                    Analyte(c[0], c[1], c[2], LabGroup.valueOf(c[3]), Specimen.valueOf(c[4]), c[5], c[6] == "N",
                        c[7].split(';').filter(String::isNotBlank), c.getOrElse(8) { "" }.split(';').filter(String::isNotBlank))
                }.toList()
            }
            return AnalyteRegistry(rows, learned)
        }
    }
}
