package org.yiuos.phone

import org.yiuos.shared.Person
import org.yiuos.shared.Cards
import org.yiuos.shared.twice
import org.yiuos.shared.plain
import org.yiuos.shared.Keys
import org.yiuos.shared.Numbers
import android.util.AtomicFile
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
import java.io.File
import java.io.IOException
import java.time.ZonedDateTime

/** Contacts and calls that Android keeps for every app. Nothing here may run on the screen's thread. */
interface Book {
    fun people(): List<Person>
    fun calls(): List<Call>
    /** Saves a new person or changes [old]. [picture] is a new one, an empty one takes it away. */ fun save(person: Person, old: Person?, picture: ByteArray?): Boolean
    fun remove(people: List<Person>): Boolean
    fun join(people: List<Person>): Boolean
    fun forget(calls: List<Call>): Boolean
    fun given() = Given()
}

/** What the app Contacts tells, by the keys of people. */
data class Given(/** Ring even when it is quiet. */ val loud: Set<String> = emptySet(), /** On the first page. */ val front: List<String> = emptyList())

data class Extra(/** 0 is like for everyone, else SIM 1 or 2. */ val sim: Int = 0, /** Rings even when the phone is quiet. */ val loud: Boolean = false)
data class Card(val blood: String = "", val allergies: String = "", val medicine: String = "", val helper: String = "", val helperNumber: String = "", /** Can be read without unlocking. */ val shown: Boolean = false)
data class Options(
    val sim: Int = 0, val sims: List<String> = listOf("Personal", "Work"), val flip: Boolean = true, val power: Boolean = false, /** Seconds, or 0 for never. */ val hands: Int = 0, val sayName: Boolean = false, val buzz: Boolean = true,
    val record: Boolean = true, val photo: Boolean = true, val scene: String = "Aegean", /** Months, or 0 for ever. */ val keep: Int = 0, val quick: List<String> = START, val speed: Map<Int, String> = emptyMap(),
) { companion object { val START = listOf("I’ll call you back", "I’m on my way", "In a meeting. Is it urgent?", "Can you write to me?") } }
data class Binned(val card: String, val at: Long)
data class Reminder(val number: String, val at: Long)
data class State(val options: Options = Options(), val rules: Rules = Rules(), val extras: Map<String, Extra> = emptyMap(), val me: Person = Person(), val card: Card = Card(), val bin: List<Binned> = emptyList(), /** Written during a call, found by its number and time. */ val notes: List<Triple<String, Long, String>> = emptyList(), val reminders: List<Reminder> = emptyList(), /** Not doubles, said the person. */ val apart: Set<String> = emptySet()) {
    fun save(): String = JSONObject().put("options", options.run { JSONObject().put("sim", sim).put("sims", JSONArray(sims)).put("flip", flip).put("power", power).put("hands", hands).put("sayName", sayName).put("buzz", buzz).put("record", record).put("photo", photo).put("scene", scene).put("keep", keep).put("quick", JSONArray(quick)).put("speed", JSONObject(speed.mapKeys { "${it.key}" })) })
        .put("rules", rules.json()).put("extras", JSONObject(extras.mapValues { JSONObject().put("sim", it.value.sim).put("loud", it.value.loud) })).put("me", Cards.write(listOf(me)))
        .put("card", card.run { JSONObject().put("blood", blood).put("allergies", allergies).put("medicine", medicine).put("helper", helper).put("number", helperNumber).put("shown", shown) })
        .put("bin", JSONArray(bin.map { JSONObject().put("card", it.card).put("at", it.at) })).put("notes", JSONArray(notes.map { JSONObject().put("number", it.first).put("at", it.second).put("text", it.third) }))
        .put("reminders", JSONArray(reminders.map { JSONObject().put("number", it.number).put("at", it.at) })).put("apart", JSONArray(apart.toList())).toString()
    companion object {
        private fun JSONObject.objects(name: String) = optJSONArray(name)?.let { all -> List(all.length()) { all.getJSONObject(it) } }.orEmpty()
        private fun JSONObject.words(name: String) = optJSONArray(name)?.let { all -> List(all.length()) { all.getString(it) } }
        fun load(text: String): State = JSONObject(text).run {
            State(
                optJSONObject("options")?.run { Options(optInt("sim"), words("sims")?.takeIf { it.size == 2 } ?: Options().sims, optBoolean("flip", true), optBoolean("power"), optInt("hands"), optBoolean("sayName"), optBoolean("buzz", true), optBoolean("record", true), optBoolean("photo", true), optString("scene", "Aegean"), optInt("keep"), words("quick") ?: Options.START, optJSONObject("speed")?.let { all -> all.keys().asSequence().associate { it.toInt() to all.getString(it) } }.orEmpty()) } ?: Options(),
                optJSONObject("rules")?.let(Rules::load) ?: Rules(), optJSONObject("extras")?.let { all -> all.keys().asSequence().associateWith { key -> all.getJSONObject(key).run { Extra(optInt("sim"), optBoolean("loud")) } } }.orEmpty(), Cards.read(optString("me")).firstOrNull()?.let { if (it.name == "No name") it.copy(name = "") else it } ?: Person(),
                optJSONObject("card")?.run { Card(optString("blood"), optString("allergies"), optString("medicine"), optString("helper"), optString("number"), optBoolean("shown")) } ?: Card(),
                objects("bin").map { Binned(it.getString("card"), it.getLong("at")) }, objects("notes").map { Triple(it.getString("number"), it.getLong("at"), it.getString("text")) }, objects("reminders").map { Reminder(it.getString("number"), it.getLong("at")) }, words("apart")?.toSet().orEmpty(),
            )
        }
    }
}

class Shelf(private val folder: File) {
    private val file = AtomicFile(File(folder, "phone.json"))
    @Synchronized fun load(): State? {
        val text = try { String(file.readFully()) } catch (_: IOException) { return null }
        fun damaged(): State? { file.baseFile.copyTo(File(file.baseFile.path + ".damaged-${System.currentTimeMillis()}"), true); return null }
        return try { State.load(text) } catch (_: JSONException) { damaged() } catch (_: NumberFormatException) { damaged() }
    }
    @Synchronized fun save(state: State): Boolean { val out = try { file.startWrite() } catch (_: IOException) { return false }; return try { out.write(state.save().toByteArray()); file.finishWrite(out); true } catch (_: IOException) { file.failWrite(out); false } }
    private val list = File(folder, "sellers.txt")
    fun sellers(): Set<String> = try { list.readLines().toSet() } catch (_: IOException) { emptySet() }
    fun sellers(all: Set<String>) { if (all.isEmpty()) list.delete() else try { list.writeText(all.joinToString("\n")) } catch (_: IOException) { } }
}

class PhoneModel(private val shelf: Shelf, private val book: Book, private val scope: CoroutineScope, private val disk: CoroutineDispatcher, val now: () -> ZonedDateTime, val code: String, private val changed: () -> Unit = {}) {
    var state by mutableStateOf(State()); private set
    var people by mutableStateOf(emptyList<Person>()); private set
    var calls by mutableStateOf(emptyList<Call>()); private set
    /** The people and calls were read once. */ var ready by mutableStateOf(false); private set
    var sellers by mutableStateOf(emptySet<String>()); private set
    var undoable by mutableStateOf<String?>(null)
    private var given by mutableStateOf(Given())
    private var undoing: Binned? = null
    private var writing: Job? = null
    private var byNumber = emptyMap<String, Person>()
    private val time get() = now().toInstant().toEpochMilli()

    init {
        shelf.load()?.let { state = it }; sellers = shelf.sellers()
        val old = time - 30 * 86_400_000L
        if (state.bin.any { it.at < old } || state.reminders.any { it.at < time - 86_400_000L }) put(state.copy(bin = state.bin.filter { it.at >= old }, reminders = state.reminders.filter { it.at >= time - 86_400_000L }))
    }
    private fun put(new: State) { if (new == state) return; state = new; writing = scope.launch { withContext(disk) { shelf.save(state) } }; changed() }
    suspend fun flush() { writing?.join() }
    fun options(change: Options.() -> Options) = put(state.copy(options = state.options.change()))
    fun rules(change: Rules.() -> Rules) = put(state.copy(rules = state.rules.change()))
    fun me(person: Person) = put(state.copy(me = person)); fun card(card: Card) = put(state.copy(card = card))
    fun extra(person: Person, change: Extra.() -> Extra) { val new = extra(person).change(); put(state.copy(extras = if (new == Extra()) state.extras - person.key else state.extras + (person.key to new))) }
    fun extra(person: Person?) = person?.let { state.extras[it.key] } ?: Extra()

    /** Reads Contacts and the calls again. */
    fun load() = scope.launch {
        val (all, list, told) = withContext(disk) { Triple(book.people(), book.calls(), book.given()) }; given = told
        people = all.sortedWith(compareBy({ it.letter == "#" }, { plain(it.shown) })); byNumber = HashMap<String, Person>().also { map -> people.forEach { person -> person.numbers.forEach { map.putIfAbsent(Numbers.full(it.text, code), person) } } }
        calls = list; ready = true
        val keep = state.options.keep
        if (keep > 0) { val until = now().minusMonths(keep.toLong()).toInstant().toEpochMilli(); val old = list.filter { it.at < until }; if (old.isNotEmpty()) { calls = list - old.toSet(); withContext(disk) { book.forget(old) } } }
    }
    fun who(number: String): Person? = if (number.isBlank()) null else byNumber[Numbers.full(number, code)]
    fun loud(number: String) = who(number)?.let { extra(it).loud || it.key in given.loud } == true
    val front get() = given.front.mapNotNull(::person).filter { it.numbers.isNotEmpty() }
    fun person(key: String) = people.find { it.key == key }
    fun nice(number: String) = Numbers.nice(number, code)
    fun name(number: String) = if (number.isBlank()) "Hidden number" else who(number)?.shown ?: nice(number)

    /** People for what was typed on the keypad: names first, then numbers. */
    class Found(val person: Person, val number: String, val part: IntRange?)
    fun typed(text: String): List<Found> {
        val digits = Numbers.clean(text); if (digits.isEmpty()) return emptyList()
        val names = ArrayList<Found>(); val numbers = ArrayList<Found>()
        for (person in people) { val at = Keys.find(person.name, digits); val hit = person.numbers.find { digits in Numbers.clean(it.text) || Numbers.full(it.text, code).contains(Numbers.full(digits, code)) }
            if (at != null && person.numbers.isNotEmpty()) names += Found(person, person.numbers[0].text, at) else if (hit != null) numbers += Found(person, hit.text, null) }
        // Whoever you called last stands first.
        val last = HashMap<String, Long>(); for (call in calls) who(call.number)?.let { last.merge(it.key, call.at, ::maxOf) }
        return names.sortedWith(compareBy<Found>({ it.part!!.first != 0 }, { -(last[it.person.key] ?: 0) })) + numbers
    }
    fun find(words: String): List<Person> { val text = plain(words.trim()); if (text.isEmpty()) return people; val digits = Numbers.clean(words).removePrefix("+"); val all = text.split(' ')
        return people.filter { person -> val name = plain(person.name); all.all { it in name } || text in plain(person.note) || text in plain(person.address) || person.mails.any { text in plain(it.text) } || digits.length > 1 && person.numbers.any { digits in Numbers.clean(it.text) } } }
    /** The SIM for this number: 1 or 2, or 0 to ask. */
    fun sim(number: String) = extra(who(number)).sim.takeIf { it > 0 } ?: state.options.sim

    fun save(person: Person, picture: ByteArray? = null, done: (Boolean) -> Unit = {}) = scope.launch { val old = people.find { it.key == person.key && person.key.isNotEmpty() }; val worked = withContext(disk) { book.save(tidy(person), old, picture) }; if (worked) load().join(); done(worked) }
    private fun tidy(person: Person) = person.copy(name = person.name.trim(), numbers = person.numbers.map { it.copy(text = it.text.trim()) }.filter { Numbers.clean(it.text).isNotEmpty() }, mails = person.mails.map { it.copy(text = it.text.trim()) }.filter { it.text.isNotEmpty() }, address = person.address.trim(), site = person.site.trim(), note = person.note.trim())
    fun remove(person: Person) = scope.launch {
        val kept = Binned(Cards.write(listOf(person)), time)
        if (withContext(disk) { book.remove(listOf(person)) }) { put(state.copy(bin = listOf(kept) + state.bin)); undoing = kept; undoable = "${person.shown} deleted"; load().join() }
    }
    fun undo() { undoing?.let(::back); undoing = null; undoable = null }
    fun back(one: Binned) = scope.launch { val person = Cards.read(one.card).firstOrNull() ?: return@launch; if (withContext(disk) { book.save(person, null, null) }) { put(state.copy(bin = state.bin - one)); load().join() } }
    fun empty() = put(state.copy(bin = emptyList()))
    /** Adds people from a file. Tells how many were new. */
    fun bring(people: List<Person>, done: (Int) -> Unit) = scope.launch {
        val had = this@PhoneModel.people; val fresh = people.filter { new -> had.none { it.name == new.name && it.numbers.map { n -> Numbers.full(n.text, code) }.toSet().containsAll(new.numbers.map { n -> Numbers.full(n.text, code) }) } }.distinct()
        val count = withContext(disk) { fresh.count { book.save(tidy(it).copy(photo = ""), null, Cards.picture(it)) } }; load().join(); done(count)
    }
    private fun List<Person>.together() = map { it.key }.sorted().joinToString(" ")
    fun doubles() = twice(people.filter { it.id >= 0 }, code).filter { it.together() !in state.apart }
    fun join(all: List<Person>) = scope.launch { if (withContext(disk) { book.join(all) }) load().join() }
    fun apart(all: List<Person>) = put(state.copy(apart = state.apart + all.together()))

    fun block(number: String) { val text = number.trim(); val clean = Numbers.clean(text) + if (text.endsWith("*")) "*" else ""; val plainly = if (text.endsWith("*")) clean.replace("**", "*") else clean; if (plainly.trim('*', '+').isNotEmpty() && !blocked(plainly)) rules { copy(list = list + plainly) } }
    fun blocked(number: String) = Guard.blocked(number, state.rules.list, code)
    fun free(number: String) = rules { copy(list = list.filterNot { it == number || Numbers.same(it, number, code) }) }
    fun decide(number: String) = Guard.decide(number, who(number) != null, state.rules, sellers, code)
    fun seller(number: String) = number.isNotBlank() && Numbers.full(number, code) in sellers
    /** A list of numbers, one in each line. Tells how many it has. */
    fun sellers(text: String): Int { val all = text.lineSequence().map { Numbers.full(it.substringBefore(',').substringBefore('#').trim(), code) }.filter { it.count(Char::isDigit) >= 7 }.toSet(); sellers = all; scope.launch(disk) { shelf.sellers(all) }; return all.size }

    fun forget(calls: List<Call>) = scope.launch { if (withContext(disk) { book.forget(calls) }) load().join() }
    fun note(number: String, text: String) { if (text.isNotBlank()) put(state.copy(notes = (listOf(Triple(Numbers.clean(number), time, text.trim())) + state.notes).take(500))) }
    fun notes(number: String) = state.notes.filter { Numbers.same(it.first, number, code) }
    fun remind(number: String, at: Long) = put(state.copy(reminders = state.reminders.filterNot { it.number == number } + Reminder(number, at)))
    /** Reminders whose time came. They are told once. */
    fun due(): List<Reminder> { val all = state.reminders.filter { it.at <= time }; if (all.isNotEmpty()) put(state.copy(reminders = state.reminders - all.toSet())); return all }
}
