package org.yiuos.recorder

import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.yiuos.shared.plain
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZonedDateTime
import java.util.Locale

/** An important moment. */
data class Mark(val at: Long, val name: String)
/** Something that was said, and when. */
data class Line(val from: Long, val to: Long, val text: String)

/** One recording. Times are in milliseconds. [kind] is the ending of its file. */
data class Tape(
    val id: String, val name: String, val at: Long, val length: Long, val group: String = "", val marks: List<Mark> = emptyList(), val kind: String = "m4a",
    val skipped: Long = 0, val binned: Long? = null, val words: List<Line> = emptyList(), val language: String = "",
) {
    /** Every word that was typed is in the name, the day, a mark or what was said. */
    fun has(typed: String, day: String): Boolean {
        val wanted = plain(typed).split(' ').filter { it.isNotEmpty() }; if (wanted.isEmpty()) return true
        val all = plain((listOf(name, day, group) + marks.map { it.name } + words.map { it.text }).joinToString(" "))
        return wanted.all { it in all }
    }

    private fun place(at: Long, kept: List<LongRange>): Long? { var before = 0L; for (part in kept) { if (at in part) return before + at - part.first; before += part.last - part.first }; return null }
    /** What is left when only these parts stay. */
    fun cut(kept: List<LongRange>) = copy(
        length = kept.sumOf { it.last - it.first }, marks = marks.mapNotNull { mark -> place(mark.at, kept)?.let { mark.copy(at = it) } },
        words = words.mapNotNull { line -> place((line.from + line.to) / 2, kept)?.let { middle -> val half = (line.to - line.from) / 2; line.copy(from = (middle - half).coerceAtLeast(0), to = middle + half) } },
    )
    fun join(others: List<Tape>): Tape {
        var before = length; var marks = marks; var words = words
        for (other in others) { marks = marks + other.marks.map { it.copy(at = it.at + before) }; words = words + other.words.map { it.copy(from = it.from + before, to = it.to + before) }; before += other.length }
        return copy(name = "$name, joined", length = before, marks = marks, words = words, skipped = 0)
    }

    /** What was said, with a new paragraph after a silence. */
    fun text() = buildString { words.forEachIndexed { i, line -> if (i > 0) append(if (line.from - words[i - 1].to > 2500) "\n\n" else " "); append(line.text) } }
    fun markText() = marks.joinToString("\n") { "${time(it.at)} ${it.name}" }

    private fun write() = JSONObject().put("id", id).put("name", name).put("at", at).put("length", length).put("group", group).put("kind", kind).put("skipped", skipped).put("language", language)
        .put("marks", JSONArray(marks.map { JSONObject().put("at", it.at).put("name", it.name) })).put("words", JSONArray(words.map { JSONObject().put("from", it.from).put("to", it.to).put("text", it.text) })).also { if (binned != null) it.put("binned", binned) }

    companion object {
        private fun <T> JSONArray?.each(read: (JSONObject) -> T): List<T> = if (this == null) emptyList() else (0 until length()).map { read(getJSONObject(it)) }
        fun save(all: List<Tape>): String = JSONObject().put("version", 1).put("recordings", JSONArray(all.map { it.write() })).toString()
        fun load(text: String): List<Tape> = JSONObject(text).getJSONArray("recordings").each { one ->
            Tape(
                one.getString("id"), one.getString("name"), one.getLong("at"), one.getLong("length"), one.optString("group"), one.optJSONArray("marks").each { Mark(it.getLong("at"), it.getString("name")) }, one.optString("kind", "m4a"),
                one.optLong("skipped"), if (one.has("binned")) one.getLong("binned") else null, one.optJSONArray("words").each { Line(it.getLong("from"), it.getLong("to"), it.getString("text")) }, one.optString("language"),
            )
        }
    }
}

/** What is left of a recording without [out]. */
fun rest(out: LongRange, length: Long): List<LongRange> = listOf(0L..out.first, out.last..length).filter { it.last > it.first }

fun time(ms: Long): String { val s = ms / 1000; return if (s < 3600) "%02d:%02d".format(Locale.ROOT, s / 60, s % 60) else "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60) }

fun day(at: Long, now: ZonedDateTime, clock: (Long) -> String): String {
    val then = Instant.ofEpochMilli(at).atZone(now.zone); val month = then.month.name.lowercase().replaceFirstChar(Char::uppercase)
    val day = when { then.toLocalDate() == now.toLocalDate() -> "Today"; then.toLocalDate() == now.toLocalDate().minusDays(1) -> "Yesterday"; then.year == now.year -> "${then.dayOfMonth} $month"; else -> "${then.dayOfMonth} $month ${then.year}" }
    return "$day, ${clock(at)}"
}

/** The next one of a row: "Lecture 9" is followed by "Lecture 10". */
fun nextName(name: String): String { val number = Regex("(\\d{1,6})$").find(name) ?: return "$name 2"; return name.dropLast(number.value.length) + (number.value.toInt() + 1) }

fun fileName(name: String) = name.replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]+"), "-").replace(Regex("-+ "), " ").trim(' ', '.', '-').take(80).ifEmpty { "Recording" }

object Words {
    private val sounds = Regex("[\\[(*♪][^\\])]*[\\])*♪]?")
    // Learned from subtitles, it writes these when there is only noise.
    private val made = listOf("authorwave", "υποτιτλοι", "subtitles by", "thanks for watching", "amara.org")

    /** Without the things that speech recognition makes up in a silence. */
    fun clean(lines: List<Line>): List<Line> {
        val good = lines.map { it.copy(text = it.text.trim()) }.filter { line -> line.text.any(Char::isLetterOrDigit) && !sounds.matches(line.text) && made.none { it in plain(line.text) } }
        return good.filterIndexed { i, line -> i < 2 || line.text != good[i - 1].text || line.text != good[i - 2].text }
    }
}

/** Keeps the recordings in Recorder's own folder on the phone. */
class Shelf(private val folder: File) {
    private val file = AtomicFile(File(folder, "recordings.json"))
    private val sounds = File(folder, "sounds").apply { mkdirs() }
    /** The recording that is being made. */
    val part = File(sounds, "now.part")

    /** A damaged list is put aside instead of being written over. */
    @Synchronized fun load(): List<Tape> {
        val text = try { String(file.readFully()) } catch (_: IOException) { return emptyList() }
        return try { Tape.load(text) } catch (_: JSONException) { file.baseFile.copyTo(File(file.baseFile.path + ".damaged-${System.currentTimeMillis()}"), overwrite = true); emptyList() }
    }
    @Synchronized fun save(all: List<Tape>): Boolean {
        val out = try { file.startWrite() } catch (_: IOException) { return false }
        return try { out.write(Tape.save(all).toByteArray()); file.finishWrite(out); true } catch (_: IOException) { file.failWrite(out); false }
    }

    fun sound(tape: Tape) = File(sounds, "${tape.id}.${tape.kind}")
    fun levels(id: String): ByteArray = try { File(sounds, "$id.levels").readBytes() } catch (_: IOException) { ByteArray(0) }
    fun levels(id: String, levels: ByteArray) { try { File(sounds, "$id.levels").writeBytes(levels) } catch (_: IOException) { } }

    fun delete(id: String) { sounds.listFiles()?.filter { it.name.substringBeforeLast('.') == id }?.forEach(File::delete) }
    /** Only when the app starts, before anything is being made. Deletes sounds that belong to no recording. */
    fun tidy(all: List<Tape>) { val used = all.map { it.id }.toSet(); sounds.listFiles()?.filter { it != part && it.name.substringBeforeLast('.') !in used }?.forEach(File::delete) }
}
