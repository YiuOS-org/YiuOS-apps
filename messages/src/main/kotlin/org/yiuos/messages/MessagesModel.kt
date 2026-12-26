package org.yiuos.messages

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
import org.yiuos.shared.Numbers
import org.yiuos.shared.plain
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZonedDateTime

/** The messages Android keeps for every app. Nothing here may run on the screen's thread. */
interface Post {
    /** Newest first, without the messages that are [gone]: key, conversation and time. */ fun talks(gone: (String, Long, Long) -> Boolean): List<Talk>
    /** The newest [most], oldest first. */ fun messages(thread: Long, most: Int): List<Message>
    fun some(keys: Collection<String>): List<Message>
    /** Newest first. Small and large letters and accents are the same. */ fun find(words: String, most: Int): List<Message>
    /** Messages with pictures, voices or files. -1 is every conversation. */ fun files(thread: Long, most: Int): List<Message>
    fun came(from: Long, to: Long): List<Message>
    fun read(thread: Long, on: Boolean)
    fun remove(keys: Collection<String>)
    fun clear(thread: Long, until: Long)
    fun thread(numbers: List<String>): Long
    fun numbers(thread: Long): List<String>
    fun people(): List<Friend>
    fun blocked(): List<String>
    fun block(number: String, on: Boolean)
}
interface Sender {
    /** [alone]: everyone gets a message of their own. [sim] is 1 or 2, or 0 for the usual one. */
    fun send(thread: Long, numbers: List<String>, text: String, pieces: List<Piece>, sim: Int, alone: Boolean)
    fun again(message: Message)
    /** Gets a picture message that waits. */ fun fetch(message: Message)
}

data class Options(
    /** "All", "Name" or "Nothing". */ val lock: String = "All", val copy: Boolean = true, val nag: Boolean = false, /** Days, or 0 for never. */ val codes: Int = 1, val warn: Boolean = true, val strangers: Boolean = false, val quick: List<String> = START,
    /** 0 is small, 2 is large. */ val size: Int = 1, val latin: Boolean = false, val report: Boolean = true, val color: Int = 0, val right: String = "Call", val left: String = "Put away", val sim: Int = 0, val roam: Boolean = false,
) { companion object { val START = listOf("Great, see you!", "I’ll be a bit late", "Yes", "No", "Thank you!", "Can I call you later?") } }
/** What is different in one conversation. */
data class Look(/** -1 is like everywhere. */ val color: Int = -1, val picture: Boolean = false, val alone: Boolean = false, val bubble: Boolean = false)
/** [key] is a message, or "t5" for a whole conversation up to [until]. */
data class Binned(val key: String, val at: Long, val until: Long = 0) { val thread get() = if (key.startsWith("t")) key.drop(1).toLong() else -1 }
data class Reminder(val key: String, val thread: Long, val number: String, val text: String, val at: Long)
data class State(
    val options: Options = Options(), val pins: List<Long> = emptyList(), val quiet: Map<Long, Long> = emptyMap(), val hidden: Set<Long> = emptySet(), /** Put away until a newer message comes. */ val away: Map<Long, Long> = emptyMap(), val bin: List<Binned> = emptyList(), val stars: List<String> = emptyList(),
    val looks: Map<Long, Look> = emptyMap(), val drafts: Map<Long, String> = emptyMap(), val later: List<Later> = emptyList(), val reminders: List<Reminder> = emptyList(), /** The person said that this sender is fine. */ val trusted: Set<Long> = emptySet(),
) {
    private fun <V> json(map: Map<Long, V>, change: (V) -> Any) = JSONObject().apply { map.forEach { (key, value) -> put("$key", change(value)) } }
    fun save(): String = JSONObject().put("options", options.run { JSONObject().put("lock", lock).put("copy", copy).put("nag", nag).put("codes", codes).put("warn", warn).put("strangers", strangers).put("quick", JSONArray(quick)).put("size", size).put("latin", latin).put("report", report).put("color", color).put("right", right).put("left", left).put("sim", sim).put("roam", roam) })
        .put("pins", JSONArray(pins)).put("quiet", json(quiet) { it }).put("hidden", JSONArray(hidden.toList())).put("away", json(away) { it }).put("bin", JSONArray(bin.map { JSONObject().put("key", it.key).put("at", it.at).put("until", it.until) })).put("stars", JSONArray(stars))
        .put("looks", json(looks) { JSONObject().put("color", it.color).put("picture", it.picture).put("alone", it.alone).put("bubble", it.bubble) }).put("drafts", json(drafts) { it }).put("trusted", JSONArray(trusted.toList()))
        .put("later", JSONArray(later.map { JSONObject().put("id", it.id).put("numbers", JSONArray(it.numbers)).put("text", it.text).put("at", it.at).put("again", it.again).put("sim", it.sim) }))
        .put("reminders", JSONArray(reminders.map { JSONObject().put("key", it.key).put("thread", it.thread).put("number", it.number).put("text", it.text).put("at", it.at) })).toString()
    companion object {
        private fun JSONObject.objects(name: String) = optJSONArray(name)?.let { all -> List(all.length()) { all.getJSONObject(it) } }.orEmpty()
        private fun JSONObject.words(name: String) = optJSONArray(name)?.let { all -> List(all.length()) { all.getString(it) } }
        private fun JSONObject.longs(name: String) = optJSONArray(name)?.let { all -> List(all.length()) { all.getLong(it) } }.orEmpty()
        private fun <V> JSONObject.map(name: String, read: JSONObject.(String) -> V): Map<Long, V> = optJSONObject(name)?.let { all -> all.keys().asSequence().associate { it.toLong() to all.read(it) } }.orEmpty()
        fun load(text: String): State = JSONObject(text).run {
            State(
                optJSONObject("options")?.run { Options(optString("lock", "All"), optBoolean("copy", true), optBoolean("nag"), optInt("codes", 1), optBoolean("warn", true), optBoolean("strangers"), words("quick") ?: Options.START, optInt("size", 1), optBoolean("latin"), optBoolean("report", true), optInt("color"), optString("right", "Call"), optString("left", "Put away"), optInt("sim"), optBoolean("roam")) } ?: Options(),
                longs("pins"), map("quiet") { getLong(it) }, longs("hidden").toSet(), map("away") { getLong(it) }, objects("bin").map { Binned(it.getString("key"), it.getLong("at"), it.optLong("until")) }, words("stars").orEmpty(),
                map("looks") { getJSONObject(it).run { Look(optInt("color", -1), optBoolean("picture"), optBoolean("alone"), optBoolean("bubble")) } }, map("drafts") { getString(it) }, objects("later").map { Later(it.getLong("id"), it.words("numbers").orEmpty(), it.getString("text"), it.getLong("at"), it.optString("again", "Once"), it.optInt("sim")) },
                objects("reminders").map { Reminder(it.getString("key"), it.getLong("thread"), it.getString("number"), it.getString("text"), it.getLong("at")) }, longs("trusted").toSet(),
            )
        }
    }
}

class Shelf(private val folder: File) {
    private val file = AtomicFile(File(folder, "messages.json"))
    @Synchronized fun load(): State? {
        val text = try { String(file.readFully()) } catch (_: IOException) { return null }
        fun damaged(): State? { file.baseFile.copyTo(File(file.baseFile.path + ".damaged-${System.currentTimeMillis()}"), true); return null }
        return try { State.load(text) } catch (_: JSONException) { damaged() } catch (_: NumberFormatException) { damaged() }
    }
    @Synchronized fun save(state: State): Boolean { val out = try { file.startWrite() } catch (_: IOException) { return false }; return try { out.write(state.save().toByteArray()); file.finishWrite(out); true } catch (_: IOException) { file.failWrite(out); false } }
}

class MessagesModel(private val shelf: Shelf, private val post: Post, private val sender: Sender, private val scope: CoroutineScope, private val disk: CoroutineDispatcher, val now: () -> ZonedDateTime, val code: String, private val changed: () -> Unit = {}) {
    var state by mutableStateOf(State()); private set
    /** Every conversation, also the hidden ones. */ var talks by mutableStateOf(emptyList<Talk>()); private set
    var people by mutableStateOf(emptyList<Friend>()); private set
    var blocked by mutableStateOf(emptyList<String>()); private set
    var ready by mutableStateOf(false); private set
    /** The open conversation, or -1. */ var open by mutableStateOf(-1L); private set
    var chat by mutableStateOf(emptyList<Hearts.Shown>()); private set
    /** There may be older ones. */ var more by mutableStateOf(false); private set
    var undoable by mutableStateOf<String?>(null)
    private var undoing = emptyList<Binned>()
    private var most = PAGE
    private var writing: Job? = null
    private var byNumber = emptyMap<String, Friend>()
    val time get() = now().toInstant().toEpochMilli()

    init { shelf.load()?.let { state = it }; scope.launch { sweepBin() } }
    private fun put(new: State) { if (new == state) return; state = new; writing = scope.launch { withContext(disk) { shelf.save(state) } }; changed() }
    suspend fun flush() { writing?.join() }
    fun options(change: Options.() -> Options) = put(state.copy(options = state.options.change()))

    // Reading

    private fun gone(state: State): (String, Long, Long) -> Boolean { val keys = HashSet<String>(); val until = HashMap<Long, Long>(); state.bin.forEach { if (it.thread >= 0) until.merge(it.thread, it.until, ::maxOf) else keys += it.key }; return { key, thread, at -> key in keys || at <= (until[thread] ?: -1) } }
    fun load() = scope.launch { val gone = gone(state); val (all, friends, stopped) = withContext(disk) { Triple(post.talks(gone), post.people(), post.blocked()) }; friends(friends); blocked = stopped; talks = all; ready = true; if (open >= 0) show() }
    private fun friends(all: List<Friend>) { if (all == people && byNumber.isNotEmpty()) return; people = all; byNumber = HashMap<String, Friend>().also { map -> all.forEach { map.putIfAbsent(Numbers.full(it.number, code), it) } } }
    private suspend fun show() { val thread = open; val size = most; val gone = gone(state); val all = withContext(disk) { post.messages(thread, size) }; if (thread != open) return; more = all.size >= size; chat = Hearts.put(once(all)).filterNot { gone(it.message.key, it.message.thread, it.message.at) } }
    /** One message that went to everyone alone lies in the store once for each person, but is shown once. */
    private var copies = emptyMap<String, List<Message>>()
    private fun once(all: List<Message>): List<Message> {
        val same = all.filter { it.mine && it.parts.isEmpty() }.groupBy { it.at to it.text }.values.filter { it.size > 1 }; copies = same.associateBy { it[0].key }; if (same.isEmpty()) return all
        val rest = same.flatMap { it.drop(1) }.map { it.key }.toSet(); return all.filter { it.key !in rest }.map { one -> copies[one.key]?.let { some -> one.copy(way = some.minOf { WORST.indexOf(it.way) }.let(WORST::get)) } ?: one }
    }
    private fun every(message: Message) = copies[message.key] ?: listOf(message)
    fun open(thread: Long) { if (thread == open) return; open = thread; most = PAGE; chat = emptyList(); more = false; if (thread >= 0) { scope.launch { show() }; changed() } }
    fun older() { if (more) { most += PAGE; more = false; scope.launch { show() } } }
    /** Opens the page of a message that was found, also when it is old. */
    suspend fun reach(message: Message): Boolean { repeat(40) { if (chat.any { it.message.key == message.key }) return true; if (!more && chat.isNotEmpty() || open != message.thread) return false; most += PAGE * 3; show() }; return false }

    fun who(number: String): Friend? = if (number.isBlank()) null else byNumber[Numbers.full(number, code)]
    fun name(number: String) = who(number)?.name ?: if (number.any(Char::isLetter)) number else Numbers.nice(number, code).ifEmpty { "Unknown sender" }
    fun name(talk: Talk) = name(talk.numbers)
    fun name(numbers: List<String>) = numbers.joinToString(", ") { name(it) }.ifEmpty { "Unknown sender" }
    fun name(thread: Long, number: String) = talks.find { it.thread == thread }?.let { name(it) } ?: name(number)
    fun talk(thread: Long) = talks.find { it.thread == thread }
    /** A sender with a name, or a short number: no person. */
    fun company(number: String) = number.any(Char::isLetter) || number.count(Char::isDigit) in 1..6
    fun stranger(talk: Talk) = !talk.group && who(talk.numbers.firstOrNull().orEmpty()) == null && talk.thread !in state.trusted
    fun preview(talk: Talk): String { val words = Hearts.read(talk.last.text)?.let { (heart, to) -> "$heart to “$to”" } ?: talk.last.words; return when { talk.last.mine -> "You: $words"; talk.group -> name(talk.last.number).substringBefore(' ') + ": $words"; else -> words } }
    private fun away(talk: Talk) = (state.away[talk.thread] ?: -1) >= talk.last.at
    private fun there(talk: Talk) = talk.thread !in state.hidden && !away(talk) && !(talk.numbers.size == 1 && isBlocked(talk.numbers[0]))
    fun list(kind: String): List<Talk> = talks.filter { talk -> there(talk) && when (kind) { "Personal" -> talk.group || !stranger(talk) || talk.last.mine; "Codes" -> !talk.group && stranger(talk) && (company(talk.numbers.firstOrNull().orEmpty()) || Codes.find(talk.last.text) != null); "Unread" -> talk.unread > 0; else -> true } }.sortedBy { state.pins.indexOf(it.thread).let { at -> if (at < 0) Int.MAX_VALUE else at } }
    fun awayTalks() = talks.filter { away(it) && it.thread !in state.hidden }
    fun hiddenTalks() = talks.filter { it.thread in state.hidden }
    fun find(words: String, kind: String): List<Message> {
        val text = words.trim(); if (text.isEmpty()) return emptyList()
        val gone = gone(state); val low = plain(text); val names = talks.filter { low in plain(name(it)) }
        val hits = when (kind) {
            "Photos", "Files" -> post.files(-1, 2000).filter { m -> m.parts.any { if (kind == "Photos") it.picture else !it.picture } && (low in plain(m.text) || m.parts.any { low in plain(it.name) } || names.any { it.thread == m.thread }) }
            "Links" -> (post.find("http", 2000) + post.find("www.", 2000) + post.find(text, 500)).distinctBy { it.key }.filter { m -> Links.all(m.text).isNotEmpty() && (low in plain(m.text) || names.any { it.thread == m.thread }) }
            else -> names.map { it.last } + post.find(text, 300)
        }
        return hits.distinctBy { it.key }.filterNot { gone(it.key, it.thread, it.at) || it.thread in state.hidden }.sortedByDescending { it.at }
    }
    suspend fun some(key: String) = withContext(disk) { post.some(listOf(key)).firstOrNull() }
    /** The newest ones that came from others, oldest first. */
    suspend fun latest(thread: Long, count: Int) = withContext(disk) { val gone = gone(state); post.messages(thread, 40).filter { !it.mine && !gone(it.key, it.thread, it.at) }.takeLast(count) }
    suspend fun search(words: String, kind: String) = withContext(disk) { find(words, kind) }
    suspend fun files(thread: Long) = withContext(disk) { val gone = gone(state); post.files(thread, 500).filterNot { gone(it.key, it.thread, it.at) } }
    suspend fun starred(thread: Long = -1) = withContext(disk) { post.some(state.stars).filter { (thread < 0 && it.thread !in state.hidden || it.thread == thread) }.sortedByDescending { it.at } }
    suspend fun numbers(thread: Long) = talk(thread)?.numbers ?: withContext(disk) { post.numbers(thread) }
    suspend fun thread(numbers: List<String>) = withContext(disk) { post.thread(numbers) }

    // One conversation

    fun pin(thread: Long) = put(state.copy(pins = if (thread in state.pins) state.pins - thread else listOf(thread) + state.pins))
    fun read(thread: Long) { talks = talks.map { if (it.thread == thread) it.copy(unread = 0) else it }; scope.launch { withContext(disk) { post.read(thread, true) } }; changed() }
    fun unread(thread: Long) { talks = talks.map { if (it.thread == thread) it.copy(unread = 1) else it }; scope.launch { withContext(disk) { post.read(thread, false) }; load() } }
    fun mute(thread: Long, until: Long) = put(state.copy(quiet = if (until <= 0) state.quiet - thread else state.quiet + (thread to until)))
    fun muted(thread: Long) = (state.quiet[thread] ?: 0) > time
    fun hide(thread: Long, on: Boolean) = put(state.copy(hidden = if (on) state.hidden + thread else state.hidden - thread))
    fun away(thread: Long, on: Boolean) = put(state.copy(away = if (on) state.away + (thread to (talk(thread)?.last?.at ?: time)) else state.away - thread))
    fun look(thread: Long) = state.looks[thread] ?: Look()
    fun look(thread: Long, change: Look.() -> Look) { val new = look(thread).change(); put(state.copy(looks = if (new == Look()) state.looks - thread else state.looks + (thread to new))) }
    fun trust(thread: Long) = put(state.copy(trusted = state.trusted + thread))
    /** What is wrong with the links of a message, if anything. */
    fun trap(message: Message): Trap? { if (!state.options.warn || message.mine || message.thread in state.trusted) return null; val group = talk(message.thread)?.group == true; return Traps.look(message.text, who(message.number) != null || group, company(message.number)) }

    fun isBlocked(number: String) = blocked.any { Numbers.same(it, number, code) || it == number }
    fun block(thread: Long) { val number = talk(thread)?.numbers?.singleOrNull() ?: return; blocked = blocked + number; scope.launch { withContext(disk) { post.block(number, true) }; load() } }
    fun block(number: String) { val clean = if (number.any(Char::isLetter)) number.trim() else Numbers.clean(number); if (clean.isEmpty() || isBlocked(clean)) return; blocked = blocked + clean; scope.launch { withContext(disk) { post.block(clean, true) }; load() } }
    fun free(number: String) { blocked = blocked.filterNot { it == number }; scope.launch { withContext(disk) { post.block(number, false) }; load() } }

    // The bin

    class Old(val bin: Binned, val message: Message)
    private fun throwAway(new: List<Binned>, told: String) { put(state.copy(bin = new + state.bin, pins = state.pins - new.map { it.thread }.toSet())); undoing = new; undoable = told; load() }
    fun delete(thread: Long) { val talk = talk(thread) ?: return; throwAway(listOf(Binned("t$thread", time, talk.last.at)), "${name(talk).let { if (it.length > 24) it.take(23) + "…" else it }} deleted") }
    fun delete(all: List<Message>) = throwAway(all.flatMap(::every).map { Binned(it.key, time) }, if (all.size == 1) "Message deleted" else "${all.size} messages deleted")
    fun undo() { put(state.copy(bin = state.bin - undoing.toSet())); undoing = emptyList(); undoable = null; load() }
    /** What lies in the bin: single messages, and the newest one of every conversation. */
    fun binned(): List<Old> { val single = post.some(state.bin.filter { it.thread < 0 }.map { it.key }).associateBy { it.key }; return state.bin.mapNotNull { bin -> (if (bin.thread < 0) single[bin.key] else post.messages(bin.thread, 400).lastOrNull { it.at <= bin.until })?.let { Old(bin, it) } } }
    suspend fun inBin() = withContext(disk) { binned() }
    fun back(old: Old) { put(state.copy(bin = state.bin - old.bin)); load() }
    fun empty() = scope.launch { val all = state.bin; withContext(disk) { erase(all) }; put(state.copy(bin = state.bin - all.toSet())); load() }
    private fun erase(all: List<Binned>) { post.remove(all.filter { it.thread < 0 }.map { it.key }); all.filter { it.thread >= 0 }.forEach { post.clear(it.thread, it.until) } }
    private suspend fun sweepBin() { val old = state.bin.filter { it.at < time - 30 * DAY }; if (old.isEmpty()) return; withContext(disk) { erase(old) }; put(state.copy(bin = state.bin - old.toSet())) }
    /** Puts old codes into the bin. */
    fun sweep() = scope.launch {
        sweepBin(); val days = state.options.codes; if (days <= 0 || !ready) return@launch
        val gone = gone(state); val until = time - days * DAY; val stars = state.stars.toSet()
        val old = withContext(disk) { post.came(until - 60 * DAY, until) }.filter { it.key !in stars && it.parts.isEmpty() && who(it.number) == null && !gone(it.key, it.thread, it.at) && Codes.find(it.text) != null }
        if (old.isNotEmpty()) { put(state.copy(bin = old.map { Binned(it.key, time) } + state.bin)); load() }
    }

    // Messages

    fun star(message: Message) = put(state.copy(stars = if (message.key in state.stars) state.stars - message.key else listOf(message.key) + state.stars))
    fun draft(thread: Long, text: String) = put(state.copy(drafts = if (text.isBlank()) state.drafts - thread else state.drafts + (thread to text)))
    fun ready(text: String) = text.trim().let { if (state.options.latin) Greek.latin(it) else it }
    fun send(numbers: List<String>, text: String, pieces: List<Piece> = emptyList(), sim: Int = state.options.sim) = scope.launch {
        if (numbers.isEmpty() || text.isBlank() && pieces.isEmpty()) return@launch
        val thread = thread(numbers); put(state.copy(drafts = state.drafts - thread, away = state.away - thread)); withContext(disk) { sender.send(thread, numbers, ready(text), pieces, sim, look(thread).alone && numbers.size > 1) }; load()
    }
    fun heart(message: Message, heart: String) = scope.launch { val numbers = numbers(message.thread).ifEmpty { listOf(message.number) }; withContext(disk) { sender.send(message.thread, numbers, Hearts.write(heart, message.words), emptyList(), message.sim.takeIf { it > 0 } ?: state.options.sim, look(message.thread).alone && numbers.size > 1) }; load() }
    fun again(message: Message) = scope.launch { val all = every(message).filter { it.way == Way.Failed }; withContext(disk) { all.forEach(sender::again) }; load() }
    fun fetch(message: Message) = scope.launch { withContext(disk) { sender.fetch(message) }; load() }

    fun later(numbers: List<String>, text: String, at: ZonedDateTime, again: String, sim: Int, id: Long = 0) = put(state.copy(later = (state.later.filterNot { it.id == id } + Later(if (id > 0) id else (state.later.maxOfOrNull { it.id } ?: 0) + 1, numbers, text.trim(), at.toInstant().toEpochMilli(), again, sim)).sortedBy { it.at }))
    fun never(later: Later) = put(state.copy(later = state.later - later))
    /** Messages whose time came, and whether it is still right to send them. Each is given only once. */
    fun due(): List<Pair<Later, Boolean>> {
        val all = state.later.filter { it.at <= time }; if (all.isEmpty()) return emptyList(); val here = now()
        put(state.copy(later = (state.later - all.toSet() + all.mapNotNull { one -> Later.next(Instant.ofEpochMilli(one.at).atZone(here.zone), one.again, here)?.let { one.copy(at = it.toInstant().toEpochMilli()) } }).sortedBy { it.at }))
        return all.map { it to (it.at > time - 6 * 3_600_000L) }
    }
    fun remind(message: Message, at: Long) = put(state.copy(reminders = state.reminders.filterNot { it.key == message.key } + Reminder(message.key, message.thread, message.number, message.words, at)))
    fun remindNow(): List<Reminder> { val all = state.reminders.filter { it.at <= time }; if (all.isNotEmpty()) put(state.copy(reminders = state.reminders - all.toSet())); return all }

    companion object { const val PAGE = 120; const val DAY = 86_400_000L; private val WORST = listOf(Way.Failed, Way.Sending, Way.Done, Way.Arrived, Way.Waiting) }
}
