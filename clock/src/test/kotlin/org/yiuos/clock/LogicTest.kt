package org.yiuos.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.DayOfWeek.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class LogicTest {
    private val week = setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY)
    private val now = ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]") // a Saturday
    private fun Alarm.at(from: ZonedDateTime = now, country: String = "GR") = next(from, country)?.toLocalDateTime()?.toString()

    @Test fun findsTheNextRing() {
        assertEquals("2026-12-28T06:30", Alarm(1, 6, 30, week).at())
        assertEquals("2026-12-26T14:00", Alarm(1, 14, 0, DayOfWeek.entries.toSet()).at())
        assertEquals("today is over", "2027-01-02T08:30", Alarm(1, 8, 30, setOf(SATURDAY)).at())
        assertEquals("not again in the same minute", "2027-01-02T09:41", Alarm(1, 9, 41, setOf(SATURDAY)).at())
        assertEquals("2026-12-27T07:00", Alarm(1, 7, 0).fresh(now).at())
        assertEquals("2026-12-26T21:15", Alarm(1, 21, 15).fresh(now).at())
        assertNull("one that rings once does not move to the next day", Alarm(1, 7, 0).fresh(now).at(now.plusDays(2)))
    }

    @Test fun findsPickedDates() {
        val alarm = Alarm(1, 5, 45, dates = setOf("2026-12-20", "2027-02-03", "2027-01-10").map(LocalDate::parse).toSet())
        assertEquals("2027-01-10T05:45", alarm.at()); assertEquals("2027-02-03T05:45", alarm.at(now.plusDays(20))); assertNull(alarm.at(now.plusDays(60)))
    }

    @Test fun leavesOutHolidaysAndOneDay() {
        val alarm = Alarm(1, 6, 30, week, skipHolidays = true)
        val thursday = ZonedDateTime.parse("2026-12-31T10:00+02:00[Europe/Athens]")
        assertEquals("New Year's Day is a Friday", "2027-01-04T06:30", alarm.at(thursday))
        assertEquals("2027-01-01T06:30", alarm.copy(skipHolidays = false).at(thursday))
        assertEquals("another country", "2027-01-06T06:30", alarm.at(ZonedDateTime.parse("2027-01-05T10:00+02:00[Europe/Athens]"), "US"))
        assertEquals("2026-12-29T06:30", alarm.copy(skip = LocalDate.parse("2026-12-28")).at())
        assertNull("no days are left", Alarm(1, 6, 30, dates = setOf(LocalDate.parse("2027-01-01")), skip = LocalDate.parse("2027-01-01")).at())
    }

    @Test fun ringsWhenTheClockJumps() {
        // On 28 March 2027 the clock goes from 3:00 to 4:00 in Greece.
        val night = ZonedDateTime.parse("2027-03-27T20:00+02:00[Europe/Athens]")
        assertEquals("2027-03-28T04:30", Alarm(1, 3, 30, DayOfWeek.entries.toSet()).at(night))
    }

    @Test fun saysDaysAndTimes() {
        assertEquals("Every day", Say.days(Alarm(1, 0, 0, DayOfWeek.entries.toSet()), now))
        assertEquals("Mon to Fri", Say.days(Alarm(1, 0, 0, week), now)); assertEquals("Sat and Sun", Say.days(Alarm(1, 0, 0, setOf(SUNDAY, SATURDAY)), now))
        assertEquals("Mon, Wed", Say.days(Alarm(1, 0, 0, setOf(WEDNESDAY, MONDAY)), now))
        assertEquals("Today", Say.days(Alarm(1, 21, 0).fresh(now), now)); assertEquals("Tomorrow", Say.days(Alarm(1, 7, 0).fresh(now), now))
        assertEquals("Once", Say.days(Alarm(1, 7, 0).fresh(now).copy(on = false), now))
        assertEquals("28 Dec", Say.days(Alarm(1, 7, 0, dates = setOf(LocalDate.parse("2026-12-28"))), now))
        assertEquals("28 Dec and 2 more", Say.days(Alarm(1, 7, 0, dates = setOf("2026-12-28", "2027-01-02", "2027-01-03").map(LocalDate::parse).toSet()), now))
        assertEquals("4 h 19 min", Say.long(259)); assertEquals("1 day 20 h", Say.long(44 * 60 + 49)); assertEquals("2 days", Say.long(48 * 60 + 5)); assertEquals("5 min", Say.long(5)); assertEquals("1 min", Say.long(0)); assertEquals("8 h", Say.long(480))
        assertEquals("06:05", Say.time(6, 5, true)); assertEquals("6:05 am", Say.time(6, 5, false)); assertEquals("12:00 am", Say.time(0, 0, false)); assertEquals("12:30 pm", Say.time(12, 30, false))
    }

    @Test fun plansTheNight() {
        val sleep = Sleep(on = true, bed = 23 * 60, up = 7 * 60, days = week)
        assertEquals(480, sleep.long)
        val night = sleep.night(now, "")!!
        assertEquals("2026-12-27T23:00", night.first.toLocalDateTime().toString()); assertEquals("2026-12-28T07:00", night.second.toLocalDateTime().toString())
        assertEquals("the night that already began", night, sleep.night(night.first.plusHours(3), ""))
        assertNull(sleep.copy(on = false).night(now, "")); assertNull(sleep.copy(days = emptySet()).night(now, ""))
        val late = sleep.copy(bed = 60, up = 9 * 60).night(now, "")!!
        assertEquals("bedtime after midnight", "2026-12-28T01:00", late.first.toLocalDateTime().toString())
    }

    @Test fun countsLaps() {
        var watch = Watch()
        watch = watch.go(1000); assertEquals(5000, watch.ms(6000)); watch = watch.lap(6000); watch = watch.lap(9000); watch = watch.lap(16000)
        assertEquals(listOf(5000L, 3000L, 7000L), watch.laps)
        assertEquals(listOf("Slowest", "Fastest", ""), watch.rows().map { it.note })
        assertEquals(listOf(15000L, 8000L, 5000L), watch.rows().map { it.total })
        watch = watch.stop(17000); assertEquals(16000, watch.ms(99000)); assertFalse(watch.runs)
        watch = watch.go(100000); assertEquals(17000, watch.ms(101000))
        assertEquals("02:44.32", Say.watch(164320)); assertEquals("1:00:00.05", Say.watch(3600050))
        assertEquals("Lap 1\t00:05.00\t00:05.00\nLap 2\t00:03.00\t00:08.00\nLap 3\t00:07.00\t00:15.00", watch.words())
        assertEquals("one lap is neither fast nor slow", "", Watch().go(0).lap(10).rows().single().note)
    }

    @Test fun countsDown() {
        var timer = Timer(1, "Tea", 180_000).go(1000)
        assertEquals(170_000, timer.left(11_000)); timer = timer.pause(11_000); assertEquals(170_000, timer.left(50_000))
        timer = timer.go(50_000).more(50_000); assertEquals(230_000, timer.left(50_000)); assertEquals("the ring starts full again", 230_000, timer.all)
        assertTrue(timer.over(280_000)); assertEquals(0, timer.left(300_000))
        assertEquals("03:00", Say.timer(180_000)); assertEquals("rounded up, so 1 is shown for the last second", "00:01", Say.timer(300)); assertEquals("1:00:00", Say.timer(3_600_000))
    }

    @Test fun keepsEverything() {
        val state = State(
            listOf(Alarm(7, 6, 30, week, name = "Wake \"up\"", group = 3, tone = Tone("bells", 40, false, Buzz.Zigzag), snooze = false, every = 15, times = 0, scene = Scene.Sea, say = true, skipHolidays = true, skip = LocalDate.parse("2026-12-28")),
                Alarm(8, 5, 0, dates = setOf(LocalDate.parse("2027-01-10")), on = false, delete = true), Alarm(9, 5, 0).fresh(now)),
            listOf(Group(3, "Work", setOf(7))), Sleep(true, 60, 500, week, quiet = false, who = Who.Twice, light = false), listOf("Tokyo", "London"),
            listOf(Timer(1, "Tea", 180_000).go(5000), Timer(2, "Eggs", 1000)), Watch().go(5).lap(9), listOf(Preset("Tea", 180)),
            Options(slide = true, early = 60, own = true, first = SUNDAY, country = "US", weather = true, h24 = false, small = true), listOf(Snooze(7, 5, 2)), 99,
        )
        assertEquals(state, State.load(state.save()))
        assertNull(State.load("{ half")); assertNull(State.load(""))
        assertNotNull(State.load("{}"))
    }

    @Test fun findsCities() {
        val cities = Cities(java.io.File("src/main/res/raw/cities.txt").readText())
        assertEquals("Athens", cities.home(ZoneId.of("Europe/Athens")).name)
        assertEquals(listOf("São Paulo"), cities.find("sao pau").map { it.name })
        assertEquals("Thessaloniki", cities.find("thessa").first().name)
        assertTrue(cities.find("greece").map { it.name }.containsAll(listOf("Athens", "Heraklion", "Patras", "Thessaloniki")))
        assertEquals("the name comes before the country", "Athens", cities.find("ath").first().name)
        assertEquals(listOf("Athens", "London", "New York"), cities.find("").take(3).map { it.name }); assertEquals(cities.all.size, cities.find(" ").size)
        assertTrue(cities.all.size > 400); assertEquals("no name twice", cities.all.size, cities.all.map { it.key }.toSet().size)
        for (city in cities.all) { ZoneId.of(city.zone); assertTrue(city.name, city.lat in -90.0..90.0 && city.lon in -180.0..180.0) }
        assertEquals("a zone without a city still has a name", "GMT+03:00", cities.home(ZoneId.of("GMT+03:00")).name)
    }

    @Test fun comparesCities() {
        val new = Cities.City("New York", "United States", "America/New_York", 40.7, -74.0); val tokyo = Cities.City("Tokyo", "Japan", "Asia/Tokyo", 35.7, 139.7)
        val delhi = Cities.City("Delhi", "India", "Asia/Kolkata", 28.6, 77.2)
        assertEquals("7 h behind", Say.ahead(new, now)); assertEquals("7 h ahead", Say.ahead(tokyo, now)); assertEquals("3 h 30 min ahead", Say.ahead(delhi, now))
        assertEquals("Tomorrow, 7 h ahead", Say.ahead(tokyo, now.withHour(20))); assertEquals("Yesterday, 7 h behind", Say.ahead(new, now.withHour(3)))
        assertEquals("Same time", Say.ahead(Cities.City("Athens", "Greece", "Europe/Athens", 38.0, 23.7), now))
        assertFalse(Sun.up(40.7, -74.0, now.toInstant())); assertTrue(Sun.up(38.0, 23.7, now.toInstant())); assertFalse(Sun.up(35.7, 139.7, now.toInstant()))
        assertTrue("summer in the north", Sun.up(70.0, 20.0, ZonedDateTime.parse("2026-06-21T23:30Z").toInstant()))
    }

    @Test fun readsTheWeather() {
        val text = """[{"current":{"temperature_2m":13.6,"weather_code":0,"is_day":1}},{"current":{"temperature_2m":-3.5,"weather_code":73,"is_day":0}}]"""
        assertEquals(mapOf("a" to Weather(14, Sky.Sunny, 5), "b" to Weather(-3, Sky.Snow, 5)), Weather.read(text, listOf("a", "b"), 5))
        assertEquals(mapOf("a" to Weather(9, Sky.Rain, 5)), Weather.read("""{"current":{"temperature_2m":9,"weather_code":61,"is_day":1}}""", listOf("a"), 5))
        assertNull(Weather.read("<html>", listOf("a"), 5)); assertNull(Weather.read("[]", listOf("a"), 5))
        assertEquals("−3°", Weather(-3, Sky.Snow, 5).degrees); assertEquals("Clear", Weather(1, Sky.of(0, false), 5).sky.title)
        val link = Weather.link(listOf(Cities.City("Athens", "Greece", "Europe/Athens", 37.98, 23.72), Cities.City("London", "United Kingdom", "Europe/London", 51.51, -0.13)))
        assertEquals("https://api.open-meteo.com/v1/forecast?latitude=37.98,51.51&longitude=23.72,-0.13&current=temperature_2m,weather_code,is_day", link)
    }
}
