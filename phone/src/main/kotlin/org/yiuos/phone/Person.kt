package org.yiuos.phone

import org.yiuos.shared.Numbers
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class Way { In, Out, Missed, Declined, Stopped }
data class Call(val id: Long, val number: String, val way: Way, val at: Long, val seconds: Long = 0, val sim: Int = 0) { val hidden get() = number.isBlank() }

/** Calls with the same person right after each other are one row. */
class Row(val calls: List<Call>) { val first get() = calls.first(); val missed get() = first.way == Way.Missed || first.way == Way.Declined && first.seconds == 0L }

object Recents {
    fun rows(calls: List<Call>, zone: ZoneId, code: String): List<Pair<LocalDate, List<Row>>> {
        fun day(call: Call) = Instant.ofEpochMilli(call.at).atZone(zone).toLocalDate()
        val rows = ArrayList<ArrayList<Call>>()
        for (call in calls.sortedByDescending { it.at }) {
            val last = rows.lastOrNull()?.last()
            if (last != null && day(last) == day(call) && (last.way == Way.Missed) == (call.way == Way.Missed) && (last.hidden && call.hidden || Numbers.same(last.number, call.number, code))) rows.last() += call else rows += arrayListOf(call)
        }
        return rows.groupBy { day(it.first()) }.map { (day, all) -> day to all.map(::Row) }
    }
}

/** Rules for calls that nobody wants. */
enum class Rest(val title: String) { Off("Off"), Quiet("Quiet"), Stop("Stopped") }
data class Rules(val hidden: Boolean = false, val foreign: Boolean = false, /** People who are not in Contacts. */ val rest: Rest = Rest.Off, val sellers: Boolean = true, /** Whole numbers, or first digits with a * at the end. */ val list: List<String> = emptyList()) {
    fun json(): JSONObject = JSONObject().put("hidden", hidden).put("foreign", foreign).put("rest", rest.name).put("sellers", sellers).put("list", org.json.JSONArray(list))
    companion object { fun load(json: JSONObject) = Rules(json.optBoolean("hidden"), json.optBoolean("foreign"), Rest.entries.find { it.name == json.optString("rest") } ?: Rest.Off, json.optBoolean("sellers", true), json.optJSONArray("list")?.let { all -> List(all.length()) { all.getString(it) } }.orEmpty()) }
}
enum class Verdict { Ring, Quiet, Stop }
object Guard {
    fun blocked(number: String, list: List<String>, code: String): Boolean { val whole = Numbers.full(number, code); return number.isNotBlank() && list.any { if (it.endsWith("*")) { val start = Numbers.clean(it.dropLast(1)); start.isNotEmpty() && (whole.startsWith(Numbers.full(start, "")) || whole.startsWith("+$code$start") || Numbers.clean(number).startsWith(start)) } else Numbers.same(it, number, code) } }
    /** People in Contacts always ring, unless they were blocked by hand. */
    fun decide(number: String, known: Boolean, rules: Rules, sellers: Set<String>, code: String): Verdict = when {
        number.isBlank() -> if (rules.hidden) Verdict.Stop else if (rules.rest == Rest.Off) Verdict.Ring else if (rules.rest == Rest.Quiet) Verdict.Quiet else Verdict.Stop
        blocked(number, rules.list, code) -> Verdict.Stop
        known -> Verdict.Ring
        rules.foreign && Numbers.foreign(number, code) -> Verdict.Stop
        rules.sellers && Numbers.full(number, code) in sellers -> Verdict.Stop
        rules.rest == Rest.Quiet -> Verdict.Quiet
        rules.rest == Rest.Stop -> Verdict.Stop
        else -> Verdict.Ring
    }
}
