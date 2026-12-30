package org.yiuos.documents

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.*

/** The top of a document: back, its name and what can be done. */
@Composable
fun Head(title: String, second: String, ink: Color = Yiu.colors.ink, muted: Color = Yiu.colors.muted, tap: (() -> Unit)? = null, end: @Composable RowScope.() -> Unit = {}) = Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 62.dp).padding(start = 8.dp, end = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    val stage = LocalStage.current; RoundButton(Symbols.Back, "Back", Color.Transparent, ink, stage.back)
    Column(Modifier.weight(1f).then(if (tap == null) Modifier else Modifier.clickable(onClickLabel = "Chapters and pages", onClick = tap)).padding(vertical = 4.dp)) { Label(title, Yiu.text(17, 22, 600), ink, lines = 1); if (second.isNotEmpty()) Label(second, Yiu.text(14, 19), muted, lines = 1) }
    end()
}
/** The card at the bottom that holds the tools. */
@Composable
fun Tools(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp, 26.dp, 0.dp, 0.dp)).background(Yiu.colors.surface).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), content = content)
@Composable
fun RowScope.Tool(symbol: Symbols, name: String, on: Boolean = false, onClick: () -> Unit) { val ink = if (on) Color.White else Yiu.colors.ink; Column(Modifier.weight(1f).heightIn(min = 58.dp).tapped(RoundedCornerShape(20.dp), if (on) Yiu.colors.accent else Color.Transparent, onClick = onClick).semantics { selected = on }, Arrangement.Center, Alignment.CenterHorizontally) { Symbol(symbol, 22.dp, ink); Label(name, Yiu.text(13, 16, 600).capped(), ink, Modifier.padding(top = 4.dp), lines = 1) } }
/** The table the paper lies on. */
private val desk @Composable get() = if (Yiu.colors.dark) Color(0xFF060709) else Color(0xFFDCDCE3)

@Composable
fun ReadScreen(path: String) {
    val stage = LocalStage.current; val model = stage.model; var again by remember { mutableIntStateOf(0) }; val open by produceState<Opened?>(null, path, model.changes, again) { value = model.open(path) }
    if (model.options.awake) DisposableEffect(Unit) { stage.outside.awake(true); onDispose { stage.outside.awake(false) } }
    if (model.isPaper(path)) { DisposableEffect(Unit) { stage.outside.secret(true); onDispose { stage.outside.secret(false) } }; LaunchedEffect(model.locker.open) { if (!model.locker.open) stage.back() } }
    when (val it = open) {
        null -> Head(File(path).nameWithoutExtension, "")
        is Opened.Pages -> PdfScreen(path, it.about)
        is Opened.Text -> BookScreen(path, it.doc, model.seen[path]?.spot ?: 0)
        is Opened.Sheets -> SheetScreen(path, it.all)
        is Opened.Bad -> Column { Head(File(path).nameWithoutExtension, ""); Nothing(it.why + ".") }
        Opened.Shut -> { var typed by remember { mutableStateOf("") }; var wrong by remember { mutableStateOf(false) }; Column { Head(File(path).nameWithoutExtension, "Has a password"); Column(Modifier.padding(horizontal = 16.dp, vertical = 20.dp), Arrangement.spacedBy(12.dp)) { Field("Password", typed, "Password", kind = KeyboardType.Password, modifier = ready(), secret = true) { typed = it; wrong = false }; if (wrong) Label("That is not the password", color = Yiu.colors.danger); WideButton("Open", Modifier.fillMaxWidth()) { wrong = model.password(path) == typed; model.password(path, typed); again++ } } } }
    }
}

// PDF

/** Turns white paper dark and keeps the colours. */
private val night = ColorMatrix(floatArrayOf(.505f, -1.258f, -.127f, 0f, 252f, -.375f, -.378f, -.127f, 0f, 252f, -.375f, -1.258f, .753f, 0f, 252f, 0f, 0f, 0f, 1f, 0f)).let(ColorFilter::colorMatrix)
private val NightPaper = Color(0xFF1B1C22)

/** One page. What [content] draws lies on top of it and gets the size of the page. */
@Composable
fun PageView(path: String, all: Leaves, number: Int, modifier: Modifier = Modifier, white: Boolean = false, content: @Composable BoxWithConstraintsScope.() -> Unit = {}) = BoxWithConstraints(modifier.fillMaxWidth().aspectRatio(1 / all.shape(number)).clip(RoundedCornerShape(4.dp)).semantics { contentDescription = "Page ${number + 1}" }) {
    val model = LocalStage.current.model; val dark = Yiu.colors.dark && model.options.dark && !white; val wide = with(LocalDensity.current) { maxWidth.roundToPx() }; val picture by produceState<ImageBitmap?>(null, all, number, wide) { value = withContext(Dispatchers.IO) { all.page(number, wide * 3 / 2) } }
    val photos by produceState(emptyList<Spot>(), dark, number, all) { value = if (dark) model.pictures(path, number) else emptyList() }
    Canvas(Modifier.fillMaxSize().background(if (dark) NightPaper else Color.White)) { picture?.let { it -> val to = IntSize(size.width.roundToInt(), size.height.roundToInt()); drawImage(it, dstSize = to, colorFilter = if (dark) night else null); for (p in photos) clipRect(p.x * size.width, p.y * size.height, (p.x + p.wide) * size.width, (p.y + p.high) * size.height) { drawImage(it, dstSize = to) } } }
    content()
}
private fun DrawScope.draw(lines: List<List<Pair<Float, Float>>>, color: Color, thick: Float, at: Offset = Offset.Zero, box: Size = size) { for (line in lines) if (line.isNotEmpty()) drawPath(Path().apply { moveTo(at.x + line[0].first * box.width, at.y + line[0].second * box.height); if (line.size == 1) relativeLineTo(.5f, 0f); for (p in line.drop(1)) lineTo(at.x + p.first * box.width, at.y + p.second * box.height) }, color, style = Stroke(thick, cap = StrokeCap.Round, join = StrokeJoin.Round)) }

/** The marks of a page. Notes are small until they are tapped. */
@Composable
private fun BoxWithConstraintsScope.Marks(marks: List<Mark>, open: Boolean, tap: ((Mark) -> Unit)? = null) {
    val dark = Yiu.colors.dark && LocalStage.current.model.options.dark; val wide = maxWidth; val high = maxHeight
    Canvas(Modifier.fillMaxSize()) { for (mark in marks) when (mark.pen) { Pen.Marker -> for ((a, b) in mark.lines) drawRect(Color(mark.color).copy(alpha = if (dark) .45f else 1f), Offset(a.first * size.width, a.second * size.height), Size((b.first - a.first) * size.width, (b.second - a.second) * size.height), blendMode = if (dark) BlendMode.SrcOver else BlendMode.Multiply); Pen.Line -> draw(mark.lines, if (dark && mark.color == INK_BLACK) Color.White else Color(mark.color), size.width * Pdf.THICK); Pen.Note -> Unit } }
    for (mark in marks) if (mark.pen == Pen.Note) key(mark.id) { var large by remember(open) { mutableStateOf(open) }; val (x, y) = mark.lines[0][0]
        Box(Modifier.offset((wide * x).coerceAtMost(wide - if (large) 190.dp else 36.dp).coerceAtLeast(0.dp), (high * y).coerceAtMost(high - 50.dp)).clickable(onClickLabel = "Note") { if (tap != null) tap(mark) else large = !large }) {
            if (large) Column(Modifier.widthIn(min = 90.dp, max = 190.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFFFF3C2)).padding(horizontal = 12.dp, vertical = 9.dp)) { Label("Your note", Yiu.text(13, 18, 700), INK); Label(mark.text, Yiu.text(14, 19), INK, lines = 8) } else Box(Modifier.size(44.dp).padding(4.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFFFF3C2)).semantics { contentDescription = "Note: ${mark.text}" }, Alignment.Center) { Symbol(Symbols.Note, 20.dp, INK) }
        } }
}
private val INK = Color(0xFF17181D); private const val INK_BLACK = 0xFF17181D.toInt()

@Composable
internal fun leaves(path: String): Leaves? { val stage = LocalStage.current; var all by remember { mutableStateOf<Leaves?>(null) }; DisposableEffect(path, stage.model.changes) { val held = arrayOfNulls<Leaves>(1); stage.outside.later { val it = stage.outside.leaves(path); if (held[0] === GONE) it?.close() else { held[0] = it; all = it } }; onDispose { held[0]?.close(); held[0] = GONE } }; return all }
private object GONE : Leaves { override val count = 0; override fun shape(number: Int) = 1f; override fun page(number: Int, wide: Int): ImageBitmap? = null; override fun close() = Unit }

/** The page that fills most of the screen. */
private fun LazyListState.now() = layoutInfo.run { visibleItemsInfo.maxByOrNull { minOf(it.offset + it.size, viewportEndOffset) - maxOf(it.offset, viewportStartOffset) }?.index ?: firstVisibleItemIndex }

@Composable
private fun PdfScreen(path: String, about: About) {
    val stage = LocalStage.current; val model = stage.model; val outside = stage.outside; val name = File(path).nameWithoutExtension; val start = (model.seen[path]?.spot ?: 0).coerceIn(0, maxOf(about.pages - 1, 0)); val move = model.options.move; val each = if (move == Move.Two) 2 else 1
    val list = rememberLazyListState(start); val pager = rememberPagerState(start / each) { (about.pages + each - 1) / each }; val scope = rememberCoroutineScope(); val all = leaves(path); val marks by produceState(emptyList<Mark>(), path, model.changes) { value = model.marks(path) }
    var typed by rememberSaveable { mutableStateOf(model.looking.also { model.looking = null }.orEmpty()) }; var finding by rememberSaveable { mutableStateOf(typed.isNotEmpty()) }; val found by produceState<List<Int>?>(null, path, typed) { value = null; if (typed.trim().length >= 2) { delay(200); value = model.pagesWith(path, typed) } }
    val now by remember(move) { derivedStateOf { if (move == Move.Down) list.now() else pager.currentPage * each } }; fun go(page: Int) { scope.launch { if (move == Move.Down) list.scrollToItem(page) else pager.scrollToPage(page / each) } }
    LaunchedEffect(now, about.pages) { delay(300); model.at(path, now, now + 1, about.pages) }
    BackHandler(finding) { finding = false; typed = "" }
    Column(Modifier.fillMaxSize()) {
        if (finding) Row(Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 5.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Find(typed, "Find in it", { typed = it }) }; val some = found; if (some != null) Label(if (some.isEmpty()) "Nothing" else "${some.size} page${if (some.size == 1) "" else "s"}", Yiu.second, Yiu.colors.muted); RoundButton(Symbols.Expand, "Next") { some?.takeIf { it.isNotEmpty() }?.let { go(it.firstOrNull { p -> p > now } ?: it[0]) } }; RoundButton(Symbols.Close, "Close") { finding = false; typed = "" } }
        else Head(name, "PDF, ${about.pages} page${if (about.pages == 1) "" else "s"}") { RoundButton(Symbols.Search, "Find") { finding = true }; RoundButton(Symbols.More, "Pages and more") { stage.go("pages $path") } }
        Box(Modifier.weight(1f).fillMaxWidth().background(desk)) { if (all != null) {
            val over: @Composable BoxWithConstraintsScope.(Int) -> Unit = { page -> Marks(marks.filter { it.page == page }, false); if (finding && found?.contains(page) == true) { val spots by produceState(emptyList<List<Spot>>(), typed, page) { value = Page.matches(model.words(path, page), typed) }; Canvas(Modifier.fillMaxSize()) { for (s in spots.flatten()) drawRect(Color(0x66FF8A3D), Offset(s.x * size.width, s.y * size.height), Size(s.wide * size.width, s.high * size.height)) } } }
            if (move == Move.Down) Zoom(Modifier.fillMaxSize(), { list.dispatchRawDelta(it) }) { LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { items(all.count) { page -> PageView(path, all, page) { over(page) } } } }
            else HorizontalPager(pager, Modifier.fillMaxSize()) { at -> Zoom(Modifier.fillMaxSize()) { Row(Modifier.fillMaxSize().padding(8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { for (page in at * each until at * each + each) if (page < all.count) BoxWithConstraints(Modifier.weight(1f), Alignment.Center) { val fits = minOf(maxWidth, maxHeight / all.shape(page)); PageView(path, all, page, Modifier.width(fits)) { over(page) } } else Spacer(Modifier.weight(1f)) } } }
        } }
        Tools {
            if (about.pages > 1) Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Label("${now + 1}", Yiu.text(14, 20, 600)); Slider(now + 1, 1..about.pages, "Page", Modifier.weight(1f)) { go(it - 1) }; Label("of ${about.pages}", Yiu.text(14, 20, 600), Yiu.colors.muted) }
            Row { if (!model.isPaper(path)) { Tool(Symbols.Mark, "Mark") { stage.go("mark $now $path") }; Tool(Symbols.Pen, "Fill, sign") { stage.go("fill $now $path") } }; Tool(Symbols.Volume, "Listen") { stage.go("listen $now $path") }; Tool(Symbols.Letter, "As text") { stage.go("text $now $path") }; Tool(Symbols.Share, "Share") { outside.later { model.toShare(path)?.let { outside.share(listOf(it)) } } } }
        }
    }
}

private val inks = listOf("Yellow" to 0xFFFFDF5D, "Green" to 0xFF8FDCAA, "Blue" to 0xFF9CC3F7, "Red" to 0xFFD5372C, "Black" to 0xFF17181D).map { it.first to it.second.toInt() }

@Composable
fun MarkScreen(path: String, start: Int) {
    val stage = LocalStage.current; val model = stage.model; val all = leaves(path); val list = rememberLazyListState(start); var tool by rememberSaveable { mutableStateOf("Marker") }; var ink by rememberSaveable { mutableIntStateOf(inks[0].second) }; var before by remember { mutableStateOf(emptyList<List<Mark>>()) }; var marks by remember { mutableStateOf<List<Mark>?>(null) }; var changed by remember { mutableStateOf(false) }; var note by remember { mutableStateOf<Mark?>(null) }; var leave by remember { mutableStateOf(false) }
    // What was drawn before the old marks were read goes on top of them.
    LaunchedEffect(path) { val old = model.marks(path); marks = old + marks.orEmpty(); before = before.map { old + it } }; fun put(new: List<Mark>) { before = before + listOf(marks.orEmpty()); marks = new; changed = true }
    fun done() { if (changed) stage.outside.later { model.mark(path, marks.orEmpty())?.let { if (it != path) stage.swap("read $it") } }; stage.back() }
    BackHandler(changed) { leave = true }
    CompositionLocalProvider(LocalStage provides remember(changed) { Stage(model, stage.outside, stage.go, stage.swap) { if (changed) leave = true else stage.back() } }) { Column(Modifier.fillMaxSize()) {
        val lines = marks.orEmpty().count { it.pen != Pen.Note }; val notes = marks.orEmpty().size - lines
        Head(File(path).nameWithoutExtension, listOf(if (lines == 0) "" else "$lines mark${if (lines == 1) "" else "s"}", if (notes == 0) "" else "$notes note${if (notes == 1) "" else "s"}").filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { "Two fingers move the page" }) { PillButton("Done", main = true, onClick = ::done) }
        Box(Modifier.weight(1f).fillMaxWidth().background(desk)) { if (all != null) Zoom(Modifier.fillMaxSize(), { list.dispatchRawDelta(it) }, free = true) { LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), userScrollEnabled = tool == "Note") { items(all.count) { page -> PageView(path, all, page) {
            val mine = marks.orEmpty().filter { it.page == page }; val spots by produceState<List<Spot>?>(null, page) { value = model.words(path, page) }; var now by remember { mutableStateOf<Mark?>(null) }; val putNow by rememberUpdatedState { mark: Mark -> put(marks.orEmpty() + mark) }; val rub by rememberUpdatedState { at: Pair<Float, Float> -> Page.under(marks.orEmpty(), page, at)?.let { put(marks.orEmpty() - it) }; Unit }
            Marks(mine + listOfNotNull(now), true, if (tool == "Note") { mark -> note = mark } else null)
            Box(Modifier.fillMaxSize().semantics { contentDescription = "$tool on page ${page + 1}" }.pointerInput(tool, ink) {
                fun at(it: Offset) = (it.x / size.width).coerceIn(0f, 1f) to (it.y / size.height).coerceIn(0f, 1f)
                when (tool) {
                    "Note" -> detectTapGestures { val at = at(it); val old = Page.under(marks.orEmpty(), page, at)?.takeIf { m -> m.pen == Pen.Note }; note = old ?: Mark(Pdf.OURS + UUID.randomUUID(), page, Pen.Note, inks[0].second, listOf(listOf(at))) }
                    "Rub out" -> awaitEachGesture { val down = awaitFirstDown(); rub(at(down.position)); do { val event = awaitPointerEvent(); if (event.changes.size == 1) { rub(at(event.changes[0].position)); event.changes[0].consume() } } while (event.changes.any { it.pressed }) }
                    else -> stroke({ line -> now = if (tool == "Marker") Mark(Pdf.OURS + "now", page, Pen.Marker, ink, if (line.size > 1) Page.over(spots.orEmpty(), line[0], line.last()) else emptyList()) else Mark(Pdf.OURS + "now", page, Pen.Line, ink, listOf(line)) }) { line -> val it = now?.takeIf { line != null && it.lines.isNotEmpty() }?.copy(id = Pdf.OURS + UUID.randomUUID())
                        // On a slow phone the finger can be done before the words of the page are known. The marker waits for them.
                        if (it == null || line == null) now = null else if (it.pen == Pen.Marker && spots == null) stage.outside.later { val all = model.words(path, page); putNow(it.copy(lines = Page.over(all, line[0], line.last()))); now = null } else { putNow(it); now = null } }
                }
            })
        } } } } }
        Tools {
            if (tool == "Marker" || tool == "Pen") Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), Arrangement.SpaceBetween) { for ((name, color) in inks) Box(Modifier.size(48.dp).clip(CircleShape).clickable { ink = color }.semantics { contentDescription = name; selected = ink == color }, Alignment.Center) { Box(Modifier.size(if (ink == color) 40.dp else 30.dp).then(if (ink == color) Modifier.border(2.dp, Yiu.colors.ink, CircleShape).padding(5.dp) else Modifier).clip(CircleShape).background(Color(color)).border(1.dp, Yiu.colors.muted, CircleShape)) } }
            Row { for ((symbol, name) in listOf(Symbols.Mark to "Marker", Symbols.Pen to "Pen", Symbols.Note to "Note", Symbols.Close to "Rub out")) Tool(symbol, name, tool == name) { tool = name }; Tool(Symbols.Undo, "Back") { before.lastOrNull()?.let { marks = it; before = before.dropLast(1); changed = before.isNotEmpty() } } }
        }
    } }
    Sheets(note, { note = null }) { it -> var typed by remember { mutableStateOf(it.text) }; val old = marks.orEmpty().any { m -> m.id == it.id }; SheetTitle("Your note"); Field("Note", typed, "What you want to remember", lines = 4, modifier = ready()) { typed = it }; Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) { if (old) WideButton("Delete", Modifier.weight(.7f), main = false) { put(marks.orEmpty().filter { m -> m.id != it.id }); note = null }; WideButton("Keep", Modifier.weight(1f)) { val rest = marks.orEmpty().filter { m -> m.id != it.id }; if (typed.isNotBlank()) put(rest + it.copy(text = typed.trim())) else if (old) put(rest); note = null } } }
    Sheets(if (leave) true else null, { leave = false }) { SheetTitle("Keep the marks?"); Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp)) { WideButton("Forget them", Modifier.weight(1f), main = false, onClick = stage.back); WideButton("Keep them", Modifier.weight(1f)) { done() } } }
}

/** Follows one finger from where it touches. A second finger stops it, because two fingers move the page. Gives null then. */
private suspend fun PointerInputScope.stroke(moves: (List<Pair<Float, Float>>) -> Unit, done: (List<Pair<Float, Float>>?) -> Unit) = awaitEachGesture {
    fun at(it: Offset) = (it.x / size.width).coerceIn(0f, 1f) to (it.y / size.height).coerceIn(0f, 1f)
    val down = awaitFirstDown(false); down.consume(); var line = listOf(at(down.position)); moves(line)
    while (true) { val event = awaitPointerEvent(); if (event.changes.size > 1) { done(null); return@awaitEachGesture }; val it = event.changes[0]; if (!it.pressed) break; it.historical.forEach { old -> line = line + at(old.position) }; line = line + at(it.position); it.consume(); moves(line) }
    done(line)
}
/** Where a finger writes. */
@Composable
fun Pad(lines: MutableList<List<Pair<Float, Float>>>) { var now by remember { mutableStateOf(emptyList<Pair<Float, Float>>()) }
    Canvas(Modifier.fillMaxWidth().aspectRatio(2f).clip(RoundedCornerShape(18.dp)).background(Color.White).border(1.dp, if (Yiu.colors.dark) Color.Transparent else Color(0xFFB9BCC6), RoundedCornerShape(18.dp)).semantics(true) { contentDescription = "Write here with your finger" }.pointerInput(Unit) { stroke({ now = it }) { if (it != null) lines += listOf(it); now = emptyList() } }) { draw(lines + listOf(now), Color(Pdf.INK), 3.dp.toPx()) } }

@Composable fun Written(lines: List<List<Pair<Float, Float>>>, modifier: Modifier) = Canvas(modifier.semantics { contentDescription = "Your signature" }) { draw(lines, Color(Pdf.INK), 2.5.dp.toPx()) }

/** Without the empty edge around it, so that it can be placed exactly. Gives also how high it is for its width. */
fun trimmed(lines: List<List<Pair<Float, Float>>>, shape: Float = .5f): Pair<List<List<Pair<Float, Float>>>, Float> { val all = lines.flatten(); val x = all.minOf { it.first }; val y = all.minOf { it.second }; val w = (all.maxOf { it.first } - x).coerceAtLeast(.02f); val h = (all.maxOf { it.second } - y).coerceAtLeast(.02f); return lines.map { line -> line.map { (a, b) -> (a - x) / w to (b - y) / h } } to h / w * shape }

@Composable
fun FillScreen(path: String, start: Int) {
    val stage = LocalStage.current; val model = stage.model; val all = leaves(path); val list = rememberLazyListState(start); val fields by produceState(emptyList<Blank>(), path) { value = model.fields(path) }; val values = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    val stamps = remember { mutableStateListOf<Stamp>() }; var chosen by remember { mutableIntStateOf(-1) }; var tool by rememberSaveable { mutableStateOf("") }; var sheet by remember { mutableStateOf<Any?>(null) }; var sign by remember { mutableStateOf<List<List<Pair<Float, Float>>>?>(null) }; var saving by remember { mutableStateOf(false) }; val changed = values.isNotEmpty() || stamps.isNotEmpty()
    fun put(stamp: Stamp) { stamps += stamp.copy(x = stamp.x.coerceIn(0f, maxOf(0f, 1 - stamp.wide)), y = stamp.y.coerceIn(0f, maxOf(0f, 1 - stamp.high))); chosen = stamps.lastIndex }
    fun tap(page: Int, at: Offset) { val shape = all?.shape(page) ?: 1.41f; when (tool) { "Text" -> sheet = Stamp(page, at.x, at.y - .011f, .3f, .022f); "Tick" -> put(Stamp(page, at.x - .017f, at.y - .012f, .034f, .034f / shape, tick = true)); "Date" -> put(Stamp(page, at.x, at.y - .011f, .17f, .022f, model.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy")))); "Sign" -> sign?.let { val (lines, high) = trimmed(it); put(Stamp(page, at.x - .15f, at.y - .15f * high / shape, .3f, .3f * high / shape, lines = lines)); tool = "" } ?: run { sheet = "sign" }; else -> chosen = -1 } }
    BackHandler(changed) { sheet = "leave" }
    CompositionLocalProvider(LocalStage provides remember(changed) { Stage(model, stage.outside, stage.go, stage.swap) { if (changed) sheet = "leave" else stage.back() } }) { Column(Modifier.fillMaxSize()) {
        Head("Fill, sign", File(path).nameWithoutExtension) { PillButton(if (saving) "Saving" else "Save", main = true) { if (!saving) { if (!changed) stage.back() else { saving = true; stage.outside.later { val new = model.fill(path, values.toMap(), stamps.toList()); saving = false; if (new != null) stage.swap("read $new") } } } } }
        Box(Modifier.weight(1f).fillMaxWidth().background(desk)) { if (all != null) Zoom(Modifier.fillMaxSize(), { list.dispatchRawDelta(it) }) { LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { items(all.count) { page -> PageView(path, all, page, white = true) {
            val w = maxWidth; val h = maxHeight; val tapNow by rememberUpdatedState { at: Offset -> tap(page, at) }
            Box(Modifier.fillMaxSize().semantics { contentDescription = "Write on page ${page + 1}"; onClick { tapNow(Offset(.3f, .5f)); true } }.pointerInput(Unit) { detectTapGestures { tapNow(Offset(it.x / size.width, it.y / size.height)) } })
            fields.forEachIndexed { i, field -> if (field.page == page) { val value = values[field.name] ?: field.value; Box(Modifier.offset(w * field.x, h * field.y).size(w * field.wide, h * field.high).clip(RoundedCornerShape(3.dp)).background(Color(0xFFE4ECFA)).clickable { if (field.ask == Ask.Tick) { val on = field.all.firstOrNull() ?: "Yes"; values[field.name] = if (value == on) "" else on } else sheet = i }.semantics { val on = value == (field.all.firstOrNull() ?: "Yes"); contentDescription = field.name + if (field.ask == Ask.Tick) (if (on) ", on" else "") else if (value.isEmpty()) "" else ", $value" }, Alignment.CenterStart) {
                if (field.ask == Ask.Tick) { if (value.isNotEmpty() && value != "Off" && value == (field.all.firstOrNull() ?: value)) Box(Modifier.fillMaxSize().background(Yiu.colors.accent), Alignment.Center) { Symbol(Symbols.Check, minOf(w * field.wide, h * field.high), Color.White) } }
                else { val size = with(LocalDensity.current) { (if (field.rows) h * .015f else h * field.high * .62f).coerceAtMost(15.dp).toSp() }; BasicText(value, Modifier.padding(horizontal = 2.dp), TextStyle(INK, size), maxLines = if (field.rows) 20 else 1, softWrap = field.rows) } } } }
            stamps.forEachIndexed { i, stamp -> if (stamp.page == page) key(i) { val on = chosen == i; val px = with(LocalDensity.current) { Size(w.toPx(), h.toPx()) }
                Box(Modifier.offset(w * stamp.x, h * stamp.y).size(w * stamp.wide, h * stamp.high).then(if (on) Modifier.border(1.5.dp, Yiu.colors.accent, RoundedCornerShape(6.dp)) else Modifier).semantics { contentDescription = if (stamp.tick) "Tick" else stamp.text.ifEmpty { "Your signature" } }.pointerInput(i) { detectTapGestures { chosen = i; tool = "" } }.pointerInput(i, on) { if (on) detectDragGestures { change, by -> change.consume(); stamps[i] = stamps[i].run { copy(x = (x + by.x / px.width).coerceIn(0f, 1 - minOf(wide, 1f)), y = (y + by.y / px.height).coerceIn(0f, 1 - minOf(high, 1f))) } } }) {
                    if (stamp.text.isEmpty()) Canvas(Modifier.fillMaxSize()) { draw(if (stamp.tick) listOf(listOf(.1f to .55f, .4f to .85f, .9f to .15f)) else stamp.lines, Color(Pdf.INK), if (stamp.tick) size.height * .13f else size.width / 90) } else { val rows = stamp.text.count { it == '\n' } + 1; val high = with(LocalDensity.current) { (h * stamp.high / rows).toSp() }; BasicText(stamp.text, style = TextStyle(Color(Pdf.INK), high * .8f, lineHeight = high), softWrap = false) } }
                if (on) { val spot = Modifier.offset(w * (stamp.x + stamp.wide) - 22.dp, h * (stamp.y + stamp.high) - 22.dp).size(44.dp); Box(spot.semantics { contentDescription = "Size" }.pointerInput(i) { detectDragGestures { change, by -> change.consume(); stamps[i] = stamps[i].run { val new = (wide + by.x / px.width).coerceIn(.02f, 1 - x); copy(wide = new, high = (high * new / wide).coerceAtMost(1 - y)) } } }, Alignment.Center) { Box(Modifier.size(18.dp).clip(CircleShape).background(Yiu.colors.accent)) }
                    Box(Modifier.offset(w * (stamp.x + stamp.wide) - 22.dp, h * stamp.y - 34.dp).size(44.dp).clip(CircleShape).clickable(onClickLabel = "Take it away") { chosen = -1; stamps.removeAt(i) }.semantics { contentDescription = "Take it away" }, Alignment.Center) { Box(Modifier.size(24.dp).clip(CircleShape).background(INK), Alignment.Center) { Symbol(Symbols.Close, 14.dp, Color.White) } } } } }
        } } } } }
        Tools {
            Label(when (tool) { "" -> if (fields.isEmpty()) "Choose what to write, then tap the page" else "Tap a blue field to fill it in"; "Sign" -> if (sign == null) "Write your name first" else "Tap where your name goes"; else -> "Tap the page where it goes" }, Yiu.text(14, 19), Yiu.colors.muted, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            Row { for ((symbol, name) in listOf(Symbols.Letter to "Text", Symbols.Check to "Tick", Symbols.Clock to "Date", Symbols.Pen to "Sign")) Tool(symbol, name, tool == name) { chosen = -1; if (name == "Sign") sheet = "sign"; tool = if (tool == name) "" else name }; Tool(Symbols.Undo, "Back") { chosen = -1; if (stamps.isNotEmpty()) stamps.removeAt(stamps.lastIndex) else values.keys.lastOrNull()?.let { values.remove(it) } } }
        }
    } }
    Sheets(sheet, { sheet = null }) { what -> when (what) {
        is Int -> { val field = fields[what]; key(what) { var typed by remember { mutableStateOf(values[field.name] ?: field.value) }; SheetTitle(field.name.substringAfterLast('.')); if (field.ask == Ask.Pick) Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) { field.all.forEachIndexed { i, it -> PickRow(it, typed == it, i == field.all.lastIndex) { typed = it; values[field.name] = it; sheet = null } } }
            else { Field(field.name.substringAfterLast('.'), typed, "Write here", lines = if (field.rows) 4 else 1, modifier = ready()) { new -> typed = if (field.most > 0) new.take(field.most) else new }; val next = fields.withIndex().firstOrNull { (i, it) -> i > what && it.ask != Ask.Tick }?.index; WideButton(if (next == null) "Done" else "Next", Modifier.padding(top = 14.dp).fillMaxWidth()) { if (typed != field.value || field.name in values) values[field.name] = typed; sheet = next } } } }
        is Stamp -> { var typed by remember { mutableStateOf("") }; SheetTitle("Write on the page"); Field("Text", typed, "Words", lines = 3, modifier = ready()) { typed = it }; WideButton("Put it there", Modifier.padding(top = 14.dp).fillMaxWidth()) { if (typed.isNotBlank()) { val rows = typed.trim().lines(); put(what.copy(text = rows.joinToString("\n"), wide = (rows.maxOf { it.length } * .0092f).coerceIn(.04f, .95f), high = .022f * rows.size)); tool = "" }; sheet = null } }
        "sign" -> SignSheet { sign = it; sheet = null; tool = "Sign" }
        "leave" -> { SheetTitle("Leave without saving?"); Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp)) { WideButton("Leave", Modifier.weight(1f), main = false, onClick = stage.back); WideButton("Stay", Modifier.weight(1f)) { sheet = null } } }
    } }
}
/** Write a name, or take one that is kept behind the PIN. */
@Composable
private fun ColumnScope.SignSheet(done: (List<List<Pair<Float, Float>>>) -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val locker = model.locker; val lines = remember { mutableStateListOf<List<Pair<Float, Float>>>() }; var pin by remember { mutableStateOf("") }
    if (pin.isNotEmpty()) { Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) { PinPad(locker, "place") { if (pin == "keep") { val new = lines.toList(); stage.outside.later { model.addSign(new) }; done(new) } else pin = "" } }; return }
    val kept = if (locker.open) model.signs() else emptyList(); SheetTitle("Write your name"); Pad(lines)
    if (kept.isNotEmpty()) Row(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) { kept.forEachIndexed { i, (_, it) -> Canvas(Modifier.size(120.dp, 60.dp).tapped(RoundedCornerShape(14.dp), Color.White) { done(it) }.semantics { contentDescription = "Kept signature ${i + 1}" }) { draw(it, Color(Pdf.INK), 2.dp.toPx()) } } }
    else if (locker.ready && !locker.open) TextButton("Use one that is kept", symbol = Symbols.Lock) { pin = "open" }
    Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) { WideButton("Again", Modifier.weight(.7f), main = false) { lines.clear() }; WideButton("Use it", Modifier.weight(1f)) { if (lines.isNotEmpty()) done(lines.toList()) } }
    TextButton("Use it and keep it behind the PIN") { if (lines.isNotEmpty()) { if (locker.open) { val new = lines.toList(); stage.outside.later { model.addSign(new) }; done(new) } else pin = "keep" } }
    Small("This is a drawn name, not a digital signature with a certificate.")
}

// Books, letters and texts

/** The words of a PDF file, made to fit the phone. Pages that are only pictures are read when they are needed. */
@Composable
fun TextOf(path: String, page: Int, aloud: Boolean) {
    val stage = LocalStage.current; val model = stage.model; var look by remember { mutableStateOf(false) }; var round by remember { mutableIntStateOf(0) }; val doc by produceState<Doc?>(null, path, round) { val it = model.asText(path); if (it != null && it.pieces.none { p -> p is Words }) { look = true; if (round == 0) { model.readPage(path, page); round++ } }; value = it }; val it = doc
    if (it == null || it.pieces.isEmpty()) { Column { Head(File(path).nameWithoutExtension, "As text"); Nothing(if (it == null || look && round == 0) "Reading the words in the picture." else "There are no words in this document.") }; return }
    BookScreen(path, it, it.pieceOf(page + 1), true, aloud)
}

private class Sheen(val back: Color, val ink: Color, val muted: Color, val control: Color, val said: Color)
private val Ground.look get() = when (this) { Ground.White -> Sheen(Color.White, INK, Color(0xFF5D606B), Color(0xFFECECF1), Color(0xFFFBE0D2)); Ground.Warm -> Sheen(Color(0xFFF6ECD9), INK, Color(0xFF6B5A43), Color(0xFFEADFC9), Color(0xFFFFD9C4)); Ground.Night -> Sheen(Color(0xFF0C0D11), Color(0xFFD9DAE0), Color(0xFFA5A8B3), Color(0xFF26282F), Color(0xFF5A2E17)) }

@Composable
fun BookScreen(path: String, doc: Doc, start: Int, made: Boolean = false, speak: Boolean = false) {
    val stage = LocalStage.current; val model = stage.model; val it = model.options; val look = it.ground.look; val list = rememberLazyListState(start.coerceIn(0, maxOf(doc.pieces.lastIndex, 0))); val scope = rememberCoroutineScope(); var tools by rememberSaveable { mutableStateOf(true) }; var sheet by rememberSaveable { mutableStateOf<String?>(null) }; val aloud = model.aloud; val mine = aloud.on && aloud.path == path
    val now by remember { derivedStateOf { list.firstVisibleItemIndex } }; val page = doc.pageOf(now); val name = doc.title.ifEmpty { File(path).nameWithoutExtension }; var typed by rememberSaveable { mutableStateOf(model.looking.also { model.looking = null }.orEmpty()) }; val kept = model.seen[path]?.kept.orEmpty()
    LaunchedEffect(page, now) { delay(400); if (!made) model.at(path, now, if (!list.canScrollForward) doc.pages else page, doc.pages) }
    LaunchedEffect(Unit) { if (speak && !mine) { aloud.start(path, doc, start, name) }; if (typed.isNotEmpty()) doc.pieces.indexOfFirst { p -> fold(p.words).contains(fold(typed)) }.takeIf { i -> i >= 0 }?.let { i -> list.scrollToItem(i) } }
    LaunchedEffect(mine, aloud.piece) { if (mine && list.layoutInfo.visibleItemsInfo.none { v -> v.index == aloud.piece && v.offset >= 0 && v.offset + v.size <= list.layoutInfo.viewportEndOffset }) list.animateScrollToItem(aloud.piece) }
    DisposableEffect(it.ground) { stage.outside.bars(it.ground == Ground.Night); onDispose { stage.outside.bars(null) } }
    YiuTheme(it.ground == Ground.Night) { Column(Modifier.fillMaxSize().background(look.back)) {
        Head(name, (if (made) "As text, page" else "Page") + " $page of ${doc.pages}", look.ink, look.muted, { sheet = "way" }) { val on = now in kept; if (!made) RoundButton(Symbols.Bookmark, if (on) "Do not keep this page" else "Keep this page", if (on) Yiu.colors.accent else look.control, if (on) Color.White else look.ink) { model.keep(path, now) } }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) { detectTapGestures { tools = !tools } }, list, contentPadding = PaddingValues(start = 26.dp, end = 26.dp, top = 8.dp, bottom = 40.dp)) { itemsIndexed(doc.pieces) { i, piece -> PieceView(doc, piece, it.letters, look, if (mine && aloud.piece == i) aloud.part else null, typed) } }
        AnimatedVisibility(tools, enter = Motion.sheetIn, exit = Motion.sheetOut) { Tools {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                RoundButton(if (mine) Symbols.Pause else Symbols.Volume, if (mine) "Stop reading aloud" else "Read aloud", if (mine) Yiu.colors.accent else Yiu.colors.control, if (mine) Color.White else Yiu.colors.ink) { if (mine) aloud.stop() else { stage.outside.notices(); aloud.start(path, doc, now, name) } }
                Column(Modifier.weight(1f).heightIn(min = 48.dp).semantics(true) { }.clickable(onClickLabel = "Change where it stops") { model.set { copy(chapter = !chapter) } }, Arrangement.Center) { Label(if (mine) "Reading aloud" else "Read aloud", Yiu.text(17, 22, 600)); Label(if (doc.chapters.size > 1 && it.chapter) "Stops after this chapter" else "Goes on to the end", Yiu.text(14, 19), Yiu.colors.muted) }
                val speeds = listOf(.8f, 1f, 1.2f, 1.5f, 1.8f); PillButton("${it.speed.toString().removeSuffix(".0")}×", "Speed ${it.speed}") { model.set { copy(speed = speeds[(speeds.indexOf(speed) + 1) % speeds.size]) }; aloud.again() }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                for ((size, name, by) in listOf(Triple(15, "Smaller letters", -2), Triple(22, "Larger letters", 2))) Box(Modifier.weight(1f).height(48.dp).tapped(CircleShape, Yiu.colors.control) { model.set { copy(letters = (letters + by).coerceIn(14, 34)) } }.semantics { contentDescription = name }, Alignment.Center) { Label("A", Yiu.text(size, size + 4, 600).capped(1f)) }
                for ((ground, name) in listOf(Ground.White to "White paper", Ground.Warm to "Warm paper", Ground.Night to "Night")) Box(Modifier.size(48.dp).clip(CircleShape).clickable { model.set { copy(ground = ground) } }.semantics { contentDescription = name; selected = it.ground == ground }, Alignment.Center) { Box(Modifier.size(36.dp).clip(CircleShape).background(ground.look.back).border(if (it.ground == ground) 3.dp else 1.dp, if (it.ground == ground) Yiu.colors.accent else Color(0xFF8A8D98), CircleShape)) }
            }
        } }
    } }
    Sheets(sheet, { sheet = null }) { _ -> SheetTitle(name); if (doc.by.isNotEmpty()) Label(doc.by, color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 8.dp))
        Find(typed, "Find in it", { new -> typed = new }); val hits = remember(typed) { if (typed.trim().length < 2) emptyList() else doc.pieces.indices.filter { i -> fold(doc.pieces[i].words).contains(fold(typed.trim())) }.take(200) }
        val rows = if (typed.trim().length >= 2) hits.map { i -> val text = doc.pieces[i].words; i to Index.around(text, fold(text).indexOf(fold(typed.trim())), typed.trim().length) } else kept.filter { i -> i < doc.pieces.size && !made }.map { i -> i to "Kept: " + doc.pieces[i].words.take(60) } + doc.chapters.map { c -> c.piece to c.name }
        LazyColumn(Modifier.padding(top = 8.dp).heightIn(max = 420.dp)) { itemsIndexed(rows) { n, (i, text) -> Row(Modifier.fillMaxWidth().clickable { sheet = null; scope.launch { list.scrollToItem(i) } }.rowLine(n == rows.lastIndex).heightIn(min = 52.dp).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Label(text, Yiu.text(16, 21, if (typed.isEmpty() && doc.chapterOf(now)?.piece == i) 700 else 400), modifier = Modifier.weight(1f), lines = 2); Label("${doc.pageOf(i)}", Yiu.second, Yiu.colors.muted) } } }
        if (!made) Row(Modifier.padding(top = 8.dp)) { Act(Symbols.Share, "Share", this) { sheet = null; stage.outside.later { model.toShare(path)?.let { file -> stage.outside.share(listOf(file)) } } }; Act(Symbols.Print, "Print", this) { sheet = null; stage.outside.print(path) } }
    }
}

@Composable
private fun PieceView(doc: Doc, piece: Piece, letters: Int, look: Sheen, said: IntRange?, typed: String) { when (piece) {
    is Words -> {
        val size = letters + when (piece.level) { 0 -> 0; 1 -> 8; 2 -> 4; else -> 2 }; val asked = fold(typed.trim()); val text = remember(piece, said, asked, look) { buildAnnotatedString { append(piece.text); for (l in piece.looks) addStyle(SpanStyle(fontWeight = if (l.bold) FontWeight.W700 else null, fontStyle = if (l.slant) FontStyle.Italic else null), l.from, l.to); if (said != null && !said.isEmpty() && said.last < piece.text.length) addStyle(SpanStyle(background = look.said), said.first, said.last + 1); if (asked.length > 1) { val all = fold(piece.text); var at = all.indexOf(asked); while (at >= 0) { addStyle(SpanStyle(background = Color(0x66FF8A3D)), at, at + asked.length); at = all.indexOf(asked, at + asked.length) } } } }
        Row(Modifier.padding(top = if (piece.level > 0) 10.dp else 0.dp, bottom = if (piece.bullet.isNotEmpty()) 8.dp else (letters * .8f).dp)) { if (piece.bullet.isNotEmpty()) Label(piece.bullet, Yiu.text(letters, letters * 3 / 2), look.muted, Modifier.widthIn(min = 26.dp).padding(end = 8.dp)); BasicText(text, Modifier.weight(1f).then(if (piece.level > 0) Modifier.semantics { heading() } else Modifier), Yiu.text(size, size * 3 / 2, if (piece.level > 0) 600 else 400).copy(color = look.ink)) }
    }
    is Shown -> { val picture by produceState<ImageBitmap?>(null, piece) { value = withContext(Dispatchers.IO) { doc.picture(piece.name)?.let { small(it, 1200) } } }; picture?.let { Image(it, piece.about.ifEmpty { "Picture" }, Modifier.fillMaxWidth().padding(bottom = 16.dp).heightIn(max = 460.dp).aspectRatio(it.width.toFloat() / it.height, it.height > it.width * 1.3f).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Fit) } }
    is Table -> { val most = piece.rows.maxOfOrNull { it.size } ?: 0; val wide = remember(piece) { List(most) { c -> (piece.rows.maxOf { it.getOrNull(c)?.length ?: 0 } * letters * .5f + 24).coerceIn(56f, 200f).dp } }
        Column(Modifier.padding(bottom = 16.dp).fillMaxWidth().horizontalScroll(rememberScrollState()).border(1.dp, look.control, RoundedCornerShape(12.dp))) { piece.rows.forEachIndexed { r, row -> Row(Modifier.background(if (r == 0) look.control else Color.Transparent)) { for (c in 0 until most) Label(row.getOrElse(c) { "" }, Yiu.text(maxOf(letters - 3, 13), letters * 4 / 3, if (r == 0) 600 else 400), look.ink, Modifier.width(wide[c]).padding(horizontal = 10.dp, vertical = 8.dp)) } } } }
} }

// Sheets

@Composable
private fun SheetScreen(path: String, sheets: List<Sheet>) {
    val stage = LocalStage.current; val model = stage.model; val asked = remember { model.looking.also { model.looking = null }.orEmpty() }; var number by rememberSaveable { mutableIntStateOf((if (asked.isEmpty()) model.seen[path]?.spot ?: 0 else sheets.indexOfFirst { fold(it.text).contains(fold(asked.trim())) }).coerceIn(0, sheets.lastIndex)) }; val sheet = sheets[number]; var typed by rememberSaveable { mutableStateOf(asked) }; var finding by rememberSaveable { mutableStateOf(asked.isNotEmpty()) }
    var column by rememberSaveable(number) { mutableIntStateOf(-1) }; var down by rememberSaveable(number) { mutableStateOf(false) }; var cell by rememberSaveable(number) { mutableStateOf<Pair<Int, Int>?>(null) }; val order = remember(sheet, column, down) { if (column < 0) sheet.rows.indices.toList() else sheet.order(column, down) }; val across = rememberScrollState(); val list = rememberLazyListState(); val word = fold(typed.trim())
    val scale = LocalDensity.current.fontScale; val wide = remember(sheet, scale) { List(sheet.wide) { c -> (sheet.rows.take(300).maxOf { row -> row.getOrNull(c)?.text?.lineSequence()?.maxOf { it.length } ?: 0 } * 9.6f * scale + 36).coerceIn(48f, 220f * scale).dp } }
    LaunchedEffect(number) { model.at(path, number, 1, sheets.size) }; val hits = remember(order, word, sheet) { if (word.length < 2) emptyList() else order.indices.filter { r -> sheet.rows[order[r]].any { fold(it.text).contains(word) } } }; LaunchedEffect(hits) { hits.firstOrNull()?.let { list.scrollToItem(maxOf(it - sheet.heads, 0)) } }; val scope = rememberCoroutineScope(); BackHandler(finding) { finding = false; typed = "" }
    @Composable fun Line(r: Int, last: Boolean) { val top = r < sheet.heads; val sum = r !in sheet.body; @Composable fun One(c: Int) { val it = sheet.cell(r, c); val on = cell == r to c; val hit = word.length > 1 && fold(it.text).contains(word)
        Box(Modifier.width(wide[c]).fillMaxHeight().heightIn(min = 48.dp).background(if (on) Yiu.colors.accent.copy(alpha = if (Yiu.colors.dark) .45f else .18f) else if (hit) Color(0x55FF8A3D) else Color.Transparent).clickable(onClickLabel = if (top) "Sort" else "Explain") { if (top) { if (column == c) { if (down) { column = -1; down = false } else down = true } else { column = c; down = false }; cell = null } else cell = r to c }.padding(horizontal = 10.dp, vertical = 8.dp), if (it.number != null || top && c > 0) Alignment.CenterEnd else Alignment.CenterStart) { Label(it.text + if (top && column == c) if (down) " ↓" else " ↑" else "", Yiu.text(15, 20, if (sum && !top) 700 else if (top || c == 0) 600 else 400), align = if (it.number != null || top && c > 0) TextAlign.End else TextAlign.Start, lines = 4) } }
        // The first column stays, so that a row keeps its name.
        Row(Modifier.rowLine(last).height(IntrinsicSize.Min)) { One(0); Row(Modifier.weight(1f).fillMaxHeight().horizontalScroll(across)) { for (c in 1 until sheet.wide) One(c) } } }
    Column(Modifier.fillMaxSize()) {
        if (finding) Row(Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 5.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Find(typed, "Find in it", { typed = it }) }; if (word.length > 1) Label("${hits.size}", Yiu.second, Yiu.colors.muted); RoundButton(Symbols.Expand, "Next") { hits.firstOrNull { it - sheet.heads > list.firstVisibleItemIndex }.let { it ?: hits.firstOrNull() }?.let { scope.launch { list.scrollToItem(maxOf(it - sheet.heads, 0)) } } }; RoundButton(Symbols.Close, "Close") { finding = false; typed = "" } }
        else Head(File(path).nameWithoutExtension, when (File(path).extension.lowercase()) { "ods" -> "OpenDocument"; "csv", "tsv" -> "Table"; else -> "Excel" }) { RoundButton(Symbols.Search, "Find") { finding = true }; RoundButton(Symbols.Share, "Share") { stage.outside.later { model.toShare(path)?.let { stage.outside.share(listOf(it)) } } } }
        if (sheets.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) { sheets.forEachIndexed { i, it -> Chip(it.name, i == number) { number = i } } }
        if (sheet.rows.isEmpty()) Nothing("This sheet is empty.") else Column(Modifier.weight(1f, false).padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(20.dp)).background(Yiu.colors.surface)) { for (r in 0 until sheet.heads) Line(r, false); LazyColumn(Modifier.weight(1f, false), list) { items(order.size - sheet.heads) { i -> Line(order[i + sheet.heads], i == order.size - sheet.heads - 1) } } }
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 14.dp)) { cell?.let { (r, c) -> val (name, text) = sheet.explain(r, c); YiuCard(Modifier.padding(top = 4.dp)) { FactRow(Symbols.Table, name, text, true) } }; Small("Tap a column to sort it, or a cell to see how it is counted. Sheets are for reading; the file stays as it is.", Modifier.padding(top = 10.dp)) }
    }
}
