package org.yiuos.gallery

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.yiuos.shared.*
import org.yiuos.shared.disk.Gone
import org.yiuos.shared.disk.megabytes
import java.time.Instant
import java.time.LocalDate

/** An app that can take photos. */
class App(val name: String, val key: String, val icon: ImageBitmap?)

/** Plays one video. */
interface Player { val playing: Boolean; /** Where it is, in milliseconds. */ val at: Long; val length: Long; fun play(); fun pause(); fun seek(at: Long); fun speed(speed: Float); fun quiet(on: Boolean); fun close(); /** With [fill], the edges are cut off. */ @Composable fun Picture(modifier: Modifier, fill: Boolean) }

/** What the screens need from Android. */
interface Outside {
    /** Gallery may see the photos. */ val allowed: Boolean
    fun allow()
    /** A small picture of a photo or a video. */ suspend fun small(photo: Photo, size: Int): ImageBitmap?
    /** The photo with its faces blurred, to look at before it is sent. Null when it cannot be read. */ suspend fun hidden(photo: Photo): ImageBitmap?
    /** A picture from any file on the phone. */ suspend fun picture(path: String, size: Int): ImageBitmap?
    suspend fun facts(photo: Photo): Facts
    fun player(path: String): Player
    /** Shows a moving picture. */ @Composable fun Moving(path: String, modifier: Modifier)
    suspend fun strip(path: String, length: Long, count: Int): List<ImageBitmap>
    fun apps(photos: List<Photo>): List<App>
    /** Sends copies. [app] is null to ask Android for all apps. [limit] is for the longer side, 0 leaves the size. */ fun share(photos: List<Photo>, place: Boolean, about: Boolean, faces: Boolean, limit: Int, app: App?)
    fun openWith(photo: Photo)
    /** As a wallpaper or as the picture of a contact. */ fun useAs(photo: Photo)
    fun setAsUsual()
    /** Lets the person choose the card, so that Gallery may write there. */ fun card()
    fun makeFilm(photo: Photo, cut: Cut)
    fun makeGif(photo: Photo, cut: Cut)
    fun makeGif(photos: List<Photo>, time: Int)
    fun moment(photo: Photo, at: Long)
    fun makeTogether(photos: List<Photo>)
    fun makePdf(photos: List<Photo>)
    /** From the locked album. */ suspend fun locked(kept: Kept, size: Int): ImageBitmap?
    /** The open file, for as long as it is looked at. */ suspend fun peek(kept: Kept): String?
    fun endPeek()
    fun contact(done: (link: String, name: String) -> Unit)
    fun openContact(link: String)
    fun newContact(face: Face, name: String)
    fun facePicture(link: String, face: Face)
    /** Light signs at the top, for dark pictures. */ fun dark(on: Boolean)
    /** The brightest screen. */ fun bright(on: Boolean)
    fun awake(on: Boolean)
    /** Another app wants photos: how many at most. 0 is not now. */ val wanted: Int
    /** Whether that app takes this one. */ fun fits(photo: Photo): Boolean
    fun give(photos: List<Photo>)
}

class Stage(val model: GalleryModel, val outside: Outside, val go: (String) -> Unit, val back: () -> Unit) { /** Opens the large view with all of these to go through. */ fun view(photo: Photo, among: List<Photo>) { model.row = among.map { it.path }; go("view ${photo.path}") } }
val LocalStage = staticCompositionLocalOf<Stage> { error("no stage") }

private val tabs = listOf(Tab("Photos", Symbols.Photo), Tab("Albums", Symbols.Album), Tab("Search", Symbols.Search)); private val keys = listOf("main", "albums", "search")
/** The bar with what to do with the chosen photos is in the place of the tabs. */ internal val choosing = mutableStateOf(false)
/** What was just deleted, so that it can come back. */ internal val gone = mutableStateOf<List<Gone>?>(null)
private val dark = setOf("view", "edit", "video", "slides", "peek")

@Composable
fun GalleryScreens(model: GalleryModel, outside: Outside, asked: MutableState<String?> = remember { mutableStateOf(null) }) {
    var way by rememberSaveable { mutableStateOf(listOf("main")) }; var forward by remember { mutableStateOf(true) }
    fun back() { if (way.size > 1) { forward = false; way = way.dropLast(1) } }
    val kept = rememberPlaces(way); val stage = remember(model, outside) { Stage(model, outside, { forward = true; way = way + it }, ::back) }
    LaunchedEffect(asked.value) { val ask = asked.value ?: return@LaunchedEffect; asked.value = null; forward = true; way = if (ask in keys) listOf(ask) else listOf("main", ask) }
    LaunchedEffect(outside.allowed) { if (outside.allowed) model.look() }
    val night = way.last().substringBefore(' ') in dark; LaunchedEffect(night) { outside.dark(night) }
    CompositionLocalProvider(LocalStage provides stage) {
        Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
            BackHandler(way.size > 1 || way.last() != "main") { if (way.size > 1) back() else { forward = false; way = listOf("main") } }
            if (!outside.allowed) Welcome() else AnimatedContent(way.last(), Modifier.fillMaxSize(), transitionSpec = { Motion.screenIn(forward) togetherWith Motion.screenOut(forward) using null }, label = "screen") { place ->
                Box(Modifier.fillMaxSize().background(if (place.substringBefore(' ') in dark) Color.Black else Yiu.colors.background).onlyWhile { way.last() == place }) { kept.SaveableStateProvider(place) { /* A screen that is leaving cannot go back once more. */ CompositionLocalProvider(LocalStage provides remember(stage, place) { Stage(model, outside, stage.go) { if (way.last() == place) back() } }) {
                    val rest = place.substringAfter(' ', "")
                    when (place.substringBefore(' ')) { "main" -> MainScreen(); "albums" -> AlbumsScreen(); "search" -> SearchScreen(); "album" -> AlbumScreen(rest); "view" -> Black { ViewScreen(rest) }; "edit" -> Black { EditScreen(rest) }; "video" -> Black { FilmScreen(rest) }; "slides" -> Black { SlideScreen(rest) }; "peek" -> Black { PeekScreen(rest) }; "locked" -> LockedScreen(); "pin" -> PinScreen(); "bin" -> BinScreen(); "clean" -> CleanScreen(); "settings" -> SettingsScreen(); "shown" -> ShownScreen(); "export" -> ExportScreen(); "make" -> MakeScreen(rest); "people" -> PeopleScreen() }
                } } }
            }
            if (outside.allowed && way.size == 1 && !choosing.value && outside.wanted == 0) FloatingTabs(tabs, tabs[keys.indexOf(way.last()).coerceAtLeast(0)].name, Modifier.align(Alignment.BottomCenter)) { name -> val to = tabs.indexOfFirst { it.name == name }; forward = to > keys.indexOf(way.last()); way = listOf(keys[to]) }
            model.task?.let { task -> TaskBar(task.title, task.part, model::stop) }
        }
    }
}
/** Photos are looked at on black, whatever the phone uses. */ @Composable private fun Black(content: @Composable () -> Unit) = YiuTheme(true, content)

@Composable
private fun BoxScope.Welcome() = Column(Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    val stage = LocalStage.current
    Box(Modifier.size(84.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xFFCFE6F7)), Alignment.Center) { Symbol(Symbols.Photo, 42.dp, Color(0xFF0B4468)) }
    Label("Gallery", Yiu.text(30, 36, 600), modifier = Modifier.padding(top = 18.dp).semantics { heading() })
    Label("To show your photos, Android asks you once if Gallery may see your files. Gallery has no internet permission, so nothing can leave the phone.", color = Yiu.colors.muted, modifier = Modifier.padding(top = 8.dp, bottom = 22.dp), align = TextAlign.Center)
    WideButton("Allow", Modifier.fillMaxWidth()) { stage.outside.allow() }
}

fun time(at: Long, stage: Stage): String = "%d:%02d".format(Instant.ofEpochMilli(at).atZone(stage.model.zone).let { it.hour }, Instant.ofEpochMilli(at).atZone(stage.model.zone).minute)
fun length(ms: Long): String = "%d:%02d".format((ms + 500) / 60_000, (ms + 500) / 1000 % 60)
fun count(photos: Int) = if (photos == 1) "1 photo" else "%,d photos".format(java.util.Locale.UK, photos)
internal val soft = RoundedCornerShape(14.dp)

@Composable
fun Thumb(photo: Photo, modifier: Modifier, size: Int = 320) { val outside = LocalStage.current.outside; val picture by produceState<ImageBitmap?>(null, photo.path, photo.at, photo.size) { value = outside.small(photo, size) }; val now = picture; if (now == null) Box(modifier.background(Yiu.colors.control)) else Image(now, null, modifier, contentScale = ContentScale.Crop) }
@Composable fun BoxScope.Mark(text: String, symbol: Symbols? = null) = Row(Modifier.align(Alignment.BottomStart).padding(6.dp).clip(CircleShape).background(Color(0xA8000000)).padding(start = if (symbol == null) 8.dp else 5.dp, end = 8.dp, top = 1.dp, bottom = 1.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) { if (symbol != null) Symbol(symbol, 13.dp, Color.White); Label(text, Yiu.text(13, 20, 600).capped(), Color.White) }

/** One photo in a grid. */
@Composable
private fun Cell(photo: Photo, wide: Int, on: Boolean, picked: Boolean, number: Int, tall: Dp, told: String, hold: () -> Unit, tap: () -> Unit) {
    val stage = LocalStage.current; val liked = photo.path in stage.model.liked
    Box(Modifier.fillMaxWidth().height(tall).clickable(role = Role.Button, onClick = tap).semantics(true) { contentDescription = listOf(if (number > 0) "Number $number" else "", if (photo.video) "Video" else "Photo", told, if (liked) "favourite" else "").filter { it.isNotEmpty() }.joinToString(", "); if (on) selected = picked; onLongClick("Choose") { hold(); true } }) {
        Box(Modifier.fillMaxSize().scale(if (picked) .86f else 1f).clip(soft)) { Thumb(photo, Modifier.fillMaxSize(), if (wide == 2) 512 else 320); if (photo.video) { if (stage.model.options.playing && !on && wide < 4) Playing(photo); Mark(length(photo.length), Symbols.Play) }; if (liked) Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(24.dp).clip(CircleShape).background(Color(0x99000000)), Alignment.Center) { Symbol(Symbols.Heart, 14.dp, Color.White) } }
        if (picked) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).border(2.dp, Color.White, CircleShape)) { if (number > 0) Box(Modifier.size(26.dp).clip(CircleShape).background(Color(0xFFB53E0C)), Alignment.Center) { Label("$number", Yiu.text(14, 18, 600).capped(), Color.White) } else Tick() } else if (on) Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(24.dp).clip(CircleShape).background(Color(0x40000000)).border(2.dp, Color.White, CircleShape))
    }
}
/** Plays a video in the list, without sound. */
@Composable private fun Playing(photo: Photo) { val outside = LocalStage.current.outside; val player = remember(photo.path) { outside.player(photo.path).apply { quiet(true); play() } }; DisposableEffect(player) { onDispose { player.close() } }; LaunchedEffect(player.playing) { if (!player.playing && player.at > 0) { player.seek(0); player.play() } }; player.Picture(Modifier.fillMaxSize(), true) }

/** Photos in days, or in one row after the other when [days] has only one without a name. Hold one and move to choose many. */
@Composable
fun PhotoGrid(days: List<Pair<String, Day>>, picked: List<String>, pick: (List<String>) -> Unit, modifier: Modifier = Modifier, state: LazyGridState = rememberLazyGridState(), bottom: Dp = 130.dp, order: Boolean = false, tap: (Photo) -> Unit, top: LazyGridScope.() -> Unit) {
    val stage = LocalStage.current; val wide = stage.model.options.wide; val on = picked.isNotEmpty(); val all = remember(days) { days.flatMap { it.second.photos } }; val place = remember(all) { all.withIndex().associate { (i, photo) -> photo.path to i } }
    val now by rememberUpdatedState(picked); val change by rememberUpdatedState(pick)
    fun at(spot: Offset): Int? = state.layoutInfo.visibleItemsInfo.firstOrNull { item -> item.key is String && spot.x >= item.offset.x && spot.y >= item.offset.y && spot.x < item.offset.x + item.size.width && spot.y < item.offset.y + item.size.height }?.let { place[it.key] }
    LazyVerticalGrid(GridCells.Fixed(wide), modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).pointerInput(all) {
        var first = -1; var before = emptyList<String>()
        detectDragGesturesAfterLongPress(onDragStart = { spot -> first = at(spot - Offset(16.dp.toPx(), 0f)) ?: -1; before = now; if (first >= 0) change((now + all[first].path).distinct()) }) { move, _ -> val last = at(move.position - Offset(16.dp.toPx(), 0f)); if (first >= 0 && last != null) change((before + all.subList(minOf(first, last), maxOf(first, last) + 1).map { it.path }).distinct()) }
    }, state, PaddingValues(start = 16.dp, end = 16.dp, bottom = bottom + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), verticalArrangement = Arrangement.spacedBy(5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        top()
        for ((title, day) in days) {
            if (title.isNotEmpty()) item(title, { GridItemSpan(maxLineSpan) }, "day") { Row(Modifier.then(if (on) Modifier.clickable(onClickLabel = "Choose this day") { val list = day.photos.map { it.path }; pick(if (picked.containsAll(list)) picked - list.toSet() else (picked + list).distinct()) } else Modifier).padding(start = 6.dp, end = 6.dp, top = 11.dp, bottom = 3.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) { Label(title, Yiu.text(17, 23, 600), modifier = Modifier.semantics { heading() }); if (day.town.isNotEmpty()) Label(day.town, Yiu.text(14, 21), Yiu.colors.muted, lines = 1) } }
            items(day.photos, { it.path }, contentType = { "photo" }) { photo -> val sel = photo.path in picked; Cell(photo, wide, on, sel, if (order) picked.indexOf(photo.path) + 1 else 0, when (wide) { 2 -> 162.dp; 3 -> 107.dp; else -> 79.dp }, title.ifEmpty { Sort.say(day.date, LocalDate.now()) }, { pick(picked + photo.path) }) { if (on) pick(if (sel) picked - photo.path else picked + photo.path) else tap(photo) } }
        }
    }
    Quick(state, days)
}
/** A handle at the side to go through thousands of photos at once. */
@Composable
private fun Quick(state: LazyGridState, days: List<Pair<String, Day>>) {
    val scope = rememberCoroutineScope(); val total by remember { derivedStateOf { state.layoutInfo.totalItemsCount } }; if (total < 90) return
    var hold by remember { mutableStateOf<Float?>(null) }; val part by remember { derivedStateOf { state.firstVisibleItemIndex / total.toFloat() } }; val seen by remember { derivedStateOf { state.isScrollInProgress } }; if (!seen && hold == null) return
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(top = 70.dp, bottom = 130.dp)) { val high = maxHeight - 52.dp; val at = hold ?: part
        Row(Modifier.align(Alignment.TopEnd).offset(y = high * at.coerceIn(0f, 1f)), verticalAlignment = Alignment.CenterVertically) {
            if (hold != null) { var left = (total * at).toInt(); val day = days.firstOrNull { left -= it.second.photos.size + 1; left < 0 } ?: days.last(); Label(Sort.month(day.second.date), Yiu.text(15, 20, 600), Yiu.colors.background, Modifier.clip(CircleShape).background(Yiu.colors.ink).padding(horizontal = 14.dp, vertical = 8.dp)) }
            Box(Modifier.padding(start = 6.dp).size(44.dp, 52.dp).pointerInput(high, total) { detectVerticalDragGestures({ hold = part }, { hold = null }, { hold = null }) { move, by -> move.consume(); hold = ((hold ?: 0f) + by / high.toPx()).coerceIn(0f, 1f).also { scope.launch { state.scrollToItem((it * (total - 1)).toInt()) } } } }.clearAndSetSemantics { }, Alignment.CenterEnd) { Box(Modifier.size(26.dp, 52.dp).clip(RoundedCornerShape(topStart = 26.dp, bottomStart = 26.dp)).background(Yiu.colors.accent), Alignment.Center) { Symbol(Symbols.Grip, 18.dp, Color.White) } }
        }
    }
}

/** What can be done with the chosen photos, and what follows from it. */
@Composable
fun BoxScope.Chosen(picked: List<String>, person: Long? = null, stop: () -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val on = picked.isNotEmpty(); var sheet by rememberSaveable { mutableStateOf<String?>(null) }; var undo by gone; val photos = remember(picked, model.photos) { val set = picked.toSet(); model.photos.filter { it.path in set } }
    DisposableEffect(on) { choosing.value = on; onDispose { choosing.value = false } }; BackHandler(on, stop)
    if (on) Below(120.dp) { Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 28.dp).clip(CircleShape).background(Yiu.colors.surface).padding(4.dp).fillMaxWidth()) {
        Act(Symbols.Share, "Share", this) { sheet = "share" }; if (person != null) Act(Symbols.Face, "Not", this) { model.not(person, picked); stop() } else Act(Symbols.Album, "Album", this) { sheet = "album" }
        Act(Symbols.Heart, if (picked.all { it in model.liked }) "Unlike" else "Favourite", this) { model.like(picked); stop() }; Act(Symbols.Lock, "Lock", this) { sheet = "lock" }; Act(Symbols.Delete, "Delete", this, Yiu.colors.danger) { model.delete(picked) { if (it.isNotEmpty()) undo = it }; stop() }
    } }
    UndoBar(undo?.let { "${it.size} in the bin" }, { undo?.let(model::back); undo = null }, bottom = 110.dp) { undo = null }
    Sheets(sheet, { sheet = null }) { what -> when (what) { "share" -> ShareSheet(photos) { sheet = null; stop() }; "album" -> AlbumSheet(picked) { sheet = null; stop() }; "lock" -> LockSheet(picked) { sheet = null; stop() } } }
}
@Composable fun ColumnScope.LockSheet(paths: List<String>, done: () -> Unit) { val stage = LocalStage.current; val model = stage.model; SheetTitle("Lock ${model.photosWord(paths)}?"); Label("They are encrypted and move out of the other albums. Only Gallery can open them, with your PIN. If you remove Gallery or forget the PIN, they are lost.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 16.dp)); WideButton("Lock", Modifier.fillMaxWidth()) { model.toLock = paths; if (model.locker.open) model.lock() else stage.go("locked"); done() } }
@Composable
fun ColumnScope.AlbumSheet(paths: List<String>, done: () -> Unit) {
    val model = LocalStage.current.model; var copy by rememberSaveable { mutableStateOf(false) }; var new by rememberSaveable { mutableStateOf(false) }; var typed by rememberSaveable { mutableStateOf("") }; SheetTitle("${if (copy) "Copy" else "Move"} ${model.photosWord(paths)} to")
    SwitchRow("Leave one here too", "Makes a copy", copy) { copy = it }
    if (new) Row(Modifier.padding(vertical = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Field("Name of the album", typed, "Summer in Naxos") { typed = it } }; PillButton("Make", main = true) { if (typed.isNotBlank()) { model.move(paths, typed, copy); done() } } } else MenuRow(Symbols.Plus, "New album") { new = true }
    Column(Modifier.heightIn(max = 330.dp).verticalScroll(rememberScrollState())) { for (album in model.allAlbums) Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { model.move(paths, album.key, copy); done() }.heightIn(min = 64.dp).padding(vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Thumb(album.photos[0], Modifier.size(52.dp).clip(soft), 160); Column { Label(album.name, Yiu.text(17, 22, 600), lines = 1); Label(count(album.photos.size), Yiu.text(14, 19), Yiu.colors.muted) } } }
}

@Composable
private fun MainScreen() {
    val stage = LocalStage.current; val model = stage.model; var picked by rememberSaveable { mutableStateOf(emptyList<String>()) }; val on = picked.isNotEmpty(); val wanted = stage.outside.wanted; val today = Sort.day(System.currentTimeMillis(), model.zone); val days = remember(model.days, today, wanted) { (if (wanted == 0) model.days else model.days.mapNotNull { day -> day.photos.filter(stage.outside::fits).takeIf { it.isNotEmpty() }?.let { day.copy(photos = it) } }).map { (if (model.options.group) Sort.say(it.date, today) else Sort.month(it.date)) to it } }
    Box(Modifier.fillMaxSize()) {
        PhotoGrid(days, picked, { if (wanted != 1) picked = it.take(if (wanted > 1) wanted else Int.MAX_VALUE) }, tap = { if (wanted == 1) stage.outside.give(listOf(it)) else if (wanted > 1) picked = listOf(it.path) else stage.view(it, model.shown) }) {
            item("top", { GridItemSpan(maxLineSpan) }) { if (wanted > 0) ScreenTitle(if (on) "${picked.size} chosen" else if (wanted == 1) "Choose a photo" else "Choose photos") else if (on) ScreenTitle("${picked.size} chosen") { RoundButton(Symbols.Close, "Stop choosing") { picked = emptyList() } }
                else ScreenTitle("Photos") { if (model.shown.isNotEmpty()) { PillButton("Choose") { picked = listOf(model.shown[0].path) }; val wide = model.options.wide; RoundButton(Symbols.Grid, "Size of the photos, $wide in a row") { model.set { copy(wide = if (wide == 4) 2 else wide + 1) } } }; RoundButton(Symbols.Settings, "Settings") { stage.go("settings") } } }
            if (wanted == 0 && model.memories.isNotEmpty()) item("memories", { GridItemSpan(maxLineSpan) }) { LazyRow(contentPadding = PaddingValues(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { items(model.memories, { it.name }) { memory ->
                Box(Modifier.size(152.dp, 112.dp).clip(RoundedCornerShape(22.dp)).clickable(role = Role.Button) { stage.go("album *memory ${memory.name}") }) { Thumb(memory.photos[0], Modifier.fillMaxSize(), 512); Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.05f to Color.Transparent, .55f to Color(0x99000000), 1f to Color(0xC7000000)))); Column(Modifier.align(Alignment.BottomStart).padding(start = 13.dp, end = 10.dp, bottom = 11.dp)) { Label(memory.name, Yiu.text(16, 20, 600).capped(), Color.White, lines = 2); Label(count(memory.photos.size), Yiu.text(13, 18).capped(), Color.White) } }
            } } }
            if (model.loaded && model.shown.isEmpty()) item("none", { GridItemSpan(maxLineSpan) }) { Nothing("No photos yet. What you take with the camera shows up here.") }
        }
        if (wanted > 0) { if (on) Below(110.dp) { WideButton("Take ${count(picked.size)}", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp).fillMaxWidth()) { stage.outside.give(model.photos.filter { it.path in picked }) } } } else Chosen(picked) { picked = emptyList() }
    }
}

@Composable
fun AlbumCard(name: String, second: String, photo: Photo?, modifier: Modifier, onClick: () -> Unit) = Column(modifier.clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 10.dp, bottomEnd = 10.dp)).clickable(role = Role.Button, onClick = onClick)) {
    if (photo != null) Thumb(photo, Modifier.fillMaxWidth().height(128.dp).clip(RoundedCornerShape(24.dp)), 512) else Box(Modifier.fillMaxWidth().height(128.dp).clip(RoundedCornerShape(24.dp)).background(Yiu.colors.control)); Label(name, Yiu.text(17, 22, 600), modifier = Modifier.padding(top = 8.dp, start = 6.dp, end = 6.dp), lines = 1); Label(second, Yiu.text(14, 19), Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 5.dp), lines = 1)
}
@Composable internal fun Cards(albums: List<Album>) { val stage = LocalStage.current; Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { for (two in albums.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { for (album in two) AlbumCard(album.name, "%,d".format(java.util.Locale.UK, album.photos.size), album.photos.firstOrNull(), Modifier.weight(1f)) { stage.go("album ${album.key}") }; if (two.size == 1) Spacer(Modifier.weight(1f)) } } }

@Composable
private fun AlbumsScreen() {
    val stage = LocalStage.current; val model = stage.model; var new by rememberSaveable { mutableStateOf(false) }; val mess by produceState(0L, model.shown, model.seen) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { model.mess.values.flatten().distinct().sumOf { it.size } } }
    Page(bottom = 130.dp) {
        item { ScreenTitle("Albums") { RoundButton(Symbols.Plus, "New album") { new = true }; RoundButton(Symbols.Settings, "Settings") { stage.go("settings") } } }
        for (four in model.albums.chunked(4)) item(four[0].key) { Box(Modifier.padding(top = 8.dp, bottom = 8.dp)) { Cards(four) } }
        item { YiuCard(Modifier.padding(top = 10.dp)) {
            LinkRow("People", if (!model.options.faces) "Off. The phone can find who is on your photos" else if (model.waiting > 0) "Still looking, ${count(model.waiting)} left" else model.turn.let { model.faces.all().count { it.second.size > 1 && !it.first.hidden } }.let { if (it == 1) "1 person" else "$it people" }, symbol = Symbols.Face) { stage.go("people") }
            LinkRow("Locked", "Only opens with your PIN", symbol = Symbols.Lock) { stage.go("locked") }; LinkRow("Bin", if (model.bin.isEmpty()) "Empty" else "${model.photosWord(model.bin.map { it.from })}, kept for 30 days", symbol = Symbols.Delete) { stage.go("bin") }; LinkRow("Free up space", if (mess > 0) "${megabytes(mess)} can go" else "Nothing to tidy up", symbol = Symbols.Wand, last = true) { stage.go("clean") }
        } }
        item { SectionTitle("Make something"); YiuCard { LinkRow("Several photos in one", symbol = Symbols.Grid) { stage.go("make together") }; LinkRow("Moving picture", "GIF from photos or a video", symbol = Symbols.Repeat) { stage.go("make gif") }; LinkRow("PDF from photos", symbol = Symbols.File, last = true) { stage.go("make pdf") } } }
    }
    Sheets(if (new) true else null, { new = false }) { NameSheet("New album", "", "Choose its photos") { new = false; stage.go("make album $it") } }
}

@Composable
private fun AlbumScreen(key: String) {
    val stage = LocalStage.current; val model = stage.model; var picked by rememberSaveable { mutableStateOf(emptyList<String>()) }; var sheet by rememberSaveable { mutableStateOf<String?>(null) }; val person = if (key.startsWith("*person ")) key.drop(8).toLongOrNull() else null
    val photos = remember(key, model.photos, model.allAlbums, model.albums, model.memories, model.seen, model.liked, model.turn) { model.photosOf(key) }; val on = picked.isNotEmpty(); val folder = key.startsWith("/"); val fixed = key.endsWith("/DCIM/Camera")
    LaunchedEffect(photos.isEmpty()) { if (photos.isEmpty() && model.loaded && folder && model.task == null) stage.back() }
    Box(Modifier.fillMaxSize()) {
        PhotoGrid(listOf("" to Day(LocalDate.now(), "", photos)), picked, { picked = it }, tap = { stage.view(it, photos) }) {
            item("top", { GridItemSpan(maxLineSpan) }) { Column { BackLink("Back") { if (on) picked = emptyList() else stage.back() }; if (on) ScreenTitle("${picked.size} chosen") { TextButton("All") { picked = photos.map { it.path } }; RoundButton(Symbols.Close, "Stop choosing") { picked = emptyList() } } else ScreenTitle(model.turn.let { model.name(key) }) { if (photos.isNotEmpty()) RoundButton(Symbols.Play, "Slide show") { stage.go("slides $key") }; if (folder || person != null) RoundButton(Symbols.More, "More") { sheet = "more" } }; Small(count(photos.size), Modifier.padding(bottom = 8.dp)); if (person != null) PersonCard(person) } }
            if (photos.isEmpty()) item("none", { GridItemSpan(maxLineSpan) }) { Nothing("Nothing here") }
        }
        Chosen(picked, person) { picked = emptyList() }
    }
    if (person != null) PersonSheets(person, sheet) { sheet = it } else Sheets(sheet, { sheet = null }) { what -> when (what) {
        "more" -> { SheetTitle(model.name(key)); if (!fixed) MenuRow(Symbols.Edit, "Change the name") { sheet = "name" }; MenuRow(Symbols.Mask, "Do not show this album", second = "You can bring it back in Settings") { sheet = null; model.set { copy(hidden = this.hidden + key) }; stage.back() }; MenuRow(Symbols.Zip, "Save it for a computer", second = "One ZIP archive in Downloads") { sheet = null; model.export(listOf(key), null) }; MenuRow(Symbols.Delete, "Put all ${photos.size} in the bin", last = true, color = Yiu.colors.danger) { sheet = null; model.delete(photos.map { it.path }) { } } }
        "name" -> NameSheet("Name of the album", model.name(key), "Change it") { sheet = null; model.renameAlbum(key, it) { new -> stage.back(); stage.go("album $new") } }
    } }
}

private val colors = listOf("Orange" to Color(0xFFE8782E), "Blue" to Color(0xFF1F78B8), "Green" to Color(0xFF3F8A6A), "Purple" to Color(0xFF5A4BB0))
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchScreen() {
    val stage = LocalStage.current; val model = stage.model; var typed by rememberSaveable { mutableStateOf("") }; var color by rememberSaveable { mutableStateOf("") }; val any = typed.isNotBlank() || color.isNotEmpty(); val hit by produceState<List<Photo>?>(null, typed, color, model.seen, model.shown) { value = if (any) model.find(typed, color) else null }; var picked by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val tries = remember(model.seen, model.towns) { (model.towns.take(2).map { it.name } + model.seen.values.flatMap { it.things }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.filter { it != "Animal" }.take(5) + (if (model.shown.any { it.video }) listOf("Video") else emptyList()) + model.shown.firstOrNull()?.let { listOf(Sort.month(Sort.day(it.at, model.zone)).substringBefore(' ')) }.orEmpty()).distinct() }
    Box(Modifier.fillMaxSize()) { PhotoGrid(hit?.let { listOf("" to Day(LocalDate.now(), "", it)) }.orEmpty(), picked, { picked = it }, tap = { stage.view(it, hit.orEmpty()) }) { item("top", { GridItemSpan(maxLineSpan) }) { Column {
        if (picked.isNotEmpty()) ScreenTitle("${picked.size} chosen") { RoundButton(Symbols.Close, "Stop choosing") { picked = emptyList() } } else ScreenTitle("Search"); SearchField(typed, "Place, month, album or thing", { typed = it }, Modifier.padding(top = 6.dp))
        SectionTitle("Colours"); Row(Modifier.padding(horizontal = 6.dp), Arrangement.spacedBy(16.dp)) { for ((name, ink) in colors) { val sel = color == name; Box(Modifier.size(48.dp).then(if (sel) Modifier.border(3.dp, Yiu.colors.accentInk, CircleShape).padding(6.dp) else Modifier).clip(CircleShape).background(ink).clickable(role = Role.Button) { color = if (sel) "" else name }.semantics { contentDescription = name; selected = sel }) } }
        if (!any) {
            if (tries.isNotEmpty()) { SectionTitle("Try"); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (word in tries) Chip(word, false) { typed = word } } }
            if (model.options.faces) { val people = model.turn.let { model.faces.all().filter { !it.first.hidden && it.second.size > 1 } }; if (people.isNotEmpty()) { SectionTitle("People"); LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(people.take(20), { it.first.id }) { (person, faces) -> PersonDot(person, faces, 76.dp) { stage.go("album *person ${person.id}") } } } } }
            if (model.towns.isNotEmpty()) { SectionTitle("Places"); Cards(model.towns.take(8)) }
        } else hit?.let { list -> if (list.isEmpty()) Nothing("No photo like that") else Label(count(list.size), Yiu.text(16, 22, 600), modifier = Modifier.padding(start = 6.dp, top = 16.dp, bottom = 5.dp).semantics { liveRegion = LiveRegionMode.Polite }) }
        if (hit.isNullOrEmpty()) Small(if (model.waiting > 0) "The phone still looks through ${count(model.waiting)}. Nothing is sent anywhere." else "The phone looks through your photos by itself. Nothing is sent anywhere.", Modifier.padding(top = 18.dp))
    } } }; Chosen(picked) { picked = emptyList() } }
}

@Composable
private fun LockedScreen() {
    val stage = LocalStage.current; val model = stage.model; val locker = model.locker; var sheet by rememberSaveable { mutableStateOf(false) }; LaunchedEffect(locker.open) { if (locker.open && model.toLock.isNotEmpty()) model.lock() }
    Page(bottom = 40.dp) {
        item { BackLink("Albums", stage.back) }
        if (!locker.open) item { PinPad(locker, "album", forgot = { sheet = true }) } else {
            item { ScreenTitle("Locked") { RoundButton(Symbols.Lock, "Lock again") { locker.close() } } }
            if (locker.all.isEmpty()) item { Nothing("Nothing here yet. Choose photos, then tap Lock.") } else for (row in locker.all.chunked(3)) item(row[0].id) { Row(Modifier.padding(bottom = 5.dp), Arrangement.spacedBy(5.dp)) { for (kept in row) { val picture by produceState<ImageBitmap?>(null, kept) { value = stage.outside.locked(kept, 320) }; Box(Modifier.weight(1f).height(107.dp).clip(soft).background(Yiu.colors.control).clickable(role = Role.Button) { stage.go("peek ${kept.id}") }.semantics { contentDescription = "Locked: ${kept.name}" }, Alignment.Center) { val now = picture; if (now != null) Image(now, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else if (GalleryModel.ending(kept.name) in GalleryModel.FILMS) Symbol(Symbols.Video, 30.dp, Yiu.colors.muted) } }; repeat(3 - row.size) { Spacer(Modifier.weight(1f)) } } }
            item { Small("These are encrypted and in no other app. They are gone if you remove Gallery, so save important ones first.", Modifier.padding(vertical = 14.dp)); LinkRow("Change the PIN", last = true) { stage.go("pin") } }
        }
    }
    Sheets(if (sheet) true else null, { sheet = false }) { SheetTitle("Without the PIN they cannot be opened"); Label("Nobody can, also not the makers of Gallery. You can only delete the locked photos and start again with a new PIN.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 16.dp)); WideButton("Delete them and start again", Modifier.fillMaxWidth()) { sheet = false; locker.forget() } }
}
@Composable private fun PinScreen() { val stage = LocalStage.current; val locker = stage.model.locker; Page(bottom = 30.dp) { item { BackLink("Back", stage.back); if (locker.open) PinPad(locker, "album", change = true) { stage.back() } else PinPad(locker, "album") } } }

@Composable
private fun BinScreen() {
    val stage = LocalStage.current; val model = stage.model; val bin = model.bin; var sure by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Page { item { BackLink("Albums", stage.back); ScreenTitle("Bin") }
            if (bin.isEmpty()) item { Nothing("The bin is empty") } else item { Small("Tap a photo to bring it back. After 30 days they are gone.", Modifier.padding(bottom = 12.dp)) }
            for (row in bin.chunked(3)) item(row[0].path) { Row(Modifier.padding(bottom = 5.dp), Arrangement.spacedBy(5.dp)) { for (gone in row) { val picture by produceState<ImageBitmap?>(null, gone.path) { value = stage.outside.picture(gone.path, 320) }; val left = model.daysLeft(gone).let { if (it == 1) "1 day" else "$it days" }; Box(Modifier.weight(1f).height(107.dp).clip(soft).background(Yiu.colors.control).clickable(role = Role.Button) { sure = false; model.back(listOf(gone)) }.semantics(true) { contentDescription = "Bring back ${gone.name}, $left left" }) { picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }; Mark(left) } }; repeat(3 - row.size) { Spacer(Modifier.weight(1f)) } } }
        }
        if (bin.isNotEmpty()) Below(120.dp) { Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 28.dp), Arrangement.spacedBy(10.dp)) { WideButton(if (sure) "Really delete ${bin.size}?" else "Empty the bin", Modifier.weight(1f), main = false) { if (sure) { model.empty(); sure = false } else sure = true }; WideButton("Bring all back", Modifier.weight(1f)) { model.back(bin) } } }
    }
}

@Composable
private fun CleanScreen() {
    val stage = LocalStage.current; val model = stage.model; val mess by produceState<Map<Mess, List<Photo>>?>(null, model.shown, model.seen, model.liked) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { model.mess } }; var on by rememberSaveable { mutableStateOf(listOf(Mess.Same)) }; var left by rememberSaveable { mutableStateOf(emptyList<String>()) }; var open by rememberSaveable { mutableStateOf<Mess?>(null) }; var undo by remember { mutableStateOf<List<Gone>?>(null) }
    val going = on.flatMap { mess?.get(it).orEmpty() }.distinctBy { it.path }.filter { it.path !in left }
    Box(Modifier.fillMaxSize()) {
        Page(bottom = 130.dp) {
            item { BackLink("Albums", stage.back); ScreenTitle("Free up space"); Small("Look through what the phone found. The best one always stays. Favourites are never in it.", Modifier.padding(bottom = 12.dp)) }
            item { YiuCard { for ((kind, name) in listOf(Mess.Same to "Almost the same", Mess.Soft to "Not sharp", Mess.Big to "Big videos", Mess.Shots to "Old screenshots")) { val list = mess?.get(kind).orEmpty()
                Column(Modifier.rowLine(kind == Mess.Shots).padding(top = 6.dp, bottom = 14.dp)) { SwitchRow(name, if (mess == null) "Looking" else if (list.isEmpty()) "Nothing" else "${model.photosWord(list.map { it.path })}, ${megabytes(list.sumOf { it.size })}", kind in on && list.isNotEmpty(), true) { on = if (it) on + kind else on - kind }
                    if (list.isNotEmpty()) Row(Modifier.clickable(role = Role.Button, onClickLabel = "Look through them") { open = kind }.semantics { contentDescription = "Look through: $name" }, Arrangement.spacedBy(5.dp)) { for (photo in list.take(4)) Thumb(photo, Modifier.weight(1f).height(62.dp).clip(RoundedCornerShape(13.dp)), 200); repeat(4 - list.size.coerceAtMost(4)) { Spacer(Modifier.weight(1f)) } } } } } }
        }
        if (going.isNotEmpty()) Below(130.dp) { WideButton("Put ${megabytes(going.sumOf { it.size })} in the bin", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 28.dp).fillMaxWidth()) { model.delete(going.map { it.path }) { if (it.isNotEmpty()) undo = it } } }
        UndoBar(undo?.let { "${it.size} in the bin" }, { undo?.let(model::back); undo = null }, bottom = 110.dp) { undo = null }
    }
    Sheets(open, { open = null }) { kind -> val list = mess?.get(kind).orEmpty(); SheetTitle("Tap what should stay"); LazyVerticalGrid(GridCells.Fixed(3), Modifier.heightIn(max = 470.dp), verticalArrangement = Arrangement.spacedBy(5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) { items(list, { it.path }) { photo -> val stay = photo.path in left; Box(Modifier.height(107.dp).clip(soft).clickable(role = Role.Button) { left = if (stay) left - photo.path else left + photo.path }.semantics(true) { contentDescription = "${photo.name}, ${if (stay) "stays" else "goes"}"; selected = stay }) { Thumb(photo, Modifier.fillMaxSize()); if (stay) { Box(Modifier.fillMaxSize().background(Color(0x66000000))); Mark("Stays", Symbols.Check) } else Mark(megabytes(photo.size)) } } } }
}

@Composable
private fun SettingsScreen() {
    val stage = LocalStage.current; val model = stage.model; val o = model.options; var ask by rememberSaveable { mutableStateOf(false) }
    Page(bottom = 50.dp) {
        item { BackLink("Photos", stage.back); ScreenTitle("Settings"); YiuCard(Modifier.padding(top = 10.dp)) { LinkRow("Albums you see", end = "${model.allAlbums.count { it.key !in o.hidden }} of ${model.allAlbums.size}", symbol = Symbols.Album) { stage.go("shown") }; LinkRow("Bin", "Kept for 30 days", end = if (model.bin.isEmpty()) "" else "${model.bin.size}", symbol = Symbols.Delete) { stage.go("bin") }; LinkRow("Locked album", "Change the PIN", symbol = Symbols.Lock, last = true) { stage.go(if (model.locker.ready) "pin" else "locked") } } }
        item { SectionTitle("Photos"); YiuCard { SwitchRow("Memories at the top", "One year ago, best of the month", o.memories) { on -> model.set { copy(memories = on) } }; SwitchRow("Play videos in the list", "Without sound", o.playing) { on -> model.set { copy(playing = on) } }; SwitchRow("Group by day", "Otherwise by month", o.group) { on -> model.set { copy(group = on) } }; SwitchRow("Brightest screen for a photo", "Goes back afterwards", o.bright, true) { on -> model.set { copy(bright = on) } } } }
        item { SectionTitle("People"); YiuCard { SwitchRow("Find people on photos", if (o.faces) "On this phone only" else "Puts photos of the same person together. Only on this phone", o.faces, !o.faces) { on -> if (on) model.people(true) else ask = true }; if (o.faces) LinkRow("Names and contacts", last = true, symbol = Symbols.Face) { stage.go("people") } } }
        item { SectionTitle("Sharing"); YiuCard { SwitchRow("Take the place out", "Every time, unless you say otherwise", o.place, true) { on -> model.set { copy(place = on) } } } }
        item { SectionTitle("Editing"); YiuCard { SwitchRow("Always keep the original", "Go back whenever you want", o.keep, true) { on -> model.set { copy(keep = on) } } } }
        item { SectionTitle("Slide show"); YiuCard { Choices("Each photo", "", listOf("2 s" to 2, "4 s" to 4, "8 s" to 8), o.slide) { model.set { copy(slide = it) } }; Choices("How they move", "", listOf("Slowly", "Fade", "None").map { it to it }, o.move, true) { model.set { copy(move = it) } } } }
        item { SectionTitle("Your photos"); YiuCard { LinkRow("Save albums to a computer or card", symbol = Symbols.Out) { stage.go("export") }; if (model.others.isNotEmpty() && android.os.Build.VERSION.SDK_INT < 30) LinkRow("Change photos on the memory card", if (o.trees.isEmpty()) "Android asks once" else "Allowed", symbol = Symbols.Card) { stage.outside.card() }; LinkRow("Always open photos with Gallery", "Choose it once, then Always", last = true) { stage.outside.setAsUsual() } } }
        item { Small("Gallery has no internet permission. Your photos never leave the phone unless you send them.", Modifier.padding(top = 16.dp)); Small("Names of places: GeoNames, CC BY 4.0. Finding faces and things: models of the OpenCV Zoo.", Modifier.padding(top = 10.dp)) }
    }
    Sheets(if (ask) true else null, { ask = false }) { SheetTitle("Forget all faces?"); Label("The groups, the names you gave and the links to contacts are deleted. Your photos and contacts stay.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 16.dp)); WideButton("Turn it off and forget them", Modifier.fillMaxWidth()) { ask = false; model.people(false) } }
}
@Composable private fun ShownScreen() { val stage = LocalStage.current; val model = stage.model; Page(bottom = 40.dp) { item { BackLink("Settings", stage.back); ScreenTitle("Albums you see"); Small("Photos of the others do not show up anywhere in Gallery. They stay on the phone.", Modifier.padding(bottom = 12.dp)) }; item { YiuCard { model.allAlbums.forEachIndexed { i, album -> SwitchRow(album.name, "${count(album.photos.size)}, ${album.key.removePrefix(model.main).removePrefix("/").ifEmpty { "This phone" }}", album.key !in model.options.hidden, i == model.allAlbums.lastIndex) { on -> model.set { copy(hidden = if (on) hidden - album.key else hidden + album.key) } } } } } } }
@Composable
private fun ExportScreen() {
    val stage = LocalStage.current; val model = stage.model; var picked by rememberSaveable { mutableStateOf(emptyList<String>()) }; var ask by rememberSaveable { mutableStateOf(false) }; val size = model.allAlbums.filter { it.key in picked }.flatMap { it.photos }.sumOf { it.size }
    Box(Modifier.fillMaxSize()) { Page(bottom = 130.dp) { item { BackLink("Settings", stage.back); ScreenTitle("Save albums"); Small("Choose albums. They are copied, nothing is deleted here.", Modifier.padding(bottom = 12.dp)) }; item { YiuCard { model.allAlbums.forEachIndexed { i, album -> PickRow(album.name, album.key in picked, i == model.allAlbums.lastIndex, "${count(album.photos.size)}, ${megabytes(album.photos.sumOf { it.size })}") { picked = if (album.key in picked) picked - album.key else picked + album.key } } } } }
        if (picked.isNotEmpty()) Below(120.dp) { WideButton("Save ${megabytes(size)}", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 28.dp).fillMaxWidth()) { ask = true } } }
    Sheets(if (ask) true else null, { ask = false }) { SheetTitle("Where to?"); for (place in model.others) MenuRow(if ("USB" in place.name) Symbols.Usb else Symbols.Card, place.name, second = if (place.size > 0) "${megabytes(place.free)} free" else "") { ask = false; model.export(picked, place.root); picked = emptyList() }; MenuRow(Symbols.Zip, "For a computer", last = true, second = "One ZIP archive in Downloads. Copy it with the cable") { ask = false; model.export(picked, null); picked = emptyList() } }
}
