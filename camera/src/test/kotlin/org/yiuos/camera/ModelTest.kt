package org.yiuos.camera

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ModelTest {
    @get:Rule val folder = TemporaryFolder()
    private val clock = TestCoroutineScheduler(); private val scope = TestScope(UnconfinedTestDispatcher(clock)); private val eye = FakeEye(); private val keep = FakeKeep(); private var kept = ""; private var mask = FloatArray(256 * 256) { if (it % 256 in 90..165) 1f else 0f }
    private fun make() = CameraModel(scope, folder.root, eye, keep, { kept }, { kept = it }, { mask }, UnconfinedTestDispatcher(clock))
    private val model by lazy { make().also { it.start() } }
    private fun pass(ms: Long) { clock.advanceTimeBy(ms); clock.runCurrent() }
    private fun press() { model.press(); clock.runCurrent() }
    private fun exif(k: FakeKeep.Kept) = ExifInterface(k.bytes.inputStream())

    @Test fun aPlainPhotoIsNotTouched() { press(); val one = keep.all.single(); val raw = java.io.ByteArrayOutputStream().also { eye.picture.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray(); assertArrayEquals(raw, one.bytes); assertTrue(one.name, Regex("IMG_\\d{8}_\\d{6}\\.jpg").matches(one.name)); assertEquals(1, model.taken); assertEquals("link 1", model.last); assertTrue("nothing is left behind", File(folder.root, "new").listFiles().orEmpty().isEmpty()) }
    @Test fun twoInOneSecondHaveTwoNames() { press(); press(); assertEquals(2, keep.all.map { it.name }.distinct().size) }
    @Test fun squareIsSquare() { model.set(model.options.copy(shape = Shape.Square)); press(); keep.all.single().picture.let { assertEquals(600 to 600, it.width to it.height) } }
    @Test fun fullIsLikeTheScreen() { model.set(model.options.copy(shape = Shape.Full)); model.screen = 360 / 780f; press(); keep.all.single().picture.let { assertEquals(369, it.width); assertEquals(800, it.height) } }
    @Test fun filtersAreOnThePhoto() { model.look = Looks["Black"]; press(); val p = keep.all.single().picture.getPixel(300, 100); assertTrue(kotlin.math.abs(Color.red(p) - Color.blue(p)) < 8) }
    @Test fun selfiesAreMirroredOnlyIfWanted() { eye.picture = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.BLACK); for (y in 0 until 100) for (x in 0 until 50) it.setPixel(x, y, Color.WHITE) }; model.flip(); press(); assertTrue(Color.red(keep.all.last().picture.getPixel(10, 50)) > 200); model.set(model.options.copy(mirror = true)); press(); assertTrue(Color.red(keep.all.last().picture.getPixel(10, 50)) < 50); model.flip(); press(); assertTrue(Color.red(keep.all.last().picture.getPixel(10, 50)) > 200) }
    @Test fun thePlaceIsWrittenOnlyIfWanted() { model.where = { 37.1 to 25.4 }; press(); assertNull(exif(keep.all[0]).latLong); model.set(model.options.copy(place = true)); press(); assertEquals(37.1, exif(keep.all[1]).latLong!![0], .001); model.look = Looks["Warm"]; press(); assertEquals(25.4, exif(keep.all[2]).latLong!![1], .001) }
    @Test fun theTimerCountsAndStops() { model.nextWait(); assertEquals(3, model.wait); press(); assertEquals(3, model.left); pass(2100); assertEquals(1, model.left); assertTrue(keep.all.isEmpty()); pass(1000); assertEquals(1, keep.all.size); press(); pass(500); press(); assertEquals(0, model.left); pass(5000); assertEquals(1, keep.all.size) }
    @Test fun nightTakesSeveral() { model.pick(Way.Night); press(); assertEquals(6, eye.calls.count { it == "shoot" }); assertEquals(1, keep.all.size); assertTrue(exif(keep.all[0]).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)!!.length == 19) }
    @Test fun nightKeepsOneWhenTheOthersFail() { model.pick(Way.Night); var n = 0; val real = eye; val some = object : Eye by real { override suspend fun shoot(into: File, raw: File?): Boolean { return if (n++ == 0) real.shoot(into, raw) else false } }; val other = CameraModel(scope, folder.newFolder(), some, keep, { "" }, { }, { mask }, UnconfinedTestDispatcher(clock)); other.start(); other.pick(Way.Night); other.press(); clock.runCurrent(); assertEquals(1, keep.all.size) }
    @Test fun portraitIsSoftAround() { model.pick(Way.Portrait); press(); assertEquals(1, keep.all.size); assertNull(model.say) }
    @Test fun portraitWithoutAPersonTells() { mask = FloatArray(256 * 256); model.pick(Way.Portrait); press(); assertEquals(1, keep.all.size); assertTrue(model.say!!, "Nobody" in model.say!!) }
    @Test fun aFullPhoneTells() { keep.full = true; press(); assertTrue(keep.all.isEmpty()); assertTrue(model.say!!, "full" in model.say!!); keep.full = false; assertEquals("the photo is kept until there is room", 1, File(folder.root, "new").listFiles()!!.size); val next = make(); next.start(); clock.runCurrent(); assertEquals(1, keep.all.size) }
    @Test fun aCameraThatFailsTells() { eye.works = false; press(); assertTrue(keep.all.isEmpty()); assertNotNull(model.say); assertFalse(model.taking) }
    @Test fun theOriginalIsSavedToo() { model.set(model.options.copy(raw = true)); press(); assertEquals(listOf("image/jpeg", "image/x-adobe-dng"), keep.all.map { it.kind }); assertEquals(1, keep.all.map { it.name.substringBefore('.') }.distinct().size) }
    @Test fun savesOnTheCard() { model.set(model.options.copy(card = true)); press(); assertTrue(keep.all[0].card); keep.card = false; press(); assertFalse("the card is gone", keep.all[1].card) }

    @Test fun records() { model.sound = true; model.pick(Way.Video); press(); assertNotNull(model.tape); model.hold(); assertTrue(model.held); model.hold(); assertEquals(listOf("record true null", "pause", "resume"), eye.calls.takeLast(3)); model.photo(); clock.runCurrent(); assertEquals(1, keep.all.size); press(); assertNull(model.tape); assertEquals("film", model.last); assertEquals(2, model.taken) }
    @Test fun leavingStopsAVideo() { model.pick(Way.Video); press(); model.stop(); assertNull(model.tape); assertTrue("stop" in eye.calls) }
    @Test fun aVideoThatEndsByItselfTells() { model.pick(Way.Video); press(); eye.taped!!("film", "The phone is full"); assertNull(model.tape); assertEquals("The phone is full", model.say) }
    @Test fun flashIsALightInVideos() { model.nextFlash(); assertEquals("flash 1", eye.calls.last()); model.pick(Way.Video); model.nextFlash(); assertEquals("torch true", eye.calls.last()); model.nextFlash(); assertEquals("torch false", eye.calls.last()) }
    @Test fun lapse() { model.pick(Way.Lapse); press(); repeat(60) { eye.sees(view(64, 48)) }; clock.runCurrent(); assertEquals(60, model.frames); press(); assertEquals("video/mp4", keep.all.single().kind); assertEquals(1, model.taken) }
    @Test fun aLapseOfNothingTells() { model.pick(Way.Lapse); press(); press(); assertTrue(keep.all.isEmpty()); assertNotNull(model.say) }

    @Test fun document() {
        model.pick(Way.Document); press(); assertEquals(1, model.pages.size); assertEquals(0, model.page); assertTrue(keep.all.isEmpty()); model.change(model.pages[0].copy(look = Pages.Look.Grey, turn = 1)); model.nextPage(); assertNull(model.page); press(); assertEquals(2, model.pages.size); assertEquals(1, model.page)
        model.savePages(); clock.runCurrent(); val pdf = keep.all.single(); assertTrue(pdf.name, pdf.name.endsWith(".pdf")); assertTrue(String(pdf.bytes, Charsets.ISO_8859_1).contains("/Count 2")); assertTrue(model.pages.isEmpty()); assertNull(model.page)
    }
    @Test fun aPageCanGo() { model.pick(Way.Document); press(); model.dropPage(); assertTrue(model.pages.isEmpty()); assertNull(model.page) }
    @Test fun panorama() { model.pick(Way.Panorama); press(); assertTrue(model.sweeping); eye.sees(view(60, 80)); press(); assertFalse(model.sweeping); assertTrue(model.say!!, "Turn" in model.say!!); assertTrue(keep.all.isEmpty()) }

    private fun code(text: String): Bitmap { val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 240, 240); return Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE); for (y in 0 until 240) for (x in 0 until 240) if (m[x, y]) it.setPixel(x + 120, y + 200, Color.BLACK) } }
    @Test fun seesACodeWhileTakingPhotos() { model; eye.sees(code("https://example.org")); clock.runCurrent(); assertEquals("example.org", model.code!!.title); assertFalse(model.reading); pass(5000); assertNull("gone when it is not there any more", model.code); model.set(model.options.copy(codes = false)); eye.sees(code("https://example.org")); assertNull(model.code) }
    @Test fun readingStaysUntilClosed() { model.pick(Way.Code); eye.sees(code("https://example.org")); clock.runCurrent(); assertTrue(model.reading); pass(9000); assertNotNull(model.code); eye.sees(code("https://other.example")); assertEquals("example.org", model.code!!.title); model.closeCode(); assertNull(model.code) }

    @Test fun startsWithPhotoOrTheLastWay() { model.pick(Way.Video); assertEquals(Way.Photo, make().way); model.set(model.options.copy(remember = true)); model.pick(Way.Night); assertEquals(Way.Night, make().way) }
    @Test fun aWayOnTheFirstScreen() { assertEquals(listOf(Way.Night, Way.Portrait, Way.Photo, Way.Video), model.ways); model.first(Way.Document); assertTrue(Way.Document in model.ways); model.first(Way.Document); assertFalse(Way.Document in model.ways) }
    @Test fun volumeButtons() { model.key(true); clock.runCurrent(); assertEquals(1, keep.all.size); model.set(model.options.copy(keys = Keys.Zoom)); model.key(true); assertTrue(model.zoom > 1f); model.set(model.options.copy(keys = Keys.Sound)); assertFalse(model.key(true)) }
    @Test fun aLockedPhoneShowsNothingFromBefore() { press(); model.stop(); model.secret = true; model.start(); assertNull(model.shown); assertNotNull(model.last); press(); assertNotNull(model.shown) }
    @Test fun zoomStaysInItsRoom() { model.zoom(100f); assertEquals(8f, model.zoom); model.zoom(.1f); assertEquals(.6f, model.zoom); assertEquals(listOf(.6f, 1f, 2f, 5f), model.zooms); eye.can = eye.can.copy(zoom = 1f..4f); assertEquals(listOf(1f, 2f), model.zooms) }
    @Test fun byHand() { model.pick(Way.Pro); model.hand(Hand(iso = 400)); assertEquals("hand ${Hand(iso = 400)}", eye.calls.last()); model.pick(Way.Photo); assertEquals(Hand(), model.hand) }
    @Test fun anotherAppAsksForAPhoto() { model.asked = Asked(false, null); press(); assertTrue(keep.all.isEmpty()); assertNotNull(model.proof); model.again(); assertNull(model.proof); press(); assertTrue(model.proof!!.exists()) }
    @After fun end() { scope.cancel() }
}
