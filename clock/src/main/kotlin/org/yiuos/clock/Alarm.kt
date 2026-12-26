package org.yiuos.clock

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.yiuos.shared.Holidays
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime

enum class Buzz(val title: String, vararg val pattern: Long) {
    Off("Off"), Heartbeat("Heartbeat", 0, 90, 140, 130, 800), Long("Long", 0, 900, 700), Short("Short", 0, 180, 420), Zigzag("Zigzag", 0, 70, 70, 140, 70, 280, 70, 140, 70, 70, 700)
}

/** The picture behind a ringing alarm. */
enum class Scene(val title: String) { Dunes("Dunes"), Sea("Sea"), Night("Night sky"), Plain("Plain colour"), Own("Your own photo") }

/** [sound] is one of ours, or a file that the person chose: "own" and its name. */
data class Tone(val sound: String = "light", val volume: Int = 70, val louder: Boolean = true, val buzz: Buzz = Buzz.Heartbeat)

data class Alarm(
    val id: kotlin.Long, val hour: Int, val minute: Int, val days: Set<DayOfWeek> = emptySet(), val dates: Set<LocalDate> = emptySet(),
    val name: String = "", val group: kotlin.Long? = null, val on: Boolean = true, val tone: Tone = Tone(),
    val snooze: Boolean = true, val every: Int = 5, /** 0 is without an end. */ val times: Int = 3,
    val scene: Scene = Scene.Dunes, val say: Boolean = false, val skipHolidays: Boolean = false, /** Only for an alarm without days of the week. */ val delete: Boolean = false,
    /** The one day that is left out. */ val skip: LocalDate? = null,
    /** The day of an alarm that rings once. */ val once: LocalDate? = null, /** It counts from this moment. */ val from: kotlin.Long = 0,
) {
    /** The first time after [after]. */
    fun next(after: ZonedDateTime, country: String): ZonedDateTime? {
        fun at(day: LocalDate) = day.atTime(hour, minute).atZone(after.zone)
        val today = after.toLocalDate()
        val all = when {
            dates.isNotEmpty() -> dates.sorted().asSequence()
            days.isNotEmpty() -> generateSequence(today) { it.plusDays(1) }.take(400).filter { it.dayOfWeek in days && !(skipHolidays && Holidays.on(country, it) != null) }
            else -> listOfNotNull(once).asSequence()
        }
        return all.filter { it != skip }.map(::at).firstOrNull { it.isAfter(after) }
    }

    /** As it is right after it was set or turned on. */
    fun fresh(now: ZonedDateTime): Alarm {
        val today = now.toLocalDate()
        val later = today.atTime(hour, minute).atZone(now.zone).isAfter(now)
        return copy(on = true, skip = null, from = now.toInstant().toEpochMilli(), once = if (days.isEmpty() && dates.isEmpty()) (if (later) today else today.plusDays(1)) else null)
    }

    companion object { const val SLEEP = 0L }
}

/** [back] are the alarms that were on before the switch of the group turned them off. */
data class Group(val id: Long, val name: String, val back: Set<Long> = emptySet())

enum class Who(val title: String) { Starred("Favourites, and anyone who calls twice"), Favourites("Only favourites"), Twice("Anyone who calls twice"), Everyone("Everyone"), Nobody("Nobody") }

/** [bed] and [up] are minutes after midnight, [days] the days of waking up. */
data class Sleep(
    val on: Boolean = false, val bed: Int = 23 * 60, val up: Int = 7 * 60, val days: Set<DayOfWeek> = DayOfWeek.entries.take(5).toSet(),
    val remind: Boolean = true, val quiet: Boolean = true, val who: Who = Who.Starred, val grey: Boolean = false, val light: Boolean = true,
    val tone: Tone = Tone(), val from: Long = 0, val skip: LocalDate? = null,
) {
    val long get() = (up - bed + DAY) % DAY
    val alarm get() = Alarm(Alarm.SLEEP, up / 60, up % 60, days, name = "Wake up", on = on && days.isNotEmpty(), tone = tone, from = from, skip = skip)

    /** The night that it is now, or the next one. */
    fun night(now: ZonedDateTime, country: String): Pair<ZonedDateTime, ZonedDateTime>? {
        val wake = alarm.takeIf { it.on }?.next(now, country) ?: return null
        val evening = if (bed > up) wake.toLocalDate().minusDays(1) else wake.toLocalDate()
        return evening.atTime(bed / 60, bed % 60).atZone(now.zone) to wake
    }

    companion object { const val DAY = 24 * 60 }
}

data class Snooze(val alarm: Long, val at: Long, val used: Int)

data class Preset(val name: String, val seconds: Int)

data class Options(
    /** Ring when the phone is silent. */ val loud: Boolean = true, val slide: Boolean = false, /** Minutes. */ val early: Int = 0, /** The person's own order. */ val own: Boolean = false,
    val first: DayOfWeek = DayOfWeek.MONDAY, val country: String = "GR", /** Null until the person has said yes or no. */ val weather: Boolean? = null, /** Null follows the phone. */ val h24: Boolean? = null,
    val timer: Tone = Tone("bells", louder = false, buzz = Buzz.Short), val small: Boolean = false,
)

/** Everything that Clock keeps. */
data class State(
    val alarms: List<Alarm> = emptyList(), val groups: List<Group> = emptyList(), val sleep: Sleep = Sleep(), val cities: List<String> = emptyList(),
    val timers: List<Timer> = emptyList(), val watch: Watch = Watch(), val presets: List<Preset> = PRESETS, val options: Options = Options(),
    val snoozes: List<Snooze> = emptyList(), /** Alarms until this moment are done. */ val handled: Long = 0,
    /** Which start of the phone, and how far its counter was from the time: to go on after a restart. */ val boot: Int = 0, val gap: Long = 0,
) {
    fun save(): String = JSONObject()
        .put("alarms", alarms.array { json(it) }).put("groups", groups.array { JSONObject().put("id", it.id).put("name", it.name).put("back", JSONArray(it.back)) })
        .put("sleep", sleep.run { JSONObject().put("on", on).put("bed", bed).put("up", up).put("days", days(days)).put("remind", remind).put("quiet", quiet).put("who", who.name).put("grey", grey).put("light", light).put("tone", json(tone)).put("from", from).put("skip", skip?.toString()) })
        .put("cities", JSONArray(cities)).put("timers", timers.array { JSONObject().put("id", it.id).put("name", it.name).put("all", it.all).put("rest", it.rest).put("end", it.end).put("rung", it.rung) })
        .put("watch", JSONObject().put("kept", watch.kept).put("since", watch.since).put("laps", JSONArray(watch.laps)))
        .put("presets", presets.array { JSONObject().put("name", it.name).put("seconds", it.seconds) })
        .put("options", options.run { JSONObject().put("loud", loud).put("slide", slide).put("early", early).put("own", own).put("first", first.value).put("country", country).put("weather", weather).put("h24", h24).put("timer", json(timer)).put("small", small) })
        .put("snoozes", snoozes.array { JSONObject().put("alarm", it.alarm).put("at", it.at).put("used", it.used) }).put("handled", handled).put("boot", boot).put("gap", gap)
        .toString()

    companion object {
        val PRESETS = listOf(Preset("Tea", 180), Preset("Eggs", 420), Preset("Pasta", 600), Preset("Nap", 1200), Preset("Workout", 2700))

        /** Null when the text is damaged. A part that is not there gets its usual value. */
        fun load(text: String): State? = try {
            val all = JSONObject(text); val usual = State()
            State(
                all.list("alarms") { alarm(it) }, all.list("groups") { Group(it.getLong("id"), it.getString("name"), it.getJSONArray("back").longs().toSet()) },
                all.optJSONObject("sleep")?.run { Sleep(getBoolean("on"), getInt("bed"), getInt("up"), week(getJSONArray("days")), getBoolean("remind"), getBoolean("quiet"), one(optString("who"), Who.Starred), getBoolean("grey"), getBoolean("light"), tone(getJSONObject("tone")), optLong("from"), day("skip")) } ?: usual.sleep,
                all.optJSONArray("cities")?.let { list -> List(list.length()) { list.getString(it) } }.orEmpty(),
                all.list("timers") { Timer(it.getLong("id"), it.getString("name"), it.getLong("all"), it.getLong("rest"), it.long("end"), it.optBoolean("rung")) },
                all.optJSONObject("watch")?.run { Watch(getLong("kept"), long("since"), getJSONArray("laps").longs()) } ?: usual.watch,
                if (all.has("presets")) all.list("presets") { Preset(it.getString("name"), it.getInt("seconds")) } else PRESETS,
                all.optJSONObject("options")?.run {
                    Options(getBoolean("loud"), getBoolean("slide"), getInt("early"), getBoolean("own"), DayOfWeek.of(getInt("first")), getString("country"), yes("weather"), yes("h24"), tone(getJSONObject("timer")), optBoolean("small"))
                } ?: usual.options,
                all.list("snoozes") { Snooze(it.getLong("alarm"), it.getLong("at"), it.getInt("used")) }, all.optLong("handled"), all.optInt("boot"), all.optLong("gap"),
            )
        } catch (_: JSONException) { null } catch (_: java.time.DateTimeException) { null }

        private fun <T> List<T>.array(each: (T) -> JSONObject) = JSONArray().also { all -> forEach { all.put(each(it)) } }
        private fun <T> JSONObject.list(name: String, each: (JSONObject) -> T): List<T> = optJSONArray(name)?.let { all -> List(all.length()) { each(all.getJSONObject(it)) } }.orEmpty()
        private fun JSONArray.longs() = List(length()) { getLong(it) }
        private fun JSONObject.long(name: String) = if (has(name)) getLong(name) else null
        private fun JSONObject.yes(name: String) = if (has(name)) getBoolean(name) else null
        private fun JSONObject.day(name: String) = if (has(name)) LocalDate.parse(getString(name)) else null
        private fun days(days: Set<DayOfWeek>) = JSONArray(days.map { it.value })
        private fun week(all: JSONArray) = all.longs().map { DayOfWeek.of(it.toInt()) }.toSet()
        private inline fun <reified T : Enum<T>> one(name: String, usual: T) = enumValues<T>().find { it.name == name } ?: usual

        private fun json(tone: Tone) = JSONObject().put("sound", tone.sound).put("volume", tone.volume).put("louder", tone.louder).put("buzz", tone.buzz.name)
        private fun tone(all: JSONObject) = Tone(all.getString("sound"), all.getInt("volume").coerceIn(10, 100), all.getBoolean("louder"), one(all.optString("buzz"), Buzz.Heartbeat))

        private fun json(alarm: Alarm) = alarm.run {
            JSONObject().put("id", id).put("hour", hour).put("minute", minute).put("days", days(days)).put("dates", JSONArray(dates.map { it.toString() })).put("name", name).put("group", group).put("on", on).put("tone", json(tone))
                .put("snooze", snooze).put("every", every).put("times", times).put("scene", scene.name).put("say", say).put("skipHolidays", skipHolidays).put("delete", delete).put("skip", skip?.toString()).put("once", once?.toString()).put("from", from)
        }
        private fun alarm(all: JSONObject) = all.run {
            Alarm(
                getLong("id"), getInt("hour").coerceIn(0, 23), getInt("minute").coerceIn(0, 59), week(getJSONArray("days")), getJSONArray("dates").let { list -> List(list.length()) { LocalDate.parse(list.getString(it)) } }.toSet(), getString("name"), long("group"), getBoolean("on"),
                tone(getJSONObject("tone")), getBoolean("snooze"), getInt("every"), getInt("times"), one(optString("scene"), Scene.Dunes), getBoolean("say"), getBoolean("skipHolidays"), getBoolean("delete"), day("skip"), day("once"), optLong("from"),
            )
        }
    }
}
