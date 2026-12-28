package org.yiuos.gallery

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.yiuos.shared.*
import kotlin.math.abs
import kotlin.math.hypot

private val whole = Box(0f, 0f, 1f, 1f); private val shapes = listOf("Free" to 0f, "1:1" to 1f, "3:4" to 3 / 4f, "16:9" to 16 / 9f, "9:16" to 9 / 16f)
private val inks = listOf("White" to Color.White, "Black" to Color(0xFF17181D), "Orange" to Color(0xFFE8622A), "Yellow" to Color(0xFFF2C230), "Green" to Color(0xFF2EA567), "Blue" to Color(0xFF2F6FD6))
private val wides = listOf(.008f, .016f, .032f)

/** Moves a corner or the whole frame. [shape] is width by height in parts of the picture, 0 lets it free. */
fun dragged(box: Box, corner: Int, dx: Float, dy: Float, shape: Float): Box {
    if (corner < 0) { val x = dx.coerceIn(-box.left, 1 - box.right); val y = dy.coerceIn(-box.top, 1 - box.bottom); return Box(box.left + x, box.top + y, box.right + x, box.bottom + y) }
    val left = corner % 2 == 0; val top = corner < 2; val fx = if (left) box.right else box.left; val fy = if (top) box.bottom else box.top; var w = (if (left) fx - (box.left + dx) else box.right + dx - fx).coerceIn(.1f, if (left) fx else 1 - fx); var h = (if (top) fy - (box.top + dy) else box.bottom + dy - fy).coerceIn(.1f, if (top) fy else 1 - fy)
    if (shape > 0) { h = w / shape; val most = if (top) fy else 1 - fy; if (h > most) { h = most; w = h * shape } }
    return Box(if (left) fx - w else fx, if (top) fy - h else fy, if (left) fx else fx + w, if (top) fy else fy + h)
}
/** A quarter to the right, as it is seen. */ fun Recipe.right() = copy(turns = (turns + if (mirror) 3 else 1) % 4, crop = Box(1 - crop.bottom, crop.left, 1 - crop.top, crop.right))
fun Recipe.swapped() = copy(mirror = !mirror, crop = Box(1 - crop.right, crop.top, 1 - crop.left, crop.bottom))

@Composable
internal fun EditScreen(path: String) {
    val stage = LocalStage.current; val model = stage.model; val photo = model.photo(path); val limit = 1000; if (photo == null) { LaunchedEffect(model.loaded) { if (model.loaded) stage.back() }; return }
    val source by produceState<ImageBitmap?>(null, path) { value = stage.outside.picture(path, limit)?.let { big -> withContext(Dispatchers.Default) { val bitmap = big.asAndroidBitmap().let { if (it.config == android.graphics.Bitmap.Config.HARDWARE) it.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else it }; Edit.make(bitmap, Recipe(), limit).asImageBitmap() } } }
    var recipe by remember { mutableStateOf(Recipe()) }; val before = remember { mutableStateListOf<Recipe>() }; var part by rememberSaveable { mutableStateOf("Light") }; var now by rememberSaveable { mutableStateOf("Brightness") }; var old by remember { mutableStateOf(false) }; var auto by remember { mutableStateOf(false) }; var shape by rememberSaveable { mutableStateOf("Free") }; var ink by rememberSaveable { mutableIntStateOf(0) }; var wide by rememberSaveable { mutableIntStateOf(1) }; var tool by rememberSaveable { mutableStateOf("Pen") }; var writing by rememberSaveable { mutableStateOf(false) }; var line by remember { mutableStateOf(emptyList<Pair<Float, Float>>()) }; var leave by remember { mutableStateOf(false) }; /** Drawn already, but not on the picture yet. */ var held by remember { mutableStateOf(emptyList<Pair<Float, Float>>()) }
    fun change(new: Recipe, step: Boolean = true) { if (step) { before += recipe; if (before.size > 40) before.removeAt(0) }; recipe = new }
    fun leave() { if (recipe == Recipe()) stage.back() else leave = true }; androidx.activity.compose.BackHandler { leave() }
    val crop = part == "Crop"; val seen = if (old) Recipe() else if (crop) recipe.copy(crop = whole) else recipe; val picture by produceState<ImageBitmap?>(null, source, seen) { val from = source ?: return@produceState; value = withContext(Dispatchers.Default) { Edit.make(from.asAndroidBitmap(), seen).asImageBitmap() } }
    LaunchedEffect(picture) { held = emptyList() }
    val small by produceState<Map<String, ImageBitmap>>(emptyMap(), source) { val from = source ?: return@produceState; value = withContext(Dispatchers.Default) { val tiny = Edit.make(from.asAndroidBitmap(), Recipe(), 160); Edit.LOOKS.associateWith { Edit.make(tiny, Recipe(look = it)).asImageBitmap() } } }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(56.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { TextButton("Cancel", Yiu.colors.ink) { leave() }; Spacer(Modifier.weight(1f)); if (before.isNotEmpty()) RoundButton(Symbols.Undo, "Undo") { recipe = before.removeAt(before.lastIndex); auto = false; if (recipe.crop == whole) shape = "Free" }; PillButton("Save", main = true) { if (recipe == Recipe()) stage.back() else { model.save(photo, recipe) { new -> if (new != path) model.row = listOf(new) + model.row }; stage.back() } } }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Alignment.Center) { val image = picture; if (image != null) {
            val ratio = image.width / image.height.toFloat(); val room = maxWidth / maxHeight; Box(if (ratio > room) Modifier.width(maxWidth).aspectRatio(ratio) else Modifier.height(maxHeight).aspectRatio(ratio, true)) {
                Image(image, "The photo you are editing", Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.FillBounds)
                if (crop && !old) Frame(recipe.crop, shapes.first { it.first == shape }.second.let { if (it > 0) it / ratio else 0f }, { before += recipe }) { recipe = recipe.copy(crop = it) }
                if (part == "Draw" && !old) { val latest by rememberUpdatedState(recipe); val pen = wides[wide]; val color = inks[ink].second
                    Canvas(Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)).semantics { contentDescription = "Draw here" }.pointerInput(tool, pen, color) { awaitEachGesture { val down = awaitFirstDown(); down.consume(); fun spot(at: Offset) = (at.x / size.width).coerceIn(0f, 1f) to (at.y / size.height).coerceIn(0f, 1f)
                        if (tool == "Words") { val words = latest.marks.filterIsInstance<Mark.Words>().minByOrNull { val (x, y) = latest.to(it.x, it.y); val (a, b) = spot(down.position); hypot(x - a, y - b) }; if (words == null) { if (awaitPointerEvent().changes.none { it.pressed }) writing = true; return@awaitEachGesture }; before += latest; val at = latest.marks.indexOf(words); val start = latest.to(words.x, words.y); drag(down.id) { move -> move.consume(); val by = move.position - down.position; val (x, y) = latest.back((start.first + by.x / size.width).coerceIn(0f, 1f), (start.second + by.y / size.height).coerceIn(0f, 1f)); recipe = latest.copy(marks = latest.marks.toMutableList().also { it[at] = words.copy(x = x, y = y) }) } }
                        else { line = listOf(spot(down.position)); drag(down.id) { move -> move.consume(); line = line + spot(move.position) }; val points = line.map { latest.back(it.first, it.second) }; change(latest.copy(marks = latest.marks + if (tool == "Blur") Mark.Blur(points, pen * 5) else Mark.Line(points, color.toArgb(), pen))); held = line; line = emptyList() }
                    } }) { for (line in listOf(held, line)) if (line.isNotEmpty()) { val way = Path().apply { line.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x * size.width, y * size.height) else lineTo(x * size.width, y * size.height) }; if (line.size == 1) relativeLineTo(.1f, 0f) }; val long = maxOf(size.width / recipe.crop.wide, size.height / recipe.crop.high); drawPath(way, if (tool == "Blur") Color(0x99C0C0C8) else color, style = Stroke(long * if (tool == "Blur") pen * 5 else pen, cap = StrokeCap.Round, join = StrokeJoin.Round)) } } }
            } } }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(148.dp)) { when (part) {
            "Light" -> { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill(Symbols.Wand, "By itself", auto) { source?.let { from -> if (auto) change(recipe.copy(light = emptyMap())) else { val pixels = IntArray(from.width * from.height); from.readPixels(pixels); change(recipe.copy(light = Edit.auto(pixels))) }; auto = !auto } }; Pill(Symbols.Undo, if (old) "Edited" else "Before", old) { old = !old } }
                val value = recipe.light[now] ?: 0; Row(verticalAlignment = Alignment.CenterVertically) { var last by remember(now) { mutableLongStateOf(0L) }; Slider(value, -50..50, now, Modifier.weight(1f), said = "$now ${if (value > 0) "+" else ""}$value") { val time = System.currentTimeMillis(); change(recipe.copy(light = recipe.light + (now to it)), time - last > 700); last = time; auto = false } }
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (name in Edit.LIGHTS) { val v = recipe.light[name] ?: 0; Row(Modifier.height(44.dp).tapped(CircleShape, Yiu.colors.control) { now = name }.then(if (name == now) Modifier.border(2.dp, Yiu.colors.accentInk, CircleShape) else Modifier).semantics { selected = name == now }.padding(horizontal = 14.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Label(name, Yiu.text(15, 20, 600).capped()); Label(if (v > 0) "+$v" else "$v", Yiu.text(15, 20, 600).capped(), Yiu.colors.muted) } } } }
            "Filters" -> Row(Modifier.padding(top = 14.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (name in Edit.LOOKS) Column(Modifier.width(72.dp).clickable(role = Role.Button) { change(recipe.copy(look = name)) }.semantics { selected = recipe.look == name }, horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.size(72.dp).then(if (recipe.look == name) Modifier.border(3.dp, Yiu.colors.accentInk, RoundedCornerShape(20.dp)).padding(3.dp) else Modifier).clip(RoundedCornerShape(17.dp)).background(Yiu.colors.control)) { small[name]?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }; Label(name, Yiu.text(14, 20, 600).capped(), modifier = Modifier.padding(top = 3.dp)) } }
            "Crop" -> { val turned = source?.let { val a = it.width / it.height.toFloat(); if (recipe.sideways) 1 / a else a } ?: 1f; Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(6.dp)) { for ((name, by) in shapes) Box(Modifier.weight(1f).height(48.dp).tapped(CircleShape, if (shape == name) Yiu.colors.accent else Yiu.colors.control) { shape = name; change(recipe.copy(crop = if (by > 0) Edit.fit(turned, by) else whole)) }.semantics { selected = shape == name }, Alignment.Center) { Label(name, Yiu.text(15, 20, 600).capped(), Color.White, lines = 1) } }
                Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) { Pill(Symbols.Flip, "Turn", false) { change(recipe.right()); shape = "Free" }; Pill(Symbols.Swap, "Mirror", false) { change(recipe.swapped()) } } }
            else -> { Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween) { inks.forEachIndexed { i, (name, color) -> Box(Modifier.size(44.dp).clip(CircleShape).background(if (i == ink) Yiu.colors.accentInk else Yiu.colors.control).padding(4.dp).clip(CircleShape).background(color).clickable(role = Role.Button) { ink = i }.semantics { contentDescription = name; selected = i == ink }) }; Box(Modifier.size(44.dp).tapped(CircleShape, Yiu.colors.control) { wide = (wide + 1) % 3 }.semantics { contentDescription = "How wide: ${wide + 1} of 3" }, Alignment.Center) { Box(Modifier.size((8 + wide * 8).dp).clip(CircleShape).background(Color.White)) } }
                Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) { for ((name, symbol) in listOf("Pen" to Symbols.Pen, "Words" to Symbols.Words, "Blur" to Symbols.Drop)) Pill(symbol, name, tool == name) { tool = name; if (name == "Words") writing = true } } }
        } }
        Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).clip(CircleShape).background(Yiu.colors.surface).padding(4.dp)) { for (name in listOf("Light", "Filters", "Crop", "Draw")) Box(Modifier.weight(1f).height(50.dp).tapped(CircleShape, if (part == name) Yiu.colors.accent else Color.Transparent) { part = name; old = false }.semantics { selected = part == name }, Alignment.Center) { Label(name, Yiu.text(15, 20, 600).capped(), Color.White, lines = 1) } }
    }
    Sheets(if (writing) "words" else if (leave) "leave" else null, { writing = false; leave = false }) { what -> if (what == "words") NameSheet("Words on the photo", "", "Put them on it") { writing = false; val (x, y) = recipe.back(.5f, .5f); change(recipe.copy(marks = recipe.marks + Mark.Words(it.trim(), x, y, inks[ink].second.toArgb(), .035f + wide * .02f))) } else { SheetTitle("Leave without saving?"); Label("What you changed on this photo is lost.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 16.dp)); WideButton("Leave", Modifier.fillMaxWidth()) { leave = false; stage.back() } } }
}
@Composable private fun RowScope.Pill(symbol: Symbols, name: String, on: Boolean, onClick: () -> Unit) = Row(Modifier.weight(1f).height(48.dp).tapped(CircleShape, if (on) Yiu.colors.accent else Yiu.colors.control, onClick = onClick).semantics { selected = on }, Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Symbol(symbol, 20.dp, Color.White); Label(name, Yiu.text(15, 20, 600).capped(), Color.White, lines = 1) }

@Composable
private fun BoxScope.Frame(box: Box, shape: Float, start: () -> Unit, change: (Box) -> Unit) { val now by rememberUpdatedState(box); val begin by rememberUpdatedState(start); val to by rememberUpdatedState(change)
    Canvas(Modifier.matchParentSize().semantics { contentDescription = "What stays: ${(box.wide * 100).toInt()} percent wide, ${(box.high * 100).toInt()} percent high" }.pointerInput(shape) { awaitEachGesture { val down = awaitFirstDown(); down.consume(); val near = 40.dp.toPx(); val x = down.position.x; val y = down.position.y; val b = now; val corner = (0..3).firstOrNull { abs((if (it % 2 == 0) b.left else b.right) * size.width - x) < near && abs((if (it < 2) b.top else b.bottom) * size.height - y) < near } ?: -1; begin(); drag(down.id) { move -> move.consume(); val by = move.position - down.position; to(dragged(b, corner, by.x / size.width, by.y / size.height, shape)) } } }) {
        val l = box.left * size.width; val t = box.top * size.height; val r = box.right * size.width; val b = box.bottom * size.height; val shade = Color(0xA6000000); drawRect(shade, size = Size(size.width, t)); drawRect(shade, Offset(0f, b), Size(size.width, size.height - b)); drawRect(shade, Offset(0f, t), Size(l, b - t)); drawRect(shade, Offset(r, t), Size(size.width - r, b - t))
        drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(2.dp.toPx())); for (i in 1..2) { val gx = l + (r - l) * i / 3; val gy = t + (b - t) * i / 3; drawLine(Color(0x99FFFFFF), Offset(gx, t), Offset(gx, b), 1.dp.toPx()); drawLine(Color(0x99FFFFFF), Offset(l, gy), Offset(r, gy), 1.dp.toPx()) }
        val long = 22.dp.toPx(); val thick = 5.dp.toPx(); for (x in listOf(l, r)) for (y in listOf(t, b)) { drawLine(Color.White, Offset(x, y), Offset(x + if (x == l) long else -long, y), thick, StrokeCap.Round); drawLine(Color.White, Offset(x, y), Offset(x, y + if (y == t) long else -long), thick, StrokeCap.Round) }
    }
}

@Composable
internal fun FilmScreen(path: String) {
    val stage = LocalStage.current; val photo = stage.model.photo(path); if (photo == null) { LaunchedEffect(stage.model.loaded) { if (stage.model.loaded) stage.back() }; return }
    val outside = stage.outside; val player = remember(path) { outside.player(path) }; DisposableEffect(player) { onDispose { player.close() } }; val length = if (photo.length > 0) photo.length else player.length.coerceAtLeast(1000); val steps = (length / 100).toInt().coerceAtLeast(10)
    var from by rememberSaveable { mutableIntStateOf(0) }; var to by rememberSaveable { mutableIntStateOf(steps) }; var speed by rememberSaveable { mutableFloatStateOf(1f) }; var quiet by rememberSaveable { mutableStateOf(false) }; var turns by rememberSaveable { mutableIntStateOf(0) }; var shape by rememberSaveable { mutableStateOf("Free") }; var sheet by rememberSaveable { mutableStateOf(false) }
    val cut = Cut(from * 100L, minOf(to * 100L, length), speed, quiet, turns, shapes.first { it.first == shape }.second); val same = from == 0 && to == steps && speed == 1f && !quiet && turns == 0 && shape == "Free"; val strip by produceState(emptyList<ImageBitmap>(), path) { value = outside.strip(path, length, 7) }
    LaunchedEffect(speed) { player.speed(speed) }; LaunchedEffect(quiet) { player.quiet(quiet) }; LaunchedEffect(player.at, player.playing) { if (player.playing && player.at >= to * 100L) { player.pause(); player.seek(from * 100L) } }
    fun set(a: Int, b: Int, show: Int) { from = a.coerceIn(0, b - 5); to = b.coerceIn(from + 5, steps); player.pause(); player.seek(show.coerceIn(from, to) * 100L) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) { TextButton("Cancel", Yiu.colors.ink, onClick = stage.back); Spacer(Modifier.weight(1f)); PillButton("Save a copy", main = true) { if (same) stage.back() else { outside.makeFilm(photo, cut); stage.back() } } }
        Box(Modifier.fillMaxWidth().height(if (LocalWindow() < 700) 180.dp else 236.dp).clip(RectangleShape), Alignment.Center) { val ratio = if (photo.width > 0 && photo.height > 0) photo.width / photo.height.toFloat() else 16 / 9f; player.Picture(Modifier.fillMaxHeight().aspectRatio(ratio, true).graphicsLayer { rotationZ = 90f * turns; if (turns % 2 != 0) { val by = minOf(1f, size.height / size.width, size.width / size.height); scaleX = by; scaleY = by } }, false); PlayButton(player.playing) { if (player.playing) player.pause() else { if (player.at < from * 100L || player.at >= to * 100L - 100) player.seek(from * 100L); player.play() } }; Label(length(player.at), Yiu.text(15, 24, 600).capped(), Color.White, Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 12.dp).clip(CircleShape).background(Color(0x9E000000)).padding(horizontal = 12.dp)) }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 30.dp)) {
            Box(Modifier.fillMaxWidth().height(62.dp).clip(RoundedCornerShape(16.dp)).background(Yiu.colors.control)) { Row(Modifier.fillMaxSize()) { for (picture in strip) Image(picture, null, Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop) }; val at = player.at / 100f / steps; Canvas(Modifier.fillMaxSize()) { val l = size.width * from / steps; val r = size.width * to / steps; drawRect(Color(0xBF000000), size = Size(l, size.height)); drawRect(Color(0xBF000000), Offset(r, 0f), Size(size.width - r, size.height)); drawRoundRect(Color(0xFFFF9A66), Offset(l + 2.dp.toPx(), 2.dp.toPx()), Size((r - l - 4.dp.toPx()).coerceAtLeast(1f), size.height - 4.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()), Stroke(4.dp.toPx())); drawRect(Color.White, Offset(size.width * at, 0f), Size(3.dp.toPx(), size.height)) } }
            Label("New length ${length(cut.length)}", Yiu.text(16, 22, 600), modifier = Modifier.padding(start = 6.dp, top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
            for ((name, value) in listOf("Start" to from, "End" to to)) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Label(name, Yiu.text(15, 20, 600), modifier = Modifier.width(46.dp)); Slider(value, 0..steps, name, Modifier.weight(1f), said = length(value * 100L)) { if (name == "Start") set(it, to, it) else set(from, maxOf(it, from + 5), it) }; Label(length(value * 100L), Yiu.text(15, 20), Yiu.colors.muted, Modifier.width(44.dp)) }
            YiuCard(Modifier.padding(top = 8.dp)) { Choices("Speed", "", listOf("½×" to .5f, "1×" to 1f, "2×" to 2f, "4×" to 4f), speed) { speed = it }; SwitchRow("Without sound", "", quiet) { quiet = it }; LinkRow("Turn or crop", listOf(if (turns % 4 != 0) "Turned" else "", if (shape != "Free") shape else "").filter { it.isNotEmpty() }.joinToString(", "), symbol = Symbols.Crop) { sheet = true }; LinkRow("Save this moment as a photo", symbol = Symbols.Photo) { outside.moment(photo, player.at) }; LinkRow("Make a moving picture", if (cut.length > 10_000) "A GIF of the first 10 seconds you chose" else "A GIF, for messages", symbol = Symbols.Repeat, last = true) { outside.makeGif(photo, cut); stage.back() } }
        }
    }
    Sheets(if (sheet) true else null, { sheet = false }) { SheetTitle("Turn or crop"); Choices("Shape", "The middle stays", shapes.map { it.first to it.first }, shape) { shape = it }; Row(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(8.dp)) { Pill(Symbols.Flip, "Turn", turns % 4 != 0) { turns = (turns + 1) % 4 } }; WideButton("Done", Modifier.fillMaxWidth()) { sheet = false } }
}
@Composable private fun LocalWindow() = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp().value }
