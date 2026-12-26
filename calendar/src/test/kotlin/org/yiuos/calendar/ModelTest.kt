package org.yiuos.calendar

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
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.MonthDay
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class ModelTest {
    private val folder = Files.createTempDirectory("calendar").toFile()
    private var now = ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]")
    private fun open() = CalModel(Shelf(folder), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { now }) { }
    private var model = open()
    private fun day(text: String) = LocalDate.parse(text)
    private fun at(text: String) = LocalDateTime.parse(text)
    private fun event(start: String, end: String, rule: String = "", title: String = "Test", tell: List<Int> = emptyList()) = Event(0, "mine", title, at(start), at(end), zone = "Europe/Athens", rule = rule, tell = tell)
    private fun titles(from: String, to: String = from) = model.between(day(from), day(to)).map { it.event.title }
    private fun days(title: String, from: String = "2026-12-01", to: String = "2026-12-31") = model.between(day(from), day(to)).filter { it.event.title == title }.map { "${it.start}" }
    private fun shown(title: String, on: String) = model.between(day(on), day(on)).first { it.event.title == title }
    private fun go(time: String) { now = ZonedDateTime.parse("$time+02:00[Europe/Athens]") }

    @Test fun startsWithCalendarsAndKeepsEvents() {
        assertEquals(listOf("Mine", "Work", "Family", "Birthdays", "Holidays", "Name days"), model.state.cals.map { it.name })
        val id = model.keep(event("2026-12-26T20:30", "2026-12-26T22:30").copy(place = "Avra", people = listOf(Person("Eleni", "1", Answer.Yes)), tell = listOf(60), sticker = "🎂", type = Type.Todo, done = setOf(at("2026-12-26T20:30"))))
        val before = model.find(id); assertTrue(before!!.uid.isNotEmpty()); model.options { copy(second = "Chinese", weeks = true) }
        model = open(); assertEquals(before, model.find(id)); assertEquals("Chinese", model.state.options.second); assertEquals(6, model.state.cals.size)
    }

    @Test fun putsADamagedFileAside() {
        File(folder, "calendar.json").writeText("{broken"); model = open()
        assertEquals(6, model.state.cals.size); assertTrue(folder.listFiles()!!.any { ".damaged" in it.name })
    }

    @Test fun showsHolidaysBirthdaysAndNameDays() {
        assertTrue("Christmas Day" in titles("2026-12-25"))
        model.people = listOf(Contact("Manolis P.", null, null), Contact("Maria", MonthDay.of(12, 14), 1990))
        assertTrue("off until the person allows Contacts", "Name day: Manolis P." !in titles("2026-12-26"))
        model.show("names", true); model.show("birthdays", true)
        assertTrue("Name day: Manolis P." in titles("2026-12-26")); assertEquals(listOf("Maria’s birthday, 36"), titles("2026-12-14"))
        model.show("holidays", false); assertEquals(emptyList<String>(), titles("2026-12-25"))
        val other = model.addCountry("DE"); assertTrue(titles("2026-10-03").isNotEmpty()); assertEquals("Holidays", model.cal(other)!!.name.substringBefore(" "))
    }

    @Test fun ordersADay() {
        model.keep(event("2026-12-26T14:00", "2026-12-26T15:00", title = "Bake")); model.keep(event("2026-12-26T11:00", "2026-12-26T12:00", title = "Coffee")); model.keep(event("2026-12-24T00:00", "2026-12-27T00:00", title = "Trip").copy(allDay = true)); model.show("holidays", false)
        assertEquals(listOf("Trip", "Coffee", "Bake"), titles("2026-12-26"))
        // Past midnight: last on its first day, first on the next.
        model.keep(event("2026-12-26T23:00", "2026-12-27T02:00", title = "Party")); model.keep(event("2026-12-27T01:00", "2026-12-27T03:00", title = "Taxi")); assertEquals(listOf("Trip", "Coffee", "Bake", "Party"), titles("2026-12-26")); assertEquals(listOf("Party", "Taxi"), titles("2026-12-27"))
    }

    // One of a row

    private fun gym() = model.keep(event("2026-12-01T18:00", "2026-12-01T19:00", "FREQ=WEEKLY", "Gym")).let { model.find(it)!! }

    @Test fun changesOnlyOne() {
        gym(); val one = shown("Gym", "2026-12-08")
        model.change(one, one.event.copy(title = "Swim", start = at("2026-12-09T18:00"), end = at("2026-12-09T19:00")), Which.One)
        assertEquals(listOf("2026-12-01T18:00", "2026-12-15T18:00", "2026-12-22T18:00", "2026-12-29T18:00"), days("Gym")); assertEquals(listOf("2026-12-09T18:00"), days("Swim"))
        assertEquals("", shown("Swim", "2026-12-09").event.rule)
        model.delete(shown("Swim", "2026-12-09"), Which.One); assertEquals(4, days("Gym").size); assertTrue(days("Swim").isEmpty())
        model.undo(); assertEquals(1, days("Swim").size)
    }

    @Test fun changesThisAndLaterOnes() {
        gym(); val third = shown("Gym", "2026-12-15")
        model.change(third, third.event.copy(title = "Yoga", start = at("2026-12-15T20:00"), end = at("2026-12-15T21:00")), Which.Later)
        assertEquals(listOf("2026-12-01T18:00", "2026-12-08T18:00"), days("Gym")); assertEquals(listOf("2026-12-15T20:00", "2026-12-22T20:00", "2026-12-29T20:00"), days("Yoga"))
        model.delete(shown("Yoga", "2026-12-22"), Which.Later); assertEquals(listOf("2026-12-15T20:00"), days("Yoga", to = "2027-02-01"))
        val counted = model.keep(event("2026-11-02T10:00", "2026-11-02T11:00", "FREQ=DAILY;COUNT=5", "Pill")); val second = shown("Pill", "2026-11-03")
        model.change(second, second.event.copy(title = "Pills"), Which.Later); assertEquals(1, days("Pill", "2026-11-01").size); assertEquals("five in all", 4, days("Pills", "2026-11-01").size); assertNotNull(model.find(counted))
    }

    @Test fun changesAll() {
        gym(); val one = shown("Gym", "2026-12-08"); model.change(one, one.event.copy(title = "Swim"), Which.One); val two = shown("Gym", "2026-12-15"); model.delete(two, Which.One)
        val last = shown("Gym", "2026-12-22"); model.change(last, last.event.copy(start = at("2026-12-23T19:00"), end = at("2026-12-23T20:30")), Which.All)
        assertEquals("all move by a day and an hour", listOf("2026-12-02T19:00", "2026-12-23T19:00", "2026-12-30T19:00"), days("Gym")); assertEquals("the changed one stays", 1, days("Swim").size)
        model.delete(shown("Gym", "2026-12-23"), Which.All); assertTrue(days("Gym").isEmpty()); assertTrue(days("Swim").isEmpty()); model.undo(); assertEquals(3, days("Gym").size); assertEquals(1, days("Swim").size)
    }

    // To-dos and the bin

    @Test fun carriesToDosOver() {
        val id = model.keep(event("2026-12-24T00:00", "2026-12-25T00:00", title = "Pay").copy(type = Type.Todo, allDay = true)); model.show("holidays", false)
        val late = model.between(day("2026-12-20"), day("2026-12-31")).single(); assertTrue(late.late); assertEquals(day("2026-12-26"), late.day)
        model.tick(late); assertTrue(model.find(id)!!.done.isNotEmpty()); assertEquals("a done one goes back to its day", day("2026-12-24"), model.between(day("2026-12-20"), day("2026-12-31")).single().day)
    }

    @Test fun keepsTheBinFor30Days() {
        val id = model.keep(event("2026-12-26T20:30", "2026-12-26T22:30")); model.delete(shown("Test", "2026-12-26"), Which.All)
        assertEquals(listOf(id), model.bin().map { it.id }); assertFalse("Test" in titles("2026-12-26")); model.restore(id); assertTrue("Test" in titles("2026-12-26"))
        model.delete(shown("Test", "2026-12-26"), Which.All); go("2027-01-26T09:00"); model = open(); assertTrue(model.bin().isEmpty())
    }

    @Test fun searches() {
        gym(); model.keep(event("2026-06-03T00:00", "2026-06-04T00:00", title = "Trip to Chania").copy(allDay = true, notes = "Take the ferry")); model.people = listOf(Contact("Eleni", MonthDay.of(6, 3), null)); model.show("birthdays", true)
        assertEquals(listOf("Trip to Chania"), model.search("FERRY", null).map { it.event.title }); assertEquals("the next one of a row", "2026-12-29T18:00", "${model.search("gym", null).single().start}")
        assertEquals(1, model.search("elen", "birthdays").size); assertTrue(model.search("elen", "mine").isEmpty()); assertTrue(model.search(" ", null).isEmpty())
    }

    // Reminders

    @Test fun remindsInTime() {
        val id = model.keep(event("2026-12-26T20:30", "2026-12-26T22:30", tell = listOf(60, 10))); model.keep(event("2026-12-28T00:00", "2026-12-29T00:00", title = "Bank", tell = listOf(1440)).copy(allDay = true))
        assertTrue(model.due().isEmpty()); assertEquals("2026-12-26T19:30", "${model.nextBell()}")
        go("2026-12-26T19:30"); assertEquals(listOf(id), model.due().map { it.event.id }); assertTrue("told once", model.due().isEmpty()); assertEquals("2026-12-26T20:20", "${model.nextBell()}")
        model.snooze(id, at("2026-12-26T20:30"), 10); assertEquals("2026-12-26T19:40", "${model.nextBell()}"); go("2026-12-26T19:40"); assertEquals(1, model.due().size); assertEquals("2026-12-26T20:20", "${model.nextBell()}")
        go("2026-12-27T09:00"); assertEquals("those of a whole day come at nine, and one that is over does not come late", listOf("Bank"), model.due().map { it.event.title })
    }

    @Test fun keepsReminding() {
        model.options { copy(again = true) }; val id = model.keep(event("2026-12-26T10:00", "2026-12-26T11:00", tell = listOf(10))); go("2026-12-26T09:50"); model.due()
        assertEquals("2026-12-26T09:55", "${model.nextBell()}"); go("2026-12-26T09:55"); assertEquals(1, model.due().size); model = open(); assertEquals("2026-12-26T10:00", "${model.nextBell()}")
        model.answered(id, at("2026-12-26T10:00")); assertNull(model.nextBell())
    }

    @Test fun saysNothingAboutDoneOrDeclined() {
        val todo = model.keep(event("2026-12-26T12:00", "2026-12-26T12:00", tell = listOf(0)).copy(type = Type.Todo)); model.keep(event("2026-12-26T13:00", "2026-12-26T14:00", tell = listOf(0)).copy(answer = Answer.No, host = "x@example.com"))
        assertEquals("2026-12-26T12:00", "${model.nextBell()}"); model.tick(model.shown(model.find(todo)!!, at("2026-12-26T12:00"))); assertNull(model.nextBell())
        assertEquals(2, titles("2026-12-26").count { it == "Test" }); model.options { copy(hide = true) }; assertEquals(1, titles("2026-12-26").count { it == "Test" })
    }

    // Files and calendars

    @Test fun savesAndBringsBackEverything() {
        model.shelf.paper("a.pdf").apply { parentFile!!.mkdirs(); writeText("ticket") }
        gym(); model.keep(event("2026-12-26T20:30", "2026-12-26T22:30").copy(cal = "work", files = listOf(Paper("Booking.pdf", "a.pdf", 6)))); val own = model.addCal("Club", 0xFF00838F.toInt()); model.keep(event("2026-12-27T20:30", "2026-12-27T22:30", title = "Match").copy(cal = own))
        val file = model.export()
        val other = CalModel(Shelf(Files.createTempDirectory("other").toFile()), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { now }) { }
        assertEquals(3, other.bring(file, "mine")); assertEquals("a second time brings nothing new", 0, other.bring(file, "mine")); assertNull(other.bring("<html>", "mine"))
        val all = other.state.events.associateBy { it.title }; assertEquals("work", all["Test"]!!.cal); assertEquals("Club", other.cal(all["Match"]!!.cal)!!.name); assertEquals("ticket", other.shelf.paper(all["Test"]!!.files.single().kept).readText())
        other.removeCal(all["Match"]!!.cal); assertNull(other.cal(all["Match"]!!.cal)); assertTrue(other.state.events.none { it.title == "Match" })
    }

    @Test fun readsAWebCalendar() {
        val id = model.addWeb("https://example.com/a.ics", "School"); val event = event("2026-12-28T10:00", "2026-12-28T11:00", title = "Match").copy(uid = "m")
        model.webRead(id, listOf(event), "tag"); model.webRead(id, listOf(event, event.copy(uid = "n", title = "Play")), "tag 2")
        assertEquals(listOf("Match", "Play"), titles("2026-12-28").sorted()); assertTrue(model.locked(shown("Match", "2026-12-28").event)); assertEquals("tag 2", model.cal(id)!!.tag)
    }
}
