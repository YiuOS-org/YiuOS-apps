package org.yiuos.gallery

import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import org.yiuos.shared.Kept
import org.yiuos.shared.Locker
import org.yiuos.shared.disk.Bin
import org.yiuos.shared.disk.Disk
import org.yiuos.shared.disk.Gone
import org.yiuos.shared.disk.Place
import org.yiuos.shared.disk.Stopped
import org.yiuos.shared.disk.Work
import org.yiuos.shared.disk.goodName
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId

data class Options(
    val memories: Boolean = true, val playing: Boolean = false, val group: Boolean = true, val bright: Boolean = false, val place: Boolean = true, val keep: Boolean = true, val slide: Int = 4, val move: String = "Slowly", val wide: Int = 3,
    /** Albums that are not shown. */ val hidden: Set<String> = emptySet(), /** Look for faces and put them together. Off until the person wants it. */ val faces: Boolean = false,
    /** Memory cards that Gallery may write on: the path and Android's link to it. */ val trees: List<Pair<String, String>> = emptyList(),
) {
    fun json(): String = JSONObject().put("memories", memories).put("playing", playing).put("group", group).put("bright", bright).put("place", place).put("keep", keep).put("slide", slide).put("move", move).put("wide", wide).put("hidden", JSONArray(hidden.toList())).put("faces", faces).put("trees", JSONArray(trees.map { JSONArray(listOf(it.first, it.second)) })).toString()
    companion object { fun from(text: String): Options = try { JSONObject(text).run { Options(optBoolean("memories", true), optBoolean("playing"), optBoolean("group", true), optBoolean("bright"), optBoolean("place", true), optBoolean("keep", true), optInt("slide", 4), optString("move", "Slowly"), optInt("wide", 3), optJSONArray("hidden")?.let { all -> List(all.length()) { all.getString(it) } }.orEmpty().toSet(), optBoolean("faces"), optJSONArray("trees")?.let { all -> List(all.length()) { i -> all.getJSONArray(i).let { it.getString(0) to it.getString(1) } } }.orEmpty()) } } catch (_: JSONException) { Options() } }
}

/** What the phone found in one photo. */
class Looked(val seen: Seen, val faces: List<Face>)

/** What the model asks Android. All of it may take a while. */
interface Phone {
    fun places(): List<Place>
    fun photos(): List<Photo>
    /** Null when the photo cannot be read. */ fun look(photo: Photo, faces: Boolean): Looked?
    /** Files changed. Comes back when Android knows it. */ fun changed(paths: List<String>)
    /** Makes the finished picture and keeps what is written in the photo. */ @Throws(IOException::class) fun write(from: String, to: String, recipe: Recipe)
    /** Looking is over for now. */ fun rest() = Unit
    /** Takes the place out of the photo. */ @Throws(IOException::class) fun place(path: String)
    @Throws(IOException::class) fun date(path: String, at: Long)
}

/** [key] is the folder, or a word with a star for the ones that are not a folder. */
class Album(val key: String, val name: String, val photos: List<Photo>) { val folder get() = key.startsWith("/") }
data class Task(val title: String, val part: Float)

class GalleryModel(val disk: Disk, private val phone: Phone, private val index: Index, val locker: Locker, private val home: File, private val scope: CoroutineScope, private val io: CoroutineDispatcher, private val now: () -> Long = System::currentTimeMillis, val zone: ZoneId = ZoneId.systemDefault(), private val say: (String) -> Unit) {
    private fun file(name: String) = AtomicFile(File(home, name)); private fun read(name: String) = try { file(name).readFully().decodeToString() } catch (_: IOException) { "" }
    private fun write(name: String, text: String) = file(name).run { val out = startWrite(); out.write(text.toByteArray()); finishWrite(out) }
    var options by mutableStateOf(Options.from(read("options.json"))); private set
    var liked by mutableStateOf(try { JSONArray(read("liked.json")).let { all -> List(all.length()) { all.getString(it) } }.toSet() } catch (_: JSONException) { emptySet() }); private set
    /** The photo as it was, for each photo that was changed. */ private var originals = try { JSONObject(read("originals.json")).let { all -> all.keys().asSequence().associateWith(all::getString) } } catch (_: JSONException) { emptyMap() }

    /** Everything on the phone, the newest first. */ var photos by mutableStateOf(emptyList<Photo>()); private set
    var shown by mutableStateOf(emptyList<Photo>()); private set; var days by mutableStateOf(emptyList<Day>()); private set; var memories by mutableStateOf(emptyList<Memory>()); private set
    var allAlbums by mutableStateOf(emptyList<Album>()); private set; var albums by mutableStateOf(emptyList<Album>()); private set; var towns by mutableStateOf(emptyList<Album>()); private set
    var loaded by mutableStateOf(false); private set; var bin by mutableStateOf(emptyList<Gone>()); private set; var seen by mutableStateOf(emptyMap<String, Seen>()); private set
    /** How many photos the phone still has to look through. */ var waiting by mutableIntStateOf(0); private set
    /** Goes up when people changed. */ var turn by mutableIntStateOf(0); private set
    var task by mutableStateOf<Task?>(null); private set; var toLock by mutableStateOf(emptyList<String>()); var faces = People(); private set
    /** The photos to go through in the large view. */ var row by mutableStateOf<List<String>>(emptyList())
    private var known = HashMap<String, Index.Row>(); private val failed = HashSet<String>(); private val trash = Bin(disk, { places.map { it.root } }, now); private var places = emptyList<Place>(); private var job: Job? = null; private var work: Job? = null; private var again = false; private var opened = false
    val main get() = places.firstOrNull { it.main }?.root ?: "/"; val others get() = places.filter { !it.main }

    fun set(change: Options.() -> Options) { val old = options; options = old.change(); write("options.json", options.json()); if (old.hidden != options.hidden || old.group != options.group || old.memories != options.memories) scope.launch { sort() } }
    fun photo(path: String) = photos.firstOrNull { it.path == path }
    fun edited(path: String) = path in originals

    /** Reads the list again, then looks through photos that are new. */
    fun look(): Job { job?.takeIf { it.isActive }?.let { again = true; return it }; return scope.launch { do { again = false; refresh(); learn() } while (again) }.also { job = it } }
    /** Stops looking through photos. The rest comes later. */ fun pause() { if (waiting > 0) job?.cancel() }
    private suspend fun refresh() {
        val list = withContext(io) {
            places = phone.places(); if (!opened) { known = HashMap(index.rows()); val found = index.faces(); val text = read("people.json"); faces = try { if (text.isEmpty()) People(found, found.map { it.person }.distinct().map { Person(it) }) else People.from(text, found) } catch (_: JSONException) { People() }; trash.tidy(30); opened = true }
            val all = phone.photos().sortedByDescending { it.at }; val there = all.mapTo(HashSet()) { it.path }; val gone = known.keys.filter { it !in there }; if (gone.isNotEmpty()) index.drop(gone); bin = trash.list().filter { !it.folder && ending(it.name) in ENDINGS }; tidy(there); all to gone
        }
        list.second.forEach(known::remove); if (list.second.isNotEmpty()) { faces.gone(list.second.toSet()); saveFaces() }
        photos = list.first; publish(); loaded = true
    }
    /** An original whose photo is nowhere any more goes to the bin too. */
    private fun tidy(there: Set<String>) { val kept = bin.map { it.from }.toSet(); val lost = originals.filter { it.key !in there && it.key !in kept && disk.look(it.key) == null }; if (lost.isNotEmpty()) { trash.put(lost.values.toList()); originals = originals - lost.keys; saveOriginals() } }
    private suspend fun publish() { seen = known.filterValues { true }.mapValues { it.value.seen }; sort() }

    private fun named(folder: String) = if (folder == main) "This phone" else folder.substringAfterLast('/').let { if (it == "Download") "Downloads" else it.ifEmpty { "This phone" } }
    private suspend fun sort() {
        val all = photos; val saw = seen; val hidden = options.hidden; val like = liked; val opts = options; val today = Sort.day(now(), zone)
        class Out(val shown: List<Photo>, val days: List<Day>, val memories: List<Memory>, val albums: List<Album>, val towns: List<Album>)
        val out = withContext(io) {
            val shown = all.filter { it.folder !in hidden }; val folders = all.groupBy { it.folder }.map { (folder, list) -> Album(folder, named(folder), list) }.sortedBy { !it.key.endsWith("/DCIM/Camera") }
            Out(shown, Sort.days(shown, saw, zone, opts.group), if (opts.memories) Sort.memories(shown, saw, like, today, zone) else emptyList(), folders, shown.groupBy { saw[it.path]?.town.orEmpty() }.filterKeys { it.isNotEmpty() }.map { (town, list) -> Album("*town $town", town, list) }.sortedByDescending { it.photos.size })
        }
        shown = out.shown; days = out.days; memories = out.memories; allAlbums = out.albums; towns = out.towns; order()
    }
    /** The folders, with favourites and videos after the camera. */
    private fun order() { val folders = allAlbums.filter { it.key !in options.hidden }; val camera = folders.filter { it.key.endsWith("/DCIM/Camera") }; val extra = listOf(Album("*liked", "Favourites", shown.filter { it.path in liked }), Album("*video", "Videos", shown.filter { it.video })).filter { it.photos.isNotEmpty() }; albums = camera + extra + (folders - camera.toSet()) }

    /** Looks through what is new, one photo after the other, so that the phone stays quick. */
    private suspend fun learn() {
        val people = options.faces; val todo = photos.filter { photo -> val row = known[photo.path]; photo.path !in failed && (row == null || row.at != photo.at || row.size != photo.size || people && !row.faced) }; waiting = todo.size; if (todo.isEmpty()) return
        var last = now(); var fresh = 0
        for (photo in todo) {
            if (again || people != options.faces) break
            val old = known[photo.path]; val looked = withContext(io) { try { phone.look(photo, people && !photo.video) } catch (_: IOException) { null } }
            if (looked == null) failed += photo.path else {
                known[photo.path] = Index.Row(photo.at, photo.size, looked.seen, people); val new = if (people) { if (old != null) faces.gone(setOf(photo.path)); looked.faces.map(faces::add) } else emptyList()
                withContext(io) { if (old != null && people) index.drop(listOf(photo.path)); index.put(photo, looked.seen, people); new.forEach(index::put) }; fresh += new.size + 1
            }
            waiting--; if (now() - last > 6000) { last = now(); if (people) saveFaces(); publish(); fresh = 0 }
        }
        waiting = 0; phone.rest(); if (people) saveFaces(); if (fresh > 0) publish()
    }

    fun photosOf(key: String): List<Photo> = when {
        key == "*liked" -> shown.filter { it.path in liked }; key == "*video" -> shown.filter { it.video }; key.startsWith("*town ") -> towns.firstOrNull { it.key == key }?.photos.orEmpty(); key.startsWith("*memory ") -> memories.firstOrNull { it.name == key.drop(8) }?.photos.orEmpty()
        key.startsWith("*person ") -> { val id = key.drop(8).toLongOrNull(); val on = faces.faces.filter { it.person == id }.map { it.photo }.toSet(); photos.filter { it.path in on } }
        key.startsWith("*like ") -> photo(key.drop(6))?.let { Sort.like(it, shown, seen, faces.names()) }.orEmpty(); else -> allAlbums.firstOrNull { it.key == key }?.photos.orEmpty()
    }
    fun name(key: String): String = when { key == "*liked" -> "Favourites"; key == "*video" -> "Videos"; key.startsWith("*person ") -> faces.people[key.drop(8).toLongOrNull()]?.name?.ifEmpty { null } ?: "Who is this?"; key.startsWith("*like ") -> "Photos like this"; key.startsWith("*") -> key.substringAfter(' '); else -> named(key) }
    suspend fun find(words: String, color: String): List<Photo> { val all = shown; val saw = seen; val names = faces.names(); val like = liked; return withContext(io) { Sort.find(all, words, color, saw, like, names, zone) } }
    val mess get() = Sort.mess(shown, seen, liked, now())

    fun like(paths: List<String>) { val on = paths.any { it !in liked }; liked = if (on) liked + paths else liked - paths.toSet(); saveLiked(); order() }
    private fun saveLiked() = write("liked.json", JSONArray(liked.toList()).toString())
    private fun saveOriginals() = write("originals.json", JSONObject(originals).toString())

    fun people(on: Boolean) { set { copy(faces = on) }; if (on) look() else { faces = People(); known = HashMap(known.mapValues { Index.Row(it.value.at, it.value.size, it.value.seen, false) }); turn++; scope.launch { withContext(io) { index.noFaces(); File(home, "people.json").delete() } } } }
    private var persons = HashMap<Long, Long>()
    private suspend fun saveFaces() { turn++; val json = faces.json(); val new = faces.faces.filter { persons[it.id] != it.person }.associate { it.id to it.person }; persons.putAll(new); withContext(io) { index.persons(new); write("people.json", json) } }
    fun name(person: Long, name: String, link: String = faces.people[person]?.link.orEmpty()) { faces.name(person, name.trim(), link); scope.launch { saveFaces() } }
    fun hide(person: Long, hidden: Boolean) { faces.hide(person, hidden); scope.launch { saveFaces() } }
    fun join(keep: Long, other: Long) { faces.join(keep, other); scope.launch { saveFaces() } }
    /** These photos do not show [person]. */
    fun not(person: Long, paths: List<String>) { faces.faces.filter { it.person == person && it.photo in paths }.forEach(faces::not); scope.launch { saveFaces() } }

    /** One job at a time, with its progress. */
    private fun work(title: String, bytes: Long = 0, act: (Work) -> String?) {
        if (work?.isActive == true) return say("Gallery is still busy. Wait a moment.")
        work = scope.launch { val mine = coroutineContext[Job]!!; var part = 0f; task = Task(title, 0f)
            val hand = Work(disk, { path -> phone.places().filter { path.startsWith(it.root) }.maxByOrNull { it.root.length }?.free ?: Long.MAX_VALUE }) { if (!mine.isActive) throw Stopped(); val next = if (bytes > 0) (it.toFloat() / bytes).coerceAtMost(1f) else 0f; if (next - part > .01f) { part = next; scope.launch { task = task?.copy(part = next) } } }
            val told = withContext(kotlinx.coroutines.NonCancellable) { val out = withContext(io) { try { act(hand) } catch (_: Stopped) { "Stopped" } catch (e: IOException) { e.message?.takeIf { it.endsWith(".") } ?: "That did not work. Is the storage full?" } }; task = null; out }; if (told != null) say(told); look() }
    }
    fun stop() { work?.cancel() }
    fun photosWord(paths: List<String>): String { val films = paths.count { ending(it) in FILMS }; val n = paths.size; return when (films) { 0 -> if (n == 1) "1 photo" else "$n photos"; n -> if (n == 1) "1 video" else "$n videos"; else -> "$n photos and videos" } }

    /** What belongs to a path belongs to the new one now. */
    private fun moved(paths: Map<String, String>) { if (paths.isEmpty()) return; index.moved(paths); val old = known; val next = HashMap(old); for ((from, to) in paths) next.remove(from)?.let { next[to] = it }; val faced = faces.faces.filter { it.photo in paths }
        val like = liked.map { paths[it] ?: it }.toSet(); val base = originals.mapKeys { paths[it.key] ?: it.key }; if (base != originals) { originals = base; saveOriginals() }
        scope.launch { known = next; faced.forEach { it.photo = paths.getValue(it.photo) }; if (like != liked) { liked = like; saveLiked() } } }
    /** [to] is a folder, or the name of a new album. */
    fun move(paths: List<String>, to: String, copy: Boolean) {
        val folder = if (to.startsWith("/")) to else "$main/Pictures/${goodName(to) ?: return say("This name cannot be used")}"; val bytes = paths.sumOf { photo(it)?.size ?: 0 }
        work((if (copy) "Copying " else "Moving ") + photosWord(paths), bytes) { work -> if (!disk.folder(folder)) throw IOException("Android does not allow an album here."); val new = LinkedHashMap<String, String>(); for (path in paths) (if (copy) work.copy(listOf(path), folder) else work.move(listOf(path), folder)).firstOrNull()?.let { new[path] = it }; if (!copy) moved(new); phone.changed((if (copy) emptyList() else paths) + new.values); if (new.isEmpty()) "They are there already" else "${photosWord(new.values.toList())} ${if (copy) "copied" else "moved"} to ${named(folder)}" }
    }
    fun rename(photo: Photo, name: String, done: (String) -> Unit = {}) = scope.launch { val new = withContext(io) { Work(disk).rename(photo.path, name.trim().removeSuffix(".${photo.ending}") + "." + photo.name.substringAfterLast('.'))?.also { moved(mapOf(photo.path to it)); phone.changed(listOf(photo.path, it)) } }; if (new == null) say("There is one with this name already, or the name cannot be used") else { refresh(); done(new) } }
    fun renameAlbum(folder: String, name: String, done: (String) -> Unit = {}) = scope.launch { val all = photosOf(folder).map { it.path }; val new = withContext(io) { Work(disk).rename(folder, name)?.also { to -> moved(all.associateWith { to + it.removePrefix(folder) }); phone.changed(all + all.map { to + it.removePrefix(folder) }) } }; if (new == null) say("There is one with this name already, or the name cannot be used") else { refresh(); done(new) } }
    /** Copies albums to [to], or packs them in one archive in Downloads when it is null. */
    fun export(folders: List<String>, to: String?) { val all = folders.flatMap { photosOf(it) }; work("Saving ${photosWord(all.map { it.path })}", all.sumOf { it.size }) { work -> if (to == null) { val file = work.free("$main/Download", "Photos ${LocalDate.now()}.zip"); disk.folder("$main/Download"); work.zip(folders, file); "${file.substringAfterLast('/')} is in Downloads. Connect the phone to the computer and copy it." } else { val place = work.free(to, "Photos ${LocalDate.now()}", true); if (!disk.folder(place)) throw IOException("Android does not allow a folder there."); for (folder in folders) work.copy(listOf(folder), place); "${photosWord(all.map { it.path })} saved" } } }

    fun delete(paths: List<String>, done: (List<Gone>) -> Unit) = scope.launch { val gone = withContext(io) { trash.put(paths).also { phone.changed(paths) } }; if (gone.size < paths.size) say("${photosWord(paths.take(paths.size - gone.size))} could not be deleted"); refresh(); done(gone) }
    fun back(gone: List<Gone>) = scope.launch { val good = withContext(io) { trash.back(gone).also { phone.changed(gone.map { it.from }) } }; if (good < gone.size) say("${gone.size - good} could not be brought back"); look() }
    fun empty(gone: List<Gone> = bin) = scope.launch { withContext(io) { trash.delete(gone) }; refresh() }
    fun daysLeft(gone: Gone) = (30 - (now() - gone.at) / 86_400_000L).toInt().coerceAtLeast(0)

    /** Writes the changed photo in its place. The photo as it was goes to a hidden folder. */
    fun save(photo: Photo, recipe: Recipe, done: (String) -> Unit = {}) = work("Saving ${photo.name}") { work ->
        val copy = photo.ending == "heic" || photo.ending == "heif"; val to = if (copy) work.free(photo.folder, photo.name.substringBeforeLast('.') + ".jpg") else photo.path; val new = "${photo.folder}/.yiu-new-${photo.name.substringBeforeLast('.')}.${ending(to)}"
        val made = File(home, "new.${ending(to)}"); try { phone.write(photo.path, made.path, recipe); pour(made.path, new) } finally { made.delete() }; disk.date(new, photo.at)
        if (!copy) { if (options.keep && photo.path !in originals) { val folder = "$main/$OLD"; disk.folder(folder); val old = work.free(folder, photo.name); if (!shift(photo.path, old)) { disk.delete(new); throw IOException("The original could not be kept, so nothing was changed.") }; originals = originals + (photo.path to old); saveOriginals() } else disk.delete(photo.path) }
        if (!disk.rename(new, to)) throw IOException("The changed photo could not be saved."); phone.changed(listOf(to)); scope.launch { done(to) }; if (copy) "Saved as a copy" else "Saved"
    }
    fun original(path: String) = work("Bringing the original back") { val old = originals[path] ?: throw IOException("The original is not there any more."); if (disk.look(old) == null) throw IOException("The original is not there any more."); disk.delete(path); if (!shift(old, path)) throw IOException("The original could not be brought back."); originals = originals - path; saveOriginals(); phone.changed(listOf(path)); "This is the original again" }
    /** Copies a file, and leaves nothing half done. */
    private fun pour(from: String, to: String) { try { disk.read(from).use { a -> disk.write(to).use { a.copyTo(it, 1 shl 16) } } } catch (e: IOException) { disk.delete(to); throw e } }
    private fun shift(from: String, to: String): Boolean { if (disk.rename(from, to)) return true; val at = disk.look(from)?.at ?: return false; return try { pour(from, to); disk.date(to, at); disk.delete(from) } catch (_: IOException) { false } }
    /** The change is made on a copy, which takes the place of the photo when it is ready. */
    private suspend fun change(photo: Photo, at: Long = photo.at, act: (String) -> Unit) { val good = withContext(io) { val copy = File(home, "new.${photo.ending}"); val new = "${photo.folder}/.yiu-new-${photo.name}"; try { pour(photo.path, copy.path); act(copy.path); pour(copy.path, new); if (!disk.delete(photo.path) || !disk.rename(new, photo.path)) throw IOException(); disk.date(photo.path, at); phone.changed(listOf(photo.path)); index.drop(listOf(photo.path)); true } catch (_: IOException) { disk.delete(new); false } finally { copy.delete() } }; if (!good) return say("This cannot be changed in this kind of file"); known.remove(photo.path); if (options.faces) faces.gone(setOf(photo.path)); look() }
    fun noPlace(photo: Photo) = scope.launch { change(photo) { phone.place(it) } }
    fun date(photo: Photo, at: Long) = scope.launch { change(photo, at) { phone.date(it, at) } }
    /** Makes something new called [name] in [folder]. When it does not work, nothing half done stays. */
    fun make(title: String, folder: String, name: String, told: String, act: suspend (to: String, tell: (Float) -> Unit) -> Unit) {
        if (work?.isActive == true) return say("Gallery is still busy. Wait a moment.")
        pause(); work = scope.launch { val mine = coroutineContext[Job]!!; task = Task(title, 0f); var half = ""
            val end = try { half = withContext(io) { place(folder, ".$name") }; act(half) { part -> if (!mine.isActive) throw Stopped(); task = Task(title, part) }
                withContext(io) { val to = place(folder, name); if (!disk.rename(half, to)) throw IOException("$name could not be saved."); phone.changed(listOf(to)) }; told } catch (e: Exception) { withContext(kotlinx.coroutines.NonCancellable + io) { if (half.isNotEmpty()) disk.delete(half) }; when (e) { is Stopped, is kotlinx.coroutines.CancellationException -> "Stopped"; is IOException -> e.message?.takeIf { it.endsWith(".") } ?: "That did not work. Is the storage full?"; else -> { task = null; throw e } } }
            task = null; say(end); look() }
    }

    /** Encrypts photos. The open ones go only when the encrypted copies were read again and are right. */
    fun lock(paths: List<String> = toLock) {
        if (!locker.open) { toLock = paths; return }
        toLock = emptyList(); if (paths.isEmpty()) return
        work("Locking ${photosWord(paths)}") { val old = paths.mapNotNull { path -> originals[path]?.let { path to it } }
            for ((path, name) in paths.map { it to it.substringAfterLast('/') } + old.map { (path, file) -> file to path.substringAfterLast('/').let { it.substringBeforeLast('.') + " (original)." + it.substringAfterLast('.') } }) { val entry = disk.look(path) ?: continue; locker.add(name, entry.at, if (path in paths) path else "$main/Pictures/x") { disk.read(path) }; if (!disk.delete(path)) throw IOException("$name is locked now, but the open one could not be deleted.") }
            originals = originals - old.map { it.first }.toSet(); saveOriginals(); index.drop(paths); phone.changed(paths); scope.launch { liked = liked - paths.toSet(); saveLiked() }; "${photosWord(paths)} locked" }
    }
    fun unlock(kept: Kept) = work("Taking out ${kept.name}", kept.size) { work -> val folder = kept.note.substringBeforeLast('/').takeIf { it.isNotEmpty() && disk.folder(it) } ?: "$main/Pictures"; val to = work.free(folder, kept.name); try { locker.read(kept).use { from -> disk.write(to).use { from.copyTo(it, 1 shl 16) } } } catch (e: IOException) { disk.delete(to); throw e }; disk.date(to, kept.at); locker.remove(kept); phone.changed(listOf(to)); "${kept.name} is in ${named(folder)} again" }
    fun forget(kept: Kept) { locker.remove(kept); turn++ }
    /** Where a new picture goes. */ private fun place(folder: String, name: String): String { disk.folder("$main/$folder"); return Work(disk).free("$main/$folder", name) }

    companion object { const val OLD = "Pictures/.yiu-originals"; val FILMS = setOf("mp4", "mkv", "webm", "3gp", "mov", "avi", "m4v", "ts"); val ENDINGS = FILMS + setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp", "avif", "dng"); fun ending(name: String) = name.substringAfterLast('.', "").lowercase() }
}
