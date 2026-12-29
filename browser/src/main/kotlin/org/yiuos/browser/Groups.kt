package org.yiuos.browser

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Open pages that belong together. */
data class Group(val id: String, val name: String, val color: Long) {
    companion object { fun read(t: String) = arr(t).map { Group(it.optString("i"), it.optString("n"), it.optLong("c")) }.filter { it.id.isNotEmpty() }
        fun write(all: List<Group>) = JSONArray(all.map { JSONObject().put("i", it.id).put("n", it.name).put("c", it.color) }).toString() } }
/** Pages kept for something: a trip, a dinner, a thesis. */
data class Shelf(val id: String, val name: String, val color: Long, val marks: List<Mark>) { val told get() = if (marks.size == 1) "1 page" else "${marks.size} pages"
    companion object { fun read(t: String) = arr(t).map { o -> val a = o.optJSONArray("m") ?: JSONArray(); Shelf(o.optString("i"), o.optString("n"), o.optLong("c"), (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map(Mark::of).filter { it.link.isNotEmpty() }) }.filter { it.id.isNotEmpty() }
        fun write(all: List<Shelf>) = JSONArray(all.map { s -> JSONObject().put("i", s.id).put("n", s.name).put("c", s.color).put("m", JSONArray(s.marks.map { it.json() })) }).toString() } }

internal val colors = listOf(0xFF2C7A52, 0xFF2A5FA8, 0xFFB53E0C, 0xFF46297F, 0xFF1F6F8B, 0xFF7A1745, 0xFF8A4B00, 0xFF4A4D5A)
/** The colour that was used least. */ internal fun nextColor(used: List<Long>) = colors.minBy { c -> used.count { it == c } }
/** The way back of a page without what stood in its fields. */
internal fun without(state: String): String = try { JSONObject(state).apply { remove("formdata") }.toString() } catch (_: JSONException) { "" }
