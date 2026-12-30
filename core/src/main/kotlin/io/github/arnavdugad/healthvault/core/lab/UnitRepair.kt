package io.github.arnavdugad.healthvault.core.lab

import kotlin.math.min

/**
 * Text recognition stumbles over units: "%" becomes "96", "10^3/µL" becomes "1043/uL", "µg/dL" becomes "pg/dL".
 * This compares what was read with the units a test is really reported in, and answers only when one of them fits clearly best.
 * Nothing is made up: without any print to go by there is no answer, and the caller marks every repaired unit for checking.
 */
object UnitRepair {
    /** Signs that look alike in print. Swapping them costs little. */
    private val alike = listOf("il1|!/\\jtI][)(", "o0qcOQeaG6", "uµμpyhgvjnH", "^4an*\"'`~h", "s5\$", "b8", "z2", "nmr", "3e", "g9q", "%8x&").map { it.lowercase().toSet() }
    private fun swap(a: Char, b: Char) = if (a == b) 0.0 else if (alike.any { a in it && b in it }) 0.25 else 1.0
    private fun drop(c: Char) = if (c in "/^.*'`~|") 0.3 else if (c == ' ') 0.0 else 0.9

    /** What people see for each unit, the way laboratories print it. */
    private val printed: Map<String, List<String>> = mapOf(
        "10^3/uL" to listOf("10^3/ul", "x10^3/ul", "10^3/cumm", "10^3/mm3", "thou/mm3"), "10^6/uL" to listOf("10^6/ul", "x10^6/ul", "10^6/cumm", "10^6/cu.mm", "mill/mm3", "million/cumm"),
        "10^9/L" to listOf("10^9/l", "x10^9/l"), "10^12/L" to listOf("10^12/l", "x10^12/l"), "/uL" to listOf("/cumm", "/ul", "cells/cumm"), "lakh/uL" to listOf("lakh/cumm", "lakhs/cumm"),
        "g/dL" to listOf("g/dl", "gm/dl", "gms/dl", "gm%"), "mL/min/1.73m2" to listOf("ml/min/1.73m2", "ml/min/1.73sqm", "ml/min/1.73", "ml/min"), "U/L" to listOf("u/l", "iu/l"), "uIU/mL" to listOf("uiu/ml", "miu/l", "uu/ml"),
        "mmol/L" to listOf("mmol/l", "meq/l"), "mm/hr" to listOf("mm/hr", "mm/1sthr", "mm/h"), "/HPF" to listOf("/hpf"), "/LPF" to listOf("/lpf"), "ug/dL" to listOf("ug/dl", "mcg/dl"),
    )
    private val percent = setOf("96", "9%", "%6", "9o", "90", "0/0", "o/o", "º/o", "°/o", "9/0", "9/o", "*/*", "%o", "°%", "0%", "o%", "x", "%.", "7%", "y%", "%%", "8", "/%", "%/", "0/o", "o/0", "sb", "%s")

    /** The unit that must have been printed, in the registry's spelling, or null when that stays unclear. */
    fun repair(read: String?, analyte: Analyte?): String? {
        val r = read?.lowercase()?.filterNot(Char::isWhitespace)?.trim(',', ';', ':')?.takeIf { it.isNotEmpty() && it.length <= 18 } ?: return null
        val units = analyte?.units?.filter { it.isNotEmpty() } ?: return null
        if ("%" in units && r in percent) return "%"
        val scored = units.filter { it != "%" }.map { u -> u to (printed[u] ?: listOf(u.lowercase())).minOf { p -> distance(r, p) / maxOf(p.length, r.length) } }.sortedBy { it.second }
        val best = scored.firstOrNull() ?: return null
        // "ng/mL" and "ng/dL" are one letter apart. When a test is reported in both, a blurred letter must not decide.
        return best.first.takeIf { best.second <= 0.22 && (scored.size == 1 || scored[1].second - best.second >= 0.08) }
    }

    private fun distance(a: String, b: String): Double {
        var prev = DoubleArray(b.length + 1); for (j in b.indices) prev[j + 1] = prev[j] + drop(b[j])
        for (i in a.indices) { val now = DoubleArray(b.length + 1); now[0] = prev[0] + drop(a[i]); for (j in b.indices) now[j + 1] = min(prev[j] + swap(a[i], b[j]), min(prev[j + 1] + drop(a[i]), now[j] + drop(b[j]))); prev = now }
        return prev[b.length]
    }
}
