package org.yiuos.gallery

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.yiuos.shared.Kept
import org.yiuos.shared.YiuTheme
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h780dp-xhdpi", application = Application::class)
class ScreensTest {
    @get:Rule val rule = createComposeRule()
    private val phone = Fake { System.currentTimeMillis() }; private val calls = ArrayList<String>(); private val day = 86_400_000L
    private fun paint(name: String, w: Int, h: Int): ImageBitmap { val n = name.hashCode(); val skies = listOf(0xFF8EC5E8 to 0xFF2F6F8F, 0xFFF2B27A to 0xFF8A3E5C, 0xFFBFD9A3 to 0xFF3F7A54, 0xFFC9C2E8 to 0xFF4A4376); val (a, b) = skies[Math.floorMod(n, 4)]
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { val c = Canvas(it); val p = Paint(1); p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), a.toInt(), b.toInt(), Shader.TileMode.CLAMP); c.drawPaint(p); p.shader = null; p.color = 0xFFE9CFA0.toInt(); c.drawRect(0f, h * .75f, w.toFloat(), h.toFloat(), p); p.color = 0xFFFFF3D0.toInt(); c.drawCircle(w * (.2f + Math.floorMod(n / 7, 6) * .1f), h * .3f, w * .08f, p) }.asImageBitmap() }
    private inner class Film(private val path: String) : Player { override var playing by mutableStateOf(false); override var at by mutableLongStateOf(0L); override val length = 12_000L; override fun play() { playing = true; calls += "play" }; override fun pause() { playing = false }; override fun seek(at: Long) { this.at = at }; override fun speed(speed: Float) { calls += "speed $speed" }; override fun quiet(on: Boolean) = Unit; override fun close() { calls += "close" }; @Composable override fun Picture(modifier: Modifier, fill: Boolean) = Box(modifier.background(Color(0xFF2F6F8F))) }
    private val outside = object : Outside {
        override var allowed by mutableStateOf(true); override fun allow() { allowed = true }; override var wanted by mutableIntStateOf(0); override fun fits(photo: Photo) = !photo.video; override fun give(photos: List<Photo>) { calls += "give ${photos.size}" }
        override suspend fun small(photo: Photo, size: Int): ImageBitmap? = paint(photo.name, size, size); override suspend fun picture(path: String, size: Int): ImageBitmap? = paint(path.substringAfterLast('/'), size, size * 3 / 4); override suspend fun hidden(photo: Photo): ImageBitmap? = paint(photo.name, 400, 300); override suspend fun locked(kept: Kept, size: Int): ImageBitmap? = paint(kept.name, size, size); override suspend fun peek(kept: Kept): String? = null; override fun endPeek() { calls += "end" }
        override suspend fun facts(photo: Photo) = Facts(5520, 4140, "Xperia XA1, f/2.0", "1/250 s, ISO 100", 37.1 to 25.4); override fun player(path: String): Player = Film(path); @Composable override fun Moving(path: String, modifier: Modifier) = Box(modifier); override suspend fun strip(path: String, length: Long, count: Int) = List(count) { paint("$it", 100, 120) }
        override fun apps(photos: List<Photo>) = listOf(App("Messages", "m", paint("m", 80, 80)), App("Signal", "s", paint("s", 80, 80))); override fun share(photos: List<Photo>, place: Boolean, about: Boolean, faces: Boolean, limit: Int, app: App?) { calls += "share ${photos.size} $place $about $faces $limit ${app?.name}" }
        override fun openWith(photo: Photo) { calls += "open" }; override fun useAs(photo: Photo) { calls += "use" }; override fun setAsUsual() { calls += "usual" }; override fun card() { calls += "card" }; override fun makeFilm(photo: Photo, cut: Cut) { calls += "film $cut" }; override fun makeGif(photo: Photo, cut: Cut) { calls += "gif $cut" }; override fun makeGif(photos: List<Photo>, time: Int) { calls += "gif ${photos.size} $time" }; override fun moment(photo: Photo, at: Long) { calls += "moment $at" }; override fun makeTogether(photos: List<Photo>) { calls += "together ${photos.map { it.name }}" }; override fun makePdf(photos: List<Photo>) { calls += "pdf ${photos.size}" }
        override fun contact(done: (String, String) -> Unit) { calls += "contact"; done("content://contact/7", "Maria") }; override fun openContact(link: String) { calls += "contact $link" }; override fun newContact(face: Face, name: String) { calls += "new contact" }; override fun facePicture(link: String, face: Face) { calls += "face $link" }
        override fun dark(on: Boolean) = Unit; override fun bright(on: Boolean) = Unit; override fun awake(on: Boolean) = Unit
    }
    private val model by lazy { val now = System.currentTimeMillis()
        for ((i, name) in listOf("Coast", "Boat", "Cafe", "Harbour", "Sunset").withIndex()) phone.put("DCIM/Camera/$name.jpg", "Naxos|Blue|Sea|${1L shl i * 9}|200|${if (i < 3) "1,2" else "1"}", now - 60_000 * (i + 1)); phone.put("DCIM/Camera/Waves.mp4", "Naxos|Blue|Sea|77777777|300|", now - 400_000)
        for (i in 1..7) phone.put("DCIM/Camera/Old $i.jpg", "Athens|Orange|Street|${0x0F0F_3355_77AA_1234L * (i * 2 + 1)}|${if (i == 7) 3 else 200}|", now - day - 60_000 * i); for (i in 1..6) phone.put("Pictures/Summer in Naxos/Isle $i.jpg", "Naxos|Blue|Sea,Boat|${i * 999_999_999L}|200|2", now - 366 * day - i); phone.put("Pictures/Screenshots/Screenshot.png", "||||", now - 90 * day); phone.model().also { it.look() } }
    @After fun end() = phone.clear()

    private fun show(dark: Boolean = false, open: String? = null) { model; choosing.value = false; gone.value = null; val asked = mutableStateOf(open); rule.setContent { YiuTheme(dark) { GalleryScreens(model, outside, asked) } }; rule.waitForIdle() }
    private fun shot(name: String) { rule.waitForIdle(); val picture = rule.onAllNodes(isRoot()).let { it[it.fetchSemanticsNodes().lastIndex] }.captureToImage().asAndroidBitmap(); File("build/screens").mkdirs(); File("build/screens/$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun node(text: String) = rule.onAllNodes((hasText(text) or hasContentDescription(text)) and hasClickAction()).onFirst()
    private fun tap(text: String) { node(text).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun photo(number: Int) = rule.onAllNodes(hasContentDescription("Photo, ", substring = true) and hasClickAction())[number]
    private fun sees(text: String) = rule.onAllNodesWithText(text, substring = true).onFirst().assertExists()
    private fun type(text: String) { rule.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement(text); rule.mainClock.advanceTimeBy(400); rule.waitForIdle() }

    @Test fun hasNoInternet() { val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>(); val asks = app.packageManager.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty(); assertTrue(asks.isNotEmpty()); assertFalse("android.permission.INTERNET" in asks) }
    @Test fun looks() { show(); sees("Today"); sees("One year ago"); shot("photos"); tap("Size of the photos, 3 in a row"); assertEquals(4, model.options.wide); shot("photos-4"); tap("Albums"); sees("Summer in Naxos"); shot("albums"); tap("Search"); sees("Colours"); shot("search") }
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun fitsTheXperia() { show(true); shot("photos-640"); tap("Choose"); shot("choose-640"); tap("Stop choosing"); photo(0).performSemanticsAction(SemanticsActions.OnClick); shot("view-640"); tap("Share"); sees("nobody sees where you were"); shot("share-640") }
    @Test fun asksOnce() { outside.allowed = false; show(); sees("no internet permission"); shot("welcome"); tap("Allow"); sees("Today") }
    @Test fun choosesAndDeletes() { show(); photo(0).performSemanticsAction(SemanticsActions.OnLongClick); photo(1).performSemanticsAction(SemanticsActions.OnClick); sees("2 chosen"); shot("choose"); tap("Delete"); sees("2 in the bin"); shot("undo"); assertEquals(2, model.bin.size); tap("Undo"); assertEquals(0, model.bin.size) }
    @Test fun choosesByMoving() { show(); rule.onAllNodes(hasScrollAction()).onFirst().performTouchInput { val y = 260.dp(this); down(androidx.compose.ui.geometry.Offset(70.dp(this), y)); advanceEventTime(800); moveTo(androidx.compose.ui.geometry.Offset(180.dp(this), y)); moveTo(androidx.compose.ui.geometry.Offset(290.dp(this), y)); up() }; rule.waitForIdle(); sees("3 chosen") }
    private fun Int.dp(scope: TouchInjectionScope) = this * scope.density
    @Test fun looksAtOne() { show(); photo(0).performSemanticsAction(SemanticsActions.OnClick); sees("Naxos"); shot("view"); tap("Next photo"); rule.mainClock.advanceTimeBy(800); tap("Make it a favourite"); assertTrue(model.liked.single().endsWith("Boat.jpg")); tap("About this photo"); sees("22 megapixels"); sees("Take it out"); shot("info"); tap("Change the name"); type("Little boat"); tap("Change it"); assertNotNull(model.photos.firstOrNull { it.name == "Little boat.jpg" }) }
    @Test fun goesBackWhenTheLastOneIsDeleted() { show(open = "album *liked"); sees("Nothing here"); model.like(listOf(model.shown[0].path)); rule.waitForIdle(); photo(0).performSemanticsAction(SemanticsActions.OnClick); tap("Delete"); sees("Nothing here"); sees("1 in the bin"); assertEquals(1, model.bin.size) }
    @Test fun sharesWithoutThePlace() { show(); photo(0).performSemanticsAction(SemanticsActions.OnClick); tap("Share"); tap("Blur all faces"); rule.waitForIdle(); rule.onNodeWithContentDescription("How it will look").assertIsDisplayed(); rule.onNodeWithText("Signal").assertIsDisplayed(); tap("Smaller"); shot("share"); tap("Signal"); assertEquals("share 1 false true true 2048 Signal", calls.last()) }
    @Test fun changesALittle() { show(open = "edit ${phone.root}/DCIM/Camera/Coast.jpg"); sees("Brightness"); rule.onNodeWithContentDescription("Brightness").performSemanticsAction(SemanticsActions.SetProgress) { it(30f) }; rule.waitForIdle(); sees("+30"); shot("edit"); tap("Filters"); tap("Warm"); shot("filters"); tap("Crop"); tap("1:1"); shot("crop"); tap("Turn"); tap("Draw"); rule.onNodeWithContentDescription("Draw here").performTouchInput { swipe(center.copy(x = 80f), center.copy(x = 400f), 200) }; shot("draw"); tap("Undo"); tap("Save"); assertTrue(File(phone.root, "DCIM/Camera/Coast.jpg").readText().endsWith("+Warm")); assertTrue(model.edited("${phone.root}/DCIM/Camera/Coast.jpg")) }
    @Test fun asksBeforeItLosesChanges() { show(open = "edit ${phone.root}/DCIM/Camera/Coast.jpg"); tap("By itself"); tap("Cancel"); sees("Leave without saving?"); tap("Leave"); sees("Photos") }
    @Test fun cutsAVideo() { show(open = "video ${phone.root}/DCIM/Camera/Waves.mp4"); sees("New length 0:12"); rule.onNodeWithContentDescription("Start").performSemanticsAction(SemanticsActions.SetProgress) { it(40f) }; rule.waitForIdle(); sees("New length 0:08"); tap("2×"); sees("New length 0:04"); tap("Without sound"); shot("video"); tap("Save a copy"); assertEquals("film Cut(from=4000, to=12000, speed=2.0, quiet=true, turns=0, shape=0.0)", calls.last { it.startsWith("film") }) }
    @Test fun searches() { show(open = "search"); type("sunset naxos"); sees("1 photo"); type("naxos"); sees("12 photos"); shot("search-hit"); type("zebra"); sees("No photo like that"); type(""); tap("Orange"); sees("7 photos") }
    @Test fun findsPeople() { show(open = "people"); sees("Only on this phone"); shot("people-off"); tap("Find people"); sees("Who?"); shot("people"); rule.onAllNodes(hasContentDescription("Somebody without a name", substring = true)).onFirst().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle(); sees("Do you know them?"); tap("Choose from contacts"); sees("Maria"); sees("In your contacts"); shot("person"); tap("Open contact"); assertEquals("contact content://contact/7", calls.last()); tap("More"); tap("Use this face as the contact's picture"); assertEquals("face content://contact/7", calls.last()); tap("More"); shot("person-more"); tap("Same person as somebody else"); shot("person-join"); rule.onAllNodes(hasContentDescription("Somebody without a name", substring = true)).onFirst().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle(); assertEquals(1, model.faces.all().size) }
    @Test fun forgetsPeople() { model.people(true); show(open = "settings"); shot("settings"); rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Names and contacts")); tap("Find people on photos"); sees("Forget all faces?"); tap("Turn it off and forget them"); assertFalse(model.options.faces); assertTrue(model.faces.faces.isEmpty()) }
    @Test fun locks() { model.locker.pin("1234"); show(); photo(0).performSemanticsAction(SemanticsActions.OnLongClick); tap("Lock"); sees("Only Gallery can open them"); rule.onAllNodes(hasText("Lock") and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle(); tap("Albums"); rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Locked")); tap("Locked"); shot("locked"); tap("Locked: Coast.jpg"); tap("Take it out"); assertTrue(File(phone.root, "DCIM/Camera/Coast.jpg").exists()) }
    @Test fun tidies() { show(open = "clean"); sees("Old screenshots"); shot("clean"); tap("Look through: Not sharp"); shot("clean-look"); rule.onAllNodes(hasContentDescription("Old 7.jpg, goes")).onFirst().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle(); rule.onAllNodes(hasContentDescription("Old 7.jpg, stays")).onFirst().assertExists() }
    @Test fun bringsBack() { model.delete(listOf(model.shown[0].path, model.shown[1].path)) { }; show(open = "bin"); sees("After 30 days"); shot("bin"); tap("Bring back Coast.jpg, 30 days left"); assertEquals(1, model.bin.size); tap("Empty the bin"); tap("Really delete 1?"); sees("The bin is empty") }
    @Test fun makesOneOfSeveral() { show(open = "make together"); photo(1).performSemanticsAction(SemanticsActions.OnClick); photo(0).performSemanticsAction(SemanticsActions.OnClick); shot("make"); tap("Make one of 2"); assertEquals("together [Boat.jpg, Coast.jpg]", calls.last()) }
    @Test fun makesAnAlbum() { show(open = "albums"); tap("New album"); type("Best"); tap("Choose its photos"); photo(0).performSemanticsAction(SemanticsActions.OnClick); tap("Move 1 photo there"); assertTrue(File(phone.root, "Pictures/Best/Coast.jpg").exists()) }
    @Test fun givesToOtherApps() { outside.wanted = 1; show(); sees("Choose a photo"); rule.onAllNodes(hasContentDescription("video", substring = true, ignoreCase = true)).assertCountEquals(0); shot("wanted"); photo(0).performSemanticsAction(SemanticsActions.OnClick); assertEquals("give 1", calls.last()) }
    @Test fun saysWhatIsDark() { show(true); shot("photos-dark"); tap("Albums"); shot("albums-dark") }
    @Test fun turnsTheFrameToo() { val r = Recipe(crop = Box(0f, 0f, .5f, .25f)); val (x, y) = r.to(.1f, .1f); val (u, v) = r.right().to(.1f, .1f); assertEquals(1 - y, u, .001f); assertEquals(x, v, .001f); val m = r.swapped().to(.1f, .1f); assertEquals(1 - x, m.first, .001f); val t = r.copy(mirror = true).right().to(.1f, .1f); val s = r.copy(mirror = true).to(.1f, .1f); assertEquals(1 - s.second, t.first, .001f); assertEquals(s.first, t.second, .001f) }
    @Test fun keepsTheShape() { val b = dragged(Box(.2f, .2f, .6f, .6f), 3, .9f, 0f, 1f); assertEquals(b.wide, b.high, .001f); assertEquals(1f, b.right, .001f); assertEquals(.2f, dragged(Box(.2f, .2f, .6f, .6f), -1, .9f, 0f, 0f).top, .001f); assertEquals(1f, dragged(Box(.2f, .2f, .6f, .6f), -1, .9f, 0f, 0f).right, .001f) }
}

/** A blurred face must stay unknown, however large it is in the photo. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [36], application = Application::class)
class HideTest {
    /** Bright and dark stripes, eight in each face, as an eye or a mouth would be. */
    private fun left(part: Float): Int { val picture = androidx.core.graphics.createBitmap(800, 800); val wide = 800 * part; val from = 400 - wide / 2; for (y in 0 until 800) for (x in 0 until 800) picture.setPixel(x, y, if (((x - from) / (wide / 8)).toInt() % 2 == 0) -1 else -0x1000000)
        val box = Box(.5f - part / 2, .5f - part / 2, .5f + part / 2, .5f + part / 2); val out = Edit.hide(picture, listOf(box)); val line = (2..13).map { android.graphics.Color.red(out.getPixel((from + wide * it / 16).toInt(), 400)) }; return line.max() - line.min() }
    @Test fun largeFace() { val rest = left(.8f); org.junit.Assert.assertTrue("$rest", rest < 90) }
    @Test fun smallFace() { val rest = left(.1f); org.junit.Assert.assertTrue("$rest", rest < 90) }
}
