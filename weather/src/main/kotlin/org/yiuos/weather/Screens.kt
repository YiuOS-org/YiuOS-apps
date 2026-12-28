package org.yiuos.weather

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.yiuos.shared.*
import kotlin.math.max
import kotlin.math.min

/** What only the phone can do. */
interface Outside {
    /** It is finding out where the phone is. */
    val looking: Boolean
    /** Android lets this app send notices. */
    val mayTell: Boolean
    fun renew(); fun search(words: String, done: (List<Place>?) -> Unit); fun where(); fun askTell(); fun widget(kind: String)
}
class Stage(val model: WeatherModel, val outside: Outside, val go: (String) -> Unit, val back: () -> Unit, val home: () -> Unit)
val LocalStage = staticCompositionLocalOf<Stage> { error("no stage") }

private val ONTO = Color(0xFF24455A)
private val shade = Brush.verticalGradient(listOf(Color(0x9E0C2430), Color(0xBD0C2430)))
@Composable private fun Kind.color(): Color = Yiu.colors.dark.let { dark -> Color(when (this) { Kind.Sun, Kind.Moon -> if (dark) 0xFFFFC46B else 0xFFB86A00; Kind.Part, Kind.PartNight -> if (dark) 0xFFF0C98A else 0xFF8A6400; Kind.Cloud, Kind.Fog -> if (dark) 0xFFA5A8B4 else 0xFF5D606B; else -> if (dark) 0xFF7CC4F5 else 0xFF1F6FAA }) }
private val Kind.shape get() = symbol

@Composable
fun WeatherScreens(model: WeatherModel, outside: Outside, open: MutableState<String?> = remember { mutableStateOf(null) }) {
    var way by rememberSaveable { mutableStateOf(listOf("main")) }; var forward by remember { mutableStateOf(true) }
    fun back() { if (way.size > 1) { forward = false; way = way.dropLast(1) } }
    fun home() { forward = false; way = listOf("main") }
    val kept = rememberPlaces(way); val stage = remember(model, outside) { Stage(model, outside, { forward = true; way = way - it + it }, ::back, ::home) }
    LaunchedEffect(open.value) { val to = open.value ?: return@LaunchedEffect; open.value = null; if (to == "main") home() else stage.go(to) }
    CompositionLocalProvider(LocalStage provides stage) {
        Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
            BackHandler(way.size > 1) { back() }
            AnimatedContent(way.last(), Modifier.fillMaxSize(), transitionSpec = { Motion.screenIn(forward) togetherWith Motion.screenOut(forward) }, label = "screen") { place ->
                Box(Modifier.fillMaxSize().background(Yiu.colors.background).onlyWhile { way.last() == place }) { kept.SaveableStateProvider(place) { val rest = place.substringAfter(' ', ""); when (place.substringBefore(' ')) {
                    "main" -> if (model.places.isEmpty()) AddScreen(true) else MainScreen()
                    "rain" -> RainScreen(rest.toLongOrNull()); "places" -> PlacesScreen(); "add" -> AddScreen(false); "more" -> MoreScreen(); "settings" -> SettingsScreen(); "widgets" -> WidgetsScreen()
                } } }
            }
            val said = model.said; if (said?.second != null) UndoBar(said.first, { said.second!!(); model.said = null }, 20.dp) { if (model.said === said) { model.said = null; model.tidy() } } else if (said != null) Told(said.first) { if (model.said === said) model.said = null }
        }
    }
}
@Composable private fun BoxScope.Told(text: String, gone: () -> Unit) { LaunchedEffect(text) { delay(3200); gone() }; Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 20.dp).appear().clip(RoundedCornerShape(26.dp)).background(Yiu.colors.ink).padding(horizontal = 20.dp, vertical = 13.dp)) { Label(text, Yiu.button, Yiu.colors.background) } }

// Main
@Composable private fun Ground(scene: Scene, modifier: Modifier = Modifier, over: Brush = shade) = Box(modifier.background(ONTO)) { Image(painterResource(scene.picture), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop); Box(Modifier.fillMaxSize().background(over)) }

@Composable
private fun MainScreen() {
    val stage = LocalStage.current; val model = stage.model; val place = model.shown ?: return; val now = model.clock; val f = model.of(place); var day by rememberSaveable { mutableStateOf<Int?>(null) }
    Page(bottom = 28.dp) {
        item { Spacer(Modifier.height(8.dp)); Hero(place, f, now) }
        if (f == null) item { Column(Modifier.padding(top = 10.dp)) { YiuCard { Label(if (model.failed) "No answer from the weather service" else "Asking the weather service", Yiu.row, modifier = Modifier.padding(top = 14.dp)); Label(if (model.failed) "Is there internet? It can also be that the service is busy." else "One moment.", Yiu.second, Yiu.colors.muted, Modifier.padding(top = 2.dp, bottom = 14.dp)) }
            if (model.failed) { Spacer(Modifier.height(12.dp)); WideButton("Try again") { stage.outside.renew() } } } }
        else {
            item { Spacer(Modifier.height(10.dp)); Hours(f, now) }
            item { Spacer(Modifier.height(10.dp)); Days(f, now) { day = it } }
            item { SectionTitle("Today is good for"); val good = remember(f, now / 60_000, model.options) { Advice.good(f, now, model.say) }; YiuCard { good.forEachIndexed { i, g -> GoodRow(g, i == good.lastIndex) } } }
            item { SectionTitle("More"); Boxes(f, now) }
            item { Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) { Small("Weather data by Open-Meteo.com. ${if (model.failed) "No answer now. This is from ${read(f, now)}." else "Renewed at ${read(f, now)}."}", Modifier.weight(1f)); if (model.busy) Small("One moment") else TextButton("Renew") { stage.outside.renew() } } }
        }
    }
    val days = f?.daysAhead(now).orEmpty(); val at = day?.takeIf { it in days.indices }
    Sheets(at, { day = null }) { i -> if (f != null) DaySheet(f, days, i.coerceAtMost(days.lastIndex), now) { day = it } }
}
@Composable private fun read(f: Forecast, now: Long): String { val say = LocalStage.current.model.say; val time = say.time(f.read / 1000, LocalStage.current.model.home); return if (now - f.read > 20 * 3_600_000L) "$time on ${java.time.Instant.ofEpochMilli(f.read).atZone(f.zone).dayOfWeek.name.lowercase().replaceFirstChar(Char::uppercase)}" else time }

@Composable private fun Hero(place: Place, f: Forecast?, now: Long) {
    val stage = LocalStage.current; val say = stage.model.say; val first = f?.now(now); val high = if (LocalConfiguration.current.screenHeightDp > 700) 286.dp else 262.dp
    Box(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(34.dp))) {
        Ground(Scene.of(first), Modifier.matchParentSize())
        Column(Modifier.fillMaxWidth().heightIn(min = high).padding(start = 20.dp, top = 14.dp, end = 14.dp, bottom = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).heightIn(min = 48.dp).tapped(CircleShape, Color.Transparent) { stage.go("places") }.semantics { contentDescription = "${place.name}. Change the place" }, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Symbol(if (place.here) Symbols.Place else Symbols.Globe, 18.dp, Color.White); Label(place.name, Yiu.text(18, 24, 600), Color.White, Modifier.weight(1f, false), 1); Symbol(Symbols.Expand, 18.dp, Color.White) }
                RoundButton(Symbols.Settings, "Settings", Color(0x2EFFFFFF), Color.White) { stage.go("settings") }
            }
            if (f != null && first != null) {
                val day = f.today(now)
                Row(Modifier.fillMaxWidth().padding(top = 4.dp, end = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Label(say.warm(first.warm), Yiu.text(92, 94, 400, androidx.compose.ui.unit.TextUnit(-5f, androidx.compose.ui.unit.TextUnitType.Sp)).capped(1f), Color.White, lines = 1)
                    Label(listOfNotNull(first.kind.title, "Feels like ${say.warm(first.feels)}", day?.let { "High ${say.warm(max(it.high, first.warm))}, low ${say.warm(min(it.low, first.warm))}" }).joinToString("\n"), Yiu.text(16, 23), Color.White, align = TextAlign.End)
                }
                Spacer(Modifier.weight(1f)); Spacer(Modifier.height(8.dp)); val (main, sub) = remember(f, now / 60_000, stage.model.options) { Advice.main(f, now, say) }
                Label(main, Yiu.text(23, 28, 600), Color.White, Modifier.padding(end = 6.dp).semantics { heading() }); if (sub.isNotEmpty()) Label(sub, Yiu.text(15, 20), Color.White, Modifier.padding(top = 3.dp))
            }
        }
    }
}

@Composable private fun Hours(f: Forecast, now: Long) {
    val stage = LocalStage.current; val say = stage.model.say; val hours = remember(f, now / 3_600_000) { f.ahead(now).take(25) }; val first = f.now(now)
    LazyRow(Modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(vertical = 4.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
        itemsIndexed(hours, { _, h -> h.at }) { i, h ->
            val kind = if (i == 0) first.kind else h.kind; val warm = say.warm(if (i == 0) first.warm else h.warm); val name = if (i == 0) "Now" else say.hour(h.at, f.zone)
            Column(Modifier.widthIn(min = 54.dp).heightIn(min = 116.dp).tapped(RoundedCornerShape(20.dp), Color.Transparent) { stage.go("rain ${h.at}") }.semantics(true) { contentDescription = "$name, ${kind.title}, $warm" + if (h.chance >= 15) ", ${h.chance}%" else "" }.padding(horizontal = 4.dp, vertical = 8.dp), Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Label(name, Yiu.text(14, 18), Yiu.colors.muted, Modifier.clearAndSetSemantics { }, 1); Symbol(kind.shape, 27.dp, kind.color()); Label(warm, digits(17, 22, 700), modifier = Modifier.clearAndSetSemantics { }, lines = 1); Label(if (h.chance >= 15) "${h.chance}%" else " ", digits(13, 18, 600), Kind.Rain.color(), Modifier.clearAndSetSemantics { }, 1)
            }
        }
    }
}

@Composable private fun Days(f: Forecast, now: Long, open: (Int) -> Unit) {
    val say = LocalStage.current.model.say; val days = f.daysAhead(now).take(5); val low = days.minOf { it.low }; val high = days.maxOf { it.high }; val wide = max(1.0, high - low); val control = Yiu.colors.control
    YiuCard { days.forEachIndexed { i, d ->
        val name = say.day(d, now, f.zone)
        Row(Modifier.fillMaxWidth().rowLine(i == days.lastIndex).tapped(RoundedCornerShape(14.dp), Color.Transparent) { open(i) }.semantics(true) { contentDescription = "$name, ${d.kind.title}, ${d.chance}% rain, from ${say.warm(d.low)} to ${say.warm(d.high)}" }.heightIn(min = 54.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Label(name, Yiu.text(16, 22, 600).capped(), modifier = Modifier.weight(1f), lines = 1); if (d.chance >= 10) Label("${d.chance}%", digits(14, 20, 600), Kind.Rain.color(), align = TextAlign.End, lines = 1)
            Symbol(d.kind.shape, 25.dp, d.kind.color()); Label(say.warm(d.low), digits(16, 22), Yiu.colors.muted, Modifier.widthIn(min = 30.dp), 1, TextAlign.End)
            Spacer(Modifier.size(58.dp, 6.dp).drawBehind { drawRoundRect(control, cornerRadius = CornerRadius(size.height)); val a = ((d.low - low) / wide * size.width).toFloat(); val b = ((d.high - low) / wide * size.width).toFloat().coerceAtLeast(a + size.height); drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFF2A7FC0), Color(0xFFE8842C)), a, b), Offset(a, 0f), Size(b - a, size.height), CornerRadius(size.height)) })
            Label(say.warm(d.high), digits(16, 22, 600), modifier = Modifier.widthIn(min = 30.dp), lines = 1)
        }
    } }
}


@Composable private fun GoodRow(g: Good, last: Boolean) = Row(Modifier.fillMaxWidth().rowLine(last).heightIn(min = 60.dp).padding(vertical = 7.dp).semantics(true) { }, Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
    Symbol(g.symbol ?: Symbols.Star); Column(Modifier.weight(1f)) { Label(g.name, Yiu.row); Label(g.why, Yiu.second, Yiu.colors.muted) }
    Box(Modifier.clip(RoundedCornerShape(16.dp)).background(Color(if (g.now) 0xFFD3ECDD else 0xFFF9D9D5)).padding(horizontal = 12.dp, vertical = 6.dp)) { Label(if (g.now) "Good" else "Later", Yiu.text(14, 18, 700), Color(if (g.now) 0xFF0D4F30 else 0xFF8C1D18)) }
}

@Composable private fun Boxes(f: Forecast, now: Long) {
    val say = LocalStage.current.model.say; val n = f.now(now); val day = f.today(now); val air = f.air
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) { InfoBox(Symbols.Wind, "Wind", say.wind(n.wind), "From the ${say.from(n.from)}, gusts of ${say.wind(n.gust)}"); InfoBox(Symbols.Sun, "Sun strength", say.sun(day?.uv ?: .0), say.cream(day?.uv ?: .0)) }
        Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) { InfoBox(Symbols.Leaf, "Air", air?.let { say.air(it.index) } ?: "Unknown", air?.let { say.pollen(it.pollen) }.orEmpty()); InfoBox(Symbols.Up, "Sun", sun(day, f, say), light(day, say)) }
    }
}
private fun sun(day: Day?, f: Forecast, say: Say) = if (day == null || day.set <= day.rise) "No sunrise" else "${say.time(day.rise, f.zone)} to ${say.time(day.set, f.zone)}"
private fun light(day: Day?, say: Say) = if (day == null || day.set <= day.rise) "" else "${say.long(day.set - day.rise)} of light"
@Composable private fun RowScope.InfoBox(symbol: Symbols, name: String, value: String, second: String) { val stage = LocalStage.current
    Column(Modifier.weight(1f).fillMaxHeight().tapped(CardShape, Yiu.colors.surface) { stage.go("more") }.heightIn(min = 112.dp).padding(horizontal = 16.dp, vertical = 15.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) { Symbol(symbol, 18.dp, Yiu.colors.muted); Label(name, Yiu.text(14, 18, 600), Yiu.colors.muted) }
        Label(value, Yiu.text(if (value.length > 11) 19 else 25, 31, 600).capped(), modifier = Modifier.padding(top = 7.dp)); if (second.isNotEmpty()) Label(second, Yiu.second, Yiu.colors.muted)
    }
}

// A day
@Composable private fun ColumnScope.DaySheet(f: Forecast, days: List<Day>, i: Int, now: Long, go: (Int) -> Unit) {
    val say = LocalStage.current.model.say; val d = days[i]
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Symbol(d.kind.shape, 48.dp, d.kind.color()); Column(Modifier.weight(1f)) { Label(say.day(d, now, f.zone), Yiu.text(24, 30, 600), modifier = Modifier.semantics { heading() }); Label(Advice.day(f, d, say), Yiu.body, Yiu.colors.muted) } }
    Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp)) { for ((name, h) in f.parts(d)) Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(Yiu.colors.background).padding(vertical = 13.dp, horizontal = 2.dp).semantics(true) { contentDescription = h.kind.title }, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) { Label(name, Yiu.text(14, 18).capped(), Yiu.colors.muted, lines = 1); Symbol(h.kind.shape, 27.dp, h.kind.color()); Label(say.warm(h.warm), digits(18, 23, 700)) } }
    Fact(Symbols.Umbrella, "Rain", "${d.chance}%, ${say.wet(d.wet)}"); Fact(Symbols.Wind, "Wind", "${say.wind(d.wind)}, ${say.from(d.from)}"); Fact(Symbols.Sun, "Sun strength", say.sun(d.uv)); Fact(Symbols.Up, "Sun", sun(d, f, say), true)
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(10.dp)) { if (i > 0) WideButton(say.day(days[i - 1], now, f.zone), Modifier.weight(1f), false) { go(i - 1) }; if (i < days.lastIndex) WideButton(say.day(days[i + 1], now, f.zone), Modifier.weight(1f)) { go(i + 1) } }
}
@Composable private fun Fact(symbol: Symbols, name: String, value: String, last: Boolean = false) = Row(Modifier.fillMaxWidth().rowLine(last).heightIn(min = 54.dp).semantics(true) { }, Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Symbol(symbol); Label(name, Yiu.row, modifier = Modifier.weight(1f)); Label(value, Yiu.body, Yiu.colors.muted, align = TextAlign.End) }

// Rain
@Composable private fun RainScreen(from: Long?) {
    val stage = LocalStage.current; val model = stage.model; val say = model.say; val now = model.clock; val f = model.shown?.let(model::of); val hours = remember(f, now / 3_600_000) { f?.ahead(now)?.take(25).orEmpty() }
    if (f == null || hours.isEmpty()) { LaunchedEffect(Unit) { stage.home() }; return }
    var at by rememberSaveable { mutableLongStateOf(from ?: hours.first().at) }; val i = hours.indexOfFirst { it.at == at }.coerceAtLeast(0); val h = hours[i]
    // Thirteen hours fit. The chosen one is always among them.
    val start = rememberSaveable { (i - 9).coerceIn(0, max(0, hours.size - 13)) }.coerceAtMost(max(0, hours.size - 13)); val shown = hours.drop(start).take(13); val here = (i - start).coerceIn(shown.indices)
    ScrollPage("Weather", stage.back) {
        Label(say.time(h.at, f.zone), Yiu.title, modifier = Modifier.padding(horizontal = 6.dp).semantics { heading() }); Small(if (h.kind == Kind.Snow && h.falls) "Snow is likely" else if (h.chance >= 70) "Rain is likely" else if (h.chance >= 40) "It may rain" else if (h.chance >= 20) "Probably dry" else "Dry", Modifier.padding(top = 2.dp, bottom = 12.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Yiu.colors.surface).padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 4.dp)) {
            Row(Modifier.fillMaxWidth().height(176.dp), Arrangement.spacedBy(3.dp)) { shown.forEachIndexed { k, one ->
                val color = Color(if (k == here) 0xFFB53E0C else if (one.chance >= 50) 0xFF2A7FC0 else if (Yiu.colors.dark) 0xFF3A5A72 else 0xFFA9CFE9)
                Box(Modifier.weight(1f).fillMaxHeight().tapped(RoundedCornerShape(7.dp), Color.Transparent, Role.Tab) { at = one.at }.semantics { contentDescription = "${say.time(one.at, f.zone)}, ${one.chance}%"; selected = k == here }, Alignment.BottomCenter) { Box(Modifier.fillMaxWidth().height((one.chance * 1.76f).dp.coerceAtLeast(4.dp)).clip(RoundedCornerShape(7.dp)).background(color)) }
            } }
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp).clearAndSetSemantics { }, Arrangement.SpaceBetween) { for (k in listOf(0, 4, 8, 12)) shown.getOrNull(k)?.let { Label(say.time(it.at, f.zone), digits(13, 17, 400), Yiu.colors.muted, lines = 1) } }
            Slider(here, 0..max(1, shown.lastIndex), "Hour", said = say.time(h.at, f.zone)) { at = shown[it.coerceIn(shown.indices)].at }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) { for ((name, value) in listOf("Chance" to "${h.chance}%", "Rain" to say.wet(h.wet), "Degrees" to say.warm(h.warm))) Column(Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(Yiu.colors.surface).padding(horizontal = 14.dp, vertical = 13.dp)) { Label(name, Yiu.second, Yiu.colors.muted); Label(value, digits(20, 27, 700), lines = 1) } }
        YiuCard { TellSwitch("Tell me before it rains", "An hour before, from 8 to 22" + watching(model), model.options.rain, true) { model.change(model.options.copy(rain = it)) } }
    }
}
/** Says which place the notices are about, if that is not the one on the screen. */
private fun watching(model: WeatherModel) = model.watched?.takeIf { it.id != model.shown?.id }?.let { ". Only for ${it.name}" }.orEmpty()
/** On only while Android lets the app tell something. Turning it on asks for that. */
@Composable private fun TellSwitch(title: String, second: String, on: Boolean, last: Boolean = false, change: (Boolean) -> Unit) { val outside = LocalStage.current.outside; SwitchRow(title, second, on && outside.mayTell, last) { if (it && !outside.mayTell) outside.askTell(); change(it) } }

// Places
@Composable private fun PlacesScreen() {
    val stage = LocalStage.current; val model = stage.model; val now = model.clock; val say = model.say
    if (model.places.isEmpty()) { LaunchedEffect(Unit) { stage.home() }; return }
    ScrollPage("Weather", stage.back, "Places", { RoundButton(Symbols.Plus, "Add a place") { stage.go("add") } }, 90.dp) {
        for (p in model.places) key(p.id) { val f = model.of(p); val n = f?.now(now)
            Box(Modifier.fillMaxWidth().padding(bottom = 10.dp).height(IntrinsicSize.Min).clip(RoundedCornerShape(28.dp))) {
                Ground(Scene.of(n), Modifier.matchParentSize(), Brush.verticalGradient(listOf(Color(0x990A1822), Color(0x990A1822))))
                Row(Modifier.fillMaxWidth().heightIn(min = 112.dp).tapped(RoundedCornerShape(28.dp), Color.Transparent) { model.show(p); stage.home() }.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 13.dp)) {
                    Column(Modifier.weight(1f)) { Label(p.name, Yiu.text(20, 25, 600), Color.White, lines = 1); Label(if (p.here) "Where you are, roughly" else if (f != null) say.there(f.zone, model.home, now) else p.where, Yiu.second, Color.White, lines = 1); Spacer(Modifier.height(12.dp)); Label(if (f == null) (if (model.failed) "No answer" else "One moment") else Advice.short(f, now, say), Yiu.text(15, 20, 600), Color.White, Modifier.padding(end = 20.dp)) }
                    if (n != null) Label(say.warm(n.warm), Yiu.text(38, 42).capped(), Color.White, lines = 1)
                }
                if (!p.here) Box(Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 2.dp)) { RoundButton(Symbols.Close, "Take out ${p.name}", Color.Transparent, Color.White) { model.remove(p) } }
            }
        }
    }
}

@Composable private fun AddScreen(first: Boolean) {
    val stage = LocalStage.current; val model = stage.model; val outside = stage.outside; var typed by rememberSaveable { mutableStateOf("") }; var found by remember { mutableStateOf<List<Place>?>(emptyList()) }; var asked by remember { mutableStateOf("") }; val words = typed.trim()
    val here = model.places.find { it.here }; val before = remember { here?.let { it.lat to it.lon } }; LaunchedEffect(here) { if (here != null && !first && before != here.lat to here.lon) stage.home() }
    LaunchedEffect(words) { if (words.length < 2) { found = emptyList(); asked = ""; return@LaunchedEffect }; delay(600); outside.search(words) { found = it; asked = words } }
    @Composable fun inside() {
        SearchField(typed, "City or village", { typed = it.take(60) })
        Spacer(Modifier.height(12.dp)); val list = found
        if (words.length < 2) { if (model.options.where) YiuCard { LinkRow("Where I am", if (outside.looking) "Looking for it. This can take a minute" else "Only roughly, within a few kilometres", symbol = Symbols.Place, last = true) { if (!outside.looking) outside.where() } } }
        else if (list == null) Nothing("No answer. Is there internet?")
        else if (list.isEmpty()) { if (asked == words) Nothing("No place with this name") else Nothing("One moment") }
        else YiuCard { list.forEachIndexed { i, p -> val on = model.places.any { it.id == p.id }
            PickRow(p.name, on, i == list.lastIndex, p.where) { if (on) model.places.find { it.id == p.id }?.let { model.remove(it); model.said = null } else if (model.places.size < 12) { model.add(p); outside.renew() } else model.said = "Twelve places are the most" to null } } }
        Small("The name you type goes to the weather service to find the place. Nothing else goes with it: no account, no number of your phone.", Modifier.padding(vertical = 14.dp))
    }
    if (first) Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        ScreenTitle("Weather") { RoundButton(Symbols.Settings, "Settings") { stage.go("settings") } }; Label("For which place do you want the weather?", Yiu.body, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 14.dp)); inside()
    } else ScrollPage("Places", stage.back, "Add a place") { inside() }
}

// Closer
@Composable private fun Scale(part: Float) { val (ink, surface) = Yiu.colors.ink to Yiu.colors.surface; Canvas(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp).height(18.dp).clearAndSetSemantics { }) { val h = 10.dp.toPx(); drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFF2C7A52), Color(0xFFE0B83A), Color(0xFFD9642C), Color(0xFF8C1D5A))), Offset(0f, (size.height - h) / 2), Size(size.width, h), CornerRadius(h / 2)); val r = size.height / 2; val x = r + (size.width - 2 * r) * part.coerceIn(0f, 1f); drawCircle(ink, r, Offset(x, r)); drawCircle(surface, r - 4.dp.toPx(), Offset(x, r)) } }
@Composable private fun Big(content: @Composable ColumnScope.() -> Unit) { Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(CardShape).background(Yiu.colors.surface).padding(16.dp), content = content) }
@Composable private fun Heads(name: String, value: String, quiet: Boolean = false) = Row(Modifier.fillMaxWidth().semantics(true) { }, Arrangement.SpaceBetween, Alignment.CenterVertically) { Label(name, Yiu.text(18, 24, 700)); Label(value, if (quiet) Yiu.text(15, 20) else Yiu.text(18, 24, 700), if (quiet) Yiu.colors.muted else Yiu.colors.ink) }

@Composable private fun MoreScreen() {
    val stage = LocalStage.current; val model = stage.model; val say = model.say; val now = model.clock; val f = model.shown?.let(model::of); if (f == null) { LaunchedEffect(Unit) { stage.home() }; return }
    val day = f.today(now) ?: return; val n = f.now(now); val today = f.of(day)
    ScrollPage("Weather", stage.back, "Today, closer") {
        f.air?.let { a ->
            Big { Heads("Air", say.air(a.index)); Scale(a.index / 100f); Label("Very small dust ${Math.round(a.dust)}, ozone ${Math.round(a.ozone)}. ${say.sport(a.index)}", Yiu.second, Yiu.colors.muted) }
            val known = a.pollen.filterValues { it != null }; if (known.isNotEmpty()) Big { Heads("Pollen", "Grains in the air", true); Spacer(Modifier.height(6.dp)); for ((name, v) in known) Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).semantics(true) { }, verticalAlignment = Alignment.CenterVertically) { Label(name, Yiu.body, modifier = Modifier.weight(1f)); Label(say.pollen(name, v!!), Yiu.text(16, 22, 600)) } }
        }
        Big { Heads("Sun strength", say.sun(day.uv)); Scale((day.uv / 11).toFloat()); val top = today.maxByOrNull { it.uv }; Label(if (top == null || top.uv < .5) say.cream(day.uv) else "Strongest at ${say.time(top.at, f.zone)}. ${say.cream(day.uv)}", Yiu.second, Yiu.colors.muted) }
        Big { Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) { val line = Yiu.colors.line
            Box(Modifier.size(96.dp).drawBehind { drawCircle(line, 42.dp.toPx(), style = Stroke(3.dp.toPx())) }.semantics { contentDescription = "Wind from the ${say.from(n.from)}" }, Alignment.Center) { val tap = Yiu.colors.accentInk; Canvas(Modifier.size(96.dp).rotate(n.from + 180f)) { val u = size.width / 96; val p = Path().apply { moveTo(48 * u, 74 * u); lineTo(48 * u, 26 * u); moveTo(36 * u, 38 * u); lineTo(48 * u, 26 * u); lineTo(60 * u, 38 * u) }; drawPath(p, tap, style = Stroke(5 * u, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)) } }
            Column(Modifier.weight(1f)) { Label(say.wind(n.wind), Yiu.text(26, 32, 700)); val gust = f.ahead(now).filter { f.date(it.at * 1000) == day.date }.maxByOrNull { it.gust }; Label("From the ${say.from(n.from)}" + (gust?.let { "\nGusts of ${say.wind(it.gust)} at ${say.time(it.at, f.zone)}" } ?: ""), Yiu.text(15, 21), Yiu.colors.muted) } } }
        Big { SunWay(if (day.set <= day.rise) null else ((now / 1000f.toDouble() - day.rise) / (day.set - day.rise)).toFloat())
            if (day.set <= day.rise) Label("No sunrise today", Yiu.text(15, 20, 600)) else Row(Modifier.fillMaxWidth().padding(top = 4.dp).semantics(true) { }, Arrangement.SpaceBetween) { Label(say.time(day.rise, f.zone), digits(15, 20, 600)); Label(light(day, say), Yiu.text(15, 20, 500), Yiu.colors.muted); Label(say.time(day.set, f.zone), digits(15, 20, 600)) } }
        Small("Air and pollen by Copernicus (CAMS), weather by many national services, all through Open-Meteo.com.", Modifier.padding(vertical = 6.dp))
    }
}
/** The way of the sun over the sky. [part] is how far it is, below 0 before sunrise and above 1 after sunset. */
@Composable private fun SunWay(part: Float?) { val line = Yiu.colors.muted.copy(alpha = .5f); val tap = Yiu.colors.accentInk; val said = when { part == null -> "The sun does not rise"; part < 0 -> "Before sunrise"; part > 1 -> "After sunset"; else -> "The sun is ${(part * 100).toInt()} percent of the way" }
    Canvas(Modifier.fillMaxWidth().aspectRatio(296f / 104).semantics { contentDescription = said }) { val u = size.width / 296; val all = Path().apply { moveTo(14 * u, 92 * u); cubicTo(70 * u, -14 * u, 226 * u, -14 * u, 282 * u, 92 * u) }
        drawPath(all, line, style = Stroke(4 * u, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(.1f, 10 * u))))
        if (part != null) { val way = PathMeasure().apply { setPath(all, false) }; val far = way.length * part.coerceIn(0f, 1f); if (part > 0) { val gone = Path(); way.getSegment(0f, far, gone); drawPath(gone, tap, style = Stroke(4 * u, cap = StrokeCap.Round)) }; if (part in 0f..1f) drawCircle(Color(0xFFE8842C), 10 * u, way.getPosition(far)) } } }

// Settings
@Composable private fun SettingsScreen() {
    val stage = LocalStage.current; val model = stage.model; val o = model.options; fun set(new: Options) = model.change(new)
    ScrollPage("Weather", stage.back, "Settings") {
        SectionTitle("Numbers"); YiuCard { Choices("Degrees", "", listOf("°C" to false, "°F" to true), o.fahrenheit) { set(o.copy(fahrenheit = it)) }; Choices("Wind", "", listOf("km/h", "m/s", "Beaufort").map { it to it }, o.wind) { set(o.copy(wind = it)) }; Choices("Rain", "", listOf("mm" to false, "inches" to true), o.inches, true) { set(o.copy(inches = it)) } }
        SectionTitle("Tell me" + (model.watched?.let { ", for ${it.name}" } ?: "")); YiuCard { TellSwitch("Before it rains", "An hour before, from 8 to 22", o.rain) { set(o.copy(rain = it)) }; TellSwitch("In the morning", "One line at ${model.say.time(java.time.LocalDate.now().atTime(7, 30).atZone(model.home).toEpochSecond(), model.home)}: what to take with you", o.morning) { set(o.copy(morning = it)) }; TellSwitch("Strong wind, heat or frost", "Worked out from the forecast, not an official warning", o.strong, true) { set(o.copy(strong = it)) } }
        SectionTitle("Home screen"); YiuCard { LinkRow("Widgets", "Four kinds, also one that only says if you need an umbrella", symbol = Symbols.Widget, last = true) { stage.go("widgets") } }
        SectionTitle("Privacy"); YiuCard { Choices("Where I am", "Roughly is within a few kilometres, and only while Weather is open", listOf("Roughly" to true, "Never" to false), o.where) { set(o.copy(where = it)); if (it && model.places.none { p -> p.here }) stage.outside.where() }; Choices("Renew", if (o.renew == 0) "Notices and widgets then use the last forecast" else "", listOf("Each hour" to 1, "3 hours" to 3, "When I open" to 0), o.renew, true) { set(o.copy(renew = it)) } }
        Small("Weather sends only a place, rounded to a few kilometres. The service, Open-Meteo.com, needs no account and no key. Like every service on the internet it sees your network address, and it says it deletes its records after 90 days.", Modifier.padding(vertical = 16.dp))
    }
}

// Widgets
@Composable private fun WidgetsScreen() {
    val stage = LocalStage.current; val model = stage.model; val place = model.watched; val f = place?.let(model::of); val now = model.clock; val say = model.say
    ScrollPage("Settings", stage.back, "Widgets") {
        if (f == null || place == null) { Nothing("Choose a place first"); return@ScrollPage }
        val n = f.now(now); val scene = Scene.of(n); val face = remember(f, now / 60_000, model.options) { Face.of(f, now, say) }
        @Composable fun One(kind: String, modifier: Modifier, high: Dp, content: @Composable BoxScope.() -> Unit) = Box(modifier.height(high).clip(RoundedCornerShape(30.dp)).tapped(RoundedCornerShape(30.dp), ONTO) { stage.outside.widget(kind) }.clearAndSetSemantics { contentDescription = "Put it on Home, $kind"; role = Role.Button; onClick { stage.outside.widget(kind); true } }) { Ground(scene, Modifier.matchParentSize(), Brush.verticalGradient(listOf(Color(0xAD0C2430), Color(0xAD0C2430)))); Box(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp), content = content) }
        Small("Tap one to put it on Home. They are for ${place.name}.", Modifier.padding(bottom = 14.dp))
        One("Hours", Modifier.fillMaxWidth(), 150.dp) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Column { Label(place.name, Yiu.text(15, 20, 600).capped(1f), Color.White, Modifier.widthIn(max = 110.dp), 1); Label(face.warm, Yiu.text(46, 52).capped(1f), Color.White) }
                Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) { for (h in face.hours) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) { Label(h.name, Yiu.text(14, 18).capped(1f), Color.White); Symbol(h.kind.symbol, 24.dp, Color.White); Label(h.warm, Yiu.text(14, 18, 700).capped(1f), Color.White) } } }
            Label(face.line, Yiu.text(16, 20, 600).capped(1f), Color.White, Modifier.align(Alignment.BottomStart), 1)
        }
        Row(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(14.dp)) {
            One("Degrees", Modifier.weight(1f), 153.dp) { Column { Label(place.name, Yiu.text(15, 20, 600).capped(1f), Color.White, lines = 1); Label(face.warm, Yiu.text(46, 54).capped(1f), Color.White) }; Label(face.short, Yiu.text(14, 18, 600).capped(1f), Color.White, Modifier.align(Alignment.BottomStart), 2) }
            One("Umbrella", Modifier.weight(1f), 153.dp) { Column { Symbol(Symbols.Umbrella, 36.dp, Color.White); Label(face.take, Yiu.text(26, 31, 600).capped(1f), Color.White, Modifier.padding(top = 10.dp)); Label(face.time, Yiu.text(14, 18).capped(1f), Color.White, Modifier.padding(top = 3.dp)) } }
        }
        One("Strip", Modifier.fillMaxWidth(), 72.dp) { Row(Modifier.fillMaxSize(), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Symbol(face.kind.symbol, 34.dp, Color.White); Label(face.strip, Yiu.text(16, 20, 600).capped(1f), Color.White, Modifier.weight(1f), 1); Label(face.warm, Yiu.text(25, 30, 700).capped(1f), Color.White) } }
    }
}
