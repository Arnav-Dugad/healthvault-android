package io.github.arnavdugad.healthvault.core.lab

import java.time.LocalDate

/** One verified result as the charts and comparisons see it. */
data class TrendPoint(val id: String, val date: LocalDate, val value: Double, val unit: String?, val range: RefRange?, val lab: String?, val documentId: String?, val method: String? = null, val comparator: String? = null)

enum class Direction { UP, DOWN, SAME }
enum class Mismatch { UNIT, NOT_NUMERIC, INEQUALITY }

/** Movement relative to the printed ranges. It never says "better" or "worse". */
enum class RangeMove { STAYED_WITHIN, STAYED_OUTSIDE, ENTERED, LEFT, NOT_COMPARABLE }

data class Comparison(
    val from: TrendPoint, val to: TrendPoint,
    val fromInToUnit: Double?, val conversion: Conversion?,
    val change: Double?, val percent: Double?, val direction: Direction?,
    val move: RangeMove, val mismatch: Mismatch?, val rangeChanged: Boolean, val labChanged: Boolean, val methodChanged: Boolean,
)

data class Series(val unit: String?, val points: List<Shown>, val leftOut: List<TrendPoint>) {
    /** [value] is in the unit of the series; [point] keeps the original. */
    data class Shown(val point: TrendPoint, val value: Double, val low: Double?, val high: Double?, val conversion: Conversion?)
}

object Trends {
    fun compare(from: TrendPoint, to: TrendPoint, code: String?): Comparison {
        val lab = !from.lab.isNullOrBlank() && !to.lab.isNullOrBlank() && !from.lab.equals(to.lab, true)
        val method = !from.method.isNullOrBlank() && !to.method.isNullOrBlank() && !from.method.equals(to.method, true)
        val conv = if (Units.same(from.unit, to.unit)) null else Units.convert(from.value, from.unit, to.unit, code)
        val a = from.range?.status(from.value, from.comparator) ?: RangeStatus.UNKNOWN
        val b = to.range?.status(to.value, to.comparator) ?: RangeStatus.UNKNOWN
        val move = when {
            a == RangeStatus.UNKNOWN || b == RangeStatus.UNKNOWN -> RangeMove.NOT_COMPARABLE
            a == RangeStatus.WITHIN && b == RangeStatus.WITHIN -> RangeMove.STAYED_WITHIN
            a == RangeStatus.WITHIN -> RangeMove.LEFT
            b == RangeStatus.WITHIN -> RangeMove.ENTERED
            else -> RangeMove.STAYED_OUTSIDE
        }
        val rangeChanged = from.range != null && to.range != null && (from.range.low != to.range.low || from.range.high != to.range.high)
        val mismatch = when {
            conv == null && !Units.same(from.unit, to.unit) -> Mismatch.UNIT
            from.comparator != null || to.comparator != null -> Mismatch.INEQUALITY
            else -> null
        }
        if (mismatch != null) return Comparison(from, to, null, null, null, null, null, move, mismatch, rangeChanged, lab, method)
        val old = conv?.value ?: from.value
        val change = to.value - old
        val eps = 1e-9 * maxOf(kotlin.math.abs(old), 1.0)
        // A percentage of pH, or of a value that was zero, says nothing.
        val percent = if (old > 0 && code != "UPH" && code != "USG") change / old * 100 else null
        return Comparison(from, to, old, conv, change, percent, if (kotlin.math.abs(change) < eps) Direction.SAME else if (change > 0) Direction.UP else Direction.DOWN, move, null, rangeChanged, lab, method)
    }

    /** Everything that can honestly share one axis, in the unit of the latest result. The rest is returned separately. */
    fun series(points: List<TrendPoint>, code: String?): Series {
        val sorted = points.sortedBy { it.date }
        val unit = sorted.lastOrNull { it.unit != null }?.unit ?: sorted.lastOrNull()?.unit
        val shown = ArrayList<Series.Shown>(); val out = ArrayList<TrendPoint>()
        for (p in sorted) {
            if (Units.same(p.unit, unit)) { shown += Series.Shown(p, p.value, p.range?.low, p.range?.high, null); continue }
            val c = Units.convert(p.value, p.unit, unit, code)
            if (c == null) { out += p; continue }
            fun bound(v: Double?) = v?.let { Units.convert(it, p.unit, unit, code)?.value }
            shown += Series.Shown(p, c.value, bound(p.range?.low), bound(p.range?.high), c)
        }
        return Series(unit, shown, out)
    }
}
