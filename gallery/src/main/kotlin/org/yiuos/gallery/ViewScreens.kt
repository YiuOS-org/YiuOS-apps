package org.yiuos.gallery

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.grid.GridItemSpan
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.yiuos.shared.*
import org.yiuos.shared.disk.megabytes
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.abs

private val veil = Color(0x8C000000)
fun whenWas(photo: Photo, stage: Stage): String { val date = Sort.day(photo.at, stage.model.zone); return "${Sort.say(date, LocalDate.now())}, ${time(photo.at, stage)}" }
private val alive = setOf("gif", "webp", "avif")

/** A picture that can be made larger with two fingers or two taps. While it is large, it takes the moves for itself. */
@Composable
fun Zoom(size: IntSize, tap: () -> Unit, large: (Boolean) -> Unit = {}, content: @Composable (Modifier) -> Unit) {
    val scale = remember { Animatable(1f) }; var move by remember { mutableStateOf(Offset.Zero) }; var box by remember { mutableStateOf(IntSize.Zero) }; val scope = rememberCoroutineScope(); val shape by rememberUpdatedState(size)
    fun hold(at: Offset, by: Float): Offset { if (box.width == 0 || shape.width == 0) return Offset.Zero; val fit = minOf(box.width / shape.width.toFloat(), box.height / shape.height.toFloat()); val x = ((shape.width * fit * by - box.width) / 2).coerceAtLeast(0f); val y = ((shape.height * fit * by - box.height) / 2).coerceAtLeast(0f); return Offset(at.x.coerceIn(-x, x), at.y.coerceIn(-y, y)) }
    LaunchedEffect(scale.value > 1.6f) { large(scale.value > 1.6f) }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { box = this.size; detectTapGestures(onDoubleTap = { spot -> scope.launch { if (scale.value > 1.05f) { move = Offset.Zero; scale.animateTo(1f, tween(200)) } else { val middle = Offset(box.width / 2f, box.height / 2f); move = hold((middle - spot) * 1.6f, 2.6f); scale.animateTo(2.6f, tween(200)) } } }) { tap() } }.pointerInput(Unit) {
        awaitEachGesture { awaitFirstDown(false); var mine = false
            do { val event = awaitPointerEvent(); val down = event.changes.count { it.pressed }; if (down > 1 || scale.value > 1.05f) { val by = event.calculateZoom(); val pan = event.calculatePan(); if (down > 1 || mine || pan != Offset.Zero) { mine = true; val next = (scale.value * by).coerceIn(1f, 8f); val middle = event.calculateCentroid(false).let { if (it == Offset.Unspecified) Offset.Zero else it - Offset(box.width / 2f, box.height / 2f) }; move = hold((move - middle) * (next / scale.value) + middle + pan, next); scope.launch { scale.snapTo(next) }; event.changes.forEach { if (it.positionChanged()) it.consume() } } } } while (event.changes.any { it.pressed })
        }
    }, Alignment.Center) { content(Modifier.fillMaxSize().graphicsLayer { scaleX = scale.value; scaleY = scale.value; translationX = move.x; translationY = move.y }) }
}

@Composable
private fun OnePhoto(photo: Photo, there: Boolean, tap: () -> Unit) {
    val stage = LocalStage.current; val outside = stage.outside
    if (photo.video) FilmPage(photo, there, tap) else if (photo.ending in alive && there) Box(Modifier.fillMaxSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClickLabel = "Show or hide the buttons", onClick = tap)) { outside.Moving(photo.path, Modifier.fillMaxSize()) }
    else { var large by remember { mutableStateOf(false) }; val quick by produceState<ImageBitmap?>(null, photo.path) { value = outside.small(photo, 320) }; val picture by produceState<ImageBitmap?>(null, photo.path, photo.at, photo.size, large) { value = outside.picture(photo.path, if (large) 4096 else 1600) ?: value }
        val now = picture ?: quick; Zoom(now?.let { IntSize(it.width, it.height) } ?: IntSize.Zero, tap, { large = it }) { mod -> if (now != null) Image(now, "Photo, ${whenWas(photo, stage)}", mod, contentScale = ContentScale.Fit) } }
}
@Composable
private fun FilmPage(photo: Photo, there: Boolean, tap: () -> Unit) {
    val outside = LocalStage.current.outside; var open by remember(there) { mutableStateOf(false) }; val still by produceState<ImageBitmap?>(null, photo.path) { value = outside.picture(photo.path, 1280) }
    Box(Modifier.fillMaxSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClickLabel = "Show or hide the buttons", onClick = tap), Alignment.Center) {
        if (!open) { still?.let { Image(it, "Video, ${length(photo.length)}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }; PlayButton(false) { open = true } }
        else { val player = remember(photo.path) { outside.player(photo.path).apply { play() } }; DisposableEffect(player) { outside.awake(true); onDispose { player.close(); outside.awake(false) } }
            player.Picture(Modifier.fillMaxSize(), false); if (!player.playing) PlayButton(false) { if (player.at >= player.length - 100) player.seek(0); player.play() }
            Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 146.dp).clip(CircleShape).background(veil).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) { if (player.playing) RoundButton(Symbols.Pause, "Pause", Color.Transparent) { player.pause() } else Spacer(Modifier.width(10.dp)); Label(length(player.at), Yiu.text(14, 20, 600).capped()); Slider((player.at / 100).toInt(), 0..(player.length / 100).toInt().coerceAtLeast(1), "Place in the video", Modifier.weight(1f).padding(horizontal = 6.dp), said = length(player.at)) { player.seek(it * 100L) }; Label(length(player.length), Yiu.text(14, 20, 600).capped()); Spacer(Modifier.width(10.dp)) } }
    }
}
@Composable internal fun PlayButton(playing: Boolean, onClick: () -> Unit) = Box(Modifier.size(76.dp).tapped(CircleShape, Color(0x99000000), onClick = onClick).semantics { contentDescription = if (playing) "Pause" else "Play" }, Alignment.Center) { Symbol(if (playing) Symbols.Pause else Symbols.Play, 34.dp, Color.White) }

@Composable
internal fun ViewScreen(path: String) {
    val stage = LocalStage.current; val model = stage.model; val outside = stage.outside; val scope = rememberCoroutineScope()
    val row = remember(model.row, model.photos) { val by = model.photos.associateBy { it.path }; (if (path in model.row) model.row else if (path in by) model.shown.map { it.path } else listOf(path)).mapNotNull { by[it] ?: if (it == path && java.io.File(path).exists()) java.io.File(path).let { file -> Photo(path, file.lastModified(), file.length(), video = GalleryModel.ending(path) in GalleryModel.FILMS) } else null } }
    if (row.isEmpty()) { LaunchedEffect(model.loaded) { if (model.loaded) stage.back() }; return }
    var bars by rememberSaveable { mutableStateOf(true) }; var sheet by rememberSaveable { mutableStateOf<String?>(null) }; val pager = rememberPagerState(row.indexOfFirst { it.path == path }.coerceAtLeast(0)) { row.size }; val photo = row[pager.currentPage.coerceIn(row.indices)]; val own = model.photo(photo.path) != null; val liked = photo.path in model.liked
    DisposableEffect(model.options.bright) { if (model.options.bright) outside.bright(true); onDispose { outside.bright(false) } }
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { row[it.coerceIn(row.indices)].path }, beyondViewportPageCount = 1, pageSpacing = 12.dp) { page -> OnePhoto(row[page], page == pager.settledPage) { bars = !bars } }
        if (bars) {
            Row(Modifier.fillMaxWidth().background(veil).statusBarsPadding().padding(start = 8.dp, end = 16.dp).height(60.dp), verticalAlignment = Alignment.CenterVertically) { RoundButton(Symbols.Back, "Back", Color.Transparent, onClick = stage.back); Column(Modifier.weight(1f)) { Label(whenWas(photo, stage), Yiu.text(17, 22, 600), lines = 1); val town = model.seen[photo.path]?.town.orEmpty(); if (town.isNotEmpty()) Label(town, Yiu.text(14, 19), Yiu.colors.muted, lines = 1) }; RoundButton(Symbols.Info, "About this photo") { sheet = "info" } }
            if (pager.currentPage > 0) SideButton(Symbols.Back, "Photo before", Alignment.CenterStart) { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }; if (pager.currentPage < row.lastIndex) SideButton(Symbols.Forward, "Next photo", Alignment.CenterEnd) { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }
            Column(Modifier.align(Alignment.BottomCenter).background(veil).navigationBarsPadding().padding(bottom = 10.dp, top = 8.dp)) {
                val strip = rememberLazyListState((pager.currentPage - 3).coerceAtLeast(0)); LaunchedEffect(pager.targetPage) { strip.animateScrollToItem((pager.targetPage - 3).coerceAtLeast(0)) }
                if (row.size > 1) LazyRow(Modifier.fillMaxWidth(), strip, PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) { itemsIndexed(row, { _, it -> it.path }) { i, one -> val on = i == pager.targetPage; Box(Modifier.size(46.dp, 52.dp).then(if (on) Modifier.border(3.dp, Yiu.colors.accentInk, RoundedCornerShape(14.dp)).padding(3.dp) else Modifier).clip(RoundedCornerShape(if (on) 11.dp else 12.dp)).clickable(role = Role.Button) { scope.launch { if (abs(i - pager.currentPage) < 4) pager.animateScrollToPage(i) else pager.scrollToPage(i) } }.semantics { contentDescription = "Photo ${i + 1}"; selected = on }) { Thumb(one, Modifier.fillMaxSize(), 160) } } }
                Row(Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp)) {
                    Below5(Symbols.Share, "Share") { sheet = "share" }; if (own && (photo.editable || photo.video)) Below5(Symbols.Edit, "Edit") { stage.go(if (photo.video) "video ${photo.path}" else "edit ${photo.path}") }
                    if (own) { Below5(Symbols.Heart, "Favourite", if (liked) Color(0xFFFF6F6F) else Color.White, if (liked) "Favourite. Take away" else "Make it a favourite") { model.like(listOf(photo.path)) }; Below5(Symbols.Lock, "Lock") { sheet = "lock" }; Below5(Symbols.Delete, "Delete") { if (row.size == 1) stage.back(); model.delete(listOf(photo.path)) { gone.value = it } } }
                }
            }
        }
        UndoBar(gone.value?.let { "In the bin" }, { gone.value?.let(model::back); gone.value = null }, bottom = 160.dp) { gone.value = null }
    }
    Sheets(sheet, { sheet = null }) { what -> when (what) { "info" -> InfoSheet(photo, own) { sheet = it }; "share" -> ShareSheet(listOf(photo)) { sheet = null }; "lock" -> LockSheet(listOf(photo.path)) { sheet = null }; "album" -> AlbumSheet(listOf(photo.path)) { sheet = null }
        "name" -> NameSheet("Name of the photo", photo.name.substringBeforeLast('.'), "Change it") { sheet = null; model.rename(photo, it) { new -> model.row = model.row.map { old -> if (old == photo.path) new else old } } }
        "date" -> { val then = Instant.ofEpochMilli(photo.at).atZone(model.zone); NumbersSheet("When was it?", listOf(Number("Day", then.dayOfMonth, 31), Number("Month", then.monthValue, 12), Number("Year", then.year, 2100), Number("Hour", then.hour, 23), Number("Minute", then.minute, 59))) { (d, m, y, h, min) -> sheet = null; try { model.date(photo, LocalDateTime.of(y, m, d, h, min).atZone(model.zone).toInstant().toEpochMilli()) } catch (_: DateTimeException) { } } } } }
}
@Composable private fun BoxScope.SideButton(symbol: Symbols, name: String, place: Alignment, onClick: () -> Unit) = Box(Modifier.align(place).padding(horizontal = 4.dp).size(44.dp, 56.dp).tapped(RoundedCornerShape(22.dp), veil, onClick = onClick).semantics { contentDescription = name }, Alignment.Center) { Symbol(symbol, 22.dp, Color.White) }
@Composable private fun RowScope.Below5(symbol: Symbols, name: String, ink: Color = Color.White, told: String = name, onClick: () -> Unit) = Column(Modifier.weight(if (name.length > 7) 1.2f else 1f).height(58.dp).tapped(RoundedCornerShape(22.dp), Color.Transparent, onClick = onClick).semantics { contentDescription = told }, Arrangement.Center, Alignment.CenterHorizontally) { Symbol(symbol, 24.dp, ink); Label(name, Yiu.text(13, 18, 600).capped(), modifier = Modifier.clearAndSetSemantics { }, lines = 1) }

@Composable
private fun ColumnScope.InfoSheet(photo: Photo, own: Boolean, to: (String?) -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val facts by produceState(Facts(photo.width, photo.height), photo) { value = stage.outside.facts(photo) }; val town = model.seen[photo.path]?.town.orEmpty()
    SheetTitle(whenWas(photo, stage)); Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
        val points = facts.wide.toLong() * facts.high / 1_000_000.0; FactRow(if (photo.video) Symbols.Video else Symbols.Photo, photo.name, listOf(if (photo.video) length(photo.length) + ", ${facts.wide} × ${facts.high}" else if (points >= 1) "${points.toInt()} megapixels" else "${facts.wide} × ${facts.high}", megabytes(photo.size) + if (own) ", in ${model.name(photo.folder)}" else "").joinToString(", "))
        if (facts.light.isNotEmpty() || facts.camera.isNotEmpty()) FactRow(Symbols.Camera, facts.light.ifEmpty { facts.camera }, if (facts.light.isEmpty()) "" else facts.camera)
        if (!own) return@Column
        if (model.options.faces) { val on = model.turn.let { model.faces.faces.filter { it.photo == photo.path } }; if (on.isNotEmpty()) Row(Modifier.padding(vertical = 8.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) { for (face in on) model.faces.people[face.person]?.let { person -> PersonDot(person, listOf(face), 60.dp) { to(null); stage.go("album *person ${person.id}") } } } }
        if (facts.place != null) MenuRow(Symbols.Place, town.ifEmpty { "A place without a name" }, second = "Written in the photo. Take it out") { to(null); model.noPlace(photo) }
        if (model.edited(photo.path)) MenuRow(Symbols.Undo, "Go back to the original") { to(null); model.original(photo.path) }
        MenuRow(Symbols.Album, "Put it in another album") { to("album") }; if (!photo.video) MenuRow(Symbols.Calendar, "Change the date and time") { to("date") }; MenuRow(Symbols.Edit, "Change the name") { to("name") }
        MenuRow(Symbols.Wand, "Find photos like this") { to(null); stage.go("album *like ${photo.path}") }; if (!photo.video) MenuRow(Symbols.Theme, "Use as wallpaper or for a contact") { to(null); stage.outside.useAs(photo) }; MenuRow(Symbols.Out, "Open with another app", last = true) { to(null); stage.outside.openWith(photo) }
    }
}

@Composable
internal fun ColumnScope.ShareSheet(photos: List<Photo>, done: () -> Unit) {
    val stage = LocalStage.current; val model = stage.model; var place by rememberSaveable { mutableStateOf(!model.options.place) }; var about by rememberSaveable { mutableStateOf(true) }; var faces by rememberSaveable { mutableStateOf(false) }; var limit by rememberSaveable { mutableIntStateOf(0) }; val pictures = photos.any { !it.video }; if (photos.isEmpty()) return
    val whole = photos.sumOf { it.size }; val size = photos.sumOf { photo -> if (photo.video || limit == 0) photo.size else { val long = maxOf(photo.width, photo.height, 1); if (long <= limit) photo.size else minOf(photo.size, (photo.width.toLong() * photo.height * limit / long * limit / long * .22).toLong()) } }
    SheetTitle("Share ${model.photosWord(photos.map { it.path })}"); Label(if (size == whole) "${megabytes(size)}${if (photos.size > 1) " together" else ""}" else "About ${megabytes(size)}${if (photos.size > 1) " together" else ""}", color = Yiu.colors.muted)
    Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp - 236).coerceAtLeast(120).dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(top = 12.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp)) { for (photo in photos.take(3)) if (faces && !photo.video) Blurred(photo, photos.size == 1, Modifier.weight(1f)) else Thumb(photo, Modifier.weight(1f).height(86.dp).clip(RoundedCornerShape(18.dp))) }
        if (faces) DisposableEffect(Unit) { model.pause(); onDispose { model.look() } }
        SwitchRow("Send the place too", if (place) "Whoever gets it can see where you were" else "Off: nobody sees where you were", place) { place = it }; SwitchRow("Send the date and camera", "", about, !pictures) { about = it }
        if (pictures) { SwitchRow("Blur all faces", "On a copy, yours stays the same. Look at it before you send it", faces) { faces = it }; Choices("Size", "", listOf("As it is" to 0, "Smaller" to 2048, "Smallest" to 1280), limit, true) { limit = it } }
    }
        val apps by produceState(emptyList<App>(), photos) { value = stage.outside.apps(photos) }; fun send(app: App?) { stage.outside.share(photos, place, about, faces, limit, app); done() }
        Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState())) { for (app in apps.take(8)) AppDot(app.name, app.icon) { send(app) }; AppDot("More", null) { send(null) } }
}
/** Shows the copy that will be sent, because the app can miss a face. */
@Composable private fun Blurred(photo: Photo, alone: Boolean, modifier: Modifier) {
    val outside = LocalStage.current.outside; val ready by produceState<Pair<Boolean, ImageBitmap?>>(false to null, photo) { value = true to outside.hidden(photo) }; val shape = modifier.height(if (alone) 190.dp else 110.dp).clip(RoundedCornerShape(18.dp)); val picture = ready.second
    if (picture != null) Image(picture, "How it will look", shape.background(Yiu.colors.control), contentScale = ContentScale.Fit)
    else Box(shape.background(Yiu.colors.control), Alignment.Center) { Label(if (ready.first) "Cannot be shown" else if (alone) "Looking for faces" else "Looking", color = Yiu.colors.muted) }
}
@Composable private fun AppDot(name: String, icon: ImageBitmap?, onClick: () -> Unit) = Column(Modifier.width(76.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) { if (icon != null) Image(icon, null, Modifier.size(56.dp).clip(RoundedCornerShape(18.dp))) else Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(Yiu.colors.control), Alignment.Center) { Symbol(Symbols.More) }; Label(name, Yiu.text(13, 18).capped(), lines = 1) }

/** Shows one photo after the other. */
@Composable
internal fun SlideScreen(key: String) {
    val stage = LocalStage.current; val o = stage.model.options; val photos = remember { stage.model.photosOf(key).filter { !it.video } }; if (photos.isEmpty()) { LaunchedEffect(Unit) { stage.back() }; return }
    var at by rememberSaveable { mutableIntStateOf(0) }; var old by remember { mutableStateOf<ImageBitmap?>(null) }; var now by remember { mutableStateOf<ImageBitmap?>(null) }; val fade = remember { Animatable(1f) }; val grow = remember { Animatable(0f) }; var stop by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(Unit) { stage.outside.awake(true); onDispose { stage.outside.awake(false) } }
    LaunchedEffect(at, stop) { if (stop) return@LaunchedEffect; val next = stage.outside.picture(photos[at].path, 1600); old = now; now = next; if (o.move == "None") fade.snapTo(1f) else { fade.snapTo(0f); launch { fade.animateTo(1f, tween(700)) } }; if (o.move == "Slowly") { grow.snapTo(0f); launch { grow.animateTo(1f, tween(o.slide * 1000 + 700, easing = LinearEasing)) } }; delay(o.slide * 1000L); at = (at + 1) % photos.size }
    Box(Modifier.fillMaxSize().clickable(role = Role.Button, onClickLabel = if (stop) "Go on" else "Stop") { stop = !stop }) {
        old?.let { Image(it, null, Modifier.fillMaxSize().graphicsLayer { alpha = 1 - fade.value }, contentScale = ContentScale.Fit) }; now?.let { Image(it, "Photo ${at + 1} of ${photos.size}", Modifier.fillMaxSize().graphicsLayer { alpha = fade.value; val by = 1 + .08f * grow.value; scaleX = by; scaleY = by }, contentScale = ContentScale.Fit) }
        if (stop) { Box(Modifier.align(Alignment.Center)) { PlayButton(false) { stop = false } }; Row(Modifier.statusBarsPadding().padding(8.dp)) { RoundButton(Symbols.Back, "Back", veil, onClick = stage.back) } }
    }
}

/** A photo from the locked album. */
@Composable
internal fun PeekScreen(id: String) {
    val stage = LocalStage.current; val model = stage.model; val kept = model.locker.all.firstOrNull { it.id == id }; if (!model.locker.open || kept == null) { LaunchedEffect(Unit) { stage.back() }; return }
    val film = GalleryModel.ending(kept.name) in GalleryModel.FILMS; val picture by produceState<ImageBitmap?>(null, id) { if (!film) value = stage.outside.locked(kept, 1600) }; val open by produceState<String?>(null, id) { if (film) value = stage.outside.peek(kept) }; DisposableEffect(id) { onDispose { stage.outside.endPeek() } }; var sure by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        picture?.let { Zoom(IntSize(it.width, it.height), {}) { mod -> Image(it, kept.name, mod, contentScale = ContentScale.Fit) } }; open?.let { path -> val player = remember(path) { stage.outside.player(path) }; DisposableEffect(player) { onDispose { player.close() } }; Box(Modifier.fillMaxSize(), Alignment.Center) { player.Picture(Modifier.fillMaxSize(), false); PlayButton(player.playing) { if (player.playing) player.pause() else player.play() } } }
        Row(Modifier.fillMaxWidth().background(veil).statusBarsPadding().height(60.dp).padding(start = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) { RoundButton(Symbols.Back, "Back", Color.Transparent, onClick = stage.back); Label(kept.name, Yiu.text(17, 22, 600), lines = 1) }
        Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(10.dp)) { WideButton(if (sure) "Really delete?" else "Delete", Modifier.weight(1f), main = false) { if (sure) { model.forget(kept); stage.back() } else sure = true }; WideButton("Take it out", Modifier.weight(1.2f)) { model.unlock(kept); stage.back() } }
    }
}

/** Choose photos for something new. */
@Composable
internal fun MakeScreen(what: String) {
    val stage = LocalStage.current; val model = stage.model; var picked by rememberSaveable { mutableStateOf(emptyList<String>()) }; var speed by rememberSaveable { mutableIntStateOf(500) }; val kind = what.substringBefore(' '); val name = what.substringAfter(' ', ""); val most = if (kind == "together") 9 else 200
    val photos = remember(model.shown) { model.shown.filter { kind == "album" || !it.video || kind == "gif" } }; val chosen = picked.mapNotNull(model::photo); val film = chosen.singleOrNull()?.takeIf { it.video }; val enough = when (kind) { "album", "pdf" -> picked.isNotEmpty(); "gif" -> film != null || chosen.count { !it.video } > 1; else -> picked.size > 1 }
    Box(Modifier.fillMaxSize()) {
        PhotoGrid(listOf("" to Day(LocalDate.now(), "", photos)), picked, { new -> if (new.size <= most) picked = new }, order = kind != "album", tap = { picked = listOf(it.path) }) { item("top", { GridItemSpan(maxLineSpan) }) { Column(Modifier.padding(bottom = 8.dp)) { BackLink("Albums", stage.back); ScreenTitle(when (kind) { "together" -> "Several photos in one"; "gif" -> "Moving picture"; "pdf" -> "PDF from photos"; else -> name }); Small(when (kind) { "together" -> "Choose 2 to 9 photos, in the order you want."; "gif" -> "Choose photos in their order, or one video."; "pdf" -> "Choose photos, each one is a page."; else -> "Choose the photos for this album. They move there." }) } } }
        if (enough) Below(if (kind == "gif" && film == null) 190.dp else 120.dp) { Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 28.dp), Arrangement.spacedBy(10.dp)) { if (kind == "gif" && film == null) Segments(listOf("Fast", "Normal", "Slow"), listOf(200, 500, 1000).indexOf(speed)) { speed = listOf(200, 500, 1000)[it] }
            WideButton(when (kind) { "together" -> "Make one of ${picked.size}"; "gif" -> "Make it"; "pdf" -> if (picked.size == 1) "Make a PDF with 1 page" else "Make a PDF with ${picked.size} pages"; else -> "Move ${model.photosWord(picked)} there" }, Modifier.fillMaxWidth()) { stage.back(); when (kind) { "together" -> stage.outside.makeTogether(chosen); "gif" -> if (film != null) stage.go("video ${film.path}") else stage.outside.makeGif(chosen.filter { !it.video }, speed); "pdf" -> stage.outside.makePdf(chosen); else -> model.move(picked, name, false) } } } }
    }
}
