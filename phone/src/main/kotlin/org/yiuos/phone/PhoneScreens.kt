package org.yiuos.phone
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.yiuos.shared.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.MonthDay
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the screens need from Android. */
interface Outside {
    /** This is the phone app of the phone. */ val main: Boolean
    /** Contacts and calls may be read. */ val allowed: Boolean
    val h24: Boolean
    /** How many SIM cards are in. */ val sims: Int
    /** Only when Phone is part of YiuOS. */ val system: Boolean
    fun becomeMain()
    fun allow()
    /** [sim] is 1 or 2, or 0 for the only one. */ fun call(number: String, sim: Int)
    /** Help is called without asking anything. */ fun urgent(number: String): Boolean
    fun voicemail()
    fun write(number: String, text: String = "")
    fun mail(address: String)
    fun web(address: String)
    fun map(address: String)
    fun day(day: String)
    fun shareCard(person: Person)
    fun pickPhoto(done: (ByteArray) -> Unit)
    fun pickTone(now: String, done: (String) -> Unit)
    fun toneName(tone: String): String
    fun showOnHome(person: Person)
    /** Where a contact can be saved, with its name. */ fun stores(): List<Pair<String, String>>
    /** "forward" or "voicemail" in the settings of the phone. */ fun settings(what: String)
    /** "file" or "sim". */ fun bring(from: String)
    fun saveFile()
    fun sellersFile()
    fun loud(done: () -> Unit)
    fun copy(text: String)
    fun beep(key: Char)
    fun say(text: String)
    suspend fun picture(link: String): ImageBitmap?
}

val Green = Color(0xFF1C7A48)
class Stage(val model: PhoneModel, val outside: Outside, val go: (String) -> Unit, val back: () -> Unit, val call: (String) -> Unit)
val LocalStage = staticCompositionLocalOf<Stage> { error("no stage") }

object Say {
    fun time(at: Long, model: PhoneModel, h24: Boolean): String = Instant.ofEpochMilli(at).atZone(model.now().zone).format(DateTimeFormatter.ofPattern(if (h24) "H:mm" else "h:mm a", Locale.ENGLISH))
    fun day(day: LocalDate, today: LocalDate): String = when (day) { today -> "Today"; today.minusDays(1) -> "Yesterday"; today.plusDays(1) -> "Tomorrow"; else -> day.format(DateTimeFormatter.ofPattern(if (day > today.minusDays(7) && day < today) "EEEE" else if (day.year == today.year) "EEEE d MMMM" else "d MMMM yyyy", Locale.ENGLISH)) }
    fun at(at: Long, model: PhoneModel, h24: Boolean) = day(Instant.ofEpochMilli(at).atZone(model.now().zone).toLocalDate(), model.now().toLocalDate()) + ", " + time(at, model, h24)
    fun length(seconds: Long, long: Boolean = false): String { val m = (seconds + 30) / 60; return if (seconds < 60) "$seconds s" else if (m < 60) if (long) "$m minute${if (m == 1L) "" else "s"}" else "$m min" else "${m / 60} h ${m % 60} min" }
    /** "--06-03" as "3 June". */
    fun date(text: String): String { val day = Cards.day(text); if (day.isEmpty()) return ""; val out = DateTimeFormatter.ofPattern(if (day.startsWith("--")) "d MMMM" else "d MMMM yyyy", Locale.ENGLISH); return if (day.startsWith("--")) MonthDay.parse(day).format(DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)) else LocalDate.parse(day).format(out) }
}

/** The picture of a person, or the first letter. */
@Composable
fun Face(person: Person?, size: Dp, unknown: String = "?") {
    val outside = LocalStage.current.outside; val link = person?.photo.orEmpty()
    val picture by produceState<ImageBitmap?>(null, link) { value = if (link.isEmpty()) null else outside.picture(link) }
    FaceOf(person, size, picture, unknown)
}
@Composable
fun FaceOf(person: Person?, size: Dp, picture: ImageBitmap?, unknown: String = "?") = Box(Modifier.size(size).clip(CircleShape).background(if (person == null) Color(0xFF6C707C) else Color(person.color)).clearAndSetSemantics { }, Alignment.Center) {
    if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    else { val big = size.value * .43f; Label(if (person == null) unknown else person.shown.trim().let { String(Character.toChars(it.codePointAt(0))) }.uppercase().let { if (it[0].isLetter() || it.length > 1) it else "#" }, Yiu.text(1, 1, 600).copy(fontSize = (big / androidx.compose.ui.platform.LocalDensity.current.fontScale).sp, lineHeight = (big * 1.2f / androidx.compose.ui.platform.LocalDensity.current.fontScale).sp), Color.White) }
}

/** [asked] is what to open from outside: "Recents", "Contacts", "dial 123", "person KEY", or "new 123", then in new lines a name and an email. */
@Composable
fun PhoneScreens(model: PhoneModel, outside: Outside, asked: MutableState<String?> = remember { mutableStateOf(null) }) {
    var way by rememberSaveable { mutableStateOf(listOf("main")) }; val kept = rememberPlaces(way)
    var tab by rememberSaveable { mutableStateOf("Keypad") }
    var typed by rememberSaveable { mutableStateOf("") }
    var forward by remember { mutableStateOf(true) }
    var asks by remember { mutableStateOf<String?>(null) }
    fun back() { if (way.size > 1) { forward = false; way = way.dropLast(1) } }
    fun call(number: String) { val sim = model.sim(number); if (Numbers.clean(number).isEmpty()) return; if (outside.sims < 2 || outside.urgent(number)) outside.call(number, 0) else if (sim > 0) outside.call(number, sim) else asks = number }
    val stage = remember(model, outside) { Stage(model, outside, { forward = true; way = way + it }, ::back, ::call) }
    LaunchedEffect(asked.value) {
        val ask = asked.value ?: return@LaunchedEffect
        asked.value = null; forward = true
        when { ask in listOf("Keypad", "Recents", "Contacts") -> { tab = ask; way = listOf("main") }; ask.startsWith("dial ") -> { typed = ask.drop(5); tab = "Keypad"; way = listOf("main") }; ask == "card" || ask.startsWith("person ") || ask.startsWith("edit ") || ask.startsWith("number ") || ask.startsWith("new") -> way = listOf("main", ask) }
    }
    CompositionLocalProvider(LocalStage provides stage) {
        Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
            BackHandler(way.size > 1) { back() }
            BackHandler(way.size == 1 && tab == "Keypad" && typed.isNotEmpty()) { typed = "" }
            AnimatedContent(way.last(), Modifier.fillMaxSize(), transitionSpec = { Motion.screenIn(forward) togetherWith Motion.screenOut(forward) using null }, label = "screen") { place ->
                Box(Modifier.fillMaxSize().background(Yiu.colors.background).onlyWhile { way.last() == place }) { kept.SaveableStateProvider(place) {
                    when {
                        place == "main" -> MainScreen(tab, { tab = it }, typed) { typed = it }
                        place == "search" -> SearchScreen()
                        place.startsWith("person ") -> model.person(place.drop(7)).let { if (it != null) PersonScreen(it) else if (model.ready) LaunchedEffect(Unit) { back() } }
                        place.startsWith("number ") -> NumberScreen(place.drop(7))
                        place.startsWith("new") -> EditScreen(null, place.drop(3))
                        place.startsWith("edit ") -> model.person(place.drop(5))?.let { EditScreen(it, "") }
                        place == "me" -> MyCardScreen()
                        place == "twice" -> TwiceScreen()
                        place == "settings" -> SettingsScreen()
                        place == "blocked" -> BlockedScreen()
                        place == "quick" -> QuickScreen()
                        place == "speed" -> SpeedScreen()
                        place == "card" -> CardScreen()
                        place == "sims" -> SimsScreen()
                        place == "bin" -> BinScreen()
                    }
                } }
            }
            Sheets(asks, { asks = null }) { number ->
                SheetTitle("Call ${model.name(number)} with")
                model.state.options.sims.forEachIndexed { at, name -> MenuRow(Symbols.Sim, name, second = "SIM ${at + 1}") { asks = null; outside.call(number, at + 1) } }
                model.who(number)?.let { Label("You can choose one for ${it.shown} on the page about this person.", Yiu.second, Yiu.colors.muted, Modifier.padding(vertical = 10.dp)) }
            }
        }
    }
}

@Composable
private fun MainScreen(tab: String, choose: (String) -> Unit, typed: String, type: (String) -> Unit) {
    val model = LocalStage.current.model; val covered = remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalCovered provides covered) { Box(Modifier.fillMaxSize()) {
        AnimatedContent(tab, Modifier.fillMaxSize(), transitionSpec = { Motion.tabIn togetherWith Motion.tabOut using null }, label = "part") { part -> Box(Modifier.fillMaxSize().onlyWhile { tab == part }) { when (part) { "Recents" -> RecentsScreen(); "Contacts" -> ContactsScreen(); else -> KeypadScreen(typed, type) } } }
        AnimatedVisibility(!covered.value, Modifier.align(Alignment.BottomCenter), enter = fadeIn(tween(Motion.QUICK)), exit = fadeOut(tween(90))) { FloatingTabs(listOf(Tab("Keypad", Symbols.Pads), Tab("Recents", Symbols.Clock), Tab("Contacts", Symbols.User)), tab) { choose(it) } }
        UndoBar(model.undoable, model::undo) { model.undoable = null }
    } }
}
@Composable
private fun Header(title: String, content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 4.dp).heightIn(min = 60.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Label(title, Yiu.title, modifier = Modifier.weight(1f).semantics { heading() }, lines = 1); content() }
@Composable
fun Top(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(horizontal = 16.dp), content = content)
/** Says what is missing before the app can work, with the button for it. */
@Composable
private fun Missing(): Boolean {
    val out = LocalStage.current.outside
    if (!out.main) LinkCard("Make this your phone app", "To answer calls and see who called") { out.becomeMain() } else if (!out.allowed) LinkCard("Let Phone see your contacts", "They stay on this phone") { out.allow() } else return false
    return true
}

// Keypad

@Composable
private fun KeypadScreen(typed: String, type: (String) -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val big = maxHeight > 700.dp; val key = if (big) 62.dp else 50.dp
        Top {
            Header("Phone") { RoundButton(Symbols.Search, "Search") { stage.go("search") }; RoundButton(Symbols.Settings, "Settings") { stage.go("settings") } }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (typed.isEmpty()) { if (!Missing()) Label("Type a number or a name.", Yiu.body, Yiu.colors.muted, Modifier.padding(6.dp)) }
                else {
                    val found = remember(typed, model.people, model.calls) { model.typed(typed).take(12) }
                    if (found.isNotEmpty()) YiuCard(Modifier.padding(top = 8.dp)) { found.forEachIndexed { at, one ->
                        Row(Modifier.fillMaxWidth().rowLine(at == found.lastIndex).clickable(role = Role.Button) { stage.call(one.number) }.semantics(mergeDescendants = true) { contentDescription = "Call ${one.person.shown}" }.heightIn(min = 60.dp).padding(vertical = 5.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                            Face(one.person, 44.dp)
                            Column(Modifier.weight(1f)) {
                                val name = one.person.shown; val part = one.part
                                BasicTextLine(androidx.compose.ui.text.buildAnnotatedString { append(name); if (part != null) addStyle(androidx.compose.ui.text.SpanStyle(Yiu.colors.accentInk), part.first, minOf(part.last + 1, name.length)) })
                                Label(model.nice(one.number), Yiu.second, Yiu.colors.muted, lines = 1)
                            }
                            Symbol(Symbols.Phone, color = Yiu.colors.accentInk)
                        }
                    } } else if (Numbers.clean(typed).length > 2 && model.who(typed) == null) YiuCard(Modifier.padding(top = 8.dp)) { MenuRow(Symbols.Plus, "Add to Contacts") { stage.go("new $typed") }; MenuRow(Symbols.Message, "Write a message", last = true) { out.write(typed) } }
                }
            }
            Row(Modifier.fillMaxWidth().height(if (big) 56.dp else 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp))
                val shown = if (typed.length > 2) model.nice(typed) else typed
                OneLine(shown, digits(40, 48), Yiu.colors.ink, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite; if (typed.isNotEmpty()) contentDescription = "Number $shown" })
                if (typed.isEmpty()) Box(Modifier.size(48.dp)) else Box(Modifier.size(48.dp).clip(CircleShape).combinedClickable(role = Role.Button, onLongClickLabel = "Delete all", onLongClick = { type("") }) { type(typed.dropLast(1)) }.semantics { contentDescription = "Delete the last digit" }, Alignment.Center) { Symbol(Symbols.DeleteLeft, color = Yiu.colors.muted) }
            }
            Pads(key, if (big) 8.dp else 5.dp, model.people.any { person -> person.name.any { it in 'Α'..'ω' } }, { out.beep(it); type((typed + it).take(40)) }) { digit ->
                when { digit == '0' -> type("$typed+".take(40)); typed.isNotEmpty() -> {}; digit == '1' -> out.voicemail(); digit in '2'..'9' -> model.state.options.speed[digit.digitToInt()]?.let(stage.call) ?: out.say("Nobody is on $digit yet. Look in Settings, Speed dial.") }
            }
            Row(Modifier.fillMaxWidth().padding(top = if (big) 10.dp else 7.dp), Arrangement.spacedBy(10.dp)) {
                val high = if (big) 62.dp else 54.dp
                fun go(sim: Int) { if (typed.isEmpty()) model.calls.firstOrNull { it.way == Way.Out && !it.hidden }?.let { type(it.number) } else out.call(typed, sim) }
                if (out.sims < 2) CallButton("Call", "", high) { go(0) } else model.state.options.sims.forEachIndexed { at, name -> CallButton(name, "SIM ${at + 1}", high) { go(at + 1) } }
            }
            Spacer(Modifier.navigationBarsPadding().height(if (big) 100.dp else 90.dp))
        }
    }
}
@Composable
private fun BasicTextLine(text: androidx.compose.ui.text.AnnotatedString) = androidx.compose.foundation.text.BasicText(text, style = Yiu.row.copy(color = Yiu.colors.ink), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
@Composable
private fun RowScope.CallButton(name: String, second: String, high: Dp, onClick: () -> Unit) = Row(Modifier.weight(1f).height(high).tapped(CircleShape, Green, onClick = onClick).semantics(mergeDescendants = true) { if (second.isNotEmpty()) contentDescription = "Call with $name" }, Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
    Symbol(Symbols.Phone, color = Color.White); Column { Label(name, Yiu.row.capped(), Color.White, lines = 1); if (second.isNotEmpty()) Label(second, Yiu.text(13, 16).capped(), Color.White, lines = 1) }
}
/** The twelve keys. [held] tells which one was held. */
@Composable
fun Pads(high: Dp, gap: Dp, greek: Boolean, tap: (Char) -> Unit, held: (Char) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(gap)) {
    for (line in listOf("123", "456", "789", "*0#")) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(gap)) { for (key in line) {
        val second = when (key) { '1' -> "voice"; '0' -> "+"; else -> Keys.letters(key) + if (greek && Keys.greek(key).isNotEmpty()) " " + Keys.greek(key) else "" }
        val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        Column(Modifier.weight(1f).height(high).bounce(touch).clip(RoundedCornerShape(26.dp)).background(Yiu.colors.surface).combinedClickable(touch, Press, role = Role.Button, onLongClick = { held(key) }) { tap(key) }.clearAndSetSemantics { contentDescription = if (key == '1') "1, hold for voicemail" else if (key == '0') "0, hold for plus" else "$key ${Keys.letters(key)}".trim(); role = Role.Button; onClick { tap(key); true }; onLongClick { held(key); true } }, Arrangement.Center, Alignment.CenterHorizontally) {
            Label("$key", digits(28, 29), lines = 1); Label(second, Yiu.text(if (greek) 11 else 12, 14, 600, .8.sp).capped(1f), Yiu.colors.muted, lines = 1)
        }
    } }
}

// Recents

@Composable
private fun RecentsScreen() {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside
    var kind by rememberSaveable { mutableStateOf("All") }; var open by rememberSaveable { mutableStateOf<Long?>(null) }
    var later by remember { mutableStateOf<String?>(null) }; var clear by remember { mutableStateOf(false) }
    val kinds = listOf("All", "Missed", "Unknown") + if (out.sims > 1) model.state.options.sims else emptyList()
    val days = remember(model.calls, model.people, kind, model.now().toLocalDate()) { Recents.rows(model.calls.filter { when (kind) { "All" -> true; "Missed" -> it.way == Way.Missed; "Unknown" -> model.who(it.number) == null; else -> it.sim == model.state.options.sims.indexOf(kind) + 1 } }, model.now().zone, model.code) }
    Box(Modifier.fillMaxSize()) {
        Top { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = TABS + 40.dp)) {
            item { Header("Recents") { RoundButton(Symbols.Search, "Search") { stage.go("search") }; RoundButton(Symbols.Settings, "Settings") { stage.go("settings") } } }
            item { Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), Arrangement.spacedBy(8.dp)) { for (name in kinds) Chip(name, kind == name) { kind = name; open = null } } }
            item { Missing() }
            for ((day, rows) in days) {
                item(key = "$day") { SectionTitle(Say.day(day, model.now().toLocalDate())) }
                items(rows.size, { rows[it].first.id }) { at -> Piece(at, rows.size) { CallRow(rows[at], at == rows.lastIndex, open == rows[at].first.id, { open = if (open == rows[at].first.id) null else rows[at].first.id }) { later = rows[at].first.number } } }
            }
            if (days.isEmpty() && out.allowed) item { Label("No calls here", Yiu.body, Yiu.colors.muted, Modifier.fillMaxWidth().padding(top = 30.dp), align = TextAlign.Center) }
            if (days.isNotEmpty() && kind == "All") item { Box(Modifier.fillMaxWidth().padding(top = 12.dp), Alignment.Center) { TextButton("Delete all calls", Yiu.colors.muted) { clear = true } } }
        } }
        RemindSheet(later) { later = null }
        Sheets(if (clear) Unit else null, { clear = false }) { SheetTitle("Delete all calls?"); Label("They are gone for good. Contacts stay.", Yiu.body, Yiu.colors.muted); WideButton("Delete ${model.calls.size}", Modifier.padding(top = 14.dp)) { clear = false; model.forget(model.calls) }; WideButton("Keep", Modifier.padding(top = 8.dp), main = false) { clear = false } }
    }
}
/** One row of a card in a long list. */
@Composable
fun Piece(at: Int, count: Int, content: @Composable () -> Unit) { val top = if (at == 0) 24.dp else 0.dp; val low = if (at == count - 1) 24.dp else 0.dp; Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, low, low)).background(Yiu.colors.surface).padding(horizontal = 16.dp)) { content() } }

private fun Way.symbol() = when (this) { Way.In -> Symbols.Incoming; Way.Out -> Symbols.Outgoing; Way.Stopped -> Symbols.Block; else -> Symbols.Missed }
@Composable
private fun CallRow(row: Row, last: Boolean, open: Boolean, flip: () -> Unit, remind: () -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val call = row.first; val person = model.who(call.number); val name = model.name(call.number)
    Column(Modifier.fillMaxWidth().rowLine(last)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable(role = Role.Button, onClick = flip).semantics(mergeDescendants = true) { onClick("More about $name") { flip(); true } }.heightIn(min = 64.dp).padding(vertical = 5.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Face(person, 44.dp)
                Column(Modifier.weight(1f)) {
                    Label(name + if (row.calls.size > 1) " (${row.calls.size})" else "", Yiu.row, if (row.missed) Yiu.colors.danger else Yiu.colors.ink, lines = 1)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Symbol(call.way.symbol(), 17.dp, if (row.missed) Yiu.colors.danger else Yiu.colors.muted)
                        val about = if (model.seller(call.number)) "Said to be a seller" else when (call.way) { Way.Missed -> "Missed"; Way.Declined -> "Declined"; Way.Stopped -> "Stopped"; else -> if (call.seconds == 0L) "No answer" else Say.length(call.seconds) }
                        Label(listOfNotNull(Say.time(call.at, model, out.h24), about, if (out.sims > 1 && call.sim == 2) model.state.options.sims[1] else null).joinToString(", "), Yiu.second, Yiu.colors.muted, lines = 1)
                    }
                }
            }
            if (!call.hidden) Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { stage.call(call.number) }.semantics { contentDescription = "Call $name" }, Alignment.Center) { Symbol(Symbols.Phone, color = Yiu.colors.accentInk) }
        }
        AnimatedVisibility(open, enter = fadeIn(tween(Motion.QUICK)), exit = fadeOut(tween(90))) { Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), Arrangement.spacedBy(5.dp)) {
            @Composable fun act(symbol: Symbols, name: String, onClick: () -> Unit) = Column(Modifier.weight(1f).heightIn(min = 58.dp).tapped(RoundedCornerShape(20.dp), Yiu.colors.control, onClick = onClick), Arrangement.Center, Alignment.CenterHorizontally) { Symbol(symbol, 22.dp); Label(name, Yiu.text(13, 17, 600).capped(), lines = 1) }
            if (!call.hidden) { act(Symbols.Message, "Message") { out.write(call.number) }; act(Symbols.Bell, "Remind", remind); act(Symbols.User, "About") { stage.go(if (person != null) "person ${person.key}" else "number ${call.number}") }; if (model.blocked(call.number)) act(Symbols.Block, "Unblock") { model.free(call.number) } else act(Symbols.Block, "Block") { model.block(call.number); out.say("$name can’t call you now") } }
            act(Symbols.Delete, "Delete") { model.forget(row.calls) }
        } }
    }
}
@Composable
fun BoxScope.RemindSheet(number: String?, close: () -> Unit) { val stage = LocalStage.current; val model = stage.model
    Sheets(number, close) { who ->
        SheetTitle("Remind me to call ${model.name(who)}"); val now = model.now()
        val all = listOfNotNull("In 10 minutes" to now.plusMinutes(10), "In an hour" to now.plusHours(1), ("This evening" to now.with(LocalTime.of(19, 0))).takeIf { now.hour < 18 }, "Tomorrow morning" to now.plusDays(1).with(LocalTime.of(9, 0)))
        all.forEachIndexed { at, (name, time) -> MenuRow(Symbols.Bell, name, at == all.lastIndex, second = Say.time(time.toInstant().toEpochMilli(), model, stage.outside.h24)) { model.remind(who, time.toInstant().toEpochMilli()); close(); stage.outside.say("Phone reminds you") } }
    } }

// Contacts

@Composable
private fun ContactsScreen() {
    val stage = LocalStage.current; val model = stage.model; var words by rememberSaveable { mutableStateOf("") }; var group by rememberSaveable { mutableStateOf("All") }
    val groups = remember(model.people) { listOf("All") + (listOf("Family", "Friends", "Work") + model.people.map { it.group }).filter { it.isNotBlank() }.distinct() }
    val list = remember(model.people, words, group) { model.find(words).filter { group == "All" || it.group == group } }; val plain = words.isEmpty() && group == "All"
    val doubles = remember(model.people, model.state.apart) { model.doubles().size }
    Top { LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(bottom = TABS + 40.dp)) {
        item { Header("Contacts") { RoundButton(Symbols.Plus, "New contact") { stage.go("new") }; RoundButton(Symbols.Settings, "Settings") { stage.go("settings") } } }
        item { SearchField(words, "Name or number", { words = it }, Modifier.semantics { contentDescription = "Name or number" }) }
        item { Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 10.dp), Arrangement.spacedBy(8.dp)) { for (name in groups) Chip(name, group == name) { group = name } } }
        item { Missing() }
        if (plain) {
            val stars = model.people.filter { it.star }
            if (stars.isNotEmpty()) item { Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 10.dp), Arrangement.spacedBy(14.dp)) { for (person in stars) Column(Modifier.width(72.dp).clip(RoundedCornerShape(20.dp)).combinedClickable(role = Role.Button, onLongClickLabel = "About", onLongClick = { stage.go("person ${person.key}") }) { person.numbers.firstOrNull()?.let { stage.call(it.text) } ?: stage.go("person ${person.key}") }.semantics(mergeDescendants = true) { contentDescription = "Call ${person.shown}" }, Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) { Face(person, 62.dp); Label(person.shown.substringBefore(' '), Yiu.text(14, 20, 600).capped(), lines = 1) } } }
            item { YiuCard { LinkRow("My card", "Share your number as a QR code", symbol = Symbols.User, last = doubles == 0) { stage.go("me") }; if (doubles > 0) LinkRow(if (doubles == 1) "1 person is saved twice" else "$doubles people are saved twice", "Look and put them together", symbol = Symbols.Merge, last = true) { stage.go("twice") } } }
        }
        for ((letter, all) in list.groupBy { it.letter }) {
            item(key = letter) { Label(letter, Yiu.text(15, 20, 600), Yiu.colors.muted, Modifier.padding(start = 6.dp, top = 14.dp, bottom = 6.dp).semantics { heading() }) }
            items(all.size, { all[it].key }) { at -> Piece(at, all.size) { PersonRow(all[at], at == all.lastIndex) } }
        }
        if (list.isEmpty() && stage.outside.allowed) item { Label(if (model.people.isEmpty()) "No contacts yet" else "Nobody with this name", Yiu.body, Yiu.colors.muted, Modifier.fillMaxWidth().padding(top = 30.dp), align = TextAlign.Center) }
    } }
}
@Composable
fun PersonRow(person: Person, last: Boolean, second: String = "", call: Boolean = false, onClick: (() -> Unit)? = null) { val stage = LocalStage.current
    Row(Modifier.fillMaxWidth().rowLine(last), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(role = Role.Button) { onClick?.invoke() ?: stage.go("person ${person.key}") }.heightIn(min = 58.dp).padding(vertical = 5.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Face(person, 42.dp); Column(Modifier.weight(1f)) { Label(person.shown, Yiu.row, lines = 1); if (second.isNotEmpty()) Label(second, Yiu.second, Yiu.colors.muted, lines = 1) } }
        if (call && person.numbers.isNotEmpty()) Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { stage.call(person.numbers[0].text) }.semantics { contentDescription = "Call ${person.shown}" }, Alignment.Center) { Symbol(Symbols.Phone, color = Yiu.colors.accentInk) }
    } }

@Composable
private fun SearchScreen() {
    val stage = LocalStage.current; val model = stage.model; var words by rememberSaveable { mutableStateOf("") }; val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { delay(Motion.SCREEN.toLong()); focus.requestFocus() }
    val people = remember(words, model.people) { if (words.isBlank()) emptyList() else model.find(words).take(30) }
    val calls = remember(words, model.calls, model.people) { val text = plain(words.trim()); val digits = Numbers.clean(words); if (text.isEmpty()) emptyList() else model.calls.filter { text in plain(model.name(it.number)) || digits.length > 1 && digits in Numbers.clean(it.number) || model.notes(it.number).any { note -> text in plain(note.third) } }.take(30) }
    Top { BackLink("Phone", stage.back); SearchField(words, "Name, number or note", { words = it }, Modifier.focusRequester(focus).semantics { contentDescription = "Search" })
        LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(bottom = 40.dp)) {
            if (people.isNotEmpty()) { item { SectionTitle("People") }; items(people.size) { at -> Piece(at, people.size) { PersonRow(people[at], at == people.lastIndex, people[at].numbers.firstOrNull()?.let { model.nice(it.text) }.orEmpty(), true) } } }
            if (calls.isNotEmpty()) { item { SectionTitle("Calls") }; items(calls.size) { at -> Piece(at, calls.size) { val call = calls[at]; Row(Modifier.fillMaxWidth().rowLine(at == calls.lastIndex).clickable(role = Role.Button) { stage.go(model.who(call.number)?.let { "person ${it.key}" } ?: "number ${call.number}") }.heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) { Column { Label(model.name(call.number), Yiu.row, lines = 1); Label(callText(call, model, stage.outside.h24), Yiu.second, Yiu.colors.muted) } } } } }
            if (words.isNotBlank() && people.isEmpty() && calls.isEmpty()) item { Label("Nothing found", Yiu.body, Yiu.colors.muted, Modifier.fillMaxWidth().padding(top = 30.dp), align = TextAlign.Center) }
        } }
}
fun callText(call: Call, model: PhoneModel, h24: Boolean) = Say.at(call.at, model, h24) + ", " + when (call.way) { Way.Missed -> "missed"; Way.Declined -> "declined"; Way.Stopped -> "stopped"; else -> if (call.seconds == 0L) "no answer" else Say.length(call.seconds, true) }
@Composable
fun CallsCard(calls: List<Call>) { val stage = LocalStage.current; val model = stage.model; var all by rememberSaveable { mutableStateOf(false) }
    if (calls.isNotEmpty()) { SectionTitle("Calls"); YiuCard { val shown = if (all) calls.take(200) else calls.take(3); shown.forEachIndexed { at, call -> FactRow(call.way.symbol(), Say.at(call.at, model, stage.outside.h24), when (call.way) { Way.Missed -> "Missed"; Way.Declined -> "Declined"; Way.Stopped -> "Stopped"; else -> if (call.seconds == 0L) "No answer" else Say.length(call.seconds, true) }, at == shown.lastIndex && shown.size == calls.size) }; if (shown.size < calls.size && !all) MenuRow(Symbols.List, "See all ${calls.size}", last = true) { all = true } } }
    val notes = calls.firstOrNull()?.let { model.notes(it.number) }.orEmpty(); if (notes.isNotEmpty()) { SectionTitle("Notes from calls"); YiuCard { notes.take(20).forEachIndexed { at, note -> FactRow(Symbols.Edit, note.third, Say.at(note.second, model, stage.outside.h24), at == minOf(19, notes.lastIndex)) } } } }
