package org.yiuos.music

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.yiuos.shared.*

@Composable internal fun PlayerScreen() { val stage = LocalStage.current; val model = stage.model; val song = model.now ?: return; val words = model.options.words
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) { val low = maxHeight < 680.dp
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = 520.dp).fillMaxSize().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().height(56.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Plain(Symbols.Expand, "Close the player") { stage.back() }; Label("From ${model.from.ifEmpty { "Songs" }}", Yiu.text(15, 20, 600), Yiu.colors.muted, Modifier.weight(1f), 1, align = TextAlign.Center); Plain(Symbols.More, "More") { stage.sheet(Asked.More(song)) } }
            Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = if (low) 4.dp else 10.dp), Alignment.Center) {
                if (words) WordsView(song) else BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) { val side = minOf(maxWidth - 16.dp, maxHeight); AnimatedContent(song, transitionSpec = { fadeIn(tween(Motion.SCREEN)) togetherWith fadeOut(tween(Motion.SCREEN)) using null }, contentKey = { it.key }, label = "cover") { Box(Modifier.size(side), Alignment.Center) { Box(Modifier.shadow(10.dp, RoundedCornerShape(44.dp))) { Cover(it, side, round = 44.dp) } } } }
            }
            Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Label(song.name, Yiu.text(if (low) 24 else 26, 32, 600), modifier = Modifier.semantics { heading() }, lines = 1); Label(song.artist, Yiu.text(16, 22), Yiu.colors.muted, lines = 1) }; Plain(if (model.liked) Symbols.HeartOn else Symbols.Heart, "Favourite", big = 26.dp, color = if (model.liked) Yiu.colors.accentInk else Yiu.colors.ink) { model.like(song) } }
            Place(song)
            Row(Modifier.fillMaxWidth().padding(vertical = if (low) 2.dp else 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Plain(Symbols.Shuffle, "Shuffle", 52.dp, color = if (model.mixed) Yiu.colors.accentInk else Yiu.colors.ink) { model.mix() }; Plain(Symbols.Prev, "Song before", 56.dp, 30.dp) { model.before() }
                Box(Modifier.size(78.dp).tapped(CircleShape, Yiu.colors.accent) { model.flip() }.semantics { contentDescription = if (model.on) "Pause" else "Play" }, Alignment.Center) { Symbol(if (model.on) Symbols.Pause else Symbols.Play, 32.dp, Color.White) }
                Plain(Symbols.Next, "Next song", 56.dp, 30.dp) { model.next() }; Box { val how = model.options.repeat; Plain(Symbols.Repeat, when (how) { Repeat.Off -> "Repeat off"; Repeat.All -> "Repeat all"; Repeat.One -> "Repeat this song" }, 52.dp, color = if (how == Repeat.Off) Yiu.colors.ink else Yiu.colors.accentInk) { model.repeat() }; if (how == Repeat.One) Label("1", Yiu.text(12, 14, 700).capped(1f), Yiu.colors.accentInk, Modifier.align(Alignment.TopEnd).padding(6.dp)) }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp, top = if (low) 6.dp else 20.dp)) { val nap = model.nap
                Under("Words", Symbols.Note, on = words) { model.set { it.copy(words = !it.words) } }; Under("Speed", null, "${"%.2f".format(java.util.Locale.ROOT, model.options.speed).trimEnd('0').trimEnd('.')}×", model.options.speed != 1f) { model.faster() }; Under("Sound", Symbols.Dial, on = model.options.sound != Sound.Flat) { stage.go("sound") }; Under("Sleep", Symbols.Stopwatch, nap?.left(model.clock()).orEmpty(), nap != null) { stage.sheet(Asked.Sleep) }; Under("Next up", Symbols.List) { stage.go("next") }
            }
        } } }
@Composable private fun RowScope.Under(name: String, symbol: Symbols?, text: String = "", on: Boolean = false, onClick: () -> Unit) { val color = if (on) Yiu.colors.accentInk else Yiu.colors.ink
    Column(Modifier.weight(1f).heightIn(min = 54.dp).tapped(RoundedCornerShape(20.dp), Color.Transparent, onClick = onClick), Arrangement.Center, Alignment.CenterHorizontally) { Box(Modifier.height(26.dp), Alignment.Center) { if (symbol != null) Symbol(symbol, 23.dp, color) else Label(text, Yiu.text(16, 22, 700).capped(1f), color, lines = 1) }; Label(if (symbol != null && text.isNotEmpty()) text else name, Yiu.text(13, 18, 500).capped(1.1f), color, lines = 1, align = TextAlign.Center) } }
@Composable private fun Place(song: Song) { val model = LocalStage.current.model; var wanted by remember(song.key) { mutableStateOf<Int?>(null) }; LaunchedEffect(wanted) { val to = wanted ?: return@LaunchedEffect; delay(120); model.seek(to * 1000L); wanted = null }; val end = (song.ms / 1000).toInt().coerceAtLeast(1); val at = (wanted ?: (model.at / 1000).toInt()).coerceIn(0, end)
    Slider(at, 0..end, "Place in the song", Modifier.padding(horizontal = 0.dp), said = "${clock(at * 1000L)} of ${clock(song.ms)}") { wanted = it }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Label(clock(at * 1000L), digits(14, 19), Yiu.colors.muted); if (model.longSong) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { val s = model.options.jump; for ((text, told, way) in listOf(Triple("−$s s", "$s seconds back", -1), Triple("+$s s", "$s seconds on", 1))) Box(Modifier.heightIn(min = 44.dp).widthIn(min = 76.dp).tapped(CircleShape, Yiu.colors.control) { model.jump(way) }.semantics { contentDescription = told }, Alignment.Center) { Label(text, Yiu.button, lines = 1) } }; Label("-${clock((end - at) * 1000L)}", digits(14, 19), Yiu.colors.muted) } }

@Composable private fun WordsView(song: Song) { val stage = LocalStage.current; val model = stage.model; val words = model.words ?: return Box(Modifier.fillMaxSize()) {}
    if (words.isEmpty()) return Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) { Label("No words in this song", Yiu.heading, align = TextAlign.Center); Label("Music shows the words that are inside a song, or in a .lrc file with the same name beside it.", color = Yiu.colors.muted, align = TextAlign.Center); PillButton("Take them from a file") { stage.outside.bringWords() } }
    val timed = Words.timed(words); val state = rememberLazyListState(); LaunchedEffect(model.line) { if (model.line >= 0 && !state.isScrollInProgress) state.animateScrollToItem((model.line - 1).coerceAtLeast(0)) }
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 80.dp)) { itemsIndexed(words) { i, line -> val on = i == model.line || !timed; Label(line.text.ifEmpty { "♪" }, Yiu.text(22, 28, if (i == model.line) 700 else 500), if (on) Yiu.colors.ink else Yiu.colors.muted, (if (timed) Modifier.fillMaxWidth().tapped(RoundedCornerShape(14.dp), Color.Transparent) { model.seek(line.at) } else Modifier.fillMaxWidth()).padding(horizontal = 8.dp, vertical = if (timed) 9.dp else 4.dp)) } } }

@Composable internal fun NextScreen() { val stage = LocalStage.current; val model = stage.model; val now = model.now ?: return; val after = model.after; val held = remember { Held() }
    Box(Modifier.fillMaxSize()) { Page(bottom = 80.dp) {
        item { BackLink("Player", stage.back); ScreenTitle("Next up") }; item { SectionTitle("Playing now") }; item { YiuCard { Row(Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(vertical = 5.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Cover(now, 48.dp); Names(now.name, now.artist); Symbol(Symbols.Volume, 22.dp, Yiu.colors.accentInk) } } }
        if (after.isEmpty()) item { Nothing("Nothing comes after this song") } else { item { SectionTitle("After this") }; movable(after, held, model::moveAfter, { model.goTo(it) }, { model.sooner(it) }, { model.takeOut(it) }); item { Small("Hold a song and move it, or tap the arrow to play it sooner.", Modifier.padding(vertical = 14.dp)) } }
    }; Below(110.dp) { WideButton("Save as a list", Modifier.padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth(), main = false) { stage.sheet(Asked.KeepQueue) } } } }

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun SoundScreen() { val stage = LocalStage.current; val model = stage.model; val o = model.options
    Page(bottom = 40.dp) { item { BackLink("Player", stage.back); ScreenTitle("Sound") }
        item { FlowRow(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { for (set in Sound.entries) Chip(set.name, o.sound == set, Yiu.colors.control) { model.sound(set) }; if (o.sound == null) Chip("Yours", true) {} } }
        item { YiuCard { for ((i, name) in Sound.NAMES.withIndex()) Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) { Label(name, Yiu.row, modifier = Modifier.width(76.dp), lines = 1); val v = o.bands[i]; Slider(v, -10..10, name, Modifier.weight(1f)) { model.band(i, it) }; Label(if (v > 0) "+$v" else "$v", digits(15, 20), Yiu.colors.muted, Modifier.width(36.dp), align = TextAlign.End) } } }
        item { Spacer(Modifier.height(12.dp)); YiuCard { SwitchRow("Same loudness for every song", "No sudden loud ones", o.same) { on -> model.set { it.copy(same = on) } }; SwitchRow("Skip silence", "At the start and end", o.noSilence) { on -> model.set { it.copy(noSilence = on) } }; SwitchRow("Fade between songs", "4 seconds", o.fade) { on -> model.set { it.copy(fade = on) } }; SwitchRow("One sound for both ears", "For one earphone", o.mono, true) { on -> model.set { it.copy(mono = on) } } } }
    } }

@Composable internal fun SettingsScreen() { val stage = LocalStage.current; val model = stage.model; val o = model.options
    Page(bottom = 40.dp) { item { BackLink("Songs", stage.back); ScreenTitle("Settings") }; item { SectionTitle("Playing") }
        item { YiuCard { SwitchRow("Pause when earphones come out", "", o.stopOut) { on -> model.set { it.copy(stopOut = on) } }; SwitchRow("Go on when earphones go in", "If they stopped it when they came out", o.goIn) { on -> model.set { it.copy(goIn = on) } }; SwitchRow("Remember the place in long songs", "Over 15 minutes, like audio books", o.remember) { on -> model.set { it.copy(remember = on) } }; Choices("Skip in long songs", "", listOf("10 s" to 10, "15 s" to 15, "30 s" to 30), o.jump, true) { v -> model.set { it.copy(jump = v) } } } }
        item { SectionTitle("Earphone button") }; item { YiuCard { Choices("Press twice", "", listOf(Press.Next, Press.Favourite).map { it.told to it }, o.twice) { v -> model.set { it.copy(twice = v) } }; Choices("Press three times", "", listOf(Press.Before, Press.Shuffle).map { it.told to it }, o.thrice, true) { v -> model.set { it.copy(thrice = v) } } } }
        item { SectionTitle("Your music") }; item { YiuCard { LinkRow("Folders to look in", end = "${model.allFolders.count { it.name !in o.without }}", symbol = Symbols.Folder) { stage.go("folders") }; SwitchRow("Leave out short sounds", "Under 30 seconds", o.noShort) { on -> model.set { it.copy(noShort = on) } }; FactRow(Symbols.Note, "Words of songs", "Read from the song, or a .lrc file beside it", true) } }
        item { Small("Music has no internet permission. It plays the songs on your phone.", Modifier.padding(vertical = 16.dp)) } } }
@Composable internal fun FoldersScreen() { val stage = LocalStage.current; val model = stage.model; val all = model.allFolders
    Page(bottom = 40.dp) { item { BackLink("Settings", stage.back); ScreenTitle("Folders") }; if (all.isEmpty()) item { Nothing("No songs yet") } else item { YiuCard { for ((i, g) in all.withIndex()) { val folder = g.songs[0].folder; SwitchRow(g.name, count(g.songs.size), folder !in model.options.without, i == all.lastIndex) { on -> model.set { it.copy(without = if (on) it.without - folder else it.without + folder) } } } } }; item { Small("Songs of folders that are off are not shown. They stay on the phone.", Modifier.padding(vertical = 14.dp)) } } }

// Cards from the bottom
@Composable internal fun ColumnScope.SheetFor(asked: Asked) { val stage = LocalStage.current; val model = stage.model; val close = { stage.sheet(null) }
    fun then(act: () -> Unit) { close(); act() }
    when (asked) {
        Asked.Sleep -> SleepSheet()
        is Asked.More -> { val song = asked.song; Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Cover(song, 56.dp); Column { Label(song.name, Yiu.heading, lines = 2, modifier = Modifier.semantics { heading() }); Label(song.artist, Yiu.second, Yiu.colors.muted, lines = 1) } }; val album = model.albums.firstOrNull { a -> a.songs.any { it.key == song.key } }; val playing = model.now?.key == song.key
            if (!playing) { MenuRow(Symbols.Next, "Play next") { then { model.playNext(listOf(song)) } }; MenuRow(Symbols.List, "Play at the end") { then { model.playLast(listOf(song)) } } }; MenuRow(Symbols.Plus, "Add to a list") { stage.sheet(Asked.Into(listOf(song))) }; MenuRow(Symbols.Heart, if (model.book.liked(song)) "Not a favourite any more" else "Make it a favourite") { then { model.like(song) } }
            if (album != null) MenuRow(Symbols.Disc, "Go to the album", second = album.name) { then { stage.go("album ${album.key}") } }; if (model.artists.any { it.name == song.artist }) MenuRow(Symbols.User, "Go to the artist", second = song.artist) { then { stage.go("artist ${song.artist}") } }
            if (song.id > 0) MenuRow(Symbols.Edit, "Change the names and picture") { stage.sheet(Asked.Named(song)) }; if (song.id > 0) MenuRow(Symbols.Bell, "Use as ringtone") { then { stage.outside.ringtone(song) } }; MenuRow(Symbols.Share, "Share", true) { then { stage.outside.share(song) } } }
        is Asked.Into -> { SheetTitle("Add to a list"); MenuRow(Symbols.Plus, "New list", model.book.lists.isEmpty()) { stage.sheet(Asked.NewList(asked.songs, false)) }; for ((i, l) in model.book.lists.withIndex()) MenuRow(Symbols.List, l.name, i == model.book.lists.lastIndex, second = count(l.songs.size)) { then { model.addTo(l.name, asked.songs) } } }
        is Asked.NewList -> NameSheet("New list", "", "Make the list") { val name = model.make(it, asked.songs); close(); if (asked.open) stage.go("list $name") else stage.outside.tell("${count(asked.songs.size)} added") }
        Asked.KeepQueue -> NameSheet("Save as a list", "", "Save") { val name = model.keepQueue(it); close(); stage.outside.tell("Saved as $name") }
        is Asked.Named -> NamesSheet(asked.song, null)
        is Asked.AlbumNamed -> model.albums.firstOrNull { it.key == asked.key }?.let { NamesSheet(it.songs[0], it) }
        is Asked.OfAlbum -> model.albums.firstOrNull { it.key == asked.key }?.let { a -> SheetTitle(a.name); MenuRow(Symbols.Next, "Play next") { then { model.playNext(a.songs) } }; MenuRow(Symbols.List, "Play at the end") { then { model.playLast(a.songs) } }; MenuRow(Symbols.Plus, "Add to a list") { stage.sheet(Asked.Into(a.songs)) }; MenuRow(Symbols.Edit, "Change the names and picture", true) { stage.sheet(Asked.AlbumNamed(a.key)) } }
        is Asked.Ring -> { SheetTitle("Use a song as ringtone"); for ((i, s) in asked.songs.withIndex()) MenuRow(Symbols.Bell, s.name, i == asked.songs.lastIndex) { then { stage.outside.ringtone(s) } } }
        is Asked.OfList -> { SheetTitle(asked.name); val songs = model.inList(asked.name); if (songs.isNotEmpty()) MenuRow(Symbols.List, "Play at the end") { then { model.playLast(songs) } }; MenuRow(Symbols.Edit, "Change the name") { stage.sheet(Asked.Rename(asked.name)) }; MenuRow(Symbols.Delete, "Delete the list", true, Yiu.colors.danger, "The songs stay on the phone") { then { stage.back(); model.dropList(asked.name) } } }
        is Asked.Rename -> NameSheet("Change the name", asked.name, "Save") { val name = model.rename(asked.name, it); close(); stage.back(); stage.go("list $name") }
    } }
@Composable private fun ColumnScope.NamesSheet(song: Song, album: Album?) { val stage = LocalStage.current; val model = stage.model; var name by rememberSaveable { mutableStateOf(song.name) }; var artist by rememberSaveable { mutableStateOf(album?.artist ?: song.artist) }; var record by rememberSaveable { mutableStateOf(song.album) }; var picture by rememberSaveable { mutableStateOf<String?>(null) }
    SheetTitle("Change the names"); Row(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Cover(song.copy(picture = picture ?: song.picture), 64.dp, round = 20.dp); PillButton("Choose a picture") { stage.outside.picture { if (it != null) picture = it } } }
    if (album == null) { Label("Song", Yiu.second, Yiu.colors.muted, Modifier.padding(bottom = 4.dp)); Field("Song", name, "Song") { name = it }; Spacer(Modifier.height(10.dp)) }
    Label("Artist", Yiu.second, Yiu.colors.muted, Modifier.padding(bottom = 4.dp)); Field("Artist", artist, "Artist") { artist = it }; Spacer(Modifier.height(10.dp)); Label("Album", Yiu.second, Yiu.colors.muted, Modifier.padding(bottom = 4.dp)); Field("Album", record, "Album") { record = it }
    Label("Music remembers these. The files of the songs stay as they are.", Yiu.text(14, 20), Yiu.colors.muted, Modifier.padding(vertical = 12.dp))
    WideButton("Save", Modifier.fillMaxWidth()) { if (album != null) { stage.sheet(null); val first = album.songs[0].id; model.nameAlbum(album, record.ifBlank { album.name }, artist, picture); model.albums.firstOrNull { a -> a.songs.any { it.id == first } }?.let { new -> if (new.key != album.key) { stage.back(); stage.go("album ${new.key}") } } } else { model.name(song, name.ifBlank { song.name }, artist, record, picture); stage.sheet(null) } } }
@Composable private fun ColumnScope.SleepSheet() { val stage = LocalStage.current; val model = stage.model; val o = model.options; val nap = model.nap
    SheetTitle("Sleep timer"); Label("The music gets quieter, then stops", Yiu.second, Yiu.colors.muted); Label(if (nap != null) "${nap.left(model.clock())} left" else "${o.nap} min", digits(52, 60), modifier = Modifier.fillMaxWidth().padding(top = 10.dp), align = TextAlign.Center, lines = 1)
    Slider(o.nap, 5..120, "Minutes", step = 5, said = "${o.nap} minutes") { v -> model.set { it.copy(nap = v) } }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), Arrangement.spacedBy(8.dp)) { for ((text, m) in listOf("15" to 15, "30" to 30, "45" to 45, "1 hour" to 60)) { val on = o.nap == m; Box(Modifier.weight(1f).heightIn(min = 48.dp).tapped(CircleShape, if (on) Yiu.colors.accent else Yiu.colors.control) { model.set { it.copy(nap = m) } }, Alignment.Center) { Label(text, Yiu.button, if (on) Color.White else Yiu.colors.ink, lines = 1) } } }
    SwitchRow("Finish the last song", "", o.finish) { on -> model.set { it.copy(finish = on) } }; SwitchRow("Go on if I pick up the phone", "Until you put it down", o.pick, true) { on -> model.set { it.copy(pick = on) } }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(8.dp)) { WideButton("Off", Modifier.weight(.6f), main = false) { model.noSleep(); stage.sheet(null) }; WideButton(if (nap == null) "Start" else "Start again", Modifier.weight(1f)) { model.sleep(); stage.sheet(null) } } }
