package org.yiuos.contacts

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import org.yiuos.shared.*
import java.time.LocalDate
import java.time.MonthDay
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "1990-06-03" as "3 June 1990", "--06-03" as "3 June". */
fun dayText(text: String): String { val day = Cards.day(text); return if (day.isEmpty()) "" else if (day.startsWith("--")) MonthDay.parse(day).format(DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)) else LocalDate.parse(day).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)) }

/** One of the big buttons under a name. */
@Composable
fun RowScope.Big(symbol: Symbols, name: String, main: Boolean = false, onClick: () -> Unit) = Column(Modifier.weight(1f).heightIn(min = 68.dp).tapped(RoundedCornerShape(24.dp), if (main) Green else Yiu.colors.surface, onClick = onClick), Arrangement.spacedBy(5.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { val ink = if (main) Color.White else Yiu.colors.ink; Symbol(symbol, 22.dp, ink); Label(name, Yiu.text(14, 17, 600).capped(), ink, align = TextAlign.Center, lines = 2) }
/** A line in a card that adds something. */
@Composable
fun AddRow(text: String, last: Boolean = true, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().rowLine(last).clickable(role = Role.Button, onClick = onClick).heightIn(min = 54.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Symbol(Symbols.Plus, color = Yiu.colors.accentInk); Label(text, Yiu.row, Yiu.colors.accentInk) }

@Composable
fun PersonScreen(person: Person) {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val extra = model.extra(person); var sheet by remember { mutableStateOf<String?>(null) }
    val photos by produceState<Int?>(null, person.key) { value = out.photos(person) }
    fun one(all: List<Line>, what: String, use: (String) -> Unit) { if (all.size == 1) use(all[0].text) else if (all.isNotEmpty()) sheet = what }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Contacts", stage.back, end = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { RoundButton(Symbols.Star, if (person.star) "Take out of favourites" else "Add to favourites", if (person.star) Yiu.colors.accent else Yiu.colors.control, if (person.star) Color.White else Yiu.colors.ink) { model.save(person.copy(star = !person.star), null) }; RoundButton(Symbols.Edit, "Change") { stage.go("edit ${person.key}") } } }, bottom = 40.dp) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Face(person, 96.dp, true); Label(person.shown, Yiu.text(32, 38, 500, (-.8).sp), modifier = Modifier.padding(top = 10.dp).semantics { heading() }, align = TextAlign.Center, lines = 3); val about = model.about(person); if (about.isNotEmpty()) Label(about, Yiu.second, Yiu.colors.muted, align = TextAlign.Center); if (person.store == Told.STORE) Label("Only in YiuOS", Yiu.second, Yiu.colors.muted) }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                if (person.numbers.isNotEmpty()) { Big(Symbols.Phone, "Call", true) { one(person.numbers, "call", out::call) }; Big(Symbols.Message, "Message") { one(person.numbers, "write") { out.write(listOf(it)) } } }
                if (person.mails.isNotEmpty()) Big(Symbols.Mail, "Email") { one(person.mails, "mail") { out.mail(listOf(it)) } }
                Big(Symbols.Share, "Share") { out.share(listOf(person), person.shown) }
            }
            val last = model.last(person); if (last != null) model.said(last, person.first).let { (title, second) -> SignCard(if (last.call) Symbols.Clock else Symbols.Message, Color(0xFFD3EBDC), Color(0xFF11492F), title, second, null) } else if (!out.talks && person.numbers.isNotEmpty()) SignCard(Symbols.Clock, Color(0xFFD3EBDC), Color(0xFF11492F), "When did you last talk?", "Let Contacts look at your calls and messages") { out.allowTalks() }
            class Fact(val symbol: Symbols, val title: String, val second: String, val copy: String = title, val leads: Boolean = false, val onClick: () -> Unit)
            val facts = person.numbers.map { Fact(Symbols.Phone, model.nice(it.text), it.kind, it.text) { out.call(it.text) } } + person.mails.map { Fact(Symbols.Mail, it.text, it.kind) { out.mail(listOf(it.text)) } } + listOfNotNull(
                person.address.takeIf { it.isNotEmpty() }?.let { Fact(Symbols.Place, it, "Address") { out.map(it) } }, person.job.takeIf { it.isNotEmpty() }?.let { Fact(Symbols.Card, it, "Work") { out.copy(it) } },
                dayText(person.birthday).takeIf { it.isNotEmpty() }?.let { Fact(Symbols.Gift, it, model.birthday(person.birthday)) { out.day(person.birthday) } }, model.nameDay(person)?.let { date -> val day = "--%02d-%02d".format(date.monthValue, date.dayOfMonth); Fact(Symbols.Flag, dayText(day), "Name day") { out.day(day) } },
                person.site.takeIf { it.isNotEmpty() }?.let { Fact(Symbols.Globe, it, "Website") { out.web(it) } }) + person.family.map { tie -> val other = model.people.find { it.name == tie.text && it.key != person.key }; Fact(Symbols.People, tie.text, tie.kind, leads = other != null) { if (other != null) stage.go("person ${other.key}") else stage.go("edit ${person.key}") } }
            if (facts.isNotEmpty()) YiuCard { facts.forEachIndexed { at, fact -> Row(Modifier.fillMaxWidth().rowLine(at == facts.lastIndex).combinedClickable(role = Role.Button, onLongClickLabel = "Copy", onLongClick = { out.copy(fact.copy) }, onClick = fact.onClick).heightIn(min = 60.dp).padding(vertical = 7.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Symbol(fact.symbol); Column(Modifier.weight(1f)) { Label(fact.title, Yiu.row); if (fact.second.isNotEmpty()) Label(fact.second, Yiu.second, Yiu.colors.muted) }; if (fact.leads) Symbol(Symbols.Forward, 18.dp, Yiu.colors.muted) } } }
            if (!person.store.startsWith("SIM ")) { SectionTitle("Notes"); YiuCard { model.notes(person).forEach { (text, day) -> Row(Modifier.fillMaxWidth().rowLine(false).clickable(role = Role.Button) { sheet = "note $text" }.heightIn(min = 60.dp).padding(vertical = 7.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Symbol(Symbols.Note); Column(Modifier.weight(1f)) { Label(text, Yiu.row); if (day != null) Label(day.format(DateTimeFormatter.ofPattern(if (day.year == model.now().year) "d MMMM" else "d MMMM yyyy", Locale.ENGLISH)), Yiu.second, Yiu.colors.muted) } } }; AddRow("Write a note") { sheet = "note" } } }
            if (person.numbers.isNotEmpty() || (photos ?: 0) > 0) { SectionTitle("Together"); YiuCard {
                val calls = person.numbers.isNotEmpty(); photos?.takeIf { it > 0 }?.let { LinkRow("Photos with ${person.first}", "From Gallery, $it of them", symbol = Symbols.Photo, last = !calls) { out.openPhotos(person) } }
                if (calls) { LinkRow("Your messages", symbol = Symbols.Message) { one(person.numbers, "write") { out.write(listOf(it)) } }; LinkRow("All calls", symbol = Symbols.Clock, last = true) { out.calls(person.numbers[0].text) } }
            } }
            if (!person.store.startsWith("SIM ")) { SectionTitle("For ${person.first} only"); YiuCard {
                LinkRow("Ringtone", end = if (person.tone.isEmpty()) "Usual" else out.toneName(person.tone), symbol = Symbols.Bell) { out.pickTone(person.tone) { model.save(person.copy(tone = it), null) } }
                SwitchRow("Ring even when it is quiet", "", extra.loud) { on -> model.extra(person) { copy(loud = on) } }
                LinkRow("Stay in touch", if (extra.days == 0) "Tells you when you have not talked for a while" else "Reminds you after ${span(extra.days)}", symbol = Symbols.Heart, last = true) { sheet = "touch" }
            } }
            YiuCard(Modifier.padding(top = 12.dp)) { if (person.id > 0) MenuRow(Symbols.Home, "Put on Home") { out.showOnHome(person) }; MenuRow(Symbols.Delete, "Delete", true, Yiu.colors.danger, "30 days in the bin") { stage.back(); model.remove(listOf(person)) } }
        }
        Sheets(sheet, { sheet = null }) { what -> when {
            what == "touch" -> TouchChoice(person) { sheet = null }
            what == "note" -> { var text by rememberSaveable { mutableStateOf("") }; SheetTitle("A note about ${person.first}"); Field("Note", text, "What you want to remember", lines = 3) { text = it }; WideButton("Save", Modifier.padding(top = 14.dp)) { sheet = null; model.note(person, text) } }
            what.startsWith("note ") -> { val text = what.drop(5); SheetTitle(text); MenuRow(Symbols.Copy, "Copy") { sheet = null; out.copy(text) }; MenuRow(Symbols.Delete, "Delete this note", true, Yiu.colors.danger) { sheet = null; model.unnote(person, text) } }
            else -> { SheetTitle(person.shown); val all = if (what == "mail") person.mails else person.numbers; all.forEachIndexed { at, line -> MenuRow(when (what) { "mail" -> Symbols.Mail; "write" -> Symbols.Message; else -> Symbols.Phone }, if (what == "mail") line.text else model.nice(line.text), at == all.lastIndex, second = line.kind) { sheet = null; when (what) { "mail" -> out.mail(listOf(line.text)); "write" -> out.write(listOf(line.text)); else -> out.call(line.text) } } } }
        } }
    }
}
fun span(days: Int) = when (days) { 7 -> "a week"; 14 -> "two weeks"; 30 -> "a month"; 90 -> "three months"; else -> "$days days" }
fun every(days: Int) = when (days) { 7 -> "Every week"; 14 -> "Every 2 weeks"; 30 -> "Every month"; 90 -> "Every 3 months"; else -> "Every $days days" }
/** After how long to remind. */
@Composable
fun ColumnScope.TouchChoice(person: Person, done: () -> Unit) { val stage = LocalStage.current; val now = stage.model.extra(person).days
    SheetTitle("Remind me about ${person.first}"); Label("When you have not talked or written for", Yiu.second, Yiu.colors.muted, Modifier.padding(bottom = 4.dp))
    for (days in listOf(7, 14, 30, 90)) PickRow(span(days).replaceFirstChar { it.uppercase() }, now == days) { stage.model.touch(person, days); if (!stage.outside.talks) stage.outside.allowTalks(); done() }; PickRow("No reminder", now == 0, true) { stage.model.touch(person, 0); done() } }

private val PersonSaver = Saver<Person, String>({ JSONObject().put("told", Told.write(it)).put("numbers", lines(it.numbers)).put("mails", lines(it.mails)).put("store", it.store).put("birthday", it.birthday).put("nameDay", it.nameDay).put("note", it.note).toString() }, { text -> JSONObject(text).run { Told.read(getString("told"))!!.copy(numbers = lines("numbers"), mails = lines("mails"), store = getString("store"), birthday = getString("birthday"), nameDay = getString("nameDay"), note = getString("note")) } })
private fun lines(all: List<Line>) = org.json.JSONArray(all.flatMap { listOf(it.text, it.kind) })
private fun JSONObject.lines(name: String) = getJSONArray(name).let { all -> List(all.length() / 2) { Line(all.getString(it * 2), all.getString(it * 2 + 1)) } }

/** Changes [old], or makes a new contact. [asked] is what to add: a number, and in new lines a name and an email. [saved] gets the key instead of going back. */
@Composable
fun EditScreen(old: Person?, asked: String, image: ByteArray? = null, saved: ((String) -> Unit)? = null) {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val stores = remember { out.stores() }
    val new = remember { asked.split('\n').let { all -> Person(name = all.getOrElse(1) { "" }, numbers = listOf(Line(all[0].trim())), mails = listOf(Line(all.getOrElse(2) { "" }, "Home")).filter { it.text.isNotEmpty() }, store = stores.firstOrNull()?.first.orEmpty()) } }
    val first = remember { old?.let { it.copy(numbers = it.numbers.ifEmpty { listOf(Line("")) }) } ?: new }
    val filled = remember { if (old == null) first else first.copy(numbers = (old.numbers + new.numbers.filter { one -> one.text.isNotEmpty() && old.numbers.none { Numbers.same(it.text, one.text, model.code) } }).ifEmpty { listOf(Line("")) }, mails = old.mails + new.mails.filter { one -> old.mails.none { it.text.equals(one.text, true) } }) }
    var person by rememberSaveable(stateSaver = PersonSaver) { mutableStateOf(filled) }; val was = remember { model.extra(old).tie }; var tie by rememberSaveable { mutableStateOf(was) }
    var picture by remember { mutableStateOf(image) }; var sheet by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    val dirty = person != first || picture != null || tie != was; val sim = person.store.startsWith("SIM "); val hidden = person.store == Told.STORE
    fun close() { if (dirty) sheet = "leave" else stage.back() }
    fun save() {
        if (busy) return
        if (person.name.isBlank() && person.numbers.all { Numbers.clean(it.text).isEmpty() } && person.mails.all { it.text.isBlank() }) { out.say("Write a name or a number first"); return }
        busy = true; model.save(person, model.extra(old).copy(tie = tie.trim()), picture) { key -> busy = false; if (key == null) out.say("This could not be saved") else if (saved != null) saved(key) else { stage.back(); if (old != null && old.key != key) { stage.back(); stage.go("person $key") } } }
    }
    BackHandler(dirty) { sheet = "leave" }
    Box(Modifier.fillMaxSize()) {
        ScrollPage(if (old == null) "Contacts" else old.first, ::close, if (old == null) "New contact" else "Change", bottom = 120.dp) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 14.dp)) {
                val fresh = remember(picture) { picture?.takeIf { it.isNotEmpty() }?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap() }
                if (fresh != null) FaceOf(person, 88.dp, fresh) else if (person.name.isBlank() && person.photo.isEmpty()) FaceOf(null, 88.dp, null, "+") else Face(person.copy(photo = if (picture != null) "" else person.photo), 88.dp, true)
                Box(Modifier.align(Alignment.BottomEnd).offset(10.dp, 6.dp)) { RoundButton(Symbols.Photo, "Choose a picture") { if (fresh != null || picture == null && person.photo.isNotEmpty()) sheet = "picture" else out.pickPhoto { picture = it } } }
            }
            YiuCard {
                Write("Name", person.name) { person = person.copy(name = it.replace('\n', ' ')) }
                person.numbers.forEachIndexed { at, line -> Row(Modifier.fillMaxWidth().rowLine(false), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Write(if (at == 0) "Number" else "Number ${at + 1}", line.text, KeyboardType.Phone, true) { text -> person = person.copy(numbers = person.numbers.toMutableList().also { it[at] = line.copy(text = text) }) } }; PillButton(line.kind, "number ${at + 1}") { sheet = "kind $at" } } }
                if (!sim) AddRow("Another number") { person = person.copy(numbers = person.numbers + Line("", if (person.numbers.any { it.kind == "Mobile" }) "Home" else "Mobile")) }
            }
            if (!sim) {
                YiuCard(Modifier.padding(top = 10.dp)) { Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 14.dp)) { Label("Groups", Yiu.row); FlowRow(Modifier.padding(top = 9.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                    Chip("None", person.groups.isEmpty(), Yiu.colors.control) { person = person.copy(groups = emptyList()) }
                    for (name in (listOf("Family", "Friends", "Work") + model.groups + person.groups).distinct()) { val on = name in person.groups; Chip(name, on, Yiu.colors.control) { person = person.copy(groups = if (on) person.groups - name else person.groups + name) } }
                    Chip("New", false, Yiu.colors.control) { sheet = "group" }
                } } }
                YiuCard(Modifier.padding(top = 10.dp)) {
                    val mails = person.mails.ifEmpty { listOf(Line("", "Home")) }
                    mails.forEachIndexed { at, line -> Write(if (at == 0) "Email" else "Email ${at + 1}", line.text, KeyboardType.Email) { text -> person = person.copy(mails = mails.toMutableList().also { it[at] = line.copy(text = text) }.filter { it.text.isNotEmpty() || mails.size > 1 }) } }
                    if (mails.all { it.text.isNotBlank() }) AddRow("Another email", false) { person = person.copy(mails = mails + Line("", "Work")) }
                    Write("Address", person.address, lines = 3) { person = person.copy(address = it) }; Write("Works at", person.job) { person = person.copy(job = it) }; Write("Who it is to you, like sister or dentist", tie) { tie = it }
                    LinkRow("Birthday", end = dayText(person.birthday).ifEmpty { "Not set" }, symbol = Symbols.Gift) { sheet = "Birthday" }; LinkRow("Name day", end = dayText(person.nameDay).ifEmpty { "By the name" }, symbol = Symbols.Flag) { sheet = "Name day" }
                    LinkRow("Belongs to", end = person.family.joinToString(", ") { it.text }.ifEmpty { "Nobody" }, symbol = Symbols.People) { sheet = "family" }
                    Write("Website", person.site, KeyboardType.Uri) { person = person.copy(site = it) }; Write("Note", person.note, last = true, lines = 5) { person = person.copy(note = it) }
                }
            }
            if (old == null && stores.size > 1 && !hidden) YiuCard(Modifier.padding(top = 10.dp)) { Choices("Save in", if (sim) "A SIM card keeps only the name and one number" else "", stores.map { it.second to it.first }, person.store, true) { person = person.copy(store = it) } }
            if (!sim) YiuCard(Modifier.padding(top = 10.dp)) { SwitchRow("Only in YiuOS", "Other apps cannot read this contact", hidden, true) { on -> person = person.copy(store = if (on) Told.STORE else first.store.takeIf { it != Told.STORE } ?: stores.firstOrNull()?.first.orEmpty()) } }
        }
        SaveBar("Save", ::close, ::save)
        Sheets(sheet, { sheet = null }) { what -> when {
            what == "leave" -> { SheetTitle("Leave without saving?"); WideButton("Save", Modifier.padding(top = 6.dp)) { sheet = null; save() }; WideButton("Leave", Modifier.padding(top = 8.dp), main = false) { sheet = null; stage.back() } }
            what == "picture" -> { SheetTitle("Picture"); MenuRow(Symbols.Photo, "Choose another") { sheet = null; out.pickPhoto { picture = it } }; MenuRow(Symbols.Delete, "Take it away", true, Yiu.colors.danger) { sheet = null; picture = ByteArray(0) } }
            what == "group" -> NameSheet("New group", "", "Add") { sheet = null; person = person.copy(groups = person.groups + it.trim()) }
            what == "family" -> FamilySheet(person) { person = person.copy(family = it) }
            what.startsWith("kind ") -> { val at = what.drop(5).toInt(); SheetTitle("This number is"); for (name in listOf("Mobile", "Home", "Work", "Other")) PickRow(name, person.numbers.getOrNull(at)?.kind == name) { person = person.copy(numbers = person.numbers.mapIndexed { i, line -> if (i == at) line.copy(kind = name) else line }); sheet = null }; MenuRow(Symbols.Delete, "Take this number away", true, Yiu.colors.danger) { person = person.copy(numbers = person.numbers.filterIndexed { i, _ -> i != at }); sheet = null } }
            else -> DaySheet(what, if (what == "Birthday") person.birthday else person.nameDay, what == "Birthday", model.now()) { new -> person = if (what == "Birthday") person.copy(birthday = new) else person.copy(nameDay = new); sheet = null }
        } }
    }
}

/** Who belongs to [person], and as what. */
@Composable
private fun ColumnScope.FamilySheet(person: Person, change: (List<Line>) -> Unit) {
    val model = LocalStage.current.model; var words by rememberSaveable { mutableStateOf("") }; var chosen by rememberSaveable { mutableStateOf("") }; var adds by rememberSaveable { mutableStateOf(person.family.isEmpty()) }
    if (chosen.isNotEmpty()) { SheetTitle("${chosen.substringBefore(' ')} is the"); FlowRow(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { for (tie in listOf("Mother", "Father", "Sister", "Brother", "Child", "Husband or wife", "Partner", "Friend", "Relative")) Chip(tie, false, Yiu.colors.control) { change(person.family + Line(chosen, tie)); chosen = ""; words = ""; adds = false } }; return }
    SheetTitle("Belongs to")
    if (!adds) { person.family.forEach { tie -> Row(Modifier.fillMaxWidth().rowLine(false).heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Label(tie.text, Yiu.row); Label(tie.kind, Yiu.second, Yiu.colors.muted) }; TextButton("Take away") { change(person.family - tie); if (person.family.size == 1) adds = true } } }; AddRow("Add someone") { adds = true }; return }
    Field("Name", words, "Name") { words = it }; val found = remember(words, model.people) { model.find(words).filter { it.key != person.key && it.name.isNotBlank() }.take(40) }
    LazyColumn(Modifier.heightIn(max = 300.dp).padding(top = 8.dp)) {
        if (words.isNotBlank() && found.none { plain(it.name) == plain(words.trim()) }) item { AddRow("“${words.trim()}”, not in Contacts", false) { chosen = words.trim() } }
        items(found.size, { found[it].key }) { at -> PersonRow(found[at], at == found.lastIndex, "", 40.dp, end = { }) { chosen = found[at].name } }
    }
}
