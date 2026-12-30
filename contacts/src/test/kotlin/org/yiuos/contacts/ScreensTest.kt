package org.yiuos.contacts

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.yiuos.shared.Line
import org.yiuos.shared.Person
import org.yiuos.shared.Told
import org.yiuos.shared.YiuTheme
import java.io.File
import java.nio.file.Files
import java.time.ZonedDateTime

/** Uses Contacts like a person would. The pictures in build/screens are for looking at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class ScreensTest : Outside {
    @get:Rule val rule = createComposeRule()
    private var now = ZonedDateTime.parse("2026-12-30T09:41+02:00[Europe/Athens]")
    private fun ago(days: Long) = now.minusDays(days).toInstant().toEpochMilli()
    private fun one(name: String, number: String, group: String = "", star: Boolean = false) = Person(name = name, numbers = listOf(number).filter { it.isNotEmpty() }.map { Line(it) }, groups = listOf(group).filter { it.isNotEmpty() }, star = star)
    private val book = PaperBook(listOf(
        one("Alexandros Vlachos", "+306940000011", "Work").copy(address = "Korinthou 1, Patras"), one("Anna Kosta", "+306900000000", "Friends"), one("Dimitris Ioannou", "6970000000").copy(note = "Football on Thursdays"), one("Dr. Pappas", "+302610000000", star = true).copy(job = "Dentist"),
        one("Eleni Marinou", "+306940000000", "Family", true).copy(mails = listOf(Line("eleni@example.org", "Home")), address = "Agiou Nikolaou 12, Patras", birthday = "1990-06-03", family = listOf(Line("Nikos Marinos", "Brother")), note = "Likes the blue cups from the market\nAllergic to nuts"),
        one("Ioannis Doukas", "+306940000012", "Friends"), one("Maria Zervou", "+306940000013").copy(birthday = "1996-12-30"), one("Mum", "+306940000014", "Family", true), one("Nikos Marinos", "+306940000015", "Family", true), one("Stavros", "+306940000016", "Family"), one("Theia Roula", "+306940000017", "Family"), one("Zoe", "+306940000018")),
        listOf(Talk("+306940000000", ago(3), true, false, 720), Talk("6900000000", ago(35), true, true, 200), Talk("+306940000014", ago(92), true, true, 200)))
    private val model = ContactsModel(Shelf(Files.createTempDirectory("contacts").toFile()), book, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { now }, "30").also { it.load() }
    private val asked = mutableStateOf<String?>(null); private val done = ArrayList<String>()
    private fun who(name: String) = model.people.first { it.name == name }

    override var allowed by mutableStateOf(true); override var talks by mutableStateOf(true)
    override fun allow() { allowed = true }
    override fun allowTalks() { talks = true; done += "talks" }
    override fun call(number: String) { done += "call $number" }
    override fun write(numbers: List<String>) { done += "write ${numbers.joinToString()}" }
    override fun mail(addresses: List<String>) { done += "mail ${addresses.joinToString()}" }
    override fun web(address: String) { done += "web $address" }
    override fun map(address: String) { done += "map $address" }
    override fun day(day: String) { done += "day $day" }
    override fun calls(number: String) { done += "calls $number" }
    override suspend fun photos(person: Person) = 48
    override fun openPhotos(person: Person) { done += "photos ${person.name}" }
    override fun share(people: List<Person>, name: String) { done += "share ${people.size} $name" }
    override fun pickPhoto(done: (ByteArray) -> Unit) = done(byteArrayOf(1))
    override fun pickTone(now: String, done: (String) -> Unit) = done("tone")
    override fun toneName(tone: String) = "Sea"
    override fun showOnHome(person: Person) { done += "home ${person.name}" }
    override fun scan() { done += "scan" }
    override fun stores() = listOf("phone" to "This phone", "SIM 1" to "SIM card")
    override fun bring(from: String) { done += "bring $from" }
    override fun bringLocked(password: String) { done += "locked $password" }
    override fun saveFile() { done += "save" }
    override fun saveLocked(password: String) { done += "lock $password" }
    override fun readers() = listOf(Reader("Messages", "a", true), Reader("Phone", "b", true), Reader("Calendar", "c", true), Reader("Chat", "org.chat", false), Reader("Games", "org.games", false), Reader("Taxi", "org.taxi", false))
    override fun openReader(app: String) { done += "reader $app" }
    override fun copy(text: String) { done += "copy $text" }
    override fun say(text: String) { done += text }
    override suspend fun picture(link: String): ImageBitmap? = null

    private fun start(dark: Boolean = false, at: String? = null) { asked.value = at; rule.setContent { YiuTheme(dark) { ContactsScreens(model, this, asked) } }; rule.waitForIdle() }
    private fun open(place: String) { asked.value = place; rule.waitForIdle() }
    private fun text(text: String) = rule.onNodeWithText(text)
    private fun field(name: String) = rule.onAllNodes(hasContentDescription(name) and hasSetTextAction()).onLast()
    private fun title(text: String) = rule.onNode(hasText(text) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    private fun tap(text: String) { rule.onAllNodes((hasText(text) or hasContentDescription(text)) and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun low(text: String) { rule.onAllNodes(hasScrollToNodeAction())[0].performScrollToNode(hasText(text)) }
    private fun down(text: String) { rule.onAllNodesWithText(text).onLast().performScrollTo() }
    private fun shoot(name: String) { rule.waitForIdle(); File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) } }

    @Test fun findsPeople() {
        start(); title("Contacts").assertIsDisplayed(); text("Maria turns 30 today").assertIsDisplayed(); text("Work, Patras").assertIsDisplayed(); text("Football on Thursdays").assertExists(); shoot("1-main")
        tap("Family"); assertEquals(0, rule.onAllNodesWithText("Anna Kosta").fetchSemanticsNodes().size); shoot("1-family"); tap("All"); field("Search").performTextInput("patras elen"); rule.waitForIdle(); text("Eleni Marinou").assertIsDisplayed(); field("Search").performTextReplacement("qqq"); text("Nobody was found").assertIsDisplayed()
        tap("Scan a card"); assertEquals("scan", done.last())
    }
    @Test fun jumpsToALetter() { start(); val size = rule.onRoot().fetchSemanticsNode().size; rule.onRoot().performTouchInput { down(androidx.compose.ui.geometry.Offset(size.width - 8f, size.height * .9f)); up() }; rule.waitForIdle(); text("Zoe").assertIsDisplayed() }
    @Test fun asksToSeeContacts() { allowed = false; start(); tap("Let Contacts see your contacts"); assertTrue(allowed) }
    @Test fun doesMoreWithALongPress() { start(); rule.onAllNodes(hasText("Anna Kosta") and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnLongClick); shoot("1-more"); tap("Delete"); assertEquals(11, model.people.size); text("Anna Kosta deleted").assertIsDisplayed(); tap("Undo"); assertEquals(12, model.people.size) }

    @Test fun showsAPerson() {
        model.extra(who("Eleni Marinou")) { copy(tie = "Sister", days = 14, since = ago(3), dates = mapOf("Likes the blue cups from the market" to now.toLocalDate().minusDays(18).toEpochDay())) }; start(at = "person k5"); text("Sister, in Family").assertIsDisplayed(); text("You talked 3 days ago").assertIsDisplayed(); text("Turns 37 in 155 days").assertIsDisplayed(); shoot("2-person")
        tap("Call"); assertEquals("call +306940000000", done.last()); tap("Message"); assertEquals("write +306940000000", done.last()); tap("Email"); assertEquals("mail eleni@example.org", done.last()); tap("Share"); assertEquals("share 1 Eleni Marinou", done.last())
        down("Photos with Eleni"); shoot("2-person-mid"); tap("Photos with Eleni"); assertEquals("photos Eleni Marinou", done.last()); tap("All calls"); assertEquals("calls +306940000000", done.last()); down("Delete"); shoot("2-person-end"); text("Reminds you after two weeks").assertExists()
        tap("Ringtone"); assertEquals("tone", who("Eleni Marinou").tone); tap("Ring even when it is quiet"); assertTrue(model.loud().contains("k5")); tap("Nikos Marinos"); title("Nikos Marinos").assertIsDisplayed()
    }
    @Test fun writesNotes() { start(at = "person k2"); tap("Write a note"); field("Note").performTextInput("Has a new dog"); shoot("2-note"); tap("Save"); text("Has a new dog").assertExists(); text("30 December").assertExists(); tap("Has a new dog"); tap("Delete this note"); assertEquals("", who("Anna Kosta").note) }
    @Test fun choosesOneOfTwoNumbers() { book.people = book.people.map { if (it.key == "k2") it.copy(numbers = it.numbers + Line("2610000009", "Work")) else it }; model.load(); start(at = "person k2"); tap("Call"); tap("Work"); assertEquals("call 2610000009", done.last()) }
    @Test fun setsAReminder() { talks = false; start(at = "person k12"); text("When did you last talk?").assertExists(); tap("Stay in touch"); shoot("2-touch"); tap("A month"); assertEquals(30, model.extra(who("Zoe")).days); assertEquals("talks", done.last()) }

    @Test fun makesANewContact() {
        start(); tap("New contact"); field("Name").performTextInput("Petros"); field("Number").performTextInput("6900000077"); shoot("3-new"); tap("Friends"); tap("New"); field("Name").performTextInput("Football"); tap("Add")
        down("Belongs to"); shoot("3-new-end"); field("Works at").performTextInput("City library"); tap("Belongs to"); field("Name").performTextInput("mum"); shoot("3-family"); rule.onAllNodes(hasText("Mum") and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle(); text("Mum is the").assertExists(); tap("Mother"); rule.onNodeWithText("Mother").assertExists()
        rule.runOnUiThread { }; tap("Save"); val petros = who("Petros"); assertEquals(listOf("Friends", "Football"), petros.groups); assertEquals("City library", petros.job); assertEquals(listOf(Line("Mum", "Mother")), petros.family)
    }
    @Test fun hidesAContact() { start(at = "edit k2"); down("Only in YiuOS"); tap("Only in YiuOS"); shoot("3-hidden"); tap("Save"); assertEquals(Told.STORE, who("Anna Kosta").store); title("Anna Kosta").assertIsDisplayed(); text("Only in YiuOS").assertIsDisplayed() }
    @Test fun changesAPersonAndGoesBackToThem() { start(at = "person k2"); tap("Change"); down("Only in YiuOS"); tap("Only in YiuOS"); tap("Save"); title("Anna Kosta").assertIsDisplayed(); text("Only in YiuOS").assertIsDisplayed() }
    @Test fun asksBeforeLeaving() { start(at = "edit k2"); field("Name").performTextReplacement("X"); tap("Cancel"); tap("Leave"); assertEquals(1, model.people.count { it.name == "Anna Kosta" }); title("Contacts").assertIsDisplayed() }
    @Test fun setsABirthday() { start(at = "edit k2"); tap("Birthday"); shoot("3-birthday"); tap("Set"); tap("Save"); assertEquals("--12-30", who("Anna Kosta").birthday) }
    @Test fun wantsANameOrANumber() { start(at = "new"); tap("Save"); assertEquals("Write a name or a number first", done.last()); open("new 6900000088\nLia\nlia@example.org"); field("Name").assertTextContains("Lia"); field("Email").assertTextContains("lia@example.org") }

    @Test fun looksAfterAGroup() {
        model.extra(who("Eleni Marinou")) { copy(tie = "Sister") }; model.extra(who("Mum")) { copy(tie = "Mother") }; start(at = "group Family"); text("5 people").assertIsDisplayed(); shoot("4-group"); tap("Write to all"); assertEquals(5, done.last().split(",").size); tap("Email to all"); assertEquals("mail eleni@example.org", done.last()); tap("Share"); assertEquals("share 5 Family", done.last())
        tap("Ringtone"); assertEquals("tone", who("Stavros").tone); tap("On the first page of Phone"); assertEquals(5, model.front().size); down("Someone can be in more than one group."); shoot("4-group-end")
        tap("Add people"); low("Zoe"); tap("Zoe"); shoot("4-members"); tap("Save"); assertTrue("Family" in who("Zoe").groups); tap("Change the group"); tap("Give another name"); field("Name").performTextReplacement("Home"); tap("Save"); title("Home").assertIsDisplayed(); assertEquals(6, model.members("Home").size)
    }
    @Test fun staysInTouch() {
        model.touch(who("Eleni Marinou"), 14); model.touch(who("Anna Kosta"), 30); start(at = "touch"); text("Maria turns 30").assertIsDisplayed(); text("Ioannis has a name day").assertIsDisplayed(); text("7 January, in 8 days").assertIsDisplayed(); text("You talked 5 weeks ago").assertIsDisplayed(); shoot("5-touch"); tap("Call Anna Kosta"); assertEquals("call +306900000000", done.last())
        tap("Every month"); tap("No reminder"); assertEquals(1, model.touched().size); tap("Add someone"); low("Zoe"); tap("Zoe"); tap("A week"); assertEquals(7, model.extra(who("Zoe")).days); down("Birthdays and name days"); shoot("5-touch-end"); tap("Birthdays and name days"); assertFalse(model.state.options.morning)
    }
    @Test fun tidiesUp() {
        book.people = book.people + one("Dimitris I.", "+306970000000").copy(id = 80, key = "k80", mails = listOf(Line("d.ioannou@example.org"))) + one("", "+302610000099").copy(id = 81, key = "k81") + one("Ghost", "").copy(id = 82, key = "k82"); book.people = book.people.map { if (it.key == "k3") it.copy(name = "Dimitris I. Ioannou") else it }; model.load(); model.remove(listOf(who("Zoe"))); model.undoable = null; now = now.plusDays(9)
        start(at = "tidy"); text("4 things to look at").assertIsDisplayed(); shoot("6-tidy"); tap("Mend"); assertEquals("+306970000000", who("Dimitris I. Ioannou").numbers[0].text); tap("1 without a number or email"); tap("Choose Ghost"); shoot("6-list"); tap("Delete 1"); assertTrue(model.people.none { it.name == "Ghost" })
        open("tidy"); tap("Put together"); assertTrue(model.doubles().isEmpty()); shoot("6-tidy-end"); text("Gone in 21 days").assertExists(); rule.onAllNodes(hasText("Bring back") and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle(); assertEquals(1, model.people.count { it.name == "Zoe" })
    }
    @Test fun sharesMyCard() {
        start(at = "me"); text("Write down your details").assertIsDisplayed(); shoot("7-card-empty"); tap("Write down your details"); field("Name").performTextInput("Maria K."); field("Mobile").performTextInput("6900000000"); field("Email").performTextInput("maria@example.org"); field("Address").performTextInput("Patras"); shoot("7-details"); tap("Save")
        rule.onNodeWithContentDescription("QR code of your card").assertExists(); shoot("7-card"); tap("Address"); assertEquals("Patras", model.myCard("For friends").address); tap("Share as a file"); assertEquals("share 1 Maria K.", done.last()); tap("New"); field("Name").performTextInput("Neighbours"); tap("Add"); assertEquals(3, model.cardsOfMine.size)
    }
    @Test fun setsThingsUp() {
        start(); tap("Settings"); shoot("8-settings"); tap("Last name"); assertTrue(model.state.options.last); down("Bring in contacts"); tap("Bring in contacts"); shoot("8-bring"); tap("From an old phone"); shoot("8-old"); tap("Choose the file"); assertEquals("bring file", done.last()); tap("Locked backup"); field("Password for the file").performTextInput("secret1"); field("The same again").performTextInput("secret"); tap("Choose where to save"); text("The two are not the same").assertExists(); field("The same again").performTextReplacement("secret1"); tap("Choose where to save"); assertEquals("lock secret1", done.last())
        down("3 other apps"); shoot("8-settings-end"); tap("3 other apps"); shoot("8-readers"); tap("Chat"); assertEquals("reader org.chat", done.last()); open("settings"); tap("Groups"); shoot("8-groups"); tap("Family"); title("Family").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun isDarkOnTheXperia() { start(true); shoot("9-dark"); open("person k5"); shoot("9-dark-person"); open("touch"); shoot("9-dark-touch"); open("edit k5"); shoot("9-dark-edit") }
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun growsWithTheText() { RuntimeEnvironment.setFontScale(1.5f); start(); shoot("9-big"); open("person k5"); shoot("9-big-person"); open("tidy"); shoot("9-big-tidy"); open("me"); shoot("9-big-me"); open("settings"); shoot("9-big-settings"); open("edit k5"); shoot("9-big-edit") }
    @Test fun hasRoomForFingers() {
        model.touch(who("Anna Kosta"), 30); start(); for (place in listOf("main", "person k5", "edit k5", "group Family", "touch", "tidy", "me", "settings")) { open(place); for (node in rule.onAllNodes(hasClickAction()).fetchSemanticsNodes()) { val high = node.size.height / 2f; assertTrue("$place: ${node.config.getOrNull(SemanticsProperties.Text) ?: node.config.getOrNull(SemanticsProperties.ContentDescription)} is $high high", high >= 43.5f) } }
    }
}
