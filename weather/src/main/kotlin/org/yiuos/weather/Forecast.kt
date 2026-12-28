package org.yiuos.weather

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.yiuos.shared.Symbols
import java.net.URLEncoder
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** [high] is the height of a town above the sea. [here] is the place where the phone is, already rough when it is kept. */
data class Place(val id: String, val name: String, val lat: Double, val lon: Double, val where: String = "", val high: Int? = null, val here: Boolean = false)

enum class Kind(val title: String, val symbol: Symbols) {
    Sun("Sunny", Symbols.Sun), Moon("Clear", Symbols.Moon), Part("Partly sunny", Symbols.Portrait), PartNight("Some clouds", Symbols.MoonCloud), Cloud("Cloudy", Symbols.Cloud),
    Fog("Fog", Symbols.Fog), Rain("Rain", Symbols.Rain), Snow("Snow", Symbols.Snow), Storm("Thunderstorm", Symbols.Storm);
    val falls get() = this == Rain || this == Snow || this == Storm

    companion object {
        /** From the numbers of the World Meteorological Organization. A shower that hardly comes is shown as a cloud. */
        fun of(code: Int, day: Boolean, chance: Int = 100): Kind = when (code) {
            0, 1 -> if (day) Sun else Moon
            2 -> if (day) Part else PartNight
            45, 48 -> Fog
            in 51..67, in 71..77, in 80..86, in 95..99 -> when { chance < 30 -> Cloud; code >= 95 -> Storm; code in 71..77 || code >= 85 -> Snow; else -> Rain }
            else -> Cloud
        }
    }
}

/** One hour, from [at] on, in seconds. What falls is counted from [at] until the next hour. Wind is in km/h, [wet] in millimetres. */
data class Hour(val at: Long, val warm: Double, val feels: Double, val chance: Int, val wet: Double, val kind: Kind, val wind: Double, val gust: Double, val uv: Double, val light: Boolean) {
    val falls get() = chance >= 50 && wet >= .1
    val may get() = wet > 0 && chance >= 40
}
data class Day(val date: LocalDate, val low: Double, val high: Double, val chance: Int, val wet: Double, val kind: Kind, val uv: Double, val wind: Double, val gust: Double, val from: Int, val rise: Long, val set: Long)
data class Now(val warm: Double, val feels: Double, val kind: Kind, val wind: Double, val gust: Double, val from: Int, val light: Boolean)
/** [pollen] is the most of today, and null where nobody measures it. */
data class Air(val index: Int, val dust: Double, val ozone: Double, val pollen: Map<String, Double?>)

/** [read] is when the service was asked, in milliseconds like every "time" here. */
data class Forecast(val zone: ZoneId, val read: Long, val first: Now, val hours: List<Hour>, val days: List<Day>, val air: Air? = null) {
    fun date(time: Long): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    /** This hour and all that come. */
    fun ahead(time: Long) = hours.filter { it.at + 3600 > time / 1000 }
    fun daysAhead(time: Long) = date(time).let { today -> days.filter { it.date >= today } }
    fun today(time: Long) = daysAhead(time).firstOrNull()
    fun over(time: Long) = ahead(time).size < 2 || daysAhead(time).isEmpty()
    /** What it is like now. After an hour and a half, that is what was foretold for this hour. */
    fun now(time: Long): Now { val hour = ahead(time).firstOrNull(); return if (time - read < 90 * 60_000 || hour == null) first else Now(hour.warm, hour.feels, hour.kind, hour.wind, hour.gust, today(time)?.from ?: first.from, hour.light) }
    fun of(day: Day) = hours.filter { date(it.at * 1000) == day.date }
    fun parts(day: Day): List<Pair<String, Hour>> { val all = of(day); return if (all.isEmpty()) emptyList() else listOf("Morning" to 9, "Midday" to 13, "Evening" to 19, "Night" to 23).map { (name, h) -> name to all.minBy { kotlin.math.abs(Instant.ofEpochSecond(it.at).atZone(zone).hour - h) } } }
}

/** What goes to Open-Meteo.com and what comes back. It needs no account and no key, and is told only a rough place. */
object Service {
    /** A twentieth of a degree is about five kilometres. */
    fun rough(degrees: Double) = (degrees * 20).roundToInt() / 20.0
    private fun at(place: Place) = "latitude=%.2f&longitude=%.2f".format(Locale.ROOT, rough(place.lat), rough(place.lon))
    private const val ONE = "temperature_2m,apparent_temperature,weather_code,is_day,wind_speed_10m,wind_gusts_10m"

    fun forecast(place: Place) = "https://api.open-meteo.com/v1/forecast?${at(place)}${if (place.high != null && !place.here) "&elevation=${place.high}" else ""}&current=$ONE,wind_direction_10m&hourly=$ONE,precipitation_probability,precipitation,uv_index" +
        "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum,uv_index_max,wind_speed_10m_max,wind_gusts_10m_max,wind_direction_10m_dominant,sunrise,sunset&timezone=auto&timeformat=unixtime&forecast_days=7"
    fun air(place: Place) = "https://air-quality-api.open-meteo.com/v1/air-quality?${at(place)}&current=european_aqi,pm2_5,ozone&hourly=olive_pollen,grass_pollen,birch_pollen&timezone=auto&timeformat=unixtime&forecast_days=1"
    fun search(words: String) = "https://geocoding-api.open-meteo.com/v1/search?name=${URLEncoder.encode(words.trim(), "UTF-8")}&count=8&language=${if (words.any { it in '\u0370'..'\u03ff' || it in '\u1f00'..'\u1fff' }) "el" else "en"}&format=json"

    private fun <T> read(of: () -> T): T? = try { of() } catch (_: JSONException) { null } catch (_: DateTimeException) { null }
    private fun JSONObject.n(name: String, i: Int, other: Double = .0) = getJSONArray(name).optDouble(i).let { if (it.isNaN()) other else it }
    private fun JSONObject.n(name: String, other: Double = .0) = optDouble(name).let { if (it.isNaN()) other else it }

    /** Null if this is not a forecast. */
    fun read(text: String, read: Long): Forecast? = read {
        val all = JSONObject(text); val zone = ZoneId.of(all.getString("timezone")); val now = all.getJSONObject("current"); val h = all.getJSONObject("hourly"); val d = all.getJSONObject("daily"); val times = h.getJSONArray("time")
        val hours = (0 until times.length()).filter { !h.getJSONArray("temperature_2m").isNull(it) }.map { i ->
            // The service says at 18:00 what fell from 17:00 to 18:00. Here that belongs to 17:00.
            val next = if (i + 1 < times.length()) i + 1 else i; val wet = h.n("precipitation", next); val chance = h.n("precipitation_probability", next, if (wet >= .2) 70.0 else .0).roundToInt(); val light = h.n("is_day", i, 1.0) == 1.0; val warm = h.n("temperature_2m", i)
            Hour(times.getLong(i), warm, h.n("apparent_temperature", i, warm), chance, wet, Kind.of(h.n("weather_code", next, 3.0).toInt(), light, chance), h.n("wind_speed_10m", i), h.n("wind_gusts_10m", i), h.n("uv_index", i), light)
        }
        val dates = d.getJSONArray("time")
        val days = (0 until dates.length()).filter { !d.getJSONArray("temperature_2m_max").isNull(it) }.map { i ->
            val wet = d.n("precipitation_sum", i); val chance = d.n("precipitation_probability_max", i, if (wet >= .5) 70.0 else .0).roundToInt()
            Day(Instant.ofEpochSecond(dates.getLong(i)).atZone(zone).toLocalDate(), d.n("temperature_2m_min", i), d.n("temperature_2m_max", i), chance, wet, Kind.of(d.n("weather_code", i, 3.0).toInt(), true, chance), d.n("uv_index_max", i), d.n("wind_speed_10m_max", i), d.n("wind_gusts_10m_max", i), d.n("wind_direction_10m_dominant", i).toInt(), d.n("sunrise", i).toLong(), d.n("sunset", i).toLong())
        }
        val warm = now.getDouble("temperature_2m"); val light = now.n("is_day", 1.0) == 1.0
        if (hours.isEmpty() || days.isEmpty()) null else Forecast(zone, read, Now(warm, now.n("apparent_temperature", warm), Kind.of(now.n("weather_code", 3.0).toInt(), light), now.n("wind_speed_10m"), now.n("wind_gusts_10m"), now.n("wind_direction_10m").toInt(), light), hours, days)
    }

    fun readAir(text: String): Air? = read {
        val all = JSONObject(text); val now = all.getJSONObject("current"); val hourly = all.optJSONObject("hourly")
        fun most(name: String): Double? { val list: JSONArray = hourly?.optJSONArray(name) ?: return null; return (0 until list.length()).filter { !list.isNull(it) }.map { list.getDouble(it) }.fold(null as Double?) { a, b -> max(a ?: b, b) } }
        if (now.isNull("european_aqi")) null else Air(now.getDouble("european_aqi").roundToInt(), now.n("pm2_5"), now.n("ozone"), mapOf("Olive" to most("olive_pollen"), "Grass" to most("grass_pollen"), "Birch" to most("birch_pollen")))
    }

    /** Null if this is not an answer. */
    fun found(text: String): List<Place>? = read {
        val all = JSONObject(text); val list = all.optJSONArray("results")
        if (list == null) { if (all.has("generationtime_ms")) emptyList() else null } else (0 until list.length()).map { i -> list.getJSONObject(i).let { one ->
            Place(one.getLong("id").toString(), one.getString("name"), one.getDouble("latitude"), one.getDouble("longitude"), listOf(one.optString("country"), one.optString("admin1")).filter { it.isNotEmpty() }.joinToString(", "), if (one.has("elevation")) one.getDouble("elevation").roundToInt().takeIf { it < 9000 } else null)
        } }
    }
}
