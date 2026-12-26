package org.yiuos.notes

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.style.StrikethroughSpan
import android.view.View
import android.widget.RemoteViews

/** A note on the home screen. Things of a checklist can be ticked there. */
class NotesWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = draw(context.applicationContext as NotesApp)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = draw(context.applicationContext as NotesApp)
    override fun onDeleted(context: Context, ids: IntArray) { kept(context).edit().apply { ids.forEach { remove("$it") } }.apply() }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as NotesApp
        val note = intent.data?.schemeSpecificPart
        when (intent.action) {
            TICK -> { app.model.tick(note ?: return, intent.getLongExtra("item", -1)); finish(app) }
            // Home put a widget down after "Show on Home".
            PLACED -> choose(app, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0), note ?: return)
            else -> super.onReceive(context, intent)
        }
    }

    companion object {
        private const val TICK = "org.yiuos.notes.TICK"
        private const val PLACED = "org.yiuos.notes.PLACED"
        private fun kept(context: Context) = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)

        fun choose(app: NotesApp, widget: Int, note: String) {
            if (widget == 0) return
            kept(app).edit().putString("$widget", note).apply()
            draw(app)
        }

        /** Asks the home screen to put [note] down. False if it cannot do that. */
        fun offer(context: Context, note: String): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            if (!manager.isRequestPinAppWidgetSupported) return false
            val placed = Intent(context, NotesWidget::class.java).setAction(PLACED).setData(Uri.fromParts("yiunotes", note, null))
            // Android adds the number of the widget, so this one intent must be open to changes.
            val back = PendingIntent.getBroadcast(context, 0, placed, PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            return manager.requestPinAppWidget(ComponentName(context, NotesWidget::class.java), null, back)
        }

        fun draw(app: NotesApp) {
            val manager = AppWidgetManager.getInstance(app) ?: return
            for (id in manager.getAppWidgetIds(ComponentName(app, NotesWidget::class.java))) {
                val note = kept(app).getString("$id", null)?.let(app.model::find)?.takeIf { it.binned == null }
                val height = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).takeIf { it > 0 } ?: 300
                manager.updateAppWidget(id, views(app, id, note, height))
            }
        }

        /** [height] is in dp. As many things are shown as fit, and what is left to do comes first. */
        fun views(app: Context, widget: Int, note: Note?, height: Int): RemoteViews {
            val views = RemoteViews(app.packageName, R.layout.widget)
            views.removeAllViews(R.id.rows)
            views.setViewVisibility(R.id.text, View.GONE)
            if (note == null || note.locked) {
                views.setTextViewText(R.id.title, note?.name ?: "Choose a note")
                views.setTextViewText(R.id.count, if (note == null) "Tap to pick one" else "Tap to open Notes")
                views.setViewVisibility(R.id.add, View.GONE)
                views.setOnClickPendingIntent(android.R.id.background, if (note != null) NotesApp.open(app, note.id) else PendingIntent.getActivity(
                    app, widget, Intent(app, WidgetChoice::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ))
                return views
            }
            val open = NotesApp.open(app, note.id)
            views.setOnClickPendingIntent(android.R.id.background, open)
            views.setTextViewText(R.id.title, note.name)
            views.setViewVisibility(R.id.count, if (note.items == null) View.GONE else View.VISIBLE)
            views.setViewVisibility(R.id.add, if (note.items == null) View.GONE else View.VISIBLE)
            if (note.items == null) {
                views.setViewVisibility(R.id.text, View.VISIBLE)
                views.setTextViewText(R.id.text, (if (note.title.isBlank()) note.text.trim().substringAfter('\n', "") else note.text).trim().take(1500))
                return views
            }
            views.setTextViewText(R.id.count, note.count)
            views.setOnClickPendingIntent(R.id.add, open)
            views.setContentDescription(R.id.add, "Add to ${note.name}")
            val all = note.items.sortedBy { it.done }
            val room = ((height - HEAD) / ROW).coerceIn(1, 20)
            val shown = if (all.size > room) all.take(room - 1) else all
            for (item in shown) views.addView(R.id.rows, RemoteViews(app.packageName, R.layout.widget_row).apply {
                setImageViewResource(R.id.box, if (item.done) R.drawable.box_done else R.drawable.box)
                setTextViewText(R.id.name, if (item.done) SpannableString(item.text).apply { setSpan(StrikethroughSpan(), 0, length, 0) } else item.text)
                setTextColor(R.id.name, app.getColor(if (item.done) R.color.muted else R.color.ink))
                setContentDescription(R.id.row, "${if (item.done) "Untick" else "Tick"} ${item.text}")
                val tick = Intent(app, NotesWidget::class.java).setAction(TICK).setData(Uri.fromParts("yiunotes", note.id, "${item.id}")).putExtra("item", item.id)
                setOnClickPendingIntent(R.id.row, PendingIntent.getBroadcast(app, 0, tick, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            })
            if (shown.size < all.size) views.addView(R.id.rows, RemoteViews(app.packageName, R.layout.widget_more).apply { setTextViewText(R.id.name, "${all.size - shown.size} more"); setOnClickPendingIntent(R.id.name, open) })
            return views
        }

        private const val HEAD = 70
        private const val ROW = 48
    }
}
