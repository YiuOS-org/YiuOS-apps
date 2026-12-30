package org.yiuos.recorder

import org.yiuos.shared.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.nio.file.Files
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class TapeTest {
    private val now = ZonedDateTime.parse("2026-12-27T09:41+02:00[Europe/Athens]")
    private fun at(text: String) = ZonedDateTime.parse("$text+02:00[Europe/Athens]").toInstant().toEpochMilli()
    private val tape = Tape("a", "Physics lecture 9", at("2026-12-27T08:15"), 2_900_000, "School", listOf(Mark(312_000, "Formula for the test"), Mark(1_204_000, "Homework, page 88")), words = listOf(Line(0, 4000, "Καλημέρα σε όλους."), Line(4000, 9000, "Today we talk about light.")), language = "el")

    @Test fun saysTimesAndDays() {
        assertEquals("48:20", time(2_900_000)); assertEquals("00:41", time(41_900)); assertEquals("1:02:03", time(3_723_000))
        assertEquals("Today, 8:15", day(tape.at, now) { "8:15" }); assertEquals("Yesterday, 22:04", day(at("2026-12-26T22:04"), now) { "22:04" })
        assertEquals("24 December, 11:30", day(at("2026-12-24T11:30"), now) { "11:30" }); assertEquals("3 May 2025, 9:00", day(at("2025-05-03T09:00"), now) { "9:00" })
    }

    @Test fun isFoundByNameDayMarkAndWords() {
        for (typed in listOf("physics", "today", "homework", "καλημερα", "light", "PHYSICS homework", "")) assertTrue(typed, tape.has(typed, "Today, 8:15"))
        assertFalse(tape.has("chemistry", "Today, 8:15"))
    }

    @Test fun marksMoveWithACut() {
        val kept = tape.cut(listOf(300_000L..1_900_000L)); assertEquals(1_600_000L, kept.length); assertEquals(listOf(12_000L, 904_000L), kept.marks.map { it.at })
        assertTrue("words outside are gone", kept.words.isEmpty())
        val out = tape.cut(listOf(0L..2_000L, 1_000_000L..2_900_000L)); assertEquals(1_902_000L, out.length); assertEquals(listOf(206_000L), out.marks.map { it.at }); assertEquals("Homework, page 88", out.marks.single().name)
        assertEquals(listOf(0L..10L, 90L..100L), rest(10L..90L, 100)); assertEquals(listOf(0L..60L), rest(60L..100L, 100)); assertEquals(emptyList<LongRange>(), rest(0L..100L, 100))
    }

    @Test fun joinsMarksAndWords() {
        val other = Tape("b", "Second", 5, 10_000, marks = listOf(Mark(1000, "Here")), words = listOf(Line(0, 1000, "And")))
        val both = tape.join(listOf(other)); assertEquals(2_910_000L, both.length); assertEquals(2_901_000L, both.marks.last().at); assertEquals(2_900_000L, both.words.last().from); assertEquals("Physics lecture 9, joined", both.name)
    }

    @Test fun givesTheWordsAsText() {
        assertEquals("Καλημέρα σε όλους. Today we talk about light.", tape.text())
        assertEquals("a long silence starts a paragraph", "One.\n\nTwo.", tape.copy(words = listOf(Line(0, 1000, "One."), Line(5000, 6000, "Two."))).text())
        assertEquals("05:12 Formula for the test\n20:04 Homework, page 88", tape.markText())
    }

    @Test fun cleansWhatTheEarMadeUp() {
        assertEquals(listOf("Hello there."), Words.clean(listOf(Line(0, 1000, " Hello there. "), Line(1, 2, "[Music]"), Line(1, 2, "(χειροκρότημα)"), Line(3, 4, "Υπότιτλοι AUTHORWAVE"), Line(3, 4, " ♪ ♪"), Line(5, 6, ""))).map { it.text })
        assertEquals("the same words again and again are said once", 2, Words.clean(List(9) { Line(it * 1000L, it * 1000L + 900, "Ναι, ναι.") }).size)
    }

    @Test fun keepsEverything() {
        val shelf = Shelf(Files.createTempDirectory("tape").toFile())
        assertEquals(emptyList<Tape>(), shelf.load()); assertTrue(shelf.save(listOf(tape, tape.copy(id = "b", binned = 9, kind = "wav", skipped = 700)))); assertEquals(listOf(tape, tape.copy(id = "b", binned = 9, kind = "wav", skipped = 700)), shelf.load())
        shelf.levels("a", byteArrayOf(1, 2)); assertArrayEquals(byteArrayOf(1, 2), shelf.levels("a")); assertEquals(0, shelf.levels("none").size)
        shelf.sound(tape).writeText("x"); shelf.sound(tape.copy(id = "z")).writeText("x"); shelf.part.writeText("half"); shelf.tidy(listOf(tape))
        assertTrue(shelf.sound(tape).exists()); assertFalse(shelf.sound(tape.copy(id = "z")).exists()); assertTrue("a recording that ended suddenly is not thrown away", shelf.part.exists())
    }

    @Test fun aNameIsAGoodFileName() { assertEquals("Idea 1-2 a.b", fileName(" Idea 1/2: a.b. ")); assertEquals("Recording", fileName("///")) }

    @Test fun ideasForNames() {
        assertEquals("Physics lecture 10", nextName("Physics lecture 9")); assertEquals("Guitar 2", nextName("Guitar")); assertEquals("Take 100", nextName("Take 99"))
    }
    @Test fun yourOwnVoiceComesFirst() = assertEquals(listOf("en-US", "en-JM", "en-GB", "el-GR"), listOf("el-GR", "en-JM", "en-GB", "en-US").map(java.util.Locale::forLanguageTag).sortedWith(nearest(java.util.Locale.US) { it }).map { it.toLanguageTag() })
}
