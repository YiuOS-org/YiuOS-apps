package org.yiuos.music

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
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

/** Uses Music like a person would. The pictures in build/screens are for looking at. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(application = android.app.Application::class, qualifiers = "w360dp-h780dp-xhdpi")
class ScreensTest : Outside {
    @get:Rule val rule = createComposeRule(); private val done = mutableListOf<String>(); override var allowed by mutableStateOf(true)
    private fun one(id: Long, name: String, artist: String, album: String, ms: Long, track: Int, folder: String = "Music") = Song(id, name, artist, album, 2020 + (id % 6).toInt(), track, ms, folder, 100 - id, "content://m/$id", "$id.mp3")
    private val all = listOf(one(1, "Slow Sunday", "Marina Vale", "Slow Sunday", 222_000, 1), one(2, "Salt and Light", "The Harbour Line", "Harbour Lights", 245_000, 1), one(3, "Night Bus Home", "Orion Drive", "Last Bus", 198_000, 1), one(4, "Pine Road", "Elm & Ash", "Woodwork", 176_000, 1), one(5, "Warm Stones", "Marina Vale", "Slow Sunday", 271_000, 2), one(6, "Ferry Song", "The Harbour Line", "Harbour Lights", 207_000, 2), one(7, "Quiet Hills", "Elm & Ash", "Woodwork", 302_000, 2, "Downloads"), one(8, "Far Lamps", "Orion Drive", "Last Bus", 230_000, 2), one(9, "The long walk, part one", "A reader", "", 2_900_000, 0, "Books"))
    private val colors = listOf(0xFF7E5A8C to 0xFFF0905A, 0xFF0A3A6A to 0xFF2FA0B0, 0xFF1B1B4A to 0xFF7466C8, 0xFF9AC0A8 to 0xFF1F5A4A)
    private val shelf = FakeShelf(all).apply { words[1] = "[00:05]The kettle hums, the street is slow\n[00:35]A cat sits where the lemons grow\n[01:05]Nobody asks me where I’ve been\n[01:35]The door is wide, the light comes in\n[02:05]So let it be a slow Sunday"
        pictures = { s -> if (s.id == 9L) null else { val (a, b) = colors[((s.id - 1) % 4).toInt()]; val p = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888); Canvas(p).drawRect(0f, 0f, 300f, 300f, Paint().apply { shader = LinearGradient(0f, 0f, 60f, 300f, a.toInt(), b.toInt(), Shader.TileMode.CLAMP) }); p.asImageBitmap() } } }
    private val deck = FakeDeck(); private val kept = mutableMapOf<String, String>(); private val context: Context = RuntimeEnvironment.getApplication()
    private val m = MusicModel(CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, deck, shelf, { kept[it].orEmpty() }, { k, v -> kept[k] = v }, { 5_000_000L }); private val open = mutableStateOf<String?>(null)
    override fun allow() { allowed = true }; override fun tell(text: String) { done += "tell $text" }; override fun share(song: Song) { done += "share ${song.name}" }; override fun ringtone(song: Song) { done += "ring ${song.name}" }; override fun picture(done: (String?) -> Unit) = done("new.jpg"); override fun saveLists() { done += "save" }; override fun bringLists() { done += "bring" }; override fun bringWords() { done += "words" }

    private fun start(dark: Boolean = false, load: Boolean = true) { if (load) m.load(); rule.setContent { YiuTheme(dark) { MusicScreens(m, this, open) } }; rule.waitForIdle() }
    private fun shoot(name: String) { rule.waitForIdle(); val file = File("build/screens/$name.png"); file.parentFile!!.mkdirs(); file.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun see(text: String) = rule.onAllNodes(hasText(text, true) or hasContentDescription(text, true)).onFirst().assertExists(text)
    private fun gone(text: String) = rule.onAllNodes(hasText(text, true) or hasContentDescription(text, true)).assertCountEquals(0)
    private fun press(what: SemanticsMatcher) { rule.onAllNodes(what and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun tap(text: String) = press(hasText(text) or hasContentDescription(text)); private fun row(text: String) = press(hasText(text, true))
    private fun hold(text: String) { rule.onAllNodes(hasText(text, true) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)).onLast().performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle() }
    private fun down(text: String) { rule.onAllNodes(hasScrollToIndexAction()).onLast().performScrollToNode(hasText(text, true)); rule.waitForIdle() }
    private fun type(name: String, text: String) { rule.onAllNodes(hasSetTextAction() and (hasContentDescription(name) or hasText(name))).onLast().performTextReplacement(text); rule.waitForIdle() }
    private fun flip(text: String) { rule.onAllNodes(hasText(text, true) and isToggleable()).onLast().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }

    @Test fun songs() { start(); see("3:42"); shoot("m1-songs-quiet"); row("Slow Sunday"); assertTrue(deck.on); shoot("m1-songs"); tap("Name"); assertEquals(Order.Name, m.options.order); tap("Next song"); assertEquals(2L, m.now!!.id); tap("Pause"); assertFalse(deck.on); tap("Shuffle"); assertTrue(m.mixed); down("9 songs on this phone"); shoot("m1-end") }
    @Test fun player() { start(); row("Slow Sunday"); rule.runOnIdle { deck.at = 74_000; m.tick(100) }; row("Slow Sunday"); see("From Songs"); see("1:14"); see("-2:28"); shoot("m2-player"); tap("Favourite"); assertTrue(m.liked); tap("Words"); see("lemons grow"); shoot("m2-words"); row("lemons grow"); assertEquals(35_000L, deck.at); tap("Words"); tap("Shuffle"); assertTrue(m.mixed); tap("Repeat off"); tap("Repeat all"); assertEquals(Repeat.One, m.options.repeat); shoot("m2-on"); tap("Speed"); assertEquals(1.25f, deck.speed, 0f); tap("Next song"); assertNotEquals(1L, m.now!!.id); tap("Close the player"); gone("From Songs") }
    @Test fun noWords() { start(); row("Pine Road"); row("Pine Road"); tap("Words"); see("No words"); tap("Take them from a file"); assertEquals("words", done.last()) }
    @Test fun longSong() { start(); down("The long walk"); row("The long walk"); row("The long walk"); rule.runOnIdle { deck.at = 600_000; m.tick(1) }; shoot("m2-long"); tap("15 seconds on"); assertEquals(615_000L, deck.at); tap("15 seconds back"); assertEquals(600_000L, deck.at) }
    @Test fun nextUp() { start(); row("Slow Sunday"); row("Slow Sunday"); tap("Next up"); see("Playing now"); shoot("m3-next"); tap("Sooner: Night Bus Home"); assertEquals(3L, m.after[0].id); tap("Take out: Night Bus Home"); assertEquals(2L, m.after[0].id)
        rule.onAllNodes(hasText("Salt and Light", true) and hasClickAction()).onLast().performTouchInput { down(center); advanceEventTime(700); repeat(9) { moveBy(Offset(0f, 34f)) }; up() }; rule.waitForIdle(); assertEquals("it was held and moved", listOf(4L, 5L, 2L), m.after.take(3).map { it.id })
        tap("Save as a list"); type("Name", "Evening"); tap("Save"); assertEquals(8, m.inList("Evening").size) }
    @Test fun sleep() { start(); row("Slow Sunday"); tap("Sleep timer"); see("30 min"); shoot("m4-sleep"); tap("45"); assertEquals(45, m.options.nap); flip("Finish the last song"); assertFalse(m.options.finish); tap("Start"); assertNotNull(m.nap); tap("Sleep timer, 45 min"); shoot("m4-sleep-on"); tap("Off"); assertNull(m.nap) }
    @Test fun albums() { start(); tap("Albums"); shoot("m5-albums"); row("Harbour Lights"); see("8 minutes"); shoot("m5-album"); row("Ferry Song"); assertEquals(6L, m.now!!.id); assertEquals("Harbour Lights", m.from); assertEquals("only this album", 2, deck.songs.size); down("Change the names"); row("Change the names"); shoot("m5-names"); type("Album", "Harbour"); tap("Choose a picture"); tap("Save"); see("Harbour"); assertEquals("new.jpg", m.now!!.picture) }
    @Test fun ringtoneOfAnAlbum() { start(); tap("Albums"); row("Harbour Lights"); down("ringtone"); row("ringtone"); row("Salt and Light"); assertEquals("ring Salt and Light", done.last()) }
    @Test fun lists() { start(); row("Slow Sunday"); m.like(all[0]); tap("Lists"); see("Favourites"); tap("New list"); type("Name", "On the ferry"); tap("Make the list"); see("Nothing here yet"); tap("Add songs"); shoot("m6-add"); row("Ferry Song"); row("Warm Stones"); tap("Add 2 songs"); assertEquals(listOf(6L, 5L), m.inList("On the ferry").map { it.id }); shoot("m6-list"); tap("Take out: Ferry Song"); assertEquals(1, m.inList("On the ferry").size); tap("Lists"); shoot("m6-lists"); down("Bring lists in"); row("Save lists"); row("Bring lists in"); assertEquals(listOf("save", "bring"), done.takeLast(2))
        down("On the ferry"); row("On the ferry"); tap("More"); row("Change the name"); type("Name", "Boat"); tap("Save"); see("Boat"); tap("More"); row("Delete the list"); assertTrue(m.book.lists.isEmpty()); tap("Undo"); assertEquals(1, m.book.lists.size) }
    @Test fun holdASong() { start(); row("Slow Sunday"); hold("Pine Road"); shoot("m7-hold"); row("Play next"); assertEquals(4L, m.after[0].id); hold("Pine Road"); row("Add to a list"); tap("New list"); type("Name", "Trees"); tap("Make the list"); assertEquals(1, m.inList("Trees").size); hold("Warm Stones"); row("Add to a list"); shoot("m7-lists"); row("Trees"); assertEquals(2, m.inList("Trees").size); hold("Pine Road"); row("Share"); assertEquals("share Pine Road", done.last()); hold("Pine Road"); row("Go to the album"); see("Woodwork"); see("Quiet Hills") }
    @Test fun search() { start(); tap("Search"); see("Artists"); shoot("m8-search"); type("Song, artist, album or words", "harb"); see("Ferry Song"); gone("Pine Road"); type("harb", "lemons grow"); see("Slow Sunday"); shoot("m8-words"); type("lemons grow", "zzz"); see("Nothing with"); type("zzz", ""); row("Elm & Ash"); see("Quiet Hills"); shoot("m8-artist") }
    @Test fun sound() { start(); row("Slow Sunday"); row("Slow Sunday"); tap("Sound"); shoot("m9-sound"); tap("Bass"); assertEquals(7, m.options.bands[0]); rule.onAllNodes(hasContentDescription("Air")).onLast().performSemanticsAction(SemanticsActions.SetProgress) { it(-4f) }; rule.waitForIdle(); assertEquals(-4, m.options.bands[4]); see("Yours"); shoot("m9-own"); down("Fade between"); flip("Fade between"); assertTrue(m.options.fade) }
    @Test fun settings() { start(); tap("Settings"); shoot("m10-settings"); flip("Go on when earphones"); assertTrue(m.options.goIn); tap("30 s"); assertEquals(30, m.options.jump); tap("Favourite"); assertEquals(Press.Favourite, m.options.twice); down("no internet"); shoot("m10-end"); row("Folders to look in"); shoot("m10-folders"); flip("Books"); assertEquals(setOf("Books"), m.options.without); assertEquals(8, m.songs.size) }
    @Test fun firstTime() { allowed = false; start(load = false); see("Your songs"); shoot("m0-welcome"); tap("Allow"); assertTrue(allowed) }
    @Test fun noSongs() { shelf.all = emptyList(); start(); see("No songs yet"); shoot("m0-empty"); tap("Albums"); see("No albums yet") }
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun fitsTheXperia() { start(true); row("Slow Sunday"); rule.runOnIdle { deck.at = 74_000; m.tick(100) }; shoot("x-songs"); row("Slow Sunday"); shoot("x-player"); for (name in listOf("Words", "Speed", "Sound", "Sleep", "Next up")) rule.onAllNodes(hasContentDescription(name) or hasText(name)).onLast().assertIsDisplayed(); tap("Words"); shoot("x-words"); tap("Sleep"); shoot("x-sleep"); rule.onAllNodes(hasText("Start")).onLast().assertIsDisplayed() }
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.5f) fun largeLetters() { start(); down("The long walk"); row("The long walk"); row("The long walk"); shoot("x-large"); rule.onAllNodes(hasText("Next up")).onLast().assertIsDisplayed() }
    @Test fun openedByTheNotice() { start(); row("Slow Sunday"); open.value = "player"; rule.waitForIdle(); see("From Songs"); assertNull(open.value) }
    @Test fun noInternet() { val asked = context.packageManager.getPackageInfo("org.yiuos.music", PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty(); assertTrue(asked.toString(), asked.none { it.contains("INTERNET") || it.contains("NETWORK") }) }
}
