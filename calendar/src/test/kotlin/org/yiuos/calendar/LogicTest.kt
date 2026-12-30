package org.yiuos.calendar

import org.yiuos.shared.NameDays
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class LogicTest {
    private val athens = ZoneId.of("Europe/Athens")
    private fun day(text: String) = LocalDate.parse(text)
    private fun at(text: String) = LocalDateTime.parse(text)
    private fun event(start: String, end: String, rule: String = "") = Event(1, "mine", "Test", at(start), at(end), zone = "Europe/Athens", rule = rule)
    private fun Event.days(from: String, to: String, zone: ZoneId = athens) = times(day(from), day(to), zone).map { "${it.start.toLocalDate()}" }

    // Repeating

    @Test fun repeats() {
        val daily = event("2026-12-01T10:00", "2026-12-01T11:00", "FREQ=DAILY;INTERVAL=2;COUNT=4")
        assertEquals(listOf("2026-12-01", "2026-12-03", "2026-12-05", "2026-12-07"), daily.days("2026-11-01", "2027-01-31"))
        val gym = event("2026-12-02T18:00", "2026-12-02T19:00", "FREQ=WEEKLY;BYDAY=MO,WE;UNTIL=20261216T160000Z")
        assertEquals(listOf("2026-12-02", "2026-12-07", "2026-12-09", "2026-12-14", "2026-12-16"), gym.days("2026-11-01", "2027-01-31"))
        assertEquals(listOf("2026-12-14", "2026-12-16"), gym.days("2026-12-10", "2026-12-20"))
        val end = event("2026-01-31T10:00", "2026-01-31T11:00", "FREQ=MONTHLY")
        assertEquals("a month without the 31st is left out", listOf("2026-01-31", "2026-03-31", "2026-05-31"), end.days("2026-01-01", "2026-06-30"))
        val second = event("2026-01-13T10:00", "2026-01-13T11:00", "FREQ=MONTHLY;BYDAY=2TU")
        assertEquals(listOf("2026-01-13", "2026-02-10", "2026-03-10"), second.days("2026-01-01", "2026-03-31"))
        val last = event("2026-01-30T10:00", "2026-01-30T11:00", "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1")
        assertEquals(listOf("2026-01-30", "2026-02-27", "2026-03-31"), last.days("2026-01-01", "2026-03-31"))
        val thanks = event("2025-11-27T10:00", "2025-11-27T11:00", "FREQ=YEARLY;BYMONTH=11;BYDAY=4TH")
        assertEquals(listOf("2025-11-27", "2026-11-26", "2027-11-25"), thanks.days("2025-01-01", "2027-12-31"))
        assertEquals("far away stays quick", 31, event("1990-01-01T10:00", "1990-01-01T11:00", "FREQ=DAILY").days("2026-12-01", "2026-12-31").size)
        val leap = event("2024-02-29T00:00", "2024-03-01T00:00", "FREQ=YEARLY").copy(allDay = true, type = Type.Birthday)
        assertEquals(listOf("2025-02-28", "2028-02-29"), leap.days("2025-01-01", "2025-12-31") + leap.days("2028-01-01", "2028-12-31"))
        assertEquals("a rule that is not known shows the event once", listOf("2026-12-01"), event("2026-12-01T10:00", "2026-12-01T11:00", "FREQ=SECONDLY").days("2026-12-01", "2026-12-31"))
    }

    @Test fun keepsItsHourInSummerAndElsewhere() {
        val call = event("2026-03-23T10:00", "2026-03-23T11:00", "FREQ=WEEKLY")
        assertEquals(listOf("10:00", "10:00"), call.times(day("2026-03-23"), day("2026-03-30"), athens).map { "${it.start.toLocalTime()}" })
        assertEquals(listOf("04:00", "03:00"), call.times(day("2026-03-23"), day("2026-03-30"), ZoneId.of("America/New_York")).map { "${it.start.toLocalTime()}" })
        val late = event("2026-12-26T00:30", "2026-12-26T01:30")
        assertEquals("it is still the day before in London", listOf("2026-12-25"), late.days("2026-12-25", "2026-12-25", ZoneId.of("Europe/London")))
        val whole = Event(1, "mine", "Trip", at("2026-12-26T00:00"), at("2026-12-29T00:00"), allDay = true, zone = "Europe/Athens")
        assertEquals("whole days stay where they are", listOf("2026-12-26"), whole.days("2026-12-28", "2026-12-28", ZoneId.of("America/New_York")))
        assertTrue(whole.days("2026-12-29", "2026-12-30").isEmpty())
    }

    @Test fun leavesOutSkippedOnes() {
        val gym = event("2026-12-01T18:00", "2026-12-01T19:00", "FREQ=DAILY;COUNT=3").copy(skip = setOf(at("2026-12-02T18:00")))
        assertEquals(listOf("2026-12-01", "2026-12-03"), gym.days("2026-12-01", "2026-12-31"))
    }

    // Writing it like you say it

    private val now = at("2026-12-26T09:41") // a Saturday
    private fun say(text: String) = Sentence.read(text, now)
    private fun told(text: String) = say(text).let { "${it.title} | ${it.day} | ${it.from} ${it.to} | ${it.rule}" }

    @Test fun readsSentences() {
        assertEquals("Dinner with Eleni | 2026-12-27 | 20:30 null | ", told("Dinner with Eleni tomorrow at 20:30"))
        assertEquals("Dentist | 2026-12-28 | 15:00 null | ", told("Dentist on Monday at 3pm"))
        assertEquals("Dentist | 2026-12-28 | 15:30 null | ", told("Monday 3.30 pm dentist"))
        assertEquals("Party | 2026-12-31 | 21:00 23:30 | ", told("Party on 31 December from 21:00 to 23:30"))
        assertEquals("a day that is over means next year", "Trip | 2027-03-05 | null null | ", told("Trip March 5th"))
        assertEquals("Trip | 2028-05-01 | null null | ", told("Trip 1/5/2028"))
        assertEquals("Trip | 2027-05-01 | null null | ", told("Trip 1.5."))
        assertEquals("Meeting | null | 10:00 11:30 | ", told("Meeting 10-11:30"))
        assertEquals("Call | 2026-12-29 | 09:00 09:30 | ", told("Call in 3 days at 9 for 30 min"))
        assertEquals("Gym | 2026-12-28 | 18:00 null | FREQ=WEEKLY;BYDAY=MO,WE", told("Gym every Monday and Wednesday at 18:00"))
        assertEquals("Pay rent | null | null null | FREQ=MONTHLY", told("Pay rent every month"))
        assertEquals("Water plants | null | null null | FREQ=DAILY;INTERVAL=3", told("Water plants every 3 days"))
        assertEquals("Lunch | 2026-12-26 | 12:00 null | ", told("Lunch today at noon"))
        assertEquals("Lunch | 2026-12-28 | null null | ", told("Lunch the day after tomorrow"))
        assertEquals("numbers that are not a time stay", "Buy 12 eggs | null | null null | ", told("Buy 12 eggs"))
        assertEquals("Meet at the station | null | null null | ", told("Meet at the station"))
        assertEquals("Sunday lunch is a day too", "Lunch | 2026-12-27 | null null | ", told("Sunday lunch"))
        assertEquals("the words of a name stay", "Marching band | null | null null | ", told("Marching band"))
        assertEquals("", say("").title); assertTrue(say("Dad's birthday 12 January").birthday); assertTrue(say("Trip all day tomorrow").allDay)
    }

    // Name days

    @Test fun knowsGreekNameDays() {
        assertEquals(day("2026-12-26"), NameDays.on("Manolis Papadopoulos", 2026)); assertEquals(day("2026-12-26"), NameDays.on("Μανώλης", 2026)); assertEquals(day("2026-12-26"), NameDays.on("EMMANOUIL", 2026))
        assertEquals(day("2026-12-06"), NameDays.on("Νίκος Α.", 2026)); assertEquals(day("2026-12-04"), NameDays.on("Varvara", 2026)); assertEquals(day("2026-12-15"), NameDays.on("Lefteris", 2026)); assertEquals(day("2026-12-27"), NameDays.on("Stefanos", 2026))
        assertEquals(day("2026-08-15"), NameDays.on("Maria", 2026)); assertEquals(day("2026-05-21"), NameDays.on("Eleni", 2026))
        assertEquals("George moves when it falls in Lent", day("2026-04-23"), NameDays.on("Giorgos", 2026)); assertEquals(day("2024-05-06"), NameDays.on("Γιώργος", 2024))
        assertNull(NameDays.on("Wolfgang", 2026)); assertNull(NameDays.on("", 2026))
    }

    // Files

    private fun file(events: List<Event>) = Ics.write(events, stamp = "20261226T074100Z")
    @Test fun writesAndReadsFiles() {
        val event = event("2026-12-26T20:30", "2026-12-26T22:30", "FREQ=WEEKLY;BYDAY=SA").copy(
            title = "Dinner, with; Eleni\\", place = "Taverna Avra", notes = "Ask for a table\noutside. " + "Μια πολύ μεγάλη πρόταση. ".repeat(6).trim(), tell = listOf(60, 10), skip = setOf(at("2027-01-02T20:30")),
            people = listOf(Person("Eleni", "eleni@example.com", Answer.Yes)), sticker = "🎂", count = true, uid = "abc")
        val text = file(listOf(event, event.copy(id = 2, title = "Dinner at home", rule = "", skip = emptySet(), instead = at("2027-01-09T20:30"), start = at("2027-01-09T21:00"), end = at("2027-01-09T23:00"))))
        assertTrue(text.split("\r\n").all { it.toByteArray().size <= 75 }); assertTrue(text.contains("BEGIN:VTIMEZONE\r\nTZID:Europe/Athens")); assertTrue(text.contains("RRULE:FREQ=YEARLY;BYMONTH=3;BYDAY=-1SU"))
        val back = Ics.read(text, athens)
        assertEquals(event.copy(id = 0, cal = ""), back[0].copy(id = 0, cal = "", changed = 0)); assertEquals(at("2027-01-09T20:30"), back[1].instead); assertEquals("abc", back[1].uid)
        val whole = Event(3, "mine", "Trip", at("2026-12-26T00:00"), at("2026-12-29T00:00"), allDay = true, tell = listOf(1440), uid = "t")
        assertTrue(file(listOf(whole)).contains("DTSTART;VALUE=DATE:20261226\r\nDTEND;VALUE=DATE:20261229")); assertTrue(file(listOf(whole)).contains("TRIGGER:-PT15H")); assertEquals(whole.copy(id = 0, cal = ""), Ics.read(file(listOf(whole)), athens)[0].copy(id = 0))
        val todo = whole.copy(type = Type.Todo, done = setOf(at("2026-12-26T00:00"))); assertEquals(todo.copy(id = 0, cal = ""), Ics.read(file(listOf(todo)), athens)[0].copy(id = 0))
    }

    @Test fun readsFilesOfOthers() {
        val text = """BEGIN:VCALENDAR
VERSION:2.0
BEGIN:VEVENT
UID:1@example.com
DTSTAMP:20260101T000000Z
DTSTART:20261226T083000Z
DURATION:PT1H30M
SUMMARY;LANGUAGE=en:Coffee
 \, together
X-OTHER;A="b:c":Keep me
CLASS:PRIVATE
STATUS:CONFIRMED
ORGANIZER;CN="Nikos P":mailto:nikos@example.com
ATTENDEE;PARTSTAT=DECLINED;CN=Me:mailto:me@example.com
BEGIN:VALARM
ACTION:DISPLAY
TRIGGER;RELATED=END:PT0S
END:VALARM
BEGIN:VALARM
ACTION:DISPLAY
TRIGGER:-P1DT2H
END:VALARM
END:VEVENT
BEGIN:VTODO
UID:2
SUMMARY:Pay
DUE;VALUE=DATE:20261230
STATUS:COMPLETED
END:VTODO
BEGIN:VEVENT
UID:3
DTSTART;TZID="(UTC+02:00) Athens":nonsense
END:VEVENT
BEGIN:VEVENT
UID:4
DTSTART;TZID=/example.org/Tzfile/America/New_York:20261226T090000
SUMMARY:Far
END:VEVENT
END:VCALENDAR"""
        val all = Ics.read(text, athens)
        assertEquals(listOf("1@example.com", "2", "4"), all.map { it.uid })
        val coffee = all[0]
        assertEquals("Coffee, together", coffee.title); assertEquals(listOf("2026-12-26T10:30"), coffee.times(day("2026-12-26"), day("2026-12-26"), athens).map { "${it.start}" }); assertEquals(1560, coffee.tell.single())
        assertEquals("nikos@example.com", coffee.host); assertEquals(Answer.No, coffee.people.single().answer)
        val again = file(listOf(coffee)); for (line in listOf("X-OTHER;A=\"b:c\":Keep me", "CLASS:PRIVATE", "TRIGGER;RELATED=END:PT0S")) assertTrue(line, again.contains(line))
        assertEquals(Type.Todo, all[1].type); assertTrue(all[1].allDay); assertEquals(1, all[1].done.size)
        assertEquals("America/New_York", all[2].zone); assertEquals("an event without an end takes no time", all[2].start, all[2].end)
        assertTrue(Ics.read("this is no calendar", athens).isEmpty()); assertFalse(Ics.isCalendar("<html>"))
    }

    @Test fun saysTimesInWords() {
        assertEquals("Today", Words.day(day("2026-12-26"), now.toLocalDate())); assertEquals("Tomorrow", Words.day(day("2026-12-27"), now.toLocalDate())); assertEquals("Friday", Words.day(day("2027-01-01"), now.toLocalDate()))
        assertEquals("10 h 49 min", Words.left(now, at("2026-12-26T20:30"))); assertEquals("5 days", Words.left(now, at("2026-12-31T21:00"))); assertEquals("1 day 2 h", Words.left(now, at("2026-12-27T11:41"))); assertEquals("now", Words.left(now, now))
        assertEquals("1 hour before", Words.tell(60, false)); assertEquals("At the time", Words.tell(0, false)); assertEquals("On the day at 09:00", Words.tell(0, true)); assertEquals("1 day before", Words.tell(1440, true)); assertEquals("2 weeks before", Words.tell(20160, false)); assertEquals("1 h 30 min before", Words.tell(90, false))
        assertEquals("Every week on Monday and Wednesday", Words.rule("FREQ=WEEKLY;BYDAY=MO,WE")); assertEquals("Every 2 months", Words.rule("FREQ=MONTHLY;INTERVAL=2")); assertEquals("Every year until 31 December 2027", Words.rule("FREQ=YEARLY;UNTIL=20271231")); assertEquals("Every day, 5 times", Words.rule("FREQ=DAILY;COUNT=5"))
        assertEquals(52, Words.week(day("2026-12-26"), DayOfWeek.MONDAY)); assertEquals(53, Words.week(day("2027-01-01"), DayOfWeek.MONDAY))
    }
}
