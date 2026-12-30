package org.yiuos.phone

import org.yiuos.shared.Cards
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

@Composable
fun SettingsScreen() {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val options = model.state.options; val rules = model.state.rules; val go = stage.go
    ScrollPage("Phone", stage.back, "Settings", bottom = 40.dp) {
        if (!out.main) LinkCard("Make this your phone app", "To answer calls and see who called") { out.becomeMain() }
        YiuCard(Modifier.padding(top = if (out.main) 0.dp else 12.dp)) {
            LinkRow("Blocked calls", rules.list.size.let { if (it == 0) "Nobody by hand" else if (it == 1) "1 number" else "$it numbers" } + if (rules.sellers && model.sellers.isNotEmpty()) " and known sellers" else "", symbol = Symbols.Shield) { go("blocked") }
            LinkRow("Quick replies", "${options.quick.size} answers for when you can’t talk", symbol = Symbols.Message) { go("quick") }
            LinkRow("Speed dial", "Hold 2 to 9 on the keypad", symbol = Symbols.Pads) { go("speed") }
            LinkRow("Emergency card", "Blood type, allergies and who to call. Seen without unlocking", symbol = Symbols.Flag, last = true) { go("card") }
        }
        SectionTitle("SIM cards")
        YiuCard {
            if (out.sims > 1) { Choices("Call with", "You can choose for each person too", listOf("Ask" to 0) + options.sims.mapIndexed { at, name -> name to at + 1 }, options.sim) { model.options { copy(sim = it) } }; LinkRow("Names", "SIM 1 ${options.sims[0]}, SIM 2 ${options.sims[1]}", symbol = Symbols.Sim) { go("sims") } }
            LinkRow("Forward calls and second call", "In the settings of your SIM card") { out.settings("forward") }
            LinkRow("Voicemail", "Hold 1 on the keypad", last = true) { out.settings("voicemail") }
        }
        SectionTitle("Answer and end")
        YiuCard {
            SwitchRow("Turn over to silence", "Put the phone face down", options.flip) { model.options { copy(flip = it) } }
            if (out.system) SwitchRow("Power button ends the call", "", options.power) { model.options { copy(power = it) } }
            Choices("Answer by itself with a headset", "", listOf("Off" to 0, "After 2 s" to 2, "After 5 s" to 5), options.hands) { model.options { copy(hands = it) } }
            SwitchRow("Say who is calling", "Only with a headset", options.sayName) { model.options { copy(sayName = it) } }
            SwitchRow("Buzz when someone answers", "", options.buzz, true) { model.options { copy(buzz = it) } }
        }
        if (out.system) { SectionTitle("Record calls"); YiuCard { SwitchRow("Show Record during calls", "You start it yourself. Saved only on this phone. In many countries you must tell the other person first.", options.record, true) { model.options { copy(record = it) } } } }
        SectionTitle("Look")
        YiuCard { Choices("Picture behind calls", "", listOf("Aegean" to "Aegean", "Dunes" to "Dunes", "Night" to "Night", "None" to "None"), options.scene) { model.options { copy(scene = it) } }; SwitchRow("Large picture of the caller", "", options.photo, true) { model.options { copy(photo = it) } } }
        SectionTitle("History and contacts")
        YiuCard {
            Choices("Keep calls for", if (options.keep == 0) "" else "Older ones are deleted for good", listOf("1 month" to 1, "1 year" to 12, "Forever" to 0), options.keep) { model.options { copy(keep = it) }; model.load() }
            LinkRow("Bring in contacts", "From a file") { out.bring("file") }; if (out.sims > 0) LinkRow("Copy contacts from a SIM card") { out.bring("sim") }
            LinkRow("Save contacts to a file", "Every phone can read it") { out.saveFile() }; LinkRow("Bin", model.state.bin.size.let { if (it == 1) "1 contact" else "$it contacts" }, last = true) { go("bin") }
        }
    }
}

@Composable
fun BlockedScreen() {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val rules = model.state.rules; var add by rememberSaveable { mutableStateOf("") }; var rest by remember { mutableStateOf(false) }
    fun put() { if (Numbers.clean(add).isNotEmpty()) { model.block(add.trim().let { if (Numbers.clean(it).trim('+').length < 7 && !it.endsWith("*")) "$it*" else it }); add = "" } }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Settings", stage.back, "Blocked calls", bottom = 40.dp) {
            if (!out.main) LinkCard("Make this your phone app", "Only then Phone can stop calls") { out.becomeMain() }
            YiuCard(Modifier.padding(top = if (out.main) 0.dp else 12.dp)) {
                SwitchRow("Hidden numbers", "Callers who hide their number", rules.hidden) { model.rules { copy(hidden = it) } }
                SwitchRow("Numbers from other countries", "Except people in Contacts", rules.foreign) { model.rules { copy(foreign = it) } }
                LinkRow("Not in Contacts", mapOf(Rest.Off to "They ring like everyone", Rest.Quiet to "They make no sound", Rest.Stop to "Their calls are stopped").getValue(rules.rest), rules.rest.title) { rest = true }
                if (model.sellers.isNotEmpty()) SwitchRow("Known sellers", "${model.sellers.size} numbers. The list stays on this phone. No number is sent anywhere", rules.sellers) { model.rules { copy(sellers = it) } }
                LinkRow("List of known sellers", "Choose a text file with one number in each line", if (model.sellers.isEmpty()) "None" else "Change", last = true) { out.sellersFile() }
            }
            SectionTitle("These can’t call you")
            YiuCard {
                Row(Modifier.fillMaxWidth().rowLine(rules.list.isEmpty()).padding(vertical = 7.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    BasicTextField(add, { add = it.take(30) }, Modifier.weight(1f).semantics { contentDescription = "Number to block" }, textStyle = Yiu.text(17, 24).copy(color = Yiu.colors.ink), singleLine = true, cursorBrush = SolidColor(Yiu.colors.accentInk), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), decorationBox = { field -> Box(Modifier.heightIn(min = 48.dp), Alignment.CenterStart) { if (add.isEmpty()) Label("Number, or its first digits", Yiu.text(17, 24), Yiu.colors.muted, Modifier.clearAndSetSemantics { }, 1); field() } })
                    RoundButton(Symbols.Plus, "Block this number", onClick = ::put)
                }
                rules.list.forEachIndexed { at, number -> val name = if (number.endsWith("*")) "Starts with ${number.dropLast(1)}" else model.name(number)
                    Row(Modifier.fillMaxWidth().rowLine(at == rules.list.lastIndex).heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) { Label(name, Yiu.row, modifier = Modifier.weight(1f)); Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { model.free(number) }.semantics { contentDescription = "Let $name call again" }, Alignment.Center) { Symbol(Symbols.Close, 20.dp, Yiu.colors.muted) } } }
            }
            val week = model.now().minusDays(7).toInstant().toEpochMilli(); val stopped = remember(model.calls) { model.calls.filter { it.way == Way.Stopped && it.at > week }.groupBy { Numbers.full(it.number, model.code) }.values.toList() }
            if (stopped.isNotEmpty()) { SectionTitle("Stopped this week"); YiuCard { stopped.forEachIndexed { at, calls -> LinkRow(model.name(calls[0].number), Say.at(calls[0].at, model, out.h24) + if (calls.size > 1) ", ${calls.size} times" else "", symbol = Symbols.Block, last = at == stopped.lastIndex) { stage.go("number ${calls[0].number}") } } } }
        }
        Sheets(if (rest) Unit else null, { rest = false }) { SheetTitle("People who are not in Contacts"); val about = mapOf(Rest.Off to "They ring like everyone", Rest.Quiet to "You see the call, but it makes no sound", Rest.Stop to "The call is stopped. You find it in Recents"); Rest.entries.forEach { one -> PickRow(if (one == Rest.Off) "Ring" else if (one == Rest.Quiet) "Quiet" else "Stop", rules.rest == one, one == Rest.Stop, about.getValue(one)) { model.rules { copy(rest = one) }; rest = false } } }
    }
}

@Composable
fun QuickScreen() {
    val stage = LocalStage.current; val model = stage.model; val quick = model.state.options.quick; var edit by remember { mutableStateOf<Int?>(null) }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Settings", stage.back, "Quick replies", bottom = 40.dp) {
            Label("Sent as a message when you decline a call. It costs what a message costs.", Yiu.body, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 12.dp))
            YiuCard { quick.forEachIndexed { at, text -> LinkRow(text) { edit = at } }; if (quick.size < 8) MenuRow(Symbols.Plus, "Another one", true, Yiu.colors.accentInk) { edit = quick.size } }
        }
        Sheets(edit, { edit = null }) { at -> var text by remember { mutableStateOf(quick.getOrElse(at) { "" }) }; SheetTitle(if (at < quick.size) "Change the reply" else "New reply"); Field("Reply", text, "Can’t talk now", 3) { text = it.take(300) }
            WideButton("Save", Modifier.padding(top = 12.dp)) { if (text.isNotBlank()) model.options { copy(quick = if (at < quick.size) quick.mapIndexed { i, old -> if (i == at) text.trim() else old } else quick + text.trim()) }; edit = null }
            if (at < quick.size) WideButton("Delete", Modifier.padding(top = 8.dp), main = false) { model.options { copy(quick = quick.filterIndexed { i, _ -> i != at }) }; edit = null } }
    }
}

@Composable
fun SpeedScreen() {
    val stage = LocalStage.current; val model = stage.model; val speed = model.state.options.speed; var pick by remember { mutableStateOf<Int?>(null) }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Settings", stage.back, "Speed dial", bottom = 40.dp) {
            Label("Hold the digit on the keypad to call. Tap one here to add or take away", Yiu.body, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 14.dp))
            for (line in 0..2) Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.spacedBy(10.dp)) { for (key in line * 3 + 1..line * 3 + 3) {
                val number = speed[key]; val person = number?.let(model::who); val name = if (key == 1) "Voicemail" else if (number == null) "Empty" else model.name(number)
                Column(Modifier.weight(1f).tapped(CardShape, Yiu.colors.surface) { if (key == 1) stage.outside.settings("voicemail") else if (number != null) model.options { copy(speed = speed - key) } else pick = key }.padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 10.dp).clearAndSetSemantics { contentDescription = "$key, " + if (number != null) "$name. Take away" else if (key == 1) "Voicemail" else "add someone" }, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                    if (key == 1 || number == null) Box(Modifier.size(54.dp).clip(CircleShape).background(if (key == 1) Color(0xFF6C707C) else Yiu.colors.control), Alignment.Center) { Label(if (key == 1) "1" else "+", digits(23, 28, 600), if (key == 1) Color.White else Yiu.colors.muted) } else Face(person, 54.dp)
                    Label(name.substringBefore(' ').takeIf { person != null } ?: name, Yiu.text(15, 20, 600).capped(), lines = 1); Label("$key", Yiu.text(14, 18), Yiu.colors.muted)
                }
            } }
        }
        Sheets(pick, { pick = null }) { key -> PickPerson("Who is on $key?", { model.who(it) == null || it !in speed.values }) { number -> model.options { copy(speed = speed + (key to number)) }; pick = null } }
    }
}
/** Chooses a number of someone in Contacts, in a sheet. */
@Composable
fun ColumnScope.PickPerson(title: String, fits: (String) -> Boolean = { true }, done: (String) -> Unit) {
    val model = LocalStage.current.model; var words by remember { mutableStateOf("") }; val all = remember(words, model.people) { model.find(words).flatMap { person -> person.numbers.map { person to it } }.filter { fits(it.second.text) }.take(60) }
    SheetTitle(title); Field("Name or number", words, "Name or number") { words = it }
    LazyColumn(Modifier.heightIn(max = 320.dp).padding(top = 8.dp)) { items(all.size) { at -> val (person, line) = all[at]; PersonRow(person, at == all.lastIndex, line.kind + ", " + model.nice(line.text)) { done(line.text) } }; if (all.isEmpty() && Numbers.clean(words).length > 2) item { MenuRow(Symbols.Phone, model.nice(words), true) { done(Numbers.clean(words)) } } }
}

@Composable
fun CardScreen() {
    val stage = LocalStage.current; val model = stage.model; val card = model.state.card; var pick by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Settings", stage.back, "Emergency card", bottom = 40.dp) {
            YiuCard {
                LinkRow("Blood type", end = card.blood.ifEmpty { "Not set" }) { pick = "Blood type" }; LinkRow("Allergies", card.allergies) { pick = "Allergies" }; LinkRow("Medicine", card.medicine) { pick = "Medicine" }
                LinkRow("Who to call", if (card.helperNumber.isEmpty()) "" else "${card.helper}, ${model.nice(card.helperNumber)}".trimStart(',', ' '), last = true) { pick = "who" }
            }
            YiuCard(Modifier.padding(top = 12.dp)) { SwitchRow("Show without unlocking", "A quiet message on the lock screen opens this card. Everyone who holds your phone can read it.", card.shown, true) { on -> model.card(card.copy(shown = on)) } }
            Label("Call 112 for help everywhere in Europe.", Yiu.second, Yiu.colors.muted, Modifier.padding(horizontal = 6.dp, vertical = 12.dp))
        }
        Sheets(pick, { pick = null }) { what -> when (what) {
            "who" -> PickPerson("Who to call") { model.card(card.copy(helper = model.who(it)?.shown.orEmpty(), helperNumber = it)); pick = null }
            "Blood type" -> { SheetTitle("Blood type"); FlowRow(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { for (type in listOf("0+", "0−", "A+", "A−", "B+", "B−", "AB+", "AB−")) Chip(type, card.blood == type, Yiu.colors.control) { model.card(card.copy(blood = if (card.blood == type) "" else type)); pick = null } } }
            else -> { var text by remember { mutableStateOf(if (what == "Allergies") card.allergies else card.medicine) }; SheetTitle(what); Field(what, text, "Nuts", 3) { text = it.take(400) }; WideButton("Save", Modifier.padding(top = 12.dp)) { model.card(if (what == "Allergies") card.copy(allergies = text.trim()) else card.copy(medicine = text.trim())); pick = null } }
        } }
    }
}

@Composable
fun SimsScreen() { val stage = LocalStage.current; val model = stage.model; val names = model.state.options.sims
    ScrollPage("Settings", stage.back, "SIM cards", bottom = 40.dp) { YiuCard { names.forEachIndexed { at, name -> var text by rememberSaveable { mutableStateOf(name) }; Column(Modifier.fillMaxWidth().rowLine(at == 1).padding(vertical = 8.dp)) { Label("SIM ${at + 1}", Yiu.second, Yiu.colors.muted); NameField("Name of SIM ${at + 1}", text, Modifier.fillMaxWidth()) { new -> text = new.take(14); if (text.isNotBlank()) model.options { copy(sims = sims.mapIndexed { i, old -> if (i == at) text.trim() else old }) } } } } } } }

@Composable
fun BinScreen() { val stage = LocalStage.current; val model = stage.model; val bin = model.state.bin
    ScrollPage("Settings", stage.back, "Bin", bottom = 40.dp) {
        if (bin.isEmpty()) Label("The bin is empty", Yiu.body, Yiu.colors.muted, Modifier.padding(6.dp))
        else { YiuCard { bin.forEachIndexed { at, one -> val person = remember(one) { Cards.read(one.card).firstOrNull() }; val left = 30 - (model.now().toInstant().toEpochMilli() - one.at) / 86_400_000; LinkRow(person?.shown ?: "Contact", "$left ${if (left == 1L) "day" else "days"} left", "Bring back", last = at == bin.lastIndex) { model.back(one) } } }; Box(Modifier.fillMaxWidth().padding(top = 10.dp), Alignment.Center) { TextButton("Empty the bin", Yiu.colors.danger) { model.empty() } } }
    } }
