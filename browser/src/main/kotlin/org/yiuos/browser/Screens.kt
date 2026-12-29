package org.yiuos.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.yiuos.shared.*

/** A file that came from the internet. [part] is null when it is whole and -1 when it failed. */
data class Got(val id: Long, val name: String, val size: Long, val part: Int?, val at: Long, val waits: Boolean = false, val have: Long = 0)
/** An address in the clipboard. [text] is null if it was not read yet. */
data class Copied(val text: String?, val at: Long)
/** What only the phone can do. */
interface Outside {
    val hidden: Boolean; val h24: Boolean; val listsAt: Long; val renewing: Boolean; val speaking: Int?; fun tell(text: String); fun share(link: String, name: String); fun copy(link: String); fun other(at: String, link: String? = null); fun leavePrivate(); fun hasPin(): Boolean; fun guard(); fun toHome(mark: Mark, color: Long); fun picture(link: String)
    fun downloads(): List<Got>; fun openGot(got: Got); fun waitGot(got: Got); fun goOnGot(got: Got); fun dropGot(got: Got); fun thumb(id: String): ImageBitmap?; fun bringMarks(); fun saveMarks(); fun copied(): Copied?; fun paste(): String?; fun main(): Boolean; fun makeMain(); fun forgetAll(); fun forgetSite(link: String); fun renew(); fun speak(article: Article, from: Int); fun quiet()
    val extras: Extras; fun picture(link: String, done: (ImageBitmap?) -> Unit); fun addFile()
    val vault: Vault; /** Asks for the phone PIN, once until Browser is left. */ fun unlock(why: String, done: (Boolean) -> Unit); fun copyWord(word: String); fun bringWords(); /** Keeps a screen out of pictures. */ fun cover(on: Boolean)
    @Composable fun Web(page: Page, modifier: Modifier); /** What an extension draws. */ @Composable fun Drawn(window: Window, modifier: Modifier)
}
class Stage(val model: BrowserModel, val outside: Outside, val go: (String) -> Unit, val back: () -> Unit, val page: () -> Unit, val sheet: (Asked?) -> Unit)
val LocalStage = staticCompositionLocalOf<Stage> { error("no stage") }
sealed interface Asked { data object Menu : Asked; data object Blocked : Asked; data object NewSite : Asked; data class OfSite(val mark: Mark) : Asked; data class OfMark(val mark: Mark) : Asked; data class OfKept(val kept: Kept) : Asked; data class OfGot(val got: Got) : Asked; data object Own : Asked; data object Everything : Asked; data class One(val question: Question) : Asked; data class Add(val wish: Wish) : Asked; data class Out(val ext: Ext) : Asked; data class Rights(val ext: Ext) : Asked; data class About(val ext: Ext) : Asked; data class Word(val entry: Entry?) : Asked; data object Anew : Asked }

val SecretColors = DarkColors.copy(background = Color(0xFF160F26), surface = Color(0xFF251B3D), control = Color(0xFF33264F), line = Color(0xFF3A2D58), accentInk = Color(0xFFCDB4FF))
internal val tiles = listOf(0xFF1F6F8B, 0xFF2A5FA8, 0xFF4A4D5A, 0xFF2C7A52, 0xFF7A1745, 0xFF46297F, 0xFF8A4B00, 0xFF9A3A3A)
internal fun colorOf(link: String) = tiles[(Address.site(Address.host(link)).hashCode().let { it xor (it ushr 11) } and Int.MAX_VALUE) % tiles.size]

@Composable
fun BrowserScreens(model: BrowserModel, outside: Outside, open: MutableState<String?> = remember { mutableStateOf(null) }) {
    var way by rememberSaveable { mutableStateOf(listOf("page")) }; var forward by remember { mutableStateOf(true) }; var asked by remember { mutableStateOf<Asked?>(null) }; val covered = remember { mutableStateOf(false) }
    fun back() { if (way.size > 1) { forward = false; way = way.dropLast(1) } }
    fun page() { forward = false; way = listOf("page") }
    val kept = rememberPlaces(way); val stage = remember(model, outside) { Stage(model, outside, { if (it == "page") page() else { forward = true; way = way - it + it } }, ::back, ::page) { asked = it } }
    LaunchedEffect(open.value) { val to = open.value ?: return@LaunchedEffect; open.value = null; asked = null; stage.go(to) }
    LaunchedEffect(model.question) { val q = model.question; if (q != null) asked = Asked.One(q) else if (asked is Asked.One) asked = null }
    val extras = outside.extras; LaunchedEffect(extras.wish) { val w = extras.wish; if (w != null) asked = Asked.Add(w) else if (asked is Asked.Add) asked = null }; LaunchedEffect(extras.said) { extras.said?.let { extras.said = null; model.say(it) } }
    CompositionLocalProvider(LocalStage provides stage, LocalCovered provides covered) {
        Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
            BackHandler(way.size > 1) { back() }
            AnimatedContent(way.last(), Modifier.fillMaxSize(), transitionSpec = { val up = targetState == "search" || targetState == "tabs"; val down = (initialState == "search" || initialState == "tabs") && !forward
                (if (up && forward) slideInVertically(tween(Motion.SCREEN, easing = Motion.settle)) { it / 6 } + fadeIn(tween(Motion.QUICK)) togetherWith fadeOut(tween(Motion.QUICK)) else if (down) fadeIn(tween(Motion.QUICK)) togetherWith slideOutVertically(tween(Motion.QUICK)) { it / 6 } + fadeOut(tween(Motion.QUICK)) else Motion.screenIn(forward) togetherWith Motion.screenOut(forward)) using null }, label = "screen") { place ->
                Box(Modifier.fillMaxSize().background(Yiu.colors.background).onlyWhile { way.last() == place }) { kept.SaveableStateProvider(place) { val rest = place.substringAfter(' ', ""); when (place.substringBefore(' ')) { "page" -> PageScreen(); "search" -> SearchScreen(rest); "tabs" -> TabsScreen(); "read" -> ReadScreen(); "saved" -> SavedScreen(rest); "history" -> HistoryScreen(); "settings" -> SettingsScreen(); "extensions" -> ExtrasScreen(); "get" -> GetScreen(); "one" -> OneScreen(rest); "passwords" -> PassScreen(); "me" -> MeScreen() } } }
            }
            val said = model.said; val shown = remember { mutableStateOf<Pair<String, (() -> Unit)?>?>(null) }; if (said != null) shown.value = said
            if (said?.second != null) UndoBar(said.first, { said.second!!(); model.said = null }, 124.dp) { if (model.said === said) model.said = null } else if (said != null) Told(said.first) { if (model.said === said) model.said = null }
            extras.window?.takeIf { it.hidden == outside.hidden }?.let { ExtraWindow(it) }
            Sheets(asked, { val q = asked; asked = null; if (q is Asked.Add) q.wish.answer(false, false); if (q is Asked.One) { no(q.question); model.question = null } }) { SheetFor(it) }
        }
    }
}
/** Closing the card is a no. */
private fun no(q: Question) { when (q) { is Question.Tell -> q.done(if (q.ask) null else ""); is Question.May -> q.done(false); is Question.Login -> q.no(); is Question.Choose -> q.done(null); is Question.Fill -> q.done(null); is Question.Date -> q.done(null); is Question.Paint -> q.done(null); else -> Unit } }
@Composable private fun BoxScope.Told(text: String, gone: () -> Unit) { LaunchedEffect(text) { delay(2600); gone() }; Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 124.dp).appear().clip(CircleShape).background(Yiu.colors.ink).padding(horizontal = 20.dp, vertical = 13.dp)) { Label(text, Yiu.button, Yiu.colors.background, lines = 2) } }

// Parts
@Composable internal fun Plain(symbol: Symbols, name: String, on: Boolean = true, size: Dp = 48.dp, big: Dp = 24.dp, color: Color = Yiu.colors.ink, onClick: () -> Unit) = Box(Modifier.size(size).then(if (on) Modifier.tapped(CircleShape, Color.Transparent, onClick = onClick) else Modifier).semantics { contentDescription = name }, Alignment.Center) { Symbol(symbol, big, if (on) color else color.copy(alpha = .35f)) }
@Composable internal fun Tile(letter: String, color: Long, size: Dp) = Box(Modifier.size(size).clip(RoundedCornerShape(size * .3f)).background(Color(color)), Alignment.Center) { Label(letter, Yiu.text((size.value * .42f).toInt(), (size.value * .5f).toInt(), 700).capped(1f), Color.White, lines = 1) }
@Composable internal fun Thumb(kept: Kept, size: Dp) { val outside = LocalStage.current.outside; val picture = remember(kept.id) { outside.thumb(kept.id) }; if (picture != null) Image(picture, null, Modifier.size(size).clip(RoundedCornerShape(size * .28f)), contentScale = ContentScale.Crop) else Tile(kept.letter, colorOf(kept.link), size) }
@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun WebRow(name: String, second: String, last: Boolean, lead: (@Composable () -> Unit)? = null, end: String = "", more: (() -> Unit)? = null, tail: (@Composable () -> Unit)? = null, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().rowLine(last).combinedClickable(role = Role.Button, onLongClickLabel = if (more != null) "More" else null, onLongClick = more, onClick = onClick).heightIn(min = 64.dp).padding(vertical = 7.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { lead?.invoke(); Column(Modifier.weight(1f)) { Label(name, Yiu.row, lines = 1); if (second.isNotEmpty()) Label(second, Yiu.second, Yiu.colors.muted, lines = 1) }; if (end.isNotEmpty()) Label(end, digits(14, 19, 400), Yiu.colors.muted); tail?.invoke() }
@Composable internal fun Three(names: List<String>, on: String, pick: (String) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for (n in names) Box(Modifier.weight(1f).heightIn(min = 48.dp).tapped(CircleShape, if (n == on) Yiu.colors.accent else Yiu.colors.control, Role.Tab) { pick(n) }.semantics { selected = n == on }.padding(horizontal = 4.dp), Alignment.Center) { Label(n, Yiu.text(15, 20, 600).capped(1.05f), if (n == on) Color.White else Yiu.colors.ink, lines = 1) } }
@Composable internal fun ShieldTile(size: Dp) = Box(Modifier.size(size).clip(RoundedCornerShape(size * .32f)).background(Color(0xFFD3EBDC)), Alignment.Center) { Symbol(Symbols.Shield, size * .48f, Color(0xFF11492F)) }

// Search
@Composable private fun SearchScreen(start: String) { val stage = LocalStage.current; val model = stage.model; val outside = stage.outside; var typed by rememberSaveable { mutableStateOf(start) }; val copied = remember { outside.copied() }; val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    fun go(text: String) { if (text.isNotBlank()) { model.go(text); stage.page() } }
    LaunchedEffect(Unit) { delay(Motion.QUICK.toLong()); try { focus.requestFocus() } catch (_: IllegalStateException) { } }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp)) { ScreenTitle("Search") { RoundButton(Symbols.Close, "Close") { stage.back() } }
        SearchField(typed, "Search or type an address", { typed = it }, Modifier.focusRequester(focus)) { go(typed) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
            if (typed.isBlank() || typed == start) {
                if (start.isNotEmpty()) { Spacer(Modifier.height(12.dp)); YiuCard { MenuRow(Symbols.Copy, "Copy the address") { outside.copy(start); stage.back() }; MenuRow(Symbols.Erase, "Empty the field", true) { typed = "" } } }
                if (copied != null) { SectionTitle("From your copy"); YiuCard { WebRow(copied.text?.removePrefix("https://") ?: "The address you copied", ago(model.now() - copied.at), true, { Symbol(Symbols.Copy, 22.dp) }) { val t = copied.text ?: outside.paste(); if (t != null) go(t) } } }
                val lately = model.lately; if (lately.isNotEmpty()) { SectionTitle("Lately"); YiuCard { lately.forEachIndexed { i, m -> Found(m, i == lately.lastIndex, ::go) } } }
            } else { Spacer(Modifier.height(12.dp)); val mine = model.mine(typed); if (mine.isNotEmpty()) { SectionTitle("Yours"); YiuCard { mine.forEachIndexed { i, m -> Found(m, i == mine.lastIndex, ::go) } }; Spacer(Modifier.height(12.dp)) }
                YiuCard { val link = Address.isLink(typed); WebRow(typed.trim(), if (link) "Open this address" else "Search with ${name(model.options)}", true, { Symbol(if (link) Symbols.Globe else Symbols.Search, 22.dp) }) { go(typed) } } }
            SectionTitle("Search with"); Three(Engine.entries.filter { it != Engine.Own || model.options.own.isNotEmpty() }.map { it.shown }, model.options.engine.shown) { n -> model.set { it.copy(engine = Engine.entries.first { e -> e.shown == n }) } }
            Small("What you type stays on the phone until you tap Search. No suggestions come from the internet.", Modifier.padding(top = 14.dp))
        } } }
private fun name(o: Options) = if (o.engine == Engine.Own) Address.shown(o.own) else o.engine.shown
@Composable private fun Found(m: Mark, last: Boolean, go: (String) -> Unit) = if (m.link == "?") WebRow(m.name, "Search", last, { Symbol(Symbols.Clock, 22.dp) }) { go(m.name) } else WebRow(m.site, m.name, last, { Symbol(Symbols.Clock, 22.dp) }) { go(m.link) }
internal fun ago(ms: Long) = when { ms < 0 || ms > 86_400_000 -> "Copied"; ms < 60_000 -> "Copied just now"; ms < 120_000 -> "Copied a minute ago"; ms < 3_600_000 -> "Copied ${ms / 60_000} minutes ago"; else -> "Copied today" }

// Open pages
@Composable private fun TabsScreen() { val stage = LocalStage.current; val model = stage.model; val hidden = stage.outside.hidden; var typed by rememberSaveable { mutableStateOf<String?>(null) }; val all = model.some; val shown = all.filter { p -> typed.isNullOrBlank() || (p.name + " " + p.link).contains(typed!!.trim(), true) }
    LaunchedEffect(Unit) { delay(Motion.SCREEN.toLong()); for (p in all) if (p.trouble == null) p.frame?.picture { if (it != null) p.picture = it } }
    Box(Modifier.fillMaxSize()) { LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 120.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) { Column { ScreenTitle("Open pages") { RoundButton(Symbols.Search, "Search open pages") { typed = if (typed == null) "" else null } }; if (typed != null) { SearchField(typed!!, "Search open pages", { typed = it }); Spacer(Modifier.height(10.dp)) }; Three(listOf("Pages", "Private"), if (hidden) "Private" else "Pages") { if ((it == "Private") != hidden) stage.outside.other("tabs") } } }
            if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Nothing(if (all.isNotEmpty()) "Nothing found" else if (hidden) "No private page is open." else "No page is open") }
            items(shown, { it.id }) { p -> Card(p, Modifier.animateItem()) }
        }
        Below(110.dp) { Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp)) { if (all.isNotEmpty()) WideButton("Close all", Modifier.weight(1f), false) { model.shut(all); if (hidden) stage.outside.leavePrivate() }; WideButton("New page", Modifier.weight(1.3f)) { if (!model.page.empty) model.fresh(); stage.page() } } }
    } }
@Composable private fun Card(p: Page, modifier: Modifier) { val stage = LocalStage.current; val model = stage.model; val on = p.id == model.here; val shape = RoundedCornerShape(24.dp)
    Column(modifier.fillMaxWidth().height(180.dp).tapped(shape, Yiu.colors.surface) { model.see(p); stage.page() }.semantics { selected = on }.then(if (on) Modifier.border(3.dp, Yiu.colors.accent, shape) else Modifier)) {
        Row(Modifier.fillMaxWidth().padding(start = 15.dp, top = 5.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) { Label(p.shown, Yiu.text(14, 18, 600).capped(1.1f), modifier = Modifier.weight(1f).height(38.dp).wrapContentHeight(), lines = 2); Plain(Symbols.Close, "Close ${p.shown}", size = 46.dp, big = 20.dp) { model.shut(listOf(p)) } }
        val picture = p.picture; Box(Modifier.fillMaxWidth().weight(1f).padding(top = 5.dp).background(Yiu.colors.control), Alignment.Center) { if (picture != null) Image(picture, null, Modifier.fillMaxSize(), Alignment.TopCenter, ContentScale.Crop) else Tile(Mark(p.name, p.link).letter, colorOf(p.link), 56.dp) } } }

// Bookmarks, offline pages and downloads
@Composable private fun SavedScreen(start: String) { val stage = LocalStage.current; val model = stage.model; val outside = stage.outside; val kinds = listOf("Bookmarks", "Offline", "Downloads"); var kind by rememberSaveable { mutableStateOf(start.ifEmpty { "Bookmarks" }) }; var typed by rememberSaveable { mutableStateOf<String?>(null) }; fun has(t: String): Boolean { return typed.isNullOrBlank() || t.contains(typed!!.trim(), true) }; var got by remember { mutableStateOf(emptyList<Got>()) }
    LaunchedEffect(kind) { while (kind == "Downloads") { got = outside.downloads(); delay(if (got.any { it.part != null && it.part >= 0 }) 700 else 3000) } }; val marks = model.marks.filter { has(it.name + " " + it.link) }; val saved = model.saved.filter { has(it.name + " " + it.link) }; val files = got.filter { has(it.name) }
    Page(bottom = 40.dp) { item { Column { BackLink(if (model.page.empty) "First page" else "Page", stage.back); ScreenTitle("Saved") { RoundButton(Symbols.Search, "Search saved pages") { typed = if (typed == null) "" else null } }; if (typed != null) { SearchField(typed!!, "Search saved pages", { typed = it }); Spacer(Modifier.height(10.dp)) }; Three(kinds, kind) { kind = it }; Spacer(Modifier.height(12.dp)) } }
        @Composable fun box(i: Int, last: Int) = Modifier.inCard(i == 0, i == last).padding(start = 16.dp, end = 16.dp, top = if (i == 0) 6.dp else 0.dp, bottom = if (i == last) 6.dp else 0.dp)
        when (kind) {
            "Bookmarks" -> { if (marks.isEmpty()) item { Nothing(if (typed.isNullOrBlank()) "No bookmarks yet. Open a page, then tap the menu and Bookmark." else "Nothing found") }; itemsIndexed(marks, { _, m -> m.link }) { i, m -> Box(box(i, marks.lastIndex)) { WebRow(m.name, m.site, true, { Tile(m.letter, colorOf(m.link), 46.dp) }, more = { stage.sheet(Asked.OfMark(m)) }) { model.load(m.link); stage.page() } } } }
            "Offline" -> { if (saved.isEmpty()) item { Nothing(if (typed.isNullOrBlank()) "No pages yet. Open one, then tap the menu and Offline. It opens without internet." else "Nothing found") }; itemsIndexed(saved, { _, k -> k.id }) { i, k -> Box(box(i, saved.lastIndex)) { WebRow(k.name, "${Say.size(k.bytes)}, saved ${Say.small(Say.day(k.at, model.now(), model.zone))}", true, { Thumb(k, 46.dp) }, more = { stage.sheet(Asked.OfKept(k)) }) { model.open(k); stage.page() } } } }
            else -> { if (files.isEmpty()) item { Nothing(if (typed.isNullOrBlank()) "No downloads yet" else "Nothing found") }; itemsIndexed(files, { _, g -> g.id }) { i, g -> Box(box(i, files.lastIndex)) { WebRow(g.name, when (g.part) { null -> "${Say.size(g.size)}, ${Say.small(Say.day(g.at, model.now(), model.zone))}"; -1 -> "It did not arrive"; else -> (if (g.waits) "Waits at " else "") + (if (g.size > 0) "${g.part}% of ${Say.size(g.size)}" else if (g.have > 0) Say.size(g.have) else "On its way") }, true, { Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(Yiu.colors.control), Alignment.Center) { Symbol(if (g.part == null) Symbols.Page else if (g.part < 0) Symbols.Warning else Symbols.Down, 22.dp) } }, more = { stage.sheet(Asked.OfGot(g)) }, tail = if (g.part == null) null else { { val go = g.waits || g.part < 0; Plain(if (go) Symbols.Play else Symbols.Pause, if (go) "Go on with ${g.name}" else "Stop ${g.name} for now", big = 22.dp) { if (go) outside.goOnGot(g) else outside.waitGot(g) } } }) { if (g.part == null) outside.openGot(g) else stage.sheet(Asked.OfGot(g)) } } } }
        }
        if (kind == "Bookmarks") item { Column(Modifier.padding(top = 12.dp)) { YiuCard { LinkRow("Bring bookmarks in", "A file from Chrome, Firefox or others", symbol = Symbols.Down) { outside.bringMarks() }; LinkRow("Save them to a file", symbol = Symbols.Outgoing, last = true) { if (model.marks.isEmpty()) outside.tell("There are no bookmarks yet") else outside.saveMarks() } } } }
    } }

@Composable private fun HistoryScreen() { val stage = LocalStage.current; val model = stage.model; val outside = stage.outside; var kind by rememberSaveable { mutableStateOf("Last hour") }; val all = model.visits; val days = remember(all) { all.groupBy { Say.day(it.at, model.now(), model.zone) } }
    Box { Page(bottom = 180.dp) { item { Column { BackLink(if (model.page.empty) "First page" else "Page", stage.back); ScreenTitle("History") } }; if (all.isEmpty()) item { Nothing("No pages yet") }
            for ((day, some) in days) { item(day) { SectionTitle(day) }; itemsIndexed(some, { _, m -> "${m.at} ${m.link}" }) { i, m -> Box(Modifier.inCard(i == 0, i == some.lastIndex).padding(horizontal = 16.dp)) { WebRow(m.name.ifEmpty { m.site }, m.site, i == some.lastIndex, end = Say.time(m.at, model.zone, outside.h24), more = { model.forgetVisit(m) }) { model.load(m.link); stage.page() } } } } }
        if (all.isNotEmpty() || model.searches.isNotEmpty()) Below(170.dp) { Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) { Three(listOf("Last hour", "Today", "All"), kind) { kind = it }; Spacer(Modifier.height(10.dp)); WideButton(when (kind) { "Last hour" -> "Forget the last hour"; "Today" -> "Forget today"; else -> "Forget everything" }) { when (kind) { "All" -> stage.sheet(Asked.Everything); "Today" -> { model.forget(java.time.Instant.ofEpochMilli(model.now()).atZone(model.zone).toLocalDate().atStartOfDay(model.zone).toInstant().toEpochMilli()); model.say("Today is forgotten") }; else -> { model.forget(model.now() - 3_600_000); model.say("The last hour is forgotten") } } } } }
    } }

@Composable private fun SettingsScreen() { val stage = LocalStage.current; val model = stage.model; val outside = stage.outside; val o = model.options
    ScrollPage(if (model.page.empty) "First page" else "Page", stage.back, "Settings", bottom = 40.dp) {
        if (!outside.main()) { YiuCard { LinkRow("Open links with Browser", "From messages, mail and other apps", symbol = Symbols.Globe, last = true) { outside.makeMain() } } }
        SectionTitle("Privacy"); YiuCard { Choices("Block", "Strong can break a few pages", Block.entries.map { it.name to it }, o.block) { b -> model.set { it.copy(block = b) } }
            SwitchRow("Say no to cookie questions", "", o.cookies) { v -> model.set { it.copy(cookies = v) } }; SwitchRow("Encrypted pages only", "Asks before it opens others", o.secure) { v -> model.set { it.copy(secure = v) } }; SwitchRow("Clean links", "Takes the tracking part out when you share", o.clean) { v -> model.set { it.copy(clean = v) } }
            Choices("Forget everything", if (o.forget == Forget.Never) "" else "Pages, searches and cookies. Bookmarks stay", Forget.entries.map { it.shown to it }, o.forget, true) { f -> model.set { it.copy(forget = f) } } }
        SectionTitle("Pages"); YiuCard { SwitchRow("Dark pages at night", "", o.dark) { v -> model.set { it.copy(dark = v) } }; SwitchRow("Reading view by itself", "For long articles", o.reader) { v -> model.set { it.copy(reader = v) } }; Choices("Text size", "", Size.entries.map { it.shown to it }, o.size) { v -> model.set { it.copy(size = v) } }; Choices("Address", "", listOf("Bottom" to false, "Top" to true), o.top, true) { v -> model.set { it.copy(top = v) } } }
        SectionTitle("Extensions"); YiuCard { LinkRow("Extensions", outside.extras.short, symbol = Symbols.Puzzle, last = true) { stage.go("extensions") } }
        SectionTitle("Passwords"); YiuCard { LinkRow("Passwords and forms", "Locked on this phone only", symbol = Symbols.Lock, last = true) { stage.go("passwords") } }
        SectionTitle("Search with"); YiuCard { Engine.entries.forEachIndexed { i, e -> PickRow(e.shown, o.engine == e, i == Engine.entries.lastIndex, if (e == Engine.Own) o.own.ifEmpty { "Any search page" } else "") { if (e == Engine.Own) stage.sheet(Asked.Own) else model.set { it.copy(engine = e) } } } }
        SectionTitle("Block lists"); YiuCard { LinkRow("EasyList, EasyPrivacy", if (outside.renewing) "Fetching new ones" else if (outside.listsAt == 0L) "The ones that came with Browser" else "Renewed ${Say.small(Say.day(outside.listsAt, model.now(), model.zone))}", end = if (outside.renewing) "" else "Renew", last = true) { outside.renew() } }
        Small("New lists come over Wi-Fi every few days, straight from their makers. With them are EasyList Cookie and Greek AdBlock Filter.", Modifier.padding(top = 10.dp)); Small("No account, no sync, no numbers sent to anyone. Pages are drawn by GeckoView, the open engine by Mozilla. YiuOS Browser is not Firefox and not made by Mozilla.", Modifier.padding(top = 14.dp))
        Small("The lists: EasyList and EasyPrivacy (CC BY-SA 3.0) and EasyList Cookie (CC BY 3.0) by their authors, Greek AdBlock Filter by Leonidas Kargiotakis (CC BY-SA 4.0). The reading view uses Readability by Mozilla (Apache License 2.0).", Modifier.padding(top = 14.dp))
    } }

@Composable fun LockedScreen(open: () -> Unit) = Column(Modifier.fillMaxSize().background(Yiu.colors.background).safeDrawingPadding().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) { LaunchedEffect(Unit) { open() }
    Box(Modifier.size(84.dp).clip(RoundedCornerShape(28.dp)).background(Yiu.colors.surface), Alignment.Center) { Symbol(Symbols.Mask, 42.dp, Yiu.colors.accentInk) }; Label("Private pages", Yiu.text(30, 36, 600), modifier = Modifier.padding(top = 18.dp).semantics { heading() }); Label("Your phone PIN opens them again", color = Yiu.colors.muted, modifier = Modifier.padding(top = 6.dp, bottom = 22.dp), align = TextAlign.Center); WideButton("Open", Modifier.fillMaxWidth(), onClick = open) }
