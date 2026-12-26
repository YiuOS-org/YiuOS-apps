package org.yiuos.clock

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/** The cities that Clock knows. They are part of the app, so searching asks nobody. */
class Cities(text: String) {
    data class City(val name: String, val country: String, val zone: String, val lat: Double, val lon: Double) {
        val key get() = if (country.isEmpty()) name else "$name, $country"
        internal val plain by lazy { plain(name) }
        internal val plainCountry by lazy { plain(country) }
    }

    val all = text.lines().filter { it.isNotBlank() }.map { line -> line.split('|').let { City(it[0], it[1], it[2], it[3].toDouble(), it[4].toDouble()) } }
    /** The first ones to choose from. */
    private val known by lazy { "Athens|London|New York|Tokyo|Sydney|Los Angeles|São Paulo|Dubai|Delhi|Paris|Cairo|Berlin|Toronto|Nairobi|Beijing|Istanbul|Rome|Madrid|Melbourne|Singapore".split('|').mapNotNull { name -> all.find { it.name == name } } }
    private val keys = all.associateBy { it.key }
    operator fun get(key: String) = keys[key]

    /** The city that gives a time zone its name. */
    fun home(zone: ZoneId): City {
        val name = zone.id.substringAfterLast('/').replace('_', ' ')
        val same = all.filter { it.zone == zone.id }
        return same.find { it.plain == plain(name) } ?: same.firstOrNull() ?: City(name, "", zone.id, Double.NaN, Double.NaN)
    }

    fun find(words: String): List<City> {
        val ask = plain(words.trim())
        if (ask.isEmpty()) return known + (all - known.toSet())
        return all.filter { it.plain.contains(ask) || it.plainCountry.startsWith(ask) }
            .sortedBy { when { it.plain.startsWith(ask) -> 0; it.plainCountry.startsWith(ask) -> 1; else -> 2 } }
    }

    private companion object { fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT) }
}

/** Where the sun is, close enough for a small map. */
object Sun {
    private fun tilt(at: Instant) = Math.toRadians(-23.44 * cos(Math.toRadians(360.0 / 365.24 * (at.atZone(ZoneOffset.UTC).dayOfYear + 9))))
    private fun turn(at: Instant, lon: Double) = Math.toRadians((at.epochSecond % 86_400 / 3600.0 - 12) * 15 + lon)

    fun up(lat: Double, lon: Double, at: Instant): Boolean {
        val (tilt, here) = tilt(at) to Math.toRadians(lat)
        return Math.toDegrees(asin(sin(here) * sin(tilt) + cos(here) * cos(tilt) * cos(turn(at, lon)))) > -.83
    }

    /** The latitude where day and night meet. */
    fun edge(lon: Double, at: Instant): Double { val tilt = tilt(at).let { if (kotlin.math.abs(it) < .002) .002 else it }; return Math.toDegrees(atan(-cos(turn(at, lon)) / tan(tilt))) }
    /** The south pole has night. */
    fun northern(at: Instant) = tilt(at) > 0
}

enum class Sky(val title: String) {
    Sunny("Sunny"), Clear("Clear"), Partly("Partly cloudy"), Cloudy("Cloudy"), Fog("Fog"), Rain("Rain"), Snow("Snow"), Storm("Thunderstorm");
    companion object {
        /** From the numbers of the World Meteorological Organization. */
        fun of(code: Int, day: Boolean) = when (code) {
            0, 1 -> if (day) Sunny else Clear
            2 -> Partly; 3 -> Cloudy; 45, 48 -> Fog; in 71..77, 85, 86 -> Snow; in 95..99 -> Storm; in 51..82 -> Rain; else -> Cloudy
        }
    }
}

/** [read] is when it was asked for. */
data class Weather(val warm: Int, val sky: Sky, val read: Long) {
    val degrees get() = "${if (warm < 0) "−" else ""}${kotlin.math.abs(warm)}°"

    companion object {
        /** Open-Meteo needs no account and is told only where the cities are, never where the phone is. */
        fun link(cities: List<Cities.City>) =
            "https://api.open-meteo.com/v1/forecast?latitude=${cities.joinToString(",") { "${it.lat}" }}&longitude=${cities.joinToString(",") { "${it.lon}" }}&current=temperature_2m,weather_code,is_day"

        /** Null if this is not an answer for these cities. */
        fun read(text: String, keys: List<String>, now: Long): Map<String, Weather>? = try {
            val all = if (text.trimStart().startsWith("[")) JSONArray(text) else JSONArray().put(JSONObject(text))
            if (all.length() != keys.size) null else keys.withIndex().associate { (i, key) ->
                val current = all.getJSONObject(i).getJSONObject("current")
                key to Weather(current.getDouble("temperature_2m").roundToInt(), Sky.of(current.getInt("weather_code"), current.optInt("is_day", 1) == 1), now)
            }
        } catch (_: JSONException) { null }
    }
}
