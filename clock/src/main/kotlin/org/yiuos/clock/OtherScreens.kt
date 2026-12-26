package org.yiuos.clock

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.yiuos.shared.*
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// Sleep

@Composable
fun SleepScreen() {
    val stage = LocalStage.current
    val model = stage.model
    val sleep = model.state.sleep
    var who by remember { mutableStateOf<Unit?>(null) }
    /** At least 3 hours and at most 16. */
    fun set(bed: Int = sleep.bed, up: Int = sleep.up) { val long = (up - bed + Sleep.DAY) % Sleep.DAY; if (long in 180..960) model.sleep { copy(bed = bed, up = up) } }
    Box(Modifier.fillMaxSize()) {
        Page("Alarms", "Sleep", { Switch(sleep.on, "Sleep plan") { on -> model.sleep { copy(on = on) }; if (on) stage.outside.askForMessages() } }) {
            Column(Modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 16.dp)) {
                Box(Modifier.align(Alignment.CenterHorizontally).size(196.dp), Alignment.Center) {
                    SleepRing(sleep) { bed, up -> set(bed, up) }
                    Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        OneLine("${sleep.long / 60} h", digits(23, 26, 600), Yiu.colors.ink); OneLine(if (sleep.long % 60 > 0) "${sleep.long % 60} min asleep" else "asleep", Yiu.text(14, 18), Yiu.colors.muted)
                    }
                }
                Row(Modifier.padding(top = 8.dp, bottom = 14.dp)) {
                    Step("Bedtime", Symbols.Moon, stage.time(sleep.bed)) { set(bed = (sleep.bed + it).mod(Sleep.DAY)) }
                    Step("Wake up", Symbols.Alarm, stage.time(sleep.up)) { set(up = (sleep.up + it).mod(Sleep.DAY)) }
                }
                Days(sleep.days) { days -> model.sleep { copy(days = days) } }
            }
            SectionTitle("Before bed")
            YiuCard { SwitchRow("Remind me", "30 minutes before bedtime", sleep.remind, true) { on -> model.sleep { copy(remind = on) } } }
            SectionTitle("While you sleep")
            YiuCard {
                SwitchRow("Quiet", if (stage.outside.quiet || !sleep.quiet) "No calls or sounds. Alarms still ring" else "Your phone asks you to allow this first", sleep.quiet) { on -> model.sleep { copy(quiet = on) }; if (on && !stage.outside.quiet) stage.outside.allowQuiet() }
                LinkRow("Who can still call", sleep.who.title) { who = Unit }
                if (stage.outside.canGrey) SwitchRow("Grey screen", "Easier on your eyes", sleep.grey, true) { on -> model.sleep { copy(grey = on) }; if (on && !stage.outside.quiet) stage.outside.allowQuiet() }
                else FactRow(Symbols.Info, "Grey screen", "This works when Clock is part of YiuOS", true)
            }
            SectionTitle("Waking up")
            YiuCard {
                SwitchRow("Light first", "The screen gets brighter for 10 minutes", sleep.light) { on -> model.sleep { copy(light = on) } }
                LinkRow("Sound", Sounds.title(sleep.tone.sound), last = true) { stage.go("sound sleep") }
            }
        }
        Sheets(who, { who = null }) { SheetTitle("Who can still call"); for (one in Who.entries) PickRow(one.title, one == sleep.who, one == Who.entries.last()) { model.sleep { copy(who = one) }; who = null } }
    }
}

@Composable
private fun RowScope.Step(name: String, symbol: Symbols, time: String, by: (Int) -> Unit) = Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Symbol(symbol, 17.dp, Yiu.colors.muted); Label(name, Yiu.second, Yiu.colors.muted) }
    Label(time, digits(30, 38))
    Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp)) { RoundButton(Symbols.Minus, "$name 15 minutes earlier") { by(-15) }; RoundButton(Symbols.Plus, "$name 15 minutes later") { by(15) } }
}

/** A day as a ring. Both ends of the night can be pulled, and the night between them moves as a whole. */
@Composable
private fun SleepRing(sleep: Sleep, set: (Int, Int) -> Unit) {
    val (control, muted) = Yiu.colors.control to Yiu.colors.muted
    val now by rememberUpdatedState(sleep); val change by rememberUpdatedState(set)
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = "The night on a dial of 24 hours" }.pointerInput(Unit) {
        fun minute(at: Offset) = ((atan2(at.y - size.height / 2f, at.x - size.width / 2f) / (2 * PI) * Sleep.DAY + Sleep.DAY / 4) + Sleep.DAY).mod(Sleep.DAY.toDouble())
        fun gap(a: Double, b: Int) = abs((a - b + Sleep.DAY * 1.5).mod(Sleep.DAY.toDouble()) - Sleep.DAY / 2)
        awaitEachGesture {
            val down = awaitFirstDown()
            val r = (down.position - Offset(size.width / 2f, size.height / 2f)).getDistance() / size.width
            if (r !in .27f..5f) return@awaitEachGesture
            val from = minute(down.position); val first = now
            val part = when { gap(from, first.bed) < 60 -> 0; gap(from, first.up) < 60 -> 1; (from - first.bed).mod(Sleep.DAY.toDouble()) < first.long -> 2; else -> return@awaitEachGesture }
            down.consume()
            drag(down.id) { it.consume()
                val by = ((minute(it.position) - from) / 5).roundToInt() * 5
                val bed = if (part != 1) (first.bed + by).mod(Sleep.DAY) else first.bed; val up = if (part != 0) (first.up + by).mod(Sleep.DAY) else first.up
                if (bed != now.bed || up != now.up) change(bed, up)
            }
        }
    }) {
        val r = size.width * .39f; val line = size.width * .13f
        fun at(minute: Int) = (minute / 1440f * 2 * PI - PI / 2).let { center + Offset(cos(it).toFloat(), sin(it).toFloat()) * r }
        drawCircle(control, r, style = Stroke(line))
        for (i in 0 until 24) if (i % 2 == 0) { val a = i / 24f * 2 * PI; val d = Offset(sin(a).toFloat(), -cos(a).toFloat()); drawLine(muted, center + d * (r - line * .85f), center + d * (r - line * if (i % 6 == 0) 1.15f else .98f), if (i % 6 == 0) 2.dp.toPx() else 1.dp.toPx(), StrokeCap.Round) }
        drawArc(Color(0xFF7A5CC9), sleep.bed / 4f - 90, sleep.long / 4f, false, center - Offset(r, r), Size(r * 2, r * 2), style = Stroke(line, cap = StrokeCap.Round))
        drawCircle(Color.White, line * .36f, at(sleep.bed)); drawCircle(Color(0xFFFFC93E), line * .36f, at(sleep.up))
    }
}

// The world

private var dots: FloatArray? = null
/** Land as dots, from the public world atlas. */
@Composable
private fun land(): FloatArray { val resources = LocalResources.current; return remember { dots ?: resources.openRawResource(R.raw.map).bufferedReader().readText().split(' ', ',').map { it.toFloat() }.toFloatArray().also { dots = it } } }

class PinOnMap(val city: Cities.City, val large: Boolean)

@Composable
fun WorldMap(pins: List<PinOnMap>, night: Instant?) {
    val land = land()
    val (muted, accent) = Yiu.colors.muted.copy(alpha = .55f) to Yiu.colors.accent
    val shade = if (Yiu.colors.dark) Color(0xFF7A5CC9).copy(alpha = .28f) else Night.copy(alpha = .2f)
    Spacer(Modifier.fillMaxWidth().aspectRatio(328f / 142).clip(CardShape).background(Yiu.colors.surface).semantics { contentDescription = "World map" }.drawWithCache {
        val one = size.width / 328f
        val points = List(land.size / 2) { Offset(land[it * 2] * one, (land[it * 2 + 1] + 6) * one) }
        fun y(lat: Double) = ((78 - lat) / 134 * 122 + 9).toFloat() * one
        val dark = if (night == null) null else Path().apply {
            val end = if (Sun.northern(night)) size.height else 0f
            moveTo(0f, end)
            for (i in 0..82) lineTo(i * 4 * one, y(Sun.edge(i * 4 / 328.0 * 360 - 180, night)).coerceIn(0f, size.height))
            lineTo(size.width, end); close()
        }
        onDrawBehind {
            drawPoints(points, PointMode.Points, muted, 2.7f * one, StrokeCap.Round)
            if (dark != null) drawPath(dark, shade)
            for (pin in pins) if (!pin.city.lat.isNaN()) { val at = Offset(((pin.city.lon + 180) / 360 * 328).toFloat() * one, y(pin.city.lat)); val r = (if (pin.large) 5f else 3.4f) * one; drawCircle(Color.White, r + one, at); drawCircle(accent, r, at) }
        }
    })
}

@Composable
fun WorldScreen() {
    val stage = LocalStage.current
    val model = stage.model
    var by by rememberSaveable { mutableIntStateOf(0) }
    var tool by rememberSaveable { mutableStateOf(true) }
    var sheet by remember { mutableStateOf<Cities.City?>(null) }
    val here = rememberNow()
    val now = here.plusMinutes(by.toLong())
    val home = remember(here.zone) { stage.cities.home(here.zone) }
    val cities = remember(model.state.cities, home) { model.state.cities.mapNotNull { stage.cities[it] }.filter { it.key != home.key } }
    val weather = model.state.options.weather
    LaunchedEffect(weather, cities, home) { if (weather == true) stage.outside.refreshWeather() }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = TABS + 40.dp)) {
            item("top") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ScreenTitle("World") { RoundButton(Symbols.Swap, if (tool) "Hide the comparison" else "Compare times") { tool = !tool; by = 0 }; RoundButton(Symbols.Plus, "Add a city") { stage.go("city") } }
                    WorldMap(cities.map { PinOnMap(it, false) } + PinOnMap(home, true), now.toInstant())
                    if (tool) Column(Modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp)) {
                        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Label(if (by == 0) "Now" else "${Say.long(abs(by))} ${if (by > 0) "later" else "earlier"}", Yiu.row, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                            if (by != 0) TextButton("Back to now") { by = 0 }
                        }
                        Slider(by, -720..720, "Compare times", step = 15, said = if (by == 0) "Now" else "${Say.long(abs(by))} ${if (by > 0) "later" else "earlier"}") { by = it }
                    }
                    if (weather == null) YiuCard {
                        Label("Weather for these cities?", Yiu.row, modifier = Modifier.padding(top = 10.dp))
                        Label("Clock asks Open-Meteo, a free service without accounts. It learns the cities in your list, but nothing about you.", Yiu.second, Yiu.colors.muted, Modifier.padding(top = 2.dp, bottom = 6.dp))
                        Row(Modifier.padding(bottom = 6.dp), Arrangement.spacedBy(8.dp)) { PillButton("Show the weather", main = true) { model.options { copy(weather = true) } }; PillButton("No") { model.options { copy(weather = false) } } }
                    }
                    Spacer(Modifier.height(0.dp))
                }
            }
            val all = listOf(home) + cities
            itemsIndexed(all, { _, city -> city.key }) { i, city ->
                val there = now.withZoneSameInstant(ZoneId.of(city.zone))
                val shape = RoundedCornerShape(if (i == 0) 24.dp else 0.dp, if (i == 0) 24.dp else 0.dp, if (i == all.lastIndex) 24.dp else 0.dp, if (i == all.lastIndex) 24.dp else 0.dp)
                Row(
                    Modifier.animateItem().fillMaxWidth().clip(shape).background(Yiu.colors.surface).then(if (i > 0) Modifier.clickable(role = Role.Button, onClickLabel = "More") { sheet = city } else Modifier).padding(horizontal = 16.dp).rowLine(i == all.lastIndex).heightIn(min = 66.dp).padding(vertical = 6.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    val day = if (city.lat.isNaN()) there.hour in 7..18 else Sun.up(city.lat, city.lon, now.toInstant())
                    Box(Modifier.size(12.dp).background(if (day) Color(0xFFFFC93E) else if (Yiu.colors.dark) Color(0xFF8E74D6) else Night, CircleShape).semantics { contentDescription = if (day) "Day" else "Night" })
                    Column(Modifier.weight(1f)) {
                        val shift = there.toLocalDate().compareTo(here.toLocalDate())
                        Label(city.name, Yiu.row)
                        Label(if (i > 0) Say.ahead(city, now) else "You are here" + if (shift > 0) ", tomorrow" else if (shift < 0) ", yesterday" else "", Yiu.second, Yiu.colors.muted)
                    }
                    if (weather == true) model.weather[city.key]?.let { Label(it.degrees, Yiu.text(15, 20), Yiu.colors.muted, Modifier.semantics { contentDescription = "${it.sky.title}, ${it.degrees}" }) }
                    Label(stage.time(there), if (stage.h24) digits(28, 34) else digits(21, 28))
                }
            }
            if (weather == true && model.noWeather && model.weather.isEmpty()) item("missing") { Label("The weather service does not answer right now.", Yiu.second, Yiu.colors.muted, Modifier.fillMaxWidth().padding(12.dp), align = TextAlign.Center) }
            if (cities.isEmpty()) item("hint") { Label("Add the cities of your family and friends with the plus.", Yiu.body, Yiu.colors.muted, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp), align = TextAlign.Center) }
        }
        Sheets(sheet, { sheet = null }) { city ->
            SheetTitle(city.key)
            MenuRow(Symbols.Up, "Move up") { model.shiftCity(city.key, -1); sheet = null }
            MenuRow(Symbols.Expand, "Move down") { model.shiftCity(city.key, 1); sheet = null }
            MenuRow(Symbols.Home, "Put the world on Home") { sheet = null; stage.outside.showOnHome("world") }
            MenuRow(Symbols.Delete, "Remove", true, Yiu.colors.danger) { model.city(city.key); sheet = null }
        }
    }
}

@Composable
fun CityScreen() {
    val stage = LocalStage.current
    val model = stage.model
    var words by rememberSaveable { mutableStateOf("") }
    val found = remember(words) { stage.cities.find(words) }
    val now = remember { model.now() }
    LazyColumn(Modifier.fillMaxSize().imePadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 50.dp)) {
        item("top") {
            Column {
                BackLink("World") { stage.back() }
                Label("Add a city", Yiu.title, modifier = Modifier.padding(start = 6.dp, bottom = 10.dp).semantics { heading() })
                SearchField(words, "City or country", { words = it }, Modifier.semantics { contentDescription = "City or country" })
                Spacer(Modifier.height(10.dp))
                val chosen = model.state.cities
                WorldMap(remember(found, chosen) { found.map { PinOnMap(it, it.key in chosen) }.filter { words.isNotBlank() || it.large } }, null)
                Spacer(Modifier.height(10.dp))
                if (found.isEmpty()) Label("No city with this name.", Yiu.body, Yiu.colors.muted, Modifier.fillMaxWidth().padding(20.dp), align = TextAlign.Center)
            }
        }
        itemsIndexed(found, { _, city -> city.key }) { i, city ->
            val on = city.key in model.state.cities
            val by = (now.withZoneSameInstant(ZoneId.of(city.zone)).offset.totalSeconds - now.offset.totalSeconds) / 60
            val shape = RoundedCornerShape(if (i == 0) 24.dp else 0.dp, if (i == 0) 24.dp else 0.dp, if (i == found.lastIndex) 24.dp else 0.dp, if (i == found.lastIndex) 24.dp else 0.dp)
            Row(Modifier.fillMaxWidth().background(Yiu.colors.surface, shape).padding(horizontal = 16.dp).rowLine(i == found.lastIndex).heightIn(min = 64.dp).padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Label(city.name, Yiu.row); Label("${city.country}, ${if (by == 0) "same time" else "${if (by > 0) "+" else "−"}${Say.long(abs(by))}"}", Yiu.second, Yiu.colors.muted) }
                RoundButton(if (on) Symbols.Check else Symbols.Plus, "${if (on) "Remove" else "Add"} ${city.name}", if (on) Yiu.colors.accent else Yiu.colors.control, if (on) Color.White else Yiu.colors.ink) { model.city(city.key) }
            }
        }
    }
}

// The stopwatch

@Composable
fun StopwatchScreen() {
    val stage = LocalStage.current
    val model = stage.model
    val watch = model.state.watch
    val tick = rememberTick(watch.runs)
    val ms by remember(watch) { derivedStateOf { watch.ms(tick.value.coerceAtLeast(watch.since ?: 0)) } }
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        val big = maxHeight > 640.dp
        Column(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 16.dp)) {
            ScreenTitle("Stopwatch") {
                if (watch.laps.isNotEmpty()) { RoundButton(Symbols.Copy, "Copy the laps") { stage.outside.copy(watch.words()) }; RoundButton(Symbols.Share, "Share the laps") { stage.outside.share(watch.words()) } }
            }
            Box(Modifier.align(Alignment.CenterHorizontally).size(if (big) 236.dp else 172.dp), Alignment.Center) {
                val (ink, muted, accent) = Triple(Yiu.colors.ink, Yiu.colors.muted, Yiu.colors.accent)
                Spacer(Modifier.fillMaxSize().drawWithCache {
                    val one = size.width / 200
                    onDrawBehind { for (i in 0 until 60) rotate(i * 6f) { if (i % 5 == 0) drawLine(ink, Offset(center.x, 6 * one), Offset(center.x, 18 * one), 2.2f * one, StrokeCap.Round) else drawLine(muted, Offset(center.x, 8 * one), Offset(center.x, 14 * one), 1.2f * one, StrokeCap.Round) } }
                })
                Canvas(Modifier.fillMaxSize()) { val one = size.width / 200; rotate(ms % 60_000 * .006f) { drawLine(accent, Offset(center.x, 3 * one), Offset(center.x, 21 * one), 5 * one, StrokeCap.Round) } }
                Column(Modifier.fillMaxWidth(.76f), horizontalAlignment = Alignment.CenterHorizontally) {
                    OneLine(Say.watch(ms), if (big) digits(40, 46) else digits(30, 36), ink)
                    if (watch.laps.isNotEmpty()) OneLine("Lap ${watch.laps.size + 1}  ${Say.watch(ms - watch.laps.sum())}", digits(15, 20, 400), muted)
                }
            }
            Box(Modifier.weight(1f).padding(vertical = 10.dp)) {
                val rows = remember(watch.laps) { watch.rows() }
                val good = if (Yiu.colors.dark) Color(0xFF7FD6A2) else Color(0xFF1C7A48)
                if (rows.isNotEmpty()) LazyColumn(Modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    items(rows, { it.number }) { row ->
                        Row(Modifier.animateItem().fillMaxWidth().rowLine(row.number == 1).heightIn(min = 46.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                            Label("Lap ${row.number}", digits(16, 22, 600), modifier = Modifier.widthIn(min = 54.dp), lines = 1)
                            Label(row.note, digits(14, 19, 600), if (row.note == "Fastest") good else Yiu.colors.danger, Modifier.weight(1f), 1)
                            Label(Say.watch(row.long), digits(16, 22, 600), lines = 1); Label(Say.watch(row.total), digits(16, 22, 400), Yiu.colors.muted, Modifier.widthIn(min = 78.dp), 1, TextAlign.End)
                        }
                    }
                }
            }
            Row(Modifier.padding(bottom = TABS - 12.dp), Arrangement.spacedBy(10.dp)) {
                val any = watch.runs || watch.kept > 0
                Large(if (watch.runs) "Lap" else "Reset", Yiu.colors.control, Yiu.colors.ink, Modifier.weight(1f).alpha(if (any) 1f else .45f)) { if (any) model.watch { if (runs) lap(it) else Watch() } }
                Large(if (watch.runs) "Stop" else if (any) "Go on" else "Start", if (watch.runs) Color(0xFFB3261E) else Yiu.colors.accent, Color.White, Modifier.weight(1.4f)) { model.watch { if (runs) stop(it) else go(it) } }
            }
        }
    }
}

@Composable
private fun Large(text: String, fill: Color, ink: Color, modifier: Modifier, onClick: () -> Unit) = Box(modifier.heightIn(min = 64.dp).tapped(CircleShape, fill, onClick = onClick), Alignment.Center) { Label(text, Yiu.text(19, 24, 600), ink, lines = 1) }

// Timers

private sealed interface TimerSheet { object Type : TimerSheet; object Presets : TimerSheet; class One(val id: Long) : TimerSheet }

@Composable
fun TimerScreen() {
    val stage = LocalStage.current
    val model = stage.model
    val timers = model.state.timers
    var adding by rememberSaveable { mutableStateOf(false) }
    var time by rememberSaveable { mutableIntStateOf(600) }
    var sheet by remember { mutableStateOf<TimerSheet?>(null) }
    fun start(name: String, seconds: Int) { model.start(name, seconds); adding = false; stage.outside.askForMessages() }
    val setting = adding || timers.isEmpty()
    androidx.activity.compose.BackHandler(adding && timers.isNotEmpty()) { adding = false }
    Box(Modifier.fillMaxSize()) {
        if (setting) BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            val big = maxHeight > 640.dp
            Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        ScreenTitle("Timer") {
                            RoundButton(Symbols.Edit, "Type the time") { sheet = TimerSheet.Type }
                            if (timers.isNotEmpty()) PillButton("${timers.size} timer${if (timers.size > 1) "s" else ""}") { adding = false }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = if (big) 20.dp else 0.dp), Arrangement.Center, Alignment.CenterVertically) {
                        val hours = time / 3600; val minutes = time / 60 % 60; val seconds = time % 60
                        Part("Hours", hours, 100) { time += (it - time / 3600) * 3600 }
                        Dots(44)
                        Part("Minutes", minutes, 60) { time += (it - time / 60 % 60) * 60 }
                        Dots(44)
                        Part("Seconds", seconds, 60) { time += it - time % 60 }
                    }
                    Row(Modifier.padding(start = 22.dp, end = 12.dp, top = if (big) 20.dp else 2.dp), verticalAlignment = Alignment.CenterVertically) { Label("Ready to use", Yiu.section, modifier = Modifier.weight(1f).semantics { heading() }); TextButton("Change") { sheet = TimerSheet.Presets } }
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                        for (preset in model.state.presets) Column(Modifier.widthIn(min = 84.dp).tapped(RoundedCornerShape(22.dp), Yiu.colors.surface) { start(preset.name, preset.seconds) }.semantics(true) { }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Label(preset.name, Yiu.row, lines = 1); Label(Say.timer(preset.seconds * 1000L), digits(14, 19, 400), Yiu.colors.muted)
                        }
                    }
                }
                Large("Start", Yiu.colors.accent, Color.White, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = TABS - 12.dp).alpha(if (time > 0) 1f else .45f)) { if (time > 0) start("Timer", time) }
            }
        } else LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = TABS + 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item("top") { ScreenTitle("Timer") { RoundButton(Symbols.Plus, "New timer") { adding = true } } }
            items(timers, { it.id }) { TimerCard(it, Modifier.animateItem()) { sheet = TimerSheet.One(it.id) } }
        }
        Sheets(sheet, { sheet = null }) { now ->
            when (now) {
                TimerSheet.Type -> NumbersSheet("Type the time", listOf(Number("Hours", time / 3600, 99), Number("Minutes", time / 60 % 60, 59), Number("Seconds", time % 60, 59))) { (h, m, s) -> time = h * 3600 + m * 60 + s; sheet = null }
                TimerSheet.Presets -> PresetsSheet(time) { sheet = null }
                is TimerSheet.One -> model.timer(now.id)?.let { timer ->
                    var name by remember { mutableStateOf(timer.name) }
                    SheetTitle(Say.timer(timer.all))
                    NameField("Name", name, Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(CircleShape).background(Yiu.colors.control).padding(horizontal = 18.dp), hint = "Name") { name = it }
                    fun keep() { if (name.isNotBlank()) model.timer(timer.id) { copy(name = name.trim()) } }
                    MenuRow(Symbols.Star, "Keep it under Ready to use", true) { keep(); model.presets(model.state.presets + Preset(name.trim().ifEmpty { "Timer" }, (timer.all / 1000).toInt())) }
                    WideButton("Done", Modifier.padding(top = 10.dp)) { keep(); sheet = null }
                }
            }
        }
    }
}

@Composable
private fun Part(name: String, value: Int, count: Int, change: (Int) -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) { Label(name, digits(14, 19, 400), Yiu.colors.muted, Modifier.clearAndSetSemantics { }); Wheel(name, value, count, 54, 92.dp, change = change) }

@Composable
private fun PresetsSheet(time: Int, close: () -> Unit) {
    val model = LocalStage.current.model
    var name by remember { mutableStateOf("") }
    SheetTitle("Ready to use")
    model.state.presets.forEachIndexed { i, preset ->
        Row(Modifier.fillMaxWidth().rowLine(false).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(preset.name, Yiu.row, modifier = Modifier.weight(1f)); Label(Say.timer(preset.seconds * 1000L), digits(16, 22, 400), Yiu.colors.muted, Modifier.padding(horizontal = 12.dp))
            RoundButton(Symbols.Close, "Delete ${preset.name}", Color.Transparent, Yiu.colors.muted) { model.presets(model.state.presets.filterIndexed { j, _ -> j != i }) }
        }
    }
    if (time > 0) {
        Label("Add ${Say.timer(time * 1000L)}", Yiu.section, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            NameField("Name of the new one", name, Modifier.weight(1f).clip(CircleShape).background(Yiu.colors.control).padding(horizontal = 18.dp), hint = "Name") { name = it }
            RoundButton(Symbols.Plus, "Add it", Yiu.colors.accent, Color.White) { model.presets(model.state.presets + Preset(name.trim().ifEmpty { "Timer" }, time)); name = "" }
        }
    }
    WideButton("Done", Modifier.padding(top = 14.dp), false) { close() }
}

@Composable
private fun TimerCard(timer: Timer, modifier: Modifier, open: () -> Unit) {
    val model = LocalStage.current.model
    val tick = rememberTick(timer.runs)
    val text by remember(timer) { derivedStateOf { if (timer.rung) "Done" else Say.timer(timer.left(tick.value)) } }
    Row(modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(start = 14.dp, end = 8.dp, top = 14.dp, bottom = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        val (track, part) = Yiu.colors.control to Yiu.colors.accentInk
        Box(Modifier.size(60.dp), Alignment.Center) {
            // The ring is only drawn again. Nothing is measured while it runs.
            Canvas(Modifier.fillMaxSize()) {
                val line = Stroke(6.dp.toPx(), cap = StrokeCap.Round); val edge = Offset(4.dp.toPx(), 4.dp.toPx()); val area = Size(size.width - edge.x * 2, size.height - edge.y * 2)
                drawArc(track, 0f, 360f, false, edge, area, style = line); val left = if (timer.rung) 0f else timer.left(tick.value) / timer.all.toFloat(); if (left > 0) drawArc(part, -90f, 360 * left, false, edge, area, style = line)
            }
            val say = if (timer.rung) "Start ${timer.name} again" else if (timer.runs) "Pause ${timer.name}" else "Go on with ${timer.name}"
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { if (timer.rung) model.timer(timer.id) { copy(rest = all, end = null, rung = false).go(it) } else model.flip(timer.id) }.semantics { contentDescription = say }, Alignment.Center) { Symbol(if (timer.runs) Symbols.Pause else Symbols.Play, 22.dp) }
        }
        Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = "Name", onClick = open).padding(start = 4.dp)) { Label(text, digits(32, 36), lines = 1); Label("${timer.name}, of ${Say.timer(timer.all)}", Yiu.second, Yiu.colors.muted, lines = 2) }
        Box(Modifier.heightIn(min = 48.dp).tapped(CircleShape, Yiu.colors.control) { model.more(timer.id) }.semantics { contentDescription = "One more minute for ${timer.name}" }.padding(horizontal = 12.dp), Alignment.Center) { Label("+1 min", digits(14, 19, 600), lines = 1) }
        RoundButton(Symbols.Close, "Delete ${timer.name}", Color.Transparent, Yiu.colors.muted) { model.end(timer.id) }
    }
}

// Settings

@Composable
fun SettingsScreen() {
    val stage = LocalStage.current
    val model = stage.model
    val now = model.state.options
    var countries by remember { mutableStateOf<Unit?>(null) }
    Box(Modifier.fillMaxSize()) {
        Page("Clock", "Settings") {
            Label("Alarms", Yiu.section, modifier = Modifier.padding(start = 6.dp, bottom = 10.dp).semantics { heading() })
            YiuCard {
                SwitchRow("Ring even when the phone is silent", "", now.loud) { on -> model.options { copy(loud = on) } }
                Choices("Stop an alarm with a", "Slide is harder to do half asleep", listOf("Tap" to false, "Slide" to true), now.slide) { model.options { copy(slide = it) } }
                Choices("Tell me before an alarm", "So you can skip it if you are already awake", listOf("Off" to 0, "30 min" to 30, "1 h" to 60, "2 h" to 120), now.early) { model.options { copy(early = it) }; if (it > 0) stage.outside.askForMessages() }
                Choices("Order", if (now.own) "Hold an alarm to move it up or down" else "", listOf("By time" to false, "My own" to true), now.own) { model.options { copy(own = it) } }
                Choices("First day of the week", "", listOf(DayOfWeek.MONDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY).map { Say.name(it) to it }, now.first) { model.options { copy(first = it) } }
                LinkRow("Public holidays", "For alarms that skip them", Holidays.name(now.country).orEmpty(), last = true) { countries = Unit }
            }
            SectionTitle("Timer")
            YiuCard {
                LinkRow("Sound", Sounds.title(now.timer.sound), if (now.timer.buzz == Buzz.Off) "" else "Vibrates") { stage.go("sound timer") }
                SwitchRow("Small timer on top", "Over other apps. Pause or stop it there", now.small && stage.outside.over, true) { on -> if (on && !stage.outside.over) stage.outside.allowOver(); model.options { copy(small = on && stage.outside.over) } }
            }
            SectionTitle("World")
            YiuCard { SwitchRow("Show the weather", "Only asks for the cities in your list", now.weather == true, true) { on -> model.options { copy(weather = on) }; if (on) stage.outside.refreshWeather() } }
            SectionTitle("Time")
            YiuCard {
                SwitchRow("24-hour clock", if (now.h24 == null) "As in the phone settings" else "", stage.h24) { on -> model.options { copy(h24 = if (on == stage.outside.h24) null else on) } }
                LinkRow("Date and time", "In the phone settings", last = true) { stage.outside.dateSettings() }
            }
            Label("Your alarms stay on this phone. They ring after a restart too, before you unlock it.${if (now.weather == true) " The weather comes from Open-Meteo.com." else ""}", Yiu.second, Yiu.colors.muted, Modifier.padding(6.dp, 12.dp))
        }
        Sheets(countries, { countries = null }) {
            SheetTitle("Public holidays")
            for (country in Holidays.countries) PickRow(country.name, country.code == now.country, country == Holidays.countries.last()) { model.options { copy(country = country.code) }; countries = null }
        }
    }
}
