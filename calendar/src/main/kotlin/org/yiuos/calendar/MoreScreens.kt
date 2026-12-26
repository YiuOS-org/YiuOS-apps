package org.yiuos.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.yiuos.shared.*
import java.time.DayOfWeek
import java.time.Instant
import java.time.temporal.ChronoUnit

@Composable
fun SearchScreen() {
    val stage = LocalStage.current; val model = stage.model
    var text by rememberSaveable { mutableStateOf("") }; var kind by rememberSaveable { mutableStateOf<String?>(null) }; val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (text.isEmpty()) { kotlinx.coroutines.delay(Motion.SCREEN.toLong()); focus.requestFocus() } }
    val found = remember(text, kind, model.state, model.people) { model.search(text, kind) }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding()) {
        Column(Modifier.padding(horizontal = 16.dp)) { BackLink("Calendar", stage.back); SearchField(text, "Name, place or note", { text = it }, Modifier.focusRequester(focus).semantics { contentDescription = "Search" }) }
        Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { Chip("All", kind == null) { kind = null }; for (cal in model.state.cals.filter { it.on }) Chip(cal.name, kind == cal.id) { kind = cal.id } }
        if (text.isNotBlank()) Label(Words.some(found.size, "event"), color = Yiu.colors.muted, modifier = Modifier.padding(start = 22.dp, top = 14.dp, bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
        LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp).clip(CardShape), contentPadding = PaddingValues(bottom = 40.dp)) {
            itemsIndexed(found) { i, one -> Box(Modifier.clip(RoundedCornerShape(if (i == 0) 24.dp else 0.dp, if (i == 0) 24.dp else 0.dp, if (i == found.lastIndex) 24.dp else 0.dp, if (i == found.lastIndex) 24.dp else 0.dp)).background(Yiu.colors.surface).padding(horizontal = 16.dp)) {
                EventRow(one, one.day, i == found.lastIndex, "${one.day.dayOfMonth} ${Words.name(one.day.month)} ${one.day.year}" + if (one.event.allDay) "" else ", ${stage.time(one.start)}") } }
        }
    }
}

private fun about(model: CalModel, cal: Cal) = model.trouble[cal.account.ifEmpty { cal.id }] ?: when (cal.kind) {
    Kind.Phone -> "On this phone"; Kind.Birthdays -> "From Contacts"; Kind.Names -> "Greek, for people in Contacts"; Kind.Holidays -> Holidays.name(cal.country).orEmpty()
    Kind.Server -> model.state.accounts.find { it.id == cal.account }?.address.orEmpty().substringAfter("://").trimEnd('/') + if (cal.locked) ", only to read" else ""; Kind.Web -> cal.url.substringAfter("://").substringBefore('/') + ", only to read"
}

private sealed interface Open { data class One(val id: String) : Open; data class Remove(val id: String) : Open; data object Bring : Open }

@Composable
fun SettingsScreen() {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val options = model.state.options
    var open by remember { mutableStateOf<Open?>(null) }
    fun show(cal: Cal, on: Boolean) { if (on && (cal.kind == Kind.Birthdays || cal.kind == Kind.Names) && !out.contacts) out.askForContacts { model.show(cal.id, true) } else model.show(cal.id, on) }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Calendar", stage.back, "Calendars", { if (model.state.cals.any { it.kind == Kind.Server || it.kind == Kind.Web }) RoundButton(Symbols.Sync, if (model.syncing) "Reading the servers" else "Sync now") { out.sync() }; RoundButton(Symbols.Plus, "Add a calendar") { stage.go("add") } }) {
            YiuCard { model.state.cals.forEachIndexed { i, cal -> val bad = model.trouble[cal.account.ifEmpty { cal.id }] != null
                Row(Modifier.fillMaxWidth().rowLine(i == model.state.cals.lastIndex).heightIn(min = 64.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = "Change it") { open = Open.One(cal.id) }.heightIn(min = 56.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                        Spacer(Modifier.size(14.dp).background(Color(cal.color), CircleShape)); Column { Label(cal.name, Yiu.row); Label(about(model, cal), Yiu.second, if (bad) Yiu.colors.danger else Yiu.colors.muted) }
                    }
                    Switch(cal.on, "Show ${cal.name}") { show(cal, it) }
                } } }
            SectionTitle("Look")
            YiuCard {
                Choices("Open with", "", listOf("Month", "Week", "Day", "List").map { it to it }, options.open) { new -> model.options { copy(open = new) } }
                Choices("First day of the week", "", listOf(DayOfWeek.MONDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY).map { Words.name(it) to it }, options.first) { new -> model.options { copy(first = new) } }
                Choices("Second calendar", "Small under each day", Second.all.map { it to it }, options.second) { new -> model.options { copy(second = new) } }
                SwitchRow("Week numbers", "", options.weeks) { on -> model.options { copy(weeks = on) } }
                SwitchRow("Hide what I said no to", "", options.hide, true) { on -> model.options { copy(hide = on) } }
            }
            SectionTitle("Reminders")
            YiuCard {
                Choices("For new events", "", listOf("None" to null, "10 min" to 10, "1 hour" to 60, "1 day" to 1440), options.soft) { new -> model.options { copy(soft = new) } }
                LinkRow("Sound", "", out.sound) { out.pickSound() }
                SwitchRow("Keep reminding me", "Every 5 minutes, until I answer", options.again, true) { on -> model.options { copy(again = on) } }
            }
            SectionTitle("Your data")
            YiuCard {
                LinkRow("Bring in a calendar file", "From any other calendar", symbol = Symbols.Down) { if (model.state.cals.count { it.own } > 1) open = Open.Bring else out.bringFile("mine") }
                LinkRow("Save everything to a file", "Also your files and stickers", symbol = Symbols.Share) { out.saveFile() }
                LinkRow("Bin", Words.some(model.bin().size, "event"), symbol = Symbols.Delete, last = true) { stage.go("bin") }
            }
            if (model.full) Box(Modifier.padding(top = 12.dp)) { WarningCard("There is no room on the phone. New changes are not saved.") }
        }
        Sheets(open, { open = null }) { what ->
            when (what) {
                is Open.One -> model.cal(what.id)?.let { cal ->
                    var name by rememberSaveable { mutableStateOf(cal.name) }
                    SheetTitle(cal.name)
                    Field("Name of the calendar", name, "Name") { name = it; model.paint(cal.id, it.trim(), model.cal(cal.id)!!.color) }
                    Colors(cal.color) { model.paint(cal.id, name.trim(), it) }
                    if (cal.kind == Kind.Phone || cal.kind == Kind.Server) MenuRow(Symbols.Share, "Share as a calendar file") { open = null; out.shareFile(cal.name, model.export(cal.id)) }
                    if (cal.id !in setOf("birthdays", "names", "mine")) MenuRow(Symbols.Delete, if (cal.kind == Kind.Phone) "Delete this calendar" else "Take it off this phone", true, Yiu.colors.danger) { open = Open.Remove(cal.id) }
                }
                is Open.Remove -> model.cal(what.id)?.let { cal ->
                    SheetTitle(if (cal.kind == Kind.Phone) "Delete ${cal.name}?" else "Take ${cal.name} off this phone?")
                    Label(when (cal.kind) { Kind.Phone -> "Its ${Words.some(model.state.events.count { it.cal == cal.id }, "event")} will be gone for good."; Kind.Server -> "It stays on your server."; else -> "You can add it again." }, modifier = Modifier.padding(bottom = 14.dp))
                    WideButton(if (cal.kind == Kind.Phone) "Delete" else "Take it off", Modifier.padding(bottom = 8.dp)) { open = null; model.removeCal(cal.id); if (cal.account.isNotEmpty() && model.state.accounts.none { it.id == cal.account }) out.forget(cal.account) }; WideButton("Keep it", main = false) { open = null }
                }
                Open.Bring -> { SheetTitle("Bring it into which calendar?"); val all = model.state.cals.filter { it.own }; all.forEachIndexed { i, cal -> PickRow(cal.name, false, i == all.lastIndex, about(model, cal)) { open = null; out.bringFile(cal.id) } } }
            }
        }
    }
}

@Composable
private fun Colors(color: Int, pick: (Int) -> Unit) = FlowRow(Modifier.padding(vertical = 12.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) {
    val names = listOf("Orange", "Blue", "Green", "Violet", "Red", "Yellow", "Teal", "Pink", "Grey", "Night")
    CalModel.COLORS.forEachIndexed { i, one -> val on = one == color; Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.RadioButton) { pick(one) }.semantics { contentDescription = names[i]; selected = on }.border(2.dp, if (on) Yiu.colors.ink else Color.Transparent, CircleShape), Alignment.Center) { Spacer(Modifier.size(34.dp).background(Color(one), CircleShape)) } }
}

private enum class New { Phone, Web, Country }

@Composable
fun AddScreen(link: String = "") {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside
    var new by remember { mutableStateOf(if (link.isNotEmpty()) New.Web else null) }; var busy by remember { mutableStateOf(false) }; var wrong by rememberSaveable { mutableStateOf<String?>(null) }
    var address by rememberSaveable { mutableStateOf("") }; var user by rememberSaveable { mutableStateOf("") }; var password by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Calendars", stage.back, "Add a calendar") {
            YiuCard {
                LinkRow("On this phone", "Nothing leaves the phone", symbol = Symbols.Calendar) { new = New.Phone }
                LinkRow("From your own server", "Nextcloud, Fastmail, mailbox.org and others that use CalDAV", symbol = Symbols.Sync) { focus.requestFocus() }
                LinkRow("From a web address", "School, sports or city calendars. Only to read", symbol = Symbols.Globe) { new = New.Web }
                LinkRow("Holidays of another country", "Already on the phone, no internet needed", symbol = Symbols.Gift, last = true) { new = New.Country }
            }
            SectionTitle("Your own server")
            Column(Modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(16.dp), Arrangement.spacedBy(10.dp)) {
                @Composable fun part(name: String, field: @Composable () -> Unit) = Column { Label(name, Yiu.second, Yiu.colors.muted, Modifier.padding(start = 4.dp, bottom = 4.dp).clearAndSetSemantics { }); field() }
                part("Address") { Field("Address", address, "cloud.example.com", kind = KeyboardType.Uri, modifier = Modifier.focusRequester(focus)) { address = it } }
                part("Name") { Field("Name", user, "Your name there", kind = KeyboardType.Email) { user = it } }
                part("App password") { Field("App password", password, "Made on your server", kind = KeyboardType.Password, secret = true) { password = it } }
            }
            wrong?.let { Box(Modifier.padding(top = 12.dp)) { WarningCard(it) } }
            Label("The password stays on this phone and goes only to this server.", Yiu.second, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 14.dp))
            WideButton(if (busy) "Connecting…" else "Connect") { if (!busy) { if (address.isBlank() || user.isBlank() || password.isEmpty()) wrong = "Fill in all three." else { busy = true; wrong = null; out.connect(address, user, password) { why -> busy = false; if (why == null) stage.back() else wrong = why } } } }
        }
        Sheets(new, { new = null }) { what ->
            when (what) {
                New.Phone -> { var color by rememberSaveable { mutableIntStateOf(model.freeColor()) }; var name by rememberSaveable { mutableStateOf("") }
                    SheetTitle("On this phone"); Field("Name of the calendar", name, "Name") { name = it }; Colors(color) { color = it }; WideButton("Add") { if (name.isNotBlank()) { model.addCal(name.trim(), color); new = null; stage.back() } } }
                New.Web -> { var link by rememberSaveable { mutableStateOf(link) }; var name by rememberSaveable { mutableStateOf("") }; var bad by remember { mutableStateOf<String?>(null) }; var asking by remember { mutableStateOf(false) }
                    SheetTitle("From a web address"); Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Field("Web address", link, "https://…", kind = KeyboardType.Uri) { link = it }; Field("Name of the calendar", name, "Name") { name = it }; bad?.let { Label(it, color = Yiu.colors.danger) }
                        WideButton(if (asking) "Reading…" else "Add") { if (!asking && link.isNotBlank()) { asking = true; bad = null; out.subscribe(link.trim(), name.trim()) { why -> asking = false; if (why == null) { new = null; stage.back() } else bad = why } } } } }
                New.Country -> { SheetTitle("Holidays of another country"); val all = Holidays.countries.filter { country -> model.state.cals.none { it.kind == Kind.Holidays && it.country == country.code } }; all.forEachIndexed { i, country -> PickRow(country.name, false, i == all.lastIndex) { model.addCountry(country.code); new = null; stage.back() } } }
            }
        }
    }
}

@Composable
fun BinScreen() {
    val stage = LocalStage.current; val model = stage.model; val bin = model.bin(); var sure by remember { mutableStateOf<Boolean?>(null) }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Calendars", stage.back, "Bin", { if (bin.isNotEmpty()) TextButton("Empty it", Yiu.colors.danger) { sure = true } }) {
            if (bin.isEmpty()) Label("The bin is empty.", color = Yiu.colors.muted, modifier = Modifier.fillMaxWidth().padding(24.dp), align = TextAlign.Center)
            else YiuCard { bin.forEachIndexed { i, event -> val left = 30 - ChronoUnit.DAYS.between(Instant.ofEpochMilli(event.binned), model.now().toInstant())
                Row(Modifier.fillMaxWidth().rowLine(i == bin.lastIndex).heightIn(min = 64.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Label(event.title, Yiu.row, lines = 1); Label("${Words.dateYear(event.start.toLocalDate(), model.today)}, gone in ${Words.some(left.toInt().coerceAtLeast(1), "day")}", Yiu.second, Yiu.colors.muted) }
                    PillButton("Bring back", event.title) { model.restore(event.id) }
                } } }
        }
        Sheets(sure, { sure = null }) { SheetTitle("Empty the bin?"); Label("${Words.some(bin.size, "event")} will be gone for good.", modifier = Modifier.padding(bottom = 14.dp)); WideButton("Empty it", Modifier.padding(bottom = 8.dp)) { model.erase(null); sure = null }; WideButton("Keep them", main = false) { sure = null } }
    }
}

/** A calendar file from another app. */
@Composable
fun FileScreen() {
    val stage = LocalStage.current; val model = stage.model; val text = stage.outside.file.orEmpty()
    val events = remember(text) { Ics.read(text, model.now().zone) }; val own = model.state.cals.filter { it.own }; var into by rememberSaveable { mutableStateOf(own.first().id) }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Calendar", stage.back, if (events.size == 1) "Add this event?" else "Add ${events.size} events?") {
            if (events.isEmpty()) Label("There is nothing in this file.", color = Yiu.colors.muted, modifier = Modifier.padding(6.dp))
            else {
                YiuCard { events.take(20).forEachIndexed { i, event -> FactRow(if (event.type == Type.Birthday) Symbols.Gift else Symbols.Calendar, event.title.ifBlank { "No name" }, Words.dateYear(event.start.toLocalDate(), model.today) + if (event.allDay) "" else ", ${stage.time(event.start)}", i == minOf(events.size, 20) - 1) } }
                if (events.size > 20) Label("and ${events.size - 20} more", Yiu.second, Yiu.colors.muted, Modifier.padding(6.dp))
                SectionTitle("Into which calendar?")
                YiuCard { own.forEachIndexed { i, cal -> PickRow(cal.name, cal.id == into, i == own.lastIndex, about(model, cal)) { into = cal.id } } }
                WideButton("Add", Modifier.padding(top = 16.dp)) { val count = model.bring(text, into) ?: 0; stage.outside.say(if (count == 0) "You already have this." else "${Words.some(count, "event")} added"); stage.back() }
            }
        }
    }
}

@Composable
fun WidgetChoiceScreen(model: CalModel, h24: Boolean, pick: (String) -> Unit) = Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
    val today = model.today; val all = remember { model.between(today, today.plusYears(1)).filter { it.event.id > 0 && it.day >= today }.distinctBy { it.event.id }.take(60) }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        ScreenTitle("Count down to")
        YiuCard { PickRow("The next one", false, all.isEmpty(), "With Count down turned on") { pick("") }; all.forEachIndexed { i, one -> PickRow(one.event.title, false, i == all.lastIndex, Words.dateYear(one.day, today) + if (one.event.allDay) "" else ", ${Words.time(one.start.toLocalTime(), h24)}") { pick("${one.event.id}") } } }
    }
}
