package org.yiuos.notes

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

data class Item(val id: Long, val text: String, val done: Boolean = false)

enum class Repeat(val title: String) { Never("Never"), Daily("Daily"), Weekly("Weekly") }

/** One note. With [items] it is a checklist. Times are milliseconds since 1970. */
data class Note(
    val id: String,
    val title: String = "",
    val text: String = "",
    val items: List<Item>? = null,
    val pinned: Boolean = false,
    val locked: Boolean = false,
    /** Names of picture files. */
    val photos: List<String> = emptyList(),
    val remind: Long? = null,
    val repeat: Repeat = Repeat.Never,
    val edited: Long = 0,
    /** Since when it is in the bin. */
    val binned: Long? = null,
) {
    val empty: Boolean get() = title.isBlank() && text.isBlank() && items.orEmpty().all { it.text.isBlank() } && photos.isEmpty()
    val done: Int get() = items.orEmpty().count { it.done }
    val count: String get() = "$done of ${items.orEmpty().size} done"

    /** What the note is called in lists. */
    val name: String get() = when {
        locked -> "Locked note"
        title.isNotBlank() -> title.trim()
        else -> (items?.firstOrNull { it.text.isNotBlank() }?.text ?: text.lineSequence().firstOrNull { it.isNotBlank() })?.trim()?.take(60) ?: if (photos.isEmpty()) "Empty note" else "Photo"
    }

    fun asList(): Note {
        if (items != null) return this
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return copy(text = "", items = lines.mapIndexed { i, line -> Item(i + 1L, line.removePrefix(TICK), line.startsWith(TICK)) })
    }

    /** Things that are done keep a tick, so that turning it back loses nothing. */
    fun asText(): Note = if (items == null) this else copy(items = null, text = lines())

    private fun lines(): String = items.orEmpty().filter { it.text.isNotBlank() }.joinToString("\n") { (if (it.done) TICK else "") + it.text }

    /** For sending it to another app. */
    fun plain(): String = listOf(title.trim(), if (items == null) text.trim() else lines()).filter { it.isNotEmpty() }.joinToString("\n\n")

    /** Locked notes are never found by their words. */
    fun has(words: String): Boolean {
        if (words.isBlank()) return true
        if (locked) return false
        val all = plainWords("$title $text ${items.orEmpty().joinToString(" ") { it.text }}")
        return plainWords(words).split(' ').filter { it.isNotEmpty() }.all { it in all }
    }

    fun json(): JSONObject = JSONObject().put("id", id).put("title", title).put("text", text).put("pinned", pinned).put("locked", locked)
        .put("photos", JSONArray(photos)).put("repeat", repeat.name).put("edited", edited)
        .apply {
            items?.let { all -> put("items", JSONArray(all.map { JSONObject().put("id", it.id).put("text", it.text).put("done", it.done) })) }
            remind?.let { put("remind", it) }
            binned?.let { put("binned", it) }
        }

    companion object {
        private const val TICK = "✓ "

        /** Small letters without accents, so that "nafplio" finds "Náfplio" and "καφες" finds "Καφές". */
        private fun plainWords(text: String): String = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().replace('ς', 'σ')

        fun read(json: JSONObject): Note {
            val items = json.optJSONArray("items")
            val photos = json.optJSONArray("photos") ?: JSONArray()
            return Note(
                json.getString("id"), json.optString("title"), json.optString("text"),
                items?.let { all -> List(all.length()) { i -> all.getJSONObject(i).let { Item(it.getLong("id"), it.getString("text"), it.optBoolean("done")) } } },
                json.optBoolean("pinned"), json.optBoolean("locked"),
                // Only plain names: a file from elsewhere must not point outside the folder.
                List(photos.length()) { photos.getString(it) }.filter(PHOTO::matches),
                if (json.has("remind")) json.getLong("remind") else null,
                Repeat.entries.find { it.name == json.optString("repeat") } ?: Repeat.Never,
                json.optLong("edited"), if (json.has("binned")) json.getLong("binned") else null,
            )
        }

        val PHOTO = Regex("[0-9a-f-]{8,40}\\.jpg")
        private const val VERSION = 1

        fun save(notes: List<Note>): String = JSONObject().put("version", VERSION).put("notes", JSONArray(notes.map { it.json() })).toString()

        /** Throws [JSONException] if this is not a file of Notes, or one of a newer Notes. */
        fun load(text: String): List<Note> {
            val json = JSONObject(text)
            if (json.getInt("version") > VERSION) throw JSONException("made by a newer version")
            val notes = json.getJSONArray("notes")
            return List(notes.length()) { read(notes.getJSONObject(it)) }.distinctBy { it.id }
        }
    }
}

/** Notes from a file join the notes on the phone. Of two versions of one note, the one edited last stays. */
fun List<Note>.join(others: List<Note>): List<Note> {
    val mine = associateBy { it.id }
    val theirs = others.associateBy { it.id }
    return map { note -> theirs[note.id]?.takeIf { it.edited > note.edited } ?: note } + others.filter { it.id !in mine }
}

/** Times for reminders. */
object Times {
    class Choice(val name: String, val at: ZonedDateTime)

    fun choices(now: ZonedDateTime): List<Choice> {
        fun ZonedDateTime.at(hour: Int) = with(LocalTime.of(hour, 0))
        val first = if (now.hour < 17) Choice("This evening", now.at(18)) else Choice("In one hour", now.plusHours(1).withSecond(0).withNano(0))
        // On Friday tomorrow is Saturday already, and on Saturday the next one is far away.
        val far = if (now.dayOfWeek == DayOfWeek.FRIDAY || now.dayOfWeek == DayOfWeek.SATURDAY)
            Choice("On Monday", now.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).at(9))
        else Choice("On Saturday", now.with(TemporalAdjusters.next(DayOfWeek.SATURDAY)).at(10))
        return listOf(first, Choice("Tomorrow", now.plusDays(1).at(9)), far)
    }

    /** The next time after [now]. It keeps the hour of the clock, also when summer time starts or ends. */
    fun next(at: ZonedDateTime, repeat: Repeat, now: ZonedDateTime): ZonedDateTime? {
        val days = when (repeat) { Repeat.Never -> return null; Repeat.Daily -> 1L; Repeat.Weekly -> 7L }
        var steps = (java.time.temporal.ChronoUnit.DAYS.between(at, now) / days).coerceAtLeast(0)
        while (!at.plusDays(steps * days).isAfter(now)) steps++
        return at.plusDays(steps * days)
    }

    /** "Today, 18:00", "Mon, 9:00" or "4 Mar, 9:00". [clock] writes the time as the phone does. */
    fun say(at: ZonedDateTime, now: ZonedDateTime, clock: (Long) -> String): String {
        val days = java.time.temporal.ChronoUnit.DAYS.between(now.toLocalDate(), at.toLocalDate())
        val day = when (days) {
            0L -> "Today"; 1L -> "Tomorrow"; -1L -> "Yesterday"
            in 2L..6L -> at.format(java.time.format.DateTimeFormatter.ofPattern("EEE", java.util.Locale.ENGLISH))
            else -> at.format(java.time.format.DateTimeFormatter.ofPattern(if (at.year == now.year) "d MMM" else "d MMM yyyy", java.util.Locale.ENGLISH))
        }
        return "$day, ${clock(at.toInstant().toEpochMilli())}"
    }
}
