package org.yiuos.files

import org.yiuos.shared.disk.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Works on real files in a folder that is thrown away. */
class WorkTest {
    private val root = Files.createTempDirectory("files").toFile(); private val card = Files.createTempDirectory("card").toFile()
    /** Like a phone: nothing can be renamed from one storage to the other. */
    private val disk = object : PlainDisk() { override fun rename(from: String, to: String) = from.startsWith(root.path) == to.startsWith(root.path) && super.rename(from, to) }
    private val work = Work(disk); private var now = 1_000_000_000_000L; private val bin = Bin(disk, { listOf(root.path, card.path) }, { now })
    private fun put(path: String, text: String = path, at: Long = now) = File(root, path).apply { parentFile!!.mkdirs(); writeText(text); setLastModified(at) }.path
    private fun fails(part: String, work: () -> Unit) { try { work(); fail("did not fail") } catch (e: IOException) { assertTrue("${e.message}", part in e.message.orEmpty()) } }

    @Test fun knowsKinds() { assertEquals(Kind.Pdf, Entry("/a/B.PDF", false).kind); assertEquals(Kind.Folder, Entry("/a/photo.jpg", true).kind); assertEquals(Kind.Other, Entry("/a/README", false).kind); assertEquals("", Entry("/a/README", false).ending); assertEquals("2.1 MB", megabytes(2_100_000)); assertEquals("14 MB", megabytes(14_000_000)); assertEquals("9.6 GB", megabytes(9_600_000_000)); assertEquals("0 bytes", megabytes(0)); assertEquals("ab.txt", goodName(" a/b.txt. ")); assertNull(goodName("..")) }
    @Test fun copiesFolders() {
        val old = put("Papers/a.txt", at = 5000); put("Papers/in/b.txt"); File(root, "Copy").mkdir(); assertEquals(listOf("${root.path}/Copy/Papers"), work.copy(listOf("${root.path}/Papers"), "${root.path}/Copy")); assertEquals("Papers/in/b.txt", File(root, "Copy/Papers/in/b.txt").readText()); assertEquals(5000L, File(root, "Copy/Papers/a.txt").lastModified()); assertTrue(File(old).exists())
        assertEquals("a copy next to it gets a number", "${root.path}/Papers/a (2).txt", work.copy(listOf(old), "${root.path}/Papers")[0]); fails("into itself") { work.copy(listOf("${root.path}/Papers"), "${root.path}/Papers/in") }; fails("into itself") { work.move(listOf("${root.path}/Papers"), "${root.path}/Papers") }
        File(root, "Papers2").mkdir(); work.move(listOf(old), "${root.path}/Papers2")
    }
    @Test fun movesToTheCard() {
        val a = put("a.txt"); put("Papers/b.txt"); work.move(listOf(a, "${root.path}/Papers"), card.path); assertFalse(File(a).exists()); assertFalse(File(root, "Papers").exists()); assertEquals("Papers/b.txt", File(card, "Papers/b.txt").readText())
        val c = put("c.txt"); assertEquals("staying where it is does nothing", emptyList<String>(), work.move(listOf(c), root.path)); assertTrue(File(c).exists())
        fails("space") { Work(disk, { 3 }).move(listOf(c), card.path) }; assertTrue("nothing is lost", File(c).exists()); assertFalse(File(card, "c.txt").exists())
    }
    @Test fun stopsAndLeavesNoHalf() { val a = put("big.bin", "x".repeat(300_000)); fails("stopped") { Work(disk, tell = { throw Stopped() }).move(listOf(a), card.path) }; assertTrue(File(a).exists()); assertEquals(0, card.list()!!.size) }
    @Test fun renames() { val a = put("a.txt"); put("b.txt"); assertNull("never over another file", work.rename(a, "b.txt")); assertNull(work.rename(a, " / ")); assertEquals("${root.path}/A.txt", work.rename(a, "A.txt")); assertEquals("a.txt", File(root, "A.txt").readText()) }
    @Test fun zipsAndUnzips() {
        put("Papers/a.txt", at = 86_400_000_000); put("Papers/in/b.txt", "γειά"); File(root, "Papers/empty").mkdir(); val c = put("c.txt"); val zip = "${root.path}/All.zip"; work.zip(listOf("${root.path}/Papers", c), zip); assertEquals(setOf("Papers", "Papers/a.txt", "Papers/in", "Papers/in/b.txt", "Papers/empty", "c.txt"), work.contents(zip).map { it.path }.toSet()); assertEquals(8L, work.contents(zip).first { it.name == "b.txt" }.size)
        val out = work.unzip(zip); assertEquals("${root.path}/All", out); assertEquals("γειά", File(out, "Papers/in/b.txt").readText()); assertTrue(File(out, "Papers/empty").isDirectory); assertEquals(86_400_000_000, File(out, "Papers/a.txt").lastModified()); assertEquals("${root.path}/All (2)", work.unzip(zip)); assertEquals(3, work.count(out))
    }
    @Test fun readsNamesFromGreekWindows() { val zip = File(root, "Old.zip"); ZipOutputStream(zip.outputStream(), java.nio.charset.Charset.forName("IBM737")).use { it.putNextEntry(ZipEntry("Λογαριασμός.txt")); it.write(1); it.closeEntry() }; assertEquals("Λογαριασμός.txt", work.contents(zip.path)[0].name); assertEquals(1, work.count(work.unzip(zip.path))) }
    @Test fun staysInsideTheFolder() {
        val zip = File(root, "Bad.zip"); ZipOutputStream(zip.outputStream()).use { for (name in listOf("../../evil.txt", "/top.txt", "good.txt")) { it.putNextEntry(ZipEntry(name)); it.write(1); it.closeEntry() } }
        val out = work.unzip(zip.path); assertEquals(setOf("top.txt", "good.txt"), File(out).list()!!.toSet()); assertFalse(File(root.parentFile, "evil.txt").exists())
        val text = put("not.zip", "hello"); fails("not a ZIP") { work.unzip(text) }; assertFalse(File(root, "not").exists())
        File(root, "Bomb.zip").also { file -> ZipOutputStream(file.outputStream()).use { it.putNextEntry(ZipEntry("big")); it.write(ByteArray(400_000)); it.closeEntry() } }; fails("space") { Work(disk, { 50_100_000 }).unzip("${root.path}/Bomb.zip") }; assertFalse(File(root, "Bomb").exists())
    }
    @Test fun binsAndBringsBack() {
        val a = put("Papers/a.txt"); val b = put("b.txt", "12345"); val gone = bin.put(listOf(a, b)); assertEquals(2, gone.size); assertFalse(File(a).exists()); assertEquals(listOf("b.txt", "a.txt"), bin.list().map { it.name }); assertEquals(5L, bin.list()[0].size); assertTrue(File(root, ".yiu-bin/.nomedia").exists())
        File(root, "Papers").delete(); put("b.txt", "new"); assertEquals(2, bin.back(bin.list())); assertEquals("Papers/a.txt", File(a).readText()); assertEquals("new", File(b).readText()); assertEquals("12345", File(root, "b (2).txt").readText()); assertEquals(0, bin.list().size)
        bin.put(listOf("${root.path}/Papers")); now += 29 * 86_400_000L; bin.tidy(30); assertEquals(1, bin.list().size); now += 86_400_000L; bin.tidy(30); assertEquals(0, bin.list().size); assertEquals("the bin cannot be binned", 0, bin.put(listOf("${root.path}/.yiu-bin")).size); assertEquals(0, bin.put(listOf(root.path)).size)
    }
    @Test fun findsWhatMayGo() {
        val same = "same".repeat(5000); val old = now - 100 * 86_400_000L; val first = put("Pictures/a.jpg", same, now - 10); val second = put("Download/a.jpg", same, now - 20); put("Pictures/near.jpg", "x" + same.drop(1), now); val apk = put("Download/Yoinker.apk"); val ticket = put("Download/ticket.pdf", at = old); val used = put("Android/data/org.here/f"); val left = put("Android/data/org.gone/f"); val binned = put(".yiu-bin/1/x.jpg", same)
        val all = listOf(first, second, "${root.path}/Pictures/near.jpg", apk, ticket, used, left, binned).map { disk.look(it)!! }; val mess = Clean.find(all, listOf(root.path), now, setOf("org.here"), { it == apk }, disk)
        assertEquals(listOf(second), mess[Mess.Twice]!!.map { it.path }); assertEquals(listOf(apk), mess[Mess.Installers]!!.map { it.path }); assertEquals(listOf("${root.path}/Android/data/org.gone"), mess[Mess.Left]!!.map { it.path }); assertEquals(listOf(ticket), mess[Mess.Old]!!.map { it.path }); assertEquals(0, mess[Mess.Big]!!.size)
    }
}
