package org.yiuos.documents

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import org.yiuos.shared.Locker
import org.yiuos.shared.Safe
import org.yiuos.shared.Speaker
import org.yiuos.shared.Speech

class PlainSafe : Safe { override fun close(text: String) = text; override fun open(text: String): String? = text }
/** Says nothing, but keeps what it was asked to say. */
class Mouth : Speaker { val said = ArrayList<String>(); var next: (() -> Unit)? = null; var voice: String? = null; override val from = "Test"; override suspend fun voices() = listOf(Speech("en-1", "English", "en"), Speech("el-1", "Greek", "el")); override fun say(text: String, voice: String?, speed: Float, done: () -> Unit) { said += text; this.voice = voice; next = done }; override suspend fun write(text: String, voice: String?, speed: Float, folder: File) = emptyList<File>(); override fun stop() { next = null } }

/** A phone made of folders. */
class Shed : Phone {
    val root: File = Files.createTempDirectory("phone").toFile(); val main = File(root, "main").apply { mkdirs() }; val card = File(root, "card"); val home = File(root, "home").apply { mkdirs() }; val mouth = Mouth(); var now: ZonedDateTime = ZonedDateTime.parse("2026-12-30T09:41+02:00[Europe/Athens]"); var seen = ArrayList<String>(); var scans = 0; val told = ArrayList<String>(); val shut = HashSet<String>()
    override fun places() = listOfNotNull(Spotted("This phone", main.path, true), if (card.exists()) Spotted("Memory card", card.path, false) else null)
    override fun changed(paths: List<String>) { seen += paths }
    override fun writes(path: String) = shut.none { path.startsWith(it) }
    override fun say(text: String) { told += text }
    override suspend fun read(file: File, page: Int, password: String?): String? { scans++; return "receipt for the deposit" }
    val pdf = Pdf(File(root, "cache").apply { mkdirs() })
    val index = Index(RuntimeEnvironment.getApplication(), null)
    fun model(io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Unconfined) = DocsModel(home, this, pdf, index, Locker(File(home, "locked"), PlainSafe()), mouth, CoroutineScope(Dispatchers.Unconfined), io) { now }
    fun put(path: String, from: File, daysAgo: Long = 0): String { val to = File(main, path); to.parentFile!!.mkdirs(); from.copyTo(to, true); to.setLastModified(now.minusDays(daysAgo).toInstant().toEpochMilli()); return to.path }
}
val CONTRACT get() = paper(listOf("Rent contract", "The rent is paid monthly."), listOf("What it costs"), listOf("The owner keeps one month as a deposit and returns it.", "The deposit is 420 euros. Deposit."))

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ModelTest {
    private val shed = Shed(); private lateinit var model: DocsModel
    @Before fun start() { PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication()); model = shed.model() }
    @After fun end() { shed.index.close(); shed.root.deleteRecursively() }
    private fun look() = runBlocking { model.look().join() }
    private fun names() = model.items.map { it.name }

    @Test fun findsDocumentsWhereToLook() {
        shed.put("Documents/Rent contract.pdf", CONTRACT); shed.put("Download/a/Notes.txt", file(".txt", "x"), 3); shed.put("Music/Song.mp3", file(".mp3", "x")); shed.put("Other/Deep.docx", file(".docx", "x")); shed.put("Documents/.hidden/no.pdf", CONTRACT); shed.put("Android/data/no.pdf", CONTRACT)
        look(); assertEquals(listOf("Rent contract", "Notes"), names()); assertEquals(Type.Text, model.items[1].type)
        model.set { copy(rest = true) }; look(); assertEquals(setOf("Rent contract", "Notes", "Deep"), names().toSet())
        shed.card.mkdirs(); File(shed.card, "Card.epub").writeText("x"); look(); assertTrue("Card" in names()); model.set { copy(left = setOf("download", shed.card.path)) }; look(); assertEquals(setOf("Rent contract", "Deep"), names().toSet())
    }
    @Test fun remembersWhereYouWere() {
        val path = shed.put("Documents/Rent contract.pdf", CONTRACT, 5); val other = shed.put("Documents/New.pdf", CONTRACT, 1); look(); assertEquals(listOf("New", "Rent contract"), names())
        assertEquals("3 pages, Friday", model.about(model.items[1])); assertEquals("3 pages, yesterday", model.about(model.items[0])); model.at(path, 2, 3, 3); assertEquals("Page 3 of 3, today", model.about(model.items[0])); assertEquals("Rent contract", names()[0])
        model.keep(path, 1); runBlocking { model.flush() }; val again = shed.model(); assertEquals(2, again.seen[path]!!.spot); assertEquals(listOf(1), again.seen[path]!!.kept); again.keep(path, 1); assertTrue(again.seen[path]!!.kept.isEmpty())
        File(other).delete(); look(); assertEquals(listOf("Rent contract"), names())
    }
    @Test fun goesOnReading() {
        val path = shed.put("Documents/Long.pdf", paper(*Array(12) { listOf("Page $it") })); look(); assertNull(model.reading); model.at(path, 0, 1, 12); assertNull(model.reading); model.at(path, 4, 5, 12); assertEquals("Long", model.reading!!.name); model.at(path, 11, 12, 12); assertNull(model.reading)
    }
    @Test fun openingTellsWhatItIs() = runBlocking {
        assertEquals(3, (model.open(shed.put("a.pdf", CONTRACT)) as Opened.Pages).about.pages); assertTrue(model.open(shed.put("a.txt", file(".txt", "Hi"))) is Opened.Text); assertTrue(model.open(shed.put("a.csv", file(".csv", "1;2"))) is Opened.Sheets); assertTrue((model.open(shed.put("a.epub", file(".epub", "x"))) as Opened.Bad).why.contains("damaged"))
        val shut = File.createTempFile("shut", ".pdf"); shed.pdf.lock(CONTRACT, shut, "sea"); val path = shed.put("shut.pdf", shut); assertEquals(Opened.Shut, model.open(path)); model.password(path, "no"); assertEquals(Opened.Shut, model.open(path)); model.password(path, "sea"); assertTrue(model.open(path) is Opened.Pages)
    }

    // Finding

    @Test fun findsWordsInside() {
        shed.put("Documents/Rent contract.pdf", CONTRACT); shed.put("Documents/Household.csv", file(".csv", "Name;Euro\nRent;420\nDeposit;420")); shed.put("Documents/Μισθωτήριο.txt", file(".txt", "Η εγγύηση"), 60); shed.put("Documents/Scan of 4 May.pdf", paper(emptyList()), 40); look()
        val hits = runBlocking { model.find("DEPOSIT") }; val pdf = hits.single { it.item.name == "Rent contract" }; assertEquals("Page 3, and 2 more places", pdf.where); assertTrue(pdf.around.contains("a deposit and")); assertEquals("Table, row 3", hits.single { it.item.name == "Household" }.where); assertEquals(2, hits.size)
        assertEquals(listOf("Μισθωτήριο"), runBlocking { model.find("εγγυηση") }.map { it.item.name }); assertEquals(listOf("Rent contract"), runBlocking { model.find("contract", Where.Names) }.map { it.item.name })
        assertEquals(1, runBlocking { model.scansLeft() }); runBlocking { model.readScans() }; assertEquals(1, shed.scans); runBlocking { model.readScans() }; assertEquals(1, shed.scans)
        val scan = runBlocking { model.find("receipt", Where.Scans) }.single(); assertEquals("Page 1, read from the picture", scan.where); assertTrue(runBlocking { model.find("receipt", Where.Month) }.isEmpty()); assertTrue(runBlocking { model.find("d") }.isEmpty())
    }
    @Test fun readsAFileAgainOnlyWhenItChanged() {
        val path = shed.put("Documents/a.txt", file(".txt", "one"), 2); look(); shed.put("Documents/a.txt", file(".txt", "two, longer"), 1); look(); assertTrue(runBlocking { model.find("one") }.isEmpty()); assertEquals(1, runBlocking { model.find("two") }.size)
        File(path).delete(); look(); assertTrue(runBlocking { model.find("two") }.isEmpty())
    }

    // Changing

    @Test fun changesCanBeTakenBack() = runBlocking {
        val path = shed.put("Documents/Rent contract.pdf", CONTRACT); look(); val before = File(path).readBytes(); assertEquals(path, model.arrange(path, listOf(Leaf(2), Leaf(0)))); assertEquals(2, shed.pdf.look(File(path)).pages); assertTrue(path in shed.seen); assertEquals(1, model.changes); model.undo(); assertArrayEquals(before, File(path).readBytes()); assertEquals(2, model.changes)
    }
    /** Android 10 lets apps only read a memory card. */
    @Test fun whatCannotBeChangedBecomesACopy() = runBlocking { shed.card.mkdirs(); shed.shut += shed.card.path; val there = File(shed.card, "Card.pdf"); CONTRACT.copyTo(there); val new = model.arrange(there.path, listOf(Leaf(0))); assertEquals(File(shed.main, "Documents/Card.pdf").path, new); assertEquals(3, shed.pdf.look(there).pages); assertEquals(1, shed.pdf.look(File(new!!)).pages) }
    @Test fun fillingMakesANewFile() = runBlocking {
        val path = shed.put("Documents/Card.pdf", CONTRACT); val new = model.fill(path, emptyMap(), listOf(Stamp(0, .1f, .1f, .2f, .02f, "Hi"))); assertEquals("Card, filled.pdf", File(new!!).name); assertEquals("Card, filled (2).pdf", File(model.fill(path, emptyMap(), listOf(Stamp(0, .1f, .1f, .2f, .02f, "Hi")))!!).name)
        assertEquals("Card, pages 1 and 3.pdf", File(model.takeOut(path, listOf(0, 2))!!).name); assertEquals("Card, 1 page.pdf".replace("1 page", "page 2"), File(model.takeOut(path, listOf(1))!!).name)
    }
    @Test fun putsTogetherAndLocks() = runBlocking {
        val a = shed.put("Documents/A.pdf", CONTRACT); val b = shed.put("Documents/B.pdf", CONTRACT); val both = model.together(listOf(b, a), "Both")!!; assertEquals(6, shed.pdf.look(File(both)).pages); assertEquals(a, model.behind(a, listOf(b))); assertEquals(6, shed.pdf.look(File(a)).pages)
        model.lock(b, "sea"); assertEquals(Opened.Pages::class, model.open(b)::class); assertThrows(Shut::class.java) { shed.pdf.look(File(b)) }; model.unlock(b); assertEquals(3, shed.pdf.look(File(b)).pages)
    }
    @Test fun marksAreKept() = runBlocking { val path = shed.put("Documents/A.pdf", CONTRACT); val one = Mark("yiu-1", 0, Pen.Marker, -256, listOf(listOf(.1f to .1f, .3f to .2f))); model.mark(path, listOf(one)); assertEquals(1, model.marks(path).size) }
    @Test fun sharesWithoutHiddenFacts() = runBlocking {
        val path = shed.put("Documents/A.pdf", paper(listOf("Hi")) { it.documentInformation.author = "Someone" })
        fun has(file: File) = String(file.readBytes(), Charsets.ISO_8859_1).contains("Someone")
        assertFalse(has(model.toShare(path)!!)); assertEquals("A.pdf", model.toShare(path)!!.name)
        model.set { copy(clean = false) }; assertTrue(has(model.toShare(path)!!)); model.set { copy(clean = true) }; val word = shed.put("Documents/B.docx", zip(".docx", "word/document.xml" to "<w:p><w:t>Hi</w:t></w:p>", "docProps/core.xml" to "<cp:coreProperties><dc:creator>Someone</dc:creator></cp:coreProperties>"))
        java.util.zip.ZipFile(model.toShare(word)!!).use { z -> assertFalse(z.getInputStream(z.getEntry("docProps/core.xml")).readBytes().decodeToString().contains("Someone")); assertNotNull(z.getEntry("word/document.xml")) }; assertEquals("Hi", (model.open(model.toShare(word)!!.path) as Opened.Text).doc.text)
    }

    // Papers

    @Test fun papersAreBehindThePin() = runBlocking {
        model.locker.pin("2468"); val until = LocalDate.of(2027, 2, 14); val passport = model.addPaper("Passport", listOf(CONTRACT), until = until)!!; model.addPaper("Fridge", listOf(CONTRACT), folder = "Guarantees", until = LocalDate.of(2027, 1, 10))
        assertEquals(listOf("Passport"), model.papers("").map { it.name }); assertEquals(3, model.papers("")[0].pages); assertEquals(mapOf("Guarantees" to 1), model.folders().mapValues { it.value.size }); assertEquals("In 46 days", model.left(until)); assertEquals("In 11 days", model.left(LocalDate.of(2027, 1, 10))); assertEquals("Ran out", model.left(LocalDate.of(2026, 12, 1))); assertNull(model.left(LocalDate.of(2031, 1, 1)))
        val file = model.show(passport)!!; assertEquals(3, shed.pdf.look(file).pages); model.close(); assertFalse(file.exists()); assertFalse(model.locker.open); assertTrue(model.papers("").isEmpty())
        // Nothing that says what it is lies outside.
        model.flush(); assertFalse(shed.home.walk().filter { it.isFile }.any { it.readBytes().decodeToString().contains("Passport") })
    }
    @Test fun changesAPaper() = runBlocking { model.locker.pin("2468"); val it = model.addPaper("Pass", listOf(CONTRACT))!!; model.changePaper(it, "Passport", "", LocalDate.of(2027, 2, 14)); assertEquals("Passport", model.papers("").single().name); assertEquals(3, shed.pdf.look(model.show(model.papers("").single().kept)!!).pages); model.removePaper(model.papers("").single().kept); assertTrue(model.papers("").isEmpty()) }
    /** The phone says that a paper runs out, but not which one. */
    @Test fun tellsBeforeAPaperRunsOut() = runBlocking {
        model.locker.pin("2468"); model.addPaper("Passport", listOf(CONTRACT), until = LocalDate.of(2027, 2, 14)); assertNull(model.morning()); shed.now = shed.now.plusDays(16); model.close(); assertEquals("A paper runs out in 30 days", model.morning()); assertNull(model.morning()); shed.now = shed.now.plusDays(30); assertEquals("A paper runs out today", model.morning()); model.set { copy(warn = false) }; model.told.clear(); assertNull(model.morning())
    }
    @Test fun keepsSignatures() = runBlocking { model.locker.pin("2468"); model.addSign(listOf(listOf(0f to .5f, 1f to .25f))); assertEquals(1, model.signs().size); assertEquals(listOf(listOf(0f to .5f, 1f to .25f)), model.signs()[0].second); assertTrue(model.papers("").isEmpty()); model.removePaper(model.signs()[0].first); assertTrue(model.signs().isEmpty()) }

    /** Readers of scans write the sign for micro, which looks the same as a Greek letter. */
    @Test fun findsGreekWordsInScans() { assertEquals(org.yiuos.shared.fold("κατάστημα"), org.yiuos.shared.fold("κατάστη\u00B5α")) }

    // Reading aloud

    private val book = Doc(listOf(Words("One", 1), Words("First here. Then there!"), Words("Two", 1), Words("Καλημέρα σας.")), chapters = listOf(Chapter("One", 0), Chapter("Two", 2)))
    @Test fun readsAloudSentenceBySentence() {
        model.set { copy(chapter = false) }; val aloud = model.aloud; aloud.start("a", book, 1); assertEquals("First here.", shed.mouth.said.last()); assertEquals(1, aloud.piece); assertEquals(0 until 11, aloud.part); shed.mouth.next!!(); assertEquals("Then there!", shed.mouth.said.last()); shed.mouth.next!!(); assertEquals("Two", shed.mouth.said.last()); shed.mouth.next!!(); assertEquals("el-1", shed.mouth.voice); shed.mouth.next!!(); assertFalse(aloud.on)
    }
    @Test fun stopsAfterTheChapter() { model.set { copy(chapter = true) }; model.aloud.start("a", book, 1); repeat(2) { shed.mouth.next!!() }; assertFalse(model.aloud.on); assertEquals(2, shed.mouth.said.size) }
    @Test fun oldPlacesAreForgotten() { for (i in 1..450) model.at("/gone/$i.pdf", 1, 2, 9); look(); assertTrue(model.seen.size <= 400) }
    @Test fun aDamagedMemoryDoesNotStopTheApp() { File(shed.home, "documents.json").writeText("{nonsense"); assertTrue(shed.model().seen.isEmpty()) }
}
