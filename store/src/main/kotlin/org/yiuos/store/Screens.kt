package org.yiuos.store

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import org.yiuos.shared.*
import org.yiuos.store.core.App
import org.yiuos.store.core.AppRow
import org.yiuos.store.core.GitHub
import org.yiuos.store.core.Release
import org.yiuos.store.core.Repo
import org.yiuos.store.core.SignIn
import org.yiuos.store.core.Sources
import org.yiuos.store.core.StoreError
import org.yiuos.store.core.Words
import java.io.IOException
import kotlin.math.roundToInt

/** Things that happen outside the Store. */
interface Outside {
    fun open(id: String)
    fun browse(link: String)
    fun copy(text: String)
    fun planDaily(on: Boolean)
}

/** What the screens share. A screen is a short text, such as "Home" or "App org.example". */
class Desk(val store: Store, val scope: CoroutineScope, val outside: Outside, private val way: MutableList<String>) {
    val screen get() = way.last()
    val deep get() = way.size > 1
    /** Which way the last change of screens went, for the animation. Null between tabs. */
    var forward: Boolean? = null
        private set
    fun go(to: String) { if (way.last() != to) { forward = true; way += to } }
    fun tab(to: String) { forward = null; way.clear(); way += "Home"; if (to != "Home") way += to }
    fun back() { if (deep) { forward = if (screen in Tabs) null else false; way.removeAt(way.lastIndex) } }
    /** The name of the screen that Back leads to. */
    val before: String get() = way.getOrNull(way.lastIndex - 1).orEmpty().let { if (it == "Home" || it.isEmpty()) "Store" else if (it.startsWith("App ") || it.startsWith("Project ")) "Back" else it }

    fun get(row: AppRow) { scope.launch { store.get(row.id) } }
    fun get(repo: Repo) { scope.launch { store.get(repo) } }
    fun link(url: String?, row: AppRow) = url?.let { path -> store.sources.find { it.id == row.source }?.address?.plus(path) }
}

private val Tabs = listOf("Home", "Browse", "GitHub", "Installed")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StoreScreens(store: Store, scope: CoroutineScope, outside: Outside, asked: MutableState<String?> = remember { mutableStateOf(null) }) {
    val way = rememberSaveable(saver = listSaver({ it.toList() }, { it.toMutableStateList() })) { mutableStateListOf("Home") }
    val desk = remember { Desk(store, scope, outside, way) }
    val shelf by store.shelf.collectAsState()
    val kept = rememberSaveableStateHolder()
    LaunchedEffect(asked.value) { asked.value?.let { desk.tab(it); asked.value = null } }
    BackHandler(desk.deep, desk::back)

    val bar = desk.screen in Tabs && !WindowInsets.isImeVisible
    val below = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
        AnimatedContent(
            desk.screen, Modifier.fillMaxSize(), label = "screen",
            transitionSpec = {
                when (val forward = desk.forward) {
                    null -> Motion.tabIn togetherWith Motion.tabOut
                    // The screen that lies on top is the one that slides over the other.
                    else -> (Motion.screenIn(forward) togetherWith Motion.screenOut(forward)).apply { targetContentZIndex = if (forward) 1f else -1f }
                } using null
            },
        ) { screen ->
            // The tabs lie over the screen, so that they can slide away without moving anything else.
            Box(Modifier.fillMaxSize().background(Yiu.colors.background).padding(bottom = below + if (screen in Tabs && !WindowInsets.isImeVisible) 63.dp else 0.dp)) { kept.SaveableStateProvider(screen) {
                when {
                    screen == "Home" -> HomeScreen(desk, shelf)
                    screen == "Browse" -> BrowseScreen(desk, shelf)
                    screen == "GitHub" -> GitHubScreen(desk, shelf)
                    screen == "Installed" -> InstalledScreen(desk, shelf)
                    screen == "Settings" -> SettingsScreen(desk, shelf)
                    screen == "SignIn" -> SignInScreen(desk)
                    screen.startsWith("App ") -> AppScreen(desk, shelf, screen.removePrefix("App "))
                    screen.startsWith("Project ") -> ProjectScreen(desk, shelf, Repo.parse(screen.removePrefix("Project "))!!)
                }
            } }
        }
        var last by remember { mutableStateOf("Home") }
        if (desk.screen in Tabs) last = desk.screen
        AnimatedVisibility(bar, Modifier.align(Alignment.BottomCenter), Motion.sheetIn, if (desk.screen in Tabs) ExitTransition.None else Motion.sheetOut, label = "tabs") {
            Column {
                BottomTabs(
                    listOf(Tab("Home", Symbols.Store), Tab("Browse", Symbols.Browser), Tab("Installed", Symbols.Check, shelf.updates.size)),
                    if (last == "GitHub") "Browse" else last,
                    onSelect = desk::tab,
                )
                Spacer(Modifier.fillMaxWidth().height(below).background(Yiu.colors.surface))
            }
        }
    }
}

/** The usual frame of a screen that is not a long list. */
@Composable
private fun Page(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).verticalScroll(rememberScrollState())
        .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
    content = content,
)

@Composable
private fun Notes(desk: Desk, shelf: Shelf) {
    if (shelf.asksForData) YiuCard(Modifier.padding(bottom = 14.dp)) {
        Label("The app lists are about 30 MB, and this connection may cost money. Connect to Wi-Fi, or load them now.", modifier = Modifier.padding(top = 12.dp, bottom = 12.dp))
        WideButton("Load now", Modifier.padding(bottom = 12.dp), main = false) { desk.scope.launch { desk.store.look(paid = true) } }
    }
    val quiet = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }
    val loading = shelf.loading
    val notice = shelf.notice
    if (loading != null) Label(if (shelf.rows.isEmpty()) "$loading. You can use the phone meanwhile." else loading, Yiu.text(15, 21), Yiu.colors.muted, quiet)
    else if (notice != null) {
        Label(notice, Yiu.text(15, 21), Yiu.colors.muted, quiet)
        WideButton("Try again", Modifier.padding(bottom = 14.dp), main = false) { desk.scope.launch { desk.store.look() } }
    }
}

// Rows and buttons

/** How far a download is. Turns while Android installs the file. */
@Composable
private fun Ring(part: Float?) {
    val done = animateFloatAsState(part ?: .3f, Motion.soft(), label = "ring")
    val turn = if (part == null) rememberInfiniteTransition(label = "turn").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "turn") else null
    val (track, ink) = Yiu.colors.control to Yiu.colors.accentInk
    val words = if (part == null) "Installing" else "Downloading ${(part * 100).roundToInt()}%"
    Canvas(Modifier.padding(horizontal = 23.dp, vertical = 9.dp).size(30.dp).pop().semantics { contentDescription = words }) {
        val line = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(track, style = line)
        drawArc(ink, -90f + (turn?.value ?: 0f), 360 * done.value.coerceIn(.02f, 1f), false, style = line)
    }
}

/** Get, Update or Open, or how far the download is. */
@Composable
private fun RowButton(desk: Desk, shelf: Shelf, row: AppRow) {
    val work by desk.store.work.collectAsState()
    val now = work[row.id]
    val update = shelf.updates.any { it.id == row.id }
    val here = remember(shelf, row.id) { desk.store.platform.installed(row.id) != null }
    val opens = remember(shelf, row.id) { here && desk.store.platform.canOpen(row.id) }
    when {
        now is Work.Downloading || now is Work.Installing -> Ring((now as? Work.Downloading)?.part)
        update -> PillButton("Update", row.name, main = true) { desk.get(row) }
        here -> if (opens) PillButton("Open", row.name) { desk.outside.open(row.id) }
        row.works -> PillButton("Get", row.name) { desk.get(row) }
        else -> Unit
    }
}

@Composable
private fun RowFrame(last: Boolean, onOpen: () -> Unit, icon: @Composable () -> Unit, button: @Composable () -> Unit, words: @Composable ColumnScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().rowLine(last).padding(vertical = 11.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Row(
        Modifier.weight(1f).clickable(role = Role.Button, onClick = onOpen),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Column(Modifier.weight(1f), content = words)
    }
    button()
}

@Composable
private fun Failure(desk: Desk, key: String) {
    val work by desk.store.work.collectAsState()
    (work[key] as? Work.Failed)?.let {
        Label(it.message, Yiu.second, Yiu.colors.danger, Modifier.padding(top = 2.dp).semantics { liveRegion = LiveRegionMode.Polite })
    }
}

@Composable
private fun AppLine(desk: Desk, shelf: Shelf, row: AppRow, last: Boolean, from: Boolean = false, second: String = row.summary) = RowFrame(
    last, { desk.go("App ${row.id}") }, { AppPicture(desk.link(row.icon, row), row.name) }, { RowButton(desk, shelf, row) },
) {
    Label(row.name, Yiu.row, lines = 1)
    if (second.isNotEmpty()) Label(second, Yiu.second, Yiu.colors.muted, lines = 1)
    if (from) desk.store.sources.find { it.id == row.source }?.let { Label(if (it.id == Sources.MAKER) OWN else it.name, Yiu.text(13, 18, 600), Yiu.colors.muted, lines = 1) }
    if (!row.works) Label("Does not work on this phone", Yiu.second, Yiu.colors.muted)
    Failure(desk, row.id)
}

/** Keeps its words while the screen slides away. */
@Composable
private fun Back(desk: Desk) { val name = remember { desk.before }; BackLink(name, desk::back) }

// Home

@Composable
private fun HomeScreen(desk: Desk, shelf: Shelf) = Page {
    ScreenTitle("Store") {
        RoundButton(Symbols.Search, "Search") { desk.tab("Browse") }
        RoundButton(Symbols.Settings, "Store settings") { desk.go("Settings") }
    }
    Notes(desk, shelf)
    val own = shelf.rows.filter { it.source == Sources.MAKER }
    own.firstOrNull { it.id == FEATURED }?.let { Feature(desk, it) }
    shelf.own.firstOrNull { it.id == FEATURED }?.let { Feature(it) { desk.go("Project ${it.repo.path}") } }
    if (own.isNotEmpty() || shelf.own.isNotEmpty()) {
        SectionTitle(OWN)
        val listed = own.filter { it.id != FEATURED }
        val fromGitHub = shelf.own.filter { it.id != FEATURED }
        if (listed.isNotEmpty() || fromGitHub.isNotEmpty()) YiuCard(Modifier.appear(1)) {
            listed.forEachIndexed { i, row -> AppLine(desk, shelf, row, i == listed.lastIndex && fromGitHub.isEmpty()) }
            fromGitHub.forEachIndexed { i, app -> OwnLine(desk, shelf, app, i == fromGitHub.lastIndex) }
        }
    }
    if (shelf.recommended.isNotEmpty()) {
        SectionTitle("Recommended apps")
        YiuCard(Modifier.appear(2)) { shelf.recommended.forEachIndexed { i, row -> AppLine(desk, shelf, row, i == shelf.recommended.lastIndex) } }
    }
}

private const val OWN = "By the developer of YiuOS"
private const val FEATURED = "com.scansfer.app"

@Composable
private fun OwnLine(desk: Desk, shelf: Shelf, app: Own, last: Boolean, second: String = app.summary) = RowFrame(
    last, { desk.go("Project ${app.repo.path}") }, { AppPicture(null, app.name, own = app) }, { ProjectButton(desk, shelf, app.repo) },
) {
    Label(app.name, Yiu.row, lines = 1)
    Label(second, Yiu.second, Yiu.colors.muted, lines = 1)
    Failure(desk, app.repo.path)
}

@Composable
private fun Feature(desk: Desk, row: AppRow) {
    val app by produceState<App?>(null, row) { value = desk.store.app(row.source, row.id) }
    Feature(row.name, { desk.go("App ${row.id}") }) {
        app?.screens?.getOrNull(1)?.let { desk.link(it, row) }?.let { url ->
            rememberPicture(url, 400)?.let {
                Image(it, null, Modifier.align(Alignment.TopEnd).padding(end = 18.dp, top = 20.dp).width(122.dp).fillMaxSize().clip(RoundedCornerShape(16.dp, 16.dp)), Alignment.TopCenter, ContentScale.FillWidth)
            }
        }
    }
}

@Composable
private fun Feature(app: Own, onOpen: () -> Unit) = Feature(app.name, onOpen) {
    Image(painterResource(app.picture), null, Modifier.align(Alignment.CenterEnd).padding(end = 24.dp).size(112.dp).clip(IconShape))
}

@Composable
private fun Feature(name: String, onOpen: () -> Unit, picture: @Composable BoxScope.() -> Unit) {
    Box(Modifier.appear().fillMaxWidth().height(186.dp).clip(CardShape).background(Color(0xFF123C6B))) {
        picture()
        Column(Modifier.padding(18.dp).width(158.dp).fillMaxSize(), Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Label(name, Yiu.text(23, 28, 600), Color.White)
                Label("Send files by camera. No Wi-Fi, no cable.", Yiu.text(15, 20), Color.White)
            }
            Box(
                Modifier.height(48.dp).clip(RoundedCornerShape(50)).background(Color.White).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 22.dp),
                Alignment.Center,
            ) { Label("Read more", Yiu.button, Color(0xFF123C6B)) }
        }
    }
}

// Browse

@Composable
private fun BrowseHead(desk: Desk, on: Int) {
    ScreenTitle("Browse")
    if (desk.store.settings.uses(Sources.GITHUB)) Segments(listOf("App lists", "GitHub"), on) { desk.tab(if (it == 0) "Browse" else "GitHub") }
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun Listing(content: LazyListScope.() -> Unit) = LazyColumn(
    Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), content = content,
)

/** Rows of one white card, but only those on the screen are made. */
private fun <T> LazyListScope.cardRows(items: List<T>, key: (T) -> Any, row: @Composable (T, Boolean) -> Unit) = itemsIndexed(items, { _, item -> key(item) }) { i, item ->
    val top = if (i == 0) 24.dp else 0.dp
    val bottom = if (i == items.lastIndex) 24.dp else 0.dp
    Column(
        Modifier.animateItem(tween(Motion.QUICK), Motion.soft(), tween(90)).fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom)).background(Yiu.colors.surface)
            .padding(start = 16.dp, end = 16.dp, top = if (i == 0) 4.dp else 0.dp, bottom = if (i == items.lastIndex) 4.dp else 0.dp),
    ) { row(item, i == items.lastIndex) }
}

@Composable
private fun BrowseScreen(desk: Desk, shelf: Shelf) {
    var words by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    val found by produceState(shelf.rows, shelf.rows, words, group) { value = withContext(Dispatchers.Default) { Store.search(shelf.rows, words, group) } }
    Listing {
        item("head") {
            Column {
                BrowseHead(desk, 0)
                SearchField(words, "Search open-source apps", { words = it })
                Row(Modifier.padding(top = 12.dp, bottom = 14.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    Chip("All", group == null) { group = null }
                    for (name in Words.groups.keys) Chip(name, group == name) { group = if (group == name) null else name }
                }
                Notes(desk, shelf)
                if (shelf.rows.isNotEmpty() && found.isEmpty()) Label("Nothing found. Try another word.", modifier = Modifier.padding(6.dp))
            }
        }
        cardRows(found, { it.id }) { row, last -> AppLine(desk, shelf, row, last, from = true) }
    }
}

@Composable
private fun GitHubScreen(desk: Desk, shelf: Shelf) {
    var words by rememberSaveable { mutableStateOf("") }
    var ask by rememberSaveable { mutableStateOf("") }
    var tries by rememberSaveable { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf<String?>(null) }
    val signedIn = desk.store.settings.gitHub != null
    val found by produceState<List<Repo>?>(null, ask, tries, signedIn) {
        problem = null
        value = null
        value = try {
            withContext(Dispatchers.IO) {
                if (ask.isEmpty() && signedIn) desk.store.gitHub.starred().ifEmpty { desk.store.gitHub.search("") } else desk.store.gitHub.search(ask)
            }
        } catch (e: StoreError) {
            problem = e.message; emptyList()
        } catch (_: IOException) {
            problem = "No connection. Try again when you are online."; emptyList()
        }
    }
    Listing {
        item("head") {
            Column {
                BrowseHead(desk, 1)
                SearchField(words, "Search, or paste a link", { words = it }) {
                    val repo = Repo.parse(words)
                    if (repo != null) desk.go("Project ${repo.path}") else { ask = words.trim(); tries++ }
                }
                Label("Apps straight from their makers. Nobody checks them first.", Yiu.text(15, 21), Yiu.colors.muted, Modifier.padding(horizontal = 6.dp, vertical = 14.dp))
                if (desk.store.signIn.available && !signedIn) {
                    LinkCard("Sign in to GitHub", "Optional. Shows apps you starred.") { desk.go("SignIn") }
                    Spacer(Modifier.height(14.dp))
                }
                if (found == null) Label("Searching", Yiu.text(15, 21), Yiu.colors.muted, Modifier.padding(horizontal = 6.dp))
                problem?.let { Label(it, color = Yiu.colors.danger, modifier = Modifier.padding(6.dp).semantics { liveRegion = LiveRegionMode.Polite }) }
                if (found?.isEmpty() == true && problem == null) Label("Nothing found. Try another word, or paste a link.", modifier = Modifier.padding(6.dp))
            }
        }
        cardRows(found.orEmpty().distinctBy { it.path }, { it.path }) { repo, last ->
            RowFrame(last, { desk.go("Project ${repo.path}") }, { AppPicture(null, repo.name) }, { ProjectButton(desk, shelf, repo) }) {
                Label(repo.name, Yiu.row, lines = 1)
                Label("by ${repo.owner}", Yiu.second, Yiu.colors.muted, lines = 1)
                Failure(desk, repo.path)
            }
        }
    }
}

@Composable
private fun ProjectButton(desk: Desk, shelf: Shelf, repo: Repo) {
    val work by desk.store.work.collectAsState()
    val record = shelf.installed.find { it.repo.equals(repo.path, true) }
    val name = shelf.own.find { it.repo == repo }?.name ?: repo.name
    when (val now = work[repo.path]) {
        is Work.Downloading, is Work.Installing -> Ring((now as? Work.Downloading)?.part)
        else -> when {
            record == null && repo.path in shelf.soon -> Label("Coming soon", Yiu.second, Yiu.colors.muted)
            record == null -> PillButton("Get", name) { desk.get(repo) }
            shelf.updates.any { it.id == record.id } -> PillButton("Update", name, main = true) { desk.get(repo) }
            // A keyboard has no screen of its own to open.
            else -> if (remember(shelf, record.id) { desk.store.platform.canOpen(record.id) }) PillButton("Open", name) { desk.outside.open(record.id) }
        }
    }
}

// One app

@Composable
private fun AppHead(icon: String?, name: String, second: String, own: Own? = null) = Row(
    Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 18.dp), Arrangement.spacedBy(15.dp), Alignment.CenterVertically,
) {
    AppPicture(icon, name, 80.dp, own)
    Column {
        Label(name, Yiu.text(28, 33, 600, (-0.5).sp))
        Label(second, Yiu.text(15, 20), Yiu.colors.muted)
    }
}

/** The wide button of an app page, for every state. */
@Composable
private fun MainButton(desk: Desk, shelf: Shelf, key: String, id: String?, update: Boolean, works: Boolean, onGet: () -> Unit) {
    val work by desk.store.work.collectAsState()
    val here = remember(shelf, id) { id != null && desk.store.platform.installed(id) != null }
    when (val now = work[key]) {
        is Work.Downloading -> WideButton("Downloading ${(now.part * 100).roundToInt()}%", main = false, part = now.part) {}
        is Work.Installing -> WideButton("Installing", main = false, part = 1f) {}
        else -> when {
            here && update -> WideButton("Update", onClick = onGet)
            here -> if (desk.store.platform.canOpen(id!!)) WideButton("Open") { desk.outside.open(id) }
            works -> WideButton("Download and Install", onClick = onGet)
            else -> Label("This app does not work on this phone.", modifier = Modifier.padding(6.dp))
        }
    }
    Box(Modifier.padding(horizontal = 6.dp)) { Failure(desk, key) }
}

/** Takes the shelf so that it is drawn again when an app comes or goes. */
@Composable
private fun RemoveButton(desk: Desk, shelf: Shelf, id: String) {
    val here = remember(shelf, id) { desk.store.platform.installed(id) != null }
    if (here) {
        Spacer(Modifier.height(22.dp))
        WideButton("Remove", main = false) { desk.scope.launch { desk.store.remove(id) } }
    }
}

@Composable
private fun WhoSees(name: String, second: String, last: Boolean = true) = FactRow(Symbols.User, name, second, last)

@Composable
private fun AppScreen(desk: Desk, shelf: Shelf, id: String) = Page {
    Back(desk)
    val row = shelf.rows.find { it.id == id }
    if (row == null) Label("This app is no longer in the lists.", modifier = Modifier.padding(6.dp)) else AppDetails(desk, shelf, row)
}

@Composable
private fun AppDetails(desk: Desk, shelf: Shelf, row: AppRow) {
    val id = row.id
    val app by produceState<App?>(null, row, shelf.installed) { value = desk.store.app(row.source, id) }
    val own by produceState(emptyMap<String, String>(), id) { value = desk.store.makersWords(id) }
    val warning by produceState<String?>(null, id) { value = desk.store.makersWarning(id) }
    app?.let { AppDetails(desk, shelf, row, it, own, warning) }
}

@Composable
private fun AppDetails(desk: Desk, shelf: Shelf, row: AppRow, now: App, own: Map<String, String>, warning: String?) {
    val id = row.id
    val source = desk.store.sources.first { it.id == row.source }
    val version = remember(now) { desk.store.best(now) }
    val from = if (source.id == Sources.MAKER) "" else ", from ${source.name}"
    AppHead(desk.link(row.icon, row), row.name, if (version == null) source.name else "Version ${version.name}$from")
    val warnings = Words.warnings(id, version?.warnings.orEmpty(), warning)
    for (text in warnings) { WarningCard(text); Spacer(Modifier.height(if (text == warnings.last()) 14.dp else 8.dp)) }
    val update = shelf.updates.find { it.id == id }
    MainButton(desk, shelf, id, id, update != null, version != null) { desk.get(row) }
    update?.asks?.let { Label("The update also asks for: $it.", modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 10.dp)) }
    val text = remember(now) { AnnotatedString.fromHtml(now.description.ifEmpty { row.summary }.trim().replace("\n", "<br>")).text.trim() }
    if (text.isNotEmpty()) LongText(text)
    if (now.screens.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        for (screen in now.screens.take(8)) Box(Modifier.height(183.dp).clip(RoundedCornerShape(16.dp)).background(Yiu.colors.control)) {
            val picture = rememberPicture(desk.link(screen, row)!!, 400)
            if (picture == null) Spacer(Modifier.size(103.dp, 183.dp))
            else Image(picture, "Picture of ${row.name}", Modifier.height(183.dp).aspectRatio(picture.width.toFloat() / picture.height), contentScale = ContentScale.Crop)
        }
    }
    if (version != null) {
        SectionTitle("What it can use")
        val facts = Words.facts(version.permissions, own)
        YiuCard { facts.forEachIndexed { i, fact -> FactRow(fact.symbol, fact.title, fact.second, i == facts.lastIndex) } }
        if (version.whatsNew.isNotEmpty()) {
            SectionTitle("What is new")
            YiuCard { Label(version.whatsNew, modifier = Modifier.padding(vertical = 12.dp)) }
        }
        SectionTitle("Before it installs")
        YiuCard {
            FactRow(Symbols.Check, "The file is checked", "A file that was changed on the way will not install")
            WhoSees("Who sees the download", "${if (source.id == Sources.MAKER) "GitHub" else source.name} sees your internet address, but not who you are")
        }
    }
    if (now.sourceCode.startsWith("https://")) {
        SectionTitle("More")
        LinkCard("See the source code", "Opens in the browser") { desk.outside.browse(now.sourceCode) }
    }
    RemoveButton(desk, shelf, id)
}

/** A description, short at first. */
@Composable
private fun LongText(text: String) {
    var all by rememberSaveable { mutableStateOf(false) }
    val long = text.length > 420 || text.count { it == '\n' } > 8
    Label(text, modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 16.dp, bottom = if (long) 0.dp else 16.dp), lines = if (all || !long) Int.MAX_VALUE else 7)
    if (long) Box(
        Modifier.height(48.dp).clip(RoundedCornerShape(50)).clickable(role = Role.Button) { all = !all }.padding(horizontal = 6.dp), Alignment.Center,
    ) { Label(if (all) "Show less" else "Show all", Yiu.button, Yiu.colors.accentInk) }
}

@Composable
private fun ProjectScreen(desk: Desk, shelf: Shelf, repo: Repo) = Page {
    Back(desk)
    var problem by remember { mutableStateOf<String?>(null) }
    val about by produceState(repo, repo) { try { value = withContext(Dispatchers.IO) { desk.store.gitHub.repo(repo) } } catch (e: StoreError) { problem = e.message } catch (_: IOException) { problem = "No connection. Try again when you are online." } }
    val release by produceState<Release?>(null, repo) { try { value = desk.store.release(repo) } catch (e: StoreError) { problem = e.message } catch (_: IOException) { problem = "No connection. Try again when you are online." } }
    val own = shelf.own.find { it.repo == repo }
    if (own != null) AppHead(null, own.name, OWN, own)
    else {
        AppHead(null, about.name, "by ${about.owner}, from GitHub")
        WarningCard("Nobody checked this app. Install it only if you trust its maker.")
        Spacer(Modifier.height(14.dp))
    }
    val record = shelf.installed.find { it.repo.equals(repo.path, true) }
    when {
        release != null || record != null -> MainButton(desk, shelf, repo.path, record?.id, shelf.updates.any { it.id == record?.id }, true) { desk.get(repo) }
        own != null && problem == GitHub.NO_APP -> Label("Coming soon. The developer has not published it yet.", Yiu.body, Yiu.colors.muted, Modifier.padding(6.dp))
        problem != null -> Label(problem!!, color = Yiu.colors.danger, modifier = Modifier.padding(6.dp).semantics { liveRegion = LiveRegionMode.Polite })
        else -> Label("Looking for the newest version", color = Yiu.colors.muted, modifier = Modifier.padding(6.dp))
    }
    val text = own?.about ?: about.description
    if (text.isNotEmpty()) Label(text, modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 16.dp))
    release?.let { Label("Version ${it.name.substringAfterLast("-v").removePrefix("v")}, ${(it.asset.size + 500_000) / 1_000_000} MB", Yiu.second, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp)) }
    SectionTitle("Before it installs")
    YiuCard {
        FactRow(Symbols.Check, "The file is checked", "It must match the file GitHub lists")
        if (own?.signer != null) FactRow(Symbols.Lock, "Only from the developer", "A file signed by anyone else will not install")
        else FactRow(Symbols.Lock, "Its key is remembered", "An update from someone else will not install")
        WhoSees("Who sees the download", "GitHub sees your internet address, and your account if you signed in")
    }
    SectionTitle("More")
    LinkCard("See the source code", "Opens in the browser") { desk.outside.browse(repo.link) }
    record?.let { RemoveButton(desk, shelf, it.id) }
}

// Installed

@Composable
private fun InstalledScreen(desk: Desk, shelf: Shelf) = Page {
    ScreenTitle("Installed")
    Notes(desk, shelf)
    val waiting = shelf.installed.filter { r -> shelf.updates.any { it.id == r.id } }
    val rest = shelf.installed - waiting.toSet()
    if (waiting.isNotEmpty()) YiuCard {
        Label(if (waiting.size == 1) "1 update" else "${waiting.size} updates", Yiu.heading, modifier = Modifier.padding(top = 12.dp))
        waiting.forEachIndexed { i, record ->
            val update = shelf.updates.first { it.id == record.id }
            InstalledLine(desk, shelf, record, "${update.from} to ${update.to.removePrefix("v")}", false)
            Label(if (update.asks == null) "Asks for nothing new." else "Also asks for: ${update.asks}.", Yiu.second, modifier = Modifier.padding(top = 10.dp, bottom = 12.dp).fillMaxWidth())
        }
        if (waiting.size > 1) WideButton("Update all", Modifier.padding(bottom = 12.dp)) { for (r in waiting) desk.scope.launch { desk.store.get(r) } }
    }
    if (rest.isNotEmpty()) {
        SectionTitle("Up to date")
        YiuCard { rest.forEachIndexed { i, r -> InstalledLine(desk, shelf, r, "Version ${desk.store.platform.versionName(r.id)}", i == rest.lastIndex) } }
    }
    if (shelf.installed.isEmpty()) Label("Apps you get from the Store appear here.", modifier = Modifier.padding(6.dp))
    Spacer(Modifier.height(12.dp))
    YiuCard { AutomaticRow(desk) }
}

@Composable
private fun InstalledLine(desk: Desk, shelf: Shelf, record: org.yiuos.store.core.Record, second: String, last: Boolean) {
    val row = shelf.rows.find { it.id == record.id }
    val repo = record.repo?.let(Repo::parse)
    val own = shelf.own.find { it.repo == repo }
    when {
        own != null -> OwnLine(desk, shelf, own, last, second)
        repo != null -> RowFrame(last, { desk.go("Project ${repo.path}") }, { AppPicture(null, repo.name) }, { ProjectButton(desk, shelf, repo) }) {
            Label(repo.name, Yiu.row, lines = 1)
            Label(second, Yiu.second, Yiu.colors.muted)
            Failure(desk, repo.path)
        }
        row != null -> AppLine(desk, shelf, row, last, second = second)
        else -> RowFrame(last, {}, { AppPicture(null, record.id) }, { PillButton("Open", record.id) { desk.outside.open(record.id) } }) {
            Label(record.id, Yiu.row, lines = 1)
            Label("Its list is turned off", Yiu.second, Yiu.colors.muted)
        }
    }
}

// Settings

@Composable
private fun AutomaticRow(desk: Desk) {
    var on by remember { mutableStateOf(desk.store.settings.automatic) }
    SwitchRow("Update automatically", "Once a day, on Wi-Fi", on, last = true) { on = it; desk.store.settings.automatic = it; desk.outside.planDaily(it) }
}

@Composable
private fun SettingsScreen(desk: Desk, shelf: Shelf) = Page {
    val settings = desk.store.settings
    Back(desk)
    ScreenTitle("Store settings")
    YiuCard { AutomaticRow(desk) }
    SectionTitle("Where apps come from")
    YiuCard {
        val words = mapOf(Sources.MAKER to "Scansfer, Yoinker and more", Sources.FDROID to "Open-source apps", Sources.IZZY to "More open-source apps")
        for (source in desk.store.sources) SourceRow(desk, source.id, source.name, words[source.id].orEmpty())
        SourceRow(desk, Sources.GITHUB, "GitHub", if (desk.store.shelf.value.own.isEmpty()) "Used only when you use its apps" else "The developer's apps, and others you look for", last = true)
    }
    if (desk.store.signIn.available) {
        SectionTitle("GitHub account")
        var signedIn by remember { mutableStateOf(settings.gitHub != null) }
        if (signedIn) LinkCard("Sign out", "You are signed in on this phone") { settings.gitHub = null; signedIn = false }
        else LinkCard("Sign in", "Optional") { desk.go("SignIn") }
    }
    SectionTitle("Privacy")
    YiuCard {
        FactRow(Symbols.User, "No account needed", if (desk.store.signIn.available) "Signing in to GitHub is optional" else "There is nothing to sign in to")
        FactRow(Symbols.Silent, "No counting", "The Store sends no ID and no list of your apps", last = true)
    }
}

@Composable
private fun SourceRow(desk: Desk, id: String, name: String, second: String, last: Boolean = false) {
    var on by remember { mutableStateOf(desk.store.settings.uses(id)) }
    SwitchRow(name, second, on, last) {
        on = it
        desk.store.settings.use(id, it)
        desk.scope.launch { desk.store.show(); if (it) desk.store.look() }
    }
}

@Composable
private fun SignInScreen(desk: Desk) = Page {
    Back(desk)
    ScreenTitle("Sign in to GitHub")
    Label("You do not need this to get apps. It adds your starred apps and lets you search more often.", modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 16.dp))
    var code by remember { mutableStateOf<SignIn.Code?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(tries) {
        problem = null
        code = null
        try {
            val new = withContext(Dispatchers.IO) { desk.store.signIn.start() }
            code = new
            val token = withContext(Dispatchers.IO) { desk.store.signIn.finish(new) { delay(it * 1000) } }
            desk.store.settings.gitHub = token
            desk.back()
        } catch (e: StoreError) {
            problem = e.message
        } catch (_: IOException) {
            problem = "No connection. Try again when you are online."
        }
    }
    val now = code
    if (problem != null) {
        Label(problem!!, color = Yiu.colors.danger, modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 14.dp).semantics { liveRegion = LiveRegionMode.Polite })
        WideButton("Try again") { tries++ }
    } else {
        YiuCard {
            Label("Enter this code on GitHub", Yiu.text(15, 21), Yiu.colors.muted, Modifier.padding(top = 14.dp, bottom = 6.dp))
            Label(now?.text ?: " ", Yiu.text(34, 42, 600, 2.sp), modifier = Modifier.padding(bottom = 14.dp))
        }
        Spacer(Modifier.height(14.dp))
        WideButton("Copy code and open GitHub") { if (now != null) { desk.outside.copy(now.text); desk.outside.browse("https://github.com/login/device") } }
    }
    SectionTitle("What this shares")
    YiuCard {
        FactRow(Symbols.Lock, "Public information only", "The Store cannot see or change your private projects")
        FactRow(Symbols.User, "GitHub knows it is you", "It can connect your searches and downloads to your account")
        FactRow(Symbols.Check, "Stays on this phone", "Sign out in Store settings at any time", last = true)
    }
}
