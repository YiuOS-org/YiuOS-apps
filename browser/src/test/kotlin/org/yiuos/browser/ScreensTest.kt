package org.yiuos.browser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.yiuos.shared.DarkColors
import org.yiuos.shared.Label
import org.yiuos.shared.LightColors
import org.yiuos.shared.Yiu
import org.yiuos.shared.YiuTheme
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

/** Uses Browser like a person would. The pictures in build/screens are for looking at. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(application = android.app.Application::class, qualifiers = "w360dp-h780dp-xhdpi")
class ScreensTest : Outside {
    private var back: androidx.activity.OnBackPressedDispatcher? = null
    @get:Rule val rule = createComposeRule(); private val did = mutableListOf<String>(); private val zone = ZoneId.of("Europe/Athens"); private var now = ZonedDateTime.of(2026, 12, 28, 9, 41, 0, 0, zone).toInstant().toEpochMilli(); private val box = HashMap<String, String>(); private val open = mutableStateOf<String?>(null); private lateinit var m: BrowserModel
    override var hidden = false; override val h24 = true; override var listsAt by mutableStateOf(now - 86_400_000); override var renewing by mutableStateOf(false); override var speaking by mutableStateOf<Int?>(null); private var isMain = false; private var clip: Copied? = null; private var got = listOf<Got>()
    override fun tell(text: String) { did += "tell $text" }
    override fun share(link: String, name: String) { did += "share $link" }
    override fun copy(link: String) { did += "copy $link" }
    override fun other(at: String, link: String?) { did += "other $at $link" }
    override fun leavePrivate() { did += "leave" }
    override fun hasPin() = true
    override fun guard() { did += "guard" }
    override fun toHome(mark: Mark, color: Long) { did += "home ${mark.name}" }
    override fun picture(link: String) { did += "picture $link" }
    override fun downloads() = got
    override fun waitGot(got: Got) { did += "wait ${got.name}" }
    override fun goOnGot(got: Got) { did += "go on ${got.name}" }
    override fun openGot(got: Got) { did += "open ${got.name}" }
    override fun dropGot(got: Got) { did += "drop ${got.name}" }
    override fun thumb(id: String): ImageBitmap? = paint(0xFF1B6C7A, 0xFFE3C48A)
    override fun bringMarks() { did += "bring" }
    override fun saveMarks() { did += "save marks" }
    override fun copied() = clip
    override fun paste() = "taverna-avra.example/menu"
    override fun main() = isMain
    override fun makeMain() { did += "main" }
    override fun forgetAll() { did += "forget all"; m.forget(0) }
    override fun forgetSite(link: String) { did += "forget $link" }
    override fun renew() { did += "renew" }
    override fun speak(article: Article, from: Int) { did += "speak $from"; speaking = from }
    override fun quiet() { speaking = null }
    @Composable override fun Web(page: Page, modifier: Modifier) = Column(modifier.background(Color.White)) { Box(Modifier.fillMaxWidth().background(Color(0xFF1F6F8B)).padding(20.dp)) { Label("The page ${page.link}", Yiu.section, Color.White) } }

    private fun paint(a: Long, b: Long) = Bitmap.createBitmap(300, 340, Bitmap.Config.ARGB_8888).also { Canvas(it).drawRect(0f, 0f, 300f, 340f, Paint().apply { shader = LinearGradient(0f, 0f, 60f, 340f, a.toInt(), b.toInt(), Shader.TileMode.CLAMP) }) }.asImageBitmap()
    private val site = "https://island-notes.example/naxos"; private val f get() = m.page.frame as FakeFrame
    private fun visit(link: String, name: String, back: Long = 0) { val t = now; now -= back; m.load(link); m.started(m.page, link); m.named(m.page, name); m.moved(m.page, link, true, false); m.finished(m.page, link); now = t }
    private fun start(dark: Boolean = false, full: Boolean = true) {
        if (full) { box["sites"] = Mark.write(listOf("Taverna Avra" to "taverna-avra.example", "Ferries" to "ferries.example", "News" to "news.example", "Library" to "library.example", "University" to "university.example", "Weather" to "weather.example", "Market" to "market.example").map { Mark(it.first, "https://${it.second}/") }); box["saved"] = Kept.write(listOf(Kept("p1", "A slow week on Naxos", site, now - 3_600_000, 1_200_000, 6), Kept("p2", "The paths of Parnitha", "https://paths.example/", now - 86_400_000, 2_400_000, 9))); box["count"] = "{\"2026-12-27\":1284}"; box["marks"] = Mark.write(listOf(Mark("Taverna Avra", "https://taverna-avra.example/"), Mark("City library", "https://library.example/"))) }
        m = BrowserModel(hidden, { box[it].orEmpty() }, { k, v -> box[k] = v }, { now }, zone, ::FakeFrame)
        if (full && !hidden) { visit("https://city-bus.example/", "Bus lines, winter", 90_000_000); visit("https://library.example/", "City library", 50_000_000); visit("https://taverna-avra.example/menu", "Taverna Avra, menu", 2_400_000); visit(site, "A slow week on Naxos", 600_000); m.go("ferry times naxos"); m.home(); m.pages.filter { !it.empty }.let { m.shut(it) }; m.said = null }
        rule.setContent { back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher; YiuTheme(if (hidden) SecretColors else if (dark) DarkColors else LightColors) { BrowserScreens(m, this, open) } }; rule.waitForIdle()
    }
    private fun page() { rule.runOnIdle { visit(site, "A slow week on Naxos"); repeat(9) { m.blocked(m.page, Kind.Trackers) }; repeat(4) { m.blocked(m.page, Kind.Ads) }; m.answered(m.page); m.page.readable = true; f.article = Article("A slow week on Naxos", "", site, listOf(Piece('p', "The ferry turns, and the island opens like a book left in the sun. We had no plan, which was the plan."), Piece('h', "The morning"), Piece('p', "In the morning the bakery on the corner sells out by nine. By ten the beach is still empty."), Piece('q', "On the third day we walked to the mountain village and forgot what time it was."), Piece('l', "Water"), Piece('l', "A hat"), Piece('p', "word ".repeat(1200)))) }; rule.waitForIdle() }
    private fun shoot(name: String) { rule.waitForIdle(); val file = File("build/screens/$name.png"); file.parentFile!!.mkdirs(); file.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun see(text: String) = rule.onAllNodes(hasText(text, true) or hasContentDescription(text, true)).onFirst().assertExists(text)
    private fun gone(text: String) = rule.onAllNodes(hasText(text, true) or hasContentDescription(text, true)).assertCountEquals(0)
    private fun press(what: SemanticsMatcher) { rule.onAllNodes(what and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun tap(text: String) = press(hasText(text) or hasContentDescription(text)); private fun row(text: String) = press(hasText(text, true))
    private fun hold(text: String) { rule.onAllNodes(hasText(text, true) and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle() }
    private fun flip(text: String) { rule.onAllNodes(hasText(text, true) and isToggleable()).onLast().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }

    @Test fun firstPage() { start(); see("1,284 blocked this week"); see("About 96 MB saved"); see("Saved for offline, 6 minutes"); shoot("first"); row("News"); assertEquals(listOf("load https://news.example/"), f.did); see("The page https://news.example/") }
    @Test fun firstPageOfTheFirstDay() { start(full = false); see("0 blocked this week"); gone("Read later"); shoot("empty"); tap("Add"); rule.onNode(hasSetTextAction() and hasText("Address", true) or hasSetTextAction() and hasContentDescription("Address")).performTextInput("port"); tap("Add"); see("That is not an address"); m.site("Port", "port.example"); rule.waitForIdle(); assertEquals("https://port.example", m.sites[0].link) }
    @Test fun searches() { clip = Copied("taverna-avra.example/menu", now - 70_000); start(); row("Search or type an address"); rule.mainClock.advanceTimeBy(500); see("Copied a minute ago"); see("ferry times naxos"); shoot("search"); rule.onNode(hasSetTextAction()).performTextInput("naxos"); rule.waitForIdle(); see("Yours"); see("Search with DuckDuckGo"); shoot("typing"); tap("Mojeek"); see("Search with Mojeek"); row("Search with Mojeek"); assertEquals("load https://www.mojeek.com/search?q=naxos", f.did.last()); see("mojeek.com") }
    @Test fun aPage() { start(); page(); see("island-notes.example"); shoot("page"); tap("Back"); assertEquals("back", f.did.last()); m.moved(m.page, site, false, true); rule.waitForIdle(); tap("Forward"); assertEquals("forward", f.did.last()); tap("Back"); see("Read later"); see("Open pages, 1") }
    @Test fun whatWasBlocked() { start(); page(); tap("14 blocked"); see("Answered with no"); see("Encrypted connection"); shoot("blocked"); flip("Block on this site"); assertEquals(Block.Off, m.block(site)); flip("Scripts"); assertFalse(m.scripts(site)); tap("Forget this site"); assertTrue("forget $site" in did) }
    @Test fun readingView() { start(); page(); tap("Reading view"); see("The ferry turns"); shoot("read"); tap("Bigger letters"); assertEquals(20, m.options.letters); tap("Book letters"); see("Plain letters"); tap("Black"); assertEquals(Paper.Black, m.options.paper); shoot("read-black"); tap("Read aloud"); assertEquals("speak 0", did.last()); tap("Stop reading"); assertNull(speaking); tap("Saved. Take it out"); assertEquals(1, m.saved.size); tap("Save for offline"); assertEquals(2, m.saved.size); tap("Back to the page"); see("island-notes.example") }
    @Test fun openPages() { start(); page(); rule.runOnIdle { m.page.picture = paint(0xFF0B4F7A, 0xFFE0C890); m.fresh(); visit("https://taverna-avra.example/", "Taverna Avra, menu"); m.page.picture = paint(0xFFE58A6A, 0xFF7A4A80); m.fresh(); visit("https://ferries.example/", "Ferries to the islands") }; rule.waitForIdle(); tap("Open pages, 3"); shoot("tabs"); tap("Close Taverna Avra, menu"); assertEquals(2, m.pages.size); see("Closed"); tap("Undo"); assertEquals(3, m.pages.size); tap("Private"); assertEquals("other tabs null", did.last()); tap("Close all"); see("No page is open"); shoot("tabs-none"); tap("New page"); see("Read later") }
    @Test fun theMenu() { start(); page(); tap("Menu"); shoot("menu"); tap("Bookmark"); assertTrue(m.marked); tap("Menu"); tap("To Home"); assertEquals("home A slow week on Naxos", did.last()); tap("Menu"); tap("Share"); assertEquals("share $site", did.last()); tap("Menu"); tap("Computer"); assertEquals("computer true", f.did.last()); tap("Menu"); tap("Print"); assertEquals("print", f.did.last()); tap("Menu"); tap("Find"); rule.onNode(hasSetTextAction()).performTextInput("sun"); m.found = 1 to 3; rule.waitForIdle(); see("1 of 3"); shoot("find"); tap("Later"); assertEquals("next true", f.did.last()); tap("Close"); assertNull(null); tap("Menu"); tap("New private page"); assertEquals("other page null", did.last()) }
    @Test fun saved() { got = listOf(Got(1, "ferry-ticket.pdf", 2_100_000, null, now), Got(2, "map.zip", 9_000_000, 40, now), Got(3, "film.mp4", 90_000_000, 20, now, true)); start(); tap("Menu"); row("Bookmarks and offline pages"); shoot("bookmarks"); row("Bring bookmarks in"); assertEquals("bring", did.last()); hold("City library"); tap("Delete the bookmark"); assertEquals(1, m.marks.size); tap("Offline"); see("1.2 MB, saved today"); shoot("offline"); tap("Downloads"); see("2.1 MB, today"); see("40% of 9.0 MB"); shoot("downloads"); tap("Stop map.zip for now"); assertEquals("wait map.zip", did.last()); tap("Go on with film.mp4"); assertEquals("go on film.mp4", did.last()); row("ferry-ticket"); assertEquals("open ferry-ticket.pdf", did.last()); tap("Offline"); row("The paths of Parnitha"); assertEquals("open p2", f.did.last()); tap("Saved page"); see("This is a copy from yesterday"); shoot("kept"); tap("Open the page of today"); assertEquals("load https://paths.example/", f.did.last()) }
    @Test fun history() { start(); tap("Menu"); tap("History"); see("9:31"); see("Yesterday"); shoot("history"); hold("Taverna Avra, menu"); assertEquals(3, m.visits.size); tap("Undo"); assertEquals(4, m.visits.size); tap("Forget the last hour"); assertEquals(2, m.visits.size); tap("All"); tap("Forget everything"); see("Bookmarks, saved pages"); tap("Forget everything"); assertTrue("forget all" in did); assertTrue(m.visits.isEmpty()) }
    @Test fun settings() { start(); tap("Settings"); shoot("settings"); row("Open links with Browser"); assertEquals("main", did.last()); tap("Strong"); assertEquals(Block.Strong, m.options.block); tap("Each week"); assertEquals(Forget.Week, m.options.forget); tap("Big"); tap("Top"); rule.onNodeWithText("No account", true).performScrollTo(); shoot("settings-2"); row("EasyList, EasyPrivacy"); assertEquals("renew", did.last()); row("Your own"); rule.onNode(hasSetTextAction()).performTextReplacement("https://s.example/"); tap("Use it"); see("have %s in it"); rule.onNode(hasSetTextAction()).performTextReplacement("https://s.example/?q=%s"); tap("Use it"); assertEquals(Engine.Own, m.options.engine); tap("First page"); page(); shoot("top") }
    @Test fun privatePage() { hidden = true; start(); see("When you close it, the phone forgets"); shoot("private"); flip("Screenshots"); assertEquals("guard", did.last()); assertTrue(m.options.shots); page(); tap("Menu"); gone("History"); gone("Bookmark"); shoot("private-menu"); tap("Close and forget"); assertEquals("leave", did.last()); assertTrue(m.some.isEmpty()) }
    @Test fun pageAsks() { start(); page(); var said: String? = "-"; m.question = Question.Tell("island-notes.example", "Leave without saving?", true, null) { said = it }; rule.waitForIdle(); shoot("asks"); tap("Cancel"); assertNull(said); var may: Boolean? = null; m.question = Question.May("island-notes.example", "camera", "Only until you leave this page") { may = it }; rule.waitForIdle(); see("May island-notes.example use your camera?"); tap("No"); assertEquals(false, may); assertNull(m.question); var go = false; m.question = Question.Load("a.gr", "app.apk", 9_000_000) { go = true }; rule.waitForIdle(); see("This is an app"); tap("Download"); assertTrue(go); m.question = Question.Hold("b.gr", "https://b.gr/x", "https://b.gr/p.jpg", "A link"); rule.waitForIdle(); shoot("hold"); tap("Open behind this page"); assertEquals(2, m.some.size); assertEquals(site, m.page.link) }
    @Test fun listsOfAPage() { start(); page(); var said: List<String>? = listOf("-"); val rows = listOf(Pick("", "Islands", head = true), Pick("1", "Naxos", true), Pick("2", "Paros"), Pick("3", "Milos", off = true)); m.question = Question.Choose("ferries.example", "", rows, false) { said = it }; rule.waitForIdle(); see("Islands"); shoot("choose"); tap("Paros"); assertEquals(listOf("2"), said); assertNull(m.question); m.question = Question.Choose("ferries.example", "", rows, true) { said = it }; rule.waitForIdle(); tap("Paros"); tap("Done"); assertEquals(listOf("1", "2"), said) }
    @Test fun backLeavesTheWholeScreenFirst() { start(); page(); m.whole = true; rule.waitForIdle(); rule.runOnIdle { back!!.onBackPressed() }; rule.waitForIdle(); assertEquals("small", f.did.last()); assertFalse(m.page.empty); m.whole = false; rule.waitForIdle(); rule.runOnIdle { back!!.onBackPressed() }; rule.waitForIdle(); assertEquals("back", f.did.last()) }
    @Test fun backClosesACardFirst() { start(); page(); open.value = "history"; rule.waitForIdle(); rule.runOnIdle { back!!.onBackPressed() }; rule.waitForIdle(); tap("Menu"); see("New private page"); val n = f.did.size; rule.runOnIdle { back!!.onBackPressed() }; rule.waitForIdle(); gone("New private page"); assertEquals(n, f.did.size) }
    @Test fun datesOfAPage() { start(); page(); var said: String? = "-"; m.question = Question.Date("ferries.example", When.Kind.Both, "2026-12-29T10:30") { said = it }; rule.waitForIdle(); shoot("when"); tap("Choose"); assertEquals("2026-12-29T10:30", said); m.question = Question.Date("ferries.example", When.Kind.Day, "2026-12-29") { said = it }; rule.waitForIdle(); tap("Empty"); assertEquals("", said); m.question = Question.Paint("ferries.example", "#1f6f8b") { said = it }; rule.waitForIdle(); shoot("colour"); tap("Colour #b53e0c"); assertEquals("#b53e0c", said) }
    @Test fun troubles() { start(); page(); m.go("http://old.example"); m.broken(m.page, Trouble.Gone); rule.waitForIdle(); see("This page is not encrypted"); shoot("plain"); tap("Open it anyway"); assertEquals("load http://old.example", f.did.last()); m.broken(m.page, Trouble.Offline); rule.waitForIdle(); shoot("offline-page"); tap("Saved pages"); see("The paths of Parnitha"); open.value = "page"; rule.waitForIdle(); m.broken(m.page, Trouble.Fake); rule.waitForIdle(); gone("Open it anyway"); see("It cannot prove") }
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun onTheSmallPhone() { start(true); shoot("xa1-first"); page(); shoot("xa1-page"); tap("14 blocked"); shoot("xa1-blocked"); rule.runOnIdle { }; open.value = "settings"; rule.waitForIdle(); shoot("xa1-settings"); open.value = "history"; rule.waitForIdle(); shoot("xa1-history") }
}
