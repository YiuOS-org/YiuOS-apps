package org.yiuos.recorder

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.yiuos.shared.*

val Red = Color(0xFFD0342C)
val Languages = listOf("Find out" to "auto", "Greek" to "el", "English" to "en")

/** What the screens need from Android. */
interface Outside {
    /** Asks for the microphone if needed, then records. */ fun record()
    fun copy(text: String)
    fun shareText(text: String)
    fun share(id: String, from: Long, quality: Quality?, marks: Boolean)
    /** Copies all recordings to a folder the person picks. */ fun saveAll()
    /** Takes a sound from the phone. */ fun bring()
    /** The more exact model for speech is here. */ val better: Boolean
    fun getBetter()
    fun pickBetter()
    fun dropBetter()
    /** Where Android keeps its voices. */ fun voices()
    fun store()
}

class Stage(val model: RecorderModel, val outside: Outside, val go: (String) -> Unit, val back: () -> Unit)
val LocalStage = staticCompositionLocalOf<Stage> { error("no stage") }

/** [asked] is what to open from outside: "record", "play ID", or "say" with a text in the next lines. [front] is the screen that is open. */
@Composable
fun RecorderScreens(model: RecorderModel, outside: Outside, asked: MutableState<String?> = remember { mutableStateOf(null) }, front: (String) -> Unit = {}) {
    var way by rememberSaveable { mutableStateOf(listOf("main")) }; val kept = rememberPlaces(way); var forward by remember { mutableStateOf(true) }
    fun back() { if (way.size > 1) { forward = false; way = way.dropLast(1) } }
    val stage = remember(model, outside) { Stage(model, outside, { forward = true; way = way + it }, ::back) }
    LaunchedEffect(asked.value) { val ask = asked.value ?: return@LaunchedEffect; asked.value = null; if (way.last() != ask) { forward = true; way = if (ask == "main") listOf("main") else listOf("main", ask) } }
    // The recording can end by itself, or from its notice.
    LaunchedEffect(model.live == null) { if (model.live == null && way.last() == "record") back() }
    LaunchedEffect(way.last()) { front(way.last()); if (!way.last().startsWith("play") && !way.last().startsWith("cut") && model.play?.on != true) model.close() }
    CompositionLocalProvider(LocalStage provides stage) {
        Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
            BackHandler(way.size > 1) { back() }
            AnimatedContent(way.last(), Modifier.fillMaxSize(), transitionSpec = { Motion.screenIn(forward) togetherWith Motion.screenOut(forward) using null }, label = "screen") { place ->
                Box(Modifier.fillMaxSize().background(Yiu.colors.background).onlyWhile { way.last() == place }) { kept.SaveableStateProvider(place) {
                    val rest = place.substringAfter(' ', "")
                    when (place.substringBefore(' ').substringBefore('\n')) {
                        "main" -> MainScreen()
                        "record" -> RecordScreen()
                        "play" -> PlayScreen(rest)
                        "cut" -> CutScreen(rest)
                        "say" -> SayScreen(place.substringAfter('\n', ""))
                        "bin" -> BinScreen()
                        "settings" -> SettingsScreen()
                    }
                } }
            }
        }
    }
}

/** The sound as bars. [inside] tells which part of it has a colour. */
@Composable
fun Wave(levels: ByteArray, count: Int, high: Dp, on: Color, off: Color, modifier: Modifier = Modifier, marks: List<Float> = emptyList(), inside: (Float) -> Boolean) {
    val bars = remember(levels, count) { Levels.bars(levels, count) }
    Canvas(modifier.fillMaxWidth().height(high)) {
        val wide = 3.dp.toPx(); val step = (size.width - wide) / (count - 1)
        bars.forEachIndexed { i, bar -> val tall = (size.height * bar / 100f).coerceAtLeast(wide); drawRoundRect(if (inside(i / (count - 1f))) on else off, Offset(i * step, (size.height - tall) / 2), Size(wide, tall), CornerRadius(wide)) }
        for (mark in marks) drawRect(Color(0xFFE8842C), Offset(mark * (size.width - 2.dp.toPx()), -6.dp.toPx()), Size(2.dp.toPx(), size.height + 12.dp.toPx()))
    }
}

/** One of many rows that look like one card, also when only some of them are on the screen. */
@Composable
fun Modifier.inCard(first: Boolean, last: Boolean) = this.clip(RoundedCornerShape(if (first) 24.dp else 0.dp, if (first) 24.dp else 0.dp, if (last) 24.dp else 0.dp, if (last) 24.dp else 0.dp)).background(Yiu.colors.surface)

@Composable
fun Page(modifier: Modifier = Modifier, bottom: Dp = 24.dp, content: LazyListScope.() -> Unit) = LazyColumn(
    modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding(),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottom + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), content = content,
)

@Composable
private fun BoxScope.Below(high: Dp, content: @Composable BoxScope.() -> Unit) = Box(
    Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to Yiu.colors.background.copy(alpha = 0f), .46f to Yiu.colors.background)).navigationBarsPadding().height(high), Alignment.BottomCenter, content = content,
)

@Composable
private fun MainScreen() {
    val stage = LocalStage.current; val model = stage.model
    var typed by rememberSaveable { mutableStateOf("") }; var group by rememberSaveable { mutableStateOf("All") }; var picked by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }; var undo by remember { mutableStateOf<Set<String>?>(null) }
    val list = remember(model.tapes, typed, group) { model.shown(typed, group) }; val chosen = list.filter { it.id in picked }.map { it.id }.toSet(); val on = chosen.isNotEmpty()
    fun pick(id: String) { picked = if (id in picked) picked - id else picked + id }
    BackHandler(on) { picked = emptyList() }
    Box(Modifier.fillMaxSize()) {
        Page(bottom = 170.dp) {
            item("title") { if (on) ScreenTitle("${chosen.size} chosen") { RoundButton(Symbols.Close, "Stop choosing") { picked = emptyList() } } else ScreenTitle("Recorder") { RoundButton(Symbols.Speak, "Say a text") { stage.go("say") }; RoundButton(Symbols.Delete, "Bin") { stage.go("bin") }; RoundButton(Symbols.Settings, "Settings") { stage.go("settings") } } }
            item("search") { SearchField(typed, "Name, day, mark or word", { typed = it }, Modifier.semantics { contentDescription = "Search" }) }
            item("groups") { Row(Modifier.padding(top = 12.dp, bottom = 12.dp).fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (name in listOf("All") + model.options.groups) Chip(name, name == group) { group = name } } }
            itemsIndexed(list, key = { _, tape -> tape.id }) { i, tape -> TapeRow(tape, tape.id in picked, on, i == 0, i == list.lastIndex, { stage.go("play ${tape.id}") }) { pick(tape.id) } }
            item("end") { if (list.isEmpty()) Label(if (typed.isEmpty() && group == "All") "Nothing here yet. Tap the red button to record." else "Nothing here", color = Yiu.colors.muted, modifier = Modifier.fillMaxWidth().padding(vertical = 70.dp, horizontal = 20.dp), align = TextAlign.Center) else Label("Tap a name to choose it.", Yiu.second, Yiu.colors.muted, Modifier.padding(horizontal = 6.dp, vertical = 10.dp)) }
        }
        if (on) Below(130.dp) { Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 22.dp).clip(CircleShape).background(Yiu.colors.surface).padding(4.dp).fillMaxWidth()) {
            Act(Symbols.Share, "Share") { if (chosen.size == 1) sheet = "share ${chosen.first()}" else sheet = "one" }
            Act(Symbols.Edit, "Rename") { sheet = if (chosen.size == 1) "name ${chosen.first()}" else "one" }
            Act(Symbols.Tag, "Group") { sheet = "group" }
            Act(Symbols.Merge, "Join") { if (chosen.size > 1) { model.join(chosen); picked = emptyList() } else sheet = "two" }
            Act(Symbols.Delete, "Delete", Yiu.colors.danger) { undo = chosen; model.bin(chosen); picked = emptyList() }
        } } else Below(150.dp) {
            Column(Modifier.padding(bottom = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val live = model.live
                if (live != null) Row(Modifier.tapped(CircleShape, Red, onClick = { stage.go("record") }).height(64.dp).padding(horizontal = 26.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Box(Modifier.size(12.dp).clip(CircleShape).background(Color.White)); Label((if (live.paused || live.ringing) "Paused " else "Recording ") + time(live.length), digits(18, 24, 600), Color.White) }
                else Box(Modifier.size(80.dp).tapped(CircleShape, Red, onClick = stage.outside::record).semantics { contentDescription = "Record" }, Alignment.Center) { Box(Modifier.size(34.dp).clip(CircleShape).background(Color.White)) }
            }
        }
        val busy = model.busy; if (busy != null) Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 134.dp).clip(CircleShape).background(Yiu.colors.ink).padding(horizontal = 20.dp, vertical = 13.dp).semantics { liveRegion = LiveRegionMode.Polite }) { Label("$busy…", Yiu.button, Yiu.colors.background) }
        UndoBar(undo?.let { "${it.size} in the bin" }, { undo?.let(model::back); undo = null }, 134.dp) { undo = null }
        val fresh = model.fresh?.takeIf { model.find(it) != null }
        Sheets(sheet ?: fresh?.let { "fresh $it" }, { sheet = null; model.fresh = null }) { shown ->
            val id = shown.substringAfter(' ', "")
            when (shown.substringBefore(' ')) {
                "fresh" -> SavedSheet(id) { model.fresh = null }
                "share" -> ShareSheet(id) { sheet = null; picked = emptyList() }
                "name" -> NameSheet(id) { sheet = null; picked = emptyList() }
                "group" -> { SheetTitle("Group"); Groups(chosen.mapNotNull { model.find(it)?.group }.distinct().singleOrNull()) { name -> chosen.forEach { one -> model.change(one) { it.copy(group = name) } } }; WideButton("Done", Modifier.padding(top = 18.dp)) { sheet = null; picked = emptyList() } }
                else -> { SheetTitle(if (shown == "two") "Choose two or more to join" else "Choose only one for this"); WideButton("OK", Modifier.padding(top = 10.dp)) { sheet = null } }
            }
        }
    }
}

@Composable
private fun RowScope.Act(symbol: Symbols, name: String, color: Color = Yiu.colors.ink, act: () -> Unit) = Column(Modifier.weight(1f).heightIn(min = 54.dp).clip(CircleShape).clickable(onClick = act), Arrangement.Center, Alignment.CenterHorizontally) { Symbol(symbol, 23.dp, color); Label(name, Yiu.text(12, 16, 600).capped(), color, lines = 1) }

@Composable
private fun TapeRow(tape: Tape, picked: Boolean, choosing: Boolean, first: Boolean, last: Boolean, open: () -> Unit, pick: () -> Unit) {
    val model = LocalStage.current.model; val hearing = model.hearing?.takeIf { it.id == tape.id }
    Row(Modifier.fillMaxWidth().inCard(first, last).padding(start = 6.dp, end = 6.dp, top = if (first) 5.dp else 0.dp, bottom = if (last) 5.dp else 0.dp).clip(RoundedCornerShape(18.dp)).background(if (picked) Yiu.colors.background else Color.Transparent).padding(start = 10.dp, end = 10.dp).heightIn(min = 74.dp).semantics { selected = picked }, Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).tapped(CircleShape, if (picked) Yiu.colors.accent else Yiu.colors.control, onClick = if (choosing) pick else open).semantics { contentDescription = (if (!choosing) "Play " else if (picked) "Chosen: " else "Choose ") + tape.name }, Alignment.Center) { if (picked) Symbol(Symbols.Check, 22.dp, Color.White) else if (!choosing) Symbol(Symbols.Play, 22.dp) }
        Column(Modifier.weight(1f).clickable(onClickLabel = "Choose", onClick = pick).heightIn(min = 60.dp).padding(vertical = 8.dp), Arrangement.Center) { Label(tape.name, Yiu.row, lines = 2); Label(if (hearing != null) "Writing it down, ${(hearing.part * 100).toInt()}%" else model.day(tape), Yiu.second, if (hearing != null) Yiu.colors.accentInk else Yiu.colors.muted) }
        Column(horizontalAlignment = Alignment.End) {
            Label(time(tape.length), digits(14, 19, 600))
            Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                if (tape.words.isNotEmpty()) Symbol(Symbols.Words, 15.dp, Yiu.colors.muted, Modifier.semantics { contentDescription = "Written down" })
                if (tape.marks.isNotEmpty()) { Symbol(Symbols.Flag, 15.dp, Yiu.colors.accentInk); Label("${tape.marks.size}", digits(14, 19, 600), Yiu.colors.accentInk) }
            }
        }
    }
}

@Composable
private fun Groups(now: String?, pick: (String) -> Unit) {
    val model = LocalStage.current.model; var new by rememberSaveable { mutableStateOf<String?>(null) }
    FlowRow(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        for (name in model.options.groups) Chip(name, name == now, Yiu.colors.control) { pick(if (name == now) "" else name) }
        if (new == null) Chip("New group", false, Yiu.colors.control) { new = "" }
    }
    val typed = new; if (typed != null) Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Field("Name of the group", typed, "Name of the group", modifier = Modifier.weight(1f)) { new = it.take(24) }; PillButton("Add") { if (typed.isNotBlank()) { model.addGroup(typed); pick(model.options.groups.first { it.equals(typed.trim().take(24), true) }) }; new = null } }
}

@Composable
private fun SavedSheet(id: String, close: () -> Unit) {
    val model = LocalStage.current.model; val tape = model.find(id) ?: return; var name by rememberSaveable(id) { mutableStateOf(tape.name) }
    SheetTitle("Saved"); val marks = tape.marks.size
    Label(listOfNotNull(time(tape.length), megabytes(model.size(tape, 0, null)), if (marks > 0) "$marks mark${if (marks == 1) "" else "s"}" else null).joinToString(", ") + if (tape.skipped >= 1000) ". ${span(tape.skipped)} of silence left out" else "", Yiu.second, Yiu.colors.muted, Modifier.padding(bottom = 14.dp))
    Field("Name", name, "Name") { name = it }
    val idea = model.idea(tape.group, id); if (tape.group.isNotEmpty() && idea != null && idea != name) Row(Modifier.padding(top = 8.dp)) { Chip(idea, false, Yiu.colors.control) { name = idea } }
    Label("Group", Yiu.button, Yiu.colors.muted, Modifier.padding(top = 18.dp)); Groups(tape.group) { group -> model.change(id) { it.copy(group = group) } }
    Row(Modifier.padding(top = 20.dp), Arrangement.spacedBy(10.dp)) { WideButton("Delete", Modifier.weight(.6f), false) { model.bin(setOf(id)); close() }; WideButton("Done", Modifier.weight(1f)) { model.change(id) { it.copy(name = name.trim().ifEmpty { tape.name }) }; close() } }
}

@Composable
fun NameSheet(id: String, close: () -> Unit) {
    val model = LocalStage.current.model; val tape = model.find(id) ?: return; var name by rememberSaveable(id) { mutableStateOf(tape.name) }
    SheetTitle("Name"); Field("Name", name, "Name") { name = it }; WideButton("Save", Modifier.padding(top = 18.dp)) { model.change(id) { it.copy(name = name.trim().ifEmpty { tape.name }) }; close() }
}

fun megabytes(bytes: Long) = if (bytes < 1_000_000) "under 1 MB" else "${(bytes + 500_000) / 1_000_000} MB"
fun span(ms: Long): String { val s = ms / 1000; return if (s < 60) "$s second${if (s == 1L) "" else "s"}" else "${s / 60} minute${if (s / 60 == 1L) "" else "s"}" }

@Composable
fun ShareSheet(id: String, close: () -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val tape = model.find(id) ?: return; var from by rememberSaveable { mutableLongStateOf(0) }; var size by rememberSaveable { mutableStateOf<Quality?>(null) }; var marks by rememberSaveable { mutableStateOf(true) }
    SheetTitle("Share"); Label("${tape.name}, ${time(tape.length)}", Yiu.second, Yiu.colors.muted)
    if (tape.marks.isNotEmpty()) Choices("Which part", "", listOf("All of it" to 0L, "From the last mark" to tape.marks.last().at), from) { from = it }
    Choices("Size", "", listOf("As it is" to null, "Small" to Quality.Small, "Good" to Quality.Good, "Best" to Quality.Best), size) { size = it }
    Row(Modifier.fillMaxWidth().rowLine(tape.marks.isEmpty()).heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) { Label("The file", Yiu.row, modifier = Modifier.weight(1f)); Label((size?.kind ?: tape.kind).uppercase() + ", " + megabytes(model.size(tape, from, size)), color = Yiu.colors.muted) }
    if (tape.marks.isNotEmpty()) SwitchRow("Send the marks as text too", tape.markText().replace('\n', ' ').take(30) + "…", marks, true) { marks = it }
    WideButton("Choose an app", Modifier.padding(top = 14.dp)) { stage.outside.share(id, from, size, marks && tape.marks.isNotEmpty()); close() }
}

/** Fits on the small screen of the Xperia without scrolling. */
@Composable
private fun RecordScreen() {
    val stage = LocalStage.current; val model = stage.model; val live = model.live ?: return; val off = live.paused || live.ringing; val colors = Yiu.colors
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val tall = maxHeight > 660.dp
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                RoundButton(Symbols.Expand, "Keep recording and close", Color.Transparent) { stage.back() }
                Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Box(Modifier.size(11.dp).clip(CircleShape).background(if (off) colors.muted else Red)); Label(if (live.ringing) "Waits for the call" else if (live.paused) "Paused" else "Recording", Yiu.section) }
                RoundButton(Symbols.Settings, "Settings", Color.Transparent) { stage.go("settings") }
            }
            val long = live.length >= 3_600_000; Label(time(live.length), if (tall && !long) digits(76, 82, 400) else digits(60, 66, 400), modifier = Modifier.padding(top = if (tall) 22.dp else 4.dp), lines = 1)
            val quality = model.options.quality; Label("${if (live.kind == "wav") "Best" else quality.name} quality, ${"%.1f".format(java.util.Locale.ROOT, quality.minute / 1e6)} MB a minute", Yiu.text(15, 20), colors.muted)
            Canvas(Modifier.fillMaxWidth().padding(top = if (tall) 32.dp else 14.dp).height(if (tall) 150.dp else 92.dp)) {
                live.steps; val wide = 4.dp.toPx(); val step = 8.dp.toPx(); val count = (size.width / step).toInt()
                for (i in 0 until count) { val level = live.recent.getOrElse(live.recent.size - count + i) { 0 }; val high = (size.height * ((level - 20) / 65f)).coerceIn(wide, size.height); drawRoundRect(if (off) colors.muted else if (i >= count - 3) colors.accentInk else colors.ink, Offset((size.width - count * step) / 2 + i * step, (size.height - high) / 2), Size(wide, high), CornerRadius(wide)) }
            }
            Column(Modifier.weight(1f).fillMaxWidth().padding(vertical = 14.dp).verticalScroll(rememberScrollState())) {
                if (live.marks.isEmpty()) Label("Tap the flag when something important is said.", color = colors.muted, modifier = Modifier.fillMaxWidth().padding(vertical = if (tall) 30.dp else 12.dp, horizontal = 20.dp), align = TextAlign.Center)
                else Column(Modifier.fillMaxWidth().clip(CardShape).background(colors.surface).padding(start = 16.dp, end = 6.dp, top = 2.dp, bottom = 2.dp)) {
                    for (mark in live.marks.asReversed()) Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Symbol(Symbols.Flag, 20.dp, colors.accentInk); Label(mark.name, Yiu.section, modifier = Modifier.weight(1f)); Label(time(mark.at), digits(15, 20), colors.muted); RoundButton(Symbols.Close, "Take out ${mark.name}", Color.Transparent) { model.dropMark(mark.at) } }
                }
            }
            Row(Modifier.tapped(CircleShape, colors.control, onClick = { model.skipSilence(!live.skip) }).height(48.dp).padding(horizontal = 20.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Box(Modifier.size(9.dp).clip(CircleShape).background(if (live.skip) Color(0xFF2FA866) else colors.muted)); Label(if (live.skip) "Skips silence" else "Records silence too", Yiu.button) }
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = if (tall) 20.dp else 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Box(Modifier.size(64.dp).tapped(CircleShape, colors.control, onClick = model::pause).semantics { contentDescription = if (live.paused) "Go on" else "Pause" }, Alignment.Center) { Symbol(if (live.paused) Symbols.Mic else Symbols.Pause, 26.dp) }
                Box(Modifier.size(72.dp).tapped(CircleShape, Red, onClick = model::finish).semantics { contentDescription = "Stop and save" }, Alignment.Center) { Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(Color.White)) }
                Box(Modifier.size(64.dp).tapped(CircleShape, colors.accent, onClick = model::markNow).semantics { contentDescription = "Mark this moment" }, Alignment.Center) { Symbol(Symbols.Flag, 26.dp, Color.White) }
            }
        }
    }
}
