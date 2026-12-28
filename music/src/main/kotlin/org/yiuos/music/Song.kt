package org.yiuos.music

import org.yiuos.shared.plain
import java.text.Collator
import java.util.Locale

data class Song(val id: Long, val name: String, val artist: String, val album: String, val year: Int, val track: Int, val ms: Long, val folder: String, val added: Long, val link: String, val file: String, val picture: String? = null, /** The names inside the file, before they were changed here. */ val was: String = "$name|$artist") {
    /** What a song is called in lists. The number Android gives can change, the file seldom does. */ val key get() = "$folder/$file"
    /** Finds a song again that was moved. */ val sign get() = "$was|${ms / 1000}"
}
class Album(val name: String, val artist: String, val songs: List<Song>) { val ms = songs.sumOf { it.ms }; val year = songs.maxOf { it.year }; val key = songs.first().let { "$name|${it.folder}" } }
class Group(val name: String, val songs: List<Song>)
enum class Order { Newest, Name, Artist }

object Songs {
    private val names: Collator = Collator.getInstance(Locale.ROOT).apply { strength = Collator.SECONDARY }; private val byName = Comparator<String> { a, b -> names.compare(a, b) }
    fun sort(songs: List<Song>, order: Order) = when (order) { Order.Newest -> songs.sortedByDescending { it.added }; Order.Name -> songs.sortedWith(compareBy(byName) { it.name }); Order.Artist -> songs.sortedWith(compareBy<Song, String>(byName) { it.artist }.thenBy(byName) { it.album }.thenBy { it.track }.thenBy(byName) { it.name }) }
    fun keep(songs: List<Song>, options: Options) = songs.filter { (!options.noShort || it.ms >= 30_000) && it.folder !in options.without }
    /** Every word that was typed must be there, accents or not. A line of the song's words finds it too. */
    fun find(songs: List<Song>, typed: String, words: Map<Long, String> = emptyMap()): List<Song> {
        val parts = plain(typed).split(' ').filter { it.isNotBlank() }; if (parts.isEmpty()) return emptyList(); val line = parts.joinToString(" ")
        val good = songs.filter { s -> val text = plain("${s.name} ${s.artist} ${s.album}"); parts.all { it in text } }; val also = if (line.length < 4) emptyList() else songs.filter { s -> s !in good && words[s.id]?.let { line in plain(it) } == true }; return good.sortedBy { !plain(it.name).startsWith(line) } + also
    }
    fun albums(songs: List<Song>) = songs.filter { it.album.isNotBlank() }.groupBy { plain(it.album) to it.folder.takeIf { f -> f !in LOOSE } }.values.map { all -> val artists = all.map { it.artist }.distinct(); Album(all[0].album, artists.singleOrNull() ?: "Several artists", all.sortedWith(compareBy<Song> { it.track }.thenBy(byName) { it.name })) }.sortedWith(compareBy(byName) { it.name })
    /** Songs of many albums lie together here. */ private val LOOSE = setOf("Music", "Download", "Downloads", "")
    fun artists(songs: List<Song>) = songs.groupBy { plain(it.artist) }.values.map { Group(it[0].artist, sort(it, Order.Artist)) }.sortedWith(compareBy(byName) { it.name })
    fun folders(songs: List<Song>) = songs.groupBy { it.folder }.map { Group(it.key.ifEmpty { "Phone" }, sort(it.value, Order.Name)) }.sortedWith(compareBy(byName) { it.name })
}

fun clock(ms: Long): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(Locale.ROOT, s / 60, s % 60) }
fun long(ms: Long): String { val m = maxOf(1, (ms + 30_000) / 60_000); val h = m / 60; val r = m % 60; fun many(n: Long, one: String) = "$n $one${if (n == 1L) "" else "s"}"
            return if (h == 0L) many(m, "minute") else many(h, "hour") + if (r > 0) " " + many(r, "minute") else "" }
fun count(n: Int) = if (n == 1) "1 song" else "$n songs"
