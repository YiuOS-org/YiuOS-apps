package org.yiuos.clock

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import android.text.format.DateFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZonedDateTime

class ClockApp : Application() {
    val scope = MainScope()
    /** Tests set another time. */
    var time: () -> ZonedDateTime = { ZonedDateTime.now() }
    var counter: () -> Long = { SystemClock.elapsedRealtime() }

    /** Can be read before the phone is unlocked, so alarms ring after a restart in the night too. */
    val safe: Context by lazy { createDeviceProtectedStorageContext() }
    val kept by lazy { safe.getSharedPreferences("kept", MODE_PRIVATE) }
    val cities by lazy { Cities(resources.openRawResource(R.raw.cities).bufferedReader().use { it.readText() }) }
    val model by lazy { ClockModel(Shelf(safe.filesDir), scope, Dispatchers.IO.limitedParallelism(1), { time() }, { counter() }, { Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, 0) }) { changed() } }
    private val night by lazy { Quiet(this) }
    val quietNow get() = night.on
    val h24 get() = model.state.options.h24 ?: DateFormat.is24HourFormat(this)

    private var drawing: Job? = null
    private var seen = false
    private var ready = false
    private val messages get() = getSystemService(NotificationManager::class.java)
    private var told = emptySet<String>()

    override fun onCreate() {
        super.onCreate()
        fun channel(id: String, name: String, how: Int) = messages.createNotificationChannel(NotificationChannel(id, name, how).apply { setSound(null, null); enableVibration(false) })
        channel(RINGS, "Ringing alarms and timers", NotificationManager.IMPORTANCE_HIGH)
        channel(SOON, "Before alarms, bedtime and missed alarms", NotificationManager.IMPORTANCE_DEFAULT)
        channel(RUNS, "Running timers and stopwatch", NotificationManager.IMPORTANCE_LOW)
        told = messages.activeNotifications.mapNotNull { it.tag }.filter { it.startsWith("timer ") || it.startsWith("snooze ") || it == "watch" }.toSet()
        ready = true
        changed()
        tidy()
    }

    /** Own sounds that no alarm uses any more. A fresh one may belong to an alarm that is not saved yet. */
    private fun tidy() {
        val used = model.state.run { alarms.map { it.tone.sound } + sleep.tone.sound + options.timer.sound }
        safe.filesDir.listFiles { file -> file.name.startsWith("own ") && file.name !in used && file.lastModified() < System.currentTimeMillis() - 86_400_000 }?.forEach { it.delete() }
    }

    private fun changed() {
        if (!ready) return
        plan(); tell(); night.set(model)
        RingService.running?.update()
        // Widgets are drawn once after a burst of changes.
        if (drawing?.isActive != true) drawing = scope.launch { delay(250); Widgets.draw(this@ClockApp) }
    }

    /** The person may have allowed something in the settings of the phone. */
    fun settingsSeen() = night.set(model)

    /** Whether the person looks at Clock. Then the messages about running timers are not needed. */
    fun seen(on: Boolean) { seen = on; tell(); if (on) FloatService.stop(this) else FloatService.start(this) }

    // Waking

    private fun wakes(action: String, id: Long? = null) = Intent(this, Wakes::class.java).setAction(action).apply { if (id != null) data = Uri.fromParts("yiuclock", "$id", null) }
    fun send(action: String, id: Long? = null): PendingIntent = PendingIntent.getBroadcast(this, 0, wakes(action, id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun open(what: String): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, ClockActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromParts("yiuclock", what, null)).putExtra("open", what).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Two alarms at Android: one for the next time that something rings, which the phone shows too, and one for everything else. */
    fun plan() {
        val alarms = getSystemService(AlarmManager::class.java)
        val exact = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
        val next = model.next()?.at?.toInstant()?.toEpochMilli()
        val ring = send(RING)
        when {
            next == null -> alarms.cancel(ring)
            exact -> alarms.setAlarmClock(AlarmManager.AlarmClockInfo(next, open("Alarms")), ring)
            else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, ring)
        }
        val at = model.tasks().firstOrNull()?.at?.toInstant()?.toEpochMilli()
        val task = PendingIntent.getBroadcast(this, 0, wakes(TASK).putExtra("at", at ?: 0), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        when {
            at == null -> alarms.cancel(task)
            exact -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, task)
            else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, task)
        }
    }

    /** Does what is due. [since] is the moment that Clock wanted to wake for. */
    fun wake(since: Long? = null) {
        val now = time()
        val tasks = since?.let { from -> model.tasks(Instant.ofEpochMilli(from - 1).atZone(now.zone)).filter { it.kind != Kind.Timer && !it.at.isAfter(now) } }.orEmpty()
        val woke = model.wake()
        for (task in tasks) when (task.kind) {
            Kind.Early -> model.find(task.alarm)?.let { alarm -> model.ringsAt(alarm)?.let { early(alarm, it) } }
            Kind.Bed -> bed()
            Kind.Light -> if (!getSystemService(PowerManager::class.java).isInteractive) light()
            else -> Unit
        }
        for (alarm in woke.missed) missed(alarm)
        for (alarm in woke.rings) messages.cancel("early ${alarm.id}", 0)
        if (woke.rings.isNotEmpty() || woke.timers.isNotEmpty()) {
            if (woke.rings.isNotEmpty()) { messages.cancel("light", 0); refreshWeather() }
            startForegroundService(Intent(this, RingService::class.java))
        }
        plan(); tell(); night.set(model)
    }

    // Messages

    fun message(channel: String, title: String, text: String?): Notification.Builder =
        Notification.Builder(this, channel).setSmallIcon(R.drawable.notification).setColor(0xFFB53E0C.toInt()).setContentTitle(title).setContentText(text).setVisibility(Notification.VISIBILITY_PUBLIC)
    fun button(name: String, action: String, id: Long? = null): Notification.Action = Notification.Action.Builder(null, name, send(action, id)).build()

    private fun early(alarm: Alarm, at: ZonedDateTime) = messages.notify("early ${alarm.id}", 0, message(SOON, "${alarm.name.ifBlank { "Alarm" }} at ${Say.time(at, h24)}", "Rings in ${Say.until(at, time())}")
        .setCategory(Notification.CATEGORY_REMINDER).setContentIntent(open("Alarms")).setAutoCancel(true).setTimeoutAfter((at.toInstant().toEpochMilli() - time().toInstant().toEpochMilli()).coerceAtLeast(1000)).addAction(button("Skip it", SKIP, alarm.id)).build())

    private fun bed() = model.state.sleep.run {
        messages.notify("bed", 0, message(SOON, "Bedtime at ${Say.time(bed / 60, bed % 60, h24)}", "For ${Say.long(long)} of sleep until ${Say.time(up / 60, up % 60, h24)}").setCategory(Notification.CATEGORY_REMINDER).setContentIntent(open("sleep")).setAutoCancel(true).setTimeoutAfter(3 * 3_600_000).build())
    }

    /** Android opens the light itself when the phone is not in use. */
    private fun light() = messages.notify("light", 0, message(RINGS, "Light before your alarm", "Tap to stop it").setCategory(Notification.CATEGORY_ALARM).setTimeoutAfter(11 * 60_000).setAutoCancel(true)
        .setFullScreenIntent(PendingIntent.getActivity(this, 0, Intent(this, LightActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE), true).build())

    fun missed(alarm: Alarm) = messages.notify("missed ${alarm.id}", 0, message(SOON, "You missed an alarm", "${alarm.name.ifBlank { "Alarm" }}, ${Say.time(alarm.hour, alarm.minute, h24)}").setContentIntent(open("Alarms")).setAutoCancel(true).build())
    fun over(timer: Timer) = messages.notify("over ${timer.id}", 0, message(SOON, timer.name, "This timer is over").setContentIntent(open("Timer")).setAutoCancel(true).build())

    /** Snoozed alarms, and timers that run while Clock is not open. */
    private fun tell() {
        val now = HashMap<String, Notification>()
        for (snooze in model.state.snoozes) {
            val alarm = model.find(snooze.alarm)?.takeIf { model.snoozed(it.id) != null } ?: continue
            now["snooze ${alarm.id}"] = message(RUNS, alarm.name.ifBlank { "Alarm" }, "Rings again at ${Say.time(Instant.ofEpochMilli(snooze.at).atZone(time().zone), h24)}").setCategory(Notification.CATEGORY_ALARM).setOngoing(true).setContentIntent(open("Alarms")).addAction(button("Stop", END_SNOOZE, alarm.id)).build()
        }
        if (!seen) {
            val tick = counter()
            for (timer in model.state.timers) if (!timer.rung) now["timer ${timer.id}"] = message(RUNS, timer.name, if (timer.runs) "Timer" else "Paused, ${Say.timer(timer.left(tick))} left").setCategory(Notification.CATEGORY_PROGRESS).setOngoing(timer.runs).setOnlyAlertOnce(true).setContentIntent(open("Timer")).apply {
                if (timer.runs) setWhen(System.currentTimeMillis() + timer.left(tick)).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true) else setShowWhen(false)
            }.addAction(button(if (timer.runs) "Pause" else "Go on", FLIP, timer.id)).addAction(button("+1 min", MORE, timer.id)).addAction(button("Delete", END, timer.id)).build()
            val watch = model.state.watch
            if (watch.runs) now["watch"] = message(RUNS, "Stopwatch", if (watch.laps.isEmpty()) "Running" else "Lap ${watch.laps.size + 1}").setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open("Stopwatch")).setWhen(System.currentTimeMillis() - watch.ms(tick)).setShowWhen(true).setUsesChronometer(true)
                .addAction(button("Lap", LAP)).addAction(button("Stop", HALT)).build()
        }
        for (old in told - now.keys) messages.cancel(old, 0)
        for ((tag, message) in now) messages.notify(tag, 0, message)
        told = now.keys.toSet()
    }

    // The weather, only after the person has said yes

    private var asking = false
    fun refreshWeather() {
        val now = time().toInstant().toEpochMilli()
        val home = cities.home(time().zone)
        val all = (listOf(home) + model.state.cities.mapNotNull { cities[it] }).filter { !it.lat.isNaN() }.distinctBy { it.key }
        if (model.state.options.weather != true || asking || all.isEmpty() || all.all { city -> model.weather[city.key]?.let { now - it.read < 30 * 60_000 } == true }) return
        asking = true
        scope.launch {
            val new = try { withContext(Dispatchers.IO) { fetch(Weather.link(all))?.let { Weather.read(it, all.map { city -> city.key }, now) } } } finally { asking = false }
            model.noWeather = new == null
            if (new != null && model.state.options.weather == true) model.weather = new + listOfNotNull(new[home.key]?.let { "here" to it })
        }
    }

    private fun fetch(link: String): String? = try {
        val line = URL(link).openConnection() as HttpURLConnection
        // Without this, Android would tell the model of the phone.
        line.setRequestProperty("User-Agent", "YiuOS"); line.connectTimeout = 10_000; line.readTimeout = 10_000; line.useCaches = false
        try { if (line.responseCode == 200) line.inputStream.use { it.readNBytesOrLess(200_000) } else null } finally { line.disconnect() }
    } catch (_: IOException) { null } catch (_: SecurityException) { null }

    private fun java.io.InputStream.readNBytesOrLess(most: Int): String { val out = java.io.ByteArrayOutputStream(); val part = ByteArray(8192); while (out.size() < most) { val n = read(part); if (n < 0) break; out.write(part, 0, n) }; return out.toString("UTF-8") }

    companion object {
        const val RINGS = "rings"; const val SOON = "soon"; const val RUNS = "runs"
        private const val ME = "org.yiuos.clock."
        const val RING = ME + "RING"; const val TASK = ME + "TASK"
        const val SNOOZE = ME + "SNOOZE"; const val STOP = ME + "STOP"; const val END_SNOOZE = ME + "END_SNOOZE"; const val SKIP = ME + "SKIP"
        const val FLIP = ME + "FLIP"; const val MORE = ME + "MORE"; const val END = ME + "END"; const val LAP = ME + "LAP"; const val HALT = ME + "HALT"
        const val SWITCH = ME + "SWITCH"; const val PLACED = ME + "PLACED"
    }
}

/** Wakes at the right time, after a restart, when someone sets the clock, and for the buttons in messages and widgets. */
class Wakes : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as ClockApp
        val model = app.model
        val what = intent.data?.schemeSpecificPart
        val id = what?.toLongOrNull()
        when (intent.action) {
            ClockApp.RING -> app.wake()
            ClockApp.TASK -> app.wake(intent.getLongExtra("at", 0).takeIf { it > 0 } ?: app.time().toInstant().toEpochMilli())
            ClockApp.SNOOZE -> if (model.ring != null) model.snooze()
            ClockApp.STOP -> if (model.ring != null) model.stop() else model.stopTimers()
            ClockApp.END_SNOOZE -> (if (id != null) listOf(id) else model.state.snoozes.map { it.alarm }).forEach(model::unsnooze)
            ClockApp.SKIP -> id?.let { if (model.find(it)?.skip == null) model.skip(it); context.getSystemService(NotificationManager::class.java).cancel("early $it", 0) }
            ClockApp.FLIP -> id?.let(model::flip); ClockApp.MORE -> id?.let(model::more); ClockApp.END -> id?.let(model::end)
            ClockApp.LAP -> model.watch { if (runs) lap(it) else this }; ClockApp.HALT -> model.watch { stop(it) }
            ClockApp.SWITCH -> when {
                what == null -> Unit
                what.startsWith("group ") -> model.switch(what.drop(6).toLongOrNull() ?: return)
                what.startsWith("alarm ") -> model.find(what.drop(6).toLongOrNull() ?: return)?.let { model.set(it.id, !it.on) }
            }
            // Home put a widget down after "Put on Home".
            ClockApp.PLACED -> what?.let { Widgets.choose(app, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0), it) }
            Intent.ACTION_TIME_CHANGED -> { model.clockSet(); app.wake() }
            else -> app.wake()
        }
        finish(app)
    }
}

/** Android may stop the app after a receiver, so everything is saved and drawn first. */
fun BroadcastReceiver.finish(app: ClockApp) {
    val pending = goAsync()
    app.scope.launch { try { app.model.flush(); Widgets.draw(app) } finally { pending?.finish() } }
}

/** Widgets are only there after the phone was unlocked once. */
val Context.unlocked get() = getSystemService(UserManager::class.java)?.isUserUnlocked != false
