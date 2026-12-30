package io.github.arnavdugad.healthvault.core.meds

/** Turns what a prescription says about a dose into times of day. Whatever it does not understand stays empty and is asked for. */
object RxPlan {
    private val SLOTS = Regex("(\\d(?:/\\d)?)\\s*-\\s*(\\d(?:/\\d)?)\\s*-\\s*(\\d(?:/\\d)?)(?:\\s*-\\s*(\\d(?:/\\d)?))?")
    private val NIGHT = Regex("\\b(?:hs|night|bed ?time)\\b"); private const val MORNING = 8 * 60; private const val EVENING = 21 * 60

    fun times(pattern: String): List<DoseTime> {
        val p = pattern.lowercase()
        SLOTS.find(p)?.let { m -> val n = m.groupValues.drop(1).filter { it.isNotEmpty() }.map(::amount); val at = if (n.size == 4) listOf(480, 780, 1080, 1320) else listOf(MORNING, 14 * 60, EVENING)
            return if (n.any { it == null || it > 4 }) emptyList() else n.zip(at).filter { it.first!! > 0 }.map { (a, t) -> DoseTime(t, a!!) } }
        fun has(r: String) = Regex("\\b(?:$r)\\b").containsMatchIn(p)
        return when { has("qid|qds|four times") -> listOf(480, 780, 1080, 1320); has("tds|tid|thrice|three times") -> listOf(MORNING, 14 * 60, 20 * 60); has("bd|bid|twice|two times") -> listOf(MORNING, 20 * 60); NIGHT.containsMatchIn(p) -> listOf(EVENING); has("od|once|daily") -> listOf(MORNING); else -> emptyList() }.map { DoseTime(it) }
    }
    private fun amount(s: String): Double? = if ('/' in s) s.split('/').let { (a, b) -> if (b == "0") null else a.toDouble() / b.toDouble() } else s.toDoubleOrNull()

    /** How many days the course lasts. */
    fun days(duration: String): Int? { val m = Regex("(\\d{1,3})\\s*(day|week|month|/7|/52|/12)").find(duration.lowercase()) ?: return null; val n = m.groupValues[1].toInt()
        return (n * when (m.groupValues[2]) { "day", "/7" -> 1; "week", "/52" -> 7; else -> 30 }).takeIf { it in 1..400 } }
    fun needed(pattern: String) = Regex("\\b(?:sos|prn|as needed|when needed|if needed|stat)\\b").containsMatchIn(pattern.lowercase())
}
