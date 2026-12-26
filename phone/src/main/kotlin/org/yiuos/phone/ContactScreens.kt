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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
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
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZonedDateTime

@Composable
private fun RowScope.Big(symbol: Symbols, name: String, main: Boolean = false, onClick: () -> Unit) = Column(Modifier.weight(1f).heightIn(min = 66.dp).tapped(RoundedCornerShape(24.dp), if (main) Green else Yiu.colors.surface, onClick = onClick), Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { val ink = if (main) Color.White else Yiu.colors.ink; Symbol(symbol, color = ink); Label(name, Yiu.text(14, 18, 600).capped(), ink, lines = 1) }

@Composable
fun PersonScreen(person: Person) {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val extra = model.extra(person)
    var pick by remember { mutableStateOf<String?>(null) }
    fun one(all: List<Line>, what: String, use: (String) -> Unit) { if (all.size == 1) use(all[0].text) else if (all.isNotEmpty()) pick = what }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Contacts", stage.back, end = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { RoundButton(Symbols.Star, if (person.star) "Take out of favourites" else "Add to favourites", if (person.star) Yiu.colors.accent else Yiu.colors.control, if (person.star) Color.White else Yiu.colors.ink) { model.save(person.copy(star = !person.star)) }; RoundButton(Symbols.Edit, "Change") { stage.go("edit ${person.key}") } } }, bottom = 40.dp) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Face(person, 104.dp); Label(person.shown, Yiu.text(32, 38, 500, (-.8).sp), modifier = Modifier.padding(top = 10.dp).semantics { heading() }, align = TextAlign.Center, lines = 3); if (person.group.isNotEmpty()) Label(person.group, Yiu.body, Yiu.colors.muted) }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
                if (person.numbers.isNotEmpty()) { Big(Symbols.Phone, "Call", true) { one(person.numbers, "call", stage.call) }; Big(Symbols.Message, "Message") { one(person.numbers, "write") { out.write(it) } } }
                if (person.mails.isNotEmpty()) Big(Symbols.Mail, "Email") { one(person.mails, "mail", out::mail) }
                Big(Symbols.Share, "Share") { out.shareCard(person) }
            }
            val sim = if (out.sims > 1) ". " + (if (model.sim(person.numbers.firstOrNull()?.text.orEmpty()) == 0) "Asks for the SIM" else "Calls with ${model.state.options.sims[model.sim(person.numbers.first().text) - 1]}") else ""
            class Fact(val symbol: Symbols, val title: String, val second: String, val copy: String = title, val onClick: () -> Unit)
            val facts = person.numbers.map { Fact(Symbols.Phone, model.nice(it.text), it.kind + sim, it.text) { stage.call(it.text) } } + person.mails.map { Fact(Symbols.Mail, it.text, it.kind) { out.mail(it.text) } } + listOfNotNull(
                person.address.takeIf { it.isNotEmpty() }?.let { Fact(Symbols.Place, it, "Address") { out.map(it) } }, Say.date(person.birthday).takeIf { it.isNotEmpty() }?.let { Fact(Symbols.Gift, it, "Birthday, in Calendar") { out.day(person.birthday) } }, Say.date(person.nameDay).takeIf { it.isNotEmpty() }?.let { Fact(Symbols.Flag, it, "Name day") { out.day(person.nameDay) } },
                person.site.takeIf { it.isNotEmpty() }?.let { Fact(Symbols.Globe, it, "Website") { out.web(it) } }, person.note.takeIf { it.isNotEmpty() }?.let { Fact(Symbols.Edit, it, "Note") { stage.go("edit ${person.key}") } })
            if (facts.isNotEmpty()) YiuCard { facts.forEachIndexed { at, fact -> Row(Modifier.fillMaxWidth().rowLine(at == facts.lastIndex).combinedClickable(role = Role.Button, onLongClickLabel = "Copy", onLongClick = { out.copy(fact.copy) }, onClick = fact.onClick).heightIn(min = 62.dp).padding(vertical = 6.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Symbol(fact.symbol); Column(Modifier.weight(1f)) { Label(fact.title, Yiu.row); Label(fact.second, Yiu.second, Yiu.colors.muted) } } } }
            CallsCard(remember(model.calls, person) { model.calls.filter { model.who(it.number)?.key == person.key } })
            SectionTitle("For ${person.shown} only")
            YiuCard {
                LinkRow("Ringtone", end = if (person.tone.isEmpty()) "Usual" else out.toneName(person.tone), symbol = Symbols.Bell) { out.pickTone(person.tone) { model.save(person.copy(tone = it)) } }
                if (out.sims > 1) Choices("Call with", "", listOf("Usual" to 0) + model.state.options.sims.mapIndexed { at, name -> name to at + 1 }, extra.sim) { model.extra(person) { copy(sim = it) } }
                SwitchRow("Ring even when it is quiet", "", extra.loud, true) { on -> if (on) out.loud { model.extra(person) { copy(loud = true) } } else model.extra(person) { copy(loud = false) } }
            }
            val blocked = person.numbers.isNotEmpty() && person.numbers.all { model.blocked(it.text) }
            YiuCard(Modifier.padding(top = 12.dp)) {
                if (person.numbers.isNotEmpty()) { MenuRow(Symbols.Home, "Put on Home") { out.showOnHome(person) }; MenuRow(Symbols.Bell, "Remind me to call") { pick = "remind" }; MenuRow(Symbols.Block, if (blocked) "Unblock" else "Block", color = if (blocked) Yiu.colors.ink else Yiu.colors.danger) { person.numbers.forEach { if (blocked) model.free(it.text) else model.block(it.text) }; if (!blocked) out.say("${person.shown} can’t call you now") } }
                MenuRow(Symbols.Delete, "Delete", true, Yiu.colors.danger, "30 days in the bin") { pick = "delete" }
            }
        }
        Sheets(pick?.takeIf { it != "remind" }, { pick = null }) { what ->
            if (what == "delete") { SheetTitle("Delete ${person.shown}?"); Label("You can bring the contact back for 30 days, without the picture.", Yiu.body, Yiu.colors.muted); WideButton("Delete", Modifier.padding(top = 14.dp)) { pick = null; stage.back(); model.remove(person) }; WideButton("Keep", Modifier.padding(top = 8.dp), main = false) { pick = null } }
            else { SheetTitle(person.shown); val all = if (what == "mail") person.mails else person.numbers; all.forEachIndexed { at, line -> MenuRow(when (what) { "mail" -> Symbols.Mail; "write" -> Symbols.Message; else -> Symbols.Phone }, if (what == "mail") line.text else model.nice(line.text), at == all.lastIndex, second = line.kind) { pick = null; when (what) { "mail" -> out.mail(line.text); "write" -> out.write(line.text); else -> stage.call(line.text) } } } }
        }
        RemindSheet(if (pick == "remind") person.numbers.first().text else null) { pick = null }
    }
}

/** A number that is not in Contacts. */
@Composable
fun NumberScreen(number: String) {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; var later by remember { mutableStateOf<String?>(null) }; val blocked = model.blocked(number)
    model.who(number)?.let { PersonScreen(it); return }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Phone", stage.back, bottom = 40.dp) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Face(null, 104.dp); Label(model.name(number), Yiu.text(32, 38, 500, (-.8).sp), modifier = Modifier.padding(top = 10.dp).semantics { heading() }, align = TextAlign.Center); if (model.seller(number)) Label("Said to be a seller", Yiu.body, Yiu.colors.danger) else if (Numbers.foreign(number, model.code)) Label("From another country", Yiu.body, Yiu.colors.muted) }
            if (number.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) { Big(Symbols.Phone, "Call", true) { stage.call(number) }; Big(Symbols.Message, "Message") { out.write(number) }; Big(Symbols.Copy, "Copy") { out.copy(number) } }
                YiuCard { MenuRow(Symbols.Plus, "Add to Contacts") { stage.go("new $number") }; MenuRow(Symbols.Bell, "Remind me to call") { later = number }; MenuRow(Symbols.Block, if (blocked) "Unblock" else "Block", true, if (blocked) Yiu.colors.ink else Yiu.colors.danger) { if (blocked) model.free(number) else model.block(number) } }
            }
            CallsCard(remember(model.calls, number) { model.calls.filter { if (number.isEmpty()) it.hidden else Numbers.same(it.number, number, model.code) } })
        }
        RemindSheet(later) { later = null }
    }
}

private fun pack(person: Person) = JSONObject().put("text", Cards.write(listOf(person))).put("rest", JSONArray(listOf(person.id, person.key, person.photo, person.tone, person.store, person.name, person.birthday, person.nameDay))).put("numbers", JSONArray(person.numbers.flatMap { listOf(it.text, it.kind) })).put("mails", JSONArray(person.mails.flatMap { listOf(it.text, it.kind) })).toString()
private fun unpack(text: String): Person { val json = JSONObject(text); val rest = json.getJSONArray("rest"); fun lines(name: String) = json.getJSONArray(name).let { all -> List(all.length() / 2) { Line(all.getString(it * 2), all.getString(it * 2 + 1)) } }
    return (Cards.read(json.getString("text")).firstOrNull() ?: Person()).copy(id = rest.getLong(0), key = rest.getString(1), photo = rest.getString(2), tone = rest.getString(3), store = rest.getString(4), name = rest.getString(5), birthday = rest.getString(6), nameDay = rest.getString(7), numbers = lines("numbers"), mails = lines("mails")) }
private val PersonSaver = androidx.compose.runtime.saveable.Saver<Person, String>({ pack(it) }, { unpack(it) })

@Composable
private fun Write(name: String, value: String, kind: KeyboardType = KeyboardType.Text, last: Boolean = false, lines: Int = 1, change: (String) -> Unit) = Column(Modifier.fillMaxWidth().rowLine(last).padding(vertical = 8.dp)) {
    Label(name, Yiu.second, Yiu.colors.muted, Modifier.clearAndSetSemantics { })
    BasicTextField(value, { change(it.take(2000)) }, Modifier.fillMaxWidth().semantics { contentDescription = name }, textStyle = Yiu.text(18, 24).copy(color = Yiu.colors.ink), singleLine = lines == 1, cursorBrush = SolidColor(Yiu.colors.accentInk), keyboardOptions = KeyboardOptions(if (kind == KeyboardType.Text) KeyboardCapitalization.Words else KeyboardCapitalization.None, kind == KeyboardType.Text, kind), decorationBox = { field -> Box(Modifier.heightIn(min = 40.dp), Alignment.CenterStart) { field() } })
}
/** Buttons that stay at the bottom while the page scrolls under them. */
@Composable
fun BoxScope.Bottom(save: String, cancel: () -> Unit, done: () -> Unit) = Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent, .34f to Yiu.colors.background)).imePadding().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 26.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp)) { WideButton("Cancel", Modifier.weight(1f), main = false, onClick = cancel); WideButton(save, Modifier.weight(1.5f), onClick = done) }

/** Changes [old], or makes a new contact with [number]. A name and an email can follow in new lines. */
@Composable
fun EditScreen(old: Person?, number: String) {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val stores = remember { out.stores() }
    val first = remember { old?.let { it.copy(birthday = it.birthday, nameDay = it.nameDay, numbers = it.numbers.ifEmpty { listOf(Line("")) }) } ?: number.split('\n').let { (it.getOrElse(1) { "" }) to it.getOrElse(2) { "" } }.let { (name, mail) -> Person(name = name, numbers = listOf(Line(number.substringBefore('\n').trim())), mails = listOf(Line(mail, "Home")).filter { it.text.isNotEmpty() }, store = stores.firstOrNull()?.first.orEmpty()) } }
    var person by rememberSaveable(stateSaver = PersonSaver) { mutableStateOf(first) }; var more by rememberSaveable { mutableStateOf(first.mails.isNotEmpty() || old != null && listOf(old.address, old.birthday, old.nameDay, old.site, old.note).any { it.isNotEmpty() }) }
    var picture by remember { mutableStateOf<ByteArray?>(null) }; var leave by remember { mutableStateOf(false) }; var kind by remember { mutableStateOf<Pair<Boolean, Int>?>(null) }; var day by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    val dirty = person != first || picture != null
    fun close() { if (dirty) leave = true else stage.back() }
    fun save() {
        if (busy) return
        if (person.name.isBlank() && person.numbers.all { Numbers.clean(it.text).isEmpty() } && person.mails.all { it.text.isBlank() }) { out.say("Write a name or a number first"); return }
        busy = true; model.save(person, picture) { worked -> busy = false; if (worked) stage.back() else out.say("This could not be saved") }
    }
    BackHandler(dirty) { leave = true }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Contacts", ::close, bottom = 120.dp) {
            Box(Modifier.align(Alignment.CenterHorizontally)) {
                val fresh = remember(picture) { picture?.takeIf { it.isNotEmpty() }?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }?.let { it.asImageBitmap() } }
                if (fresh != null) FaceOf(person, 96.dp, fresh) else Face(person.copy(photo = if (picture != null) "" else person.photo), 96.dp)
                Box(Modifier.align(Alignment.BottomEnd).offset(8.dp, 4.dp)) { RoundButton(Symbols.Photo, "Choose a picture") { out.pickPhoto { picture = it } } }
            }
            if (picture?.isNotEmpty() == true || picture == null && person.photo.isNotEmpty()) Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp)) { TextButton("Take the picture away") { picture = ByteArray(0) } }
            YiuCard(Modifier.padding(top = 16.dp)) {
                Write("Name", person.name) { person = person.copy(name = it.replace('\n', ' ')) }
                person.numbers.forEachIndexed { at, line -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Write(line.kind, line.text, KeyboardType.Phone) { text -> person = person.copy(numbers = person.numbers.toMutableList().also { it[at] = line.copy(text = text) }) } }; Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { kind = false to at }.semantics { contentDescription = "What number ${at + 1} is" }, Alignment.Center) { Symbol(Symbols.Expand, 20.dp, Yiu.colors.muted) } } }
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { person = person.copy(numbers = person.numbers + Line("", if (person.numbers.any { it.kind == "Mobile" }) "Home" else "Mobile")) }.heightIn(min = 54.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Symbol(Symbols.Plus, color = Yiu.colors.accentInk); Label("Another number", Yiu.row, Yiu.colors.accentInk) }
            }
            if (old == null && stores.size > 1) YiuCard(Modifier.padding(top = 10.dp)) { Choices("Save in", if (person.store.startsWith("SIM ")) "A SIM card keeps only the name and one number" else "", stores.map { it.second to it.first }, person.store, true) { person = person.copy(store = it) } }
            if (!person.store.startsWith("SIM ")) {
                val groups = remember(model.people) { (listOf("Family", "Friends", "Work") + model.people.map { it.group }).filter { it.isNotBlank() }.distinct() }
                YiuCard(Modifier.padding(top = 10.dp)) { Choices("Group", "", listOf("None" to "") + groups.map { it to it }, person.group, true) { person = person.copy(group = it) } }
                YiuCard(Modifier.padding(top = 10.dp)) {
                    if (!more) LinkRow("More", "Email, address, birthday, name day, website, note", symbol = Symbols.Expand, last = true) { more = true }
                    else {
                        val mails = person.mails.ifEmpty { listOf(Line("", "Home")) }
                        mails.forEachIndexed { at, line -> Write(if (mails.size == 1) "Email" else "Email, ${line.kind.lowercase()}", line.text, KeyboardType.Email) { text -> person = person.copy(mails = mails.toMutableList().also { it[at] = line.copy(text = text) }) } }
                        if (mails.all { it.text.isNotBlank() }) Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { person = person.copy(mails = mails + Line("", "Work")) }.heightIn(min = 54.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Symbol(Symbols.Plus, color = Yiu.colors.accentInk); Label("Another email", Yiu.row, Yiu.colors.accentInk) }
                        Write("Address", person.address, lines = 3) { person = person.copy(address = it) }
                        LinkRow("Birthday", end = Say.date(person.birthday).ifEmpty { "Not set" }) { day = "Birthday" }; LinkRow("Name day", end = Say.date(person.nameDay).ifEmpty { "Not set" }) { day = "Name day" }
                        Write("Website", person.site, KeyboardType.Uri) { person = person.copy(site = it) }; Write("Note", person.note, last = true, lines = 5) { person = person.copy(note = it) }
                    }
                }
            }
        }
        Bottom("Save", ::close, ::save)
        Sheets(if (leave) Unit else null, { leave = false }) { SheetTitle("Leave without saving?"); WideButton("Save", Modifier.padding(top = 6.dp)) { leave = false; save() }; WideButton("Leave", Modifier.padding(top = 8.dp), main = false) { leave = false; stage.back() } }
        Sheets(kind, { kind = null }) { (_, at) -> SheetTitle("This number is"); for (name in listOf("Mobile", "Home", "Work", "Other")) PickRow(name, person.numbers.getOrNull(at)?.kind == name) { person = person.copy(numbers = person.numbers.mapIndexed { i, line -> if (i == at) line.copy(kind = name) else line }); kind = null }; MenuRow(Symbols.Delete, "Take this number away", true, Yiu.colors.danger) { person = person.copy(numbers = person.numbers.filterIndexed { i, _ -> i != at }); kind = null } }
        Sheets(day, { day = null }) { what -> DaySheet(what, if (what == "Birthday") person.birthday else person.nameDay, what == "Birthday", model.now()) { new -> person = if (what == "Birthday") person.copy(birthday = new) else person.copy(nameDay = new); day = null } }
    }
}
@Composable
private fun DaySheet(title: String, now: String, years: Boolean, today: ZonedDateTime, done: (String) -> Unit) {
    val start = Cards.day(now); var month by remember { mutableIntStateOf(start.takeIf { it.isNotEmpty() }?.takeLast(5)?.take(2)?.toInt() ?: today.monthValue) }; var date by remember { mutableIntStateOf(start.takeIf { it.isNotEmpty() }?.takeLast(2)?.toInt() ?: today.dayOfMonth) }
    var known by remember { mutableStateOf(years && start.isNotEmpty() && !start.startsWith("--")) }; var year by remember { mutableIntStateOf(if (known) start.take(4).toInt() else today.year - 30) }
    val most = if (known) java.time.YearMonth.of(year, month).lengthOfMonth() else java.time.Month.of(month).maxLength()
    SheetTitle(title)
    Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
        Wheel("Day", date - 1, most, 28, 64.dp, { "${it + 1}" }) { date = it + 1 }; Wheel("Month", month - 1, 12, 28, 100.dp, { java.time.Month.of(it + 1).getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH) }) { month = it + 1 }
        if (known) Wheel("Year", year - 1900, today.year - 1899, 28, 96.dp, { "${it + 1900}" }) { year = it + 1900 }
    }
    if (years) SwitchRow("With the year", "", known, true) { known = it }
    WideButton("Set", Modifier.padding(top = 10.dp)) { val d = minOf(date, most); done(if (known) "%04d-%02d-%02d".format(year, month, d) else "--%02d-%02d".format(month, d)) }
    if (start.isNotEmpty()) WideButton("Take away", Modifier.padding(top = 8.dp), main = false) { done("") }
}

@Composable
fun MyCardScreen() {
    val stage = LocalStage.current; val model = stage.model; var me by rememberSaveable(stateSaver = PersonSaver) { mutableStateOf(model.state.me.let { if (it.numbers.isEmpty()) it.copy(numbers = listOf(Line(""))) else it }) }
    val code = remember(me) { val real = me.copy(numbers = me.numbers.filter { Numbers.clean(it.text).isNotEmpty() }, mails = me.mails.filter { it.text.isNotBlank() }); if (real.numbers.isEmpty() && real.mails.isEmpty()) null else Qr.make(Cards.write(listOf(real), true)) }
    fun change(new: Person) { me = new; model.me(new.copy(numbers = new.numbers.filter { Numbers.clean(it.text).isNotEmpty() }, mails = new.mails.filter { it.text.isNotBlank() })) }
    ScrollPage("Contacts", stage.back, "My card", bottom = 40.dp) {
        if (code != null) { Box(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 300.dp).fillMaxWidth().aspectRatio(1f).clip(CardShape).background(Color.White).padding(22.dp).semantics { contentDescription = "QR code of your card" }) { Canvas(Modifier.fillMaxSize()) { val side = kotlin.math.floor(size.width / code.size); val gap = (size.width - side * code.size) / 2; for (y in code.indices) for (x in code.indices) if (code[y][x]) drawRect(Color(0xFF17181D), Offset(gap + x * side, gap + y * side), Size(side, side)) } }
            Label("Someone points a camera at it to save your number.", Yiu.second, Yiu.colors.muted, Modifier.fillMaxWidth().padding(vertical = 10.dp), align = TextAlign.Center) }
        else Label("Write your number to get a QR code that others can save.", Yiu.body, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 10.dp))
        YiuCard { Write("Name", me.name) { change(me.copy(name = it)) }; Write("Mobile", me.numbers.firstOrNull()?.text.orEmpty(), KeyboardType.Phone) { change(me.copy(numbers = listOf(Line(it)))) }; Write("Email", me.mails.firstOrNull()?.text.orEmpty(), KeyboardType.Email, true) { change(me.copy(mails = listOf(Line(it, "Home")))) } }
        if (code != null) WideButton("Share as a file", Modifier.padding(top = 12.dp), main = false) { stage.outside.shareCard(model.state.me) }
    }
}

@Composable
fun TwiceScreen() {
    val stage = LocalStage.current; val model = stage.model; val all = remember(model.people, model.state.apart) { model.doubles() }
    ScrollPage("Contacts", stage.back, "Saved twice", bottom = 40.dp) {
        if (all.isEmpty()) Label("Nobody is saved twice", Yiu.body, Yiu.colors.muted, Modifier.padding(6.dp))
        for (people in all) YiuCard(Modifier.padding(bottom = 12.dp)) {
            people.forEach { PersonRow(it, false, it.numbers.joinToString(", ") { line -> model.nice(line.text) }.ifEmpty { it.mails.firstOrNull()?.text ?: "No number" }) }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(8.dp)) { WideButton("Different people", Modifier.weight(1f), main = false) { model.apart(people) }; WideButton("Put together", Modifier.weight(1f)) { model.join(people) } }
        }
    }
}
