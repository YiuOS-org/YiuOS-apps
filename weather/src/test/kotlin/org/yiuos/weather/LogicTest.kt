package org.yiuos.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class) @Config(application = android.app.Application::class)
class LogicTest {
    private val s = Sample(); private val say = Say(Options(), true)
    private val f get() = s.forecast()

    @Test fun onlyARoughPlaceLeavesThePhone() {
        val link = Service.forecast(Place("a", "Home", 37.98381, 23.72754))
        assertTrue(link, link.startsWith("https://api.open-meteo.com/v1/forecast?latitude=38.00&longitude=23.75&")); assertFalse("elevation" in link)
        assertTrue(Service.air(Place("a", "Home", 37.98381, 23.72754)).startsWith("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=38.00&longitude=23.75&"))
        // Near the edges of the map
        assertTrue("longitude=-180.00" in Service.forecast(Place("a", "", -89.99, -179.99))); assertTrue("latitude=-90.00" in Service.forecast(Place("a", "", -89.99, -179.99)))
        // The height of a town is no secret, and it makes the degrees right.
        assertTrue("elevation=32" in Service.forecast(Place("a", "Naxos", 37.1, 25.37, high = 32)))
    }

    @Test fun findsPlacesInTheLettersYouType() {
        assertEquals("https://geocoding-api.open-meteo.com/v1/search?name=S%C3%A3o+Paulo&count=8&language=en&format=json", Service.search(" São Paulo "))
        assertTrue("language=el" in Service.search("Νάξος"))
        val found = Service.found("""{"results":[{"id":256632,"name":"Naxos","latitude":37.10556,"longitude":25.37639,"elevation":32.0,"feature_code":"PPLA3","country_code":"GR","timezone":"Europe/Athens","country":"Greece","admin1":"South Aegean"},{"id":1,"name":"Nowhere","latitude":1.0,"longitude":2.0}]}""")!!
        assertEquals(listOf("Naxos", "Nowhere"), found.map { it.name }); assertEquals("Greece, South Aegean", found[0].where); assertEquals("", found[1].where); assertEquals(32, found[0].high); assertEquals("256632", found[0].id)
        assertEquals(emptyList<Place>(), Service.found("""{"generationtime_ms":0.2}""")); assertNull(Service.found("<html>")); assertNull(Service.found("""{"error":true,"reason":"x"}"""))
    }

    @Test fun readsTheAnswer() {
        assertEquals(ZoneId.of("Europe/Athens"), f.zone); assertEquals(6, f.days.size); assertEquals(14.0, f.now(s.time(9, 41)).warm, .01)
        // What the service says for the hour before belongs to the hour in which it falls.
        val five = f.hours.first { it.at == s.at(0, 17) }; assertEquals(85, five.chance); assertEquals(1.8, five.wet, .01); assertEquals(Kind.Rain, five.kind); assertEquals(14.0, five.warm, .01)
        assertEquals(18, f.air!!.index); assertEquals(4.0, f.air!!.pollen["Grass"]!!, .01)
        assertNull(Service.read("""{"error":true,"reason":"Daily API request limit exceeded."}""", 0)); assertNull(Service.read("<html>no", 0)); assertNull(Service.readAir("{}")?.index)
        // Where there is no word on pollen
        assertNull(Service.readAir(s.air(olive = null))!!.pollen["Olive"])
    }

    @Test fun anOldAnswerStillKnowsTheHour() {
        val then = f.now(s.time(18, 10)); assertEquals(13.0, then.warm, .01); assertEquals(Kind.Rain, then.kind)
        assertEquals(s.at(0, 18), f.ahead(s.time(18, 10)).first().at)
        assertEquals(listOf("Today", "Tuesday"), f.daysAhead(s.time(1, 0, 1)).take(2).map { say.day(it, s.time(1, 0, 1), s.zone) })
        assertTrue(f.over(s.time(9, 0, 9)))
    }

    @Test fun tellsWhatToTake() {
        assertEquals("Take an umbrella. Rain likely at 17:00" to "It stops around 21:00", Advice.main(f, s.time(9, 41), say))
        assertEquals("Take an umbrella. It is raining" to "It stops around 21:00", Advice.main(f, s.time(18, 10), say))
        assertEquals("Rain at 17:00", Advice.short(f, s.time(9, 41), say)); assertEquals("Raining until 21:00", Advice.short(f, s.time(18, 10), say)); assertEquals("From 17 to 21", Advice.umbrella(f, s.time(9, 41), say))
        // After the rain
        val evening = Advice.main(f, s.time(21, 30), say); assertTrue(evening.first, evening.first.startsWith("Dry")); assertEquals("Rain again on Thursday at 8:00", evening.second); assertNull(Advice.umbrella(f, s.time(21, 30), say))
        assertEquals("Dry this evening", Advice.short(f, s.time(21, 30), say))
    }

    private fun dry(change: Sample.One.() -> Unit = {}): Forecast { for (h in s.hours) { h.chance = 0; h.wet = .0; h.code = 1; h.change() }; return s.forecast() }

    @Test fun tellsAboutColdHeatAndWind() {
        val now = s.time(9, 41)
        assertEquals("No rain in the next days", Advice.main(dry(), now, say).second)
        assertEquals("Dry, but windy. Gusts of 72 km/h", Advice.main(dry { gust = 72.0; wind = 41.0 }, now, say).first); assertEquals("Windy, 41 km/h", Advice.short(s.forecast(), now, say))
        s.now.warm = 38.0; assertEquals("Very hot. Stay out of the sun at midday", Advice.main(dry { warm = 38.0; gust = 5.0; wind = 4.0 }, now, say).first)
        s.now.warm = 2.0; assertEquals("Dry and cold. Dress warm", Advice.main(dry { warm = 2.0 }, now, say).first)
        s.now.warm = 20.0; assertEquals("Dry. Take a jacket for the evening", Advice.main(dry { warm = 20.0 }.let { f -> f.copy(hours = f.hours.map { h -> if (say.hourOf(h.at, f.zone) >= 19) h.copy(warm = 12.0, feels = 11.0) else h }) }, now, say).first)
        assertEquals("Dry and mild", Advice.main(dry { warm = 21.0 }, now, say).first)
        for (h in 15..18) s.hours[h].apply { code = 75; chance = 90; wet = 2.0; warm = 0.0 }; assertEquals("Dress warm. Snow likely at 15:00", Advice.main(s.forecast(), now, say).first)
        for (h in 15..18) s.hours[h].apply { code = 95 }; assertEquals("Take an umbrella. Thunderstorm likely at 15:00", Advice.main(s.forecast(), now, say).first)
    }

    @Test fun rainWhileYouSleepNeedsNoUmbrella() {
        for (h in s.hours) { h.chance = 0; h.wet = .0; h.code = 1 }; for (h in 24 + 2..24 + 5) s.hours[h].apply { chance = 90; wet = 2.0; code = 61 }; val f = s.forecast(); val now = s.time(20, 0)
        assertEquals("Rain in the night" to "From 2:00 to 6:00, then it is dry", Advice.main(f, now, say)); assertEquals("Rain in the night", Advice.short(f, now, say)); assertNull(Advice.umbrella(f, now, say)); val face = Face.of(f, now, say); assertEquals("Rain in the night", face.line); assertEquals("Leave it", face.take)
        // Awake in the rain
        assertEquals("Take an umbrella. It is raining", Advice.main(f, s.time(3, 0, 1), say).first)
    }

    @Test fun saysWhatADayIsLike() {
        val f = f; assertEquals("Today, Monday, Tuesday, Wednesday, Thursday", f.daysAhead(s.time(9, 41)).take(5).joinToString { say.day(it, s.time(9, 41), s.zone) })
        assertEquals("Rain from 17 to 21. Take an umbrella", Advice.day(f, f.days[0], say)); assertEquals("Rain from 8 to 14. Take an umbrella", Advice.day(f, f.days[4], say)); assertTrue(Advice.day(f, f.days[1], say).startsWith("Dry"))
        assertEquals(listOf("Morning", "Midday", "Evening", "Night"), f.parts(f.days[1]).map { it.first })
        assertEquals(15.9, f.parts(f.days[1])[1].second.warm, .3)
    }

    @Test fun whatTodayIsGoodFor() {
        val good = Advice.good(f, s.time(9, 41), say)
        assertEquals(listOf(Good("Drying clothes", "Until 16:00", true), Good("A walk", "Dry and mild until 16:00", true), Good("Washing the car", "Rain today, dry from tomorrow", false)), good.map { it.copy(symbol = null) })
        val wet = Advice.good(f, s.time(18, 10), say); assertFalse(wet[0].now); assertEquals("Rain until 21:00", wet[1].why); assertFalse(wet[1].now)
        val late = Advice.good(f, s.time(22, 0), say); assertEquals("Dry again tomorrow from 8:00", late[0].why); assertEquals("Dry until Thursday", late[2].why); assertTrue(late[2].now)
        assertEquals("No rain in the next days", Advice.good(dry(), s.time(9, 41), say)[2].why)
    }

    @Test fun showsNumbersTheWayYouLike() {
        assertEquals("14°", say.warm(13.6)); assertEquals("0°", say.warm(-.4)); assertEquals("−3°", say.warm(-3.0)); assertEquals("18 km/h", say.wind(18.2)); assertEquals("2.6 mm", say.wet(2.6)); assertEquals("0 mm", say.wet(.0))
        val other = Say(Options(fahrenheit = true, wind = "Beaufort", inches = true), false)
        assertEquals("57°", other.warm(14.0)); assertEquals("Beaufort 3", other.wind(18.0)); assertEquals("0.10 in", other.wet(2.6)); assertEquals("5 m/s", Say(Options(wind = "m/s"), true).wind(18.0)); assertEquals("5:00 PM", other.time(s.at(0, 17), s.zone)); assertEquals("5 PM", other.hour(s.at(0, 17), s.zone)); assertEquals("17", say.hour(s.at(0, 17), s.zone)); assertEquals("8:00", say.time(s.at(0, 8), s.zone))
        assertEquals(listOf(0, 1, 4, 8, 12), listOf(.5, 3.0, 25.0, 70.0, 130.0).map(Say::beaufort))
        assertEquals("north", say.from(355)); assertEquals("south-west", say.from(225)); assertEquals("9 h 34 min", say.long(9 * 3600 + 34 * 60L))
        assertEquals("2, low", say.sun(2.2)); assertEquals("11, extreme", say.sun(11.0)); assertEquals("Good", say.air(18)); assertEquals("Poor", say.air(68)); assertEquals("None", say.pollen("Olive", .0)); assertEquals("Low", say.pollen("Grass", 4.0)); assertEquals("High", say.pollen("Grass", 60.0))
    }

    @Test fun whatTheWidgetsSay() {
        val face = Face.of(f, s.time(9, 41), say); assertEquals("14°", face.warm); assertEquals("Take an umbrella. Rain at 17:00", face.line); assertEquals("Rain at 17:00", face.short); assertEquals("Take it" to "From 17 to 21", face.take to face.time); assertEquals("Rain in 7 hours" to Kind.Rain, face.strip to face.kind)
        assertEquals(listOf("12", "15", "17", "20"), face.hours.map { it.name }); val dry = Face.of(f, s.time(21, 30), say); assertEquals("Leave it" to "Dry this evening", dry.take to dry.time); assertEquals("Dry this evening", dry.strip); assertEquals(4, dry.hours.size); assertEquals("Raining until 21:00", Face.of(f, s.time(18, 10), say).strip); assertEquals("Rain in half an hour", Face.of(f, s.time(16, 30), say).strip); assertEquals("Rain in an hour", Face.of(f, s.time(15, 50), say).strip)
    }

    @Test fun whatTheTimeIsThere() {
        val tokyo = ZoneId.of("Asia/Tokyo"); assertEquals("16:41 there", say.there(tokyo, s.zone, s.time(9, 41))); assertEquals("Same time", say.there(ZoneId.of("Europe/Helsinki"), s.zone, s.time(9, 41)))
    }

    // Notices
    private val on = Options(rain = true, morning = true, strong = true)
    private fun due(f: Forecast, at: Long, told: Set<String> = emptySet(), o: Options = on) = Notices.due(f, "Athens", o, told, at, say)

    @Test fun tellsAnHourBeforeItRainsAndOnlyOnce() {
        assertEquals(emptyList<Notice>(), due(f, s.time(15, 50))); val one = due(f, s.time(16, 1)).single()
        assertEquals("Rain at 17:00", one.title); assertEquals("Athens. Take an umbrella. It stops around 21:00", one.text)
        assertEquals(emptyList<Notice>(), due(f, s.time(16, 20), setOf(one.key))); assertEquals(emptyList<Notice>(), due(f, s.time(16, 1), o = on.copy(rain = false)))
        // It already rains
        assertEquals(emptyList<Notice>(), due(f, s.time(17, 30)))
        // The next forecast moves it by an hour
        s.hours[17].apply { chance = 10; wet = .0; code = 3 }; assertEquals(emptyList<Notice>(), due(s.forecast(), s.time(17, 5), setOf(one.key)))
        // Not at night
        for (h in 48 + 3..48 + 5) s.hours[h].apply { chance = 90; wet = 3.0 }; assertEquals(emptyList<Notice>(), due(s.forecast(), s.time(2, 5, 2)))
        // An old answer tells nothing.
        assertEquals(emptyList<Notice>(), due(Sample().let { x -> x.forecast(x.time(9, 30, -3)) }, s.time(16, 1)))
    }

    @Test fun oneLineInTheMorning() {
        assertEquals(emptyList<Notice>(), due(f, s.time(7, 29))); val one = due(f, s.time(7, 31)).single(); assertEquals("Take an umbrella. Rain likely at 17:00", one.title); assertEquals("Athens. High 17°, low 8°", one.text)
        assertEquals(emptyList<Notice>(), due(f, s.time(7, 40), setOf(one.key))); assertEquals(emptyList<Notice>(), due(f, s.time(10, 0)))
    }

    @Test fun strongWindHeatAndFrost() {
        s.hours[24 + 12].gust = 82.0; val one = due(s.forecast(), s.time(14, 0)).single(); assertEquals("Strong wind tomorrow at 12:00", one.title); assertEquals("Athens. Gusts of 82 km/h. From the forecast, not an official warning", one.text)
        assertEquals(emptyList<Notice>(), due(s.forecast(), s.time(15, 0), setOf(one.key))); s.hours[24 + 12].gust = 20.0
        for (h in 24 + 2..24 + 6) s.hours[h].warm = -3.0; assertEquals("Frost tomorrow at 2:00", due(s.forecast(), s.time(14, 0)).single().title)
        for (h in 24 + 2..24 + 6) s.hours[h].warm = 5.0; for (h in 24 + 11..24 + 16) s.hours[h].warm = 41.0; assertEquals("Great heat tomorrow", due(s.forecast(), s.time(14, 0)).single().title)
    }

    @Test fun knowsWhenToLookAgain() {
        assertEquals(s.time(16, 0), Notices.next(f, on.copy(morning = false), emptySet(), s.time(9, 41))); assertEquals(s.time(7, 30, 1), Notices.next(f, on, emptySet(), s.time(16, 30))); assertNull(Notices.next(f, Options(rain = false, morning = false), emptySet(), s.time(9, 41)))
    }
}
