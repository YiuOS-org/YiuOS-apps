package org.yiuos.messages

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.yiuos.shared.*
import java.time.Instant

@Composable
private fun Told(text: String, modifier: Modifier = Modifier) = Label(text, Yiu.second, Yiu.colors.muted, modifier.padding(start = 6.dp, end = 6.dp, bottom = 12.dp))
/** Things listed in one card. */
@Composable
private fun Rows(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(CardShape), content = content)
/** A list that has to be read from the store first. */
@Composable
private fun <T> reading(vararg keys: Any?, read: suspend () -> List<T>): List<T>? { val all by produceState<List<T>?>(null, *keys) { value = read() }; return all }
private fun count(n: Int, one: String, many: String = one + "s") = if (n == 0) "" else if (n == 1) "1 $one" else "$n $many"

@Composable
fun AboutScreen(thread: Long) {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val talk = model.talk(thread); val numbers by produceState(talk?.numbers.orEmpty(), thread) { if (value.isEmpty()) value = model.numbers(thread) }; val name = model.name(numbers); val group = numbers.size > 1; val one = numbers.singleOrNull().orEmpty(); val look = model.look(thread); val company = model.company(one)
    val files = reading(thread, model.talks) { model.files(thread) }.orEmpty(); val stars = reading(thread, model.state.stars) { model.starred(thread) }.orEmpty(); var mute by remember { mutableStateOf<Talk?>(null) }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Back", stage.back) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Face(numbers, 92.dp); Label(name, Yiu.text(30, 36, 500), modifier = Modifier.padding(top = 8.dp).semantics { heading() }, align = TextAlign.Center); if (!company && !group && one.isNotEmpty()) Label(Numbers.nice(one, model.code), color = Yiu.colors.muted)
                if (!group && !company && one.isNotEmpty()) Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp)) { PillButton("Call", name) { out.call(one) }; PillButton(if (model.who(one) == null) "Add to Contacts" else "See contact") { out.person(one) } }
            }
            if (group) { SectionTitle("People"); YiuCard { numbers.forEachIndexed { at, number -> Row(Modifier.fillMaxWidth().rowLine(at == numbers.lastIndex).clickable(role = Role.Button) { out.person(number) }.heightIn(min = 60.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Face(listOf(number), 40.dp); Column { Label(model.name(number), Yiu.row, lines = 1); Label(Numbers.nice(number, model.code), Yiu.second, Yiu.colors.muted) } } } } }
            if (files.isNotEmpty()) {
                SectionTitle("Photos and files"); val photos = files.flatMap { it.parts }.filter { it.picture }.take(4)
                if (photos.isNotEmpty()) Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(6.dp)) { for (part in photos) Thumb(part, Modifier.weight(1f)); repeat(4 - photos.size) { Spacer(Modifier.weight(1f)) } }
                YiuCard { LinkRow("See all", count(files.sumOf { it.parts.size }, "file"), last = true) { stage.go("files $thread") } }
            }
            Spacer(Modifier.height(16.dp))
            YiuCard { LinkRow("Starred messages", end = if (stars.isEmpty()) "None" else "${stars.size}", symbol = Symbols.Star) { stage.go("stars $thread") }; LinkRow("Search in here", symbol = Symbols.Search) { stage.go("search $thread") }; LinkRow("Colour of the bubbles", end = if (look.color < 0) "Like all" else Bubbles[look.color.coerceIn(Bubbles.indices)].first, symbol = Symbols.Theme) { stage.go("colors $thread") }; LinkRow("Picture behind", end = if (look.picture) "Take away" else "None", symbol = Symbols.Photo, last = true) { if (look.picture) out.dropBackdrop(thread) else out.pickBackdrop(thread) } }
            Spacer(Modifier.height(10.dp))
            YiuCard {
                if (group) SwitchRow("Write to each one alone", "They do not see each other, and answers come alone", look.alone) { on -> model.look(thread) { copy(alone = on) } }
                if (out.bubbles) SwitchRow("Small bubble over other apps", "", look.bubble) { on -> model.look(thread) { copy(bubble = on) } }
                SwitchRow("No sound", (model.state.quiet[thread] ?: 0).let { until -> if (until > model.time && until < Long.MAX_VALUE) "Until " + Say.at(until, model, out.h24).replaceFirstChar(Char::lowercase) else "" }, model.muted(thread)) { on -> if (on && talk != null) mute = talk else model.mute(thread, 0) }
                SwitchRow("Hide behind your PIN", "", thread in model.state.hidden, true) { on -> out.unlock { model.hide(thread, on) } }
            }
            Spacer(Modifier.height(10.dp))
            YiuCard { MenuRow(Symbols.Down, "Save the conversation to a file", group) { out.saveTalk(thread) }; if (!group) { if (model.isBlocked(one)) MenuRow(Symbols.Block, "Block no more", true) { model.blocked.filter { it == one || Numbers.same(it, one, model.code) }.forEach(model::free) } else MenuRow(Symbols.Block, "Block $name", true, Yiu.colors.danger, "Also for calls") { model.block(thread) } } }
        }
        Sheets(mute, { mute = null }) { MuteSheet(it) { mute = null } }
    }
}
@Composable
private fun Thumb(part: Part, modifier: Modifier) {
    val out = LocalStage.current.outside; val picture by produceState<ImageBitmap?>(null, part.link) { value = out.picture(part.link, 260) }; val now = picture
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(16.dp)).background(Yiu.colors.control).clickable(role = Role.Button) { out.show(part) }.semantics { contentDescription = "Photo" }) { if (now != null) Image(now, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}
@Composable
fun FilesScreen(thread: Long) {
    val stage = LocalStage.current; val model = stage.model; val all = reading(thread, model.talks) { model.files(thread) }.orEmpty(); val photos = all.flatMap { it.parts }.filter { it.picture }; val rest = all.flatMap { m -> m.parts.filter { !it.picture }.map { m to it } }
    ScrollPage("Back", stage.back, "Photos and files") {
        for (row in photos.take(400).chunked(3)) Row(Modifier.padding(bottom = 6.dp), Arrangement.spacedBy(6.dp)) { for (part in row) Thumb(part, Modifier.weight(1f)); repeat(3 - row.size) { Spacer(Modifier.weight(1f)) } }
        if (rest.isNotEmpty()) { Spacer(Modifier.height(8.dp)); YiuCard { rest.forEachIndexed { at, (message, part) -> LinkRow(if (part.sound) "Voice message" else part.name.ifEmpty { if (part.film) "Video" else "File" }, Say.date(message.at, model), symbol = if (part.sound) Symbols.Mic else Symbols.File, last = at == rest.lastIndex) { if (part.sound) stage.outside.play(part) else stage.outside.show(part) } } } }
    }
}
@Composable
fun StarsScreen(thread: Long) {
    val stage = LocalStage.current; val model = stage.model; val all = reading(thread, model.state.stars) { model.starred(thread) }
    ScrollPage(if (thread < 0) "Settings" else "Back", stage.back, "Starred") { if (all != null && all.isEmpty()) Told("Hold a message and tap Star. You find it here again."); if (!all.isNullOrEmpty()) Rows { all.forEachIndexed { at, message -> HitRow(message, "", at == all.lastIndex) } } }
}

/** Sends a message later. [rest] is the conversation, or "0 ID" for one that waits already. */
@Composable
fun LaterScreen(rest: String) {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val first = rest.substringBefore(' ').toLongOrNull() ?: -1; val old = remember { rest.substringAfter(' ', "").toLongOrNull()?.let { id -> model.state.later.find { it.id == id } } }; val now = model.now()
    val numbers by produceState(old?.numbers.orEmpty()) { if (value.isEmpty()) value = model.numbers(first) }; val start = remember { old?.let { Instant.ofEpochMilli(it.at).atZone(now.zone).toLocalDateTime() } ?: now.toLocalDate().plusDays(1).atTime(8, 0) }
    var text by rememberSaveable { mutableStateOf(old?.text ?: model.state.drafts[first].orEmpty()) }; var day by remember { mutableStateOf(start.toLocalDate()) }; var hour by rememberSaveable { mutableIntStateOf(start.hour) }; var minute by rememberSaveable { mutableIntStateOf(start.minute) }; var again by rememberSaveable { mutableStateOf(old?.again ?: "Once") }; var sim by rememberSaveable { mutableIntStateOf(old?.sim?.takeIf { it > 0 } ?: model.state.options.sim.coerceAtLeast(1)) }
    val at = day.atTime(hour, minute).atZone(now.zone); val late = at <= now
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Back", stage.back, "Send later", bottom = 110.dp) {
            YiuCard { Label("To ${model.name(numbers)}", Yiu.text(14, 20), Yiu.colors.muted, Modifier.padding(top = 10.dp, bottom = 6.dp)); Field("Message", text, "What you want to say", 2) { text = it }; Spacer(Modifier.height(10.dp)) }
            Spacer(Modifier.height(10.dp)); YiuCard { Label("When", Yiu.row, modifier = Modifier.padding(top = 10.dp)); DayTime(day, hour, minute) { d, h, m -> day = d; hour = h; minute = m } }
            Spacer(Modifier.height(10.dp)); YiuCard { Choices("Repeat", "", Later.AGAIN.map { it to it }, again, out.sims < 2) { again = it }; if (out.sims > 1) Choices("Send with", "", listOf("SIM 1" to 1, "SIM 2" to 2), sim, true) { sim = it } }
            Told(if (late) "This time has passed already" else "Sends " + Say.at(at.toInstant().toEpochMilli(), model, out.h24).replaceFirstChar { if (it == 'T') 't' else it } + (if (again == "Once") "" else ", then " + again.lowercase()) + ". The phone must be on.", Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite })
            val waiting = model.state.later.filter { it != old }; if (waiting.isNotEmpty()) { SectionTitle("Waiting to be sent"); YiuCard { waiting.forEachIndexed { i, one -> LinkRow(one.text, "To ${model.name(one.numbers)}, ${Say.at(one.at, model, out.h24)}", symbol = Symbols.Clock, last = i == waiting.lastIndex) { stage.go("waiting") } } } }
        }
        Row(Modifier.align(Alignment.BottomCenter).background(Yiu.colors.background).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp)) {
            WideButton(if (old == null) "Cancel" else "Do not send", Modifier.weight(1f), false) { if (old != null) model.never(old); stage.back() }
            WideButton("Set", Modifier.weight(1.5f)) { if (late) out.say("This time has passed already") else if (text.isBlank()) out.say("Write something first") else if (numbers.isNotEmpty()) { model.later(numbers, text, at, again, if (out.sims > 1) sim else 0, old?.id ?: 0); if (old == null) model.draft(first, ""); out.say("Set"); stage.back() } }
        }
    }
}
@Composable
fun WaitingScreen() {
    val stage = LocalStage.current; val model = stage.model; val all = model.state.later
    ScrollPage("Back", stage.back, "Waiting") { if (all.isEmpty()) Told("Nothing waits. Hold the button to send, and choose a time."); if (all.isNotEmpty()) YiuCard { all.forEachIndexed { at, one -> LinkRow(one.text, "To ${model.name(one.numbers)}, ${Say.at(one.at, model, stage.outside.h24)}" + if (one.again == "Once") "" else ", ${one.again.lowercase()}", symbol = Symbols.Clock, last = at == all.lastIndex) { stage.go("later 0 ${one.id}") } } } }
}
@Composable
fun BinScreen() {
    val stage = LocalStage.current; val model = stage.model; val all = reading(model.state.bin, model.talks) { model.inBin() }
    ScrollPage("Settings", stage.back, "Bin") {
        if (all == null) return@ScrollPage; if (all.isEmpty()) { Told("The bin is empty"); return@ScrollPage }
        Told("Everything here is gone for good after 30 days.")
        YiuCard { all.take(300).forEachIndexed { at, old -> val days = 30 - ((model.time - old.bin.at) / MessagesModel.DAY).toInt(); LinkRow(model.name(old.message.thread, old.message.number), (if (old.bin.thread >= 0) "Conversation, " else old.message.words.replace('\n', ' ').take(60) + ", ") + "${count(days.coerceAtLeast(1), "day")} left", "Bring back", last = at == minOf(all.size, 300) - 1) { model.back(old) } } }
        Box(Modifier.fillMaxWidth().padding(top = 8.dp), Alignment.Center) { TextButton("Empty the bin", Yiu.colors.danger) { model.empty() } }
    }
}
@Composable
fun BlockedScreen() {
    val stage = LocalStage.current; val model = stage.model; var typed by rememberSaveable { mutableStateOf("") }
    ScrollPage("Settings", stage.back, "Blocked") {
        Told("The same list as in Phone. Blocked people can not call or write, and they are not told.")
        YiuCard { Spacer(Modifier.height(10.dp)); Field("Number", typed, "Number or name of a sender", kind = KeyboardType.Text) { typed = it }; Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) { TextButton("Block") { model.block(typed); typed = "" } } }
        Spacer(Modifier.height(10.dp)); if (model.blocked.isNotEmpty()) YiuCard { model.blocked.forEachIndexed { at, number -> LinkRow(model.name(number), if (model.who(number) != null) Numbers.nice(number, model.code) else "", "Free", last = at == model.blocked.lastIndex) { model.free(number) } } }
    }
}

@Composable
fun SettingsScreen() {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val state = model.state; val options = state.options
    ScrollPage("Messages", stage.back, "Settings") {
        YiuCard {
            LinkRow("Put away", count(model.awayTalks().size, "conversation"), symbol = Symbols.Drawer) { stage.go("away") }; LinkRow("Starred", count(state.stars.size, "message"), symbol = Symbols.Star) { stage.go("stars") }; LinkRow("Waiting to be sent", count(state.later.size, "message"), symbol = Symbols.Clock) { stage.go("waiting") }
            LinkRow("Bin", "Kept for 30 days", if (state.bin.isEmpty()) "" else "${state.bin.size}", Symbols.Delete) { stage.go("bin") }; LinkRow("Blocked", listOf(count(model.blocked.size, "number"), "shared with Phone").filter { it.isNotEmpty() }.joinToString(", ").replaceFirstChar(Char::uppercase), symbol = Symbols.Block, last = true) { stage.go("blocked") }
        }
        SectionTitle("Notifications")
        YiuCard { Choices("On the lock screen", "", listOf("Name and words" to "All", "Name" to "Name", "Nothing" to "Nothing"), options.lock) { model.options { copy(lock = it) } }; SwitchRow("Copy button on codes", "", options.copy) { model.options { copy(copy = it) } }; SwitchRow("Remind me once more", "If I haven’t read it in 10 minutes", options.nag, true) { model.options { copy(nag = it) } } }
        SectionTitle("Codes and safety")
        YiuCard { Choices("Delete old codes", "They go to the bin", listOf("Never" to 0, "After a day" to 1, "After a week" to 7), options.codes) { model.options { copy(codes = it) }; model.sweep() }; SwitchRow("Warn about strange links", "The phone checks by itself, nothing is sent", options.warn) { model.options { copy(warn = it) } }; SwitchRow("Show photos from strangers", "", options.strangers, true) { model.options { copy(strangers = it) } } }
        SectionTitle("Writing")
        YiuCard { LinkRow("Quick answers", count(options.quick.size, "answer"), symbol = Symbols.Edit) { stage.go("quick") }; Choices("Size of the words", "Or pinch in a conversation", listOf("Small" to 0, "Normal" to 1, "Large" to 2), options.size) { model.options { copy(size = it) } }; SwitchRow("Greek letters as Latin", "Fits more in one message", options.latin) { model.options { copy(latin = it) } }; SwitchRow("Tell me when it arrives", "", options.report, true) { model.options { copy(report = it) } } }
        SectionTitle("Look")
        YiuCard { LinkRow("Colour of the bubbles", end = Bubbles[options.color.coerceIn(Bubbles.indices)].first) { stage.go("colors") }; LinkRow("Swipe a conversation", "Right: ${options.right.lowercase()}, left: ${options.left.lowercase()}", last = true) { stage.go("swipe") } }
        SectionTitle("SIM and photos")
        YiuCard { if (out.sims > 1) Choices("Send with", "", listOf("Like last time" to 0, "SIM 1" to 1, "SIM 2" to 2), options.sim) { model.options { copy(sim = it) } }; SwitchRow("Get photos when abroad", "Can cost money", options.roam, out.center() == null) { model.options { copy(roam = it) } }; out.center()?.let { now -> Center(now) } }
        SectionTitle("Your messages")
        YiuCard { LinkRow("Save all to a file", "With a password you choose", symbol = Symbols.Share) { stage.go("backup") }; LinkRow("Bring back from a file", symbol = Symbols.Down, last = true) { out.bringBack() } }
    }
}
@Composable
private fun Center(now: String) {
    val out = LocalStage.current.outside; var open by rememberSaveable { mutableStateOf(false) }; var typed by rememberSaveable { mutableStateOf(now) }
    LinkRow("Message centre", "For experts", now, last = !open) { open = !open }
    if (open) { Label("A wrong number here stops all your messages. Your phone company knows the right one.", Yiu.second, Yiu.colors.danger, Modifier.padding(vertical = 8.dp)); Field("Message centre", typed, "+30…", kind = KeyboardType.Phone) { typed = it }; Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) { TextButton("Save") { if (out.center(typed.trim())) { out.say("Saved"); open = false } else out.say("The SIM card did not take it") } } }
}
@Composable
fun QuickScreen() {
    val stage = LocalStage.current; val model = stage.model; val all = model.state.options.quick; var typed by rememberSaveable { mutableStateOf("") }
    ScrollPage("Settings", stage.back, "Quick answers") {
        Told("They stand above the keyboard when someone wrote to you, and in notifications.")
        YiuCard { all.forEachIndexed { at, text -> Row(Modifier.fillMaxWidth().rowLine(at == all.lastIndex), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { NameField("Answer ${at + 1}", text, Modifier.weight(1f)) { new -> model.options { copy(quick = quick.toMutableList().also { it[at] = new }) } }; Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { model.options { copy(quick = quick.filterIndexed { i, _ -> i != at }) } }.semantics { contentDescription = "Delete $text" }, Alignment.Center) { Symbol(Symbols.Close, 20.dp, Yiu.colors.muted) } } } }
        Spacer(Modifier.height(10.dp)); YiuCard { Spacer(Modifier.height(10.dp)); Field("New answer", typed, "Write a new one") { typed = it.take(60) }; Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) { TextButton("Add") { if (typed.isNotBlank()) { model.options { copy(quick = quick + typed.trim()) }; typed = "" } } } }
    }
}
@Composable
fun ColorScreen(thread: Long) {
    val stage = LocalStage.current; val model = stage.model; val now = if (thread < 0) model.state.options.color else model.look(thread).color
    fun pick(at: Int) { if (thread < 0) model.options { copy(color = at) } else model.look(thread) { copy(color = at) } }
    ScrollPage("Back", stage.back, "Colour of the bubbles") {
        YiuCard { if (thread >= 0) PickRow("Like all", now < 0) { pick(-1) }; Bubbles.forEachIndexed { at, (name, color) -> Row(Modifier.fillMaxWidth().rowLine(at == Bubbles.lastIndex).clickable(role = Role.RadioButton) { pick(at) }.semantics { selected = now == at }.heightIn(min = 62.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Box(Modifier.size(36.dp).background(color, CircleShape)); Label(name, Yiu.row, modifier = Modifier.weight(1f)); if (now == at) Symbol(Symbols.Check, color = Yiu.colors.accentInk) } } }
    }
}
@Composable
fun SwipeScreen() {
    val stage = LocalStage.current; val model = stage.model; val all = listOf("Call", "Put away", "Read", "Delete", "Nothing").map { it to it }
    ScrollPage("Settings", stage.back, "Swipe a conversation") { YiuCard { Choices("To the right", "", all, model.state.options.right) { model.options { copy(right = it) } }; Choices("To the left", "", all, model.state.options.left, true) { model.options { copy(left = it) } } } }
}
@Composable
fun BackupScreen() {
    val stage = LocalStage.current; var one by remember { mutableStateOf("") }; var two by remember { mutableStateOf("") }
    ScrollPage("Settings", stage.back, "Save all to a file") {
        Told("All your messages and photos go into one file that only your password opens. Nobody can open it without the password, not even we. Write it down.")
        YiuCard { Spacer(Modifier.height(10.dp)); Field("Password", one, "Password", kind = KeyboardType.Password, secret = true) { one = it }; Spacer(Modifier.height(8.dp)); Field("Password again", two, "The same again", kind = KeyboardType.Password, secret = true) { two = it }; Spacer(Modifier.height(10.dp)) }
        WideButton("Choose where", Modifier.padding(top = 14.dp)) { if (one.length < 6) stage.outside.say("Take at least 6 letters") else if (one != two) stage.outside.say("The two are not the same") else { stage.outside.saveAll(one); one = ""; two = "" } }
    }
}
