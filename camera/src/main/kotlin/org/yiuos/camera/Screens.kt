package org.yiuos.camera

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.yiuos.shared.*
import kotlin.math.abs
import kotlin.math.hypot

/** What only the activity can do. */
interface Outside {
    val allowed: Boolean; fun allow(); fun open(link: String); fun act(meaning: Meaning); fun copy(text: String)
    fun wantPlace(done: (Boolean) -> Unit); fun wantSound(); /** Two presses of the power button, or null when only YiuOS can set it. */ val twice: Boolean?; fun twice(on: Boolean)
    /** How crooked the phone is. */ val tilt: Int?; /** How the phone is held: 0, 90, 180 or 270. */ val turned: Int; fun use(); fun cancel()
}

private val White = Color.White; private val Shade = Color.Black.copy(alpha = .62f); private val Warm = Color(0xFFFFB48F); private val Mark = Color(0xFFFF9A66)

@Composable fun CameraScreens(model: CameraModel, outside: Outside) = YiuTheme(true) {
    var stage by rememberSaveable { mutableStateOf("finder") }; val now = when { !outside.allowed -> "welcome"; model.proof != null -> "proof"; model.page != null && model.way == Way.Document -> "page"; else -> stage }
    BackHandler(now != "finder" && now != "welcome") { when (now) { "proof" -> model.again(); "page" -> model.nextPage(); else -> stage = "finder" } }
    AnimatedContent(now, Modifier.fillMaxSize().background(Color.Black), transitionSpec = { fadeIn(tween(Motion.QUICK)) togetherWith fadeOut(tween(Motion.QUICK)) }, label = "stage") { shown -> when (shown) {
        "welcome" -> Welcome(outside); "proof" -> Proof(model, outside); "page" -> PageScreen(model); "more" -> More(model) { stage = "finder" }; "settings" -> Settings(model, outside) { stage = "finder" }; else -> Finder(model, outside) { stage = it } } }
}

@Composable private fun Welcome(outside: Outside) = Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 22.dp, vertical = 30.dp), Arrangement.Bottom) {
    Label("Camera", Yiu.title); Spacer(Modifier.height(10.dp)); Label("Android asks once if Camera may use the camera. Your photos stay on this phone: Camera has no internet permission.", color = Yiu.colors.muted); Spacer(Modifier.height(24.dp)); WideButton("Allow the camera") { outside.allow() } }

@Composable private fun Finder(model: CameraModel, outside: Outside, go: (String) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val big = maxHeight > 700.dp; val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(); val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(); val way = model.way; val pro = way == Way.Pro
    val under = maxOf(if (big) 52.dp else 28.dp, nav + 12.dp); val stripTop = maxHeight - under - 84.dp - (if (big) 8.dp else 4.dp) - 46.dp; val barTop = maxOf(if (big) 42.dp else 6.dp, status + 4.dp)
    val shape = if (way == Way.Document || way == Way.Panorama || way == Way.Code) Shape.Normal else if (model.film || way == Way.Lapse) Shape.Wide else model.options.shape
    val wish = if (shape == Shape.Full || way == Way.Code) maxHeight else maxWidth / shape.ratio; val room = stripTop - barTop - 56.dp; val panel = if (pro) proRows(model) * 45 + 14 else 0
    val top = if (pro || wish <= room + 6.dp) barTop + 56.dp else 0.dp; val high = if (pro) room - panel.dp else minOf(wish, maxHeight - top); val round = if (top > 0.dp) 26.dp else 0.dp; val clear = maxOf(0.dp, top + high - stripTop)
    var aim by remember { mutableStateOf<Offset?>(null) }; var looks by remember { mutableStateOf(false) }; val still = !model.film && way != Way.Panorama && way != Way.Lapse && way != Way.Document && way != Way.Code; val filters = still || way == Way.Video
    LaunchedEffect(aim, model.light) { if (aim != null) { delay(4000); aim = null } }; LaunchedEffect(way) { looks = false; aim = null }
    Box(Modifier.fillMaxWidth().padding(top = top).height(high).clip(RoundedCornerShape(round)).background(Color(0xFF15161B))) {
        model.eye.Picture(Modifier.matchParentSize().semantics { contentDescription = "What the camera sees" }, if (filters) model.look else Looks.all[0])
        Box(Modifier.matchParentSize().touch(model) { x, y -> if (still || model.film) { aim = Offset(x, y); model.focus(x, y) } })
        if (model.options.lines && (still || way == Way.Video)) Canvas(Modifier.matchParentSize()) { for (i in 1..2) { drawLine(White.copy(alpha = .35f), Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), 1.dp.toPx()); drawLine(White.copy(alpha = .35f), Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), 1.dp.toPx()) } }
        if (top == 0.dp) { Box(Modifier.fillMaxWidth().height(barTop + 86.dp).background(Brush.verticalGradient(0f to Color.Black.copy(alpha = .72f), .62f to Color.Black.copy(alpha = .6f), 1f to Color.Transparent))); if (clear > 0.dp) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(clear + 40.dp).background(Brush.verticalGradient(0f to Color.Transparent, .3f to Color.Black.copy(alpha = .5f), 1f to Color.Black.copy(alpha = .72f)))) }
        if (way == Way.Document) model.outline?.let { quad -> Canvas(Modifier.matchParentSize()) { val p = quad.points().map { (x, y) -> placed(x, y, model.ratio, size) }; val path = Path().apply { moveTo(p[0].x, p[0].y); for (q in p.drop(1)) lineTo(q.x, q.y); close() }; drawPath(path, Mark.copy(alpha = .18f)); drawPath(path, Mark, style = Stroke(3.dp.toPx())) } }
        if (model.reading && model.spots.size >= 2) Canvas(Modifier.matchParentSize()) { val p = model.spots.map { (x, y) -> placed(if (model.front) 1 - x else x, y, model.ratio, size) }; val l = p.minOf { it.x }; val r = p.maxOf { it.x }; val t = p.minOf { it.y }; val b = p.maxOf { it.y }; val more = maxOf(18.dp.toPx(), (r - l) * .23f); drawRoundRect(Mark, Offset(l - more, t - more), Size(r - l + 2 * more, b - t + 2 * more), androidx.compose.ui.geometry.CornerRadius(26.dp.toPx()), Stroke(4.dp.toPx())) }
        if (model.options.level && (still || way == Way.Video) && aim == null) outside.tilt?.let { tilt -> Canvas(Modifier.matchParentSize().semantics { contentDescription = "Crooked by ${abs(tilt)} degrees" }) { drawContext.transform.rotate(tilt.toFloat(), center); drawLine(Mark, Offset(size.width * .3f, center.y), Offset(size.width * .7f, center.y), 2.5.dp.toPx()) } }
        aim?.let { at -> Canvas(Modifier.matchParentSize()) { drawCircle(Color.Black.copy(alpha = .45f), 34.dp.toPx(), Offset(at.x * size.width, at.y * size.height), style = Stroke(5.dp.toPx())); drawCircle(White, 34.dp.toPx(), Offset(at.x * size.width, at.y * size.height), style = Stroke(2.dp.toPx())) } }
        if (model.left > 0) Box(Modifier.matchParentSize().padding(bottom = clear), Alignment.Center) { Label("${model.left}", digits(130, 140).copy(shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = .7f), blurRadius = 26f)), White, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        val dark by animateFloatAsState(if (model.taking && !model.glow) .55f else 0f, tween(if (model.taking) 40 else 180), label = "shutter"); Box(Modifier.matchParentSize().alpha(dark).background(Color.Black))

        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = clear).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            hint(model)?.takeIf { aim == null && !looks && model.left == 0 && model.say == null }?.let { Pill(it); Spacer(Modifier.height(10.dp)) }
            if (aim != null && model.eye.can.light.last > 0) Row(Modifier.padding(horizontal = 22.dp).clip(CircleShape).background(Shade).padding(start = 16.dp, end = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Symbol(Symbols.Sun, 20.dp, White); Slider(model.light, model.eye.can.light, "Brightness", Modifier.weight(1f)) { model.light(it) } }
            if (looks && filters && model.tape == null) Filters(model)
            else if (way == Way.Lapse && !model.lapsing) Row(Modifier.padding(bottom = 14.dp).clip(CircleShape).background(Shade).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) { for (n in listOf(1, 2, 5, 10, 30)) Dot("$n s", n == model.every, "One picture every $n seconds") { model.every(n) } }
            else if (way != Way.Code && way != Way.Panorama && model.zooms.size > 1 && aim == null) Row(Modifier.padding(bottom = 14.dp), Arrangement.spacedBy(6.dp)) { val on = model.zooms.lastOrNull { it <= model.zoom + .01f } ?: model.zooms[0]; for (n in model.zooms) Dot(times(if (n == on) model.zoom else n) + if (n == on) "×" else "", n == on, "${times(n)} times zoom", Color.Black.copy(alpha = .5f)) { model.zoom(n) } }
            else Spacer(Modifier.height(14.dp))
        }
        val clock = when { model.tape != null -> clock(model.tape!!.ms); model.lapsing -> Lapse.say(model.frames); else -> null }
        if (clock != null) Row(Modifier.align(Alignment.TopCenter).padding(top = if (top > 0.dp) 16.dp else barTop + 54.dp).clip(CircleShape).background(Shade).padding(horizontal = 15.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.size(11.dp).clip(CircleShape).background(if (model.held) White else Color(0xFFFF5A45))); Label(clock, digits(17, 24, 600), White) }
        if (model.sweeping) Sweeping(model, Modifier.align(Alignment.Center))
        val code = model.code; if (way == Way.Photo) Box(Modifier.align(Alignment.TopCenter).padding(top = if (top > 0.dp) 14.dp else barTop + 54.dp, start = 14.dp, end = 14.dp)) { AnimatedVisibility(code != null && model.left == 0, enter = fadeIn(tween(Motion.QUICK)), exit = fadeOut(tween(Motion.QUICK))) { val shown = remember { mutableStateOf(code) }; if (code != null) shown.value = code; shown.value?.let { m -> Row(Modifier.heightIn(min = 48.dp).tapped(CircleShape, Color.White, label = m.kind.says) { val text = m; model.pick(Way.Code); model.read(text) }.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Symbol(Symbols.Code, 20.dp, Color(0xFF17181D)); Label(m.title, Yiu.button, Color(0xFF17181D), Modifier.weight(1f, false), 1) } } } }
        model.eye.trouble?.let { Box(Modifier.matchParentSize().background(Color(0xFF15161B)).padding(40.dp), Alignment.Center) { Label(it, Yiu.text(17, 24), White, align = TextAlign.Center) } }
    }
    model.say?.let { text -> LaunchedEffect(text) { delay(4500); if (model.say == text) model.say = null }; Box(Modifier.align(Alignment.TopCenter).padding(top = if (top > 0.dp) top + 14.dp else barTop + 58.dp, start = 20.dp, end = 20.dp)) { Pill(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) } }
    model.paper?.let { link -> LaunchedEffect(link) { delay(9000); if (model.paper == link) model.paper = null }; Row(Modifier.align(Alignment.TopCenter).padding(top = barTop + 66.dp, start = 16.dp, end = 16.dp).clip(CircleShape).background(White).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) { Label("Saved in Documents, Scans", Yiu.button, Color(0xFF17181D)); TextButton("Open", Color(0xFFB53E0C)) { outside.open(link); model.paper = null } } }

    // Above
    val turned = turned(outside.turned)
    if (way == Way.Code) Box(Modifier.padding(start = 8.dp, top = barTop).size(48.dp).tapped(CircleShape, Color.Black.copy(alpha = .45f), label = "Back to photos") { model.closeCode(); model.pick(Way.Photo) }.semantics { contentDescription = "Back to photos" }, Alignment.Center) { Symbol(Symbols.Back, 24.dp, White) }
    else if (model.tape == null && !model.sweeping && !model.lapsing) Row(Modifier.padding(start = 6.dp, end = 6.dp, top = barTop).fillMaxWidth().height(48.dp)) {
        if (model.eye.can.flash && (still || way == Way.Video || way == Way.Document) && way != Way.Night || model.front && still && way != Way.Night) { val names = if (way == Way.Video) listOf("Light off", "Light on", "Light on") else listOf("Flash off", "Flash by itself", "Flash on"); Top(if (model.flash == 0) Symbols.NoBolt else Symbols.Bolt, names[model.flash], if (model.flash > 0) Warm else White, turned, if (model.flash == 1 && way != Way.Video) "A" else "") { model.nextFlash() } }
        if (still || way == Way.Document) Top(Symbols.Clock, if (model.wait > 0) "Timer ${model.wait} seconds" else "Timer off", if (model.wait > 0) Warm else White, turned, if (model.wait > 0) "${model.wait} s" else "") { model.nextWait() }
        if (filters) Top(Symbols.Wand, "Filters", if (looks || !model.look.plain) Warm else White, turned) { looks = !looks }
        if (model.asked == null) Top(Symbols.Code, "Read a code", White, turned) { model.pick(Way.Code) }
        Top(Symbols.Settings, "Settings", White, turned) { go("settings") }
    }

    if (pro) Column(Modifier.padding(top = top + high + 4.dp).fillMaxWidth().padding(horizontal = 18.dp)) { ProPanel(model) }

    // Below
    if (way == Way.Code) { val code = model.code; if (code != null) CodeCard(code, outside, Modifier.align(Alignment.BottomCenter)) { model.closeCode() } else Box(Modifier.align(Alignment.BottomCenter).padding(bottom = under + 40.dp)) { Pill("Point the camera at a code") }; return@BoxWithConstraints }
    if (model.tape == null && !model.sweeping && !model.lapsing && model.asked == null) { val scroll = rememberScrollState(); val all = model.ways.let { if (way in it) it else it + way }
        // The chosen one is never outside.
        LaunchedEffect(way, all.size, scroll.maxValue) { if (all.indexOf(way) < 2) scroll.scrollTo(0) else if (all.indexOf(way) > 2) scroll.scrollTo(scroll.maxValue) }
        Box(Modifier.padding(top = stripTop).fillMaxWidth().height(48.dp), Alignment.Center) { Row(Modifier.horizontalScroll(scroll).padding(horizontal = 6.dp), Arrangement.spacedBy(2.dp)) { for (one in all) Way1(one.says, one == way) { model.pick(one) }; Way1("More", false) { go("more") } } } }
    Row(Modifier.align(Alignment.BottomCenter).padding(bottom = under).fillMaxWidth().height(84.dp).padding(horizontal = 34.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        val recording = model.tape != null; val side = Modifier.size(54.dp)
        when { recording && way == Way.Video -> Side(if (model.held) Symbols.Play else Symbols.Pause, if (model.held) "Go on" else "Pause", turned) { model.hold() }
            model.asked != null -> Side(Symbols.Close, "Cancel", turned) { outside.cancel() }
            way == Way.Document && model.pages.isNotEmpty() -> Side(Symbols.Page, "Look at the pages, ${model.pages.size}", turned, model.pages.size) { model.show(model.pages.lastIndex) }
            recording || model.sweeping || model.lapsing || model.shown == null -> Spacer(side)
            else -> LastPhoto(model, turned) { model.shown?.let(outside::open) } }
        Shutter(model)
        when { recording && way == Way.Video -> Side(Symbols.Photo, "Take a photo while recording", turned) { model.photo() }; model.eye.can.sides && !model.sweeping && !model.lapsing && !recording && way != Way.Document -> Side(Symbols.Flip, if (model.front) "Use the back camera" else "Use the front camera", turned) { model.flip() }; else -> Spacer(side) }
    }
    if (model.glow) Box(Modifier.fillMaxSize().background(White))
}

private fun times(x: Float) = (Math.round(x * 10) / 10f).let { if (it < 1) ".${Math.round(it * 10)}" else if (it % 1 == 0f) "${it.toInt()}" else "$it" }
private fun clock(ms: Long): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60) }
private fun hint(model: CameraModel) = when (model.way) { Way.Night -> if (model.taking) "Hold still" else "Hold still for 3 seconds"; Way.Portrait -> "Move back to about 2 metres"; Way.Document -> if (model.outline == null) "Put the page on something darker" else "The page is found"; Way.Panorama -> if (model.sweeping) null else "Press, then turn slowly to one side"; Way.Lapse -> if (model.lapsing) null else "One picture every ${model.every} s, shown 30 a second"; Way.Slow -> if (model.tape == null && model.eye.can.slow > 0) "${model.eye.can.slow} pictures a second" else null; else -> null }
/** Where a part of the picture is on the screen, when the picture fills it. */
private fun placed(x: Float, y: Float, ratio: Float, box: Size): Offset { val wide = if (box.width / box.height > ratio) box.width else box.height * ratio; val high = wide / ratio; return Offset(x * wide - (wide - box.width) / 2, y * high - (high - box.height) / 2) }

@Composable private fun Pill(text: String, modifier: Modifier = Modifier) = Label(text, Yiu.text(15, 21), White, modifier.clip(RoundedCornerShape(18.dp)).background(Shade).padding(horizontal = 15.dp, vertical = 7.dp), align = TextAlign.Center)
@Composable private fun Dot(text: String, on: Boolean, told: String, off: Color = Color.Transparent, act: () -> Unit) = Box(Modifier.size(48.dp).tapped(CircleShape, if (on) White else off, onClick = act).clearAndSetSemanticsButton(told, on), Alignment.Center) { Label(text, Yiu.text(15, 20, 600), if (on) Color(0xFF17181D) else White, lines = 1) }
private fun Modifier.clearAndSetSemanticsButton(told: String, on: Boolean) = semantics { contentDescription = told; selected = on }
@Composable private fun Way1(text: String, on: Boolean, act: () -> Unit) = Box(Modifier.height(44.dp).tapped(CircleShape, if (on) White else Color.Transparent, onClick = act).semantics { selected = on }.padding(horizontal = 12.dp), Alignment.Center) { Label(text, Yiu.text(15, 20, 600), if (on) Color(0xFF17181D) else White, lines = 1) }
@Composable private fun RowScope.Top(symbol: Symbols, told: String, ink: Color, turned: Float, more: String = "", act: () -> Unit) = Row(Modifier.weight(1f).fillMaxHeight().tapped(CircleShape, Color.Transparent, onClick = act).semantics { contentDescription = told }, Arrangement.Center, Alignment.CenterVertically) { Symbol(symbol, 24.dp, ink, Modifier.rotate(turned)); if (more.isNotEmpty()) Label(more, Yiu.text(14, 18, 600), ink, Modifier.padding(start = 3.dp).clearAndSetSemantics { }) }
@Composable private fun Side(symbol: Symbols, told: String, turned: Float, count: Int = 0, act: () -> Unit) = Box { Box(Modifier.size(54.dp).tapped(CircleShape, Color(0xFF26282F), onClick = act).semantics { contentDescription = told }, Alignment.Center) { Symbol(symbol, 26.dp, White, Modifier.rotate(turned)) }; if (count > 0) Badge(count, Modifier.align(Alignment.TopEnd).offset(7.dp, (-7).dp), Yiu.colors.accent) }
@Composable private fun LastPhoto(model: CameraModel, turned: Float, open: () -> Unit) { val picture by produceState<ImageBitmap?>(null, model.last) { value = model.last?.let { model.keep.small(it) } ?: value }
    Box { Box(Modifier.size(54.dp).tapped(RoundedCornerShape(18.dp), Color(0xFF26282F), onClick = open).semantics { contentDescription = "Open the last photo" + if (model.taken > 0) ", ${model.taken} new" else "" }.border(2.dp, White, RoundedCornerShape(18.dp))) { picture?.let { Image(it, null, Modifier.matchParentSize().rotate(turned).alpha(if (model.making > 0) .45f else 1f), contentScale = ContentScale.Crop) } }; if (model.taken > 0) Badge(model.taken, Modifier.align(Alignment.TopEnd).offset(7.dp, (-7).dp), Yiu.colors.accent) } }
@Composable private fun Shutter(model: CameraModel) { val red = model.film || model.way == Way.Lapse; val going = model.tape != null || model.lapsing || model.sweeping
    val told = when { model.left > 0 -> "Cancel the timer"; going -> "Stop"; red -> "Record"; model.way == Way.Panorama -> "Start the panorama"; model.way == Way.Document -> "Take the page"; else -> "Take a photo" }
    Box(Modifier.size(78.dp).tapped(CircleShape, Color.Transparent) { model.press() }.semantics { contentDescription = told }.border(4.dp, White, CircleShape), Alignment.Center) { val size by animateFloatAsState(if (going) 30f else 62f, tween(Motion.QUICK), label = "size"); Box(Modifier.size(62.dp), Alignment.Center) { Box(Modifier.size(size.dp).clip(if (going) RoundedCornerShape(9.dp) else CircleShape).background(if (red) Color(0xFFE5432F) else White)) } } }
/** Turns the shorter way round. */
@Composable private fun turned(degrees: Int): Float { val at = remember { Animatable(0f) }; LaunchedEffect(degrees) { val to = -degrees.toFloat(); val gap = ((to - at.value) % 360 + 540) % 360 - 180; at.animateTo(at.value + gap, tween(Motion.QUICK)) }; return at.value }

/** Two fingers zoom, one finger to the side changes the way, a tap makes it sharp. */
private fun Modifier.touch(model: CameraModel, tap: (Float, Float) -> Unit) = pointerInput(Unit) { awaitEachGesture {
    val down = awaitFirstDown(); var two = false; var end = down.position; val start = down.position
    while (true) { val event = awaitPointerEvent(); val held = event.changes.filter { it.pressed }; if (held.size > 1) { two = true; val by = event.calculateZoom(); if (by != 1f) model.zoom(model.zoom * by); event.changes.forEach { it.consume() } }; if (held.isEmpty()) break; end = held[0].position }
    if (two) return@awaitEachGesture; val dx = end.x - start.x; val dy = end.y - start.y
    if (abs(dx) > 70.dp.toPx() && abs(dx) > abs(dy) * 1.6f) { if (model.asked == null) { val all = model.ways; val at = all.indexOf(model.way); all.getOrNull(if (at < 0) all.indexOf(Way.Photo) else if (dx < 0) at + 1 else at - 1)?.let(model::pick) } } else if (hypot(dx, dy) < 18.dp.toPx()) tap(start.x / size.width, start.y / size.height)
} }

/** Sky, sea and sand, until the camera gives a picture. */ private fun example(): ImageBitmap { val out = android.graphics.Bitmap.createBitmap(3, 6, android.graphics.Bitmap.Config.ARGB_8888); for ((y, c) in listOf(0xFF6FA9D6, 0xFFA9CDE4, 0xFFF0C39A, 0xFF2F6F8F, 0xFF3F8F9F, 0xFFE4C79B).withIndex()) for (x in 0..2) out.setPixel(x, y, c.toInt()); return out.asImageBitmap() }
@Composable private fun Filters(model: CameraModel) { val plain = remember { example() }; val sample by produceState(plain) { model.sample { value = it.asImageBitmap() } }
    Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .6f)).horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) { for (look in Looks.all) { val on = look === model.look
        Column(Modifier.width(58.dp).tapped(RoundedCornerShape(17.dp), Color.Transparent) { model.look = look }.semantics { selected = on }, horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.size(58.dp).clip(RoundedCornerShape(17.dp)).background(Color(0xFF3A3C44)).then(if (on) Modifier.border(3.dp, Mark, RoundedCornerShape(17.dp)) else Modifier)) { Image(sample, null, Modifier.matchParentSize().padding(if (on) 3.dp else 0.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop, colorFilter = ColorFilter.colorMatrix(ColorMatrix(look.matrix))) }; Label(look.name, Yiu.text(13, 20, 600), White, lines = 1) } } } }

@Composable private fun Sweeping(model: CameraModel, modifier: Modifier) = Column(modifier.fillMaxWidth().padding(horizontal = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Pill(when { model.fast -> "Too fast. Go back a little"; abs(model.drift) > .06f -> if (model.drift > 0) "Point a little higher" else "Point a little lower"; model.part == 0f -> "Turn slowly to one side"; else -> "Good, go on like that" }, Modifier.semantics { liveRegion = LiveRegionMode.Polite }); Spacer(Modifier.height(12.dp))
    Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(Shade)) { Box(Modifier.fillMaxWidth(model.part.coerceAtLeast(.04f)).fillMaxHeight().clip(CircleShape).background(if (model.fast) Color(0xFFFF5A45) else Mark)) } }

// Pro
private fun proRows(model: CameraModel) = model.eye.can.let { listOf(it.iso != null, it.times != null, it.white.isNotEmpty(), it.near > 0, it.iso == null && it.light.last > 0).count { on -> on } + 1 }
@Composable private fun ColumnScope.ProPanel(model: CameraModel) { val can = model.eye.can; val hand = model.hand; val now = model.eye.seeing
    @Composable fun Line(name: String, at: Int, range: IntRange, says: String, auto: Boolean, set: (Int) -> Unit) = Row(Modifier.height(45.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Label(name, Yiu.text(15, 20, 600), White, Modifier.width(48.dp)); Slider(at, range, name, Modifier.weight(1f), said = says, onChange = set); Label(says, digits(15, 20), if (auto) Yiu.colors.muted else Mark, Modifier.width(66.dp), 1, TextAlign.End) }
    can.iso?.let { room -> val all = Pro.isos.filter { it in room }; val v = hand.iso ?: now.iso; if (all.size > 1) Line("ISO", near(all) { abs(it - v).toLong() }, all.indices, if (v > 0) "$v" else "–", hand.iso == null) { model.hand(hand.copy(iso = all[it])) } }
    can.times?.let { room -> val all = Pro.times(room); val v = hand.time ?: now.time; if (all.size > 1) Line("Time", near(all) { abs(it - v) }, all.indices, if (v > 0) Pro.time(v) else "–", hand.time == null) { model.hand(hand.copy(time = all[it])) } }
    if (can.iso == null && can.light.last > 0) Line("Light", model.light, can.light, if (model.light > 0) "+${model.light}" else "${model.light}", model.light == 0) { model.light(it) }
    if (can.white.size > 1) Line("White", can.white.indexOf(hand.white).takeIf { it >= 0 } ?: (can.white.size / 2), can.white.indices, hand.white?.let { "$it K" } ?: "Auto", hand.white == null) { model.hand(hand.copy(white = can.white[it])) }
    if (can.near > 0) { val v = hand.near ?: now.near; Line("Focus", 100 - (v / can.near * 100).toInt().coerceIn(0, 100), 0..100, Pro.focus(v), hand.near == null) { model.hand(hand.copy(near = can.near * (100 - it) / 100f)) } }
    Row(Modifier.fillMaxWidth().height(45.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Label(if (can.iso == null) "This camera sets the rest by itself" else if (hand == Hand() && model.light == 0) "All by itself" else "Set by hand", Yiu.text(14, 20), Yiu.colors.muted, Modifier.weight(1f)); if (hand != Hand() || model.light != 0) TextButton("By itself", Mark) { model.hand(Hand()); model.light(0) } }
}
private fun <T> near(all: List<T>, gap: (T) -> Long) = all.indices.minByOrNull { gap(all[it]) } ?: 0

// More
@Composable private fun More(model: CameraModel, back: () -> Unit) = ScrollPage("Camera", back, "More") {
    val all = listOf(Triple(Way.Document, Symbols.Page, "Straight, clean and saved as PDF"), Triple(Way.Code, Symbols.Code, "You see the link before it opens"), Triple(Way.Pro, Symbols.Dial, "ISO, time, white and focus"), Triple(Way.Panorama, Symbols.Pano, "Turn slowly, it joins the parts"), Triple(Way.Slow, Symbols.Slow, if (model.eye.can.slow > 0) "${model.eye.can.slow} pictures a second" else "The camera of this phone cannot do it"), Triple(Way.Lapse, Symbols.Sand, "An hour in a few seconds"))
    for (pair in all.chunked(2)) Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) { for ((way, symbol, second) in pair) { val can = way != Way.Slow || model.eye.can.slow > 0; val on = model.options.first == way.name
        Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 142.dp).held(RoundedCornerShape(24.dp), Yiu.colors.surface, { if (can) { model.pick(way); back() } }, "Put it on the first screen") { model.first(way) }.alpha(if (can) 1f else .5f).padding(14.dp)) { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Box(Modifier.size(48.dp).clip(CircleShape).background(Yiu.colors.control), Alignment.Center) { Symbol(symbol) }; if (on) Symbol(Symbols.Pin, 20.dp, Mark) }; Spacer(Modifier.height(10.dp)); Label(way.says, Yiu.text(17, 22, 600)); Label(second, Yiu.text(14, 19), Yiu.colors.muted) } } }
    Small("Hold one of these to put it on the first screen. Hold it again to take it away.", Modifier.padding(top = 6.dp)) }
private fun Modifier.held(shape: androidx.compose.ui.graphics.Shape, color: Color, tap: () -> Unit, told: String, hold: () -> Unit) = clip(shape).background(color).combinedClickable(onLongClickLabel = told, onLongClick = hold, onClick = tap)

// Settings
@Composable private fun Settings(model: CameraModel, outside: Outside, back: () -> Unit) = ScrollPage("Camera", back, "Settings") { val o = model.options; val can = model.eye.can
    SectionTitle("Photos"); YiuCard { Choices("Shape", "", Shape.entries.map { it.says to it }, o.shape) { model.set(o.copy(shape = it)) }; if (can.raw) SwitchRow("Save the original too", "A RAW file, for editing later", o.raw) { model.set(o.copy(raw = it)) }; SwitchRow("Better light and shadow", "Lifts dark parts when the photo needs it", o.hdr) { model.set(o.copy(hdr = it)) }; SwitchRow("Mirror selfies", "Keep them as you saw them", o.mirror) { model.set(o.copy(mirror = it)) }; SwitchRow("Name and date on the photo", "", o.stamp, true) { model.set(o.copy(stamp = it)) } }
    SectionTitle("Videos"); YiuCard { if (can.sizes.size > 1) Choices("Size", "", can.sizes.map { (if (it == 2160) "4K" else "${it}p") to it }, o.size.takeIf { it in can.sizes } ?: can.sizes.last(), last = !can.steady && !can.hevc) { model.set(o.copy(size = it)) } else if (can.sizes.size == 1) LinkRow("Size", end = "${can.sizes[0]}p", last = !can.steady && !can.hevc) { }; if (can.steady) SwitchRow("Hold the picture steady", "", o.steady, !can.hevc) { model.set(o.copy(steady = it)) }; if (can.hevc) SwitchRow("Smaller files", "HEVC, not every device can play them", o.hevc, true) { model.set(o.copy(hevc = it)) } }
    SectionTitle("Privacy"); YiuCard { SwitchRow("Write the place into photos", if (o.place) "Everybody who gets a photo can see where it was taken" else "Off: nobody can see where you were", o.place) { on -> if (on) outside.wantPlace { if (it) model.set(model.options.copy(place = true)) } else model.set(o.copy(place = false)) }; SwitchRow("Read codes in the first screen", "You still see the link first", o.codes, true) { model.set(o.copy(codes = it)) } }
    SectionTitle("Easy to use"); YiuCard { Choices("Volume buttons", "", Keys.entries.map { it.says to it }, o.keys) { model.set(o.copy(keys = it)) }; val twice = outside.twice; if (twice != null) SwitchRow("Open with two presses of the power button", "", twice) { outside.twice(it) }; SwitchRow("Lines", "To keep the horizon straight", o.lines) { model.set(o.copy(lines = it)) }; SwitchRow("Warn me if it is crooked", "", o.level) { model.set(o.copy(level = it)) }; SwitchRow("Remember the last way", if (o.remember) "" else "Otherwise it always starts with Photo", o.remember) { model.set(o.copy(remember = it, last = model.way.name)) }; SwitchRow("Shutter sound", "", o.sound, true) { model.set(o.copy(sound = it)) } }
    val each = (can.pixels * .35).toLong().coerceIn(1_500_000, 12_000_000); SectionTitle("Where photos go"); YiuCard { if (model.keep.card) Choices("Save to", "", listOf("Phone" to false, "Card" to true), o.card) { model.set(o.copy(card = it)) }; val room = remember(o.card) { model.keep.room(o.card && model.keep.card) }; Column(Modifier.fillMaxWidth().padding(vertical = 13.dp)) { Label("Free space", Yiu.text(17, 22)); Label(Room.say(room, each), Yiu.text(14, 20), Yiu.colors.muted) } }
    Small(if (outside.twice == null) "You only see what the camera in your phone can really do. When Camera is part of YiuOS, two presses of the power button open it too." else "You only see what the camera in your phone can really do.", Modifier.padding(top = 14.dp)) }

// A code
@Composable private fun CodeCard(code: Meaning, outside: Outside, modifier: Modifier, again: () -> Unit) { var copied by remember(code) { mutableStateOf(false) }
    Column(modifier.appear().fillMaxWidth().clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).background(Yiu.colors.surface).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 20.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Label(code.kind.says, Yiu.text(15, 21), Yiu.colors.muted, Modifier.weight(1f)); Box(Modifier.size(44.dp).tapped(CircleShape, Yiu.colors.control, onClick = again).semantics { contentDescription = "Read another code" }, Alignment.Center) { Symbol(Symbols.Close, 20.dp) } }
        Label(code.title, Yiu.text(25, 31, 600), lines = 4); if (code.whole != code.title) Label(code.whole, Yiu.text(15, 21), Yiu.colors.muted, Modifier.padding(top = 2.dp), 5)
        if (code.note.isNotEmpty()) Row(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Yiu.colors.control).padding(horizontal = 14.dp, vertical = 11.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Symbol(if (code.careful) Symbols.Warning else Symbols.Info, 21.dp, if (code.careful) Mark else Yiu.colors.ink); Label(code.note, Yiu.text(15, 21), modifier = Modifier.weight(1f)) }
        Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) { WideButton(if (copied) "Copied" else "Copy", Modifier.weight(1f), false) { outside.copy(code.parts["password"]?.ifEmpty { null } ?: if (code.kind == Kind.Page || code.kind == Kind.Text) code.whole else code.title); copied = true }; WideButton(code.kind.act, Modifier.weight(1.6f)) { outside.act(code) } } } }

// For another app
@Composable private fun Proof(model: CameraModel, outside: Outside) = Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) { val file = model.proof; val picture by produceState<ImageBitmap?>(null, file) { value = file?.let { withContext(Dispatchers.IO) { try { Develop.read(it, 1600).asImageBitmap() } catch (_: java.io.IOException) { null } } } }
    Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(26.dp)).background(Color(0xFF15161B)), Alignment.Center) { picture?.let { Image(it, "Your photo", Modifier.fillMaxSize()) } }; Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) { WideButton("Again", Modifier.weight(1f), false) { model.again() }; WideButton("Use this photo", Modifier.weight(1.6f)) { outside.use() } } }

// Documents
@Composable private fun PageScreen(model: CameraModel) { val at = model.page?.coerceAtMost(model.pages.lastIndex) ?: return; val leaf = model.pages.getOrNull(at) ?: return
    val photo by produceState<android.graphics.Bitmap?>(null, leaf.file, leaf.turn) { value = null; value = withContext(Dispatchers.IO) { try { model.photo(leaf, 1400) } catch (_: java.io.IOException) { null } } }; var quad by remember(leaf) { mutableStateOf(leaf.at) }
    val small by produceState<ImageBitmap?>(null, photo, leaf) { value = photo?.let { whole -> withContext(Dispatchers.Default) { Pages.look(Pages.straight(whole, leaf.at), leaf.look).asImageBitmap() } } }; var ask by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { BackLink("Camera") { model.nextPage() }; Row(verticalAlignment = Alignment.CenterVertically) { if (model.pages.size > 1) { RoundButton(Symbols.Back, "Page before", Color.Transparent) { model.show(at - 1) } }; Label("Page ${at + 1} of ${model.pages.size}", Yiu.text(14, 20), Yiu.colors.muted); if (model.pages.size > 1) RoundButton(Symbols.Forward, "Next page of these", Color.Transparent) { model.show(at + 1) } } }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(26.dp)).background(Color(0xFF15161B)), Alignment.Center) { photo?.let { whole -> val side = 86.dp; val beside = minOf((maxWidth - 38.dp - side) / whole.width, (maxHeight - 28.dp) / whole.height); val under = minOf((maxWidth - 28.dp) / whole.width, (maxHeight - 38.dp - side) / whole.height); val by = maxOf(beside, under); val row = beside >= under; val w = by * whole.width; val h = by * whole.height; val shown = remember(whole) { whole.asImageBitmap() }
            Both(row) { Box(Modifier.size(w, h)) { Image(shown, "The page", Modifier.matchParentSize()); Canvas(Modifier.matchParentSize()) { val p = quad.points().map { Offset(it.first * size.width, it.second * size.height) }; drawPath(Path().apply { moveTo(p[0].x, p[0].y); for (q in p.drop(1)) lineTo(q.x, q.y); close() }, Mark, style = Stroke(3.dp.toPx())) }
                for ((i, name) in listOf("left top", "right top", "right bottom", "left bottom").withIndex()) { val (x, y) = quad.points()[i]; Box(Modifier.offset(w * x - 24.dp, h * y - 24.dp).size(48.dp).semantics { contentDescription = "Corner, $name" }.corner(leaf, w, h, { dx, dy -> val (a, b) = quad.points()[i]; quad = quad.with(i, a + dx, b + dy) }) { model.change(leaf.copy(at = quad)) }, Alignment.Center) { Box(Modifier.size(26.dp).clip(CircleShape).background(Color(0xFFB53E0C)).border(3.dp, White, CircleShape)) } } }
                Box(Modifier.size(side), Alignment.Center) { small?.let { Image(it, "How it will look", Modifier.border(2.dp, White, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp)).background(White)) } } } } }
        Small("Drag a corner if the edge is wrong", Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp))
        Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) { for (look in Pages.Look.entries) Box(Modifier.weight(1f).height(46.dp).tapped(CircleShape, if (look == leaf.look) Color(0xFFB53E0C) else Yiu.colors.control) { model.change(leaf.copy(look = look)) }.semantics { selected = look == leaf.look }, Alignment.Center) { Label(look.name, Yiu.button, White) } }
        Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) { for ((symbol, name, act) in listOf(Triple(Symbols.Flip, "Turn", { model.turnPage() }), Triple(Symbols.Delete, "Delete", { model.dropPage() }), Triple(Symbols.Plus, "Next page", { model.nextPage() }))) Row(Modifier.weight(if (name == "Next page") 1.25f else 1f).height(50.dp).tapped(CircleShape, Yiu.colors.surface, onClick = act), Arrangement.Center, Alignment.CenterVertically) { Symbol(symbol, 20.dp); Spacer(Modifier.width(6.dp)); Label(name, Yiu.text(15, 20, 600), lines = 1) } }
        WideButton(if (model.saving) "Saving" else "Save ${model.pages.size} ${if (model.pages.size == 1) "page" else "pages"} as PDF", Modifier.padding(top = 12.dp, bottom = 14.dp).navigationBarsPadding()) { model.savePages() }
    } } }
/** The page and how it will look, never on top of each other: every corner can be reached. */
@Composable private fun Both(row: Boolean, content: @Composable () -> Unit) = if (row) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) { content() } else Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.End) { content() }
private fun Modifier.corner(leaf: Leaf, w: Dp, h: Dp, move: (Float, Float) -> Unit, done: () -> Unit) = pointerInput(leaf, w, h) { detectDragGestures(onDragEnd = done, onDragCancel = done) { change, by -> change.consume(); move(by.x / w.toPx(), by.y / h.toPx()) } }
