package org.yiuos.store

import android.content.Context
import org.yiuos.shared.Safe
import android.content.SharedPreferences

class Settings(context: Context, private val safe: Safe) {
    private val prefs: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var automatic: Boolean
        get() = prefs.getBoolean("automatic", true)
        set(value) = prefs.edit().putBoolean("automatic", value).apply()

    fun uses(source: String) = prefs.getBoolean("uses_$source", true)
    fun use(source: String, on: Boolean) = prefs.edit().putBoolean("uses_$source", on).apply()

    var gitHub: String?
        get() = prefs.getString("github", null)?.let(safe::open)
        set(value) = prefs.edit().apply { if (value == null) remove("github") else putString("github", safe.close(value)) }.apply()

    /** The developer's projects that have nothing to download yet. */
    var soon: Set<String>
        get() = prefs.getStringSet("soon", null)?.toSet() ?: Own.soon
        set(value) = prefs.edit().putStringSet("soon", value).apply()

    var lastLook: Long
        get() = prefs.getLong("look", 0)
        set(value) = prefs.edit().putLong("look", value).apply()
}
