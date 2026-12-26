package org.yiuos.clock

import android.Manifest
import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.notification.Condition
import android.service.notification.ZenDeviceEffects
import android.service.notification.ZenPolicy

/** Keeps the phone quiet and grey while the person sleeps. It is Android's own Do not disturb, so it can also be ended there. */
class Quiet(private val app: ClockApp) {
    private val messages = app.getSystemService(NotificationManager::class.java)
    private val link = Uri.parse("condition://org.yiuos.clock/sleep")
    /** Clock keeps the phone quiet now. */
    var on = app.kept.getBoolean("night", false)
        private set
    private var last = ""

    fun set(model: ClockModel) {
        val sleep = model.state.sleep
        val now = sleep.on && (sleep.quiet || sleep.grey) && model.asleep()
        val key = "$now ${sleep.on} ${sleep.quiet} ${sleep.who} ${sleep.grey} ${messages.isNotificationPolicyAccessGranted}"
        if (key == last) return
        last = key
        grey(now && sleep.grey)
        if (!messages.isNotificationPolicyAccessGranted) return keep(false)
        try {
            var id = app.kept.getString("rule", null)?.takeIf { messages.getAutomaticZenRule(it) != null }
            // Android must not get a rule before the person uses Sleep.
            if (id == null && !(sleep.on && (sleep.quiet || sleep.grey))) return keep(false)
            val rule = rule(sleep)
            if (id == null) { id = messages.addAutomaticZenRule(rule); app.kept.edit().putString("rule", id).apply() } else messages.updateAutomaticZenRule(id, rule)
            messages.setAutomaticZenRuleState(id!!, Condition(link, if (now) "Until your alarm" else "Off", if (now) Condition.STATE_TRUE else Condition.STATE_FALSE))
            keep(now)
        } catch (_: SecurityException) { keep(false) } catch (_: IllegalArgumentException) { keep(false) }
    }

    private fun keep(now: Boolean) { if (on != now) { on = now; app.kept.edit().putBoolean("night", now).apply() } }

    private fun rule(sleep: Sleep): AutomaticZenRule {
        val people = when (sleep.who) { Who.Starred, Who.Favourites -> ZenPolicy.PEOPLE_TYPE_STARRED; Who.Everyone -> ZenPolicy.PEOPLE_TYPE_ANYONE; else -> ZenPolicy.PEOPLE_TYPE_NONE }
        // What the person starts, such as music to fall asleep, still plays.
        val policy = ZenPolicy.Builder().disallowAllSounds().allowAlarms(true).allowMedia(true).allowCalls(people).allowRepeatCallers(sleep.who == Who.Starred || sleep.who == Who.Twice).build()
        val filter = if (sleep.quiet) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL
        val page = ComponentName(app, ClockActivity::class.java)
        if (Build.VERSION.SDK_INT >= 35) return AutomaticZenRule.Builder("Sleep", link).setConfigurationActivity(page).setInterruptionFilter(filter).setZenPolicy(policy).setType(AutomaticZenRule.TYPE_BEDTIME)
            .setDeviceEffects(ZenDeviceEffects.Builder().setShouldDisplayGrayscale(sleep.grey).build()).setEnabled(sleep.on).build()
        return AutomaticZenRule("Sleep", null, page, link, policy, filter, sleep.on)
    }

    /** Before Android 15 only a part of the system may do this. The colours of the person come back in the morning. */
    private fun grey(now: Boolean) {
        if (Build.VERSION.SDK_INT >= 35 || !own(app)) return
        val was = app.kept.getString("colours", null)
        val settings = app.contentResolver
        if (now && was == null) {
            app.kept.edit().putString("colours", "${Settings.Secure.getInt(settings, SWITCH, 0)} ${Settings.Secure.getInt(settings, KIND, -1)}").apply()
            Settings.Secure.putInt(settings, KIND, 0); Settings.Secure.putInt(settings, SWITCH, 1)
        } else if (!now && was != null) {
            val (switch, kind) = was.split(' ').map { it.toInt() }
            Settings.Secure.putInt(settings, SWITCH, switch); Settings.Secure.putInt(settings, KIND, kind)
            app.kept.edit().remove("colours").apply()
        }
    }

    companion object {
        private const val SWITCH = "accessibility_display_daltonizer_enabled"
        private const val KIND = "accessibility_display_daltonizer"
        private fun own(context: Context) = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
        fun canGrey(context: Context) = Build.VERSION.SDK_INT >= 35 || own(context)
    }
}
