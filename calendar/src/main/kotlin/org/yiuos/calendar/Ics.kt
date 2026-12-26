package org.yiuos.calendar

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.zone.ZoneOffsetTransitionRule

/** Calendar files, the way every calendar app reads and writes them (RFC 5545). */
object Ics {
    private val DATE = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    fun write(day: LocalDate): String = day.format(DATE)
    fun date(text: String): LocalDate? = try { LocalDate.parse(text.take(8), DATE) } catch (_: DateTimeException) { null }
    fun time(text: String): LocalDateTime? = try { LocalDateTime.parse(text, TIME) } catch (_: DateTimeException) { null }
    fun isCalendar(text: String) = text.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("BEGIN:VCALENDAR", true)

    // Writing

    private fun escape(text: String) = text.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r\n", "\n").replace("\n", "\\n")
    private fun quote(text: String) = '"' + text.replace('"', '\'').replace(Regex("\\p{Cntrl}"), " ") + '"'

    /** Lines are at most 75 bytes long. A letter is never cut in two. */
    private fun StringBuilder.line(text: String) {
        var bytes = 0; var i = 0
        while (i < text.length) {
            val letter = text.codePointAt(i); val part = String(Character.toChars(letter)); val size = part.toByteArray().size
            if (bytes + size > 73) { append("\r\n "); bytes = 1 }
            append(part); bytes += size; i += part.length
        }
        append("\r\n")
    }

    /** [paper] gives the bytes of a file, when files go along. [calendar] tells the name of the calendar in a file with everything. */
    fun write(events: List<Event>, stamp: String = Instant.now().atOffset(ZoneOffset.UTC).format(TIME) + "Z", calendar: ((Event) -> String)? = null, paper: ((Paper) -> ByteArray?)? = null, method: String = "") = buildString {
        line("BEGIN:VCALENDAR"); line("VERSION:2.0"); line("PRODID:-//YiuOS//Calendar//EN"); if (method.isNotEmpty()) line("METHOD:$method")
        for (zone in events.filter { !it.allDay }.mapNotNull { zoneOf(it.zone) }.filter { it.rules.isFixedOffset.not() }.distinct()) zone(zone, events.minOf { it.start.year })
        for (event in events) event(event, stamp, calendar?.invoke(event), paper)
        line("END:VCALENDAR")
    }

    private fun StringBuilder.at(name: String, at: LocalDateTime, event: Event) = when {
        event.allDay -> line("$name;VALUE=DATE:${write(at.toLocalDate())}")
        zoneOf(event.zone) == null -> line("$name:${at.format(TIME)}")
        zoneOf(event.zone)!!.rules.isFixedOffset -> line("$name:${at.atZone(zoneOf(event.zone)).withZoneSameInstant(ZoneOffset.UTC).format(TIME)}Z")
        else -> line("$name;TZID=${event.zone}:${at.format(TIME)}")
    }

    private fun StringBuilder.event(event: Event, stamp: String, calendar: String?, paper: ((Paper) -> ByteArray?)?) {
        line("BEGIN:VEVENT"); line("UID:${event.uid}"); line("DTSTAMP:$stamp")
        event.instead?.let { at("RECURRENCE-ID", it, event) }
        at("DTSTART", event.start, event); if (event.end > event.start) at("DTEND", event.end, event)
        line("SUMMARY:${escape(event.title)}")
        if (event.rule.isNotEmpty()) line("RRULE:" + rule(event))
        for (skip in event.skip.sorted()) at("EXDATE", skip, event)
        if (event.place.isNotEmpty()) line("LOCATION:${escape(event.place)}")
        if (event.notes.isNotEmpty()) line("DESCRIPTION:${escape(event.notes)}")
        if (event.host.isNotEmpty()) line("ORGANIZER:${link(event.host)}")
        for (person in event.people) line("ATTENDEE;CN=${quote(person.name)};PARTSTAT=${person.answer.code}${if (person.answer == Answer.None) ";RSVP=TRUE" else ""}:${link(person.link)}")
        if (event.type != Type.Event) line("X-YIUOS-KIND:${event.type.name.uppercase()}")
        for (done in event.done.sorted()) line("X-YIUOS-DONE:${done.format(TIME)}")
        if (event.sticker.isNotEmpty()) line("X-YIUOS-STICKER:${escape(event.sticker)}")
        if (event.count) line("X-YIUOS-COUNT:1")
        if (event.answer != Answer.None) line("X-YIUOS-ANSWER:${event.answer.code}")
        if (calendar != null) line("X-YIUOS-CALENDAR:${escape(calendar)}")
        if (paper != null) for (file in event.files) paper(file)?.let { line("ATTACH;ENCODING=BASE64;VALUE=BINARY;X-FILENAME=${quote(file.name)}:${java.util.Base64.getEncoder().encodeToString(it)}") }
        for (line in event.extra.split('\n')) if (line.isNotEmpty()) line(line)
        for (minutes in event.tell) { line("BEGIN:VALARM"); line("ACTION:DISPLAY"); line("DESCRIPTION:${escape(event.title)}"); line("TRIGGER:" + trigger(if (event.allDay) minutes - 540 else minutes)); line("END:VALARM") }
        line("END:VEVENT")
    }

    /** With whole days the last day has no time, and otherwise it needs one in UTC. */
    private fun rule(event: Event): String = event.rule.split(';').joinToString(";") { part ->
        if (!part.startsWith("UNTIL=")) return@joinToString part
        val text = part.drop(6)
        when { event.allDay -> "UNTIL=" + text.take(8); 'T' in text -> part; else -> "UNTIL=" + (date(text) ?: return@joinToString part).atTime(23, 59, 59).atZone(zoneOf(event.zone) ?: ZoneOffset.UTC).withZoneSameInstant(ZoneOffset.UTC).format(TIME) + "Z" }
    }

    private fun trigger(before: Int): String {
        val minutes = kotlin.math.abs(before)
        return (if (before > 0) "-" else "") + when { minutes % 1440 == 0 && minutes > 0 -> "P${minutes / 1440}D"; minutes % 60 == 0 && minutes > 0 -> "PT${minutes / 60}H"; else -> "PT${minutes}M" }
    }

    private fun link(text: String) = when { ':' in text -> text; '@' in text -> "mailto:$text"; else -> "tel:" + text.filter { it.isDigit() || it == '+' } }

    /** Tells other apps when the clocks change in [zone]. */
    private fun StringBuilder.zone(zone: ZoneId, year: Int) {
        line("BEGIN:VTIMEZONE"); line("TZID:$zone")
        val rules = zone.rules
        fun offset(offset: ZoneOffset) = offset.id.let { if (it == "Z") "+0000" else it.replace(":", "") }
        fun part(kind: String, start: LocalDateTime, from: ZoneOffset, to: ZoneOffset, rule: ZoneOffsetTransitionRule?) {
            line("BEGIN:$kind"); line("DTSTART:${start.format(TIME)}"); line("TZOFFSETFROM:${offset(from)}"); line("TZOFFSETTO:${offset(to)}")
            if (rule != null) line("RRULE:FREQ=YEARLY;BYMONTH=${rule.month.value}" + when {
                rule.dayOfWeek == null -> ";BYMONTHDAY=${rule.dayOfMonthIndicator}"
                rule.dayOfMonthIndicator < 0 || rule.dayOfMonthIndicator + 6 >= rule.month.maxLength() -> ";BYDAY=-1${Rule.DAYS[rule.dayOfWeek.value - 1]}"
                else -> ";BYDAY=${(rule.dayOfMonthIndicator + 6) / 7}${Rule.DAYS[rule.dayOfWeek.value - 1]}"
            })
            line("END:$kind")
        }
        if (rules.transitionRules.isEmpty()) { val at = LocalDateTime.of(year.coerceAtMost(1970), 1, 1, 0, 0); val now = rules.getOffset(Instant.now()); part("STANDARD", at, now, now, null) }
        else for (rule in rules.transitionRules) { val change = rule.createTransition(year - 1); part(if (rules.isDaylightSavings(change.instant.plusSeconds(1))) "DAYLIGHT" else "STANDARD", change.dateTimeBefore, change.offsetBefore, change.offsetAfter, rule) }
        line("END:VTIMEZONE")
    }

    // Reading

    private class Line(val raw: String, val name: String, val with: Map<String, String>, val value: String)
    private fun lines(text: String): List<Line> = text.replace("\r\n", "\n").replace('\r', '\n').replace(Regex("\n[ \t]"), "").split('\n').mapNotNull { raw ->
        // The first colon outside of quotes ends the name.
        var quoted = false; var end = -1; val cuts = ArrayList<Int>()
        for ((i, letter) in raw.withIndex()) { if (letter == '"') quoted = !quoted else if (!quoted && letter == ';') cuts += i else if (!quoted && letter == ':') { end = i; break } }
        if (end < 1) return@mapNotNull null
        val parts = (listOf(-1) + cuts + end).zipWithNext { a, b -> raw.substring(a + 1, b) }
        Line(raw, parts[0].uppercase(), parts.drop(1).filter { '=' in it }.associate { it.substringBefore('=').uppercase() to it.substringAfter('=').trim('"') }, raw.substring(end + 1))
    }
    private fun plain(text: String): String { val out = StringBuilder(); var i = 0; while (i < text.length) { val c = text[i++]; if (c == '\\' && i < text.length) { val n = text[i++]; out.append(if (n == 'n' || n == 'N') '\n' else n) } else out.append(c) }; return out.toString() }

    private fun zone(name: String): String? {
        zoneOf(name)?.let { return name }
        // Some programs put their own name before the zone, and Windows has other names.
        val parts = name.split('/')
        for (n in 2..3) if (parts.size > n) { val end = parts.takeLast(n).joinToString("/"); if (zoneOf(end) != null) return end }
        return try { android.icu.util.TimeZone.getIDForWindowsID(name, "001") } catch (_: RuntimeException) { null }
    }

    private class At(val at: LocalDateTime, val allDay: Boolean, val zone: String)
    private fun at(line: Line, value: String = line.value): At? = when {
        value.length == 8 -> date(value)?.let { At(it.atStartOfDay(), true, "") }
        value.endsWith("Z") -> time(value.dropLast(1))?.let { At(it, false, "UTC") }
        else -> time(value)?.let { At(it, false, line.with["TZID"]?.let(::zone).orEmpty()) }
    }
    /** Minutes of a length such as -P1DT2H. */
    private fun minutes(text: String): Int? {
        val hit = Regex("([+-])?P(?:(\\d+)W)?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?").matchEntire(text.trim()) ?: return null
        val n = hit.groupValues.drop(2).map { it.toLongOrNull() ?: 0 }
        val all = n[0] * 10080 + n[1] * 1440 + n[2] * 60 + n[3] + n[4] / 60
        return (if (hit.groupValues[1] == "-") -all else all).coerceIn(-5_256_000, 5_256_000).toInt()
    }

    class Read(val event: Event, val calendar: String?, val papers: List<Pair<String, ByteArray>>)
    fun read(text: String, here: ZoneId): List<Event> = readAll(text, here).map { it.event }

    /** Events and to-dos in [text]. What cannot be understood is left out. */
    fun readAll(text: String, here: ZoneId): List<Read> {
        val out = ArrayList<Read>(); val all = lines(text); var i = 0
        while (i < all.size) {
            val line = all[i++]
            if (line.name != "BEGIN" || line.value.uppercase() !in setOf("VEVENT", "VTODO")) continue
            val kind = line.value.uppercase(); val own = ArrayList<Line>(); val parts = ArrayList<List<Line>>()
            while (i < all.size) {
                val next = all[i++]
                if (next.name == "END" && next.value.uppercase() == kind) break
                if (next.name == "BEGIN") { val part = arrayListOf(next); while (i < all.size) { val inner = all[i++]; part += inner; if (inner.name == "END" && inner.value.equals(next.value, true)) break }; parts += part } else own += next
            }
            one(kind, own, parts, here)?.let { out += it }
        }
        return out
    }

    private fun one(kind: String, own: List<Line>, parts: List<List<Line>>, here: ZoneId): Read? {
        fun line(name: String) = own.find { it.name == name }
        fun text(name: String) = line(name)?.let { plain(it.value) }.orEmpty()
        val startLine = line("DTSTART") ?: line("DUE") ?: return null
        val start = at(startLine) ?: return null
        val zone = if (start.allDay) "" else start.zone.ifEmpty { here.id }
        val own2 = zoneOf(zone) ?: here
        fun inZone(other: At) = if (other.allDay || other.zone.isEmpty() || other.zone == zone) other.at else other.at.atZone(zoneOf(other.zone)).withZoneSameInstant(own2).toLocalDateTime()
        val end = (line("DTEND") ?: line("DUE"))?.let(::at)?.let(::inZone) ?: line("DURATION")?.let { minutes(it.value) }?.let { start.at.plusMinutes(it.toLong()) } ?: start.at
        val used = setOf("UID", "DTSTAMP", "DTSTART", "DTEND", "DUE", "DURATION", "SUMMARY", "RRULE", "EXDATE", "RECURRENCE-ID", "LOCATION", "DESCRIPTION", "ORGANIZER", "ATTENDEE", "COMPLETED", "PERCENT-COMPLETE", "LAST-MODIFIED", "CREATED")
        val tell = ArrayList<Int>(); val extra = own.filter { it.name !in used && !it.name.startsWith("X-YIUOS-") && !(it.name == "STATUS" && kind == "VTODO") && !(it.name == "ATTACH" && it.with["ENCODING"] == "BASE64") }.map { it.raw }.toMutableList()
        for (part in parts) {
            val trigger = part.find { it.name == "TRIGGER" }
            val before = trigger?.takeIf { part[0].value.equals("VALARM", true) && it.with["RELATED"]?.uppercase() != "END" && it.with["VALUE"]?.uppercase() != "DATE-TIME" }?.let { minutes(it.value) }
            if (before != null) tell += if (start.allDay) 540 - before else -before else extra += part.map { it.raw }
        }
        fun link(text: String) = text.replace(Regex("^(mailto|tel):", RegexOption.IGNORE_CASE), "")
        val done = own.filter { it.name == "X-YIUOS-DONE" }.mapNotNull { time(it.value) }.toSet() + if (kind == "VTODO" && (line("COMPLETED") != null || text("STATUS").equals("COMPLETED", true))) setOf(start.at) else emptySet()
        val event = Event(
            0, "", text("SUMMARY"), start.at, end.coerceAtLeast(start.at).let { if (start.allDay && it == start.at) it.plusDays(1) else it }, start.allDay, zone,
            if (kind == "VTODO") Type.Todo else Type.entries.find { it.name.equals(text("X-YIUOS-KIND"), true) } ?: Type.Event,
            line("RRULE")?.value.orEmpty(), own.filter { it.name == "EXDATE" }.flatMap { line -> line.value.split(',').mapNotNull { at(line, it.trim()) }.map(::inZone) }.toSet(), line("RECURRENCE-ID")?.let(::at)?.let(::inZone),
            tell, text("LOCATION"), text("DESCRIPTION"), own.filter { it.name == "ATTENDEE" }.map { person -> Person(person.with["CN"] ?: link(person.value), link(person.value), Answer.entries.find { it.code == person.with["PARTSTAT"]?.uppercase() } ?: Answer.None) },
            line("ORGANIZER")?.let { link(it.value) }.orEmpty(), Answer.entries.find { it.code == text("X-YIUOS-ANSWER") } ?: Answer.None, emptyList(), text("X-YIUOS-STICKER"), text("X-YIUOS-COUNT") == "1",
            done, line("UID")?.value.orEmpty(), extra.joinToString("\n"),
        )
        val papers = own.filter { it.name == "ATTACH" && it.with["ENCODING"]?.uppercase() == "BASE64" }.mapNotNull { file -> try { (file.with["X-FILENAME"] ?: file.with["FILENAME"] ?: "File") to java.util.Base64.getMimeDecoder().decode(file.value) } catch (_: IllegalArgumentException) { null } }
        return Read(event, line("X-YIUOS-CALENDAR")?.let { plain(it.value) }, papers)
    }
}
