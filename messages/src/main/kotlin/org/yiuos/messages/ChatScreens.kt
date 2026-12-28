package org.yiuos.messages

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.yiuos.shared.*
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** [extra] is "@KEY" to go to a message, or the numbers of a conversation that has no message yet. */
@Composable
fun ChatScreen(thread: Long, extra: String, given: MutableState<List<Piece>>, backTo: Boolean) {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val talk = model.talk(thread); val scope = rememberCoroutineScope()
    val numbers by produceState(talk?.numbers ?: extra.takeIf { it.isNotEmpty() && !it.startsWith("@") }?.split(',').orEmpty(), talk?.numbers, thread) { if (value.isEmpty()) value = model.numbers(thread) else talk?.numbers?.let { value = it } }
    val name = model.name(numbers); val group = numbers.size > 1; val company = numbers.singleOrNull()?.let(model::company) == true
    /* The draft is kept in the model, which another screen may have sent or changed. */ var text by remember(thread) { mutableStateOf(model.state.drafts[thread].orEmpty()) }; val pieces = remember(thread) { mutableStateOf(emptyList<Piece>()) }; var sim by rememberSaveable(thread) { mutableIntStateOf(model.state.options.sim.takeIf { it > 0 } ?: talk?.last?.sim?.takeIf { it > 0 } ?: 1) }
    var tray by rememberSaveable { mutableStateOf(false) }; var held by remember { mutableStateOf<String?>(null) }; var sheet by remember { mutableStateOf<String?>(null) }; var recording by remember { mutableStateOf(false) }; var found by remember { mutableStateOf<String?>(null) }
    val list = rememberLazyListState(); val rows = remember(model.chat) { model.chat.asReversed() }; val look = model.look(thread); val color = Bubbles[(look.color.takeIf { it >= 0 } ?: model.state.options.color).coerceIn(Bubbles.indices)].second
    val back by produceState<ImageBitmap?>(null, thread, look) { value = if (look.picture) out.backdrop(thread) else null }

    DisposableEffect(thread) { model.open(thread); onDispose { model.open(-1); out.recorded(false) } }
    LaunchedEffect(talk?.unread, talk?.last?.key) { if (talk != null && talk.unread > 0) model.read(thread) }
    LaunchedEffect(text) { delay(400); model.draft(thread, text) }
    DisposableEffect(Unit) { onDispose { model.draft(thread, text) } }
    LaunchedEffect(given.value) { if (given.value.isNotEmpty()) { pieces.value = pieces.value + given.value; given.value = emptyList() } }
    LaunchedEffect(Unit) { if (extra.startsWith("@")) { val message = model.some(extra.drop(1)) ?: return@LaunchedEffect; if (model.reach(message)) { withFrameNanos { }; val at = model.chat.asReversed().indexOfFirst { it.message.key == message.key }; if (at >= 0) { list.scrollToItem(at, -200); found = message.key; delay(2200); found = null } } } }
    // A new message is always seen, when the person was at the end anyway.
    LaunchedEffect(rows.firstOrNull()?.message?.key) { if (found == null && !extra.startsWith("@") && (list.firstVisibleItemIndex < 3 || rows.firstOrNull()?.message?.mine == true)) list.animateScrollToItem(0) }
    LaunchedEffect(list) { snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { if (it >= rows.size - 8) model.older() } }
    BackHandler(tray || held != null) { tray = false; held = null }
    fun send(words: String) { if (words.isBlank() && pieces.value.isEmpty()) return; model.send(numbers, words, pieces.value, if (out.sims > 1) sim else 0); pieces.value = emptyList(); tray = false }

    Box(Modifier.fillMaxSize()) {
        back?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop); Box(Modifier.fillMaxSize().background(Yiu.colors.background.copy(alpha = .5f))) }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).imePadding()) {
            Row(Modifier.fillMaxWidth().background(Yiu.colors.background).statusBarsPadding().padding(start = 8.dp, end = 16.dp).heightIn(min = 62.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                if (backTo) Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { stage.back() }.semantics { contentDescription = "Back" }, Alignment.Center) { Symbol(Symbols.Back, color = Yiu.colors.accentInk) }
                Row(Modifier.weight(1f).clip(RoundedCornerShape(26.dp)).clickable(role = Role.Button, onClickLabel = "About this conversation") { stage.go("about $thread") }.heightIn(min = 52.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
                    Face(numbers, 42.dp); Column(Modifier.weight(1f)) { Label(name, Yiu.row, lines = 1); val second = if (group) "${numbers.size} people" else numbers.firstOrNull()?.let { if (company) "" else if (model.who(it) == null) "Not in Contacts" else Numbers.nice(it, model.code) }.orEmpty(); if (second.isNotEmpty()) Label(second, Yiu.text(14, 19), Yiu.colors.muted, lines = 1) }
                }
                if (!group && !company && numbers.isNotEmpty()) RoundButton(Symbols.Phone, "Call $name") { out.call(numbers[0]) }
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
                    // Two fingers make the words larger or smaller. One finger scrolls.
                    awaitEachGesture { awaitFirstDown(false, PointerEventPass.Initial); var zoom = 1f; do { val event = awaitPointerEvent(PointerEventPass.Initial); if (event.changes.count { it.pressed } > 1) { zoom *= event.calculateZoom(); event.changes.forEach { it.consume() }; val step = if (zoom > 1.25f) 1 else if (zoom < .8f) -1 else 0; if (step != 0) { zoom = 1f; model.options { copy(size = (size + step).coerceIn(0, 2)) } } } } while (event.changes.any { it.pressed }) }
                }, list, PaddingValues(16.dp, 12.dp), true,
            ) {
                itemsIndexed(rows, { _, row -> row.message.key }) { at, row ->
                    val older = rows.getOrNull(at + 1)?.message; val newer = rows.getOrNull(at - 1)?.message; val zone = model.now().zone; val day = Instant.ofEpochMilli(row.message.at).atZone(zone).toLocalDate()
                    Column(Modifier.fillMaxWidth().animateItem(fadeInSpec = tween(Motion.QUICK), fadeOutSpec = tween(Motion.QUICK), placementSpec = Motion.soft())) {
                        if (older == null || Instant.ofEpochMilli(older.at).atZone(zone).toLocalDate() != day) Label(Say.day(day, model.now().toLocalDate()), Yiu.text(14, 20), if (look.picture) Yiu.colors.ink else Yiu.colors.muted, Modifier.fillMaxWidth().padding(vertical = 8.dp), align = TextAlign.Center)
                        val together = newer != null && newer.mine == row.message.mine && newer.number == row.message.number && newer.at - row.message.at < 4 * 60_000
                        Bubble(row, color, group && !row.message.mine && (older == null || older.mine || older.number != row.message.number), !together || row.message.way == Way.Failed || row.message.key in model.state.stars, held == row.message.key || found == row.message.key) { held = if (held == row.message.key) null else row.message.key; tray = false }
                    }
                }
            }
            val heldRow = held?.let { key -> rows.find { it.message.key == key } }
            Column(Modifier.fillMaxWidth().background(Yiu.colors.background).padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 8.dp).navigationBarsPadding()) {
                if (heldRow != null) HeldBar(heldRow.message, { held = null }) { sheet = "remind ${heldRow.message.key}" }
                else if (company) { val code = rows.firstOrNull { !it.message.mine }?.message?.let { Codes.find(it.text) }; if (code != null && model.state.options.copy) CodeButton(code, Modifier.padding(bottom = 6.dp)); Label("You cannot answer this sender", Yiu.second, Yiu.colors.muted, Modifier.fillMaxWidth().padding(10.dp), align = TextAlign.Center) }
                else {
                    val quick = text.isEmpty() && pieces.value.isEmpty() && !tray && rows.firstOrNull()?.message?.mine == false && model.state.options.quick.isNotEmpty()
                    if (quick) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) { for (one in model.state.options.quick) Box(Modifier.heightIn(min = 44.dp).tapped(CircleShape, Yiu.colors.control) { send(one) }.padding(horizontal = 16.dp), Alignment.Center) { Label(one, Yiu.button, lines = 1) } }
                    if (pieces.value.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) { for (piece in pieces.value) Row(Modifier.heightIn(min = 48.dp).tapped(CircleShape, Yiu.colors.control) { pieces.value = pieces.value - piece }.semantics { contentDescription = "Take away ${piece.kind}" }.padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Symbol(piece.symbol, 20.dp); Label("${piece.kind}, ${(piece.bytes.size + 1023) / 1024} KB", Yiu.button, lines = 1); Symbol(Symbols.Close, 17.dp) } }
                    Composer(text, { text = it }, sim, { sim = 3 - sim }, tray, { tray = !tray }, pieces.value.isNotEmpty(), group && !look.alone, { send(text); text = "" }, { if (text.isNotBlank()) { model.draft(thread, text); stage.go("later $thread") } }) { out.record { recording = true } }
                    AnimatedVisibility(tray, enter = expandIn(tween(Motion.QUICK), Alignment.TopStart) { androidx.compose.ui.unit.IntSize(it.width, 0) } + fadeIn(tween(Motion.QUICK)), exit = shrinkOut(tween(Motion.QUICK), Alignment.TopStart) { androidx.compose.ui.unit.IntSize(it.width, 0) } + fadeOut(tween(90))) {
                        fun add(more: String) { text = (text.trimEnd() + (if (text.isBlank()) "" else " ") + more); tray = false }; fun add(piece: Piece) { pieces.value = pieces.value + piece; tray = false }
                        Tray { what -> when (what) { "Photo" -> out.pick("photo", ::add); "Camera" -> out.pick("camera", ::add); "File" -> out.pick("file", ::add); "Place" -> out.place(::add); "Contact" -> out.pickContact(::add); "Event" -> sheet = "event"; "Later" -> { model.draft(thread, text); tray = false; stage.go("later $thread") }; "Sticker" -> sheet = "sticker" } }
                    }
                }
            }
        }
        UndoBar(model.undoable, model::undo, 110.dp) { model.undoable = null }
        Sheets(if (recording) "voice" else sheet, { if (recording) { out.recorded(false); recording = false }; sheet = null }) { what ->
            when {
                what == "voice" -> VoiceSheet { keep -> val piece = out.recorded(keep); recording = false; if (piece != null) { pieces.value = pieces.value + piece; send(text); text = "" } }
                what == "event" -> EventSheet { text = (text.trimEnd() + (if (text.isBlank()) "" else " ") + it); sheet = null; tray = false }
                what == "sticker" -> StickerSheet { send(it); sheet = null }
                what.startsWith("remind ") -> rows.find { it.message.key == what.drop(7) }?.message?.let { message -> RemindSheet(message) { sheet = null; held = null } }
            }
        }
    }
}
val Piece.kind get() = if (type.startsWith("image/")) "Photo" else if (type.startsWith("audio/")) "Voice" else name.ifEmpty { "File" }
val Piece.symbol get() = if (type.startsWith("image/")) Symbols.Photo else if (type.startsWith("audio/")) Symbols.Mic else Symbols.File

@Composable
private fun size() = when (LocalStage.current.model.state.options.size) { 0 -> Yiu.text(15, 20); 2 -> Yiu.text(21, 28); else -> Yiu.text(17, 23) }
/** Only a few faces and hearts, so they are shown large. */
private fun large(text: String): Boolean { val trimmed = text.trim(); return trimmed.isNotEmpty() && trimmed.codePointCount(0, trimmed.length) <= 6 && trimmed.codePoints().allMatch { Character.getType(it) in setOf(Character.OTHER_SYMBOL.toInt(), Character.SURROGATE.toInt(), Character.NON_SPACING_MARK.toInt(), Character.FORMAT.toInt(), Character.MODIFIER_SYMBOL.toInt()) } }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(row: Hearts.Shown, color: Color, named: Boolean, timed: Boolean, held: Boolean, hold: () -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val message = row.message; val mine = message.mine; val touch = LocalHapticFeedback.current; val trap = remember(message, model.state, model.people) { model.trap(message) }
    val shape = if (mine) RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp) else RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp); val star = message.key in model.state.stars
    val tap = Modifier.combinedClickable(onLongClickLabel = "More", onLongClick = { touch.performHapticFeedback(HapticFeedbackType.LongPress); hold() }) { if (held) hold() else if (message.way == Way.Failed) model.again(message) else if (message.way == Way.Waiting) model.fetch(message) }
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        if (named) Label(model.name(message.number), Yiu.text(13, 18, 600), Yiu.colors.muted, Modifier.padding(start = 10.dp, top = 4.dp, bottom = 2.dp), 1)
        for (part in message.parts) PartView(part, message, shape, if (mine) color else Yiu.colors.surface, if (mine) Color.White else Yiu.colors.ink, held, hold)
        val words = message.text.trim(); val waits = message.way == Way.Waiting
        if (words.isNotEmpty() || waits || message.parts.isEmpty()) {
            if (large(words)) Label(words, Yiu.text(44, 54), modifier = Modifier.clip(shape).then(tap).padding(6.dp))
            else Box(Modifier.fillMaxWidth(.84f), if (mine) Alignment.CenterEnd else Alignment.CenterStart) { Box(Modifier.border(3.dp, if (held) Yiu.colors.ink else Color.Transparent, shape).padding(1.dp).clip(shape).background(if (mine) color else Yiu.colors.surface).then(tap).heightIn(min = 42.dp).padding(horizontal = 15.dp, vertical = 9.dp), Alignment.CenterStart) {
                val ink = if (mine) Color.White else Yiu.colors.ink
                if (waits) Label("A picture message waits. Tap to get it", size(), ink) else if (words.isEmpty()) Label("Empty message", size(), ink) else BasicText(remember(words, trap, ink) { linked(words, ink) { url -> if (trap != null) stage.go("danger ${message.key}") else out.web(url) } }, style = size().copy(color = ink))
            } }
        }
        if (row.hearts.isNotEmpty()) Label(row.hearts.joinToString(""), Yiu.text(15, 21), modifier = Modifier.pop().offset(y = (-6).dp).padding(horizontal = 12.dp).clip(CircleShape).background(Yiu.colors.control).padding(horizontal = 8.dp, vertical = 2.dp))
        if (trap != null) Row(Modifier.clip(CircleShape).clickable(role = Role.Button) { stage.go("danger ${message.key}") }.heightIn(min = 44.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Symbol(Symbols.Warning, 18.dp, Yiu.colors.danger); Label("Be careful with this link", Yiu.text(14, 19, 600), Yiu.colors.danger) }
        if (timed) Row(Modifier.padding(horizontal = 8.dp, vertical = 1.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            val how = if (!mine) "" else when (message.way) { Way.Sending -> ", sending"; Way.Arrived -> ", delivered"; Way.Failed -> ""; else -> ", sent" }
            if (message.way == Way.Failed && mine) Label("Not sent. Tap to try again", Yiu.text(13, 18, 600), Yiu.colors.danger) else Label(Say.time(message.at, model, out.h24) + how + if (out.sims > 1 && message.sim > 0) ", SIM ${message.sim}" else "", Yiu.text(13, 18), if (model.look(message.thread).picture) Yiu.colors.ink else Yiu.colors.muted)
            if (star) Symbol(Symbols.Star, 13.dp, Yiu.colors.muted, Modifier.semantics { contentDescription = "Starred" })
        }
    }
}
private fun linked(text: String, ink: Color, open: (String) -> Unit) = buildAnnotatedString {
    append(text); val style = TextLinkStyles(SpanStyle(ink, textDecoration = TextDecoration.Underline))
    for (link in Links.all(text)) addLink(LinkAnnotation.Clickable(link.url, style) { open(link.url) }, link.at.first, link.at.last + 1)
}
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PartView(part: Part, message: Message, shape: RoundedCornerShape, background: Color, ink: Color, held: Boolean, hold: () -> Unit) {
    val stage = LocalStage.current; val out = stage.outside; val frame = Modifier.padding(bottom = 3.dp).border(3.dp, if (held) Yiu.colors.ink else Color.Transparent, shape).padding(1.dp).clip(shape).background(background)
    // Pictures of someone unknown stay closed until the person wants to see them.
    var closed by rememberSaveable(message.key) { mutableStateOf(part.picture && !message.mine && !stage.model.state.options.strangers && stage.model.talk(message.thread)?.let(stage.model::stranger) == true) }
    when {
        closed -> Row(frame.clickable(role = Role.Button) { closed = false }.heightIn(min = 52.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Symbol(Symbols.Photo, color = ink); Label("Photo from a stranger. Show", Yiu.button, ink) }
        part.picture -> {
            val picture by produceState<ImageBitmap?>(null, part.link) { value = out.picture(part.link, 900) }; val now = picture; val ratio = if (now == null) 4 / 3f else (now.width.toFloat() / now.height).coerceIn(.6f, 1.8f)
            Box(frame.padding(6.dp).clip(RoundedCornerShape(17.dp)).combinedClickable(onLongClickLabel = "More", onLongClick = hold) { if (held) hold() else out.show(part) }.width(226.dp).aspectRatio(ratio).background(Yiu.colors.control).semantics { contentDescription = "Photo" }) { if (now != null) Image(now, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        part.sound -> { val on = out.playing == part.link; Row(frame.combinedClickable(onLongClickLabel = "More", onLongClick = hold) { out.play(part) }.heightIn(min = 52.dp).padding(start = 14.dp, end = 20.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Symbol(if (on) Symbols.Pause else Symbols.Play, color = ink); Label(if (on) "Playing" else "Voice message", Yiu.button, ink) } }
        else -> Row(frame.combinedClickable(onLongClickLabel = "More", onLongClick = hold) { out.show(part) }.heightIn(min = 52.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Symbol(if (part.film) Symbols.Play else if ("vcard" in part.type) Symbols.User else Symbols.File, color = ink); Label(if (part.film) "Video" else part.name.ifEmpty { "File" }, Yiu.button, ink, lines = 2) }
    }
}

@Composable
private fun HeldBar(message: Message, close: () -> Unit, remind: () -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val star = message.key in model.state.stars; val alone = model.talk(message.thread)?.numbers?.singleOrNull()?.let(model::company) == true
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Yiu.colors.surface).padding(8.dp)) {
        if (!alone) { Row(Modifier.fillMaxWidth(), Arrangement.SpaceAround) { for (heart in listOf("❤️", "👍", "😂", "😮", "😢")) Box(Modifier.size(52.dp, 48.dp).clip(CircleShape).clickable(role = Role.Button) { model.heart(message, heart); close() }.semantics { contentDescription = "Answer with $heart" }, Alignment.Center) { Label(heart, Yiu.text(25, 32).capped(1.1f), modifier = Modifier.clearAndSetSemantics { }) } }; Label("A heart is sent as a message", Yiu.text(13, 18), Yiu.colors.muted, Modifier.fillMaxWidth(), align = TextAlign.Center) }
        Row(Modifier.fillMaxWidth()) {
            @Composable fun RowScope.act(symbol: Symbols, name: String, color: Color = Yiu.colors.ink, run: () -> Unit) = Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = run).heightIn(min = 54.dp).padding(vertical = 6.dp), Arrangement.Center, Alignment.CenterHorizontally) { Symbol(symbol, 21.dp, color); Label(name, Yiu.text(13, 18, 600).capped(1.15f), color, lines = 1) }
            if (message.text.isNotBlank()) act(Symbols.Copy, "Copy") { stage.outside.copy(message.text); close() }
            act(Symbols.Star, if (star) "No star" else "Star") { model.star(message); close() }
            if (message.parts.isNotEmpty()) act(Symbols.Down, "Save") { message.parts.forEach(stage.outside::save); close() }
            act(Symbols.Share, "Share") { stage.outside.share(message); close() }; act(Symbols.Bell, "Remind", run = remind); act(Symbols.Delete, "Delete", Yiu.colors.danger) { model.delete(listOf(message)); close() }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Composer(text: String, change: (String) -> Unit, sim: Int, flip: () -> Unit, tray: Boolean, open: () -> Unit, more: Boolean, group: Boolean, send: () -> Unit, later: () -> Unit, record: () -> Unit) {
    val stage = LocalStage.current; val turn = animateFloatAsState(if (tray) 45f else 0f, Motion.soft(), label = "turn"); val count = remember(text, stage.model.state.options.latin) { Count.of(stage.model.ready(text)) }
    if (!group && !more && count.used > count.room / count.parts - 60 && text.isNotBlank() && (count.parts > 1 || count.used > 40)) Label("${count.used}/${count.room}" + if (count.parts > 1) ", ${count.parts} messages" else "", Yiu.text(13, 18), Yiu.colors.muted, Modifier.fillMaxWidth().padding(end = 60.dp, bottom = 4.dp), align = TextAlign.End)
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.Bottom) {
        Box(Modifier.size(48.dp).tapped(CircleShape, Yiu.colors.control, onClick = open).semantics { contentDescription = if (tray) "Close" else "Add something" }, Alignment.Center) { Symbol(Symbols.Plus, modifier = Modifier.graphicsLayer { rotationZ = turn.value }) }
        BasicTextField(
            text, change, Modifier.weight(1f).semantics { contentDescription = "Message" }, textStyle = Yiu.text(17, 23).copy(color = Yiu.colors.ink), maxLines = 6, cursorBrush = SolidColor(Yiu.colors.accentInk), keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
            decorationBox = { field ->
                Row(Modifier.clip(RoundedCornerShape(25.dp)).background(Yiu.colors.surface).heightIn(min = 50.dp).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).padding(vertical = 13.dp)) { if (text.isEmpty()) Label("Message", Yiu.text(17, 23), Yiu.colors.muted, Modifier.clearAndSetSemantics { }, 1); field() }
                    if (stage.outside.sims > 1) Box(Modifier.heightIn(min = 44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = flip).semantics { contentDescription = "Sends with SIM $sim. Change" }.padding(horizontal = 8.dp), Alignment.Center) { Label("SIM $sim", Yiu.text(14, 19, 600), Yiu.colors.accentInk, Modifier.clearAndSetSemantics { }, 1) }
                }
            },
        )
        if (text.isNotBlank() || more) Box(Modifier.pop().size(48.dp).clip(CircleShape).background(Yiu.colors.accent).combinedClickable(role = Role.Button, onLongClickLabel = "Send later", onLongClick = later, onClick = send).semantics { contentDescription = "Send" }, Alignment.Center) { Symbol(Symbols.Send, 23.dp, Color.White) }
        else RoundButton(Symbols.Mic, "Record your voice", onClick = record)
    }
}
@Composable
private fun Tray(pick: (String) -> Unit) = Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
    for (row in listOf(listOf("Photo" to Symbols.Photo, "Camera" to Symbols.Camera, "Place" to Symbols.Place, "Contact" to Symbols.User), listOf("File" to Symbols.File, "Event" to Symbols.Calendar, "Later" to Symbols.Clock, "Sticker" to Symbols.Sticker))) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((name, symbol) in row) Column(Modifier.weight(1f).heightIn(min = 66.dp).tapped(RoundedCornerShape(22.dp), Yiu.colors.surface) { pick(name) }.padding(vertical = 8.dp), Arrangement.Center, Alignment.CenterHorizontally) { Symbol(symbol); Label(name, Yiu.text(13, 18, 600).capped(1.15f), lines = 1) }
    }
}

@Composable
private fun ColumnScope.VoiceSheet(end: (Boolean) -> Unit) {
    var seconds by remember { mutableIntStateOf(0) }; LaunchedEffect(Unit) { while (true) { delay(1000); seconds++; if (seconds >= 120) end(true) } }
    SheetTitle("Your voice"); Label("%d:%02d".format(seconds / 60, seconds % 60), digits(56, 64), modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp), align = TextAlign.Center); Label("Recording. Up to 2 minutes", Yiu.second, Yiu.colors.muted, Modifier.fillMaxWidth().padding(bottom = 16.dp), align = TextAlign.Center)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { WideButton("Throw away", Modifier.weight(1f), false) { end(false) }; WideButton("Send", Modifier.weight(1f)) { end(true) } }
}
@Composable
private fun ColumnScope.StickerSheet(pick: (String) -> Unit) {
    SheetTitle("Send a sticker")
    for (row in listOf("😀 😍 😘 😂 🥳", "🥰 😎 😢 😡 😴", "👍 🙏 👏 💪 👋", "❤️ 🎉 🎂 🌹 ☕", "🌞 🌙 🍕 🐱 🐶")) Row(Modifier.fillMaxWidth(), Arrangement.SpaceAround) { for (one in row.split(' ')) Box(Modifier.size(60.dp).clip(CircleShape).clickable(role = Role.Button) { pick(one) }.semantics { contentDescription = "Send $one" }, Alignment.Center) { Label(one, Yiu.text(34, 44).capped(1f), modifier = Modifier.clearAndSetSemantics { }) } }
}
/** Chooses a day and a time. */
@Composable
fun DayTime(day: LocalDate, hour: Int, minute: Int, change: (LocalDate, Int, Int) -> Unit) {
    val stage = LocalStage.current; val today = stage.model.now().toLocalDate(); val other = day != today && day != today.plusDays(1)
    Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) { Wheel("Hour", hour, 24, 50, 96.dp) { change(day, it, minute) }; Dots(46); Wheel("Minutes", minute, 60, 50, 96.dp) { change(day, hour, it) } }
    FlowRow(Modifier.padding(vertical = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { Chip("Today", day == today, Yiu.colors.control) { change(today, hour, minute) }; Chip("Tomorrow", day == today.plusDays(1), Yiu.colors.control) { change(today.plusDays(1), hour, minute) }; Chip(if (other) Say.day(day, today) else "Another day", other, Yiu.colors.control) { stage.outside.pickDay(day) { change(it, hour, minute) } } }
}
@Composable
private fun ColumnScope.EventSheet(done: (String) -> Unit) {
    val stage = LocalStage.current; val now = stage.model.now(); var name by rememberSaveable { mutableStateOf("") }; var day by remember { mutableStateOf(now.toLocalDate()) }; var hour by remember { mutableIntStateOf((now.hour + 1) % 24) }; var minute by remember { mutableIntStateOf(0) }
    SheetTitle("Tell about an event"); Field("What", name, "What happens") { name = it.take(80) }; DayTime(day, hour, minute) { d, h, m -> day = d; hour = h; minute = m }
    WideButton("Put it in the message") { done("${name.trim().ifEmpty { "Let’s meet" }}, ${day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH))} at ${day.atTime(hour, minute).format(DateTimeFormatter.ofPattern(if (stage.outside.h24) "H:mm" else "h:mm a", Locale.ENGLISH))}") }
}
@Composable
private fun ColumnScope.RemindSheet(message: Message, close: () -> Unit) {
    val stage = LocalStage.current; val now = stage.model.now(); val today = now.toLocalDate()
    SheetTitle("Remind me of this message")
    val all = listOf("In an hour" to now.plusHours(1)) + (if (now.hour < 19) listOf("This evening at 20:00" to today.atTime(20, 0).atZone(now.zone)) else emptyList()) + listOf("Tomorrow at 9:00" to today.plusDays(1).atTime(9, 0).atZone(now.zone), "In a week" to now.plusWeeks(1))
    all.forEachIndexed { at, (name, time) -> MenuRow(Symbols.Bell, name, at == all.lastIndex) { stage.model.remind(message, time.toInstant().toEpochMilli()); stage.outside.say("You will be reminded"); close() } }
}

/** What is strange about a message, in plain words. */
@Composable
fun DangerScreen(key: String) {
    val stage = LocalStage.current; val model = stage.model; var gone by remember { mutableStateOf(false) }; var open by rememberSaveable { mutableStateOf(false) }
    val message by produceState<Message?>(null, key) { value = model.some(key); gone = value == null }; val now = message
    if (gone) { LaunchedEffect(Unit) { stage.back() }; return }
    if (now == null) return
    val trap = remember(now) { Traps.look(now.text, false, model.company(now.number)) }; val name = model.name(now.thread, now.number); val company = model.company(now.number)
    LaunchedEffect(Unit) { model.read(now.thread) }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Messages", stage.back, bottom = 110.dp) {
            Row(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) { Face(listOf(now.number), 42.dp); Column(Modifier.weight(1f)) { Label(name, Yiu.row); Label(if (company) "Anyone can use this name" else "Not in Contacts", Yiu.text(14, 19), Yiu.colors.muted) } }
            Column(Modifier.fillMaxWidth().padding(top = 6.dp).clip(CardShape).background(Color(0xFF5B1420)).padding(horizontal = 18.dp, vertical = 16.dp)) {
                Label(if (trap?.sure == true) "This may be a trap" else "Be careful", Yiu.text(20, 26, 600), Color.White, Modifier.semantics { heading() })
                Label(when { trap?.sure == true -> "The link leads somewhere else than it says."; trap?.opens?.isEmpty() == true -> "This link hides where it goes."; else -> "You don’t know the sender. Look at the address before you open it." } + " The phone checked this itself, nothing was sent anywhere.", Yiu.text(16, 23), Color.White, Modifier.padding(top = 4.dp))
            }
            Label(now.text.trim(), size(), modifier = Modifier.padding(top = 18.dp).fillMaxWidth(.9f).clip(RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp)).background(Yiu.colors.surface).padding(horizontal = 16.dp, vertical = 12.dp))
            Label(Say.at(now.at, model, stage.outside.h24), Yiu.text(13, 18), Yiu.colors.muted, Modifier.padding(start = 8.dp, top = 2.dp, bottom = 14.dp))
            if (trap != null) YiuCard { Pair2("The link says", trap.says, false); Pair2("It really opens", trap.opens.ifEmpty { "Nobody can tell before" }, true) }
            Spacer(Modifier.height(8.dp))
            if (!open) Box(Modifier.fillMaxWidth(), Alignment.Center) { TextButton("Show what I can do") { open = true } }
            else YiuCard { if (!company) MenuRow(Symbols.Check, "I know this sender", second = "Add to Contacts") { model.trust(now.thread); stage.outside.person(now.number) }; MenuRow(Symbols.Message, "Show the whole conversation") { stage.go("chat ${now.thread}") }; MenuRow(Symbols.Globe, "Open the link anyway", true) { trap?.let { stage.outside.web(it.link) } } }
        }
        Row(Modifier.align(Alignment.BottomCenter).background(Yiu.colors.background).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp)) { WideButton("Delete", Modifier.weight(1f), false) { model.delete(now.thread); stage.back() }; WideButton("Block and delete", Modifier.weight(1.6f)) { model.block(now.thread); model.delete(now.thread); stage.back() } }
    }
}
@Composable
private fun Pair2(title: String, text: String, last: Boolean) = Column(Modifier.fillMaxWidth().rowLine(last).padding(vertical = 9.dp)) { Label(title, Yiu.second, Yiu.colors.muted); Label(text, Yiu.row) }
