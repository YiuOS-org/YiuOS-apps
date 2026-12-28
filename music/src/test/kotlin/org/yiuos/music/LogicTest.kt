package org.yiuos.music

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

fun song(n: Int, name: String, artist: String = "Marina Vale", album: String = "Slow Sunday", ms: Long = 200_000, folder: String = "Music", track: Int = n, added: Long = n.toLong(), year: Int = 2024) = Song(n.toLong(), name, artist, album, year, track, ms, folder, added, "content://media/$n", "$name.mp3")

@RunWith(RobolectricTestRunner::class) @Config(sdk = [36])
class LogicTest {
    private val all = listOf(song(1, "Slow Sunday"), song(2, "Salt and Light", "The Harbour Line", "Harbour Lights", folder = "Download"), song(3, "Άνοιξη", "Ελένη", "Φως"), song(4, "Warm Stones", track = 0), song(5, "ferry song", "The Harbour Line", "Harbour Lights", ms = 20_000))

    @Test fun order() {
        assertEquals(listOf(5L, 4L, 3L, 2L, 1L), Songs.sort(all, Order.Newest).map { it.id })
        assertEquals(listOf("ferry song", "Salt and Light", "Slow Sunday", "Warm Stones", "Άνοιξη"), Songs.sort(all, Order.Name).map { it.name })
        assertEquals(listOf(4L, 1L), Songs.sort(all, Order.Artist).map { it.id }.take(2))
    }
    @Test fun findsWithoutAccents() {
        assertEquals(listOf(3L), Songs.find(all, "ανοιξη").map { it.id }); assertEquals(listOf(2L, 5L), Songs.find(all, "harbour").map { it.id }.sorted())
        assertEquals(listOf(5L), Songs.find(all, "line ferry").map { it.id }); assertEquals(emptyList<Song>(), Songs.find(all, "  ")); assertEquals(emptyList<Song>(), Songs.find(all, "xyz"))
    }
    @Test fun findsByWords() = assertEquals(listOf(1L), Songs.find(all, "lemons grow", mapOf(1L to "The kettle hums\nA cat sits where the lemons grow")).map { it.id })
    @Test fun albums() {
        val a = Songs.albums(all); assertEquals(listOf("Harbour Lights", "Slow Sunday", "Φως"), a.map { it.name }); assertEquals(listOf(4L, 1L), a[1].songs.map { it.id }); assertEquals("Marina Vale", a[1].artist); assertEquals(400_000L, a[1].ms)
    }
    @Test fun oneAlbumOfManyArtists() { val a = Songs.albums(listOf(song(1, "A", "X", "Hits"), song(2, "B", "Y", "Hits"))).single(); assertEquals("Several artists", a.artist) }
    @Test fun sameNameInOtherFoldersIsAnotherAlbum() = assertEquals(2, Songs.albums(listOf(song(1, "A", "X", "Greatest Hits", folder = "Music/X"), song(2, "B", "Y", "Greatest Hits", folder = "Music/Y"))).size)
    @Test fun artistsAndFolders() { assertEquals(listOf("Marina Vale", "The Harbour Line", "Ελένη"), Songs.artists(all).map { it.name }); assertEquals(listOf("Download", "Music"), Songs.folders(all).map { it.name }) }
    @Test fun shortSoundsAndFoldersCanStayOut() { assertEquals(4, Songs.keep(all, Options()).size); assertEquals(5, Songs.keep(all, Options(noShort = false)).size); assertEquals(3, Songs.keep(all, Options(without = setOf("Download"))).size) }
    @Test fun says() { assertEquals("3:20", clock(200_000)); assertEquals("1:02:05", clock(3_725_000)); assertEquals("25 minutes", long(25 * 60_000L)); assertEquals("1 minute", long(20_000)); assertEquals("2 hours", long(120 * 60_000L)); assertEquals("1 hour 5 minutes", long(65 * 60_000L)) }

    // Lists
    @Test fun likesAndPlays() {
        var b = Book(); b = b.like(all[0]).like(all[1]); assertTrue(b.liked(all[0])); assertEquals(listOf(2L, 1L), b.favourites(all).map { it.id }); b = b.like(all[0]); assertFalse(b.liked(all[0]))
        b = b.played(all[2], 100).played(all[0], 200).played(all[2], 300); assertEquals(listOf(3L, 1L), b.lately(all).map { it.id }); assertEquals(listOf(3L, 1L), b.most(all).map { it.id })
        assertEquals(b, Book.read(b.write())); assertEquals(Book(), Book.read("broken"))
    }
    @Test fun ownLists() {
        var b = Book().make("Ferry", listOf(all[0], all[1])); b = b.add("Ferry", listOf(all[1], all[2])); assertEquals(listOf(1L, 2L, 3L), b.songs("Ferry", all).map { it.id })
        b = b.move("Ferry", 2, 0); assertEquals(listOf(3L, 1L, 2L), b.songs("Ferry", all).map { it.id }); b = b.take("Ferry", all[0]); assertEquals(2, b.songs("Ferry", all).size)
        b = b.rename("Ferry", "Boat"); assertEquals(listOf("Boat"), b.lists.map { it.name }); assertEquals("Boat 2", b.free("Boat")); assertEquals(b, Book.read(b.write())); assertTrue(b.drop("Boat").lists.isEmpty())
    }
    @Test fun aMovedSongStaysInItsLists() { val b = Book().like(all[0]).make("L", listOf(all[0])); val moved = all.map { if (it.id == 1L) it.copy(id = 99, folder = "Other") else it }; assertEquals(listOf(99L), b.favourites(moved).map { it.id }); assertEquals(listOf(99L), b.songs("L", moved).map { it.id }); assertTrue(b.liked(moved[0])) }
    @Test fun ownNames() { val b = Book().name(all[0], "Sunday", "M. Vale", "Slow"); val s = b.dress(all)[0]; assertEquals("Sunday", s.name); assertEquals("M. Vale", s.artist); assertEquals("Slow", s.album); assertTrue(b.like(s).liked(all[0])); assertEquals(all[0], b.name(all[0], "Slow Sunday", "Marina Vale", "Slow Sunday").dress(all)[0]) }
    @Test fun m3u() {
        val text = M3u.write(all.take(3)); assertTrue(text.startsWith("#EXTM3U\n#EXTINF:200,Marina Vale - Slow Sunday\nMusic/Slow Sunday.mp3\n")); assertEquals(listOf(1L, 2L, 3L), M3u.read(text, all).first.map { it.id })
        val (found, lost) = M3u.read("\uFEFF#EXTM3U\r\nC:\\Users\\Me\\Music\\salt%20and%20light.mp3\r\n#EXTINF:12,Ελένη - Ανοιξη\r\nfile:///x/y/01.flac\r\n/gone.mp3\r\n", all); assertEquals(listOf(2L, 3L), found.map { it.id }); assertEquals(1, lost)
    }

    // Words
    @Test fun lrc() {
        val w = Words.read("[ar:Marina]\n[offset:+500]\n[00:12.50]The kettle hums\n[00:20.5][01:20]Again\n[00:30:25]<00:30.30>So <00:31>let it\n\n"); assertEquals(listOf(12_000L to "The kettle hums", 20_000L to "Again", 29_750L to "So let it", 79_500L to "Again"), w.map { it.at to it.text })
        assertEquals(-1, Words.now(w, 5000)); assertEquals(0, Words.now(w, 12_100)); assertEquals(3, Words.now(w, 999_999)); assertTrue(Words.timed(w))
    }
    @Test fun plainWords() { val w = Words.read("One\n\nTwo"); assertFalse(Words.timed(w)); assertEquals(listOf("One", "", "Two"), w.map { it.text }); assertEquals(-1, Words.now(w, 5)); assertTrue(Words.read(" \n ").isEmpty()) }
    private fun frame(id: String, body: ByteArray, size: (Int) -> ByteArray) = id.toByteArray() + size(body.size) + byteArrayOf(0, 0) + body
    private fun big(n: Int) = byteArrayOf((n shr 24).toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte()); private fun safe(n: Int) = byteArrayOf((n shr 21 and 127).toByte(), (n shr 14 and 127).toByte(), (n shr 7 and 127).toByte(), (n and 127).toByte())
    @Test fun wordsInMp3() {
        val text = byteArrayOf(1) + "eng".toByteArray() + byteArrayOf(-1, -2, 0, 0, -1, -2) + "Φως\nLight".toByteArray(Charsets.UTF_16LE); val gain = byteArrayOf(0) + "REPLAYGAIN_TRACK_GAIN".toByteArray() + 0.toByte() + "-6.5 dB".toByteArray()
        for ((v, size) in listOf(3 to ::big, 4 to ::safe)) { val body = frame("TIT2", byteArrayOf(0) + ByteArray(300) { 65 }, size) + frame("TXXX", gain, size) + frame("USLT", text, size) + ByteArray(20); val t = Tags.read(("ID3".toByteArray() + byteArrayOf(v.toByte(), 0, 0) + safe(body.size) + body + ByteArray(50)).inputStream()); assertEquals("Φως\nLight", t.words); assertEquals(-6.5f, t.gain!!, .01f) }
    }
    @Test fun wordsInFlac() {
        fun le(n: Int) = big(n).reversedArray()
        val notes = listOf("TITLE=x", "LYRICS=[00:01.00]Hi", "replaygain_track_gain=+2.10 dB"); val body = le(4) + "test".toByteArray() + le(notes.size) + notes.map { val b = it.toByteArray(); le(b.size) + b }.reduce { a, b -> a + b }
        val t = Tags.read(("fLaC".toByteArray() + byteArrayOf(0, 0, 0, 34) + ByteArray(34) + byteArrayOf(0x84.toByte()) + big(body.size).drop(1).toByteArray() + body).inputStream()); assertEquals("[00:01.00]Hi", t.words); assertEquals(2.1f, t.gain!!, .01f)
    }
    @Test fun wordsInM4a() {
        fun box(name: String, body: ByteArray) = big(body.size + 8) + name.toByteArray(Charsets.ISO_8859_1) + body
        val data = box("data", big(1) + big(0) + "La la".toByteArray())
        val file = box("ftyp", "M4A ".toByteArray()) + box("mdat", ByteArray(5000)) + box("moov", box("mvhd", ByteArray(20)) + box("udta", box("meta", big(0) + box("ilst", box("©nam", data) + box("©lyr", data))))); assertEquals("La la", Tags.read(file.inputStream()).words)
    }
    @Test fun strangeFilesDoNoHarm() { val r = Random(4); for (head in listOf("ID3\u0004\u0000\u0000", "fLaC", "\u0000\u0000\u0000\u0010ftyp", "OggS", "")) repeat(60) { Tags.read((head.toByteArray(Charsets.ISO_8859_1) + r.nextBytes(400)).inputStream()) } }

    // Next up
    @Test fun queue() {
        val q = Queue.of(listOf("a", "b", "c", "d"), 1); assertEquals("b", q.now); assertEquals(listOf("c", "d"), q.after); assertEquals("c", q.step(1, Repeat.Off)!!.now); assertNull(Queue.of(listOf("a"), 0).step(1, Repeat.Off)); assertEquals("a", Queue.of(listOf("a", "b"), 1).step(1, Repeat.All)!!.now); assertEquals("a", q.step(-1, Repeat.Off)!!.now)
        assertEquals(listOf("a", "b", "d", "c"), q.sooner(3).all); assertEquals(listOf("a", "b", "d"), q.without(2).all); assertEquals("b", q.without(1).now.let { "b" }); assertEquals(listOf("a", "b", "x", "c", "d"), q.next(listOf("x")).all); assertEquals(listOf("a", "b", "c", "d", "x"), q.last(listOf("x")).all)
        assertEquals(listOf("a", "b", "d", "c"), q.move(3, 2).all); assertEquals("b", q.move(3, 0).now)
    }
    @Test fun mixAndBack() {
        val q = Queue.of(('a'..'z').map { "$it" }, 4); val m = q.mix(Random(1)); assertEquals("e", m.now); assertEquals(0, m.at); assertEquals(26, m.all.toSet().size); assertTrue(m.all != q.all); assertTrue(m.mixed)
        val two = m.step(1, Repeat.Off)!!; val back = two.unmix(); assertEquals(two.now, back.now); assertEquals(q.all, back.all); assertFalse(back.mixed)
        assertTrue("x" in m.next(listOf("x")).unmix().all); assertFalse(m.after[0] in m.without(1).unmix().all); assertEquals(two, Queue.read(two.write()))
    }
    @Test fun songsThatAreGoneLeaveTheQueue() { val q = Queue.of(listOf("a", "b", "c", "d"), 2); assertEquals("c", q.only(setOf("b", "c")).now); assertEquals("d", q.only(setOf("a", "d")).now); assertTrue(q.only(emptySet()).all.isEmpty()) }

    // Sleep
    @Test fun sleepGetsQuieterThenStops() {
        val n = Nap(end = 600_000, finish = false, pick = false); assertEquals(1f, n.level(0), 0f); assertEquals(1f, n.level(539_000), .02f); assertEquals(.5f, n.level(570_000), .02f); assertFalse(n.over(599_000)); assertTrue(n.over(600_000)); assertEquals("10 min", n.left(0)); assertEquals("1 min", n.left(590_000))
    }
    @Test fun sleepWaitsForTheSong() { val n = Nap(end = 600_000, finish = true, pick = false); assertFalse(n.over(700_000)); assertTrue(n.due(700_000)); assertEquals(1f, n.level(700_000), 0f); assertEquals(.5f, n.level(700_000, songLeft = 10_000), .05f) }
    @Test fun sleepGoesOnWhileThePhoneIsHeld() { var n = Nap(end = 600_000, finish = false, pick = true); n = n.held(570_000); assertEquals(1f, n.level(570_000), 0f); assertFalse(n.over(601_000)); n = n.held(640_000); assertFalse(n.over(700_000)); assertTrue(n.over(640_000 + 120_000)); assertEquals(600_000L, Nap(600_000, false, false).held(570_000).end); assertEquals(600_000L, Nap(600_000, false, true).held(100_000).end) }

    // Sound
    private fun tone(ms: Int, loud: Float) = ShortArray(44_100 * ms / 1000) { (sin(it * 2 * PI * 440 / 44_100) * loud * 32767).toInt().toShort() }
    @Test fun loudness() {
        val quiet = Loud(44_100, 1).apply { add(tone(4000, .05f)) }.gain; val loud = Loud(44_100, 1).apply { add(tone(4000, .9f)) }.gain; assertTrue("$quiet $loud", quiet > 6f && loud < -8f); assertEquals(20 * kotlin.math.log10(18f), quiet - loud, 3.5f + 12)
        assertEquals(0f, Loud(44_100, 1).apply { add(ShortArray(44_100)) }.gain, 0f)
        assertEquals(Loud.level(-6f), .5f, .02f); assertEquals(Loud.level(+40f), Loud.level(12f), 0f)
    }
    @Test fun silenceAtTheEnds() { val s = ShortArray(44_100 * 2) + tone(3000, .5f) + ShortArray(44_100); assertEquals(2000L, Loud.quietStart(s, 44_100, 1), 60); assertEquals(1000L, Loud.quietEnd(s, 44_100, 1), 60); assertEquals(0L, Loud.quietStart(tone(500, .5f), 44_100, 1), 30) }
    private fun assertEquals(a: Long, b: Long, off: Long) = assertTrue("$a $b", abs(a - b) <= off)
    @Test fun bandsOfThisPhone() {
        val own = Sound.Bass.bands; assertArrayEquals(intArrayOf(7, 4, 0, 0, 1), own); val made = Sound.spread(own, listOf(60, 230, 910, 3600, 14_000), -1500..1500); assertEquals(5, made.size); assertEquals(1050, made[0]); assertEquals(0, made[2]); assertEquals(3, Sound.spread(own, listOf(100, 1000, 9000), -1500..1500).size); assertEquals(600, Sound.spread(own, listOf(60), -600..600)[0]); assertTrue(Sound.spread(IntArray(5), listOf(60, 14_000), -1500..1500).all { it == 0 })
    }
    @Test fun options() { val o = Options(order = Order.Name, mono = true, bands = listOf(1, 2, 3, 4, -5), without = setOf("A"), jump = 30, twice = Press.Favourite); assertEquals(o, Options.read(o.write())); assertEquals(Options(), Options.read("x")) }
    @Test fun fade() { assertEquals(1f, Fade.level(100_000, 200_000, true), 0f); assertEquals(.5f, Fade.level(198_000, 200_000, true), .01f); assertEquals(.5f, Fade.level(2000, 200_000, true), .3f); assertEquals(1f, Fade.level(198_000, 200_000, false), 0f); assertEquals(1f, Fade.level(3000, 9000, true), 0f) }
}
