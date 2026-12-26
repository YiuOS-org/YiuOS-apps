package org.yiuos.calendar

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields

/** Days and times in English, whatever the language of the phone. */
object Words {
    fun name(day: DayOfWeek) = day.name.lowercase().replaceFirstChar(Char::uppercase)
    fun name(month: Month) = month.name.lowercase().replaceFirstChar(Char::uppercase)
    fun date(day: LocalDate) = "${day.dayOfMonth} ${name(day.month)}"
    fun dateYear(day: LocalDate, today: LocalDate) = if (day.year == today.year) date(day) else "${date(day)} ${day.year}"
    fun full(day: LocalDate) = "${name(day.dayOfWeek)}, ${date(day)}"
    fun short(day: LocalDate) = "${name(day.dayOfWeek).take(3)} ${day.dayOfMonth} ${name(day.month).take(3)}"
    fun day(day: LocalDate, today: LocalDate) = when (ChronoUnit.DAYS.between(today, day)) { 0L -> "Today"; 1L -> "Tomorrow"; -1L -> "Yesterday"; else -> name(day.dayOfWeek) }
    fun time(at: LocalTime, h24: Boolean) = if (h24) "%02d:%02d".format(at.hour, at.minute) else "%d:%02d %s".format((at.hour + 11) % 12 + 1, at.minute, if (at.hour < 12) "AM" else "PM")
    fun week(day: LocalDate, first: DayOfWeek): Int = day.with(TemporalAdjusters.previousOrSame(first)).plusDays(if (first == DayOfWeek.MONDAY) 0 else 6).get(WeekFields.of(first, if (first == DayOfWeek.MONDAY) 4 else 1).weekOfWeekBasedYear())
    fun some(count: Int, one: String) = if (count == 1) "1 $one" else "$count ${one}s"
    fun and(all: List<String>) = if (all.size < 2) all.joinToString() else all.dropLast(1).joinToString() + " and " + all.last()

    /** What is left until [at]. */
    fun left(now: LocalDateTime, at: LocalDateTime): String {
        val minutes = (Duration.between(now, at).seconds + 59) / 60
        return when {
            minutes <= 0 -> "now"
            minutes < 60 -> "$minutes min"
            minutes < 1440 -> "${minutes / 60} h" + if (minutes % 60 > 0) " ${minutes % 60} min" else ""
            minutes < 2880 && minutes % 1440 >= 60 -> "1 day ${minutes % 1440 / 60} h"
            else -> some(ChronoUnit.DAYS.between(now.toLocalDate(), at.toLocalDate()).toInt(), "day")
        }
    }

    fun long(minutes: Int) = when {
        minutes % 10080 == 0 -> some(minutes / 10080, "week"); minutes % 1440 == 0 -> some(minutes / 1440, "day"); minutes % 60 == 0 -> some(minutes / 60, "hour")
        minutes < 60 -> "$minutes minutes"; else -> "${minutes / 60} h ${minutes % 60} min"
    }
    fun tell(minutes: Int, allDay: Boolean) = when {
        minutes == 0 -> if (allDay) "On the day at 09:00" else "At the time"
        minutes < 0 -> "${long(-minutes)} after ${if (allDay) "09:00" else "the start"}"
        else -> "${long(minutes)} before"
    }

    fun rule(text: String): String {
        if (text.isEmpty()) return "Never"
        val rule = Rule.read(text) ?: return "In its own way"
        val name = when (rule.every) { ChronoUnit.DAYS -> "day"; ChronoUnit.WEEKS -> "week"; ChronoUnit.MONTHS -> "month"; else -> "year" }
        val end = rule.last(java.time.ZoneOffset.UTC)?.let { " until ${date(it.toLocalDate())} ${it.year}" } ?: rule.count?.let { ", ${if (it == 1) "once" else "$it times"}" }.orEmpty()
        return (if (rule.step == 1) "Every $name" else "Every ${rule.step} ${name}s") + (if (rule.simple && rule.weekdays.isNotEmpty()) " on " + and(rule.weekdays.sorted().map(::name)) else if (!rule.simple) " on chosen days" else "") + end
    }
}

/** What someone meant with a sentence. */
data class Said(val title: String, val day: LocalDate? = null, val from: LocalTime? = null, val to: LocalTime? = null, val allDay: Boolean = false, val rule: String = "", val birthday: Boolean = false)

/** Finds the day, the time and how often in a sentence. What is left is the name. */
object Sentence {
    private val days = DayOfWeek.entries.associateBy { it.name.lowercase() }
    private const val DAY = "(monday|tuesday|wednesday|thursday|friday|saturday|sunday)s?"
    private val months = Month.entries.flatMap { month -> val name = month.name.lowercase(); listOf(name to month, name.take(3) to month) }.toMap() + ("sept" to Month.SEPTEMBER)
    private val MONTH = "(" + months.keys.sortedByDescending { it.length }.joinToString("|") + ")"
    private const val TIME = "(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm)?"
    private fun find(pattern: String) = Regex("(?<![\\p{L}\\d])(?:$pattern)(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)
    private val units = mapOf("day" to ChronoUnit.DAYS, "week" to ChronoUnit.WEEKS, "month" to ChronoUnit.MONTHS, "year" to ChronoUnit.YEARS)

    private val oftenDays = find("(?:on )?every $DAY((?:(?:,| and|, and) $DAY)*)")
    private val often = find("every (?:(\\d{1,2}|other|second) )?(day|week|month|year)s?")
    private val oftenWord = find("daily|weekly|monthly|yearly")
    private val whole = find("all day")
    private val near = find("(?:the )?day after tomorrow|today|tonight|tomorrow")
    private val later = find("in (\\d{1,3}|an?) (day|week|month|year)s?")
    private val dayMonth = find("(?:on )?(?:the )?(\\d{1,2})(?:st|nd|rd|th)? (?:of )?$MONTH(?:,? (\\d{4}))?")
    private val monthDay = find("(?:on )?$MONTH (\\d{1,2})(?:st|nd|rd|th)?(?:,? (\\d{4}))?")
    private val numbers = Regex("(?<![\\p{L}\\d])(?:on )?(?:(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}))?|(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})?)(?![\\d])", RegexOption.IGNORE_CASE)
    private val weekday = find("(?:on |this |next )?$DAY")
    private val range = find("(?:from |at )?$TIME ?(?:to|until|till|-|–) ?$TIME")
    private val at = find("at $TIME|(\\d{1,2})[:.](\\d{2})\\s*(am|pm)?|(\\d{1,2})\\s*(am|pm)")
    private val noon = find("(?:at )?(noon|midnight)")
    private val lasts = find("for (?:(\\d{1,2}|an?|half an) (hour|h|minute|min)s?)")

    private fun time(hour: String, minute: String, half: String): LocalTime? {
        var h = hour.toIntOrNull() ?: return null; val m = minute.ifEmpty { "0" }.toInt()
        if (half.isNotEmpty() && h !in 1..12) return null
        if (half.equals("pm", true) && h < 12) h += 12
        if (half.equals("am", true) && h == 12) h = 0
        return if (h in 0..23 && m in 0..59) LocalTime.of(h, m) else null
    }

    fun read(text: String, now: LocalDateTime): Said {
        var left = text; val today = now.toLocalDate()
        var day: LocalDate? = null; var from: LocalTime? = null; var to: LocalTime? = null; var rule = ""; var allDay = false
        /** Takes the words out if [use] can do something with them. */
        fun take(pattern: Regex, use: (List<String>) -> Boolean): Boolean {
            val hit = pattern.find(left) ?: return false
            if (!use(hit.groupValues)) return false
            left = left.removeRange(hit.range).let { it.take(hit.range.first).trimEnd() + " " + it.drop(hit.range.first).trimStart() }
            return true
        }
        fun date(d: String, month: Int, year: String): LocalDate? {
            val number = d.toInt(); if (month !in 1..12) return null
            if (year.isNotEmpty()) return try { LocalDate.of(year.toInt(), month, number) } catch (_: java.time.DateTimeException) { null }
            // The next time that this day comes.
            return (today.year..today.year + 8).firstNotNullOfOrNull { try { LocalDate.of(it, month, number).takeIf { found -> found >= today } } catch (_: java.time.DateTimeException) { null } }
        }

        take(oftenDays) { all -> val found = Regex(DAY, RegexOption.IGNORE_CASE).findAll(all[0]).mapNotNull { days[it.groupValues[1].lowercase()] }.toList(); rule = Rule.write(ChronoUnit.WEEKS, days = found); day = found.minOf { today.with(TemporalAdjusters.nextOrSame(it)) }; true }
        if (rule.isEmpty()) take(often) { all -> rule = Rule.write(units.getValue(all[2].lowercase()), when (all[1].lowercase()) { "" -> 1; "other", "second" -> 2; else -> all[1].toInt().coerceAtLeast(1) }); true }
        if (rule.isEmpty()) take(oftenWord) { all -> rule = "FREQ=" + all[0].uppercase(); true }
        take(whole) { allDay = true; true }
        if (day == null) take(near) { all -> day = today.plusDays(when { "after" in all[0].lowercase() -> 2L; all[0].equals("tomorrow", true) -> 1L; else -> 0L }); true } ||
            take(later) { all -> day = today.plus((all[1].toLongOrNull() ?: 1), units.getValue(all[2].lowercase())); true } ||
            take(dayMonth) { all -> day = date(all[1], months.getValue(all[2].lowercase()).value, all[3]); day != null } ||
            take(monthDay) { all -> day = date(all[2], months.getValue(all[1].lowercase()).value, all[3]); day != null } ||
            take(numbers) { all -> day = if (all[1].isNotEmpty()) date(all[1], all[2].toInt(), all[3]) else date(all[4], all[5].toInt(), all[6]); day != null } ||
            take(weekday) { all -> day = today.with(TemporalAdjusters.next(days.getValue(all[1].lowercase()))); true }
        take(range) { all ->
            val half = all[6].ifEmpty { all[3] }
            val end = time(all[4], all[5], half); var start = time(all[1], all[2], all[3].ifEmpty { half })
            if (start != null && end != null && start >= end && all[3].isEmpty() && all[6].isNotEmpty()) start = time(all[1], all[2], "am")
            if (start == null || end == null) false else { from = start; to = end; true }
        } || take(at) { all -> from = if (all[1].isNotEmpty()) time(all[1], all[2], all[3]) else if (all[4].isNotEmpty()) time(all[4], all[5], all[6]) else time(all[7], "", all[8]); from != null } ||
            take(noon) { all -> from = if (all[1].equals("noon", true)) LocalTime.NOON else LocalTime.MIDNIGHT; true }
        if (from != null && to == null) take(lasts) { all ->
            val hours = all[2].startsWith("h", true)
            val minutes = when (all[1].lowercase()) { "a", "an" -> if (hours) 60 else 1; "half an" -> 30; else -> all[1].toInt() * if (hours) 60 else 1 }
            to = from?.plusMinutes(minutes.toLong()); true
        }
        val title = left.replace(Regex("\\s+"), " ").trim().trimEnd(',').trim().let { if (text.trimStart().startsWith(it)) it else it.replaceFirstChar(Char::uppercase) }
        return Said(title, day, from, to, allDay, rule, find("birthday").containsMatchIn(text))
    }
}
