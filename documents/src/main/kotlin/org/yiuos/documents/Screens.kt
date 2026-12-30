package org.yiuos.documents

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.Closeable
import java.io.File
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.*

/** The pages of a PDF file, drawn by Android. */
interface Leaves : Closeable { val count: Int; /** High for each part wide. */ fun shape(number: Int): Float; fun page(number: Int, wide: Int): ImageBitmap? }
enum class Bring { Pictures, Papers, Any }

/** What the screens ask of Android. */
interface Outside {
    val allowed: Boolean
    fun allow()
    suspend fun leaves(path: String): Leaves?
    fun share(files: List<File>)
    fun print(path: String)
    /** Opens Camera, which makes a clean PDF of a paper. */ fun scan()
    /** Lets the person choose files with Android's own window. */
    fun pick(what: Bring, done: (List<File>) -> Unit)
    fun awake(on: Boolean)
    /** No pictures of the screen while papers are open. */ fun secret(on: Boolean)
    /** What lies under the clock at the top is dark or light. Null is as in the rest of the app. */ fun bars(dark: Boolean?)
    fun notices()
    fun later(work: suspend () -> Unit)
}

class Stage(val model: DocsModel, val outside: Outside, val go: (String) -> Unit, val swap: (String) -> Unit, val back: () -> Unit)
val LocalStage = staticCompositionLocalOf<Stage> { error("no stage") }

/** A search field that a screen reader can name. */
@Composable fun Find(value: String, hint: String, change: (String) -> Unit) = SearchField(value, hint, change, Modifier.semantics { contentDescription = hint })

/** Writes at once: the keyboard opens with the sheet. */
@Composable fun ready(): Modifier { val focus = remember { FocusRequester() }; LaunchedEffect(Unit) { delay(120); try { focus.requestFocus() } catch (_: IllegalStateException) { } }; return Modifier.focusRequester(focus) }

/** The colours of a kind of document. */
val Type.look: Triple<Symbols, Color, Color> get() = when (this) { Type.Pdf -> Triple(Symbols.Page, Color(0xFFFBDAD7), Color(0xFF7C1712)); Type.Word -> Triple(Symbols.Letter, Color(0xFFDBE6F8), Color(0xFF173F78)); Type.Sheet -> Triple(Symbols.Table, Color(0xFFD3EBDC), Color(0xFF11492F)); Type.Book -> Triple(Symbols.Book, Color(0xFFE6DEF7), Color(0xFF46297F)); Type.Text -> Triple(Symbols.Note, Color(0xFFE6E6EC), Color(0xFF3C3F4A)) }
val Sand = Color(0xFFFBE0D2); val Bark = Color(0xFF7A2A08)
@Composable fun Tile(symbol: Symbols, back: Color, ink: Color) = Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(back), Alignment.Center) { Symbol(symbol, 22.dp, ink) }

/** [asked] is a place to open from outside, for example "read PATH". */
@Composable
fun DocsScreens(model: DocsModel, outside: Outside, asked: MutableState<String?> = remember { mutableStateOf(null) }) {
    var way by rememberSaveable { mutableStateOf(listOf("main")) }; val kept = rememberPlaces(way); var forward by remember { mutableStateOf(true) }
    fun back() { if (way.size > 1) { forward = false; way = way.dropLast(1) } }
    val stage = remember(model, outside) { Stage(model, outside, { forward = true; way = way + it }, { forward = true; way = way.dropLast(1) + it }, ::back) }
    LaunchedEffect(asked.value) { val ask = asked.value ?: return@LaunchedEffect; asked.value = null; forward = true; way = if (ask == "main") listOf(ask) else listOf("main", ask) }
    CompositionLocalProvider(LocalStage provides stage) { Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
        BackHandler(way.size > 1) { back() }
        AnimatedContent(way.last(), Modifier.fillMaxSize(), transitionSpec = { Motion.screenIn(forward) togetherWith Motion.screenOut(forward) using null }, label = "screen") { place ->
            Box(Modifier.fillMaxSize().background(Yiu.colors.background).onlyWhile { way.last() == place }) { kept.SaveableStateProvider(place) {
                val rest = place.substringAfter(' ', "")
                when (place.substringBefore(' ')) {
                    "main" -> MainScreen()
                    "read" -> ReadScreen(rest)
                    "text" -> TextOf(rest.substringAfter(' '), rest.substringBefore(' ').toIntOrNull() ?: 0, false)
                    "listen" -> TextOf(rest.substringAfter(' '), rest.substringBefore(' ').toIntOrNull() ?: 0, true)
                    "mark" -> MarkScreen(rest.substringAfter(' '), rest.substringBefore(' ').toIntOrNull() ?: 0)
                    "fill" -> FillScreen(rest.substringAfter(' '), rest.substringBefore(' ').toIntOrNull() ?: 0)
                    "pages" -> PagesScreen(rest)
                    "search" -> SearchScreen()
                    "papers" -> PapersScreen("")
                    "folder" -> PapersScreen(rest)
                    "settings" -> SettingsScreen()
                    "look" -> LookScreen()
                    "signs" -> SignsScreen()
                    "pin" -> PinScreen()
                }
            } }
        }
    } }
}

@Composable
fun MainScreen() {
    val stage = LocalStage.current; val model = stage.model; var kind by rememberSaveable { mutableStateOf<Type?>(null) }; var sheet by rememberSaveable { mutableStateOf<String?>(null) }; var gone by remember { mutableStateOf(false) }; val scope = rememberCoroutineScope()
    val all = model.items.filter { kind == null || it.type == kind }
    Box(Modifier.fillMaxSize()) {
        Page {
            item { ScreenTitle("Documents") { RoundButton(Symbols.Lock, "Your papers") { stage.go("papers") }; Spacer(Modifier.width(8.dp)); RoundButton(Symbols.Settings, "Settings") { stage.go("settings") } } }
            item { Row(Modifier.fillMaxWidth().height(54.dp).tapped(CircleShape, Yiu.colors.surface) { stage.go("search") }.padding(horizontal = 18.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Symbol(Symbols.Search, 20.dp, Yiu.colors.muted); Label("Words inside your documents", color = Yiu.colors.muted, lines = 1) } }
            model.reading?.let { item(key = "reading") { GoOn(it) { stage.go("read ${it.path}") } } }
            item { Row(Modifier.padding(top = 12.dp).fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { Chip("All", kind == null) { kind = null }; for (each in Type.entries) Chip(each.shown, kind == each) { kind = each } } }
            when {
                !stage.outside.allowed && all.isEmpty() -> item { Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp)) { YiuCard { FactRow(Symbols.Folder, "Your documents show up here", "For that, Documents has to look through the files on this phone. It has no internet permission, so nothing leaves it.", true) }; WideButton("Let it look", Modifier.fillMaxWidth()) { stage.outside.allow() }; WideButton("Open one document", Modifier.fillMaxWidth(), main = false) { stage.outside.pick(Bring.Any) { some -> some.firstOrNull()?.let { stage.go("read ${it.path}") } } } } }
                all.isEmpty() -> if (model.ready) item { Nothing(if (kind == null) "Nothing in Documents and Downloads yet. Tap + to scan a paper or to open a document." else "None of this kind yet.") }
                else -> { item { SectionTitle("Lately") }; itemsIndexed(all, key = { _, it -> it.path }) { i, item -> DocRow(item, model.about(item), i == 0, i == all.lastIndex, { sheet = "one ${item.path}" }) { stage.go("read ${item.path}") } } }
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 22.dp, bottom = 34.dp).size(64.dp).tapped(RoundedCornerShape(24.dp), Yiu.colors.accent, label = "New") { sheet = "new" }.semantics { contentDescription = "New" }, Alignment.Center) { Symbol(Symbols.Plus, 28.dp, Color.White) }
        UndoBar(if (gone) "Deleted" else null, { gone = false; scope.launch { model.undo() } }) { gone = false }
    }
    Sheets(sheet, { sheet = null }) { what -> when {
        what == "new" -> NewSheet { sheet = it }
        what == "together" -> TogetherSheet { sheet = null }
        what.startsWith("one ") -> model.items.find { it.path == what.drop(4) }?.let { DocSheet(it, { sheet = null }) { sheet = null; stage.outside.later { model.delete(it.path); gone = true } } }
    } }
}

@Composable
private fun GoOn(item: Item, open: () -> Unit) {
    val model = LocalStage.current.model; val cover by produceState<ImageBitmap?>(null, item) { if (item.type == Type.Book) value = withContext(Dispatchers.IO) { try { Read.book(item.file).run { cover?.let(::picture) }?.let { small(it, 300) } } catch (_: java.io.IOException) { null } } }
    Row(Modifier.padding(top = 12.dp).fillMaxWidth().tapped(CardShape, Yiu.colors.surface, onClick = open).padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        val shape = RoundedCornerShape(6.dp, 12.dp, 12.dp, 6.dp); val now = cover
        if (now != null) Image(now, null, Modifier.size(58.dp, 80.dp).clip(shape), contentScale = ContentScale.Crop) else Box(Modifier.size(58.dp, 80.dp).clip(shape).background(Color(0xFF1F6F8B)).padding(horizontal = 5.dp, vertical = 9.dp)) { Label(item.name, Yiu.text(10, 12, 700).capped(1f), Color.White, lines = 5) }
        Column(Modifier.weight(1f)) {
            Label("Go on reading", Yiu.text(14, 19), Yiu.colors.muted); Label(item.name, Yiu.text(18, 23, 600), lines = 2)
            Box(Modifier.padding(top = 9.dp, bottom = 6.dp).fillMaxWidth().height(6.dp).clip(CircleShape).background(Yiu.colors.control)) { Box(Modifier.fillMaxHeight().fillMaxWidth(model.part(item)).clip(CircleShape).background(Yiu.colors.accentInk)) }
            Label(model.seen[item.path]?.let { "Page ${it.page} of ${it.pages}" }.orEmpty(), Yiu.text(14, 19), Yiu.colors.muted)
        }
    }
}
/** A picture that is not larger than needed. */
fun small(bytes: ByteArray, size: Int): ImageBitmap? = try { android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))) { decoder, info, _ -> val by = maxOf(info.size.width, info.size.height) / size; if (by > 1) decoder.setTargetSampleSize(by) }.asImageBitmap() } catch (_: java.io.IOException) { null } catch (_: OutOfMemoryError) { null }

@Composable
fun DocRow(item: Item, second: String, first: Boolean, last: Boolean, hold: (() -> Unit)? = null, open: () -> Unit) {
    val (symbol, back, ink) = item.type.look
    Box(Modifier.fillMaxWidth().inCard(first, last).combinedClickable(onLongClickLabel = "More", onLongClick = hold, onClick = open).padding(horizontal = 16.dp)) { Row(Modifier.fillMaxWidth().rowLine(last).heightIn(min = 60.dp).padding(vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Tile(symbol, back, ink); Column(Modifier.weight(1f)) { Label(item.name, Yiu.text(17, 22, 600), lines = 1); Label(second, Yiu.text(14, 19), Yiu.colors.muted, lines = 1) }; Symbol(Symbols.Forward, 18.dp, Yiu.colors.muted) } }
}

@Composable
private fun ColumnScope.DocSheet(item: Item, close: () -> Unit, delete: () -> Unit) {
    val stage = LocalStage.current; val model = stage.model; SheetTitle(item.name); Label(item.path.substringBeforeLast('/').substringAfterLast('/') + ", " + megabytes(item.size), Yiu.text(14, 20), Yiu.colors.muted, Modifier.padding(bottom = 6.dp))
    MenuRow(Symbols.Share, "Share") { close(); stage.outside.later { model.toShare(item.path)?.let { stage.outside.share(listOf(it)) } } }
    if (item.type == Type.Pdf) { MenuRow(Symbols.Page, "Pages and more") { close(); stage.go("pages ${item.path}") }; MenuRow(Symbols.Lock, "Keep it with your papers", second = "A copy behind your PIN") { close(); stage.go("papers"); model.waiting = listOf(item.file) } }
    MenuRow(Symbols.Delete, "Delete", true, Yiu.colors.danger, onClick = delete)
}
fun megabytes(size: Long): String = if (size < 1_000_000) "${maxOf(size / 1000, 1)} KB" else "%.1f MB".format(Locale.ENGLISH, size / 1e6)

@Composable
fun BigRow(symbol: Symbols, back: Color, ink: Color, title: String, second: String, last: Boolean = false, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).rowLine(last).heightIn(min = 64.dp).padding(vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Tile(symbol, back, ink); Column(Modifier.weight(1f)) { Label(title, Yiu.text(17, 22, 600)); if (second.isNotEmpty()) Label(second, Yiu.text(14, 19), Yiu.colors.muted) }; Symbol(Symbols.Forward, 18.dp, Yiu.colors.muted) }

@Composable
private fun ColumnScope.NewSheet(next: (String?) -> Unit) {
    val stage = LocalStage.current; val model = stage.model; SheetTitle("New")
    BigRow(Symbols.Scan, Sand, Bark, "Scan a paper", "With Camera, straight and clean") { next(null); stage.outside.scan() }
    BigRow(Symbols.Photo, Color(0xFFDBE6F8), Color(0xFF173F78), "From pictures", "Several become one PDF") { next(null); stage.outside.pick(Bring.Pictures) { some -> if (some.isNotEmpty()) stage.outside.later { model.together(some.map { it.path }, "Pictures of ${model.now().format(DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH))}")?.let { stage.go("pages $it") } } } }
    BigRow(Symbols.Merge, Color(0xFFE6DEF7), Color(0xFF46297F), "Put documents together", "In the order you choose") { next("together") }
    BigRow(Symbols.Pen, Color(0xFFD3EBDC), Color(0xFF11492F), "Sign something", "Your signature is kept on this phone") { next(null); stage.outside.pick(Bring.Papers) { some -> some.firstOrNull()?.let { stage.go("fill 0 ${it.path}") } } }
    BigRow(Symbols.Folder, Color(0xFFE6E6EC), Color(0xFF3C3F4A), "Open from the phone or SD card", "PDF, Word, Excel, OpenDocument, EPUB, text", true) { next(null); stage.outside.pick(Bring.Any) { some -> some.firstOrNull()?.let { stage.go("read ${it.path}") } } }
}
/** The documents are numbered as they are tapped. */
@Composable
private fun ColumnScope.TogetherSheet(close: () -> Unit) {
    val stage = LocalStage.current; val model = stage.model; var some by rememberSaveable { mutableStateOf(emptyList<String>()) }; val all = model.items.filter { it.type == Type.Pdf }
    SheetTitle("Put documents together"); Label(if (all.isEmpty()) "There are no PDF documents yet." else "Tap them in the order they should have.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 8.dp))
    LazyColumn(Modifier.heightIn(max = 380.dp)) { itemsIndexed(all, key = { _, it -> it.path }) { i, item -> val at = some.indexOf(item.path); Row(Modifier.fillMaxWidth().clickable { some = if (at >= 0) some - item.path else some + item.path }.semantics { selected = at >= 0 }.rowLine(i == all.lastIndex).heightIn(min = 60.dp).padding(vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Box(Modifier.size(30.dp).clip(CircleShape).background(if (at >= 0) Yiu.colors.accent else Yiu.colors.control), Alignment.Center) { if (at >= 0) Label("${at + 1}", Yiu.text(15, 19, 700), Color.White) }; Column(Modifier.weight(1f)) { Label(item.name, Yiu.text(17, 22, 600), lines = 1); Label(model.about(item), Yiu.text(14, 19), Yiu.colors.muted, lines = 1) } } } }
    if (all.isNotEmpty()) WideButton(if (some.size < 2) "Choose two or more" else "Put ${some.size} together", Modifier.padding(top = 14.dp).fillMaxWidth(), main = some.size > 1) { if (some.size > 1) { close(); stage.outside.later { model.together(some, model.items.find { it.path == some[0] }?.name.orEmpty() + " and more")?.let { stage.go("read $it") } } } }
}

@Composable
fun SearchScreen() {
    val stage = LocalStage.current; val model = stage.model; var asked by rememberSaveable { mutableStateOf("") }; var where by rememberSaveable { mutableStateOf(Where.Everywhere) }; val left by produceState(0, model.changes) { value = model.scansLeft() }; var reading by remember { mutableStateOf(false) }; var round by remember { mutableIntStateOf(0) }
    val hits by produceState<List<Hit>?>(null, asked, where, model.items, round) { value = if (asked.trim().length < 2) null else { delay(150); model.find(asked, where) } }
    Page(bottom = 30.dp) {
        item { Row(Modifier.padding(vertical = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { SearchField(asked, "Words inside your documents", { asked = it }, ready().semantics { contentDescription = "Words inside your documents" }) }; RoundButton(Symbols.Close, "Close", onClick = stage.back) } }
        item { Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (each in Where.entries) Chip(each.shown, where == each) { where = each } } }
        val all = hits; if (all != null) { if (all.isEmpty()) item { Nothing("Nothing found.") } else { item { SectionTitle("Found in ${all.size} document${if (all.size == 1) "" else "s"}") }; itemsIndexed(all, key = { _, it -> it.item.path }) { i, hit -> HitRow(hit, asked, i == 0, i == all.lastIndex) { if (hit.page > 0 && hit.item.type == Type.Pdf) model.at(hit.item.path, hit.page - 1, hit.page, model.seen[hit.item.path]?.pages ?: hit.page); model.looking = asked; stage.go("read ${hit.item.path}") } } } }
        if (left > 0) item { Row(Modifier.padding(top = 12.dp).fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Label(if (left == 1) "1 page is a picture" else "$left pages are pictures", Yiu.text(17, 22, 600)); Label(if (reading) "Reading the words in them. This takes a while" else if (model.options.scans) "Read while the phone charges, or now" else "Their words are not read yet", Yiu.text(14, 19), Yiu.colors.muted) }; if (!reading) PillButton("Now") { reading = true; stage.outside.later { model.readScans(); reading = false; round++ } } } }
        item { Small("The phone reads your documents by itself, scans too. Nothing leaves it.", Modifier.padding(top = 12.dp)) }
    }
}
/** [text] with the words that were asked for in another colour. */
@Composable
fun said(text: String, asked: String, look: SpanStyle): AnnotatedString = buildAnnotatedString { append(text); val word = fold(asked.trim()); val all = fold(text); var at = if (word.isEmpty()) -1 else all.indexOf(word); while (at >= 0) { addStyle(look, at, minOf(at + word.length, text.length)); at = all.indexOf(word, at + word.length) } }
@Composable
private fun HitRow(hit: Hit, asked: String, first: Boolean, last: Boolean, open: () -> Unit) {
    val (symbol, back, ink) = hit.item.type.look; val look = SpanStyle(Yiu.colors.accentInk, fontWeight = FontWeight.W700)
    Box(Modifier.fillMaxWidth().inCard(first, last).clickable(onClick = open).padding(horizontal = 16.dp)) { Row(Modifier.fillMaxWidth().rowLine(last).padding(vertical = 13.dp), Arrangement.spacedBy(14.dp)) { Tile(symbol, back, ink); Column(Modifier.weight(1f)) { BasicText(said(hit.item.name, if (hit.around.isEmpty()) asked else "", look), style = Yiu.text(17, 22, 600).copy(color = Yiu.colors.ink)); if (hit.around.isNotEmpty()) BasicText(said(hit.around, asked, look), style = Yiu.text(15, 21).copy(color = Yiu.colors.ink)); Label(hit.where, Yiu.text(14, 19), Yiu.colors.muted) } } }
}

@Composable
fun SettingsScreen() {
    val stage = LocalStage.current; val model = stage.model; val it = model.options
    ScrollPage("Documents", stage.back, "Settings") {
        SectionTitle("Reading"); YiuCard {
            Choices("Pages move", "", listOf("Down" to Move.Down, "Sideways" to Move.Side, "Two at once" to Move.Two), it.move) { new -> model.set { copy(move = new) } }
            SwitchRow("White paper turns dark at night", "Pictures stay as they are", it.dark) { on -> model.set { copy(dark = on) } }
            SwitchRow("Keep the screen on", "While a document is open", it.awake, true) { on -> model.set { copy(awake = on) } }
        }
        SectionTitle("Finding"); YiuCard {
            SwitchRow("Read words in scans", "While the phone charges", it.scans) { on -> model.set { copy(scans = on) } }
            LinkRow("Where to look", model.spots().filter { s -> s.third }.joinToString { s -> s.second }.ifEmpty { "Nowhere" }, symbol = Symbols.Folder, last = true) { stage.go("look") }
        }
        SectionTitle("Yours"); YiuCard {
            LinkRow("Signatures", if (model.locker.open) "${model.signs().size} kept, behind your PIN" else "Behind your PIN", symbol = Symbols.Pen) { stage.go("signs") }
            LinkRow(if (model.locker.ready) "Change the PIN" else "PIN for your papers", symbol = Symbols.Lock) { stage.go("pin") }
            SwitchRow("Take hidden facts out when sharing", "Who made it, when, and where", it.clean, true) { on -> model.set { copy(clean = on) } }
        }
        Small("Documents has no internet permission. Nobody learns what you read.", Modifier.padding(top = 12.dp))
    }
}
@Composable
fun LookScreen() {
    val stage = LocalStage.current; val model = stage.model; val spots = model.spots()
    ScrollPage("Settings", stage.back, "Where to look") { YiuCard { spots.forEachIndexed { i, (key, name, on) -> SwitchRow(name, when (key) { "rest" -> "Files that other apps put somewhere"; else -> "" }, on, i == spots.lastIndex) { new -> model.spot(key, new) } } }; if (!stage.outside.allowed) WideButton("Let Documents look", Modifier.padding(top = 12.dp).fillMaxWidth()) { stage.outside.allow() } }
}
@Composable
fun PinScreen() { val stage = LocalStage.current; val locker = stage.model.locker; Page(bottom = 30.dp) { item { BackLink("Settings", stage.back); if (locker.ready && !locker.open) PinPad(locker, "place") else PinPad(locker, "place", change = locker.ready) { stage.back() } } } }
