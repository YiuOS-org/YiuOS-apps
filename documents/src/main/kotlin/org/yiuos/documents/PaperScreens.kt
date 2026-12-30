package org.yiuos.documents

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import java.io.File
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as MonthStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.yiuos.shared.*

/** All pages of a document in rows of three. */
@Composable
fun PagesScreen(path: String) {
    val stage = LocalStage.current; val model = stage.model; val outside = stage.outside; val locked = model.isPaper(path); val all = leaves(path); val chosen = remember { mutableStateListOf<Int>() }; val order = remember { mutableStateListOf<Int>() }; var sheet by remember { mutableStateOf<String?>(null) }; var gone by remember { mutableStateOf<String?>(null) }; val grid = rememberLazyGridState(); val size by produceState(0L, model.changes) { value = withContext(Dispatchers.IO) { File(path).length() } }
    var held by remember { mutableStateOf<Int?>(null) }; var pull by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(all) { if (all != null) { order.clear(); order.addAll(0 until all.count); chosen.clear() } }
    fun change(what: String, leaves: List<Leaf>) { outside.later { model.arrange(path, leaves)?.let { if (it != path) stage.swap("pages $it") else gone = what } } }
    fun some(done: (List<Int>) -> Unit) { if (chosen.isEmpty()) sheet = "none" else done(chosen.toList()) }
    LaunchedEffect(model.locker.open) { if (locked && !model.locker.open) stage.back() }
    Box(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize()) {
        Head("Pages and more", File(path).nameWithoutExtension) { if (all != null && all.count > 1) PillButton(if (chosen.size == all.count) "None" else "All") { if (chosen.size == all.count) chosen.clear() else { chosen.clear(); chosen.addAll(0 until all.count) } } }
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.weight(1f), grid, PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (all != null) {
                items(order.size, key = { order[it] }) { at -> val page = order.getOrNull(at); if (page != null && page < all.count) { val on = page in chosen; val mine = held == page
                    Column(Modifier.zIndex(if (mine) 1f else 0f).then(if (mine) Modifier else Modifier.animateItem()).graphicsLayer { if (mine) { translationX = pull.x; translationY = pull.y; scaleX = 1.05f; scaleY = 1.05f } }.semantics(true) { contentDescription = "Page ${at + 1}"; selected = on }.pointerInput(page, locked) { if (!locked) detectDragGesturesAfterLongPress({ held = page; pull = Offset.Zero }, { held = null; if (order.toList() != (0 until all.count).toList()) change("Page moved", order.map { Leaf(it) }) }, { held = null; order.clear(); order.addAll(0 until all.count) }) { touch, by -> touch.consume(); pull += by
                        val shown = grid.layoutInfo.visibleItemsInfo; val me = shown.find { it.key == page } ?: return@detectDragGesturesAfterLongPress; val x = me.offset.x + me.size.width / 2 + pull.x; val y = me.offset.y + me.size.height / 2 + pull.y
                        val to = shown.find { it.key is Int && it.key != page && x >= it.offset.x && x <= it.offset.x + it.size.width && y >= it.offset.y && y <= it.offset.y + it.size.height } ?: return@detectDragGesturesAfterLongPress; pull += Offset((me.offset.x - to.offset.x).toFloat(), (me.offset.y - to.offset.y).toFloat()); order.remove(page); order.add(to.index, page) } }.clickable { if (on) chosen.remove(page) else chosen.add(page) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.clip(RoundedCornerShape(10.dp)).border(if (on) 3.dp else 1.dp, if (on) Yiu.colors.accent else Yiu.colors.line, RoundedCornerShape(10.dp))) { PageView(path, all, page); if (on) Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(26.dp).pop().clip(CircleShape).background(Yiu.colors.accent), Alignment.Center) { Symbol(Symbols.Check, 16.dp, Color.White) } }
                        Label("${at + 1}", Yiu.text(14, 20, if (on) 700 else 400), modifier = Modifier.padding(top = 4.dp))
                    } } }
                if (!locked) item(key = "add") { Column(Modifier.fillMaxWidth().aspectRatio(.72f).tapped(RoundedCornerShape(10.dp), Yiu.colors.control) { sheet = "add" }, Arrangement.Center, Alignment.CenterHorizontally) { Symbol(Symbols.Plus, 24.dp); Label("Add pages", Yiu.text(14, 19, 600), modifier = Modifier.padding(top = 6.dp)) } }
            }
            item(key = "rest", span = { GridItemSpan(3) }) { Column {
                if (!locked) Small("Tap pages to choose them. Hold one to move it.", Modifier.padding(bottom = 12.dp))
                YiuCard {
                    if (!locked) { LinkRow("Put another document behind it", "PDF, picture or scan", symbol = Symbols.Merge) { sheet = "add" }; LinkRow("Make the file smaller", "Now ${megabytes(size)}", symbol = Symbols.Down) { sheet = "small" }
                        if (model.password(path) == null) LinkRow("Lock with a password", "Nobody opens it without it", symbol = Symbols.Lock) { sheet = "lock" } else LinkRow("Take the password away", "Everybody can open it then", symbol = Symbols.Lock) { outside.later { model.unlock(path) } } }
                    LinkRow("Print", symbol = Symbols.Print, last = true) { outside.print(path) }
                }
            } }
        }
        AnimatedVisibility(chosen.isNotEmpty(), enter = Motion.sheetIn, exit = Motion.sheetOut) { Tools { Label("${chosen.size} chosen", Yiu.text(14, 20, 600), modifier = Modifier.padding(horizontal = 12.dp)); Row {
            if (!locked) { Tool(Symbols.Turn, "Turn") { some { now -> change("Turned", order.map { Leaf(it, turn = if (it in now) 90 else 0) }) } }; Tool(Symbols.Copy, "Take out") { some { now -> outside.later { model.takeOut(path, now)?.let { stage.swap("read $it") } } } } }
            Tool(Symbols.Share, "Share") { some { now -> outside.later { model.pagesToShare(path, now)?.let { outside.share(listOf(it)) } } } }
            if (!locked) Tool(Symbols.Delete, "Delete") { some { now -> if (now.size == order.size) sheet = "last" else change(if (now.size == 1) "Page deleted" else "${now.size} pages deleted", order.filter { it !in now }.map { Leaf(it) }) } }
        } } }
    }; UndoBar(gone, { gone = null; outside.later { model.undo() } }, if (chosen.isEmpty()) 24.dp else 120.dp) { gone = null } }
    Sheets(sheet, { sheet = null }) { what -> when (what) {
        "last" -> { SheetTitle("These are all its pages"); Label("A document needs at least one page. To remove the document, hold it in the list.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 14.dp)); WideButton("Good", Modifier.fillMaxWidth()) { sheet = null } }
        "add" -> { fun put(files: List<File>) { sheet = null; if (files.isNotEmpty()) outside.later { model.behind(path, files.map { it.path })?.let { if (it != path) stage.swap("pages $it") else gone = "Pages added" } } }; SheetTitle("Put behind it"); BigRow(Symbols.Page, Color(0xFFFBDAD7), Color(0xFF7C1712), "A PDF or a scan", "All its pages") { outside.pick(Bring.Papers, ::put) }; BigRow(Symbols.Photo, Color(0xFFDBE6F8), Color(0xFF173F78), "Pictures", "One page each", true) { outside.pick(Bring.Pictures, ::put) } }
        "small" -> { var made by remember { mutableStateOf<File?>(null) }; var tried by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { made = model.smaller(path); tried = true }; val it = made; SheetTitle("Make the file smaller")
            if (it == null || it.length() > size * 9 / 10) { Label(if (tried) "It cannot get much smaller than ${megabytes(size)}." else "Looking how small it can get.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 12.dp)) } else { Label("Now ${megabytes(size)}, for email ${megabytes(it.length())}. Pictures lose a little sharpness, words stay as they are.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 14.dp)); WideButton("Share the small one", Modifier.fillMaxWidth()) { sheet = null; outside.share(listOf(it)) }; WideButton("Keep it next to this one", Modifier.padding(top = 10.dp).fillMaxWidth(), main = false) { sheet = null; outside.later { model.keepSmaller(path, it)?.let { new -> stage.swap("read $new") } } } } }
        "lock" -> { var typed by remember { mutableStateOf("") }; var again by remember { mutableStateOf("") }; SheetTitle("Lock with a password"); Field("Password", typed, "Password", kind = KeyboardType.Password, secret = true) { typed = it }; Spacer(Modifier.height(10.dp)); Field("Once more", again, "Once more", kind = KeyboardType.Password, secret = true) { again = it }; Small(if (again.isNotEmpty() && !typed.startsWith(again)) "Those are not the same." else "If you forget it, nobody can open the document. Send the password another way than the document.", Modifier.padding(vertical = 12.dp)); WideButton("Lock", Modifier.fillMaxWidth(), main = typed.isNotEmpty() && typed == again) { if (typed.isNotEmpty() && typed == again) { sheet = null; outside.later { model.lock(path, typed) } } } }
    } }
}

// Your papers

@Composable
fun PapersScreen(folder: String) {
    val stage = LocalStage.current; val model = stage.model; val locker = model.locker; val outside = stage.outside; var sheet by remember { mutableStateOf<Any?>(null) }; var leave by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { outside.secret(true); onDispose { outside.secret(false) } }
    LaunchedEffect(locker.open, model.waiting) { if (locker.open) model.waiting?.let { sheet = New(it) } }
    Page(bottom = 30.dp) {
        item { BackLink(if (folder.isEmpty()) "Documents" else "Your papers", stage.back) }
        if (!locker.open) { item { PinPad(locker, "place", forgot = { leave = true }) }; return@Page }
        item { ScreenTitle(folder.ifEmpty { "Your papers" }) { RoundButton(Symbols.Lock, "Lock now") { model.close() }; Spacer(Modifier.width(8.dp)); RoundButton(Symbols.Plus, "Add a paper") { sheet = "add" } }; if (folder.isEmpty()) Small("Encrypted, and in no other app", Modifier.padding(bottom = 12.dp)) }
        val mine = model.papers(folder); val folders = if (folder.isEmpty()) model.folders() else emptyMap()
        if (mine.isEmpty() && folders.isEmpty()) item { Nothing("Your ID, passport, insurance or guarantees. Tap + to add the first one.") }
        if (mine.isNotEmpty()) itemsIndexed(mine, key = { _, it -> it.kept.id }) { i, it -> PaperRow(it, i == 0, i == mine.lastIndex, { sheet = it }) { outside.later { model.show(it.kept)?.let { file -> stage.go("read ${file.path}") } } } }
        if (folders.isNotEmpty()) item { SectionTitle("Folders"); YiuCard { val all = folders.entries.toList(); all.forEachIndexed { i, (name, some) -> LinkRow(name, "${some.size} paper${if (some.size == 1) "" else "s"}", some.count { model.left(it.until) != null }.let { n -> if (n == 0) "" else "$n end${if (n == 1) "s" else ""} soon" }, symbol = Symbols.Folder, last = i == all.lastIndex) { stage.go("folder $name") } } } }
        if (folder.isEmpty()) item { Column(Modifier.padding(top = 12.dp)) { YiuCard { SwitchRow("Tell me before a paper runs out", "30 days before", model.options.warn, true) { on -> model.set { copy(warn = on) }; if (on) outside.notices() } }; Small("Closing the app or locking the phone locks them again.", Modifier.padding(top = 12.dp)) } }
    }
    Sheets(sheet, { sheet = null; model.waiting = null }) { what -> when (what) {
        "add" -> { SheetTitle("Add a paper"); BigRow(Symbols.Photo, Sand, Bark, "From pictures", "Front and back become one paper") { outside.pick(Bring.Pictures) { if (it.isNotEmpty()) model.waiting = it } }; BigRow(Symbols.Page, Color(0xFFFBDAD7), Color(0xFF7C1712), "From a PDF", "Also a scan made with Camera", true) { outside.pick(Bring.Papers) { if (it.isNotEmpty()) model.waiting = it } } }
        is New -> PaperSheet(null, what.files.first().nameWithoutExtension, folder) { name, where, until -> val files = what.files; sheet = null; model.waiting = null; outside.later { model.addPaper(name, files, where, until) } }
        is Card -> PaperSheet(what, what.name, what.folder, { sheet = null; outside.later { model.removePaper(what.kept) } }) { name, where, until -> sheet = null; outside.later { model.changePaper(what.kept, name, where, until) } }
    } }
    Sheets(if (leave) true else null, { leave = false }) { SheetTitle("Without the PIN they cannot be opened"); Label("Nobody can, also not the makers of Documents. You can only delete the locked papers and signatures and start again with a new PIN.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 16.dp)); WideButton("Delete them and start again", Modifier.fillMaxWidth()) { leave = false; model.forget() } }
}
private class New(val files: List<File>)
/** A picture for a paper, from the words in its name. */
fun faceOf(name: String): Triple<Symbols, Color, Color> { val it = fold(name); fun any(vararg words: String) = words.any { word -> word in it }
    return when { any("passport", "visa", "διαβατ") -> Triple(Symbols.Globe, Color(0xFFE6DEF7), Color(0xFF46297F)); any("health", "doctor", "vaccin", "medic", "υγει") -> Triple(Symbols.Heart, Color(0xFFFBDAD7), Color(0xFF7C1712)); any("licen", "driv", "διπλωμα") -> Triple(Symbols.User, Color(0xFFD3EBDC), Color(0xFF11492F)); any("card", "identity", "ταυτοτ") || it.split(' ').contains("id") -> Triple(Symbols.User, Color(0xFFDBE6F8), Color(0xFF173F78)); else -> Type.Pdf.look } }
@Composable
private fun PaperRow(it: Card, first: Boolean, last: Boolean, hold: () -> Unit, open: () -> Unit) { val left = LocalStage.current.model.left(it.until)
    Box(Modifier.fillMaxWidth().inCard(first, last).combinedClickable(onLongClickLabel = "Change", onLongClick = hold, onClick = open).padding(start = 16.dp, end = 4.dp)) { Row(Modifier.fillMaxWidth().rowLine(last).heightIn(min = 64.dp).padding(vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { faceOf(it.name).let { (symbol, back, ink) -> Tile(symbol, back, ink) }; Column(Modifier.weight(1f)) { Label(it.name, Yiu.text(17, 22, 600), lines = 2); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) { Label(it.until?.let { day -> "Until " + day.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)) } ?: "${it.pages} page${if (it.pages == 1) "" else "s"}", Yiu.text(14, 19), Yiu.colors.muted)
        if (left != null) Box(Modifier.clip(CircleShape).background(Sand).padding(horizontal = 9.dp, vertical = 2.dp)) { Label(left, Yiu.text(13, 17, 700).capped(), Bark, lines = 1) } } }
        RoundButton(Symbols.More, "Change ${it.name}", Color.Transparent, Yiu.colors.muted, hold) } } }
@Composable
private fun ColumnScope.PaperSheet(old: Card?, first: String, place: String, delete: (() -> Unit)? = null, done: (String, String, LocalDate?) -> Unit) {
    val model = LocalStage.current.model; var name by remember { mutableStateOf(first) }; var folder by remember { mutableStateOf(place) }; var until by remember { mutableStateOf(old?.until) }; var day by remember { mutableStateOf(false) }
    if (day) { UntilSheet(until ?: model.now().toLocalDate().plusYears(1)) { until = it; day = false }; return }
    SheetTitle(if (old == null) "New paper" else "Change"); Field("Name", name, "ID, passport, guarantee") { name = it }
    Row(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (each in (listOf("House", "Guarantees", "School", "Health", "Car") + model.folders().keys).distinct()) Chip(each, folder == each, Yiu.colors.control) { folder = if (folder == each) "" else each } }
    Row(Modifier.padding(vertical = 6.dp).fillMaxWidth().heightIn(min = 56.dp).clickable { day = true }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Symbol(Symbols.Calendar, 22.dp); Label(until?.let { "Runs out on " + it.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)) } ?: "It does not run out", Yiu.text(16, 22), modifier = Modifier.weight(1f)); if (until != null) TextButton("Never") { until = null } else Label("Choose a day", Yiu.text(15, 20, 600), Yiu.colors.accentInk) }
    if (old == null) Small("A copy is kept here. The first one stays where it is; delete it if nobody should see it.", Modifier.padding(bottom = 12.dp))
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { if (delete != null) WideButton("Delete", Modifier.weight(.7f), main = false, onClick = delete); WideButton("Keep", Modifier.weight(1f)) { if (name.isNotBlank()) done(name.trim(), folder, until) } }
}
@Composable
private fun ColumnScope.UntilSheet(start: LocalDate, done: (LocalDate) -> Unit) {
    var day by remember { mutableIntStateOf(start.dayOfMonth) }; var month by remember { mutableIntStateOf(start.monthValue) }; var year by remember { mutableIntStateOf(start.year) }; val from = LocalStage.current.model.now().year - 1; val most = YearMonth.of(year, month).lengthOfMonth(); SheetTitle("Runs out on")
    Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) { Wheel("Day", minOf(day, most) - 1, most, 28, 64.dp, { "${it + 1}" }) { day = it + 1 }; Wheel("Month", month - 1, 12, 28, 100.dp, { Month.of(it + 1).getDisplayName(MonthStyle.SHORT, Locale.ENGLISH) }) { month = it + 1 }; Wheel("Year", (year - from).coerceIn(0, 40), 41, 28, 96.dp, { "${from + it}" }) { year = from + it } }
    WideButton("Set the day", Modifier.padding(top = 14.dp).fillMaxWidth()) { done(LocalDate.of(year, month, minOf(day, most))) }
}

@Composable
fun SignsScreen() {
    val stage = LocalStage.current; val model = stage.model; val locker = model.locker; var sheet by remember { mutableStateOf(false) }; val lines = remember { mutableStateListOf<List<Pair<Float, Float>>>() }
    DisposableEffect(Unit) { stage.outside.secret(true); onDispose { stage.outside.secret(false) } }
    Page(bottom = 30.dp) {
        item { BackLink("Settings", stage.back) }
        if (!locker.open) { item { PinPad(locker, "place") }; return@Page }
        item { ScreenTitle("Signatures") { RoundButton(Symbols.Plus, "New signature") { lines.clear(); sheet = true } } }
        val all = model.signs(); if (all.isEmpty()) item { Nothing("No signature is kept. Tap + to write one.") }
        items(all, key = { it.first.id }) { (kept, it) -> Row(Modifier.padding(bottom = 10.dp).fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Written(it, Modifier.weight(1f).aspectRatio(2.4f).clip(RoundedCornerShape(14.dp)).background(Color.White)); RoundButton(Symbols.Delete, "Delete this signature") { stage.outside.later { model.removePaper(kept) } } } }
    }
    Sheets(if (sheet) true else null, { sheet = false }) { SheetTitle("Write your name"); Pad(lines); Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) { WideButton("Again", Modifier.weight(.7f), main = false) { lines.clear() }; WideButton("Keep it", Modifier.weight(1f)) { if (lines.isNotEmpty()) { val new = lines.toList(); sheet = false; stage.outside.later { model.addSign(new) } } } } }
}
