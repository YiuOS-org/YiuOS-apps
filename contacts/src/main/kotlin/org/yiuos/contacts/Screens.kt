package org.yiuos.contacts

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.yiuos.shared.*

/** An app that may read contacts. */
class Reader(val name: String, val app: String, val ours: Boolean)

/** What the screens need from Android. */
interface Outside {
    /** Contacts may be read. */ val allowed: Boolean
    /** Calls and messages may be looked at. */ val talks: Boolean
    fun allow()
    fun allowTalks()
    fun call(number: String)
    fun write(numbers: List<String>)
    fun mail(addresses: List<String>)
    fun web(address: String)
    fun map(address: String)
    fun day(day: String)
    /** All calls with [number], in Phone. */ fun calls(number: String)
    /** How many photos Gallery has of this person, or null if nobody can tell. */ suspend fun photos(person: Person): Int?
    fun openPhotos(person: Person)
    /** People as a file, for another app. [name] is the name of the file. */ fun share(people: List<Person>, name: String)
    fun pickPhoto(done: (ByteArray) -> Unit)
    fun pickTone(now: String, done: (String) -> Unit)
    fun toneName(tone: String): String
    fun showOnHome(person: Person)
    fun scan()
    /** Where a contact can be saved, with its name. */ fun stores(): List<Pair<String, String>>
    /** "file" or "sim". */ fun bring(from: String)
    fun bringLocked(password: String)
    fun saveFile()
    fun saveLocked(password: String)
    fun readers(): List<Reader>
    fun openReader(app: String)
    fun copy(text: String)
    fun say(text: String)
    suspend fun picture(link: String): ImageBitmap?
}

val Green = Color(0xFF2C7A52)
class Stage(val model: ContactsModel, val outside: Outside, val go: (String) -> Unit, val back: () -> Unit)
val LocalStage = staticCompositionLocalOf<Stage> { error("no stage") }

/** The picture of a person, or the first letter. */
@Composable
fun Face(person: Person?, size: Dp, always: Boolean = false) {
    val stage = LocalStage.current; val link = person?.photo?.takeIf { always || stage.model.state.options.pictures }.orEmpty()
    val picture by produceState<ImageBitmap?>(null, link) { value = if (link.isEmpty()) null else stage.outside.picture(link) }
    FaceOf(person, size, picture)
}

/** [asked] is a place to open from outside: "person KEY", "edit KEY", "new NUMBER" with a name and an email in new lines, "touch", "me". */
@Composable
fun ContactsScreens(model: ContactsModel, outside: Outside, asked: MutableState<String?> = remember { mutableStateOf(null) }) {
    var way by rememberSaveable { mutableStateOf(listOf("main")) }; val kept = rememberPlaces(way); var forward by remember { mutableStateOf(true) }
    fun back() { if (way.size > 1) { forward = false; way = way.dropLast(1) } }
    val stage = remember(model, outside) { Stage(model, outside, { forward = true; way = way + it }, ::back) }
    LaunchedEffect(asked.value) { val ask = asked.value ?: return@LaunchedEffect; asked.value = null; forward = true; way = if (ask == "main") listOf(ask) else if (ask.substringBefore(' ').substringBefore('\n') in PLACES) listOf("main", if (ask == "twice") "tidy" else ask) else way }
    CompositionLocalProvider(LocalStage provides stage) { Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
        BackHandler(way.size > 1) { back() }
        AnimatedContent(way.last(), Modifier.fillMaxSize(), transitionSpec = { Motion.screenIn(forward) togetherWith Motion.screenOut(forward) using null }, label = "screen") { place ->
            Box(Modifier.fillMaxSize().background(Yiu.colors.background).onlyWhile { way.last() == place }) { kept.SaveableStateProvider(place) {
                val rest = place.substringAfter(' ', "")
                when (place.substringBefore(' ').substringBefore('\n')) {
                    "main" -> MainScreen()
                    "person" -> model.person(rest).let { if (it != null) PersonScreen(it) else if (model.ready) LaunchedEffect(Unit) { back() } }
                    "edit" -> model.person(rest)?.let { EditScreen(it, "") }
                    "new" -> EditScreen(null, rest)
                    "group" -> GroupScreen(rest)
                    "groups" -> GroupsScreen()
                    "members" -> PickPeople("Who is in $rest", "Save", model.members(rest).map { it.key }.toSet()) { model.members(rest, it); back() }
                    "touch" -> TouchScreen()
                    "tidy", "twice" -> TidyScreen()
                    "list" -> ListScreen(rest)
                    "me" -> CardScreen()
                    "details" -> DetailsScreen()
                    "settings" -> SettingsScreen()
                    "readers" -> ReadersScreen()
                }
            } }
        }
        UndoBar(model.undoable, model::undo) { model.undoable = null }
    } }
}
private val PLACES = setOf("person", "edit", "new", "touch", "tidy", "twice", "me", "settings", "group")

/** One person in a list. */
@Composable
fun PersonRow(person: Person, last: Boolean = false, second: String = LocalStage.current.model.second(person), size: Dp = 44.dp, hold: (() -> Unit)? = null, end: (@Composable RowScope.() -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val stage = LocalStage.current
    Row(Modifier.fillMaxWidth().rowLine(last), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Row(Modifier.weight(1f).combinedClickable(role = Role.Button, onLongClickLabel = if (hold != null) "More" else null, onLongClick = hold) { onClick?.invoke() ?: stage.go("person ${person.key}") }.heightIn(min = 60.dp).padding(vertical = 7.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Face(person, size); Column(Modifier.weight(1f)) { Label(person.shown, Yiu.row, lines = 1); if (second.isNotEmpty()) Label(second, Yiu.second, Yiu.colors.muted, lines = 1) }
            if (end == null) Symbol(Symbols.Forward, 18.dp, Yiu.colors.muted)
        }
        end?.invoke(this)
    }
}
@Composable
fun Tile(symbol: Symbols, back: Color, ink: Color, size: Dp = 44.dp) = Box(Modifier.size(size).clip(RoundedCornerShape(14.dp)).background(back), Alignment.Center) { Symbol(symbol, 22.dp, ink) }
/** A card with a coloured sign that leads somewhere. */
@Composable
fun SignCard(symbol: Symbols, back: Color, ink: Color, title: String, second: String, onClick: (() -> Unit)?) = Row(
    Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(24.dp)).background(Yiu.colors.surface).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) { Tile(symbol, back, ink); Column(Modifier.weight(1f)) { Label(title, Yiu.row); if (second.isNotEmpty()) Label(second, Yiu.second, Yiu.colors.muted) }; if (onClick != null) Symbol(Symbols.Forward, 18.dp, Yiu.colors.muted) }

private fun LazyListScope.people(all: List<Person>, key: String, hold: (Person) -> Unit) = items(all.size, { "$key${all[it].key}" }, { "person" }) { at -> Box(Modifier.inCard(at == 0, at == all.lastIndex).padding(horizontal = 16.dp).padding(top = if (at == 0) 4.dp else 0.dp, bottom = if (at == all.lastIndex) 4.dp else 0.dp)) { PersonRow(all[at], at == all.lastIndex, hold = { hold(all[at]) }) } }

@Composable
private fun MainScreen() {
    val stage = LocalStage.current; val model = stage.model; val list = rememberLazyListState(); val scope = rememberCoroutineScope()
    var words by rememberSaveable { mutableStateOf("") }; var group by rememberSaveable { mutableStateOf("All") }; var held by remember { mutableStateOf<String?>(null) }
    val groups = remember(model.people) { listOf("All") + model.groups.filter { model.members(it).isNotEmpty() } + listOf("Without a group").filter { model.members("").isNotEmpty() && model.people.any { it.groups.isNotEmpty() } } }
    if (group !in groups) group = "All"
    val plain = words.isBlank() && group == "All"
    val parts = remember(model.people, words, group) { model.find(words).filter { group == "All" || if (group == "Without a group") it.groups.isEmpty() else group in it.groups }.groupBy(model::letter).toList() }
    val stars = remember(model.people) { model.people.filter { it.star } }; val headline = remember(model.people, model.now().toLocalDate()) { model.headline() }
    // What stands above the first letter, to know where a letter begins.
    val above = 3 + (if (!stage.outside.allowed) 1 else 0) + if (plain) (if (stars.isNotEmpty()) 1 else 0) + (if (headline != null) 1 else 0) else 0
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding(), list, PaddingValues(start = 16.dp, end = 16.dp, bottom = 120.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
            item { Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 8.dp, bottom = 8.dp).heightIn(min = 52.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Label("Contacts", Yiu.title, modifier = Modifier.weight(1f).semantics { heading() }, lines = 1); RoundButton(Symbols.Code, "Scan a card") { stage.outside.scan() }; RoundButton(Symbols.Settings, "Settings") { stage.go("settings") } } }
            item { SearchField(words, "Name, number, place, note", { words = it }, Modifier.semantics { contentDescription = "Search" }) }
            item { if (groups.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 10.dp), Arrangement.spacedBy(8.dp)) { for (name in groups) Chip(name, group == name, Yiu.colors.control) { group = name } } else Spacer(Modifier.height(10.dp)) }
            if (!stage.outside.allowed) item { LinkCard("Let Contacts see your contacts", "They stay on this phone") { stage.outside.allow() } }
            if (plain && stars.isNotEmpty()) item { Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(24.dp)).background(Yiu.colors.surface).horizontalScroll(rememberScrollState()).padding(8.dp)) { for (person in stars) Column(Modifier.width(if (stars.size < 5) 78.dp else 74.dp).clip(RoundedCornerShape(20.dp)).combinedClickable(role = Role.Button, onLongClickLabel = "More", onLongClick = { held = person.key }) { stage.go("person ${person.key}") }.padding(vertical = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) { Face(person, 56.dp); Label(person.first, Yiu.text(14, 18, 600).capped(), lines = 1) } } }
            if (plain && headline != null) item { SignCard(Symbols.Gift, Color(0xFFFBE0D2), Color(0xFF7A2A08), headline.first, headline.second) { stage.go("touch") } }
            for ((letter, all) in parts) { item(letter, "letter") { Label(letter, Yiu.section, modifier = Modifier.padding(start = 6.dp, top = 14.dp, bottom = 10.dp).semantics { heading() }) }; people(all, "p") { held = it.key } }
            if (parts.isEmpty() && stage.outside.allowed && model.ready) item { Nothing(if (model.people.isEmpty()) "No contacts yet. Tap + to write the first one, or bring them in from Settings." else "Nobody was found") }
        }
        if (plain && parts.size > 5) Letters(parts.map { it.first }, Modifier.align(Alignment.CenterEnd)) { at -> scope.launch { list.scrollToItem(above + parts.take(at).sumOf { it.second.size + 1 }) } }
        Box(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 22.dp, bottom = 24.dp).size(64.dp).tapped(RoundedCornerShape(24.dp), Yiu.colors.accent) { stage.go("new") }.semantics { contentDescription = "New contact" }, Alignment.Center) { Symbol(Symbols.Plus, 28.dp, Color.White) }
        Sheets(held, { held = null }) { key -> val person = model.person(key); if (person != null) {
            SheetTitle(person.shown); person.numbers.firstOrNull()?.let { line -> MenuRow(Symbols.Phone, "Call") { held = null; stage.outside.call(line.text) }; MenuRow(Symbols.Message, "Message") { held = null; stage.outside.write(listOf(line.text)) } }
            MenuRow(Symbols.Star, if (person.star) "Take out of favourites" else "Add to favourites") { held = null; model.save(person.copy(star = !person.star), null) }; MenuRow(Symbols.Share, "Share") { held = null; stage.outside.share(listOf(person), person.shown) }; MenuRow(Symbols.Delete, "Delete", true, Yiu.colors.danger, "30 days in the bin") { held = null; model.remove(listOf(person)) }
        } }
    }
}

/** The first letters at the edge. A finger that slides over them moves the list. */
@Composable
private fun Letters(all: List<String>, modifier: Modifier, go: (Int) -> Unit) {
    val now by rememberUpdatedState(go); val size by rememberUpdatedState(all.size)
    Column(modifier.safeDrawingPadding().padding(top = 130.dp, bottom = 70.dp).width(18.dp).fillMaxHeight().clearAndSetSemantics { }.pointerInput(Unit) { awaitEachGesture {
        var last = -1; fun at(y: Float) { val new = (y / this@pointerInput.size.height * size).toInt().coerceIn(0, size - 1); if (new != last) { last = new; now(new) } }
        val down = awaitFirstDown(); at(down.position.y); down.consume()
        while (true) { val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break; if (!change.pressed) break; at(change.position.y); change.consume() }
    } }, Arrangement.SpaceEvenly, Alignment.CenterHorizontally) { for (letter in all) Label(letter, Yiu.text(10, 12, 700).capped(), Yiu.colors.muted, align = TextAlign.Center, lines = 1) }
}

/** Chooses several people. */
@Composable
fun PickPeople(title: String, button: String, start: Set<String>, done: (List<Person>) -> Unit) {
    val stage = LocalStage.current; val model = stage.model; var words by rememberSaveable { mutableStateOf("") }; var on by rememberSaveable { mutableStateOf(start.toList()) }; val all = remember(words, model.people) { model.find(words) }
    Box(Modifier.fillMaxSize()) {
        Page(bottom = 120.dp) {
            item { BackLink("Cancel", stage.back); Label(title, Yiu.title, modifier = Modifier.padding(start = 6.dp, bottom = 10.dp).semantics { heading() }) }
            item { SearchField(words, "Name, number, place, note", { words = it }, Modifier.padding(bottom = 12.dp).semantics { contentDescription = "Search" }) }
            items(all.size, { all[it].key }) { at -> val person = all[at]; val chosen = person.key in on; Box(Modifier.inCard(at == 0, at == all.lastIndex).padding(horizontal = 16.dp)) { Row(Modifier.fillMaxWidth().rowLine(at == all.lastIndex).toggleable(chosen, role = Role.Checkbox) { on = if (chosen) on - person.key else on + person.key }.heightIn(min = 60.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Face(person, 40.dp); Label(person.shown, Yiu.row, modifier = Modifier.weight(1f), lines = 1); TickBox(chosen) } } }
            if (all.isEmpty()) item { Nothing("Nobody was found") }
        }
        SaveBar(button, stage.back) { done(model.people.filter { it.key in on }) }
    }
}
