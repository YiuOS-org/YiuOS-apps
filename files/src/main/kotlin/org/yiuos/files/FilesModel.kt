package org.yiuos.files

import org.yiuos.shared.fold
import org.yiuos.shared.disk.*
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.yiuos.shared.Kept
import org.yiuos.shared.Locker
import java.io.File
import java.io.IOException

enum class First { Newest, Name, Biggest }

data class Options(
    val pictures: Boolean = false, val first: First = First.Newest, val hidden: Boolean = false, val endings: Boolean = true, val days: Int = 30, val ask: Boolean = true, val low: Boolean = true, val top: List<String> = emptyList(),
    /** Opened cards and sticks: the path that stands for it, its name, and Android's link to it. */ val trees: List<Triple<String, String, String>> = emptyList(),
    /** The hidden option was found, and is on. */ val found: Boolean = false, val more: Boolean = false,
) {
    fun json(): String = JSONObject().put("pictures", pictures).put("first", first.name).put("hidden", hidden).put("endings", endings).put("days", days).put("ask", ask).put("low", low).put("top", JSONArray(top)).put("trees", JSONArray(trees.map { JSONArray(listOf(it.first, it.second, it.third)) })).put("found", found).put("more", more).toString()
    companion object {
        fun from(text: String): Options = try { JSONObject(text).run { Options(optBoolean("pictures"), First.entries.firstOrNull { it.name == optString("first") } ?: First.Newest, optBoolean("hidden"), optBoolean("endings", true), optInt("days", 30), optBoolean("ask", true), optBoolean("low", true), optJSONArray("top")?.let { all -> List(all.length()) { all.getString(it) } }.orEmpty(), optJSONArray("trees")?.let { all -> List(all.length()) { i -> all.getJSONArray(i).let { Triple(it.getString(0), it.getString(1), it.getString(2)) } } }.orEmpty(), optBoolean("found"), optBoolean("more")) } } catch (_: JSONException) { Options() }
    }
}

/** What the model asks Android. */
interface Phone {
    fun places(): List<Place>
    fun apps(): Set<String>
    /** The app in this installer is on the phone in this version or a newer one. */ fun installed(path: String): Boolean
    /** Files can write at this place. */ fun writes(place: Place) = true
    /** Files changed, so other apps such as Gallery should look again. */ fun changed(paths: List<String>) = Unit
}

/** Something that takes a while. [part] is from 0 to 1. */
data class Task(val title: String, val part: Float)
data class Hit(val entry: Entry, val found: Found?)

class FilesModel(val disk: Disk, private val phone: Phone, private val reader: Reader, private val words: Words, val locker: Locker, private val home: File, private val scope: CoroutineScope, private val io: CoroutineDispatcher, private val now: () -> Long = System::currentTimeMillis, private val say: (String) -> Unit) {
    private val file = AtomicFile(File(home, "options.json"))
    var options by mutableStateOf(try { Options.from(file.readFully().decodeToString()) } catch (_: IOException) { Options() }); private set
    var places by mutableStateOf(phone.places()); private set
    /** Every file of the phone, without folders. Null until it was looked through once. */
    var all by mutableStateOf<List<Entry>?>(null); private set
    var folders = emptyList<Entry>(); private set
    var bin by mutableStateOf(emptyList<Gone>()); private set
    var mess by mutableStateOf<Map<Mess, List<Entry>>?>(null); private set
    var task by mutableStateOf<Task?>(null); private set
    /** Goes up when something changed, so that screens look again. */
    var turn by mutableIntStateOf(0); private set
    /** Files that wait for the PIN. */ var toLock by mutableStateOf(emptyList<String>())
    private var job: Job? = null; private var looking: Job? = null; private val trash = Bin(disk, { places.map { it.root } }, now)

    fun set(change: Options.() -> Options) { options = options.change(); val out = file.startWrite(); out.write(options.json().toByteArray()); file.finishWrite(out) }

    val main get() = places.firstOrNull { it.main }?.root ?: "/"
    fun place(path: String) = places.filter { path == it.root || path.startsWith(it.root + "/") }.maxByOrNull { it.root.length }
    /** "This phone, Download" */
    fun said(path: String): String { val place = place(path) ?: return path; return (listOf(place.name) + path.removePrefix(place.root).split('/').filter { it.isNotEmpty() }).joinToString(", ").let { if (path.startsWith("$main/Download")) it.replaceFirst("Download", "Downloads") else it } }
    fun name(path: String) = if (path == "$main/Download") "Downloads" else entry(path).ifEmpty { "The whole phone" }

    /** Looks through the whole phone. [again] also when it is known already. */
    fun look(again: Boolean = true) {
        if (looking?.isActive == true || !again && all != null) return
        looking = scope.launch {
            places = withContext(io) { phone.places() }; val files = ArrayList<Entry>(); val dirs = ArrayList<Entry>()
            withContext(io) {
                if (options.days > 0) trash.tidy(options.days)
                val open = ArrayDeque(places.map { it.root }); while (open.isNotEmpty() && isActive) { val path = open.removeLast(); for (entry in disk.list(path).orEmpty()) if (entry.folder) { if (entry.name != Bin.NAME) { if (!(entry.parent.endsWith("/Android") && entry.name in setOf("data", "obb"))) open += entry.path; dirs += entry } } else files += entry }
            }
            all = files; folders = dirs; bin = withContext(io) { trash.list() }
            withContext(io) { learn(files) }
        }
    }
    /** Reads the words in files that are new. */
    private fun CoroutineScope.learn(files: List<Entry>) {
        val known = words.known(); val may = files.filter { reader.knows(it) && !it.path.contains("/.") }; words.drop(known.keys - may.map { it.path }.toSet())
        for (entry in may.sortedByDescending { it.at }) { if (!isActive) return; if (known[entry.path] != entry.size to entry.at) words.put(entry, reader.text(entry).orEmpty()) }
    }

    private fun order(first: First): Comparator<Entry> = compareByDescending<Entry> { it.folder }.then(when (first) { First.Newest -> compareByDescending { it.at }; First.Name -> compareBy(NaturalOrder) { it.name }; First.Biggest -> compareByDescending { it.size } }).thenBy { it.name }
    private object NaturalOrder : Comparator<String> { private val collator = java.text.Collator.getInstance(); override fun compare(a: String, b: String): Int { val x = Regex("\\d+").replace(a) { it.value.padStart(12, '0') }; val y = Regex("\\d+").replace(b) { it.value.padStart(12, '0') }; return collator.compare(x, y) } }
    private fun shown(entry: Entry) = options.hidden && entry.name != Bin.NAME || !entry.hidden
    /** Null when Android does not let Files look there. */
    suspend fun folder(path: String, first: First = options.first): List<Entry>? = withContext(io) { disk.list(path)?.filter(::shown)?.sortedWith(order(first)) }
    suspend fun inside(path: String): Int = withContext(io) { disk.list(path)?.count(::shown) ?: 0 }
    private fun usual(entry: Entry) = !entry.hidden && "/." !in entry.path && "/Android/" !in entry.path
    fun kind(name: String, first: First = options.first): List<Entry> = all.orEmpty().filter { usual(it) && group(it) == name || name == "Downloads" && it.path.startsWith("$main/Download/") && usual(it) }.sortedWith(order(first))
    fun size(name: String) = all?.let { files -> files.filter { group(it) == name || name == "Downloads" && it.path.startsWith("$main/Download/") }.sumOf { it.size } }
    private fun group(entry: Entry) = when (entry.kind) { Kind.Picture -> "Pictures"; Kind.Video -> "Videos"; Kind.Music -> "Music"; Kind.Pdf, Kind.Document -> "Documents"; Kind.Archive -> "Archives"; else -> "" }
    val recent get() = all.orEmpty().filter { usual(it) && it.kind != Kind.Other }.sortedByDescending { it.at }.take(3)

    /** By name first, then by the words inside. */
    suspend fun search(asked: String, files: Boolean = true, dirs: Boolean = true): List<Hit> {
        val word = fold(asked.trim()); if (word.isEmpty()) return emptyList()
        return withContext(io) {
            val names = (if (dirs) folders else emptyList()) + (if (files) all.orEmpty() else emptyList()); val named = names.filter { word in fold(it.name) && (options.hidden || usual(it)) }.sortedWith(compareByDescending<Entry> { it.folder }.thenByDescending { it.at }).take(300).map { Hit(it, null) }
            val have = named.map { it.entry.path }.toSet(); named + if (files && word.length > 2) words.find(word).filter { it.key !in have }.mapNotNull { (path, found) -> all.orEmpty().firstOrNull { it.path == path }?.let { Hit(it, found) } } else emptyList()
        }
    }
    suspend fun text(entry: Entry): String? = withContext(io) { reader.text(entry) }

    /** One job at a time, with its progress. */
    private fun work(title: String, bytes: Long, done: (Boolean) -> Unit = {}, act: (Work) -> String?) {
        if (task != null) return say("Files is still busy. Wait a moment.")
        task = Task(title, 0f); job = scope.launch {
            var shown = 0f; val mine = coroutineContext[Job]!!
            val work = Work(disk, { path -> phone.places().filter { path.startsWith(it.root) }.maxByOrNull { it.root.length }?.free ?: Long.MAX_VALUE }) { if (!mine.isActive) throw Stopped(); val part = if (bytes > 0) (it.toFloat() / bytes).coerceAtMost(1f) else 0f; if (part - shown > .01f) { shown = part; scope.launch { task = task?.copy(part = part) } } }
            var good = false; val told = withContext(kotlinx.coroutines.NonCancellable) { val said = withContext(io) { try { act(work).also { good = true } } catch (_: Stopped) { "Stopped" } catch (e: IOException) { e.message?.takeIf { it.endsWith(".") } ?: "That did not work. Is the storage full?" } }; task = null; turn++; done(good); said }
            if (told != null) say(told); look()
        }
    }
    fun stop() { job?.cancel() }

    /** A card or stick that Android has not opened for writing yet, while something waits for it. */
    var shut by mutableStateOf<Place?>(null); private set
    private var waiting: (() -> Unit)? = null
    fun writes(place: Place) = phone.writes(place)
    /** Does it when Files can write at all of these. Otherwise the person opens the card first, and then it goes on. */
    private fun open(paths: List<String>, act: () -> Unit) { val closed = paths.firstNotNullOfOrNull { path -> place(path)?.takeIf { !phone.writes(it) } }; if (closed == null) act() else { waiting = act; shut = closed } }
    fun opened() { val place = shut ?: return; if (!phone.writes(place)) return; val act = waiting; leave(); act?.invoke() }
    /** The card was put in again. */ fun again() { turn++; look() }
    fun leave() { shut = null; waiting = null }
    private fun size(paths: List<String>) = Work(disk).let { work -> paths.sumOf(work::size) }
    private fun entry(path: String) = path.substringAfterLast('/')

    fun move(paths: List<String>, to: String, copy: Boolean, done: (Boolean) -> Unit = {}) = open(if (copy) listOf(to) else paths + to) { scope.launch { val bytes = withContext(io) { size(paths) }; work(if (copy) "Copying ${files(paths.size)}" else "Moving ${files(paths.size)}", bytes, done) { work -> val new = if (copy) work.copy(paths, to) else work.move(paths, to); phone.changed(paths + new); if (new.isEmpty()) "They are there already" else "${files(new.size)} ${if (copy) "copied" else "moved"} to ${place(to)?.takeIf { it.root == to }?.name ?: name(to)}" } } }
    fun zip(paths: List<String>, folder: String) = open(listOf(folder)) { scope.launch { val bytes = withContext(io) { size(paths) }; work("Making an archive", bytes) { work -> val to = work.free(folder, (if (paths.size == 1) entry(paths[0]).let { if (disk.look(paths[0])?.folder == true) it else it.substringBeforeLast('.') } else entry(folder).ifEmpty { "Files" }) + ".zip"); work.zip(paths, to); "${entry(to)} is ready" } } }
    fun unzip(path: String, done: (String) -> Unit = {}) = open(listOf(path)) { var to = ""; work("Unpacking ${entry(path)}", 0, { if (it) done(to) }) { work -> to = work.unzip(path); phone.changed(listOf(to)); null } }
    suspend fun contents(path: String): List<Entry> = withContext(io) { Work(disk).contents(path) }
    fun rename(path: String, name: String, done: (String) -> Unit = {}) = open(listOf(path)) { scope.launch { val new = withContext(io) { Work(disk).rename(path, name) }; if (new == null) say("There is one with this name already, or the name cannot be used") else { phone.changed(listOf(path, new)); turn++; done(new); look() } } }
    fun make(folder: String, name: String, done: (String) -> Unit = {}) = open(listOf(folder)) { scope.launch { val good = goodName(name) ?: return@launch say("This name cannot be used"); val path = folder.trimEnd('/') + "/" + good; if (withContext(io) { disk.look(path) != null }) return@launch say("There is one with this name already"); if (withContext(io) { disk.folder(path) }) { turn++; done(path) } else say("Android does not allow a folder here") } }
    /** Puts files from other apps in a folder. */
    fun save(all: List<Pair<String, () -> java.io.InputStream>>, folder: String) = open(listOf(folder)) { work("Saving ${files(all.size)}", 0) { work -> val new = all.map { (name, from) -> val to = work.free(folder, goodName(name) ?: "File"); try { from().use { a -> disk.write(to).use { a.copyTo(it, 1 shl 16) } } } catch (e: IOException) { disk.delete(to); throw e }; to }; phone.changed(new); "${files(new.size)} saved in ${name(folder)}" } }

    /** Gives what is in the bin now, to undo it. For ever when the bin is off, or when there is no bin at this place. */
    fun delete(paths: List<String>, done: (List<Gone>) -> Unit = {}) = open(paths) { scope.launch {
        val gone = withContext(io) { if (options.days == 0) { paths.forEach(disk::delete); emptyList() } else trash.put(paths) }; phone.changed(paths); turn++; if (options.days > 0 && gone.size < paths.size) say("${files(paths.size - gone.size)} could not be moved to the bin"); mess = mess?.mapValues { (_, all) -> all.filter { it.path !in paths || gone.none { g -> g.from == it.path } } }; done(gone); look()
    } }
    fun back(gone: List<Gone>) = scope.launch { val good = withContext(io) { trash.back(gone) }; phone.changed(gone.map { it.from }); if (good < gone.size) say("${files(gone.size - good)} could not be brought back"); bin = withContext(io) { trash.list() }; turn++; look() }
    fun empty(gone: List<Gone> = bin) = scope.launch { withContext(io) { trash.delete(gone) }; bin = withContext(io) { trash.list() }; places = phone.places(); turn++ }
    fun daysLeft(gone: Gone) = (options.days - (now() - gone.at) / 86_400_000L).toInt().coerceAtLeast(0)

    fun check() = scope.launch { val files = all ?: return@launch; mess = null; mess = withContext(io) { Clean.find(files, places.map { it.root }, now(), phone.apps(), phone::installed, disk) } }
    suspend fun weigh(entries: List<Entry>) = withContext(io) { size(entries.map { it.path }) }

    /** Encrypts files. The original goes only when the encrypted copy was read again and is right. */
    fun lock(paths: List<String> = toLock) {
        if (!locker.open) { toLock = paths; return }
        toLock = emptyList(); if (paths.isEmpty()) return
        open(paths) { work("Locking ${files(paths.size)}", 0) { work -> var count = 0; fun add(path: String) { val entry = disk.look(path) ?: return; if (entry.folder) { disk.list(path).orEmpty().forEach { add(it.path) }; if (disk.list(path)?.isEmpty() == true) disk.delete(path) } else { locker.add(entry.name, entry.at, path) { disk.read(path) }; words.drop(listOf(path)); if (!disk.delete(path)) throw IOException("${entry.name} is locked now, but the open one could not be deleted."); count++ } }; paths.forEach(::add); phone.changed(paths); "${files(count)} locked" } }
    }
    fun unlock(kept: Kept) = work("Taking out ${kept.name}", kept.size) { work -> val folder = kept.note.substringBeforeLast('/').takeIf { it.isNotEmpty() && disk.folder(it) } ?: "$main/Download"; val to = work.free(folder, kept.name); try { locker.read(kept).use { from -> disk.write(to).use { from.copyTo(it, 1 shl 16) } } } catch (e: IOException) { disk.delete(to); throw e }; disk.date(to, kept.at); locker.remove(kept); phone.changed(listOf(to)); "${kept.name} is in ${name(folder)} again" }
    /** Deletes it for ever. */ fun forget(kept: Kept) { locker.remove(kept); turn++ }

    companion object { const val SECRET = "i love yiufiles"; fun secret(typed: String) = typed.trim().lowercase() == SECRET }
}
