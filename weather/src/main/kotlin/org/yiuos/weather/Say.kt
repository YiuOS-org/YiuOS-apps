package org.yiuos.weather

import org.yiuos.shared.Symbols
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** [where] is true while Weather may look where the phone is. [renew] is in hours, and 0 is only when the app opens. */
data class Options(val fahrenheit: Boolean = false, val wind: String = "km/h", val inches: Boolean = false, val rain: Boolean = true, val morning: Boolean = false, val strong: Boolean = true, val where: Boolean = true, val renew: Int = 1)

/** Numbers and times in words, the way the person likes them. */
class Say(private val o: Options, private val h24: Boolean) {
    private fun zoned(at: Long, zone: ZoneId) = Instant.ofEpochSecond(at).atZone(zone)
    fun hourOf(at: Long, zone: ZoneId) = zoned(at, zone).hour
    fun time(at: Long, zone: ZoneId): String = zoned(at, zone).format(if (h24) H24 else H12)
    /** Only the hour, for narrow places. */
    fun hour(at: Long, zone: ZoneId): String = zoned(at, zone).let { if (h24 && it.minute == 0) "${it.hour}" else if (h24) it.format(H24) else it.format(if (it.minute == 0) SHORT12 else H12) }
    fun degrees(c: Double) = (if (o.fahrenheit) c * 9 / 5 + 32 else c).roundToInt()
    fun warm(c: Double) = degrees(c).let { "${if (it < 0) "−" else ""}${abs(it)}°" }
    fun wind(kmh: Double) = when (o.wind) { "m/s" -> "${(kmh / 3.6).roundToInt()} m/s"; "Beaufort" -> "Beaufort ${beaufort(kmh)}"; else -> "${kmh.roundToInt()} km/h" }
    fun wet(mm: Double) = if (o.inches) (if (mm < .1) "0 in" else "%.2f in".format(Locale.ROOT, mm / 25.4)) else if (mm < .05) "0 mm" else if (mm >= 10) "${mm.roundToInt()} mm" else "%.1f mm".format(Locale.ROOT, mm).replace(".0 ", " ")
    fun from(degrees: Int) = WINDS[Math.floorMod((degrees / 45.0).roundToInt(), 8)]
    fun long(seconds: Long) = "${seconds / 3600} h ${seconds % 3600 / 60} min"
    fun sun(uv: Double) = "${uv.roundToInt()}, ${when (uv.roundToInt()) { in 0..2 -> "low"; in 3..5 -> "medium"; in 6..7 -> "high"; in 8..10 -> "very high"; else -> "extreme" }}"
    fun cream(uv: Double) = when (uv.roundToInt()) { in 0..2 -> "No cream needed"; in 3..5 -> "Cream at midday"; in 6..7 -> "Cream and a hat"; else -> "Stay in the shade" }
    fun air(index: Int) = when { index <= 20 -> "Good"; index <= 40 -> "Fair"; index <= 60 -> "Medium"; index <= 80 -> "Poor"; index <= 100 -> "Very poor"; else -> "Extremely poor" }
    fun sport(index: Int) = when { index <= 40 -> "Fine for sport outside."; index <= 60 -> "Fine for most people outside."; index <= 80 -> "Better do sport inside."; else -> "Stay inside if you can." }
    fun pollen(name: String, grains: Double): String { val (low, much) = when (name) { "Olive" -> 50 to 200; "Grass" -> 20 to 50; else -> 50 to 100 }; return if (grains < 1) "None" else if (grains < low) "Low" else if (grains < much) "Medium" else "High" }
    fun pollen(all: Map<String, Double?>): String { val known = all.mapNotNull { (n, v) -> v?.let { n to pollen(n, it) } }; val much = known.filter { it.second == "High" || it.second == "Medium" }; return if (known.isEmpty()) "" else if (much.isNotEmpty()) "${much.joinToString(" and ") { it.first.lowercase() }} pollen".replaceFirstChar(Char::uppercase) else "Very little pollen" }
    fun day(day: Day, now: Long, zone: ZoneId): String = if (day.date == Instant.ofEpochMilli(now).atZone(zone).toLocalDate()) "Today" else day.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    fun there(zone: ZoneId, mine: ZoneId, now: Long): String { val at = Instant.ofEpochMilli(now); return if (zone.rules.getOffset(at) == mine.rules.getOffset(at)) "Same time" else "${time(now / 1000, zone)} there" }

    companion object {
        private val H24 = DateTimeFormatter.ofPattern("H:mm", Locale.ENGLISH); private val H12 = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH); private val SHORT12 = DateTimeFormatter.ofPattern("h a", Locale.ENGLISH)
        private val WINDS = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")
        fun beaufort(kmh: Double) = listOf(1, 6, 12, 20, 29, 39, 50, 62, 75, 89, 103, 118).count { kmh >= it }
    }
}

/** What it says today is good for. [now] is false when it should wait. */
data class Good(val name: String, val why: String, val now: Boolean, val symbol: Symbols? = null)

/** What a person does with a forecast. */
object Advice {
    /** Rain, snow or a storm from [start] until [end], in seconds. [end] is null when the forecast ends before it does. */
    class Fall(val start: Long, val end: Long?, val kind: Kind) { val name get() = when (kind) { Kind.Snow -> "Snow"; Kind.Storm -> "Thunderstorm"; else -> "Rain" } }

    /** The next one, or the one that is falling now. One dry hour in between does not count. */
    fun fall(hours: List<Hour>): Fall? {
        val first = hours.indexOfFirst { it.falls }; if (first < 0) return null; var last = first
        for (i in first + 1..hours.lastIndex) if (hours[i].falls && i - last <= 2) last = i
        val kinds = hours.subList(first, last + 1).filter { it.falls }.map { it.kind }
        return Fall(hours[first].at, hours.getOrNull(last + 1)?.at, if (Kind.Storm in kinds) Kind.Storm else if (kinds.count { it == Kind.Snow } * 2 > kinds.size) Kind.Snow else Kind.Rain)
    }

    /** At least twelve hours, and always the whole of today. */
    private fun soon(f: Forecast, now: Long): List<Hour> { val ahead = f.ahead(now); val today = f.date(now); return ahead.filterIndexed { i, h -> i < 12 || f.date(h.at * 1000) == today } }
    private fun falls(f: Forecast, now: Long): Fall? { val first = soon(f, now).firstOrNull { it.falls } ?: return null; return fall(f.ahead(now))?.takeIf { it.start == first.at } }
    private fun on(at: Long, now: Long, f: Forecast, say: Say): String { val days = f.date(at * 1000).toEpochDay() - f.date(now).toEpochDay(); return if (days == 0L) "" else if (days == 1L) "tomorrow" else "on " + f.date(at * 1000).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH) }
    /** It begins after midnight and is over before the day begins. */
    private fun asleep(fall: Fall, now: Long, f: Forecast, say: Say) = !nowIn(fall, now) && fall.end != null && fall.end - fall.start < 8 * 3600 && say.hourOf(fall.start, f.zone) in 0..5 && say.hourOf(fall.end, f.zone) <= 7
    private fun nowIn(fall: Fall, now: Long) = fall.start <= now / 1000

    /** One sentence to act on, and one line under it. */
    fun main(f: Forecast, now: Long, say: Say): Pair<String, String> {
        val soon = soon(f, now); val fall = falls(f, now); if (soon.isEmpty()) return "No forecast" to ""
        if (fall != null && asleep(fall, now, f, say)) return "${fall.name} in the night" to "From ${say.time(fall.start, f.zone)} to ${say.time(fall.end!!, f.zone)}, then it is dry"
        if (fall != null) {
            val take = if (fall.kind == Kind.Snow) "Dress warm." else "Take an umbrella."
            val stop = fall.end?.let { end -> "It stops ${on(end, now, f, say).let { if (it.isEmpty()) "" else "$it " }}around ${say.time(end, f.zone)}" } ?: "It goes on for days"
            return if (nowIn(fall, now)) "$take ${when (fall.kind) { Kind.Snow -> "It is snowing"; Kind.Storm -> "There is a thunderstorm"; else -> "It is raining" }}" to stop
            else "$take ${fall.name} likely ${on(fall.start, now, f, say).let { if (it.isEmpty()) "" else "$it " }}at ${say.time(fall.start, f.zone)}" to stop
        }
        val may = soon.firstOrNull { it.may }; if (may != null) return "It may rain ${if (may.at <= now / 1000) "now" else "at ${say.time(may.at, f.zone)}"}" to "Perhaps take an umbrella"
        val next = fall(f.ahead(now)); val later = if (next == null) "No rain in the next days" else "${next.name} again ${on(next.start, now, f, say)} at ${say.time(next.start, f.zone)}"
        val gust = soon.take(12).maxOf { it.gust }; val feels = f.now(now).feels; val hot = soon.take(12).maxOf { it.feels }; val hour = say.hourOf(now / 1000, f.zone)
        val evening = soon.filter { f.date(it.at * 1000) == f.date(now) && say.hourOf(it.at, f.zone) >= 19 }.minOfOrNull { it.feels }
        return when {
            gust >= 60 -> "Dry, but windy. Gusts of ${say.wind(gust)}"
            hot >= 35 -> if (hour < 15) "Very hot. Stay out of the sun at midday" else "Very hot. Drink enough water"
            else -> dry(feels, if (hour < 19) evening else null)
        } to later
    }
    private fun dry(feels: Double, evening: Double?) = when { feels < 5 -> "Dry and cold. Dress warm"; feels < 16 -> "Dry. Take a jacket"; evening != null && evening < 14 -> "Dry. Take a jacket for the evening"; feels < 25 -> "Dry and mild"; else -> "Dry and warm" }

    /** For a card or a small widget. */
    fun short(f: Forecast, now: Long, say: Say): String {
        val fall = falls(f, now); val soon = soon(f, now); if (soon.isEmpty()) return "No forecast"; val next = soon.take(12); val wind = next.maxOf { it.wind }
        if (fall != null && asleep(fall, now, f, say)) return "${fall.name} in the night"
        if (fall != null) return if (nowIn(fall, now)) when (fall.kind) { Kind.Snow -> "Snowing"; Kind.Storm -> "Thunderstorm"; else -> "Raining" } + (fall.end?.let { " until ${say.time(it, f.zone)}" } ?: "") else "${fall.name} ${on(fall.start, now, f, say).let { if (it.isEmpty()) "" else "$it " }}at ${say.time(fall.start, f.zone)}"
        if (wind >= 38 || next.maxOf { it.gust } >= 60) return "Windy, ${say.wind(wind)}"
        val hour = say.hourOf(now / 1000, f.zone); return if (hour in 5..17) "Dry all day" else if (hour in 18..22) "Dry this evening" else "Dry tonight"
    }

    /** When to have an umbrella, or null for no need. */
    fun umbrella(f: Forecast, now: Long, say: Say): String? { val fall = falls(f, now)?.takeIf { !asleep(it, now, f, say) } ?: return null; val end = fall.end?.let { say.hour(it, f.zone) }; return if (nowIn(fall, now)) if (end == null) "All day" else "Until $end" else "From ${say.hour(fall.start, f.zone)}" + if (end == null) "" else " to $end" }

    internal fun next(f: Forecast, now: Long) = falls(f, now)

    fun day(f: Forecast, day: Day, say: Say): String {
        val hours = f.of(day); val fall = fall(hours); if (hours.isEmpty()) return ""
        if (fall != null) { val again = hours.any { it.falls && fall.end != null && it.at > fall.end }; val take = if (fall.kind == Kind.Snow) "Dress warm" else "Take an umbrella"
            return (if (again) "${fall.name} at times" else "${fall.name} from ${say.hour(fall.start, f.zone)}" + (fall.end?.let { " to ${say.hour(it, f.zone)}" } ?: "")) + ". $take" }
        if (day.gust >= 60) return "Dry, but windy. Gusts of ${say.wind(day.gust)}"; val parts = f.parts(day); if (hours.maxOf { it.feels } >= 35) return "Very hot. Stay out of the sun at midday"
        return if (hours.any { it.may }) "It may rain. Perhaps take an umbrella" else dry(parts[1].second.feels, parts[2].second.feels)
    }

    fun good(f: Forecast, now: Long, say: Say): List<Good> {
        val ahead = f.ahead(now); if (ahead.isEmpty()) return emptyList(); val fall = fall(ahead); val here = ahead.first(); val before = fall?.let { it.start - 3600 }
        // Clothes need three hours of light without rain, and no storm that takes them away.
        fun fine(h: Hour) = h.light && !h.falls && !h.may && h.gust < 60
        val dry = run { var i = 0; while (i < ahead.size) { if (!fine(ahead[i])) { i++; continue }; var j = i; while (j < ahead.size && fine(ahead[j])) j++; val before1 = if (ahead.getOrNull(j)?.falls == true) 1 else 0; if (j - before1 - i >= 3) return@run i to j - before1; i = j }; null }
        val clothes = if (dry == null) Good("Drying clothes", "Not in the next days", false) else { val start = ahead[dry.first].at; val end = ahead.getOrNull(dry.second)?.at ?: (ahead.last().at + 3600)
            if (dry.first == 0) Good("Drying clothes", "Until ${say.time(end, f.zone)}", true) else Good("Drying clothes", "Dry again ${on(start, now, f, say).let { if (it.isEmpty()) "today" else it }} from ${say.time(start, f.zone)}", false) }
        val feel = f.now(now).feels; val word = if (feel < 12) "cold" else if (feel < 25) "mild" else "warm"
        val walk = when {
            here.falls -> Good("A walk", "${fall!!.name} until ${fall.end?.let { say.time(it, f.zone) } ?: "tomorrow"}", false)
            here.gust >= 60 -> Good("A walk", "Too windy now", false); feel >= 35 -> Good("A walk", "Too hot now", false); feel < -8 -> Good("A walk", "Too cold now", false)
            before != null && before <= now / 1000 -> Good("A walk", "${fall.name} at ${say.time(fall.start, f.zone)}", false)
            before != null && before - now / 1000 < 12 * 3600 -> Good("A walk", "Dry and $word until ${say.time(before, f.zone)}", true)
            else -> Good("A walk", "Dry and $word for hours", true)
        }
        val date = f.date(now); fun wet(days: Long) = f.hours.any { it.falls && it.at + 3600 > now / 1000 && f.date(it.at * 1000) == date.plusDays(days) }
        val car = when { wet(0) -> Good("Washing the car", if (wet(1)) "Rain today and tomorrow" else "Rain today, dry from tomorrow", false); wet(1) -> Good("Washing the car", "Rain tomorrow", false)
            else -> Good("Washing the car", if (fall == null) "No rain in the next days" else "Dry until ${f.date(fall.start * 1000).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}", true) }
        return listOf(clothes.copy(symbol = Symbols.Home), walk.copy(symbol = Symbols.User), car.copy(symbol = Symbols.Drop))
    }
}

/** The words of the widgets. */
class Face(val warm: String, val kind: Kind, val line: String, val short: String, val take: String, val time: String, val strip: String, val hours: List<One>) {
    class One(val name: String, val kind: Kind, val warm: String)

    companion object {
        fun of(f: Forecast, now: Long, say: Say): Face {
            val n = f.now(now); val fall = Advice.next(f, now); val short = Advice.short(f, now, say); val umbrella = Advice.umbrella(f, now, say); val minutes = fall?.let { (it.start - now / 1000) / 60 } ?: 0; val snow = fall?.kind == Kind.Snow
            val strip = if (fall == null || minutes <= 0) short else "${fall.name} in " + when { minutes < 45 -> "half an hour"; minutes < 90 -> "an hour"; else -> "${(minutes + 30) / 60} hours" }
            // Four hours that tell the most: spread out, and the one when the rain begins is always there.
            val ahead = f.ahead(now).drop(1).take(14); val spread = listOf(2, 5, 8, 10).mapNotNull { ahead.getOrNull(it) }; val begins = ahead.find { it.at == fall?.start }
            val hours = if (begins == null || begins in spread || spread.isEmpty()) spread else (spread - spread.minBy { abs(it.at - begins.at) } + begins).sortedBy { it.at }
            return Face(say.warm(n.warm), if (fall != null) fall.kind else n.kind, if (fall == null || umbrella == null) Advice.main(f, now, say).first else "${if (snow) "Dress warm" else "Take an umbrella"}. $short", short, if (umbrella == null) "Leave it" else "Take it", umbrella ?: short, strip, hours.map { One(say.hour(it.at, f.zone), it.kind, say.warm(it.warm)) })
        }
    }
}

/** [key] is kept, so that nothing is told twice. */
data class Notice(val key: String, val title: String, val text: String)

object Notices {
    private const val HOUR = 3_600_000L
    private fun awake(hour: Int) = hour in 8..21
    private fun known(fall: Advice.Fall, told: Set<String>) = told.any { it.startsWith("rain ") && it.split(' ').let { (_, start, end) -> fall.start in start.toLong() - 3 * 3600..end.toLong() } }

    fun due(f: Forecast, place: String, o: Options, told: Set<String>, now: Long, say: Say): List<Notice> {
        val ahead = f.ahead(now); if (ahead.isEmpty() || now - f.read > 12 * HOUR) return emptyList(); val out = mutableListOf<Notice>(); val hour = say.hourOf(now / 1000, f.zone); val minute = (now / 60_000 % 60).toInt(); val today = f.date(now)
        if (o.morning && hour * 60 + minute in 450 until 540 && "morning $today" !in told) { val day = f.today(now); if (day != null) out += Notice("morning $today", Advice.main(f, now, say).first, "$place. High ${say.warm(day.high)}, low ${say.warm(day.low)}") }
        val fall = Advice.fall(ahead)
        if (o.rain && awake(hour) && fall != null && fall.start * 1000 > now && fall.start * 1000 - now <= HOUR && !known(fall, told))
            out += Notice("rain ${fall.start} ${fall.end ?: (fall.start + 24 * 3600)}", "${fall.name} at ${say.time(fall.start, f.zone)}", "$place. ${if (fall.kind == Kind.Snow) "Dress warm" else "Take an umbrella"}. " + (fall.end?.let { "It stops around ${say.time(it, f.zone)}" } ?: "It goes on for days"))
        if (o.strong && awake(hour)) {
            val next = ahead.filter { it.at * 1000 > now }.take(24); val from = "From the forecast, not an official warning"
            fun on(h: Hour) = if (f.date(h.at * 1000) == today) "today" else "tomorrow"
            fun add(name: String, h: Hour?, title: String, text: String) { if (h != null) { val key = "$name ${f.date(h.at * 1000)}"; if (key !in told) out += Notice(key, title, "$place. $text. $from") } }
            next.firstOrNull { it.gust >= 75 }?.let { h -> val top = next.maxOf { it.gust }; add("wind", h, "Strong wind ${on(h)} at ${say.time(h.at, f.zone)}", "Gusts of ${say.wind(top)}") }
            next.firstOrNull { it.warm >= 38 }?.let { h -> add("heat", h, "Great heat ${on(h)}", "Up to ${say.warm(next.maxOf { it.warm })}") }
            if (ahead.first().warm > 0) next.firstOrNull { it.warm <= -1 }?.let { h -> add("frost", h, "Frost ${on(h)} at ${say.time(h.at, f.zone)}", "Down to ${say.warm(next.minOf { it.warm })}") }
        }
        return out
    }

    /** When there may be something to tell, or null. */
    fun next(f: Forecast, o: Options, told: Set<String>, now: Long): Long? {
        val times = mutableListOf<Long>()
        if (o.morning) { val at = Instant.ofEpochMilli(now).atZone(f.zone).with(java.time.LocalTime.of(7, 30)); times += (if (at.toInstant().toEpochMilli() > now) at else at.plusDays(1)).toInstant().toEpochMilli() }
        if (o.rain) Advice.fall(f.ahead(now))?.takeIf { !known(it, told) }?.let { fall -> val at = fall.start * 1000 - HOUR; if (at > now && awake(Instant.ofEpochMilli(at).atZone(f.zone).hour)) times += at }
        return times.minOrNull()
    }
}
