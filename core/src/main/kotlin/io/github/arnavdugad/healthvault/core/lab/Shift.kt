package io.github.arnavdugad.healthvault.core.lab

import kotlin.math.abs

/** Where a result went since the one before, seen from the ranges the laboratories printed. */
enum class Shift { ENTERED, CLOSER, LEFT, FURTHER, STILL_OUTSIDE, STAYED_WITHIN, UNKNOWN; val better get() = this == ENTERED || this == CLOSER; val worse get() = this == LEFT || this == FURTHER }

object Shifts {
    /** How far a value lies outside its range, counted in widths of that range. Zero inside, null where no range tells. */
    fun outside(p: TrendPoint): Double? { val r = p.range ?: return null; val lo = r.low; val hi = r.high
        val scale = if (lo != null && hi != null && hi > lo) hi - lo else abs(hi ?: lo ?: return null).takeIf { it > 0 } ?: return null
        return when (r.status(p.value, p.comparator)) { RangeStatus.WITHIN -> 0.0; RangeStatus.ABOVE -> (p.value - hi!!) / scale; RangeStatus.BELOW -> (lo!! - p.value) / scale; else -> null } }
    /** A small step outside the range is no news: it takes a tenth of the distance to count as closer or further. */
    fun of(from: TrendPoint, to: TrendPoint): Shift { val a = outside(from) ?: return Shift.UNKNOWN; val b = outside(to) ?: return Shift.UNKNOWN; val r = from.range!!; val s = to.range!!
        val side = r.status(from.value, from.comparator) == s.status(to.value, to.comparator); val alike = (r.low == null) == (s.low == null) && (r.high == null) == (s.high == null) && from.comparator == null && to.comparator == null
        return when { a == 0.0 && b == 0.0 -> Shift.STAYED_WITHIN; b == 0.0 && a > 0 -> Shift.ENTERED; a == 0.0 -> Shift.LEFT; !side || !alike || abs(a - b) < maxOf(a * 0.1, 0.02) -> Shift.STILL_OUTSIDE; b < a -> Shift.CLOSER; else -> Shift.FURTHER } }
}
