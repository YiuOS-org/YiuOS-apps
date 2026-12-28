package org.yiuos.camera

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.yiuos.shared.Paper
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A page before it goes into a PDF. The corners are on the photo as [turn] shows it. */
data class Leaf(val file: File, val at: Quad, val look: Pages.Look = Pages.Look.Clean, val turn: Int = 0)

class CameraModel(private val scope: CoroutineScope, folder: File, val eye: Eye, val keep: Keep, read: () -> String, private val write: (String) -> Unit, person: (Bitmap) -> FloatArray, private val io: CoroutineDispatcher = Dispatchers.Default) {
    var options by mutableStateOf(Options.from(read())); private set
    var way by mutableStateOf(Way.entries.firstOrNull { options.remember && it.name == options.last } ?: Way.Photo); private set
    var front by mutableStateOf(false); private set; var flash by mutableIntStateOf(0); private set; var wait by mutableIntStateOf(0); private set; var left by mutableIntStateOf(0); private set
    private var chosen by mutableStateOf(Looks.all[0]); var look: Look get() = chosen; set(value) { val again = way == Way.Video && value !== chosen; chosen = value; if (again && tape == null) open() }
    var zoom by mutableFloatStateOf(1f); private set; var light by mutableIntStateOf(0); private set; var hand by mutableStateOf(Hand()); private set
    var taken by mutableIntStateOf(0); private set; var last by mutableStateOf<String?>(null); private set
    /** The shutter is open. */ var taking by mutableStateOf(false); private set; /** Photos that are still being made. */ var making by mutableIntStateOf(0); private set
    var say by mutableStateOf<String?>(null); var tape by mutableStateOf<Tape?>(null); private set; var held by mutableStateOf(false); private set
    var outline by mutableStateOf<Quad?>(null); private set; /** How wide the picture with the outline or the code is, by its height. */ var ratio by mutableFloatStateOf(.75f); private set
    val pages = mutableStateListOf<Leaf>(); /** The page that is being looked at. */ var page by mutableStateOf<Int?>(null); private set; var saving by mutableStateOf(false); private set; var paper by mutableStateOf<String?>(null)
    var code by mutableStateOf<Meaning?>(null); private set; var spots by mutableStateOf<List<Pair<Float, Float>>>(emptyList()); private set; val reading get() = way == Way.Code && code != null
    var sweeping by mutableStateOf(false); private set; var part by mutableFloatStateOf(0f); private set; var drift by mutableFloatStateOf(0f); private set; var fast by mutableStateOf(false); private set
    var frames by mutableIntStateOf(0); private set; /** Seconds between two pictures of a time lapse. */ var every by mutableIntStateOf(2); private set; val lapsing get() = reel != null
    var asked by mutableStateOf<Asked?>(null); var proof by mutableStateOf<File?>(null); private set
    /** The front has no flash, so the screen lights up. */ var glow by mutableStateOf(false); private set
    /** What the activity knows. */ var where: () -> Pair<Double, Double>? = { null }; var sound = false; var screen = 9 / 19f; var phone = "YiuOS"; var secret = false; var snap: () -> Unit = {}; var onFilm: (String) -> Unit = {}

    private val fresh = File(folder, "new"); private val sheets = File(folder, "pages"); private val develop = Develop(person); private val one = Mutex(); private var counting: Job? = null; private var gone: Job? = null; private var sweep: Sweep? = null; private var reel by mutableStateOf<Reel?>(null); private var open = false; private var rescued = false; private var tool = 0L
    /** A stranger with the locked phone sees only what they took themselves. */ val shown get() = last.takeIf { !secret || taken > 0 }
    fun lost(link: String) { if (last == link) last = null }
    val busy get() = tape != null || sweeping || lapsing || left > 0
    val ways get() = listOf(Way.Night, Way.Portrait, Way.Photo, Way.Video).let { all -> Way.entries.firstOrNull { it.name == options.first }?.let { all + it } ?: all }
    val zooms: List<Float> get() { val can = eye.can.zoom; return (listOfNotNull(can.start.takeIf { it < .95f }) + listOf(1f, 2f, 5f)).filter { it in can } }
    val film get() = way == Way.Video || way == Way.Slow

    fun start() { open = true; taken = 0; again(); open(); scope.launch { if (last == null) last = keep.last(); if (!rescued) { rescued = true; rescue() } } }
    /** The app goes away, so what runs is finished. */
    fun stop() { open = false; counting?.cancel(); left = 0; tape?.stop(); if (sweeping) endSweep(); if (lapsing) endLapse(); eye.close() }
    private fun open() { if (!open) return; eye.open(Setup(way, front, if (asked?.small == true) options.copy(size = 720) else options, chosen.takeIf { way == Way.Video && !it.plain })); zoom = 1f; light = 0; eye.flash(if (still) flash else 0); if (way == Way.Video) eye.torch(flash > 0); watch() }
    private val still get() = way == Way.Photo || way == Way.Portrait || way == Way.Pro || way == Way.Document
    fun reopen() = open()

    fun pick(way: Way) { if (busy || way == this.way) return; if (this.way == Way.Pro) hand = Hand(); this.way = way; code = null; spots = emptyList(); outline = null; page = null; if (way == Way.Video && flash == 1) flash = 0; set(options.copy(last = way.name)); open() }
    fun set(new: Options) { val old = options; if (new == old) return; options = new; write(new.text()); if (new.copy(last = old.last, first = old.first, place = old.place, keys = old.keys, lines = old.lines, level = old.level, remember = old.remember, sound = old.sound, stamp = old.stamp, mirror = old.mirror, hdr = old.hdr, card = old.card) != old) open(); if (!new.codes && way == Way.Photo) code = null }
    fun first(way: Way) = set(options.copy(first = if (options.first == way.name) "" else way.name))
    fun flip() { if (busy || !eye.can.sides) return; front = !front; open() }
    fun nextFlash() { if (way == Way.Video) { flash = if (flash > 0) 0 else 2; eye.torch(flash > 0) } else { flash = (flash + 1) % 3; eye.flash(flash) } }
    fun nextWait() { wait = when (wait) { 0 -> 3; 3 -> 10; else -> 0 } }
    fun zoom(x: Float) { zoom = x.coerceIn(eye.can.zoom); eye.zoom(zoom) }
    fun focus(x: Float, y: Float) { light = 0; eye.light(0); eye.focus(x, y) }
    fun light(steps: Int) { light = steps.coerceIn(eye.can.light); eye.light(light) }
    fun hand(new: Hand) { hand = new; eye.hand(new) }
    fun every(seconds: Int) { every = seconds }
    /** A volume button. False when it should change the loudness. */
    fun key(up: Boolean): Boolean { when (options.keys) { Keys.Shoot -> press(); Keys.Zoom -> zoom(zoom * if (up) 1.18f else 1 / 1.18f); Keys.Sound -> return false }; return true }

    /** The large button. */
    fun press() {
        when {
            left > 0 -> { counting?.cancel(); left = 0 }
            tape != null -> tape?.stop()
            sweeping -> endSweep()
            lapsing -> endLapse()
            !eye.ready || taking || proof != null || way == Way.Code -> Unit
            film -> record()
            way == Way.Panorama -> startSweep()
            way == Way.Lapse -> startLapse()
            wait > 0 -> { left = wait; counting = scope.launch { while (left > 1) { delay(1000); left-- }; delay(1000); left = 0; take() } }
            else -> scope.launch { take() }
        }
    }
    /** A photo while a video is recorded. */ fun photo() { if (!taking) scope.launch { take() } }

    private fun name(at: Long): String { var n = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date(at)); if (n == lastName) { again++; n += "_$again" } else { lastName = n; again = 1 }; return n }
    private var lastName = ""; private var again = 1
    private fun now(at: Long) = Take(if (tape != null) Way.Photo else way, options, chosen, front, at, if (options.place) where() else null, screen, phone)

    private suspend fun take() {
        if (taking || making > 3) return; taking = true; val at = System.currentTimeMillis(); val take = now(at); val folder = File(fresh, "$at ${name(at)}"); val raw = options.raw && eye.can.raw && (take.way == Way.Photo || take.way == Way.Pro) && tape == null && asked == null
        val parts = ArrayList<File>(); val lamp = front && flash == 2 && !eye.can.flash && still
        try { withContext(io) { folder.mkdirs() }; if (lamp) { glow = true; delay(450) }; snap()
            for (i in 0 until if (take.way == Way.Night) 6 else 1) { val file = File(folder, "$i.jpg"); if (eye.shoot(file, if (raw) File(folder, "raw.dng") else null)) parts += file else if (i == 0) break } } finally { glow = false; taking = false }
        if (parts.isEmpty()) { folder.deleteRecursively(); say = "The camera gave no photo. Try again"; return }
        if (way == Way.Document && tape == null) return leaf(folder, parts[0])
        making++; try { one.withLock { finish(folder, parts, take) } } finally { making-- }
    }
    private suspend fun finish(folder: File, parts: List<File>, take: Take) {
        val name = "IMG_" + folder.name.substringAfter(' ')
        try {
            val (file, told) = withContext(io) { develop.make(parts, take, File(folder, "done.jpg")) }; if (told != null) say = told
            if (asked != null) { proof = file; return }
            last = keep.photo(file, "$name.jpg", "image/jpeg", take.at, take.options.card && keep.card); taken++
            File(folder, "raw.dng").takeIf { it.length() > 0 }?.let { keep.photo(it, "$name.dng", "image/x-adobe-dng", take.at, take.options.card && keep.card) }; folder.deleteRecursively()
        } catch (e: IOException) { say = e.message ?: "The photo cannot be saved" } catch (e: RuntimeException) { say = "The photo cannot be made better. It is saved as it was"; try { last = keep.photo(parts[0], "$name.jpg", "image/jpeg", take.at, false); taken++; folder.deleteRecursively() } catch (_: IOException) { } }
    }
    /** What was not saved, because the phone was full or the app was closed, is saved now as the camera took it. */
    private suspend fun rescue() { for (folder in fresh.listFiles().orEmpty().sortedBy { it.name }) { val file = File(folder, "0.jpg"); if (making > 0 || taking) return; try { if (file.length() > 0) { last = keep.photo(file, "IMG_${folder.name.substringAfter(' ')}.jpg", "image/jpeg", folder.name.substringBefore(' ').toLongOrNull() ?: file.lastModified(), false) }; folder.deleteRecursively() } catch (_: IOException) { return } } }
    fun again() { proof?.parentFile?.deleteRecursively(); proof = null }

    private fun record() { held = false; val at = System.currentTimeMillis(); tape = eye.record("VID_${name(at)}", options.copy(card = options.card && keep.card), sound && way == Way.Video, if (options.place) where() else null, asked) { link, trouble -> tape = null; held = false; if (trouble != null) say = trouble; if (link != null) { taken++; if (asked != null) onFilm(link) else last = link } }; if (tape == null) say = "The camera cannot record now" else snap() }
    fun hold() { val tape = tape ?: return; held = !held; if (held) tape.pause() else tape.resume() }

    private fun watch() = when (way) {
        Way.Photo -> if (options.codes && !busy) eye.watch(350, ::look) else eye.watch(0, null)
        Way.Code -> eye.watch(120, ::look)
        Way.Document -> eye.watch(250) { frame -> val found = Pages.find(frame.grey(400)); val ratio = frame.ratio; scope.launch { if (way == Way.Document) { outline = found; this@CameraModel.ratio = ratio } } }
        else -> eye.watch(0, null)
    }
    private fun look(frame: Frame) { val seen = Codes.find(frame.light, frame.w, frame.h, frame.step) ?: return; val points = seen.points.map { frame.upright(it.first, it.second) }; val meaning = Codes.understand(seen.text); val ratio = frame.ratio
        scope.launch { if (way == Way.Code) { if (code == null) { code = meaning; spots = points; this@CameraModel.ratio = ratio; shake() } } else if (way == Way.Photo && options.codes) { code = meaning; gone?.cancel(); gone = launch { delay(4000); if (way == Way.Photo) code = null } } } }
    /** Shows a code that was seen before. */ fun read(meaning: Meaning) { if (way == Way.Code) code = meaning }
    /** One small picture of what is seen, to show the filters with. */
    fun sample(got: (Bitmap) -> Unit) { var once = false; eye.watch(0) { frame -> if (!once) { once = true; val whole = frame.picture(); val small = Bitmap.createScaledBitmap(whole, 120, 120 * whole.height / whole.width, true); scope.launch { got(small); watch() } } } }
    /** A little shake, so that nobody has to look for it. */ var shake: () -> Unit = {}
    fun closeCode() { code = null; spots = emptyList() }

    // Panorama
    private fun startSweep() { sweep = null; part = 0f; drift = 0f; fast = false; sweeping = true; snap(); eye.watch(110) { frame -> var now = sweep; val whole = frame.picture(); val picture = if (whole.width > 900) Bitmap.createScaledBitmap(whole, 900, whole.height * 900 / whole.width, true) else whole; if (now == null) { now = Sweep(picture.width, picture.height); sweep = now }
        if (!now.full) { val good = now.add(picture); val (p, d, full) = Triple(now.part, now.drift, now.full); scope.launch { if (sweeping) { fast = !good; part = p; drift = d; if (full) endSweep() } } } } }
    private fun endSweep() { if (!sweeping) return; sweeping = false; watch(); val done = sweep; sweep = null; val at = System.currentTimeMillis(); val take = now(at); making++; scope.launch { try { val wide = withContext(io) { done?.finish() }; if (wide == null) say = "Turn slowly to one side while it takes the panorama" else { val folder = File(fresh, "$at ${name(at)}"); folder.mkdirs(); val file = File(folder, "0.jpg"); withContext(io) { Develop.write(Looks.paint(wide, take.look), file); develop.tag(file, take) }; last = keep.photo(file, "PANO_${folder.name.substringAfter(' ')}.jpg", "image/jpeg", at, options.card && keep.card); taken++; folder.deleteRecursively() } } catch (e: IOException) { say = e.message } finally { making-- } } }

    // Time lapse
    private fun startLapse() { val new = keep.reel("LAPSE_${name(System.currentTimeMillis())}", options.card && keep.card); if (new == null) { say = "This phone cannot make a time lapse"; return }; reel = new; frames = 0; snap(); eye.watch(every * 1000L) { frame -> new.add(frame.picture()); scope.launch { if (reel === new) frames++ } } }
    private fun endLapse() { val done = reel ?: return; reel = null; watch(); making++; scope.launch { try { val link = withContext(io) { done.finish() }; if (link == null) say = "That was too short for a time lapse" else { last = link; taken++ } } catch (e: IOException) { say = e.message } finally { making-- } } }

    // Documents
    private suspend fun leaf(folder: File, photo: File) { val file = File(sheets, "${++tool} ${folder.name}.jpg"); val at = withContext(io) { sheets.mkdirs(); photo.renameTo(file); folder.deleteRecursively(); Pages.find(Develop.read(file, 900)) } ?: Quad.WHOLE; pages += Leaf(file, at, pages.lastOrNull()?.look ?: Pages.Look.Clean); page = pages.lastIndex }
    fun change(leaf: Leaf) { page?.let { if (it in pages.indices) pages[it] = leaf } }
    fun turnPage() { page?.let { val leaf = pages[it]; pages[it] = leaf.copy(at = leaf.at.turned(), turn = (leaf.turn + 1) % 4) } }
    fun show(index: Int) { if (index in pages.indices) page = index }
    /** Back to the camera, for one more. */ fun nextPage() { page = null }
    fun dropPage() { val at = page ?: return; pages.removeAt(at).file.delete(); page = if (pages.isEmpty()) null else minOf(at, pages.lastIndex) }
    fun dropPages() { for (leaf in pages) leaf.file.delete(); pages.clear(); page = null }
    fun savePages() { if (saving || pages.isEmpty()) return; saving = true; val all = pages.toList(); scope.launch { try {
        val at = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.ROOT).format(Date()); val link = withContext(io) { val made = all.map { leaf -> val whole = photo(leaf, 3800); val page = Pages.look(Pages.straight(whole, leaf.at), leaf.look); Triple(ByteArrayOutputStream().also { page.compress(Bitmap.CompressFormat.JPEG, 84, it) }.toByteArray(), page.width, page.height) }
            keep.paper("Document $at.pdf") { out -> Paper(out).use { paper -> for ((bytes, w, h) in made) paper.add(bytes, w, h, full = true) } } }
        dropPages(); paper = link } catch (e: IOException) { say = e.message } catch (_: OutOfMemoryError) { say = "The phone has too little memory for so many pages" } finally { saving = false } } }
    /** The photo of a page, turned as it is shown. */
    fun photo(leaf: Leaf, long: Int): Bitmap { val photo = Develop.read(leaf.file, long); return if (leaf.turn == 0) photo else Bitmap.createBitmap(photo, 0, 0, photo.width, photo.height, android.graphics.Matrix().apply { setRotate(leaf.turn * 90f) }, true) }
}
