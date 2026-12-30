package org.yiuos.recorder

import org.yiuos.shared.*
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.nio.file.Files
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class ModelTest {
    private val context: Context = RuntimeEnvironment.getApplication(); private var now = ZonedDateTime.parse("2026-12-27T09:41+02:00[Europe/Athens]")
    private val folder = Files.createTempDirectory("tape").toFile(); private val shelf = Shelf(folder); private val studio = FakeStudio(); private val said = ArrayList<String>()
    private val options = Options(context.getSharedPreferences("test", 0).apply { edit().clear().commit() })
    private fun model() = RecorderModel(shelf, options, studio, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, folder, { now }, { "9:41" }, { said += it }) { }
    private val model = model()
    private fun record(ms: Long = 60_000): Tape { model.start(); for (at in 100..ms step 100) studio.listener!!.heard(at, 60, 1, 700); model.finish(); return model.tapes.last() }

    @Test fun recordsAndSaves() {
        model.start(); assertTrue(shelf.part.exists()); for (at in 100L..12_000 step 100) studio.listener!!.heard(at, 60, 1, 700)
        assertEquals(12_000L, model.live!!.length); model.markNow(); studio.listener!!.heard(20_000, 60, 1, 700); model.markNow(); model.markNow()
        assertEquals("one moment has one mark", listOf(12_000L, 20_000L), model.live!!.marks.map { it.at }); model.dropMark(12_000)
        assertFalse("starting twice does nothing", model.start()); model.finish()
        val tape = model.tapes.single(); assertNull(model.live); assertEquals("Sunday 27 December, 9:41", tape.name); assertEquals(20_000L, tape.length); assertEquals(listOf(Mark(20_000, "Mark 2")), tape.marks); assertEquals(700L, tape.skipped); assertEquals(tape.id, model.fresh)
        assertEquals("sound", shelf.sound(tape).readText()); assertEquals(121, shelf.levels(tape.id).size); assertEquals(listOf(tape), model().tapes)
    }

    @Test fun pausesByHandAndForACall() {
        model.start(); model.pause(); assertTrue(studio.mic.paused); assertTrue(model.live!!.paused); model.pause(); assertFalse(studio.mic.paused)
        studio.listener!!.ringing(true); assertTrue(model.live!!.ringing); studio.listener!!.ringing(false); model.skipSilence(false); assertFalse(studio.mic.skip)
    }

    @Test fun anEmptyOrBrokenRecordingIsNotKept() {
        model.start(); model.finish(); assertTrue("nothing was heard", model.tapes.isEmpty()); assertEquals("Nothing was heard, so nothing is saved.", said.last()); assertFalse(shelf.part.exists())
        studio.broken = true; model.start(); studio.listener!!.heard(900, 60, 1, 0); model.finish(); assertTrue(model.tapes.isEmpty()); assertTrue("$said", said.last().startsWith("The recording could not"))
    }

    @Test fun savesWhatItHasWhenTheMicrophoneFails() { model.start(); studio.listener!!.heard(5000, 60, 1, 0); studio.listener!!.failed("The phone is full."); assertNull(model.live); assertEquals(5000L, model.tapes.single().length); assertEquals("The phone is full.", said.last()) }

    @Test fun rescuesARecordingAfterASuddenEnd() {
        model.start(); studio.listener!!.heard(4000, 60, 1, 0); model.markNow() // now the phone switches off
        val next = model(); next.rescue(); val tape = next.tapes.single(); assertEquals("Rescued, Sunday 27 December, 9:41", tape.name); assertEquals(5000L, tape.length); assertEquals(4000L, tape.marks.single().at); assertEquals(50, shelf.levels(tape.id).size); assertFalse(shelf.part.exists())
        next.rescue(); assertEquals(1, next.tapes.size)
    }

    @Test fun aNewRecordingNeverOverwritesOneThatWaitsToBeSaved() {
        studio.broken = true; model.start(); studio.listener!!.heard(4000, 60, 1, 0); model.finish(); studio.broken = false
        assertFalse("first the old one is saved", model.start()); assertEquals("Rescued, Sunday 27 December, 9:41", model.tapes.single().name); assertTrue(model.start())
    }

    @Test fun emptyingTheBinLeavesOtherFilesAlone() {
        val one = record(); val made = java.io.File(shelf.sound(one).parentFile, "just being made.m4a").apply { writeText("x") }
        model.bin(setOf(one.id)); model.delete(setOf(one.id)); assertFalse(shelf.sound(one).exists()); assertTrue(made.exists())
    }

    @Test fun stopsByItself() { options.stop = 1; model.start(); studio.listener!!.heard(3_600_000, 60, 1, 0); assertNull(model.live); assertEquals(1, model.tapes.size) }

    @Test fun binsAndBringsBack() {
        val one = record(); now = now.plusSeconds(1); val two = record(); model.bin(setOf(one.id)); assertEquals(listOf(two.id), model.shown().map { it.id }); assertEquals(listOf(one.id), model.binned().map { it.id }); assertEquals(30, model.daysLeft(model.binned()[0]))
        model.back(setOf(one.id)); assertEquals(2, model.shown().size); assertEquals("the newest comes first", two.id, model.shown()[0].id)
        model.bin(setOf(one.id)); now = now.plusDays(29); model.tidy(); assertEquals(1, model.binned().size); now = now.plusDays(2); model.tidy(); assertEquals(0, model.binned().size); assertFalse(shelf.sound(one).exists()); assertTrue(shelf.sound(two).exists())
    }

    @Test fun cutsIntoACopy() {
        val one = record(); model.change(one.id) { it.copy(marks = listOf(Mark(30_000, "Here"))) }; model.cut(one.id, listOf(20_000L..50_000L))
        val copy = model.shown().first { it.id != one.id }; assertEquals("Sunday 27 December, 9:41, cut", copy.name); assertEquals(30_000L, copy.length); assertEquals(10_000L, copy.marks.single().at); assertEquals("make [20000..50000] copy m4a", studio.done.last()); assertEquals(300, shelf.levels(copy.id).size); assertEquals("the original stays", 60_000L, model.find(one.id)!!.length)
    }

    @Test fun joinsInTheOrderTheyWereMade() {
        val one = record(1000); now = now.plusSeconds(5); val two = record(2000); model.join(setOf(two.id, one.id)); val both = model.tapes.last(); assertEquals(3000L, both.length); assertEquals("${one.id}.m4a+${two.id}.m4a", shelf.sound(both).readText()); assertEquals(30, shelf.levels(both.id).size)
    }

    @Test fun playsAndSkipsSilence() {
        val tape = record(); shelf.levels(tape.id, ByteArray(600) { if (it in 100..299) 5 else 60 }); model.open(tape.id); val play = model.play!!; assertFalse(play.on)
        model.toggle(); assertTrue(studio.machine.on); options.quiet = true; studio.machine.at = 11_000; model.tick(); assertTrue("${studio.machine.at}", studio.machine.at in 29_000L..30_000L)
        options.quiet = false; studio.machine.at = 11_000; model.tick(); assertEquals(11_000L, model.play!!.at)
        model.seek(70_000); assertEquals(60_000L, studio.machine.at); model.seek(-5); assertEquals(0L, studio.machine.at)
        assertEquals(listOf(1.5f, 2f, .5f, 1f), List(4) { model.faster(); studio.machine.rate }); model.loud(true); assertTrue(studio.machine.louder)
        studio.machine.end(); assertFalse(model.play!!.on); assertEquals(0L, model.play!!.at)
        model.toggle(); model.start(); assertFalse("the recorder must not record itself", studio.machine.on)
    }

    @Test fun writesDownWhatIsSaid() {
        val tape = record(); model.hear(tape.id, "auto"); val heard = model.find(tape.id)!!; assertEquals(studio.lines, heard.words); assertEquals("el", heard.language); assertNull(model.hearing); assertEquals(1, model.shown("wave").size)
        studio.hold = true; model.hear(tape.id, "en"); assertEquals("what was written before it was stopped stays", 1, model.find(tape.id)!!.words.size)
    }

    @Test fun turnsTextIntoARecording() {
        model.speak("Good morning everyone", "en-1"); val tape = model.tapes.single(); assertEquals("Good morning everyone", tape.name); assertEquals("Good morning everyone", tape.text()); assertEquals(5000L, tape.length); assertEquals("make [0..5000] Good m4a", studio.done.last())
        model.speak("word ".repeat(40), null); assertTrue(model.tapes.last().name.length <= 41)
        assertEquals(listOf("One. Two.", "Three."), PhoneSpeaker.split("One. Two. Three.", 11)); assertEquals(listOf("a".repeat(10), "aa"), PhoneSpeaker.split("a".repeat(12), 10)); assertEquals(emptyList<String>(), PhoneSpeaker.split("  "))
    }

    @Test fun sharesInAnySize() {
        val tape = record(); model.change(tape.id) { it.copy(name = "Physics 1/2", marks = listOf(Mark(20_000, "Here"))) }
        assertEquals("Physics 1-2.m4a", model.pack(tape.id, 0, null).name); assertEquals("the same quality is only copied", "make [0..60000] copy m4a", studio.done.last())
        assertEquals("Physics 1-2.wav", model.pack(tape.id, 20_000, Quality.Best).name); assertEquals("make [20000..60000] Best wav", studio.done.last())
        assertEquals(300_000L, model.size(model.find(tape.id)!!, 0, Quality.Small)); assertEquals(600_000L, model.size(model.find(tape.id)!!, 20_000, Quality.Good))
    }

    @Test fun takesSoundsFromOtherApps() { model.bring("Voice message.ogg", "audio/ogg") { it.write(byteArrayOf(1, 2)) }; val tape = model.tapes.single(); assertEquals("Voice message", tape.name); assertEquals("ogg", tape.kind); assertEquals(5000L, tape.length); assertEquals(2L, shelf.sound(tape).length()) }

    @Test fun whatComesWhileItIsBusyWaits() {
        val slow = kotlinx.coroutines.test.StandardTestDispatcher(); val model = RecorderModel(shelf, options, studio, CoroutineScope(slow), slow, folder, { now }, { "9:41" }, { said += it }) { }
        model.bring("One.m4a", "audio/mp4") { it.write(1) }; model.bring("Two.m4a", "audio/mp4") { it.write(1) }; slow.scheduler.advanceUntilIdle(); assertEquals(listOf("One", "Two"), model.tapes.map { it.name })
    }

    @Test fun findsByGroupAndNamesTheNextOne() {
        val one = record(); model.change(one.id) { it.copy(name = "Physics lecture 9", group = "School") }; val two = record()
        assertEquals(listOf(one.id), model.shown(group = "School").map { it.id }); assertEquals("Physics lecture 10", model.idea("School", two.id)); assertNull(model.idea("Music", two.id))
        model.addGroup(" Work "); model.addGroup("work"); assertEquals(listOf("School", "Ideas", "Music", "Work"), options.groups)
    }
}
