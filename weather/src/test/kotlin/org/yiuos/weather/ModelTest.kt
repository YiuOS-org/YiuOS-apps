package org.yiuos.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(application = android.app.Application::class)
class ModelTest {
    private val kept = HashMap<String, String>(); private val s = Sample(); private var now = s.time(9, 41)
    private val shelf = object : Shelf { override fun load(name: String) = kept[name]; override fun save(name: String, text: String?) { if (text == null) kept.remove(name) else kept[name] = text } }
    private fun open() = WeatherModel(shelf, { now }, { true }, { s.zone })
    private val naxos = Place("1", "Naxos", 37.10556, 25.37639, "Greece", 32); private val tokyo = Place("2", "Tokyo", 35.69, 139.69, "Japan", 44)

    /** Newer Android moves a rough place a little each time. */
    @Test fun aBlurredPlaceIsNoNewPlace() {
        val m = open(); m.here(37.9838, 23.7275, "Athens"); m.take(m.places[0], s.text(), null)
        assertFalse(m.here(37.975, 23.71, "Tavros")); assertFalse(m.here(38.02, 23.76, "Galatsi")); assertNotNull(m.of(m.places[0])); assertEquals("Athens", m.places[0].name); assertTrue(m.here(38.08, 23.82, "Kifisia"))
    }

    @Test fun keepsPlacesAndForecasts() {
        val m = open(); assertNull(m.shown); m.add(naxos); m.add(tokyo); m.add(naxos); assertEquals(listOf("Naxos", "Tokyo"), m.places.map { it.name }); assertEquals("Naxos", m.shown?.name); assertEquals(listOf(naxos, tokyo), m.stale())
        assertTrue(m.take(naxos, s.text(), s.air())); assertEquals(18, m.of(naxos)?.air?.index); assertEquals(listOf(tokyo), m.stale()); m.show(tokyo); m.change(m.options.copy(fahrenheit = true, renew = 3))
        val again = open(); assertEquals(m.places, again.places); assertEquals("Tokyo", again.shown?.name); assertEquals(m.options, again.options); assertEquals(m.of(naxos), again.of(naxos)); assertEquals(18, again.of(naxos)?.air?.index)
    }

    @Test fun aBadAnswerChangesNothing() {
        val m = open(); m.add(naxos); m.take(naxos, s.text(), s.air()); val was = m.of(naxos); now += 7_200_000
        assertFalse(m.take(naxos, """{"error":true,"reason":"Daily API request limit exceeded."}""", null)); assertFalse(m.take(naxos, null, null)); assertEquals(was, m.of(naxos)); assertEquals(listOf(naxos), m.stale())
        // The air may be missing for a while.
        assertTrue(m.take(naxos, s.text(), null)); assertNull(m.of(naxos)!!.air)
    }

    @Test fun asksAsOftenAsYouLike() {
        val m = open(); m.add(naxos); m.take(naxos, s.text(), null); now += 20 * 60_000; assertEquals(emptyList<Place>(), m.stale()); assertEquals(listOf(naxos), m.stale(15)); now += 45 * 60_000; assertEquals(listOf(naxos), m.stale())
        m.change(m.options.copy(renew = 3)); assertEquals(emptyList<Place>(), m.stale()); now += 3 * 3_600_000; assertEquals(listOf(naxos), m.stale())
        // A clock that was set back
        now -= 9 * 3_600_000; assertEquals(listOf(naxos), m.stale())
    }

    @Test fun takesAPlaceOutAndBack() {
        val m = open(); m.add(naxos); m.add(tokyo); m.take(naxos, s.text(), null); m.show(naxos); m.remove(naxos); assertEquals(listOf(tokyo), m.places); assertEquals(tokyo, m.shown); val (text, back) = m.said!!; assertEquals("Naxos is taken out", text); back!!()
        assertEquals(listOf(naxos, tokyo), m.places); assertNotNull(m.of(naxos)); m.remove(tokyo); m.said = null; m.tidy(); assertEquals(setOf("state", "forecast 1", "time 1"), kept.keys)
    }

    @Test fun whereYouAreIsKeptOnlyRoughly() {
        val m = open(); m.add(tokyo); assertTrue(m.here(37.98381, 23.72754, "Athens")); assertEquals("Athens", m.places[0].name); assertTrue(m.places[0].here); assertEquals(38.0, m.places[0].lat, .0001); assertFalse("23.72" in kept["state"]!!); assertEquals("Athens", m.shown?.name)
        assertEquals("Athens", m.watched?.name); m.take(m.places[0], s.text(), null)
        // The same rough place is nothing new. Another one needs a new forecast.
        assertFalse(m.here(37.99, 23.74, "Athens")); assertNotNull(m.of(m.places[0])); assertTrue(m.here(40.64, 22.94, "Thessaloniki")); assertEquals(2, m.places.size); assertNull(m.of(m.places[0])); assertEquals("Thessaloniki", m.shown?.name)
        // Moving does not change what you look at.
        m.show(tokyo); m.here(37.98, 23.72, ""); assertEquals("Tokyo", m.shown?.name); assertEquals("Where you are", m.places[0].name)
        m.change(m.options.copy(where = false)); assertEquals(listOf(tokyo), m.places); assertFalse(m.here(1.0, 1.0, "X"))
    }

    @Test fun tellsEachThingOnceAlsoAfterARestart() {
        val m = open(); m.here(37.98, 23.72, "Athens"); m.take(m.places[0], s.text(), null); assertEquals(emptyList<Notice>(), m.due()); assertEquals(s.time(16, 0), m.next())
        now = s.time(16, 1); assertEquals("Rain at 17:00", m.due().single().title); assertEquals(emptyList<Notice>(), m.due()); assertEquals(emptyList<Notice>(), open().due()); assertNull(open().next())
    }

    @Test fun aBrokenShelfIsAnEmptyOne() { kept["state"] = "{oh"; assertEquals(emptyList<Place>(), open().places); kept["state"] = """{"places":[{"id":"1"}]}"""; assertEquals(emptyList<Place>(), open().places) }

    @Test fun choosesAPictureForTheWeather() {
        fun now(kind: Kind, light: Boolean = true, warm: Double = 15.0) = Scene.of(Now(warm, warm, kind, .0, .0, 0, light))
        assertEquals(listOf(Scene.Night, Scene.Sea, Scene.Dunes, Scene.Pines, Scene.Fog, Scene.Pines), listOf(now(Kind.Moon, false), now(Kind.Sun), now(Kind.Sun, warm = 31.0), now(Kind.Part), now(Kind.Cloud), now(Kind.Rain)))
    }
}
