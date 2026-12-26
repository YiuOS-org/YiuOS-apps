package org.yiuos.clock

import android.util.AtomicFile
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZonedDateTime

class Shelf(private val folder: File) {
    private val file = AtomicFile(File(folder, "clock.json"))

    /** A damaged file is put aside instead of being written over. */
    @Synchronized fun load(): State {
        val text = try { String(file.readFully()) } catch (_: IOException) { return State() }
        return State.load(text) ?: State().also { file.baseFile.copyTo(File(file.baseFile.path + ".damaged-${System.currentTimeMillis()}"), overwrite = true) }
    }

    @Synchronized fun save(state: State): Boolean {
        val out = try { file.startWrite() } catch (_: IOException) { return false }
        return try { out.write(state.save().toByteArray()); file.finishWrite(out); true } catch (_: IOException) { file.failWrite(out); false }
    }

    /** A sound or photo that the person chose. */
    fun own(name: String) = File(folder, name)
}

enum class Kind { Ring, Snooze, Early, Bed, Light, Night, Timer }

class Task(val kind: Kind, val at: ZonedDateTime, val alarm: Long)

/** What happened when the phone woke for Clock. */
class Woke(val rings: List<Alarm>, val missed: List<Alarm>, val timers: List<Timer>)

/** An alarm that rings now. [snoozes] is how often it can still be snoozed, -1 is without an end. */
class Ring(val alarms: List<Long>, val name: String, val snoozes: Int, val since: Long)

/** Everything Clock knows and does. Used from the main thread. [tick] is the counter of the phone, [boot] the number of its starts. */
class ClockModel(
    val shelf: Shelf, private val scope: CoroutineScope, private val io: CoroutineDispatcher,
    val now: () -> ZonedDateTime, val tick: () -> Long, private val boot: () -> Int, private val changed: () -> Unit,
) {
    var state by mutableStateOf(start())
        private set
    var ring by mutableStateOf<Ring?>(null)
        private set
    var weather by mutableStateOf<Map<String, Weather>>(emptyMap())
    /** The last question for the weather had no answer. */
    var noWeather by mutableStateOf(false)
    private var dirty = false
    private var saving = false

    private fun start(): State {
        val kept = shelf.load()
        val gap = millis() - tick()
        var new = if (kept.handled == 0L) kept.copy(handled = millis()) else kept
        // After a restart the counter of the phone begins again.
        if (kept.boot != boot()) {
            val by = kept.gap - gap
            new = new.copy(timers = new.timers.map { it.copy(end = it.end?.plus(by)) }, watch = new.watch.copy(since = new.watch.since?.plus(by)))
        }
        return new.copy(boot = boot(), gap = gap)
    }

    private fun millis() = now().toInstant().toEpochMilli()
    private fun at(time: Long): ZonedDateTime = Instant.ofEpochMilli(time).atZone(now().zone)

    private fun put(new: State) {
        if (new == state) return
        state = new.copy(boot = boot(), gap = millis() - tick())
        dirty = true
        if (!saving) { saving = true; scope.launch { try { flush() } finally { saving = false } } }
        changed()
    }
    suspend fun flush() { while (dirty) { dirty = false; val now = state; withContext(io) { shelf.save(now) } } }

    fun options(change: Options.() -> Options) = put(state.copy(options = state.options.change()))
    fun sleep(change: Sleep.() -> Sleep) {
        val new = state.sleep.change()
        val other = new.on != state.sleep.on || new.up != state.sleep.up || new.days != state.sleep.days
        put(state.copy(sleep = if (other) new.copy(from = millis(), skip = null) else new))
    }

    // Alarms

    fun find(id: Long) = if (id == Alarm.SLEEP) state.sleep.alarm else state.alarms.find { it.id == id }
    private fun fresh(ids: Iterable<Long>) = (ids.maxOrNull() ?: 0) + 1
    private fun edit(ids: Set<Long>, change: (Alarm) -> Alarm) = state.copy(alarms = state.alarms.map { if (it.id in ids) change(it) else it })

    /** The alarms in a group, or those in none, in the order of the list. */
    fun sorted(group: Long?): List<Alarm> = state.alarms.filter { it.group == group }.let { if (state.options.own) it else it.sortedWith(compareBy({ it.hour }, { it.minute })) }

    /** Saves a new or changed alarm and turns it on, unless it is off on purpose. */
    fun keep(alarm: Alarm): Long {
        val id = if (alarm.id == 0L) fresh(state.alarms.map { it.id }) else alarm.id
        val new = (if (alarm.on) alarm.fresh(now()) else alarm).copy(id = id)
        drop(setOf(id))
        put(if (find(id) == null) state.copy(alarms = state.alarms + new) else edit(setOf(id)) { new })
        return id
    }

    fun set(id: Long, on: Boolean) {
        if (id == Alarm.SLEEP) return sleep { copy(on = on) }
        drop(setOf(id))
        val group = find(id)?.group
        val new = edit(setOf(id)) { if (on) it.fresh(now()) else it.copy(on = false, skip = null) }
        put(new.copy(groups = new.groups.map { if (it.id == group) it.copy(back = emptySet()) else it }))
    }
    fun set(ids: Set<Long>, on: Boolean) = ids.forEach { set(it, on) }

    /** Leaves out the next time, or takes that back. */
    fun skip(id: Long) {
        val alarm = find(id) ?: return
        val day = if (alarm.skip != null) null else ringsAt(alarm)?.toLocalDate() ?: return
        if (id == Alarm.SLEEP) return put(state.copy(sleep = state.sleep.copy(skip = day)))
        val new = alarm.copy(skip = day)
        if (new.next(now(), state.options.country) == null) set(id, false) else put(edit(setOf(id)) { new })
    }

    fun delete(ids: Set<Long>) { drop(ids); put(state.copy(alarms = state.alarms.filter { it.id !in ids })) }
    /** Takes a deletion back. */
    fun bring(alarms: List<Alarm>) = put(state.copy(alarms = state.alarms + alarms.filter { old -> find(old.id) == null }.map { old -> if (state.groups.any { it.id == old.group }) old else old.copy(group = null) }))
    fun copy(id: Long): Long? {
        val alarm = find(id) ?: return null
        val new = alarm.copy(id = fresh(state.alarms.map { it.id }))
        put(state.copy(alarms = state.alarms.flatMap { if (it.id == id) listOf(it, new) else listOf(it) }))
        return new.id
    }

    /** One place up or down in the person's own order. */
    fun shift(id: Long, by: Int) {
        val alarm = find(id) ?: return
        val list = sorted(alarm.group)
        val other = list.getOrNull(list.indexOf(alarm) + by) ?: return
        put(state.copy(alarms = state.alarms.map { when (it.id) { id -> other; other.id -> alarm; else -> it } }))
    }

    fun group(name: String): Long { val id = fresh(state.groups.map { it.id }); put(state.copy(groups = state.groups + Group(id, name))); return id }
    fun rename(group: Long, name: String) = put(state.copy(groups = state.groups.map { if (it.id == group) it.copy(name = name) else it }))
    fun move(ids: Set<Long>, group: Long?) = put(edit(ids) { it.copy(group = group) })
    /** The alarms stay. */
    fun ungroup(group: Long) = put(state.copy(groups = state.groups.filter { it.id != group }, alarms = state.alarms.map { if (it.group == group) it.copy(group = null) else it }))
    /** Turns a group off, or on again as it was. */
    fun switch(group: Long) {
        val all = state.alarms.filter { it.group == group }
        val on = all.filter { it.on }.map { it.id }.toSet()
        drop(all.map { it.id }.toSet())
        val back = state.groups.find { it.id == group }?.back.orEmpty().intersect(all.map { it.id }.toSet())
        val new = if (on.isNotEmpty()) edit(on) { it.copy(on = false, skip = null) } else edit(back.ifEmpty { all.map { it.id }.toSet() }) { it.fresh(now()) }
        put(new.copy(groups = new.groups.map { if (it.id == group) it.copy(back = on) else it }))
    }

    // What comes next

    /** A clock that goes back by a few seconds does not make alarms ring twice. */
    private fun handled() = if (state.handled - millis() > LATE) millis() else state.handled
    private fun active() = state.alarms.filter { it.on } + listOfNotNull(state.sleep.alarm.takeIf { it.on })
    /** When it rings by its days. An alarm whose time has come but was not handled yet gives a moment in the past. */
    fun ringsAt(alarm: Alarm): ZonedDateTime? = if (!alarm.on) null else alarm.next(at(maxOf(handled(), alarm.from.coerceAtMost(maxOf(millis(), handled())))), state.options.country)
    fun snoozed(id: Long) = state.snoozes.find { it.alarm == id && ring?.alarms?.contains(id) != true }

    /** The next time that something rings. */
    fun next(): Task? = (active().mapNotNull { alarm -> ringsAt(alarm)?.let { Task(Kind.Ring, it, alarm.id) } } +
        state.snoozes.filter { ring?.alarms?.contains(it.alarm) != true }.map { Task(Kind.Snooze, at(it.at), it.alarm) }).minByOrNull { it.at.toInstant() }

    fun asleep() = state.sleep.night(now(), state.options.country)?.let { !now().isBefore(it.first) } == true

    /** Everything besides ringing that comes after [after]. */
    fun tasks(after: ZonedDateTime = now()): List<Task> = buildList {
        val tick = tick()
        for (timer in state.timers) if (timer.runs) add(Task(Kind.Timer, now().plusNanos(timer.left(tick) * 1_000_000), timer.id))
        if (state.options.early > 0) for (alarm in active()) ringsAt(alarm)?.let { add(Task(Kind.Early, it.minusMinutes(state.options.early.toLong()), alarm.id)) }
        state.sleep.night(after, state.options.country)?.let { (bed, up) ->
            if (state.sleep.remind) add(Task(Kind.Bed, bed.minusMinutes(30), Alarm.SLEEP))
            if (state.sleep.light) add(Task(Kind.Light, up.minusMinutes(10), Alarm.SLEEP))
            add(Task(Kind.Night, bed, Alarm.SLEEP)); add(Task(Kind.Night, up, Alarm.SLEEP))
        }
    }.filter { it.at.isAfter(after) || it.kind == Kind.Timer }.sortedBy { it.at.toInstant() }

    // Ringing

    /** Looks at what is due. Alarms that are long over are told, but do not ring. */
    fun wake(): Woke {
        val now = millis()
        val due = active().mapNotNull { alarm -> ringsAt(alarm)?.toInstant()?.toEpochMilli()?.takeIf { it <= now }?.let { Snooze(alarm.id, it, 0) } }
        val again = state.snoozes.filter { it.at <= now && ring?.alarms?.contains(it.alarm) != true && due.none { d -> d.alarm == it.alarm } }
        val (late, ripe) = (due + again).filter { find(it.alarm) != null }.partition { it.at < now - LATE }
        val over = state.timers.filter { it.over(tick()) && !it.rung }
        put(state.copy(
            handled = maxOf(now, handled()), timers = state.timers.map { if (it in over) it.copy(rung = true) else it },
            // What rings stays here until it is stopped, so it rings again if the phone goes off in between.
            snoozes = state.snoozes.filter { kept -> (due + again).none { it.alarm == kept.alarm } } + ripe,
        ))
        val rings = ripe.mapNotNull { find(it.alarm) }
        if (rings.isNotEmpty()) ringing(rings.map { it.id } + ring?.alarms.orEmpty().filter { id -> rings.none { it.id == id } })
        // An alarm for one day whose time was jumped over, for example on a trip, never comes any more.
        val lost = active().filter { alarm -> ringsAt(alarm) == null && state.snoozes.none { it.alarm == alarm.id } && ring?.alarms?.contains(alarm.id) != true }
        val missed = (late.mapNotNull { find(it.alarm) } + lost).distinctBy { it.id }
        finish(missed.map { it.id }.toSet())
        return Woke(rings, missed, over)
    }

    private fun left(alarm: Alarm) = when { !alarm.snooze -> 0; alarm.times == 0 -> -1; else -> (alarm.times - (state.snoozes.find { it.alarm == alarm.id }?.used ?: 0)).coerceAtLeast(0) }
    private fun ringing(ids: List<Long>) {
        val alarms = ids.mapNotNull(::find)
        ring = if (alarms.isEmpty()) null else Ring(ids, alarms.map { it.name }.filter { it.isNotBlank() }.distinct().joinToString(" and "), left(alarms[0]), millis())
    }

    /** What happens to alarms after they rang. */
    private fun finish(ids: Set<Long>) {
        if (ids.isEmpty()) return
        val today = now().toLocalDate()
        val alarms = state.alarms.mapNotNull { alarm ->
            if (alarm.id !in ids) return@mapNotNull alarm
            val dates = alarm.dates.filter { it > today }.toSet()
            val over = alarm.days.isEmpty() && dates.isEmpty()
            if (over && alarm.delete) null else alarm.copy(on = alarm.on && !over, dates = dates, skip = alarm.skip?.takeIf { it > today })
        }
        val sleep = if (Alarm.SLEEP in ids && state.sleep.skip?.let { it <= today } == true) state.sleep.copy(skip = null) else state.sleep
        put(state.copy(alarms = alarms, sleep = sleep, snoozes = state.snoozes.filter { it.alarm !in ids }))
    }

    /** Ends the snoozing and ringing of these without finishing them. */
    private fun drop(ids: Set<Long>) {
        put(state.copy(snoozes = state.snoozes.filter { it.alarm !in ids }))
        ring?.let { now -> if (now.alarms.any { it in ids }) ringing(now.alarms - ids) }
    }

    fun stop() { val ids = ring?.alarms ?: return; ring = null; finish(ids.toSet()) }
    fun unsnooze(id: Long) = finish(setOf(id))

    /** Those that cannot be snoozed any more stop. */
    fun snooze(): List<Alarm> {
        val (can, not) = ring?.alarms.orEmpty().mapNotNull(::find).partition { left(it) != 0 }
        val now = now()
        val new = can.map { alarm -> Snooze(alarm.id, now.plusMinutes(alarm.every.toLong()).withSecond(0).withNano(0).toInstant().toEpochMilli(), (state.snoozes.find { it.alarm == alarm.id }?.used ?: 0) + 1) }
        ring = null
        put(state.copy(snoozes = state.snoozes.filter { kept -> new.none { it.alarm == kept.alarm } } + new))
        finish(not.map { it.id }.toSet())
        return not
    }
    /** It rang for a long time. Returns what is missed now. */
    fun nobody() = snooze()

    /** Someone or the network set the clock of the phone. After a jump ahead, what is due still rings or is told as missed. */
    fun clockSet() = put(state.copy(handled = handled(), snoozes = state.snoozes.map { it.copy(at = it.at.coerceAtMost(millis() + (find(it.alarm)?.every ?: 5) * 60_000L)) }))

    // Timers and the stopwatch

    fun timer(id: Long) = state.timers.find { it.id == id }
    val done by derivedStateOf { state.timers.filter { it.rung } }
    fun start(name: String, seconds: Int): Long {
        val id = fresh(state.timers.map { it.id })
        put(state.copy(timers = listOf(Timer(id, name, seconds * 1000L).go(tick())) + state.timers))
        return id
    }
    fun timer(id: Long, change: Timer.(Long) -> Timer) = put(state.copy(timers = state.timers.map { if (it.id == id) it.change(tick()) else it }))
    fun more(id: Long) = timer(id) { more(it) }
    fun flip(id: Long) = timer(id) { if (runs) pause(it) else go(it) }
    fun end(id: Long) = put(state.copy(timers = state.timers.filter { it.id != id }))
    fun stopTimers() = put(state.copy(timers = state.timers.filter { !it.rung }))
    fun presets(all: List<Preset>) = put(state.copy(presets = all))
    fun watch(change: Watch.(Long) -> Watch) = put(state.copy(watch = state.watch.change(tick())))

    // The world

    /** Adds a city, or takes it away. */
    fun city(key: String) = put(state.copy(cities = if (key in state.cities) state.cities - key else state.cities + key))
    fun shiftCity(key: String, by: Int) {
        val at = state.cities.indexOf(key); val to = at + by
        if (at < 0 || to !in state.cities.indices) return
        put(state.copy(cities = state.cities.toMutableList().apply { add(to, removeAt(at)) }))
    }

    companion object { const val LATE = 10 * 60_000L }
}
