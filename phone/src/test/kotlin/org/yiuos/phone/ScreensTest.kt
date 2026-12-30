package org.yiuos.phone

import org.yiuos.shared.Line
import org.yiuos.shared.Person
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.yiuos.shared.YiuTheme
import java.io.File
import java.nio.file.Files
import java.time.ZonedDateTime

/** Uses Phone like a person would. The pictures in build/screens are for looking at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class ScreensTest : Outside, Exchange {
    @get:Rule val rule = createComposeRule()
    private var now = ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]")
    private fun at(time: String) = ZonedDateTime.parse("2026-12-${time}:00+02:00").toInstant().toEpochMilli()
    private fun one(name: String, number: String, group: String = "", star: Boolean = false) = Person(name = name, numbers = listOf(Line(number)), groups = listOf(group).filter { it.isNotEmpty() }, star = star, store = "phone")
    private val book = PaperBook(listOf(one("Dad", "6955550112", "Family", true), one("Eleni", "6955550146", "Friends", true).copy(mails = listOf(Line("eleni@example.com", "Home")), birthday = "--06-03", nameDay = "--05-21", note = "Allergic to nuts"), one("Grandma", "2155550170", "Family", true), one("Kostas", "6955550121", "Work"), one("Maria", "6955550133", "Family", true), one("Nikos", "6955550158", "Friends"), one("School", "2155550104"), one("Sofia", "6955550189", "Work"), one("Taverna Avra", "2155550193"), one("Yannis", "6955550127", "Friends")),
        listOf(Call(1, "6955550146", Way.In, at("26T09:12"), 240, 1), Call(2, "6955550112", Way.Missed, at("26T08:40"), 0, 1), Call(3, "6955550112", Way.Missed, at("26T08:39"), 0, 1), Call(4, "2155550104", Way.Out, at("26T08:15"), 120, 2), Call(5, "2155550199", Way.Stopped, at("26T08:02"), 0, 1), Call(6, "6955550133", Way.In, at("25T20:31"), 1020, 1), Call(7, "2155550193", Way.Out, at("25T18:05"), 0, 1), Call(8, "", Way.In, at("25T16:44"), 35, 1)))
    private val model = PhoneModel(Shelf(Files.createTempDirectory("phone").toFile()), book, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { now }, "30").also { it.load() }
    private val asked = mutableStateOf<String?>(null)
    private val done = ArrayList<String>()

    override var main by mutableStateOf(true); override var allowed by mutableStateOf(true); override val h24 = true; override var sims = 2; override var system = true
    override fun becomeMain() { main = true }
    override fun allow() { allowed = true }
    override fun call(number: String, sim: Int) { done += "call $number $sim" }
    override fun urgent(number: String) = number == "112"
    override fun voicemail() { done += "voicemail" }
    override fun write(number: String, text: String) { done += "write $number$text" }
    override fun mail(address: String) { done += "mail $address" }
    override fun web(address: String) { done += "web $address" }
    override fun map(address: String) { done += "map $address" }
    override fun day(day: String) { done += "day $day" }
    override fun shareCard(person: Person) { done += "share ${person.name}" }
    override fun pickPhoto(done: (ByteArray) -> Unit) = done(byteArrayOf(1))
    override fun pickTone(now: String, done: (String) -> Unit) = done("tone")
    override fun toneName(tone: String) = "Aegean waves"
    override fun showOnHome(person: Person) { done += "home ${person.name}" }
    override fun stores() = listOf("phone" to "This phone", "SIM 1" to "SIM 1")
    override fun settings(what: String) { done += "settings $what" }
    override fun bring(from: String) { done += "bring $from" }
    override fun saveFile() { done += "save" }
    override fun sellersFile() { model.sellers("2155550199\n2155550198") }
    override fun loud(done: () -> Unit) = done()
    override fun copy(text: String) { done += "copy $text" }
    override fun beep(key: Char) {}
    var other = false; override fun contacts(place: String) = other.also { if (it) done += "contacts $place" }
    override fun say(text: String) { done += text }
    override suspend fun picture(link: String): ImageBitmap? = null

    override var calls by mutableStateOf(emptyList<Live>()); override var muted by mutableStateOf(false); override var sound by mutableStateOf(Sound.Ear); override var sounds by mutableStateOf(listOf(Sound.Ear, Sound.Speaker)); override var recording by mutableStateOf(false); override var canRecord = true
    override fun answer(id: String) { calls = calls.map { if (it.id == id) it.copy(talk = Talk.Live, since = now.toInstant().toEpochMilli() - 72_000) else if (it.talk == Talk.Live) it.copy(talk = Talk.Held) else it } }
    override fun decline(id: String, text: String?) { done += "decline $text" }
    override fun end(id: String) { calls = calls.map { it.copy(talk = Talk.Over, over = it.since + 95_000) } }
    override fun hold(id: String, on: Boolean) { calls = calls.map { it.copy(talk = if (on) Talk.Held else Talk.Live) } }
    override fun swap() { calls = calls.map { it.copy(talk = if (it.talk == Talk.Held) Talk.Live else Talk.Held) } }
    override fun merge() { done += "merge" }
    override fun mute(on: Boolean) { muted = on }
    override fun sound(to: Sound) { sound = to }
    override fun tone(id: String, key: Char) { done += "tone $key" }
    override fun silence() { done += "silence" }
    override fun record(on: Boolean) { recording = on }
    override fun write(number: String) { done += "write $number" }
    override fun choose(id: String, sim: Int) { done += "choose $sim" }
    override fun another() { done += "another" }
    override fun close() { done += "close" }
    override fun again(number: String) { done += "again $number" }

    private fun start(dark: Boolean = false) = rule.setContent { YiuTheme(dark) { PhoneScreens(model, this, asked) } }
    private fun talk() = rule.setContent { CallScreen(model, this, this) }
    private fun text(text: String) = rule.onNodeWithText(text)
    private fun named(name: String) = rule.onNodeWithContentDescription(name)
    private fun field(name: String) = rule.onNode(hasContentDescription(name) and hasSetTextAction())
    private fun title(text: String) = rule.onNode(hasText(text) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    private fun button(text: String) = rule.onNode((hasText(text) or hasContentDescription(text)) and hasClickAction())
    private fun tap(text: String) { rule.onAllNodes((hasText(text) or hasContentDescription(text)) and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun low(text: String) { rule.onAllNodes(hasScrollToNodeAction())[0].performScrollToNode(hasText(text)) }
    private fun shoot(name: String) { rule.waitForIdle(); File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun big(size: Float) { RuntimeEnvironment.setFontScale(size) }

    @Test fun callsFromTheKeypad() {
        start(); tap("3 DEF"); tap("5 JKL"); named("Call Eleni").assertIsDisplayed(); shoot("1-keypad"); tap("Call Eleni"); text("Call Eleni with").assertIsDisplayed(); tap("Personal"); assertEquals("call 6955550146 1", done.last())
        tap("Delete the last digit"); tap("Delete the last digit"); for (key in listOf("2 ABC", "1, hold for voicemail", "5 JKL", "5 JKL", "5 JKL", "5 JKL", "0, hold for plus", "1, hold for voicemail", "9 WXYZ", "9 WXYZ")) tap(key); named("Number 21 5555 0199").assertExists(); text("Add to Contacts").assertExists(); tap("Call with Work"); assertEquals("call 2155550199 2", done.last())
        tap("Write a message"); assertEquals("write 2155550199", done.last()); named("Delete the last digit").performSemanticsAction(SemanticsActions.OnLongClick); tap("Call with Work"); named("Number 21 5555 0104").assertExists()
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun showsTheWholeNumber() {
        start(); for (number in listOf("6955550146", "+306955550146", "00306955550146,123")) {
            asked.value = "dial $number"; rule.waitForIdle(); val all = ArrayList<androidx.compose.ui.text.TextLayoutResult>(); named("Number " + model.nice(number)).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(all) }; shoot("1-long"); assertEquals(number, false, all[0].isLineEllipsized(0) || all[0].didOverflowWidth)
        }
    }

    @Test fun holdsKeys() {
        model.options { copy(speed = mapOf(2 to "6955550112"), sim = 1) }; start(); fun hold(name: String) = named(name).performSemanticsAction(SemanticsActions.OnLongClick)
        hold("1, hold for voicemail"); assertEquals("voicemail", done.last()); hold("2 ABC"); assertEquals("call 6955550112 1", done.last()); hold("3 DEF"); assertTrue(done.last().startsWith("Nobody is on 3")); hold("0, hold for plus"); named("Number +").assertExists()
    }

    @Test fun asksToBeThePhoneApp() { main = false; allowed = false; start(); tap("Make this your phone app"); assertTrue(main); tap("Let Phone see your contacts"); text("Type a number or a name.").assertIsDisplayed() }

    @Test fun looksAtRecentCalls() {
        start(); tap("Recents"); text("Dad (2)").assertIsDisplayed(); shoot("2-recents"); tap("More about Dad".let { "Dad (2)" }); shoot("2-recents-open"); tap("Remind"); tap("In an hour"); assertEquals(1, model.state.reminders.size)
        rule.onNode(hasText("Block") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle(); assertTrue(model.blocked("6955550112")); rule.onNode(hasText("Unblock") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        rule.onNode(hasText("Unknown") and isSelectable()).performClick(); text("Dad (2)").assertDoesNotExist(); text("Hidden number").assertExists(); rule.onNode(hasText("Work") and isSelectable()).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle(); text("School").assertExists(); text("Eleni").assertDoesNotExist()
        rule.onNode(hasText("All") and isSelectable()).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle(); low("Delete all calls"); tap("Delete all calls"); tap("Delete 8"); text("No calls here").assertExists(); assertTrue(book.calls.isEmpty())
    }

    @Test fun looksAtContacts() {
        start(); tap("Contacts"); shoot("3-contacts"); named("Call Eleni").performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle(); tap("Work"); assertEquals("call 6955550146 2", done.last())
        field("Name or number").performTextInput("ele"); tap("Eleni"); title("Eleni").assertIsDisplayed(); shoot("4-person"); tap("eleni@example.com"); assertEquals("mail eleni@example.com", done.last()); tap("3 June"); assertEquals("day --06-03", done.last())
        tap("Take out of favourites"); assertEquals(false, model.people.first { it.name == "Eleni" }.star); tap("Ringtone"); assertEquals("tone", model.people.first { it.name == "Eleni" }.tone); tap("Ring even when it is quiet"); rule.waitForIdle(); assertTrue(model.extra(model.who("6955550146")).loud)
        tap("Put on Home"); assertEquals("home Eleni", done.last()); tap("Delete"); rule.onAllNodes(hasText("Delete") and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle(); assertEquals(9, model.people.size); tap("Undo"); assertEquals(10, model.people.size)
    }

    @Test fun writesAContact() {
        start(); asked.value = "new 2101234567"; rule.waitForIdle(); field("Name").performTextInput("Zoe"); shoot("5-edit"); tap("Another number"); field("Home").performTextInput("2107654321"); tap("Friends"); tap("More"); field("Email").performTextInput("zoe@example.com"); tap("Birthday"); shoot("5-birthday"); tap("Set"); field("Note").performTextInput("Vet"); tap("Save")
        val zoe = model.people.first { it.name == "Zoe" }; assertEquals(listOf(Line("2101234567"), Line("2107654321", "Home")), zoe.numbers); assertEquals("Friends", zoe.group); assertEquals("--12-26", zoe.birthday); assertEquals("Vet", zoe.note); assertEquals("phone", zoe.store)
        asked.value = "person ${zoe.key}"; rule.waitForIdle(); tap("Change"); field("Name").performTextInput("X"); tap("Cancel"); tap("Leave"); title("Zoe").assertIsDisplayed(); assertEquals("Zoe", model.person(zoe.key)!!.name)
    }

    @Test fun editsWhatAnotherAppAsks() { start(); asked.value = "edit ${model.people.first { it.name == "Eleni" }.key}"; rule.waitForIdle(); field("Name").assertTextContains("Eleni") }
    @Test fun takesANewContactFromAnotherApp() { start(); asked.value = "new 2101234567\nZoe\nzoe@example.com"; rule.waitForIdle(); field("Name").assertTextContains("Zoe"); field("Email").assertTextContains("zoe@example.com"); tap("Save"); assertEquals(listOf(Line("zoe@example.com", "Home")), model.who("2101234567")!!.mails) }
    @Test fun showsMyCard() { start(); tap("Contacts"); tap("My card"); field("Name").performTextInput("Manolis"); field("Mobile").performTextInput("6900000000"); named("QR code of your card").assertExists(); shoot("6-card"); assertEquals("6900000000", model.state.me.numbers[0].text); tap("Share as a file"); assertEquals("share Manolis", done.last()) }

    @Test fun putsDoublesTogether() { book.people = book.people + one("eleni", "2100000000").copy(id = 40, key = "k40"); model.load(); start(); tap("Contacts"); tap("1 person is saved twice"); shoot("6-twice"); tap("Put together"); text("Nobody is saved twice").assertExists(); assertEquals(2, model.who("2100000000")!!.numbers.size) }

    @Test fun searches() { model.note("2155550104", "Bring the form"); start(); tap("Search"); field("Search").performTextInput("ma"); rule.waitForIdle(); text("Grandma").assertExists(); shoot("7-search"); field("Search").performTextReplacement("form"); text("School").assertExists(); field("Search").performTextReplacement("zzz"); text("Nothing found").assertExists() }

    @Test fun setsUp() {
        start(); tap("Settings"); shoot("8-settings"); rule.onAllNodes(hasText("Work") and isSelectable())[0].performSemanticsAction(SemanticsActions.OnClick); assertEquals(2, model.state.options.sim); tap("Turn over to silence"); assertEquals(false, model.state.options.flip); tap("Forward calls and second call"); assertEquals("settings forward", done.last())
        tap("Quick replies"); tap("Another one"); field("Reply").performTextInput("Later!"); tap("Save"); assertEquals(5, model.state.options.quick.size); tap("Settings"); tap("Speed dial"); tap("2, add someone"); rule.onAllNodes(hasText("Eleni") and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle(); assertEquals("6955550146", model.state.options.speed[2]); shoot("9-speed"); tap("2, Eleni. Take away"); assertTrue(model.state.options.speed.isEmpty()); tap("Settings")
        tap("Emergency card"); tap("Blood type"); tap("0+"); tap("Allergies"); field("Allergies").performTextInput("Nuts"); tap("Save"); tap("Who to call"); rule.onAllNodes(hasText("Dad") and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle(); assertEquals(Card("0+", "Nuts", "", "Dad", "6955550112"), model.state.card); tap("Settings"); tap("Names"); field("Name of SIM 1").performTextReplacement("Home"); assertEquals("Home", model.state.options.sims[0])
    }

    @Test fun blocksNumbers() {
        start(); tap("Settings"); rule.onNode(hasText("Blocked calls") and hasClickAction()).performClick(); rule.waitForIdle(); field("Number to block").performTextInput("801"); tap("Block this number"); field("Number to block").performTextInput("2155550199"); tap("Block this number"); assertEquals(listOf("801*", "2155550199"), model.state.rules.list); tap("List of known sellers"); assertEquals(2, model.sellers.size); shoot("10-blocked")
        tap("Hidden numbers"); assertTrue(model.state.rules.hidden); tap("Not in Contacts"); tap("Quiet"); assertEquals(Rest.Quiet, model.state.rules.rest); tap("Let 21 5555 0199 call again"); assertEquals(1, model.state.rules.list.size)
    }

    @Test fun answersACall() {
        calls = listOf(Live("a", "6955550146", Talk.Rings, sim = 1)); talk(); title("Eleni").assertIsDisplayed(); text("Mobile, calling Personal").assertExists(); shoot("11-incoming"); tap("Reply"); assertEquals("silence", done.last()); shoot("11-reply"); tap("In a meeting. Is it urgent?"); assertEquals("decline In a meeting. Is it urgent?", done.last()); tap("Write something else"); field("Message").performTextInput("Hi"); tap("Decline and send"); assertEquals("decline Hi", done.last())
    }

    @Test fun talks() {
        calls = listOf(Live("a", "6955550146", Talk.Rings, sim = 1)); talk(); go(100); fun push(name: String) { button(name).performSemanticsAction(SemanticsActions.OnClick); go(600) }
        go(700); push("Answer"); text("01:12").assertIsDisplayed(); fun tile(name: String) = push(name)
        tile("Speaker"); assertEquals(Sound.Speaker, sound); shot("12-talk"); tile("Mute"); assertTrue(muted); tile("Record"); text("Recording. Tell Eleni").assertExists(); tile("Keypad"); push("5 JKL"); assertEquals("tone 5", done.last()); shot("12-pad"); push("Hide the keypad"); tile("Hold"); text("On hold").assertExists(); tile("Add a call"); assertEquals("another", done.last())
        push("Write a note"); field("Note").performTextInput("Milk"); go(100); push("Save"); assertEquals("Milk", model.notes("6955550146")[0].third); push("End"); text("Call ended, 01:35").assertExists(); shot("12-over"); push("Call again"); assertEquals("again 6955550146", done.last())
    }
    private fun go(time: Long) { rule.mainClock.advanceTimeBy(time); rule.waitForIdle() }
    private fun shot(name: String) { File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) } }

    @Test fun talksWithTwo() {
        canRecord = false; sounds = listOf(Sound.Ear, Sound.Speaker, Sound.Air); calls = listOf(Live("a", "6955550146", Talk.Held, 1, 1), Live("b", "", Talk.Live, now.toInstant().toEpochMilli() - 5000, 2, canMerge = true)); talk(); go(100); text("Eleni waits").assertExists(); title("Hidden number").assertExists(); shot("13-two"); button("Eleni waits").performClick(); go(300); title("Eleni").assertExists(); text("Hidden number waits").assertExists()
    }

    @Test @Config(qualifiers = "w360dp-h640dp-night-xhdpi") fun fitsTheXperia() {
        start(true); tap("3 DEF"); tap("5 JKL"); named("Call Eleni").assertIsDisplayed(); named("Call with Work").assertIsDisplayed(); shoot("20-keypad"); tap("Recents"); shoot("20-recents"); tap("Contacts"); shoot("20-contacts")
    }
    /** Whoever types when a call jumps up does not answer or decline by accident. */
    @Test fun ignoresTheFirstMomentOfACall() { calls = listOf(Live("a", "6955550146", Talk.Rings, sim = 1)); rule.mainClock.autoAdvance = false; talk(); rule.mainClock.advanceTimeBy(100); named("Decline").performClick(); rule.mainClock.advanceTimeBy(100); assertTrue(done.isEmpty()); rule.mainClock.advanceTimeBy(700); named("Answer").performClick(); rule.mainClock.advanceTimeBy(300); assertEquals(Talk.Live, calls.first().talk) }
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun answersOnTheXperia() { calls = listOf(Live("a", "6955550146", Talk.Rings, sim = 1)); talk(); named("Answer").assertIsDisplayed(); shoot("20-incoming"); answer("a"); go(300); text("End").assertIsDisplayed(); shot("20-talk") }
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun growsWithTheText() { big(1.5f); start(); tap("3 DEF"); tap("5 JKL"); shoot("21-keypad"); tap("Recents"); shoot("21-recents"); asked.value = "person k2"; rule.waitForIdle(); shoot("21-person"); tap("Contacts"); }
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun answersWithLargeText() { big(1.5f); calls = listOf(Live("a", "6955550146", Talk.Rings, sim = 1)); talk(); named("Answer").assertIsDisplayed(); shoot("21-incoming") }

    @Test fun asksForTheSim() { calls = listOf(Live("a", "6955550146", Talk.Dials, out = true, choose = true)); talk(); text("Call Eleni with").assertIsDisplayed(); tap("Work"); assertEquals("choose 2", done.last()) }
    @Test fun opensContactsForPeople() { other = true; start(); tap("Contacts"); tap("New contact"); assertEquals("contacts new", done.last()); low("Kostas"); tap("Kostas"); assertEquals("contacts person k4", done.last()); asked.value = "edit k4"; rule.waitForIdle(); assertEquals("contacts edit k4", done.last()); tap("Recents"); tap("Settings"); title("Settings").assertIsDisplayed() }
    @Test fun showsAGroupOnTheFirstPage() { book.told = Given(front = listOf("k1", "k5")); model.load(); start(); shoot("22-front"); tap("Call Maria"); text("Call Maria with").assertIsDisplayed() }
    @Test fun callsForHelpAtOnce() { start(); asked.value = "number 112"; rule.waitForIdle(); tap("Call"); assertEquals("call 112 0", done.last()) }
    @Test fun showsTheEmergencyCard() { var called = false; rule.setContent { YiuTheme { HelpScreen(Card("0+", "Nuts", "", "Dad", "6955550112"), model::nice, { called = true }) { } } }; shoot("14-help"); button("Call Dad").performClick(); assertTrue(called) }
}
