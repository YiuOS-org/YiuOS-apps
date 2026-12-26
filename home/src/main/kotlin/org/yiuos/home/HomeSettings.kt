package org.yiuos.home

import org.json.JSONException
import org.json.JSONObject

/** What the person chose in the settings of Home. */
data class HomeSettings(
    /** Whether every app gets an icon on Home. Otherwise Home has what the person puts there, and the app drawer has everything. */
    val everyApp: Boolean = false,
) {
    fun save() = JSONObject().put("everyApp", everyApp).toString()

    companion object {
        /** What is missing or damaged is as on a new phone. */
        fun load(text: String): HomeSettings {
            val json = try { JSONObject(text) } catch (_: JSONException) { return HomeSettings() }
            val new = HomeSettings()
            return HomeSettings(everyApp = json.optBoolean("everyApp", new.everyApp))
        }
    }
}
