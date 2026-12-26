package org.yiuos.calculator

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One result. [number] is what goes into a new sum. */
data class Entry(val id: Long, val time: Long, val sum: String, val value: String, val number: String, val name: String = "")

object History {
    private const val KEEP = 30 * 86_400_000L
    fun fresh(all: List<Entry>, now: Long) = all.filter { now - it.time <= KEEP }

    fun save(all: List<Entry>): String =
        JSONArray(all.map { JSONObject().put("id", it.id).put("time", it.time).put("sum", it.sum).put("value", it.value).put("number", it.number).put("name", it.name) }).toString()

    /** Null when the text is damaged. */
    fun load(text: String): List<Entry>? = try {
        JSONArray(text).let { all -> List(all.length()) { i -> all.getJSONObject(i).run { Entry(getLong("id"), getLong("time"), getString("sum"), getString("value"), getString("number"), optString("name")) } } }
    } catch (_: JSONException) { null }

    fun day(day: LocalDate, today: LocalDate): String = when (day) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH))
    }
}
