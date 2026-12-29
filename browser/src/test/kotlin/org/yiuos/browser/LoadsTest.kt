package org.yiuos.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

@RunWith(RobolectricTestRunner::class) @org.robolectric.annotation.Config(application = android.app.Application::class)
class LoadsTest {
    @get:Rule val folder = TemporaryFolder(); private val box = HashMap<String, String>(); private val work = ArrayDeque<() -> Unit>(); private var now = 1000L; private val asked = ArrayList<Long>(); private var answer: (Long) -> Coming? = { null }
    private val disk = object : Disk { override fun make(name: String, type: String, card: Boolean): String { if (card) return File(folder.newFolder("card"), name).apply { createNewFile() }.path; return File(folder.root, name).apply { createNewFile() }.path }
        override fun open(at: String, more: Boolean) = FileOutputStream(at, more); override fun whole(at: String) { File(at).renameTo(File("$at.done")) }; override fun drop(at: String) { File(at).delete(); File("$at.done").delete() } }
    private fun loads() = Loads({ box[it].orEmpty() }, { k, v -> box[k] = v }, { now }, disk, { work += it }, { it() }) { _, from, done -> asked += from; done(answer(from)) }
    private fun run() { while (work.isNotEmpty()) work.removeFirst()() }
    private fun of(text: String, size: Long = text.length.toLong(), more: Boolean = false) = Coming(ByteArrayInputStream(text.toByteArray()), size, more)
    /** Gives [text], then does [then]. */ private fun slow(text: String, then: () -> Unit) = object : InputStream() { var at = 0; override fun read(): Int { throw IOException() }; override fun read(b: ByteArray, off: Int, len: Int): Int { if (at == 0) { at = text.length; text.toByteArray().copyInto(b, off); return at }; then(); return -1 } }

    @Test fun bringsAFile() { val l = loads(); l.start("https://a.gr/f", "f.txt", "text/plain", false, of("hello")); assertEquals(State.Now, l.all[0].state); run(); val x = l.all.single(); assertEquals(State.Done, x.state); assertEquals(5L, x.have); assertEquals("hello", File(folder.root, "f.txt.done").readText()); assertEquals(l.all, loads().all) }
    @Test fun stopsAndGoesOn() { val l = loads(); lateinit var one: Load; l.start("https://a.gr/f", "f.txt", "", false, Coming(slow("hel") { l.pause(one) }, 5, false)); one = l.all[0]; run(); assertEquals(State.Paused, l.all[0].state); assertEquals(3L, l.all[0].have); answer = { of("lo", 2, true) }; l.more(l.all[0]); run(); assertEquals(listOf(3L), asked); assertEquals(State.Done, l.all[0].state); assertEquals("hello", File(folder.root, "f.txt.done").readText()) }
    @Test fun beginsAgainIfTheSiteCannotGoOn() { val l = loads(); lateinit var one: Load; l.start("https://a.gr/f", "f.txt", "", false, Coming(slow("hel") { l.pause(one) }, 5, false)); one = l.all[0]; run(); answer = { of("hello") }; l.more(l.all[0]); run(); assertEquals("hello", File(folder.root, "f.txt.done").readText()); assertEquals(5L, l.all[0].have) }
    @Test fun tellsWhenItBroke() { val l = loads(); l.start("https://a.gr/f", "f.txt", "", false, of("hel", 5)); run(); assertEquals(State.Failed, l.all[0].state); answer = { null }; l.more(l.all[0]); run(); assertEquals(State.Failed, l.all[0].state); l.drop(l.all[0]); assertTrue(l.all.isEmpty()); assertFalse(File(folder.root, "f.txt").exists()) }
    @Test fun afterTheAppWasClosedItWaits() { loads().start("https://a.gr/f", "f.txt", "", false, of("hello")); work.clear(); assertEquals(State.Paused, loads().all.single().state) }
    @Test fun privateFilesAreNotWrittenDown() { val l = loads(); l.start("https://a.gr/f", "f.txt", "", true, of("hello")); run(); assertEquals(1, l.all.size); assertTrue(loads().all.isEmpty()); l.forgetHidden(); assertTrue(l.all.isEmpty()); assertTrue(File(folder.root, "f.txt.done").exists()) }

    @Test fun findsNames() {
        assertEquals("a b.pdf", Names.of("https://x.gr/y", "attachment; filename=\"a b.pdf\"", "application/pdf")); assertEquals("καφές.txt", Names.of("https://x.gr/y", "attachment; filename=\"x.txt\"; filename*=UTF-8''%CE%BA%CE%B1%CF%86%CE%AD%CF%82.txt", ""))
        assertEquals("map 1.zip", Names.of("https://x.gr/a/map%201.zip?x=/y", null, null)); assertEquals("evil.txt", Names.of("https://x.gr/", "attachment; filename=\"../../evil.txt\"", null)); assertEquals("download", Names.of("https://x.gr/", null, null)); assertEquals("a-b.txt", Names.of("https://x.gr/", "attachment; filename=\"a:b.txt\"", null)); assertTrue(Names.of("https://x.gr/${"a".repeat(300)}.txt", null, null).let { it.length <= 120 && it.endsWith(".txt") })
        assertEquals("picture.png", Names.of("https://x.gr/picture", null, "image/png", { if (it == "image/png") "png" else null }))
    }
    @Test fun changesDates() {
        assertEquals("2026-02-28", When.date(When.Kind.Day, java.time.LocalDate.of(2026, 2, 28), 9, 5)); assertEquals("2026-02-28T09:05", When.date(When.Kind.Both, java.time.LocalDate.of(2026, 2, 28), 9, 5)); assertEquals("09:05", When.date(When.Kind.Time, java.time.LocalDate.of(2026, 2, 28), 9, 5)); assertEquals("2026-02", When.date(When.Kind.Month, java.time.LocalDate.of(2026, 2, 28), 9, 5)); assertEquals("2026-W53", When.date(When.Kind.Week, java.time.LocalDate.of(2027, 1, 1), 9, 5))
        val d = java.time.LocalDateTime.of(2026, 12, 29, 10, 0); assertEquals(java.time.LocalDateTime.of(1990, 5, 4, 10, 0), When.read("1990-05-04", d)); assertEquals(java.time.LocalDateTime.of(1990, 5, 4, 7, 30), When.read("1990-05-04T07:30", d)); assertEquals(d.withHour(7).withMinute(30), When.read("07:30", d)); assertEquals(java.time.LocalDateTime.of(1990, 5, 1, 10, 0), When.read("1990-05", d)); assertEquals(java.time.LocalDate.of(2026, 12, 28), When.read("2026-W53", d).toLocalDate()); assertEquals(d, When.read("", d))
    }
    @Test fun waitsForWifi() { val l = loads(); var shut = false; val from = object : ByteArrayInputStream("hello".toByteArray()) { override fun close() { shut = true } }; l.start("https://a.gr/f", "f.txt", "", false, Coming(from, 5, false), later = true); assertTrue(shut); assertEquals(State.Paused, l.all[0].state); assertTrue(loads().all[0].wifi); answer = { of("hello") }; l.onWifi(); run(); assertEquals(State.Done, l.all[0].state); assertEquals(false, l.all[0].wifi); l.onWifi(); assertEquals(1, asked.size) }
    @Test fun otherPlaces() { val l = loads(); l.start("https://a.gr/f", "f.txt", "", false, of("hello"), card = true); run(); assertTrue(l.all[0].at.contains("card")); val mine = File(folder.root, "mine.txt"); l.start("https://a.gr/f", "f.txt", "", false, of("hello"), place = mine.path); run(); assertEquals("hello", File("$mine.done").readText()) }
}
