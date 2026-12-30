package org.yiuos.contacts

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.yiuos.shared.*

private fun many(count: Int, one: String, more: String = one + "s") = if (count == 1) "1 $one" else "$count $more"

@Composable
fun GroupScreen(name: String) {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val all = remember(model.people, name) { model.members(name) }; val group = model.group(name); var sheet by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Contacts", stage.back, bottom = 40.dp, end = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { RoundButton(Symbols.Plus, "Add people") { stage.go("members $name") }; RoundButton(Symbols.Edit, "Change the group") { sheet = "edit" } } }) {
            Head(name, many(all.size, "person", "people"))
            val numbers = all.mapNotNull { it.numbers.firstOrNull()?.text }; val mails = all.mapNotNull { it.mails.firstOrNull()?.text }
            if (all.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) { if (numbers.isNotEmpty()) Big(Symbols.Message, "Write to all") { out.write(numbers) }; if (mails.isNotEmpty()) Big(Symbols.Mail, "Email to all") { out.mail(mails) }; Big(Symbols.Share, "Share") { out.share(all, name) } }
            if (all.isEmpty()) YiuCard { AddRow("Add people") { stage.go("members $name") } } else YiuCard { all.forEachIndexed { at, person -> PersonRow(person, at == all.lastIndex, model.extra(person).tie.ifEmpty { person.job }) } }
            SectionTitle("For everyone in $name")
            YiuCard {
                LinkRow("Ringtone", end = if (group.tone.isEmpty()) "Usual" else out.toneName(group.tone), symbol = Symbols.Bell) { out.pickTone(group.tone) { model.group(name) { copy(tone = it) } } }
                SwitchRow("Ring even when it is quiet", "", group.loud) { model.group(name) { copy(loud = it) } }; SwitchRow("On the first page of Phone", "", group.front, true) { model.group(name) { copy(front = it) } }
            }
            Small("Someone can be in more than one group.", Modifier.padding(top = 10.dp))
        }
        Sheets(sheet, { sheet = null }) { what -> when (what) {
            "edit" -> { SheetTitle(name); MenuRow(Symbols.Edit, "Give another name") { sheet = "name" }; MenuRow(Symbols.Delete, "Delete the group", true, Yiu.colors.danger, "The people stay") { sheet = null; stage.back(); model.removeGroup(name) } }
            else -> NameSheet("Name of the group", name, "Save") { new -> sheet = null; stage.back(); model.renameGroup(name, new); stage.go("group ${new.trim()}") }
        } }
    }
}
/** The title of a page with a small line under it. */
@Composable
private fun Head(title: String, second: String) { Label(title, Yiu.title, modifier = Modifier.padding(start = 6.dp).semantics { heading() }); Label(second, Yiu.second, Yiu.colors.muted, Modifier.padding(start = 6.dp, top = 2.dp, bottom = 14.dp)) }

@Composable
fun GroupsScreen() {
    val stage = LocalStage.current; val model = stage.model; val groups = (listOf("Family", "Friends", "Work") + model.groups).distinct().sortedBy(::plain); var new by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Settings", stage.back, "Groups", bottom = 40.dp) { YiuCard { groups.forEach { name -> LinkRow(name, many(model.members(name).size, "person", "people"), symbol = Symbols.People) { stage.go("group $name") } }; AddRow("New group") { new = true } } }
        Sheets(if (new) Unit else null, { new = false }) { NameSheet("New group", "", "Add") { new = false; model.addGroup(it); stage.go("group ${it.trim()}") } }
    }
}

@Composable
fun TouchScreen() {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; var who by remember { mutableStateOf<String?>(null) }; var picks by rememberSaveable { mutableStateOf(false) }
    val days = remember(model.people, model.now().toLocalDate()) { model.days(14) }; val away = model.away(); val touched = model.touched()
    if (picks) { androidx.activity.compose.BackHandler { picks = false }; OnePerson("Remind me about", { picks = false }) { picks = false; who = it.key }; return }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Contacts", stage.back, "Stay in touch", bottom = 40.dp) {
            if (!out.talks) LinkCard("Let Contacts look at your calls and messages", "To see who you have not talked to for a while") { out.allowTalks() }
            SectionTitle("These days"); YiuCard { if (days.isEmpty()) Label("Nobody has a birthday or a name day in the next two weeks", Yiu.body, Yiu.colors.muted, Modifier.padding(vertical = 14.dp)); days.take(12).forEachIndexed { at, day -> val last = at == minOf(days.size, 12) - 1; Said(day.person, day.title, model.saidDay(day), last) { stage.go("person ${day.person.key}") } } }
            if (away.isNotEmpty()) { SectionTitle("It has been a while"); YiuCard { away.forEachIndexed { at, person -> PersonRow(person, at == away.lastIndex, model.last(person)?.let { model.said(it, person.first).first } ?: "No call or message yet", end = { person.numbers.firstOrNull()?.let { line -> RoundButton(Symbols.Phone, "Call ${person.shown}", Green, Color.White) { out.call(line.text) } } }) } } }
            SectionTitle("Remind me about"); YiuCard { touched.forEach { person -> PersonRow(person, false, "", 40.dp, end = { TextButton(every(model.extra(person).days), Yiu.colors.muted) { who = person.key } }) { who = person.key } }; AddRow("Add someone") { picks = true } }
            YiuCard(Modifier.padding(top = 10.dp)) { SwitchRow("Birthdays and name days", "A notice in the morning", model.state.options.morning, true) { on -> model.options { copy(morning = on) } } }
            Small("Only the calls and messages on this phone are looked at. Nothing leaves it.", Modifier.padding(top = 10.dp))
        }
        Sheets(who?.let(model::person), { who = null }) { TouchChoice(it) { who = null } }
    }
}
@Composable
private fun Said(person: Person, title: String, second: String, last: Boolean, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().rowLine(last).clickable(role = Role.Button, onClick = onClick).heightIn(min = 60.dp).padding(vertical = 7.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Face(person, 44.dp); Column(Modifier.weight(1f)) { Label(title, Yiu.row); Label(second, Yiu.second, Yiu.colors.muted) }; Symbol(Symbols.Forward, 18.dp, Yiu.colors.muted) }

/** Chooses one person. */
@Composable
fun OnePerson(title: String, back: () -> Unit, first: String = "", other: () -> Unit = {}, done: (Person) -> Unit) { val model = LocalStage.current.model; var words by rememberSaveable { mutableStateOf("") }; val all = remember(words, model.people) { model.find(words) }
    Page(bottom = 40.dp) { item { BackLink("Cancel", back); Label(title, Yiu.title, modifier = Modifier.padding(start = 6.dp, bottom = 10.dp)) }; item { SearchField(words, "Name, number, place, note", { words = it }, Modifier.padding(bottom = 12.dp).semantics { contentDescription = "Search" }) }
        if (first.isNotEmpty()) item { YiuCard(Modifier.padding(bottom = 10.dp)) { AddRow(first, true, other) } }
        items(all.size, { all[it].key }) { at -> Box(Modifier.inCard(at == 0, at == all.lastIndex).padding(horizontal = 16.dp)) { PersonRow(all[at], at == all.lastIndex, "", 40.dp) { done(all[at]) } } } } }

@Composable
fun TidyScreen() {
    val stage = LocalStage.current; val model = stage.model; val doubles = remember(model.people, model.state.apart) { model.doubles() }; val homely = remember(model.people) { model.homely() }; val nameless = model.nameless(); val empty = model.empty(); val things = doubles.size + homely.size + nameless.size + empty.size; var sheet by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Settings", stage.back, bottom = 90.dp) {
            Head("Tidy up", if (things == 0) "Everything is in order" else many(things, "thing") + " to look at")
            if (doubles.isNotEmpty()) SectionTitle("Saved twice")
            for (all in doubles.take(30)) YiuCard(Modifier.padding(bottom = 10.dp)) { all.forEach { person -> PersonRow(person, false, (person.numbers.map { model.nice(it.text) } + person.mails.map { it.text }).joinToString(", ")) }; Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(8.dp)) { WideButton("Two people", Modifier.weight(1f), main = false) { model.apart(all) }; WideButton("Put together", Modifier.weight(1f)) { model.join(all) } } }
            if (homely.isNotEmpty() || nameless.isNotEmpty() || empty.isNotEmpty()) { SectionTitle("Also"); YiuCard {
                if (homely.isNotEmpty()) Row(Modifier.fillMaxWidth().rowLine(nameless.isEmpty() && empty.isEmpty()), verticalAlignment = Alignment.CenterVertically) { Row(Modifier.weight(1f).clickable(role = Role.Button) { stage.go("list homely") }.heightIn(min = 66.dp).padding(vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Symbol(Symbols.Phone); Column { Label("${homely.size} without +${model.code}", Yiu.row); Label("They do not work from abroad", Yiu.second, Yiu.colors.muted) } }; TextButton("Mend") { model.mend() } }
                if (nameless.isNotEmpty()) LinkRow("${nameless.size} without a name", symbol = Symbols.People, last = empty.isEmpty()) { stage.go("list nameless") }; if (empty.isNotEmpty()) LinkRow("${empty.size} without a number or email", symbol = Symbols.Close, last = true) { stage.go("list empty") }
            } }
            val bin = model.state.bin; if (bin.isNotEmpty()) { SectionTitle("Bin"); YiuCard { bin.forEachIndexed { at, one -> val person = remember(one) { model.inBin(one) }; val left = model.left(one)
                Row(Modifier.fillMaxWidth().rowLine(at == bin.lastIndex).heightIn(min = 62.dp).padding(vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { FaceOf(person, 44.dp, null); Column(Modifier.weight(1f)) { Label(person?.shown ?: "Contact", Yiu.row, lines = 1); Label(if (left == 1L) "Gone tomorrow" else "Gone in $left days", Yiu.second, Yiu.colors.muted) }; TextButton("Bring back") { model.back(one) } } } }
                Box(Modifier.padding(top = 10.dp)) { TextButton("Empty the bin") { sheet = true } } }
        }
        Sheets(if (sheet) Unit else null, { sheet = false }) { SheetTitle("Empty the bin?"); Label("Nobody can bring these contacts back.", Yiu.body, Yiu.colors.muted); WideButton("Empty", Modifier.padding(top = 14.dp)) { sheet = false; model.emptyBin() }; WideButton("Keep", Modifier.padding(top = 8.dp), main = false) { sheet = false } }
    }
}

/** The contacts behind one line of Tidy up. */
@Composable
fun ListScreen(what: String) {
    val stage = LocalStage.current; val model = stage.model; val all = when (what) { "nameless" -> model.nameless(); "empty" -> model.empty(); else -> model.homely() }; var on by rememberSaveable { mutableStateOf(emptyList<String>()) }; val chosen = all.filter { it.key in on }
    LaunchedEffect(all.isEmpty()) { if (all.isEmpty()) stage.back() }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Tidy up", stage.back, when (what) { "nameless" -> "Without a name"; "empty" -> "Without a number"; else -> "Without +${model.code}" }, bottom = 120.dp) {
            YiuCard { all.forEachIndexed { at, person -> val ticked = person.key in on; PersonRow(person, at == all.lastIndex, person.numbers.joinToString(", ") { model.nice(it.text) }.ifEmpty { person.note.lineSequence().first() }, end = { if (what != "homely") Box(Modifier.size(48.dp).toggleable(ticked, role = Role.Checkbox) { on = if (ticked) on - person.key else on + person.key }.semantics { contentDescription = "Choose ${person.shown}" }, Alignment.Center) { TickBox(ticked) } }) } }
        }
        if (chosen.isNotEmpty()) Below(110.dp) { WideButton("Delete ${chosen.size}", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) { on = emptyList(); model.remove(chosen) } }
    }
}

@Composable
fun CardScreen() {
    val stage = LocalStage.current; val model = stage.model; val me = model.state.me; var name by rememberSaveable { mutableStateOf(model.cardsOfMine.firstOrNull()?.name.orEmpty()) }; var sheet by remember { mutableStateOf<String?>(null) }
    if (model.cardsOfMine.none { it.name == name }) name = model.cardsOfMine.firstOrNull()?.name.orEmpty()
    val card = model.myCard(name); val shows = model.cardsOfMine.find { it.name == name }?.shows.orEmpty(); val code = remember(card) { if (card.numbers.isEmpty() && card.mails.isEmpty()) null else Qr.make(Cards.write(listOf(card), true)) }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Contacts", stage.back, "My card", bottom = if (code != null) 120.dp else 40.dp) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (one in model.cardsOfMine) Chip(one.name, one.name == name, Yiu.colors.control) { name = one.name }; Chip("New", false, Yiu.colors.control) { sheet = "new" } }
            if (code != null) { Column(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(28.dp)).background(Color.White).padding(bottom = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) { QrPicture(code, Modifier.widthIn(max = 260.dp)); Label(card.shown, Yiu.text(22, 28, 600), Color(0xFF17181D), Modifier.padding(horizontal = 16.dp), align = TextAlign.Center) }; Small("Someone points a camera at it to save you.", Modifier.padding(top = 10.dp)) }
            else Label(if (me.numbers.isEmpty() && me.mails.isEmpty()) "Write down your number or email once. Others then save you by pointing a camera at the code." else "This card says nothing yet. Turn something on below.", Yiu.body, Yiu.colors.muted, Modifier.padding(horizontal = 6.dp, vertical = 14.dp))
            val facts = listOf("Mobile" to me.numbers.firstOrNull()?.text?.let(model::nice).orEmpty(), "Email" to me.mails.firstOrNull()?.text.orEmpty(), "Address" to me.address, "Birthday" to dayText(me.birthday), "Works at" to me.job).filter { it.second.isNotEmpty() }
            SectionTitle("What it says"); YiuCard { for ((what, text) in facts) SwitchRow(what, text, what in shows) { model.show(name, what, it) }; LinkRow(if (me == Person()) "Write down your details" else "Change your details", symbol = Symbols.Edit, last = model.cardsOfMine.size < 2) { stage.go("details") }; if (model.cardsOfMine.size > 1) MenuRow(Symbols.Delete, "Delete this card", true, Yiu.colors.danger) { model.removeCard(name) } }
        }
        if (code != null) Below(110.dp) { WideButton("Share as a file", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), main = false) { stage.outside.share(listOf(card), card.shown) } }
        Sheets(sheet, { sheet = null }) { NameSheet("Name of the card", "", "Add") { sheet = null; model.addCard(it); name = it.trim() } }
    }
}
@Composable
fun DetailsScreen() { val stage = LocalStage.current; val model = stage.model; val me = model.state.me; var name by rememberSaveable { mutableStateOf(me.name) }; var number by rememberSaveable { mutableStateOf(me.numbers.firstOrNull()?.text.orEmpty()) }; var mail by rememberSaveable { mutableStateOf(me.mails.firstOrNull()?.text.orEmpty()) }; var address by rememberSaveable { mutableStateOf(me.address) }; var job by rememberSaveable { mutableStateOf(me.job) }; var birthday by rememberSaveable { mutableStateOf(me.birthday) }; var day by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("My card", stage.back, "Your details", bottom = 120.dp) { YiuCard { Write("Name", name) { name = it }; Write("Mobile", number, KeyboardType.Phone) { number = it }; Write("Email", mail, KeyboardType.Email) { mail = it }; Write("Address", address) { address = it }; Write("Works at", job) { job = it }; LinkRow("Birthday", end = dayText(birthday).ifEmpty { "Not set" }, last = true) { day = true } }; Small("This stays in Contacts. Others see only what you turn on for a card.", Modifier.padding(top = 10.dp)) }
        SaveBar("Save", stage.back) { model.me(Person(name = name.trim(), numbers = listOf(Line(number.trim())).filter { Numbers.clean(it.text).isNotEmpty() }, mails = listOf(Line(mail.trim(), "Home")).filter { it.text.isNotEmpty() }, address = address.trim(), job = job.trim(), birthday = birthday)); stage.back() }
        Sheets(if (day) Unit else null, { day = false }) { DaySheet("Birthday", birthday, true, model.now()) { birthday = it; day = false } }
    } }

@Composable
fun SettingsScreen() {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val options = model.state.options; val things = remember(model.people, model.state.apart) { model.things() }; val readers = remember { out.readers() }; var sheet by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Contacts", stage.back, "Settings", bottom = 40.dp) {
            YiuCard { LinkRow("My card", "Your QR code", symbol = Symbols.Card) { stage.go("me") }; LinkRow("Groups", model.groups.take(4).joinToString(", ").ifEmpty { "Family, Friends, Work" }, symbol = Symbols.People) { stage.go("groups") }; LinkRow("Stay in touch", "Birthdays, name days, reminders", symbol = Symbols.Heart) { stage.go("touch") }; LinkRow("Tidy up", if (things == 0) "Doubles, numbers, the bin" else many(things, "thing") + " to look at", symbol = Symbols.Merge, last = true) { stage.go("tidy") } }
            SectionTitle("Look"); YiuCard { Choices("Sort by", "", listOf("First name" to false, "Last name" to true), options.last) { model.options { copy(last = it) } }; SwitchRow("Show pictures", "", options.pictures) { model.options { copy(pictures = it) } }; SwitchRow("What you last did together", "Under the name", options.lately, true) { on -> model.options { copy(lately = on) }; if (on && !out.talks) out.allowTalks() } }
            SectionTitle("Yours"); YiuCard { LinkRow("Bring in contacts", "A file, a SIM card, an old phone", symbol = Symbols.Down) { sheet = "bring" }; LinkRow("Save all to a file", "For any phone, with the pictures", symbol = Symbols.Up) { out.saveFile() }; LinkRow("Locked backup", "Opens only with your password", symbol = Symbols.Lock, last = true) { sheet = "lock" } }
            val ours = readers.filter { it.ours }; val others = readers.filterNot { it.ours }
            SectionTitle("Who reads your contacts"); YiuCard {
                if (ours.isNotEmpty()) Row(Modifier.fillMaxWidth().rowLine(others.isEmpty()).heightIn(min = 66.dp).padding(vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Tile(Symbols.Shield, Color(0xFFDBE6F8), Color(0xFF173F78), 40.dp); Column { Label(ours.joinToString(", ") { it.name }, Yiu.row); Label("Of YiuOS", Yiu.second, Yiu.colors.muted) } }
                if (others.isEmpty()) Label("No other app", Yiu.row, modifier = Modifier.padding(vertical = 18.dp)) else Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { stage.go("readers") }.heightIn(min = 66.dp).padding(vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Tile(Symbols.Globe, Yiu.colors.control, Yiu.colors.ink, 40.dp); Column(Modifier.weight(1f)) { Label(many(others.size, "other app"), Yiu.row); Label("Tap to take it away", Yiu.second, Yiu.colors.muted) }; Symbol(Symbols.Forward, 18.dp, Yiu.colors.muted) }
            }
            Small("No account and no sync. Contacts has no internet permission.", Modifier.padding(top = 10.dp))
        }
        Sheets(sheet, { sheet = null }) { what -> when (what) {
            "bring" -> { SheetTitle("Bring in contacts"); MenuRow(Symbols.File, "From a file", second = "A vcf file from any phone") { sheet = null; out.bring("file") }; MenuRow(Symbols.Sim, "From the SIM card") { sheet = null; out.bring("sim") }; MenuRow(Symbols.Phone, "From an old phone") { sheet = "old" }; MenuRow(Symbols.Lock, "From a locked backup", true) { sheet = "open" } }
            "old" -> { SheetTitle("From an old phone"); Label("1. On the old phone, open its contacts app. Look in its settings for Export, Share all or Save to a file.\n2. Send that file to this phone, with Bluetooth or a cable.\n3. Choose the file here.", Yiu.body, Yiu.colors.muted, Modifier.padding(bottom = 14.dp)); WideButton("Choose the file") { sheet = null; out.bring("file") } }
            "open" -> { var word by remember { mutableStateOf("") }; SheetTitle("The password of the file"); Field("Password", word, "Password", kind = KeyboardType.Password, secret = true) { word = it }; WideButton("Choose the file", Modifier.padding(top = 14.dp)) { if (word.isNotEmpty()) { sheet = null; out.bringLocked(word) } } }
            else -> { var a by remember { mutableStateOf("") }; var b by remember { mutableStateOf("") }; var wrong by remember { mutableStateOf("") }; SheetTitle("Locked backup"); Label("Everybody, with pictures, notes, groups, reminders and the contacts that only YiuOS may see. Without the password nobody can open it, not even you.", Yiu.body, Yiu.colors.muted, Modifier.padding(bottom = 12.dp)); Field("Password for the file", a, "A password for the file", kind = KeyboardType.Password, secret = true) { a = it; wrong = "" }; Spacer(Modifier.height(10.dp)); Field("The same again", b, "The same again", kind = KeyboardType.Password, secret = true) { b = it; wrong = "" }
                if (wrong.isNotEmpty()) Label(wrong, Yiu.second, Yiu.colors.danger, Modifier.padding(top = 8.dp)); WideButton("Choose where to save", Modifier.padding(top = 14.dp)) { if (a.length < 6) wrong = "Use 6 letters or more" else if (a != b) wrong = "The two are not the same" else { sheet = null; out.saveLocked(a) } } }
        } }
    }
}

@Composable
fun ReadersScreen() { val stage = LocalStage.current; val all = remember { stage.outside.readers().filterNot { it.ours } }
    ScrollPage("Settings", stage.back, "Who reads contacts", bottom = 40.dp) { Label("These apps may read every contact, but not the ones that are only in YiuOS. Tap one, then Permissions, to take it away.", Yiu.body, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 12.dp)); if (all.isEmpty()) Nothing("No other app") else YiuCard { all.forEachIndexed { at, one -> LinkRow(one.name, last = at == all.lastIndex) { stage.outside.openReader(one.app) } } } } }
