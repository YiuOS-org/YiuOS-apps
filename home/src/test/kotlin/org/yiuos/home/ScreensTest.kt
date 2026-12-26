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

    @After fun clean() { file.delete(); File(file.path + ".settings").delete(); Badges.counts.value = emptyMap() }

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
    private fun first() = model.layout!!.pages[0].items.map { if (it is Folder) it.apps.joinToString("+") else it.id }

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
        rule.onRoot().performTouchInput { val at = Offset(center.x, 640f); down(at); advanceEventTime(700); move(); up() }
        rule.waitForIdle()
        rule.onNodeWithText("Every app on Home").assertIsOff().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Every app on Home").assertIsOn()
        shoot("every-app")
        rule.runOnIdle { model.over = null }
        rule.waitForIdle()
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

    @Test fun movesAnIcon() {
        start()
        val notes = icon("Notes").fetchSemanticsNode().boundsInRoot
        drag("Gallery", Offset(notes.right - 6, notes.center.y), "drag")
        assertEquals(listOf("Files", "Store", "Themes", "Settings", "Calendar", "Notes", "Gallery"), first().take(7))
        assertEquals("nothing opened by accident", emptyList<String>(), device.done)
        assertEquals("the layout is saved", model.layout, Layout.load(file.readText()))
    }

    @Test fun makesAFolderAndEmptiesIt() {
        start()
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
        assertEquals("Things", model.layout!!.pages[0].items.filterIsInstance<Folder>()[0].name)
        icon("Things, folder").performClick()
        rule.waitForIdle()
        drag("Files", Offset(360f, 700f))
        assertEquals(listOf("Gallery", "Store", "Themes"), first().take(3))
        assertEquals("Files", first().last())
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
        rule.onNodeWithText("3 apps").assertIsDisplayed()
        shows("Browser", "Messages", "Weather")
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
        val to = center("Settings") - Offset(70f, 0f)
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
        rule.runOnUiThread { model.change { it.remove("Gallery") }; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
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
        assertTrue("one place to the left, or a row up", icon("Settings").fetchSemanticsNode().boundsInRoot.left != before)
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

    @Test fun addsAndRemovesWidgets() {
        start()
        rule.onRoot().performTouchInput { val at = Offset(center.x, 640f); down(at); advanceEventTime(700); move(); up() }
        rule.waitForIdle()
        shoot("home-menu")
        rule.onNodeWithText("Add a widget").performClick()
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
