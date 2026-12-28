package org.yiuos.music

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.yiuos.shared.plain
import java.net.URLDecoder

/** A song as it is written in a list: where it lies, and what finds it again when it was moved. */
data class Ref(val key: String, val sign: String) { constructor(song: Song) : this(song.key, song.sign); fun same(o: Ref) = key == o.key || sign == o.sign }
data class Mine(val name: String, val songs: List<Ref>)
data class Plays(val song: Ref, val times: Int, val last: Long)
data class Names(val song: Ref, val name: String, val artist: String, val album: String, val picture: String? = null)

/** What the owner did with their songs. The files themselves are never changed. */
data class Book(val likes: List<Ref> = emptyList(), val plays: List<Plays> = emptyList(), val lists: List<Mine> = emptyList(), val names: List<Names> = emptyList(), /** Where long songs were left. */ val places: Map<String, Long> = emptyMap()) {
    fun liked(song: Song) = Ref(song).let { r -> likes.any { it.same(r) } }
    fun like(song: Song) = Ref(song).let { r -> if (liked(song)) copy(likes = likes.filterNot { it.same(r) }) else copy(likes = listOf(r) + likes) }
    fun played(song: Song, at: Long) = Ref(song).let { r -> val old = plays.firstOrNull { it.song.same(r) }; copy(plays = (listOf(Plays(r, (old?.times ?: 0) + 1, at)) + plays.filterNot { it.song.same(r) }).take(2000)) }
    private fun List<Ref>.of(all: List<Song>): List<Song> { val keys = all.associateBy { it.key }; val signs by lazy { all.associateBy { it.sign } }; return mapNotNull { keys[it.key]?.takeIf { s -> s.sign == it.sign } ?: signs[it.sign] ?: keys[it.key] }.distinctBy { it.id } }
    fun favourites(all: List<Song>) = likes.of(all)
    fun lately(all: List<Song>) = plays.sortedByDescending { it.last }.map { it.song }.of(all).take(30)
    fun most(all: List<Song>) = plays.sortedWith(compareByDescending<Plays> { it.times }.thenByDescending { it.last }).map { it.song }.of(all).take(25)

    fun songs(list: String, all: List<Song>) = lists.firstOrNull { it.name == list }?.songs.orEmpty().of(all)
    private fun edit(list: String, change: (List<Ref>) -> List<Ref>) = copy(lists = lists.map { if (it.name == list) it.copy(songs = change(it.songs)) else it })
    fun free(name: String): String { val n = name.trim().ifEmpty { "New list" }; return if (lists.none { it.name == n }) n else generateSequence(2) { it + 1 }.map { "$n $it" }.first { x -> lists.none { it.name == x } } }
    fun make(name: String, songs: List<Song>) = copy(lists = listOf(Mine(name, songs.map(::Ref))) + lists)
    fun add(list: String, songs: List<Song>) = edit(list) { old -> old + songs.map(::Ref).filter { r -> old.none { it.same(r) } } }
    fun take(list: String, song: Song) = Ref(song).let { r -> edit(list) { old -> old.filterNot { it.same(r) } } }
    fun move(list: String, from: Int, to: Int) = edit(list) { old -> if (from !in old.indices || to !in old.indices) old else old.toMutableList().apply { add(to, removeAt(from)) } }
    fun rename(list: String, name: String) = copy(lists = lists.map { if (it.name == list) it.copy(name = name) else it })
    fun drop(list: String) = copy(lists = lists.filterNot { it.name == list })

    fun name(song: Song, name: String, artist: String, album: String, picture: String? = names.firstOrNull { it.song.same(Ref(song)) }?.picture) = Ref(song).let { r -> copy(names = names.filterNot { it.song.same(r) } + Names(r, name.trim(), artist.trim(), album.trim(), picture)) }
    /** The songs with the names their owner gave them. */
    fun dress(all: List<Song>): List<Song> { if (names.isEmpty()) return all; val keys = names.associateBy { it.song.key }; val signs = names.associateBy { it.song.sign }; return all.map { s -> val n = keys[s.key] ?: signs[s.sign] ?: return@map s; s.copy(name = n.name.ifEmpty { s.name }, artist = n.artist.ifEmpty { s.artist }, album = n.album.ifEmpty { s.album }, picture = n.picture, was = s.was) } }

    fun write(): String { fun Ref.json() = JSONArray().put(key).put(sign)
            fun List<Ref>.json() = JSONArray(map { it.json() })
        return JSONObject().put("likes", likes.json()).put("plays", JSONArray(plays.map { JSONArray().put(it.song.json()).put(it.times).put(it.last) })).put("lists", JSONArray(lists.map { JSONObject().put("name", it.name).put("songs", it.songs.json()) })).put("names", JSONArray(names.map { JSONObject().put("song", it.song.json()).put("name", it.name).put("artist", it.artist).put("album", it.album).putOpt("picture", it.picture) })).put("places", JSONObject(places)).toString() }
    companion object {
        fun read(text: String): Book = try { val o = JSONObject(text); fun JSONArray.ref() = Ref(getString(0), getString(1))
            fun JSONArray.refs() = List(length()) { getJSONArray(it).ref() }
            Book(o.getJSONArray("likes").refs(), o.getJSONArray("plays").let { a -> List(a.length()) { a.getJSONArray(it).let { p -> Plays(p.getJSONArray(0).ref(), p.getInt(1), p.getLong(2)) } } }, o.getJSONArray("lists").let { a -> List(a.length()) { a.getJSONObject(it).let { l -> Mine(l.getString("name"), l.getJSONArray("songs").refs()) } } },
                o.getJSONArray("names").let { a -> List(a.length()) { a.getJSONObject(it).let { n -> Names(n.getJSONArray("song").ref(), n.getString("name"), n.getString("artist"), n.getString("album"), n.optString("picture").ifEmpty { null }) } } }, o.getJSONObject("places").let { p -> p.keys().asSequence().associateWith { p.getLong(it) } }) } catch (_: JSONException) { Book() }
    }
}

/** The list files of other players. */
object M3u {
    fun write(songs: List<Song>) = "#EXTM3U\n" + songs.joinToString("") { "#EXTINF:${it.ms / 1000},${it.artist} - ${it.name}\n${it.key.trimStart('/')}\n" }
    /** The songs that are on this phone, and how many are not. */
    fun read(text: String, all: List<Song>): Pair<List<Song>, Int> {
        val found = mutableListOf<Song>(); var lost = 0; var told = ""
        for (raw in text.removePrefix("\uFEFF").lines()) { val line = raw.trim(); if (line.isEmpty()) continue; if (line.startsWith("#")) { if (line.startsWith("#EXTINF:")) told = line.substringAfter(','); continue }
            val path = plain((if ('%' in line) try { URLDecoder.decode(line.replace("+", "%2B"), "UTF-8") } catch (_: IllegalArgumentException) { line } else line).replace('\\', '/')); val file = path.substringAfterLast('/'); val same = all.filter { plain(it.file) == file }
            val song = same.maxByOrNull { s -> plain(s.key).split('/').reversed().zip(path.split('/').reversed()).takeWhile { (a, b) -> a == b }.size } ?: told.takeIf { it.isNotBlank() }?.let { t -> val p = plain(t).trim(); all.firstOrNull { plain("${it.artist} - ${it.name}") == p } }
            told = ""; if (song == null) lost++ else if (song !in found) found += song }
        return found to lost
    }
}
