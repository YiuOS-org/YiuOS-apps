package org.yiuos.notes

import android.graphics.ImageDecoder
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.yiuos.shared.*
import java.io.IOException
import java.time.ZonedDateTime

/** What the screens need from Android. */
interface Outside {
    /** Whether a finger can open locked notes on this phone. */
    val finger: Boolean
    /** Whether the phone has a screen lock at all. */
    val canLock: Boolean
    fun unlock(finger: Boolean, done: () -> Unit)
    fun clock(time: Long): String
    fun pickPhotos(note: String)
    fun pickTime(start: ZonedDateTime, done: (ZonedDateTime) -> Unit)
    /** Android may ask whether Notes may show messages. */
    fun askForMessages()
    fun share(note: Note)
    fun showOnHome(note: Note)
    fun saveAll()
    fun bringBack()
    fun say(text: String)
}

/** Opened from outside: "new note", "new list" or the id of a note. */
@Composable
fun NotesScreens(model: NotesModel, outside: Outside, asked: MutableState<String?>) {
    // The way to the screen: main, then for example settings and bin. Notes are "note" and their id.
    var way by rememberSaveable { mutableStateOf(listOf("main")) }
    var forward by remember { mutableStateOf(true) }
    fun go(place: String) { forward = true; way = way + place }
    fun back() {
        val last = way.last()
        forward = false
        way = way.dropLast(1)
        if (last.startsWith("note ")) model.leave(last.drop(5))
    }
    LaunchedEffect(asked.value, model.closed) {
        val ask = asked.value ?: return@LaunchedEffect
        if (model.closed) return@LaunchedEffect
        asked.value = null
        val id = when (ask) { "new note" -> model.create(false); "new list" -> model.create(true); else -> ask }
        way.filter { it.startsWith("note ") && it != "note $id" }.forEach { model.leave(it.drop(5)) }
        if (model.find(id)?.binned == null && model.find(id) != null) { forward = true; way = listOf("main", "note $id") }
    }
    Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
        if (model.closed) LockedScreen(outside, "Notes is locked", "Your notes open after you unlock them.", null) { model.unlock(null) }
        else {
            BackHandler(way.size > 1) { back() }
            AnimatedContent(way.last(), Modifier.fillMaxSize(), transitionSpec = { Motion.screenIn(forward) togetherWith Motion.screenOut(forward) using null }, label = "screen") { place ->
                Box(Modifier.fillMaxSize().background(Yiu.colors.background).onlyWhile { way.last() == place }) {
                    when {
                        place == "main" -> MainScreen(model, outside) { go(it) }
                        place == "settings" -> SettingsScreen(model, outside, ::back) { go("bin") }
                        place == "bin" -> BinScreen(model, ::back)
                        else -> NoteScreen(model, outside, place.drop(5), ::back)
                    }
                }
            }
        }
    }
}

/** A screen or sheet that is on its way out takes no more taps. */
@Composable
private fun Modifier.onlyWhile(there: () -> Boolean): Modifier {
    val now by rememberUpdatedState(there)
    return pointerInput(Unit) {
        awaitPointerEventScope { while (true) { val event = awaitPointerEvent(PointerEventPass.Initial); if (!now()) event.changes.forEach { it.consume() } } }
    }
}

@Composable private fun Outside.time(note: Note, now: ZonedDateTime) = note.remind?.let { Times.say(java.time.Instant.ofEpochMilli(it).atZone(now.zone), now, ::clock) }

// All notes

@Composable
private fun MainScreen(model: NotesModel, outside: Outside, go: (String) -> Unit) {
    var show by rememberSaveable { mutableStateOf(Show.All) }
    var words by rememberSaveable { mutableStateOf<String?>(null) }
    val now = remember(model.notes) { model.now() }
    val seen = remember(model.notes, show, words) { if (words != null) model.shown(words = words!!) else model.shown(show) }
    val (pinned, rest) = seen.partition { it.pinned }
    BackHandler(words != null) { words = null }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding()) {
        LazyVerticalStaggeredGrid(
            StaggeredGridCells.Adaptive(150.dp), Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalItemSpacing = 10.dp,
        ) {
            wide("top") {
                if (words == null) Column {
                    ScreenTitle("Notes") {
                        RoundButton(Symbols.Search, "Search notes") { words = "" }
                        RoundButton(Symbols.Settings, "Notes settings") { go("settings") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (one in Show.entries) Chip(one.title, show == one, Yiu.colors.control) { show = one } }
                } else Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    SearchField(words.orEmpty(), "Search notes", { words = it }, Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "Search notes" })
                    RoundButton(Symbols.Close, "Close search") { words = null }
                }
            }
            fun part(name: String, notes: List<Note>) {
                if (notes.isEmpty()) return
                wide(name) { Label(name, Yiu.section, modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp).semantics { heading() }) }
                items(notes, { it.id }) { note -> Card(model, outside, note, now, Modifier.animateItem()) { go("note ${note.id}") } }
            }
            part("Pinned", pinned)
            part(if (pinned.isEmpty()) "Notes" else "Others", rest)
            if (seen.isEmpty()) wide("nothing") {
                Label(
                    when { words != null -> "No notes with these words."; show == Show.Lists -> "No checklists yet."; show == Show.Reminders -> "No reminders are set."; else -> "No notes yet. Write your first one below." },
                    Yiu.body, Yiu.colors.muted, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 40.dp), align = TextAlign.Center,
                )
            }
        }
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp).windowInsetsPadding(WindowInsets.navigationBars), Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.weight(1f).heightIn(min = 56.dp).tapped(CircleShape, Yiu.colors.accent) { go("note ${model.create(false)}") }.padding(horizontal = 12.dp),
                Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
            ) { Symbol(Symbols.Plus, 24.dp, Color.White); Label("New note", Yiu.section, Color.White) }
            Box(Modifier.size(56.dp).tapped(CircleShape, Yiu.colors.control) { go("note ${model.create(true)}") }.semantics { contentDescription = "New checklist" }, Alignment.Center) { Symbol(Symbols.List) }
        }
    }
}

private fun LazyStaggeredGridScope.wide(key: String, content: @Composable () -> Unit) = item(key, span = StaggeredGridItemSpan.FullLine) { content() }

@Composable
private fun Card(model: NotesModel, outside: Outside, note: Note, now: ZonedDateTime, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.fillMaxWidth().tapped(CardShape, Yiu.colors.surface, onClick = onClick),
) {
    // Locked notes show nothing here, also while they are unlocked.
    if (!note.locked) note.photos.firstOrNull()?.let { Photo(model.shelf, it, Modifier.fillMaxWidth().height(96.dp), 400) }
    Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 15.dp)) {
        val small = Yiu.second
        val muted = Yiu.colors.muted
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Label(note.name, Yiu.row, modifier = Modifier.weight(1f), lines = 3)
            if (note.locked) Symbol(Symbols.Lock, 20.dp)
        }
        if (note.locked) Label("Opens with your ${if (outside.finger) "fingerprint" else "screen lock"}", small, muted, Modifier.padding(top = 5.dp))
        else {
            // The name of a note without a title is its first line, so that is not shown twice.
            val text = if (note.title.isBlank()) note.text.trim().substringAfter('\n', "").trim() else note.text.trim()
            if (note.items == null && text.isNotEmpty()) Label(text.take(300).replace(Regex("\\n\\s*\\n"), "\n"), small, muted, Modifier.padding(top = 5.dp), 5)
            note.items?.let { all ->
                Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(6.dp)) {
                    for (item in all.filter { !it.done }.take(3)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(14.dp).border(2.dp, muted, RoundedCornerShape(5.dp)))
                        Label(item.text, small, lines = 1)
                    }
                    if (all.isNotEmpty()) Label(note.count, small, muted)
                }
            }
        }
        outside.time(note, now)?.let { Reminder(it, Modifier.padding(top = 9.dp)) }
    }
}

@Composable
private fun Reminder(text: String, modifier: Modifier = Modifier) = Row(modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
    Symbol(Symbols.Bell, 16.dp, Yiu.colors.accentInk)
    Label(text, Yiu.text(14, 19, 600), Yiu.colors.accentInk)
}

/** Reads a picture away from the main thread, no larger than needed. */
@Composable
private fun Photo(shelf: Shelf, name: String, modifier: Modifier, size: Int, scale: ContentScale = ContentScale.Crop) {
    val picture by produceState<ImageBitmap?>(null, name, size) {
        value = withContext(Dispatchers.IO) {
            try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(shelf.photo(name))) { decoder, info, _ ->
                    val part = minOf(info.size.width, info.size.height) / size
                    if (part > 1) decoder.setTargetSampleSize(part)
                }.asImageBitmap()
            } catch (_: IOException) { null }
        }
    }
    Box(modifier.background(Yiu.colors.control)) { picture?.let { Image(it, "Photo", Modifier.fillMaxSize(), contentScale = scale) } }
}

// One note

private sealed interface Sheet {
    data object More : Sheet
    data object Remind : Sheet
    data class Thing(val id: Long) : Sheet
    data class Picture(val name: String) : Sheet
}

@Composable
private fun NoteScreen(model: NotesModel, outside: Outside, id: String, back: () -> Unit) {
    val found = model.find(id)
    // While the screen moves away the note may be gone already, so its last look stays.
    var last by remember { mutableStateOf(found) }
    if (found != null) SideEffect { last = found }
    val note = found ?: last ?: return LaunchedEffect(Unit) { back() }
    if (model.hidden(note)) return LockedScreen(outside, "This note is locked", "Its title and words stay hidden in search and on Home.", back) { model.unlock(id) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    val now = remember(model.notes) { model.now() }
    // Only a new note opens the keyboard by itself.
    val fresh = remember { note.empty }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (fresh) focus.requestFocus() }
    val tools: @Composable () -> Unit = {
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp).fillMaxWidth().clip(CircleShape).background(Yiu.colors.surface).height(60.dp).padding(horizontal = 6.dp),
            Arrangement.SpaceAround, Alignment.CenterVertically,
        ) {
            Tool(if (note.items == null) Symbols.List else Symbols.Page, if (note.items == null) "Turn into a checklist" else "Turn into a note") { model.turn(id) }
            Tool(Symbols.Photo, "Add a photo") { outside.pickPhotos(id) }
            Tool(Symbols.Bell, "Remind me") { sheet = Sheet.Remind }
            Tool(Symbols.Undo, "Undo", model.canUndo(id)) { model.undo(id) }
        }
    }
    val top: @Composable () -> Unit = {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BackLink("Notes", back)
                Spacer(Modifier.weight(1f))
                RoundButton(Symbols.More, "More for this note") { sheet = Sheet.More }
            }
            Field(note.title, "Title", Yiu.text(26, 34, 600), Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp), KeyboardCapitalization.Sentences, one = true) { text -> model.edit(id, true) { it.copy(title = text) } }
            Row(Modifier.padding(start = 6.dp, end = 6.dp, top = 3.dp, bottom = 12.dp), Arrangement.spacedBy(12.dp)) {
                Label(
                    when { model.full -> "Not saved. The phone is full."; note.items != null -> note.count; note.empty -> "Saved when you write"; else -> "Saved, ${outside.clock(note.edited)}" },
                    Yiu.second, if (model.full) Yiu.colors.danger else Yiu.colors.muted,
                )
                outside.time(note, now)?.let { Reminder(it, Modifier.clickable(role = Role.Button, onClickLabel = "Change") { sheet = Sheet.Remind }) }
            }
            if (note.photos.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 14.dp), Arrangement.spacedBy(10.dp)) {
                for (name in note.photos) key(name) { Photo(model.shelf, name, Modifier.size(132.dp, 100.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClickLabel = "Open") { sheet = Sheet.Picture(name) }, 400) }
            }
        }
    }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (note.items == null) Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            top()
            Field(note.text, "Write here", Yiu.text(17, 26), Modifier.fillMaxWidth().heightIn(min = 320.dp).padding(horizontal = 6.dp).focusRequester(focus), KeyboardCapitalization.Sentences, name = "Note") { text -> model.edit(id, true) { it.copy(text = text) } }
        } else ListBody(model, note, focus, top, Modifier.weight(1f)) { sheet = Sheet.Thing(it) }
        tools()
    }
    Sheets(sheet, { sheet = null }) { now2 ->
        when (now2) {
            Sheet.More -> MoreSheet(model, outside, note, { sheet = it }, { sheet = null }, back)
            Sheet.Remind -> RemindSheet(model, outside, note) { sheet = null }
            is Sheet.Thing -> ThingSheet(model, note, now2.id) { sheet = null }
            is Sheet.Picture -> PictureSheet(model, note, now2.name) { sheet = null }
        }
    }
}

@Composable
private fun Tool(symbol: Symbols, name: String, on: Boolean = true, onClick: () -> Unit) = Box(
    Modifier.size(56.dp).clip(CircleShape).clickable(enabled = on, role = Role.Button, onClick = onClick).semantics { contentDescription = name }.alpha(if (on) 1f else .38f), Alignment.Center,
) { Symbol(symbol) }

/** Words that can be changed in place. It follows changes from elsewhere, such as undo. */
@Composable
private fun Field(value: String, hint: String, style: TextStyle, modifier: Modifier, capital: KeyboardCapitalization, one: Boolean = false, name: String = hint, onDone: (() -> Unit)? = null, onChange: (String) -> Unit) {
    var held by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (held.text != value) held = TextFieldValue(value, TextRange(value.length))
    BasicTextField(
        held, { new -> val text = if (one) new.text.replace('\n', ' ') else new.text; held = new.copy(text = text); if (text != value) onChange(text) },
        modifier.fillMaxWidth().semantics { contentDescription = name }, textStyle = style.copy(color = Yiu.colors.ink), cursorBrush = SolidColor(Yiu.colors.accentInk),
        keyboardOptions = KeyboardOptions(capital, imeAction = if (onDone != null) ImeAction.Next else if (one) ImeAction.Done else ImeAction.Default),
        keyboardActions = if (onDone != null) KeyboardActions { onDone() } else KeyboardActions.Default, singleLine = onDone != null,
        decorationBox = { field -> Box { if (held.text.isEmpty()) Label(hint, style, Yiu.colors.muted); field() } },
    )
}

@Composable
private fun ListBody(model: NotesModel, note: Note, focus: FocusRequester, top: @Composable () -> Unit, modifier: Modifier, open: (Long) -> Unit) {
    val all = note.items.orEmpty()
    val down = model.settings.doneDown
    val (done, left) = if (down) all.partition { it.done } else emptyList<Item>() to all
    // With every new thing the row for adding moves down, on a small phone behind the keyboard. So it is brought back.
    val state = rememberLazyListState()
    var before by remember { mutableIntStateOf(all.size) }
    LaunchedEffect(all.size) {
        val more = all.size > before
        before = all.size
        if (!more) return@LaunchedEffect
        withFrameNanos { }
        val view = state.layoutInfo
        val row = view.visibleItemsInfo.find { it.key == "add" }
        val high = row?.size ?: view.visibleItemsInfo.lastOrNull()?.size ?: 0
        if (row == null || row.offset + high > view.viewportEndOffset) state.animateScrollToItem(1 + left.size, high - view.viewportSize.height)
    }
    LazyColumn(modifier.fillMaxWidth(), state, contentPadding = PaddingValues(horizontal = 16.dp)) {
        item("top") { top() }
        items(left, { it.id }) { item -> Thing(model, note.id, item, item == left.first(), false, Modifier.animateItem()) { open(item.id) } }
        item("add") {
            var text by rememberSaveable { mutableStateOf("") }
            fun add() { model.addItem(note.id, text); text = "" }
            Row(Modifier.animateItem().clip(corners(left.isEmpty(), true)).background(Yiu.colors.surface).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Field(text, "Add something", Yiu.text(17, 22, 500), Modifier.weight(1f).heightIn(min = 48.dp).wrapContentHeight().focusRequester(focus), KeyboardCapitalization.Sentences, one = true, onDone = ::add) { text = it }
                RoundButton(Symbols.Plus, "Add", ink = Yiu.colors.accentInk) { add() }
            }
        }
        if (all.any { it.done }) item("done") {
            Row(Modifier.animateItem().fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Done", Yiu.section, modifier = Modifier.weight(1f).semantics { heading() })
                Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(role = Role.Button) { model.clearDone(note.id) }.semantics { contentDescription = "Clear done things" }.padding(horizontal = 10.dp), Alignment.Center) { Label("Clear", Yiu.button, Yiu.colors.accentInk) }
            }
        }
        items(done, { it.id }) { item -> Thing(model, note.id, item, item == done.first(), item == done.last(), Modifier.animateItem()) { open(item.id) } }
        item("end") { Spacer(Modifier.height(16.dp)) }
    }
}

/** Rows of one card are drawn apart, so that they can move. */
private fun corners(first: Boolean, last: Boolean) = RoundedCornerShape(if (first) 24.dp else 0.dp, if (first) 24.dp else 0.dp, if (last) 24.dp else 0.dp, if (last) 24.dp else 0.dp)

@Composable
private fun Thing(model: NotesModel, note: String, item: Item, first: Boolean, last: Boolean, modifier: Modifier, open: () -> Unit) = Row(
    modifier.fillMaxWidth().clip(corners(first, last)).background(Yiu.colors.surface)
        .combinedClickable(role = Role.Checkbox, onClickLabel = if (item.done) "Untick" else "Tick", onLongClickLabel = "Change", onLongClick = open) { model.tick(note, item.id) }
        .padding(start = 16.dp, end = 16.dp, top = if (first) 6.dp else 0.dp, bottom = if (last) 6.dp else 0.dp).heightIn(min = 52.dp).padding(vertical = 6.dp),
    Arrangement.spacedBy(13.dp), Alignment.CenterVertically,
) {
    TickBox(item.done)
    Label(item.text, Yiu.text(17, 22, 500).copy(textDecoration = if (item.done) TextDecoration.LineThrough else null), if (item.done) Yiu.colors.muted else Yiu.colors.ink, Modifier.weight(1f))
}

@Composable
private fun TickBox(on: Boolean) {
    val part = animateFloatAsState(if (on) 1f else 0f, Motion.bouncy(), label = "tick")
    val shape = RoundedCornerShape(9.dp)
    Box(Modifier.size(26.dp).border(2.dp, if (on) Yiu.colors.accent else Yiu.colors.muted, shape).semantics { contentDescription = if (on) "Done" else "Not done" }) {
        Box(Modifier.fillMaxSize().graphicsLayer { scaleX = part.value; scaleY = part.value; alpha = part.value.coerceIn(0f, 1f) }.background(Yiu.colors.accent, shape), Alignment.Center) { Symbol(Symbols.Check, 18.dp, Color.White) }
    }
}

// Sheets

@Composable
private fun Sheets(sheet: Sheet?, close: () -> Unit, content: @Composable ColumnScope.(Sheet) -> Unit) {
    BackHandler(sheet != null, close)
    AnimatedVisibility(sheet != null, enter = fadeIn(tween(Motion.QUICK)), exit = fadeOut(tween(200)), label = "ground") { Box(Modifier.fillMaxSize()) { Scrim(close) } }
    val now by rememberUpdatedState(sheet)
    AnimatedContent(sheet, Modifier.fillMaxSize(), transitionSpec = { Motion.sheetIn togetherWith Motion.sheetOut using null }, contentAlignment = Alignment.BottomCenter, label = "sheet") { shown ->
        Box(Modifier.fillMaxSize()) {
            if (shown != null) Column(
                Modifier.align(Alignment.BottomCenter).onlyWhile { now == shown }.windowInsetsPadding(WindowInsets.statusBars).widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                    .background(Yiu.colors.surface).clickable(remember { MutableInteractionSource() }, null) {}.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                    .verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 20.dp),
            ) { content(shown) }
        }
    }
}

@Composable
private fun SheetTitle(text: String) = Label(text, Yiu.heading, modifier = Modifier.padding(bottom = 8.dp).semantics { heading() }, lines = 2)

@Composable
private fun MenuRow(symbol: Symbols, text: String, last: Boolean = false, color: Color = Yiu.colors.ink, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().rowLine(last).clickable(role = Role.Button, onClick = onClick).heightIn(min = 54.dp), Arrangement.spacedBy(15.dp), Alignment.CenterVertically,
) { Symbol(symbol, color = color); Label(text, Yiu.row, color) }

@Composable
private fun MoreSheet(model: NotesModel, outside: Outside, note: Note, open: (Sheet) -> Unit, close: () -> Unit, back: () -> Unit) {
    SheetTitle(if (note.locked && note.title.isNotBlank()) note.title else note.name)
    MenuRow(Symbols.Pin, if (note.pinned) "Unpin" else "Pin") { model.edit(note.id) { it.copy(pinned = !it.pinned) }; close() }
    if (!note.locked) MenuRow(Symbols.Home, "Show on Home") { close(); outside.showOnHome(note) }
    MenuRow(Symbols.Bell, "Remind me") { open(Sheet.Remind) }
    MenuRow(Symbols.Lock, if (note.locked) "Remove the lock" else "Lock") {
        close()
        when {
            note.locked -> model.edit(note.id) { it.copy(locked = false) }
            !outside.canLock -> outside.say("Set a screen lock in the settings of your phone first.")
            // It stays open until the person leaves Notes.
            else -> { model.edit(note.id) { it.copy(locked = true) }; model.unlock(note.id); outside.say("Locked. It closes when you leave Notes.") }
        }
    }
    MenuRow(Symbols.Share, "Share") { close(); outside.share(note) }
    MenuRow(Symbols.Delete, "Delete", true, Yiu.colors.danger) { close(); model.bin(note.id); outside.say("Moved to the bin for 30 days."); back() }
}

@Composable
private fun RemindSheet(model: NotesModel, outside: Outside, note: Note, close: () -> Unit) {
    val now = remember { model.now() }
    val choices = remember { Times.choices(now) }
    val old = remember { note.remind?.let { java.time.Instant.ofEpochMilli(it).atZone(now.zone) } }
    var at by remember { mutableStateOf(old ?: choices[0].at) }
    var repeat by remember { mutableStateOf(note.repeat) }
    SheetTitle("Remind me")
    for (choice in choices) Choice(choice.name, outside.clock(choice.at.toInstant().toEpochMilli()), at.isEqual(choice.at)) { at = choice.at }
    val own = choices.none { at.isEqual(it.at) }
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { outside.pickTime(at) { at = it } }.heightIn(min = 54.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        if (own) Dot(true)
        Label(if (own) Times.say(at, now, outside::clock) else "Pick a day and time", Yiu.row, modifier = Modifier.weight(1f))
        if (own) Label("Change", Yiu.button, Yiu.colors.accentInk) else Symbol(Symbols.Forward, 20.dp)
    }
    Label("Repeat", Yiu.section, modifier = Modifier.padding(top = 12.dp, bottom = 10.dp).semantics { heading() })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (one in Repeat.entries) {
            val on = repeat == one
            val color by animateColorAsState(if (on) Yiu.colors.accent else Yiu.colors.control, tween(Motion.QUICK), label = "repeat")
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape).background(color).selectable(on, role = Role.RadioButton) { repeat = one }, Alignment.Center) { Label(one.title, Yiu.button, if (on) Color.White else Yiu.colors.ink, lines = 1) }
        }
    }
    Row(Modifier.padding(top = 22.dp), Arrangement.spacedBy(10.dp)) {
        WideButton(if (old != null) "Remove" else "Cancel", Modifier.weight(1f), main = false) { if (old != null) model.remind(note.id, null, Repeat.Never); close() }
        WideButton("Set reminder", Modifier.weight(1.5f)) {
            if (at.isAfter(model.now())) { model.remind(note.id, at, repeat); outside.askForMessages(); close() } else outside.say("This time is over. Pick a later one.")
        }
    }
}

@Composable
private fun Choice(name: String, time: String, on: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().rowLine(false).selectable(on, role = Role.RadioButton, onClick = onClick).heightIn(min = 54.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically,
) { Dot(on); Label(name, Yiu.row, modifier = Modifier.weight(1f)); Label(time, Yiu.body, Yiu.colors.muted) }

@Composable private fun Dot(on: Boolean) = Box(Modifier.size(24.dp).border(if (on) 8.dp else 2.dp, if (on) Yiu.colors.accent else Yiu.colors.muted, CircleShape))

/** For changing one thing of a checklist. */
@Composable
private fun ColumnScope.ThingSheet(model: NotesModel, note: Note, id: Long, close: () -> Unit) {
    val item = note.items?.find { it.id == id }
    var text by remember { mutableStateOf(item?.text.orEmpty()) }
    fun done() { model.changeItem(note.id, id, text); close() }
    SheetTitle("Change")
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Box(Modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.control).padding(horizontal = 18.dp, vertical = 14.dp)) {
        Field(text, "Name", Yiu.text(17, 22, 500), Modifier.focusRequester(focus), KeyboardCapitalization.Sentences, one = true, onDone = ::done) { text = it }
    }
    Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(10.dp)) {
        WideButton("Remove", Modifier.weight(1f), main = false) { model.changeItem(note.id, id, ""); close() }
        WideButton("Save", Modifier.weight(1.5f)) { done() }
    }
}

@Composable
private fun PictureSheet(model: NotesModel, note: Note, name: String, close: () -> Unit) {
    Photo(model.shelf, name, Modifier.fillMaxWidth().height(420.dp).clip(CardShape), 1200, ContentScale.Fit)
    Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(10.dp)) {
        WideButton("Remove", Modifier.weight(1f), main = false) { model.edit(note.id) { it.copy(photos = it.photos - name) }; close() }
        WideButton("Close", Modifier.weight(1.5f), onClick = close)
    }
}

// Locked

@Composable
internal fun LockedScreen(outside: Outside, title: String, second: String, back: (() -> Unit)?, open: () -> Unit) = Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp)) {
    if (back != null) BackLink("Notes", back)
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Box(Modifier.pop().size(96.dp).background(Yiu.colors.surface, CircleShape), Alignment.Center) { Symbol(Symbols.Lock, 44.dp, Yiu.colors.accentInk) }
        Label(title, Yiu.heading, modifier = Modifier.padding(top = 22.dp, bottom = 6.dp).semantics { heading() }, align = TextAlign.Center)
        Label(second, Yiu.body, Yiu.colors.muted, align = TextAlign.Center)
    }
    Column(Modifier.padding(bottom = 18.dp, top = 12.dp), Arrangement.spacedBy(10.dp)) {
        if (outside.finger) Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).tapped(CircleShape, Yiu.colors.accent) { outside.unlock(true, open) }, Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
        ) { Symbol(Symbols.Finger, color = Color.White); Label("Use fingerprint", Yiu.section, Color.White) }
        WideButton("Use screen lock", main = !outside.finger) { outside.unlock(false, open) }
    }
}

// Settings and bin

@Composable
private fun SettingsScreen(model: NotesModel, outside: Outside, back: () -> Unit, bin: () -> Unit) = Column(
    Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
) {
    val settings = model.settings
    BackLink("Notes", back)
    ScreenTitle("Notes settings")
    val count = model.binned().size
    YiuCard {
        SwitchRow("Move done things down", "In checklists", settings.doneDown) { settings.doneDown = it }
        SwitchRow("Lock all of Notes", "Ask to unlock each time", settings.lockAll) {
            // Turning it off needs no question: the person is inside already.
            if (it && !outside.canLock) outside.say("Set a screen lock in the settings of your phone first.") else settings.lockAll = it
        }
        LinkRow("Bin", when (count) { 0 -> "Empty"; 1 -> "1 note, kept for 30 days"; else -> "$count notes, kept for 30 days" }, true, bin)
    }
    SectionTitle("Your copy")
    YiuCard {
        val locked = model.notes.any { it.locked }
        LinkRow("Save all notes to a file", if (locked) "Your locked notes can be read in it" else "You choose where it goes", false) { if (locked) outside.unlock(outside.finger) { outside.saveAll() } else outside.saveAll() }
        LinkRow("Bring notes back", "From a file you saved", true) { outside.bringBack() }
    }
    SectionTitle("Privacy")
    YiuCard {
        FactRow(Symbols.Offline, "Notes cannot go online", "It does not ask Android for internet access")
        FactRow(Symbols.Page, "Only on this phone", "No account and no cloud", true)
    }
}

@Composable
private fun LinkRow(title: String, second: String, last: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().rowLine(last).clickable(role = Role.Button, onClick = onClick).heightIn(min = 66.dp).padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) { Column(Modifier.weight(1f)) { Label(title, Yiu.row); Label(second, Yiu.second, Yiu.colors.muted) }; Symbol(Symbols.Forward, 20.dp) }

@Composable
private fun BinScreen(model: NotesModel, back: () -> Unit) = Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp)) {
    val notes = remember(model.notes) { model.binned() }
    var sure by remember { mutableStateOf(false) }
    LazyColumn(Modifier.weight(1f)) {
        item("top") {
            Column {
                BackLink("Notes settings", back)
                Label("Bin", Yiu.title, modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 4.dp).semantics { heading() })
                Label(if (notes.isEmpty()) "The bin is empty." else "Notes stay here for 30 days. Then they are deleted.", Yiu.body, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 16.dp))
            }
        }
        items(notes, { it.id }) { note ->
            val last = note == notes.last()
            Column(Modifier.animateItem().fillMaxWidth().clip(corners(note == notes.first(), last)).background(Yiu.colors.surface).padding(horizontal = 16.dp).rowLine(last).padding(top = 13.dp, bottom = 11.dp)) {
                Label(note.name, Yiu.row, lines = 2)
                Label(when (val days = model.daysLeft(note)) { 0 -> "Deleted today"; 1 -> "1 day left"; else -> "$days days left" }, Yiu.second, Yiu.colors.muted)
                Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
                    PillButton("Put back", note.name) { model.restore(note.id) }
                    Danger("Delete now", note.name) { model.delete(note.id) }
                }
            }
        }
    }
    if (notes.isNotEmpty()) Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 18.dp).heightIn(min = 52.dp).tapped(CircleShape, if (sure) Yiu.colors.danger else Yiu.colors.control) { if (sure) model.emptyBin(); sure = !sure }, Alignment.Center) {
        // The second tap deletes, so that one slip of a finger does not.
        Label(if (sure) "Tap again to delete ${if (notes.size == 1) "1 note" else "${notes.size} notes"}" else "Empty the bin", Yiu.section, if (sure) Yiu.colors.surface else Yiu.colors.danger)
    }
}

@Composable
private fun Danger(text: String, name: String, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 48.dp).tapped(CircleShape, Yiu.colors.control, onClick = onClick).semantics { contentDescription = "$text $name" }.padding(horizontal = 18.dp), Alignment.Center,
) { Label(text, Yiu.button, Yiu.colors.danger, lines = 1) }

/** When a widget is put on Home: which note it shows. */
@Composable
fun WidgetChoiceScreen(model: NotesModel, outside: Outside, choose: (String) -> Unit) = Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
    if (model.closed) LockedScreen(outside, "Notes is locked", "Your notes open after you unlock them.", null) { model.unlock(null) }
    else LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        val notes = model.shown().filter { !it.locked }.sortedBy { it.items == null }
        item { Column { ScreenTitle("Show on Home"); Label(if (notes.isEmpty()) "There are no notes yet. Write one in Notes first." else "Pick a note or a checklist.", Yiu.body, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 16.dp)) } }
        items(notes, { it.id }) { note -> Box(Modifier.padding(bottom = 10.dp)) { LinkCard(note.name, if (note.items == null) "Note" else note.count) { choose(note.id) } } }
    }
}
