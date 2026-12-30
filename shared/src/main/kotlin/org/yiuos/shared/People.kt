package org.yiuos.shared

import java.time.LocalDate

/** A number or an address, and what it is: Mobile, Home, Work or an own word. */
data class Line(val text: String, val kind: String = "Mobile")

/** Someone in Contacts. [key] stays the same when Android gives a new [id]. [store] is where it is saved. */
data class Person(
    val id: Long = 0, val key: String = "", val name: String = "", val numbers: List<Line> = emptyList(), val mails: List<Line> = emptyList(), val address: String = "", /** "1990-06-03" or "--06-03". */ val birthday: String = "", val nameDay: String = "",
    val site: String = "", val note: String = "", /** Someone can be in several. */ val groups: List<String> = emptyList(), val star: Boolean = false, /** A link to the picture. */ val photo: String = "", /** A link to the ringtone. */ val tone: String = "", val store: String = "",
    /** Where the person works. */ val job: String = "", /** A name, and what that person is: Brother, Mother. */ val family: List<Line> = emptyList(),
) {
    val group get() = groups.firstOrNull().orEmpty()
    val shown get() = name.ifBlank { numbers.firstOrNull()?.text ?: mails.firstOrNull()?.text ?: "No name" }
    val letter get() = shown.trim().first().let { if (it.isLetter()) plain("$it").uppercase() else "#" }
    val color get() = Faces.color(shown)
    companion object { val colors = Faces.colors }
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
    /** A picture that travels with the person, in the text itself. */ private const val DATA = "data:image/jpeg;base64,"
    fun asPhoto(picture: ByteArray) = DATA + java.util.Base64.getEncoder().encodeToString(picture)
    fun picture(person: Person): ByteArray? = if (!person.photo.startsWith(DATA)) null else try { java.util.Base64.getDecoder().decode(person.photo.drop(DATA.length)) } catch (_: IllegalArgumentException) { null }
    private fun out(text: String) = text.replace("\\", "\\\\").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")
    private fun back(text: String): String { val out = StringBuilder(); var at = 0; while (at < text.length) { val c = text[at++]; if (c == '\\' && at < text.length) { val n = text[at++]; out.append(if (n == 'n' || n == 'N') '\n' else n) } else out.append(c) }; return out.toString() }
    private fun parts(text: String, at: Char = ';'): List<String> { val all = arrayListOf(StringBuilder()); var i = 0; while (i < text.length) { val c = text[i]; if (c == '\\' && i + 1 < text.length) { all.last().append(c).append(text[i + 1]); i += 2; continue }; if (c == at) all += StringBuilder() else all.last().append(c); i++ }; return all.map { back("$it") } }
    private val kinds = mapOf("Mobile" to "CELL", "Home" to "HOME", "Work" to "WORK")
    fun write(people: List<Person>, short: Boolean = false): String = people.joinToString("") { person ->
        val lines = arrayListOf("BEGIN:VCARD", "VERSION:3.0", "FN:${out(person.shown)}", "N:${person.name.trim().let { name -> if (' ' in name) out(name.substringAfterLast(' ')) + ";" + out(name.substringBeforeLast(' ')) else ";" + out(name) }};;;")
        person.numbers.forEach { lines += "TEL;TYPE=${kinds[it.kind] ?: "VOICE"}:${Numbers.clean(it.text)}" }; person.mails.forEach { lines += "EMAIL;TYPE=${kinds[it.kind]?.takeIf { kind -> kind != "CELL" } ?: "INTERNET"}:${out(it.text)}" }
        if (person.address.isNotBlank()) lines += "ADR:;;${out(person.address)};;;;"
        if (person.birthday.isNotBlank()) lines += "BDAY:${person.birthday}"
        if (person.job.isNotBlank()) lines += "ORG:${out(person.job)}"
        if (person.site.isNotBlank()) lines += "URL:${out(person.site)}"
        if (!short) { if (person.nameDay.isNotBlank()) lines += "X-YIUOS-NAMEDAY:${person.nameDay}"; if (person.note.isNotBlank()) lines += "NOTE:${out(person.note)}"; if (person.groups.isNotEmpty()) lines += "CATEGORIES:${person.groups.joinToString(",", transform = ::out)}"; person.family.forEach { lines += "X-YIUOS-FAMILY:${out(it.kind)};${out(it.text)}" }; if (person.star) lines += "X-YIUOS-FAVOURITE:1"; if (person.photo.startsWith(DATA)) lines += "PHOTO;ENCODING=b;TYPE=JPEG:${person.photo.drop(DATA.length)}" }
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
                name == "CATEGORIES" -> now = one.copy(groups = parts(value, ',').map { it.trim() }.filter { it.isNotEmpty() })
                name == "X-YIUOS-FAMILY" -> parts(value).takeIf { it.size == 2 }?.let { now = one.copy(family = one.family + Line(it[1], it[0])) }
                name == "ORG" -> now = one.copy(job = parts(value).filter { it.isNotBlank() }.joinToString(", "))
                name == "PHOTO" -> if (words.any { it == "ENCODING=B" || it == "ENCODING=BASE64" || it == "BASE64" }) now = one.copy(photo = DATA + value.filterNot { it.isWhitespace() }) else if (value.startsWith("data:image/") && ";base64," in value) now = one.copy(photo = DATA + value.substringAfter(";base64,"))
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
