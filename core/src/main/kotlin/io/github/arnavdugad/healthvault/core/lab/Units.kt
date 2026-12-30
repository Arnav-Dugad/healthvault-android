package io.github.arnavdugad.healthvault.core.lab

/** A converted value always travels with the way it was made. The original value stays with the record. */
data class Conversion(val value: Double, val unit: String, val explanation: String)

object Units {
    private val spellings: Map<String, String> = buildMap {
        fun add(canonical: String, vararg forms: String) { this[key(canonical)] = canonical; forms.forEach { this[key(it)] = canonical } }
        add("g/dL", "gm/dL", "gms/dL", "g/100ml", "gm%", "g%", "gm/100ml", "gms%")
        add("g/L", "gm/L")
        add("mg/dL", "mg%", "mgs/dL", "mg/100ml", "mgdL")
        add("mg/L"); add("ug/dL", "mcg/dL"); add("ug/L", "mcg/L"); add("ng/mL"); add("ng/dL"); add("pg/mL"); add("ug/mL", "mcg/mL")
        add("mmol/L", "mEq/L", "mmol/lt", "meq/lt"); add("umol/L", "micromol/L"); add("nmol/L"); add("pmol/L"); add("mmol/mol")
        add("U/L", "IU/L", "lU/L", "units/L", "U/Lt"); add("IU/mL"); add("kU/L")
        add("uIU/mL", "mIU/L", "uU/mL", "microIU/mL", "mU/L", "ulU/mL", "mlU/L")
        add("%", "percent"); add("fL", "f l", "femtolitre", "cumicron", "fl."); add("pg", "picogram", "pgs"); add("L/L")
        add("10^3/uL", "10^3/cumm", "10^3/mm3", "x10^3/uL", "10*3/uL", "10³/uL", "thou/mm3", "thou/uL", "K/uL", "thousand/uL", "thousands/uL", "10^3/ul", "x10³/uL", "10^3/cu.mm", "10^3/mm^3", "10^3uL", "103/uL", "thousand/cumm")
        add("10^9/L", "x10^9/L", "10*9/L", "10⁹/L", "10⁹/L", "109/L")
        add("10^6/uL", "10^6/cumm", "10^6/mm3", "x10^6/uL", "10*6/uL", "mill/mm3", "million/uL", "mil/uL", "million/cumm", "millions/cumm", "mill/cumm", "10^6/cu.mm", "M/uL", "millions/uL", "10^6/mm^3", "106/uL")
        add("10^12/L", "x10^12/L", "10*12/L", "10¹²/L", "1012/L")
        add("/uL", "/cumm", "cells/cumm", "/cu.mm", "/mm3", "cells/uL", "cells/mm3", "per cumm", "cells/cu.mm", "cumm")
        add("lakh/uL", "lakhs/cumm", "lakh/cumm", "lakhs/uL", "lac/cumm", "lacs/cumm", "lakhs/cu.mm", "lakh/mm3", "lakhs/mm3")
        add("mm/hr", "mm/1st hr", "mm/h", "mm in 1st hr", "mm/1sthour", "mm/hour", "mm1sthr", "mm/1hr", "mm at 1 hr")
        add("mL/min/1.73m2", "mL/min/1.73sqm", "mL/min/1.73m^2", "mL/min/1.73m²", "mL/min/1.73", "mL/min", "ml/min/1.73mt2", "mL/min/1.73 sq.m")
        add("ratio"); add("/HPF", "cells/HPF", "per HPF"); add("/LPF", "per LPF"); add("mg/g", "mg/g creatinine", "mg/gcreatinine", "ug/mg", "mg/gm", "mg/g creat"); add("index")
    }

    private fun key(s: String) = s.lowercase().replace('µ', 'u').replace('μ', 'u').replace('�', 'u').replace("³", "3").replace("²", "2").replace(Regex("[\\s.,]"), "").let { if (it.startsWith("x10")) it.drop(1) else it }

    /** The registry's spelling of a printed unit, or null when it is not one we know. */
    fun canonical(printed: String?): String? = printed?.trim()?.takeIf { it.isNotEmpty() }?.let { spellings[key(it)] }

    /** A misread letter case or a small L in place of a capital I is put right. Any other spelling stays as the lab printed it. */
    fun tidy(printed: String?): String? = canonical(printed)?.takeIf { plain(it) == plain(printed!!) } ?: printed?.trim()
    private fun plain(x: String) = x.trim().lowercase().replace('l', 'i').replace('µ', 'u').replace('μ', 'u')

    /** The spelling for people to read. Only the look changes, never the unit. */
    fun shown(unit: String?): String = tidy(unit).orEmpty().replace("10^3", "10³").replace("10^6", "10⁶").replace("10^9", "10⁹").replace("10^12", "10¹²").replace("/uL", "/µL").replace("1.73m2", "1.73 m²").replace(Regex("^u(?=g|IU|mol|U)"), "µ")

    fun same(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank() && b.isNullOrBlank()) return true
        val x = canonical(a) ?: a?.trim()?.lowercase(); val y = canonical(b) ?: b?.trim()?.lowercase()
        return x == y
    }

    private data class Rule(val from: String, val to: String, val factor: Double, val codes: Set<String>? = null)

    private val GLU = setOf("FBG", "PPBG", "RBG", "EAG")
    private val CHO = setOf("CHOL", "HDL", "LDL", "VLDL", "NHDL")
    private val BIL = setOf("DELB", "TBIL", "DBIL", "IBIL")

    /** Scale changes hold for any test. Mass to amount depends on the molecule, so those rules name their tests. */
    private val rules = listOf(
        Rule("g/dL", "g/L", 10.0), Rule("mg/dL", "mg/L", 10.0), Rule("ng/mL", "ug/L", 1.0), Rule("ng/mL", "ng/dL", 100.0),
        Rule("10^3/uL", "10^9/L", 1.0), Rule("10^3/uL", "/uL", 1000.0), Rule("lakh/uL", "10^3/uL", 100.0), Rule("lakh/uL", "/uL", 100000.0), Rule("lakh/uL", "10^9/L", 100.0),
        Rule("10^9/L", "/uL", 1000.0), Rule("10^6/uL", "10^12/L", 1.0), Rule("IU/mL", "kU/L", 1.0),
        Rule("mg/dL", "mmol/L", 1 / 18.016, GLU), Rule("mg/dL", "mmol/L", 1 / 38.67, CHO), Rule("mg/dL", "mmol/L", 1 / 88.57, setOf("TG")),
        Rule("mg/dL", "umol/L", 88.42, setOf("CREA")), Rule("mg/dL", "umol/L", 59.48, setOf("URIC")), Rule("mg/dL", "umol/L", 17.104, BIL),
        Rule("mg/dL", "mmol/L", 0.1665, setOf("UREA")), Rule("mg/dL", "mmol/L", 0.357, setOf("BUN")), Rule("mg/dL", "mmol/L", 0.2495, setOf("CA")),
        Rule("mg/dL", "mmol/L", 0.3229, setOf("PHOS")), Rule("mg/dL", "mmol/L", 0.4114, setOf("MG")), Rule("ng/mL", "nmol/L", 2.496, setOf("VITD")),
        Rule("pg/mL", "pmol/L", 0.7378, setOf("B12")), Rule("ng/mL", "nmol/L", 2.266, setOf("FOL")), Rule("ug/dL", "umol/L", 0.1791, setOf("FE", "TIBC", "UIBC")),
        Rule("ug/dL", "nmol/L", 12.87, setOf("T4")), Rule("ng/dL", "pmol/L", 12.87, setOf("FT4")), Rule("pg/mL", "pmol/L", 1.536, setOf("FT3")), Rule("ng/mL", "nmol/L", 1.536, setOf("T3")),
        Rule("L/L", "%", 100.0, setOf("HCT")), Rule("%", "g/dL", 1.0, setOf("MCHC")),
    )

    /** Null means "do not compare these": unknown unit, unknown test, or no validated rule. */
    fun convert(value: Double, from: String?, to: String?, code: String?): Conversion? {
        val f = canonical(from) ?: return null
        val t = canonical(to) ?: return null
        if (f == t) return Conversion(value, t, "")
        if (code == "A1C") {
            // NGSP and IFCC are tied by the published master equation, not by a plain factor.
            if (f == "%" && t == "mmol/mol") return Conversion(10.929 * (value - 2.15), t, "NGSP → IFCC: 10.929 × (% − 2.15)")
            if (f == "mmol/mol" && t == "%") return Conversion(value / 10.929 + 2.15, t, "IFCC → NGSP: mmol/mol ÷ 10.929 + 2.15")
            return null
        }
        rules.firstOrNull { it.from == f && it.to == t && (it.codes == null || code in it.codes) }?.let { return Conversion(value * it.factor, t, "$f → $t × ${short(it.factor)}") }
        rules.firstOrNull { it.from == t && it.to == f && (it.codes == null || code in it.codes) }?.let { return Conversion(value / it.factor, t, "$f → $t ÷ ${short(it.factor)}") }
        return null
    }

    private fun short(d: Double) = if (d >= 0.1) d.toBigDecimal().round(java.math.MathContext(5)).stripTrailingZeros().toPlainString() else d.toBigDecimal().round(java.math.MathContext(4)).toPlainString()
}
