package org.yiuos.calendar

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.RemoteViews
import java.time.DayOfWeek
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

object Widgets {
    abstract class One : AppWidgetProvider() {
        override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = (context.applicationContext as CalApp).let { draw(it); it.plan() }
        override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = draw(context.applicationContext as CalApp)
        override fun onDeleted(context: Context, ids: IntArray) { kept(context).edit().apply { ids.forEach { remove("$it") } }.apply() }
    }
    class Month : One()
    class Soon : One()
    class Count : One()
    class Date : One()
    private val all = listOf(Month::class.java, Soon::class.java, Count::class.java, Date::class.java)

    private fun kept(context: Context) = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)
    /** The number of the event that a widget counts down to, or null for the next one. */
    fun target(context: Context, widget: Int): Long? = kept(context).getString("$widget", null)?.toLongOrNull()
    fun choose(app: CalApp, widget: Int, target: String) { if (widget != 0) { kept(app).edit().putString("$widget", target).apply(); draw(app) } }
    fun any(app: CalApp): Boolean { val manager = AppWidgetManager.getInstance(app) ?: return false; return all.any { manager.getAppWidgetIds(ComponentName(app, it)).isNotEmpty() } }

    /** Asks the home screen to put a count down to [event]. False if it cannot do that. */
    fun offer(app: CalApp, event: String): Boolean {
        val manager = AppWidgetManager.getInstance(app) ?: return false
        if (!manager.isRequestPinAppWidgetSupported) return false
        // Android adds the number of the widget, so this one intent must be open to changes.
        val back = PendingIntent.getBroadcast(app, 0, Intent(app, Wakes::class.java).setAction(CalApp.PLACED).setData(Uri.fromParts("yiucal", event, null)), PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return manager.requestPinAppWidget(ComponentName(app, Count::class.java), null, back)
    }

    fun draw(app: CalApp) {
        val manager = AppWidgetManager.getInstance(app) ?: return
        fun each(kind: Class<out One>, views: (Int) -> RemoteViews) { for (id in manager.getAppWidgetIds(ComponentName(app, kind))) manager.updateAppWidget(id, views(id)) }
        each(Month::class.java) { month(app) }
        each(Soon::class.java) { soon(app, manager.getAppWidgetOptions(it).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { high -> high > 0 } ?: 190) }
        each(Count::class.java) { count(app, target(app, it)) }
        each(Date::class.java) { date(app) }
    }

    private fun views(app: CalApp, layout: Int, open: String) = RemoteViews(app.packageName, layout).apply { setOnClickPendingIntent(android.R.id.background, app.open(open)) }
    private fun way(shown: Shown) = if (shown.event.id > 0) "event ${shown.event.id} ${shown.key}" else "day ${shown.day}"

    fun month(app: CalApp): RemoteViews {
        val model = app.model; val today = model.today; val month = YearMonth.from(today); val first = model.state.options.first
        val from = month.atDay(1).with(TemporalAdjusters.previousOrSame(first)); val rows = ChronoUnit.DAYS.between(from, month.atEndOfMonth()).toInt() / 7 + 1
        val days = byDay(model.between(from, from.plusDays(rows * 7L - 1)), from, rows * 7)
        return views(app, R.layout.widget_month, "day $today").apply {
            setTextViewText(R.id.title, Words.name(month.month)); setOnClickPendingIntent(R.id.plus, app.open("new $today")); removeAllViews(R.id.rows)
            for (row in 0 until rows) {
                val line = RemoteViews(app.packageName, R.layout.widget_week)
                for (i in 0..6) {
                    val day = from.plusDays(row * 7L + i); val events = days[row * 7 + i]
                    val red = day.dayOfWeek >= DayOfWeek.SATURDAY || events.any { model.cal(it.event.cal)?.kind == Kind.Holidays }
                    val cell = RemoteViews(app.packageName, if (day == today) R.layout.widget_day_now else if (red) R.layout.widget_day_red else R.layout.widget_day)
                    if (YearMonth.from(day) == month) {
                        cell.setTextViewText(R.id.day, "${day.dayOfMonth}")
                        cell.setTextViewText(R.id.dots, SpannableStringBuilder().apply { for (color in events.mapNotNull { model.cal(it.event.cal)?.color }.distinct().take(3)) append("•", ForegroundColorSpan(color), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) })
                        cell.setContentDescription(R.id.day, "${Words.full(day)}, ${if (events.isEmpty()) "nothing" else Words.some(events.size, "event")}")
                        cell.setOnClickPendingIntent(R.id.cell, app.open("day $day"))
                    }
                    line.addView(R.id.week, cell)
                }
                addView(R.id.rows, line)
            }
        }
    }

    /** What still comes today, and then the next days. As many as fit. */
    fun soon(app: CalApp, high: Int): RemoteViews {
        val model = app.model; val now = app.time().toLocalDateTime(); val today = now.toLocalDate()
        val all = model.between(today, today.plusDays(30)).filter { it.lastDay >= today && !it.done && (it.event.allDay || it.late || it.end > now) }
        val day = maxOf(all.firstOrNull()?.day ?: today, today)
        return views(app, R.layout.widget_soon, "day $today").apply {
            setTextViewText(R.id.title, Words.day(day, today).let { if (it in setOf("Today", "Tomorrow")) it else Words.full(day) }); setViewVisibility(R.id.empty, if (all.isEmpty()) View.VISIBLE else View.GONE); removeAllViews(R.id.rows)
            for (one in all.sortedBy { maxOf(it.day, today) }.take(((high - 48) / 38).coerceIn(1, 12))) addView(R.id.rows, RemoteViews(app.packageName, R.layout.widget_event).apply {
                val on = maxOf(one.day, today); val time = if (one.event.allDay || one.late || one.day < today) "" else Words.time(one.start.toLocalTime(), app.h24)
                setInt(R.id.dot, "setColorFilter", model.cal(one.event.cal)?.color ?: 0xFFB53E0C.toInt()); setTextViewText(R.id.name, one.event.title)
                setTextViewText(R.id.time, if (on == day) time.ifEmpty { "All day" } else if (on < today.plusDays(7)) "${Words.name(on.dayOfWeek).take(3)} $time".trim() else "${on.dayOfMonth} ${Words.name(on.month).take(3)}")
                setOnClickPendingIntent(R.id.event, app.open(way(one)))
            })
        }
    }

    fun count(app: CalApp, target: Long?): RemoteViews {
        val model = app.model; val now = app.time().toLocalDateTime()
        fun next(event: Event) = event.times(now.toLocalDate(), now.toLocalDate().plusYears(2), app.time().zone).firstOrNull { it.end > now }
        val shown = target?.let(model::find)?.takeIf { it.binned == 0L }?.let { next(it) ?: model.shown(it, it.start) } ?: if (target == null) model.state.events.filter { it.count && it.binned == 0L }.mapNotNull(::next).minByOrNull { it.start } else null
        return views(app, R.layout.widget_count, shown?.let(::way) ?: "List").apply {
            if (shown == null) { setTextViewText(R.id.number, "0"); setTextViewText(R.id.words, "Open an event and turn on Count down"); return@apply }
            val days = ChronoUnit.DAYS.between(now.toLocalDate(), shown.day); val hours = ChronoUnit.HOURS.between(now, shown.start); val name = shown.event.title
            val (number, words) = when {
                days > 1 || days == 1L && (shown.event.allDay || hours >= 24) -> "$days" to "${if (days == 1L) "day" else "days"} until $name"
                shown.event.allDay && days == 0L -> "0" to "$name is today"
                shown.start > now -> if (hours > 0) "$hours" to "${if (hours == 1L) "hour" else "hours"} until $name" else Words.time(shown.start.toLocalTime(), app.h24) to name
                shown.end > now -> "Now" to name
                !shown.event.allDay && ChronoUnit.HOURS.between(shown.end, now) < 24 -> {
                    val minutes = ChronoUnit.MINUTES.between(shown.end, now); val many = if (minutes < 60) minutes else minutes / 60; val word = if (minutes < 60) "minute" else "hour"
                    "$many" to "$word${if (many == 1L) "" else "s"} since $name"
                }
                else -> "${-days}" to "${if (days == -1L) "day" else "days"} since $name"
            }
            setTextViewText(R.id.number, number); setTextViewText(R.id.words, words)
        }
    }

    fun date(app: CalApp) = app.model.today.let { today -> views(app, R.layout.widget_date, "day $today").apply { setTextViewText(R.id.title, Words.name(today.dayOfWeek)); setTextViewText(R.id.number, "${today.dayOfMonth}"); setContentDescription(R.id.number, Words.date(today)) } }
}
