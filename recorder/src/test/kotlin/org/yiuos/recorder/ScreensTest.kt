package org.yiuos.recorder

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.yiuos.shared.YiuTheme
import java.io.File
import java.nio.file.Files
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.sin

/** Uses Recorder like a person would. The pictures in build/screens are for looking at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, qualifiers = "w360dp-h780dp-xhdpi")
class ScreensTest : Outside {
    @get:Rule val rule = createComposeRule()
    private val context: Context = RuntimeEnvironment.getApplication(); private val now = ZonedDateTime.parse("2026-12-27T09:41+02:00[Europe/Athens]"); private fun at(time: String) = ZonedDateTime.parse("2026-12-$time:00+02:00").toInstant().toEpochMilli()
    private val folder = Files.createTempDirectory("recorder").toFile(); private val studio = FakeStudio(); private val done = ArrayList<String>(); private val asked = mutableStateOf<String?>(null)
    private val shelf = Shelf(folder).apply {
        save(listOf(
            Tape("a", "Physics lecture 9", at("27T08:15"), 2_900_000, "School", listOf(Mark(312_000, "Formula for the test"), Mark(1_204_000, "Homework, page 88"), Mark(2_310_000, "Ask about this")), words = listOf(Line(1000, 6000, "Καλημέρα σε όλους, σήμερα θα μιλήσουμε για το φως."), Line(6000, 11_000, "Το φως είναι κύμα και σωματίδιο μαζί.")), language = "el"),
            Tape("b", "Idea for the store", at("26T22:04"), 41_000, "Ideas"), Tape("c", "Interview with the baker", at("24T11:30"), 1_567_000, "School", listOf(Mark(5000, "Mark 1"))), Tape("d", "Guitar, second try", at("21T19:12"), 195_000, "Music", kind = "wav"), Tape("e", "Shopping, quick", at("20T17:50"), 12_000, "Ideas"),
            Tape("f", "Pocket, by mistake", at("09T17:50"), 708_000, binned = at("09T18:00")), Tape("g", "Test", at("01T17:50"), 4000, binned = at("01T18:00"))))
        for (id in listOf("a", "b", "c", "d", "e")) levels(id, ByteArray(if (id == "a") 29_000 else 400) { if (it % 900 > 780) 12 else (38 + 40 * abs(sin(it * .013) * sin(it * .0041 + 1))).toInt().toByte() })
    }
    private val model = RecorderModel(shelf, Options(context.getSharedPreferences("screens", 0).apply { edit().clear().commit() }), studio, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, folder, { now }, { java.time.Instant.ofEpochMilli(it).atZone(now.zone).let { t -> "%d:%02d".format(t.hour, t.minute) } }, { done += "say $it" }) { }

    override fun record() { model.start(); asked.value = "record" }
    override fun copy(text: String) { done += "copy $text" }; override fun shareText(text: String) { done += "text $text" }; override fun share(id: String, from: Long, quality: Quality?, marks: Boolean) { done += "share $id $from $quality $marks" }
    override fun saveAll() { done += "save all" }; override fun bring() { done += "bring" }; override var better by mutableStateOf(false); override fun getBetter() { done += "get" }; override fun pickBetter() { better = true }; override fun dropBetter() { better = false }; override fun voices() { done += "voices" }; override fun store() { done += "store" }

    private fun start(dark: Boolean = false) { rule.setContent { YiuTheme(dark) { RecorderScreens(model, this, asked) } }; rule.waitForIdle() }
    private fun shoot(name: String) { rule.waitForIdle(); val file = File("build/screens/$name.png"); file.parentFile!!.mkdirs(); file.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun see(text: String) = rule.onAllNodes(hasText(text, true) or hasContentDescription(text, true)).onFirst().assertExists()
    private fun tap(text: String) { rule.onAllNodes((hasText(text) or hasContentDescription(text)) and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun row(text: String) { rule.onAllNodes(hasText(text, true) and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun flip(text: String) { rule.onAllNodes(hasText(text, true) and isToggleable()).onFirst().performClick(); rule.waitForIdle() }
    private fun down(text: String) { rule.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(hasText(text, true)); rule.waitForIdle() }
    private fun gone(text: String) = rule.onAllNodes(hasText(text, true)).assertCountEquals(0)
    private fun ask(what: String) { asked.value = what; rule.waitForIdle() }
    private fun talk(ms: Long) { for (at in 100..ms step 100) studio.listener!!.heard(at, (30 + 50 * abs(sin(at * .0031))).toInt(), 1, 180_000); rule.waitForIdle() }

    @Test fun showsAndFinds() {
        start(); see("Today, 8:15"); shoot("r1-list"); tap("Ideas"); gone("Physics"); see("Shopping, quick"); tap("All")
        rule.onNode(hasSetTextAction()).performTextInput("σωματίδιο"); rule.waitForIdle(); see("Physics lecture 9"); gone("Idea for the store")
    }
    @Test fun recordsMarksAndNames() {
        start(); tap("Record"); talk(754_000); tap("Mark this moment"); shoot("r2-record"); see("Mark 1"); tap("Pause"); assertTrue(studio.mic.paused); see("Paused"); tap("Go on"); row("Skips silence"); assertFalse(studio.mic.skip)
        tap("Keep recording and close"); see("Recording 12:34"); row("Recording 12:34"); tap("Stop and save"); rule.mainClock.advanceTimeBy(1000); see("3 minutes of silence left out"); rule.onAllNodes(hasText("School") and hasClickAction()).onLast().performClick(); see("Interview"); shoot("r3-saved")
        rule.onAllNodes(hasSetTextAction() and hasContentDescription("Name")).onFirst().performTextReplacement("Physics lecture 10"); tap("Done"); assertEquals("School", model.shown().first { it.name == "Physics lecture 10" }.group)
    }
    @Test fun plays() {
        start(); tap("Play Physics lecture 9"); see("16 minutes shorter"); shoot("r4-play"); assertFalse(studio.machine.on); tap("Play"); assertTrue(studio.machine.on); tap("10 seconds on"); assertEquals(10_000L, studio.machine.at); tap("Speed"); assertEquals(1.5f, studio.machine.rate)
        row("Homework, page 88"); assertEquals(1_204_000L, studio.machine.at); tap("Mark this moment"); assertEquals("a moment has one mark", 3, model.find("a")!!.marks.size); tap("Change Homework, page 88"); rule.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Homework"); tap("Save"); assertEquals("Homework", model.find("a")!!.marks[1].name)
        down("Louder"); flip("Louder"); assertTrue(studio.machine.louder); down("σωματίδιο"); shoot("r4-words"); row("σωματίδιο"); assertEquals(6000L, studio.machine.at)
        down("Read aloud"); tap("Copy"); assertTrue(done.last().startsWith("copy Καλημέρα")); tap("Read aloud"); assertTrue(studio.done.last().contains("el-1")); assertFalse("not both at once", studio.machine.on)
    }
    @Test fun writesDown() { start(); tap("Play Idea for the store"); down("Write it down"); shoot("r5-hear"); tap("Greek"); tap("Write it down"); assertTrue("hear el" in studio.done); down("Light is a wave."); see("The phone can mishear") }
    @Test fun cuts() {
        start(); tap("Play Physics lecture 9"); tap("Cut"); shoot("r6-cut"); see("New length"); tap("Listen"); assertTrue(studio.machine.on); studio.machine.at = 1_940_000; model.tick(); rule.waitForIdle(); assertFalse("it stops at the end of the part", studio.machine.on)
        tap("Take it out"); tap("Save a copy"); assertEquals("make [0..290000, 1933400..2900000] copy m4a", studio.done.last()); see("Physics lecture 9, cut")
    }
    @Test fun choosesMany() {
        start(); row("Idea for the store"); tap("Choose Shopping, quick"); see("2 chosen"); shoot("r7-choose"); tap("Join"); see("joined"); row("Idea for the store"); tap("Rename"); rule.onAllNodes(hasSetTextAction() and hasContentDescription("Name")).onFirst().performTextReplacement("New idea"); tap("Save"); see("New idea")
        row("New idea"); tap("Group"); tap("New group"); rule.onAllNodes(hasSetTextAction() and hasContentDescription("Name of the group")).onFirst().performTextInput("Work"); tap("Add"); tap("Done"); assertEquals("Work", model.find("b")!!.group)
        row("New idea"); tap("Delete"); gone("New idea"); tap("Undo"); see("New idea")
    }
    @Test fun shares() { start(); tap("Play Physics lecture 9"); tap("Share"); rule.mainClock.advanceTimeBy(1000); tap("Small"); tap("From the last mark"); see("M4A, 3 MB"); shoot("r8-share"); tap("Choose an app"); assertEquals("share a 2310000 Small true", done.last()) }
    @Test fun emptiesTheBin() { start(); tap("Bin"); see("13 days left"); shoot("r9-bin"); row("Test"); assertEquals(6, model.shown().size); tap("Empty the bin"); see("Pocket"); tap("Really delete 1?"); see("The bin is empty"); assertNull(model.find("f")) }
    @Test fun setsUp() {
        start(true); tap("Settings"); shoot("r10-settings"); tap("Best"); assertEquals(Quality.Best, model.options.quality); tap("3 hours"); assertEquals(3, model.options.stop); row("Understand better"); shoot("r10-better"); tap("Get the file"); assertEquals("get", done.last()); tap("Choose the file"); see("On. Tap to go back"); row("Save all"); assertEquals("save all", done.last())
    }
    @Test fun saysAText() {
        start(); tap("Say a text"); rule.onNode(hasSetTextAction()).performTextInput("Good morning everyone"); row("Voice"); tap("English (United Kingdom)"); shoot("r11-say"); tap("Listen"); assertEquals("say Good morning everyone en-1 1.0", studio.done.last()); tap("Save as a recording"); assertEquals("Good morning everyone", model.tapes.last().name)
    }
    @Test fun saysWhenThereIsNoVoice() { studio.speaker.all = emptyList(); start(); ask("say\nHello"); see("There is no voice"); shoot("r11-none"); tap("Open the Store"); assertEquals("store", done.last()) }
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun fitsTheXperia() { start(true); tap("Record"); talk(754_000); tap("Mark this moment"); studio.listener!!.heard(760_000, 60, 1, 0); tap("Mark this moment"); shoot("r12-xperia"); for (name in listOf("Pause", "Stop and save", "Mark this moment")) rule.onNodeWithContentDescription(name).assertIsDisplayed() }

    @Test @Config(application = android.app.Application::class) fun hasNoInternet() { val all = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty(); assertFalse(all.any { it == "android.permission.INTERNET" || it == "android.permission.ACCESS_NETWORK_STATE" }) }
}
