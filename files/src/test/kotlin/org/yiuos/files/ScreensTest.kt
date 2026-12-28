package org.yiuos.files

import org.yiuos.shared.disk.*
import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.yiuos.shared.Kept
import org.yiuos.shared.YiuTheme
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h780dp-xhdpi", application = Application::class)
class ScreensTest {
    @get:Rule val rule = createComposeRule()
    private val phone = Fake { System.currentTimeMillis() }; private val calls = ArrayList<String>(); private val day = 86_400_000L
    private val outside = object : Outside {
        override var allowed by mutableStateOf(true); override fun allow() { allowed = true }
        override suspend fun picture(entry: Entry, size: Int): ImageBitmap? = if (entry.kind != Kind.Picture) null else Bitmap.createBitmap(size, size * 3 / 4, Bitmap.Config.ARGB_8888).also { val c = android.graphics.Canvas(it); val p = android.graphics.Paint(); p.shader = android.graphics.LinearGradient(0f, 0f, 0f, it.height.toFloat(), 0xFF8EC5E8.toInt(), 0xFF2F6F8F.toInt(), android.graphics.Shader.TileMode.CLAMP); c.drawPaint(p); p.shader = null; p.color = 0xFFE9CFA0.toInt(); c.drawRect(0f, it.height * .7f, it.width.toFloat(), it.height.toFloat(), p) }.asImageBitmap()
        override suspend fun pages(path: String): Pages? = object : Pages { override val count = 3; override fun shape(number: Int) = 1.41f; override fun page(number: Int, wide: Int) = Bitmap.createBitmap(wide, (wide * 1.41f).toInt(), Bitmap.Config.ARGB_8888).also { val c = android.graphics.Canvas(it); c.drawColor(-1); val p = android.graphics.Paint(1); p.textSize = wide * .06f; c.drawText("Rental agreement", wide * .1f, wide * .16f, p); p.color = 0xFFA9ABB3.toInt(); for (i in 0..9) c.drawRect(wide * .1f, wide * (.25f + i * .06f), wide * (if (i % 4 == 3) .6f else .9f), wide * (.265f + i * .06f), p) }.asImageBitmap(); override fun close() { calls += "closed" } }
        override fun share(paths: List<String>) { calls += "share ${paths.size}" }; override fun open(path: String) { calls += "open ${path.substringAfterLast('/')}" }; override fun install(path: String) { calls += "install" }; override fun print(path: String) { calls += "print" }
        override suspend fun sign(path: String, page: Int, spot: Pair<Float, Float>, lines: List<List<Pair<Float, Float>>>): String? { calls += "sign $page ${lines.size}"; return null }
        override var opens = true; override fun card(place: Place?) { calls += "card ${place?.name}" }; override fun gallery() { calls += "gallery" }; override fun copy(text: String) = Unit; override suspend fun peek(kept: Kept) = File(phone.home, kept.name).also { file -> model.locker.read(kept).use { from -> file.outputStream().use { from.copyTo(it) } } }.path; override fun endPeek() { calls += "end" }; override fun notices() = Unit
        override var help by mutableStateOf(Help.Missing); var real = Help.Missing; override fun helpLook() { calls += "look"; help = real }; override fun helpNow() { calls += "help"; help = Help.Ready }; override fun clearCaches() { calls += "caches" }; override val opened = emptySet<String>()
    }
    private val model by lazy { val now = System.currentTimeMillis()
        for (i in 1..12) phone.put("Download/Course papers/$i.txt", "x", now - 9 * day); for (i in 1..3) phone.put("Download/Receipts/$i.jpg", "x", now - 9 * day)
        phone.put("Download/Rental agreement.pdf", "x".repeat(2_100_000), now - 60_000); phone.put("Download/Dunes.jpg", "x".repeat(440_000), now - 120_000); phone.put("Download/Shopping.txt", "Shopping\n\nprinter paper\nmilk\nbread and paper towels", now - day); phone.put("Download/Course papers.zip", "x".repeat(140_000), now - day); phone.put("Download/Voice message.m4a", "x".repeat(120_000), now - 4 * day); phone.put("Download/Yoinker.apk", "x".repeat(38_000), now - 6 * day)
        phone.put("Pictures/Dunes copy.jpg", "x".repeat(440_000), now - 200 * day); phone.put("Documents/Old plan.pdf", "x".repeat(32_000), now - 100 * day); phone.put("Android/data/org.gone/file", "x".repeat(74_000)); phone.model().also { it.look() } }
    @After fun end() = phone.clear()

    private fun show(dark: Boolean = false, open: String? = null) { model; val asked = mutableStateOf(open); choosing.value = false; rule.setContent { YiuTheme(dark) { FilesScreens(model, outside, asked) } }; rule.waitForIdle() }
    private fun shot(name: String) { rule.waitForIdle(); val picture = rule.onAllNodes(isRoot()).let { it[it.fetchSemanticsNodes().lastIndex] }.captureToImage().asAndroidBitmap(); File("build/screens").mkdirs(); File("build/screens/$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun tap(text: String) { rule.onAllNodes(hasText(text) and hasClickAction() or (hasContentDescription(text) and hasClickAction())).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); rule.waitForIdle() }
    private fun sees(text: String) = rule.onAllNodesWithText(text, substring = true).onFirst().assertExists()
    private fun type(text: String) { rule.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement(text); rule.mainClock.advanceTimeBy(400); rule.waitForIdle() }

    @Test fun looks() { show(); sees("9.6 GB free of 32 GB"); sees("Rental agreement.pdf"); shot("main"); rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Bin")); shot("main-places"); tap("Bin"); sees("The bin is empty") }
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun fitsTheXperia() { show(true); shot("main-640"); tap("Browse"); sees("This phone"); tap("Download"); sees("Course papers"); shot("folder-640"); tap("Clean"); sees("Free up space"); shot("clean-640") }
    @Test fun asksOnce() { outside.allowed = false; show(); sees("no internet permission"); shot("welcome"); tap("Allow"); sees("9.6 GB") }
    @Test fun choosesAndDeletes() {
        show(open = "folder ${phone.root}/Download"); sees("12 files"); shot("folder"); tap("Choose Rental agreement.pdf"); tap("Choose Dunes.jpg"); sees("2 chosen"); shot("choose"); tap("Delete"); sees("2 files in the bin"); shot("undo"); assertFalse(File(phone.root, "Download/Dunes.jpg").exists()); tap("Undo"); assertTrue(File(phone.root, "Download/Dunes.jpg").exists())
        tap("Show as pictures"); shot("grid"); tap("Biggest"); tap("Voice message.m4a"); assertEquals(listOf("open Voice message.m4a"), calls); tap("Yoinker.apk"); assertEquals("install", calls.last())
    }
    @Test fun opensTheCardWhenItIsNeeded() {
        phone.closed = true; show(open = "folder ${phone.root}/Download"); model.move(listOf("${phone.root}/Download/Shopping.txt"), phone.card.path, true); sees("the button at the bottom"); shot("card"); tap("Open the card"); assertTrue(calls.toString(), "card Memory card" in calls)
        phone.closed = false; model.opened(); rule.waitForIdle(); assertTrue(File(phone.card, "Shopping.txt").exists())
    }
    /** Since version 11, Android's window refuses every card, so nobody is sent there. */
    @Test fun neverSendsYouToAWindowThatSaysNo() {
        outside.opens = false; phone.closed = true; show(open = "folder ${phone.card}"); sees("This card can only be read"); phone.closed = false; tap("This card can only be read"); rule.onNodeWithText("This card can only be read").assertDoesNotExist(); phone.closed = true; assertTrue(calls.none { it.startsWith("card") })
        model.make(phone.card.path, "New"); sees("This card can only be read now"); shot("card-read"); phone.closed = false; rule.onAllNodesWithText("Look again").onLast().performClick(); rule.waitForIdle(); assertTrue(File(phone.card, "New").isDirectory)
    }
    @Test fun movesFiles() { show(open = "folder ${phone.root}/Download"); tap("Choose Shopping.txt"); tap("Move"); sees("Move 1 file"); shot("move"); tap("Up"); tap("Documents"); tap("Move to Documents"); assertTrue(File(phone.root, "Documents/Shopping.txt").exists()); rule.waitForIdle(); tap("New folder"); type("Taxes"); tap("Make the folder"); assertTrue(File(phone.root, "Download/Taxes").isDirectory) }
    @Test fun looksInside() {
        show(open = "open ${phone.root}/Download/Rental agreement.pdf"); sees("3 pages"); sees("1 of 3"); shot("pdf"); tap("Sign"); rule.onNodeWithContentDescription("Write here with your finger").performTouchInput { swipe(center.copy(x = 60f), center.copy(x = 400f), 200) }; shot("sign"); tap("Next"); sees("Tap where it goes"); shot("sign-place"); tap("Save a signed copy"); assertEquals("sign 0 1", calls.last())
    }
    @Test fun findsInAText() { show(open = "open ${phone.root}/Download/Shopping.txt"); sees("printer paper"); tap("Find in the document"); type("paper"); sees("1 of 2"); tap("Next"); sees("2 of 2"); shot("text") }
    @Test fun searches() { show(open = "search"); type("paper"); sees("3 found"); sees("“"); shot("search"); tap("Folders"); sees("1 found"); type("zebra"); sees("Nothing with this name or word") }
    @Test fun theSecretSwitchLeavesYouHere() {
        show(open = "search"); type("i love yiufiles"); tap("More abilities with Shizuku"); assertEquals("look", calls.last()); sees("Get Shizuku"); tap("Get Shizuku"); assertEquals("help", calls.last())
    }
    @Test fun keepsTheSearchWhenYouComeBack() { show(open = "search"); type("course"); sees("2 found"); tap("Course papers"); tap("Files"); sees("2 found") }
    @Test fun findsTheSecret() {
        show(open = "settings"); rule.onAllNodesWithText("More abilities with Shizuku").assertCountEquals(0); shot("settings"); tap("Files"); tap("Search"); type("i love yiufiles"); sees("You found it"); shot("secret"); outside.real = Help.Ask; tap("More abilities with Shizuku"); assertEquals(listOf("look", "help"), calls.takeLast(2)); assertTrue(model.options.more); sees("The whole phone"); shot("secret-on"); tap("Clear the caches of all apps"); assertEquals("caches", calls.last())
        type(""); tap("Files"); tap("Settings"); rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Hide this again")); tap("Hide this again"); assertFalse(model.options.more); rule.onAllNodesWithText("More abilities with Shizuku").assertCountEquals(0)
    }
    @Test fun locks() {
        show(open = "folder ${phone.root}/Download"); tap("Choose Shopping.txt"); tap("Lock"); sees("Lock 1 file?"); rule.onAllNodes(hasText("Lock") and hasClickAction()).onLast().performClick(); rule.waitForIdle(); sees("Choose a PIN"); shot("pin"); repeat(2) { for (key in "2468") rule.onNodeWithContentDescription("$key").performClick(); rule.waitForIdle() }; sees("Encrypted, and in no other app"); sees("Shopping.txt"); shot("locked"); assertFalse(File(phone.root, "Download/Shopping.txt").exists())
        tap("Shopping.txt"); sees("printer paper"); tap("Take out"); assertTrue(File(phone.root, "Download/Shopping.txt").exists()); assertTrue("end" in calls)
    }
    @Test fun freesSpace() { show(open = "clean"); sees("1 file. One of each stays"); sees("1 app that is installed already"); shot("clean"); tap("Free up 552 KB"); assertTrue(File(phone.root, "Pictures/Dunes copy.jpg").exists() || File(phone.root, "Download/Dunes.jpg").exists()); assertEquals(3, model.bin.size); sees("In the bin now"); assertFalse(File(phone.root, "Download/Yoinker.apk").exists()) }
    @Test fun emptiesTheBin() { model.delete(listOf("${phone.root}/Documents/Old plan.pdf", "${phone.root}/Download/Dunes.jpg")); show(open = "bin"); sees("30 days left, 32 KB"); shot("bin"); tap("Old plan.pdf"); assertTrue(File(phone.root, "Documents/Old plan.pdf").exists()); tap("Empty the bin"); sees("Really delete 1?"); tap("Really delete 1?"); sees("The bin is empty") }
    @Test fun unpacks() { val zip = File(phone.root, "Download/All.zip"); model; Work(phone.disk).zip(listOf("${phone.root}/Download/Receipts"), zip.path); show(open = "zip ${zip.path}"); sees("3 files inside"); shot("zip"); tap("Unpack"); assertTrue(File(phone.root, "Download/All/Receipts/1.jpg").exists()); sees("Receipts") }

    @Test fun signsTheRightWayUp() {
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(phone.context)
        for (turn in listOf(0, 90, 180, 270)) {
            val raw = ByteArrayOutputStream(); PDDocument().use { it.addPage(PDPage().apply { rotation = turn }); it.save(raw) }; val out = ByteArrayOutputStream(); signed(raw.toByteArray().inputStream(), 0, .75f to .25f, listOf(listOf(0f to 0f, 1f to 1f))) { it.save(out) }
            PDDocument.load(out.toByteArray()).use { all -> val content = all.getPage(0).contents.readBytes().decodeToString(); val (x, y) = Regex("([\\d.]+) ([\\d.]+) m").find(content)!!.destructured.toList().map { it.toFloat() }; val w = 612f; val h = 792f; val (sx, sy) = when (turn) { 0 -> x to h - y; 90 -> y to x; 180 -> w - x to y; else -> h - y to w - x }; val wide = if (turn % 180 == 0) w else h; val high = if (turn % 180 == 0) h else w; assertEquals("$turn", .75f * wide - wide * SIGN / 2, sx, 1f); assertEquals("$turn", .25f * high - wide * SIGN / 4, sy, 1f) }
        }
        assertNotNull(PDFTextStripper())
    }
    @Test fun saysDates() { val zone = ZoneId.systemDefault(); val today = LocalDate.of(2026, 12, 28); fun at(d: LocalDate): Long { return d.atTime(9, 5).atZone(zone).toInstant().toEpochMilli() }; assertEquals("today at 9:05", date(at(today), today)); assertEquals("yesterday", date(at(today.minusDays(1)), today)); assertEquals("24 December", date(at(LocalDate.of(2026, 12, 24)), today)); assertEquals("1 May 2025", date(at(LocalDate.of(2025, 5, 1)), today)) }
    @Test fun asksForNoInternet() { val all = rule.runOnUiThread { phone.context.packageManager.getPackageInfo(phone.context.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList() }; assertFalse("android.permission.INTERNET" in all); assertFalse("android.permission.ACCESS_NETWORK_STATE" in all) }
}
