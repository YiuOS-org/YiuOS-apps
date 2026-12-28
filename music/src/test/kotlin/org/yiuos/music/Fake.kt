package org.yiuos.music

import androidx.compose.ui.graphics.ImageBitmap

/** A player without sound. */
class FakeDeck : Deck {
    override var at = 0L; override var on = false; var songs = emptyList<Song>(); var place = 0; var volume = 1f; var speed = 1f; var repeat = Repeat.Off; var options = Options(); var stops = false; var gain = 0f; override var listener: DeckListener? = null; val done = mutableListOf<String>()
    override fun load(songs: List<Song>, at: Int, from: Long, play: Boolean) { this.songs = songs; place = at; this.at = from; on = play; done += "load ${songs.map { it.id }} $at $from $play"; listener?.playing(play) }
    override fun change(songs: List<Song>, at: Int) { assert(this.songs[place].id == songs[at].id); this.songs = songs; place = at; done += "change ${songs.map { it.id }} $at" }
    override fun play() { on = true; listener?.playing(true) }; override fun pause() { on = false; listener?.playing(false) }
    override fun seek(to: Long) { at = to }; override fun go(place: Int, from: Long) { this.place = place; at = from }
    override fun sound(options: Options) { this.options = options }; override fun speed(times: Float) { speed = times }; override fun repeat(how: Repeat) { repeat = how }; override fun volume(part: Float) { volume = part }; override fun gain(db: Float) { gain = db }; override fun stopAfterThis(yes: Boolean) { stops = yes }
    /** The song ends by itself. */ fun end() { if (stops) { pause(); return }; if (repeat == Repeat.One) { at = 0; listener?.moved(place); return }; if (place + 1 in songs.indices) { place++; at = 0; listener?.moved(place) } else if (repeat == Repeat.All) { place = 0; at = 0; listener?.moved(0) } else { on = false; listener?.playing(false); listener?.ended() } }
}
class FakeShelf(var all: List<Song>) : Shelf {
    val words = mutableMapOf<Long, String>(); val measures = mutableMapOf<Long, Measure>(); val gone = mutableListOf<Long>(); var pictures: (Song) -> ImageBitmap? = { null }
    override suspend fun songs() = all; override suspend fun words(song: Song) = words[song.id]; override suspend fun measure(song: Song) = measures[song.id]; override suspend fun cover(song: Song, big: Boolean) = pictures(song); override suspend fun keepWords(song: Song, text: String) { words[song.id] = text }; override suspend fun keepPicture(link: String) = "kept"
}
