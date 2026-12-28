package org.yiuos.files

import org.yiuos.shared.disk.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.*

@Composable
internal fun SearchScreen() {
    val stage = LocalStage.current; val model = stage.model; var typed by rememberSaveable { mutableStateOf("") }; var kind by rememberSaveable { mutableStateOf("All") }
    val secret = FilesModel.secret(typed); val hits by produceState<List<Hit>?>(null, typed, kind, model.turn, model.all) { if (typed.isBlank()) { value = null; return@produceState }; delay(150); value = model.search(typed, kind != "Folders", kind != "Files") }
    LaunchedEffect(secret) { if (secret && !model.options.found) model.set { copy(found = true) } }
    Page(bottom = 30.dp) {
        item { BackLink("Files", stage.back); ScreenTitle("Search") }
        item { SearchField(typed, "Name, or words inside a file", { typed = it }, Modifier.semantics { contentDescription = "Search" }) }
        item { Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) { for (each in listOf("All", "Files", "Folders")) Chip(each, each == kind) { kind = each } } }
        val list = hits
        if (secret) item { Column(Modifier.padding(top = 18.dp).appear()) { Label("You found it", Yiu.heading, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }); MoreCard(); Small("From now on this is also in Settings.", Modifier.padding(top = 10.dp)) } }
        else if (list != null) {
            if (list.isEmpty()) item { Nothing(if (model.all == null) "Files is still looking through the phone. Try again in a moment." else "Nothing with this name or word") }
            else { item { Label("${list.size} found", Yiu.text(17, 24, 600), modifier = Modifier.padding(start = 6.dp, top = 18.dp, bottom = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }) }
                itemsIndexed(list, key = { _, hit -> hit.entry.path }) { i, hit -> Box(Modifier.inCard(i == 0, i == list.lastIndex).padding(horizontal = 16.dp, vertical = 0.dp)) { FileRow(hit.entry, i == list.lastIndex, hit.found?.let { "“${it.around}”" + if (it.page > 0) ", page ${it.page}" else "" } ?: listOf(if (hit.entry.folder) "Folder" else megabytes(hit.entry.size), "in ${hit.entry.parent.substringAfterLast('/')}").joinToString(", ")) { stage.show(hit.entry) } } } }
        }
        if (!secret) item { Small("Words inside PDF, Word and text files are found too. The phone reads them by itself.", Modifier.padding(top = 14.dp)) }
    }
}

/** The hidden option. */
@Composable
internal fun MoreCard() { val stage = LocalStage.current; val model = stage.model; val outside = stage.outside; val help = outside.help
    YiuCard {
        SwitchRow("More abilities with Shizuku", when { !model.options.more -> "See what Android hides, and clear caches"; help == Help.Missing -> "Shizuku is not on this phone"; help == Help.Asleep -> "Shizuku is not started"; help == Help.Ask -> "Shizuku has not said yes"; else -> "On" }, model.options.more, last = !model.options.more) { on -> model.set { copy(more = on) }; if (on) { outside.helpLook(); if (outside.help == Help.Ask) outside.helpNow() } }
        if (model.options.more && help != Help.Ready) LinkRow(when (help) { Help.Missing -> "Get Shizuku"; Help.Asleep -> "Open Shizuku and start it"; else -> "Ask Shizuku" }, when (help) { Help.Missing -> "It is in the YiuOS Store. It lends apps the rights of the Android shell"; Help.Asleep -> "It has to be started again after each restart of the phone"; else -> "It asks you if Files may use it" }, last = true) { outside.helpNow() }
        if (model.options.more && help == Help.Ready) {
            LinkRow("Files of apps", "Android/data, which Android hides since version 11", symbol = Symbols.Box) { stage.go("folder ${model.main}/Android/data") }
            LinkRow("Large files of games", "Android/obb", symbol = Symbols.Box) { stage.go("folder ${model.main}/Android/obb") }
            LinkRow("The whole phone", "Everything the Android shell can see", symbol = Symbols.Folder) { stage.go("folder /") }
            LinkRow("Clear the caches of all apps", "Frees space. Apps make them again when they need them", symbol = Symbols.Wand, last = true) { outside.clearCaches() }
        }
    }
    if (model.options.more && help == Help.Ready) Small("Be careful here: apps can break when their files change. The bin does not reach these places on every phone.", Modifier.padding(top = 10.dp))
}

/** Two fingers make it bigger, a double tap too. [down] moves what is below by hand while it is big. */
@Composable
internal fun Zoom(modifier: Modifier = Modifier, down: (Float) -> Unit = {}, content: @Composable () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }; var x by remember { mutableFloatStateOf(0f) }; var y by remember { mutableFloatStateOf(0f) }; var size by remember { mutableStateOf(IntSize.Zero) }
    fun put(new: Float, dx: Float, dy: Float) { scale = new.coerceIn(1f, 6f); val wide = size.width * (scale - 1) / 2; val high = size.height * (scale - 1) / 2; x = (x + dx).coerceIn(-wide, wide); val to = y + dy; y = to.coerceIn(-high, high); if (to != y) down((y - to) / scale) }
    Box(modifier.clipToBounds().onSizeChanged { size = it }.pointerInput(Unit) { detectTapGestures(onDoubleTap = { if (scale > 1f) { scale = 1f; x = 0f; y = 0f } else put(2.5f, (size.width / 2 - it.x) * 1.5f, (size.height / 2 - it.y) * 1.5f) }) }.pointerInput(Unit) {
        awaitEachGesture { awaitFirstDown(false); do { val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); if (event.changes.size > 1 || scale > 1f) { val pan = event.calculatePan(); put(scale * event.calculateZoom(), pan.x, pan.y); if (event.changes.size > 1 || pan.getDistance() > 2f) event.changes.forEach { it.consume() } } } while (event.changes.any { it.pressed }) }
    }.graphicsLayer { scaleX = scale; scaleY = scale; translationX = x; translationY = y }) { content() }
}

@Composable internal fun OpenScreen(path: String) { val model = LocalStage.current.model; val entry by produceState<Entry?>(null, path) { value = withContext(Dispatchers.IO) { model.disk.look(path) } }; entry?.let { OpenFile(it, null) } }
/** A file of the locked folder. */
@Composable internal fun PeekScreen(id: String) {
    val stage = LocalStage.current; val kept = stage.model.locker.all.firstOrNull { it.id == id }; val path by produceState<String?>(null, id) { if (kept != null) value = stage.outside.peek(kept) }
    LaunchedEffect(stage.model.locker.open) { if (!stage.model.locker.open) stage.back() }; DisposableEffect(id) { onDispose { stage.outside.endPeek() } }
    if (kept != null) path?.let { OpenFile(Entry(it, false, kept.size, kept.at), kept) }
}

@Composable
private fun OpenFile(entry: Entry, kept: Kept?) = YiuTheme(true) {
    val stage = LocalStage.current; val model = stage.model; val outside = stage.outside; var finding by rememberSaveable { mutableStateOf(false) }; var typed by rememberSaveable { mutableStateOf("") }; var at by rememberSaveable { mutableIntStateOf(0) }; var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope(); val list = rememberLazyListState(); val text by produceState<String?>(null, entry) { if (entry.kind != Kind.Picture) value = model.text(entry) ?: "" }
    val guest = model.place(entry.path) == null; var bad by remember { mutableStateOf(false) }; var pages by remember { mutableStateOf<Pages?>(null) }
    if (entry.kind == Kind.Pdf) DisposableEffect(entry) { val job = scope.launch { pages = outside.pages(entry.path); bad = pages == null }; onDispose { job.cancel(); pages?.close(); pages = null } }
    val places = remember(text, typed) { val word = fold(typed); val all = text?.let(::fold).orEmpty(); if (word.length < 2) emptyList() else buildList { var from = all.indexOf(word); while (from >= 0 && size < 1000) { add(from); from = all.indexOf(word, from + word.length) } } }
    val rows = remember(text) { text.orEmpty().split('\n') }; val starts = remember(rows) { var sum = 0; rows.map { row -> sum.also { sum += row.length + 1 } } }
    LaunchedEffect(places, at) { val place = places.getOrNull(at) ?: return@LaunchedEffect; list.animateScrollToItem(if (entry.kind == Kind.Pdf) text!!.take(place).count { it == '\u000C' } else (starts.binarySearch(place).let { if (it >= 0) it else -it - 2 }).coerceAtLeast(0)) }
    BackHandler(finding) { finding = false; typed = "" }
    Column(Modifier.fillMaxSize().background(Yiu.colors.background).safeDrawingPadding()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).heightIn(min = 52.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            RoundButton(Symbols.Back, "Back", Color.Transparent) { if (finding) { finding = false; typed = "" } else stage.back() }
            if (finding) { Box(Modifier.weight(1f)) { SearchField(typed, "Find in it", { typed = it; at = 0 }, Modifier.semantics { contentDescription = "Find" }) }; Label(if (typed.length < 2) "" else if (places.isEmpty()) "0" else "${at + 1} of ${places.size}", Yiu.second, Yiu.colors.muted); RoundButton(Symbols.Expand, "Next") { if (places.isNotEmpty()) at = (at + 1) % places.size } }
            else { Column(Modifier.weight(1f)) { Label(entry.name, Yiu.text(17, 22, 600), lines = 1); Label(megabytes(entry.size) + (pages?.let { if (it.count == 1) ", 1 page" else ", ${it.count} pages" } ?: ""), Yiu.text(14, 19), Yiu.colors.muted, lines = 1) }; if (!text.isNullOrBlank()) RoundButton(Symbols.Search, "Find in the document") { finding = true } }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(20.dp))) {
            when {
                entry.kind == Kind.Picture -> { val picture by produceState<ImageBitmap?>(null, entry) { value = outside.picture(entry, 2048); bad = value == null }; picture?.let { Zoom(Modifier.fillMaxSize()) { Image(it, entry.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } } }
                entry.kind == Kind.Pdf -> pages?.let { all -> Zoom(Modifier.fillMaxSize(), { list.dispatchRawDelta(it) }) { LazyColumn(Modifier.fillMaxSize(), list, verticalArrangement = Arrangement.spacedBy(10.dp)) { items(all.count) { PageView(all, it) } } }
                    val now by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.maxByOrNull { minOf(it.offset + it.size, list.layoutInfo.viewportEndOffset) - maxOf(it.offset, 0) }?.index ?: 0 } }
                    Label("${now + 1} of ${all.count}", Yiu.text(13, 18, 600), Color.White, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).clip(CircleShape).background(Color(0xB30C0D11)).padding(horizontal = 12.dp, vertical = 4.dp)) }
                else -> LazyColumn(Modifier.fillMaxSize().background(Color.White), list, contentPadding = PaddingValues(20.dp)) { itemsIndexed(rows) { i, row -> BasicText(marked(row, starts[i], places, at, fold(typed).length), style = Yiu.text(16, 24).copy(color = Color(0xFF17181D))) } }
            }
            if (bad) Nothing(if (entry.kind == Kind.Pdf) "This document is damaged or has a password." else "This picture cannot be shown.")
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth()) {
            if (kept != null) { Act(Symbols.Out, "Take out", this) { stage.back(); model.unlock(kept) }; Act(Symbols.Delete, "Delete", this, Yiu.colors.danger) { sheet = "forget" } }
            else { Act(Symbols.Share, "Share", this) { outside.share(listOf(entry.path)) }; if (entry.kind == Kind.Pdf && pages != null && !guest) Act(Symbols.Pen, "Sign", this) { sheet = "sign" } else Act(Symbols.Out, "Open with", this) { outside.open(entry.path) }
                Act(Symbols.Page, "Print", this) { outside.print(entry.path) }; Act(if (guest) Symbols.Save else Symbols.Folder, if (guest) "Save" else "Move", this) { sheet = if (guest) "save" else "move" }; if (!guest) Act(Symbols.Delete, "Delete", this, Yiu.colors.danger) { if (model.options.days == 0) sheet = "delete" else { model.delete(listOf(entry.path)); stage.back() } } }
        }
    }
    Sheets(sheet, { sheet = null }) { what -> when (what) {
        "move" -> PlaceSheet("Move 1 file", entry.name, listOf(entry.path), entry.parent, true) { to, copy -> sheet = null; model.move(listOf(entry.path), to, copy) { if (it && !copy) stage.back() } }
        "save" -> PlaceSheet("Save it on this phone", entry.name, emptyList(), "${model.main}/Download", false) { to, _ -> sheet = null; model.move(listOf(entry.path), to, true) }
        "delete" -> { SheetTitle("Delete ${entry.name} for ever?"); WideButton("Delete", Modifier.fillMaxWidth()) { model.delete(listOf(entry.path)); stage.back() } }
        "forget" -> { SheetTitle("Delete it for ever?"); Label("There is no bin for locked files.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 16.dp)); WideButton("Delete", Modifier.fillMaxWidth()) { stage.back(); model.forget(kept!!) } }
        "sign" -> pages?.let { SignSheet(it, list.firstVisibleItemIndex) { page, spot, lines -> sheet = null; scope.launch { outside.sign(entry.path, page, spot, lines)?.let { new -> stage.back(); stage.go("open $new") } } } }
    } }
}
private fun marked(row: String, start: Int, places: List<Int>, at: Int, long: Int): AnnotatedString = buildAnnotatedString { append(row); for ((i, place) in places.withIndex()) if (place >= start && place + long <= start + row.length) addStyle(SpanStyle(background = if (i == at) Color(0xFFFFB37A) else Color(0xFFFFE5D2)), place - start, place - start + long) }
@Composable
private fun PageView(all: Pages, number: Int) = BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color.White)) {
    val wide = with(androidx.compose.ui.platform.LocalDensity.current) { maxWidth.roundToPx() }; val picture by produceState<ImageBitmap?>(null, all, number) { value = withContext(Dispatchers.IO) { all.page(number, wide * 3 / 2) } }
    Box(Modifier.fillMaxWidth().aspectRatio(1 / all.shape(number)).semantics { contentDescription = "Page ${number + 1}" }) { picture?.let { Image(it, null, Modifier.fillMaxSize()) } }
}

/** First the name is drawn, then its place on the page is tapped. */
@Composable
private fun ColumnScope.SignSheet(pages: Pages, start: Int, done: (Int, Pair<Float, Float>, List<List<Pair<Float, Float>>>) -> Unit) {
    val lines = remember { mutableStateListOf<List<Offset>>() }; var now by remember { mutableStateOf(emptyList<Offset>()) }; var placing by remember { mutableStateOf(false) }; var spot by remember { mutableStateOf(Offset(.7f, .85f)) }; var page by remember { mutableIntStateOf(start) }
    fun DrawLines(scope: androidx.compose.ui.graphics.drawscope.DrawScope, wide: Float, high: Float, at: Offset, thick: Float) = with(scope) { for (line in lines + listOf(now)) if (line.size > 1) drawPath(Path().apply { moveTo(at.x + line[0].x * wide, at.y + line[0].y * high); for (p in line.drop(1)) lineTo(at.x + p.x * wide, at.y + p.y * high) }, Color(0xFF14213D), style = Stroke(thick, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    SheetTitle(if (placing) "Tap where it goes" else "Write your name")
    if (!placing) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(2f).clip(RoundedCornerShape(18.dp)).background(Color.White).semantics { contentDescription = "Write here with your finger" }.pointerInput(Unit) { detectDragGestures({ now = listOf(Offset(it.x / size.width, it.y / size.height)) }, { if (now.size > 1) lines += now; now = emptyList() }) { change, _ -> now = now + Offset((change.position.x / size.width).coerceIn(0f, 1f), (change.position.y / size.height).coerceIn(0f, 1f)) } }) { DrawLines(this, size.width, size.height, Offset.Zero, 3.dp.toPx()) }
        Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) { WideButton("Again", Modifier.weight(.7f), main = false) { lines.clear() }; WideButton("Next", Modifier.weight(1f)) { if (lines.isNotEmpty()) placing = true } }
    } else {
        val picture by produceState<ImageBitmap?>(null, page) { value = withContext(Dispatchers.IO) { pages.page(page, 800) } }
        Box(Modifier.align(Alignment.CenterHorizontally).heightIn(max = 380.dp).aspectRatio(1 / pages.shape(page), true).background(Color.White).pointerInput(Unit) { detectTapGestures { spot = Offset(it.x / size.width, it.y / size.height) } }.pointerInput(Unit) { detectDragGestures { change, _ -> spot = Offset((change.position.x / size.width).coerceIn(0f, 1f), (change.position.y / size.height).coerceIn(0f, 1f)) } }) { picture?.let { Image(it, null, Modifier.fillMaxSize()) }; Canvas(Modifier.fillMaxSize()) { val wide = size.width * SIGN; DrawLines(this, wide, wide / 2, Offset(spot.x * size.width - wide / 2, spot.y * size.height - wide / 4), 1.5.dp.toPx()) } }
        if (pages.count > 1) Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.Center, Alignment.CenterVertically) { RoundButton(Symbols.Back, "Page before") { if (page > 0) page-- }; Label("Page ${page + 1} of ${pages.count}", modifier = Modifier.padding(horizontal = 14.dp)); RoundButton(Symbols.Forward, "Next page") { if (page < pages.count - 1) page++ } }
        Small("The original stays as it is. This is a drawn name, not a digital signature with a certificate.", Modifier.padding(top = 8.dp)); WideButton("Save a signed copy", Modifier.fillMaxWidth().padding(top = 12.dp)) { done(page, spot.x to spot.y, lines.map { line -> line.map { it.x to it.y } }) }
    }
}
/** How wide the drawn name is on the page. */ const val SIGN = .3f

@Composable
internal fun ZipScreen(path: String) {
    val stage = LocalStage.current; val model = stage.model; var bad by remember { mutableStateOf<String?>(null) }; val all by produceState<List<Entry>?>(null, path) { try { value = model.contents(path) } catch (e: java.io.IOException) { bad = e.message ?: "This archive cannot be opened." } }
    Box(Modifier.fillMaxSize()) {
        Page { item { BackLink("Back", stage.back); ScreenTitle(path.substringAfterLast('/')); Small(all?.let { list -> list.count { !it.folder }.let { "${files(it)} inside" } } ?: bad ?: "Looking inside", Modifier.padding(bottom = 12.dp)) }
            all?.let { list -> itemsIndexed(list, key = { i, _ -> i }) { i, entry -> val (symbol, back, ink) = look(entry.kind); Row(Modifier.fillMaxWidth().inCard(i == 0, i == list.lastIndex).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Tile(symbol, back, ink); Column(Modifier.weight(1f)) { Label(entry.name, Yiu.text(17, 22, 600), lines = 1); Label(listOf(if (entry.folder) "Folder" else megabytes(entry.size), entry.path.substringBeforeLast('/', "")).filter { it.isNotEmpty() }.joinToString(", "), Yiu.text(14, 19), Yiu.colors.muted, lines = 1) } } } } }
        if (bad == null) Below(120.dp) { WideButton("Unpack", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 28.dp).fillMaxWidth()) { model.unzip(path) { stage.back(); stage.go("folder $it") } } }
    }
}

@Composable
internal fun CleanScreen() {
    val stage = LocalStage.current; val model = stage.model; val mess = model.mess; var on by rememberSaveable { mutableStateOf(listOf(Mess.Twice, Mess.Installers, Mess.Left)) }; var undo by remember { mutableStateOf<List<Gone>?>(null) }; var sheet by rememberSaveable { mutableStateOf<Mess?>(null) }; var left by rememberSaveable { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(model.all == null) { if (model.all != null && model.mess == null) model.check() }
    val sizes by produceState<Map<Mess, Long>>(emptyMap(), mess) { value = mess.orEmpty().mapValues { model.weigh(it.value) } }
    val going = on.flatMap { mess?.get(it).orEmpty() }.distinctBy { it.path }.filter { it.path !in left }; val sum by produceState(0L, going) { value = model.weigh(going) }
    Box(Modifier.fillMaxSize()) {
        Page(bottom = 200.dp) {
            item { ScreenTitle("Free up space"); Small(if (model.options.days > 0) "Turn on what may go. It waits in the bin for ${model.options.days} days, and the space is free after that or when you empty the bin." else "Turn on what may go. The bin is off, so it is gone at once.", Modifier.padding(bottom = 12.dp)) }
            item { YiuCard { for ((kind, name, about) in listOf(Triple(Mess.Twice, "Same file twice") { n: Int -> "${files(n)}. One of each stays" }, Triple(Mess.Installers, "Old installers") { n: Int -> if (n == 1) "1 app that is installed already" else "$n apps that are installed already" }, Triple(Mess.Left, "Left over from removed apps") { n: Int -> if (n == 1) "1 folder" else "$n folders" }, Triple(Mess.Old, "Old downloads") { n: Int -> "${files(n)}, older than 3 months" }, Triple(Mess.Big, "Big files") { n: Int -> "${files(n)} over 100 MB" })) {
                val list = mess?.get(kind).orEmpty(); Row(Modifier.fillMaxWidth().rowLine(kind == Mess.Big).heightIn(min = 74.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).then(if (list.isEmpty()) Modifier else Modifier.clickable(onClickLabel = "Show them") { sheet = kind }).padding(vertical = 8.dp)) { Label(name, Yiu.text(17, 22, 600)); Label(if (mess == null) "Looking" else if (list.isEmpty()) "Nothing" else about(list.size) + ". Show them", Yiu.text(14, 19), Yiu.colors.muted) }
                    if (list.isNotEmpty()) { Label(sizes[kind]?.let(::megabytes) ?: "", Yiu.text(15, 20, 600), Yiu.colors.muted); Switch(kind in on, name) { on = if (it) on + kind else on - kind } }
                }
            } } }
            item { Box(Modifier.padding(top = 10.dp)) { LinkCard("Photos and videos", "Gallery finds copies and blurry ones") { stage.outside.gallery() } } }
            if (model.options.more && stage.outside.help == Help.Ready) item { Box(Modifier.padding(top = 10.dp)) { LinkCard("Caches of all apps", "Cleared at once, through Shizuku") { stage.outside.clearCaches() } } }
        }
        Below(200.dp) { WideButton(if (sum > 0) "Free up ${megabytes(sum)}" else "Nothing turned on", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 104.dp).fillMaxWidth()) { if (going.isNotEmpty()) model.delete(going.map { it.path }) { if (it.isNotEmpty()) undo = it } } }
        UndoBar(undo?.let { "In the bin now" }, { undo?.let(model::back); undo = null }, bottom = 170.dp) { undo = null }
    }
    Sheets(sheet, { sheet = null }) { kind -> val list = mess?.get(kind).orEmpty(); SheetTitle("Turn off what should stay"); LazyColumn(Modifier.heightIn(max = 460.dp)) { itemsIndexed(list, key = { _, e -> e.path }) { i, entry -> SwitchRow(entry.name, "${if (entry.folder) "Folder" else megabytes(entry.size)}, in ${entry.parent.substringAfterLast('/')}", entry.path !in left, i == list.lastIndex) { left = if (it) left - entry.path else left + entry.path } } }; Spacer(Modifier.height(10.dp)); WideButton("Done", Modifier.fillMaxWidth()) { sheet = null } }
}

@Composable
internal fun LockedScreen() {
    val stage = LocalStage.current; val model = stage.model; val locker = model.locker; var sheet by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(locker.open) { if (locker.open && model.toLock.isNotEmpty()) model.lock() }
    Page(bottom = 30.dp) {
        item { BackLink("Files", stage.back) }
        if (!locker.open) item { PinPad(locker, "folder", forgot = { sheet = true }) }
        else {
            item { ScreenTitle("Locked") { RoundButton(Symbols.Lock, "Lock now") { locker.close() } }; Small("Encrypted, and in no other app", Modifier.padding(bottom = 12.dp)) }
            if (locker.all.isEmpty()) item { Nothing("Nothing here yet. Choose files in a folder, then tap Lock.") } else item { YiuCard { locker.all.forEachIndexed { i, kept -> FileRow(Entry("/locked/${kept.name}", false, kept.size, kept.at), i == locker.all.lastIndex, megabytes(kept.size)) { stage.go("peek ${kept.id}") } } } }
            item { Small("These are gone if you remove Files, so save important ones first.", Modifier.padding(top = 14.dp)); LinkRow("Change the PIN", last = true) { stage.go("pin") } }
        }
    }
    Sheets(if (sheet) true else null, { sheet = false }) { SheetTitle("Without the PIN they cannot be opened"); Label("Nobody can, also not the makers of Files. You can only delete the locked files and start again with a new PIN.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 16.dp)); WideButton("Delete them and start again", Modifier.fillMaxWidth()) { sheet = false; locker.forget() } }
}
@Composable internal fun PinScreen() { val stage = LocalStage.current; val locker = stage.model.locker; Page(bottom = 30.dp) { item { BackLink("Back", stage.back); if (locker.open) PinPad(locker, "folder", change = true) { stage.back() } else PinPad(locker, "folder") } } }

@Composable
internal fun BinScreen() {
    val stage = LocalStage.current; val model = stage.model; val bin = model.bin; var sure by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Page { item { BackLink("Files", stage.back); ScreenTitle("Bin"); Small(if (model.options.days > 0) "Tap a file to bring it back. After ${model.options.days} days they are gone." else "The bin is off. You can turn it on in Settings.", Modifier.padding(bottom = 12.dp)) }
            if (bin.isEmpty()) item { Nothing("The bin is empty") }
            itemsIndexed(bin, key = { _, gone -> gone.path }) { i, gone -> Row(Modifier.fillMaxWidth().inCard(i == 0, i == bin.lastIndex).clickable(role = Role.Button) { sure = false; model.back(listOf(gone)) }.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Label(gone.name, Yiu.text(17, 22, 600), lines = 1); val left = model.daysLeft(gone); Label((if (left == 1) "1 day" else "$left days") + " left, ${megabytes(gone.size)}", Yiu.text(14, 19), Yiu.colors.muted) }; Label("Bring back", Yiu.text(15, 20, 600), Yiu.colors.accentInk) } } }
        if (bin.isNotEmpty()) Below(120.dp) { Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 28.dp), Arrangement.spacedBy(10.dp)) { WideButton(if (sure) "Really delete ${bin.size}?" else "Empty the bin", Modifier.weight(1f), main = false) { if (sure) { model.empty(); sure = false } else sure = true }; WideButton("Bring all back", Modifier.weight(1f)) { model.back(bin) } } }
    }
}

@Composable
internal fun SettingsScreen() {
    val stage = LocalStage.current; val model = stage.model; val options = model.options
    Page(bottom = 40.dp) {
        item { BackLink("Files", stage.back); ScreenTitle("Settings") }
        item { SectionTitle("Look"); YiuCard { Choices("Show files as", "", listOf("List" to false, "Pictures" to true), options.pictures) { model.set { copy(pictures = it) } }; Choices("First in a folder", "", First.entries.map { it.name to it }, options.first) { model.set { copy(first = it) } }; SwitchRow("Show hidden files", "Names that start with a dot", options.hidden) { model.set { copy(hidden = it) } }; SwitchRow("Show file endings", "Like .pdf and .jpg", options.endings, last = true) { model.set { copy(endings = it) } } } }
        item { SectionTitle("Safety"); YiuCard { Choices("Keep in the bin", "", listOf("7 days" to 7, "30 days" to 30, "Off" to 0), options.days) { model.set { copy(days = it) } }; SwitchRow("Ask before moving many files", "More than 20", options.ask) { model.set { copy(ask = it) } }; LinkRow("Locked folder", if (model.locker.ready) "Change the PIN" else "Choose a PIN", last = true) { stage.go("pin") } } }
        item { SectionTitle("Help me keep space"); YiuCard { SwitchRow("Tell me when space is low", "Under 2 GB free", options.low, last = true) { model.set { copy(low = it) }; if (it) stage.outside.notices() } } }
        if (options.top.isNotEmpty()) item { SectionTitle("Folders on the first page"); YiuCard { options.top.forEachIndexed { i, path -> LinkRow(path.substringAfterLast('/'), model.said(path), end = "Take away", last = i == options.top.lastIndex) { model.set { copy(top = top - path) } } } } }
        if (options.found) item { SectionTitle("The secret"); MoreCard(); TextButton("Hide this again") { model.set { copy(found = false, more = false) } } }
        item { Small("Files has no internet permission. PDF files are read with PDFBox (Apache License 2.0).", Modifier.padding(top = 16.dp)) }
    }
}
