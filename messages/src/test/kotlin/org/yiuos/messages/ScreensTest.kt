package org.yiuos.messages

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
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
import java.time.LocalDate
import java.time.ZonedDateTime

/** Uses Messages like a person would. The pictures in build/screens are for looking at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, qualifiers = "w360dp-h780dp-xhdpi")
class ScreensTest : Outside {
    @get:Rule val rule = createComposeRule()
    private var now = ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]")
    private fun at(time: String) = ZonedDateTime.parse("2026-12-$time:00+02:00").toInstant().toEpochMilli()
    private val paper = Paper(listOf(
        Message("m1", 1, "6955550146", "", at("26T09:10"), parts = listOf(Part("image/jpeg", "sea", "sea.jpg"))), Message("s2", 1, "6955550146", "Are we still on for tonight?", at("26T09:18")), Message("s3", 1, "6955550146", "Of course! What time?", at("26T09:20"), true, Way.Arrived), Message("s4", 1, "6955550146", "See you at 20:30! I booked outside", at("26T09:32"), read = false), Message("s5", 1, "6955550146", "Loved “Of course! What time?”", at("26T09:33")),
        Message("m6", 2, "2155550170", "Who brings the cake?", at("26T09:05")), Message("s7", 3, "MyBank", "Your code is 418 205. Don’t share it", at("26T08:51"), read = false), Message("s8", 4, "6955550112", "Call you after lunch", at("26T08:42"), true), Message("s9", 5, "PostOffice", "Your parcel is ready to pick up", at("25T12:00")),
        Message("s10", 6, "2155550199", "You won a prize! Open the link before midnight: www.my-bank.com.prize-77.com", at("24T14:02"), read = false), Message("s11", 7, "6955550133", "Καλά Χριστούγεννα σε όλους!", at("25T10:00")),
    ), listOf(Friend("Dad", "6955550112", key = "1"), Friend("Eleni", "6955550146", key = "2"), Friend("Grandma", "2155550170", key = "3"), Friend("Kostas", "6955550121", key = "4"), Friend("Μαρία", "6955550133", key = "5")), mutableMapOf(2L to listOf("2155550170", "6955550112", "6955550133")))
    private val model = MessagesModel(Shelf(Files.createTempDirectory("messages").toFile()), paper, paper, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { now }, "30").also { it.options { copy(codes = 0) }; it.load(); it.pin(1) }
    private val asked = mutableStateOf<String?>(null); private val given = mutableStateOf(emptyList<Piece>()); private val done = ArrayList<String>()

    override var main by mutableStateOf(true); override val h24 = true; override var sims = 2; override var bubbles = true; override var playing by mutableStateOf<String?>(null)
    override fun becomeMain() { main = true }; override fun call(number: String) { done += "call $number" }; override fun person(number: String) { done += "person $number" }; override fun web(url: String) { done += "web $url" }; override fun copy(text: String) { done += "copy $text" }; override fun share(message: Message) { done += "share ${message.key}" }
    override fun pick(what: String, done: (Piece) -> Unit) = done(Piece(if (what == "file") "application/pdf" else "image/jpeg", if (what == "file") "Ticket.pdf" else "photo.jpg", ByteArray(90_000)))
    override fun pickContact(done: (String) -> Unit) = done("Kostas 6955550121"); override fun place(done: (String) -> Unit) = done("I am here: https://www.openstreetmap.org/?mlat=37.97&mlon=23.72"); override fun pickDay(from: LocalDate, done: (LocalDate) -> Unit) = done(LocalDate.of(2026, 12, 31))
    override fun record(started: () -> Unit) = started(); override fun recorded(keep: Boolean) = if (keep) Piece("audio/amr", "voice.amr", ByteArray(5)) else null
    override fun play(part: Part) { playing = part.link }; override fun show(part: Part) { done += "show ${part.link}" }; override fun save(part: Part) { done += "save ${part.link}" }
    private val sea = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF4C8FC0.toInt()) }.asImageBitmap()
    override suspend fun picture(link: String, side: Int): ImageBitmap? = sea; override suspend fun backdrop(thread: Long): ImageBitmap? = sea; override fun pickBackdrop(thread: Long) { model.look(thread) { copy(picture = true) } }; override fun dropBackdrop(thread: Long) { model.look(thread) { copy(picture = false) } }
    private var pin = true; override fun unlock(done: () -> Unit) { if (pin) done() }
    override fun saveTalk(thread: Long) { done += "file $thread" }; override fun saveAll(password: String) { done += "save all $password" }; override fun bringBack() { done += "bring back" }; override fun center(): String? = "+306942000000"; override fun center(number: String) = true; override fun say(text: String) { done += "say $text" }

    private fun start(dark: Boolean = false) { rule.setContent { YiuTheme(dark) { MessagesScreens(model, this, asked, given) } }; rule.waitForIdle() }
    private fun shoot(name: String) { rule.waitForIdle(); val file = File("build/screens/$name.png"); file.parentFile!!.mkdirs(); file.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun see(text: String, part: Boolean = true) = rule.onAllNodes(hasText(text, part) or hasContentDescription(text, part)).onFirst()
    private fun tap(text: String) { val node = rule.onAllNodes((hasText(text) or hasContentDescription(text)) and hasClickAction()).onFirst(); if (rule.onAllNodes((hasText(text) or hasContentDescription(text)) and hasClickAction() and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) node.performScrollTo(); node.performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun row(text: String) = rule.onAllNodes(hasText(text, true) and hasClickAction()).onFirst()
    private fun hold(text: String) { row(text).performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle() }
    private fun write(text: String) { rule.onNodeWithContentDescription("Message").performTextInput(text); rule.waitForIdle() }
    private fun gone(text: String) = rule.onAllNodes(hasText(text, true)).assertCountEquals(0)

    @Test fun showsTheList() {
        start(); see("Eleni").assertIsDisplayed(); see("❤️ to “Of course! What time?”").assertExists(); shoot("m1-list"); see("The link is not what it says").assertExists(); tap("Copy 418205"); assertEquals("copy 418205", done.last()); see("Copied"); assertEquals(0, model.talk(3)!!.unread)
        tap("Codes"); gone("Eleni"); see("MyBank"); tap("Unread"); see("Eleni"); gone("PostOffice"); tap("Personal"); see("Grandma, Dad"); gone("MyBank")
    }
    @Test fun asksToBeTheApp() { main = false; start(); tap("Make this your app for messages"); assertEquals(true, main) }
    @Test fun talks() {
        start(); row("Eleni").performClick(); rule.waitForIdle(); shoot("m2-chat"); assertEquals(0, model.talk(1)!!.unread); see("❤️").assertExists(); gone("Loved “"); see("delivered").assertExists()
        tap("Great, see you!"); assertEquals("[6955550146]|Great, see you!||1|false", paper.sent.last()); tap("Sends with SIM 1. Change"); write("Hello 😀"); shoot("m2-writing"); tap("Send"); assertEquals("[6955550146]|Hello 😀||2|false", paper.sent.last()); rule.onNodeWithContentDescription("Record your voice").assertExists(); tap("Call Eleni"); assertEquals("call 6955550146", done.last())
    }
    @Test fun holdsAMessage() {
        start(); asked.value = "chat 1"; rule.waitForIdle(); hold("See you at 20:30"); shoot("m3-held"); tap("Star"); assertEquals(listOf("s4"), model.state.stars); hold("See you at 20:30"); tap("Answer with 👍"); assertEquals("[6955550146]|Reacted 👍 to “See you at 20:30! I booked outside”||0|false", paper.sent.last())
        hold("See you at 20:30"); tap("Copy"); assertEquals("copy See you at 20:30! I booked outside", done.last()); hold("See you at 20:30"); tap("Remind"); tap("In an hour"); assertEquals("s4", model.state.reminders[0].key); hold("See you at 20:30"); tap("Delete"); gone("See you at 20:30"); tap("Undo"); see("See you at 20:30").assertExists()
    }
    @Test fun addsThings() {
        start(); asked.value = "chat 1"; rule.waitForIdle(); tap("Add something"); shoot("m4-tray"); rule.onNodeWithText("Photo").performClick(); see("Photo, 88 KB").assertExists(); write("Look"); tap("Send"); assertEquals("[6955550146]|Look|image/jpeg|1|false", paper.sent.last())
        tap("Add something"); tap("Contact"); tap("Add something"); tap("Place"); see("Kostas 6955550121 I am here: https://www.openstreetmap.org/?mlat=37.97&mlon=23.72").assertExists(); tap("Send"); tap("Add something"); tap("Sticker"); shoot("m4-sticker"); tap("Send 🎂"); assertEquals("[6955550146]|🎂||1|false", paper.sent.last())
        tap("Add something"); tap("Event"); shoot("m4-event"); rule.onNodeWithContentDescription("What").performTextInput("Dinner"); tap("Tomorrow"); tap("Put it in the message"); see("Dinner, Sunday 27 December at 10:00").assertExists()
    }
    @Test fun sendsAVoice() { start(); asked.value = "chat 1"; rule.waitForIdle(); rule.mainClock.autoAdvance = false; rule.onNodeWithContentDescription("Record your voice").performSemanticsAction(SemanticsActions.OnClick); rule.mainClock.advanceTimeBy(3300); see("0:0").assertExists(); rule.onAllNodes(hasText("Send") and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick); rule.mainClock.advanceTimeBy(600); assertEquals("[6955550146]||audio/amr|1|false", paper.sent.last()) }
    @Test fun writesToNewPeople() {
        start(); tap("New message"); shoot("m5-new"); rule.onNode(hasSetTextAction()).performTextInput("kost"); row("Kostas").performClick(); rule.waitForIdle(); rule.onNode(hasSetTextAction()).performTextInput("2105550000"); rule.waitForIdle(); tap("Write to 21 0555 0000"); see("Everyone sees each other").assertExists(); shoot("m5-group"); tap("Write to 2 people"); write("Hi both"); tap("Send"); assertEquals("[6955550121, 2105550000]|Hi both||1|false", paper.sent.last())
    }
    @Test fun holdsAConversation() {
        start(); hold("Grandma, Dad"); shoot("m6-hold"); tap("Let it stay at the top"); assertEquals(listOf(2L, 1L), model.state.pins); hold("Grandma, Dad"); tap("No sound"); tap("Always"); assertEquals(true, model.muted(2)); hold("Grandma, Dad"); tap("Hide behind your PIN"); gone("Grandma, Dad"); pin = false; tap("Hidden conversations"); gone("Grandma, Dad"); pin = true; tap("Hidden conversations"); see("Grandma, Dad").assertExists(); tap("Hide no more"); tap("Messages"); see("Grandma, Dad").assertExists()
        hold("PostOffice"); tap("Delete"); gone("Your parcel"); tap("Undo"); see("PostOffice").assertExists(); hold("PostOffice"); tap("Put away"); gone("PostOffice")
    }
    @Test fun swipes() { start(); row("Call you after").performTouchInput { swipeRight(20f, 700f) }; rule.waitForIdle(); assertEquals("call 6955550112", done.last()); row("PostOffice").performTouchInput { swipeLeft(570f, 10f) }; rule.waitForIdle(); gone("PostOffice"); assertEquals(1, model.awayTalks().size) }
    @Test fun warnsAboutTraps() {
        start(); row("You won a prize").performClick(); rule.waitForIdle(); shoot("m7-trap"); see("This may be a trap").assertExists(); see("my-bank.com", false).assertExists(); see("prize-77.com", false).assertExists(); tap("Show what I can do"); tap("Open the link anyway"); assertEquals("web https://www.my-bank.com.prize-77.com", done.last()); tap("Block and delete"); assertTrue("2155550199" in paper.stopped); gone("You won a prize")
    }
    @Test fun sendsLater() {
        start(); asked.value = "chat 1"; rule.waitForIdle(); write("Good luck!"); rule.onNodeWithContentDescription("Send").performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle(); shoot("m8-later"); see("To Eleni").assertExists(); see("Sends tomorrow at 8:00").assertExists(); tap("Another day"); tap("Every year"); see("Sends 31 December at 8:00, then every year").assertExists(); tap("Set"); assertEquals("Good luck!", model.state.later[0].text); rule.onNodeWithContentDescription("Record your voice").assertExists()
        asked.value = "waiting"; rule.waitForIdle(); row("Good luck!").performClick(); rule.waitForIdle(); tap("Do not send"); assertEquals(0, model.state.later.size)
    }
    @Test fun tellsAboutAConversation() {
        start(); asked.value = "about 1"; rule.waitForIdle(); shoot("m9-about"); tap("Picture behind"); assertEquals(true, model.look(1).picture); tap("Colour of the bubbles"); tap("Purple"); assertEquals(2, model.look(1).color); shoot("m9-colors"); tap("Back"); tap("See all"); tap("Photo"); assertEquals("show sea", done.last()); asked.value = "chat 1"; rule.waitForIdle(); shoot("m9-look")
        asked.value = "about 2"; rule.waitForIdle(); shoot("m9-group"); tap("Write to each one alone"); assertEquals(true, model.look(2).alone); tap("Save the conversation to a file"); assertEquals("file 2", done.last())
    }
    @Test fun searches() { start(); tap("Search"); rule.onNode(hasSetTextAction()).performTextInput("20:30"); rule.waitForIdle(); rule.mainClock.advanceTimeBy(500); shoot("m10-search"); row("I booked").performClick(); rule.waitForIdle(); rule.onNodeWithContentDescription("Message").assertExists(); asked.value = "search"; rule.waitForIdle(); rule.onNode(hasSetTextAction()).performTextReplacement("ΧΡΙΣΤΟΥΓΕΝΝΑ"); rule.waitForIdle(); rule.mainClock.advanceTimeBy(500); rule.waitForIdle(); see("Μαρία").assertExists() }
    @Test fun setsThingsUp() {
        start(); tap("Settings"); shoot("m11-settings"); tap("Name"); assertEquals("Name", model.state.options.lock); tap("Greek letters as Latin"); assertEquals(true, model.state.options.latin); tap("Large"); assertEquals(2, model.state.options.size); tap("Quick answers"); shoot("m11-quick"); tap("Delete Yes"); assertEquals(5, model.state.options.quick.size); tap("Settings"); tap("Swipe a conversation"); tap("Read"); assertEquals("Read", model.state.options.right); tap("Settings")
        tap("Blocked"); rule.onNodeWithContentDescription("Number").performTextInput("2155550199"); tap("Block"); assertTrue("2155550199" in paper.stopped); tap("Settings"); tap("Save all to a file"); rule.onNodeWithContentDescription("Password").performTextInput("sea and sun"); rule.onNodeWithContentDescription("Password again").performTextInput("sea and sun"); tap("Choose where"); assertEquals("save all sea and sun", done.last())
    }
    @Test fun bringsBackFromTheBin() { model.delete(5); start(); asked.value = "bin"; rule.waitForIdle(); shoot("m12-bin"); tap("Bring back PostOffice".removePrefix("Bring back ")); assertEquals(0, model.state.bin.size) }
    @Test fun keepsPhotosOfStrangersClosed() { paper.all += Message("m30", 6, "2155550199", "", at("26T09:40"), parts = listOf(Part("image/jpeg", "x"))); model.load(); start(); asked.value = "chat 6"; rule.waitForIdle(); tap("Photo from a stranger. Show"); rule.onNodeWithContentDescription("Photo").assertExists() }
    @Test fun answersNoCompanies() { start(); asked.value = "chat 3"; rule.waitForIdle(); see("You cannot answer this sender").assertExists(); rule.onAllNodesWithContentDescription("Message").assertCountEquals(0); shoot("m13-company") }
    @Test fun takesWhatIsShared() { start(); given.value = listOf(Piece("image/jpeg", "a.jpg", ByteArray(3000))); asked.value = "to 6955550121\nLook at this"; rule.waitForIdle(); see("Look at this").assertExists(); see("Photo, 3 KB").assertExists(); tap("Send"); assertEquals("[6955550121]|Look at this|image/jpeg|1|false", paper.sent.last()) }
    @Test fun triesAgain() { paper.all += Message("s40", 1, "6955550146", "Lost", at("26T09:40"), true, Way.Failed); model.load(); start(); asked.value = "chat 1"; rule.waitForIdle(); see("Not sent. Tap to try again").assertExists(); row("Lost").performClick(); assertEquals("again s40", paper.sent.last()) }
    @Test @Config(qualifiers = "w360dp-h640dp-night-xhdpi") fun fitsTheXperia() { start(true); shoot("x1-list"); asked.value = "chat 1"; rule.waitForIdle(); shoot("x2-chat"); tap("Add something"); shoot("x3-tray"); asked.value = "danger s10"; rule.waitForIdle(); shoot("x4-trap") }
    @Test fun fitsLargeText() { RuntimeEnvironment.setFontScale(1.6f); start(); shoot("l1-list"); asked.value = "chat 1"; rule.waitForIdle(); shoot("l2-chat"); hold("See you at 20:30"); shoot("l3-held"); asked.value = "later 1"; rule.waitForIdle(); shoot("l4-later"); asked.value = "settings"; rule.waitForIdle(); shoot("l5-settings") }
}
