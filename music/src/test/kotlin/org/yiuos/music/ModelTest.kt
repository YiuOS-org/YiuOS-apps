package org.yiuos.music

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk = [36])
class ModelTest {
    private val all = (1..6).map { song(it, "Song $it", if (it < 4) "A" else "B", if (it < 4) "One" else "Two", added = 10L - it) } + song(7, "Book", "C", "Three", ms = 3_600_000, added = 1)
    private val deck = FakeDeck(); private val shelf = FakeShelf(all); private val kept = mutableMapOf<String, String>(); private var now = 1_000_000L
    private fun make() = MusicModel(CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, deck, shelf, { kept[it].orEmpty() }, { k, v -> kept[k] = v }, { now }).also { it.load() }
    private val m = make(); private fun ids(s: List<Song>) = s.map { it.id }

    @Test fun playsFromAList() { m.play(m.songs, 2, "Songs"); assertEquals(3L, m.now!!.id); assertTrue(m.on); assertEquals("load [1, 2, 3, 4, 5, 6, 7] 2 0 true", deck.done.last()); assertEquals("Songs", m.from); m.flip(); assertFalse(deck.on); m.flip(); assertTrue(deck.on); deck.end(); assertEquals(4L, m.now!!.id); assertEquals(listOf(5L, 6, 7), ids(m.after)) }
    @Test fun nextAndBefore() { m.play(m.songs, 0, "Songs"); m.next(); assertEquals(2L, m.now!!.id); deck.at = 9000; m.before(); assertEquals("the song starts again first", 2L, m.now!!.id); assertEquals(0L, deck.at); m.before(); assertEquals(1L, m.now!!.id); m.before(); assertEquals(1L, m.now!!.id) }
    @Test fun nextAtTheEnd() { m.play(m.songs, 6, "Songs"); m.next(); assertEquals(7L, m.now!!.id); assertFalse(deck.on); m.repeat(); assertEquals(Repeat.All, deck.repeat); m.play(m.songs, 6, "Songs"); m.next(); assertEquals(1L, m.now!!.id); assertTrue(deck.on); m.repeat(); m.next(); assertEquals("Next still goes on", 2L, m.now!!.id); m.repeat(); assertEquals(Repeat.Off, deck.repeat) }
    @Test fun mixes() { m.play(m.songs, 1, "Songs"); deck.at = 5000; m.mix(); assertTrue(m.mixed); assertEquals(2L, m.now!!.id); assertEquals("nothing stops", 5000L, deck.at); assertEquals(6, m.after.size); m.mix(); assertEquals(listOf(3L, 4, 5, 6, 7), ids(m.after)); m.mixAll(m.songs, "Songs"); assertTrue(m.mixed); assertEquals(6, m.after.size); assertTrue(m.on) }
    @Test fun changesTheQueue() { m.play(m.songs, 0, "Songs"); m.playNext(listOf(all[4])); assertEquals(listOf(5L, 2, 3, 4, 6, 7), ids(m.after)); m.sooner(2); assertEquals(listOf(5L, 3, 2, 4, 6, 7), ids(m.after)); m.takeOut(0); assertEquals(listOf(3L, 2, 4, 6, 7), ids(m.after)); m.moveAfter(4, 0); assertEquals(7L, m.after[0].id); m.goTo(1); assertEquals(3L, m.now!!.id); assertEquals(3L, deck.songs[deck.place].id); m.playLast(listOf(all[4])); assertEquals(5L, m.after.last().id) }
    @Test fun nothingPlaysYet() { m.playNext(listOf(all[1])); assertEquals(2L, m.now!!.id); assertFalse(deck.on) }
    @Test fun comesBackAsItWas() { m.play(m.songs, 2, "Songs"); deck.at = 77_000; m.pause(); val b = make(); assertEquals(3L, b.now!!.id); assertEquals(77_000L, deck.at); assertFalse(deck.on); assertEquals("Songs", b.from) }
    @Test fun ordersAndHides() { m.set { it.copy(order = Order.Artist) }; assertEquals(1L, m.songs[0].id); m.set { it.copy(without = setOf("Music")) }; assertTrue(m.songs.isEmpty()); assertEquals(Order.Artist, make().options.order) }
    @Test fun countsWhatIsHeard() { m.play(m.songs, 0, "Songs"); repeat(20) { m.tick(1000) }; assertTrue(m.lately.isEmpty()); repeat(20) { m.tick(1000) }; assertEquals(listOf(1L), ids(m.lately)); repeat(100) { m.tick(1000) }; assertEquals(1, m.book.plays[0].times); deck.end(); repeat(31) { m.tick(1000) }; assertEquals(listOf(2L, 1L), ids(m.lately)) }
    @Test fun favourite() { m.play(m.songs, 0, "Songs"); m.like(m.now!!); assertTrue(m.liked); assertEquals(listOf(1L), ids(make().favourites)) }
    @Test fun rememberedPlaces() { m.play(m.songs, 6, "Songs"); deck.at = 900_000; m.goBack(); assertEquals(6L, m.now!!.id); m.next(); assertEquals(900_000L, deck.at); deck.at = 3_590_000; m.goBack(); m.next(); assertEquals("a book that is over starts again", 0L, deck.at); m.play(m.songs, 0, ""); deck.at = 50_000; m.next(); m.goBack(); assertEquals(0L, deck.at) }
    @Test fun jumpsInLongSongs() { m.play(m.songs, 6, "Songs"); assertTrue(m.longSong); deck.at = 100_000; m.jump(1); assertEquals(115_000L, deck.at); m.jump(-1); m.jump(-1); assertEquals(85_000L, deck.at) }
    @Test fun words() { shelf.words[1] = "[00:01.00]Hi\n[00:05.00]You"; m.play(m.songs, 0, "Songs"); assertEquals(2, m.words!!.size); deck.at = 6000; m.tick(100); assertEquals(1, m.line); m.next(); assertTrue(m.words!!.isEmpty()); m.bringWords("La"); assertEquals("La", m.words!![0].text) }
    @Test fun findsWordsToo() { shelf.words[4] = "Where the lemons grow"; m.gather(); assertEquals(listOf(4L), ids(m.find("lemons grow"))); assertEquals(3, m.find("b two").size) }
    @Test fun sleep() { m.play(m.songs, 0, "Songs"); m.set { it.copy(finish = false, nap = 10) }; m.sleep(); assertEquals("10 min", m.nap!!.left(now)); now += 570_000; m.tick(100); assertEquals(.5f, deck.volume, .03f); now += 40_000; m.tick(100); assertFalse(deck.on); assertNull(m.nap); assertEquals(1f, deck.volume, 0f) }
    @Test fun sleepAfterTheSong() { m.play(m.songs, 0, "Songs"); m.set { it.copy(finish = true, nap = 5) }; m.sleep(); m.tick(100); assertFalse(deck.stops); now += 301_000; m.tick(100); assertTrue(deck.stops); assertTrue(deck.on); deck.end(); assertFalse(deck.on); assertNull(m.nap); assertFalse(deck.stops); m.sleep(); m.noSleep(); assertNull(m.nap) }
    @Test fun sleepAndTheHand() { m.play(m.songs, 0, "Songs"); m.set { it.copy(finish = false, nap = 10, pick = true) }; m.sleep(); now += 580_000; m.held(); m.tick(100); assertEquals(1f, deck.volume, 0f); now += 60_000; m.tick(100); assertTrue(deck.on) }
    @Test fun sound() { m.play(m.songs, 0, "Songs"); m.band(0, 5); assertEquals(5, deck.options.bands[0]); assertNull(m.options.sound); m.sound(Sound.Bass); assertEquals(Sound.Bass, m.options.sound); m.faster(); assertEquals(1.25f, deck.speed, 0f); repeat(4) { m.faster() }; assertEquals(1f, deck.speed, 0f) }
    @Test fun sameLoudness() { shelf.measures[1] = Measure(-6f, 0, 0); m.play(m.songs, 0, "Songs"); assertEquals(-6f, deck.gain, 0f); m.next(); assertEquals(0f, deck.gain, 0f); m.goBack(); m.set { it.copy(same = false) }; assertEquals(0f, deck.gain, 0f) }
    @Test fun silenceIsSkipped() { shelf.measures[1] = Measure(0f, 0, 5000); shelf.measures[2] = Measure(0f, 2500, 0); m.set { it.copy(noSilence = true) }; m.play(m.songs, 0, "Songs"); deck.at = 195_200; m.tick(100); assertEquals(2L, m.now!!.id); assertEquals(2500L, deck.at) }
    @Test fun fades() { m.set { it.copy(fade = true) }; m.play(m.songs, 0, "Songs"); deck.at = 198_000; m.tick(100); assertEquals(.5f, deck.volume, .01f); assertTrue(m.pace() < 200); deck.at = 100_000; m.tick(100); assertEquals(1f, deck.volume, 0f); assertTrue(m.pace() >= 250) }
    @Test fun lists() { m.make("Ferry", listOf(all[0])); m.addTo("Ferry", listOf(all[1], all[0])); assertEquals("Two were chosen, one was there", "1 song added", m.say); assertEquals(listOf(1L, 2), ids(m.inList("Ferry"))); m.play(m.songs, 0, "Songs"); m.keepQueue("Now"); assertEquals(7, m.inList("Now").size); assertEquals("Now", make().book.lists[0].name) }
    @Test fun undoList() { m.make("Ferry", listOf(all[0])); m.dropList("Ferry"); assertTrue(m.book.lists.isEmpty()); assertNotNull(m.undo); m.undoIt(); assertEquals("Ferry", m.book.lists[0].name); assertNull(m.undo) }
    @Test fun ownNames() { m.play(m.songs, 0, "Songs"); m.name(all[0], "Sun", "X", "Y"); assertEquals("Sun", m.now!!.name); assertEquals("Sun", m.songs.first { it.id == 1L }.name); m.nameAlbum(m.albums.first { it.name == "Two" }, "Deux", "B"); assertEquals(3, m.albums.first { it.name == "Deux" }.songs.size) }
    @Test fun deletedSongsLeave() { m.play(m.songs, 0, "Songs"); shelf.all = all.drop(1); m.load(); assertEquals(2L, m.now!!.id); assertEquals(6, m.songs.size); assertTrue("the music goes on", deck.on); shelf.all = emptyList(); m.load(); assertNull(m.now); assertFalse(deck.on) }
    @Test fun aBrokenSongIsSkipped() { m.play(m.songs, 0, "Songs"); deck.listener!!.failed(); assertEquals(2L, m.now!!.id); assertEquals("Song 1 cannot be played", m.say); repeat(9) { deck.listener!!.failed() }; assertFalse("it does not try forever", deck.on) }
    @Test fun aFileFromAnotherApp() { val x = song(70, "Voice", folder = "").copy(link = "content://x/1"); m.playFile(x); assertEquals("Voice", m.now!!.name); assertTrue(deck.on); m.load(); assertEquals("Voice", m.now!!.name) }
    @Test fun earphoneButton() { m.play(m.songs, 0, "Songs"); m.press(1); assertFalse(deck.on); m.press(2); assertEquals(2L, m.now!!.id); assertTrue(deck.on); m.press(3); m.press(3); assertEquals(1L, m.now!!.id); m.set { it.copy(twice = Press.Favourite, thrice = Press.Shuffle) }; m.press(2); assertTrue(m.liked); m.press(3); assertTrue(m.mixed) }
}
