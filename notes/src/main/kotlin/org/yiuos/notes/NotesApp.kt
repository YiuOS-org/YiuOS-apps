package org.yiuos.notes

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class NotesApp : Application() {
    val scope = MainScope()
    val model by lazy { NotesModel(Shelf(filesDir), Settings(this), scope, Dispatchers.IO.limitedParallelism(1)) { changed() } }
    private var drawing: Job? = null
    private var planned: Long? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH))
        model.tidy()
        plan()
    }

    private fun changed() {
        plan()
        // Widgets are drawn once after a burst of changes.
        if (drawing?.isActive != true) drawing = scope.launch { delay(250); NotesWidget.draw(this@NotesApp) }
    }

    /** One alarm, for the reminder that comes first. */
    fun plan(again: Boolean = false) {
        val next = model.nextReminder()
        if (next == planned && !again) return
        planned = next
        val alarms = getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(this, 0, Intent(this, Reminders::class.java).setAction(DUE), PendingIntent.FLAG_IMMUTABLE)
        when {
            next == null -> alarms.cancel(intent)
            Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms() -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
            else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
        }
    }

    /** Shows the reminders whose time has come. */
    fun remind() {
        val messages = getSystemService(NotificationManager::class.java)
        for (note in model.due()) {
            val text = when {
                note.locked -> "Open Notes to read it."
                note.items != null -> note.items.filter { !it.done }.joinToString(", ") { it.text }.ifEmpty { note.count }
                else -> note.text.trim()
            }
            messages.notify(
                note.id, 0,
                Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.notification).setColor(0xFFB53E0C.toInt()).setContentTitle(note.name).setContentText(text)
                    .setStyle(Notification.BigTextStyle().bigText(text)).setCategory(Notification.CATEGORY_REMINDER).setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setAutoCancel(true).setContentIntent(open(this, note.id)).build(),
            )
        }
        plan()
    }

    companion object {
        private const val CHANNEL = "reminders"
        const val DUE = "org.yiuos.notes.DUE"

        /** Opens a note, or "new note" and "new list". */
        fun open(context: Context, what: String): PendingIntent = PendingIntent.getActivity(
            context, 0, Intent(context, NotesActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromParts("yiunotes", what, null)).putExtra("open", what).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/** Wakes for reminders, and after a restart or a change of the clock, when Android forgets alarms. */
class Reminders : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as NotesApp
        app.remind()
        app.plan(again = true)
        finish(app)
    }
}

/** Android may stop the app after a receiver, so everything is saved and drawn first. */
fun BroadcastReceiver.finish(app: NotesApp) {
    val pending = goAsync()
    app.scope.launch { try { app.model.flush(); NotesWidget.draw(app) } finally { pending?.finish() } }
}
