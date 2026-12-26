package org.yiuos.notes

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.nio.file.Files
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class ModelTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val folder: File = Files.createTempDirectory("notes").toFile()
    private var now = ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]")
    private var told = 0
    private fun open() = NotesModel(Shelf(folder), Settings(context), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { now }) { told++ }
    private val model = open()

    private fun list(vararg names: String) = model.create(list = true).also { for (name in names) model.addItem(it, name) }
    private fun names(id: String) = model.find(id)!!.items!!.map { it.text }

    @Test fun keepsNotesAndForgetsEmptyOnes() {
        val note = model.create(list = false)
        model.edit(note, typing = true) { it.copy(text = "Hello") }
        val empty = model.create(list = false)
        model.leave(empty)
        assertNull(model.find(empty))
        runBlocking { model.flush() }
        assertEquals("Hello", open().find(note)!!.text)
    }

    @Test fun undoTakesBackWholeWordsAndTicks() {
        val note = model.create(list = false)
        for (text in listOf("O", "On", "One")) model.edit(note, typing = true) { it.copy(text = text) }
        now = now.plusSeconds(5)
        for (text in listOf("One t", "One two")) model.edit(note, typing = true) { it.copy(text = text) }
        model.turn(note)
        assertEquals(listOf("One two"), names(note))
        model.undo(note); assertEquals("One two", model.find(note)!!.text)
        model.undo(note); assertEquals("One", model.find(note)!!.text)
        model.undo(note); assertEquals("", model.find(note)!!.text)
        assertFalse(model.canUndo(note)); model.undo(note)
    }

    @Test fun undoLeavesThePinAlone() {
        val note = list("Oil"); model.edit(note) { it.copy(pinned = true) }; model.addItem(note, "Lemons"); model.undo(note)
        assertEquals(listOf("Oil"), names(note)); assertTrue(model.find(note)!!.pinned)
    }

    @Test fun ticksAndClears() {
        val note = list("Oil", " ", "Bread")
        assertEquals("blank things are not added", listOf("Oil", "Bread"), names(note))
        model.tick(note, model.find(note)!!.items!![0].id)
        assertEquals("1 of 2 done", model.find(note)!!.count)
        model.clearDone(note); assertEquals(listOf("Bread"), names(note))
        model.addItem(note, "Oil"); assertEquals("new things never share a number", 2, model.find(note)!!.items!!.map { it.id }.toSet().size)
    }

    @Test fun binKeepsThirtyDays() {
        val (a, b) = list("Old") to list("New")
        model.bin(a); now = now.plusDays(2); model.bin(b)
        assertEquals(28, model.daysLeft(model.find(a)!!)); assertEquals(30, model.daysLeft(model.find(b)!!))
        assertTrue(model.shown().isEmpty())
        now = now.plusDays(28); model.tidy()
        assertNull(model.find(a)); model.restore(b); assertEquals(listOf(b), model.shown().map { it.id })
        model.bin(b); model.emptyBin(); assertNull(model.find(b))
    }

    @Test fun remindsAndRepeats() {
        val (once, daily) = list("Once") to list("Daily")
        val at = now.plusHours(1)
        model.remind(once, at, Repeat.Never); model.remind(daily, at, Repeat.Daily)
        assertEquals(at.toInstant().toEpochMilli(), model.nextReminder())
        assertTrue(model.due().isEmpty())
        now = at
        assertEquals(setOf(once, daily), model.due().map { it.id }.toSet())
        assertNull(model.find(once)!!.remind)
        assertEquals(at.plusDays(1).toInstant().toEpochMilli(), model.nextReminder())
        assertTrue("only once", model.due().isEmpty())
        model.bin(daily); assertNull("nothing from the bin", model.nextReminder())
        now = now.plusDays(3); model.restore(daily)
        assertEquals("not for days in the past", now.plusDays(1).toInstant().toEpochMilli(), model.nextReminder())
    }

    @Test fun locksAgainAfterLeaving() {
        val note = list("Secret"); model.edit(note) { it.copy(locked = true) }
        assertTrue(model.hidden(model.find(note)!!))
        model.unlock(note); assertFalse(model.hidden(model.find(note)!!))
        model.lockAgain(); assertTrue(model.hidden(model.find(note)!!))
        model.settings.lockAll = true; model.lockAgain(); assertTrue(model.closed)
        model.unlock(null); assertFalse(model.closed)
    }

    @Test fun sortsAndFilters() {
        val a = list("a"); now = now.plusMinutes(1); val b = model.create(false); model.edit(b) { it.copy(text = "b") }
        now = now.plusMinutes(1); val c = model.create(false); model.edit(c) { it.copy(text = "c") }; model.edit(a) { it.copy(pinned = true) }
        assertEquals(listOf(a, c, b), model.shown().map { it.id })
        assertEquals(listOf(a), model.shown(Show.Lists).map { it.id })
        model.remind(b, now.plusDays(1), Repeat.Never); assertEquals(listOf(b), model.shown(Show.Reminders).map { it.id })
        assertEquals(listOf(c), model.shown(words = "C").map { it.id })
    }

    @Test fun tellsTheWidgets() { val before = told; list("Oil"); assertTrue(told > before) }
}
