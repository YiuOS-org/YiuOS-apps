package org.yiuos.weather

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/** Answers in the form of the weather service, for a day like the one in the design. */
class Sample(val zone: ZoneId = ZoneId.of("Europe/Athens"), val day: LocalDate = LocalDate.of(2026, 12, 27)) {
    class One(var warm: Double, var chance: Int = 5, var wet: Double = 0.0, var code: Int = 2, var wind: Double = 12.0, var gust: Double = 20.0, var uv: Double = 0.0)

    /** What each hour is like, counted from midnight of the first day. */
    val hours = List(144) { val h = it % 24; One(12 + 4 * sin((h - 8) / 24.0 * 2 * PI), uv = max(0.0, 2.2 * sin((h - 7) / 11.0 * PI))) }
    var now = One(14.0, wind = 18.0, gust = 34.0)

    init {
        // hour, degrees, chance, millimetres, number of the weather
        val today = listOf(9 to One(14.0), 10 to One(15.0), 11 to One(16.0, 0, code = 0), 12 to One(17.0, 0, code = 0), 13 to One(17.0, 10), 14 to One(17.0, 15), 15 to One(16.0, 30, code = 3), 16 to One(15.0, 45, .0, 3), 17 to One(14.0, 85, 1.8, 61), 18 to One(13.0, 90, 2.6, 63, gust = 34.0), 19 to One(13.0, 80, 1.9, 61), 20 to One(12.0, 60, .8, 61), 21 to One(12.0, 30, .0, 3), 22 to One(11.0, 10))
        for ((h, one) in today) hours[h].apply { warm = one.warm; chance = one.chance; wet = one.wet; code = one.code; gust = one.gust }
        for (h in 96 + 8..96 + 13) hours[h].apply { chance = 70; wet = 1.2; code = 61 }
    }

    fun at(day: Int, hour: Int): Long = this.day.plusDays(day.toLong()).atTime(hour, 0).atZone(zone).toEpochSecond()
    fun time(hour: Int, minute: Int = 0, day: Int = 0): Long = ZonedDateTime.of(this.day.plusDays(day.toLong()), java.time.LocalTime.of(hour, minute), zone).toInstant().toEpochMilli()

    fun text(nowAt: Long = time(9, 30) / 1000): String {
        fun <T> list(of: (One) -> T) = JSONArray(hours.map(of))
        // The service says at 18:00 how much fell from 17:00 to 18:00.
        fun <T> before(of: (One) -> T) = JSONArray((listOf(hours[0]) + hours.dropLast(1)).map(of))
        val days = hours.chunked(24)
        return JSONObject().put("latitude", 37.9375).put("longitude", 23.75).put("timezone", zone.id).put("utc_offset_seconds", zone.rules.getOffset(java.time.Instant.ofEpochSecond(nowAt)).totalSeconds)
            .put("current", JSONObject().put("time", nowAt).put("interval", 900).put("temperature_2m", now.warm).put("apparent_temperature", now.warm - 1).put("weather_code", now.code).put("is_day", 1).put("wind_speed_10m", now.wind).put("wind_direction_10m", 180).put("wind_gusts_10m", now.gust))
            .put("hourly", JSONObject().put("time", JSONArray(hours.indices.map { at(it / 24, it % 24) })).put("temperature_2m", list { it.warm }).put("apparent_temperature", list { it.warm - 1 })
                .put("precipitation_probability", before { it.chance }).put("precipitation", before { it.wet }).put("weather_code", before { it.code }).put("is_day", JSONArray(hours.indices.map { if (it % 24 in 8..16) 1 else 0 }))
                .put("wind_speed_10m", list { it.wind }).put("wind_gusts_10m", list { it.gust }).put("uv_index", list { it.uv }))
            .put("daily", JSONObject().put("time", JSONArray(days.indices.map { at(it, 0) })).put("weather_code", JSONArray(days.map { d -> d.maxOf { it.code } })).put("temperature_2m_max", JSONArray(days.map { d -> d.maxOf { it.warm } })).put("temperature_2m_min", JSONArray(days.map { d -> d.minOf { it.warm } }))
                .put("precipitation_probability_max", JSONArray(days.map { d -> d.maxOf { it.chance } })).put("precipitation_sum", JSONArray(days.map { d -> d.sumOf { it.wet } })).put("uv_index_max", JSONArray(days.map { d -> d.maxOf { it.uv } }))
                .put("wind_speed_10m_max", JSONArray(days.map { d -> d.maxOf { it.wind } })).put("wind_gusts_10m_max", JSONArray(days.map { d -> d.maxOf { it.gust } })).put("wind_direction_10m_dominant", JSONArray(days.map { 0 }))
                .put("sunrise", JSONArray(days.indices.map { at(it, 7) + 39 * 60 })).put("sunset", JSONArray(days.indices.map { at(it, 17) + 13 * 60 }))).toString()
    }

    fun air(index: Int = 18, olive: Double? = .0): String = JSONObject().put("current", JSONObject().put("time", at(0, 9)).put("european_aqi", index).put("pm2_5", 9.2).put("ozone", 48.0))
        .put("hourly", JSONObject().put("time", JSONArray(List(24) { at(0, it) })).put("birch_pollen", JSONArray(List(24) { 0.0 })).put("grass_pollen", JSONArray(List(24) { if (it == 12) 4.0 else 0.0 })).put("olive_pollen", JSONArray(List(24) { olive ?: JSONObject.NULL }))).toString()

    fun forecast(read: Long = time(9, 30)): Forecast = checkNotNull(Service.read(text(), read)).copy(air = Service.readAir(air()))
}
