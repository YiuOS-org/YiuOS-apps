package org.yiuos.files

import org.yiuos.shared.fold
import org.yiuos.shared.disk.*
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.yiuos.shared.Locker
import org.yiuos.shared.Safe
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A phone with real files in a folder that is thrown away. Everything runs at once, on the thread of the test. */
class Fake(val now: () -> Long = { 1_798_000_000_000L }) : Phone {
    val context: Application = ApplicationProvider.getApplicationContext(); val root: File = Files.createTempDirectory("phone").toFile(); val card: File = Files.createTempDirectory("card").toFile(); val said = ArrayList<String>(); var free = 9_600_000_000L; val apps = HashSet<String>(); val home: File = Files.createTempDirectory("home").toFile()
    override fun places() = listOf(Place("This phone", root.path, free, 32_000_000_000, true), Place("Memory card", card.path, 41_000_000_000, 64_000_000_000, false)); override fun apps() = apps; var closed = false; override fun writes(place: Place) = place.main || !closed; override fun installed(path: String) = "Yoinker" in path
    val disk = object : PlainDisk() { override fun rename(from: String, to: String) = from.startsWith(root.path) == to.startsWith(root.path) && super.rename(from, to) }
    val safe = object : Safe { override fun close(text: String) = text.reversed(); override fun open(text: String) = text.reversed() }
    fun model() = FilesModel(disk, this, Reader(disk, home), Words(context, null), Locker(File(home, "locked"), safe, now), home, CoroutineScope(Dispatchers.Unconfined + Job()), Dispatchers.Unconfined, now) { said += it }
    fun put(path: String, text: String = path, at: Long = now() - 1000) = File(root, path).apply { parentFile!!.mkdirs(); writeText(text); setLastModified(at) }.path
    fun clear() { root.deleteRecursively(); card.deleteRecursively(); home.deleteRecursively() }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class ModelTest {
    private var now = 1_798_000_000_000L; private val phone by lazy { Fake { now } }
    @Before fun start() { phone.put("Download/Shopping.txt", "milk, printer paper, bread", now - 5000); phone.put("Documents/Νερό.txt", "Ο λογαριασμός του νερού", now - 4000); phone.put("DCIM/Camera/Coast 2.jpg", "x", now - 3000); phone.put("DCIM/Camera/Coast 10.jpg", "xxx", now - 2000); phone.put("DCIM/.hidden.jpg", "x"); phone.put("Download/Papers/a.zip", "x") }
    @After fun end() = phone.clear()

    @Test fun triesACardByWriting() {
        val card = phone.card; assertTrue(card.writable()); assertEquals("leaves nothing behind", 0, card.list()!!.size); assertFalse(File(card, "none").writable())
    }
    /** Android 10 lets apps write on a card only after the person opened it. */
    @Test fun waitsForTheCard() {
        phone.put("Download/Shopping.txt", "milk"); val model = phone.model(); val a = "${phone.root}/Download/Shopping.txt"; phone.closed = true; model.move(listOf(a), phone.card.path, true)
        assertEquals("Memory card", model.shut?.name); assertFalse(File(phone.card, "Shopping.txt").exists()); assertEquals(emptyList<String>(), phone.said); model.opened(); assertFalse("still shut", File(phone.card, "Shopping.txt").exists())
        phone.closed = false; model.opened(); assertNull(model.shut); assertTrue(File(phone.card, "Shopping.txt").exists())
        phone.closed = true; model.delete(listOf("${phone.card}/Shopping.txt")); assertNotNull(model.shut); model.leave(); phone.closed = false; model.opened(); assertTrue("not asked for any more", File(phone.card, "Shopping.txt").exists())
        phone.closed = true; model.make(phone.card.path, "New"); assertNotNull(model.shut); model.leave(); model.rename("${phone.card}/Shopping.txt", "b.txt"); assertNotNull(model.shut); model.leave(); model.move(listOf("${phone.card}/Shopping.txt"), "${phone.root}/Documents", true); assertNull("copying from it needs nothing", model.shut); assertTrue(File(phone.root, "Documents/Shopping.txt").exists())
    }

    @Test fun looksThroughThePhone() = runBlocking {
        val model = phone.model(); assertNull(model.all); model.look(); assertEquals(6, model.all!!.size); assertEquals(listOf("Coast 10.jpg", "Coast 2.jpg"), model.kind("Pictures").map { it.name }); assertEquals(listOf("Coast 2.jpg", "Coast 10.jpg"), model.kind("Pictures", First.Name).map { it.name }); assertEquals(2, model.kind("Downloads").size); assertEquals(listOf("a.zip", "Coast 10.jpg", "Coast 2.jpg"), model.recent.map { it.name }.sortedBy { it != "a.zip" })
        assertEquals(listOf("Papers", "Shopping.txt"), model.folder("${phone.root}/Download")!!.map { it.name }); assertEquals(1, model.folder("${phone.root}/DCIM")!!.size); model.set { copy(hidden = true) }; assertEquals(2, model.folder("${phone.root}/DCIM")!!.size); assertTrue("remembered", phone.model().options.hidden); assertNull(model.folder("/nowhere")); assertEquals("This phone, DCIM, Camera", model.said("${phone.root}/DCIM/Camera")); Unit
    }
    @Test fun findsNamesAndWords() = runBlocking {
        ZipOutputStream(File(phone.root, "Documents/Letter.docx").outputStream()).use { it.putNextEntry(ZipEntry("word/document.xml")); it.write("<w:p><w:t>Dear landlord &amp; friends</w:t></w:p>".toByteArray()); it.closeEntry() }
        val model = phone.model(); model.look(); val hits = model.search("paper"); assertEquals(listOf("Papers", "Shopping.txt"), hits.map { it.entry.name }); assertNull(hits[0].found); assertEquals("milk, printer paper, bread", hits[1].found!!.around); assertEquals(listOf("Papers"), model.search("paper", files = false).map { it.entry.name })
        assertEquals("accents do not matter", listOf("Νερό.txt"), model.search("νερο").map { it.entry.name }); assertEquals(listOf("Νερό.txt"), model.search("ΛΟΓΑΡΙΑΣΜΟΣ").map { it.entry.name }); assertEquals(listOf("Letter.docx"), model.search("landlord & fr").map { it.entry.name }); assertEquals(0, model.search(" ").size)
        File(phone.root, "Download/Shopping.txt").delete(); model.look(); assertEquals(1, model.search("printer").size.plus(1)); assertTrue(FilesModel.secret(" I Love YiuFiles ")); assertFalse(FilesModel.secret("I love files"))
    }
    @Test fun readsPdf() = runBlocking {
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(phone.context); val path = "${phone.root}/Documents/Rent.pdf"
        com.tom_roush.pdfbox.pdmodel.PDDocument().use { all -> for (text in listOf("First page", "The papers of the home")) { val page = com.tom_roush.pdfbox.pdmodel.PDPage(); all.addPage(page); com.tom_roush.pdfbox.pdmodel.PDPageContentStream(all, page).use { it.beginText(); it.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 12f); it.newLineAtOffset(50f, 700f); it.showText(text); it.endText() } }; all.save(path) }
        val model = phone.model(); model.look(); val hit = model.search("papers of").single(); assertEquals("Rent.pdf", hit.entry.name); assertEquals(Found(2, "The papers of the home"), hit.found?.let { it.copy(around = it.around.removePrefix("…").substringAfter("page ")) })
    }
    @Test fun findsTheRightPlace() { val text = "one ".repeat(30) + "\u000C" + "two ".repeat(30) + "Νερό here"; val found = around(text, "νερο")!!; assertEquals(2, found.page); assertTrue(found.around, found.around.startsWith("…two") && found.around.endsWith("Νερό here")); assertNull(around(text, "three")); assertEquals(0, around("a b", "b")!!.page); assertEquals(5, fold("Ράβςé").length) }
    @Test fun movesAndTells() = runBlocking {
        val model = phone.model(); val a = "${phone.root}/Download/Shopping.txt"; model.move(listOf(a), phone.card.path, false); assertTrue(File(phone.card, "Shopping.txt").exists()); assertFalse(File(a).exists()); assertTrue(phone.said[0], phone.said[0].startsWith("1 file moved to")); assertNull(model.task); assertTrue(model.turn > 0)
        phone.free = 1; model.move(listOf("${phone.card}/Shopping.txt"), "${phone.root}/Download", true); assertEquals("There is not enough space there.", phone.said[1]); assertTrue(File(phone.card, "Shopping.txt").exists())
        phone.free = 1_000_000_000; var to = ""; model.zip(listOf("${phone.root}/DCIM"), phone.root.path); assertTrue(File(phone.root, "DCIM.zip").exists()); model.unzip("${phone.root}/DCIM.zip") { to = it }; assertEquals("${phone.root}/DCIM (2)", to); assertTrue(File(to, "Camera/Coast 2.jpg").exists() || File(to, "DCIM/Camera/Coast 2.jpg").exists())
        model.make(phone.root.path, "New") { to = it }; assertTrue(File(to).isDirectory); model.make(phone.root.path, "New"); assertEquals("There is one with this name already", phone.said.last()); model.save(listOf("a/b?.txt" to { "hi".byteInputStream() }), to); assertEquals("hi", File(to, "ab.txt").readText())
    }
    @Test fun deletesAndUndoes() = runBlocking {
        val model = phone.model(); val a = "${phone.root}/Download/Shopping.txt"; var gone = emptyList<Gone>(); model.delete(listOf(a)) { gone = it }; assertFalse(File(a).exists()); assertEquals(1, model.bin.size); assertEquals(30, model.daysLeft(gone[0])); model.back(gone); assertTrue(File(a).exists()); assertEquals(0, model.bin.size)
        model.delete(listOf(a)); now += 31 * 86_400_000L; model.look(); assertEquals(0, model.bin.size); model.set { copy(days = 0) }; val b = "${phone.root}/DCIM/Camera/Coast 2.jpg"; model.delete(listOf(b)); assertFalse(File(b).exists()); assertEquals(0, model.bin.size)
    }
    @Test fun locksFiles() = runBlocking {
        val model = phone.model(); val a = "${phone.root}/Download/Shopping.txt"; model.look(); model.lock(listOf(a)); assertTrue("waits for the PIN", File(a).exists()); assertEquals(listOf(a), model.toLock); model.locker.pin("2468"); model.lock(); assertFalse(File(a).exists()); assertEquals(listOf("Shopping.txt"), model.locker.all.map { it.name }); assertEquals("its words are forgotten too", 0, model.search("printer").size); assertEquals("not in the bin either", 0, model.bin.size)
        model.unlock(model.locker.all[0]); assertEquals("milk, printer paper, bread", File(a).readText()); assertEquals(now - 5000, File(a).lastModified()); assertEquals(0, model.locker.all.size); model.lock(listOf("${phone.root}/DCIM")); assertFalse(File(phone.root, "DCIM").exists()); assertEquals(3, model.locker.all.size)
    }
    @Test fun findsMess() { phone.put("Download/Yoinker.apk"); val model = phone.model(); model.look(); model.check(); assertEquals(1, model.mess!![Mess.Installers]!!.size); model.delete(model.mess!![Mess.Installers]!!.map { it.path }); assertEquals(0, model.mess!![Mess.Installers]!!.size) }

    /** The same rules for everything Files can reach. */
    @Test fun asksTheRightOne() {
        val calls = ArrayList<String>(); fun disk(name: String, sees: Boolean) = object : PlainDisk() { override fun list(path: String): List<Entry>? { calls += "$name list"; return if (sees) emptyList() else null }; override fun look(path: String): Entry? = null; override fun delete(path: String): Boolean { calls += "$name delete"; return true }; override fun rename(from: String, to: String): Boolean { calls += "$name rename"; return true } }
        var hand: Disk? = null; val tree = disk("tree", true); val all = PhoneDisk(disk("plain", false), "/storage/emulated/0", { mapOf("/storage/1234-5678" to tree) }, { hand }) { false }; fun last(work: () -> Unit): List<String> { calls.clear(); work(); return calls.toList() }
        assertEquals(listOf("plain list", "tree list"), last { all.list("/storage/1234-5678/a") }); assertEquals(listOf("tree delete"), last { all.delete("/storage/1234-5678/a") }); assertEquals(listOf("plain delete"), last { all.delete("/storage/emulated/0/a") }); assertEquals(emptyList<String>(), last { assertFalse(all.rename("/storage/emulated/0/a", "/storage/1234-5678/a")) })
        assertEquals(listOf("plain list"), last { all.list("/storage/emulated/0/Android/data/x") }); hand = disk("hand", true); assertEquals(listOf("hand list"), last { all.list("/storage/emulated/0/Android/data/x") }); assertEquals(listOf("hand list"), last { all.list("/") }); assertEquals(listOf("plain list"), last { all.list("/storage/emulated/0/Download") })
    }
    @Test fun worksThroughTheHand() {
        val disk = HandDisk(HandService()); val folder = "${phone.root}/Android/data/org.x"; assertTrue(disk.folder(folder)); disk.write("$folder/a\tb.txt").use { it.write("hi".toByteArray()) }; assertEquals("a\tb.txt", disk.list(folder)!!.single().name); assertEquals("hi", disk.read("$folder/a\tb.txt").use { it.readBytes() }.decodeToString()); repeat(1100) { File(folder, "$it").createNewFile() }; assertEquals(1101, disk.list(folder)!!.map { it.name }.toSet().size); assertTrue(disk.rename("$folder/1", "$folder/one")); assertNotNull(disk.look("$folder/one")); assertTrue(disk.delete(folder)); assertNull(disk.list(folder)); assertEquals("/", disk.look("/storage")?.parent ?: "/")
    }
}
