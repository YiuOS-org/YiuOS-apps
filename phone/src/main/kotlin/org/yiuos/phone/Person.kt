package org.yiuos.phone

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A number or an address, and what it is: Mobile, Home, Work or an own word. */
data class Line(val text: String, val kind: String = "Mobile")

/** Someone in Contacts. [key] stays the same when Android gives a new [id]. [store] is where it is saved. */
data class Person(
    val id: Long = 0, val key: String = "", val name: String = "", val numbers: List<Line> = emptyList(), val mails: List<Line> = emptyList(), val address: String = "", /** "1990-06-03" or "--06-03". */ val birthday: String = "", val nameDay: String = "",
    val site: String = "", val note: String = "", val group: String = "", val star: Boolean = false, /** A link to the picture. */ val photo: String = "", /** A link to the ringtone. */ val tone: String = "", val store: String = "",
) {
    val shown get() = name.ifBlank { numbers.firstOrNull()?.text ?: mails.firstOrNull()?.text ?: "No name" }
    val letter get() = shown.trim().first().let { if (it.isLetter()) plain("$it").uppercase() else "#" }
    val color get() = colors[Math.floorMod(shown.hashCode(), colors.size)]
    companion object { val colors = listOf(0xFFB53E0C, 0xFF2F6FD6, 0xFF8A5BD1, 0xFF23895A, 0xFFD0394A, 0xFF8F660A, 0xFF46386F).map { it.toInt() } }
}

enum class Way { In, Out, Missed, Declined, Stopped }
data class Call(val id: Long, val number: String, val way: Way, val at: Long, val seconds: Long = 0, val sim: Int = 0) { val hidden get() = number.isBlank() }

/** Calls with the same person right after each other are one row. */
class Row(val calls: List<Call>) { val first get() = calls.first(); val missed get() = first.way == Way.Missed || first.way == Way.Declined && first.seconds == 0L }

object Recents {
    fun rows(calls: List<Call>, zone: ZoneId, code: String): List<Pair<LocalDate, List<Row>>> {
        fun day(call: Call) = Instant.ofEpochMilli(call.at).atZone(zone).toLocalDate()
        val rows = ArrayList<ArrayList<Call>>()
        for (call in calls.sortedByDescending { it.at }) {
            val last = rows.lastOrNull()?.last()
            if (last != null && day(last) == day(call) && (last.way == Way.Missed) == (call.way == Way.Missed) && (last.hidden && call.hidden || Numbers.same(last.number, call.number, code))) rows.last() += call else rows += arrayListOf(call)
        }
        return rows.groupBy { day(it.first()) }.map { (day, all) -> day to all.map(::Row) }
    }
}

/** Rules for calls that nobody wants. */
enum class Rest(val title: String) { Off("Off"), Quiet("Quiet"), Stop("Stopped") }
data class Rules(val hidden: Boolean = false, val foreign: Boolean = false, /** People who are not in Contacts. */ val rest: Rest = Rest.Off, val sellers: Boolean = true, /** Whole numbers, or first digits with a * at the end. */ val list: List<String> = emptyList()) {
    fun json(): JSONObject = JSONObject().put("hidden", hidden).put("foreign", foreign).put("rest", rest.name).put("sellers", sellers).put("list", org.json.JSONArray(list))
    companion object { fun load(json: JSONObject) = Rules(json.optBoolean("hidden"), json.optBoolean("foreign"), Rest.entries.find { it.name == json.optString("rest") } ?: Rest.Off, json.optBoolean("sellers", true), json.optJSONArray("list")?.let { all -> List(all.length()) { all.getString(it) } }.orEmpty()) }
}
enum class Verdict { Ring, Quiet, Stop }
object Guard {
    fun blocked(number: String, list: List<String>, code: String): Boolean { val whole = Numbers.full(number, code); return number.isNotBlank() && list.any { if (it.endsWith("*")) { val start = Numbers.clean(it.dropLast(1)); start.isNotEmpty() && (whole.startsWith(Numbers.full(start, "")) || whole.startsWith("+$code$start") || Numbers.clean(number).startsWith(start)) } else Numbers.same(it, number, code) } }
    /** People in Contacts always ring, unless they were blocked by hand. */
    fun decide(number: String, known: Boolean, rules: Rules, sellers: Set<String>, code: String): Verdict = when {
        number.isBlank() -> if (rules.hidden) Verdict.Stop else if (rules.rest == Rest.Off) Verdict.Ring else if (rules.rest == Rest.Quiet) Verdict.Quiet else Verdict.Stop
        blocked(number, rules.list, code) -> Verdict.Stop
        known -> Verdict.Ring
        rules.foreign && Numbers.foreign(number, code) -> Verdict.Stop
        rules.sellers && Numbers.full(number, code) in sellers -> Verdict.Stop
        rules.rest == Rest.Quiet -> Verdict.Quiet
        rules.rest == Rest.Stop -> Verdict.Stop
        else -> Verdict.Ring
    }
}

/** People who are probably saved twice: the same name, or a number they share. */
fun twice(people: List<Person>, code: String): List<List<Person>> {
    val home = IntArray(people.size) { it }
    fun top(at: Int): Int { var i = at; while (home[i] != i) i = home[i]; return i }
    fun join(all: List<Int>) = all.drop(1).forEach { home[top(it)] = top(all[0]) }
    people.indices.filter { people[it].name.isNotBlank() }.groupBy { plain(people[it].name).split(Regex("\\s+")).filter(String::isNotEmpty).sorted() }.values.forEach(::join)
    // A number shared by a family is no reason, unless one name is part of the other.
    people.indices.flatMap { at -> people[at].numbers.map { Numbers.full(it.text, code) to at } }.groupBy({ it.first }, { it.second }).values.forEach { all -> val names = all.distinct(); for (a in names) for (b in names) if (a < b) { val one = plain(people[a].name); val two = plain(people[b].name); if (one.isBlank() || two.isBlank() || one.startsWith("$two ") || two.startsWith("$one ") || one == two) join(listOf(a, b)) } }
    return people.indices.groupBy(::top).values.filter { it.size > 1 }.map { all -> all.map { people[it] } }
}

/** Contacts as a file that every phone reads (vCard 3.0 is written, 2.1 to 4.0 are read). */
object Cards {
    private fun out(text: String) = text.replace("\\", "\\\\").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")
    private fun back(text: String): String { val out = StringBuilder(); var at = 0; while (at < text.length) { val c = text[at++]; if (c == '\\' && at < text.length) { val n = text[at++]; out.append(if (n == 'n' || n == 'N') '\n' else n) } else out.append(c) }; return out.toString() }
    private fun parts(text: String): List<String> { val all = arrayListOf(StringBuilder()); var at = 0; while (at < text.length) { val c = text[at]; if (c == '\\' && at + 1 < text.length) { all.last().append(c).append(text[at + 1]); at += 2; continue }; if (c == ';') all += StringBuilder() else all.last().append(c); at++ }; return all.map { back("$it") } }
    private val kinds = mapOf("Mobile" to "CELL", "Home" to "HOME", "Work" to "WORK")
    fun write(people: List<Person>, short: Boolean = false): String = people.joinToString("") { person ->
        val lines = arrayListOf("BEGIN:VCARD", "VERSION:3.0", "FN:${out(person.shown)}", "N:${person.name.trim().let { name -> if (' ' in name) out(name.substringAfterLast(' ')) + ";" + out(name.substringBeforeLast(' ')) else ";" + out(name) }};;;")
        person.numbers.forEach { lines += "TEL;TYPE=${kinds[it.kind] ?: "VOICE"}:${Numbers.clean(it.text)}" }; person.mails.forEach { lines += "EMAIL;TYPE=${kinds[it.kind]?.takeIf { kind -> kind != "CELL" } ?: "INTERNET"}:${out(it.text)}" }
        if (person.address.isNotBlank()) lines += "ADR:;;${out(person.address)};;;;"
        if (person.birthday.isNotBlank()) lines += "BDAY:${person.birthday}"
        if (person.site.isNotBlank()) lines += "URL:${out(person.site)}"
        if (!short) { if (person.nameDay.isNotBlank()) lines += "X-YIUOS-NAMEDAY:${person.nameDay}"; if (person.note.isNotBlank()) lines += "NOTE:${out(person.note)}"; if (person.group.isNotBlank()) lines += "CATEGORIES:${out(person.group)}"; if (person.star) lines += "X-YIUOS-FAVOURITE:1" }
        lines += "END:VCARD"
        lines.joinToString("") { (if (short) it else fold(it)) + "\r\n" }
    }
    /** At most 75 bytes in a line, never cutting a letter. */
    private fun fold(line: String): String { val out = StringBuilder(); var size = 0; var at = 0; while (at < line.length) { val point = line.codePointAt(at); val text = String(Character.toChars(point)); val bytes = text.toByteArray().size; if (size + bytes > 74) { out.append("\r\n "); size = 1 }; out.append(text); size += bytes; at += text.length }; return out.toString() }

    fun read(text: String): List<Person> {
        val people = ArrayList<Person>(); var now: Person? = null
        // Old files write "=" at the end of a line that goes on.
        val lines = ArrayList<String>(); var soft = false
        for (raw in text.split(Regex("\r\n|\n|\r"))) { if (soft) { lines[lines.size - 1] = lines.last().dropLast(1) + raw } else if (raw.startsWith(" ") || raw.startsWith("\t")) { if (lines.isNotEmpty()) lines[lines.size - 1] = lines.last() + raw.drop(1) } else lines += raw; soft = lines.lastOrNull()?.let { "QUOTED-PRINTABLE" in it.substringBefore(':').uppercase() && it.endsWith("=") } == true }
        for (line in lines) {
            val head = line.substringBefore(':', "").uppercase(); if (head.isEmpty()) continue
            var value = line.substringAfter(':'); val words = head.split(';'); val name = words[0].substringAfter('.')
            if (words.any { it.endsWith("QUOTED-PRINTABLE") }) value = quoted(value)
            val types = words.drop(1).flatMap { it.removePrefix("TYPE=").replace("\"", "").split(',') }
            val kind = if ("CELL" in types) "Mobile" else if ("WORK" in types) "Work" else if ("HOME" in types) "Home" else "Mobile"
            val one = now
            when {
                name == "BEGIN" && value.trim().equals("VCARD", true) -> now = Person()
                name == "END" && one != null && value.trim().equals("VCARD", true) -> { if (one.name.isNotBlank() || one.numbers.isNotEmpty() || one.mails.isNotEmpty()) people += one.copy(name = if (one.numbers.any { it.text == one.name }) "" else one.name); now = null }
                one == null -> {}
                name == "FN" -> now = one.copy(name = back(value).trim().ifEmpty { one.name })
                name == "N" && one.name.isEmpty() -> now = one.copy(name = parts(value).let { listOf(it.getOrElse(3) { "" }, it.getOrElse(1) { "" }, it.getOrElse(2) { "" }, it[0]) }.filter { it.isNotBlank() }.joinToString(" "))
                name == "TEL" -> Numbers.clean(value.removePrefix("tel:")).takeIf { it.isNotEmpty() }?.let { now = one.copy(numbers = one.numbers + Line(it, kind)) }
                name == "EMAIL" && value.isNotBlank() -> now = one.copy(mails = one.mails + Line(back(value).trim(), if (kind == "Mobile") "Home" else kind))
                name == "ADR" && one.address.isEmpty() -> now = one.copy(address = parts(value).filter { it.isNotBlank() }.joinToString(", "))
                name == "BDAY" -> now = one.copy(birthday = day(value))
                name == "X-YIUOS-NAMEDAY" -> now = one.copy(nameDay = day(value))
                name == "URL" -> now = one.copy(site = back(value))
                name == "NOTE" -> now = one.copy(note = back(value))
                name == "CATEGORIES" -> now = one.copy(group = back(value).substringBefore(','))
                name == "X-YIUOS-FAVOURITE" -> now = one.copy(star = value.trim() == "1")
            }
        }
        return people
    }
    /** "19900603", "1990-06-03T..." and "--0603" become "1990-06-03" and "--06-03". */
    fun day(text: String): String {
        val hit = Regex("^(\\d{4}|--)-?(\\d{2})-?(\\d{2})(?!\\d)").find(text.trim()) ?: return ""
        val (year, month, day) = hit.destructured
        val real = try { java.time.MonthDay.of(month.toInt(), day.toInt()); if (year != "--") LocalDate.of(year.toInt(), month.toInt(), day.toInt()); true } catch (_: java.time.DateTimeException) { false }
        return if (!real) "" else if (year == "--") "--$month-$day" else "$year-$month-$day"
    }
    private fun quoted(text: String): String { val out = java.io.ByteArrayOutputStream(); var at = 0; while (at < text.length) { val code = if (text[at] == '=' && at + 2 < text.length + 0) text.substring(at + 1, minOf(at + 3, text.length)).toIntOrNull(16) else null; if (code != null) { out.write(code); at += 3 } else { val point = text.codePointAt(at); val part = String(Character.toChars(point)); out.write(part.toByteArray()); at += part.length } }; return out.toString("UTF-8") }
}
