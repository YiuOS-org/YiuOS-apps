package org.yiuos.messages

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.yiuos.shared.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the screens need from Android. */
interface Outside {
    /** This is the app for messages of the phone. */ val main: Boolean
    val h24: Boolean
    val sims: Int
    /** Android can show small bubbles over other apps. */ val bubbles: Boolean
    /** The voice message that plays now. */ val playing: String?
    fun becomeMain()
    fun call(number: String)
    /** The page about this number in Phone. */ fun person(number: String)
    fun web(url: String)
    fun copy(text: String)
    fun share(message: Message)
    /** "photo", "camera" or "file", small enough to be sent. */ fun pick(what: String, done: (Piece) -> Unit)
    fun pickContact(done: (String) -> Unit)
    fun place(done: (String) -> Unit)
    fun pickDay(from: LocalDate, done: (LocalDate) -> Unit)
    /** Starts to record a voice. Gives false when it may not. */ fun record(started: () -> Unit)
    /** Ends it. Nothing comes back when it was thrown away. */ fun recorded(keep: Boolean): Piece?
    fun play(part: Part)
    fun show(part: Part)
    fun save(part: Part)
    suspend fun picture(link: String, side: Int): ImageBitmap?
    suspend fun backdrop(thread: Long): ImageBitmap?
    fun pickBackdrop(thread: Long)
    fun dropBackdrop(thread: Long)
    /** Asks for the PIN of the phone. */ fun unlock(done: () -> Unit)
    fun saveTalk(thread: Long)
    fun saveAll(password: String)
    fun bringBack()
    fun center(): String?
    fun center(number: String): Boolean
    fun say(text: String)
}

class Stage(val model: MessagesModel, val outside: Outside, val go: (String) -> Unit, val back: () -> Unit)
val LocalStage = staticCompositionLocalOf<Stage> { error("no stage") }
/** The colours of the bubbles. White can be read on all of them. */
val Bubbles = listOf("Orange" to Color(0xFFB53E0C), "Blue" to Color(0xFF2A66C8), "Purple" to Color(0xFF7446BE), "Green" to Color(0xFF1C7A48), "Red" to Color(0xFFB8304A), "Night" to Color(0xFF46386F))

object Say {
    private fun day(at: Long, model: MessagesModel) = Instant.ofEpochMilli(at).atZone(model.now().zone)
    fun time(at: Long, model: MessagesModel, h24: Boolean): String = day(at, model).format(DateTimeFormatter.ofPattern(if (h24) "H:mm" else "h:mm a", Locale.ENGLISH))
    fun day(day: LocalDate, today: LocalDate): String = when (day) { today -> "Today"; today.minusDays(1) -> "Yesterday"; today.plusDays(1) -> "Tomorrow"; else -> day.format(DateTimeFormatter.ofPattern(if (day > today.minusDays(7) && day < today) "EEEE" else if (day.year == today.year) "d MMMM" else "d MMMM yyyy", Locale.ENGLISH)) }
    fun date(at: Long, model: MessagesModel) = day(day(at, model).toLocalDate(), model.now().toLocalDate())
    fun at(at: Long, model: MessagesModel, h24: Boolean) = date(at, model) + " at " + time(at, model, h24)
    /** Short, for the end of a row. */
    fun short(at: Long, model: MessagesModel, h24: Boolean): String { val day = day(at, model).toLocalDate(); val today = model.now().toLocalDate(); return if (day == today) time(at, model, h24) else day.format(DateTimeFormatter.ofPattern(if (day > today.minusDays(7) && day < today) "EEE" else if (day.year == today.year) "d MMM" else "MMM yyyy", Locale.ENGLISH)) }
}

/** The picture or the first letter of whoever is behind [numbers]. */
@Composable
fun Face(numbers: List<String>, size: Dp) {
    val stage = LocalStage.current; val model = stage.model; val one = numbers.singleOrNull()?.let(model::who); val name = model.name(numbers); val nobody = one == null && numbers.size == 1 && numbers[0].none(Char::isLetter) || numbers.isEmpty()
    val picture by produceState<ImageBitmap?>(null, one?.photo) { value = one?.photo?.takeIf { it.isNotEmpty() }?.let { stage.outside.picture(it, 200) } }
    val scale = LocalDensity.current.fontScale; val big = size.value * .43f
    Box(Modifier.size(size).clip(CircleShape).background(if (nobody) Color(0xFF6C707C) else Color(Faces.color(name))).clearAndSetSemantics { }, Alignment.Center) {
        val now = picture
        if (now != null) Image(now, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else if (numbers.size > 1) Symbol(Symbols.People, size * .5f, Color.White)
        else Label(if (nobody) "?" else Faces.letter(name), Yiu.text(1, 1, 600).copy(fontSize = (big / scale).sp, lineHeight = (big * 1.2f / scale).sp), Color.White)
    }
}

/** [asked] is what to open from outside: "chat 5", "new", or "to NUMBERS" with a text in the next lines. */
@Composable
fun MessagesScreens(model: MessagesModel, outside: Outside, asked: MutableState<String?> = remember { mutableStateOf(null) }, given: MutableState<List<Piece>> = remember { mutableStateOf(emptyList()) }, only: Long = -1) {
    var way by rememberSaveable { mutableStateOf(listOf(if (only >= 0) "chat $only" else "main")) }; val kept = rememberPlaces(way)
    var forward by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    fun back() { if (way.size > 1) { forward = false; way = way.dropLast(1) } }
    val stage = remember(model, outside) { Stage(model, outside, { forward = true; way = (if (it.startsWith("chat ")) way.filterNot { old -> old.startsWith("chat ") || old.startsWith("new") } else way) + it }, ::back) }
    LaunchedEffect(asked.value) {
        val ask = asked.value ?: return@LaunchedEffect; asked.value = null; forward = true
        when {
            ask.startsWith("to ") -> { val numbers = ask.substringBefore('\n').drop(3).split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }; val text = ask.substringAfter('\n', ""); if (numbers.isEmpty()) way = listOf("main", "new $text") else scope.launch { val thread = model.thread(numbers); if (text.isNotBlank()) model.draft(thread, text); val chat = { way = listOf("main", "chat $thread ${numbers.joinToString(",")}") }; if (thread in model.state.hidden) outside.unlock(chat) else chat() } }
            ask.startsWith("chat ") -> { val thread = ask.drop(5).toLongOrNull() ?: return@LaunchedEffect; if (thread in model.state.hidden) outside.unlock { way = listOf("main", ask) } else way = listOf("main", ask) }
            ask == "main" -> way = listOf("main"); else -> way = listOf("main", ask)
        }
    }
    CompositionLocalProvider(LocalStage provides stage) {
        Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
            BackHandler(way.size > 1) { back() }
            AnimatedContent(way.last(), Modifier.fillMaxSize(), transitionSpec = { Motion.screenIn(forward) togetherWith Motion.screenOut(forward) using null }, label = "screen") { place ->
                Box(Modifier.fillMaxSize().background(Yiu.colors.background).onlyWhile { way.last() == place }) { kept.SaveableStateProvider(place) {
                    val rest = place.substringAfter(' ', ""); val thread = rest.substringBefore(' ').toLongOrNull() ?: -1
                    when (place.substringBefore(' ')) {
                        "main" -> MainScreen()
                        "chat" -> ChatScreen(thread, rest.substringAfter(' ', ""), given, only < 0)
                        "new" -> NewScreen(rest, given)
                        "search" -> SearchScreen(thread)
                        "about" -> AboutScreen(thread)
                        "danger" -> DangerScreen(rest)
                        "later" -> LaterScreen(rest)
                        "waiting" -> WaitingScreen()
                        "stars" -> StarsScreen(thread)
                        "files" -> FilesScreen(thread)
                        "away" -> SomeTalks("Put away", "Conversations you put away come back with the next message.", "Nothing is put away", { model.awayTalks() }) { model.away(it, false) }
                        "hidden" -> SomeTalks("Hidden", "They are in no list and no search, and notifications show no name and no words.", "Nothing is hidden", { model.hiddenTalks() }, null)
                        "bin" -> BinScreen()
                        "blocked" -> BlockedScreen()
                        "settings" -> SettingsScreen()
                        "quick" -> QuickScreen()
                        "colors" -> ColorScreen(thread)
                        "swipe" -> SwipeScreen()
                        "backup" -> BackupScreen()
                    }
                } }
            }
        }
    }
}

@Composable
private fun MainScreen() {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; var kind by rememberSaveable { mutableStateOf("All") }; var held by remember { mutableStateOf<Talk?>(null) }; var asks by remember { mutableStateOf<Talk?>(null) }
    val list = remember(kind, model.talks, model.state, model.people, model.blocked) { model.list(kind) }
    val hidden = model.state.hidden.isNotEmpty()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 120.dp)) {
            item("head") {
                Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 4.dp).heightIn(min = 60.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Label("Messages", Yiu.title, modifier = Modifier.weight(1f).semantics { heading() }, lines = 1); RoundButton(Symbols.Search, "Search") { stage.go("search") }; RoundButton(Symbols.Settings, "Settings") { stage.go("settings") } }
                if (!out.main) LinkCard("Make this your app for messages", "To get, write and send them") { out.becomeMain() }
                Kinds(listOf("All", "Personal", "Codes", "Unread"), kind) { kind = it }
            }
            if (list.isEmpty() && model.ready) item("none") { Label(if (kind == "Unread") "You read everything" else "Nothing here", color = Yiu.colors.muted, modifier = Modifier.fillMaxWidth().padding(24.dp), align = TextAlign.Center) }
            itemsIndexed(list, { _, talk -> talk.thread }) { at, talk ->
                Box(Modifier.animateItem(fadeInSpec = tween(Motion.QUICK), fadeOutSpec = tween(Motion.QUICK), placementSpec = Motion.soft()).clip(RoundedCornerShape(if (at == 0) 24.dp else 0.dp, if (at == 0) 24.dp else 0.dp, if (at == list.lastIndex) 24.dp else 0.dp, if (at == list.lastIndex) 24.dp else 0.dp))) {
                    Swiped(talk) { TalkRow(talk, at == list.lastIndex, { held = talk }) }
                }
            }
            if (hidden && kind == "All") item("hidden") { Spacer(Modifier.height(10.dp)); YiuCard { LinkRow("Hidden conversations", "Behind your PIN", symbol = Symbols.Lock, last = true) { out.unlock { stage.go("hidden") } } } }
        }
        Box(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 18.dp, bottom = 20.dp).shadow(6.dp, CircleShape).size(62.dp).tapped(CircleShape, Yiu.colors.accent) { stage.go("new") }.semantics { contentDescription = "New message" }, Alignment.Center) { Symbol(Symbols.Edit, 26.dp, Color.White) }
        UndoBar(model.undoable, model::undo, 96.dp) { model.undoable = null }
        Sheets(held, { held = null }) { talk -> HoldSheet(talk, { held = null }) { held = null; asks = talk } }
        Sheets(asks, { asks = null }) { talk -> MuteSheet(talk) { asks = null } }
    }
}
@Composable
fun Kinds(all: List<String>, chosen: String, pick: (String) -> Unit) = Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 12.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (one in all) Chip(one, one == chosen) { pick(one) } }

/** One conversation in a list. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TalkRow(talk: Talk, last: Boolean, hold: () -> Unit, open: (() -> Unit)? = null) {
    val stage = LocalStage.current; val model = stage.model; val name = model.name(talk); val trap = remember(talk.last, model.state, model.people) { model.trap(talk.last) }; val touch = LocalHapticFeedback.current
    val code = remember(talk.last, model.state.options.copy) { if (model.state.options.copy && !talk.last.mine && !talk.group) Codes.find(talk.last.text) else null }; val new = talk.unread > 0; val draft = model.state.drafts[talk.thread]
    Column(Modifier.fillMaxWidth().background(Yiu.colors.surface).padding(horizontal = 16.dp).rowLine(last)) {
        Row(
            Modifier.fillMaxWidth().combinedClickable(role = Role.Button, onLongClickLabel = "More", onLongClick = { touch.performHapticFeedback(HapticFeedbackType.LongPress); hold() }, onClick = open ?: { stage.go(if (trap != null) "danger ${talk.last.key}" else "chat ${talk.thread}") }).heightIn(min = 72.dp).padding(vertical = 7.dp),
            Arrangement.spacedBy(13.dp), Alignment.CenterVertically,
        ) {
            Face(talk.numbers, 50.dp)
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Label(name, Yiu.row, modifier = Modifier.weight(1f, false), lines = 1); if (talk.thread in model.state.pins) Symbol(Symbols.Pin, 15.dp, Yiu.colors.muted, Modifier.semantics { contentDescription = "Stays at the top" }); if (model.muted(talk.thread)) Symbol(Symbols.Silent, 15.dp, Yiu.colors.muted, Modifier.semantics { contentDescription = "No sound" }) }
                    Label(Say.short(talk.last.at, model, stage.outside.h24), Yiu.text(14, 19), Yiu.colors.muted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(if (draft != null) "Not sent yet: $draft" else if (talk.last.way == Way.Failed) "Not sent: ${talk.last.words}" else model.preview(talk).replace('\n', ' '), Yiu.text(15, 21, if (new) 600 else 400), if (draft != null || talk.last.way == Way.Failed) Yiu.colors.accentInk else if (new) Yiu.colors.ink else Yiu.colors.muted, Modifier.weight(1f), 1)
                    if (new) Box(Modifier.pop().heightIn(min = 22.dp).widthIn(min = 22.dp).background(Yiu.colors.accent, CircleShape).padding(horizontal = 6.dp).semantics { contentDescription = "${talk.unread} new" }, Alignment.Center) { Label(if (talk.unread > 99) "99+" else "${talk.unread}", Yiu.text(13, 18, 600), Color.White, Modifier.clearAndSetSemantics { }) }
                }
            }
        }
        if (code != null) CodeButton(code, Modifier.padding(start = 63.dp, bottom = 12.dp)) { if (new) model.read(talk.thread) }
        if (trap != null) Label(if (trap.sure) "The link is not what it says. Be careful" else "Not in Contacts and has a link. Be careful", Yiu.text(14, 19), Yiu.colors.danger, Modifier.padding(start = 63.dp, bottom = 12.dp))
    }
}
@Composable
fun CodeButton(code: String, modifier: Modifier = Modifier, done: () -> Unit = {}) {
    val out = LocalStage.current.outside; var copied by remember(code) { mutableStateOf(false) }
    if (copied) LaunchedEffect(Unit) { delay(2500); copied = false }
    Row(modifier.heightIn(min = 44.dp).tapped(CircleShape, Yiu.colors.control) { out.copy(code); copied = true; done() }.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Symbol(if (copied) Symbols.Check else Symbols.Copy, 18.dp); Label(if (copied) "Copied" else "Copy $code", Yiu.button) }
}

private fun sign(act: String) = when (act) { "Call" -> Symbols.Phone; "Put away" -> Symbols.Drawer; "Delete" -> Symbols.Delete; "Read" -> Symbols.Check; else -> null }
/** Right and left do what the person chose. */
@Composable
private fun Swiped(talk: Talk, content: @Composable () -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val scope = rememberCoroutineScope(); val far = with(LocalDensity.current) { 92.dp.toPx() }; val at = remember { Animatable(0f) }; val touch = LocalHapticFeedback.current
    val right = model.state.options.right.takeIf { it != "Call" || !talk.group && !model.company(talk.numbers.firstOrNull().orEmpty()) } ?: "Nothing"; val left = model.state.options.left
    fun act(what: String) { when (what) { "Call" -> stage.outside.call(talk.numbers[0]); "Put away" -> model.away(talk.thread, true); "Delete" -> model.delete(talk.thread); "Read" -> if (talk.unread > 0) model.read(talk.thread) else model.unread(talk.thread) } }
    val drag = rememberDraggableState { d -> scope.launch { val next = at.value + d; val stop = if (next > 0 && sign(right) == null || next < 0 && sign(left) == null) 0f else next.coerceIn(-far * 1.4f, far * 1.4f); if (abs(at.value) < far && abs(stop) >= far) touch.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate); at.snapTo(stop) } }
    Box(Modifier.draggable(drag, Orientation.Horizontal, onDragStopped = { val end = at.value; launch { at.animateTo(0f, Motion.soft()) }; if (end >= far) act(right) else if (end <= -far) act(left) }).semantics { customActions = listOf(right, left).distinct().filter { sign(it) != null }.map { what -> CustomAccessibilityAction(what) { act(what); true } } }) {
        val side by remember { derivedStateOf { if (at.value > 0) 1 else if (at.value < 0) -1 else 0 } }
        if (side != 0) { val what = if (side > 0) right else left; Row(Modifier.matchParentSize().background(if (what == "Delete") Color(0xFFB3261E) else if (what == "Call") Color(0xFF1C7A48) else Color(0xFF46386F)).padding(horizontal = 24.dp), if (side > 0) Arrangement.Start else Arrangement.End, Alignment.CenterVertically) { sign(what)?.let { Symbol(it, 26.dp, Color.White) } } }
        Box(Modifier.graphicsLayer { translationX = at.value }) { content() }
    }
}

@Composable
private fun ColumnScope.HoldSheet(talk: Talk, close: () -> Unit, mute: () -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val id = talk.thread
    Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Face(talk.numbers, 48.dp); Column(Modifier.weight(1f)) { Label(model.name(talk), Yiu.heading, modifier = Modifier.semantics { heading() }, lines = 2); Label(if (talk.group) "${talk.numbers.size} people" else if (model.who(talk.numbers.firstOrNull().orEmpty()) != null) Numbers.nice(talk.numbers[0], model.code) else "Not in Contacts", Yiu.second, Yiu.colors.muted) } }
    MenuRow(Symbols.Pin, if (id in model.state.pins) "Let it go from the top" else "Let it stay at the top") { model.pin(id); close() }
    MenuRow(Symbols.Check, if (talk.unread > 0) "Mark as read" else "Mark as new") { if (talk.unread > 0) model.read(id) else model.unread(id); close() }
    if (model.muted(id)) MenuRow(Symbols.Bell, "Sound again") { model.mute(id, 0); close() } else MenuRow(Symbols.Silent, "No sound", second = "1 hour, until tomorrow or always") { mute() }
    MenuRow(Symbols.Lock, "Hide behind your PIN", second = "No name and no words in notifications") { stage.outside.unlock { model.hide(id, true); close() } }
    MenuRow(Symbols.Drawer, "Put away", second = "Comes back with the next message") { model.away(id, true); close() }
    if (!talk.group) MenuRow(Symbols.Block, "Block", second = "Also for calls") { model.block(id); close() }
    MenuRow(Symbols.Delete, "Delete", true, Yiu.colors.danger, "30 days in the bin") { model.delete(id); close() }
}
@Composable
fun ColumnScope.MuteSheet(talk: Talk, close: () -> Unit) {
    val model = LocalStage.current.model; val now = model.now(); fun until(at: ZonedDateTime) { model.mute(talk.thread, at.toInstant().toEpochMilli()); close() }
    SheetTitle("No sound for ${model.name(talk)}"); MenuRow(Symbols.Clock, "1 hour") { until(now.plusHours(1)) }; MenuRow(Symbols.Moon, "Until tomorrow", second = "8:00 in the morning") { until(now.toLocalDate().plusDays(1).atTime(8, 0).atZone(now.zone)) }; MenuRow(Symbols.Silent, "Always", true) { model.mute(talk.thread, Long.MAX_VALUE); close() }
}

@Composable
fun SomeTalks(title: String, told: String, none: String, all: () -> List<Talk>, back: ((Long) -> Unit)?) {
    val stage = LocalStage.current; val model = stage.model; val list = remember(model.state, model.talks) { all() }
    ScrollPage(if (back == null) "Messages" else "Settings", stage.back, title) {
        Label(told, Yiu.second, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 12.dp)); if (list.isEmpty()) Label(none, color = Yiu.colors.muted, modifier = Modifier.padding(6.dp))
        if (list.isNotEmpty()) Column(Modifier.clip(CardShape)) { list.forEachIndexed { at, talk -> TalkRow(talk, at == list.lastIndex, { }, { stage.go("chat ${talk.thread}") }); if (back != null) Row(Modifier.fillMaxWidth().background(Yiu.colors.surface).padding(start = 69.dp, bottom = 6.dp)) { TextButton("Bring back") { back(talk.thread) } } else Row(Modifier.fillMaxWidth().background(Yiu.colors.surface).padding(start = 69.dp, bottom = 6.dp)) { TextButton("Hide no more") { model.hide(talk.thread, false) } } } }
    }
}

@Composable
private fun NewScreen(text: String, given: MutableState<List<Piece>>) {
    val stage = LocalStage.current; val model = stage.model; val scope = rememberCoroutineScope(); var typed by rememberSaveable { mutableStateOf("") }; var to by rememberSaveable { mutableStateOf(emptyList<String>()) }; val words = plain(typed.trim()); val digits = Numbers.clean(typed)
    val number = typed.trim().let { it.length > 2 && it.all { c -> c.isDigit() || c in "+ -()" } }
    val recent = remember(model.talks) { model.list("All").filter { !it.group }.mapNotNull { model.who(it.numbers.firstOrNull().orEmpty()) }.distinct().take(5) }
    val list = remember(typed, model.people) { if (words.isEmpty()) recent + (model.people - recent.toSet()) else model.people.filter { words in plain(it.name) || digits.length > 2 && digits.removePrefix("+") in Numbers.clean(it.number) } }
    val focus = remember { FocusRequester() }; LaunchedEffect(Unit) { focus.requestFocus() }
    fun next() { scope.launch { val thread = model.thread(to); if (text.isNotBlank()) model.draft(thread, text); val chat = { stage.go("chat $thread ${to.joinToString(",")}") }; if (thread in model.state.hidden) stage.outside.unlock(chat) else chat() } }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp)) {
        BackLink("Messages", stage.back); Label("To", Yiu.title, modifier = Modifier.padding(start = 6.dp, bottom = 8.dp).semantics { heading() })
        if (to.isNotEmpty()) FlowRow(Modifier.padding(bottom = 10.dp).heightIn(max = 160.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { for (one in to) Row(Modifier.heightIn(min = 46.dp).tapped(CircleShape, Yiu.colors.accent) { to = to - one }.semantics { contentDescription = "Take away ${model.name(one)}" }.padding(start = 17.dp, end = 12.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Label(model.name(one), Yiu.text(16, 21, 600), Color.White, Modifier.clearAndSetSemantics { }); Symbol(Symbols.Close, 17.dp, Color.White) } }
        SearchField(typed, "Name or number", { typed = it }, Modifier.focusRequester(focus)) { if (number) { to = to + typed.trim(); typed = "" } else list.firstOrNull()?.let { to = (to + it.number).distinct(); typed = "" } }
        LazyColumn(Modifier.weight(1f).padding(top = 10.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
            if (number) item { YiuCard { MenuRow(Symbols.Plus, "Write to ${Numbers.nice(typed, model.code)}", true, Yiu.colors.accentInk) { to = (to + typed.trim()).distinct(); typed = "" } }; Spacer(Modifier.height(10.dp)) }
            itemsIndexed(list, { _, one -> one.key + one.number }) { at, one ->
                val on = to.any { Numbers.same(it, one.number, model.code) }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(if (at == 0) 24.dp else 0.dp, if (at == 0) 24.dp else 0.dp, if (at == list.lastIndex) 24.dp else 0.dp, if (at == list.lastIndex) 24.dp else 0.dp)).background(Yiu.colors.surface).clickable(role = Role.Checkbox) { to = if (on) to.filterNot { Numbers.same(it, one.number, model.code) } else to + one.number; typed = "" }.semantics { selected = on }.padding(horizontal = 16.dp).rowLine(at == list.lastIndex).heightIn(min = 62.dp).padding(vertical = 5.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                    Face(listOf(one.number), 42.dp); Column(Modifier.weight(1f)) { Label(one.name, Yiu.row, lines = 1); Label(Numbers.nice(one.number, model.code), Yiu.second, Yiu.colors.muted) }; TickBox(on)
                }
            }
        }
        if (to.size > 1) Label("Everyone sees each other in a group. To write to each one alone, change it on the page about the conversation.", Yiu.second, Yiu.colors.muted, Modifier.padding(horizontal = 6.dp, vertical = 8.dp))
        if (to.isNotEmpty()) WideButton(if (to.size > 1) "Write to ${to.size} people" else "Write to ${model.name(to[0])}", Modifier.padding(bottom = 12.dp)) { next() }
    }
}

@Composable
private fun SearchScreen(thread: Long) {
    val stage = LocalStage.current; val model = stage.model; var typed by rememberSaveable { mutableStateOf("") }; var kind by rememberSaveable { mutableStateOf("All") }; val focus = remember { FocusRequester() }; LaunchedEffect(Unit) { focus.requestFocus() }
    val hits by produceState<List<Message>?>(null, typed, kind, model.talks) { if (typed.isBlank()) value = null else { delay(180); value = model.search(typed, kind).filter { thread < 0 || it.thread == thread }.take(200) } }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding().padding(horizontal = 16.dp)) {
        BackLink(if (thread < 0) "Messages" else model.name(thread, ""), stage.back); SearchField(typed, "Words, names or numbers", { typed = it }, Modifier.focusRequester(focus)); Spacer(Modifier.height(4.dp)); Kinds(listOf("All", "Photos", "Links", "Files"), kind) { kind = it }
        val list = hits
        if (list != null && list.isEmpty()) Label("Nothing found", color = Yiu.colors.muted, modifier = Modifier.fillMaxWidth().padding(20.dp), align = TextAlign.Center)
        if (!list.isNullOrEmpty()) LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) { itemsIndexed(list, { _, m -> m.key }) { at, m -> val top = if (at == 0) 26.dp else 0.dp; val end = if (at == list.lastIndex) 26.dp else 0.dp; Box(Modifier.clip(RoundedCornerShape(top, top, end, end))) { HitRow(m, typed.trim(), at == list.lastIndex) } } }
    }
}
/** A found message, with the words that were looked for in colour. It opens at its place in the conversation. */
@Composable
fun HitRow(message: Message, words: String, last: Boolean) {
    val stage = LocalStage.current; val model = stage.model; val low = plain(message.words); val at = if (words.isEmpty() || low.length != message.words.length) -1 else low.indexOf(plain(words)); val from = if (at > 30) at - 20 else 0; val accent = Yiu.colors.accentInk
    Row(Modifier.fillMaxWidth().background(Yiu.colors.surface).clickable(role = Role.Button) { stage.go("chat ${message.thread} @${message.key}") }.padding(horizontal = 16.dp).rowLine(last).heightIn(min = 68.dp).padding(vertical = 6.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Face(model.talk(message.thread)?.numbers ?: listOf(message.number), 44.dp)
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Label(model.name(message.thread, message.number), Yiu.row, modifier = Modifier.weight(1f), lines = 1); Label(Say.date(message.at, model), Yiu.text(14, 23), Yiu.colors.muted) }
            androidx.compose.foundation.text.BasicText(buildAnnotatedString { if (from > 0) append("…"); if (at < 0) append(message.words) else { append(message.words.substring(from, at)); withStyle(SpanStyle(accent, fontWeight = FontWeight(700))) { append(message.words.substring(at, at + words.length)) }; append(message.words.substring(at + words.length)) } }, style = Yiu.second.copy(color = Yiu.colors.muted), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
