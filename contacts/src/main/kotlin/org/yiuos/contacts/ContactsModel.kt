package org.yiuos.contacts

import android.util.AtomicFile
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.yiuos.shared.Cards
import org.yiuos.shared.Doors
import org.yiuos.shared.Line
import org.yiuos.shared.LockedFile
import org.yiuos.shared.NameDays
import org.yiuos.shared.Numbers
import org.yiuos.shared.Person
import org.yiuos.shared.Told
import org.yiuos.shared.plain
import org.yiuos.shared.twice
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.MonthDay
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** A call or a message, as this phone remembers it. [mine] is one that you made or wrote. */
data class Talk(val number: String, val at: Long, val call: Boolean, val mine: Boolean, val seconds: Long = 0)

/** Contacts that Android keeps for every app. Nothing here may run on the screen's thread. */
interface Book {
    fun people(): List<Person>
    /** Newest first or not, that does not matter. */ fun talks(): List<Talk>
    /** Saves a new person or changes [old]. [picture] is a new one, an empty one takes it away. */ fun save(person: Person, old: Person?, picture: ByteArray?): Boolean
    fun remove(people: List<Person>): Boolean
    fun join(people: List<Person>): Boolean
    fun picture(person: Person): ByteArray?
}

/** What only this app knows about someone. */
data class Extra(/** Sister, Dentist, Neighbour. */ val tie: String = "", val loud: Boolean = false, /** Remind after so many days without a talk, or 0. */ val days: Int = 0, /** When that was set. */ val since: Long = 0, /** The day of the last reminder. */ val told: Long = 0, /** On which day a note was written. */ val dates: Map<String, Long> = emptyMap()) {
    fun json(): JSONObject = JSONObject().put("tie", tie).put("loud", loud).put("days", days).put("since", since).put("told", told).put("dates", JSONObject(dates))
    fun with(other: Extra) = Extra(tie.ifEmpty { other.tie }, loud || other.loud, maxOf(days, other.days), maxOf(since, other.since), maxOf(told, other.told), other.dates + dates)
    companion object { fun load(json: JSONObject) = json.run { Extra(optString("tie"), optBoolean("loud"), optInt("days"), optLong("since"), optLong("told"), optJSONObject("dates")?.let { all -> all.keys().asSequence().associateWith(all::getLong) }.orEmpty()) } }
}
data class Group(/** A link to the ringtone. */ val tone: String = "", val loud: Boolean = false, /** On the first page of Phone. */ val front: Boolean = false)
data class Options(/** Sort by the last name. */ val last: Boolean = false, val pictures: Boolean = true, /** The last talk under the name. */ val lately: Boolean = false, /** Tell birthdays and name days. */ val morning: Boolean = true)
data class MyCard(val name: String, val shows: Set<String>)
/** [person] as [Told.write] says it. */ data class Binned(val person: String, val store: String, val at: Long, val extra: Extra)

data class State(
    val options: Options = Options(), val extras: Map<String, Extra> = emptyMap(), val groups: Map<String, Group> = emptyMap(), val me: Person = Person(), val cards: List<MyCard> = CARDS, val bin: List<Binned> = emptyList(),
    /** Not doubles, said the person. */ val apart: Set<String> = emptySet(), /** People that only YiuOS may see. */ val own: List<Person> = emptyList(), /** The day of the last notices in the morning. */ val morning: Long = 0,
) {
    fun json(): JSONObject = JSONObject().put("options", options.run { JSONObject().put("last", last).put("pictures", pictures).put("lately", lately).put("morning", morning) }).put("extras", JSONObject().also { all -> extras.forEach { (key, extra) -> all.put(key, extra.json()) } })
        .put("groups", JSONObject().also { all -> groups.forEach { (name, group) -> all.put(name, JSONObject().put("tone", group.tone).put("loud", group.loud).put("front", group.front)) } }).put("me", Told.write(me)).put("cards", JSONArray(cards.map { JSONObject().put("name", it.name).put("shows", JSONArray(it.shows.toList())) }))
        .put("bin", JSONArray(bin.map { JSONObject().put("person", it.person).put("store", it.store).put("at", it.at).put("extra", it.extra.json()) })).put("apart", JSONArray(apart.toList())).put("own", JSONArray(own.map(Told::write))).put("morning", morning)
    companion object {
        val CARDS = listOf(MyCard("For friends", setOf("Mobile", "Email")), MyCard("For work", setOf("Mobile", "Email", "Works at")))
        private fun JSONObject.objects(name: String) = optJSONArray(name)?.let { all -> List(all.length()) { all.getJSONObject(it) } }.orEmpty()
        private fun JSONObject.words(name: String) = optJSONArray(name)?.let { all -> List(all.length()) { all.getString(it) } }.orEmpty()
        private fun <T> JSONObject.all(name: String, load: (JSONObject) -> T) = optJSONObject(name)?.let { all -> all.keys().asSequence().associateWith { load(all.getJSONObject(it)) } }.orEmpty()
        fun load(json: JSONObject): State = json.run {
            State(optJSONObject("options")?.run { Options(optBoolean("last"), optBoolean("pictures", true), optBoolean("lately"), optBoolean("morning", true)) } ?: Options(), all("extras", Extra::load), all("groups") { Group(it.optString("tone"), it.optBoolean("loud"), it.optBoolean("front")) }, Told.read(optString("me"))?.copy(store = "") ?: Person(),
                if (has("cards")) objects("cards").map { MyCard(it.getString("name"), it.words("shows").toSet()) } else CARDS, objects("bin").map { Binned(it.getString("person"), it.getString("store"), it.getLong("at"), Extra.load(it.getJSONObject("extra"))) }, words("apart").toSet(), words("own").mapNotNull(Told::read), optLong("morning"))
        }
    }
}

/** Everything that this app keeps itself. */
class Shelf(val folder: File) {
    private val file = AtomicFile(File(folder, "contacts.json"))
    @Synchronized fun load(): State? {
        val text = try { String(file.readFully()) } catch (_: IOException) { return null }
        return try { State.load(JSONObject(text)) } catch (_: JSONException) { file.baseFile.copyTo(File(file.baseFile.path + ".damaged-${System.currentTimeMillis()}"), true); null }
    }
    @Synchronized fun save(state: State): Boolean { val out = try { file.startWrite() } catch (_: IOException) { return false }; return try { out.write(state.json().toString().toByteArray()); file.finishWrite(out); true } catch (_: IOException) { file.failWrite(out); false } }
    /** A picture of a private contact or of one in the bin. */
    fun picture(part: String, name: String) = File(File(folder, part), name.filter { it.isLetterOrDigit() } + ".jpg")
    fun keep(part: String, name: String, picture: ByteArray): Boolean = try { picture(part, name).run { parentFile!!.mkdirs(); writeBytes(picture) }; true } catch (_: IOException) { false }
}

object Backup : LockedFile("YIUPEOPLE1")

/** A birthday or a name day that comes. */
data class Day(val person: Person, val date: LocalDate, val wait: Long, val birthday: Boolean, val turns: Int?) { val title = person.first + if (!birthday) " has a name day" else if (turns != null) " turns $turns" else " has a birthday" }
data class Notice(val title: String, val text: String, val key: String)
val Person.first get() = shown.trim().split(' ').let { if (it[0].endsWith('.') || it[0].length < 2) shown else it[0] }

class ContactsModel(private val shelf: Shelf, private val book: Book, private val scope: CoroutineScope, private val disk: CoroutineDispatcher, val now: () -> ZonedDateTime, val code: String, private val changed: () -> Unit = {}) {
    var state by mutableStateOf(State()); private set
    var people by mutableStateOf(emptyList<Person>()); private set
    /** The people were read once. */ var ready by mutableStateOf(false); private set
    var undoable by mutableStateOf<String?>(null)
    private var talks by mutableStateOf(emptyMap<String, Talk>())
    private var undoing: (suspend () -> Unit)? = null
    private var saved = emptyList<Person>()
    private var writing: Job? = null
    private val time get() = now().toInstant().toEpochMilli()
    private val today get() = now().toLocalDate()

    init {
        shelf.load()?.let { state = it }
        val old = time - KEEP * DAY; val (gone, kept) = state.bin.partition { it.at < old }
        if (gone.isNotEmpty()) { put(state.copy(bin = kept)); gone.forEach { shelf.picture("bin", "${it.at}").delete() } }
    }
    private fun put(new: State) { if (new == state) return; state = new; writing = scope.launch { withContext(disk) { shelf.save(state) } }; changed() }
    suspend fun flush() { writing?.join() }

    // The list

    fun options(change: Options.() -> Options) { put(state.copy(options = state.options.change())); sort() }
    private fun order(person: Person) = plain(person.shown).trim().let { if (state.options.last && person.name.isNotBlank()) it.substringAfterLast(' ') + " " + it.substringBeforeLast(' ', "") else it }
    fun letter(person: Person): String = order(person).firstOrNull()?.takeIf { it.isLetter() }?.uppercase() ?: "#"
    private fun sort() { people = (saved + state.own).sortedWith(compareBy({ letter(it) == "#" }, ::order)) }
    /** Reads Contacts and the last talks again. */
    fun load() = scope.launch { read() }
    private suspend fun read() {
        val (all, list) = withContext(disk) { book.people() to book.talks() }; saved = all; sort()
        val last = HashMap<String, Talk>(); for (talk in list) if (!talk.call || talk.seconds > 0) { val number = Numbers.full(talk.number, code); if (number.isNotEmpty() && last[number].let { it == null || it.at < talk.at }) last[number] = talk }
        talks = last; ready = true
    }
    fun person(key: String) = people.find { it.key == key }
    fun nice(number: String) = Numbers.nice(number, code)
    fun who(number: String) = if (Numbers.clean(number).isEmpty()) null else people.find { person -> person.numbers.any { Numbers.same(it.text, number, code) } }
    fun find(words: String): List<Person> {
        val all = plain(words).split(' ').filter { it.isNotEmpty() }; if (all.isEmpty()) return people; val digits = Numbers.clean(words).removePrefix("+")
        return people.filter { person ->
            if (digits.length > 1 && words.none { it.isLetter() }) return@filter person.numbers.any { digits in Numbers.clean(it.text) } || plain(person.shown).contains(plain(words.trim()))
            val text = plain((listOf(person.name, person.address, person.note, person.job, extra(person).tie) + person.groups + person.mails.map { it.text } + person.family.map { it.text }).joinToString(" ")); all.all { it in text } }
    }
    fun extra(person: Person?) = person?.let { state.extras[it.key] } ?: Extra()
    fun extra(person: Person, change: Extra.() -> Extra) { val new = extra(person).change(); put(state.copy(extras = if (new == Extra()) state.extras - person.key else state.extras + (person.key to new))) }
    private fun place(address: String) = address.substringAfterLast(',').trim().takeIf { it.isNotEmpty() && it.none(Char::isDigit) }.orEmpty()
    fun second(person: Person): String {
        if (state.options.lately) last(person)?.let { return said(it, person.first).first }
        val facts = listOf(person.group, person.job.ifEmpty { place(person.address) }.ifEmpty { extra(person).tie }).filter { it.isNotEmpty() }
        return if (person.job.isEmpty() && person.address.isEmpty() && person.group.isEmpty() && person.note.isNotBlank()) person.note.lineSequence().first() else facts.joinToString(", ")
    }
    fun about(person: Person): String { val tie = extra(person).tie; val groups = person.groups.joinToString(", "); return if (tie.isEmpty()) groups else if (groups.isEmpty()) tie else "$tie, in $groups" }

    // Changing people

    private fun tidy(person: Person) = person.copy(name = person.name.trim(), numbers = person.numbers.map { it.copy(text = it.text.trim()) }.filter { Numbers.clean(it.text).isNotEmpty() }.distinct(), mails = person.mails.map { it.copy(text = it.text.trim()) }.filter { it.text.isNotEmpty() }.distinct(), address = person.address.trim(), site = person.site.trim(), note = person.note.trim(), job = person.job.trim(), groups = person.groups.distinct(), family = person.family.map { it.copy(text = it.text.trim()) }.filter { it.text.isNotEmpty() }.distinct())
    /** Saves without reading everything again. Gives the key, or null if it did not work. [asIs] comes from a file or the bin, not from the hand of the person. */
    private suspend fun write(wanted: Person, extra: Extra?, picture: ByteArray?, asIs: Boolean = false): String? {
        val old = person(wanted.key.ifEmpty { "-" }); var person = tidy(wanted); val had = old?.groups.orEmpty()
        val tones = (had - person.groups.toSet()).map { group(it).tone }.filter { it.isNotEmpty() }
        if (person.tone in tones && person.groups.none { group(it).tone == person.tone }) person = person.copy(tone = "")
        if (person.tone.isEmpty()) person = person.copy(tone = (person.groups - had.toSet()).firstNotNullOfOrNull { group(it).tone.ifEmpty { null } }.orEmpty())
        val hidden = person.store == Told.STORE; val was = old?.store == Told.STORE; val moves = old != null && hidden != was
        // Someone who moves takes the picture along.
        val image = picture ?: if (moves) withContext(disk) { photo(old) } else null
        val key: String? = if (hidden) {
            val key = if (was) old.key else "own${maxOf(time, (state.own.maxOfOrNull { it.id * -1 } ?: 0) + 1)}"
            if (image != null) withContext(disk) { if (image.isEmpty()) shelf.picture("own", key).delete() else shelf.keep("own", key, image) }
            val photo = if (image == null) person.photo.takeIf { was }.orEmpty() else if (image.isEmpty()) "" else "content://${Doors.CONTACTS}/picture/$key?$time"
            if (moves && !withContext(disk) { book.remove(listOf(old)) }) { shelf.picture("own", key).delete(); null } else { put(state.copy(own = state.own.filterNot { it.key == key } + person.copy(id = key.drop(3).toLong() * -1, key = key, photo = photo))); key }
        } else {
            val before = saved.map { it.key }.toSet()
            if (!withContext(disk) { book.save(person.copy(photo = ""), if (was) null else old, image) }) null
            else if (old != null && !was) old.key else if (asIs && extra == Extra()) return "" else withContext(disk) { book.people() }.also { saved = it }.filter { it.key !in before }.let { new -> new.find { it.name == person.name } ?: new.firstOrNull() }?.key
        }
        if (key == null) return null
        if (moves && was) drop(old.key)
        val keep = extra ?: extra(old); val note = tidy(person).note
        val dates = note.lines().filter { it.isNotBlank() }.associateWith { line -> keep.dates[line] ?: if (asIs) null else if (old == null || line !in old.note.lines()) today.toEpochDay() else null }.filterValues { it != null }.mapValues { it.value!! }
        val new = keep.copy(dates = dates); val rest = if (old != null && old.key != key) state.extras - old.key else state.extras
        put(state.copy(extras = if (new == Extra()) rest - key else rest + (key to new)))
        return key
    }
    private fun drop(key: String) { put(state.copy(own = state.own.filterNot { it.key == key })); shelf.picture("own", key).delete() }
    private fun photo(person: Person): ByteArray? = if (person.store == Told.STORE) pictureFile(person.key)?.readBytes() else if (person.photo.isEmpty()) null else book.picture(person)
    fun pictureFile(key: String): File? = shelf.picture("own", key).takeIf { it.exists() }
    /** [extra] null leaves it as it was. Tells the key of the person, or null if it could not be saved. */
    fun save(person: Person, extra: Extra?, picture: ByteArray? = null, done: (String?) -> Unit = {}) = scope.launch { val key = write(person, extra, picture); read(); done(key) }

    fun remove(all: List<Person>) = scope.launch {
        val kept = all.mapIndexed { at, person -> Binned(Told.write(person), person.store, time + at, extra(person)) }
        val worked = withContext(disk) { all.forEachIndexed { at, person -> photo(person)?.let { shelf.keep("bin", "${kept[at].at}", it) } }; all.filter { it.store != Told.STORE }.let { it.isEmpty() || book.remove(it) } }
        if (!worked) { withContext(disk) { kept.forEach { shelf.picture("bin", "${it.at}").delete() } }; read(); return@launch }
        all.filter { it.store == Told.STORE }.forEach { drop(it.key) }
        put(state.copy(bin = kept + state.bin, extras = state.extras - all.map { it.key }.toSet())); undo(if (all.size == 1) "${all[0].shown} deleted" else "${all.size} contacts deleted") { kept.forEach { restore(it) } }; read()
    }
    private suspend fun restore(one: Binned): Boolean {
        val file = shelf.picture("bin", "${one.at}"); val person = Told.read(one.person)?.copy(key = "", id = 0, photo = "", store = one.store) ?: return false
        if (write(person, one.extra, withContext(disk) { if (file.exists()) file.readBytes() else null }, true) == null) return false
        put(state.copy(bin = state.bin - one)); withContext(disk) { file.delete() }; return true
    }
    fun back(one: Binned) = scope.launch { restore(one); read() }
    fun emptyBin() = scope.launch { put(state.copy(bin = emptyList())); withContext(disk) { File(shelf.folder, "bin").deleteRecursively() } }
    fun inBin(one: Binned) = Told.read(one.person)
    fun left(one: Binned) = (KEEP - (time - one.at) / DAY).coerceAtLeast(1)
    private fun undo(text: String, work: suspend () -> Unit) { undoable = text; undoing = work }
    fun undo() { val work = undoing; undoing = null; undoable = null; if (work != null) scope.launch { work(); read() } }

    /** Every line is one note, the newest first, with its day if that is known. */
    fun notes(person: Person): List<Pair<String, LocalDate?>> = person.note.lines().filter { it.isNotBlank() }.map { it to extra(person).dates[it]?.let(LocalDate::ofEpochDay) }
    fun note(person: Person, text: String) { val line = text.trim().replace(Regex("\\s*\n\\s*"), " "); if (line.isNotEmpty()) save(person.copy(note = (listOf(line) + person.note.lines().filter { it != line }).joinToString("\n")), null) }
    fun unnote(person: Person, line: String) = save(person.copy(note = person.note.lines().filter { it != line }.joinToString("\n")), null)

    // Groups

    val groups get() = (people.flatMap { it.groups } + state.groups.keys).filter { it.isNotBlank() }.distinct().sortedBy(::plain)
    /** With "" the people without a group. */ fun members(name: String) = people.filter { if (name.isEmpty()) it.groups.isEmpty() else name in it.groups }
    fun group(name: String) = state.groups[name] ?: Group()
    fun addGroup(name: String) { val new = name.trim(); if (new.isNotEmpty() && new !in state.groups) put(state.copy(groups = state.groups + (new to Group()))) }
    fun group(name: String, change: Group.() -> Group) = scope.launch {
        val old = group(name); val new = old.change(); val all = members(name); put(state.copy(groups = state.groups + (name to new)))
        if (old.tone != new.tone) { all.filter { it.tone.isEmpty() || it.tone == old.tone }.forEach { write(it.copy(tone = new.tone), null, null) }; read() }
    }
    fun members(name: String, all: List<Person>) = scope.launch {
        if (name !in state.groups) addGroup(name); val keys = all.map { it.key }.toSet(); val had = members(name)
        had.filter { it.key !in keys }.forEach { write(it.copy(groups = it.groups - name), null, null) }; all.filter { name !in it.groups }.forEach { write(it.copy(groups = it.groups + name), null, null) }; read()
    }
    fun renameGroup(old: String, name: String) = scope.launch {
        val new = name.trim(); if (new.isEmpty() || new == old) return@launch
        put(state.copy(groups = state.groups - old + (new to (state.groups[new] ?: group(old))))); members(old).forEach { write(it.copy(groups = it.groups.map { one -> if (one == old) new else one }), null, null) }; read()
    }
    fun removeGroup(name: String) = scope.launch { val tone = group(name).tone; members(name).forEach { write(it.copy(groups = it.groups - name, tone = if (tone.isNotEmpty() && it.tone == tone) "" else it.tone), null, null) }; put(state.copy(groups = state.groups - name)); read() }
    /** Who rings when the phone is quiet, for Phone. */
    fun loud(): Set<String> { val all = state.groups.filterValues { it.loud }.keys; return people.filter { extra(it).loud || it.groups.any(all::contains) }.map { it.key }.toSet() }
    fun front(): List<String> { val all = state.groups.filterValues { it.front }.keys; return people.filter { it.groups.any(all::contains) }.map { it.key } }

    // Stay in touch

    fun last(person: Person): Talk? = person.numbers.mapNotNull { talks[Numbers.full(it.text, code)] }.maxByOrNull { it.at }
    fun ago(at: Long): String { val days = ChronoUnit.DAYS.between(Instant.ofEpochMilli(at).atZone(now().zone).toLocalDate(), today); return when { days < 1 -> "today"; days == 1L -> "yesterday"; days < 14 -> "$days days ago"; days < 63 -> "${days / 7} weeks ago"; days < 365 -> "${days / 30} months ago"; days < 730 -> "a year ago"; else -> "${days / 365} years ago" } }
    /** Two lines about [talk] with someone called [name]. */
    fun said(talk: Talk, name: String): Pair<String, String> {
        if (!talk.call) return "${if (talk.mine) "You" else name} wrote ${ago(talk.at)}" to "A message"
        val minutes = (talk.seconds + 30) / 60; val long = if (talk.seconds < 60) "Under a minute" else if (minutes == 1L) "1 minute" else if (minutes < 60) "$minutes minutes" else "${minutes / 60} h ${minutes % 60} min"
        return "You talked ${ago(talk.at)}" to "$long, ${if (talk.mine) "you" else name} called"
    }
    fun touch(person: Person, days: Int) = extra(person) { copy(days = days, since = if (days == 0) 0 else time, told = 0) }
    fun touched() = people.filter { extra(it).days > 0 }
    /** People to call again: after the time you chose, and favourites after two months. */
    fun away(): List<Person> = people.mapNotNull { person -> val extra = extra(person); val last = last(person)?.at; val at = last ?: extra.since.takeIf { it > 0 } ?: return@mapNotNull null; val days = if (extra.days > 0) extra.days else if (person.star && last != null) 60 else return@mapNotNull null; if (at <= time - days * DAY) person to at else null }.sortedBy { it.second }.map { it.first }

    private fun next(text: String): LocalDate? { val day = Cards.day(text); if (day.isEmpty()) return null; val date = MonthDay.parse("--" + day.takeLast(5)); return date.atYear(today.year).let { if (it < today) date.atYear(today.year + 1) else it } }
    fun wait(text: String): Long? = next(text)?.let { ChronoUnit.DAYS.between(today, it) }
    private fun turns(text: String): Int? = Cards.day(text).takeIf { it.isNotEmpty() && !it.startsWith("--") }?.let { next(text)!!.year - it.take(4).toInt() }?.takeIf { it in 1..130 }
    fun birthday(text: String): String { val wait = wait(text) ?: return ""; val turns = turns(text); val time = if (wait == 0L) "today" else if (wait == 1L) "tomorrow" else "in $wait days"; return if (turns != null) "Turns $turns $time" else time.replaceFirstChar { it.uppercase() } }
    /** The name day in the contact, or the one that Greeks with this name have. */
    fun nameDay(person: Person): LocalDate? = if (person.nameDay.isNotEmpty()) next(person.nameDay) else if (person.name.isBlank()) null else NameDays.on(person.name, today.year)?.let { if (it < today) NameDays.on(person.name, today.year + 1) else it }
    /** Birthdays and name days of the next [most] days. */
    fun days(most: Int): List<Day> = people.flatMap { person -> listOfNotNull(next(person.birthday)?.let { Day(person, it, ChronoUnit.DAYS.between(today, it), true, turns(person.birthday)) }, nameDay(person)?.let { Day(person, it, ChronoUnit.DAYS.between(today, it), false, null) }) }.filter { it.wait <= most }.sortedWith(compareBy({ it.wait }, { !it.birthday }))
    fun saidDay(day: Day): String = if (day.wait == 0L) "Today" else if (day.wait == 1L) "Tomorrow" else day.date.format(DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)) + ", in ${day.wait} days"
    /** What the first page says, or null in a quiet week. */
    fun headline(): Pair<String, String>? {
        val all = days(6); val first = all.firstOrNull() ?: return null; val rest = all.drop(1)
        fun count(n: Int, name: String) = if (n == 0) null else if (n == 1) "a $name" else "$n ${name}s"
        val more = listOfNotNull(count(rest.count { it.birthday }, "birthday"), count(rest.count { !it.birthday }, "name day")).joinToString(" and ")
        return first.title + " " + (if (first.wait == 0L) "today" else if (first.wait == 1L) "tomorrow" else "on " + first.date.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)) to if (more.isEmpty()) "" else "And $more this week"
    }
    /** What there is to tell today. Every thing is told once. */
    fun morning(): List<Notice> {
        val day = today.toEpochDay(); val out = ArrayList<Notice>()
        if (state.options.morning && state.morning != day) days(0).forEach { out += Notice("${it.title} today", "Tap to call or write", it.person.key) }
        val late = away().filter { person -> extra(person).run { days > 0 && day - told >= days } }
        late.forEach { person -> val last = last(person); out += Notice(if (last == null) "You wanted to talk with ${person.first}" else "You ${if (last.call) "talked with" else "wrote to"} ${person.first} ${ago(last.at)}", "Tap to call or write", person.key) }
        put(state.copy(morning = day, extras = state.extras + late.associate { it.key to extra(it).copy(told = day) })); return out
    }

    // Tidy up

    private fun List<Person>.together() = map { it.key }.sorted().joinToString(" ")
    fun doubles() = twice(people.filter { it.id > 0 }, code).filter { it.together() !in state.apart }
    fun apart(all: List<Person>) = put(state.copy(apart = state.apart + all.together()))
    fun join(all: List<Person>) = scope.launch {
        val extra = all.map(::extra).reduce(Extra::with); if (!withContext(disk) { book.join(all) }) return@launch
        read(); val keys = all.map { it.key }; val left = people.filter { it.key in keys }; if (left.size == 1 && extra != Extra()) put(state.copy(extras = state.extras - keys.toSet() + (left[0].key to extra)))
    }
    private fun homely(line: Line) = Numbers.clean(line.text).let { !it.startsWith("+") && !it.startsWith("00") && it.length > 7 } && Numbers.full(line.text, code).startsWith("+")
    /** People with a number that does not work from abroad. */ fun homely() = people.filter { it.numbers.any(::homely) && !it.store.startsWith("SIM ") }
    fun mend() = scope.launch {
        val old = homely(); var count = 0
        old.forEach { person -> count += person.numbers.count(::homely); write(person.copy(numbers = person.numbers.map { if (homely(it)) it.copy(text = Numbers.full(it.text, code)) else it }), null, null) }
        undo(if (count == 1) "1 number mended" else "$count numbers mended") { old.forEach { write(it, null, null) } }; read()
    }
    fun nameless() = people.filter { it.name.isBlank() }
    fun empty() = people.filter { it.numbers.isEmpty() && it.mails.isEmpty() }
    /** How much there is to look at. */ fun things() = doubles().size + homely().size + nameless().size + empty().size

    // Files

    /** Adds people from a file. Tells how many were new. */
    fun bring(all: List<Person>, done: (Int) -> Unit) = scope.launch { var count = 0; fresh(all).forEach { if (write(it.copy(id = 0, key = "", photo = ""), Extra(), withContext(disk) { Cards.picture(it) }, true) != null) count++ }; read(); done(count) }
    private fun numbers(person: Person) = person.numbers.map { Numbers.full(it.text, code) }.toSet()
    private fun same(a: Person, b: Person) = a.name == b.name && numbers(a).containsAll(numbers(b))
    private fun fresh(all: List<Person>) = all.filter { new -> people.none { same(it, new) } }.distinct()
    /** Everybody as a file for any phone, with the pictures. Not for the screen's thread. */
    fun cards(all: List<Person> = people): String = Cards.write(all.map { person -> photo(person)?.let { person.copy(photo = Cards.asPhoto(it)) } ?: person })

    /** Everything in this app, locked with a password. */
    suspend fun backup(to: OutputStream, password: String) = withContext(disk) {
        val json = JSONObject().put("state", state.copy(own = emptyList(), bin = emptyList(), extras = emptyMap()).json()).put("people", JSONArray(people.map { person -> JSONObject().put("person", Told.write(person)).put("store", if (person.store == Told.STORE) Told.STORE else "").put("extra", extra(person).json()).put("picture", photo(person)?.let { Base64.encodeToString(it, Base64.NO_WRAP) }.orEmpty()) }))
        Backup.close(to, password).use { it.write(json.toString().toByteArray()) }
    }
    /** Adds what is missing here. Tells how many people that were. */
    suspend fun restore(from: InputStream, password: String): Int {
        val json = withContext(disk) { try { JSONObject(String(Backup.open(from, password).use { it.readBytes() })) } catch (e: JSONException) { throw IOException(e) } }
        val old = State.load(json.getJSONObject("state")); val all = json.getJSONArray("people"); var count = 0
        put(state.copy(groups = old.groups + state.groups, me = if (state.me == Person()) old.me else state.me, cards = state.cards + old.cards.filter { one -> state.cards.none { it.name == one.name } }))
        for (at in 0 until all.length()) {
            val one = all.getJSONObject(at); val person = Told.read(one.getString("person")) ?: continue; val extra = Extra.load(one.getJSONObject("extra")); val here = people.find { same(it, person) }
            if (here != null) { extra(here) { with(extra) }; continue }
            val picture = one.optString("picture").takeIf { it.isNotEmpty() }?.let { Base64.decode(it, Base64.NO_WRAP) }
            if (write(person.copy(id = 0, key = "", photo = "", store = one.getString("store")), extra, picture, true) != null) count++
        }
        read(); return count
    }

    // My cards

    fun me(person: Person) = put(state.copy(me = person))
    val cardsOfMine get() = state.cards
    fun addCard(name: String) { val new = name.trim(); if (new.isNotEmpty() && state.cards.none { it.name == new }) put(state.copy(cards = state.cards + MyCard(new, setOf("Mobile", "Email")))) }
    fun removeCard(name: String) = put(state.copy(cards = state.cards.filter { it.name != name }))
    fun show(name: String, what: String, on: Boolean) = put(state.copy(cards = state.cards.map { if (it.name == name) it.copy(shows = if (on) it.shows + what else it.shows - what) else it }))
    fun myCard(name: String): Person { val shows = state.cards.find { it.name == name }?.shows.orEmpty(); val me = state.me; return Person(name = me.name, numbers = me.numbers.filter { "Mobile" in shows }, mails = me.mails.filter { "Email" in shows }, address = me.address.takeIf { "Address" in shows }.orEmpty(), birthday = me.birthday.takeIf { "Birthday" in shows }.orEmpty(), job = me.job.takeIf { "Works at" in shows }.orEmpty()) }

    companion object { private const val DAY = 86_400_000L; const val KEEP = 30 }
}
