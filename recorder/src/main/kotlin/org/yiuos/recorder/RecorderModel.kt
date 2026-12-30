package org.yiuos.recorder

import org.yiuos.shared.*
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.ZonedDateTime
import java.util.UUID
import kotlin.reflect.KProperty

/** What the person chose. */
class Options(private val kept: SharedPreferences) {
    private inner class Kept<T>(private val name: String, first: T, read: (String) -> T, private val write: (T) -> String = { "$it" }) {
        private var now by mutableStateOf(kept.getString(name, null)?.let { try { read(it) } catch (_: IllegalArgumentException) { null } } ?: first)
        operator fun getValue(a: Any?, b: KProperty<*>) = now
        operator fun setValue(a: Any?, b: KProperty<*>, new: T) { now = new; kept.edit().putString(name, write(new)).apply() }
    }
    var quality by Kept("quality", Quality.Good, Quality::valueOf)
    var use by Kept("use", "Voices", { it })
    var skip by Kept("skip", true, String::toBoolean)
    var clean by Kept("clean", false, String::toBoolean)
    var calls by Kept("calls", true, String::toBoolean)
    var volume by Kept("volume", true, String::toBoolean)
    /** In hours. 0 is never. */ var stop by Kept("stop", 0, String::toInt)
    /** In days. */ var bin by Kept("bin", 30, String::toInt)
    var quiet by Kept("quiet", false, String::toBoolean)
    var loud by Kept("loud", false, String::toBoolean)
    var groups by Kept("groups", listOf("School", "Ideas", "Music"), { it.split('\n').filter(String::isNotBlank) }, { it.joinToString("\n") })
    /** What is spoken, or "auto". */ var language by Kept("language", "auto", { it })
    var voice by Kept<String?>("voice", null, { it.ifEmpty { null } }, { it.orEmpty() })
    var speed by Kept("speed", 1f, String::toFloat)
}

interface Player { val at: Long; fun open(file: File, end: () -> Unit): Boolean; fun play(); fun pause(); fun seek(to: Long); fun speed(to: Float); fun loud(on: Boolean); fun close() }

/** The machines of the phone. Tests use paper ones. */
interface Studio {
    fun mic(part: File, options: Options, tell: Listener): Mic
    fun finish(part: File, to: File)
    fun make(pieces: List<Piece>, to: File, quality: Quality?)
    fun length(file: File): Long
    fun levels(file: File, length: Long): ByteArray
    fun player(): Player
    val ear: Ear
    val speaker: Speaker
}

/** The recording that is being made. */
class Live(val kind: String, val at: Long, internal val mic: Mic) {
    var length by mutableStateOf(0L); internal set
    var leftOut by mutableStateOf(0L); internal set
    var marks by mutableStateOf(emptyList<Mark>()); internal set
    var paused by mutableStateOf(false); internal set
    /** It waits for a call to end. */ var ringing by mutableStateOf(false); internal set
    var skip by mutableStateOf(mic.skip); internal set
    /** Changes with every step, so the picture is drawn again. */ var steps by mutableIntStateOf(0); internal set
    /** The last steps, for the picture. */ val recent = ArrayDeque<Int>()
    internal val levels = java.io.ByteArrayOutputStream(); internal var names = 0
}
data class Play(val id: String, val on: Boolean = false, val at: Long = 0, val speed: Float = 1f)
data class Hearing(val id: String, val part: Float, val lines: List<Line> = emptyList())

/** All recordings. Used from the main thread; slow work happens on [io]. [changed] tells the service what goes on. */
class RecorderModel(
    val shelf: Shelf, val options: Options, private val studio: Studio, private val scope: CoroutineScope, private val io: CoroutineDispatcher, private val cache: File,
    val now: () -> ZonedDateTime, val clock: (Long) -> String, private val say: (String) -> Unit, private val changed: () -> Unit,
) {
    var tapes by mutableStateOf(shelf.load()); private set
    var live by mutableStateOf<Live?>(null); private set
    var play by mutableStateOf<Play?>(null); private set
    var hearing by mutableStateOf<Hearing?>(null); private set
    /** What takes a moment now, in words. */ var busy by mutableStateOf<String?>(null); private set
    /** The recording that was just made and has no name yet. */ var fresh by mutableStateOf<String?>(null)
    val speaker get() = studio.speaker
    private val machine by lazy { studio.player() }
    private var silences = emptyList<LongRange>()
    private val now_ get() = now().toInstant().toEpochMilli()

    private fun put(new: List<Tape>) { tapes = new; scope.launch(io) { if (!synchronized(shelf) { shelf.save(tapes) }) scope.launch { say("The phone is full. The last change is not saved.") } } }
    fun find(id: String) = tapes.find { it.id == id }
    fun change(id: String, change: (Tape) -> Tape) = put(tapes.map { if (it.id == id) change(it) else it })
    fun day(tape: Tape) = day(tape.at, now(), clock)
    fun shown(typed: String = "", group: String = "All") = tapes.filter { it.binned == null && (group == "All" || it.group == group) && it.has(typed, day(it)) }.sortedByDescending { it.at }
    fun binned() = tapes.filter { it.binned != null }.sortedByDescending { it.binned }
    fun daysLeft(tape: Tape) = (options.bin - (now_ - (tape.binned ?: now_)) / DAY).toInt().coerceAtLeast(0)
    fun bin(ids: Set<String>) { if (play?.id in ids) close(); if (hearing?.id in ids) studio.ear.stop(); put(tapes.map { if (it.id in ids) it.copy(binned = now_) else it }) }
    fun back(ids: Set<String>) = put(tapes.map { if (it.id in ids) it.copy(binned = null) else it })
    fun delete(ids: Set<String>) { put(tapes.filter { it.id !in ids }); scope.launch(io) { ids.forEach(shelf::delete) } }
    /** Deletes what was in the bin for long enough. */
    fun tidy() = delete(tapes.filter { it.binned != null && now_ - it.binned >= options.bin * DAY }.map { it.id }.toSet())
    fun addGroup(name: String) { val new = name.trim().take(24); if (new.isNotEmpty() && options.groups.none { it.equals(new, true) }) options.groups += new }
    /** A name that goes on where the last one of the group ended. */
    fun idea(group: String, but: String) = tapes.filter { it.group == group && it.id != but && it.binned == null }.maxByOrNull { it.at }?.let { nextName(it.name) }
    fun nameNow(at: Long = now_): String { val then = java.time.Instant.ofEpochMilli(at).atZone(now().zone)
        val nice = { text: String -> text.lowercase().replaceFirstChar(Char::uppercase) }
        return "${nice(then.dayOfWeek.name)} ${then.dayOfMonth} ${nice(then.month.name)}, ${clock(at)}"
    }

    // Recording

    private val note = File(cache, "now.json")
    /** What is known about the recording, for when it ends suddenly. */
    private fun remember(live: Live) { val text = JSONObject().put("kind", live.kind).put("at", live.at).put("marks", JSONArray(live.marks.map { JSONObject().put("at", it.at).put("name", it.name) })).toString(); try { note.writeText(text) } catch (_: IOException) { } }

    fun start(): Boolean {
        if (live != null) return false
        if (busy != null) { say("One moment. Recorder still saves something."); return false }
        if (shelf.part.exists()) { rescue(); return false }
        pauseSound(); speaker.stop(); var mine: Live? = null
        val mic = studio.mic(shelf.part, options, object : Listener {
            override fun heard(length: Long, level: Int, kept: Int, leftOut: Long) { scope.launch {
                val now = mine?.takeIf { it === live } ?: return@launch
                now.length = length; now.leftOut = leftOut; if (kept > 0) { repeat(kept) { now.levels.write(level) }; now.recent.addLast(level) } else now.recent.addLast(0); while (now.recent.size > 60) now.recent.removeFirst(); now.steps++
                if (options.stop > 0 && length >= options.stop * 3_600_000L) finish()
            } }
            override fun ringing(on: Boolean) { scope.launch { mine?.ringing = on; changed() } }
            override fun failed(why: String) { scope.launch { if (mine != null && mine === live) { finish(); say(why) } } }
        })
        live = Live(options.quality.kind, now_, mic).also { mine = it; remember(it) }; changed(); return true
    }
    fun pause() { val live = live ?: return; live.paused = !live.paused; live.mic.paused = live.paused; changed() }
    fun skipSilence(on: Boolean) { val live = live ?: return; live.skip = on; live.mic.skip = on }
    fun markNow() { val live = live ?: return; if (live.marks.any { it.at == live.length }) return; live.marks += Mark(live.length, "Mark ${++live.names}"); remember(live); changed() }
    fun dropMark(at: Long) { val live = live ?: return; live.marks = live.marks.filter { it.at != at }; remember(live); changed() }

    fun finish() {
        val done = live ?: return; live = null; busy = "Saving"; changed()
        scope.launch {
            val tape = Tape(UUID.randomUUID().toString(), nameNow(done.at), done.at, done.length, marks = done.marks, kind = done.kind, skipped = done.leftOut)
            val worked = withContext(io) { done.mic.stop(); if (tape.length == 0L) { shelf.part.delete(); note.delete(); return@withContext null }; try { studio.finish(shelf.part, shelf.sound(tape)); shelf.levels(tape.id, done.levels.toByteArray()); note.delete(); true } catch (_: IOException) { false } }
            busy = null; if (worked == true) { put(tapes + tape); fresh = tape.id } else if (worked == null) say("Nothing was heard, so nothing is saved.") else say("The recording could not be saved. Recorder tries again when you open it next time."); changed()
        }
    }

    /** Saves a recording that was cut off, for example when the battery was empty. */
    fun rescue() {
        if (live != null || busy != null || !shelf.part.exists()) return
        busy = "Saving your last recording"
        scope.launch {
            val tape = withContext(io) {
                val facts = try { JSONObject(note.readText()) } catch (_: IOException) { JSONObject() } catch (_: JSONException) { JSONObject() }; val at = facts.optLong("at", shelf.part.lastModified()); val marks = facts.optJSONArray("marks")
                val tape = Tape(UUID.randomUUID().toString(), "Rescued, ${nameNow(at)}", at, 0, kind = facts.optString("kind", "m4a"), marks = List(marks?.length() ?: 0) { marks!!.getJSONObject(it).let { mark -> Mark(mark.getLong("at"), mark.getString("name")) } }); val sound = shelf.sound(tape)
                try { studio.finish(shelf.part, sound); val length = studio.length(sound); shelf.levels(tape.id, studio.levels(sound, length)); tape.copy(length = length, marks = tape.marks.filter { it.at <= length }) } catch (_: IOException) { sound.delete(); null } finally { shelf.part.delete(); note.delete() }
            }
            busy = null; if (tape != null) { put(tapes + tape); say("Your last recording ended suddenly. It is saved.") }
        }
    }

    // Playing

    fun open(id: String) { if (play?.id == id) return; val tape = find(id) ?: return; close(); silences = Levels.silences(shelf.levels(id)); if (machine.open(shelf.sound(tape)) { play?.let { play = it.copy(on = false, at = 0) }; machine.seek(0); changed() }) { machine.loud(options.loud); play = Play(id) } else say("This recording cannot be played.") }
    fun close() { if (play == null) return; machine.close(); play = null; changed() }
    fun toggle() { val now = play ?: return; if (live != null && !now.on) return say("Stop recording first."); if (now.on) machine.pause() else { speaker.stop(); machine.play() }; play = now.copy(on = !now.on); changed() }
    fun pauseSound() { val now = play ?: return; if (now.on) { machine.pause(); play = now.copy(on = false); changed() } }
    fun seek(to: Long) { val now = play ?: return; val at = to.coerceIn(0, find(now.id)?.length ?: 0); machine.seek(at); play = now.copy(at = at) }
    /** Comes a few times a second while something plays. */
    fun tick() { val now = play ?: return; if (!now.on) return; val at = machine.at; val quiet = if (options.quiet) silences.find { at in it.first until it.last - 200 } else null; if (quiet != null) machine.seek(quiet.last); play = now.copy(at = quiet?.last ?: at) }
    fun faster() { val now = play ?: return; val next = when (now.speed) { 1f -> 1.5f; 1.5f -> 2f; 2f -> .5f; else -> 1f }; machine.speed(next); play = now.copy(speed = next) }
    fun loud(on: Boolean) { options.loud = on; machine.loud(on) }
    fun markHere(id: String, at: Long) = change(id) { tape -> if (tape.marks.any { it.at / 1000 == at / 1000 }) tape else tape.copy(marks = (tape.marks + Mark(at, "Mark ${tape.marks.size + 1}")).sortedBy { it.at }) }

    // Changing files

    /** Works on files while [what] is shown. One after the other. */
    private fun work(what: String, sorry: String, work: () -> Tape) {
        scope.launch { while (busy != null) delay(100); busy = what; changed(); val new = withContext(io) { try { work() } catch (_: IOException) { null } }; busy = null; if (new != null) put(tapes + new) else say(sorry); changed() }
    }
    private fun levels(id: String, parts: List<LongRange>) = shelf.levels(id).let { all -> parts.flatMap { part -> all.slice((part.first / Levels.STEP).toInt().coerceAtMost(all.size) until (part.last / Levels.STEP).toInt().coerceAtMost(all.size)) }.toByteArray() }
    fun cut(id: String, parts: List<LongRange>) { val old = find(id) ?: return; work("Cutting", "This could not be cut.") {
        val new = old.cut(parts).copy(id = UUID.randomUUID().toString(), name = "${old.name}, cut", kind = if (old.kind == "wav") "wav" else "m4a", skipped = 0); studio.make(parts.map { Piece(shelf.sound(old), it) }, shelf.sound(new), null); shelf.levels(new.id, levels(id, parts)); new
    } }
    fun join(ids: Set<String>) { val all = tapes.filter { it.id in ids }.sortedBy { it.at }; if (all.size < 2) return; work("Joining", "These could not be joined.") {
        val new = all[0].join(all.drop(1)).copy(id = UUID.randomUUID().toString(), kind = if (all.all { it.kind == "wav" }) "wav" else "m4a", at = all.last().at + 1); studio.make(all.map { Piece(shelf.sound(it), 0..it.length) }, shelf.sound(new), null); shelf.levels(new.id, all.map { shelf.levels(it.id) }.reduce(ByteArray::plus)); new
    } }
    /** Keeps a sound from another app. */
    fun bring(name: String, type: String, copy: (OutputStream) -> Unit) = work("Adding", "This sound could not be added.") {
        val kind = name.substringAfterLast('.', "").lowercase().takeIf { it.length in 2..4 && it.all(Char::isLetterOrDigit) } ?: when (type.substringAfter('/')) { "ogg", "opus" -> "ogg"; "mpeg" -> "mp3"; "amr", "3gpp" -> "amr"; "x-wav", "wav" -> "wav"; else -> "m4a" }
        val tape = Tape(UUID.randomUUID().toString(), name.substringBeforeLast('.').ifBlank { "Sound" }.take(60), now_, 0, kind = kind); val sound = shelf.sound(tape); sound.outputStream().use(copy); val length = studio.length(sound); if (length <= 0) throw IOException("not a sound"); shelf.levels(tape.id, studio.levels(sound, length)); tape.copy(length = length)
    }

    /** The bytes a shared file will have, about. */
    fun size(tape: Tape, from: Long, quality: Quality?) = if (quality == null) shelf.sound(tape).length() * (tape.length - from) / tape.length.coerceAtLeast(1) else quality.minute * (tape.length - from) / 60_000
    /** Makes a file for another app. Slow. Without a [quality] it is the file as it is. */
    fun pack(id: String, from: Long, quality: Quality?): File {
        val tape = find(id)!!; val folder = File(cache, "share").apply { mkdirs() }; val file = File(folder, fileName(tape.name) + "." + (quality?.kind ?: if (tape.kind == "wav") "wav" else "m4a")); studio.make(listOf(Piece(shelf.sound(tape), from..tape.length)), file, quality); return file
    }

    // Speech

    private var writing: Job? = null
    fun hear(id: String, language: String) {
        val tape = find(id) ?: return; if (hearing != null) return say("Recorder already writes down another one."); hearing = Hearing(id, 0f); options.language = language; changed()
        writing = scope.launch {
            var last = emptyList<Line>(); var spoken = ""
            val worked = withContext(io) { try { studio.ear.write(shelf.sound(tape), tape.length, shelf.levels(id), language) { lines, part, told -> last = lines; spoken = told; scope.launch { if (hearing?.id == id) hearing = Hearing(id, part, lines) } } } catch (_: IOException) { null } }
            hearing = null; if (last.isNotEmpty()) change(id) { it.copy(words = last, language = spoken) }
            if (worked == null) say("This could not be written down. The phone may have too little memory.") else if (worked && last.isEmpty()) say("Nobody speaks here, or it is too quiet."); changed()
        }
    }
    fun stopHearing() = studio.ear.stop()

    /** Reads the words of a recording, with a voice of its language if there is one. */
    fun readAloud(tape: Tape, done: () -> Unit) { scope.launch { val voices = speaker.voices(); val voice = voices.find { it.id == options.voice && it.language == tape.language } ?: voices.find { it.language == tape.language } ?: voices.firstOrNull(); if (voice == null) { say("There is no voice on this phone. Look at Say a text."); done() } else speaker.say(tape.text(), voice.id, options.speed, done) } }

    /** Makes a recording of a text. */
    fun speak(text: String, voice: String?) {
        if (busy != null || text.isBlank()) return; busy = "Speaking"; changed()
        scope.launch {
            val folder = File(cache, "say").apply { deleteRecursively(); mkdirs() }; val files = speaker.write(text, voice, options.speed, folder)
            val tape = if (files.isEmpty()) null else withContext(io) { try {
                val first = text.trim().lineSequence().first(); val name = if (first.length <= 40) first else first.take(40).substringBeforeLast(' ') + "…"; val parts = files.map { Piece(it, 0..studio.length(it)) }; val length = parts.sumOf { it.part.last }; var before = 0L
                val said = PhoneSpeaker.split(text); val new = Tape(UUID.randomUUID().toString(), name, now_, length, words = parts.mapIndexed { i, part -> Line(before, (before + part.part.last).also { before = it }, said.getOrElse(i) { "" }) }); studio.make(parts, shelf.sound(new), Quality.Good); shelf.levels(new.id, studio.levels(shelf.sound(new), length)); new
            } catch (_: IOException) { null } }
            folder.deleteRecursively(); busy = null; if (tape == null) say("This voice could not say it.") else { put(tapes + tape); fresh = tape.id }; changed()
        }
    }
    private companion object { const val DAY = 86_400_000L }
}
