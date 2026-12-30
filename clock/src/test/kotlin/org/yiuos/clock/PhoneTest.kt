package org.yiuos.clock

import android.Manifest
import android.app.AlarmManager
import android.app.AutomaticZenRule
import android.app.Notification
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.provider.AlarmClock
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.ZonedDateTime

/** What Clock asks of Android. */
@RunWith(RobolectricTestRunner::class)
class PhoneTest {
    private val app = RuntimeEnvironment.getApplication() as ClockApp
    private val model get() = app.model
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val messages = app.getSystemService(NotificationManager::class.java)
    private val daily = DayOfWeek.entries.toSet()
    @org.junit.Before fun phone() {
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider { org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(2000, 0) }
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        model.options { copy(h24 = true) }
    }
    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()
    private fun shown() = messages.activeNotifications.map { it.notification }
    private fun words() = shown().map { "${it.extras.getCharSequence(Notification.EXTRA_TITLE)}: ${it.extras.getCharSequence(Notification.EXTRA_TEXT)}" }
    private fun Notification.button(name: String) = actions.first { it.title == name }.actionIntent
    private fun set(time: ZonedDateTime) { app.time = { time }; model.clockSet() }
    /** Sets an alarm that is due now. */
    private fun due(alarm: Alarm = Alarm(0, 0, 0)): Long {
        // First far back: Clock does not ring again for the last ten minutes, which would count when the tests run just after noon.
        set(ZonedDateTime.now().withHour(9)); set(ZonedDateTime.now().withHour(12).withMinute(0).withSecond(0).withNano(0))
        val id = model.keep(alarm.copy(hour = 12, minute = 1))
        app.time = { ZonedDateTime.now().withHour(12).withMinute(1).withSecond(0).withNano(0) }
        return id
    }
    private fun wake(action: String = ClockApp.RING) { Wakes().onReceive(app, Intent(app, Wakes::class.java).setAction(action)); idle() }

    @Test fun asksOnlyForWhatItNeeds() {
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_RECEIVERS or PackageManager.GET_SERVICES or PackageManager.GET_ACTIVITIES or PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE)
        assertEquals(
            listOf("ACCESS_NOTIFICATION_POLICY", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_SPECIAL_USE", "FOREGROUND_SERVICE_SYSTEM_EXEMPTED", "INTERNET", "POST_NOTIFICATIONS", "RECEIVE_BOOT_COMPLETED", "SYSTEM_ALERT_WINDOW", "USE_EXACT_ALARM", "USE_FULL_SCREEN_INTENT", "VIBRATE", "WAKE_LOCK", "WRITE_SECURE_SETTINGS"),
            info.requestedPermissions!!.filter { it.startsWith("android.permission.") }.map { it.removePrefix("android.permission.") }.sorted(),
        )
        // Alarms ring before the phone is unlocked for the first time.
        for (part in info.receivers!!.toList() + info.services!! + info.activities!!.filter { "Ring" in it.name || "Light" in it.name }) if (part.name.startsWith("org.yiuos")) assertTrue(part.name, part.directBootAware)
        assertTrue(app.model.shelf.own("x").path.contains("user_de") || app.createDeviceProtectedStorageContext().filesDir == app.model.shelf.own("x").parentFile)
    }

    @Test fun tellsAndroidAboutTheNextAlarm() {
        val id = model.keep(Alarm(0, 6, 30, daily)); idle()
        assertEquals(model.next()!!.at.toInstant().toEpochMilli(), alarms.nextAlarmClock.triggerTime)
        model.set(id, false); idle(); assertNull(alarms.nextAlarmClock)
        model.start("Tea", 180); idle(); assertEquals(1, shadowOf(alarms).scheduledAlarms.size)
    }

    @Test fun ringsAndIsStopped() {
        val id = due(Alarm(0, 0, 0, name = "Bus", tone = Tone("birds", 50))); wake()
        assertEquals(RingService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        val service = Robolectric.buildService(RingService::class.java).create().startCommand(0, 1)
        val told = shadowOf(service.get()).lastForegroundNotification
        assertNotNull(told.fullScreenIntent); assertEquals("Bus", told.extras.getCharSequence(Notification.EXTRA_TITLE)); assertEquals(listOf("Snooze", "Stop"), told.actions.map { it.title })
        assertEquals("half as loud as the phone can", 4, app.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM))
        val page = Robolectric.buildActivity(RingActivity::class.java).create().start(); assertEquals("no banner over the ringing screen", ClockApp.RUNS, shadowOf(service.get()).lastForegroundNotification.channelId)
        page.stop(); assertEquals(ClockApp.RINGS, shadowOf(service.get()).lastForegroundNotification.channelId); page.destroy()
        wake(ClockApp.SNOOZE); assertNotNull(model.snoozed(id)); assertNull(model.ring); assertTrue(words().any { it.startsWith("Bus: Rings again at") })
        wake(ClockApp.END_SNOOZE); assertNull(model.snoozed(id)); assertFalse(model.find(id)!!.on); assertTrue(words().isEmpty())
        service.destroy()
    }

    @Test fun setsTheVolumeBack() {
        val audio = app.getSystemService(AudioManager::class.java); audio.setStreamVolume(AudioManager.STREAM_ALARM, 2, 0)
        val ringer = Ringer(app); ringer.play(Tone(volume = 100), true); assertEquals(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), audio.getStreamVolume(AudioManager.STREAM_ALARM)); ringer.stop(); assertEquals(2, audio.getStreamVolume(AudioManager.STREAM_ALARM))
    }

    @Test fun staysSilentWhenAsked() {
        val audio = app.getSystemService(AudioManager::class.java); audio.ringerMode = AudioManager.RINGER_MODE_SILENT
        assertTrue(Ringer.sounds(app, true)); assertFalse(Ringer.sounds(app, false)); audio.ringerMode = AudioManager.RINGER_MODE_NORMAL; assertTrue(Ringer.sounds(app, false))
        audio.mode = AudioManager.MODE_IN_CALL; assertFalse("only vibrates during a call", Ringer.sounds(app, true))
    }

    @Test fun tellsMissedAlarms() {
        due(Alarm(0, 0, 0, name = "Bus")); app.time = { ZonedDateTime.now().withHour(15).withMinute(0) }; wake(Intent.ACTION_BOOT_COMPLETED)
        assertEquals(listOf("You missed an alarm: Bus, 12:01"), words()); assertNull(shadowOf(app).nextStartedService)
    }

    @Test fun offersToSkip() {
        model.options { copy(early = 60) }; set(ZonedDateTime.now().withHour(10).withMinute(0).withSecond(0).withNano(0))
        val id = model.keep(Alarm(0, 12, 0, daily, name = "Lunch")); val task = model.tasks().first(); app.time = { ZonedDateTime.now().withHour(11).withMinute(0).withSecond(1).withNano(0) }
        Wakes().onReceive(app, Intent(app, Wakes::class.java).setAction(ClockApp.TASK).putExtra("at", task.at.toInstant().toEpochMilli())); idle()
        assertEquals(listOf("Lunch at 12:00: Rings in 1 h"), words()); shown()[0].button("Skip it").send(); idle(); assertNotNull(model.find(id)!!.skip); assertTrue(words().isEmpty())
    }

    @Test fun remindsOfBed() {
        set(ZonedDateTime.parse("2026-12-27T20:00+02:00[Europe/Athens]")); model.sleep { copy(on = true, quiet = false) }
        app.time = { ZonedDateTime.parse("2026-12-27T22:30+02:00[Europe/Athens]") }
        Wakes().onReceive(app, Intent(app, Wakes::class.java).setAction(ClockApp.TASK).putExtra("at", app.time().toInstant().toEpochMilli())); idle()
        assertEquals(listOf("Bedtime at 23:00: For 8 h of sleep until 07:00"), words())
    }

    @Test fun keepsTheNightQuiet() {
        shadowOf(messages).setNotificationPolicyAccessGranted(true)
        set(ZonedDateTime.parse("2026-12-27T23:30+02:00[Europe/Athens]")); model.sleep { copy(on = true, who = Who.Favourites) }; idle()
        val rule = messages.automaticZenRules.values.single() as AutomaticZenRule; assertTrue(rule.isEnabled); assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, rule.interruptionFilter)
        assertEquals(android.service.notification.ZenPolicy.PEOPLE_TYPE_STARRED, rule.zenPolicy!!.priorityCallSenders); assertTrue(app.quietNow)
        app.time = { ZonedDateTime.parse("2026-12-28T07:30+02:00[Europe/Athens]") }; wake(ClockApp.TASK); assertFalse(app.quietNow)
    }

    @Test fun ringsForTimers() {
        app.counter = { 1000 }; val id = model.start("Tea", 180); app.seen(false); idle(); assertTrue(words().any { it.startsWith("Tea:") }); app.counter = { 181_000 }; wake(ClockApp.TASK)
        assertEquals("Tea", model.done.single().name); val service = Robolectric.buildService(RingService::class.java).create().startCommand(0, 1)
        assertEquals("Tea", shadowOf(service.get()).lastForegroundNotification.extras.getCharSequence(Notification.EXTRA_TITLE)); wake(ClockApp.STOP); assertNull(model.timer(id)); service.destroy()
    }

    @Test fun answersOtherApps() {
        Robolectric.buildActivity(AskActivity::class.java, Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, 7).putExtra(AlarmClock.EXTRA_MINUTES, 45).putExtra(AlarmClock.EXTRA_MESSAGE, "Run").putExtra(AlarmClock.EXTRA_SKIP_UI, true).putExtra(AlarmClock.EXTRA_DAYS, arrayListOf(java.util.Calendar.SUNDAY, java.util.Calendar.MONDAY))).create()
        model.state.alarms.single().run { assertEquals(7 to 45, hour to minute); assertEquals("Run", name); assertEquals(setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY), days); assertTrue(on) }
        assertNull(shadowOf(app).nextStartedActivity)
        Robolectric.buildActivity(AskActivity::class.java, Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, 90).putExtra(AlarmClock.EXTRA_SKIP_UI, true)).create(); assertEquals(90_000, model.state.timers.single().all)
        Robolectric.buildActivity(AskActivity::class.java, Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, 99)).create(); assertEquals("nonsense is not kept", 1, model.state.alarms.size)
        val day = java.time.LocalDate.now().plusDays(40); Robolectric.buildActivity(AskActivity::class.java, Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, 8).putExtra("org.yiuos.clock.DATE", "$day")).create(); assertEquals(setOf(day), model.state.alarms.last().dates)
    }

    // Widgets

    private fun View.all(): List<String> = when { visibility != View.VISIBLE -> emptyList(); this is TextView && this !is android.widget.TextClock && this !is android.widget.Chronometer -> listOf("$text"); this is android.view.ViewGroup -> (0 until childCount).flatMap { getChildAt(it).all() }; else -> emptyList() }
    private fun show(views: android.widget.RemoteViews) = views.apply(app, FrameLayout(app))

    @Test @Config(sdk = [29, 36]) fun drawsWidgets() {
        set(ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]"))
        val group = model.group("Work"); val id = model.keep(Alarm(0, 6, 30, DayOfWeek.entries.take(5).toSet(), group = group)); model.keep(Alarm(0, 14, 0, daily, name = "Medicine"))
        assertEquals(listOf("Work", "06:30", "Monday"), show(Widgets.alarm(app, 1, "group $group")).all().filter { it.isNotBlank() }); assertEquals(listOf("Next alarm", "14:00", "Today"), show(Widgets.alarm(app, 1, null)).all().filter { it.isNotBlank() })
        show(Widgets.alarm(app, 1, "group $group")).findViewById<View>(R.id.flip).performClick(); idle(); assertFalse(model.find(id)!!.on)
        assertEquals(listOf("Work", "06:30", "Off"), show(Widgets.alarm(app, 1, "group $group")).all().filter { it.isNotBlank() }); assertEquals("a deleted one", listOf("Next alarm", "14:00", "Today"), show(Widgets.alarm(app, 1, "alarm 99")).all().filter { it.isNotBlank() })
        model.city("Tokyo, Japan"); assertTrue(show(Widgets.world(app)).all().containsAll(listOf("Tokyo")))
        assertTrue(show(Widgets.timer(app)).all().contains("No timer")); model.start("Pasta", 600); assertTrue(show(Widgets.timer(app)).all().contains("Pasta")); show(Widgets.timer(app)).findViewById<View>(R.id.flip).performClick(); idle(); assertFalse(model.state.timers.single().runs)
        show(Widgets.clock(app)); show(Widgets.hands(app))
    }

    @Test @Config(sdk = [29, 36], qualifiers = "xhdpi") @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE) fun paintsWidgets() {
        set(ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]"))
        val group = model.group("Work"); model.keep(Alarm(0, 6, 30, DayOfWeek.entries.take(5).toSet(), group = group)); model.start("Pasta", 600)
        val all = listOf("clock" to Widgets.clock(app), "hands" to Widgets.hands(app), "alarm" to Widgets.alarm(app, 1, "group $group"), "timer" to Widgets.timer(app)).toMutableList()
        listOf("London, United Kingdom", "New York, United States", "Tokyo, Japan").forEach(model::city); all += "world" to Widgets.world(app)
        assertEquals(3, model.state.cities.mapNotNull { app.cities[it] }.size)
        for ((name, views) in all) {
            val view = show(views); val (w, h) = if (name == "hands") 340 to 340 else 640 to 250
            view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); view.layout(0, 0, w, h)
            val picture = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888); android.graphics.Canvas(picture).apply { drawColor(0xFF7A8AA0.toInt()); view.draw(this) }
            java.io.File("build/screens/widget-$name-${android.os.Build.VERSION.SDK_INT}.png").apply { parentFile!!.mkdirs() }.outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun remembersWhatAWidgetShows() { Widgets.choose(app, 5, "alarm 1"); assertEquals("alarm 1", Widgets.target(app, 5)); Widgets.Alarms().onDeleted(app, intArrayOf(5)); assertNull(Widgets.target(app, 5)) }
}
