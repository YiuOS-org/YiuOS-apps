package org.yiuos.camera

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h780dp-xhdpi", application = Application::class)
class ScreensTest {
    @get:Rule val rule = createComposeRule(); @get:Rule val folder = TemporaryFolder()
    private val eye = FakeEye(); private val keep = FakeKeep(); private val calls = ArrayList<String>()
    private val outside = object : Outside { override var allowed by mutableStateOf(true); override fun allow() { allowed = true }; override fun open(link: String) { calls += "open $link" }; override fun act(meaning: Meaning) { calls += "act ${meaning.title}" }; override fun copy(text: String) { calls += "copy $text" }; override fun wantPlace(done: (Boolean) -> Unit) { calls += "place"; done(true) }; override fun wantSound() = Unit; override var twice: Boolean? = null; override fun twice(on: Boolean) = Unit; override var tilt: Int? by mutableStateOf(null); override var turned by mutableIntStateOf(0); override fun use() { calls += "use" }; override fun cancel() { calls += "cancel" } }
    private val model by lazy { CameraModel(MainScope(), folder.root, eye, keep, { "" }, { }, { FloatArray(256 * 256) { 1f } }, Dispatchers.Unconfined).also { it.start() } }
    private fun show() { model; rule.setContent { CameraScreens(model, outside) }; rule.waitForIdle() }
    private fun shot(name: String) { rule.waitForIdle(); val picture = rule.onRoot().captureToImage().asAndroidBitmap(); File("build/screens").mkdirs(); File("build/screens/$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun node(text: String) = rule.onAllNodes((hasText(text) or hasContentDescription(text)) and hasClickAction()).onFirst()
    private fun tap(text: String) { node(text).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun sees(text: String) = rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).onFirst().assertIsDisplayed()
    private fun gone(text: String) = rule.onAllNodes(hasText(text) or hasContentDescription(text)).assertCountEquals(0)

    @Test fun hasNoInternet() { val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>(); val asks = app.packageManager.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty(); assertTrue(asks.isNotEmpty()); assertFalse(asks.any { "INTERNET" in it }) }
    @Test fun takesPhotos() { show(); shot("photo"); tap("Take a photo"); sees("Open the last photo, 1 new"); shot("photo-taken"); tap("Open the last photo, 1 new"); assertEquals("open link 1", calls.last()); tap("Flash off"); sees("Flash by itself"); tap("2 times zoom"); assertTrue("zoom 2.0" in eye.calls); tap("Use the front camera"); assertTrue(model.front) }
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun fitsTheXperia() { eye.can = eye.can.copy(zoom = 1f..8f); show(); shot("photo-640"); model.set(model.options.copy(shape = Shape.Full)); shot("full-640"); tap("Night"); shot("night-640"); model.pick(Way.Pro); shot("pro-640"); for (name in listOf("ISO", "Time", "White", "Focus")) sees(name); model.pick(Way.Document); shot("document-640"); tap("Take the page"); rule.waitUntil(5000) { model.pages.isNotEmpty() }; shot("page-640"); sees("Save 1 page as PDF"); tap("Next page"); tap("Record".let { "More" }); shot("more-640") }
    @Test fun asksOnce() { outside.allowed = false; show(); sees("no internet permission"); shot("welcome"); tap("Allow the camera"); sees("Take a photo") }
    @Test fun filters() { show(); tap("Filters"); sees("Vivid"); shot("filters"); tap("Black"); assertEquals("Black", model.look.name); shot("filters-black") }
    @Test fun video() { model.sound = true; show(); tap("Video"); shot("video"); tap("Record"); sees("00:12"); shot("video-on"); gone("More"); tap("Pause"); sees("Go on"); tap("Stop"); sees("Open the last photo, 1 new") }
    @Test fun night() { show(); tap("Night"); sees("Hold still"); shot("night") }
    @Test fun pro() { show(); tap("More"); tap("Pro"); sees("200"); sees("1/125 s"); shot("pro"); rule.onNodeWithContentDescription("ISO").performSemanticsAction(SemanticsActions.SetProgress) { it(9f) }; rule.waitForIdle(); assertEquals(800, model.hand.iso); shot("pro-set"); tap("By itself"); assertEquals(Hand(), model.hand) }
    @Test fun proWithoutHands() { eye.can = eye.can.copy(iso = null, times = null, near = 0f); show(); model.pick(Way.Pro); shot("pro-less"); sees("sets the rest by itself") }
    @Test fun more() { eye.can = eye.can.copy(slow = 0); show(); tap("More"); sees("cannot do it"); shot("more"); rule.onAllNodes(hasText("Panorama") and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle(); assertEquals("Panorama", model.options.first); tap("Panorama"); tap("Start the panorama"); shot("panorama"); sees("Turn slowly") }
    @Test fun lapse() { show(); model.pick(Way.Lapse); shot("lapse"); tap("One picture every 5 seconds"); assertEquals(5, model.every); tap("Record"); sees("0 s of video"); shot("lapse-on") }
    @Test fun timer() { show(); tap("Timer off"); tap("Timer 3 seconds"); sees("Timer 10 seconds"); rule.runOnUiThread { model.press() }; rule.waitForIdle(); sees("Cancel the timer"); shot("timer"); model.press() }
    @Test fun crooked() { outside.tilt = 6; outside.turned = 90; show(); sees("Crooked by 6 degrees"); shot("crooked") }
    @Test fun touches() { show(); rule.onNodeWithContentDescription("What the camera sees").performTouchInput { click(center) }; rule.mainClock.advanceTimeBy(300); assertTrue("focus" in eye.calls); sees("Brightness"); shot("aim"); rule.onNodeWithContentDescription("What the camera sees").performTouchInput { swipeLeft(right * .8f, right * .2f, 300) }; rule.waitForIdle(); assertEquals(Way.Video, model.way) }
    @Test fun code() { show(); tap("Read a code"); model.read(Codes.understand("https://taverna-avra.example/menu?table=7")); sees("taverna-avra.example"); sees("Encrypted, but check"); shot("code"); tap("Copy"); assertEquals("copy https://taverna-avra.example/menu?table=7", calls.last()); tap("Open"); assertEquals("act taverna-avra.example", calls.last()); tap("Read another code"); sees("Point the camera"); shot("code-none"); tap("Back to photos"); assertEquals(Way.Photo, model.way) }
    @Test fun badCode() { show(); tap("Read a code"); model.read(Codes.understand("https://google.com@evil.example/login")); sees("Careful"); shot("code-bad") }
    @Test fun document() { eye.picture = table(); show(); model.pick(Way.Document); shot("document"); tap("Take the page"); rule.waitUntil(5000) { model.pages.isNotEmpty() }; Thread.sleep(700); rule.waitForIdle(); sees("Drag a corner"); shot("page"); tap("Grey"); tap("Turn"); assertEquals(1, model.pages[0].turn); Thread.sleep(700); shot("page-turned"); tap("Next page"); sees("Look at the pages, 1"); tap("Look at the pages, 1"); tap("Save 1 page as PDF"); rule.waitUntil(5000) { model.paper != null }; sees("Saved in Documents"); shot("page-saved"); tap("Open"); assertTrue(calls.last().startsWith("open")) }
    private fun table(): Bitmap = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888).also { out -> out.eraseColor(0xFF5E4634.toInt()); val page = Bitmap.createBitmap(420, 594, Bitmap.Config.ARGB_8888); val ink = android.graphics.Paint(1).apply { color = 0xFF2B2A28.toInt(); textSize = 26f }; android.graphics.Canvas(page).apply { drawColor(0xFFF1E9D6.toInt()); drawText("Rental agreement", 40f, 60f, ink); for (i in 0 until 20) drawRect(40f, 95f + i * 21, 370f - i % 4 * 50, 101f + i * 21, ink.apply { color = 0xFF8A8374.toInt() }) }; val m = android.graphics.Matrix(); m.setPolyToPoly(floatArrayOf(0f, 0f, 420f, 0f, 420f, 594f, 0f, 594f), 0, floatArrayOf(190f, 160f, 740f, 210f, 780f, 1010f, 130f, 960f), 0, 4); android.graphics.Canvas(out).drawBitmap(page, m, android.graphics.Paint(3)) }
    @Test fun settings() { show(); tap("Settings"); sees("Shape"); shot("settings"); tap("16:9"); assertEquals(Shape.Wide, model.options.shape); tap("Write the place into photos"); assertTrue(model.options.place); rule.onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp(bottom * .9f, 0f, 200); }; rule.waitForIdle(); shot("settings-2"); rule.onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp(bottom * .9f, 0f, 200); swipeUp(bottom * .9f, 0f, 200) }; rule.waitForIdle(); sees("about"); shot("settings-3"); tap("Camera"); shot("photo-wide") }
    @Test fun anotherApp() { model.asked = Asked(false, null); show(); gone("More"); shot("asked"); tap("Take a photo"); rule.waitUntil(5000) { model.proof != null }; rule.waitForIdle(); sees("Use this photo"); shot("proof"); tap("Use this photo"); assertEquals("use", calls.last()) }
    @Test fun trouble() { eye.trouble = "Another app is using the camera"; show(); sees("Another app"); shot("trouble") }
}
