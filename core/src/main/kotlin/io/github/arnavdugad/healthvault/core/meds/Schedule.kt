package io.github.arnavdugad.healthvault.core.meds

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** One time of day with the amount the prescription says, e.g. 480 (08:00) and "1 tablet". */
@Serializable
data class DoseTime(val minute: Int, val amount: Double = 1.0) { val time: LocalTime get() = LocalTime.of(minute / 60, minute % 60) }

/**
 * [everyDays] 1 is daily and 2 is alternate days, counted from [start]. [weekdays] is a bit mask with Monday as bit 0,
 * where 0 means "any day". Times are wall-clock times, so 8 in the morning stays 8 in the morning after travelling.
 */
@Serializable
data class DosePlan(val startDay: Long, val endDay: Long? = null, val times: List<DoseTime> = emptyList(), val everyDays: Int = 1, val weekdays: Int = 0) {
    val start: LocalDate get() = LocalDate.ofEpochDay(startDay)
    val end: LocalDate? get() = endDay?.let(LocalDate::ofEpochDay)

    fun activeOn(day: LocalDate): Boolean {
        if (day < start || end?.let { day > it } == true) return false
        if (weekdays != 0 && weekdays and (1 shl (day.dayOfWeek.value - DayOfWeek.MONDAY.value)) == 0) return false
        return everyDays <= 1 || ChronoUnit.DAYS.between(start, day) % everyDays == 0L
    }

    fun dosesOn(day: LocalDate): List<DoseTime> = if (activeOn(day)) times.sortedBy { it.minute } else emptyList()

    /** The next dose strictly after [after]. A time skipped by a clock change moves to the next valid moment. */
    fun next(after: Instant, zone: ZoneId): Pair<Instant, DoseTime>? {
        if (times.isEmpty()) return null
        var day = maxOf(after.atZone(zone).toLocalDate(), start)
        repeat(400) {
            if (end?.let { day > it } == true) return null
            for (d in dosesOn(day)) { val at = day.atTime(d.time).atZone(zone).toInstant(); if (at > after) return at to d }
            day = day.plusDays(1)
        }
        return null
    }

    fun dailyAverage(): Double {
        val perDay = times.sumOf { it.amount }
        return when { weekdays != 0 -> perDay * Integer.bitCount(weekdays and 0x7f) / 7.0; everyDays > 1 -> perDay / everyDays; else -> perDay }
    }

    /** The day the stock runs out if every dose is taken, or null when it cannot be worked out. */
    fun lastsUntil(stock: Double, from: LocalDate): LocalDate? {
        if (times.isEmpty() || dailyAverage() <= 0) return null
        var left = stock; var day = from
        repeat(1500) {
            if (end?.let { day > it } == true) return null
            val need = dosesOn(day).sumOf { it.amount }
            if (need > left + 1e-9) return day
            left -= need; day = day.plusDays(1)
        }
        return null
    }
}

object DoseKey {
    /** Identifies a dose by its wall-clock slot, so it is not asked for twice after a time zone change. */
    fun of(medicationId: String, day: LocalDate, minute: Int) = "$medicationId|${day.toEpochDay()}|$minute"
}
