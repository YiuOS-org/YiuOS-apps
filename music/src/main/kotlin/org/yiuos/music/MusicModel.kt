package org.yiuos.music

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** The machine that plays. */
interface Deck {
    val at: Long; val on: Boolean; var listener: DeckListener?
    fun load(songs: List<Song>, at: Int, from: Long, play: Boolean)
    /** Other songs around the one that plays, which does not stop. */ fun change(songs: List<Song>, at: Int)
    fun play(); fun pause(); fun seek(to: Long); fun go(place: Int, from: Long); fun sound(options: Options); fun speed(times: Float); fun repeat(how: Repeat); fun volume(part: Float); fun gain(db: Float); fun stopAfterThis(yes: Boolean)
}
interface DeckListener { fun playing(on: Boolean); fun moved(place: Int); fun ended(); fun failed() }
/** How much louder a song should be, and how long it is silent at its ends. */ class Measure(val gain: Float, val start: Long, val end: Long)
/** Where the songs are. */
interface Shelf { suspend fun songs(): List<Song>; suspend fun words(song: Song): String?; suspend fun measure(song: Song): Measure?; suspend fun cover(song: Song, big: Boolean): ImageBitmap?; suspend fun keepWords(song: Song, text: String); suspend fun keepPicture(link: String): String? }

class MusicModel(private val scope: CoroutineScope, private val io: CoroutineDispatcher, val deck: Deck, val shelf: Shelf, private val old: (String) -> String, private val keep: (String, String) -> Unit, private val time: () -> Long) : DeckListener {
    var options by mutableStateOf(Options.read(old("options"))); private set
    var book by mutableStateOf(Book.read(old("book"))); private set
    private var raw by mutableStateOf<List<Song>?>(null); private var guest by mutableStateOf<Song?>(null); private var queue by mutableStateOf(Queue())
    var from by mutableStateOf(""); private set; var on by mutableStateOf(false); private set; var at by mutableLongStateOf(0L); private set; var nap by mutableStateOf<Nap?>(null); private set
    var words by mutableStateOf<List<Line>?>(null); private set; var line by mutableStateOf(-1); private set; var say by mutableStateOf<String?>(null); var undo by mutableStateOf<Pair<String, Book>?>(null); private set
    val ready get() = raw != null
    val songs by derivedStateOf { Songs.sort(Songs.keep(book.dress(raw.orEmpty()), options), options.order) }
    private val named by derivedStateOf { (book.dress(raw.orEmpty()) + listOfNotNull(guest)).associateBy { it.key } }
    val albums by derivedStateOf { Songs.albums(songs) }; val artists by derivedStateOf { Songs.artists(songs) }; val folders by derivedStateOf { Songs.folders(songs) }; val allFolders by derivedStateOf { Songs.folders(raw.orEmpty()) }
    val favourites by derivedStateOf { book.favourites(songs) }; val lately by derivedStateOf { book.lately(songs) }; val most by derivedStateOf { book.most(songs) }; val fresh by derivedStateOf { Songs.sort(songs, Order.Newest).take(50) }
    val now by derivedStateOf { queue.now?.let(named::get) }; val after by derivedStateOf { queue.after.mapNotNull(named::get) }; val mixed get() = queue.mixed; val liked get() = now?.let(book::liked) == true
    /** Audio books and long mixes. */ val longSong get() = (now?.ms ?: 0) >= 15 * 60_000
    private var heard = 0L; private var counted = false; private var broken = 0; private var measure: Measure? = null; private var lookup: Job? = null; var gathered by mutableStateOf(mapOf<Long, String>()); private set; fun clock() = time()

    init { deck.listener = this }

    // The songs
    fun load() { scope.launch {
        val new = withContext(io) { shelf.songs() }; val first = raw == null; raw = new
        if (first) { val o = try { JSONObject(old("now")) } catch (_: JSONException) { null }; if (o != null && queue.all.isEmpty()) { queue = Queue.read(o.optString("queue")).only(named.keys); from = o.optString("from"); val s = now; if (s != null) { at = o.optLong("at").takeIf { o.optString("key") == s.key && it < s.ms } ?: 0; deck.load(queue.all.mapNotNull(named::get), queue.at, at, false); entered(false) } }; tell() }
        else { val new = queue.only(named.keys); if (new != queue) { val same = new.now == queue.now; queue = new; if (new.now == null) { deck.load(emptyList(), 0, 0, false); at = 0; words = null } else if (same) deck.change(line(), new.at) else { deck.load(line(), new.at, 0, on); entered() }; write() } }
    } }
    private fun line() = queue.all.mapNotNull(named::get)
    private fun tell() { deck.sound(options); deck.speed(options.speed); deck.repeat(options.repeat) }
    fun set(change: (Options) -> Options) { val was = options; options = change(was); keep("options", options.write()); if (options.bands != was.bands || options.mono != was.mono || options.stopOut != was.stopOut) deck.sound(options); if (options.speed != was.speed) deck.speed(options.speed); if (options.repeat != was.repeat) deck.repeat(options.repeat); if (options.same != was.same || options.noSilence != was.noSilence) look(false); if (options.fade != was.fade) quiet() }
    private fun edit(change: (Book) -> Book) { book = change(book); keep("book", book.write()) }
    private fun write() = keep("now", JSONObject().put("queue", queue.write()).put("from", from).put("at", at).put("key", queue.now ?: "").toString())
    fun find(typed: String) = Songs.find(songs, typed, gathered)
    /** Reads the words of all songs once, so that search knows them. */
    fun gather() { if (lookup?.isActive == true) return; lookup = scope.launch { val all = raw.orEmpty(); val had = gathered; val new = HashMap(had); withContext(io) { for (s in all) if (s.id !in had) shelf.words(s)?.let { w -> new[s.id] = Words.read(w).joinToString("\n") { it.text } } }; gathered = new } }

    // Playing
    fun play(list: List<Song>, place: Int, from: String) { if (list.isEmpty()) return; leave(); this.from = from; queue = Queue.of(list.map { it.key }, place); begin(true) }
    fun mixAll(list: List<Song>, from: String) { if (list.isEmpty()) return; leave(); this.from = from; queue = Queue.of(list.map { it.key }, list.indices.random()).mix(); begin(true) }
    fun playFile(song: Song) { leave(); guest = song; from = "another app"; queue = Queue(listOf(song.key)); begin(true) }
    private fun begin(play: Boolean) { val start = place(); at = start; deck.load(line(), queue.at, start, play); entered() }
    private fun place() = now?.let { s -> if (options.remember && longSong) book.places[s.key] else null } ?: 0L
    fun flip() { if (now == null) { if (songs.isNotEmpty()) play(songs, 0, "Songs") } else if (deck.on) pause() else deck.play() }
    fun pause() { deck.pause() }
    fun next() { val to = queue.step(1, if (options.repeat == Repeat.One) Repeat.All else options.repeat); if (to == null) { deck.pause(); deck.seek(0); at = 0 } else go(to) }
    fun before() { if (deck.at > 4000) { deck.seek(0); at = 0; line = -1 } else goBack() }
    fun goBack() { val to = queue.step(-1, options.repeat); if (to == null) { deck.seek(0); at = 0 } else go(to) }
    private fun go(to: Queue) { leave(); queue = to; val start = place(); at = start; deck.go(to.at, start); entered() }
    /** One of the songs that come after this one. */ fun goTo(after: Int) { go(queue.copy(at = queue.at + 1 + after)); if (!deck.on) deck.play() }
    fun seek(to: Long) { deck.seek(to); at = to; line = words?.let { Words.now(it, to) } ?: -1; write() }
    fun jump(way: Int) { val end = now?.ms ?: return; seek((deck.at + way * options.jump * 1000L).coerceIn(0, maxOf(0, end - 1000))) }
    fun mix() { if (now == null) return; queue = if (queue.mixed) queue.unmix() else queue.mix(); deck.change(line(), queue.at); write() }
    fun repeat() = set { it.copy(repeat = Repeat.entries[(it.repeat.ordinal + 1) % 3]) }
    fun faster() = set { val all = listOf(1f, 1.25f, 1.5f, 2f, .75f); it.copy(speed = all[(all.indexOf(it.speed) + 1) % all.size]) }
    private fun change(new: Queue) { queue = new; deck.change(line(), new.at); write() }
    fun playNext(list: List<Song>) { if (now == null) { queue = Queue.of(list.map { it.key }); from = "Next up"; begin(false) } else { change(queue.next(list.map { it.key })); say = "Plays next" } }
    fun playLast(list: List<Song>) { if (now == null) playNext(list) else { change(queue.last(list.map { it.key })); say = "Plays at the end" } }
    fun sooner(after: Int) = change(queue.sooner(queue.at + 1 + after)); fun takeOut(after: Int) = change(queue.without(queue.at + 1 + after)); fun moveAfter(from: Int, to: Int) = change(queue.move(queue.at + 1 + from, queue.at + 1 + to))
    /** The button of the earphones, pressed so many times. */
    fun press(times: Int) { if (times <= 1) return flip(); when (if (times == 2) options.twice else options.thrice) { Press.Next -> { next(); if (!deck.on && now != null) deck.play() }; Press.Before -> before(); Press.Favourite -> now?.let(::like); Press.Shuffle -> mix() } }

    /** Remembers where a long song was left. */
    private fun leave() { val s = now ?: return; if (!options.remember || !longSong) return; val t = deck.at; val good = t in 10_000..(s.ms - 30_000); if (good || s.key in book.places) edit { b -> b.copy(places = if (good) b.places + (s.key to t) else b.places - s.key) } }
    private fun entered(count: Boolean = true) { if (count) { heard = 0; counted = false }; line = -1; words = null; measure = null; look(count); quiet(); write(); val s = now ?: return; scope.launch { val text = withContext(io) { shelf.words(s) }; if (now?.key == s.key) { words = Words.read(text.orEmpty()); line = Words.now(words!!, deck.at) } } }
    private fun look(start: Boolean) { val s = now ?: return; if (!options.same && !options.noSilence) { measure = null; return deck.gain(0f) }; deck.gain(0f); scope.launch { val found = withContext(io) { shelf.measure(s) }; if (now?.key != s.key) return@launch; measure = found; deck.gain(if (options.same) found?.gain ?: 0f else 0f); if (start && options.noSilence && found != null && found.start > 300 && deck.at < found.start) { deck.seek(found.start); at = found.start }; queue.step(1, options.repeat)?.now?.let(named::get)?.let { n -> withContext(io) { shelf.measure(n) } } } }
    override fun playing(on: Boolean) { this.on = on; at = deck.at; if (on) { broken = 0; if (nap?.due(time()) == true) noSleep(); quiet() } else { leave(); write(); if (nap?.let { it.finish && it.due(time()) } == true) noSleep() } }
    override fun moved(place: Int) { if (place !in queue.all.indices) return; queue = queue.copy(at = place); val start = place(); if (start > 0) deck.seek(start); at = start; entered() }
    override fun ended() { at = 0; deck.go(queue.at, 0); noSleep() }
    override fun failed() { val s = now; if (s != null) say = "${s.name} cannot be played"; if (++broken > minOf(5, queue.all.size) || queue.step(1, options.repeat) == null) { deck.pause(); return }; val n = broken; next(); if (!deck.on) deck.play(); broken = n }

    /** Called while it plays. [ms] have passed. */
    fun tick(ms: Long) {
        val s = now ?: return; at = deck.at; if (!deck.on) return; words?.let { line = Words.now(it, at) }
        heard += ms; if (!counted && heard >= minOf(30_000, s.ms / 2)) { counted = true; edit { it.played(s, time()) } }
        measure?.let { if (options.noSilence && it.end > 300 && at >= s.ms - it.end && options.repeat != Repeat.One && queue.step(1, options.repeat) != null) return next() }
        nap?.let { n -> if (n.over(time())) { deck.pause(); noSleep(); return }; if (n.finish && n.due(time())) deck.stopAfterThis(true) }; quiet()
    }
    private fun level(): Float { val s = now ?: return 1f; return Fade.level(deck.at, s.ms, options.fade) * (nap?.level(time(), s.ms - deck.at) ?: 1f) }
    private fun quiet() = deck.volume(level())
    /** How long to wait for the next tick: short only while the sound or the words change. */ fun pace(): Long = if (level() < 1f || options.fade && (now?.ms ?: 0) - deck.at < Fade.LONG + 500) 80 else 250

    // Sleep
    fun sleep() { nap = Nap(time() + options.nap * 60_000L, options.finish, options.pick) }
    fun noSleep() { nap = null; deck.stopAfterThis(false); quiet() }
    fun held() { val was = nap ?: return; val new = was.held(time()); if (new != was) { nap = new; deck.stopAfterThis(false) } }

    // Sound
    fun band(which: Int, value: Int) = set { it.copy(bands = it.bands.toMutableList().apply { this[which] = value }) }
    fun sound(set: Sound) = set { it.copy(bands = set.bands.toList()) }

    // Lists and names
    fun like(song: Song) = edit { it.like(song) }
    fun inList(name: String) = book.songs(name, songs)
    fun make(name: String, list: List<Song>): String { val free = book.free(name); edit { it.make(free, list) }; return free }
    fun addTo(name: String, list: List<Song>) { val was = book.lists.firstOrNull { it.name == name }?.songs?.size ?: 0; edit { it.add(name, list) }; val new = (book.lists.firstOrNull { it.name == name }?.songs?.size ?: 0) - was; say = if (new == 0) "Already in $name" else "${count(new)} added" }
    fun takeFrom(name: String, song: Song) = edit { it.take(name, song) }; fun moveIn(name: String, from: Int, to: Int) = edit { it.move(name, from, to) }
    fun rename(name: String, new: String): String { val free = if (new.trim() == name) name else book.free(new); edit { it.rename(name, free) }; return free }
    fun dropList(name: String) { undo = "$name is deleted" to book; edit { it.drop(name) } }; fun undoIt() { val was = undo?.second ?: return; undo = null; edit { was } }; fun forgetUndo() { undo = null }
    fun keepQueue(name: String) = make(name, listOfNotNull(now).let { queue.all.mapNotNull(named::get) })
    fun bringList(name: String, text: String) { val (found, lost) = M3u.read(text, songs); if (found.isEmpty()) say = "None of these songs are on this phone" else { make(name, found); say = count(found.size) + if (lost > 0) ", $lost not on this phone" else "" } }
    fun name(song: Song, name: String, artist: String, album: String, picture: String? = null) { edit { b -> val r = Ref(song); b.name(song, name, artist, album, picture ?: b.names.firstOrNull { it.song.same(r) }?.picture) }; if (now != null) deck.change(line(), queue.at) }
    fun nameAlbum(album: Album, name: String, artist: String, picture: String? = null) { for (s in album.songs) name(s, s.name, if (artist.isBlank() || artist == album.artist) s.artist else artist, name, picture) }
    fun bringWords(text: String) { val s = now ?: return; scope.launch { withContext(io) { shelf.keepWords(s, text) }; if (now?.key == s.key) { words = Words.read(text); line = Words.now(words!!, deck.at) } } }
}
