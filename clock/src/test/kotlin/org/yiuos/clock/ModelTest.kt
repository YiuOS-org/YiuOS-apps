package org.yiuos.clock

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files
import java.time.DayOfWeek
import java.time.DayOfWeek.*
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class ModelTest {
    private val folder = Files.createTempDirectory("clock").toFile()
    private var now = ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]")
    private var tick = 1_000_000L
    private var boot = 1
    private var changes = 0
    private fun open() = ClockModel(Shelf(folder), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { now }, { tick }, { boot }) { changes++ }
    private var model = open()
    private val week = setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY)
    private fun go(minutes: Long) { now = now.plusMinutes(minutes); tick += minutes * 60_000 }
    private fun to(time: String) { val new = ZonedDateTime.parse("$time+02:00[Europe/Athens]"); go(java.time.Duration.between(now, new).toMinutes()) }

    @Test fun ringsAndStops() {
        val id = model.keep(Alarm(0, 14, 0, name = "Medicine"))
        assertEquals("2026-12-26T14:00", model.next()!!.at.toLocalDateTime().toString())
        assertTrue(model.wake().rings.isEmpty()); assertNull(model.ring)
        to("2026-12-26T14:00"); assertEquals(listOf(id), model.wake().rings.map { it.id })
        assertEquals("Medicine", model.ring!!.name); assertEquals(3, model.ring!!.snoozes)
        model.stop(); assertNull(model.ring)
        assertFalse("it rings once", model.find(id)!!.on); assertNull(model.next())
        assertTrue(model.wake().rings.isEmpty())
    }

    @Test fun snoozesAsOftenAsAllowed() {
        val id = model.keep(Alarm(0, 14, 0, DayOfWeek.entries.toSet(), every = 10, times = 2))
        to("2026-12-26T14:00"); model.wake(); go(1); model.snooze(); assertNull(model.ring)
        assertEquals("2026-12-26T14:11", model.next()!!.at.toLocalDateTime().toString()); assertNotNull(model.snoozed(id))
        go(10); model.wake(); assertEquals(1, model.ring!!.snoozes); model.snooze(); go(10); model.wake(); assertEquals(0, model.ring!!.snoozes)
        model.snooze(); assertNull("no more snoozes, so it stopped", model.snoozed(id)); assertNull(model.ring)
        assertEquals("2026-12-27T14:00", model.next()!!.at.toLocalDateTime().toString())
        val free = model.keep(Alarm(0, 15, 0, times = 0)); to("2026-12-26T15:00"); model.wake(); assertEquals(-1, model.ring!!.snoozes)
        model.snooze(); model.unsnooze(free); assertNull(model.snoozed(free)); assertFalse(model.find(free)!!.on)
    }

    @Test fun survivesARestart() {
        val id = model.keep(Alarm(0, 14, 0)); to("2026-12-26T14:00"); model.wake(); model.snooze()
        model = open(); boot = 2; assertNotNull(model.snoozed(id)); go(5); assertEquals(1, model.wake().rings.size)
    }

    @Test fun tellsWhatWasMissed() {
        val id = model.keep(Alarm(0, 14, 0, name = "Bus")); val often = model.keep(Alarm(0, 14, 30, DayOfWeek.entries.toSet()))
        to("2026-12-26T18:00"); model = open()
        val woke = model.wake(); assertTrue(woke.rings.isEmpty()); assertEquals(setOf(id, often), woke.missed.map { it.id }.toSet())
        assertFalse(model.find(id)!!.on); assertTrue(model.find(often)!!.on); assertTrue("told once", model.wake().missed.isEmpty())
    }

    @Test fun ringsTogether() {
        model.keep(Alarm(0, 14, 0, name = "Pills")); model.keep(Alarm(0, 14, 0, name = "Bus"))
        to("2026-12-26T14:00"); model.wake(); assertEquals("Pills and Bus", model.ring!!.name); model.stop(); assertTrue(model.state.alarms.none { it.on })
    }

    @Test fun anotherAlarmDuringARing() {
        val first = model.keep(Alarm(0, 14, 0, name = "Pills")); model.keep(Alarm(0, 14, 2, name = "Bus"))
        to("2026-12-26T14:00"); model.wake(); go(2); model.wake(); assertEquals("Bus and Pills", model.ring!!.name)
        model.snooze(); assertNotNull(model.snoozed(first)); assertEquals(2, model.state.snoozes.size)
    }

    @Test fun snoozesByItselfWhenNobodyIsThere() {
        val id = model.keep(Alarm(0, 14, 0, times = 1, snooze = true)); to("2026-12-26T14:00"); model.wake()
        go(10); assertTrue(model.nobody().isEmpty()); assertNotNull(model.snoozed(id)); go(5); model.wake(); go(10)
        assertEquals(listOf(id), model.nobody().map { it.id }); assertNull(model.ring); assertNull(model.snoozed(id))
    }

    @Test fun changesTheClock() {
        model.keep(Alarm(0, 14, 0, DayOfWeek.entries.toSet())); model.wake()
        now = now.minusDays(30); model.clockSet(); assertEquals("2026-11-26T14:00", model.next()!!.at.toLocalDateTime().toString())
        now = now.withZoneSameInstant(java.time.ZoneId.of("Asia/Tokyo")); assertEquals("2026-11-27T14:00", model.next()!!.at.toLocalDateTime().toString())
    }

    @Test fun ringsWhenTheNetworkCorrectsTheTime() {
        val id = model.keep(Alarm(0, 14, 0)); to("2026-12-26T13:59"); model.wake()
        now = now.plusSeconds(65); model.clockSet(); assertEquals(listOf(id), model.wake().rings.map { it.id }); model.stop()
        // Back again, it does not ring twice.
        now = now.minusSeconds(30); model.clockSet(); assertTrue(model.wake().rings.isEmpty()); go(1); assertTrue(model.wake().rings.isEmpty())
    }

    @Test fun doesNotRingTwiceAfterASmallCorrection() {
        model.keep(Alarm(0, 14, 0, DayOfWeek.entries.toSet())); to("2026-12-26T14:00"); model.wake(); model.stop()
        now = now.minusSeconds(30); model.clockSet(); assertEquals("2026-12-27T14:00", model.next()!!.at.toLocalDateTime().toString()); go(1); assertTrue(model.wake().rings.isEmpty())
    }

    @Test fun tellsAlarmsThatTheClockJumpedOver() {
        val id = model.keep(Alarm(0, 14, 0)); val often = model.keep(Alarm(0, 14, 0, DayOfWeek.entries.toSet())); model.wake()
        now = now.withZoneSameInstant(java.time.ZoneId.of("Asia/Tokyo"))
        assertEquals(listOf(id), model.wake().missed.map { it.id }); assertFalse(model.find(id)!!.on); assertTrue(model.find(often)!!.on); assertTrue(model.wake().missed.isEmpty())
        // One that rings or waits is not over.
        val new = model.keep(Alarm(0, now.hour, 50)); go(9); assertEquals(1, model.wake().rings.size); assertTrue(model.wake().missed.isEmpty()); model.snooze(); assertTrue(model.wake().missed.isEmpty()); assertNotNull(model.snoozed(new))
    }

    @Test fun deletesAfterRinging() {
        val id = model.keep(Alarm(0, 14, 0, delete = true)); to("2026-12-26T14:00"); model.wake(); model.stop(); assertNull(model.find(id))
        val dates = model.keep(Alarm(0, 14, 0, dates = setOf(now.toLocalDate().plusDays(1), now.toLocalDate().plusDays(3))))
        to("2026-12-27T14:00"); model.wake(); model.stop(); assertTrue(model.find(dates)!!.on); assertEquals(1, model.find(dates)!!.dates.size)
        to("2026-12-29T14:00"); model.wake(); model.stop(); assertFalse(model.find(dates)!!.on)
    }

    @Test fun skipsOne() {
        val id = model.keep(Alarm(0, 6, 30, week)); model.skip(id)
        assertEquals("2026-12-29T06:30", model.next()!!.at.toLocalDateTime().toString()); assertNotNull(model.find(id)!!.skip)
        model.skip(id); assertEquals("2026-12-28T06:30", model.next()!!.at.toLocalDateTime().toString())
        model.skip(id); to("2026-12-28T06:30"); assertTrue(model.wake().rings.isEmpty()); to("2026-12-29T06:30"); assertEquals(1, model.wake().rings.size)
        model.stop(); assertNull("it is over", model.find(id)!!.skip)
        val once = model.keep(Alarm(0, 21, 0)); model.skip(once); assertFalse("skipping the only one turns it off", model.find(once)!!.on)
    }

    @Test fun switchesAGroup() {
        val group = model.group("Work"); val a = model.keep(Alarm(0, 6, 30, week, group = group)); val b = model.keep(Alarm(0, 6, 45, week, group = group, on = false))
        model.switch(group); assertFalse(model.find(a)!!.on)
        model.switch(group); assertTrue(model.find(a)!!.on); assertFalse("the one that was off stays off", model.find(b)!!.on)
        model.set(a, false); model.switch(group); assertTrue("all were off one by one", model.find(b)!!.on)
        model.move(setOf(a), null); assertNull(model.find(a)!!.group); model.ungroup(group); assertTrue(model.state.groups.isEmpty()); assertNull(model.find(b)!!.group); assertNotNull(model.find(b))
    }

    @Test fun ordersAlarms() {
        val c = model.keep(Alarm(0, 21, 0)); val a = model.keep(Alarm(0, 6, 0)); val b = model.keep(Alarm(0, 14, 0))
        assertEquals(listOf(a, b, c), model.sorted(null).map { it.id })
        model.options { copy(own = true) }; assertEquals(listOf(c, a, b), model.sorted(null).map { it.id })
        model.shift(b, -1); assertEquals(listOf(c, b, a), model.sorted(null).map { it.id }); model.shift(c, -1); assertEquals(listOf(c, b, a), model.sorted(null).map { it.id })
        val copy = model.copy(b)!!; assertEquals(14, model.find(copy)!!.hour); assertEquals(4, model.state.alarms.size); model.delete(setOf(copy, a)); assertEquals(2, model.state.alarms.size)
    }

    @Test fun wakesFromSleep() {
        model.sleep { copy(on = true, bed = 1380, up = 420, days = week, remind = true, light = true) }
        val tasks = model.tasks(); assertEquals("2026-12-27T22:30", tasks.first { it.kind == Kind.Bed }.at.toLocalDateTime().toString())
        assertEquals("2026-12-28T06:50", tasks.first { it.kind == Kind.Light }.at.toLocalDateTime().toString())
        assertFalse(model.asleep()); to("2026-12-27T23:30"); assertTrue(model.asleep()); assertTrue(model.tasks().any { it.kind == Kind.Night && it.at.hour == 7 })
        to("2026-12-28T07:00"); assertEquals(listOf(Alarm.SLEEP), model.wake().rings.map { it.id }); assertFalse(model.asleep()); model.stop(); assertTrue(model.state.sleep.on)
    }

    @Test fun tellsBefore() {
        val id = model.keep(Alarm(0, 14, 0)); assertTrue(model.tasks().none { it.kind == Kind.Early }); model.options { copy(early = 60) }
        val task = model.tasks().single { it.kind == Kind.Early }; assertEquals(13, task.at.hour); assertEquals(id, task.alarm)
        to("2026-12-26T13:10"); assertTrue("only once", model.tasks().none { it.kind == Kind.Early })
    }

    @Test fun runsTimers() {
        val tea = model.start("Tea", 180); model.start("Pasta", 600)
        assertEquals(listOf("Pasta", "Tea"), model.state.timers.map { it.name })
        assertEquals(now.plusMinutes(3).toInstant(), model.tasks().first { it.kind == Kind.Timer }.at.toInstant())
        go(3); assertEquals(listOf("Tea"), model.wake().timers.map { it.name }); assertTrue(model.wake().timers.isEmpty())
        assertEquals("Tea", model.done.single().name); model.more(tea); assertTrue(model.done.isEmpty()); assertEquals(60_000, model.timer(tea)!!.left(tick))
        go(1); model.wake(); model.stopTimers(); assertEquals(listOf("Pasta"), model.state.timers.map { it.name })
    }

    @Test fun timersGoOnAfterARestart() {
        model.start("Pasta", 600); model.watch { go(it) }; go(4)
        // The phone counts from zero again after a restart.
        model = open().also { boot = 2; tick = 5000 }; model = open()
        assertEquals(360_000, model.state.timers.single().left(tick)); assertEquals(240_000, model.state.watch.ms(tick))
    }

    @Test fun keepsADamagedFile() {
        File(folder, "clock.json").writeText("{ half"); model = open(); assertTrue(model.state.alarms.isEmpty())
        assertTrue(folder.listFiles()!!.any { it.name.startsWith("clock.json.damaged") })
    }

    @Test fun choosesCities() {
        model.city("Tokyo, Japan"); model.city("Paris, France"); assertEquals(2, model.state.cities.size); model.shiftCity("Paris, France", -1); assertEquals("Paris, France", model.state.cities.first())
        model.city("Tokyo, Japan"); assertEquals(listOf("Paris, France"), model.state.cities)
    }
}
