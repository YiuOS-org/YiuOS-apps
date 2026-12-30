package org.yiuos.documents

import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.yiuos.shared.Kept
import org.yiuos.shared.Locker
import org.yiuos.shared.Speaker
import org.yiuos.shared.fold

enum class Type(val shown: String, private vararg val ends: String) { Pdf("PDF", "pdf"), Word("Word", "docx", "docm", "dotx", "odt", "ott", "rtf", "doc"), Sheet("Sheets", "xlsx", "xlsm", "ods", "csv", "tsv", "xls"), Book("Books", "epub"), Text("Text", "txt", "md", "markdown", "htm", "html");
    companion object { fun of(name: String): Type? { val end = name.substringAfterLast('.', "").lowercase(Locale.ROOT); return entries.find { end in it.ends } } } }

data class Item(val path: String, val size: Long, val at: Long, val type: Type) { val file get() = File(path); val name: String get() = File(path).name.substringBeforeLast('.') }
/** The last time a document was open. [spot] is its page or piece, counted from 0. */
data class Seen(val at: Long, val spot: Int, val page: Int, val pages: Int, val kept: List<Int> = emptyList())
enum class Move { Down, Side, Two }
enum class Ground { White, Warm, Night }
data class Options(val move: Move = Move.Down, val dark: Boolean = true, val awake: Boolean = true, val scans: Boolean = true, val clean: Boolean = true, val warn: Boolean = true, val letters: Int = 20, val ground: Ground = Ground.Warm, val speed: Float = 1f, val voice: String? = null, val chapter: Boolean = true, /** Places that are left out. */ val left: Set<String> = emptySet(), /** Also look outside of Documents and Downloads. */ val rest: Boolean = false)
/** A storage of the phone. */
class Spotted(val name: String, val path: String, val main: Boolean)
enum class Where(val shown: String) { Everywhere("Everywhere"), Names("Names"), Scans("Scans"), Month("This month") }
class Hit(val item: Item, val around: String, val where: String, val page: Int)
class Card(val kept: Kept, val name: String, val folder: String, val until: LocalDate?, val pages: Int)

sealed interface Opened {
    class Pages(val about: About) : Opened
    class Text(val doc: Doc) : Opened
    class Sheets(val all: List<Sheet>) : Opened
    data object Shut : Opened
    class Bad(val why: String) : Opened
}

/** What the model needs of Android. */
interface Phone {
    fun places(): List<Spotted>
    fun changed(paths: List<String>)
    fun writes(path: String): Boolean
    fun say(text: String)
    /** Reads the words in the picture of a page. */
    suspend fun read(file: File, page: Int, password: String?): String?
}

class DocsModel(private val folder: File, private val phone: Phone, val pdf: Pdf, private val index: Index, val locker: Locker, val speaker: Speaker, private val scope: CoroutineScope, private val io: CoroutineDispatcher, val now: () -> ZonedDateTime) {
    var options by mutableStateOf(Options()); private set
    var seen by mutableStateOf(emptyMap<String, Seen>()); private set
    var items by mutableStateOf(emptyList<Item>()); private set
    var ready by mutableStateOf(false); private set
    private var pages by mutableStateOf(emptyMap<String, Int>())
    /** Files that wait to be kept with the papers. */ var waiting by mutableStateOf<List<File>?>(null)
    /** Words from the search, to show in the document that opens next. */ var looking: String? = null
    /** Counts what was changed, so that an open document is read again. */ var changes by mutableIntStateOf(0); private set
    /** When papers run out, without their names, because the phone may be locked. */ private var ends = emptyList<String>()
    val told = HashSet<String>(); private val store = AtomicFile(File(folder, "documents.json")); private val words = HashMap<String, String>()
    val aloud = Aloud(speaker, scope, { options }, phone::say); private var saving: Job? = null; private val one = Mutex()
    init { load() }

    // Keeping

    private fun load() {
        val all = try { JSONObject(String(store.readFully())) } catch (_: IOException) { return } catch (_: JSONException) { return }
        try {
            all.optJSONObject("options")?.run { options = Options(Move.entries.getOrElse(optInt("move")) { Move.Down }, optBoolean("dark", true), optBoolean("awake", true), optBoolean("scans", true), optBoolean("clean", true), optBoolean("warn", true), optInt("letters", 20).coerceIn(14, 34), Ground.entries.getOrElse(optInt("ground", 1)) { Ground.Warm }, optDouble("speed", 1.0).toFloat(), optString("voice").ifEmpty { null }, optBoolean("chapter", true), optJSONArray("left").strings().toSet(), optBoolean("rest")) }
            all.optJSONObject("seen")?.let { list -> seen = list.keys().asSequence().associateWith { key -> list.getJSONArray(key).run { Seen(getLong(0), getInt(1), getInt(2), getInt(3), (4 until length()).map(::getInt)) } } }; ends = all.optJSONArray("ends").strings(); told += all.optJSONArray("told").strings()
        } catch (_: JSONException) { }
    }
    private fun JSONArray?.strings() = if (this == null) emptyList() else List(length()) { getString(it) }
    private fun json() = JSONObject().put("options", options.run { JSONObject().put("move", move.ordinal).put("dark", dark).put("awake", awake).put("scans", scans).put("clean", clean).put("warn", warn).put("letters", letters).put("ground", ground.ordinal).put("speed", speed.toDouble()).put("voice", voice.orEmpty()).put("chapter", chapter).put("left", JSONArray(left)).put("rest", rest) })
        .put("seen", JSONObject().also { all -> for ((path, it) in seen) all.put(path, JSONArray(listOf(it.at, it.spot, it.page, it.pages) + it.kept)) }).put("ends", JSONArray(ends)).put("told", JSONArray(told)).toString()
    private fun save() { saving?.cancel(); saving = scope.launch { delay(600); write() } }
    private suspend fun write() { val text = json(); withContext(io) { val out = try { store.startWrite() } catch (_: IOException) { return@withContext }; try { out.write(text.toByteArray()); store.finishWrite(out) } catch (_: IOException) { store.failWrite(out) } } }
    suspend fun flush() { saving?.cancel(); saving = null; write() }
    fun set(change: Options.() -> Options) { options = options.change(); save() }

    // Finding documents

    /** The places to look in: a key, a name and whether it is on. */
    fun spots(): List<Triple<String, String, Boolean>> = phone.places().flatMap { place -> if (place.main) listOf(Triple("documents", "Documents", "documents" !in options.left), Triple("download", "Downloads", "download" !in options.left), Triple("rest", "Everything else on this phone", options.rest)) else listOf(Triple(place.path, place.name, place.path !in options.left)) }
    fun spot(key: String, on: Boolean) { set { if (key == "rest") copy(rest = on) else copy(left = if (on) left - key else left + key) }; look() }

    private fun walk(): List<Item> {
        val out = LinkedHashMap<String, Item>(); val visited = HashSet<String>()
        fun go(folder: File, deep: Int, root: File) { if (deep > 9 || out.size > 6000 || !visited.add(folder.path)) return; for (file in folder.listFiles() ?: return) { if (file.name.startsWith(".")) continue; if (file.isDirectory) { if (!(folder == root && file.name == "Android")) go(file, deep + 1, root) } else { val type = Type.of(file.name) ?: continue; out[file.path] = Item(file.path, file.length(), file.lastModified(), type) } } }
        for (place in phone.places()) { val root = File(place.path); if (place.main) { val docs = File(root, "Documents"); val load = File(root, "Download"); if ("documents" !in options.left) go(docs, 0, root) else visited += docs.path; if ("download" !in options.left) go(load, 0, root) else visited += load.path; if (options.rest) go(root, 0, root) } else if (place.path !in options.left) go(root, 0, root) }
        return out.values.toList()
    }
    private var walking: Job? = null
    /** Looks for documents, then reads the words of the new ones. */
    fun look(): Job { walking?.cancel(); return scope.launch {
        val all = withContext(io) { walk() }; val known = withContext(io) { index.known() }; pages = known.mapValues { it.value.third }; sort(all); ready = true
        if (seen.size > 400) { seen = seen.entries.sortedByDescending { it.value.at }.take(400).associate { it.key to it.value }; save() }
        withContext(io) { val here = all.associateBy { it.path }; val gone = known.keys - here.keys; if (gone.isNotEmpty()) index.drop(gone) }
        for (item in all.sortedByDescending { it.at }) { val old = known[item.path]; if (old != null && old.first == item.size && old.second == item.at) continue; val count = withContext(io) { one.withLock { learn(item) } }; if (count > 0) pages = pages + (item.path to count) }
    }.also { walking = it } }
    private fun sort(all: List<Item>) { items = all.sortedWith(compareByDescending<Item> { maxOf(it.at, seen[it.path]?.at ?: 0) }.thenBy { it.name.lowercase() }) }

    private fun learn(item: Item): Int {
        val (count, list) = try { when {
            item.size > 80_000_000 -> 0 to emptyList()
            item.type == Type.Pdf -> pdf.text(item.file).split('\u000C').map { "" to it.ifBlank { null } }.let { it.size to it }
            item.type == Type.Sheet -> Read.sheets(item.file).map { it.name to it.text }.let { it.size to it }
            else -> flow(item.file, item.type).let { doc -> doc.pages to doc.text.split('\u000C').map { "" to it } }
        } } catch (_: IOException) { 0 to emptyList() } catch (_: RuntimeException) { 0 to emptyList() } catch (_: OutOfMemoryError) { 0 to emptyList() }
        index.put(item, count, list); return count
    }
    private fun flow(file: File, type: Type) = when (type) { Type.Word -> Read.word(file); Type.Book -> Read.book(file); else -> Read.text(file) }

    suspend fun scansLeft() = withContext(io) { index.scans().size }
    /** Reads the pages that are only pictures. It can be stopped at any time and goes on later. */
    suspend fun readScans() { for ((path, page) in withContext(io) { index.scans() }) { val file = File(path); if (!file.exists()) continue; val text = phone.read(file, page, null) ?: continue; withContext(io) { index.read(path, page, text) } } }
    /** The words of one page that is a picture. */
    suspend fun readPage(path: String, page: Int): String? { withContext(io) { index.scan(path, page) }?.let { return it }; val text = phone.read(File(path), page, words[path]) ?: return null; withContext(io) { index.read(path, page, text) }; return text }
    /** The words of a PDF file as a text that fits the phone. */
    suspend fun asText(path: String): Doc? = withContext(io) { try { pdf.doc(File(path), words[path], File(path).nameWithoutExtension) { index.scan(path, it) } } catch (_: IOException) { null } }

    suspend fun find(asked: String, where: Where = Where.Everywhere): List<Hit> {
        val word = asked.trim(); if (word.length < 2) return emptyList(); val found = withContext(io) { index.find(word) }.groupBy { it.path }; val month = now().minusDays(30).toInstant().toEpochMilli()
        return items.filter { where != Where.Month || maxOf(it.at, seen[it.path]?.at ?: 0) >= month }.mapNotNull { item ->
            val named = fold(item.name).contains(fold(word)); val all = found[item.path].orEmpty().filter { where != Where.Scans || it.scan }; val first = all.firstOrNull()
            if (where == Where.Names || first == null) return@mapNotNull if (named && where != Where.Scans) Hit(item, "", about(item), 0) else null
            val more = all.sumOf { it.often } - 1; val place = if (item.type == Type.Sheet) "${first.name}, row ${first.row + 1}" else "Page ${first.page}"; Hit(item, first.around, place + (if (more == 1) ", and 1 more place" else if (more > 1) ", and $more more places" else "") + if (first.scan) ", read from the picture" else "", first.page)
        }.sortedByDescending { it.around.isNotEmpty() }
    }

    // What the list says

    private fun day(at: Long): String { val today = now().toLocalDate(); val day = Instant.ofEpochMilli(at).atZone(now().zone).toLocalDate(); return when (ChronoUnit.DAYS.between(day, today)) { 0L -> "today"; 1L -> "yesterday"; in 2L..6L -> day.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)); else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "d MMMM" else "d MMMM yyyy", Locale.ENGLISH)) } }
    fun about(item: Item): String { val it = seen[item.path]; val count = pages[item.path] ?: it?.pages ?: 0; val sheet = item.type == Type.Sheet; return listOf(if (it != null && it.page > 1 && !sheet) "Page ${it.page} of ${it.pages}" else if (count <= 0 || item.type == Type.Text && count == 1) "" else if (count == 1) if (sheet) "1 sheet" else "1 page" else if (sheet) "$count sheets" else "$count pages", day(maxOf(item.at, it?.at ?: 0))).filter { it.isNotEmpty() }.joinToString(", ").replaceFirstChar { it.uppercase() } }
    /** The long one that was not read to its end. */
    val reading: Item? get() = items.filter { item -> seen[item.path]?.let { it.pages >= 10 && it.page in 2 until it.pages } == true }.maxByOrNull { seen[it.path]!!.at }
    fun part(item: Item) = seen[item.path]?.let { it.page.toFloat() / it.pages.coerceAtLeast(1) } ?: 0f

    /** The document is open at this place now. */
    fun at(path: String, spot: Int, page: Int, count: Int) { if (isPaper(path)) return; val old = seen[path]; seen = seen + (path to Seen(now().toInstant().toEpochMilli(), spot, page, count, old?.kept.orEmpty())); sort(items); save() }
    fun keep(path: String, spot: Int) { val old = seen[path] ?: Seen(now().toInstant().toEpochMilli(), spot, 1, 1); seen = seen + (path to old.copy(kept = if (spot in old.kept) old.kept - spot else (old.kept + spot).sorted())); save() }

    // Opening

    fun password(path: String, password: String) { words[path] = password }
    fun password(path: String) = words[path]
    suspend fun open(path: String): Opened = withContext(io) { val file = File(path); val type = Type.of(file.name) ?: Type.Text
        try { if (!file.exists()) Opened.Bad("This document is not there any more") else when (type) { Type.Pdf -> Opened.Pages(pdf.look(file, words[path])); Type.Sheet -> Opened.Sheets(Read.sheets(file)); else -> Opened.Text(flow(file, type)) } } catch (_: Shut) { Opened.Shut } catch (e: IOException) { Opened.Bad(e.message ?: "This document cannot be read") } catch (_: RuntimeException) { Opened.Bad("This document is damaged") } catch (_: OutOfMemoryError) { Opened.Bad("This document is too large for this phone") } }

    // Changing

    private val cache get() = File(folder, "work").apply { mkdirs() }
    private val main get() = File(phone.places().first { it.main }.path, "Documents").apply { mkdirs() }
    private fun free(folder: File, name: String): File { val front = name.substringBeforeLast('.'); val end = name.substringAfterLast('.'); var number = 1; var file = File(folder, name); while (file.exists()) file = File(folder, "$front (${++number}).$end"); return file }
    private class Before(val path: String, val copy: File?)
    private var before: Before? = null
    /** Papers behind the PIN and files that other apps lent are no place to write to. */
    private fun home(path: String): File? = File(path).parentFile?.takeIf { !path.startsWith(folder.path) && phone.writes(path) }
    private suspend fun <T> tried(work: suspend () -> T): T? = try { withContext(io) { one.withLock { work() } } } catch (e: IOException) { phone.say(e.message ?: "This did not work"); null } catch (_: OutOfMemoryError) { phone.say("This document is too large for this phone"); null }

    /** Changes a file in its place. When that is not allowed, there is a changed copy in Documents. Gives the path of the result. */
    private suspend fun change(path: String, work: (File, File) -> Unit): String? = tried {
        val file = File(path); val new = File.createTempFile("new", ".pdf", cache)
        try {
            work(file, new); pdf.look(new, words[path]).let { if (it.pages < 1) throw IOException("This did not work") }; val here = home(path); val to = if (here != null) file else free(main, file.name); before?.copy?.delete(); before = Before(to.path, if (here != null) File.createTempFile("old", ".pdf", cache).also { file.copyTo(it, true) } else null)
            if (here != null) { val beside = File(here, ".${file.name}.new"); try { new.copyTo(beside, true); if (!beside.renameTo(file)) throw IOException("This file cannot be changed") } finally { beside.delete() } } else { new.copyTo(to); words[path]?.let { words[to.path] = it }; phone.say("Saved as a copy in Documents") }
            to.path
        } finally { new.delete() }
    }?.also { done(it) }
    private fun done(path: String) { phone.changed(listOf(path)); changes++; look() }
    /** Brings back what was there before the last change. */
    suspend fun undo() { val old = before ?: return; before = null; tried { if (old.copy != null) { old.copy.copyTo(File(old.path), true); old.copy.delete() } else File(old.path).delete() }; done(old.path) }
    /** Writes a new file next to the old one, or into Documents. */
    private suspend fun make(path: String?, name: String, work: (File) -> Unit): String? = tried { val to = free(path?.let(::home) ?: main, name); try { work(to) } catch (e: IOException) { to.delete(); throw e }; to.path }?.also { done(it) }

    suspend fun arrange(path: String, leaves: List<Leaf>) = change(path) { from, to -> pdf.arrange(from, to, leaves, words[path]) }
    suspend fun mark(path: String, marks: List<Mark>) = change(path) { from, to -> pdf.mark(from, to, marks, words[path]) }
    suspend fun marks(path: String): List<Mark> = withContext(io) { try { pdf.marks(File(path), words[path]) } catch (_: IOException) { emptyList() } }
    suspend fun fields(path: String): List<Blank> = withContext(io) { try { pdf.fields(File(path), words[path]) } catch (_: IOException) { emptyList() } }
    suspend fun words(path: String, page: Int): List<Spot> = withContext(io) { try { pdf.spots(File(path), page, words[path]) } catch (_: IOException) { emptyList() } }
    /** The pages with these words, counted from 0. */
    suspend fun pagesWith(path: String, asked: String): List<Int> { val word = fold(asked.trim()); val text = withContext(io) { try { pdf.text(File(path), words[path]) } catch (_: IOException) { "" } }; return withContext(io) { text.split('\u000C').withIndex().filter { (i, it) -> fold(it.ifBlank { index.scan(path, i).orEmpty() }).replace('\n', ' ').contains(word) }.map { it.index } } }
    suspend fun pictures(path: String, page: Int): List<Spot> = withContext(io) { try { pdf.pictures(File(path), page, words[path]) } catch (_: IOException) { emptyList() } }
    /** The file for the screen, with everything drawn in that Android leaves out. */
    fun shown(path: String): File = pdf.shown(File(path), words[path])
    /** The same for paper: with your own marks in the page. */
    fun forPaper(path: String): File = pdf.shown(File(path), words[path], own = true)
    suspend fun fill(path: String, values: Map<String, String>, stamps: List<Stamp>): String? { val name = File(path).nameWithoutExtension; return make(path, (if (name.endsWith(", filled")) name else "$name, filled") + ".pdf") { pdf.fill(File(path), it, values, stamps, words[path]) }?.also { new -> words[path]?.let { words[new] = it } } }
    suspend fun behind(path: String, more: List<String>) = change(path) { from, to -> pdf.together(listOf(from) + more.map(::File), to) { words[it.path] } }
    suspend fun together(paths: List<String>, name: String) = make(null, name.map { if (it in "/\\:*?\"<>|") '-' else it }.joinToString("").trim().ifEmpty { "Together" } + ".pdf") { to -> pdf.together(paths.map(::File), to) { words[it.path] } }
    private fun pagesName(path: String, some: List<Int>): String { val n = some.sorted().map { it + 1 }; return File(path).nameWithoutExtension + ", " + (if (n.size == 1) "page ${n[0]}" else if (n.size > 5) "${n.size} pages" else "pages " + n.dropLast(1).joinToString() + " and ${n.last()}") + ".pdf" }
    suspend fun takeOut(path: String, some: List<Int>) = make(path, pagesName(path, some)) { pdf.arrange(File(path), it, some.sorted().map { p -> Leaf(p) }, words[path]) }
    suspend fun lock(path: String, password: String) { val old = words[path]; words[path] = password; if (change(path) { from, to -> pdf.lock(from, to, password, old) } == null) { if (old == null) words.remove(path) else words[path] = old } }
    suspend fun unlock(path: String) { val old = words.remove(path) ?: return; if (change(path) { from, to -> pdf.unlock(from, to, old) } == null) words[path] = old }

    private val given get() = File(folder, "share").apply { mkdirs() }
    /** A smaller file and its size. */
    suspend fun smaller(path: String): File? = tried { val to = File(given, File(path).nameWithoutExtension + ", small.pdf"); pdf.smaller(File(path), to, words[path]); to }
    suspend fun keepSmaller(path: String, small: File) = make(path, small.name) { small.copyTo(it, true) }
    suspend fun pagesToShare(path: String, some: List<Int>): File? = tried { val part = File.createTempFile("part", ".pdf", cache); val to = File(given, pagesName(path, some)); try { pdf.arrange(File(path), part, some.sorted().map { Leaf(it) }, words[path]); if (options.clean) pdf.bare(part, to, words[path]) else part.copyTo(to, true) } finally { part.delete() }; to }
    /** What other people get. Without who made it and where, if the person wants that. */
    suspend fun toShare(path: String): File? = tried { val from = File(path); val to = File(given, from.name); if (from.path == to.path) return@tried from; to.delete()
        when { !options.clean -> from.copyTo(to, true); from.extension.lowercase() == "pdf" -> pdf.bare(from, to, words[path]); from.extension.lowercase() in setOf("docx", "docm", "xlsx", "xlsm", "odt", "ods") -> bare(from, to); else -> from.copyTo(to, true) }; to }
    private fun bare(from: File, to: File) { try { ZipFile(from).use { zip -> ZipOutputStream(to.outputStream()).use { out -> for (part in zip.entries()) { if (part.isDirectory) continue; val bytes = zip.getInputStream(part).use { it.readBytes() }; val new = when (part.name) { "docProps/core.xml", "docProps/app.xml", "docProps/custom.xml", "meta.xml" -> bytes.decodeToString().replace(Regex("(<(?!/)[^>]+[^/>]>)[^<]+(?=</)"), "$1").toByteArray(); else -> bytes }
        val entry = ZipEntry(part.name); if (part.method == ZipEntry.STORED) { entry.method = ZipEntry.STORED; entry.size = new.size.toLong(); entry.crc = java.util.zip.CRC32().apply { update(new) }.value }; out.putNextEntry(entry); out.write(new); out.closeEntry() } } } } catch (e: IllegalArgumentException) { throw IOException("This file is damaged", e) } }
    suspend fun delete(path: String) { val file = File(path); if (tried { before?.copy?.delete(); before = Before(path, File.createTempFile("old", ".${file.extension}", cache).also { file.copyTo(it, true) }); if (!file.delete()) { before = null; throw IOException("This file cannot be deleted") } } != null) { seen = seen - path; done(path) } }

    // Papers behind the PIN

    private val open get() = File(folder, "open")
    fun isPaper(path: String) = path.startsWith(open.path)
    private fun card(it: Kept): Card? = try { JSONObject(it.note).run { if (has("sign")) null else Card(it, it.name, optString("folder"), optString("until").ifEmpty { null }?.let(LocalDate::parse), optInt("pages", 1)) } } catch (_: JSONException) { null }
    private val cards get() = locker.all.mapNotNull(::card).sortedBy { it.name.lowercase() }
    fun papers(folder: String) = cards.filter { it.folder == folder }
    fun folders(): Map<String, List<Card>> = cards.filter { it.folder.isNotEmpty() }.groupBy { it.folder }.toSortedMap()
    fun left(until: LocalDate?): String? { val days = ChronoUnit.DAYS.between(now().toLocalDate(), until ?: return null); return when { days < 0 -> "Ran out"; days == 0L -> "Today"; days == 1L -> "Tomorrow"; days <= 60 -> "In $days days"; else -> null } }
    private fun note(folder: String, until: LocalDate?, pages: Int) = JSONObject().put("folder", folder).put("until", until?.toString().orEmpty()).put("pages", pages).toString()
    private fun ends() { ends = cards.mapNotNull { it.until?.toString() }.sorted(); save() }

    /** Pictures and PDF files become one paper. The files themselves stay where they are. */
    suspend fun addPaper(name: String, from: List<File>, folder: String = "", until: LocalDate? = null): Kept? = tried { val one = File.createTempFile("paper", ".pdf", cache); try { pdf.together(from, one) { words[it.path] }; locker.add(name, now().toInstant().toEpochMilli(), note(folder, until, pdf.look(one).pages)) { one.inputStream() } } finally { one.delete() } }?.also { ends() }
    suspend fun changePaper(it: Kept, name: String, folder: String, until: LocalDate?) { val pages = card(it)?.pages ?: 1; tried { locker.change(it, name, note(folder, until, pages)) }; ends() }
    suspend fun removePaper(it: Kept) { tried { locker.remove(it) }; ends() }
    /** Opens one paper for the screen. Locking takes it away again. */
    suspend fun show(it: Kept): File? = tried { val file = File(File(open, it.id).apply { mkdirs() }, it.name.replace('/', '-') + ".pdf"); locker.read(it).use { from -> file.outputStream().use { from.copyTo(it) } }; file }
    /** Deletes everything behind the PIN. */ fun forget() { open.deleteRecursively(); locker.forget(); ends() }
    fun close() { open.deleteRecursively(); locker.close() }

    suspend fun addSign(lines: List<List<Pair<Float, Float>>>) { tried { locker.add("Signature", now().toInstant().toEpochMilli(), JSONObject().put("sign", JSONArray(lines.map { line -> JSONArray(line.flatMap { (x, y) -> listOf(x.toDouble(), y.toDouble()) }) })).toString()) { byteArrayOf().inputStream() } } }
    fun signs(): List<Pair<Kept, List<List<Pair<Float, Float>>>>> = locker.all.mapNotNull { kept -> try { JSONObject(kept.note).optJSONArray("sign")?.let { all -> kept to List(all.length()) { i -> all.getJSONArray(i).run { List(length() / 2) { getDouble(it * 2).toFloat() to getDouble(it * 2 + 1).toFloat() } } } } } catch (_: JSONException) { null } }

    /** What to say this morning, or nothing. It never says which paper. */
    fun morning(): String? {
        if (!options.warn) return null; val today = now().toLocalDate(); for (end in ends.distinct()) { val days = ChronoUnit.DAYS.between(today, LocalDate.parse(end)); val key = if (days in 1..30) end else if (days == 0L) "$end now" else continue; if (!told.add(key)) continue; save(); return "A paper runs out " + if (days == 0L) "today" else if (days == 1L) "tomorrow" else "in $days days" }
        return null
    }
}
