package org.yiuos.calendar

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.yiuos.shared.*
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** The two buttons at the bottom of a page. */
@Composable
private fun BoxScope.Foot(left: String, right: String, onLeft: () -> Unit, onRight: () -> Unit) = Row(
    Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to Yiu.colors.background.copy(alpha = 0f), .34f to Yiu.colors.background)).navigationBarsPadding().imePadding().padding(start = 16.dp, end = 16.dp, top = 26.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp),
) { WideButton(left, Modifier.weight(1f), false, onClick = onLeft); WideButton(right, Modifier.weight(1.5f), onClick = onRight) }

@Composable
private fun FactLine(symbol: Symbols, title: String, second: String = "", last: Boolean, onClick: (() -> Unit)? = null) = Row(
    Modifier.fillMaxWidth().rowLine(last).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).heightIn(min = 58.dp).padding(vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) { Symbol(symbol); Column(Modifier.weight(1f)) { Label(title, Yiu.row); if (second.isNotEmpty()) Label(second, Yiu.second, Yiu.colors.muted) } }

fun size(bytes: Long) = when { bytes < 1000 -> "$bytes bytes"; bytes < 1_000_000 -> "${bytes / 1000} KB"; else -> "${"%.1f".format(java.util.Locale.ENGLISH, bytes / 1e6)} MB" }

private sealed interface Ask { data object More : Ask; data object Move : Ask; data object Delete : Ask; data class Who(val person: Person) : Ask; data class MoveTo(val day: LocalDate) : Ask }

@Composable
fun EventScreen(way: String) {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val now = rememberNow()
    // While the page leaves after a deletion it still shows what it showed.
    val found = remember(model.state, way, model.people) { stage.find(way) }; var kept by remember { mutableStateOf(found) }
    if (found != null) kept = found else LaunchedEffect(Unit) { stage.back() }
    val shown = kept ?: return
    val event = shown.event; val locked = model.locked(event); val today = now.toLocalDate()
    var ask by remember { mutableStateOf<Ask?>(null) }
    fun file() = out.shareFile(event.title, Ics.write(listOf(if (event.repeats) event else event.copy(instead = null)), method = "PUBLISH"))
    fun move(day: LocalDate, which: Which) { val start = day.atTime(shown.key.toLocalTime()); model.change(shown, event.copy(start = start, end = start.plus(Duration.between(event.start, event.end))), which); stage.back() }
    Box(Modifier.fillMaxSize()) {
        ScrollPage("Calendar", stage.back, end = { if (event.id > 0) { RoundButton(Symbols.Share, "Share as a calendar file") { file() }; RoundButton(Symbols.More, "More") { ask = Ask.More } } else RoundButton(Symbols.Share, "Share as text") { out.share(tell(stage, shown)) } }, bottom = if (locked) 24.dp else 110.dp) {
            Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) { Spacer(Modifier.size(12.dp).background(stage.color(event), CircleShape)); Label(model.cal(event.cal)?.name.orEmpty(), color = Yiu.colors.muted) }
                Label((event.title.ifBlank { "No name" } + " " + event.sticker).trim(), Yiu.title.copy(textDecoration = if (shown.done) androidx.compose.ui.text.style.TextDecoration.LineThrough else null), modifier = Modifier.padding(top = 4.dp, bottom = 6.dp).semantics { heading() })
                val word = Words.day(shown.day, today)
                Label("$word, ${Words.dateYear(shown.day, today)}", Yiu.text(18, 26))
                Label(stage.hours(shown, shown.day).let { if (shown.day != shown.lastDay && !event.allDay) "${stage.time(shown.start)} to ${Words.short(shown.lastDay)}, ${stage.time(shown.end)}" else it }, Yiu.text(18, 26), if (shown.late) Yiu.colors.danger else Yiu.colors.ink)
                if (event.repeats) Label(Words.rule(event.rule), color = Yiu.colors.muted, modifier = Modifier.padding(top = 4.dp))
                if (!event.allDay && event.zone.isNotEmpty() && zoneOf(event.zone)?.rules != model.now().zone.rules) Label("${Words.time(shown.key.toLocalTime(), stage.h24)} in ${city(event.zone)}", color = Yiu.colors.muted, modifier = Modifier.padding(top = 4.dp))
            }
            if (event.count) Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(CardShape).background(Night).padding(horizontal = 18.dp, vertical = 16.dp)) {
                val start = shown.start
                Label(if (start > now) "Starts in" else if (shown.end > now) "It is on" else "It was", Yiu.button, Color.White)
                Label(if (start > now) Words.left(now, start) else if (shown.end > now) "now" else "${Words.some(ChronoUnit.DAYS.between(shown.day, today).toInt(), "day")} ago", digits(38, 44), Color.White)
            }
            if (event.host.isNotEmpty() && !locked) YiuCard(Modifier.padding(top = 12.dp)) { Choices("Will you come?", "${event.host} asks", listOf("Yes" to Answer.Yes, "Maybe" to Answer.Maybe, "No" to Answer.No), event.answer, true) { answer -> model.set(event.id) { copy(answer = answer) }; if ('@' in event.host) out.invite(event.copy(answer = answer), Person(event.host, event.host)) } }
            val facts = ArrayList<@Composable (Boolean) -> Unit>()
            if (event.type == Type.Todo && !locked) facts += { last -> Row(Modifier.fillMaxWidth().rowLine(last).clickable(role = Role.Checkbox) { model.tick(shown); if (shown.late) stage.back() }.heightIn(min = 58.dp).semantics { toggleableState = androidx.compose.ui.state.ToggleableState(shown.done) }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { TickBox(shown.done); Label("Done", Yiu.row) } }
            if (event.place.isNotEmpty()) facts += { last -> FactLine(Symbols.Place, event.place, "Show the way in your maps app", last) { out.way(event.place) } }
            if (event.tell.isNotEmpty()) facts += { last -> val all = event.tell.sortedDescending().map { Words.tell(it, event.allDay) }; FactLine(Symbols.Bell, all[0], if (all.size > 1) "And again ${Words.and(all.drop(1).map { it.replaceFirstChar(Char::lowercase) })}" else "", last) }
            for (person in event.people) facts += { last -> FactLine(Symbols.People, when (person.answer) { Answer.Yes -> "${person.name} is coming"; Answer.Maybe -> "${person.name} may come"; Answer.No -> "${person.name} is not coming"; Answer.None -> person.name }, if (locked) "" else if (person.answer == Answer.None) "Tap to ask, or to note the answer" else "Tap to change", last, if (locked) null else ({ ask = Ask.Who(person) })) }
            for (paper in event.files) facts += { last -> FactLine(Symbols.Clip, paper.name, size(paper.size), last) { out.open(paper) } }
            if (event.notes.isNotEmpty()) facts += { last -> FactLine(Symbols.Edit, event.notes, "", last) }
            if (facts.isNotEmpty()) YiuCard(Modifier.padding(top = 12.dp)) { facts.forEachIndexed { i, fact -> fact(i == facts.lastIndex) } }
            if (!locked) YiuCard(Modifier.padding(top = 12.dp)) { SwitchRow("Count down", "Also as a widget on Home", event.count, true) { on -> model.set(event.id) { copy(count = on) } } }
            else if (event.id > 0) Label("This calendar is only to read. Make a copy to change it.", Yiu.second, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, top = 12.dp))
        }
        if (!locked) Foot("Delete", "Change", { if (event.repeats || event.instead != null) ask = Ask.Delete else { stage.back(); model.delete(shown, Which.All) } }) { stage.go("edit" + way.removePrefix("event")) }
        Sheets(ask, { ask = null }) { what ->
            when (what) {
                Ask.More -> {
                    SheetTitle(event.title.ifBlank { "No name" })
                    val ref = way.removePrefix("event")
                    MenuRow(Symbols.Calendar, "Share as a calendar file", second = "Opens in every calendar app") { ask = null; file() }
                    MenuRow(Symbols.Message, "Share as text") { ask = null; out.share(tell(stage, shown)) }
                    MenuRow(Symbols.Copy, "Make a copy") { ask = null; stage.go("copy$ref") }
                    if (!locked) MenuRow(Symbols.Forward, "Move to another day") { ask = Ask.Move }
                    MenuRow(Symbols.Home, "Put on Home", second = "With days or hours left") { ask = null; out.showOnHome(event) }
                    if (!event.allDay && shown.start > now) MenuRow(Symbols.Alarm, "Set an alarm for it", locked, second = "In Clock") { ask = null; out.alarm(shown) }
                    if (!locked) MenuRow(Symbols.Delete, "Delete", true, Yiu.colors.danger, "30 days in the bin") { if (event.repeats || event.instead != null) ask = Ask.Delete else { ask = null; stage.back(); model.delete(shown, Which.All) } }
                }
                Ask.Move -> { SheetTitle("Move to another day"); DayPicker(shown.day) { day -> if (event.repeats) ask = Ask.MoveTo(day) else { ask = null; move(day, Which.All) } } }
                is Ask.MoveTo -> WhichSheet("Which ones move?") { ask = null; move(what.day, it) }
                Ask.Delete -> WhichSheet("Delete which ones?") { which -> ask = null; stage.back(); model.delete(shown, which) }
                is Ask.Who -> {
                    val person = what.person; SheetTitle(person.name)
                    if (person.link.isNotEmpty()) MenuRow(Symbols.Send, "Ask ${person.name.substringBefore(' ')}") { ask = null; out.invite(event, person) }
                    Answer.entries.forEachIndexed { i, answer -> PickRow(answer.title, person.answer == answer, i == Answer.entries.lastIndex) { ask = null; model.set(event.id) { copy(people = people.map { if (it == person) it.copy(answer = answer) else it }) } } }
                }
            }
        }
    }
}

@Composable
private fun WhichSheet(title: String, pick: (Which) -> Unit) { SheetTitle(title); Which.entries.forEachIndexed { i, which -> PickRow(which.title, false, i == 2) { pick(which) } } }

private fun tell(stage: Stage, shown: Shown) = listOf(shown.event.title, "${Words.full(shown.day)}${if (shown.day.year != stage.model.today.year) " ${shown.day.year}" else ""}, ${stage.hours(shown, shown.day).replaceFirstChar(Char::lowercase)}", shown.event.place, shown.event.notes).filter { it.isNotBlank() }.joinToString("\n")
fun city(zone: String) = zone.substringAfterLast('/').replace('_', ' ')

// Choosing

/** A month to pick one day from. */
@Composable
fun DayPicker(day: LocalDate, pick: (LocalDate) -> Unit) {
    val model = LocalStage.current.model; val first = model.state.options.first; val scope = rememberCoroutineScope()
    fun month(page: Int): YearMonth = YearMonth.of(1900 + page / 12, page % 12 + 1)
    val pager = rememberPagerState((day.year - 1900) * 12 + day.monthValue - 1) { 3600 }; val month = month(pager.targetPage)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label("${Words.name(month.month)} ${month.year}", Yiu.row, modifier = Modifier.weight(1f))
        RoundButton(Symbols.Back, "Month before", Color.Transparent) { scope.launch { pager.animateScrollToPage(pager.targetPage - 1) } }; RoundButton(Symbols.Forward, "Next month", Color.Transparent) { scope.launch { pager.animateScrollToPage(pager.targetPage + 1) } }
    }
    WeekLetters(first)
    HorizontalPager(pager, Modifier.fillMaxWidth().height(276.dp)) { page -> val one = month(page); val skip = (one.atDay(1).dayOfWeek.value - first.value + 7) % 7
        Column(Modifier.fillMaxSize()) { for (row in 0 until (skip + one.lengthOfMonth() + 6) / 7) Row(Modifier.height(46.dp)) { for (i in 0..6) { val n = row * 7 + i - skip + 1
            Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) { if (n in 1..one.lengthOfMonth()) { val at = one.atDay(n); val on = at == day
                Box(Modifier.size(44.dp).clip(CircleShape).background(if (on) Yiu.colors.accent else Color.Transparent).clickable { pick(at) }.clearAndSetSemantics { contentDescription = Words.full(at); selected = on; role = Role.Button; onClick { pick(at); true } }, Alignment.Center) { Label("$n", Yiu.text(17, 22, 600).capped(1.1f), if (on) Color.White else if (at == model.today) Yiu.colors.accentInk else Yiu.colors.ink) }
            } }
        } } }
    }
}

@Composable
private fun TimePicker(title: String, time: LocalTime, done: (LocalTime) -> Unit) {
    val h24 = LocalStage.current.h24; var hour by remember { mutableIntStateOf(time.hour) }; var minute by remember { mutableIntStateOf(time.minute) }; var typing by remember { mutableStateOf(false) }
    if (typing) NumbersSheet(title, listOf(Number("Hours", hour, 23), Number("Minutes", minute, 59))) { (h, m) -> done(LocalTime.of(h, m)) }
    else {
        Row(verticalAlignment = Alignment.CenterVertically) { SheetTitle(title); Spacer(Modifier.weight(1f)); RoundButton(Symbols.Edit, "Type the time") { typing = true } }
        Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
            Wheel("Hours", hour, 24, 56, 92.dp, { if (h24) "%02d".format(it) else "${(it + 11) % 12 + 1}" }) { hour = it }; Dots(56); Wheel("Minutes", minute, 60, 56, 92.dp) { minute = it }
            if (!h24) Column(Modifier.padding(start = 12.dp), Arrangement.spacedBy(6.dp)) { Chip("AM", hour < 12, Yiu.colors.control) { hour %= 12 }; Chip("PM", hour >= 12, Yiu.colors.control) { hour = hour % 12 + 12 } }
        }
        WideButton("Done") { done(LocalTime.of(hour, minute)) }
    }
}

@Composable
fun WordsSheet(title: String, value: String, hint: String, lines: Int = 1, kind: KeyboardType = KeyboardType.Text, second: String = "", button: String = "Done", done: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(value) }; val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    SheetTitle(title); if (second.isNotEmpty()) Label(second, Yiu.second, Yiu.colors.muted, Modifier.padding(bottom = 8.dp))
    Field(title, text, hint, lines, kind, Modifier.focusRequester(focus)) { text = it }
    WideButton(button, Modifier.padding(top = 12.dp)) { done(text.trim()) }
}

/** A field in a quiet box. */
@Composable
fun Field(name: String, value: String, hint: String, lines: Int = 1, kind: KeyboardType = KeyboardType.Text, modifier: Modifier = Modifier, secret: Boolean = false, change: (String) -> Unit) = BasicTextField(
    value, change, modifier.fillMaxWidth().semantics { contentDescription = name }, textStyle = Yiu.text(17, 24).copy(color = Yiu.colors.ink), singleLine = lines == 1, minLines = lines, cursorBrush = SolidColor(Yiu.colors.accentInk),
    keyboardOptions = KeyboardOptions(if (kind == KeyboardType.Text) KeyboardCapitalization.Sentences else KeyboardCapitalization.None, kind == KeyboardType.Text, kind), visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
    decorationBox = { field -> Box(Modifier.clip(RoundedCornerShape(18.dp)).background(Yiu.colors.control).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 13.dp), Alignment.CenterStart) { if (value.isEmpty()) Label(hint, Yiu.text(17, 24), Yiu.colors.muted, Modifier.clearAndSetSemantics { }); field() } },
)

private val STICKERS = listOf("🎂", "🎉", "🎁", "❤️", "⭐", "🔥", "☀️", "🌧️", "❄️", "🌙", "🎄", "🐣", "✈️", "🚗", "🚌", "🚢", "🏖️", "⛰️", "🏠", "🔑", "🍽️", "☕", "🍕", "🍻", "🛒", "💊", "🦷", "🏥", "💪", "⚽", "🏀", "🏊", "🚴", "🎬", "🎵", "🎮", "📚", "🎓", "💼", "💻", "📞", "💶", "🧾", "🧹", "🪴", "🐶", "🐱", "👶")

// Writing an event

private val DraftSaver = Saver<Event, String>({ it.json().toString() }, { Event.load(JSONObject(it)) })
private sealed interface Pick { data object StartDay : Pick; data object EndDay : Pick; data object StartTime : Pick; data object EndTime : Pick; data object Until : Pick; data object Tell : Pick; data object Place : Pick; data object Notes : Pick; data object People : Pick; data object Sticker : Pick; data object Zone : Pick; data object Whole : Pick; data object Leave : Pick }

@Composable
fun EditScreen(way: String, main: LocalDate, saved: (Event) -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val out = stage.outside; val options = model.state.options
    val old = remember(way) { if (way.startsWith("edit ") || way.startsWith("copy ")) stage.find("event" + way.drop(4)) else null }
    val copy = way.startsWith("copy "); val fresh = old == null
    val first = remember(way) {
        if (old != null) old.event.let { event -> val own = old.key; event.copy(id = if (copy) 0 else event.id, cal = if (model.locked(event)) "mine" else event.cal, start = own, end = own.plus(Duration.between(event.start, event.end)), people = event.people.map { if (copy) it.copy(answer = Answer.None) else it }).let { if (copy) it.copy(uid = "", href = "", tag = "", extra = "", instead = null, done = emptySet(), skip = emptySet(), host = "", answer = Answer.None, rule = "") else it } }
        else if (way.startsWith("draft ")) try { Event.load(JSONObject(way.drop(6))) } catch (_: org.json.JSONException) { null } ?: blank(model, main.atTime(9, 0))
        else { val at = way.drop(4); val now = model.now().toLocalDateTime().truncatedTo(ChronoUnit.HOURS).plusHours(1); blank(model, if ('T' in at) LocalDateTime.parse(at) else (if (at.isEmpty()) model.today else LocalDate.parse(at)).let { if (it == model.today) now else it.atTime(9, 0) }) }
    }
    var draft by rememberSaveable(way, stateSaver = DraftSaver) { mutableStateOf(first) }
    val text = rememberSaveable(way) { mutableStateOf(first.title) }
    /** What was typed before, to see what a new letter changes. What was chosen by hand stays. */
    var sentence by rememberSaveable(way) { mutableStateOf(if (way.startsWith("new")) "" else first.title) }
    var said by remember(way) { mutableStateOf(Sentence.read(sentence, model.now().toLocalDateTime())) }
    var pick by remember { mutableStateOf<Pick?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (way.startsWith("new")) { delay(Motion.SCREEN.toLong()); focus.requestFocus() } }

    fun type(type: Type) { draft = if (type == Type.Birthday) draft.copy(type = type, allDay = true, start = draft.start.toLocalDate().atStartOfDay(), end = draft.start.toLocalDate().plusDays(1).atStartOfDay(), rule = "FREQ=YEARLY", tell = listOf(0), sticker = draft.sticker.ifEmpty { "🎂" }) else draft.copy(type = type, rule = if (draft.type == Type.Birthday) "" else draft.rule, sticker = if (draft.type == Type.Birthday && draft.sticker == "🎂") "" else draft.sticker) }
    fun allDay(on: Boolean) { draft = if (on) draft.copy(allDay = true, start = draft.start.toLocalDate().atStartOfDay(), end = maxOf(draft.end.minusNanos(1).toLocalDate(), draft.start.toLocalDate()).plusDays(1).atStartOfDay(), tell = draft.tell.map { if (it < 1440) 0 else it }.distinct())
        else { val time = if (first.allDay) LocalTime.of(9, 0) else first.start.toLocalTime(); val start = draft.start.toLocalDate().atTime(time); draft.copy(allDay = false, start = start, end = maxOf(draft.end.toLocalDate().minusDays(1).atTime(time), start).plusHours(1), zone = draft.zone.ifEmpty { model.now().zone.id }, tell = if (draft.tell == listOf(0)) listOfNotNull(options.soft) else draft.tell) } }
    fun start(at: LocalDateTime) { draft = draft.copy(start = at, end = at.plus(Duration.between(draft.start, draft.end))) }
    /** Takes over what was typed. Not at every letter, that would be much work for a slow phone. */
    fun understand() {
        val new = text.value
        if (!fresh) { draft = draft.copy(title = new.trim()); return }
        if (new == sentence) return
        val before = said; val now = Sentence.read(new, model.now().toLocalDateTime())
        sentence = new; said = now
        draft = draft.copy(title = now.title)
        if (now.birthday && !before.birthday && draft.type == Type.Event) type(Type.Birthday)
        if (now.allDay != before.allDay) allDay(now.allDay)
        if (now.day != before.day) start((now.day ?: first.start.toLocalDate()).atTime(draft.start.toLocalTime()))
        if ((now.from != before.from || now.to != before.to) && draft.type != Type.Birthday) {
            if (now.from != null && draft.allDay) allDay(false)
            if (!draft.allDay) { val from = draft.start.toLocalDate().atTime(now.from ?: first.start.toLocalTime()); val to = now.to?.let { from.toLocalDate().atTime(it).let { end -> if (end <= from) end.plusDays(1) else end } }
                draft = draft.copy(start = from, end = to ?: from.plus(Duration.between(first.start, first.end))) }
        }
        if (now.rule != before.rule && draft.type != Type.Birthday) draft = draft.copy(rule = now.rule)
    }
    LaunchedEffect(way) { snapshotFlow { text.value }.collectLatest { delay(250); understand() } }
    fun save(which: Which?) {
        understand()
        val event = draft.copy(title = draft.title.ifBlank { if (draft.type == Type.Birthday) "Birthday" else draft.type.title }, zone = if (draft.allDay) "" else draft.zone)
        if (event.tell.isNotEmpty()) out.askForMessages()
        if (old != null && !copy) model.change(old, event, which ?: Which.All) else model.keep(event)
        saved(event)
    }
    val dirty by remember(way) { derivedStateOf { draft != first || text.value != first.title } }
    fun leave() { if (dirty) pick = Pick.Leave else stage.back() }
    BackHandler(dirty && pick == null) { pick = Pick.Leave }

    Box(Modifier.fillMaxSize()) {
        ScrollPage("Calendar", ::leave, bottom = 120.dp) {
            Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(8.dp)) { for (type in Type.entries) { val on = draft.type == type
                Box(Modifier.weight(1f).height(48.dp).tapped(CircleShape, if (on) Yiu.colors.accent else Yiu.colors.control, Role.RadioButton) { type(type) }.semantics { selected = on }, Alignment.Center) { Label(type.title, Yiu.button, if (on) Color.White else Yiu.colors.ink, lines = 1) } } }
            Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp)) {
                Label(if (fresh) "Write it like you say it" else "Name", Yiu.second, Yiu.colors.muted)
                SentenceField(text, if (fresh) "Write it like you say it" else "Name", when { !fresh -> "Name"; draft.type == Type.Todo -> "Pay the rent every month"; draft.type == Type.Birthday -> "Mum, 3 June"; else -> "Dinner with Eleni tomorrow at 20:30" }, focus)
                // On a small phone the keyboard covers the date below.
                if (fresh && (said.day != null || said.from != null || said.rule.isNotEmpty())) Label(listOf(Words.short(draft.start.toLocalDate()) + if (draft.allDay) "" else ", ${stage.time(draft.start)}", if (draft.repeats) Words.rule(draft.rule) else "").filter { it.isNotEmpty() }.joinToString(", "), Yiu.button, Yiu.colors.accentInk, Modifier.padding(top = 4.dp), 1)
            }
            YiuCard(Modifier.padding(top = 10.dp)) {
                if (draft.type != Type.Birthday) Row(Modifier.fillMaxWidth().rowLine(false).heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) { Label("All day", Yiu.row, modifier = Modifier.weight(1f)); Switch(draft.allDay, "All day") { allDay(it) } }
                val plain = draft.type == Type.Birthday || draft.type == Type.Todo
                When(if (plain) "Day" else "Starts", draft.start.toLocalDate(), if (draft.allDay) null else draft.start, plain, { pick = Pick.StartDay }) { pick = Pick.StartTime }
                if (!plain) When("Ends", if (draft.allDay) draft.end.toLocalDate().minusDays(1) else draft.end.toLocalDate(), if (draft.allDay) null else draft.end, true, { pick = Pick.EndDay }) { pick = Pick.EndTime }
            }
            YiuCard(Modifier.padding(top = 10.dp)) {
                Column(Modifier.fillMaxWidth().rowLine(false).padding(top = 13.dp, bottom = 14.dp)) {
                    Label("Calendar", Yiu.row, modifier = Modifier.padding(bottom = 9.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (cal in model.state.cals.filter { it.own }) { val on = cal.id == draft.cal
                        Row(Modifier.heightIn(min = 48.dp).tapped(CircleShape, Yiu.colors.control, Role.RadioButton) { draft = draft.copy(cal = cal.id) }.border(2.dp, if (on) Yiu.colors.ink else Color.Transparent, CircleShape).padding(horizontal = 14.dp).semantics { selected = on }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Spacer(Modifier.size(12.dp).background(Color(cal.color), CircleShape)); Label(cal.name, Yiu.button, lines = 1) } } }
                }
                Column(Modifier.fillMaxWidth().rowLine(draft.type == Type.Birthday).padding(top = 12.dp, bottom = 14.dp)) {
                    Label("Tell me before", Yiu.row); Label("Choose as many as you like", Yiu.second, Yiu.colors.muted, Modifier.padding(bottom = 9.dp))
                    val usual = if (draft.allDay) listOf(0, 1440, 2880, 10080) else listOf(0, 10, 60, 1440)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (n in (usual + draft.tell).distinct().sorted()) Chip(if (n == 0 && draft.allDay) "On the day" else if (n in 1..59) "$n min" else if (n > 0) Words.long(n) else Words.tell(n, draft.allDay), n in draft.tell, Yiu.colors.control) { draft = draft.copy(tell = if (n in draft.tell) draft.tell - n else (draft.tell + n).sortedDescending()) }
                        Chip("Other", false, Yiu.colors.control) { pick = Pick.Tell }
                    }
                }
                if (draft.type != Type.Birthday) Repeat(draft, { draft = draft.copy(rule = it) }) { pick = Pick.Until }
            }
            YiuCard(Modifier.padding(top = 10.dp)) {
                LinkRow("Place", "Find it in your maps app".takeIf { draft.place.isEmpty() } ?: draft.place, symbol = Symbols.Place) { pick = Pick.Place }
                if (draft.type == Type.Event) LinkRow("Invite people", if (draft.people.isEmpty()) "From Contacts, by email or message" else Words.and(draft.people.map { it.name }), symbol = Symbols.People) { pick = Pick.People }
                LinkRow("Notes", draft.notes.ifEmpty { "A link, a list, a code" }.lines().first(), symbol = Symbols.Edit) { pick = Pick.Notes }
                for (paper in draft.files) Row(Modifier.fillMaxWidth().rowLine(false).heightIn(min = 58.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Symbol(Symbols.Clip); Column(Modifier.weight(1f)) { Label(paper.name, Yiu.row, lines = 1); Label(size(paper.size), Yiu.second, Yiu.colors.muted) }; RoundButton(Symbols.Close, "Remove ${paper.name}", Color.Transparent) { draft = draft.copy(files = draft.files - paper) } }
                LinkRow("Add a file", "Ticket, photo, PDF", symbol = Symbols.Clip) { out.pickFile { draft = draft.copy(files = draft.files + it) } }
                LinkRow("Sticker", "A small picture on the day", draft.sticker, Symbols.Sticker, last = draft.allDay) { pick = Pick.Sticker }
                if (!draft.allDay) LinkRow("Time zone", "", city(draft.zone), Symbols.Globe, true) { pick = Pick.Zone }
            }
        }
        Foot("Cancel", "Save", ::leave) { if (old != null && !copy && old.event.repeats) pick = Pick.Whole else save(null) }
        Sheets(pick, { pick = null }) { what ->
            when (what) {
                Pick.StartDay -> { SheetTitle(if (draft.type == Type.Event) "Starts" else "Day"); DayPicker(draft.start.toLocalDate()) { start(it.atTime(draft.start.toLocalTime())); pick = null } }
                Pick.EndDay -> { SheetTitle("Ends"); DayPicker(if (draft.allDay) draft.end.toLocalDate().minusDays(1) else draft.end.toLocalDate()) { day -> val end = if (draft.allDay) day.plusDays(1).atStartOfDay() else day.atTime(draft.end.toLocalTime()); if (end > draft.start) draft = draft.copy(end = end) else out.say("It cannot end before it starts."); pick = null } }
                Pick.StartTime -> TimePicker(if (draft.type == Type.Event) "Starts" else "Time", draft.start.toLocalTime()) { start(draft.start.toLocalDate().atTime(it)); pick = null }
                // An end before the start is on the next day.
                Pick.EndTime -> TimePicker("Ends", draft.end.toLocalTime()) { time -> draft = draft.copy(end = draft.end.toLocalDate().atTime(time).let { if (it < draft.start) draft.start.toLocalDate().atTime(time).let { end -> if (end < draft.start) end.plusDays(1) else end } else it }); pick = null }
                Pick.Until -> { SheetTitle("Until which day?"); DayPicker(Rule.read(draft.rule)?.last(ZoneId.of("UTC"))?.toLocalDate() ?: draft.start.toLocalDate().plusMonths(1)) { day -> draft = draft.copy(rule = Rule.until(draft.rule, maxOf(day, draft.start.toLocalDate()))); pick = null }; TextButton("It never ends") { draft = draft.copy(rule = Rule.until(draft.rule, null)); pick = null } }
                Pick.Tell -> OtherTime(draft.allDay) { draft = draft.copy(tell = (draft.tell + it).distinct().sortedDescending()); pick = null }
                Pick.Place -> WordsSheet("Place", draft.place, "Name or address") { draft = draft.copy(place = it); pick = null }
                Pick.Notes -> WordsSheet("Notes", draft.notes, "A link, a list, a code", 4) { draft = draft.copy(notes = it); pick = null }
                Pick.People -> PeopleSheet(draft.people, { draft = draft.copy(people = it) }) { pick = null }
                Pick.Sticker -> { SheetTitle("Sticker"); FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, maxItemsInEachRow = 6) { for (one in STICKERS) Box(Modifier.size(50.dp).clip(CircleShape).background(if (one == draft.sticker) Yiu.colors.control else Color.Transparent).clickable { draft = draft.copy(sticker = one); pick = null }, Alignment.Center) { Label(one, Yiu.text(26, 32).capped(1f)) } }; if (draft.sticker.isNotEmpty()) TextButton("No sticker") { draft = draft.copy(sticker = ""); pick = null } }
                Pick.Zone -> ZoneSheet(draft.zone) { draft = draft.copy(zone = it); pick = null }
                Pick.Whole -> WhichSheet("Change which ones?") { save(it) }
                Pick.Leave -> { SheetTitle("Leave without saving?"); WideButton("Save", Modifier.padding(bottom = 8.dp)) { if (old != null && !copy && old.event.repeats) pick = Pick.Whole else save(null) }; WideButton("Leave", main = false) { stage.back() } }
            }
        }
    }
}

/** The field alone is drawn again at every letter, not the whole page. */
@Composable
private fun SentenceField(text: MutableState<String>, name: String, hint: String, focus: FocusRequester) {
    val style = Yiu.text(22, 29, 500)
    BasicTextField(text.value, { text.value = it.replace('\n', ' ') }, Modifier.fillMaxWidth().padding(top = 4.dp).focusRequester(focus).semantics { contentDescription = name }, textStyle = style.copy(color = Yiu.colors.ink), cursorBrush = SolidColor(Yiu.colors.accentInk), keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
        decorationBox = { field -> if (text.value.isEmpty()) Label(hint, style, Yiu.colors.muted, Modifier.clearAndSetSemantics { }); field() })
}

private fun blank(model: CalModel, at: LocalDateTime) = Event(0, model.state.cals.firstOrNull { it.own && it.on }?.id ?: "mine", "", at, at.plusHours(1), zone = model.now().zone.id, tell = listOfNotNull(model.state.options.soft))

@Composable
private fun When(name: String, day: LocalDate, time: LocalDateTime?, last: Boolean, pickDay: () -> Unit, pickTime: () -> Unit) = Row(Modifier.fillMaxWidth().rowLine(last).heightIn(min = 60.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
    val stage = LocalStage.current; val today = stage.model.today
    Label(name, Yiu.row.capped(), modifier = Modifier.weight(1f), lines = 1)
    val short = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f
    @Composable fun button(text: String, said: String, onClick: () -> Unit) = Box(Modifier.heightIn(min = 46.dp).tapped(CircleShape, Yiu.colors.control, onClick = onClick).semantics(true) { contentDescription = "$name $said" }.padding(horizontal = 13.dp), Alignment.Center) { Label(text, Yiu.button.capped(), lines = 1) }
    button("${Words.name(day.dayOfWeek).take(3)} ${Words.date(day).let { if (it.length > 11 || short || day.year != today.year) "${day.dayOfMonth} ${Words.name(day.month).take(3)}" else it }}${if (day.year != today.year) " ${day.year}" else ""}", Words.full(day), pickDay)
    if (time != null) button(stage.time(time), stage.time(time), pickTime)
}

@Composable
private fun Repeat(draft: Event, change: (String) -> Unit, until: () -> Unit) {
    val rule = Rule.read(draft.rule); val units = listOf("Day" to ChronoUnit.DAYS, "Week" to ChronoUnit.WEEKS, "Month" to ChronoUnit.MONTHS, "Year" to ChronoUnit.YEARS)
    fun again(every: ChronoUnit, step: Int, days: List<java.time.DayOfWeek>) = change(Rule.until(Rule.write(every, step, if (every == ChronoUnit.WEEKS && days.toSet() != setOf(draft.start.dayOfWeek)) days else emptyList()), null) + draft.rule.split(';').filter { it.startsWith("UNTIL") || it.startsWith("COUNT") }.joinToString("") { ";$it" })
    Column(Modifier.fillMaxWidth()) {
        Choices("Repeat", if (rule != null && !rule.simple) Words.rule(draft.rule) else "", listOf<Pair<String, ChronoUnit?>>("Never" to null) + units, rule?.every, rule == null) { every -> if (every == null) change("") else again(every, 1, emptyList()) }
        AnimatedVisibility(rule != null) { if (rule != null) Column(Modifier.fillMaxWidth()) {
            if (rule.simple && rule.every == ChronoUnit.WEEKS) Box(Modifier.padding(vertical = 8.dp)) { val on = rule.weekdays.toSet().ifEmpty { setOf(draft.start.dayOfWeek) }; Days(on, LocalStage.current.model.state.options.first) { if (it.isNotEmpty()) again(rule.every, rule.step, it.toList()) } }
            if (rule.simple) Row(Modifier.fillMaxWidth().rowLine(false).heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) { Label(Words.rule(Rule.write(rule.every, rule.step)), Yiu.row, modifier = Modifier.weight(1f)); RoundButton(Symbols.Minus, "More often") { if (rule.step > 1) again(rule.every, rule.step - 1, rule.weekdays) }; Spacer(Modifier.width(8.dp)); RoundButton(Symbols.Plus, "Less often") { again(rule.every, rule.step + 1, rule.weekdays) } }
            LinkRow("Ends", end = rule.last(ZoneId.of("UTC"))?.let { "${Words.date(it.toLocalDate())} ${it.year}" } ?: rule.count?.let { "After $it times" } ?: "Never", last = true, onClick = until)
        } }
    }
}

@Composable
private fun OtherTime(allDay: Boolean, done: (Int) -> Unit) {
    var number by rememberSaveable { mutableStateOf(if (allDay) "3" else "30") }; var unit by rememberSaveable { mutableIntStateOf(if (allDay) 1440 else 1) }
    SheetTitle("Tell me before")
    Field("Number", number, "0", kind = KeyboardType.Number) { number = it.filter(Char::isDigit).take(3) }
    Choices("", "", if (allDay) listOf("Days" to 1440, "Weeks" to 10080) else listOf("Minutes" to 1, "Hours" to 60, "Days" to 1440, "Weeks" to 10080), unit, true) { unit = it }
    WideButton("Add") { number.toIntOrNull()?.let { done((it * unit).coerceAtMost(525_600)) } }
}

@Composable
private fun PeopleSheet(people: List<Person>, change: (List<Person>) -> Unit, close: () -> Unit) {
    val out = LocalStage.current.outside; var typed by rememberSaveable { mutableStateOf("") }; val latest by rememberUpdatedState(people)
    fun add() { val text = typed.trim(); if (text.isNotEmpty()) { change(latest + Person(text, if ('@' in text || text.count(Char::isDigit) > 4) text else "")); typed = "" } }
    SheetTitle("Invite people")
    for (person in people) Row(Modifier.fillMaxWidth().rowLine(false).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Label(person.name, Yiu.row, lines = 1); if (person.link.isNotEmpty() && person.link != person.name) Label(person.link, Yiu.second, Yiu.colors.muted, lines = 1) }; RoundButton(Symbols.Close, "Remove ${person.name}", Color.Transparent) { change(people - person) } }
    MenuRow(Symbols.Message, "A number from Contacts") { out.pickPerson(false) { change(latest + it) } }
    MenuRow(Symbols.Send, "An email from Contacts", true) { out.pickPerson(true) { change(latest + it) } }
    Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Field("Name, email or number", typed, "Name, email or number", modifier = Modifier.weight(1f)) { typed = it }; RoundButton(Symbols.Plus, "Add this person") { add() } }
    WideButton("Done") { add(); close() }
}

@Composable
private fun ZoneSheet(zone: String, pick: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }; val here = LocalStage.current.model.now().zone.id
    val all = remember { ZoneId.getAvailableZoneIds().filter { '/' in it && !it.startsWith("Etc/") && !it.startsWith("SystemV/") && !it.startsWith("US/") }.sortedBy(::city) }
    val shown = remember(text, zone) { if (text.isBlank()) listOf(here, zone, "Europe/London", "Europe/Athens", "Europe/Berlin", "America/New_York", "America/Los_Angeles", "Asia/Tokyo", "Australia/Sydney").distinct() else all.filter { city(it).contains(text.trim(), true) || it.contains(text.trim(), true) }.take(12) }
    SheetTitle("Time zone"); Field("Search a city", text, "Search a city") { text = it }
    shown.forEachIndexed { i, one -> PickRow(city(one), one == zone, i == shown.lastIndex, if (one == here) "Here" else one.substringBefore('/')) { pick(one) } }
    if (shown.isEmpty()) Label("No city with this name. Try a larger one nearby.", color = Yiu.colors.muted, modifier = Modifier.padding(vertical = 16.dp))
}
