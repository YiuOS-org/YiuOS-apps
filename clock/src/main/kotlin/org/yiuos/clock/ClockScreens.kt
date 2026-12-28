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
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.yiuos.shared.*
import java.time.DayOfWeek
import java.time.ZonedDateTime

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
    var way by rememberSaveable { mutableStateOf(listOf("main")) }; val kept = rememberPlaces(way)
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
                Box(Modifier.fillMaxSize().background(Yiu.colors.background).onlyWhile { way.last() == place }) { kept.SaveableStateProvider(place) {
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
                } }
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
fun Page(from: String, title: String = "", end: @Composable RowScope.() -> Unit = {}, bottom: Dp = 24.dp, content: @Composable ColumnScope.() -> Unit) = LocalStage.current.let { ScrollPage(from, { it.back() }, title, end, bottom, content) }

/** The days of the week as round buttons. */
@Composable
fun Days(days: Set<DayOfWeek>, change: (Set<DayOfWeek>) -> Unit) = Days(days, LocalStage.current.model.state.options.first, change)
