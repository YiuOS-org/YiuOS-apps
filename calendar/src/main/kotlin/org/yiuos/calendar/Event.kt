package org.yiuos.calendar

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

enum class Type(val title: String) { Event("Event"), Todo("To do"), Birthday("Birthday") }
enum class Answer(val title: String, val code: String) { None("Not answered", "NEEDS-ACTION"), Yes("Coming", "ACCEPTED"), Maybe("Maybe", "TENTATIVE"), No("Not coming", "DECLINED") }

/** Someone who is invited. [link] is a mail address or a phone number. */
data class Person(val name: String, val link: String, val answer: Answer = Answer.None)
/** A file that was copied into Calendar. [kept] is its name there. */
data class Paper(val name: String, val kept: String, val size: Long)

/**
 * Something in a calendar. [start] and [end] are times in [zone]. A whole day ends at midnight of the next one.
 * [rule] is the way a calendar file writes how it repeats. [instead] is the time of the one in a row that this event replaces.
 */
data class Event(
    val id: Long, val cal: String, val title: String, val start: LocalDateTime, val end: LocalDateTime, val allDay: Boolean = false, val zone: String = "",
    val type: Type = Type.Event, val rule: String = "", val skip: Set<LocalDateTime> = emptySet(), val instead: LocalDateTime? = null,
    /** Minutes before the start, and for whole days before nine in the morning. */ val tell: List<Int> = emptyList(),
    val place: String = "", val notes: String = "", val people: List<Person> = emptyList(), val host: String = "", val answer: Answer = Answer.None,
    val files: List<Paper> = emptyList(), val sticker: String = "", val count: Boolean = false,
    /** The times of a to-do that are done. */ val done: Set<LocalDateTime> = emptySet(),
    val uid: String = "", /** Lines of a calendar file that Calendar does not use. They go back as they came. */ val extra: String = "",
    val changed: Long = 0, /** When it went into the bin. */ val binned: Long = 0,
    val href: String = "", val tag: String = "", /** The server does not have this yet. */ val fresh: Boolean = false,
) {
    val repeats get() = rule.isNotEmpty()
    fun zoneOr(here: ZoneId): ZoneId = if (allDay || zone.isEmpty()) here else zoneOf(zone) ?: here

    /** Every time this happens from [from] to [to], both included, as someone in [here] sees it. */
    fun times(from: LocalDate, to: LocalDate, here: ZoneId): List<Shown> {
        val own = zoneOr(here)
        fun here(at: LocalDateTime) = if (own == here) at else at.atZone(own).withZoneSameInstant(here).toLocalDateTime()
        val long = Duration.between(start, end)
        fun shown(at: LocalDateTime): Shown? {
            val first = here(at); val last = here(at.plus(long)).coerceAtLeast(first)
            return Shown(this, first, last, at).takeIf { it.touches(from, to) }
        }
        if (rule.isEmpty()) return listOfNotNull(shown(start))
        val known = Rule.read(rule) ?: return listOfNotNull(shown(start))
        // A day of room on both sides, for places with another time.
        val early = from.minusDays(long.toDays() + 2)
        return known.dates(start, early, to.plusDays(1), type == Type.Birthday, own).filter { it !in skip }.mapNotNull(::shown)
    }

    fun json(): JSONObject = JSONObject().put("id", id).put("cal", cal).put("title", title).put("start", "$start").put("end", "$end").apply {
        if (allDay) put("allDay", true)
        fun text(name: String, value: String) { if (value.isNotEmpty()) put(name, value) }
        text("zone", zone); text("rule", rule); text("place", place); text("notes", notes); text("host", host); text("sticker", sticker); text("uid", uid); text("extra", extra); text("href", href); text("tag", tag)
        if (type != Type.Event) put("type", type.name)
        if (skip.isNotEmpty()) put("skip", JSONArray(skip.map { "$it" })); if (done.isNotEmpty()) put("done", JSONArray(done.map { "$it" }))
        if (instead != null) put("instead", "$instead")
        if (tell.isNotEmpty()) put("tell", JSONArray(tell))
        if (people.isNotEmpty()) put("people", JSONArray(people.map { JSONObject().put("name", it.name).put("link", it.link).put("answer", it.answer.name) }))
        if (answer != Answer.None) put("answer", answer.name)
        if (files.isNotEmpty()) put("files", JSONArray(files.map { JSONObject().put("name", it.name).put("kept", it.kept).put("size", it.size) }))
        if (count) put("count", true); if (changed > 0) put("changed", changed); if (binned > 0) put("binned", binned); if (fresh) put("fresh", true)
    }

    companion object {
        fun load(json: JSONObject) = json.run {
            Event(
                getLong("id"), getString("cal"), optString("title"), LocalDateTime.parse(getString("start")), LocalDateTime.parse(getString("end")), optBoolean("allDay"), optString("zone"),
                named(optString("type"), Type.Event), optString("rule"), words("skip").map(LocalDateTime::parse).toSet(), optString("instead").ifEmpty { null }?.let(LocalDateTime::parse),
                optJSONArray("tell")?.let { all -> List(all.length()) { all.getInt(it) } }.orEmpty(), optString("place"), optString("notes"),
                objects("people").map { Person(it.optString("name"), it.optString("link"), named(it.optString("answer"), Answer.None)) }, optString("host"), named(optString("answer"), Answer.None),
                objects("files").map { Paper(it.getString("name"), it.getString("kept"), it.optLong("size")) }, optString("sticker"), optBoolean("count"),
                words("done").map(LocalDateTime::parse).toSet(), optString("uid"), optString("extra"), optLong("changed"), optLong("binned"), optString("href"), optString("tag"), optBoolean("fresh"),
            )
        }
        val NINE: LocalTime = LocalTime.of(9, 0)
    }
}

fun JSONObject.words(name: String): List<String> = optJSONArray(name)?.let { all -> List(all.length()) { all.getString(it) } }.orEmpty()
fun JSONObject.objects(name: String): List<JSONObject> = optJSONArray(name)?.let { all -> List(all.length()) { all.getJSONObject(it) } }.orEmpty()
inline fun <reified T : Enum<T>> named(name: String, other: T): T = enumValues<T>().find { it.name == name } ?: other
fun zoneOf(name: String): ZoneId? = try { ZoneId.of(name) } catch (_: java.time.DateTimeException) { null }

/** One time that an event happens, on the clock of the phone. [key] is its start in the time of the event. */
data class Shown(val event: Event, val start: LocalDateTime, val end: LocalDateTime, val key: LocalDateTime, /** A to-do of an earlier day. */ val late: Boolean = false) {
    val day: LocalDate get() = start.toLocalDate()
    val lastDay: LocalDate get() = if (end == start) day else end.minusNanos(1).toLocalDate()
    val done get() = key in event.done
    fun touches(from: LocalDate, to: LocalDate) = day <= to && lastDay >= from
}

/** How something repeats, as calendar files say it. */
class Rule private constructor(
    val every: ChronoUnit, val step: Int, private val days: List<Pair<Int, DayOfWeek>>, private val dates: List<Int>, private val months: List<Int>, private val places: List<Int>,
    val until: String, val count: Int?, private val first: DayOfWeek,
) {
    val weekdays get() = days.map { it.second }
    val simple get() = dates.isEmpty() && months.isEmpty() && places.isEmpty() && days.all { it.first == 0 } && (days.isEmpty() || every == ChronoUnit.WEEKS)

    /** The last moment that counts, in the time of the event. */
    fun last(own: ZoneId): LocalDateTime? = when {
        until.isEmpty() -> null
        'T' !in until -> Ics.date(until)?.atTime(LocalTime.MAX)
        until.endsWith("Z") -> Ics.time(until.dropLast(1))?.atZone(ZoneOffset.UTC)?.withZoneSameInstant(own)?.toLocalDateTime()
        else -> Ics.time(until)
    }

    fun dates(start: LocalDateTime, from: LocalDate, to: LocalDate, birthday: Boolean, own: ZoneId): List<LocalDateTime> {
        val begin = start.toLocalDate(); val last = last(own)
        val out = ArrayList<LocalDateTime>()
        val base = when (every) { ChronoUnit.WEEKS -> begin.with(TemporalAdjusters.previousOrSame(first)); ChronoUnit.MONTHS -> begin.withDayOfMonth(1); ChronoUnit.YEARS -> begin.withDayOfYear(1); else -> begin }
        // Without a number of times the walk can begin near the days that are asked for.
        var turn = if (count == null && from > begin) (every.between(base, from) / step - 1).coerceAtLeast(0) else 0L
        var found = 0; var empty = 0
        while (empty < 1500) {
            val period = base.plus(turn++ * step, every)
            if (period > to) break
            var any = false
            for (day in place(inside(period, begin, birthday))) {
                if (day < begin) continue
                val at = day.atTime(start.toLocalTime())
                if (last != null && at > last) return out
                any = true; found++
                if (count != null && found > count) return out
                if (day in from..to) out += at
            }
            if (any) empty = 0 else empty++
        }
        return out
    }

    private fun place(all: List<LocalDate>): List<LocalDate> = if (places.isEmpty()) all else places.mapNotNull { all.getOrNull(if (it > 0) it - 1 else all.size + it) }.distinct().sorted()

    private fun inside(period: LocalDate, begin: LocalDate, birthday: Boolean): List<LocalDate> = when (every) {
        ChronoUnit.DAYS -> listOf(period).filter { day -> (months.isEmpty() || day.monthValue in months) && (days.isEmpty() || days.any { it.second == day.dayOfWeek }) && (dates.isEmpty() || dates.any { it == day.dayOfMonth || day.lengthOfMonth() + it + 1 == day.dayOfMonth }) }
        ChronoUnit.WEEKS -> (weekdays.ifEmpty { listOf(begin.dayOfWeek) }).distinct().map { period.with(TemporalAdjusters.nextOrSame(it)) }.filter { months.isEmpty() || it.monthValue in months }.sorted()
        ChronoUnit.MONTHS -> if (months.isEmpty() || period.monthValue in months) month(YearMonth.from(period), begin, birthday) else emptyList()
        else -> if (months.isEmpty() && dates.isEmpty() && days.isNotEmpty()) days.flatMap { (n, day) -> picks(period, period.withDayOfYear(period.lengthOfYear()), n, day) }.distinct().sorted()
            else months.ifEmpty { listOf(begin.monthValue) }.sorted().flatMap { month(YearMonth.of(period.year, it), begin, birthday) }
    }

    private fun month(month: YearMonth, begin: LocalDate, birthday: Boolean): List<LocalDate> = when {
        dates.isNotEmpty() -> dates.map { if (it > 0) it else month.lengthOfMonth() + it + 1 }.filter { it in 1..month.lengthOfMonth() }.distinct().sorted().map(month::atDay).filter { day -> days.isEmpty() || days.any { it.second == day.dayOfWeek } }
        days.isNotEmpty() -> days.flatMap { (n, day) -> picks(month.atDay(1), month.atEndOfMonth(), n, day) }.distinct().sorted()
        begin.dayOfMonth <= month.lengthOfMonth() -> listOf(month.atDay(begin.dayOfMonth))
        birthday -> listOf(month.atEndOfMonth())
        else -> emptyList()
    }

    /** All the Mondays between two days, or only the second one, or the last. */
    private fun picks(from: LocalDate, to: LocalDate, n: Int, day: DayOfWeek): List<LocalDate> {
        val all = generateSequence(from.with(TemporalAdjusters.nextOrSame(day))) { it.plusWeeks(1) }.takeWhile { it <= to }.toList()
        return if (n == 0) all else listOfNotNull(all.getOrNull(if (n > 0) n - 1 else all.size + n))
    }

    companion object {
        val DAYS = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")
        private val known = HashMap<String, Rule?>()
        @Synchronized fun read(text: String): Rule? = if (text in known) known[text] else parse(text).also { if (known.size > 500) known.clear(); known[text] = it }

        private fun parse(text: String): Rule? {
            val parts = text.uppercase().split(';').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
            if (parts.keys.any { it !in setOf("FREQ", "INTERVAL", "BYDAY", "BYMONTHDAY", "BYMONTH", "BYSETPOS", "UNTIL", "COUNT", "WKST") }) return null
            val numbers = listOf("BYMONTHDAY", "BYMONTH", "BYSETPOS").map { name -> parts[name]?.split(',')?.map { it.toIntOrNull() ?: return null }.orEmpty() }
            fun day(name: String) = DAYS.indexOf(name).takeIf { it >= 0 }?.let { DayOfWeek.of(it + 1) }
            val every = when (parts["FREQ"]) { "DAILY" -> ChronoUnit.DAYS; "WEEKLY" -> ChronoUnit.WEEKS; "MONTHLY" -> ChronoUnit.MONTHS; "YEARLY" -> ChronoUnit.YEARS; else -> return null }
            val days = parts["BYDAY"]?.split(',')?.map { (it.dropLast(2).ifEmpty { "0" }.toIntOrNull() ?: return null) to (day(it.takeLast(2)) ?: return null) }.orEmpty()
            return Rule(every, (parts["INTERVAL"]?.toIntOrNull() ?: 1).coerceIn(1, 1000), days, numbers[0], numbers[1], numbers[2], parts["UNTIL"].orEmpty(), parts["COUNT"]?.toIntOrNull(), parts["WKST"]?.let(::day) ?: DayOfWeek.MONDAY)
        }

        fun write(every: ChronoUnit, step: Int = 1, days: List<DayOfWeek> = emptyList(), until: LocalDate? = null, count: Int? = null) = listOfNotNull(
            "FREQ=" + when (every) { ChronoUnit.DAYS -> "DAILY"; ChronoUnit.WEEKS -> "WEEKLY"; ChronoUnit.MONTHS -> "MONTHLY"; else -> "YEARLY" }, if (step > 1) "INTERVAL=$step" else null,
            if (days.isNotEmpty()) "BYDAY=" + days.sorted().joinToString(",") { DAYS[it.value - 1] } else null, until?.let { "UNTIL=" + Ics.write(it) }, count?.let { "COUNT=$it" },
        ).joinToString(";")

        /** The same rule with another end. */
        fun until(rule: String, last: LocalDate?) = (rule.split(';').filter { !it.startsWith("UNTIL") && !it.startsWith("COUNT") } + listOfNotNull(last?.let { "UNTIL=" + Ics.write(it) })).joinToString(";")
    }
}
