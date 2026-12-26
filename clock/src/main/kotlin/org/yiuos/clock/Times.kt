package org.yiuos.clock

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** The stopwatch. Moments come from the counter of the phone, which nobody can set back. */
data class Watch(/** Before the last start. */ val kept: Long = 0, val since: Long? = null, val laps: List<Long> = emptyList()) {
    val runs get() = since != null
    fun ms(tick: Long) = kept + (since?.let { (tick - it).coerceAtLeast(0) } ?: 0)
    fun go(tick: Long) = if (runs) this else copy(since = tick)
    fun stop(tick: Long) = copy(kept = ms(tick), since = null)
    fun lap(tick: Long) = copy(laps = laps + (ms(tick) - laps.sum()))

    class Row(val number: Int, val long: Long, val total: Long, val note: String)

    /** The last lap comes first. */
    fun rows(): List<Row> {
        val (fast, slow) = laps.minOrNull() to laps.maxOrNull()
        var total = 0L
        return laps.mapIndexed { i, lap -> total += lap; Row(i + 1, lap, total, if (fast == slow) "" else when (lap) { fast -> "Fastest"; slow -> "Slowest"; else -> "" }) }.reversed()
    }

    fun words() = rows().reversed().joinToString("\n") { "Lap ${it.number}\t${Say.watch(it.long)}\t${Say.watch(it.total)}" }
}

/** [end] is a moment of the phone's counter while it runs, [rest] what is left while it waits. */
data class Timer(val id: Long, val name: String, val all: Long, val rest: Long = all, val end: Long? = null, /** It is over and has begun to ring. */ val rung: Boolean = false) {
    val runs get() = end != null && !rung
    fun left(tick: Long) = (if (end != null) end - tick else rest).coerceAtLeast(0)
    fun over(tick: Long) = end != null && end <= tick
    fun go(tick: Long) = if (end != null) this else copy(end = tick + rest)
    fun pause(tick: Long) = copy(rest = left(tick), end = null)
    fun more(tick: Long): Timer { val new = left(tick) + 60_000; return copy(all = maxOf(all, new), rest = new, end = if (end != null) tick + new else null, rung = false) }
}

/** How times and days are written. */
object Say {
    fun time(hour: Int, minute: Int, h24: Boolean) = if (h24) "%02d:%02d".format(Locale.ROOT, hour, minute) else "%d:%02d %s".format(Locale.ROOT, if (hour % 12 == 0) 12 else hour % 12, minute, if (hour < 12) "am" else "pm")
    fun time(at: ZonedDateTime, h24: Boolean) = time(at.hour, at.minute, h24)

    private val short = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val full = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
    fun day(day: LocalDate): String = day.format(full)
    fun name(day: DayOfWeek) = day.name.lowercase().replaceFirstChar { it.uppercase() }

    fun days(alarm: Alarm, now: ZonedDateTime): String {
        val days = alarm.days
        val today = now.toLocalDate()
        return when {
            alarm.dates.isNotEmpty() -> { val coming = alarm.dates.sorted().filter { it >= today }.ifEmpty { alarm.dates.sorted() }; coming.first().format(short) + if (coming.size > 1) " and ${coming.size - 1} more" else "" }
            days.isEmpty() -> when { !alarm.on || alarm.once == null -> "Once"; alarm.once == today -> "Today"; alarm.once == today.plusDays(1) -> "Tomorrow"; else -> alarm.once.format(short) }
            days.size == 7 -> "Every day"
            days == DayOfWeek.entries.take(5).toSet() -> "Mon to Fri"
            days == DayOfWeek.entries.drop(5).toSet() -> "Sat and Sun"
            else -> days.sorted().joinToString(", ") { name(it).take(3) }
        }
    }

    /** Minutes. */
    fun long(minutes: Int): String {
        val days = minutes / 1440; val hours = minutes % 1440 / 60; val rest = minutes % 60
        return listOfNotNull(
            if (days > 0) "$days day${if (days > 1) "s" else ""}" else null, if (hours > 0) "$hours h" else null,
            if (days == 0 && (rest > 0 || hours == 0)) "${rest.coerceAtLeast(if (hours == 0) 1 else 0)} min" else null,
        ).joinToString(" ")
    }
    /** An alarm at 14:00 is 4 h 19 min away for as long as the clock shows 9:41. */
    fun until(at: ZonedDateTime, now: ZonedDateTime) = long(java.time.Duration.between(now.withSecond(0).withNano(0), at).toMinutes().toInt().coerceAtLeast(0))

    fun watch(ms: Long): String = (if (ms >= 3_600_000) "${ms / 3_600_000}:" else "") + "%02d:%02d.%02d".format(Locale.ROOT, ms / 60_000 % 60, ms / 1000 % 60, ms / 10 % 100)
    fun timer(ms: Long): String { val s = (ms + 999) / 1000; return (if (s >= 3600) "${s / 3600}:" else "") + "%02d:%02d".format(Locale.ROOT, s / 60 % 60, s % 60) }

    /** How a city compares with here. */
    fun ahead(city: Cities.City, now: ZonedDateTime): String {
        val there = now.withZoneSameInstant(ZoneId.of(city.zone))
        val by = (there.offset.totalSeconds - now.offset.totalSeconds) / 60
        val day = there.toLocalDate().compareTo(now.toLocalDate())
        return (if (day < 0) "Yesterday, " else if (day > 0) "Tomorrow, " else "") + if (by == 0) "Same time" else "${long(abs(by))} ${if (by > 0) "ahead" else "behind"}"
    }
}
