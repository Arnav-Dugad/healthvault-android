package io.github.arnavdugad.healthvault.ui

import io.github.arnavdugad.healthvault.R
import android.content.Context
import android.text.format.DateFormat
import io.github.arnavdugad.healthvault.data.db.Medication
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.Period
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

object Format {
    private val numeric = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ENGLISH)
    // The interface is in English, so dates and numbers are too, whatever the language of the phone.
    fun locale(c: Context): Locale = c.resources.configuration.locales[0].takeIf { it.language == "en" } ?: Locale.forLanguageTag("en-IN")
    fun date(d: LocalDate): String = d.format(numeric)
    fun date(day: Long): String = date(LocalDate.ofEpochDay(day))
    /** 29 Dec 2026, in the language of the app. */
    fun long(c: Context, d: LocalDate): String = d.format(DateTimeFormatter.ofPattern(if (d.year == LocalDate.now().year) "d MMM" else "d MMM yyyy", locale(c)))
    fun long(c: Context, day: Long) = long(c, LocalDate.ofEpochDay(day))
    /** 29 Dec, where the year already stands above it. */
    fun short(c: Context, d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("d MMM", locale(c)))
    fun weekday(c: Context, d: LocalDate): String = d.dayOfWeek.getDisplayName(TextStyle.FULL, locale(c))
    fun month(c: Context, d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale(c)))
    fun time(c: Context, t: LocalTime): String = t.format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(c)) "HH:mm" else "h:mm a", locale(c)))
    fun time(c: Context, minute: Int) = time(c, LocalTime.of(minute / 60, minute % 60))
    fun zoned(ms: Long): ZonedDateTime = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    fun dateTime(c: Context, ms: Long): String = zoned(ms).let { "${relative(c, it.toLocalDate())}, ${time(c, it.toLocalTime())}" }

    fun relative(c: Context, d: LocalDate): String = when (ChronoUnit.DAYS.between(LocalDate.now(), d)) { 0L -> c.getString(R.string.today); 1L -> c.getString(R.string.tomorrow); -1L -> c.getString(R.string.yesterday); in 2L..6L -> weekday(c, d); else -> long(c, d) }
    fun inDays(c: Context, d: LocalDate): String { val n = ChronoUnit.DAYS.between(LocalDate.now(), d).toInt(); return when { n == 0 -> c.getString(R.string.today); n == 1 -> c.getString(R.string.tomorrow); n > 1 -> c.resources.getQuantityString(R.plurals.in_days, n, n); else -> c.resources.getQuantityString(R.plurals.days_ago, -n, -n) } }

    fun age(c: Context, birthDay: Long): String { val p = Period.between(LocalDate.ofEpochDay(birthDay), LocalDate.now()); return if (p.years >= 2) c.resources.getQuantityString(R.plurals.years, p.years, p.years) else (p.years * 12 + p.months).let { c.resources.getQuantityString(R.plurals.months, it, it) } }

    fun number(v: Double, places: Int = 2): String { if (v.isNaN() || v.isInfinite()) return "–"; val a = kotlin.math.abs(v); return BigDecimal(v).setScale(if (a >= 1000) 0 else if (a >= 100) minOf(1, places) else if (a < 0.1 && a > 0) maxOf(places, 3) else places, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() }
    fun signed(v: Double, places: Int = 2) = (if (v > 0) "+" else if (v < 0) "−" else "") + number(kotlin.math.abs(v), places)

    fun schedule(c: Context, m: Medication): String {
        if (m.asNeeded) return c.getString(R.string.only_when_needed)
        val times = m.plan.times.sortedBy { it.minute }.joinToString(", ") { time(c, it.minute) + if (it.amount != 1.0) " × ${number(it.amount)}" else "" }
        val rhythm = when { m.plan.weekdays != 0 -> (0..6).filter { m.plan.weekdays and (1 shl it) != 0 }.joinToString(" ") { java.time.DayOfWeek.of(it + 1).getDisplayName(TextStyle.SHORT, locale(c)) }; m.plan.everyDays == 2 -> c.getString(R.string.every_other_day); m.plan.everyDays > 2 -> c.getString(R.string.every_days, m.plan.everyDays); else -> c.resources.getQuantityString(R.plurals.times_a_day, m.plan.times.size, m.plan.times.size) }
        return "$rhythm · $times"
    }
    fun size(b: Long): String = when { b >= 1_000_000_000 -> number(b / 1e9, 1) + " GB"; b >= 1_000_000 -> number(b / 1e6, 1) + " MB"; else -> number(b / 1e3, 0) + " KB" }
}
