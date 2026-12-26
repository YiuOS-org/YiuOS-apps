package org.yiuos.notes

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.util.UUID

enum class Show(val title: String) { All("All"), Lists("Lists"), Reminders("Reminders") }

class Settings(context: Context) {
    private val kept = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private var down by mutableStateOf(kept.getBoolean("doneDown", true))
    private var all by mutableStateOf(kept.getBoolean("lockAll", false))
    var doneDown get() = down; set(on) { down = on; kept.edit().putBoolean("doneDown", on).apply() }
    var lockAll get() = all; set(on) { all = on; kept.edit().putBoolean("lockAll", on).apply() }
}

/** All notes. Used from the main thread; only the saving happens elsewhere. [changed] is for widgets and reminders. */
class NotesModel(
    val shelf: Shelf, val settings: Settings, private val scope: CoroutineScope, private val io: CoroutineDispatcher,
    val now: () -> ZonedDateTime = ZonedDateTime::now, private val changed: (NotesModel) -> Unit,
) {
    var notes by mutableStateOf(shelf.load())
        private set
    /** The last save did not work, because the phone is full. */
    var full by mutableStateOf(false)
        private set
    /** All of Notes waits for the screen lock. */
    var closed by mutableStateOf(settings.lockAll)
        private set
    private val unlocked = mutableStateMapOf<String, Boolean>()

    private var dirty = false
    private var saving: Job? = null

    private fun put(new: List<Note>) {
        if (new == notes) return
        notes = new
        dirty = true
        // Typing saves at most three times a second.
        if (saving?.isActive != true) saving = scope.launch { delay(300); flush() }
        changed(this)
    }

    suspend fun flush() {
        if (!dirty) return
        dirty = false
        val now = notes
        full = !withContext(io) { shelf.save(now) }
        if (full) dirty = true
    }

    private fun millis() = now().toInstant().toEpochMilli()
    private fun at(time: Long): ZonedDateTime = Instant.ofEpochMilli(time).atZone(now().zone)

    fun find(id: String) = notes.find { it.id == id }

    fun shown(show: Show = Show.All, words: String = ""): List<Note> = notes
        .filter { it.binned == null && it.has(words) && when (show) { Show.All -> true; Show.Lists -> it.items != null; Show.Reminders -> it.remind != null } }
        .sortedWith(compareByDescending<Note> { it.pinned }.thenByDescending { it.edited })

    fun binned() = notes.filter { it.binned != null }.sortedByDescending { it.binned }

    fun create(list: Boolean): String {
        val note = Note(UUID.randomUUID().toString(), items = if (list) emptyList() else null, edited = millis())
        put(notes + note)
        return note.id
    }

    /** When a note is closed. One without anything in it goes away. */
    fun leave(id: String) {
        undos.remove(id)
        if (find(id)?.empty == true) delete(id)
    }

    // Changes and undo

    private class Undos { val old = ArrayDeque<Note>(); var typed = 0L }
    private val undos = mutableStateMapOf<String, Undos>()
    private var steps by mutableStateOf(0)

    fun edit(id: String, typing: Boolean = false, change: (Note) -> Note) {
        val old = find(id) ?: return
        val new = change(old)
        if (new == old) return
        val time = millis()
        if (new.title != old.title || new.text != old.text || new.items != old.items || new.photos != old.photos) {
            val undo = undos.getOrPut(id, ::Undos)
            // What is typed without a pause is taken back together.
            if (!typing || time - undo.typed > PAUSE) undo.old.addLast(old)
            undo.typed = if (typing) time else 0
            if (undo.old.size > 100) undo.old.removeFirst()
            steps++
        }
        put(notes.map { if (it.id == id) new.copy(edited = time) else it })
    }

    fun canUndo(id: String): Boolean { steps; return undos[id]?.old?.isNotEmpty() == true }

    fun undo(id: String) {
        val undo = undos[id] ?: return
        val old = undo.old.removeLastOrNull() ?: return
        undo.typed = 0
        steps++
        put(notes.map { if (it.id == id) it.copy(title = old.title, text = old.text, items = old.items, photos = old.photos, edited = millis()) else it })
    }

    fun turn(id: String) = edit(id) { if (it.items == null) it.asList() else it.asText() }
    fun tick(id: String, item: Long) = items(id) { all -> all.map { if (it.id == item) it.copy(done = !it.done) else it } }
    fun clearDone(id: String) = items(id) { all -> all.filter { !it.done } }
    fun addItem(id: String, text: String) { if (text.isNotBlank()) items(id) { it + Item((it.maxOfOrNull(Item::id) ?: 0) + 1, text.trim()) } }
    /** Without words the thing is removed. */
    fun changeItem(id: String, item: Long, text: String) = items(id) { all -> if (text.isBlank()) all.filter { it.id != item } else all.map { if (it.id == item) it.copy(text = text.trim()) else it } }
    private fun items(id: String, change: (List<Item>) -> List<Item>) = edit(id) { note -> note.items?.let { note.copy(items = change(it)) } ?: note }

    // The bin

    fun bin(id: String) { lock(id); put(notes.map { if (it.id == id) it.copy(binned = millis(), pinned = false) else it }) }

    fun restore(id: String) = put(notes.map { note ->
        if (note.id != id) note else note.copy(binned = null).let { if (it.remind != null && it.remind <= millis()) it.after() else it }
    })

    fun delete(id: String) { put(notes.filter { it.id != id }); tidyPictures() }
    fun emptyBin() { put(notes.filter { it.binned == null }); tidyPictures() }

    fun daysLeft(note: Note) = (KEEP - Duration.between(at(note.binned ?: millis()), now()).toDays()).toInt().coerceAtLeast(0)

    /** Deletes what was in the bin for 30 days, and notes that were opened but never written. */
    fun tidy() {
        put(notes.filter { (!it.empty || it.id in undos) && (it.binned == null || Duration.between(at(it.binned), now()).toDays() < KEEP) })
        tidyPictures()
    }

    /** Undo may still need a picture, so nothing is deleted while a note is open. */
    private fun tidyPictures() {
        if (undos.isNotEmpty()) return
        val now = notes
        scope.launch(io) { shelf.tidy(now) }
    }

    // Reminders

    fun remind(id: String, at: ZonedDateTime?, repeat: Repeat) = edit(id) { it.copy(remind = at?.toInstant()?.toEpochMilli(), repeat = if (at == null) Repeat.Never else repeat) }

    fun nextReminder(): Long? = notes.filter { it.binned == null }.mapNotNull { it.remind }.minOrNull()

    private fun Note.after() = copy(remind = Times.next(at(remind!!), repeat, now())?.toInstant()?.toEpochMilli())

    /** The notes whose time has come. Each is given once. */
    fun due(): List<Note> {
        val time = millis()
        val due = notes.filter { it.binned == null && it.remind != null && it.remind <= time }
        val ids = due.map { it.id }.toSet()
        put(notes.map { if (it.id in ids) it.after() else it })
        return due
    }

    // Locks

    fun hidden(note: Note) = note.locked && note.id !in unlocked
    /** After the person showed who they are. Without [id], all of Notes opens. */
    fun unlock(id: String?) { if (id == null) closed = false else unlocked[id] = true }
    private fun lock(id: String) { unlocked.remove(id) }
    fun lockAgain() { unlocked.clear(); closed = settings.lockAll }

    /** Notes from a file. Returns how many were new or newer. */
    fun bringBack(others: List<Note>): Int {
        val old = notes.associateBy { it.id }
        val time = millis()
        val joined = notes.join(others).map { if (it != old[it.id] && it.remind != null && it.remind <= time) it.after() else it }
        put(joined)
        return joined.count { it != old[it.id] }
    }

    private companion object { const val PAUSE = 1200L; const val KEEP = 30L }
}
