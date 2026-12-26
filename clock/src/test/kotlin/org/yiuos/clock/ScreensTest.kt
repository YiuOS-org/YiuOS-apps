package org.yiuos.clock

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.yiuos.shared.YiuTheme
import java.io.File
import java.nio.file.Files
import java.time.DayOfWeek
import java.time.DayOfWeek.*
import java.time.LocalDate
import java.time.ZonedDateTime

/** Uses Clock like a person would. The pictures in build/screens are for looking at. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class ScreensTest : Outside {
    @get:Rule val rule = createComposeRule()
    private val context: Context = RuntimeEnvironment.getApplication()
    private var now = ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]")
    private var tick = 1_000_000L
    private val model = ClockModel(Shelf(Files.createTempDirectory("clock").toFile()), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { now }, { tick }, { 1 }) { }
    private val cities by lazy { Cities(context.resources.openRawResource(R.raw.cities).bufferedReader().readText()) }
    private val done = ArrayList<String>()
    private val week = DayOfWeek.entries.take(5).toSet()

    override val h24 = true
    override var quiet = true
    override var canGrey = true
    override var over = false
    override fun allowQuiet() { done += "quiet" }
    override fun allowOver() { done += "over" }
    override fun askForMessages() { done += "messages" }
    override fun play(tone: Tone?) { done += "play ${tone?.sound}" }
    override fun buzz(buzz: Buzz) { done += "buzz ${buzz.title}" }
    override fun pickSound(done: (String) -> Unit) = done("own Song.mp3")
    override fun pickPhoto(done: () -> Unit) = done()
    override fun copy(text: String) { done += "copy $text" }
    override fun share(text: String) { done += "share $text" }
    override fun showOnHome(what: String) { done += "home $what" }
    override fun dateSettings() { done += "date" }
    override fun refreshWeather() { done += "weather" }
    override fun say(text: String) { done += text }

    /** The alarms of the design. */
    private fun fill() {
        val work = model.group("Work")
        for ((h, m, n) in listOf(Triple(6, 30, "Wake up"), Triple(6, 45, "Really get up"), Triple(7, 20, "Leave for the bus"))) model.keep(Alarm(0, h, m, week, name = n, group = work))
        model.keep(Alarm(0, 8, 30, setOf(SATURDAY, SUNDAY), name = "Weekend")); model.keep(Alarm(0, 14, 0, DayOfWeek.entries.toSet(), name = "Medicine")); model.keep(Alarm(0, 21, 15, name = "Call Grandma", on = false))
        model.sleep { copy(on = true) }
    }
    private fun start(dark: Boolean = false) = rule.setContent { YiuTheme(dark) { ClockScreens(model, cities, this) } }
    private fun text(text: String) = rule.onNodeWithText(text)
    private fun named(name: String) = rule.onNodeWithContentDescription(name)
    private fun field(name: String) = rule.onNode(hasContentDescription(name) and hasSetTextAction())
    private fun title(text: String) = rule.onNode(hasText(text) and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Heading))
    private fun button(text: String) = rule.onNode(hasText(text) and hasClickAction())
    private fun tab(text: String) = rule.onNode(hasText(text) and hasClickAction() and isSelectable()).performClick()
    private fun shoot(name: String) {
        rule.waitForIdle()
        File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun tellsWhenTheWeatherIsMissing() {
        model.options { copy(weather = true) }; model.noWeather = true; start(); tab("World"); text("The weather service does not answer right now.").assertExists()
        model.weather = mapOf("Athens, Greece" to Weather(14, Sky.Sunny, 0)); rule.waitForIdle(); text("The weather service does not answer right now.").assertDoesNotExist()
    }

    @Test fun showsAlarms() {
        fill(); start(); shoot("1-alarms")
        text("Next at 14:00, in 4 h 19 min").assertIsDisplayed(); text("23:00 to 07:00, Mon to Fri").assertIsDisplayed(); text("3 of 3 on").assertIsDisplayed()
        text("06:45").assertIsDisplayed(); named("Hide the alarms in Work").performClick(); text("06:45").assertDoesNotExist(); named("Show the alarms in Work").performClick()
        named("All alarms in Work").assertIsOn().performClick(); assertFalse(model.find(1)!!.on); text("0 of 3 on").assertExists()
        named("14:00 Medicine").performClick(); text("Next at 08:30, in 22 h 49 min").assertIsDisplayed()
    }

    @Test fun startsEmpty() { start(); shoot("2-empty"); text("No alarms yet. Set your first one with the plus.").assertIsDisplayed(); text("Sleep").assertIsDisplayed() }

    @Test fun setsAnAlarm() {
        start(); named("New alarm").performClick(); shoot("3-new"); text("Rings once, in 21 h 19 min").assertIsDisplayed()
        named("Type the time").performClick(); field("Hours").performTextReplacement("6"); field("Minutes").performTextReplacement("30"); shoot("4-type"); button("Done").performClick()
        for (day in listOf("Monday", "Wednesday")) named(day).performClick()
        text("Every Mon, Wed, in 1 day 20 h").assertIsDisplayed()
        field("Name").performScrollTo().performTextInput("Gym")
        field("Name").performTouchInput { swipeUp(centerY, centerY - 600) }; text("Skip public holidays").performClick(); text("Greece. Next: 1 January, 6 January").assertExists()
        text("Picture").performScrollTo().performClick(); button("Sea").performClick()
        button("Save").performClick(); rule.waitForIdle()
        val alarm = model.state.alarms.single(); assertEquals(Alarm(1, 6, 30, setOf(MONDAY, WEDNESDAY), name = "Gym", skipHolidays = true, scene = Scene.Sea, from = alarm.from, delete = false), alarm)
        assertTrue("messages" in done); text("06:30").assertIsDisplayed(); text("Gym, Mon, Wed").assertIsDisplayed()
    }

    @Test fun picksDates() {
        start(); named("New alarm").performClick(); button("Pick dates").performClick()
        text("December 2026").assertIsDisplayed(); named("Monday, 28 December").performClick(); named("Next month").performClick(); named("Sunday, 10 January").performClick(); shoot("5-dates")
        button("Done").performClick(); text("28 Dec and 1 more, in 1 day 21 h").assertIsDisplayed()
        button("Save").performClick(); assertEquals(setOf("2026-12-28", "2027-01-10").map(LocalDate::parse).toSet(), model.state.alarms.single().dates)
    }

    @Test fun choosesASound() {
        fill(); start(); text("06:30").performClick(); rule.onNode(hasText("Sound") and hasClickAction()).performScrollTo().performClick(); shoot("6-sound")
        button("Birds").performScrollTo().performClick(); assertTrue("play birds" in done); text("Get louder slowly").performScrollTo().performClick()
        button("Zigzag").performScrollTo().performClick(); assertEquals("buzz Zigzag", done.last())
        button("15 min").performScrollTo().performClick(); button("Until I stop it").performScrollTo().performClick(); shoot("7-snooze")
        named("Volume").performSemanticsAction(SemanticsActions.SetProgress) { it(100f) }
        rule.onNodeWithText("Alarm").performScrollTo().performClick(); rule.waitForIdle(); assertTrue("it is quiet when the page is left", done.last() == "play null")
        text("Birds").assertExists(); text("15 minutes, until you stop it").assertExists(); assertEquals("nothing is kept before Save", "light", model.find(1)!!.tone.sound)
        button("Save").performClick(); model.find(1)!!.run { assertEquals(Tone("birds", 100, false, Buzz.Zigzag), tone); assertEquals(15 to 0, every to times); assertEquals(1L, group) }
    }

    @Test fun leavesWithoutSaving() {
        fill(); start(); text("06:30").performClick(); named("Monday").performClick(); button("Cancel").performClick(); rule.waitForIdle(); assertEquals(week, model.find(1)!!.days); title("Alarms").assertIsDisplayed()
    }

    @Test fun holdsAnAlarm() {
        fill(); start(); text("06:30").performTouchInput { longClick() }; shoot("8-hold")
        text("Monday, 28 December").assertIsDisplayed(); button("Skip the next one").performClick(); rule.waitForIdle(); text("Wake up, not on Monday, 28 December").assertExists()
        text("06:30").performTouchInput { longClick() }; button("Do not skip Monday, 28 December").performClick(); assertNull(model.find(1)!!.skip)
        text("06:30").performTouchInput { longClick() }; button("Put on Home").performClick(); assertEquals("home alarm 1", done.last())
        text("06:30").performTouchInput { longClick() }; button("Move to a group").performClick(); button("No group").performClick(); assertNull(model.find(1)!!.group)
        text("06:30").performScrollTo().performTouchInput { longClick() }; button("Make a copy").performClick(); assertEquals(7, model.state.alarms.size)
        text("06:45").performScrollTo().performTouchInput { longClick() }; button("Delete").performClick(); rule.waitForIdle(); assertNull(model.find(2)); button("Undo").performClick(); rule.waitForIdle(); assertNotNull(model.find(2))
    }

    @Test fun choosesSeveral() {
        fill(); start(); text("06:30").performTouchInput { longClick() }; button("Choose several").performClick(); text("1 chosen").assertIsDisplayed()
        text("08:30").performScrollTo().performClick(); text("2 chosen").assertExists(); shoot("9-several"); button("Off").performClick(); assertFalse(model.find(1)!!.on || model.find(4)!!.on)
        rule.waitForIdle(); title("Alarms").assertExists()
    }

    @Test fun changesAGroup() {
        fill(); start(); button("Change this group").performScrollTo().performClick(); shoot("10-group"); text("3 alarms, one switch for all").assertIsDisplayed()
        named("Name of the group").performTextReplacement("Job"); button("08:30").performScrollTo().performClick(); assertEquals(1L, model.find(4)!!.group); assertEquals("Job", model.state.groups.single().name)
        button("Delete").performScrollTo().performClick(); rule.waitForIdle(); assertEquals(6, model.state.alarms.size); assertTrue(model.state.groups.isEmpty()); text("Job").assertDoesNotExist()
    }

    @Test fun plansSleep() {
        fill(); start(); text("Sleep").performClick(); shoot("11-sleep"); text("8 h").assertIsDisplayed()
        named("Bedtime 15 minutes earlier").performClick(); text("22:45").assertIsDisplayed(); text("15 min asleep").assertIsDisplayed(); named("Wake up 15 minutes later").performClick(); assertEquals(435, model.state.sleep.up)
        button("Who can still call").performScrollTo().performClick(); button("Everyone").performClick(); assertEquals(Who.Everyone, model.state.sleep.who)
        quiet = false; text("Quiet").performScrollTo().performClick(); text("Quiet").performClick(); assertTrue("quiet" in done)
        text("Light first").performScrollTo(); shoot("12-sleep-end"); named("Sleep plan").performScrollTo().performClick(); assertFalse(model.state.sleep.on)
    }

    @Test fun showsTheWorld() {
        listOf("London, United Kingdom", "New York, United States", "Tokyo, Japan", "Sydney, Australia").forEach(model::city)
        start(); tab("World"); shoot("13-world"); text("You are here").assertIsDisplayed(); text("02:41").assertIsDisplayed(); text("7 h behind").assertIsDisplayed()
        button("Show the weather").performClick(); rule.waitForIdle(); assertEquals(true, model.state.options.weather); assertEquals("weather", done.last())
        model.weather = mapOf("Athens, Greece" to Weather(14, Sky.Sunny, 0), "Tokyo, Japan" to Weather(11, Sky.Rain, 0)); text("14°").assertExists()
        named("Compare times").performSemanticsAction(SemanticsActions.SetProgress) { it(180f) }; text("3 h later").assertIsDisplayed(); text("05:41").assertExists(); shoot("14-later"); button("Back to now").performClick(); text("Now").assertExists()
        text("Tokyo").performClick(); button("Remove").performClick(); assertFalse("Tokyo, Japan" in model.state.cities)
    }

    @Test fun addsACity() {
        start(); tab("World"); named("Add a city").performClick(); shoot("15-cities"); field("City or country").performTextInput("sao"); named("Add São Paulo").performClick(); assertEquals(listOf("São Paulo, Brazil"), model.state.cities)
        named("Remove São Paulo").assertExists(); text("Brazil, −5 h").assertExists(); field("City or country").performTextInput("xx"); text("No city with this name.").assertIsDisplayed()
    }

    @Test fun usesTheStopwatch() {
        start(); tab("Stopwatch"); shoot("16-watch"); button("Start").performClick(); tick += 52_180; button("Lap").performClick(); tick += 49_730; button("Lap").performClick(); tick += 51_260; button("Lap").performClick(); tick += 11_150; button("Stop").performClick()
        text("02:44.32").assertIsDisplayed(); text("Fastest").assertIsDisplayed(); text("Lap 4  00:11.15").assertIsDisplayed(); shoot("17-laps")
        named("Copy the laps").performClick(); assertTrue(done.last().startsWith("copy Lap 1\t00:52.18")); button("Go on").assertExists(); button("Reset").performClick(); text("00:00.00").assertExists()
    }

    @Test fun usesTimers() {
        start(); tab("Timer"); shoot("18-timer"); button("Eggs").performClick(); rule.waitForIdle(); text("07:00").assertIsDisplayed()
        named("New timer").performClick(); named("Type the time").performClick(); field("Hours").performTextReplacement("0"); field("Minutes").performTextReplacement("50"); field("Seconds").performTextReplacement("5"); button("Done").performClick(); button("Start").performClick(); rule.waitForIdle()
        assertEquals(3_005_000, model.state.timers.first().all); tick += 600_000; model.wake(); rule.waitForIdle(); shoot("19-timers"); text("Done").assertExists()
        named("Pause Timer").performClick(); text("40:05").assertExists(); named("Go on with Timer").assertExists(); named("One more minute for Eggs").performClick(); text("01:00").assertExists()
        named("Delete Eggs").performClick(); text("Timer, of 50:05").performClick(); field("Name").performTextReplacement("Laundry"); shoot("20-name"); button("Keep it under Ready to use").performClick(); button("Done").performClick(); assertEquals("Laundry", model.state.timers.single().name); assertEquals(Preset("Laundry", 3005), model.state.presets.last())
        named("New timer").performClick(); button("Change").performClick(); named("Delete Tea").performClick(); assertEquals("Eggs", model.state.presets.first().name)
    }

    @Test fun changesSettings() {
        start(); named("Settings").performClick(); shoot("21-settings"); button("Slide").performClick(); button("1 h").performClick(); button("Sunday").performScrollTo().performClick()
        assertEquals(Options(slide = true, early = 60, first = SUNDAY), model.state.options)
        button("Public holidays").performScrollTo().performClick(); button("Cyprus").performClick(); assertEquals("CY", model.state.options.country); rule.waitForIdle()
        text("Small timer on top").performScrollTo().performClick(); assertTrue("over" in done); assertFalse(model.state.options.small); text("Show the weather").performScrollTo(); shoot("22-settings-end")
        text("24-hour clock").performScrollTo().performClick(); assertEquals(false, model.state.options.h24)
    }

    @Test fun showsTwelveHours() {
        fill(); model.options { copy(h24 = false) }; start(); text("Next at 2:00 pm, in 4 h 19 min").assertIsDisplayed(); text("2:00 pm").performScrollTo().performClick(); shoot("23-twelve"); button("am").performClick(); button("Save").performClick(); assertEquals(2, model.find(5)!!.hour)
    }

    // Ringing

    private fun ring(alarm: Alarm) { model.keep(alarm); now = now.withHour(alarm.hour).withMinute(alarm.minute).plusDays(1); model.wake() }
    private fun ringing(dark: Boolean = false) = rule.setContent { YiuTheme(dark) { RingScreen(model, null, true) { done += "gone" } } }

    @Test fun rings() {
        ring(Alarm(0, 6, 30, week + SUNDAY, name = "Wake up")); model.weather = mapOf("here" to Weather(14, Sky.Sunny, 0)); ringing(); shoot("24-ring")
        text("06:30").assertIsDisplayed(); text("Sunny, 14°. You can snooze 3 times").assertIsDisplayed(); button("Snooze").performClick(); rule.waitForIdle(); assertEquals(1, model.state.snoozes.single().used)
        shoot("25-snoozed"); text("until it rings again").assertIsDisplayed(); button("Stop").performClick(); assertTrue(model.state.snoozes.isEmpty()); text("Next: 06:30, Wake up").assertIsDisplayed()
    }

    @Test fun stopsWithASlide() {
        model.options { copy(slide = true) }; ring(Alarm(0, 7, 0, setOf(SUNDAY), snooze = false, scene = Scene.Night)); ringing(); shoot("26-slide"); text("Snooze").assertDoesNotExist(); named("Slide to stop").performTouchInput { click() }; assertNotNull(model.ring)
        named("Slide to stop").performTouchInput { swipeRight() }; rule.waitForIdle(); assertNull(model.ring)
    }

    @Test fun ringsForATimer() {
        val id = model.start("Pasta", 5); tick += 6000; model.wake(); ringing(); shoot("27-timer"); text("Pasta").assertIsDisplayed(); text("Time is up").assertIsDisplayed(); button("1 more minute").performClick(); assertTrue(model.timer(id)!!.runs); rule.waitForIdle(); assertEquals("gone", done.last())
    }

    // Other sizes

    @Test @Config(qualifiers = "w360dp-h640dp-night-xhdpi") fun fitsTheXperiaXA1() {
        fill(); start(true); shoot("30-xa1-alarms"); named("New alarm").performClick(); shoot("31-xa1-new"); button("Save").assertIsDisplayed(); button("Cancel").performClick()
        tab("Stopwatch"); model.watch { go(it) }; repeat(3) { tick += 50_000 + it * 777; model.watch { lap(it) } }; model.watch { stop(it) }; shoot("32-xa1-watch"); button("Go on").assertIsDisplayed()
        tab("Timer"); shoot("33-xa1-timer"); button("Start").assertIsDisplayed(); button("Tea").assertIsDisplayed(); tab("World"); shoot("34-xa1-world")
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun fitsLargeText() {
        RuntimeEnvironment.setFontScale(1.5f); fill(); model.watch { go(it) }; tick += 3_600_000 * 11; model.watch { stop(it) }
        start(); shoot("40-large-alarms"); named("New alarm").performClick(); shoot("41-large-new"); button("Cancel").performClick(); tab("Stopwatch"); shoot("42-large-watch"); tab("Timer"); shoot("43-large-timer"); button("Start").assertIsDisplayed(); tab("World"); shoot("44-large-world")
    }
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun ringsWithLargeText() { RuntimeEnvironment.setFontScale(1.5f); ring(Alarm(0, 6, 30, week + SUNDAY, name = "Leave for the bus and take the blue bag")); ringing(true); shoot("45-large-ring"); button("Stop").assertIsDisplayed(); button("Snooze").assertIsDisplayed() }
}
