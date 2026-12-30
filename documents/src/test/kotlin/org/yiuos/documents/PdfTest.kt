package org.yiuos.documents

import android.graphics.Bitmap
import android.graphics.Color
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceEntry
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

fun paper(vararg pages: List<String>, turn: Int = 0, more: (PDDocument) -> Unit = {}): File = File.createTempFile("doc", ".pdf").also { file -> PDDocument().use { all ->
    for (lines in pages) { val page = PDPage(PDRectangle.A4); page.rotation = turn; all.addPage(page); PDPageContentStream(all, page).use { pen -> lines.forEachIndexed { i, line -> pen.beginText(); pen.setFont(PDType1Font.HELVETICA, 12f); pen.newLineAtOffset(72f, 760f - 20 * i); pen.showText(line); pen.endText() } } }
    more(all); all.save(file) } }

fun libraryCard(vararg more: List<String>) = paper(listOf("Library card"), *more) { all ->
    val form = PDAcroForm(all); all.documentCatalog.acroForm = form; form.defaultResources = PDResources().apply { put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA) }; val page = all.getPage(0)
    val name = PDTextField(form).apply { partialName = "Name"; defaultAppearance = "/Helv 12 Tf 0 g"; widgets[0].rectangle = PDRectangle(72f, 600f, 200f, 24f); widgets[0].page = page }
    val rules = PDCheckBox(form).apply { partialName = "Rules"; val w = widgets[0]; w.rectangle = PDRectangle(72f, 550f, 20f, 20f); w.page = page; val on = PDAppearanceStream(all).apply { bBox = PDRectangle(20f, 20f) }; val look = PDAppearanceDictionary(); look.normalAppearance = PDAppearanceEntry(COSDictionary().apply { setItem(COSName.getPDFName("On"), on.cosObject); setItem(COSName.Off, PDAppearanceStream(all).cosObject) }); w.appearance = look }
    form.fields = listOf(name, rules); page.annotations = listOf(name.widgets[0], rules.widgets[0])
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfTest {
    private lateinit var pdf: Pdf
    @Before fun start() { val app = RuntimeEnvironment.getApplication(); PDFBoxResourceLoader.init(app); pdf = Pdf(app.cacheDir) }
    private fun words(file: File, page: Int = 0) = PDDocument.load(file).use { all -> PDFTextStripper().run { startPage = page + 1; endPage = page + 1; getText(all).trim() } }
    private fun new() = File.createTempFile("new", ".pdf")
    private val three get() = paper(listOf("Rent contract", "The rent is paid monthly."), listOf("What it costs"), listOf("The end"))

    @Test fun knowsAFile() { val it = pdf.look(three); assertEquals(3, it.pages); assertFalse(it.form); assertEquals(listOf("Rent contract", "What it costs", "The end"), pdf.text(three).split('\u000C').map { t -> t.lines().first() }) }
    @Test fun findsWordsOnThePage() {
        val spots = pdf.spots(three, 0); assertEquals(listOf("Rent", "contract", "The", "rent", "is", "paid", "monthly."), spots.map { it.text }); val first = spots[0]
        assertEquals(72 / 595f, first.x, .005f); assertTrue(first.y in .08f..(82 / 842f)); assertTrue(first.wide in .03f..08f && first.high in .008f..03f); assertTrue(spots[2].y > first.y)
    }
    @Test fun findsWordsOnATurnedPage() { val spots = pdf.spots(paper(listOf("Hello there"), turn = 90), 0); assertEquals("Hello", spots[0].text); assertTrue(spots[0].high > spots[0].wide); assertTrue("$spots", spots[0].x > .85f && spots[0].y < .2f) }

    // Marks

    private val yellow = Mark("yiu-1", 0, Pen.Marker, Color.YELLOW, listOf(listOf(.1f to .1f, .4f to .12f)))
    @Test fun keepsMarks() {
        val line = Mark("yiu-2", 0, Pen.Line, Color.RED, listOf(listOf(.2f to .5f, .3f to .55f, .4f to .5f))); val note = Mark("yiu-3", 1, Pen.Note, Color.YELLOW, listOf(listOf(.5f to .5f)), "Ask first. Ρώτα"); val out = new(); pdf.mark(three, out, listOf(yellow, line, note))
        val back = pdf.marks(out); assertEquals(3, back.size); assertEquals("Ask first. Ρώτα", back[2].text); assertEquals(1, back[2].page)
        for ((a, b) in listOf(yellow, line, note).zip(back)) { assertEquals(a.id, b.id); assertEquals(a.pen, b.pen); assertEquals(a.color, b.color); for ((p, q) in a.lines.flatten().zip(b.lines.flatten())) { assertEquals(p.first, q.first, .002f); assertEquals(p.second, q.second, .002f) } }
        // Saved again without one, only that one is gone.
        val less = new(); pdf.mark(out, less, listOf(line)); assertEquals(listOf("yiu-2"), pdf.marks(less).map { it.id }); assertEquals("Rent contract", words(less).lines().first())
    }
    /** Other apps show them too, because each one brings its drawing. */
    @Test fun marksBringTheirDrawing() { val out = new(); pdf.mark(three, out, listOf(yellow)); PDDocument.load(out).use { all -> val it = all.getPage(0).annotations.single(); assertEquals("Highlight", it.subtype); assertTrue(it.isPrinted); assertNotNull(it.normalAppearanceStream) } }
    /** Android 10 shows no notes and no forms of a file, so they are drawn into a copy for the screen. */
    @Test fun drawsTheMarksOfOthersIntoTheCopyForTheScreen() {
        val out = new(); pdf.mark(three, out, listOf(yellow, yellow.copy(id = "other", page = 1))); val shown = pdf.shown(out, null)
        assertNotEquals(out, shown); PDDocument.load(shown).use { all -> assertTrue(all.getPage(0).annotations.isEmpty()); assertTrue(all.getPage(1).annotations.isEmpty()); assertFalse(all.getPage(0).contents.reader().readText().contains("yiu")); assertTrue(all.getPage(1).resources.xObjectNames.any()); assertFalse(all.getPage(0).resources.xObjectNames.any()) }
        val plain = three; assertEquals(plain, pdf.shown(plain, null))
    }

    /** The screen draws your own marks itself. Paper needs them in the page. Notes stay off paper. */
    @Test fun printsYourMarks() {
        val note = Mark("yiu-3", 1, Pen.Note, Color.YELLOW, listOf(listOf(.5f to .5f)), "Ask first"); val out = new(); pdf.mark(three, out, listOf(yellow, note))
        PDDocument.load(pdf.shown(out, null, own = true)).use { all -> assertTrue("the marker is in the page", all.getPage(0).resources.xObjectNames.any()); assertFalse("the note is not", all.getPage(1).resources.xObjectNames.any()); assertTrue(all.getPage(0).annotations.isEmpty()) }
        assertEquals("the document keeps both", 2, pdf.marks(out).size)
    }

    // Forms

    @Test fun fillsForms() {
        val file = libraryCard(); assertTrue(pdf.look(file).form); val fields = pdf.fields(file); assertEquals(listOf("Name", "Rules"), fields.map { it.name }); assertEquals(Ask.Text, fields[0].ask); assertEquals(Ask.Tick, fields[1].ask); assertEquals(72 / 595.3f, fields[0].x, .003f); assertEquals(1 - 624 / 841.9f, fields[0].y, .003f)
        val out = new(); pdf.fill(file, out, mapOf("Name" to "Maria K.", "Rules" to "On"), emptyList()); assertEquals(listOf("Maria K.", "On"), pdf.fields(out).map { it.value })
        // Greek letters are not in the usual letters of a form.
        val greek = new(); pdf.fill(file, greek, mapOf("Name" to "Μαρία Κ."), emptyList()); assertEquals("Μαρία Κ.", pdf.fields(greek)[0].value)
    }
    @Test fun putsWordsTicksAndNamesOnAPage() {
        val out = new(); val name = Stamp(0, .5f, .8f, .3f, .1f, lines = listOf(listOf(0f to 0f, 1f to 1f))); pdf.fill(three, out, emptyMap(), listOf(Stamp(0, .1f, .5f, .3f, .02f, text = "30.12.2026"), Stamp(0, .1f, .6f, .03f, .03f, tick = true), name))
        assertTrue(words(out).contains("30.12.2026")); assertEquals(3, PDDocument.load(out).use { it.numberOfPages })
        val greek = new(); pdf.fill(three, greek, emptyMap(), listOf(Stamp(0, .1f, .5f, .3f, .02f, text = "Αθήνα"))); PDDocument.load(greek).use { assertTrue(it.getPage(0).resources.xObjectNames.any()) }
    }

    // Pages

    @Test fun changesPages() {
        val out = new(); pdf.arrange(three, out, listOf(Leaf(2), Leaf(0, 90))); assertEquals("The end", words(out)); assertEquals(listOf(0, 90), PDDocument.load(out).use { all -> all.pages.map { it.rotation } })
        val again = new(); pdf.arrange(out, again, listOf(Leaf(1, 270))); assertEquals(0, PDDocument.load(again).use { it.getPage(0).rotation }); assertThrows(IOException::class.java) { pdf.arrange(three, new(), emptyList()) }
    }
    @Test fun putsFilesTogether() {
        val picture = File.createTempFile("pic", ".jpg").apply { outputStream().use { Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 80, it) } }; val out = new(); pdf.together(listOf(three, picture, paper(listOf("Last"))), out)
        PDDocument.load(out).use { all -> assertEquals(5, all.numberOfPages); assertTrue(all.getPage(3).mediaBox.run { width > height }) }; assertEquals("Last", words(out, 4))
    }
    @Test fun makesPicturesSmaller() {
        val noise = Bitmap.createBitmap(2400, 1800, Bitmap.Config.ARGB_8888).apply { val r = java.util.Random(1); setPixels(IntArray(2400 * 1800) { -0x1000000 or r.nextInt(0xFFFFFF) }, 0, 2400, 0, 0, 2400, 1800); setHasAlpha(false) }
        val big = paper(listOf("Scan")) { all -> val page = all.getPage(0); PDPageContentStream(all, page, PDPageContentStream.AppendMode.APPEND, true).use { it.drawImage(JPEGFactory.createFromImage(all, noise, .95f), 0f, 0f, 595f, 446f) } }
        val out = new(); pdf.smaller(big, out); assertTrue("${out.length()} of ${big.length()}", out.length() < big.length() / 2); assertEquals("Scan", words(out))
    }
    @Test fun knowsWherePicturesAre() {
        val photo = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888); fun with(wide: Float, high: Float) = paper(listOf("A")) { all -> PDPageContentStream(all, all.getPage(0), PDPageContentStream.AppendMode.APPEND, true).use { it.drawImage(JPEGFactory.createFromImage(all, photo), 59.5f, 84.2f, wide, high) } }
        val it = pdf.pictures(with(297.6f, 84.2f), 0).single(); assertEquals(.1f, it.x, .002f); assertEquals(.8f, it.y, .002f); assertEquals(.5f, it.wide, .002f); assertEquals(.1f, it.high, .002f); assertTrue(pdf.pictures(with(530f, 750f), 0).isEmpty())
    }

    // On the page

    private val row = listOf(Spot("The", .1f, .1f, .05f, .02f), Spot("rent", .16f, .1f, .06f, .02f), Spot("is", .1f, .13f, .03f, .02f), Spot("paid.", .14f, .13f, .07f, .02f))
    @Test fun aMarkerFollowsTheRows() { val it = Page.over(row, .17f to .11f, .15f to .14f); assertEquals(2, it.size); assertEquals(.16f, it[0][0].first, .001f); assertEquals(.22f, it[0][1].first, .001f); assertEquals(.1f, it[1][0].first, .001f); assertEquals(.21f, it[1][1].first, .001f); assertEquals(it, Page.over(row, .15f to .14f, .17f to .11f)); assertEquals(1, Page.over(emptyList(), .1f to .5f, .4f to .5f).size) }
    @Test fun findsWhatWasAskedFor() { assertEquals(listOf(listOf(row[1], row[2])), Page.matches(row, "Rent is")); assertEquals(1, Page.matches(row, "PAID").size); assertTrue(Page.matches(row, "x").isEmpty()) }
    @Test fun rubsOutWhatIsUnderTheFinger() { val a = Mark("yiu-1", 0, Pen.Marker, 1, listOf(listOf(.1f to .1f, .3f to .12f))); val b = Mark("yiu-2", 0, Pen.Line, 1, listOf(listOf(.5f to .5f, .7f to .7f))); assertEquals(a, Page.under(listOf(a, b), 0, .2f to .11f)); assertEquals(b, Page.under(listOf(a, b), 0, .6f to .605f)); assertNull(Page.under(listOf(a, b), 0, .5f to .7f)); assertNull(Page.under(listOf(a, b), 1, .2f to .11f)) }

    @Test fun locksWithAPassword() {
        val out = new(); pdf.lock(three, out, "sea"); assertThrows(Shut::class.java) { pdf.look(out) }; assertThrows(Shut::class.java) { pdf.look(out, "no") }; assertEquals(3, pdf.look(out, "sea").pages)
        val shown = pdf.shown(out, "sea"); assertEquals(3, pdf.look(shown).pages); val open = new(); pdf.unlock(out, open, "sea"); assertEquals(3, pdf.look(open).pages)
    }
    @Test fun takesHiddenFactsOut() {
        val file = paper(listOf("Hi")) { it.documentInformation.author = "Someone"; it.documentInformation.creator = "Phone X" }; val out = new(); pdf.bare(file, out)
        assertFalse(String(out.readBytes(), Charsets.ISO_8859_1).contains("Someone")); PDDocument.load(out).use { assertNull(it.documentInformation.author); assertNull(it.documentCatalog.metadata) }; assertEquals("Hi", words(out))
    }

    /** Lines of a page become sentences that fit a phone. */
    @Test fun turnsPagesIntoText() {
        val long = "The owner keeps one month as a deposit and returns it when the"; val doc = pdf.doc(paper(listOf("Rent contract", long, "contract ends."), listOf("Small re-", "pairs are done.")))
        assertEquals(listOf("Rent contract", "$long contract ends.", "Small repairs are done."), doc.pieces.map { it.words }); assertEquals(2, doc.pages); assertEquals(2, doc.pageOf(2)); assertEquals(2, doc.pieceOf(2))
    }
    @Test fun damagedFilesSaySo() { assertThrows(IOException::class.java) { pdf.look(file(".pdf", "nothing here")) } }
}
