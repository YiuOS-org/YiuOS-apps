package org.yiuos.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.yiuos.shared.AppIcons
import org.yiuos.shared.YiuTheme
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneOffset

class FakeDevice(private val context: Context) : Device {
    val done = ArrayList<String>()
    var there = AppIcons.entries.map { it.name } + listOf("Aurora", "Maps", "Radio")
    var people = true
    var held: List<Entry>? = emptyList(); val let = ArrayList<Set<String>>()
    override fun pins() = held
    override fun keepPins(ids: Set<String>) { let += ids }
    override fun apps() = there.map { Entry(it, it, "pkg.$it") }
    override fun usual(apps: List<Entry>) = AppIcons.entries.associate { it.name to it.name }
    override fun icon(id: String): ImageBitmap = (AppIcons.entries.find { it.name == id }?.let {
        if (it == AppIcons.Calendar) AndroidDevice.calendar(context, 7) else BitmapFactory.decodeResource(context.resources, it.picture)
    } ?: Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF6047DC.toInt()) }).asImageBitmap()
    override fun open(id: String, area: androidx.compose.ui.geometry.Rect?, how: android.os.Bundle?) { done += "open $id" }
    override fun details(id: String) { done += "details $id" }
    override fun shortcuts(id: String) = if (id == "Notes") listOf(Shortcut("New note") { done += "new note" }, Shortcut("New checklist") {}) else emptyList()
    override val seesPeople get() = people
    override fun people(words: String) = if (people && "eleni".startsWith(words)) listOf(Person("Eleni", "690 000 0000")) else emptyList()
    override fun call(number: String) { done += "call $number" }
    override fun write(number: String) { done += "write $number" }
    override val seesCalendar = true
    override fun nextMeeting(now: Long) = Meeting("Dinner with Eleni", now + 10 * 3_600_000, false, 1)
    override fun openCalendar(meeting: Meeting?) { done += "calendar" }
    override fun power() = Power(80, true, null)
    override fun openSetting(action: String) { done += action }
    override fun web(words: String) { done += "web $words" }
    override fun paleWallpaper() = false
    override fun setWallpaper(picture: Int) { done += "wallpaper" }
    override val isHome = false
    override val showsBadges = false
}

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class ScreensTest : Outside {
    @get:Rule val rule = createComposeRule()
    private val context: Context = RuntimeEnvironment.getApplication()
    private val device = FakeDevice(context)
    private val file = File.createTempFile("layout", ".json").apply { delete() }
    private val model = HomeModel(device, file, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
    private val stage = Stage(model, this)
    private val asked = ArrayList<String>()
    private var keyboard by mutableStateOf(0.dp)

    override fun offers() = listOf(Offer("pkg.Music", "Music", "Player", "m/p", true, 2) { null })
    override fun add(offer: Offer, done: (Widget) -> Unit) = done(Widget(5, offer.kind, offer.wide, offer.rows))
    override fun forget(number: Int) { asked += "forget $number" }
    @Composable override fun Shown(widget: Widget, modifier: Modifier) = org.yiuos.shared.Label("Player here", modifier = modifier)
    override fun ask(permission: String) { asked += permission }
    override fun askForBadges() { asked += "badges" }
    override fun askToBeHome() { asked += "home" }
    override fun knows(widget: Widget) = widget.number == 5
    override fun lockScreen() = false
    override fun askToLock() { asked += "lock" }
    override fun panel(controls: Boolean) { asked += if (controls) "controls" else "notifications" }
    private var saved = ""
    override fun saveFile(name: String, text: String) { saved = text }
    override fun openFile(done: (String) -> Unit) = done(saved)
    override fun say(text: String) { asked += text }
    override fun unlock(done: () -> Unit) { asked += "unlock"; done() }

    @After fun clean() { file.delete(); for (end in listOf(".settings", ".counts", ".before")) File(file.path + end).delete(); Badges.counts.value = emptyMap() }

    private fun start(dark: Boolean = false, wallpaper: Int = R.drawable.wallpaper_dunes) {
        model.refresh()
        rule.setContent {
            YiuTheme(dark) {
                Box(Modifier.fillMaxSize().padding(bottom = keyboard)) {
                    Image(painterResource(wallpaper), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    HomeScreens(stage)
                }
            }
        }
        rule.waitForIdle()
    }

    private fun shoot(name: String) {
        repeat(3) { rule.waitForIdle(); Thread.sleep(60) } // icons are read in the background
        rule.waitForIdle()
        File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream()
            .use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun icon(name: String) = rule.onNode(hasContentDescription(name) and hasClickAction())
    private fun center(name: String) = icon(name).fetchSemanticsNode().boundsInRoot.let { Offset(it.center.x, it.top + 60f) }
    private fun hold(name: String) { val at = center(name); rule.onRoot().performTouchInput { down(at); advanceEventTime(700); move(); up() }; rule.waitForIdle() }
    private fun drag(name: String, to: Offset, look: String? = null) {
        val at = center(name)
        rule.onRoot().performTouchInput { down(at); advanceEventTime(700); move() }
        rule.onRoot().performTouchInput { moveTo(at + Offset(60f, 60f)); moveTo(to) }
        if (look != null) shoot(look)
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()
    }
    private fun first() = model.layout!!.pages[0].things.filter { it.item is AppItem || it.item is Folder }.sortedWith(compareBy({ (it.y * 100).toInt() }, { it.x })).map { it.item }.map { if (it is Folder) it.apps.joinToString("+") else it.id }
    private fun thing(id: String) = model.layout!!.thing(id)!!
    private fun set(job: (HomeSettings) -> HomeSettings) { rule.runOnIdle { model.set(job) }; rule.waitForIdle() }
    private fun holdEmpty() { rule.onRoot().performTouchInput { val at = Offset(center.x, 700f); down(at); advanceEventTime(700); move(); up() }; rule.waitForIdle() }
    /** The pages beside this one are there too, when they go round. */
    private fun seen(name: String) = rule.onAllNodes(hasContentDescription(name) and hasClickAction()).fetchSemanticsNodes().any { it.boundsInRoot.let { area -> area.width > 0 && area.left >= 0 && area.right <= 720 } }
    private fun view(view: View?) { rule.runOnIdle { model.view = view }; rule.waitForIdle() }
    private fun tap(text: String) { val node = rule.onNodeWithText(text); try { node.performScrollTo() } catch (_: AssertionError) { }; node.performClick(); rule.waitForIdle() }
    private fun touch(name: String, act: TouchInjectionScope.() -> Unit) { rule.onNodeWithContentDescription(name).performTouchInput(act); rule.waitForIdle() }

    @Test fun looksLikeTheDesign() {
        Badges.counts.value = mapOf("pkg.Messages" to 1)
        start()
        assertEquals(listOf("Gallery", "Files", "Store", "Themes", "Settings", "Calendar", "Notes", "Calculator+Clock+Recorder+Weather"), first())
        shoot("main")
        icon("Messages, 1 new").performClick()
        assertEquals(listOf("open Messages"), device.done)
        assertEquals("the other apps are only in the app drawer", 1, model.layout!!.pages.size)
        openDrawer()
        icon("Maps").assertExists()
    }

    @Test fun everyAppComesToHomeWhenWanted() {
        start()
        view(View.Settings)
        val row = rule.onNodeWithText("Every app on Home", substring = true)
        row.performScrollTo().assertIsOff().performClick()
        rule.waitForIdle()
        row.assertIsOn()
        view(null)
        rule.onRoot().performTouchInput { swipeLeft() }
        rule.waitForIdle()
        icon("Maps").assertIsDisplayed()
        shoot("page2")
        device.there += "Zebra"
        rule.runOnIdle { model.refresh() }
        assertTrue("new apps too", model.layout!!.holds("Zebra"))
        rule.runOnIdle { model.set { it.copy(everyApp = false) } }
        assertTrue("off leaves everything where it is", model.layout!!.holds("Maps"))
        device.there += "Zoo"
        rule.runOnIdle { model.refresh() }
        assertTrue("but new apps stay in the drawer", !model.layout!!.holds("Zoo") && "Zoo" in model.apps)
        assertEquals(HomeSettings(), HomeSettings.load(File(file.path + ".settings").readText()))
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun fitsTheXa1() {
        start(dark = true, R.drawable.wallpaper_aegean)
        shoot("xa1")
        for (name in listOf("Gallery", "Tools, folder", "Phone")) icon(name).assertIsDisplayed()
        assertEquals(8, first().size)
    }

    @Test @Config(fontScale = 1.6f) fun largeTextStillFits() {
        start()
        shoot("large")
        icon("Gallery").assertIsDisplayed()
    }

    @Test fun anIconStaysWhereItIsDropped() {
        start()
        val before = model.layout!!.pages[0].things.filter { it.id != "Gallery" }
        drag("Gallery", Offset(250f, 1090f), "drag")
        val area = icon("Gallery").fetchSemanticsNode().boundsInRoot
        assertEquals("the finger keeps its place on the icon", 250f, area.center.x, 16f)
        assertEquals(1090f, area.top + 60f, 16f)
        assertEquals("nothing else moves", before, model.layout!!.pages[0].things.filter { it.id != "Gallery" })
        assertEquals("nothing opened by accident", emptyList<String>(), device.done)
        assertEquals("the layout is saved", model.layout, Layout.load(file.readText()))
    }

    @Test fun inAGridItTakesAPlace() {
        start()
        set { it.copy(free = false) }
        val x = thing("Files").x
        drag("Gallery", Offset(center("Files").x + 14f, 1090f), "drag-grid")
        assertEquals("the column of Files", x, thing("Gallery").x, .001f)
    }

    @Test fun aLockedLayoutDoesNotMove() {
        start()
        set { it.copy(lock = true) }
        val before = model.layout
        drag("Gallery", Offset(250f, 1090f))
        assertEquals(before, model.layout)
        rule.runOnIdle { model.over = null }
        rule.waitForIdle()
        hold("Notes")
        rule.onNodeWithText("Remove from Home").assertDoesNotExist()
        rule.onNodeWithText("New note").assertExists()
    }

    @Test fun makesAFolderAndEmptiesIt() {
        start()
        set { it.copy(large = false) }
        drag("Files", center("Store"), "onto")
        assertTrue("Store+Files" in first())
        icon("Folder, folder").performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextReplacement("Things")
        shoot("folder")
        icon("Files").performClick()
        assertEquals(listOf("open Files"), device.done)
        rule.runOnIdle { stage.left() }
        rule.waitForIdle()
        assertEquals("Things", model.layout!!.pages[0].items.filterIsInstance<Folder>().first { "Store" in it.apps }.name)
        icon("Things, folder").performClick()
        rule.waitForIdle()
        drag("Files", Offset(360f, 1090f))
        assertTrue("${first()}", "Files" in first() && "Store" in first())
    }

    @Test fun oneTapOpensAnAppInALargeFolder() {
        start()
        rule.runOnIdle { model.change { it.remove("Gallery").remove("Files") } }
        val folder = model.layout!!.pages[0].items.filterIsInstance<Folder>().first().id
        rule.runOnIdle { model.change { it.enlarged(folder, model.room!!) } }
        rule.waitForIdle()
        assertTrue(model.layout!!.folder(folder)!!.large)
        shoot("large-folder")
        icon("Clock").performClick()
        assertEquals(listOf("open Clock"), device.done)
        set { it.copy(folderFull = true, folderColor = 2) }
        rule.runOnIdle { stage.left(); model.over = Over.InFolder(folder) }
        rule.waitForIdle()
        shoot("folder-full")
    }

    @Test fun aWidgetOnAWidgetMakesAStack() {
        start()
        val from = rule.onNodeWithText("Battery").fetchSemanticsNode().boundsInRoot.center
        val stack = model.layout!!.pages[0].widgets
        val room = model.room!!
        fun middle(id: String) = room.box(thing(id)).let { Offset((it.left + it.right), (it.top + it.bottom)) } + stage.pageArea.topLeft
        rule.onRoot().performTouchInput { down(from); advanceEventTime(700); move() }
        rule.onRoot().performTouchInput { moveTo(from + Offset(40f, 40f)); moveTo(from + middle("widget:-1") - middle("widget:-2")) }
        shoot("stacking")
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(listOf(-1, -2), model.layout!!.widget("widget:-1")!!.all.map { it.number })
        shoot("stack")
        assertEquals(2, stack.size)
        val at = middle("widget:-1")
        rule.onRoot().performTouchInput { down(at); advanceEventTime(700); move(); up() }
        rule.waitForIdle()
        rule.onNodeWithText("Take out of the stack").performClick()
        rule.waitForIdle()
        assertEquals(2, model.layout!!.pages.sumOf { it.widgets.size })
    }

    // Changing a page

    @Test fun changesOneThing() {
        start()
        view(View.Edit(0))
        rule.runOnIdle { model.edit(0) }
        rule.waitForIdle()
        shoot("edit-empty")
        touch("Move Gallery") { click() }
        assertEquals(listOf("Gallery"), model.picked)
        rule.onNodeWithContentDescription("Size").performTouchInput { click(percentOffset(.4f, .5f)) }
        rule.onNodeWithContentDescription("Turn").performTouchInput { click(percentOffset(.55f, .5f)) }
        rule.waitForIdle()
        shoot("edit")
        assertTrue("${thing("Gallery")}", thing("Gallery").size > 70 && thing("Gallery").turn in 5..40)
        tap("Hide name")
        assertTrue(!thing("Gallery").named)
        tap("Lock")
        val there = thing("Gallery")
        touch("Move Gallery") { swipe(center, center + Offset(0f, 200f)) }
        assertEquals("locked things stay", there, thing("Gallery"))
        tap("Unlock")
        touch("Move Gallery") { swipe(center, center + Offset(90f, 260f)) }
        assertTrue("moved", thing("Gallery").y > there.y + .1f)
        repeat(model.steps) { rule.onNodeWithContentDescription("Undo").performClick() }
        rule.waitForIdle()
        assertTrue("as before: ${thing("Gallery")}", thing("Gallery").let { it.size == 0 && it.turn == 0 && it.named })
        rule.onNodeWithText("Done").performClick()
        rule.waitForIdle()
        assertEquals(null, model.view)
    }

    @Test fun twoFingersSizeAndTurn() {
        start()
        rule.runOnIdle { model.edit(0) }
        rule.waitForIdle()
        touch("Move Gallery") { click() }
        touch("Move Gallery") { pinch(center - Offset(20f, 0f), center - Offset(60f, 30f), center + Offset(20f, 0f), center + Offset(60f, 30f)) }
        assertTrue("${thing("Gallery")}", thing("Gallery").size > 80 && thing("Gallery").turn > 10)
    }

    @Test fun movesSeveralThingsTogether() {
        start()
        rule.runOnIdle { model.edit(0) }
        rule.waitForIdle()
        touch("Move Gallery") { down(center); advanceEventTime(700); move(); up() }
        touch("Move Files") { down(center); advanceEventTime(700); move(); up() }
        assertEquals(listOf("Gallery", "Files"), model.picked)
        rule.onNodeWithText("2 things").assertExists()
        val old = thing("Gallery").y to thing("Files").y
        touch("Move Files") { swipe(center, center + Offset(0f, 300f)) }
        assertEquals("the same way", thing("Files").y - old.second, thing("Gallery").y - old.first, .002f)
        assertTrue(thing("Files").y > old.second + .1f)
        shoot("edit-two")
    }

    @Test fun putsStickersAndWordsOnHome() {
        start()
        rule.runOnIdle { model.edit(0) }
        rule.waitForIdle()
        tap("Sticker")
        shoot("stickers")
        rule.onNodeWithContentDescription("Leaf sticker").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Let go of it").performClick()
        tap("Words")
        rule.onNode(hasSetTextAction()).performTextInput("Good morning")
        rule.onNodeWithText("Add").performClick()
        rule.waitForIdle()
        shoot("edit-words")
        assertEquals(listOf("sticker", "words"), model.layout!!.pages[0].things.filter { it.loose }.map { it.id.substringBefore(":") })
        rule.onNodeWithText("Remove").performClick()
        rule.waitForIdle()
        assertEquals(1, model.layout!!.pages[0].things.count { it.loose })
        rule.onNodeWithText("Done").performClick()
        rule.waitForIdle()
        shoot("home-sticker")
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun changesAPageOnTheXa1() {
        start()
        rule.runOnIdle { model.edit(0) }
        rule.waitForIdle()
        shoot("edit-xa1-empty")
        val widget = model.layout!!.pages[0].widgets[0]
        rule.runOnIdle { model.picked = listOf(widget.id) }
        rule.waitForIdle()
        shoot("edit-xa1-widget")
        touch("Move Notes") { click() }
        shoot("edit-xa1-low")
        assertTrue("the panel covers nothing that is chosen", rule.onNodeWithContentDescription("Move Notes").fetchSemanticsNode().boundsInRoot.bottom < rule.onNodeWithContentDescription("Size").fetchSemanticsNode().boundsInRoot.top - 60)
        view(View.Pages)
        shoot("pages-xa1")
    }

    // Pages

    @Test fun showsAllPages() {
        start()
        holdEmpty()
        assertEquals(View.Pages, model.view)
        shoot("pages")
        rule.runOnIdle { model.change { it.addPage(1) } }
        rule.waitForIdle()
        rule.onRoot().performTouchInput { swipeLeft(startX = width * .8f, endX = width * .3f) }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Open Home on this page").performClick()
        rule.waitForIdle()
        assertEquals(1, model.layout!!.main)
        shoot("pages-second")
        rule.onNodeWithContentDescription("Remove this page").performClick()
        rule.waitForIdle()
        assertEquals("an empty page goes at once", 1, model.layout!!.pages.size)
        rule.runOnIdle { model.change { it.addPage(1) } }
        rule.waitForIdle()
        rule.onRoot().performTouchInput { swipeRight(startX = width * .2f, endX = width * .9f) }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Remove this page").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Remove this page?").assertExists()
        shoot("page-remove")
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        assertEquals(2, model.layout!!.pages.size)
        rule.onNodeWithText("Settings").performClick()
        rule.waitForIdle()
        assertEquals(View.Settings, model.view)
    }

    // Settings

    private fun allSettings(name: String) {
        for (view in listOf(View.Settings, View.Look, View.Dock, View.Drawer, View.Gestures, View.Sort, View.Secret)) { view(view); shoot("$name-$view") }
    }
    @Test fun settingsLight() { start(); allSettings("set") }
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun settingsOnTheXa1() { start(dark = true); allSettings("set-xa1") }
    @Test @Config(fontScale = 1.6f) fun settingsWithLargeText() { start(); allSettings("set-large") }

    @Test fun settingsChangeHome() {
        start()
        view(View.Look)
        rule.onNodeWithText("Round").performScrollTo().performClick()
        rule.onAllNodesWithText("5").onFirst().performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue("widgets do not grow into each other", !model.room!!.touch(thing("widget:-1"), thing("widget:-2")))
        assertEquals(Shape.Round to 5, model.settings.shape to model.settings.columns)
        view(View.Dock)
        rule.onNodeWithText("Glass").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Purple").performScrollTo().performClick()
        view(View.Settings)
        rule.onNodeWithText("Dot").performScrollTo().performClick()
        view(null)
        Badges.counts.value = mapOf("pkg.Messages" to 3)
        rule.waitForIdle()
        shoot("home-changed")
        icon("Messages, 3 new").assertExists()
        assertEquals(model.settings, HomeSettings.load(File(file.path + ".settings").readText()))
    }

    @Test fun withoutADrawerEveryAppIsOnHome() {
        start()
        view(View.Drawer)
        tap("Use the app drawer\nOff: every app is on Home".substringBefore("\n"))
        assertTrue(model.settings.everyApp && !model.settings.drawer && model.layout!!.holds("Maps"))
        view(null)
        openDrawer()
        assertEquals(Over.Searching, model.over)
    }

    @Test fun savesAndBringsHomeBack() {
        start()
        rule.runOnIdle { model.change { it.add(Widget(5, "m/p", true, 2), 0).add(Widget(6, "gone", true, 2), 0) } }
        val before = model.layout!!
        view(View.Settings)
        tap("Save this Home to a file")
        tap("Start again")
        rule.onAllNodesWithText("Start again").onLast().performClick()
        rule.waitForIdle()
        assertTrue(model.layout!!.widget("widget:5") == null)
        assertTrue("its widgets are kept for a day", model.widgets().containsAll(listOf(5, 6)))
        tap("Undo")
        assertEquals("only widgets that Android still has", listOf(-1, -2, 5), model.layout!!.pages.flatMap { it.widgets }.map { it.number })
        assertEquals(before.dock, model.layout!!.dock)
        saved = "{}"
        tap("Bring a Home back")
        assertEquals("This file is not a saved Home.", asked.last())
        assertTrue(model.layout!!.holds("Gallery"))
    }

    @Test fun hiddenAppsAreHidden() {
        start()
        view(View.Drawer)
        rule.onNodeWithText("Hidden apps").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("unlock", asked.last())
        rule.onNodeWithContentDescription("Hide Notes").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(!model.layout!!.holds("Notes"))
        view(null)
        openDrawer()
        icon("Maps").assertExists()
        icon("Notes").assertDoesNotExist()
        rule.runOnIdle { model.over = Over.Searching }
        rule.onNode(hasSetTextAction()).performTextInput("not")
        rule.waitForIdle()
        icon("Notes").assertDoesNotExist()
        rule.runOnIdle { model.refresh() }
        assertTrue("and stay so", !model.layout!!.holds("Notes"))
    }

    // Gestures

    @Test fun gesturesDoWhatIsChosen() {
        start()
        rule.onRoot().performTouchInput { swipeDown(startY = 900f, endY = 1100f) }
        rule.waitForIdle()
        assertEquals("notifications", asked.last())
        rule.onRoot().performTouchInput { for (i in 0..1) down(i, Offset(300f + i * 100, 1000f)); for (y in 1..6) { for (i in 0..1) updatePointerTo(i, Offset(300f + i * 100, 1000f + y * 25)); move() }; for (i in 0..1) up(i) }
        rule.waitForIdle()
        assertEquals("controls", asked.last())
        rule.onRoot().performTouchInput { doubleClick(Offset(360f, 1050f)) }
        rule.waitForIdle()
        assertEquals("Android has to allow it first", Over.AskLock, model.over)
        shoot("ask-lock")
        rule.onNodeWithText("No, thanks").performClick()
        rule.waitForIdle()
        rule.onRoot().performTouchInput { doubleClick(Offset(360f, 1050f)) }
        rule.waitForIdle()
        assertEquals("and does not ask again", null, model.over)
        view(View.Gestures)
        tap("Double tap")
        shoot("pick")
        tap("Open an app")
        rule.onNodeWithText("Aurora").performClick()
        rule.waitForIdle()
        view(null)
        rule.onRoot().performTouchInput { doubleClick(Offset(360f, 1050f)) }
        rule.waitForIdle()
        assertEquals("open Aurora", device.done.last())
    }

    @Test fun swipesUpOnAnIcon() {
        start()
        val at = center("Notes")
        rule.onRoot().performTouchInput { swipe(at, at - Offset(0f, 220f)) }
        rule.waitForIdle()
        assertEquals("the drawer opens from anywhere", Over.Drawer, model.over)
        rule.runOnIdle { model.over = null }
        set { it.copy(onIcon = OnIcon.Shortcuts) }
        rule.onRoot().performTouchInput { swipe(at, at - Offset(0f, 220f)) }
        rule.waitForIdle()
        assertTrue("${model.over}", model.over is Over.Menu)
        assertTrue("it is no tap", device.done.isEmpty())
        rule.runOnIdle { model.over = null }
        set { it.copy(onIcon = OnIcon.Widget) }
        device.there += "Music"
        rule.runOnIdle { model.refresh(); model.place("Music", Target.At(0, .5f, .9f)) }
        rule.waitForIdle()
        val music = center("Music")
        rule.onRoot().performTouchInput { swipe(music, music - Offset(0f, 220f)) }
        rule.waitForIdle()
        rule.onNodeWithText("Player here").assertExists()
        shoot("peek")
        assertTrue("Android must keep it", 5 in model.widgets())
    }

    @Test fun pagesGoRound() {
        start()
        rule.runOnIdle { model.place("Maps", Target.At(1, .5f, .5f)); model.set { it.copy(round = true) } }
        rule.waitForIdle()
        assertTrue(seen("Gallery"))
        rule.onRoot().performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertTrue(seen("Maps") && !seen("Gallery"))
        rule.onRoot().performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertTrue(seen("Gallery") && !seen("Maps"))
        for (turn in Turn.entries) { set { it.copy(page = turn) }; rule.onRoot().performTouchInput { down(center); moveBy(Offset(-40f, 0f)); moveBy(Offset(-260f, 0f)) }; shoot("turn-$turn"); rule.onRoot().performTouchInput { cancel() }; rule.waitForIdle() }
    }

    @Test @Config(qualifiers = "w780dp-h360dp-land-xhdpi") fun turnsSideways() {
        start()
        shoot("sideways")
        for (name in listOf("Gallery", "Notes", "Phone")) icon(name).assertIsDisplayed()
        val before = model.layout
        drag("Gallery", Offset(1000f, 300f))
        assertEquals("nothing moves while the phone is turned", before, model.layout)
    }

    @Test @Config(qualifiers = "w640dp-h360dp-land-xhdpi") fun turnsTheXa1Sideways() {
        start()
        shoot("sideways-xa1")
        val (one, two) = listOf("Dinner with Eleni", "Battery").map { rule.onNodeWithText(it).fetchSemanticsNode().boundsInRoot }
        assertTrue("$one is on the screen, beside $two", one.left > 20 && one.right < two.left)
        icon("Gallery").assertIsDisplayed()
    }

    @Test fun theDrawerHasOptions() {
        start()
        rule.runOnIdle { repeat(3) { model.opened("Radio") }; model.opened("Maps") }
        set { it.copy(sideways = true, drawerColumns = 5, seeThrough = true, colours = false) }
        openDrawer()
        shoot("drawer-sideways")
        rule.onAllNodes(hasContentDescription("Radio") and hasClickAction()).onFirst().assertIsDisplayed()
        rule.onNodeWithContentDescription("Blue apps").assertDoesNotExist()
        rule.runOnIdle { model.over = null }
        set { HomeSettings(order = Order.Most, drawerNames = false, drawerColumns = 6) }
        openDrawer()
        shoot("drawer-most")
        assertTrue(icon("Radio").fetchSemanticsNode().boundsInRoot.left < icon("Maps").fetchSemanticsNode().boundsInRoot.left)
    }

    @Test fun sortsTheDrawerByHand() {
        start()
        view(View.Drawer)
        rule.onNodeWithText("My own").performScrollTo().performClick()
        tap("Change my order")
        rule.onNodeWithContentDescription("Move Aurora").performTouchInput { down(center); moveBy(Offset(0f, 40f)); moveBy(Offset(0f, 124f)); moveBy(Offset(0f, 100f)); up() }
        rule.waitForIdle()
        assertTrue("${model.settings.own.take(4)}", model.settings.own.indexOf("Aurora") == 2)
    }

    @Test fun addsAppsToAFolder() {
        start()
        icon("Tools, folder").performClick()
        rule.onNodeWithText("Add app").performClick()
        rule.waitForIdle()
        shoot("add-apps")
        rule.onNodeWithText("Aurora").performClick()
        assertTrue("Calculator+Clock+Recorder+Weather+Aurora" in first())
    }

    @Test fun theHeldAppHasAMenu() {
        start()
        hold("Notes")
        shoot("menu")
        rule.onNodeWithText("New note").performClick()
        assertEquals(listOf("new note"), device.done)
        hold("Notes")
        rule.onNodeWithText("Remove from Home").performClick()
        rule.waitForIdle()
        assertTrue("Notes" !in first())
        rule.onNodeWithText("Search").performClick()
        rule.waitForIdle()
        icon("Notes").assertExists("search still finds it")
        hold("Phone")
        assertTrue("there is no menu in search", model.over !is Over.Menu)
    }

    private fun openDrawer() { rule.onRoot().performTouchInput { swipeUp(startY = height * .7f, endY = height * .3f) }; rule.waitForIdle() }
    private fun shows(vararg names: String) = names.forEach { icon(it).assertIsDisplayed() }

    @Test fun theDrawerSortsByColour() {
        start()
        openDrawer()
        rule.onNodeWithText("Apps").assertIsDisplayed()
        shows("Aurora", "Browser", "Calculator", "Weather")
        shoot("drawer")
        rule.onNodeWithContentDescription("Blue apps").performClick()
        shoot("drawer-blue")
        rule.onNodeWithText("4 apps").assertIsDisplayed()
        shows("Browser", "Documents", "Messages", "Weather")
        icon("Notes").assertDoesNotExist()
        rule.onNodeWithContentDescription("Orange apps").performClick()
        rule.onNodeWithText("1 app").assertIsDisplayed()
        rule.onNodeWithContentDescription("Orange apps").performClick() // again: all apps
        shows("Notes")
        rule.onNodeWithContentDescription("Red apps").performClick()
        rule.onNodeWithContentDescription("Show all apps").performClick()
        icon("Notes").performClick()
        assertEquals(listOf("open Notes"), device.done)
        assertEquals("the drawer stays until the app covers it", Over.Drawer, model.over)
        rule.runOnIdle { stage.left() }
        rule.waitForIdle()
        assertEquals("then it closes", null, model.over)
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun theDrawerOnTheXa1() { start(dark = true); openDrawer(); shoot("drawer-xa1") }

    @Test @Config(fontScale = 1.6f) fun theDrawerWithLargeText() { start(); openDrawer(); shoot("drawer-large"); rule.onNodeWithContentDescription("Purple apps").performClick(); shoot("drawer-large-purple") }

    @Test fun onlyColoursThatAreThere() {
        device.there = listOf("Phone", "Store")
        start()
        openDrawer()
        rule.onAllNodes(hasContentDescription(" apps", substring = true)).assertCountEquals(2)
        rule.onNodeWithContentDescription("Green apps").performClick()
        device.there = listOf("Store")
        rule.runOnIdle { model.refresh() }
        rule.waitForIdle()
        shows("Store") // the last green app is gone, so all apps are shown
    }

    @Test fun drawerAppsHaveAMenu() {
        start()
        openDrawer()
        hold("Notes")
        shoot("drawer-menu")
        rule.onNodeWithText("New note").assertIsDisplayed()
        rule.onNodeWithText("Remove from Home").performClick()
        rule.waitForIdle()
        assertTrue(!model.layout!!.holds("Notes"))
        assertEquals("back in the drawer", Over.Drawer, model.over)
        hold("Notes")
        rule.onNodeWithText("Add to Home").performClick()
        rule.waitForIdle()
        assertTrue(model.layout!!.holds("Notes"))
    }

    @Test fun dragsAnAppOutOfTheDrawer() {
        start()
        rule.runOnIdle { model.change { it.remove("Notes") } }
        val to = Offset(250f, 1090f)
        openDrawer()
        drag("Notes", to, "drawer-drag")
        assertEquals(null, model.over)
        assertEquals(1, model.layout!!.pages.sumOf { page -> page.items.count { it.id == "Notes" } })
        assertTrue("on the first page: ${first()}", "Notes" in first())
    }

    @Test fun theDrawerClosesDownwards() {
        start()
        openDrawer()
        rule.onRoot().performTouchInput { swipeDown(startY = height * .3f, endY = height * .7f) }
        rule.waitForIdle()
        assertEquals(null, model.over)
    }

    @Test fun aMenuCannotBeTappedTwice() {
        start()
        hold("Notes")
        val at = rule.onNodeWithText("New note").fetchSemanticsNode().boundsInRoot.center
        rule.mainClock.autoAdvance = false
        repeat(3) { rule.onRoot().performTouchInput { click(at) }; rule.mainClock.advanceTimeBy(32) }
        assertEquals(listOf("new note"), device.done)
        rule.mainClock.autoAdvance = true
    }

    @Test fun iconsGlideToTheirPlace() {
        start()
        val before = icon("Settings").fetchSemanticsNode().boundsInRoot.left
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { model.place("Settings", Target.At(0, .5f, .93f)); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        val steps = (1..6).map {
            rule.mainClock.advanceTimeBy(32)
            if (it == 4) shoot("glide")
            // Icons are drawn on the way, while their place for a finger is already the new one.
            stage.gliding("Settings")
        }
        assertTrue("on the way: $steps", steps.count { it > 0f && it < 1f } >= 3)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(0f, stage.gliding("Settings"))
        assertTrue("somewhere else", icon("Settings").fetchSemanticsNode().boundsInRoot.left != before)
    }

    @Test fun homeComesBackWhole() {
        start()
        openDrawer()
        icon("Notes").performClick()
        rule.runOnIdle { stage.left() }
        rule.waitForIdle()
        assertTrue("nothing stays half visible", !stage.arriving && !stage.quiet)
        icon("Settings").assertIsDisplayed()
        shoot("back-home")
    }

    @Test fun searches() {
        start()
        rule.onNodeWithText("Search").performClick()
        val field = rule.onNode(hasSetTextAction())
        field.performTextInput("ele")
        rule.waitUntil(3000) { rule.onAllNodesWithText("Eleni").fetchSemanticsNodes().isNotEmpty() }
        shoot("search")
        rule.onNodeWithContentDescription("Call Eleni").performClick()
        assertEquals(listOf("call 690 000 0000"), device.done)
        rule.onNodeWithText("Search").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("12*7")
        rule.onNodeWithText("= 84").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextReplacement("cal")
        rule.waitForIdle()
        shoot("search-cal")
        rule.onNode(hasSetTextAction()).performImeAction()
        assertEquals("open Calculator", device.done.last())
    }

    @Test fun theKeyboardMovesNoIcons() {
        start()
        val before = model.layout
        rule.onNodeWithText("Search").performClick()
        keyboard = 400.dp
        rule.waitForIdle()
        assertEquals(before, model.layout)
        keyboard = 0.dp
        rule.runOnIdle { model.over = null }
        rule.waitForIdle()
        assertEquals(before, model.layout)
    }

    @Test fun asksForContactsOnlyWhenWanted() {
        device.people = false
        start()
        rule.onNodeWithText("Search").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("ele")
        assertEquals(emptyList<String>(), asked)
        rule.onNodeWithText("Search your contacts too").performClick()
        assertEquals(listOf(android.Manifest.permission.READ_CONTACTS), asked)
        rule.onNodeWithText("Search the web").performClick()
        assertEquals(listOf("web ele"), device.done)
    }

    @Test fun asksBeforeAnotherAppAddsAWidget() {
        start()
        val offer = Offer("org.yiuos.notes", "Notes", "A note on Home", "n/w", true, 4) { null }
        rule.runOnIdle { model.over = Over.Offered(offer) }
        shoot("offered")
        rule.onNodeWithText("Cancel").performClick(); rule.waitForIdle()
        assertEquals(listOf(-1, -2), model.layout!!.pages.flatMap { it.widgets }.map { it.number })
        rule.runOnIdle { model.over = Over.Offered(offer) }
        rule.onNodeWithText("Add").performClick(); rule.waitForIdle()
        assertEquals("n/w", model.layout!!.pages.flatMap { it.widgets }.last().kind)
    }

    @Test fun takesAPageOfAnotherApp() {
        start()
        val entry = Entry("pin:org.yiuos.browser/page 1#0", "Ferries", "org.yiuos.browser")
        rule.runOnIdle { model.over = Over.Pinning(Pin(entry, "Browser", { null }) { device.held = listOf(entry); true }) }
        shoot("pinning")
        rule.onNodeWithText("Cancel").performClick(); rule.waitForIdle()
        assertEquals(false, model.layout!!.holds(entry.id))
        rule.runOnIdle { model.over = Over.Pinning(Pin(entry, "Browser", { null }) { device.held = listOf(entry); true }) }
        rule.onNodeWithText("Add").performClick(); rule.waitForIdle()
        assertEquals(true, model.layout!!.holds(entry.id))
        // It is no app: the app drawer does not have it. It stays when apps change, and when Android cannot tell.
        assertEquals(false, entry.id in model.apps); assertEquals("Ferries", model.name(entry.id))
        rule.runOnIdle { device.held = null; model.refresh() }; rule.waitForIdle(); assertEquals(true, model.layout!!.holds(entry.id))
        rule.onNodeWithText("Ferries", useUnmergedTree = true).performClick(); rule.waitForIdle(); assertEquals("open ${entry.id}", device.done.last())
        rule.runOnIdle { model.change { it.remove(entry.id) }; model.tidy() }; rule.waitForIdle()
        assertEquals(emptySet<String>(), device.let.last()); assertEquals(false, entry.id in model.layout!!.hidden)
    }

    @Test fun pagesOfAppsDoNotComeByThemselves() {
        start()
        val entry = Entry("pin:a/b#0", "Old", "a"); device.held = listOf(entry)
        rule.runOnIdle { model.set { it.copy(everyApp = true) }; model.refresh() }; rule.waitForIdle()
        assertEquals(false, model.layout!!.holds(entry.id))
    }

    @Test fun addsAndRemovesWidgets() {
        start()
        holdEmpty()
        rule.onNodeWithText("Widgets").performClick()
        rule.waitUntil(3000) { rule.onAllNodesWithText("Music").fetchSemanticsNodes().isNotEmpty() }
        shoot("widgets")
        rule.onNodeWithText("Music").performClick()
        rule.onNodeWithText("Player").performClick()
        rule.waitForIdle()
        assertEquals(listOf(-1, -2, 5), model.layout!!.pages.flatMap { it.widgets }.map { it.number })
        val at = rule.onNodeWithText("Battery").fetchSemanticsNode().boundsInRoot.center
        rule.onRoot().performTouchInput { down(at); advanceEventTime(700); move(); up() }
        rule.waitForIdle()
        rule.onNodeWithText("Remove widget").performClick()
        rule.waitForIdle()
        assertEquals(listOf(-1, 5), model.layout!!.pages.flatMap { it.widgets }.map { it.number })
        assertTrue("a widget tap did not open anything", device.done.isEmpty())
    }

    @Test fun choosesAWallpaper() {
        start()
        rule.runOnIdle { model.over = Over.Wallpapers }
        rule.waitForIdle()
        shoot("wallpapers")
        rule.onNodeWithText("Aegean").performClick()
        rule.waitUntil(3000) { device.done == listOf("wallpaper") }
    }

    @Test fun followsUninstalledApps() {
        start()
        icon("Tools, folder").performClick()
        device.there = listOf("Phone", "Gallery")
        rule.runOnIdle { model.refresh() }
        rule.waitForIdle()
        assertEquals(listOf("Gallery"), first())
        icon("Gallery").assertIsDisplayed()
        assertEquals(null, model.over)
    }

    @Test fun plainTimes() {
        val now = LocalDateTime.of(2026, 12, 25, 10, 0)
        val start = now.toInstant(ZoneOffset.UTC).toEpochMilli()
        fun text(minutes: Long, allDay: Boolean = false) = Times.whenText(Meeting("", start + minutes * 60_000, allDay, 0), start, ZoneOffset.UTC)
        assertEquals(listOf("20:00, in 10 hours", "10:01, in 1 minute", "11:00, in 1 hour", "09:55, now", "09:00 tomorrow", "All day"), listOf(text(600), text(1), text(60), text(-5), text(23 * 60), text(-600, true)))
        assertEquals("Tomorrow, all day", text(840, true))
        assertEquals("Lasts until about 23:00 tomorrow", Times.power(Power(80, false, 37 * 3600 + 700), now))
        assertEquals(listOf("On battery", "Charging", "Full"), listOf(Power(5, false, null), Power(5, true, null), Power(100, true, null)).map { Times.power(it, now) })
    }
}
