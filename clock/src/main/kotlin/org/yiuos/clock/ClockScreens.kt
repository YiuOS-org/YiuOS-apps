package org.yiuos.clock

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.yiuos.shared.*
import java.time.DayOfWeek
import java.time.ZonedDateTime
import kotlin.math.absoluteValue

/** What the screens need from Android. */
interface Outside {
    val h24: Boolean
    /** Clock may keep the phone quiet. */ val quiet: Boolean
    /** Clock can turn the screen grey on this phone. */ val canGrey: Boolean
    /** Clock may show something over other apps. */ val over: Boolean
    fun allowQuiet()
    fun allowOver()
    fun askForMessages()
    /** Lets the person hear a sound. Null is silence. */ fun play(tone: Tone?)
    fun buzz(buzz: Buzz)
    fun pickSound(done: (String) -> Unit)
    fun pickPhoto(done: () -> Unit)
    fun copy(text: String)
    fun share(text: String)
    /** "clock", "world", "timer", "alarm 3" or "group 2". */ fun showOnHome(what: String)
    fun dateSettings()
    fun refreshWeather()
    fun say(text: String)
    /** Tells if this phone cannot speak. */ fun checkVoice() {}
}

object Sounds {
    val all = listOf("light" to "Morning light", "bells" to "Bells", "birds" to "Birds", "waves" to "Aegean waves", "classic" to "Classic")
    fun title(sound: String) = all.find { it.first == sound }?.second ?: sound.removePrefix("own ")
}

class Stage(val model: ClockModel, val cities: Cities, val outside: Outside, val go: (String) -> Unit, val back: () -> Unit) {
    val h24 get() = model.state.options.h24 ?: outside.h24
    fun time(at: ZonedDateTime) = Say.time(at, h24)
    fun time(minutes: Int) = Say.time(minutes / 60, minutes % 60, h24)
}
val LocalStage = staticCompositionLocalOf<Stage> { error("no stage") }

private val DraftSaver = Saver<Alarm?, String>({ if (it == null) "" else State(listOf(it)).save() }, { State.load(it)?.alarms?.firstOrNull() })

/** [asked] is what to open from outside: a part of the app, "new", "sleep" or "alarm 3". */
@Composable
fun ClockScreens(model: ClockModel, cities: Cities, outside: Outside, asked: MutableState<String?> = remember { mutableStateOf(null) }) {
    var way by rememberSaveable { mutableStateOf(listOf("main")) }
    var tab by rememberSaveable { mutableStateOf("Alarms") }
    var draft by rememberSaveable(stateSaver = DraftSaver) { mutableStateOf<Alarm?>(null) }
    var forward by remember { mutableStateOf(true) }
    fun start(place: String): String {
        // "edit 3" changes an alarm, "edit 0" is a new one and "edit in 2" a new one in a group.
        if (place.startsWith("edit")) draft = place.substringAfter("edit ").let { what ->
            if (what.startsWith("in ")) fresh(model).copy(group = what.drop(3).toLongOrNull()) else what.toLongOrNull()?.takeIf { it > 0 }?.let(model::find) ?: fresh(model)
        }
        return place
    }
    fun back() { if (way.size > 1) { forward = false; way = way.dropLast(1) } }
    val stage = remember(model, cities, outside) { Stage(model, cities, outside, { forward = true; way = way + start(it) }, ::back) }
    LaunchedEffect(asked.value) {
        val ask = asked.value ?: return@LaunchedEffect
        asked.value = null
        forward = true
        when (ask) {
            "Alarms", "World", "Stopwatch", "Timer" -> { tab = ask; way = listOf("main") }
            "new" -> way = listOf("main", start("edit 0"))
            "sleep" -> way = listOf("main", "sleep")
            else -> if (ask.startsWith("alarm ") && ask.drop(6).toLongOrNull()?.let(model::find) != null) way = listOf("main", if (ask == "alarm 0") "sleep" else start("edit ${ask.drop(6)}"))
        }
    }
    CompositionLocalProvider(LocalStage provides stage) {
        Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
            BackHandler(way.size > 1) { back() }
            AnimatedContent(way.last(), Modifier.fillMaxSize(), transitionSpec = { Motion.screenIn(forward) togetherWith Motion.screenOut(forward) using null }, label = "screen") { place ->
                Box(Modifier.fillMaxSize().background(Yiu.colors.background).onlyWhile { way.last() == place }) {
                    when {
                        place == "main" -> MainScreen(tab) { tab = it }
                        place.startsWith("edit") -> draft?.let { alarm -> EditScreen(alarm) { draft = it } }
                        place == "sound alarm" -> draft?.let { alarm -> SoundScreen("Alarm", alarm.tone, { draft = draft?.copy(tone = it) }, alarm) { draft = it } }
                        place == "sound sleep" -> SoundScreen("Sleep", model.state.sleep.tone, { new -> model.sleep { copy(tone = new) } })
                        place == "sound timer" -> SoundScreen("Settings", model.state.options.timer, { new -> model.options { copy(timer = new) } })
                        place == "sleep" -> SleepScreen()
                        place == "city" -> CityScreen()
                        place == "settings" -> SettingsScreen()
                        place.startsWith("group ") -> GroupScreen(place.drop(6).toLong())
                    }
                }
            }
        }
    }
}

private fun fresh(model: ClockModel) = Alarm(0, 7, 0)

@Composable
private fun MainScreen(tab: String, choose: (String) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf<List<Long>?>(null) }
    val covered = remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalCovered provides covered) { Box(Modifier.fillMaxSize()) {
        AnimatedContent(tab, Modifier.fillMaxSize(), transitionSpec = { Motion.tabIn togetherWith Motion.tabOut using null }, label = "part") { part ->
            Box(Modifier.fillMaxSize().onlyWhile { tab == part }) {
                when (part) { "World" -> WorldScreen(); "Stopwatch" -> StopwatchScreen(); "Timer" -> TimerScreen(); else -> AlarmsScreen(chosen) { chosen = it } }
            }
        }
        AnimatedVisibility(chosen == null && !covered.value, Modifier.align(Alignment.BottomCenter), enter = fadeIn(tween(Motion.QUICK)), exit = fadeOut(tween(90))) { FloatingTabs(listOf(Tab("Alarms", Symbols.Alarm), Tab("World", Symbols.Globe), Tab("Stopwatch", Symbols.Stopwatch), Tab("Timer", Symbols.Sand)), tab) { choose(it) } }
    } }
}

// Parts that several screens use

/** Numbers that do not jump when they change. They grow only a little with the text size of the phone, because they are large already. */
@Composable
fun digits(size: Int, line: Int, weight: Int = 500): TextStyle = Yiu.text(size, line, weight, if (size > 26) (size * -.026f).sp else 0.sp).copy(fontFeatureSettings = "tnum").capped()

/** Text on one line that gets smaller when there is no room. */
@Composable
fun OneLine(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) = BasicText(
    text, modifier, style.copy(color = color, textAlign = TextAlign.Center), maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(12.sp, style.fontSize, 1.sp),
)

/** The time, new at every minute. */
@Composable
fun rememberNow(): ZonedDateTime {
    val model = LocalStage.current.model
    var now by remember { mutableStateOf(model.now()) }
    LaunchedEffect(Unit) { while (true) { now = model.now(); delay(60_050L - now.toInstant().toEpochMilli() % 60_000) } }
    return now
}

/** The counter of the phone, new at every picture while [on]. */
@Composable
fun rememberTick(on: Boolean): androidx.compose.runtime.State<Long> {
    val model = LocalStage.current.model
    val tick = remember { mutableLongStateOf(model.tick()) }
    LaunchedEffect(on) { tick.longValue = model.tick(); while (on) withInfiniteAnimationFrameMillis { tick.longValue = model.tick() } }
    return tick
}

/** A page that scrolls, with the way back above its title. */
@Composable
fun Page(from: String, title: String = "", end: @Composable RowScope.() -> Unit = {}, bottom: Dp = 24.dp, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = bottom).navigationBarsPadding(),
) {
    val stage = LocalStage.current
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { BackLink(from) { stage.back() }; if (title.isEmpty()) Row(content = end) }
    if (title.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(start = 6.dp, bottom = 10.dp).heightIn(min = 52.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Label(title, Yiu.title, modifier = Modifier.weight(1f).semantics { heading() }); end()
    }
    content()
}

@Composable
fun TextButton(text: String, color: Color = Yiu.colors.accentInk, symbol: Symbols? = null, onClick: () -> Unit) = Row(
    Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
) { if (symbol != null) Symbol(symbol, 20.dp, color); Label(text, Yiu.button, color) }

/** The days of the week as round buttons. */
@Composable
fun Days(days: Set<DayOfWeek>, change: (Set<DayOfWeek>) -> Unit) {
    val first = LocalStage.current.model.state.options.first
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        for (i in 0..6L) {
            val day = first.plus(i)
            val on = day in days
            Box(
                Modifier.size(44.dp).tapped(CircleShape, if (on) Yiu.colors.accent else Yiu.colors.control, Role.Checkbox) { change(if (on) days - day else days + day) }
                    .clearAndSetSemantics { contentDescription = Say.name(day); role = Role.Checkbox; toggleableState = androidx.compose.ui.state.ToggleableState(on); onClick { change(if (on) days - day else days + day); true } },
                Alignment.Center,
            ) { Label(Say.name(day).take(1), digits(15, 20, 600), if (on) Color.White else Yiu.colors.ink) }
        }
    }
}

/** A number that is turned with a finger. A tap above or below moves it by one. */
@Composable
fun Wheel(name: String, value: Int, count: Int, size: Int, wide: Dp, text: (Int) -> String = { "%02d".format(it) }, change: (Int) -> Unit) {
    val far = 200 * count
    val pager = rememberPagerState(far + value) { far * 2 }
    val scope = rememberCoroutineScope()
    val touch = LocalHapticFeedback.current
    val latest by rememberUpdatedState(change)
    val shown by rememberUpdatedState(value)
    var jumps by remember { mutableStateOf(false) }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { page -> val new = page.mod(count); if (new != shown && pager.isScrollInProgress && !jumps) { touch.performHapticFeedback(HapticFeedbackType.SegmentTick); latest(new) } } }
    // The number was changed somewhere else, for example by typing.
    LaunchedEffect(value) { if (!pager.isScrollInProgress && pager.currentPage.mod(count) != value) try { jumps = true; pager.scrollToPage(pager.currentPage - pager.currentPage.mod(count) + value); withFrameNanos { } } finally { jumps = false } }
    val middle = (size * 1.08f).dp
    val side = 44.dp
    VerticalPager(
        pager, Modifier.size(wide, middle + side * 2).clearAndSetSemantics {
            contentDescription = name; stateDescription = text(value)
            progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), 0f..count - 1f, count - 2)
            setProgress { latest(it.toInt().coerceIn(0, count - 1)); true }
        },
        contentPadding = PaddingValues(vertical = side), pageSize = PageSize.Fixed(middle), snapPosition = SnapPosition.Center,
        flingBehavior = PagerDefaults.flingBehavior(pager, PagerSnapDistance.atMost(count / 2)), beyondViewportPageCount = 1,
    ) { page ->
        Box(
            Modifier.fillMaxSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { scope.launch { pager.animateScrollToPage(page) } }.graphicsLayer {
                // Only the picture of the number gets smaller, so nothing is measured again.
                val away = (page - pager.currentPage - pager.currentPageOffsetFraction)
                val part = away.absoluteValue.coerceAtMost(1f)
                val small = 1 - part * .56f
                scaleX = small; scaleY = small; alpha = 1 - part * .38f
                translationY = -away.coerceIn(-1f, 1f) * (middle - side).toPx() / 2
            }, Alignment.Center,
        ) { Label(text(page.mod(count)), digits(size, size, 500), lines = 1) }
    }
}

/** The two dots between the wheels. */
@Composable
fun Dots(size: Int) = Label(":", digits(size, size), modifier = Modifier.clearAndSetSemantics { })

class Number(val name: String, val value: Int, val most: Int)

/** Types a time with the keyboard. */
@Composable
fun NumbersSheet(title: String, numbers: List<Number>, done: (List<Int>) -> Unit) {
    val typed = remember { numbers.map { mutableStateOf(TextFieldValue("%02d".format(it.value), TextRange(0, 2))) } }
    val focus = remember { numbers.map { FocusRequester() } }
    fun finish() = done(numbers.mapIndexed { i, number -> (typed[i].value.text.toIntOrNull() ?: 0).coerceAtMost(number.most) })
    // The field changes after its new number is in place. Any sooner, the old field writes its old number back.
    var at by remember { mutableIntStateOf(0) }
    LaunchedEffect(at) { focus[at].requestFocus() }
    SheetTitle(title)
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(10.dp)) {
        numbers.forEachIndexed { i, number ->
            Column(Modifier.weight(1f)) {
                Label(number.name, Yiu.second, Yiu.colors.muted, Modifier.padding(start = 6.dp, bottom = 4.dp).clearAndSetSemantics { })
                BasicTextField(
                    typed[i].value, { new ->
                        val text = new.text.filter(Char::isDigit).takeLast(2)
                        val longer = text.length > typed[i].value.text.length || typed[i].value.selection.length > 0
                        typed[i].value = new.copy(text = text, selection = TextRange(text.length))
                        // After two numbers the next field is ready.
                        if (longer && text.length == 2 && i < numbers.lastIndex) { typed[i + 1].value = typed[i + 1].value.let { it.copy(selection = TextRange(0, it.text.length)) }; at = i + 1 }
                    },
                    Modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.control).padding(vertical = 14.dp).focusRequester(focus[i]).semantics { contentDescription = number.name },
                    textStyle = digits(34, 40).copy(color = Yiu.colors.ink, textAlign = TextAlign.Center), singleLine = true, cursorBrush = SolidColor(Yiu.colors.accentInk),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = if (i < numbers.lastIndex) ImeAction.Next else ImeAction.Done), keyboardActions = KeyboardActions(onDone = { finish() }),
                )
            }
        }
    }
    WideButton("Done", Modifier.padding(top = 8.dp)) { finish() }
}

/** A field for a name in a sheet or a card. */
@Composable
fun NameField(name: String, value: String, modifier: Modifier = Modifier, style: TextStyle = Yiu.text(17, 22), hint: String = "", align: TextAlign = TextAlign.Start, change: (String) -> Unit) = BasicTextField(
    value, { change(it.take(60)) }, modifier.semantics { contentDescription = name }, textStyle = style.copy(color = Yiu.colors.ink, textAlign = align), singleLine = true, cursorBrush = SolidColor(Yiu.colors.accentInk),
    keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
    decorationBox = { field -> Box(Modifier.heightIn(min = 48.dp), if (align == TextAlign.End) Alignment.CenterEnd else Alignment.CenterStart) { if (value.isEmpty()) Label(hint, style, Yiu.colors.muted, Modifier.clearAndSetSemantics { }, 1); field() } },
)

/** One choice in a sheet. */
@Composable
fun PickRow(text: String, on: Boolean, last: Boolean = false, second: String = "", onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().rowLine(last).clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = on }.heightIn(min = 54.dp).padding(vertical = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) { Label(text, Yiu.row, if (on) Yiu.colors.accentInk else Yiu.colors.ink); if (second.isNotEmpty()) Label(second, Yiu.second, Yiu.colors.muted) }
    if (on) Symbol(Symbols.Check, color = Yiu.colors.accentInk)
}

/** Tells what was done, and takes it back. */
@Composable
fun BoxScope.UndoBar(text: String?, undo: () -> Unit, gone: () -> Unit) {
    if (text != null) LaunchedEffect(text) { delay(6000); gone() }
    AnimatedVisibility(text != null, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = TABS), enter = fadeIn(tween(Motion.QUICK)), exit = fadeOut(tween(Motion.QUICK))) {
        val shown = remember { text.orEmpty() }
        Row(Modifier.clip(CircleShape).background(Yiu.colors.ink).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(shown, Yiu.button, Yiu.colors.background, Modifier.weight(1f, false)); TextButton("Undo", if (Yiu.colors.dark) Color(0xFFB53E0C) else Color(0xFFFF9A66), onClick = undo)
        }
    }
}
