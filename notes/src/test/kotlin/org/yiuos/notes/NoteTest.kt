package org.yiuos.notes

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.time.ZonedDateTime
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class NoteTest {
    private val folder: File = Files.createTempDirectory("notes").toFile()
    private val shelf = Shelf(folder)
    private val list = Note("a", "Shopping", items = listOf(Item(1, "Oil"), Item(2, "Bread", true)), pinned = true, remind = 5000, repeat = Repeat.Weekly, edited = 7)

    @Test fun turnsIntoAListAndBack() {
        val text = Note("a", text = "Oil\n\n  Bread \n")
        assertEquals(listOf("Oil", "Bread"), text.asList().items!!.map { it.text })
        assertEquals("Oil\n✓ Bread", list.asText().text)
        assertEquals("ticks survive", list.items!!.map { it.text to it.done }, list.asText().asList().items!!.map { it.text to it.done })
    }

    @Test fun findsWithoutAccentsButNeverLockedWords() {
        val note = Note("a", "Weekend in Náfplio", "Καφές στο λιμάνι")
        assertTrue(note.has("nafplio")); assertTrue(note.has("ΚΑΦΕΣ")); assertTrue("in any order", note.has("λιμανι weekend"))
        assertFalse(note.has("athens"))
        assertFalse(note.copy(locked = true).has("nafplio"))
        assertEquals("Locked note", note.copy(locked = true).name)
        assertTrue(list.has("bread"))
    }

    @Test fun savesEverything() {
        val notes = listOf(list, Note("b", "Text", "One\nTwo \"quoted\"", locked = true, photos = listOf("0123abcd.jpg"), binned = 9))
        assertTrue(shelf.save(notes))
        assertEquals(notes, Shelf(folder).load())
    }

    @Test fun putsADamagedFileAside() {
        shelf.save(listOf(list))
        File(folder, "notes.json").writeText("{ broken")
        assertEquals(emptyList<Note>(), shelf.load())
        assertEquals("{ broken", folder.listFiles()!!.single { "damaged" in it.name }.readText())
    }

    private fun picture(): String {
        val bytes = ByteArrayOutputStream().also { Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        return shelf.add(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))!!
    }

    @Test fun movesToAnotherPhone() {
        val photo = picture()
        val notes = listOf(list, Note("b", photos = listOf(photo)))
        val file = ByteArrayOutputStream().also { shelf.write(notes, it) }.toByteArray()
        val other = Shelf(Files.createTempDirectory("other").toFile())
        assertEquals(notes, other.read(ByteArrayInputStream(file)))
        assertArrayEquals(shelf.photo(photo).readBytes(), other.photo(photo).readBytes())
    }

    @Test fun refusesStrangeFiles() {
        assertNull(shelf.read(ByteArrayInputStream("hello".toByteArray())))
        val bad = ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { it.putNextEntry(ZipEntry("photos/../../evil.jpg")); it.write(1); it.closeEntry() } }.toByteArray()
        assertNull(shelf.read(ByteArrayInputStream(bad)))
        assertFalse(File(folder.parentFile, "evil.jpg").exists())
        val names = Note.load("""{"version":1,"notes":[{"id":"x","photos":["../../evil.jpg","0123abcd.jpg"]}]}""")
        assertEquals(listOf("0123abcd.jpg"), names.single().photos)
    }

    @Test fun joinsByTheLastEdit() {
        val mine = listOf(Note("a", "Mine", edited = 5), Note("b", "Mine", edited = 5))
        val theirs = listOf(Note("a", "Theirs", edited = 9), Note("b", "Theirs", edited = 1), Note("c", "New"))
        assertEquals(listOf("Theirs", "Mine", "New"), mine.join(theirs).map { it.title })
    }

    @Test fun deletesUnusedPictures() {
        val (a, b) = picture() to picture()
        shelf.tidy(listOf(Note("a", photos = listOf(a))))
        assertTrue(shelf.photo(a).exists()); assertFalse(shelf.photo(b).exists())
    }

    private fun time(text: String) = ZonedDateTime.parse("$text[Europe/Athens]")

    @Test fun offersUsefulTimes() {
        fun offers(now: String) = Times.choices(time(now)).map { "${it.name} ${it.at.toLocalDate()} ${it.at.toLocalTime()}" }
        assertEquals(listOf("This evening 2026-12-23 18:00", "Tomorrow 2026-12-24 09:00", "On Saturday 2026-12-26 10:00"), offers("2026-12-23T09:41+02:00"))
        assertEquals(listOf("In one hour 2026-12-26 00:30", "Tomorrow 2026-12-26 09:00", "On Monday 2026-12-28 09:00"), offers("2026-12-25T23:30+02:00"))
        assertEquals("On Monday 2026-12-28 09:00", offers("2026-12-26T09:41+02:00")[2])
        assertEquals("On Saturday 2027-01-02 10:00", offers("2026-12-27T09:41+02:00")[2])
    }

    @Test fun repeatsAtTheSameHour() {
        val at = time("2026-10-24T09:00+03:00")
        assertNull(Times.next(at, Repeat.Never, at))
        assertEquals("winter time starts that night", time("2026-10-25T09:00+02:00"), Times.next(at, Repeat.Daily, at))
        assertEquals("the phone was off for weeks", time("2026-11-14T09:00+02:00"), Times.next(at, Repeat.Weekly, time("2026-11-10T12:00+02:00")))
    }

    @Test fun saysTimes() {
        val now = time("2026-12-26T09:41+02:00")
        fun say(at: String) = Times.say(time(at), now) { "9:00" }
        assertEquals("Today, 9:00", say("2026-12-26T18:00+02:00")); assertEquals("Tomorrow, 9:00", say("2026-12-27T00:10+02:00"))
        assertEquals("Mon, 9:00", say("2026-12-28T09:00+02:00")); assertEquals("4 Mar 2027, 9:00", say("2027-03-04T09:00+02:00"))
        assertNotNull(say("2026-12-01T09:00+02:00"))
    }
}
