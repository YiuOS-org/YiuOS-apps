package org.yiuos.files

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.yiuos.shared.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What Shizuku says. */
enum class Help { Missing, Asleep, Ask, Ready }

/** The pages of a document. */
interface Pages { val count: Int; fun page(number: Int, wide: Int): ImageBitmap?; /** Height by width. */ fun shape(number: Int): Float; fun close() }

/** What the screens need from Android. */
interface Outside {
    /** Files may see the storage. */ val allowed: Boolean
    fun allow()
    suspend fun picture(entry: Entry, size: Int): ImageBitmap?
    /** Opens a PDF. Null when it is damaged or has a password. */ suspend fun pages(path: String): Pages?
    fun share(paths: List<String>)
    /** With another app. */ fun open(path: String)
    fun install(path: String)
    fun print(path: String)
    /** Puts the drawn name under the last page, or in [spot] of a page, and gives the new file. [lines] are from 0 to 1 in a box of 2 by 1. */ suspend fun sign(path: String, page: Int, spot: Pair<Float, Float>, lines: List<List<Pair<Float, Float>>>): String?
    /** Lets the person choose the card or stick, so that Files may write there. */ fun card()
    /** Files can write at this place. */ fun writes(place: Place): Boolean
    fun gallery()
    fun copy(text: String)
    /** A file from the locked folder, for as long as it is looked at. */ suspend fun peek(kept: Kept): String?
    fun endPeek()
    fun notices()
    val help: Help
    /** Looks again if Shizuku is there. */
    fun helpLook()
    fun helpNow()
    fun clearCaches()
    val opened: Set<String>
}

class Stage(val model: FilesModel, val outside: Outside, val go: (String) -> Unit, val back: () -> Unit)
val LocalStage = staticCompositionLocalOf<Stage> { error("no stage") }

private val tabs = listOf(Tab("Files", Symbols.Folder), Tab("Browse", Symbols.List), Tab("Clean", Symbols.Wand)); private val keys = listOf("main", "browse", "clean")

/** [asked] is what to open from outside: "open PATH", "folder PATH", "clean" or "save". */
@Composable
fun FilesScreens(model: FilesModel, outside: Outside, asked: MutableState<String?> = remember { mutableStateOf(null) }, incoming: MutableState<Incoming?> = remember { mutableStateOf(null) }) {
    var way by rememberSaveable { mutableStateOf(listOf("main")) }; var forward by remember { mutableStateOf(true) }
    fun back() { if (way.size > 1) { forward = false; way = way.dropLast(1) } }
    val kept = rememberPlaces(way); val stage = remember(model, outside) { Stage(model, outside, { forward = true; way = way + it }, ::back) }
    LaunchedEffect(asked.value) { val ask = asked.value ?: return@LaunchedEffect; asked.value = null; forward = true; way = if (ask in keys) listOf(ask) else listOf("main", ask) }
    LaunchedEffect(outside.allowed) { if (outside.allowed) model.look(false) }
    CompositionLocalProvider(LocalStage provides stage) {
        Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
            BackHandler(way.size > 1 || way.last() != "main") { if (way.size > 1) back() else { forward = false; way = listOf("main") } }
            if (!outside.allowed) Welcome() else AnimatedContent(way.last(), Modifier.fillMaxSize(), transitionSpec = { Motion.screenIn(forward) togetherWith Motion.screenOut(forward) using null }, label = "screen") { place ->
                Box(Modifier.fillMaxSize().background(Yiu.colors.background).onlyWhile { way.last() == place }) { kept.SaveableStateProvider(place) {
                    val rest = place.substringAfter(' ', "")
                    when (place.substringBefore(' ')) { "main" -> MainScreen(); "browse" -> FolderScreen(model.main, null, true); "folder" -> FolderScreen(rest, null); "kind" -> FolderScreen(null, rest); "clean" -> CleanScreen(); "search" -> SearchScreen(); "open" -> OpenScreen(rest); "peek" -> PeekScreen(rest); "zip" -> ZipScreen(rest); "locked" -> LockedScreen(); "pin" -> PinScreen(); "bin" -> BinScreen(); "settings" -> SettingsScreen() }
                } }
            }
            if (outside.allowed && way.size == 1 && way.last() != "clean") Below(120.dp) { }
            if (outside.allowed && way.size == 1 && !choosing.value) FloatingTabs(tabs, tabs[keys.indexOf(way.last()).coerceAtLeast(0)].name, Modifier.align(Alignment.BottomCenter)) { name -> val to = tabs.indexOfFirst { it.name == name }; forward = to > keys.indexOf(way.last()); way = listOf(keys[to]) }
            model.task?.let { task -> TaskBar(task, model::stop) }
            Sheets(incoming.value, { incoming.value = null }) { all -> PlaceSheet("Save ${files(all.names.size)}", all.names.first() + if (all.names.size > 1) " and more" else "", emptyList(), "${model.main}/Download", false) { to, _ -> incoming.value = null; all.save(to) } }
        }
    }
}
/** Files that another app gives. */ class Incoming(val names: List<String>, val save: (String) -> Unit)
/** The bar with what to do with the chosen files is in the place of the tabs. */ internal val choosing = mutableStateOf(false)

@Composable
private fun BoxScope.TaskBar(task: Task, stop: () -> Unit) = Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 104.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Yiu.colors.ink).padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Label(task.title, Yiu.text(15, 20, 600), Yiu.colors.background, lines = 1)
        Box(Modifier.padding(top = 5.dp, end = 12.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(Yiu.colors.background.copy(alpha = .25f)).semantics { progressBarRangeInfo = if (task.part > 0) ProgressBarRangeInfo(task.part, 0f..1f) else ProgressBarRangeInfo.Indeterminate }) { Box(Modifier.fillMaxWidth(task.part.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(Color(0xFFE8642C))) }
    }
    TextButton("Stop", Yiu.colors.background, onClick = stop)
}

@Composable
private fun BoxScope.Welcome() = Column(Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    val stage = LocalStage.current
    Box(Modifier.size(84.dp).clip(RoundedCornerShape(28.dp)).background(look(Kind.Folder).second), Alignment.Center) { Symbol(Symbols.Folder, 42.dp, look(Kind.Folder).third) }
    Label("Files", Yiu.text(30, 36, 600), modifier = Modifier.padding(top = 18.dp).semantics { heading() })
    Label("To show your files, Android asks you once if Files may see them. Files has no internet permission, so nothing can leave the phone.", color = Yiu.colors.muted, modifier = Modifier.padding(top = 8.dp, bottom = 22.dp), align = TextAlign.Center)
    WideButton("Allow", Modifier.fillMaxWidth()) { stage.outside.allow() }
}

/** The symbol, its background and its colour. */
fun look(kind: Kind): Triple<Symbols, Color, Color> = when (kind) {
    Kind.Folder -> Triple(Symbols.Folder, Color(0xFFFFE0C9), Color(0xFF8A2C05)); Kind.Picture -> Triple(Symbols.Photo, Color(0xFFCFE6F7), Color(0xFF0B4468)); Kind.Video -> Triple(Symbols.Video, Color(0xFFE6DCF8), Color(0xFF46287F)); Kind.Music -> Triple(Symbols.Tune, Color(0xFFFBD8E6), Color(0xFF7A1745))
    Kind.Pdf -> Triple(Symbols.Page, Color(0xFFF9D9D5), Color(0xFF8C1D18)); Kind.Document -> Triple(Symbols.Words, Color(0xFFD6E4FB), Color(0xFF123F7D)); Kind.Archive -> Triple(Symbols.Zip, Color(0xFFEFE0C4), Color(0xFF5C4200)); Kind.App -> Triple(Symbols.Box, Color(0xFFD3ECDD), Color(0xFF0D4F30)); Kind.Other -> Triple(Symbols.Page, Color(0xFFE2E3E9), Color(0xFF3A3C45))
}

@Composable
fun Tile(symbol: Symbols, back: Color, ink: Color, size: Dp = 44.dp) = Box(Modifier.size(size).clip(RoundedCornerShape(14.dp)).background(back), Alignment.Center) { Symbol(symbol, size * .52f, ink) }
/** A small picture of the file, or the symbol of its kind. */
@Composable
fun FileTile(entry: Entry, size: Dp = 44.dp) {
    val outside = LocalStage.current.outside; val shows = entry.kind == Kind.Picture || entry.kind == Kind.Video || entry.kind == Kind.App
    val picture by produceState<ImageBitmap?>(null, entry) { if (shows) value = outside.picture(entry, if (size > 60.dp) 220 else 128) }
    val (symbol, back, ink) = look(entry.kind); val now = picture; if (now == null) Tile(symbol, back, ink, size) else Image(now, null, Modifier.size(size).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop)
}

private val clock = DateTimeFormatter.ofPattern("H:mm", Locale.UK); private val day = DateTimeFormatter.ofPattern("d MMMM", Locale.UK); private val year = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)
fun date(at: Long, today: LocalDate = LocalDate.now()): String { val then = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()); val date = then.toLocalDate(); return when { at <= 0 -> ""; date == today -> "today at ${clock.format(then)}"; date == today.minusDays(1) -> "yesterday"; date.year == today.year -> day.format(date); else -> year.format(date) } }
@Composable fun about(entry: Entry): String { val model = LocalStage.current.model; if (!entry.folder) return listOf(megabytes(entry.size), date(entry.at)).filter { it.isNotEmpty() }.joinToString(", "); val count by produceState(-1, entry, model.turn) { value = model.inside(entry.path) }; return if (count < 0) "" else if (count == 0) "Empty" else files(count) }
@Composable fun named(entry: Entry) = if (LocalStage.current.model.options.endings || entry.folder || entry.ending.isEmpty()) entry.name else entry.name.dropLast(entry.ending.length + 1).ifEmpty { entry.name }

@Composable
fun FileRow(entry: Entry, last: Boolean = false, second: String? = null, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().rowLine(last).clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(vertical = 5.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
    FileTile(entry); Column(Modifier.weight(1f)) { Label(named(entry), Yiu.text(17, 22, 600), lines = 1); Label(second ?: about(entry), Yiu.text(14, 19), Yiu.colors.muted, lines = 1) }
}
/** Opens what was tapped, in the way that fits it. */
fun Stage.show(entry: Entry) = when { entry.folder -> go("folder ${entry.path}"); entry.kind == Kind.Pdf || entry.kind == Kind.Picture && entry.ending !in setOf("svg", "dng", "bmp") || entry.ending in Entry.texts -> go("open ${entry.path}"); entry.ending == "zip" || entry.ending == "jar" -> go("zip ${entry.path}"); entry.ending == "apk" -> outside.install(entry.path); else -> outside.open(entry.path) }

@Composable
fun Modifier.inCard(first: Boolean, last: Boolean) = this.clip(RoundedCornerShape(if (first) 24.dp else 0.dp, if (first) 24.dp else 0.dp, if (last) 24.dp else 0.dp, if (last) 24.dp else 0.dp)).background(Yiu.colors.surface)
@Composable
fun Page(modifier: Modifier = Modifier, bottom: Dp = 120.dp, content: LazyListScope.() -> Unit) = LazyColumn(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottom + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), content = content)
@Composable
fun BoxScope.Below(high: Dp, content: @Composable BoxScope.() -> Unit) = Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to Yiu.colors.background.copy(alpha = 0f), .55f to Yiu.colors.background)).navigationBarsPadding().height(high), Alignment.BottomCenter, content = content)
@Composable fun Small(text: String, modifier: Modifier = Modifier) = Label(text, Yiu.text(14, 20), Yiu.colors.muted, modifier.padding(horizontal = 6.dp))
@Composable fun Nothing(text: String) = Label(text, color = Yiu.colors.muted, modifier = Modifier.fillMaxWidth().padding(vertical = 70.dp, horizontal = 20.dp), align = TextAlign.Center)
@Composable fun Act(symbol: Symbols, name: String, scope: RowScope, color: Color = Yiu.colors.ink, onClick: () -> Unit) = with(scope) { Column(Modifier.weight(1f).height(54.dp).tapped(RoundedCornerShape(27.dp), Color.Transparent, onClick = onClick), Arrangement.Center, Alignment.CenterHorizontally) { Symbol(symbol, 23.dp, color); Label(name, Yiu.text(12, 16, 600).capped(), color, lines = 1) } }

private val pictures = Color(0xFF2A7FC0); private val videos = Color(0xFF7B5CC9); private val music = Color(0xFFC23B74); private val rest = Color(0xFFB53E0C)

@Composable
private fun MainScreen() {
    val stage = LocalStage.current; val model = stage.model; val main = model.places.firstOrNull { it.main }
    Page {
        item { ScreenTitle("Files") { RoundButton(Symbols.Search, "Search") { stage.go("search") }; RoundButton(Symbols.Settings, "Settings") { stage.go("settings") } } }
        if (main != null) item { YiuCard {
            val used = (main.size - main.free).coerceAtLeast(0); val parts = listOf("Pictures", "Videos", "Music").map { model.size(it) ?: 0 }; val all = (parts + (used - parts.sum()).coerceAtLeast(0)).zip(listOf(pictures, videos, music, rest))
            Column(Modifier.padding(vertical = 12.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) { Label("This phone", Yiu.text(17, 22, 600)); Label("${megabytes(main.free)} free of ${megabytes(main.size)}", Yiu.text(15, 20), Yiu.colors.muted) }
                Row(Modifier.padding(vertical = 11.dp).fillMaxWidth().height(14.dp).clip(CircleShape).background(Yiu.colors.control).semantics { contentDescription = "${megabytes(used)} of ${megabytes(main.size)} used" }, Arrangement.spacedBy(2.dp)) { for ((size, color) in all) if (size > main.size / 200) Box(Modifier.weight(size.toFloat()).fillMaxHeight().background(color)); if (main.free > 0) Spacer(Modifier.weight(main.free.toFloat())) }
                @OptIn(ExperimentalLayoutApi::class) FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) { for ((name, color) in listOf("Pictures" to pictures, "Videos" to videos, "Music" to music, "Apps and the rest" to rest)) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Box(Modifier.size(9.dp).clip(CircleShape).background(color)); Label(name, Yiu.text(13, 18), Yiu.colors.muted) } }
            }
        } }
        item { Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) { for (two in listOf(Triple("Pictures", Kind.Picture, null) to Triple("Videos", Kind.Video, null), Triple("Music", Kind.Music, null) to Triple("Documents", Kind.Document, null), Triple("Downloads", Kind.Folder, Symbols.Save) to Triple("Archives", Kind.Archive, null))) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((name, kind, symbol) in two.toList()) Row(Modifier.weight(1f).tapped(RoundedCornerShape(22.dp), Yiu.colors.surface) { stage.go(if (name == "Downloads") "folder ${model.main}/Download" else "kind $name") }.padding(10.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
            val (own, back, ink) = look(kind); Tile(symbol ?: own, back, ink); Column { Label(name, Yiu.text(16, 21, 600).capped(), lines = 1); Label(model.size(name)?.let(::megabytes) ?: "…", Yiu.text(14, 18), Yiu.colors.muted, lines = 1) }
        } } } }
        val recent = model.recent; if (recent.isNotEmpty()) { item { SectionTitle("Recent") }; item { YiuCard { recent.forEachIndexed { i, entry -> FileRow(entry, i == recent.lastIndex) { stage.show(entry) } } } } }
        if (model.options.top.isNotEmpty()) { item { SectionTitle("My folders") }; item { YiuCard { model.options.top.forEachIndexed { i, path -> LinkRow(path.substringAfterLast('/'), model.said(path), symbol = Symbols.Folder, last = i == model.options.top.lastIndex) { stage.go("folder $path") } } } } }
        item { SectionTitle("Places") }
        item { YiuCard {
            for (place in model.places.filter { !it.main }) LinkRow(place.name, if (place.size > 0) "${megabytes(place.free)} free of ${megabytes(place.size)}" else "Opened for Files", symbol = if ("card" in place.name) Symbols.Card else Symbols.Usb) { stage.go("folder ${place.root}") }
            LinkRow("USB stick or other card", "Plug it in, then choose it here", symbol = Symbols.Usb) { stage.outside.card() }
            if (model.options.more && stage.outside.help == Help.Ready) { LinkRow("Files of apps", "Android/data, through Shizuku", symbol = Symbols.Box) { stage.go("folder ${model.main}/Android/data") }; LinkRow("The whole phone", "Everything the Android shell can see", symbol = Symbols.Folder) { stage.go("folder /") } }
            LinkRow("Locked folder", if (model.locker.ready) "Opens with your PIN" else "Encrypted, with a PIN of its own", symbol = Symbols.Lock) { stage.go("locked") }
            LinkRow("Bin", if (model.bin.isEmpty()) "Empty" else "${files(model.bin.size)}, ${megabytes(model.bin.sumOf { it.size })}", symbol = Symbols.Delete, last = true) { stage.go("bin") }
        } }
    }
}

/** A folder at [path], or all files of one [kind]. */
@Composable
private fun FolderScreen(path: String?, kind: String?, tab: Boolean = false) {
    val stage = LocalStage.current; val model = stage.model; val outside = stage.outside
    var here by rememberSaveable { mutableStateOf(path) }; var first by rememberSaveable { mutableStateOf(model.options.first) }; var grid by rememberSaveable { mutableStateOf(model.options.pictures || kind == "Pictures" || kind == "Videos") }
    var picked by rememberSaveable { mutableStateOf(emptyList<String>()) }; var sheet by rememberSaveable { mutableStateOf<String?>(null) }; var undo by remember { mutableStateOf<List<Gone>?>(null) }; var loaded by remember { mutableStateOf(false) }
    val list by produceState<List<Entry>?>(null, here, first, model.turn, model.all, model.options.hidden, outside.help) { value = if (kind != null) model.kind(kind, first) else model.folder(here!!, first); loaded = true }
    val shown = list.orEmpty(); val chosen = shown.filter { it.path in picked }; val on = chosen.isNotEmpty(); val place = here?.let(model::place)
    DisposableEffect(on) { choosing.value = on; onDispose { choosing.value = false } }
    fun pick(entry: Entry) { picked = if (entry.path in picked) picked - entry.path else picked + entry.path }
    fun tap(entry: Entry) = if (on) pick(entry) else if (entry.folder && tab) { here = entry.path; loaded = false } else stage.show(entry)
    val up = tab && here != path; BackHandler(up) { here = here!!.substringBeforeLast('/') }; BackHandler(on) { picked = emptyList() }
    Box(Modifier.fillMaxSize()) {
        Page {
            item("top") { if (on) Row(Modifier.padding(top = 6.dp, bottom = 2.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) { Label("${chosen.size} chosen", Yiu.text(20, 26, 600), modifier = Modifier.weight(1f).padding(start = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }); if (chosen.size < shown.size) TextButton("All") { picked = shown.map { it.path } }; RoundButton(Symbols.Close, "Stop choosing") { picked = emptyList() } }
                else Row(verticalAlignment = Alignment.CenterVertically) { if (!tab) BackLink("Files", stage.back) else if (up) BackLink("Up") { here = here!!.substringBeforeLast('/') }; Spacer(Modifier.weight(1f)); if (kind == null) { RoundButton(Symbols.Plus, "New folder") { sheet = "new" }; Spacer(Modifier.width(8.dp)); RoundButton(Symbols.More, "More") { sheet = "more" } } } }
            item("title") { ScreenTitle(kind ?: if (here == place?.root) place!!.name else model.name(here!!)) { RoundButton(if (grid) Symbols.List else Symbols.Grid, if (grid) "Show as a list" else "Show as pictures") { grid = !grid } } }
            item("path") { Small(if (kind != null) "Everywhere on this phone" else model.said(here!!), Modifier.padding(bottom = 10.dp)) }
            item("order") { Row(Modifier.padding(bottom = 12.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (each in First.entries) Chip(each.name, each == first) { first = each } } }
            if (place != null && !place.main && !outside.writes(place)) item("card") { Box(Modifier.padding(bottom = 10.dp)) { LinkCard("Let Files write on this card", "Android asks once. Until then you can only look and copy.") { outside.card() } } }
            if (loaded && list == null) item("shut") { Nothing(if ("/Android/" in here.orEmpty()) "Android keeps this folder to itself." else "This folder cannot be opened.") }
            else if (loaded && shown.isEmpty()) item("none") { Nothing(if (kind != null && model.all == null) "Looking through the phone" else "Nothing here") }
            if (!grid) itemsIndexed(shown, key = { _, entry -> entry.path }) { i, entry -> val sel = entry.path in picked
                Row(Modifier.fillMaxWidth().inCard(i == 0, i == shown.lastIndex).padding(horizontal = 6.dp).padding(top = if (i == 0) 6.dp else 0.dp, bottom = if (i == shown.lastIndex) 6.dp else 0.dp).clip(RoundedCornerShape(18.dp)).background(if (sel) Yiu.colors.control else Color.Transparent).combinedClickable(role = Role.Button, onLongClickLabel = "Choose", onLongClick = { pick(entry) }) { tap(entry) }.semantics { selected = sel }.heightIn(min = 60.dp).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                    Box(Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = "Choose") { pick(entry) }.semantics { contentDescription = (if (sel) "Leave out " else "Choose ") + entry.name }) { FileTile(entry) }
                    Column(Modifier.weight(1f)) { Label(named(entry), Yiu.text(17, 22, 600), lines = 1); Label(about(entry), Yiu.text(14, 19), Yiu.colors.muted, lines = 1) }
                    if (sel) Tick() else if (on) Box(Modifier.size(22.dp).border(2.dp, Yiu.colors.muted, CircleShape))
                } }
            else itemsIndexed(shown.chunked(3), key = { _, row -> row[0].path }) { _, row -> Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) { for (entry in row) { val sel = entry.path in picked
                Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(Yiu.colors.surface).then(if (sel) Modifier.border(2.dp, Yiu.colors.accent, RoundedCornerShape(20.dp)) else Modifier).combinedClickable(role = Role.Button, onLongClickLabel = "Choose", onLongClick = { pick(entry) }) { tap(entry) }.semantics { selected = sel }.padding(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 10.dp), Arrangement.spacedBy(7.dp), Alignment.CenterHorizontally) { FileTile(entry, 76.dp); Label(named(entry), Yiu.text(13, 17, 600), lines = 1, align = TextAlign.Center) } }; repeat(3 - row.size) { Spacer(Modifier.weight(1f)) } } }
            if (shown.isNotEmpty() && !on) item("hint") { Small(if (grid) "Hold a file to choose it." else "Tap the picture in front of a name to choose it.", Modifier.padding(top = 10.dp)) }
        }
        if (on) Below(120.dp) { Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 28.dp).clip(CircleShape).background(Yiu.colors.surface).padding(4.dp).fillMaxWidth()) {
            val paths = chosen.map { it.path }
            Act(Symbols.Share, "Share", this) { outside.share(paths); picked = emptyList() }; Act(Symbols.Folder, "Move", this) { sheet = "move" }
            if (chosen.size == 1) Act(Symbols.Edit, "Rename", this) { sheet = "name" } else Act(Symbols.Zip, "Zip", this) { model.zip(paths, here ?: chosen[0].parent); picked = emptyList() }
            Act(Symbols.Lock, "Lock", this) { sheet = "lock" }; Act(Symbols.Delete, "Delete", this, Yiu.colors.danger) { if (model.options.days == 0) sheet = "delete" else { model.delete(paths) { if (it.isNotEmpty()) undo = it }; picked = emptyList() } }
        } }
        UndoBar(undo?.let { "${files(it.size)} in the bin" }, { undo?.let(model::back); undo = null }, bottom = 110.dp) { undo = null }
    }
    Sheets(sheet, { sheet = null }) { what -> val paths = chosen.map { it.path }
        when (what) {
            "move" -> { val bytes by produceState(0L, paths) { value = model.weigh(chosen) }; PlaceSheet("Move ${files(paths.size)}", "${megabytes(bytes)} together", paths, here ?: chosen.firstOrNull()?.parent ?: model.main, true) { to, copy -> sheet = null; picked = emptyList(); model.move(paths, to, copy) } }
            "new" -> NameSheet("New folder", "", "Make the folder") { sheet = null; model.make(here!!, it) }
            "name" -> chosen.firstOrNull()?.let { entry -> NameSheet("Rename", entry.name, "Rename") { sheet = null; picked = emptyList(); model.rename(entry.path, it) }; LinkRow("Make a ZIP archive", symbol = Symbols.Zip, last = true) { sheet = null; picked = emptyList(); model.zip(paths, entry.parent) } }
            "lock" -> { SheetTitle("Lock ${files(paths.size)}?"); Label("They are encrypted and move out of this folder. Only Files can open them, with your PIN. If you remove Files or forget the PIN, they are lost.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 16.dp)); WideButton("Lock", Modifier.fillMaxWidth()) { sheet = null; picked = emptyList(); model.toLock = paths; if (model.locker.open) model.lock() else stage.go("locked") } }
            "delete" -> { SheetTitle("Delete ${files(paths.size)} for ever?"); Label("The bin is off, so they cannot come back.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 16.dp)); WideButton("Delete", Modifier.fillMaxWidth()) { sheet = null; picked = emptyList(); model.delete(paths) } }
            "more" -> { val top = here!! in model.options.top; SheetTitle(model.name(here!!)); MenuRow(Symbols.Star, if (top) "Take away from the first page" else "Show on the first page") { sheet = null; model.set { copy(top = if (top) this.top - here!! else this.top + here!!) } }; MenuRow(Symbols.Zip, "Make a ZIP archive of it") { sheet = null; model.zip(listOf(here!!), if (here == place?.root) here!! else here!!.substringBeforeLast('/')) }; MenuRow(Symbols.Eye, if (model.options.hidden) "Do not show hidden files" else "Show hidden files", last = true) { sheet = null; model.set { copy(hidden = !hidden) } } }
        }
    }
}
@Composable fun Tick() = Box(Modifier.size(26.dp).pop().clip(CircleShape).background(Color(0xFFB53E0C)), Alignment.Center) { Symbol(Symbols.Check, 16.dp, Color.White) }

@Composable
fun ColumnScope.NameSheet(title: String, old: String, button: String, done: (String) -> Unit) { var typed by rememberSaveable { mutableStateOf(old) }; SheetTitle(title); Field("Name", typed, "Name") { typed = it }; Spacer(Modifier.height(14.dp)); WideButton(button, Modifier.fillMaxWidth()) { if (typed.isNotBlank()) done(typed) } }

/** Where to: goes through the folders of all places. */
@Composable
fun ColumnScope.PlaceSheet(title: String, second: String, moving: List<String>, start: String, move: Boolean, done: (String, Boolean) -> Unit) {
    val stage = LocalStage.current; val model = stage.model; var here by rememberSaveable { mutableStateOf(start) }; var new by rememberSaveable { mutableStateOf(false) }; var typed by rememberSaveable { mutableStateOf("") }; var sure by rememberSaveable { mutableStateOf(false) }
    val root = model.place(here)?.root; val folders by produceState(emptyList<Entry>(), here, model.turn) { value = model.folder(here, First.Name).orEmpty().filter { it.folder && it.path !in moving } }
    SheetTitle(title); Label(second, Yiu.second, Yiu.colors.muted, Modifier.padding(bottom = 12.dp), lines = 1)
    if (model.places.size > 1) Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) { for (place in model.places.take(3)) Box(Modifier.weight(1f).tapped(CircleShape, if (place.root == root) Yiu.colors.accent else Yiu.colors.control) { here = place.root }.semantics { selected = place.root == root }.height(48.dp), Alignment.Center) { Label(place.name, Yiu.text(15, 20, 600).capped(), if (place.root == root) Color.White else Yiu.colors.ink, lines = 1) } }
    Label(model.said(here), Yiu.text(15, 20, 600), modifier = Modifier.padding(vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, lines = 2)
    Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
        if (here != root && root != null) MenuRow(Symbols.Back, "Up") { here = here.substringBeforeLast('/') }
        for (folder in folders) MenuRow(Symbols.Folder, folder.name) { here = folder.path }
        if (new) Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Field("Name of the folder", typed, "Name") { typed = it } }; PillButton("Make", main = true) { model.make(here, typed) { here = it; new = false; typed = "" } } } else MenuRow(Symbols.Plus, "New folder", last = true) { new = true }
    }
    val name = if (here == root) model.place(here)?.name.orEmpty() else model.name(here); val many = move && model.options.ask && moving.size > 20
    Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) { if (move) WideButton("Copy", Modifier.weight(.7f), main = false) { done(here, true) }; WideButton(if (sure) "Really move ${moving.size}?" else if (move) "Move to $name" else "Save in $name", Modifier.weight(1f)) { if (many && !sure) sure = true else done(here, false) } }
}
