package org.yiuos.calendar

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.yiuos.shared.YiuTheme
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay
import java.time.ZonedDateTime

/** Uses Calendar like a person would. The pictures in build/screens are for looking at. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class ScreensTest : Outside {
    @get:Rule val rule = createComposeRule()
    private var now = ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]")
    private val model = CalModel(Shelf(Files.createTempDirectory("calendar").toFile()), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { now }) { }
    private val asked = mutableStateOf<String?>(null)
    private val done = ArrayList<String>()
    private var wrong: String? = null

    override val h24 = true
    override var contacts = false
    override val sound = "Soft"
    override fun askForContacts(done: () -> Unit) { contacts = true; done() }
    override fun askForMessages() { done += "messages" }
    override var file: String? = null
    override fun pickPerson(mail: Boolean, done: (Person) -> Unit) = done(Person("Eleni", "e@example.com"))
    override fun pickFile(done: (Paper) -> Unit) = done(Paper("Booking.pdf", "k", 120_400))
    override fun open(paper: Paper) { done += "open ${paper.name}" }
    override fun way(place: String) { done += "way $place" }
    override fun share(text: String) { done += "share $text" }
    override fun shareFile(name: String, text: String) { done += "file $name ${"BEGIN:VEVENT" in text}" }
    override fun invite(event: Event, person: Person) { done += "invite ${person.name}" }
    override fun showOnHome(event: Event) { done += "home ${event.title}" }
    override fun alarm(shown: Shown) { done += "alarm ${shown.start}" }
    override fun connect(address: String, user: String, password: String, done: (String?) -> Unit) { this.done += "connect $address $user"; done(wrong) }
    override fun subscribe(address: String, name: String, done: (String?) -> Unit) { this.done += "web $address $name"; done(wrong) }
    override fun sync() { done += "sync" }
    override fun forget(account: String) { done += "forget" }
    override fun pickSound() { done += "sound" }
    override fun bringFile(into: String) { done += "bring $into" }
    override fun saveFile() { done += "save" }
    override fun say(text: String) { done += text }

    private fun put(title: String, day: Int, from: String? = null, to: String? = null, cal: String = "mine", change: Event.() -> Event = { this }): Long {
        val date = LocalDate.of(2026, 12, day)
        val event = if (from == null) Event(0, cal, title, date.atStartOfDay(), date.plusDays(1).atStartOfDay(), true) else Event(0, cal, title, date.atTime(LocalTime.parse(from)), date.atTime(LocalTime.parse(to!!)), zone = "Europe/Athens")
        return model.keep(event.change())
    }
    private var dinner = 0L
    /** The month of the design. */
    private fun fill() {
        contacts = true; model.people = listOf(Contact("Manolis", null, null), Contact("Stefanos", null, null), Contact("Maria", MonthDay.of(12, 14), null)); model.show("names", true); model.show("birthdays", true)
        put("Dentist", 2, "10:00", "10:30"); put("Parents’ evening", 7, "18:00", "19:00", "family"); put("Project review", 9, "10:00", "11:00", "work") { copy(rule = "FREQ=WEEKLY") }; put("Concert", 11, "21:00", "23:00"); put("Pick up the car", 21, "17:00", "17:30"); put("Dinner at Grandma’s", 24, "21:00", "23:30", "family")
        put("Coffee with Nikos", 26, "11:00", "12:00"); put("Bake with the kids", 26, "14:00", "15:00", "family")
        dinner = put("Dinner with Eleni", 26, "20:30", "22:30") { copy(place = "Taverna Avra, Aegean 12", tell = listOf(60, 10), people = listOf(Person("Eleni", "e@example.com", Answer.Yes)), files = listOf(Paper("Booking.pdf", "k", 120_400)), notes = "Ask for a table outside", count = true) }
        put("Call the bank", 28, "09:30", "10:00"); put("Gym", 30, "18:00", "19:00") { copy(rule = "FREQ=WEEKLY") }; model.undoable = null
    }
    private fun start(dark: Boolean = false) = rule.setContent { YiuTheme(dark) { CalScreens(model, this, asked) } }
    private fun text(text: String) = rule.onNodeWithText(text)
    private fun named(name: String) = rule.onNodeWithContentDescription(name)
    private fun field(name: String) = rule.onNode(hasContentDescription(name) and hasSetTextAction())
    private fun title(text: String) = rule.onNode(hasText(text) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    private fun button(text: String) = rule.onNode(hasText(text) and hasClickAction())
    private fun tap(text: String) { button(text).performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); rule.waitForIdle() }
    private fun view(name: String) = rule.onNode(hasText(name) and isSelectable()).performClick()
    private fun shoot(name: String) { rule.waitForIdle(); File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) } }
    /** The day and the time are read when the typing rests. */
    private fun write(text: String) { field("Write it like you say it").performTextInput(text); rule.mainClock.advanceTimeBy(300); rule.waitForIdle() }
    private fun last() = model.state.events.maxBy { it.id }
    private fun at(text: String) = LocalDateTime.parse(text)

    @Test fun showsTheMonth() {
        fill(); start(); shoot("1-month")
        title("December").assertExists(); text("Week 52").assertIsDisplayed(); assertEquals(listOf("Second Day of Christmas", "Name day: Manolis"), model.between(model.today, model.today).take(2).map { it.event.title }); text("Coffee with Nikos").assertExists(); text("Name day: Manolis").assertExists()
        named("Monday, 28 December, 1 event").performClick(); text("Call the bank").assertExists(); text("09:30 to 10:00").assertExists()
        named("Next month").performClick(); rule.waitForIdle(); title("January").assertExists(); text("2027").assertExists(); button("Today").performClick(); rule.waitForIdle(); title("December").assertExists()
        named("Show names").performScrollTo().performClick(); shoot("2-names"); assertTrue(model.state.options.names); named("Show dots").assertExists()
    }

    @Test fun turnsWithAFinger() { fill(); start(); named("Tuesday, 15 December, nothing").performTouchInput { swipeLeft(startX = centerX, endX = centerX - 600) }; rule.waitForIdle(); title("January").assertExists() }

    @Test fun showsWeekDayListAndYear() {
        fill(); start(); view("Week"); shoot("3-week"); title("21 to 27 Dec").assertExists(); text("Pick up the car").assertExists(); rule.onAllNodesWithText("Free").assertCountEquals(1)
        named("Next week").performClick(); rule.waitForIdle(); title("28 Dec to 3 Jan").assertExists()
        view("List"); shoot("5-list"); title("Coming up").assertExists(); text("Tomorrow").assertExists(); text("Dinner with Eleni").assertExists()
        view("Year"); shoot("6-year"); title("2026").assertExists(); named("Next year").performClick(); rule.waitForIdle(); title("2027").assertExists(); named("March 2027").performClick(); rule.waitForIdle(); title("March").assertExists()
    }

    @Test fun showsTheHoursOfADay() {
        fill(); start(); view("Day"); shoot("4-day"); title("Today").assertExists(); text("Coffee with Nikos").assertIsDisplayed(); named("It is 09:41 now").assertExists()
        named("Monday, 21 December").performClick(); rule.waitForIdle(); text("Pick up the car").assertExists()
        named("Hours of Monday, 21 December").performTouchInput { click(androidx.compose.ui.geometry.Offset(width * .7f, 56.dp.toPx() * 4 + 10.dp.toPx())) }; rule.waitForIdle(); named("Starts 19:00").assertExists()
    }

    @Test fun putsEventsBesideEachOther() {
        fun one(from: String, to: String) = Event(1, "mine", "$from", at("2026-12-26T$from"), at("2026-12-26T$to")).let { Shown(it, it.start, it.end, it.start) }
        val a = one("09:00", "11:00"); val b = one("10:00", "12:00"); val c = one("11:00", "12:00"); val d = one("12:00", "12:05"); val e = one("12:10", "13:00")
        assertEquals(mapOf(a to (0 to 2), b to (1 to 2), c to (0 to 2), d to (0 to 2), e to (1 to 2)), beside(listOf(a, b, c, d, e)))
    }

    @Test fun writesAnEventInOneSentence() {
        fill(); start(); named("New event").performClick(); rule.waitForIdle(); named("Starts 10:00").assertExists()
        write("Dinner with Eleni tomorrow at 20:30"); shoot("7-new")
        text("Sun 27 Dec, 20:30").assertIsDisplayed(); named("Starts Sunday, 27 December").assertExists(); named("Starts 20:30").assertExists(); named("Ends 21:30").assertExists()
        tap("Work"); tap("10 min"); button("Save").performClick(); rule.waitForIdle()
        last().run { assertEquals("Dinner with Eleni", title); assertEquals(at("2026-12-27T20:30"), start); assertEquals("work", cal); assertEquals(listOf(60, 10), tell) }
        assertTrue("messages" in done); title("December").assertExists(); text("Dinner with Eleni").assertExists()
    }

    @Test fun savesWhatWasTypedJustNow() { start(); asked.value = "new"; rule.waitForIdle(); field("Write it like you say it").performTextInput("Gym tomorrow at 18:00"); button("Save").performClick(); rule.waitForIdle(); assertEquals(at("2026-12-27T18:00"), last().start); assertEquals("Gym", last().title) }

    @Test fun keepsWhatWasChosenByHand() {
        start(); asked.value = "new 2026-12-28"; rule.waitForIdle(); named("Starts 09:00").performClick(); rule.waitForIdle(); named("Type the time").performClick(); field("Hours").performTextReplacement("15"); field("Minutes").performTextReplacement("5"); button("Done").performClick(); rule.waitForIdle()
        write("Haircut"); named("Starts 15:05").assertExists(); named("Ends 16:05").assertExists()
        named("Ends 16:05").performClick(); rule.waitForIdle(); named("Type the time").performClick(); field("Hours").performTextReplacement("1"); field("Minutes").performTextReplacement("0"); button("Done").performClick(); rule.waitForIdle(); named("Ends Tuesday, 29 December").assertExists()
    }

    @Test fun asksBeforeLeaving() {
        start(); named("New event").performClick(); write("Gym"); button("Cancel").performClick(); text("Leave without saving?").assertIsDisplayed(); button("Leave").performClick(); rule.waitForIdle(); title("December").assertExists(); assertTrue(model.state.events.isEmpty())
    }

    @Test fun writesEverythingElse() {
        start(); asked.value = "new"; rule.waitForIdle(); write("Trip")
        named("All day").performClick(); rule.waitForIdle(); named("Starts 10:00").assertDoesNotExist()
        tap("Week"); assertFalse("the end is never" , rule.onAllNodesWithText("Ends").fetchSemanticsNodes().isEmpty()); tap("Month"); named("Less often").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); rule.waitForIdle(); text("Every 2 months").assertExists()
        tap("Place"); field("Place").performTextInput("Naxos"); button("Done").performClick(); rule.waitForIdle()
        tap("Invite people"); button("An email from Contacts").performClick(); field("Name, email or number").performTextInput("Nikos"); shoot("8-people"); button("Done").performClick(); rule.waitForIdle()
        tap("Notes"); field("Notes").performTextInput("Tickets"); button("Done").performClick(); rule.waitForIdle(); tap("Add a file"); text("Booking.pdf").assertExists(); tap("Sticker"); button("🚢").performClick(); rule.waitForIdle(); shoot("9-new-end")
        button("Save").performClick(); rule.waitForIdle()
        last().run { assertTrue(allDay); assertEquals("FREQ=MONTHLY;INTERVAL=2", rule); assertEquals("Naxos", place); assertEquals(listOf("Eleni", "Nikos"), people.map { it.name }); assertEquals("Tickets", notes); assertEquals(1, files.size); assertEquals("🚢", sticker) }
    }

    @Test fun writesToDosAndBirthdays() {
        start(); asked.value = "new"; rule.waitForIdle(); tap("Birthday"); write("Mum 3 June"); button("Save").performClick(); rule.waitForIdle()
        last().run { assertEquals(Type.Birthday, type); assertEquals("FREQ=YEARLY", rule); assertEquals("2027-06-03", "${start.toLocalDate()}") }
        asked.value = "new"; rule.waitForIdle(); tap("To do"); write("Pay the rent today 12:00"); button("Save").performClick(); rule.waitForIdle()
        named("Pay the rent is done").performScrollTo().assertIsOff().performClick(); assertEquals(1, last().done.size)
    }

    @Test fun showsAnEvent() {
        fill(); start(); asked.value = "event $dinner 2026-12-26T20:30"; shoot("10-event")
        title("Dinner with Eleni").assertExists(); text("Today, 26 December").assertExists(); text("20:30 to 22:30").assertExists(); text("10 h 49 min").assertExists(); text("Eleni is coming").assertExists(); text("And again 10 minutes before").assertExists()
        tap("Taverna Avra, Aegean 12"); tap("Booking.pdf"); assertEquals(listOf("way Taverna Avra, Aegean 12", "open Booking.pdf"), done); tap("Eleni is coming"); button("Ask Eleni").performClick(); rule.waitForIdle(); assertEquals("invite Eleni", done.last())
        named("Share as a calendar file").performClick(); assertEquals("file Dinner with Eleni true", done.last()); named("More").performClick(); shoot("11-more"); text("30 days in the bin").assertExists(); button("Set an alarm for it").performClick(); rule.waitForIdle(); assertEquals("alarm 2026-12-26T20:30", done.last())
        named("More").performClick(); button("Share as text").performClick(); rule.waitForIdle(); assertEquals("share Dinner with Eleni\nSaturday, 26 December, 20:30 to 22:30\nTaverna Avra, Aegean 12\nAsk for a table outside", done.last())
        named("More").performClick(); button("Move to another day").performClick(); rule.waitForIdle(); shoot("12-move"); named("Wednesday, 30 December").performClick(); rule.waitForIdle(); assertEquals(at("2026-12-30T20:30"), model.find(dinner)!!.start); assertEquals(at("2026-12-30T22:30"), model.find(dinner)!!.end)
    }

    @Test fun deletesAndBringsBack() {
        fill(); start(); asked.value = "event $dinner 2026-12-26T20:30"; rule.waitForIdle(); button("Delete").performClick(); rule.waitForIdle(); title("December").assertExists(); assertTrue(model.find(dinner)!!.binned > 0)
        button("Undo").performClick(); rule.waitForIdle(); assertEquals(0L, model.find(dinner)!!.binned); model.delete(model.shown(model.find(dinner)!!, at("2026-12-26T20:30")), Which.All)
        named("Calendars and settings").performClick(); rule.waitForIdle(); tap("Bin"); shoot("13-bin"); text("26 December, gone in 30 days").assertExists(); button("Bring back").performClick(); rule.waitForIdle(); text("The bin is empty.").assertExists(); assertEquals(0L, model.find(dinner)!!.binned)
    }

    @Test fun changesOneOfARow() {
        fill(); val gym = model.state.events.first { it.title == "Gym" }.id; start(); asked.value = "event $gym 2027-01-06T18:00"; rule.waitForIdle(); text("Every week").assertExists(); button("Change").performClick(); rule.waitForIdle(); named("Starts Wednesday, 6 January").assertExists()
        field("Name").performTextReplacement("Swim"); button("Save").performClick(); rule.waitForIdle(); shoot("14-which"); button("Only this one").performClick(); rule.waitForIdle()
        fun on(day: String) = model.between(LocalDate.parse(day), LocalDate.parse(day)).map { it.event.title }
        assertTrue("Swim" in on("2027-01-06")); assertTrue("Gym" in on("2027-01-13")); assertTrue("Gym" !in on("2027-01-06"))
        asked.value = "event $gym 2027-01-13T18:00"; rule.waitForIdle(); button("Delete").performClick(); button("This and later ones").performClick(); rule.waitForIdle(); assertTrue("Gym" !in on("2027-01-20")); assertTrue("Gym" in on("2026-12-30"))
    }

    @Test fun findsEvents() {
        fill(); start(); named("Search").performClick(); rule.waitForIdle(); field("Search").performTextInput("dinner"); shoot("15-search"); text("2 events").assertExists(); text("26 December 2026, 20:30").assertExists(); button("Family").performClick(); rule.waitForIdle(); text("1 event").assertExists(); button("Dinner at Grandma’s").performClick(); rule.waitForIdle(); title("Dinner at Grandma’s").assertExists()
    }

    @Test fun setsUp() {
        start(); named("Calendars and settings").performClick(); shoot("16-settings"); named("Show Birthdays").performScrollTo().performClick(); assertTrue(contacts); assertTrue(model.cal("birthdays")!!.on)
        tap("Sunday"); tap("Hijri"); tap("Week numbers"); tap("1 hour"); tap("Keep reminding me"); tap("Save everything to a file"); assertEquals("save", done.last())
        model.state.options.run { assertEquals(java.time.DayOfWeek.SUNDAY, first); assertEquals("Hijri", second); assertTrue(weeks); assertEquals(60, soft); assertTrue(again) }
        tap("Work"); named("Teal").performClick(); button("Delete this calendar").performClick(); button("Keep it").performClick(); rule.waitForIdle(); assertEquals(CalModel.COLORS[6], model.cal("work")!!.color)
        tap("Calendar"); shoot("17-second"); text("17 Rajab").assertExists()
    }

    @Test fun addsCalendars() {
        start(); named("Calendars and settings").performClick(); rule.waitForIdle(); named("Add a calendar").performClick(); shoot("18-add")
        button("Connect").performScrollTo().performClick(); text("Fill in all three.").assertExists(); field("Address").performTextInput("cloud.example.com"); field("Name").performTextInput("me"); field("App password").performTextInput("x"); wrong = "The name or password is wrong."; tap("Connect"); text("The name or password is wrong.").assertExists()
        tap("On this phone"); field("Name of the calendar").performTextInput("School"); button("Add").performClick(); rule.waitForIdle(); text("School").assertExists()
        named("Add a calendar").performClick(); rule.waitForIdle(); tap("Holidays of another country"); tap("Germany"); text("Holidays in Germany").assertExists()
    }

    @Test fun takesFilesAndLinksFromOtherApps() {
        file = Ics.write(listOf(Event(0, "", "Concert", at("2026-12-30T21:00"), at("2026-12-30T23:00"), zone = "Europe/Athens", uid = "a"))); start(); asked.value = "file"; shoot("30-file"); title("Add this event?").assertExists(); tap("Work"); tap("Add"); assertEquals("1 event added", done.last()); assertEquals("work", last().cal)
        asked.value = "add webcals://school.example/x.ics"; rule.waitForIdle(); field("Web address").assertTextContains("webcals://school.example/x.ics"); button("Add").performClick(); rule.waitForIdle(); assertEquals("web webcals://school.example/x.ics ", done.last()); title("December").assertExists()
    }

    @Test fun startsEmpty() { model.show("holidays", false); start(); shoot("19-empty"); text("Nothing planned").assertExists(); view("List"); text("Nothing planned. Add your first event with the plus.").assertExists() }

    @Test @Config(qualifiers = "w360dp-h640dp-night-xhdpi") fun fitsTheSmallPhoneAtNight() {
        fill(); model.options { copy(weeks = true, second = "Persian") }; start(true); shoot("20-small-month"); named("Show names").performScrollTo().performClick(); shoot("21-small-names"); view("Day"); shoot("22-small-day"); asked.value = "event $dinner 2026-12-26T20:30"; shoot("23-small-event"); asked.value = "new"; shoot("24-small-new")
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.5f) fun fitsLargeText() {
        fill(); start(); shoot("25-large-month"); view("Week"); shoot("26-large-week"); view("List"); shoot("27-large-list"); asked.value = "event $dinner 2026-12-26T20:30"; shoot("28-large-event"); asked.value = "new"; shoot("29-large-new"); assertFalse(model.full); assertNull(wrong)
    }
}
