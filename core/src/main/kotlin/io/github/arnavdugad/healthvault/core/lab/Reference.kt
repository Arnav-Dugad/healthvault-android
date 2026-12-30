package io.github.arnavdugad.healthvault.core.lab

import kotlinx.serialization.Serializable

enum class Sex { MALE, FEMALE }

/** Where a value sits against the range its own laboratory printed. This is a description, never a diagnosis. */
enum class RangeStatus { WITHIN, ABOVE, BELOW, DIFFERS, UNKNOWN }

/** The laboratory's words are always kept in [text]. Bounds are null whenever the text is not unambiguous. */
@Serializable
data class RefRange(val text: String, val low: Double? = null, val high: Double? = null, val lowOpen: Boolean = false, val highOpen: Boolean = false) {
    val hasBounds get() = low != null || high != null

    fun status(value: Double?, comparator: String? = null, valueText: String? = null): RangeStatus {
        if (value != null && hasBounds) {
            val below = low != null && (value < low || lowOpen && value == low)
            val above = high != null && (value > high || highOpen && value == high)
            return when (comparator?.firstOrNull()) {
                // "< 5.0" only says where the value is not.
                '<', '≤' -> if (high != null && value <= high && (low == null || low <= 0.0)) RangeStatus.WITHIN else if (low != null && value <= low && low > 0) RangeStatus.BELOW else RangeStatus.UNKNOWN
                '>', '≥' -> if (low != null && value >= low && high == null) RangeStatus.WITHIN else if (high != null && value >= high) RangeStatus.ABOVE else RangeStatus.UNKNOWN
                else -> if (below) RangeStatus.BELOW else if (above) RangeStatus.ABOVE else RangeStatus.WITHIN
            }
        }
        val v = valueText?.let(::plain) ?: return RangeStatus.UNKNOWN
        val r = plain(text)
        if (v.isEmpty() || r.isEmpty()) return RangeStatus.UNKNOWN
        if (v == r) return RangeStatus.WITHIN
        SPAN.matchEntire(valueText.trim())?.let { m ->
            val b = m.groupValues[2].toDoubleOrNull() ?: return RangeStatus.UNKNOWN
            if (high != null) return if (b <= high) RangeStatus.WITHIN else RangeStatus.ABOVE
        }
        if (v in NONE && (r in NONE || low == 0.0)) return RangeStatus.WITHIN
        if (r in NONE && (v in SOME || v.startsWith("positive") || v.startsWith("present"))) return RangeStatus.DIFFERS
        return RangeStatus.UNKNOWN
    }

    companion object {
        private const val N = "(\\d[\\d,]*(?:\\.\\d+)?)"
        private val RANGE = Regex("(?<![\\d:.])$N\\s*(?:-|–|—|~|to)\\s*$N", RegexOption.IGNORE_CASE)
        private val UPPER = Regex("(?:(<=?|≤|=<|</=)|up\\s*to|upto|less than|below)\\s*$N", RegexOption.IGNORE_CASE)
        private val LOWER = Regex("(?:(>=?|≥|=>|>/=)|more than|above|greater than)\\s*$N", RegexOption.IGNORE_CASE)
        private val SPAN = Regex("(\\d+)\\s*-\\s*(\\d+)")
        private val AGE = Regex("\\b(yrs?|years?|months?|days?|weeks?|trimester|newborn|child(ren)?|infant|pregnan\\w*)\\b", RegexOption.IGNORE_CASE)
        private val GOOD = Regex("(?<!above )(?<!in)(?<!ab)\\b(desirable|optimal|normal|sufficien\\w*|low risk|non.?diabetic)\\b", RegexOption.IGNORE_CASE)
        private val TIER = Regex("\\b(above desirable|near optimal|desirable|optimal|normal|borderline|moderate|very high|high|low|deficien\\w*|insufficien\\w*|sufficien\\w*|risk|diabet\\w*|pre.?diabet\\w*)\\b", RegexOption.IGNORE_CASE)
        private val SEX = Regex("\\b(males?|females?|men|women|m|f)\\b\\s*[:\\-]?", RegexOption.IGNORE_CASE)
        private val NONE = setOf("negative", "nil", "absent", "notdetected", "none", "notseen", "nonreactive", "nil0")
        private val SOME = setOf("positive", "present", "detected", "seen", "reactive", "trace", "few", "many", "plenty", "+", "++", "+++", "++++", "1+", "2+", "3+", "4+")
        private fun plain(s: String) = s.lowercase().replace(Regex("[\\s.()/-]"), "")
        private fun num(s: String) = s.replace(",", "").toDoubleOrNull()

        fun parse(raw: String?, sex: Sex? = null): RefRange? {
            val text = raw?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() && it != "-" && it != "--" } ?: return null
            val plain = RefRange(text)
            var part = text
            val sexed = SEX.findAll(text).toList().filter { it.value.trim(' ', ':', '-').length > 1 || text.getOrNull(it.range.last + 1).let { c -> c == null || !c.isLetter() } }
            if (sexed.isNotEmpty() && sexed.any { it.value.length > 2 || it.value.contains(':') }) {
                val want = sex ?: return if (sexed.size == 1) one(text, text) ?: plain else plain
                val i = sexed.indexOfFirst { m -> m.value.trim(' ', ':', '-').lowercase().let { if (want == Sex.FEMALE) it.startsWith("f") || it.startsWith("w") else it.startsWith("m") } }
                if (i < 0) return plain
                part = text.substring(sexed[i].range.last + 1, sexed.getOrNull(i + 1)?.range?.first ?: text.length)
            }
            if (AGE.containsMatchIn(part)) return plain
            if (TIER.containsMatchIn(part)) {
                val good = GOOD.findAll(part).toList()
                if (good.isEmpty()) return plain
                val g = good.first()
                // The number may follow its label ("Desirable: <100") or come before it ("30-100 Sufficient").
                val nextTier = TIER.find(part, g.range.last + 1)?.range?.first ?: part.length
                val after = part.substring(g.range.last + 1, nextTier)
                one(after, text)?.let { return it }
                val prev = TIER.findAll(part).map { it.range }.lastOrNull { it.last < g.range.first }?.last?.plus(1) ?: 0
                return one(part.substring(prev, g.range.first), text) ?: plain
            }
            return one(part, text) ?: plain
        }

        private fun one(raw: String, text: String): RefRange? {
            // "12:1 - 20:1" is the range 12 to 20 of a ratio.
            val part = raw.replace(Regex("(\\d+(?:\\.\\d+)?)\\s*:\\s*1(?!\\d)"), "$1")
            RANGE.find(part)?.let { m ->
                val a = num(m.groupValues[1]); val b = num(m.groupValues[2])
                if (a != null && b != null && a <= b) return RefRange(text, a, b)
                return null
            }
            UPPER.find(part)?.let { m -> return RefRange(text, high = num(m.groupValues[2]), highOpen = m.groupValues[1] == "<" || m.value.startsWith("less", true) || m.value.startsWith("below", true)) }
            LOWER.find(part)?.let { m -> return RefRange(text, low = num(m.groupValues[2]), lowOpen = m.groupValues[1] == ">" || m.groupValues[1].isEmpty()) }
            return null
        }
    }
}
