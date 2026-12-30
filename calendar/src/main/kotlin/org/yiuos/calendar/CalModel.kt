package org.yiuos.calendar

import org.yiuos.shared.NameDays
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
import org.yiuos.shared.Holidays
import java.io.File
import java.io.IOException
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.MonthDay
import java.time.ZonedDateTime
import java.util.UUID

/** Where the events of a calendar come from. */
enum class Kind { Phone, Server, Web, Birthdays, Holidays, Names }
/** One calendar. [tag] tells if the server has something new. [gone] is what the server must still delete, with its version. */
data class Cal(
    val id: String, val name: String, val color: Int, val on: Boolean = true, val kind: Kind = Kind.Phone, val url: String = "", val account: String = "", val locked: Boolean = false,
    val country: String = "", val tag: String = "", val gone: List<Pair<String, String>> = emptyList(),
) {
    val own get() = !locked && (kind == Kind.Phone || kind == Kind.Server)
}
data class Account(val id: String, val address: String, val user: String, val home: String)
data class Options(
    val open: String = "Month", val first: DayOfWeek = DayOfWeek.MONDAY, val second: String = "None", val weeks: Boolean = false, val hide: Boolean = false,
    /** Minutes before a new event, or null for no reminder. */ val soft: Int? = 60, val again: Boolean = false, val names: Boolean = false,
)
/** A reminder that comes back, because it was put off or not answered. */
data class Bell(val event: Long, val key: LocalDateTime, val at: LocalDateTime)
data class Contact(val name: String, val birthday: MonthDay?, val year: Int?)
enum class Which(val title: String) { One("Only this one"), Later("This and later ones"), All("All of them") }

data class State(val cals: List<Cal>, val events: List<Event> = emptyList(), val accounts: List<Account> = emptyList(), val options: Options = Options(), val bells: List<Bell> = emptyList(), /** Reminders until then were told. */ val told: LocalDateTime? = null) {
    fun save(): String = JSONObject().put("cals", JSONArray(cals.map { cal ->
        JSONObject().put("id", cal.id).put("name", cal.name).put("color", cal.color).put("on", cal.on).put("kind", cal.kind.name).put("url", cal.url).put("account", cal.account).put("locked", cal.locked).put("country", cal.country).put("tag", cal.tag).put("gone", JSONArray(cal.gone.map { JSONArray(listOf(it.first, it.second)) }))
    })).put("events", JSONArray(events.map { it.json() })).put("accounts", JSONArray(accounts.map { JSONObject().put("id", it.id).put("address", it.address).put("user", it.user).put("home", it.home) }))
        .put("options", options.run { JSONObject().put("open", open).put("first", first.name).put("second", second).put("weeks", weeks).put("hide", hide).put("soft", soft ?: -1).put("again", again).put("names", names) })
        .put("bells", JSONArray(bells.map { JSONObject().put("event", it.event).put("key", "${it.key}").put("at", "${it.at}") })).apply { if (told != null) put("told", "$told") }.toString()

    companion object {
        val start = listOf(
            Cal("mine", "Mine", 0xFFB53E0C.toInt()), Cal("work", "Work", 0xFF2F6FD6.toInt()), Cal("family", "Family", 0xFF23895A.toInt()), Cal("birthdays", "Birthdays", 0xFF8A5BD1.toInt(), false, Kind.Birthdays, locked = true),
            Cal("holidays", "Holidays", 0xFFD0394A.toInt(), true, Kind.Holidays, country = "GR", locked = true), Cal("names", "Name days", 0xFFA8790C.toInt(), false, Kind.Names, locked = true),
        )
        fun load(text: String): State = JSONObject(text).run {
            State(
                objects("cals").map { json -> Cal(json.getString("id"), json.getString("name"), json.getInt("color"), json.optBoolean("on", true), named(json.optString("kind"), Kind.Phone), json.optString("url"), json.optString("account"), json.optBoolean("locked"), json.optString("country"), json.optString("tag"), json.getJSONArray("gone").let { all -> List(all.length()) { all.getJSONArray(it).run { getString(0) to getString(1) } } }) },
                objects("events").map(Event::load), objects("accounts").map { Account(it.getString("id"), it.getString("address"), it.getString("user"), it.getString("home")) },
                optJSONObject("options")?.run { Options(optString("open", "Month"), named(optString("first"), DayOfWeek.MONDAY), optString("second", "None"), optBoolean("weeks"), optBoolean("hide"), optInt("soft", 60).takeIf { it >= 0 }, optBoolean("again"), optBoolean("names")) } ?: Options(),
                objects("bells").map { Bell(it.getLong("event"), LocalDateTime.parse(it.getString("key")), LocalDateTime.parse(it.getString("at"))) }, optString("told").ifEmpty { null }?.let(LocalDateTime::parse),
            )
        }
    }
}

/** Keeps the calendar in Calendar's own folder on the phone. */
class Shelf(private val folder: File) {
    private val file = AtomicFile(File(folder, "calendar.json"))
    /** A damaged file is put aside instead of being written over. */
    @Synchronized fun load(): State? {
        val text = try { String(file.readFully()) } catch (_: IOException) { return null }
        fun damaged(): State? { file.baseFile.copyTo(File(file.baseFile.path + ".damaged-${System.currentTimeMillis()}"), overwrite = true); return null }
        return try { State.load(text) } catch (_: JSONException) { damaged() } catch (_: DateTimeException) { damaged() }
    }
    @Synchronized fun save(state: State): Boolean {
        val out = try { file.startWrite() } catch (_: IOException) { return false }
        return try { out.write(state.save().toByteArray()); file.finishWrite(out); true } catch (_: IOException) { file.failWrite(out); false }
    }
    private val papers = File(folder, "papers")
    /** A file that belongs to an event. */
    fun paper(name: String) = File(papers, name.replace('/', '_'))
    fun add(name: String, bytes: ByteArray): Paper? = try { papers.mkdirs(); val kept = "${UUID.randomUUID()}" + name.substringAfterLast('.', "").filter(Char::isLetterOrDigit).take(8).let { if (it.isEmpty()) "" else ".$it" }; paper(kept).writeBytes(bytes); Paper(name, kept, bytes.size.toLong()) } catch (_: IOException) { null }
    /** Deletes files that no event uses. A fresh one may belong to an event that is not saved yet. */
    fun tidy(state: State) { val used = state.events.flatMap { it.files }.map { it.kept }.toSet(); papers.listFiles { file -> file.name !in used && file.lastModified() < System.currentTimeMillis() - 86_400_000 }?.forEach { it.delete() } }
}

class CalModel(val shelf: Shelf, private val scope: CoroutineScope, private val disk: CoroutineDispatcher, val now: () -> ZonedDateTime, private val changed: () -> Unit) {
    var state by mutableStateOf(State(State.start)); private set
    /** The people in Contacts, for birthdays and name days. Only read while the person allows it, and never kept. */
    var people by mutableStateOf(emptyList<Contact>())
    /** There was no room to save. */
    var full by mutableStateOf(false); private set
    var syncing by mutableStateOf(false)
    /** Why the last sync did not work, for each account or web calendar. */
    var trouble by mutableStateOf(emptyMap<String, String>())
    private var writing: Job? = null
    private val zone get() = now().zone
    private val time get() = now().toLocalDateTime()
    val today: LocalDate get() = now().toLocalDate()

    init {
        shelf.load()?.let { state = it }
        val old = now().toInstant().toEpochMilli() - 30 * 86_400_000L
        if (state.events.any { it.binned in 1..old }) put(state.copy(events = state.events.filterNot { it.binned in 1..old }))
        // From now on reminders are told.
        if (state.told == null) put(state.copy(told = time))
        shelf.tidy(state)
    }

    private fun put(new: State) {
        if (new == state) return
        state = new
        writing = scope.launch { val worked = withContext(disk) { shelf.save(state) }; full = !worked }
        changed()
    }
    suspend fun flush() { writing?.join() }
    fun options(change: Options.() -> Options) = put(state.copy(options = state.options.change()))

    // Calendars

    fun cal(id: String) = state.cals.find { it.id == id }
    fun locked(event: Event) = cal(event.cal)?.own != true
    fun show(id: String, on: Boolean) = cals(id) { copy(on = on) }
    fun paint(id: String, name: String, color: Int) = cals(id) { copy(name = name.ifBlank { this.name }, color = color) }
    private fun cals(id: String, change: Cal.() -> Cal) = put(state.copy(cals = state.cals.map { if (it.id == id) it.change() else it }))
    private fun add(cal: Cal): String { put(state.copy(cals = state.cals + cal)); return cal.id }
    fun freeColor() = COLORS.firstOrNull { color -> state.cals.none { it.color == color } } ?: COLORS.random()
    fun addCal(name: String, color: Int) = add(Cal("${UUID.randomUUID()}", name, color))
    fun addWeb(url: String, name: String) = add(Cal("${UUID.randomUUID()}", name, freeColor(), kind = Kind.Web, url = url, locked = true))
    fun addCountry(code: String) = state.cals.find { it.kind == Kind.Holidays && it.country == code }?.id ?: add(Cal("${UUID.randomUUID()}", "Holidays in ${Holidays.name(code) ?: code}", freeColor(), kind = Kind.Holidays, country = code, locked = true))
    /** Takes a calendar off the phone. What is on a server stays there. */
    fun removeCal(id: String) {
        val cal = cal(id) ?: return
        val left = state.cals.filter { it.id != id }
        put(state.copy(cals = left, events = state.events.filter { it.cal != id }, accounts = state.accounts.filter { account -> account.id != cal.account || left.any { it.account == account.id } }))
    }
    fun addServer(address: String, user: String, found: Dav.Found) {
        val account = state.accounts.find { it.home == found.home && it.user == user } ?: Account("${UUID.randomUUID()}", address, user, found.home)
        put(state.copy(accounts = state.accounts.filter { it.id != account.id } + account)); remote(account.id, found.cals)
    }
    /** The calendars that a server has now. */
    private fun remote(account: String, all: List<Dav.Remote>) {
        val known = state.cals.filter { it.account == account }.associateBy { it.url }
        val gone = known.filter { (url, _) -> all.none { it.url == url } }.values.map { it.id }.toSet()
        val new = all.filter { it.url !in known }.map { Cal("${UUID.randomUUID()}", it.name, it.color ?: freeColor(), kind = Kind.Server, url = it.url, account = account, locked = it.locked) }
        put(state.copy(cals = state.cals.filter { it.id !in gone }.map { cal -> if (cal.account == account) all.find { it.url == cal.url }?.let { cal.copy(locked = it.locked) } ?: cal else cal } + new, events = state.events.filter { it.cal !in gone }))
    }

    // Looking

    fun find(id: Long) = state.events.find { it.id == id }
    fun shown(event: Event, key: LocalDateTime): Shown {
        val own = event.zoneOr(zone); fun here(at: LocalDateTime) = if (own == zone) at else at.atZone(own).withZoneSameInstant(zone).toLocalDateTime()
        return Shown(event, here(key), here(key.plus(Duration.between(event.start, event.end))), key)
    }

    private class Seen(val state: State, val people: List<Contact>, val today: LocalDate, val zone: java.time.ZoneId) { val parts = HashMap<Pair<LocalDate, LocalDate>, List<Shown>>() }
    private var seen: Seen? = null
    /** What happens from [from] to [to], both included, in the order of a day. */
    fun between(from: LocalDate, to: LocalDate): List<Shown> {
        val state = state; val people = people
        val seen = seen?.takeIf { it.state === state && it.people === people && it.today == today && it.zone == zone } ?: Seen(state, people, today, zone).also { seen = it }
        return seen.parts.getOrPut(from to to) { look(state, people, from, to) }
    }
    private val order = compareBy<Shown>({ !it.event.allDay }, { it.start }, { shown -> state.cals.indexOfFirst { it.id == shown.event.cal }.let { if (state.cals.getOrNull(it)?.own == false) it else 99 } }, { it.event.title })
    private fun look(state: State, people: List<Contact>, from: LocalDate, to: LocalDate): List<Shown> {
        val on = state.cals.filter { it.on }.associateBy { it.id }
        val real = state.events.filter { it.binned == 0L && it.cal in on && !(state.options.hide && it.answer == Answer.No) }
        // Some of a row were changed, and stand for themselves.
        val apart = real.ifEmpty { emptyList() }.let { state.events.filter { it.instead != null && it.binned == 0L }.groupBy({ it.cal to it.uid }, { it.instead!! }) }
        val out = ArrayList<Shown>(); val today = today
        for (event in real) {
            if (event.type == Type.Todo && event.rule.isEmpty() && event.start !in event.done) {
                val one = shown(event, event.start)
                if (one.lastDay < today) { if (today in from..to) out += one.copy(start = today.atStartOfDay(), end = today.atStartOfDay(), late = true); continue }
            }
            val changed = if (event.repeats) apart[event.cal to event.uid].orEmpty() else emptyList()
            event.times(from, to, zone).filterTo(out) { it.key !in changed }
        }
        for (cal in on.values) if (!cal.own) for (year in from.year..to.year) out += made(cal, people, year).filter { it.touches(from, to) }
        return out.sortedWith(order)
    }
    /** Events that are worked out instead of kept. */
    private fun made(cal: Cal, people: List<Contact>, year: Int): List<Shown> {
        fun whole(day: LocalDate, title: String) = day.atStartOfDay().let { Shown(Event(0, cal.id, title, it, it.plusDays(1), true, type = if (cal.kind == Kind.Birthdays) Type.Birthday else Type.Event), it, it.plusDays(1), it) }
        return when (cal.kind) {
            Kind.Holidays -> Holidays.of(cal.country, year).map { (day, name) -> whole(day, name) }
            Kind.Birthdays -> people.mapNotNull { one -> one.birthday?.takeIf { one.year == null || year >= one.year }?.let { whole(it.atYear(year), birthday(one.name) + (one.year?.takeIf { born -> year > born }?.let { born -> ", ${year - born}" } ?: "")) } }
            Kind.Names -> people.mapNotNull { one -> NameDays.on(one.name, year)?.let { whole(it, "Name day: ${one.name}") } }.distinctBy { it.event.title }
            else -> emptyList()
        }
    }
    private fun birthday(name: String) = "$name’s birthday"

    /** Each match once, the newest first. A row shows its next time. */
    fun search(text: String, cal: String?): List<Shown> {
        val words = text.trim().lowercase(); if (words.isEmpty()) return emptyList()
        val today = today; val out = ArrayList<Shown>()
        for (event in state.events) if (event.binned == 0L && (cal == null || event.cal == cal) && (listOf(event.title, event.place, event.notes) + event.people.map { it.name }).any { words in it.lowercase() })
            out += if (event.repeats) event.times(today, today.plusYears(1), zone).firstOrNull { it.start >= time } ?: shown(event, event.start) else shown(event, event.start)
        for (one in state.cals) if (one.on && !one.own && (cal == null || one.id == cal)) for (year in today.year..today.year + 1) out += made(one, people, year).filter { words in it.event.title.lowercase() && it.day >= today && it.day < today.plusYears(1) }
        return out.sortedByDescending { it.start }
    }

    // Changing

    private var before: Pair<Set<Pair<String, String>>, List<Event>>? = null
    /** What the last change did, so that it can be taken back. */
    var undoable by mutableStateOf<String?>(null)
    private fun row(uid: String, cal: String) = state.events.filter { it.uid == uid && it.cal == cal }
    private fun remember(event: Event, what: String?) { before = setOf(event.uid to event.cal) to row(event.uid, event.cal); undoable = what }
    fun undo() {
        val (rows, old) = before ?: return; before = null; undoable = null
        val news = state.events.filter { new -> rows.none { it.first == new.uid && it.second == new.cal } && new.id !in later }
        val cals = state.cals.map { cal -> cal.copy(gone = cal.gone.filter { (href, _) -> old.none { it.cal == cal.id && it.href == href } }) }
        put(state.copy(events = news + old.map { it.copy(fresh = server(it.cal), tag = it.tag) }, cals = cals)); later = emptySet()
    }
    /** Events that the last change made. */
    private var later = emptySet<Long>()

    private fun server(cal: String) = cal(cal)?.kind == Kind.Server
    private fun number() = (state.events.maxOfOrNull { it.id } ?: 0) + 1
    private fun Event.touched() = copy(changed = maxOf(now().toInstant().toEpochMilli(), changed + 1), fresh = server(cal))

    fun keep(event: Event): Long {
        val new = event.copy(id = if (event.id > 0) event.id else number(), uid = event.uid.ifEmpty { "${UUID.randomUUID()}" }).touched()
        put(state.copy(events = state.events.filter { it.id != new.id } + new)); return new.id
    }

    private fun swap(old: List<Event>, new: List<Event>) {
        // What moves to another calendar is new there, and must go from its old server.
        val from = old.firstOrNull()?.cal; val moved = from != null && new.isNotEmpty() && new.none { it.cal == from }
        val gone = if (new.isEmpty() || moved) old.filter { it.href.isNotEmpty() }.map { it.href to it.tag }.distinct() else emptyList()
        val ids = old.map { it.id }.toSet()
        put(state.copy(
            events = state.events.filter { it.id !in ids } + new.map { (if (moved) it.copy(href = "", tag = "") else it).touched() },
            cals = state.cals.map { if (it.id == from && it.kind == Kind.Server) it.copy(gone = (it.gone + gone).distinct()) else it },
        ))
    }

    /** Changes [shown] into [new], which has the time and day of this one. */
    fun change(shown: Shown, new: Event, which: Which) {
        val old = find(shown.event.id) ?: return; remember(old, null)
        val all = row(old.uid, old.cal); val rest = all.filter { it.id != old.id }
        if (!old.repeats) { swap(listOf(old), listOf(new.copy(id = old.id, uid = if (new.cal == old.cal) old.uid else "${UUID.randomUUID()}", instead = if (new.cal == old.cal) old.instead else null, href = old.href, tag = old.tag))); return }
        when (which) {
            Which.One -> { val one = new.copy(id = number(), rule = "", skip = emptySet(), instead = shown.key, done = emptySet()); later = setOf(one.id)
                if (new.cal == old.cal) swap(all, all + one) else { swap(all, all.map { if (it.id == old.id) it.copy(skip = it.skip + shown.key) else it }); put(state.copy(events = state.events + one.copy(uid = "${UUID.randomUUID()}", instead = null, href = "", tag = "").touched())) } }
            Which.Later -> if (shown.key <= old.start) change(shown, new, Which.All) else {
                val next = new.copy(id = number(), uid = "${UUID.randomUUID()}", rule = shorter(new.rule, old, shown.key), skip = old.skip.filter { it >= shown.key }.toSet(), href = "", tag = ""); later = setOf(next.id)
                swap(all, ended(old, rest, shown.key)); put(state.copy(events = state.events + next.touched()))
            }
            Which.All -> {
                val by = Duration.between(shown.key, new.start); fun move(at: LocalDateTime) = at.plus(by)
                val start = move(old.start); val uid = if (new.cal == old.cal) old.uid else "${UUID.randomUUID()}"
                val whole = new.copy(id = old.id, uid = uid, start = start, end = start.plus(Duration.between(new.start, new.end)), rule = days(new.rule, old, shown.key, new.start), skip = old.skip.map(::move).toSet(), done = old.done.map(::move).toSet(), href = old.href, tag = old.tag)
                swap(all, listOf(whole) + rest.map { it.copy(uid = uid, cal = new.cal, instead = it.instead?.let(::move)) })
            }
        }
    }
    /** When a row that runs on one day of the week moves to another day, its rule moves too. */
    private fun days(rule: String, old: Event, key: LocalDateTime, start: LocalDateTime): String {
        val known = Rule.read(rule) ?: return rule
        if (rule != old.rule || !known.simple || known.weekdays.isEmpty() || key.dayOfWeek == start.dayOfWeek) return rule
        val by = (start.dayOfWeek.value - key.dayOfWeek.value).toLong(); val moved = known.weekdays.map { it.plus(by) }.sorted().joinToString(",") { Rule.DAYS[it.value - 1] }
        return rule.split(';').joinToString(";") { if (it.startsWith("BYDAY=")) "BYDAY=$moved" else it }
    }
    private fun passed(old: Event, key: LocalDateTime): Int = Rule.read(old.rule)?.dates(old.start, old.start.toLocalDate(), key.toLocalDate(), old.type == Type.Birthday, old.zoneOr(zone))?.count { it < key } ?: 0
    private fun shorter(rule: String, old: Event, key: LocalDateTime): String { val count = Rule.read(rule)?.count; return if (count == null || rule != old.rule) rule else rule.split(';').joinToString(";") { if (it.startsWith("COUNT=")) "COUNT=${(count - passed(old, key)).coerceAtLeast(1)}" else it } }
    private fun ended(old: Event, rest: List<Event>, key: LocalDateTime) = listOf(old.copy(rule = Rule.until(old.rule, key.toLocalDate().minusDays(1)), skip = old.skip.filter { it < key }.toSet())) + rest.filter { it.instead == null || it.instead < key }

    fun delete(shown: Shown, which: Which) {
        val old = find(shown.event.id) ?: return; val all = row(old.uid, old.cal)
        val stamp = now().toInstant().toEpochMilli()
        // One that was changed belongs to a row. Without it, its old time must stay empty too.
        if (old.instead != null && which == Which.One) { remember(old, "Deleted"); swap(all, all.filter { it.id != old.id }.map { if (it.repeats) it.copy(skip = it.skip + old.instead) else it }); return }
        val main = if (old.instead != null) all.find { it.repeats } ?: old else old
        remember(old, "Deleted")
        when {
            which == Which.One && main.repeats -> swap(all, all.map { if (it.id == main.id) it.copy(skip = it.skip + shown.key) else it })
            which == Which.Later && main.repeats && shown.key > main.start -> swap(all, ended(main, all.filter { it.id != main.id }, old.instead ?: shown.key))
            else -> { swap(all, emptyList()); put(state.copy(events = state.events + all.map { it.copy(binned = stamp, href = "", tag = "") }, bells = state.bells.filter { bell -> all.none { it.id == bell.event } })) }
        }
    }
    fun bin() = state.events.filter { it.binned > 0 && it.instead == null }.sortedByDescending { it.binned }
    fun restore(id: Long) { val one = find(id) ?: return; put(state.copy(events = state.events.map { if (it.uid == one.uid && it.cal == one.cal && it.binned > 0) it.copy(binned = 0).touched() else it })) }
    fun erase(id: Long?) { val one = id?.let(::find); put(state.copy(events = state.events.filterNot { it.binned > 0 && (id == null || it.uid == one?.uid) })) }

    fun tick(shown: Shown) {
        val event = find(shown.event.id) ?: return
        put(state.copy(events = state.events.map { if (it.id == event.id) it.copy(done = if (shown.key in it.done) it.done - shown.key else it.done + shown.key).touched() else it }, bells = state.bells.filter { it.event != event.id || it.key != shown.key }))
    }
    fun set(id: Long, change: Event.() -> Event) = put(state.copy(events = state.events.map { if (it.id == id) it.change().touched() else it }))

    // Reminders

    private fun bellTime(shown: Shown, minutes: Int) = (if (shown.event.allDay) shown.start.with(Event.NINE) else shown.start).minusMinutes(minutes.toLong())
    private fun loud(shown: Shown) = shown.event.answer != Answer.No && !shown.done && !shown.late
    private fun bells(from: LocalDateTime, days: Long): List<Pair<LocalDateTime, Shown>> {
        val most = state.events.filter { it.binned == 0L }.maxOfOrNull { it.tell.maxOrNull() ?: 0 } ?: return emptyList()
        val least = state.events.minOf { it.tell.minOrNull() ?: 0 }.coerceAtMost(0)
        return between(from.toLocalDate().minusDays(1 - least / 1440L), from.toLocalDate().plusDays(days + most / 1440 + 1)).filter { it.event.id > 0 && loud(it) }.flatMap { shown -> shown.event.tell.map { bellTime(shown, it) to shown } }
    }

    /** When Calendar must wake next. Far away ones are planned later. */
    fun nextBell(): LocalDateTime? {
        val from = state.told ?: time
        return (bells(from, 40).map { it.first }.filter { it > from } + state.bells.map { it.at }).minOrNull()
    }
    /** The reminders that are due now. Each is told once. */
    fun due(): List<Shown> {
        val now = time; val from = state.told
        val new = if (from == null || from > now) emptyList() else bells(from, 1).filter { it.first > from && it.first <= now }.map { it.second }
        val old = state.bells.filter { it.at <= now }.mapNotNull { bell -> find(bell.event)?.takeIf { it.binned == 0L }?.let { shown(it, bell.key) } }.filter(::loud)
        // After a time without power, reminders of things that are over would only be noise.
        val all = (new + old).distinctBy { it.event.id to it.key }.filter { it.end >= now || it.event.type == Type.Todo || it.event.allDay && it.lastDay >= now.toLocalDate() }
        val left = state.bells.filter { it.at > now && all.none { shown -> shown.event.id == it.event && shown.key == it.key } }
        put(state.copy(told = now, bells = if (state.options.again) left + all.map { Bell(it.event.id, it.key, now.plusMinutes(5)) } else left))
        return all
    }
    fun snooze(id: Long, key: LocalDateTime, minutes: Long) = put(state.copy(bells = state.bells.filter { it.event != id || it.key != key } + Bell(id, key, time.plusMinutes(minutes))))
    fun answered(id: Long, key: LocalDateTime) = put(state.copy(bells = state.bells.filter { it.event != id || it.key != key }))

    // Files

    fun export(cal: String? = null): String = Ics.write(state.events.filter { it.binned == 0L && (cal == null || it.cal == cal) && this.cal(it.cal)?.kind != Kind.Web }, calendar = { cal(it.cal)?.name.orEmpty() }, paper = { try { shelf.paper(it.kept).readBytes() } catch (_: IOException) { null } })

    /** Adds the events of a file to [into], and those from a saved file to their own calendar. Null if it is no calendar. */
    fun bring(text: String, into: String): Int? {
        if (!Ics.isCalendar(text)) return null
        val known = state.events.map { it.uid to it.instead }.toSet(); val new = Ics.readAll(text, zone).filter { (it.event.uid to it.event.instead) !in known || it.event.uid.isEmpty() }
        val places = HashMap<String, String>()
        for (name in new.mapNotNull { it.calendar?.ifBlank { null } }.distinct()) places[name] = state.cals.find { it.own && it.name == name }?.id ?: addCal(name, freeColor())
        var id = number()
        val events = new.map { read -> read.event.run { copy(id = id++, cal = places[read.calendar] ?: into, uid = uid.ifEmpty { "${UUID.randomUUID()}" }, files = read.papers.mapNotNull { shelf.add(it.first, it.second) }) }.touched() }
        put(state.copy(events = state.events + events)); return events.size
    }

    /** A web calendar was read. Its events take the place of the old ones. */
    fun webRead(id: String, events: List<Event>, tag: String) {
        var number = number(); val old = state.events.filter { it.cal == id }.associateBy { it.uid to it.instead }
        val new = events.map { it.copy(id = old[it.uid to it.instead]?.id ?: number++, cal = id) }
        put(state.copy(events = state.events.filter { it.cal != id } + new, cals = state.cals.map { if (it.id == id) it.copy(tag = tag) else it }))
    }

    /** Takes over what a server answered. Returns why it did not work, or null. */
    fun synced(result: Dav.Result): String? {
        if (result is Dav.Failed) return result.why
        result as Dav.Synced; remote(result.account, result.cals)
        var number = number(); var events = state.events
        val cals = state.cals.map { cal ->
            val news = result.news.find { it.url == cal.url && cal.account == result.account } ?: return@map cal
            fun mine(event: Event) = event.cal == cal.id && event.binned == 0L
            for (sent in news.sent) events = events.map { if (mine(it) && it.uid == sent.uid && it.changed <= sent.changed) it.copy(href = sent.href, tag = sent.tag, fresh = false) else if (mine(it) && it.uid == sent.uid) it.copy(href = sent.href, tag = sent.tag) else it }
            // Both sides changed it. The version of the server stays, and mine becomes a new event beside it.
            for (uid in news.clashes) { val new = "${UUID.randomUUID()}"; events = events.map { if (mine(it) && it.uid == uid) it.copy(uid = new, title = "${it.title} (from this phone)", href = "", tag = "", fresh = true) else it } }
            events = events.filterNot { mine(it) && it.href in news.gone && !it.fresh }
            for (file in news.files) {
                val old = events.filter { mine(it) && it.href == file.href }
                if (old.any { it.fresh }) continue
                events = events - old.toSet() + file.events.map { new ->
                    val known = old.find { it.instead == new.instead }
                    new.copy(id = known?.id ?: number++, cal = cal.id, href = file.href, tag = file.tag, files = known?.files.orEmpty())
                }
            }
            cal.copy(tag = news.tag, gone = cal.gone - news.deleted.toSet())
        }
        put(state.copy(events = events, cals = cals))
        return result.news.flatMap { it.refused }.takeIf { it.isNotEmpty() }?.let { "The server did not take ${Words.and(it.map { title -> "“$title”" })}." }
    }

    companion object {
        val COLORS = listOf(0xFFB53E0C, 0xFF2F6FD6, 0xFF23895A, 0xFF8A5BD1, 0xFFD0394A, 0xFFA8790C, 0xFF00838F, 0xFFC2417F, 0xFF5D606B, 0xFF46386F).map { it.toInt() }
    }
}
