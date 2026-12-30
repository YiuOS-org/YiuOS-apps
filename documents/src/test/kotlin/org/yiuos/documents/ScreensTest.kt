package org.yiuos.documents

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.rendering.PDFRenderer
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.yiuos.shared.YiuTheme

private val LETTER = listOf("RENT CONTRACT", "", "Signed in Patras on 2 May 2025 between the owner and the", "tenant of the flat at Korinthou 1.", "", "1. The rent is 420 euros and is paid in the first five days", "of every month into the account of the owner.", "", "2. The owner keeps one month as a deposit and returns it", "within thirty days after the tenant has moved out.", "", "3. The tenant pays for water, light and warmth.")
fun bookOf(chapters: Int, title: String = "The lighthouse keeper"): File = zip(".epub", "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="content.opf"/></rootfiles></container>""",
    "content.opf" to """<package><metadata><dc:title>$title</dc:title><dc:creator>M. K.</dc:creator></metadata><manifest>${(1..chapters).joinToString("") { """<item id="c$it" href="$it.xhtml" media-type="application/xhtml+xml"/>""" }}</manifest><spine>${(1..chapters).joinToString("") { """<itemref idref="c$it"/>""" }}</spine></package>""",
    *(1..chapters).map { "$it.xhtml" to "<html><body><h1>Chapter $it</h1>" + "<p>The boat came on <i>Thursdays</i>, if the sea was calm. It brought flour, letters and the news of the week before, and it took away the empty bottles.</p><p>He counted the potatoes twice. There were enough for nine days, or for eleven if the wind stayed in the north and nobody came to visit.</p>".repeat(6) + "</body></html>" }.toTypedArray())
fun money(): File { fun row(n: Int, vararg cells: String) = "<row r=\"$n\">" + cells.joinToString("") { if (it.startsWith("=")) "<c><f>${it.drop(1).substringBefore('|')}</f><v>${it.substringAfter('|')}</v></c>" else if (it.toDoubleOrNull() != null) "<c><v>$it</v></c>" else "<c t=\"inlineStr\"><is><t>$it</t></is></c>" } + "</row>"
    return zip(".xlsx", "xl/workbook.xml" to """<workbook><sheets><sheet name="Months" sheetId="1" r:id="rId1"/><sheet name="Savings" sheetId="2" r:id="rId2"/></sheets></workbook>""", "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="rId1" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Target="worksheets/sheet2.xml"/></Relationships>""",
        "xl/worksheets/sheet1.xml" to "<worksheet><sheetData>" + row(1, "Month", "Rent", "Food", "Light", "Together") + row(2, "October", "420", "310", "64", "=SUM(B2:D2)|794") + row(3, "November", "420", "285", "71", "=SUM(B3:D3)|776") + row(4, "December", "420", "356", "88", "=SUM(B4:D4)|864") + row(5, "Together", "=SUM(B2:B4)|1260", "=SUM(C2:C4)|951", "=SUM(D2:D4)|223", "=SUM(E2:E4)|2434") + "</sheetData></worksheet>",
        "xl/worksheets/sheet2.xml" to "<worksheet><sheetData>" + row(1, "Name", "Euros") + row(2, "Deposit", "420") + row(3, "Boiler", "150") + "</sheetData></worksheet>") }

/** Uses Documents like a person would. The pictures in build/screens are for looking at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class ScreensTest : Outside {
    @get:Rule val rule = createComposeRule()
    private val shed = Shed(); private lateinit var model: DocsModel; private val asked = mutableStateOf<String?>(null); private val done = ArrayList<String>(); private var give = emptyList<File>(); private var secret = false
    @Before fun begin() { PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication()); model = shed.model() }
    @After fun end() { shed.index.close(); shed.root.deleteRecursively() }

    override var allowed by mutableStateOf(true)
    override fun allow() { allowed = true }
    override suspend fun leaves(path: String) = try { object : Leaves { val all = PDDocument.load(model.shown(path)); val draw = PDFRenderer(all); override val count = all.numberOfPages
        override fun shape(number: Int) = all.getPage(number).run { val b = cropBox; if (rotation % 180 == 0) b.height / b.width else b.width / b.height }
        private var shut = false
        @Synchronized override fun page(number: Int, wide: Int): ImageBitmap? = if (shut) null else draw.renderImage(number, wide / all.getPage(number).run { if (rotation % 180 == 0) cropBox.width else cropBox.height }).asImageBitmap()
        @Synchronized override fun close() { shut = true; all.close() } } } catch (_: java.io.IOException) { null }
    override fun share(files: List<File>) { done += "share " + files.joinToString { it.name } }
    override fun print(path: String) { done += "print ${File(path).name}" }
    override fun scan() { done += "scan" }
    override fun pick(what: Bring, done: (List<File>) -> Unit) { this.done += "pick $what"; done(give) }
    override fun awake(on: Boolean) { done += "awake $on" }
    override fun secret(on: Boolean) { secret = on }
    private var bars: Boolean? = null
    override fun bars(dark: Boolean?) { bars = dark }
    override fun notices() { done += "notices" }
    private var later: (suspend () -> Unit) -> Unit = { runBlocking { it() } }
    override fun later(work: suspend () -> Unit) = later.invoke(work)

    private fun fill() {
        shed.put("Documents/Rent contract.pdf", paper(LETTER, listOf("Page two", "The deposit is 420 euros."), listOf("Page three")), 0); shed.put("Documents/Household 2026.xlsx", money(), 1); shed.put("Download/Library card.pdf", libraryCard(LETTER), 2); shed.put("Documents/Letter to the bank.docx", zip(".docx", "word/document.xml" to "<w:document><w:body><w:p><w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr><w:r><w:t>Letter to the bank</w:t></w:r></w:p><w:p><w:r><w:t>I am writing about the deposit of 420 euros.</w:t></w:r></w:p></w:body></w:document>"), 3)
        shed.put("Documents/Packing list.txt", file(".txt", "Socks\nBlue cup\nBook"), 6); shed.put("Documents/The lighthouse keeper.epub", bookOf(12), 4)
    }
    private fun start(dark: Boolean = false, at: String? = null) { if (model.items.isEmpty()) { fill(); runBlocking { model.look().join() } }; asked.value = at; rule.setContent { YiuTheme(dark) { DocsScreens(model, this, asked) } }; rule.waitForIdle() }
    private fun at(name: String) = model.items.first { it.name == name }.path
    private fun begin(what: String, name: String, dark: Boolean = false) { fill(); runBlocking { model.look().join() }; start(dark, if (what in listOf("mark", "fill")) "$what 0 ${at(name)}" else "$what ${at(name)}"); calm() }
    private fun open(place: String) { asked.value = place; calm() }
    /** Pages are drawn on another thread. */
    private fun calm() { repeat(5) { rule.waitForIdle(); Thread.sleep(20); rule.mainClock.advanceTimeBy(120) }; rule.waitForIdle() }
    private fun text(text: String) = rule.onNodeWithText(text)
    private fun count(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().size
    private fun named(name: String) = rule.onNodeWithContentDescription(name)
    private fun field(name: String) = rule.onAllNodes(hasContentDescription(name) and hasSetTextAction()).onLast()
    private fun title(text: String) = rule.onNode(hasText(text) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    private fun tap(text: String) { rule.onAllNodes((hasText(text) or hasContentDescription(text)) and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick); calm() }
    private fun low(text: String) { rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText(text)) }
    private fun shoot(name: String) { calm(); File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { out -> val all = rule.onAllNodes(isRoot()); all[all.fetchSemanticsNodes().size - 1].captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, out) } }
    private fun drag(name: String, from: Offset, to: Offset) { named(name).performTouchInput { down(Offset(from.x * width, from.y * height)); for (i in 1..8) moveTo(Offset((from.x + (to.x - from.x) * i / 8) * width, (from.y + (to.y - from.y) * i / 8) * height)); up() }; calm() }
    private fun unlock() { for (n in "2468") tap("$n") }

    @Test fun listsDocuments() {
        fill(); runBlocking { model.look().join() }; model.at(at("The lighthouse keeper"), 40, 8, 40); start(); title("Documents").assertIsDisplayed(); text("Go on reading").assertIsDisplayed(); text("Page 8 of 40").assertIsDisplayed(); text("Rent contract").assertIsDisplayed(); shoot("1-main")
        tap("Sheets"); assertEquals(0, count("Rent contract")); text("Household 2026").assertIsDisplayed(); tap("All"); rule.onAllNodes(hasText("Rent contract") and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnLongClick); calm(); shoot("1-more"); tap("Delete"); assertFalse(model.items.any { it.name == "Rent contract" }); tap("Undo"); assertTrue(model.items.any { it.name == "Rent contract" })
    }
    @Test fun asksToLook() { allowed = false; rule.setContent { YiuTheme(false) { DocsScreens(model, this, asked) } }; rule.waitForIdle(); shoot("1-ask"); tap("Let it look"); assertTrue(allowed) }
    @Test fun makesNewOnes() {
        start(); tap("New"); shoot("2-new"); tap("Scan a paper"); assertEquals("scan", done.last()); tap("New"); tap("Put documents together"); tap("Library card"); tap("Rent contract"); shoot("2-together"); tap("Put 2 together"); assertEquals(5, shed.pdf.look(File(at("Library card and more"))).pages)
    }

    @Test fun readsAPdf() {
        begin("read", "Rent contract"); text("PDF, 3 pages").assertIsDisplayed(); text("of 3").assertIsDisplayed(); assertTrue("awake true" in done); shoot("3-read"); tap("Find"); field("Find in it").performTextInput("deposit"); Thread.sleep(300); calm(); text("2 pages").assertIsDisplayed(); shoot("3-find"); tap("Close")
        tap("Share"); assertEquals("share Rent contract.pdf", done.last()); tap("As text"); text("As text, page 1 of 3").assertExists()
    }
    @Test fun turnsPagesSideways() { model.set { copy(move = Move.Side) }; begin("read", "Rent contract"); shoot("3-side"); named("Page 1").assertIsDisplayed(); rule.onRoot().performTouchInput { swipeLeft() }; calm(); named("Page 2").assertIsDisplayed() }
    @Test fun showsTwoPages() { model.set { copy(move = Move.Two) }; begin("read", "Rent contract"); named("Page 1").assertIsDisplayed(); named("Page 2").assertIsDisplayed(); shoot("3-two") }
    @Test fun wantsThePassword() { fill(); runBlocking { model.look().join(); model.lock(at("Rent contract"), "sea") }; val path = at("Rent contract"); model = shed.model(); runBlocking { model.look().join() }; start(at = "read $path"); calm(); field("Password").performTextInput("lake"); tap("Open"); shoot("3-password"); field("Password").performTextReplacement("sea"); tap("Open"); text("PDF, 3 pages").assertIsDisplayed() }

    @Test fun marks() {
        begin("mark", "Rent contract"); calm(); model.set { this }; named("Marker on page 1").performTouchInput { down(Offset(.15f * width, .185f * height)); moveTo(Offset(.3f * width, .19f * height)); moveTo(Offset(.6f * width, .19f * height)); up() }; calm(); text("1 mark").assertIsDisplayed()
        tap("Pen"); tap("Red"); drag("Pen on page 1", Offset(.15f, .45f), Offset(.6f, .47f)); tap("Note"); named("Note on page 1").performTouchInput { click(Offset(width * .5f, height * .6f)) }; calm(); field("Note").performTextInput("Ask about the cellar"); tap("Keep"); text("2 marks, 1 note").assertIsDisplayed(); shoot("4-mark")
        tap("Rub out"); named("Rub out on page 1").performTouchInput { click(Offset(width * .3f, height * .4567f)) }; calm(); text("1 mark, 1 note").assertIsDisplayed(); tap("Back"); tap("Done"); val all = runBlocking { model.marks(at("Rent contract")) }; assertTrue(all.isNotEmpty()); shoot("4-marked")
    }
    /** Draws on a page while reading is held back, as on a slow phone, then lets the reading finish. */
    private fun drawnEarly(tool: String): List<Mark> {
        val waiting = java.util.concurrent.LinkedBlockingQueue<Runnable>(); var held = false
        val slow = object : kotlinx.coroutines.CoroutineDispatcher() { override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) { if (held) waiting += block else block.run() } }
        fun finish() { held = false; while (waiting.isNotEmpty()) { waiting.poll()?.run(); calm() } }
        fill(); runBlocking { model.mark(shed.main.path + "/Documents/Rent contract.pdf", listOf(Mark("yiu-old", 0, Pen.Line, 0xFFD5372C.toInt(), listOf(listOf(.1f to .6f, .5f to .6f))))) }
        model = shed.model(slow); later = { kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined).launch { it() } }
        runBlocking { model.look().join() }; start(); calm(); held = true; open("mark 0 ${at("Rent contract")}"); tap(tool)
        drag("$tool on page 1", Offset(.2f, .125f), Offset(.4f, .125f)); assertTrue("reading is still held back", waiting.isNotEmpty()); finish()
        tap("Done"); finish(); return runBlocking { model.marks(at("Rent contract")) }
    }
    @Test fun aMarkerWaitsForTheWords() {
        val mark = drawnEarly("Marker").single { it.pen == Pen.Marker }; val words = runBlocking { model.words(at("Rent contract"), 0) }
        val right = Page.over(words, .2f to .125f, .4f to .125f); assertEquals(right.size, mark.lines.size)
        for ((a, b) in right.flatten().zip(mark.lines.flatten())) { assertEquals(a.first, b.first, .002f); assertEquals(a.second, b.second, .002f) }
    }
    @Test fun drawingEarlyKeepsTheOldMarks() = assertEquals(2, drawnEarly("Pen").size)
    @Test fun asksBeforeForgettingMarks() { begin("mark", "Rent contract"); drag("Marker on page 1", Offset(.2f, .2f), Offset(.6f, .2f)); rule.onAllNodesWithContentDescription("Back").onFirst().performSemanticsAction(SemanticsActions.OnClick); calm(); tap("Keep them"); assertEquals(1, runBlocking { model.marks(at("Rent contract")) }.size) }

    @Test fun fillsAForm() {
        begin("fill", "Library card"); text("Tap a blue field to fill it in").assertIsDisplayed(); tap("Name"); field("Name").performTextInput("Maria K."); shoot("5-field"); tap("Done"); tap("Rules"); tap("Date"); named("Write on page 1").performTouchInput { click(Offset(width * .2f, height * .5f)) }; calm(); named("30.12.2026").assertExists()
        tap("Sign"); drag("Write here with your finger", Offset(.1f, .5f), Offset(.4f, .2f)); drag("Write here with your finger", Offset(.4f, .2f), Offset(.8f, .7f)); shoot("5-sign"); tap("Use it"); named("Write on page 1").performTouchInput { click(Offset(width * .5f, height * .62f)) }; calm(); named("Your signature").assertExists(); named("Size").assertExists(); shoot("5-fill")
        tap("Save"); val new = at("Library card, filled"); assertEquals(listOf("Maria K.", "On"), shed.pdf.fields(File(new)).map { it.value }); text("Library card, filled").assertExists(); shoot("5-filled")
    }
    @Test fun writesOnAPage() { begin("fill", "Rent contract"); tap("Text"); named("Write on page 1").performTouchInput { click(Offset(width * .3f, height * .7f)) }; calm(); field("Text").performTextInput("Seen"); tap("Put it there"); named("Seen").assertExists(); tap("Take it away"); assertEquals(0, rule.onAllNodesWithContentDescription("Seen").fetchSemanticsNodes().size) }
    @Test fun keepsASignatureBehindThePin() { model.locker.pin("2468"); model.close(); begin("fill", "Rent contract"); tap("Sign"); drag("Write here with your finger", Offset(.1f, .5f), Offset(.8f, .3f)); tap("Use it and keep it behind the PIN"); unlock(); assertEquals(1, model.signs().size); text("Tap where your name goes").assertIsDisplayed() }

    @Test fun readsABook() {
        begin("read", "The lighthouse keeper"); text("Chapter 1").assertExists(); shoot("6-book"); assertEquals(false, bars); tap("Larger letters"); assertEquals(22, model.options.letters); named("Read aloud").performSemanticsAction(SemanticsActions.OnClick); calm(); assertTrue(shed.mouth.said.isNotEmpty()); text("Stops after this chapter").assertIsDisplayed(); text("Reading aloud").assertIsDisplayed(); shoot("6-aloud"); tap("Stop reading aloud"); assertFalse(model.aloud.on)
        tap("Keep this page"); assertEquals(listOf(0), model.seen[at("The lighthouse keeper")]!!.kept); tap("Night"); shoot("6-night"); assertEquals(true, bars); rule.onNode(hasText("The lighthouse keeper") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick); calm(); shoot("6-way"); low("Chapter 4"); tap("Chapter 4"); text("Chapter 4").assertExists()
    }
    @Test fun readsALetter() { begin("read", "Letter to the bank"); text("I am writing about the deposit of 420 euros.").assertIsDisplayed() }
    @Test fun readsSheets() {
        begin("read", "Household 2026"); text("October").assertIsDisplayed(); text("864").assertExists(); tap("864"); shoot("7-sheet"); rule.onNodeWithText("B4", substring = true).assertExists(); tap("Food"); text("Food ↑").assertExists(); shoot("7-sorted"); tap("Savings"); text("Deposit").assertIsDisplayed()
    }

    @Test fun looksAfterPages() {
        begin("pages", "Rent contract"); shoot("8-pages"); tap("Page 2"); tap("Page 3"); text("2 chosen").assertIsDisplayed(); shoot("8-chosen"); tap("Share"); assertTrue(done.last().startsWith("share Rent contract, pages 2 and 3")); tap("Delete"); assertEquals(1, shed.pdf.look(File(at("Rent contract"))).pages); text("2 pages deleted").assertIsDisplayed(); tap("Undo"); assertEquals(3, shed.pdf.look(File(at("Rent contract"))).pages)
        tap("Page 1"); tap("Turn"); assertEquals(90, PDDocument.load(File(at("Rent contract"))).use { it.getPage(0).rotation }); give = listOf(CONTRACT); tap("Add pages"); tap("A PDF or a scan"); assertEquals(6, shed.pdf.look(File(at("Rent contract"))).pages)
    }
    @Test fun movesAPage() { begin("pages", "Rent contract"); val first = named("Page 1").fetchSemanticsNode().boundsInRoot; val last = named("Page 3").fetchSemanticsNode().boundsInRoot
        named("Page 1").performTouchInput { down(center); advanceEventTime(700); moveBy(Offset(5f, 5f)); for (i in 1..10) { moveBy(Offset((last.left - first.left) / 10, 0f)); advanceEventTime(30) }; up() }; calm(); assertTrue(shed.pdf.text(File(at("Rent contract"))).startsWith("Page two")) }
    @Test fun makesItSmallerAndLocksIt() { begin("pages", "Rent contract"); low("Make the file smaller"); tap("Make the file smaller"); shoot("8-small"); open("main"); open("pages ${at("Rent contract")}"); low("Lock with a password"); tap("Lock with a password"); field("Password").performTextInput("sea"); field("Once more").performTextInput("sea"); shoot("8-lock"); tap("Lock"); assertThrows(Shut::class.java) { shed.pdf.look(File(at("Rent contract"))) }; low("Take the password away"); tap("Take the password away"); assertEquals(3, shed.pdf.look(File(at("Rent contract"))).pages) }

    @Test fun searches() {
        start(at = "search"); field("Words inside your documents").performTextInput("deposit"); Thread.sleep(300); calm(); text("Found in 4 documents").assertExists(); shoot("9-search"); tap("Rent contract"); Thread.sleep(300); calm(); field("Find in it").assertTextContains("deposit"); text("2 pages").assertExists()
    }

    @Test fun keepsPapers() {
        start(at = "papers"); assertTrue(secret); shoot("10-pin"); unlock(); unlock(); give = listOf(CONTRACT); tap("Add a paper"); tap("From a PDF"); field("Name").performTextReplacement("Passport"); shoot("10-new"); tap("Choose a day"); shoot("10-day"); tap("Set the day"); text("Runs out on 30 December 2027").assertIsDisplayed(); tap("Keep"); assertEquals(LocalDate.of(2027, 12, 30), model.papers("").single().until)
        runBlocking { model.addPaper("Identity card", listOf(CONTRACT), until = LocalDate.of(2027, 2, 14)); model.addPaper("Fridge", listOf(CONTRACT), "Guarantees", LocalDate.of(2027, 1, 10)) }; calm(); text("In 46 days").assertIsDisplayed(); text("Guarantees").assertExists(); shoot("10-papers"); tap("Passport"); text("PDF, 3 pages").assertIsDisplayed(); assertEquals(0, count("Mark")); model.close(); calm(); assertEquals(0, count("PDF, 3 pages"))
    }
    @Test fun startsAgainWithoutThePin() { model.locker.pin("1111"); model.close(); start(at = "papers"); rule.onAllNodes(hasText("PIN", substring = true) and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick); calm(); tap("Delete them and start again"); assertFalse(model.locker.ready) }

    @Test fun hasSettings() {
        start(at = "settings"); shoot("11-settings"); tap("Sideways"); assertEquals(Move.Side, model.options.move); tap("Where to look"); shoot("11-look"); tap("Everything else on this phone"); assertTrue(model.options.rest); open("settings"); tap("Signatures"); unlock(); unlock(); tap("New signature"); drag("Write here with your finger", Offset(.1f, .5f), Offset(.8f, .3f)); tap("Keep it"); assertEquals(1, model.signs().size); shoot("11-signs"); tap("Delete this signature"); assertTrue(model.signs().isEmpty())
    }
    @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f)
    @Test fun fitsASmallPhoneInTheDark() { model.locker.pin("2468"); model.at("x", 0, 1, 1); start(true); shoot("12-main"); open("read ${at("Rent contract")}"); shoot("12-read"); open("read ${at("The lighthouse keeper")}"); shoot("12-book"); open("read ${at("Household 2026")}"); shoot("12-sheet"); open("mark 0 ${at("Rent contract")}"); shoot("12-mark"); open("fill 0 ${at("Library card")}"); shoot("12-fill"); open("pages ${at("Rent contract")}"); shoot("12-pages"); open("papers"); shoot("12-papers"); open("settings"); shoot("12-settings"); open("main"); tap("New"); shoot("12-new") }
}
