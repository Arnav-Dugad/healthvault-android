package io.github.arnavdugad.healthvault.core.util

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency

/** Amounts are whole minor units (paise, cents). Floating point never touches money. */
object Money {
    fun digits(currency: String): Int = runCatching { Currency.getInstance(currency).defaultFractionDigits }.getOrDefault(2).coerceAtLeast(0)

    fun parse(text: String, currency: String = "INR"): Long? {
        val t = text.trim().replace(Regex("[₹$€£,\\s]|Rs\\.?|INR", RegexOption.IGNORE_CASE), "")
        if (!Regex("\\d+(\\.\\d*)?|\\.\\d+").matches(t)) return null
        return runCatching { BigDecimal(t).movePointRight(digits(currency)).setScale(0, RoundingMode.HALF_UP).longValueExact() }.getOrNull()
    }

    fun symbol(currency: String) = when (currency) { "INR" -> "₹"; "USD" -> "$"; "EUR" -> "€"; "GBP" -> "£"; "AED" -> "AED "; else -> "$currency " }

    fun format(minor: Long, currency: String = "INR", trimZero: Boolean = true): String {
        val d = digits(currency)
        val v = BigDecimal.valueOf(kotlin.math.abs(minor), d)
        val whole = v.toBigInteger().toString()
        val frac = if (d == 0) "" else v.toPlainString().substringAfter('.', "")
        val grouped = if (currency == "INR") indian(whole) else whole.reversed().chunked(3).joinToString(",").reversed()
        return (if (minor < 0) "−" else "") + symbol(currency) + grouped + if (frac.isEmpty() || trimZero && frac.all { it == '0' }) "" else ".$frac"
    }

    /** 1,23,45,678 */
    fun indian(whole: String): String {
        if (whole.length <= 3) return whole
        return whole.dropLast(3).reversed().chunked(2).joinToString(",").reversed() + "," + whole.takeLast(3)
    }

    fun plain(minor: Long, currency: String = "INR"): String = BigDecimal.valueOf(minor, digits(currency)).toPlainString()
}
