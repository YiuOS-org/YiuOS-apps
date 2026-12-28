package org.yiuos.recorder

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.yiuos.shared.*

/** What was said, for reading, copying and hearing. */
@Composable
fun PlayScreen(id: String) {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val tape = model.find(id) ?: return LaunchedEffect(Unit) { stage.back() }
    LaunchedEffect(id) { model.open(id) }
    DisposableEffect(id) { onDispose { model.speaker.stop() } }
    val play = model.play?.takeIf { it.id == id } ?: Play(id); val at = play.at; val length = tape.length.coerceAtLeast(1); val levels = remember(id) { model.shelf.levels(id) }; val saved = remember(id) { Levels.silences(levels).sumOf { it.last - it.first } }; val options = model.options
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }; var language by rememberSaveable { mutableStateOf(options.language) }; var aloud by remember { mutableStateOf(false) }
    val hearing = model.hearing?.takeIf { it.id == id }; val lines = hearing?.lines ?: tape.words; val near = tape.marks.lastOrNull { it.at <= at }; val said = lines.indexOfLast { it.from <= at }
    Box(Modifier.fillMaxSize()) {
        Page(bottom = 130.dp) {
            item("top") {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { BackLink("Recordings", stage.back); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { RoundButton(Symbols.Share, "Share") { sheet = "share" }; RoundButton(Symbols.Scissors, "Cut") { model.pauseSound(); stage.go("cut $id") } } }
                Row(Modifier.fillMaxWidth().clip(CardShape).clickable(onClickLabel = "Rename") { sheet = "name" }.padding(horizontal = 6.dp, vertical = 4.dp)) { Label(tape.name, Yiu.text(28, 34, 600), modifier = Modifier.semantics { heading() }) }
                Label(model.day(tape) + if (tape.group.isEmpty()) "" else ". ${tape.group}", Yiu.second, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 14.dp))
            }
            item("wave") {
                Column(Modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 14.dp)) {
                    Wave(levels, 52, 96.dp, Yiu.colors.accentInk, Color(0xFFA5A8B4), marks = tape.marks.map { it.at.toFloat() / length }) { it <= at.toFloat() / length }
                    Slider((at / 100).toInt().coerceIn(0, (length / 100).toInt().coerceAtLeast(1)), 0..(length / 100).toInt().coerceAtLeast(1), "Place in the recording", said = time(at)) { model.seek(it * 100L) }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Label(time(at), digits(15, 20, 600)); Label(time(tape.length), digits(15, 20, 600), Yiu.colors.muted) }
                }
            }
            if (tape.marks.isNotEmpty()) item("marks") { SectionTitle("Marks"); YiuCard { tape.marks.forEachIndexed { i, mark ->
                Row(Modifier.fillMaxWidth().rowLine(i == tape.marks.lastIndex).clickable(onClickLabel = "Listen from here") { model.seek(mark.at) }.heightIn(min = 54.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Symbol(Symbols.Flag, 20.dp, Yiu.colors.accentInk); Label(mark.name, Yiu.row, if (mark === near) Yiu.colors.accentInk else Yiu.colors.ink, Modifier.weight(1f)); Label(time(mark.at), digits(15, 20), Yiu.colors.muted); RoundButton(Symbols.Edit, "Change ${mark.name}", Color.Transparent, Yiu.colors.muted) { sheet = "mark ${mark.at}" } }
            } } }
            item("how") { YiuCard(Modifier.padding(top = 12.dp)) { SwitchRow("Skip silence", span(saved) + " shorter", options.quiet) { options.quiet = it }; SwitchRow("Louder, clearer voices", "For someone who spoke far away", options.loud, true) { model.loud(it) } } }
            item("words") {
                SectionTitle("Words")
                if (hearing != null) YiuCard { Column(Modifier.padding(vertical = 12.dp)) { Label("Writing it down", Yiu.row); Label("It goes on when you leave, and stops when you close it in the notice.", Yiu.second, Yiu.colors.muted, Modifier.padding(bottom = 12.dp)); WideButton((if (hearing.part == 0f) "Listening" else "${(hearing.part * 100).toInt()}%") + ". Stop here", main = false, part = hearing.part) { model.stopHearing() } } }
                else if (lines.isEmpty()) YiuCard { Choices("What is spoken?", "The phone listens and writes down what is said. Nothing is sent. On a slow phone this takes longer than the recording.", Languages, language, true) { language = it }; WideButton("Write it down", Modifier.padding(bottom = 14.dp)) { model.hear(id, language) } }
                else FlowRow(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                    Chip("Copy", false) { out.copy(tape.text()) }; Chip("Share", false) { out.shareText(tape.text()) }
                    Chip(if (aloud) "Stop reading" else "Read aloud", aloud) { if (aloud) { model.speaker.stop(); aloud = false } else { model.pauseSound(); aloud = true; sheet = null; stage.model.readAloud(tape) { aloud = false } } }
                    Chip("Write again", false) { sheet = "again" }
                }
            }
            itemsIndexed(lines, key = { i, _ -> "line $i" }) { i, line ->
                Row(Modifier.fillMaxWidth().then(if (hearing != null && i == 0) Modifier.padding(top = 10.dp) else Modifier).inCard(i == 0, i == lines.lastIndex).clickable(onClickLabel = "Listen from here") { model.seek(line.from) }.padding(horizontal = 16.dp, vertical = 9.dp).heightIn(min = 30.dp), Arrangement.spacedBy(12.dp)) { Label(time(line.from), digits(14, 23), Yiu.colors.muted, Modifier.widthIn(min = 44.dp)); Label(line.text, color = if (i == said && at > 0) Yiu.colors.accentInk else Yiu.colors.ink, modifier = Modifier.weight(1f)) }
            }
            if (lines.isNotEmpty() && hearing == null) item("sorry") { Label("The phone can mishear. Tap a line to check it.", Yiu.second, Yiu.colors.muted, Modifier.padding(horizontal = 6.dp, vertical = 10.dp)) }
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to Yiu.colors.background.copy(alpha = 0f), .26f to Yiu.colors.background)).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 26.dp, bottom = 18.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            @Composable fun Small(name: String, text: String, color: Color = Color.Transparent, act: () -> Unit) = Box(Modifier.size(58.dp, 54.dp).tapped(CircleShape, color, onClick = act).semantics { contentDescription = name }, Alignment.Center) { Label(text, digits(15, 20, 700), lines = 1) }
            Small("Speed", (if (play.speed % 1 == 0f) "${play.speed.toInt()}" else "${play.speed}") + "×", Yiu.colors.control) { model.faster() }
            Small("10 seconds back", "−10 s") { model.seek(at - 10_000) }
            Box(Modifier.size(76.dp).tapped(CircleShape, Yiu.colors.accent, onClick = { aloud = false; model.toggle() }).semantics { contentDescription = if (play.on) "Pause" else "Play" }, Alignment.Center) { Symbol(if (play.on) Symbols.Pause else Symbols.Play, 30.dp, Color.White) }
            Small("10 seconds on", "+10 s") { model.seek(at + 10_000) }
            Box(Modifier.size(58.dp, 54.dp).tapped(CircleShape, Yiu.colors.control, onClick = { model.markHere(id, at) }).semantics { contentDescription = "Mark this moment" }, Alignment.Center) { Symbol(Symbols.Flag) }
        }
        Sheets(sheet, { sheet = null }) { shown -> when (shown.substringBefore(' ')) {
            "share" -> ShareSheet(id) { sheet = null }
            "name" -> NameSheet(id) { sheet = null }
            "again" -> { SheetTitle("Write it down again"); Choices("What is spoken?", "The words from before are replaced.", Languages, language, true) { language = it }; WideButton("Write it down") { model.hear(id, language); sheet = null } }
            "mark" -> { val when_ = shown.substringAfter(' ').toLong(); val mark = tape.marks.find { it.at == when_ }; if (mark != null) { var name by rememberSaveable(when_) { mutableStateOf(mark.name) }
                SheetTitle("Mark at ${time(when_)}"); Field("Name", name, "What is said here") { name = it }
                Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp)) { WideButton("Take out", Modifier.weight(.7f), false) { model.change(id) { it.copy(marks = it.marks - mark) }; sheet = null }; WideButton("Save", Modifier.weight(1f)) { model.change(id) { all -> all.copy(marks = all.marks.map { if (it == mark) it.copy(name = name.trim().ifEmpty { mark.name }) else it }) }; sheet = null } }
            } }
        } }
    }
}

@Composable
fun CutScreen(id: String) {
    val stage = LocalStage.current; val model = stage.model; val tape = model.find(id) ?: return LaunchedEffect(Unit) { stage.back() }; val steps = (tape.length / 100).toInt().coerceAtLeast(10); val levels = remember(id) { model.shelf.levels(id) }
    var from by rememberSaveable { mutableIntStateOf(steps / 10) }; var to by rememberSaveable { mutableIntStateOf(steps - steps / 3) }; var keep by rememberSaveable { mutableStateOf(true) }
    val part = from * 100L..minOf(to * 100L, tape.length); val parts = if (keep) listOf(part) else rest(part, tape.length); val length = parts.sumOf { it.last - it.first }
    LaunchedEffect(id) { model.open(id) }
    // While you listen to the part, it stops at its end.
    val play = model.play; var trying by remember { mutableStateOf(false) }; LaunchedEffect(play?.at, trying) { if (trying && play != null && play.on && play.at >= part.last) { model.pauseSound(); trying = false } }
    Box(Modifier.fillMaxSize()) {
        ScrollPage(tape.name.take(24), { model.pauseSound(); stage.back() }, "Cut", bottom = 110.dp) {
            Label("The original stays as it is.", Yiu.second, Yiu.colors.muted, Modifier.padding(start = 6.dp, bottom = 14.dp))
            Column(Modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(horizontal = 14.dp, vertical = 18.dp)) {
                Wave(levels, 52, 120.dp, Yiu.colors.ink, Color(0xFFC4C6CF).copy(alpha = if (Yiu.colors.dark) .35f else 1f), marks = listOf(from.toFloat() / steps, to.toFloat() / steps)) { (it * steps in from.toFloat()..to.toFloat()) == keep }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) { Label("Start", Yiu.section, modifier = Modifier.width(48.dp)); Slider(from, 0..steps, "Start", Modifier.weight(1f), said = time(from * 100L)) { from = minOf(it, to - 5).coerceAtLeast(0) }; Label(time(from * 100L), digits(15, 20), modifier = Modifier.width(62.dp), align = TextAlign.End, lines = 1) }
                Row(verticalAlignment = Alignment.CenterVertically) { Label("End", Yiu.section, modifier = Modifier.width(48.dp)); Slider(to, 0..steps, "End", Modifier.weight(1f), said = time(to * 100L)) { to = maxOf(it, from + 5).coerceAtMost(steps) }; Label(time(to * 100L), digits(15, 20), modifier = Modifier.width(62.dp), align = TextAlign.End, lines = 1) }
            }
            SectionTitle("What to do"); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Chip("Keep this part", keep) { keep = true }; Chip("Take it out", !keep) { keep = false } }
            YiuCard(Modifier.padding(top = 12.dp)) { Row(Modifier.fillMaxWidth().heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) { Label("New length", Yiu.row, modifier = Modifier.weight(1f)); Label(time(length), digits(20, 26, 700)) } }
        }
        Foot { WideButton(if (play?.on == true) "Pause" else "Listen", Modifier.weight(.7f), false) { if (play?.on == true) model.pauseSound() else { model.seek(part.first); trying = true; model.toggle() } }; WideButton("Save a copy", Modifier.weight(1f)) { if (parts.isNotEmpty()) { model.pauseSound(); model.cut(id, parts); stage.back(); stage.back() } } }
    }
}

@Composable
private fun BoxScope.Foot(content: @Composable RowScope.() -> Unit) = Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to Yiu.colors.background.copy(alpha = 0f), .3f to Yiu.colors.background)).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 26.dp, bottom = 16.dp), Arrangement.spacedBy(10.dp), content = content)

/** Text to speech. */
@Composable
fun SayScreen(first: String) {
    val stage = LocalStage.current; val model = stage.model; val options = model.options; var text by rememberSaveable { mutableStateOf(first) }; var on by remember { mutableStateOf(false) }; var sheet by remember { mutableStateOf<String?>(null) }; var turn by remember { mutableIntStateOf(0) }
    val voices by produceState<List<Speech>?>(null, turn) { value = null; value = model.speaker.voices() }; val all = voices; val voice = all?.find { it.id == options.voice } ?: all?.firstOrNull()
    DisposableEffect(Unit) { onDispose { model.speaker.stop() } }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Recordings", stage.back, "Say a text", bottom = 110.dp) {
            Label("The phone reads it to you, or makes a recording of it. Nothing is sent.", Yiu.second, Yiu.colors.muted, Modifier.padding(start = 6.dp, bottom = 14.dp))
            if (all != null && all.isEmpty()) {
                WarningCard("There is no voice on this phone that works without the internet. Get eSpeak NG or RHVoice in the Store, then choose it in the settings of Android.")
                Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp)) { WideButton("Open the Store", Modifier.weight(1f)) { stage.outside.store() }; WideButton("Look again", Modifier.weight(.8f), false) { turn++ } }
                WideButton("Voices in Android's settings", Modifier.padding(top = 10.dp), false) { stage.outside.voices() }
            } else {
                Field("Text", text, "Type or paste a text", 8) { text = it }
                YiuCard(Modifier.padding(top = 12.dp)) {
                    LinkRow("Voice", if (all == null) "Looking for voices" else model.speaker.from, voice?.name.orEmpty()) { if (all != null) sheet = "voice" }
                    Choices("Speed", "", listOf("Slow" to .75f, "Normal" to 1f, "Fast" to 1.25f, "Very fast" to 1.6f), options.speed, true) { options.speed = it }
                }
            }
        }
        if (all == null || all.isNotEmpty()) Foot { WideButton(if (on) "Stop" else "Listen", Modifier.weight(.7f), false) { if (on) { model.speaker.stop(); on = false } else if (text.isNotBlank() && voice != null) { model.pauseSound(); on = true; model.speaker.say(text, voice.id, options.speed) { on = false } } }; WideButton("Save as a recording", Modifier.weight(1f)) { if (text.isNotBlank() && voice != null) { model.speaker.stop(); model.speak(text, voice.id); stage.back() } } }
        Sheets(sheet, { sheet = null }) { SheetTitle("Voice"); val list = all.orEmpty(); list.forEachIndexed { i, one -> PickRow(one.name, one.id == voice?.id, i == list.lastIndex) { options.voice = one.id; sheet = null } } }
    }
}

@Composable
fun BinScreen() {
    val stage = LocalStage.current; val model = stage.model; val all = model.binned(); var sure by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Recordings", stage.back, "Bin", bottom = 110.dp) {
            Label("Tap one to bring it back. After ${model.options.bin} days they are gone.", Yiu.second, Yiu.colors.muted, Modifier.padding(start = 6.dp, bottom = 12.dp))
            if (all.isEmpty()) Label("The bin is empty", color = Yiu.colors.muted, modifier = Modifier.fillMaxWidth().padding(vertical = 90.dp), align = TextAlign.Center)
            else YiuCard { all.forEachIndexed { i, tape -> val days = model.daysLeft(tape); Row(Modifier.fillMaxWidth().rowLine(i == all.lastIndex).clickable { model.back(setOf(tape.id)) }.heightIn(min = 66.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f).padding(vertical = 8.dp)) { Label(tape.name, Yiu.row); Label("${time(tape.length)}, $days day${if (days == 1) "" else "s"} left", Yiu.second, Yiu.colors.muted) }; Label("Bring back", Yiu.button, Yiu.colors.accentInk) } } }
        }
        if (all.isNotEmpty()) Foot { WideButton(if (sure) "Really delete ${all.size}?" else "Empty the bin", Modifier.weight(1f), false) { if (sure) { model.delete(all.map { it.id }.toSet()); sure = false } else sure = true }; WideButton("Bring all back", Modifier.weight(1f)) { model.back(all.map { it.id }.toSet()) } }
    }
}

@Composable
fun SettingsScreen() {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val options = model.options; var sheet by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize()) {
        ScrollPage(if (model.live != null) "Back" else "Recordings", stage.back, "Settings", bottom = 40.dp) {
            SectionTitle("Sound"); YiuCard {
                Choices("Quality", "Small is enough for voices. Best is for music, 11 MB a minute.", Quality.entries.map { it.name to it }, options.quality) { options.quality = it }
                Choices("Made for", "", listOf("Voices", "Music", "Lecture").map { it to it }, options.use) { options.use = it }
                SwitchRow("Skip silence", "Waits quietly when nobody speaks", options.skip) { options.skip = it }
                SwitchRow("Take out room noise", "If the phone can", options.clean, true) { options.clean = it }
            }
            if (model.live != null) Label("Changes of the sound count from the next recording.", Yiu.second, Yiu.colors.muted, Modifier.padding(6.dp))
            SectionTitle("While recording"); YiuCard {
                SwitchRow("Pause when the phone rings", "Goes on after the call", options.calls) { options.calls = it }
                SwitchRow("Volume key makes a mark", "Only while the recording screen is open", options.volume) { options.volume = it }
                Choices("Stop by itself", "", listOf("Never" to 0, "1 hour" to 1, "3 hours" to 3), options.stop, true) { options.stop = it }
            }
            SectionTitle("Speech to text"); YiuCard {
                Choices("What is spoken most", "", Languages, options.language) { options.language = it }
                LinkRow("Understand better", if (out.better) "On. Tap to go back to the small one" else "About half as many mistakes, but slower. 190 MB", last = true) { sheet = if (out.better) "worse" else "better" }
            }
            SectionTitle("Your recordings"); YiuCard {
                LinkRow("Add a sound from the phone", "Also from other apps, with Share", symbol = Symbols.Plus) { out.bring() }
                LinkRow("Save all to a card or computer", symbol = Symbols.Share) { out.saveAll() }
                Choices("Keep in the bin", "", listOf("7 days" to 7, "30 days" to 30), options.bin, true) { options.bin = it }
            }
            Label("Recorder has no internet permission. A notice and a dot always show while it records. Speech is understood by whisper.cpp on this phone.", Yiu.second, Yiu.colors.muted, Modifier.padding(horizontal = 6.dp, vertical = 16.dp))
        }
        Sheets(sheet, { sheet = null }) { shown -> if (shown == "better") {
            SheetTitle("Understand better"); Label("Recorder cannot go online, so you bring it a file:", color = Yiu.colors.muted)
            Label("1. Get the file with your browser. It is 190 MB, so use Wi-Fi.\n2. Come back and choose it here. Recorder checks that it is the right one.", modifier = Modifier.padding(vertical = 14.dp))
            WideButton("Get the file", main = false) { out.getBetter() }; WideButton("Choose the file", Modifier.padding(top = 10.dp)) { out.pickBetter(); sheet = null }
        } else { SheetTitle("Go back to the small one?"); Label("This frees 190 MB. Recorder understands a little less.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 16.dp)); WideButton("Go back") { out.dropBetter(); sheet = null } } }
    }
}
