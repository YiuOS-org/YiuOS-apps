package org.yiuos.weather

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.yiuos.shared.YiuTheme
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** Uses Weather like a person would. The pictures in build/screens are for looking at. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(application = android.app.Application::class, qualifiers = "w360dp-h780dp-xhdpi")
class ScreensTest : Outside {
    @get:Rule val rule = createComposeRule(); private val did = mutableListOf<String>(); private val s = Sample(); private var now = s.time(9, 41); private val kept = HashMap<String, String>(); private val open = mutableStateOf<String?>(null)
    private val m by lazy { WeatherModel(object : Shelf { override fun load(name: String) = kept[name]; override fun save(name: String, text: String?) { if (text == null) kept.remove(name) else kept[name] = text } }, { now }, { true }, { s.zone }) }
    override var looking by mutableStateOf(false); override var mayTell by mutableStateOf(true); private var answer: List<Place>? = emptyList()
    override fun renew() { did += "renew" }
    override fun search(words: String, done: (List<Place>?) -> Unit) { did += "search $words"; done(answer) }
    override fun where() { did += "where"; m.here(37.98, 23.72, "Athens"); m.take(m.places[0], s.text(), s.air()) }
    override fun askTell() { did += "ask" }
    override fun widget(kind: String) { did += "widget $kind" }

    private val naxos = Place("1", "Naxos", 37.1, 25.4, "Greece", 32); private val north = Place("2", "Thessaloniki", 40.64, 22.94, "Greece", 5); private val tokyo = Place("3", "Tokyo", 35.69, 139.69, "Japan", 44)
    private fun fill() {
        m.here(37.98, 23.72, "Athens"); now = s.time(9, 30); m.take(m.places[0], s.text(), s.air()); m.add(naxos); m.add(north); m.add(tokyo); m.show(m.places[0])
        val windy = Sample(); windy.now = Sample.One(16.0, code = 0); for (h in windy.hours) { h.wind = 41.0; h.gust = 55.0; h.chance = 0; h.wet = .0 }; m.take(naxos, windy.text(), null)
        val dry = Sample(); dry.now = Sample.One(9.0, code = 3); for (h in dry.hours) { h.chance = 0; h.wet = .0 }; m.take(north, dry.text(), null)
        val far = Sample(ZoneId.of("Asia/Tokyo"), LocalDate.of(2026, 12, 27)); for (h in far.hours) { h.chance = 0; h.wet = .0 }; m.take(tokyo, far.text(s.time(9, 30) / 1000).replaceFirst("\"is_day\":1", "\"is_day\":0"), null); now = s.time(9, 41)
    }
    private fun start(dark: Boolean = false, full: Boolean = true) { if (full) fill(); rule.setContent { YiuTheme(dark) { WeatherScreens(m, this, open) } }; rule.waitForIdle() }
    private fun shoot(name: String) { rule.waitForIdle(); val file = File("build/screens/$name.png"); file.parentFile!!.mkdirs(); file.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun see(text: String) = rule.onAllNodes(hasText(text, true) or hasContentDescription(text, true)).onFirst().assertExists(text)
    private fun gone(text: String) = rule.onAllNodes(hasText(text, true) or hasContentDescription(text, true)).assertCountEquals(0)
    private fun press(what: SemanticsMatcher) { rule.onAllNodes(what and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun tap(text: String) = press(hasText(text) or hasContentDescription(text)); private fun row(text: String) = press(hasText(text, true) or hasContentDescription(text, true))
    private fun flip(text: String) { rule.onAllNodes(hasText(text, true) and isToggleable()).onLast().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun down(text: String) { rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text, true)); rule.waitForIdle() }
    private fun hour(text: String) { rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasContentDescription(text, true)); rule.waitForIdle(); row(text) }
    private fun scroll(text: String) { rule.onAllNodes(hasText(text, true)).onFirst().performScrollTo(); rule.waitForIdle() }

    @Test fun theFirstDay() {
        start(full = false); see("City or village"); shoot("first"); row("Where I am"); assertEquals("where", did.last()); see("Take an umbrella. Rain likely at 17:00"); assertEquals(0, did.count { it == "ask" })
    }
    @Test fun theMainScreen() {
        start(); see("Athens"); see("14°"); see("Feels like 13°"); see("High 17°, low 8°"); see("It stops around 21:00"); shoot("main"); down("Washing the car"); see("Rain today, dry from tomorrow"); shoot("main-2"); down("Weather data by Open-Meteo.com"); see("18 km/h"); see("From the south, gusts of 34 km/h"); see("7:39 to 17:13"); see("Very little pollen"); see("Renewed at 9:30"); shoot("main-3"); tap("Renew"); assertEquals("renew", did.last())
    }
    @Test fun rainByTheHour() {
        start(); hour("17, Rain, 14°, 85%"); see("17:00"); see("Rain is likely"); see("1.8 mm"); shoot("rain"); row("20:00, 60%"); see("20:00"); see("It may rain"); see("0.8 mm"); flip("Tell me before it rains"); assertFalse(m.options.rain); mayTell = false; rule.waitForIdle(); flip("Tell me before it rains"); assertEquals("ask", did.last()); assertTrue(m.options.rain); tap("Weather"); see("Today")
    }
    @Test fun oneDay() { start(); row("Monday"); see("Dry. Take a jacket"); see("Morning"); see("7:39 to 17:13"); shoot("day"); tap("Tuesday"); see("Tuesday"); tap("Monday"); tap("Today"); see("Rain from 17 to 21. Take an umbrella"); shoot("day-rain") }
    @Test fun places() {
        start(); row("Change the place"); see("Where you are, roughly"); see("16:41 there"); see("Windy, 41 km/h"); see("Dry all day"); shoot("places"); tap("Take out Tokyo"); assertEquals(3, m.places.size); see("Tokyo is taken out"); shoot("places-undo"); tap("Undo"); assertEquals(4, m.places.size); gone("Take out Athens")
        press(hasText("Naxos")); assertEquals("Naxos", m.shown?.name); see("Dry"); shoot("naxos")
    }
    @Test fun addsAPlace() {
        answer = listOf(Place("9", "Patras", 38.2, 21.7, "Greece, West Greece", 5), Place("8", "Patrai", 38.2, 21.7, "Greece", 5)); start(); row("Change the place"); tap("Add a place"); shoot("add"); rule.onNode(hasSetTextAction()).performTextInput("Patr"); rule.mainClock.advanceTimeBy(900); rule.waitForIdle(); assertEquals("search Patr", did.last()); see("Greece, West Greece"); shoot("add-found"); row("Patras"); assertTrue(m.places.any { it.name == "Patras" }); assertTrue("renew" in did); row("Patras"); assertFalse(m.places.any { it.name == "Patras" })
        answer = emptyList(); rule.onNode(hasSetTextAction()).performTextInput("x"); rule.mainClock.advanceTimeBy(900); see("No place with this name"); answer = null; rule.onNode(hasSetTextAction()).performTextInput("y"); rule.mainClock.advanceTimeBy(900); see("No answer. Is there internet?")
    }
    @Test fun aCloserLook() { start(); down("Sun strength"); row("Sun strength"); see("Very small dust 9, ozone 48. Fine for sport outside."); see("Olive"); see("Strongest at"); shoot("more"); scroll("of light"); see("9 h 34 min of light"); see("Gusts of 34 km/h at 18:00"); shoot("more-2") }
    @Test fun settings() {
        start(); tap("Settings"); shoot("settings"); tap("°F"); tap("m/s"); tap("inches"); assertEquals(Options(true, "m/s", true), m.options); flip("In the morning"); assertTrue(m.options.morning); flip("Strong wind"); assertFalse(m.options.strong); scroll("Weather sends only a place"); shoot("settings-2"); tap("3 hours"); assertEquals(3, m.options.renew); tap("Never"); assertEquals(3, m.places.size); tap("Roughly"); assertEquals("where", did.last()); assertTrue(m.options.where); scroll("Widgets"); row("Widgets"); shoot("widgets"); row("Put it on Home, Umbrella"); assertEquals("widget Umbrella", did.last())
    }
    @Test fun withoutInternet() { m.add(naxos); start(full = false); m.failed = true; rule.waitForIdle(); see("No answer from the weather service"); shoot("nothing"); tap("Try again"); assertEquals("renew", did.last()); m.take(naxos, s.text(), null); now += 5 * 3_600_000; m.clock = now; rule.waitForIdle(); down("Weather data"); see("No answer now"); shoot("old") }
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun onTheSmallPhone() { start(true); shoot("xa1-main"); hour("17, Rain"); shoot("xa1-rain"); tap("Weather"); row("Monday"); shoot("xa1-day"); open.value = "places"; rule.waitForIdle(); shoot("xa1-places"); open.value = "more"; rule.waitForIdle(); shoot("xa1-more"); open.value = "settings"; rule.waitForIdle(); shoot("xa1-settings"); open.value = "widgets"; rule.waitForIdle(); shoot("xa1-widgets") }
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) fun withBigLetters() { start(); shoot("big-main"); down("Weather data"); shoot("big-main-2"); rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToIndex(0); row("Change the place"); shoot("big-places") }
}
