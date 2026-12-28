package org.yiuos.music

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.yiuos.shared.*
import kotlin.math.roundToInt

/** What only the phone can do. */
interface Outside {
    val allowed: Boolean; fun allow(); fun tell(text: String); fun share(song: Song); fun ringtone(song: Song); fun picture(done: (String?) -> Unit); fun saveLists(); fun bringLists(); fun bringWords()
}
class Stage(val model: MusicModel, val outside: Outside, val go: (String) -> Unit, val back: () -> Unit, val sheet: (Asked?) -> Unit)
val LocalStage = staticCompositionLocalOf<Stage> { error("no stage") }
/** What a card from the bottom is about. */
sealed interface Asked { data object Sleep : Asked; data class More(val song: Song, val list: String? = null) : Asked; data class Into(val songs: List<Song>) : Asked; data class NewList(val songs: List<Song>, val open: Boolean) : Asked; data object KeepQueue : Asked; data class Named(val song: Song) : Asked; data class AlbumNamed(val key: String) : Asked; data class Ring(val songs: List<Song>) : Asked; data class OfList(val name: String) : Asked; data class Rename(val name: String) : Asked; data class OfAlbum(val key: String) : Asked }

private val tabs = listOf(Tab("Songs", Symbols.Tune), Tab("Albums", Symbols.Disc), Tab("Lists", Symbols.List), Tab("Search", Symbols.Search)); private val keys = tabs.map { it.name.lowercase() }
private val top = setOf("player"); private val noMini = setOf("player", "next", "sound", "settings", "folders", "fill")

@Composable
fun MusicScreens(model: MusicModel, outside: Outside, open: MutableState<String?> = remember { mutableStateOf(null) }) {
    var way by rememberSaveable { mutableStateOf(listOf("songs")) }; var forward by remember { mutableStateOf(true) }; var asked by remember { mutableStateOf<Asked?>(null) }; val covered = remember { mutableStateOf(false) }
    fun back() { if (way.size > 1) { forward = false; way = way.dropLast(1) } else if (way[0] != "songs") { forward = false; way = listOf("songs") } }
    val kept = rememberPlaces(way); val stage = remember(model, outside) { Stage(model, outside, { forward = true; way = way - it + it }, ::back) { asked = it } }
    LaunchedEffect(open.value) { val to = open.value ?: return@LaunchedEffect; open.value = null; if (to != "player" || model.now != null) stage.go(to) }
    LaunchedEffect(model.say) { model.say?.let { outside.tell(it); model.say = null } }
    LaunchedEffect(outside.allowed) { if (outside.allowed && !model.ready) model.load() }
    LaunchedEffect(model.now == null) { if (model.now == null && way.any { it in setOf("player", "next") }) way = way.filter { it !in setOf("player", "next") } }
    CompositionLocalProvider(LocalStage provides stage, LocalCovered provides covered) {
        Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
            BackHandler(way.size > 1 || way[0] != "songs") { back() }
            if (!outside.allowed && way.last() != "player") Welcome() else {
                AnimatedContent(way.last(), Modifier.fillMaxSize(), transitionSpec = {
                    val up = initialState !in top && targetState in top; val down = initialState in top && targetState !in top && !forward
                    (if (up) slideInVertically(tween(Motion.SCREEN, easing = Motion.settle)) { it } togetherWith fadeOut(tween(Motion.SCREEN)) else if (down) fadeIn(tween(Motion.QUICK)) togetherWith slideOutVertically(tween(Motion.SCREEN, easing = Motion.settle)) { it } else if (initialState in keys && targetState in keys) Motion.tabIn togetherWith Motion.tabOut else Motion.screenIn(forward) togetherWith Motion.screenOut(forward)).apply { targetContentZIndex = if (down) -1f else 0f } using null
                }, label = "screen") { place ->
                    Box(Modifier.fillMaxSize().background(Yiu.colors.background).onlyWhile { way.last() == place }) { kept.SaveableStateProvider(place) {
                        val rest = place.substringAfter(' ', "")
                        when (place.substringBefore(' ')) { "songs" -> SongsScreen(); "albums" -> AlbumsScreen(); "lists" -> ListsScreen(); "search" -> SearchScreen(); "album" -> AlbumScreen(rest); "artist" -> GroupScreen(rest, model.artists, "Artist"); "folder" -> GroupScreen(rest, model.folders, "Folder"); "own" -> OwnScreen(rest); "list" -> ListScreen(rest); "fill" -> FillScreen(rest); "player" -> PlayerScreen(); "next" -> NextScreen(); "sound" -> SoundScreen(); "settings" -> SettingsScreen(); "folders" -> FoldersScreen() }
                    } }
                }
                val tabbed = way.last() in keys; val here = way.last().substringBefore(' ')
                if (here !in noMini && model.now != null) Mini(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (tabbed) 82.dp else 12.dp))
                if (tabbed) FloatingTabs(tabs, tabs[keys.indexOf(way.last())].name, Modifier.align(Alignment.BottomCenter)) { name -> forward = true; way = listOf(name.lowercase()) }
                UndoBar(model.undo?.first, model::undoIt, 176.dp, model::forgetUndo)
            }
            Sheets(asked, { asked = null }) { SheetFor(it) }
        }
    }
}

// Parts
@Composable internal fun Cover(song: Song?, size: Dp?, modifier: Modifier = Modifier, round: Dp = 17.dp) {
    val stage = LocalStage.current; val big = size == null || size > 130.dp; val picture by produceState<ImageBitmap?>(null, song?.key, song?.picture) { value = null; value = song?.let { stage.model.shelf.cover(it, big) } }; val shape = RoundedCornerShape(round); val now = picture
    Box((if (size == null) modifier else modifier.size(size)).clip(shape).background(Yiu.colors.control), Alignment.Center) { if (now != null) Image(now, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop) else Symbol(Symbols.Tune, if (size == null || size > 130.dp) 64.dp else 22.dp, Yiu.colors.muted) }
}
@Composable internal fun RowScope.Names(name: String, second: String, on: Boolean = false) = Column(Modifier.weight(1f)) { Label(name, Yiu.row, if (on) Yiu.colors.accentInk else Yiu.colors.ink, lines = 1); if (second.isNotEmpty()) Label(second, Yiu.second, Yiu.colors.muted, lines = 1) }

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun SongRow(song: Song, number: Int = 0, last: Boolean = false, list: String? = null, lined: Boolean = false, onClick: () -> Unit) {
    val stage = LocalStage.current; val now = stage.model.now?.key == song.key
    Row(Modifier.fillMaxWidth().combinedClickable(role = Role.Button, onLongClickLabel = "More", onLongClick = { stage.sheet(Asked.More(song, list)) }) { if (now) stage.go("player") else onClick() }.semantics { selected = now }.padding(horizontal = 16.dp).then(if (lined) Modifier.rowLine(last) else Modifier).heightIn(min = if (number > 0) 56.dp else 62.dp).padding(vertical = 5.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        if (number > 0) Box(Modifier.widthIn(min = 22.dp), Alignment.Center) { Label("$number", Yiu.text(15, 20), Yiu.colors.muted, lines = 1) } else Cover(song, 48.dp)
        Names(song.name, if (number > 0) "" else song.artist, now); Label(clock(song.ms), digits(14, 19), Yiu.colors.muted)
    }
}
internal fun LazyListScope.songs(all: List<Song>, from: String, stage: Stage, numbers: Boolean = false, list: String? = null) = itemsIndexed(all, { _, s -> s.key }, { _, _ -> 1 }) { i, s -> Box(Modifier.inCard(i == 0, i == all.lastIndex).padding(top = if (i == 0) 5.dp else 0.dp, bottom = if (i == all.lastIndex) 5.dp else 0.dp)) { SongRow(s, if (numbers) i + 1 else 0, i == all.lastIndex, list, numbers) { stage.model.play(all, i, from) } } }
@Composable internal fun PlayButtons(all: List<Song>, from: String, first: String) { val model = LocalStage.current.model; Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for ((symbol, name, act) in listOf(Triple(Symbols.Play, first, { model.play(all, 0, from) }), Triple(Symbols.Shuffle, "Shuffle", { model.mixAll(all, from) }))) { val main = name == first; val ink = if (main) Color.White else Yiu.colors.ink
    Row(Modifier.weight(1f).heightIn(min = 52.dp).tapped(CircleShape, if (main) Yiu.colors.accent else Yiu.colors.control, onClick = act).padding(horizontal = 12.dp), Arrangement.Center, Alignment.CenterVertically) { Symbol(symbol, 20.dp, ink); Spacer(Modifier.width(8.dp)); Label(name, Yiu.row, ink, lines = 1) } } } }
@Composable private fun Mini(modifier: Modifier) { val stage = LocalStage.current; val model = stage.model; val song = model.now ?: return
    Row(modifier.padding(horizontal = 16.dp).fillMaxWidth().shadow(6.dp, RoundedCornerShape(26.dp)).tapped(RoundedCornerShape(26.dp), Yiu.colors.control) { stage.go("player") }.padding(7.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Cover(song, 48.dp, round = 19.dp); Names(song.name, song.artist); Plain(if (model.on) Symbols.Pause else Symbols.Play, if (model.on) "Pause" else "Play") { model.flip() }; Plain(Symbols.Next, "Next song") { model.next() } } }
@Composable internal fun Plain(symbol: Symbols, name: String, size: Dp = 48.dp, big: Dp = 24.dp, color: Color = Yiu.colors.ink, onClick: () -> Unit) = Box(Modifier.size(size).tapped(CircleShape, Color.Transparent, onClick = onClick).semantics { contentDescription = name }, Alignment.Center) { Symbol(symbol, big, color) }
private val room = 190.dp

@Composable private fun BoxScope.Welcome() = Column(Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) { val stage = LocalStage.current
    Box(Modifier.size(84.dp).clip(RoundedCornerShape(28.dp)).background(Yiu.colors.accent), Alignment.Center) { Symbol(Symbols.Tune, 42.dp, Color.White) }; Label("Your songs", Yiu.text(30, 36, 600), modifier = Modifier.padding(top = 18.dp).semantics { heading() })
    Label("To find the songs on this phone, Android asks you once if Music may read them. Music has no internet permission, so nothing can leave the phone.", color = Yiu.colors.muted, modifier = Modifier.padding(top = 8.dp, bottom = 22.dp), align = TextAlign.Center); WideButton("Allow", Modifier.fillMaxWidth()) { stage.outside.allow() } }

// The four parts
@Composable private fun SongsScreen() { val stage = LocalStage.current; val model = stage.model; val all = model.songs
    Page(bottom = room) {
        item { ScreenTitle("Songs") { val nap = model.nap; RoundButton(Symbols.Stopwatch, if (nap == null) "Sleep timer" else "Sleep timer, ${nap.left(model.clock())}", if (nap == null) Yiu.colors.control else Yiu.colors.accent, if (nap == null) Yiu.colors.ink else Color.White) { stage.sheet(Asked.Sleep) }; Spacer(Modifier.width(8.dp)); RoundButton(Symbols.Settings, "Settings") { stage.go("settings") } } }
        if (all.isEmpty()) { if (model.ready) item { Nothing("No songs yet. Copy music to this phone, for example to the Music folder, and it appears here.") } } else {
            item { PlayButtons(all, "Songs", "Play all") }
            item { Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(8.dp)) { for (order in Order.entries) { val on = model.options.order == order; Box(Modifier.weight(1f).heightIn(min = 48.dp).tapped(CircleShape, if (on) Yiu.colors.accent else Yiu.colors.control, Role.Tab) { model.set { it.copy(order = order) } }.semantics { selected = on }, Alignment.Center) { Label(order.name, Yiu.button, if (on) Color.White else Yiu.colors.ink, lines = 1) } } } }
            songs(all, "Songs", stage); item { Small("${count(all.size)} on this phone. Hold one for more.", Modifier.padding(vertical = 14.dp)) }
        }
    } }
@Composable private fun AlbumsScreen() { val stage = LocalStage.current; val all = stage.model.albums
    LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = room + 40.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { ScreenTitle("Albums") }; if (all.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Nothing("No albums yet") }
        items(all, { it.key }) { album -> Column(Modifier.tapped(RoundedCornerShape(26.dp), Color.Transparent) { stage.go("album ${album.key}") }) { Cover(album.songs[0], null, Modifier.fillMaxWidth().aspectRatio(1f), 26.dp); Label(album.name, Yiu.row, modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp), lines = 1); Label(listOfNotNull(album.artist, album.year.takeIf { it > 0 }?.toString()).joinToString(), Yiu.second, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 8.dp), 1) } }
    } }
@Composable private fun Leads(symbol: Symbols?, color: Color, cover: Song?, name: String, second: String, last: Boolean, round: Dp = 17.dp, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().rowLine(last).tapped(RoundedCornerShape(16.dp), Color.Transparent, onClick = onClick).heightIn(min = 66.dp).padding(vertical = 5.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { if (symbol != null) Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(color), Alignment.Center) { Symbol(symbol, 24.dp, Color.White) } else Cover(cover, 48.dp, round = round); Names(name, second); Symbol(Symbols.Forward, 18.dp, Yiu.colors.muted) }
@Composable private fun ListsScreen() { val stage = LocalStage.current; val model = stage.model
    Page(bottom = room) {
        item { ScreenTitle("Lists") { RoundButton(Symbols.Plus, "New list") { stage.sheet(Asked.NewList(emptyList(), true)) } } }; item { SectionTitle("By themselves") }
        item { YiuCard { Leads(Symbols.Heart, Color(0xFFC23B74), null, "Favourites", count(model.favourites.size), false) { stage.go("own Favourites") }; Leads(Symbols.Clock, Color(0xFF2A7FC0), null, "Just played", count(model.lately.size), false) { stage.go("own Just played") }; Leads(Symbols.Up, Color(0xFF2C7A52), null, "Played most", count(model.most.size), false) { stage.go("own Played most") }; Leads(Symbols.Plus, Color(0xFF7B5CC9), null, "New on this phone", count(model.fresh.size), true) { stage.go("own New on this phone") } } }
        if (model.book.lists.isNotEmpty()) { item { SectionTitle("Yours") }; item { YiuCard { val all = model.book.lists; for ((i, list) in all.withIndex()) { val songs = model.inList(list.name); Leads(null, Color.Transparent, songs.firstOrNull(), list.name, if (songs.isEmpty()) "No songs yet" else "${count(songs.size)}, ${long(songs.sumOf { it.ms })}", i == all.lastIndex) { stage.go("list ${list.name}") } } } } }
        item { Spacer(Modifier.height(10.dp)); YiuCard { MenuRow(Symbols.Out, "Save lists to a file") { stage.outside.saveLists() }; MenuRow(Symbols.Save, "Bring lists in", true, second = "M3U files from other players") { stage.outside.bringLists() } } }
    } }
@Composable private fun SearchScreen() { val stage = LocalStage.current; val model = stage.model; var typed by rememberSaveable { mutableStateOf("") }; LaunchedEffect(typed.isNotEmpty()) { if (typed.isNotEmpty()) model.gather() }; val hits = remember(typed, model.songs, model.gathered) { model.find(typed) }; val words = remember(typed, hits) { val t = plain(typed); hits.filter { t !in plain("${it.name} ${it.artist} ${it.album}") }.map { it.key }.toSet() }
    Page(bottom = room) {
        item { ScreenTitle("Search") }; item { SearchField(typed, "Song, artist, album or words", { typed = it }); Spacer(Modifier.height(10.dp)) }
        if (typed.isNotBlank()) { if (hits.isEmpty()) item { Nothing("Nothing with these letters") } else { songs(hits, "Search", stage); item { Small(count(hits.size), Modifier.padding(vertical = 14.dp)) } } } else {
            if (model.artists.isNotEmpty()) { item { SectionTitle("Artists") }; val all = model.artists; itemsIndexed(all, { _, g -> "a${g.name}" }) { i, g -> Box(Modifier.inCard(i == 0, i == all.lastIndex).padding(horizontal = 16.dp)) { Leads(null, Color.Transparent, g.songs[0], g.name, count(g.songs.size), i == all.lastIndex, 24.dp) { stage.go("artist ${g.name}") } } } }
            if (model.folders.isNotEmpty()) { item { SectionTitle("Folders") }; item { YiuCard { val all = model.folders; for ((i, g) in all.withIndex()) LinkRow(g.name, count(g.songs.size), symbol = Symbols.Folder, last = i == all.lastIndex) { stage.go("folder ${g.name}") } } } }
        }
    } }

// Songs that belong together
@Composable private fun Head(cover: Song?, name: String, second: String, third: String) = Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Cover(cover, 124.dp, round = 28.dp); Column(Modifier.weight(1f)) { Label(name, Yiu.text(25, 30, 600), modifier = Modifier.semantics { heading() }, lines = 3); if (second.isNotEmpty()) Label(second, Yiu.text(16, 22), Yiu.colors.muted, lines = 2); Label(third, Yiu.second, Yiu.colors.muted) } }
@Composable private fun Top(from: String, more: (() -> Unit)? = null) = Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { val stage = LocalStage.current; BackLink(from, stage.back); if (more != null) RoundButton(Symbols.More, "More", onClick = more) }
@Composable private fun AlbumScreen(key: String) { val stage = LocalStage.current; val model = stage.model; val found = model.albums.firstOrNull { it.key == key }; if (found == null) { Page { item { Top("Albums") }; item { Nothing("This album is not here any more") } }; return }
    Page(bottom = 100.dp) {
        item { Top("Albums") { stage.sheet(Asked.OfAlbum(found.key)) } }; item { Head(found.songs[0], found.name, found.artist, listOfNotNull(found.year.takeIf { it > 0 }?.toString(), long(found.ms)).joinToString()) }
        item { PlayButtons(found.songs, found.name, "Play"); Spacer(Modifier.height(12.dp)) }; songs(found.songs, found.name, stage, true)
        item { SectionTitle("With this album") }; item { YiuCard { MenuRow(Symbols.Plus, "Add to a list") { stage.sheet(Asked.Into(found.songs)) }; MenuRow(Symbols.Edit, "Change the names and picture") { stage.sheet(Asked.AlbumNamed(found.key)) }; MenuRow(Symbols.Bell, "Use a song as ringtone", true) { stage.sheet(Asked.Ring(found.songs)) } } }
    } }
@Composable private fun GroupScreen(name: String, all: List<Group>, kind: String) { val stage = LocalStage.current; val songs = all.firstOrNull { it.name == name }?.songs.orEmpty()
    Page(bottom = 100.dp) { item { Top("Search") }; item { Head(songs.firstOrNull(), name, kind, if (songs.isEmpty()) "No songs" else "${count(songs.size)}, ${long(songs.sumOf { it.ms })}") }; if (songs.isNotEmpty()) { item { PlayButtons(songs, name, "Play"); Spacer(Modifier.height(12.dp)) }; songs(songs, name, stage) } } }
@Composable private fun OwnScreen(name: String) { val stage = LocalStage.current; val model = stage.model; val songs = when (name) { "Favourites" -> model.favourites; "Just played" -> model.lately; "Played most" -> model.most; else -> model.fresh }
    Page(bottom = 100.dp) { item { Top("Lists") }; item { Head(songs.firstOrNull(), name, "", if (songs.isEmpty()) "No songs" else "${count(songs.size)}, ${long(songs.sumOf { it.ms })}") }; if (songs.isEmpty()) item { Nothing(if (name == "Favourites") "Tap the heart of a song and it is here" else "The songs that you hear come here") } else { item { PlayButtons(songs, name, "Play"); Spacer(Modifier.height(12.dp)) }; songs(songs, name, stage) } } }
@Composable private fun ListScreen(name: String) { val stage = LocalStage.current; val model = stage.model; val songs = model.inList(name); val hold = remember(name) { Held() }
    Page(bottom = 100.dp) {
        item { Top("Lists") { stage.sheet(Asked.OfList(name)) } }; item { Head(songs.firstOrNull(), name, "", if (songs.isEmpty()) "No songs yet" else "${count(songs.size)}, ${long(songs.sumOf { it.ms })}") }
        if (songs.isEmpty()) item { Nothing("Nothing here yet") } else { item { PlayButtons(songs, name, "Play"); Spacer(Modifier.height(12.dp)) }; movable(songs, hold, { from, to -> model.moveIn(name, from, to) }, { model.play(songs, it, name) }, null, { model.takeFrom(name, songs[it]) }) }
        item { Spacer(Modifier.height(12.dp)); WideButton("Add songs", Modifier.fillMaxWidth(), main = songs.isEmpty()) { stage.go("fill $name") }; if (songs.size > 1) Small("Hold a song and move it.", Modifier.padding(vertical = 14.dp)) }
    } }
@Composable private fun FillScreen(name: String) { val stage = LocalStage.current; val model = stage.model; var typed by rememberSaveable { mutableStateOf("") }; var picked by rememberSaveable { mutableStateOf(listOf<String>()) }; val there = remember(name) { model.inList(name).map { it.key }.toSet() }; val all = (if (typed.isBlank()) model.songs else model.find(typed)).filter { it.key !in there }
    Box(Modifier.fillMaxSize()) { Page(bottom = 90.dp) { item { Top(name) }; item { ScreenTitle("Add songs") }; item { SearchField(typed, "Song, artist or album", { typed = it }); Spacer(Modifier.height(10.dp)) }; if (all.isEmpty()) item { Nothing("No other songs") }
        itemsIndexed(all, { _, s -> s.key }) { i, s -> val on = s.key in picked; Row(Modifier.inCard(i == 0, i == all.lastIndex).fillMaxWidth().tapped(RoundedCornerShape(0.dp), Color.Transparent, Role.Checkbox) { picked = if (on) picked - s.key else picked + s.key }.semantics { selected = on }.padding(horizontal = 16.dp).heightIn(min = 62.dp).padding(vertical = 5.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Cover(s, 48.dp); Names(s.name, s.artist); TickBox(on) } } }
        if (picked.isNotEmpty()) Below(110.dp) { WideButton("Add ${count(picked.size)}", Modifier.padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth()) { val by = model.songs.associateBy { it.key }; model.addTo(name, picked.mapNotNull(by::get)); stage.back() } } } }

/** A song that is held and moved. The others make room; the list changes when it is let go. */
internal class Held { var from by mutableIntStateOf(-1); var by by mutableFloatStateOf(0f); fun to(high: Float, last: Int) = (from + (by / high).roundToInt()).coerceIn(0, last) }
private val HIGH = 62.dp
internal fun LazyListScope.movable(all: List<Song>, held: Held, move: (Int, Int) -> Unit, tap: (Int) -> Unit, sooner: ((Int) -> Unit)?, out: (Int) -> Unit) = itemsIndexed(all, { _, s -> s.key }) { i, s ->
    val place by rememberUpdatedState(i); val last by rememberUpdatedState(all.lastIndex); val moving by rememberUpdatedState(move)
    Row(Modifier.graphicsLayer { val high = size.height; val f = held.from; if (f < 0) return@graphicsLayer; val t = held.to(high, last); translationY = if (place == f) held.by else if (place in (f + 1)..t) -high else if (place in t until f) high else 0f; if (place == f) { scaleX = 1.02f; scaleY = 1.02f; alpha = .92f } }.inCard(i == 0, i == all.lastIndex).fillMaxWidth()
        .pointerInput(s.key) { detectDragGesturesAfterLongPress({ held.by = 0f; held.from = place }, { val f = held.from; val t = held.to(size.height.toFloat(), last); held.from = -1; if (f >= 0 && t != f) moving(f, t) }, { held.from = -1 }) { change, by -> change.consume(); held.by += by.y } }
        .tapped(RoundedCornerShape(0.dp), Color.Transparent) { tap(place) }.heightIn(min = HIGH).padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Cover(s, 48.dp); Names(s.name, s.artist, false); Row { if (sooner != null) Plain(Symbols.Up, "Sooner: ${s.name}", 44.dp, 20.dp) { sooner(place) }; Plain(Symbols.Close, "Take out: ${s.name}", 44.dp, 20.dp) { out(place) } }
    }
}
