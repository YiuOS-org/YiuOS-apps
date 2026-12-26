package org.yiuos.clock

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import java.time.ZonedDateTime

object Widgets {
    abstract class One : AppWidgetProvider() {
        override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = draw(context.applicationContext as ClockApp)
        override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = draw(context.applicationContext as ClockApp)
        override fun onDeleted(context: Context, ids: IntArray) { kept(context).edit().apply { ids.forEach { remove("$it") } }.apply() }
    }
    class Hours : One()
    class Hands : One()
    class Alarms : One()
    class World : One()
    class Timers : One()

    private fun kept(context: Context) = (context.applicationContext as ClockApp).safe.getSharedPreferences("widgets", Context.MODE_PRIVATE)
    /** What the alarm widget [widget] shows: "alarm 3", "group 2", or null for the next alarm. */
    fun target(context: Context, widget: Int): String? = kept(context).getString("$widget", null)
    fun choose(app: ClockApp, widget: Int, target: String) { if (widget != 0) { kept(app).edit().putString("$widget", target).apply(); draw(app) } }

    /** Asks the home screen to put a widget down. False if it cannot do that. */
    fun offer(app: ClockApp, what: String): Boolean {
        val manager = AppWidgetManager.getInstance(app) ?: return false
        if (!manager.isRequestPinAppWidgetSupported) return false
        val kind = when (what) { "clock" -> Hours::class.java; "world" -> World::class.java; "timer" -> Timers::class.java; else -> Alarms::class.java }
        val placed = Intent(app, Wakes::class.java).setAction(ClockApp.PLACED).setData(Uri.fromParts("yiuclock", what, null))
        // Android adds the number of the widget, so this one intent must be open to changes.
        val back = PendingIntent.getBroadcast(app, 0, placed, PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return manager.requestPinAppWidget(ComponentName(app, kind), null, back)
    }

    fun draw(app: ClockApp) {
        if (!app.unlocked) return
        val manager = AppWidgetManager.getInstance(app) ?: return
        fun each(kind: Class<out One>, views: (Int) -> RemoteViews) { for (id in manager.getAppWidgetIds(ComponentName(app, kind))) manager.updateAppWidget(id, views(id)) }
        each(Hours::class.java) { clock(app) }
        each(Hands::class.java) { hands(app) }
        each(Alarms::class.java) { alarm(app, it, target(app, it)) }
        each(World::class.java) { world(app, manager.getAppWidgetOptions(it).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { w -> w > 0 } ?: 320) }
        each(Timers::class.java) { timer(app) }
    }

    private fun views(app: ClockApp, layout: Int, open: String) = RemoteViews(app.packageName, layout).apply { setOnClickPendingIntent(android.R.id.background, app.open(open)) }
    private fun day(at: ZonedDateTime, now: ZonedDateTime) = when (java.time.temporal.ChronoUnit.DAYS.between(now.toLocalDate(), at.toLocalDate())) { 0L -> "Today"; 1L -> "Tomorrow"; in 2..6 -> Say.name(at.dayOfWeek); else -> Say.day(at.toLocalDate()).substringAfter(", ") }
    /** The person may have chosen another way to write the time than the phone. */
    private fun RemoteViews.format(app: ClockApp, id: Int) { app.model.state.options.h24?.let { val how = if (it) "HH:mm" else "h:mm a"; setCharSequence(id, "setFormat12Hour", how); setCharSequence(id, "setFormat24Hour", how) } }

    fun clock(app: ClockApp) = views(app, R.layout.widget_clock, "Alarms").apply {
        format(app, R.id.time)
        val next = app.model.next()
        setViewVisibility(R.id.day, if (next == null) View.GONE else View.VISIBLE)
        if (next != null) setTextViewText(R.id.day, "Alarm ${day(next.at, app.time()).let { if (it == "Today") "" else "$it " }}${Say.time(next.at, app.h24)}")
    }

    fun hands(app: ClockApp) = views(app, R.layout.widget_hands, "Alarms")

    fun alarm(app: ClockApp, @Suppress("UNUSED_PARAMETER") widget: Int, target: String?): RemoteViews {
        val model = app.model
        val id = target?.substringAfter(' ')?.toLongOrNull()
        val group = if (target?.startsWith("group ") == true) model.state.groups.find { it.id == id } else null
        val alarm = if (target?.startsWith("alarm ") == true && id != null) model.find(id) else null
        val views = views(app, R.layout.widget_alarm, if (alarm != null) "alarm ${alarm.id}" else "Alarms")
        val among = when { group != null -> model.sorted(group.id); alarm != null -> listOf(alarm); else -> model.state.alarms + model.state.sleep.alarm }
        val next = among.mapNotNull { one -> model.ringsAt(one)?.let { one to it } }.minByOrNull { it.second.toInstant() }
        val shown = next?.first ?: if (group != null || alarm != null) among.firstOrNull() else null
        views.setTextViewText(R.id.title, when { group != null -> group.name.ifBlank { "Group" }; alarm != null -> alarm.name.ifBlank { "Alarm" }; else -> "Next alarm" })
        views.setTextViewText(R.id.time, shown?.let { Say.time(it.hour, it.minute, app.h24) } ?: "None")
        views.setTextViewText(R.id.day, next?.let { day(it.second, app.time()) } ?: if (shown != null) "Off" else "Tap to set one")
        val flips = (group != null || alarm != null) && shown != null
        views.setViewVisibility(R.id.flip, if (flips) View.VISIBLE else View.GONE)
        if (flips) {
            views.setImageViewResource(R.id.flip, if (next != null) R.drawable.switch_on else R.drawable.switch_off)
            views.setContentDescription(R.id.flip, "Turn ${group?.name ?: alarm?.name?.ifBlank { "the alarm" }} ${if (next != null) "off" else "on"}")
            views.setOnClickPendingIntent(R.id.flip, PendingIntent.getBroadcast(app, 0, Intent(app, Wakes::class.java).setAction(ClockApp.SWITCH).setData(Uri.fromParts("yiuclock", target, null)), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        return views
    }

    /** Four cities at most. Before Android 12 a widget cannot draw a clock face of another place, so the times are numbers there. */
    fun world(app: ClockApp, width: Int = 320): RemoteViews {
        val views = views(app, R.layout.widget_world, "World")
        val cities = app.model.state.cities.mapNotNull { app.cities[it] }.take((width / 76).coerceIn(1, 4))
        views.removeAllViews(R.id.rows)
        views.setViewVisibility(R.id.title, if (cities.isEmpty()) View.VISIBLE else View.GONE)
        for (city in cities) views.addView(R.id.rows, RemoteViews(app.packageName, R.layout.widget_city).apply {
            setTextViewText(R.id.name, city.name)
            setString(R.id.time, "setTimeZone", city.zone)
            format(app, R.id.time)
            if (Build.VERSION.SDK_INT >= 31) setString(R.id.face, "setTimeZone", city.zone)
        })
        return views
    }

    fun timer(app: ClockApp): RemoteViews {
        val views = views(app, R.layout.widget_timer, "Timer")
        val timers = app.model.state.timers
        // The one that is over first.
        val timer = timers.filter { it.runs }.minByOrNull { it.end ?: 0 } ?: timers.firstOrNull()
        val left = timer?.left(app.counter()) ?: 0
        val runs = timer?.runs == true
        views.setTextViewText(R.id.title, timer?.name ?: "No timer")
        views.setTextViewText(R.id.day, if (timer == null) "Tap to start one" else if (timers.size > 1) "and ${timers.size - 1} more" else if (runs) "Running" else if (timer.rung) "Time is up" else "Paused")
        views.setViewVisibility(R.id.count, if (runs) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.time, if (timer != null && !runs) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.flip, if (timer != null && !timer.rung) View.VISIBLE else View.GONE)
        if (timer == null) return views
        if (runs) { views.setChronometerCountDown(R.id.count, true); views.setChronometer(R.id.count, SystemClock.elapsedRealtime() + left, null, true) } else views.setTextViewText(R.id.time, if (timer.rung) "Done" else Say.timer(left))
        views.setImageViewResource(R.id.flip, if (runs) R.drawable.pause else R.drawable.play)
        views.setContentDescription(R.id.flip, "${if (runs) "Pause" else "Go on with"} ${timer.name}")
        views.setOnClickPendingIntent(R.id.flip, app.send(ClockApp.FLIP, timer.id))
        return views
    }
}
