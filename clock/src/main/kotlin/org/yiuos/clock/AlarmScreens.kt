package org.yiuos.clock

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.yiuos.shared.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private sealed interface Sheet {
    class Hold(val id: Long) : Sheet
    /** Where the alarms go. */ class Move(val ids: Set<Long>) : Sheet
}

@Composable
fun AlarmsScreen(chosen: List<Long>?, choose: (List<Long>?) -> Unit) {
    val stage = LocalStage.current
    val model = stage.model
    val now = rememberNow()
    var folded by rememberSaveable { mutableStateOf(listOf<Long>()) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var gone by remember { mutableStateOf<List<Alarm>>(emptyList()) }
    fun delete(ids: Set<Long>) { gone = model.state.alarms.filter { it.id in ids }; model.delete(ids) }
    fun flip(id: Long) = choose(chosen.orEmpty().let { if (id in it) it - id else it + id }.ifEmpty { null })
    androidx.activity.compose.BackHandler(chosen != null) { choose(null) }
    val next = remember(model.state, now) { model.next() }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = TABS + 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item("top") {
                Column {
                    if (chosen == null) ScreenTitle("Alarms") {
                        RoundButton(Symbols.Plus, "New alarm") { stage.go("edit 0") }
                        RoundButton(Symbols.Settings, "Settings") { stage.go("settings") }
                    } else ScreenTitle("${chosen.size} chosen") { RoundButton(Symbols.Close, "Choose no more") { choose(null) } }
                    Label(
                        when {
                            next != null && next.kind == Kind.Snooze -> "Rings again at ${stage.time(next.at)}"
                            next != null -> "Next at ${stage.time(next.at)}, in ${Say.until(next.at, now)}"
                            model.state.alarms.isEmpty() -> "No alarms yet. Set your first one with the plus."
                            else -> "All alarms are off"
                        }, Yiu.body, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 2.dp),
                    )
                }
            }
            if (chosen == null) item("sleep") {
                val sleep = model.state.sleep
                Row(Modifier.fillMaxWidth().tapped(CardShape, Yiu.colors.surface) { stage.go("sleep") }.padding(start = 12.dp, end = 16.dp, top = 11.dp, bottom = 11.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).background(Night, CircleShape), Alignment.Center) { Symbol(Symbols.Moon, 22.dp, Color.White) }
                    Column(Modifier.weight(1f)) {
                        Label("Sleep", Yiu.row)
                        Label(if (sleep.alarm.on) "${stage.time(sleep.bed)} to ${stage.time(sleep.up)}, ${Say.days(sleep.alarm, now)}" else "Off. Plan when you go to bed and get up", Yiu.second, Yiu.colors.muted)
                    }
                    Symbol(Symbols.Forward, 18.dp, Yiu.colors.muted)
                }
            }
            items(model.state.groups, { "group ${it.id}" }) { group ->
                val list = model.sorted(group.id)
                val open = group.id !in folded
                val turn = animateFloatAsState(if (open) 180f else 0f, Motion.soft(), label = "fold")
                YiuCardPlain(Modifier.animateItem()) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).combinedClickable(role = Role.Button, onLongClickLabel = "Change this group", onLongClick = { stage.go("group ${group.id}") }) { folded = if (open) folded + group.id else folded - group.id }
                                .semantics { contentDescription = "${if (open) "Hide" else "Show"} the alarms in ${group.name}" }.heightIn(min = 66.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) { Label(group.name.ifBlank { "Group" }, Yiu.row); Label("${list.count { it.on }} of ${list.size} on", Yiu.second, Yiu.colors.muted) }
                            Symbol(Symbols.Expand, 20.dp, Yiu.colors.muted, Modifier.graphicsLayer { rotationZ = turn.value })
                        }
                        if (chosen == null) Switch(list.any { it.on }, "All alarms in ${group.name}") { model.switch(group.id) }
                    }
                    if (open) {
                        for (alarm in list) AlarmRow(alarm, now, chosen, { flip(alarm.id) }) { sheet = Sheet.Hold(alarm.id) }
                        if (chosen == null) Box(Modifier.topLine()) { TextButton("Change this group") { stage.go("group ${group.id}") } }
                    }
                }
            }
            val rest = model.sorted(null)
            if (rest.isNotEmpty()) item("rest") { YiuCardPlain { rest.forEachIndexed { i, alarm -> AlarmRow(alarm, now, chosen, { flip(alarm.id) }, i == 0) { sheet = Sheet.Hold(alarm.id) } } } }
        }
        if (chosen != null) Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to Yiu.colors.background.copy(alpha = 0f), .4f to Yiu.colors.background)).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 30.dp, bottom = 14.dp), Arrangement.spacedBy(8.dp),
        ) {
            val ids = chosen.toSet()
            for ((name, act) in listOf<Pair<String, () -> Unit>>("On" to { model.set(ids, true); choose(null) }, "Off" to { model.set(ids, false); choose(null) }, "Group" to { sheet = Sheet.Move(ids) }, "Delete" to { delete(ids); choose(null) }))
                Box(Modifier.weight(1f).heightIn(min = 54.dp).tapped(CircleShape, Yiu.colors.control, onClick = act), Alignment.Center) { Label(name, Yiu.button, if (name == "Delete") Yiu.colors.danger else Yiu.colors.ink, lines = 1) }
        }
        UndoBar(if (gone.isEmpty()) null else if (gone.size == 1) "Alarm deleted" else "${gone.size} alarms deleted", { model.bring(gone); gone = emptyList() }) { gone = emptyList() }
        Sheets(sheet, { sheet = null }) { now ->
            when (now) {
                is Sheet.Hold -> HoldSheet(now.id, { sheet = null }, { choose(listOf(now.id)) }, { sheet = Sheet.Move(setOf(now.id)) }) { delete(setOf(now.id)) }
                is Sheet.Move -> {
                    SheetTitle("Move to a group")
                    fun to(group: Long?) { sheet = null; model.move(now.ids, group); choose(null) }
                    val here = now.ids.mapNotNull { model.find(it)?.group }.distinct().singleOrNull()
                    for (group in model.state.groups) PickRow(group.name.ifBlank { "Group" }, group.id == here) { to(group.id) }
                    if (model.state.groups.isNotEmpty()) PickRow("No group", now.ids.all { model.find(it)?.group == null }) { to(null) }
                    MenuRow(Symbols.Plus, "New group", true) { val new = model.group("New group"); to(new); stage.go("group $new") }
                }
            }
        }
    }
}

internal val Night = Color(0xFF46386F)

@Composable
internal fun Modifier.topLine(): Modifier = Modifier.fillMaxWidth().rowLine(true).let { this then it }

/** A card whose rows draw their own lines. */
@Composable
internal fun YiuCardPlain(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(horizontal = 16.dp), content = content)

@Composable
private fun AlarmRow(alarm: Alarm, now: ZonedDateTime, chosen: List<Long>?, flip: () -> Unit, first: Boolean = false, hold: () -> Unit) {
    val stage = LocalStage.current
    val time = Say.time(alarm.hour, alarm.minute, stage.h24)
    val snooze = stage.model.snoozed(alarm.id)
    if (!first) Spacer(Modifier.fillMaxWidth().height(1.dp).background(Yiu.colors.line))
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        val ink = if (alarm.on) Yiu.colors.ink else Yiu.colors.muted
        Column(
            Modifier.weight(1f).combinedClickable(role = Role.Button, onLongClick = { if (chosen == null) hold() }, onLongClickLabel = "More") { if (chosen != null) flip() else stage.go("edit ${alarm.id}") }.heightIn(min = 74.dp).padding(vertical = 6.dp),
            Arrangement.Center,
        ) {
            Label(time, digits(32, 36), ink)
            val days = when {
                snooze != null -> "Rings again at " + stage.time(java.time.Instant.ofEpochMilli(snooze.at).atZone(now.zone))
                alarm.on && alarm.skip != null -> "not on ${Say.day(alarm.skip)}"
                else -> Say.days(alarm, now)
            }
            Label(if (alarm.name.isBlank()) days.replaceFirstChar { it.uppercase() } else "${alarm.name}, $days", Yiu.second, Yiu.colors.muted, lines = 2)
        }
        if (chosen != null) TickBox(alarm.id in chosen) else Switch(alarm.on, "$time ${alarm.name}".trim()) { on -> stage.model.set(alarm.id, on); if (on) stage.outside.askForMessages() }
    }
}

@Composable
private fun HoldSheet(id: Long, close: () -> Unit, several: () -> Unit, move: () -> Unit, delete: () -> Unit) {
    val stage = LocalStage.current
    val model = stage.model
    val alarm = remember(id) { model.find(id) } ?: return
    val now = remember { model.now() }
    Label(listOf(alarm.name, Say.days(alarm, now)).filter { it.isNotBlank() }.joinToString(", "), Yiu.body, Yiu.colors.muted)
    Label(Say.time(alarm.hour, alarm.minute, stage.h24), digits(34, 40), modifier = Modifier.padding(bottom = 8.dp).semantics { heading() })
    if (model.snoozed(id) != null) MenuRow(Symbols.Close, "Do not ring again") { model.unsnooze(id); close() }
    if (alarm.on) {
        if (alarm.skip != null) MenuRow(Symbols.Undo, "Do not skip ${Say.day(alarm.skip)}") { model.skip(id); close() }
        else model.ringsAt(alarm)?.let { next ->
            Row(Modifier.fillMaxWidth().rowLine(false).clickable(role = Role.Button) { model.skip(id); close() }.heightIn(min = 58.dp).padding(vertical = 6.dp), Arrangement.spacedBy(15.dp), Alignment.CenterVertically) {
                Symbol(Symbols.Forward); Column { Label("Skip the next one", Yiu.row); Label(Say.day(next.toLocalDate()), Yiu.second, Yiu.colors.muted) }
            }
        }
    }
    MenuRow(Symbols.Edit, "Change") { close(); stage.go("edit $id") }
    MenuRow(Symbols.Copy, "Make a copy") { model.copy(id); close() }
    MenuRow(Symbols.List, "Move to a group") { move() }
    if (model.state.options.own) { MenuRow(Symbols.Up, "Move up") { model.shift(id, -1); close() }; MenuRow(Symbols.Expand, "Move down") { model.shift(id, 1); close() } }
    MenuRow(Symbols.Home, "Put on Home") { close(); stage.outside.showOnHome("alarm $id") }
    MenuRow(Symbols.Check, "Choose several") { close(); several() }
    MenuRow(Symbols.Delete, "Delete", true, Yiu.colors.danger) { close(); delete() }
}

@Composable
fun GroupScreen(id: Long) {
    val stage = LocalStage.current
    val model = stage.model
    val group = model.state.groups.find { it.id == id }
    val now = remember { model.now() }
    // It keeps its place while alarms go in and out.
    val all = remember { model.state.alarms.sortedWith(compareBy({ it.group != id }, { it.hour }, { it.minute })).map { it.id } }
    Page("Alarms", end = { TextButton("Delete", Yiu.colors.danger) { stage.back(); model.ungroup(id) } }) {
        val count = model.state.alarms.count { it.group == id }
        NameField("Name of the group", group?.name.orEmpty(), Modifier.fillMaxWidth().padding(horizontal = 6.dp), Yiu.title, "Name") { model.rename(id, it) }
        Label("$count alarm${if (count == 1) "" else "s"}, one switch for all", Yiu.body, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 12.dp))
        YiuCard { MenuRow(Symbols.Plus, "New alarm in this group") { stage.go("edit in $id") }; MenuRow(Symbols.Home, "Put on Home", true) { stage.outside.showOnHome("group $id") } }
        val alarms = (all + model.state.alarms.map { it.id }).distinct().mapNotNull(model::find)
        if (alarms.isNotEmpty()) {
            SectionTitle("Alarms you have")
            YiuCard {
                alarms.forEachIndexed { i, alarm ->
                    val on = alarm.group == id
                    Row(Modifier.fillMaxWidth().rowLine(i == alarms.lastIndex).toggleable(on, role = Role.Checkbox) { model.move(setOf(alarm.id), if (on) null else id) }.heightIn(min = 58.dp).padding(vertical = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        TickBox(on); Label(Say.time(alarm.hour, alarm.minute, stage.h24), digits(21, 26)); Label(alarm.name.ifBlank { Say.days(alarm, now) }, Yiu.body, Yiu.colors.muted, Modifier.weight(1f), 2)
                    }
                }
            }
            Label("Deleting the group keeps its alarms.", Yiu.second, Yiu.colors.muted, Modifier.padding(6.dp, 12.dp))
        }
    }
}

// A new or changed alarm

private enum class Ask { Time, Dates, Picture }

private val shortDay = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)

@Composable
fun EditScreen(alarm: Alarm, change: (Alarm) -> Unit) {
    val stage = LocalStage.current
    val model = stage.model
    val now = rememberNow()
    var ask by remember { mutableStateOf<Ask?>(null) }
    val latest by rememberUpdatedState(alarm)
    Box(Modifier.fillMaxSize()) {
        Page("Alarms", end = { RoundButton(Symbols.Edit, "Type the time") { ask = Ask.Time } }, bottom = 110.dp) {
            Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                Wheel("Hour", alarm.hour, 24, 60, 110.dp, { if (stage.h24) "%02d".format(it) else "${if (it % 12 == 0) 12 else it % 12}" }) { change(latest.copy(hour = it)) }
                Dots(50)
                Wheel("Minute", alarm.minute, 60, 60, 110.dp) { change(latest.copy(minute = it)) }
            }
            if (!stage.h24) Box(Modifier.align(Alignment.CenterHorizontally).width(170.dp).padding(top = 4.dp)) { Segments(listOf("am", "pm"), alarm.hour / 12) { change(latest.copy(hour = latest.hour % 12 + it * 12)) } }
            val rings = remember(alarm, now) { alarm.fresh(now).next(now, model.state.options.country) }
            Label(
                when {
                    alarm.dates.isNotEmpty() -> Say.days(alarm, now)
                    alarm.days.isEmpty() -> "Rings once"
                    alarm.days.size == 7 -> "Every day"
                    alarm.days == DayOfWeek.entries.take(5).toSet() -> "Every weekday"
                    alarm.days == DayOfWeek.entries.drop(5).toSet() -> "Every weekend"
                    else -> "Every ${Say.days(alarm, now)}"
                } + if (rings == null) ", but that is over" else ", in ${Say.until(rings, now)}", Yiu.body, Yiu.colors.muted,
                Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, align = TextAlign.Center,
            )
            Column(Modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 14.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) { Label("Days", Yiu.row, modifier = Modifier.weight(1f)); TextButton("Pick dates", symbol = Symbols.Calendar) { ask = Ask.Dates } }
                Spacer(Modifier.height(4.dp))
                Days(alarm.days) { change(latest.copy(days = it, dates = emptySet())) }
            }
            Spacer(Modifier.height(10.dp))
            YiuCard {
                Row(Modifier.fillMaxWidth().rowLine(false).heightIn(min = 58.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Label("Name", Yiu.row); NameField("Name", alarm.name, Modifier.weight(1f), hint = "Alarm", align = TextAlign.End) { change(latest.copy(name = it)) } }
                LinkRow("Sound", Sounds.title(alarm.tone.sound) + if (alarm.tone.louder) ", gets louder" else "") { stage.go("sound alarm") }
                LinkRow("Snooze", when { !alarm.snooze -> "Off"; alarm.times == 0 -> "${alarm.every} minutes, until you stop it"; else -> "${alarm.every} minutes, ${alarm.times} times" }) { stage.go("sound alarm") }
                LinkRow("Vibration", alarm.tone.buzz.title) { stage.go("sound alarm") }
                LinkRow("Picture", alarm.scene.title + if (model.state.options.weather == true && alarm.scene in listOf(Scene.Dunes, Scene.Sea)) ", changes with the weather" else "", last = true) { ask = Ask.Picture }
            }
            Spacer(Modifier.height(10.dp))
            YiuCard {
                SwitchRow("Say the time and name", "In English, after the sound starts", alarm.say) { change(latest.copy(say = it)); if (it) stage.outside.checkVoice() }
                if (alarm.days.isNotEmpty()) {
                    val country = model.state.options.country
                    val days = remember(country, now) { (0..1).flatMap { Holidays.of(country, now.year + it).keys }.filter { it > now.toLocalDate() }.take(2) }
                    SwitchRow("Skip public holidays", if (days.isEmpty()) "Choose your country in the settings" else "${Holidays.name(country)}. Next: ${days.joinToString(", ") { it.format(shortDay) }}", alarm.skipHolidays, true) { change(latest.copy(skipHolidays = it)) }
                } else SwitchRow("Delete it after it rings", "", alarm.delete, true) { change(latest.copy(delete = it)) }
            }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to Yiu.colors.background.copy(alpha = 0f), .34f to Yiu.colors.background)).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 26.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp),
        ) {
            WideButton("Cancel", Modifier.weight(1f), false) { stage.back() }
            WideButton("Save", Modifier.weight(1.5f)) {
                val id = model.keep(alarm.copy(on = true))
                stage.outside.askForMessages()
                model.find(id)?.let(model::ringsAt)?.let { stage.outside.say("Rings in ${Say.until(it, model.now())}") }
                stage.back()
            }
        }
        Sheets(ask, { ask = null }) { now ->
            when (now) {
                Ask.Time -> NumbersSheet("Type the time", listOf(Number("Hours", alarm.hour, 23), Number("Minutes", alarm.minute, 59))) { (hour, minute) -> change(latest.copy(hour = hour, minute = minute)); ask = null }
                Ask.Dates -> DatesSheet(alarm.dates) { change(latest.copy(dates = it, days = if (it.isEmpty()) latest.days else emptySet())); ask = null }
                Ask.Picture -> {
                    SheetTitle("Picture")
                    for (scene in Scene.entries) PickRow(scene.title, scene == alarm.scene, scene == Scene.entries.last()) { ask = null; if (scene == Scene.Own) stage.outside.pickPhoto { change(latest.copy(scene = scene)) } else change(latest.copy(scene = scene)) }
                }
            }
        }
    }
}

@Composable
private fun DatesSheet(first: Set<LocalDate>, done: (Set<LocalDate>) -> Unit) {
    val model = LocalStage.current.model
    val today = remember { model.now().toLocalDate() }
    var days by remember { mutableStateOf(first.filter { it >= today }.toSet()) }
    var month by remember { mutableStateOf(YearMonth.from(days.minOrNull() ?: today)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label(month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)), Yiu.heading, modifier = Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite })
        RoundButton(Symbols.Back, "Month before") { if (month > YearMonth.from(today)) month = month.minusMonths(1) }; Spacer(Modifier.width(8.dp)); RoundButton(Symbols.Forward, "Next month") { month = month.plusMonths(1) }
    }
    val start = model.state.options.first
    Row(Modifier.padding(top = 10.dp)) { for (i in 0..6L) Label(Say.name(start.plus(i)).take(1), Yiu.second, Yiu.colors.muted, Modifier.weight(1f), align = TextAlign.Center) }
    val empty = (month.atDay(1).dayOfWeek.value - start.value).mod(7)
    // Always six rows, so the sheet does not jump.
    for (week in 0..5) Row(Modifier.height(46.dp)) {
        for (i in 0..6) {
            val number = week * 7 + i - empty + 1
            val day = if (number in 1..month.lengthOfMonth()) month.atDay(number) else null
            Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) {
                if (day != null) {
                    val on = day in days
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(if (on) Yiu.colors.accent else Color.Transparent).toggleable(on, day >= today, Role.Checkbox) { days = if (on) days - day else days + day }.semantics { contentDescription = Say.day(day) }, Alignment.Center,
                    ) { Label("$number", digits(16, 20, if (day == today) 700 else 500), if (on) Color.White else if (day < today) Yiu.colors.muted.copy(alpha = .5f) else if (day == today) Yiu.colors.accentInk else Yiu.colors.ink) }
                }
            }
        }
    }
    WideButton("Done", Modifier.padding(top = 10.dp)) { done(days) }
}

// Sound

/** For an alarm, Sleep and timers. Only an alarm has [alarm], for the snooze. */
@Composable
fun SoundScreen(from: String, tone: Tone, change: (Tone) -> Unit, alarm: Alarm? = null, snooze: (Alarm) -> Unit = {}) {
    val stage = LocalStage.current
    val latest by rememberUpdatedState(tone)
    var playing by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { if (playing != null) stage.outside.play(null) } }
    fun play(new: Tone) { change(new); playing = new.sound; stage.outside.play(new) }
    Page(from, if (alarm != null) "Sound and snooze" else "Sound") {
        YiuCard {
            Row(Modifier.fillMaxWidth().rowLine(false).heightIn(min = 58.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                Symbol(Symbols.Volume); Slider(tone.volume, 10..100, "Volume", Modifier.weight(1f), 5, "${tone.volume}%") { play(latest.copy(volume = it)) }
                Label("${tone.volume}%", digits(16, 22, 400), Yiu.colors.muted, Modifier.width(52.dp), 1, TextAlign.End)
            }
            SwitchRow("Get louder slowly", "Over the first 30 seconds", tone.louder, true) { change(latest.copy(louder = it)) }
        }
        SectionTitle("Sound")
        YiuCard {
            val own = tone.sound.startsWith("own ")
            for ((sound, name) in Sounds.all) SoundRow(name, sound == tone.sound, sound == playing) { if (playing == sound) { playing = null; stage.outside.play(null) } else play(latest.copy(sound = sound)) }
            if (own) SoundRow(Sounds.title(tone.sound), true, playing == tone.sound) { if (playing != null) { playing = null; stage.outside.play(null) } else play(latest) }
            LinkRow("Your own sound", "A song or recording on this phone", last = true) { stage.outside.pickSound { play(latest.copy(sound = it)) } }
        }
        SectionTitle("Vibration")
        YiuCard { Choices("Pattern", "", Buzz.entries.map { it.title to it }, tone.buzz, true) { change(latest.copy(buzz = it)); stage.outside.buzz(it) } }
        if (alarm != null) {
            val now by rememberUpdatedState(alarm)
            SectionTitle("Snooze")
            YiuCard {
                SwitchRow("Snooze", "", alarm.snooze, !alarm.snooze) { snooze(now.copy(snooze = it)) }
                if (alarm.snooze) {
                    Choices("Ring again after", "", listOf("5 min" to 5, "10 min" to 10, "15 min" to 15, "30 min" to 30), alarm.every) { snooze(now.copy(every = it)) }
                    Choices("How many times", "", listOf("3" to 3, "5" to 5, "Until I stop it" to 0), alarm.times, true) { snooze(now.copy(times = it)) }
                }
            }
        }
    }
}

@Composable
private fun SoundRow(name: String, on: Boolean, playing: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().rowLine(false).clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = on }.heightIn(min = 54.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Label(name, Yiu.row, if (on) Yiu.colors.accentInk else Yiu.colors.ink, Modifier.weight(1f), 1)
    if (playing) Label("Playing", Yiu.second, Yiu.colors.muted)
    if (on) Symbol(Symbols.Check, color = Yiu.colors.accentInk)
}
private var androidx.compose.ui.semantics.SemanticsPropertyReceiver.selected by androidx.compose.ui.semantics.SemanticsProperties.Selected

/** What an alarm widget can show. */
@Composable
fun WidgetChoiceScreen(model: ClockModel, h24: Boolean, choose: (String) -> Unit) = Column(
    Modifier.fillMaxSize().background(Yiu.colors.background).verticalScroll(rememberScrollState()).safeDrawingPadding().padding(16.dp),
) {
    Label("What should it show?", Yiu.title, modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 14.dp).semantics { heading() })
    YiuCard {
        val now = remember { model.now() }
        val groups = model.state.groups; val alarms = model.state.alarms.sortedWith(compareBy({ it.hour }, { it.minute }))
        LinkRow("The next alarm", "Always the one that rings first", last = groups.isEmpty() && alarms.isEmpty()) { choose("next") }
        groups.forEachIndexed { i, group -> LinkRow(group.name.ifBlank { "Group" }, "All its alarms, with one switch", last = alarms.isEmpty() && i == groups.lastIndex) { choose("group ${group.id}") } }
        alarms.forEachIndexed { i, alarm -> LinkRow(Say.time(alarm.hour, alarm.minute, h24), listOf(alarm.name, Say.days(alarm, now)).filter { it.isNotBlank() }.joinToString(", "), last = i == alarms.lastIndex) { choose("alarm ${alarm.id}") } }
    }
}
