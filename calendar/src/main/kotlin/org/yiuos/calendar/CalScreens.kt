package org.yiuos.calendar

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.yiuos.shared.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** What the screens need from Android. */
interface Outside {
    val h24: Boolean
    /** Calendar may read Contacts. */ val contacts: Boolean
    /** The name of the sound of reminders. */ val sound: String
    fun askForContacts(done: () -> Unit)
    fun askForMessages()
    /** The text of a calendar file that another app opened with Calendar. */ val file: String?
    /** With a [mail] address or a number. */ fun pickPerson(mail: Boolean, done: (Person) -> Unit)
    fun pickFile(done: (Paper) -> Unit)
    fun open(paper: Paper)
    fun way(place: String)
    fun share(text: String)
    fun shareFile(name: String, text: String)
    /** Asks people by mail or message. */ fun invite(event: Event, person: Person)
    fun showOnHome(event: Event)
    fun alarm(shown: Shown)
    fun connect(address: String, user: String, password: String, done: (String?) -> Unit)
    fun subscribe(address: String, name: String, done: (String?) -> Unit)
    fun sync()
    fun forget(account: String)
    fun pickSound()
    fun bringFile(into: String)
    fun saveFile()
    fun say(text: String)
}

class Stage(val model: CalModel, val outside: Outside, val go: (String) -> Unit, val back: () -> Unit) {
    val h24 get() = outside.h24
    fun time(at: LocalDateTime) = Words.time(at.toLocalTime(), h24)
    fun color(event: Event) = Color(model.cal(event.cal)?.color ?: 0xFF5D606B.toInt())
    /** When it happens, seen from [day]. */
    fun hours(shown: Shown, day: LocalDate): String = when {
        shown.late -> "Since ${Words.date(shown.key.toLocalDate())}"
        shown.event.allDay -> if (shown.lastDay > shown.day) "All day, until ${Words.date(shown.lastDay)}" else "All day"
        shown.end == shown.start -> time(shown.start)
        shown.day == shown.lastDay -> "${time(shown.start)} to ${time(shown.end)}"
        day == shown.day -> "From ${time(shown.start)}"
        day == shown.lastDay -> "Until ${time(shown.end)}"
        else -> "All day"
    }
    /** One time of an event, written down to find it again. */
    fun way(shown: Shown) = if (shown.event.id > 0) "event ${shown.event.id} ${shown.key}" else "made ${shown.event.cal} ${shown.day} ${shown.event.title}"
    fun find(way: String): Shown? {
        val parts = way.split(' ', limit = 4)
        return if (parts[0] == "event") model.find(parts[1].toLong())?.takeIf { it.binned == 0L }?.let { model.shown(it, LocalDateTime.parse(parts[2])) }
        else LocalDate.parse(parts[2]).let { day -> model.between(day, day).find { it.event.cal == parts[1] && it.event.title == parts[3] } }
    }
    fun open(shown: Shown) = go(way(shown))
}
val LocalStage = staticCompositionLocalOf<Stage> { error("no stage") }
val Night = Color(0xFF46386F)

/** [asked] is what to open from outside: "day 2026-12-26", "event 3 2026-12-26T20:30", "new", "new 2026-12-26" or "draft" with an event as its text. */
@Composable
fun CalScreens(model: CalModel, outside: Outside, asked: MutableState<String?> = remember { mutableStateOf(null) }) {
    var way by rememberSaveable { mutableStateOf(listOf("main")) }; val kept = rememberPlaces(way)
    var view by rememberSaveable { mutableStateOf(model.state.options.open) }
    var at by rememberSaveable { mutableStateOf("${model.today}") }
    var forward by remember { mutableStateOf(true) }
    fun back() { if (way.size > 1) { forward = false; way = way.dropLast(1) } }
    val stage = remember(model, outside) { Stage(model, outside, { forward = true; way = way + it }, ::back) }
    LaunchedEffect(asked.value) {
        val ask = asked.value ?: return@LaunchedEffect
        asked.value = null; forward = true
        when {
            ask.startsWith("day ") -> { at = ask.drop(4); view = "Day"; way = listOf("main") }
            ask == "new" || ask.startsWith("new ") || ask.startsWith("draft ") -> way = listOf("main", ask)
            ask.startsWith("add ") || ask == "file" -> way = listOf("main", ask)
            ask == "List" -> { view = ask; way = listOf("main") }
            ask.startsWith("event ") -> if (stage.find(ask) != null) way = listOf("main", ask)
        }
    }
    CompositionLocalProvider(LocalStage provides stage) {
        Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
            BackHandler(way.size > 1) { back() }
            AnimatedContent(way.last(), Modifier.fillMaxSize(), transitionSpec = { Motion.screenIn(forward) togetherWith Motion.screenOut(forward) using null }, label = "screen") { place ->
                Box(Modifier.fillMaxSize().background(Yiu.colors.background).onlyWhile { way.last() == place }) { kept.SaveableStateProvider(place) {
                    when {
                        place == "main" -> MainScreen(view, { view = it }, LocalDate.parse(at)) { at = "$it" }
                        place.startsWith("event ") || place.startsWith("made ") -> EventScreen(place)
                        place == "new" || place.startsWith("new ") || place.startsWith("edit ") || place.startsWith("copy ") || place.startsWith("draft ") -> EditScreen(place, LocalDate.parse(at)) { saved ->
                            at = "${saved.start.toLocalDate()}"; back()
                        }
                        place == "search" -> SearchScreen()
                        place == "settings" -> SettingsScreen()
                        place == "add" || place.startsWith("add ") -> AddScreen(place.drop(4))
                        place == "file" -> FileScreen()
                        place == "bin" -> BinScreen()
                    }
                } }
            }
            UndoBar(model.undoable, { model.undo() }, 24.dp) { model.undoable = null }
        }
    }
}

/** The time, new at every minute. */
@Composable
fun rememberNow(): LocalDateTime {
    val model = LocalStage.current.model
    var now by remember { mutableStateOf(model.now()) }
    LaunchedEffect(Unit) { while (true) { now = model.now(); delay(60_050L - now.toInstant().toEpochMilli() % 60_000) } }
    return now.toLocalDateTime()
}

private val VIEWS = listOf("Month", "Week", "Day", "List", "Year")

@Composable
private fun MainScreen(view: String, look: (String) -> Unit, day: LocalDate, choose: (LocalDate) -> Unit) {
    val stage = LocalStage.current
    Box(Modifier.fillMaxSize()) {
        AnimatedContent(view, Modifier.fillMaxSize(), transitionSpec = { Motion.tabIn togetherWith Motion.tabOut using null }, label = "view") { shown ->
            Column(Modifier.fillMaxSize().onlyWhile { view == shown }.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                when (shown) {
                    "Week" -> WeekView(day, choose) { Views(shown, look) }
                    "Day" -> DayView(day, choose) { Views(shown, look) }
                    "List" -> ListView { Views(shown, look) }
                    "Year" -> YearView(day, { choose(it); look("Month") }) { Views(shown, look) }
                    else -> MonthView(day, choose, { look("Year") }) { Views(shown, look) }
                }
            }
        }
        AnimatedVisibility(view != "Year", Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 18.dp, bottom = 22.dp), enter = scaleIn(Motion.bouncy()) + fadeIn(tween(Motion.QUICK)), exit = scaleOut(tween(Motion.QUICK)) + fadeOut(tween(Motion.QUICK))) {
            Box(Modifier.size(62.dp).shadow(8.dp, CircleShape).tapped(CircleShape, Yiu.colors.accent) { stage.go(if (view == "List") "new" else "new $day") }.semantics { contentDescription = "New event" }, Alignment.Center) { Symbol(Symbols.Plus, 28.dp, Color.White) }
        }
    }
}

/** The ways to look at the calendar. The coloured part slides to the chosen one. */
@Composable
private fun Views(view: String, look: (String) -> Unit) {
    val at = animateFloatAsState(VIEWS.indexOf(view).toFloat(), Motion.soft(), label = "view")
    val accent = Yiu.colors.accent
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp).fillMaxWidth().clip(CircleShape).background(Yiu.colors.control).padding(3.dp).drawBehind {
            val wide = size.width / VIEWS.size
            drawRoundRect(accent, Offset(wide * at.value, 0f), Size(wide, size.height), CornerRadius(size.height / 2))
        },
    ) {
        for (name in VIEWS) Box(Modifier.weight(1f).height(44.dp).clip(CircleShape).selectable(name == view, role = Role.Tab) { look(name) }, Alignment.Center) { Label(name, Yiu.button.capped(1.1f), if (name == view) Color.White else Yiu.colors.ink, lines = 1) }
    }
}

@Composable
private fun Head(title: String, second: String = "", onTitle: (() -> Unit)? = null, end: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 16.dp, top = 6.dp).heightIn(min = 52.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    Row(Modifier.weight(1f).then(if (onTitle != null) Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Show the year", onClick = onTitle) else Modifier).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(title, Yiu.text(if (title.length > 11) 28 else 34, 40, 500, Yiu.title.letterSpacing).capped(), modifier = Modifier.semantics { heading() }, lines = 1)
        if (second.isNotEmpty()) Label(second, Yiu.text(17, 22), Yiu.colors.muted, Modifier.padding(start = 8.dp, top = 8.dp), 1)
    }
    end()
}

@Composable
private fun SearchButton() { val stage = LocalStage.current; RoundButton(Symbols.Search, "Search") { stage.go("search") } }

/** Keeps the page that a finger turns and the chosen place the same. */
@Composable
private fun rememberTurning(at: Int, count: Int, change: (Int) -> Unit): PagerState {
    val pager = rememberPagerState(at.coerceIn(0, count - 1)) { count }
    val latest by rememberUpdatedState(change); val now by rememberUpdatedState(at)
    LaunchedEffect(at) { if (pager.targetPage != at) if (kotlin.math.abs(pager.currentPage - at) < 3) pager.animateScrollToPage(at) else pager.scrollToPage(at) }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.drop(1).collect { if (it != now) latest(it) } }
    return pager
}
private val BEGIN: LocalDate = LocalDate.of(1900, 1, 1)
private const val MONTHS = 3600
private fun YearMonth.page() = (year - 1900) * 12 + monthValue - 1
private fun monthAt(page: Int): YearMonth = YearMonth.of(1900 + page / 12, page % 12 + 1)

/** The colour of a day: days that most people have off are red. */
@Composable
private fun inkOf(day: LocalDate, events: List<Shown>) = LocalStage.current.model.let { model -> if (day.dayOfWeek >= DayOfWeek.SATURDAY || events.any { model.cal(it.event.cal)?.kind == Kind.Holidays }) Yiu.colors.danger else Yiu.colors.ink }

// Month

@Composable
private fun ColumnScope.MonthView(day: LocalDate, choose: (LocalDate) -> Unit, year: () -> Unit, views: @Composable () -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val options = model.state.options; val today = model.today
    val pager = rememberTurning(YearMonth.from(day).page(), MONTHS) { page -> monthAt(page).let { choose(if (it == YearMonth.from(today)) today else it.atDay(1)) } }
    val scope = rememberCoroutineScope()
    val month = monthAt(pager.targetPage)
    Head(Words.name(month.month), onTitle = year) { SearchButton(); RoundButton(Symbols.Settings, "Calendars and settings") { stage.go("settings") } }
    views()
    BoxWithConstraints(Modifier.weight(1f)) {
        // With names the month fills the screen. With dots there is room for the day below.
        val high = if (options.names) (maxHeight - 158.dp).coerceAtLeast(330.dp) else if (maxHeight < 480.dp) 230.dp else 270.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 100.dp).navigationBarsPadding()) {
            Column(Modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(horizontal = 6.dp, vertical = 6.dp)) {
                Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label("${month.year}", Yiu.section, modifier = Modifier.weight(1f).padding(start = 4.dp))
                    if (month != YearMonth.from(today) || day != today) TextButton("Today") { choose(today) }
                    Arrow(Symbols.Back, "Month before") { scope.launch { pager.animateScrollToPage(pager.targetPage - 1) } }
                    Arrow(Symbols.Forward, "Next month") { scope.launch { pager.animateScrollToPage(pager.targetPage + 1) } }
                }
                WeekLetters(options.first, options.weeks)
                HorizontalPager(pager, Modifier.fillMaxWidth().height(high), beyondViewportPageCount = 0) { page -> MonthGrid(monthAt(page), day, options.names, options.weeks, high, choose) }
                Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { model.options { copy(names = !names) } }.semantics { contentDescription = if (options.names) "Show dots" else "Show names" }, Alignment.Center) { Symbol(Symbols.Expand, 20.dp, Yiu.colors.muted, Modifier.graphicsLayer { rotationZ = if (options.names) 180f else 0f }) }
            }
            val events = remember(model.state, model.people, day, today) { model.between(day, day) }
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
                Label(Words.day(day, today), Yiu.text(19, 24, 600), modifier = Modifier.semantics { heading() })
                Label(Words.date(day), Yiu.body, Yiu.colors.muted, Modifier.padding(start = 8.dp).weight(1f), 1)
                Label(Second.of(options.second, day)?.let { "$it" } ?: "Week ${Words.week(day, options.first)}", Yiu.second, Yiu.colors.muted)
            }
            if (events.isEmpty()) Label("Nothing planned", color = Yiu.colors.muted, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) else EventCard(events, day)
        }
    }
}

@Composable
private fun Arrow(symbol: Symbols, name: String, onClick: () -> Unit) = Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = name }, Alignment.Center) { Symbol(symbol, 20.dp) }

@Composable
fun WeekLetters(first: DayOfWeek, weeks: Boolean = false) = Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
    if (weeks) Spacer(Modifier.width(24.dp))
    for (i in 0..6L) Label(Words.name(first.plus(i)).take(1), Yiu.text(13, 20, 600), Yiu.colors.muted, Modifier.weight(1f), align = TextAlign.Center)
}

@Composable
private fun MonthGrid(month: YearMonth, chosen: LocalDate, names: Boolean, weeks: Boolean, high: Dp, choose: (LocalDate) -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val options = model.state.options; val today = model.today
    val from = month.atDay(1).with(TemporalAdjusters.previousOrSame(options.first))
    val rows = (ChronoUnit.DAYS.between(from, month.atEndOfMonth()).toInt() / 7) + 1
    val events = remember(model.state, model.people, month, today) { byDay(model.between(from, from.plusDays(rows * 7L - 1)), from, rows * 7) }
    Column {
        for (row in 0 until rows) Row(Modifier.height(high / rows)) {
            if (weeks) Label("${Words.week(from.plusDays(row * 7L), options.first)}", Yiu.text(11, 34).capped(1f), Yiu.colors.muted, Modifier.width(24.dp), align = TextAlign.Center)
            for (i in 0..6) { val n = row * 7 + i; val day = from.plusDays(n.toLong()); Cell(day, events[n], YearMonth.from(day) == month, day == chosen, day == today, names, high / rows, Modifier.weight(1f)) { choose(day) } }
        }
    }
}
/** What happens on each of [count] days. */
fun byDay(events: List<Shown>, from: LocalDate, count: Int): List<List<Shown>> { val to = from.plusDays(count - 1L); val out = List(count) { ArrayList<Shown>() }; for (one in events) { var day = maxOf(one.day, from); while (day <= minOf(one.lastDay, to)) { out[ChronoUnit.DAYS.between(from, day).toInt()] += one; day = day.plusDays(1) } }; return out }

@Composable
private fun Cell(day: LocalDate, events: List<Shown>, here: Boolean, chosen: Boolean, today: Boolean, names: Boolean, high: Dp, modifier: Modifier, choose: () -> Unit) {
    val stage = LocalStage.current; val second = stage.model.state.options.second
    val sticker = events.firstOrNull { it.event.sticker.isNotEmpty() }?.event?.sticker
    Column(
        modifier.fillMaxHeight().clip(RoundedCornerShape(12.dp)).clickable(onClick = choose).graphicsLayer { alpha = if (here) 1f else .4f }
            .clearAndSetSemantics { contentDescription = "${Words.full(day)}, ${if (events.isEmpty()) "nothing" else Words.some(events.size, "event")}"; selected = chosen; role = Role.Button; onClick { choose(); true } },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(34.dp).background(if (today) Yiu.colors.accent else Color.Transparent, CircleShape).then(if (chosen) Modifier.border(2.dp, Yiu.colors.ink, CircleShape) else Modifier), Alignment.Center) { Label("${day.dayOfMonth}", Yiu.text(17, 22, 600).capped(1f), if (today) Color.White else inkOf(day, events)) }
        if (second != "None" && high > 50.dp) Label(Second.short(second, day).orEmpty(), Yiu.text(10, 12).capped(1f), Yiu.colors.muted, lines = 1)
        if (names) {
            val room = ((high - 34.dp - (if (second != "None") 12.dp else 0.dp)) / 18.dp).toInt().coerceAtLeast(0)
            val shown = if (events.size > room) events.take((room - 1).coerceAtLeast(0)) else events
            for (one in shown) Box(Modifier.fillMaxWidth().padding(start = 1.dp, end = 1.dp, bottom = 2.dp).height(16.dp).clip(RoundedCornerShape(4.dp)).background(stage.color(one.event)).padding(horizontal = 3.dp), Alignment.CenterStart) {
                androidx.compose.foundation.text.BasicText((one.event.sticker + " " + one.event.title.removePrefix("Name day: ")).trim(), style = Yiu.text(11, 16, 600).capped(1f).copy(color = Color.White), softWrap = false, maxLines = 1)
            }
            if (events.size > shown.size) Label("+${events.size - shown.size}", Yiu.text(11, 13).capped(1f), Yiu.colors.muted)
        } else if (sticker != null) Label(sticker, Yiu.text(11, 14).capped(1f), lines = 1)
        else Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(3.dp)) { for (color in events.map { stage.color(it.event) }.distinct().take(3)) Spacer(Modifier.size(6.dp).background(color, CircleShape)) }
    }
}

/** The events of a day under each other. */
@Composable
fun EventCard(events: List<Shown>, day: LocalDate) = Column(Modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(horizontal = 16.dp)) { events.forEachIndexed { i, one -> EventRow(one, day, i == events.lastIndex) } }

@Composable
fun EventRow(shown: Shown, day: LocalDate, last: Boolean, second: String? = null) {
    val stage = LocalStage.current; val event = shown.event; val todo = event.type == Type.Todo
    Row(Modifier.fillMaxWidth().rowLine(last).clickable(role = Role.Button) { stage.open(shown) }.heightIn(min = 60.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (todo && !stage.model.locked(event)) Box(Modifier.offset(x = (-12).dp).size(48.dp).clip(CircleShape).clickable(role = Role.Checkbox) { stage.model.tick(shown) }.semantics { contentDescription = "${event.title} is done"; toggleableState = androidx.compose.ui.state.ToggleableState(shown.done) }, Alignment.Center) { TickBox(shown.done) }
        else { Spacer(Modifier.size(12.dp).background(stage.color(event), CircleShape)); Spacer(Modifier.width(13.dp)) }
        Column(Modifier.weight(1f).then(if (todo) Modifier.offset(x = (-9).dp) else Modifier).graphicsLayer { alpha = if (shown.done) .55f else 1f }) {
            Label(event.title.ifBlank { "No name" }, Yiu.row.copy(textDecoration = if (shown.done) androidx.compose.ui.text.style.TextDecoration.LineThrough else null), lines = 2)
            Label(second ?: (stage.hours(shown, day) + if (event.place.isNotEmpty()) ", ${event.place}" else ""), Yiu.second, if (shown.late) Yiu.colors.danger else Yiu.colors.muted, lines = 1)
        }
        if (event.sticker.isNotEmpty()) Label(event.sticker, Yiu.text(22, 28), modifier = Modifier.padding(start = 8.dp))
        if (event.host.isNotEmpty() && event.answer == Answer.None) Label("Answer", Yiu.button, Yiu.colors.accentInk, Modifier.padding(start = 8.dp))
    }
}

// Week

@Composable
private fun ColumnScope.WeekView(day: LocalDate, choose: (LocalDate) -> Unit, views: @Composable () -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val today = model.today; val first = model.state.options.first
    val base = BEGIN.with(TemporalAdjusters.previousOrSame(first)); fun start(page: Int) = base.plusWeeks(page.toLong())
    val pager = rememberTurning((ChronoUnit.DAYS.between(base, day) / 7).toInt(), 15_600) { page -> start(page).let { choose(if (today in it..it.plusDays(6)) today else it) } }
    val scope = rememberCoroutineScope(); val from = start(pager.targetPage); val to = from.plusDays(6)
    Head("${from.dayOfMonth}${if (from.month == to.month) "" else " " + Words.name(from.month).take(3)} to ${to.dayOfMonth} ${Words.name(to.month).take(3)}") {
        RoundButton(Symbols.Back, "Week before") { scope.launch { pager.animateScrollToPage(pager.targetPage - 1) } }; RoundButton(Symbols.Forward, "Next week") { scope.launch { pager.animateScrollToPage(pager.targetPage + 1) } }
    }
    views()
    HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 0) { page ->
        val begin = start(page); val events = remember(model.state, model.people, begin, today) { byDay(model.between(begin, begin.plusDays(6)), begin, 7) }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 100.dp).navigationBarsPadding()) {
            Column(Modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(horizontal = 16.dp)) {
                for (i in 0..6) { val one = begin.plusDays(i.toLong()); val now = one == today
                    Row(Modifier.fillMaxWidth().rowLine(i == 6).padding(vertical = 9.dp), Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "New event") { stage.go("new $one") }.width(44.dp).semantics(true) { contentDescription = Words.full(one) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Label(Words.name(one.dayOfWeek).take(3), Yiu.text(13, 16).capped(), Yiu.colors.muted)
                            Box(Modifier.padding(top = 2.dp).size(36.dp).background(if (now) Yiu.colors.accent else Color.Transparent, CircleShape), Alignment.Center) { Label("${one.dayOfMonth}", Yiu.text(19, 24, 600).capped(1f), if (now) Color.White else inkOf(one, events[i])) }
                        }
                        Column(Modifier.weight(1f).heightIn(min = 54.dp), Arrangement.Center) {
                            if (events[i].isEmpty()) Label("Free", color = Yiu.colors.muted)
                            for (event in events[i]) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { stage.open(event) }.heightIn(min = 44.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                                Spacer(Modifier.size(10.dp).background(stage.color(event.event), CircleShape)); Label(event.event.title, Yiu.section, modifier = Modifier.weight(1f), lines = 1)
                                Label(if (event.event.allDay || event.late || event.day != one) "All day" else stage.time(event.start), Yiu.second, Yiu.colors.muted, lines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

// Day

private val HOUR = 56.dp

@Composable
private fun ColumnScope.DayView(day: LocalDate, choose: (LocalDate) -> Unit, views: @Composable () -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val today = model.today
    val pager = rememberTurning(ChronoUnit.DAYS.between(BEGIN, day).toInt(), 109_000) { choose(BEGIN.plusDays(it.toLong())) }
    Head(Words.day(day, today).let { if (it.length > 8) it.take(3) else it }, if (day == today) Words.date(day) else "${day.dayOfMonth} ${Words.name(day.month).take(3)}${if (day.year != today.year) " ${day.year}" else ""}") { if (day != today) TextButton("Today") { choose(today) }; SearchButton() }
    views()
    val monday = day.with(TemporalAdjusters.previousOrSame(model.state.options.first))
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp)) {
        for (i in 0..6L) { val one = monday.plusDays(i); val on = one == day
            Column(Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(22.dp)).background(if (on) Yiu.colors.accent else Color.Transparent).selectable(on, role = Role.Tab) { choose(one) }.clearAndSetSemantics { contentDescription = Words.full(one); selected = on; role = Role.Tab; onClick { choose(one); true } }, Arrangement.Center, Alignment.CenterHorizontally) {
                Label(Words.name(one.dayOfWeek).take(1), Yiu.text(13, 16).capped(1f), if (on) Color.White else Yiu.colors.muted); Label("${one.dayOfMonth}", Yiu.text(18, 24, 600).capped(1f), if (on) Color.White else if (one == today) Yiu.colors.accentInk else Yiu.colors.ink)
            }
        }
    }
    HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 0) { page -> Hours(BEGIN.plusDays(page.toLong())) }
}

/** Events that overlap stand side by side. The place of each, and how many share the room. */
fun beside(events: List<Shown>): Map<Shown, Pair<Int, Int>> {
    val out = HashMap<Shown, Pair<Int, Int>>(); var group = ArrayList<Pair<Shown, Int>>(); var until: LocalDateTime? = null
    fun finish() { val wide = (group.maxOfOrNull { it.second } ?: 0) + 1; for ((one, place) in group) out[one] = place to wide; group = ArrayList() }
    // A short event still needs the room of its name.
    fun end(one: Shown) = maxOf(one.end, one.start.plusMinutes(45))
    for (one in events.sortedBy { it.start }) {
        if (until != null && one.start >= until) finish()
        val taken = group.filter { end(it.first) > one.start }.map { it.second }
        group += one to generateSequence(0) { it + 1 }.first { it !in taken }
        until = maxOf(until?.takeIf { group.size > 1 } ?: end(one), end(one))
    }
    finish(); return out
}

@Composable
private fun Hours(day: LocalDate) {
    val stage = LocalStage.current; val model = stage.model; val now = rememberNow()
    val events = remember(model.state, model.people, day, model.today) { model.between(day, day) }
    val whole = events.filter { it.event.allDay || it.late || it.day < day && it.lastDay > day }; val timed = events - whole.toSet()
    val high = with(LocalDensity.current) { HOUR.toPx() }
    val start = if (day == now.toLocalDate()) (now.hour - 1).coerceIn(0, 16) else timed.firstOrNull()?.takeIf { it.day == day }?.let { (it.start.hour - 1).coerceIn(0, 16) } ?: 8
    val scroll = rememberScrollState((start * high).toInt())
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        if (whole.isNotEmpty()) Column(Modifier.padding(top = 10.dp).heightIn(max = 190.dp).clip(CardShape).verticalScroll(rememberScrollState())) { EventCard(whole, day) }
        BoxWithConstraints(Modifier.padding(top = 10.dp).weight(1f).clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(Yiu.colors.surface).verticalScroll(scroll).navigationBarsPadding().padding(bottom = 90.dp)) {
            val line = Yiu.colors.line; val words = rememberTextMeasurer(30); val style = Yiu.text(13, 16).capped(1.1f).copy(color = Yiu.colors.muted); val left = if (stage.h24) 66.dp else 82.dp
            Canvas(Modifier.fillMaxWidth().height(HOUR * 24 + 22.dp).pointerInput(day) { detectTapGestures { at -> stage.go("new ${day.atTime(((at.y - 11.dp.toPx()) / high).toInt().coerceIn(0, 23), 0)}") } }.semantics { contentDescription = "Hours of ${Words.full(day)}"; onClick("New event") { stage.go("new $day"); true } }) {
                for (h in 0..23) { val y = h * high + 11.dp.toPx(); val text = words.measure(Words.time(java.time.LocalTime.of(h, 0), stage.h24), style); drawText(text, topLeft = Offset(14.dp.toPx(), y - text.size.height / 2)); drawLine(line, Offset(left.toPx(), y), Offset(size.width - 14.dp.toPx(), y), 1.dp.toPx()) }
            }
            val places = remember(timed) { beside(timed) }; val room = maxWidth - left - 14.dp
            for (one in timed) {
                val (place, wide) = places.getValue(one); val from = if (one.day < day) 0 else one.start.hour * 60 + one.start.minute; val to = if (one.lastDay > day) 1440 else one.end.let { if (it.toLocalDate() > day) 1440 else it.hour * 60 + it.minute }
                Column(
                    Modifier.offset(left + room * place / wide, 11.dp + HOUR * (from / 60f)).width(room / wide - if (wide > 1) 2.dp else 0.dp).height((HOUR * ((to - from) / 60f) - 2.dp).coerceAtLeast(42.dp)).tapped(RoundedCornerShape(14.dp), stage.color(one.event)) { stage.open(one) }.graphicsLayer { alpha = if (one.done) .55f else 1f }.padding(horizontal = 11.dp, vertical = 4.dp),
                ) { Label((one.event.sticker + " " + one.event.title).trim(), Yiu.text(16, 20, 600).capped(), Color.White, lines = if (to - from > 80) 2 else 1); Label(stage.hours(one, day), Yiu.text(13, 17).capped(), Color.White, lines = 1) }
            }
            if (day == now.toLocalDate()) { val red = Yiu.colors.danger
                Canvas(Modifier.padding(start = left - 6.dp, end = 14.dp).offset(y = 6.dp + HOUR * ((now.hour * 60 + now.minute) / 60f)).fillMaxWidth().height(10.dp).semantics { contentDescription = "It is ${stage.time(now)} now" }) { drawCircle(red, size.height / 2, Offset(size.height / 2, size.height / 2)); drawLine(red, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx()) } }
        }
    }
}

// List

@Composable
private fun ColumnScope.ListView(views: @Composable () -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val today = model.today
    Head("Coming up") { SearchButton() }
    views()
    var far by rememberSaveable { mutableIntStateOf(60) }
    val days = remember(model.state, model.people, today, far) { byDay(model.between(today, today.plusDays(far - 1L)), today, far).withIndex().filter { it.value.isNotEmpty() }.map { today.plusDays(it.index.toLong()) to it.value } }
    val state = rememberLazyListState()
    // More days come when the end is near.
    LaunchedEffect(state, days.size) { snapshotFlow { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= days.size - 4 }.collect { if (it && far < 800) far += 90 } }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state, PaddingValues(start = 16.dp, end = 16.dp, bottom = 120.dp)) {
        items(days, { "${it.first}" }) { (day, events) ->
            Row(Modifier.padding(start = 6.dp, end = 6.dp, top = 16.dp, bottom = 7.dp).semantics(true) { heading() }, Arrangement.spacedBy(6.dp)) { Label(Words.day(day, today), Yiu.row); Label(Words.dateYear(day, today), Yiu.text(17, 22), Yiu.colors.muted) }
            EventCard(events, day)
        }
        if (days.isEmpty()) item { Label("Nothing planned. Add your first event with the plus.", color = Yiu.colors.muted, modifier = Modifier.fillMaxWidth().padding(24.dp), align = TextAlign.Center) }
    }
}

// Year

@Composable
private fun ColumnScope.YearView(day: LocalDate, open: (LocalDate) -> Unit, views: @Composable () -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val today = model.today
    var year by rememberSaveable { mutableIntStateOf(day.year) }
    val pager = rememberTurning(year - 1900, 300) { year = 1900 + it }; val scope = rememberCoroutineScope()
    Head("${1900 + pager.targetPage}") { RoundButton(Symbols.Back, "Year before") { scope.launch { pager.animateScrollToPage(pager.targetPage - 1) } }; RoundButton(Symbols.Forward, "Next year") { scope.launch { pager.animateScrollToPage(pager.targetPage + 1) } } }
    views()
    HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 0) { page ->
        val shown = 1900 + page
        val red = remember(model.state, shown) { model.state.cals.filter { it.on && it.kind == Kind.Holidays }.flatMap { Holidays.of(it.country, shown).keys }.toSet() }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 24.dp).navigationBarsPadding()) {
            Column(Modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
                for (row in 0..3) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { for (i in 0..2) { val month = YearMonth.of(shown, row * 3 + i + 1); SmallMonth(month, red, today, model.state.options.first, Modifier.weight(1f)) { open(if (month == YearMonth.from(today)) today else month.atDay(1)) } } }
            }
            Label("Tap a month to open it", Yiu.second, Yiu.colors.muted, Modifier.padding(start = 6.dp, top = 12.dp))
        }
    }
}

/** A whole month as one small picture. */
@Composable
private fun SmallMonth(month: YearMonth, red: Set<LocalDate>, today: LocalDate, first: DayOfWeek, modifier: Modifier, open: () -> Unit) = Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = open).clearAndSetSemantics { contentDescription = "${Words.name(month.month)} ${month.year}"; role = Role.Button; onClick { open(); true } }.padding(vertical = 2.dp)) {
    val colors = Yiu.colors; val here = month == YearMonth.from(today)
    Label(Words.name(month.month).take(3), Yiu.section.capped(1f), if (here) colors.accentInk else colors.ink, Modifier.padding(start = 3.dp))
    val words = rememberTextMeasurer(64); val style = Yiu.text(10, 14, 500).capped(1f)
    Canvas(Modifier.fillMaxWidth().height(90.dp)) {
        val wide = size.width / 7; val high = 14.5.dp.toPx(); val skip = (month.atDay(1).dayOfWeek.value - first.value + 7) % 7
        for (n in 1..month.lengthOfMonth()) {
            val day = month.atDay(n); val x = (skip + n - 1) % 7 * wide + wide / 2; val y = (skip + n - 1) / 7 * high + high / 2; val now = day == today
            if (now) drawCircle(colors.accent, 7.2.dp.toPx(), Offset(x, y))
            val text = words.measure("$n", style.copy(color = if (now) Color.White else if (day in red) colors.danger else colors.ink)); drawText(text, topLeft = Offset(x - text.size.width / 2f, y - text.size.height / 2f))
        }
    }
}
