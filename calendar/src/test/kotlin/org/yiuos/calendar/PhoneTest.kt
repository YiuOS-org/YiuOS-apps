package org.yiuos.calendar

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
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
import org.yiuos.shared.Safe
import java.time.LocalDateTime
import java.time.MonthDay
import java.time.ZonedDateTime

/** What Calendar asks of Android. */
@RunWith(RobolectricTestRunner::class)
class PhoneTest {
    private val app = RuntimeEnvironment.getApplication() as CalApp
    private val model get() = app.model
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val messages = app.getSystemService(NotificationManager::class.java)
    @org.junit.Before fun phone() {
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true); org.robolectric.shadows.ShadowSettings.set24HourTimeFormat(true)
        app.safe = object : Safe { override fun close(text: String) = text.reversed(); override fun open(text: String) = text.reversed() }
        go("2026-12-26T09:41"); model.due(); idle()
    }
    private fun at(text: String) = LocalDateTime.parse(text)
    private fun go(time: String) { app.time = { ZonedDateTime.parse("$time+02:00[Europe/Athens]") } }
    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).run { idle(); idleFor(java.time.Duration.ofSeconds(1)) }
    private fun words() = messages.activeNotifications.map { it.notification }.map { "${it.extras.getCharSequence(Notification.EXTRA_TITLE)}: ${it.extras.getCharSequence(Notification.EXTRA_TEXT)}" }
    private fun button(name: String) = messages.activeNotifications.flatMap { it.notification.actions.toList() }.first { it.title == name }.actionIntent
    private fun wake(action: String = CalApp.RING) { Wakes().onReceive(app, Intent(app, Wakes::class.java).setAction(action)); idle() }
    private fun event(title: String, from: String, to: String, change: Event.() -> Event = { this }) = model.keep(Event(0, "mine", title, at(from), at(to), zone = "Europe/Athens").change())
    private fun dinner() = event("Dinner with Eleni", "2026-12-26T20:30", "2026-12-26T22:30") { copy(tell = listOf(60), place = "Taverna Avra") }
    private fun bells() = shadowOf(alarms).scheduledAlarms.filter { it.type == AlarmManager.RTC_WAKEUP }.map { it.triggerAtMs }

    @Test @Config(sdk = [29, 36]) fun asksOnlyForWhatItNeeds() {
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
        assertEquals(listOf("ACCESS_NETWORK_STATE", "INTERNET", "POST_NOTIFICATIONS", "READ_CONTACTS", "RECEIVE_BOOT_COMPLETED"), info.requestedPermissions!!.filter { it.startsWith("android.permission.") && "EXACT" !in it }.map { it.removePrefix("android.permission.") }.sorted())
    }

    @Test fun reminds() {
        dinner(); idle(); assertEquals(listOf(ZonedDateTime.parse("2026-12-26T19:30+02:00").toInstant().toEpochMilli()), bells()); assertTrue(words().isEmpty())
        go("2026-12-26T19:30"); wake(); assertEquals(listOf("Dinner with Eleni: 20:30 to 22:30, in 1 h, Taverna Avra"), words()); assertEquals("Reminder", messages.activeNotifications[0].notification.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE)); wake(); assertEquals(1, words().size)
        button("In 10 min").send(); idle(); assertTrue(words().isEmpty()); assertEquals(listOf(ZonedDateTime.parse("2026-12-26T19:40+02:00").toInstant().toEpochMilli()), bells())
        go("2026-12-26T19:40"); wake(); assertEquals(1, words().size); assertTrue(bells().isEmpty()); assertNotNull(button("Show the way"))
    }

    @Test fun ticksToDosAndForgetsWhatIsGone() {
        val id = event("Pay the rent", "2026-12-26T12:00", "2026-12-26T12:00") { copy(type = Type.Todo, tell = listOf(0)) }; go("2026-12-26T12:00"); wake(); assertEquals(listOf("Pay the rent: 12:00"), words())
        button("Done").send(); idle(); assertTrue(words().isEmpty()); assertEquals(1, model.find(id)!!.done.size)
        val dinner = dinner(); go("2026-12-26T19:30"); wake(); assertEquals(1, words().size); model.delete(model.shown(model.find(dinner)!!, at("2026-12-26T20:30")), Which.All); idle(); assertTrue(words().isEmpty())
    }

    @Test fun remindsUntilAnswered() {
        model.options { copy(again = true) }; dinner(); go("2026-12-26T19:30"); wake(); assertEquals(1, bells().size); go("2026-12-26T19:35"); wake(); assertEquals(1, words().size)
        messages.activeNotifications[0].notification.deleteIntent.send(); idle(); assertTrue(bells().isEmpty())
    }

    @Test fun tellsHomeTheNextEvent() {
        fun next() = app.contentResolver.query(NextDoor.LINK, null, null, null, null)!!.use { if (it.moveToFirst()) listOf(it.getString(0), it.getLong(1), it.getInt(2), it.getString(3)) else null }
        assertEquals(listOf("Second Day of Christmas", 1, "day 2026-12-26"), next()!!.let { listOf(it[0], it[2], it[3]) })
        val id = dinner(); assertEquals(listOf("Dinner with Eleni", ZonedDateTime.parse("2026-12-26T20:30+02:00").toInstant().toEpochMilli(), 0, "event $id 2026-12-26T20:30"), next())
    }

    @Test fun keepsServersInStep() {
        assertNull(app.getSystemService(JobScheduler::class.java).getPendingJob(1)); model.addWeb("https://school.example/x.ics", "School"); idle(); assertNotNull(app.getSystemService(JobScheduler::class.java).getPendingJob(1))
        model.removeCal(model.state.cals.last().id); idle(); assertNull(app.getSystemService(JobScheduler::class.java).getPendingJob(1))
    }

    @Test fun readsBirthdays() {
        assertEquals(MonthDay.of(12, 14) to 1990, People.day("1990-12-14")); assertEquals(MonthDay.of(12, 14) to 1990, People.day("19901214")); assertEquals(MonthDay.of(2, 29) to null, People.day("--02-29")); assertNull(People.day("next week")); assertNull(People.day("1990-13-40"))
    }

    // Other apps

    private fun open(intent: Intent, look: (androidx.compose.ui.test.junit4.ComposeTestRule?) -> Unit = {}): CalActivity { val page = Robolectric.buildActivity(CalActivity::class.java, intent.setClass(app, CalActivity::class.java)).setup(); idle(); look(null); return page.get() }
    private fun asked(intent: Intent): String? { val activity = Robolectric.buildActivity(CalActivity::class.java, intent.setClass(app, CalActivity::class.java)).create().get(); return CalActivity::class.java.getDeclaredField("asked").apply { isAccessible = true }.get(activity).let { (it as androidx.compose.runtime.State<*>).value as String? } }

    @Test fun answersOtherApps() {
        val begin = ZonedDateTime.parse("2027-01-05T18:00+02:00").toInstant().toEpochMilli()
        val draft = Event.load(org.json.JSONObject(asked(Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin).putExtra(CalendarContract.Events.TITLE, "Film").putExtra(CalendarContract.Events.EVENT_LOCATION, "Odeon").putExtra(Intent.EXTRA_EMAIL, "a@example.com, nobody").putExtra(CalendarContract.Events.RRULE, "nonsense"))!!.removePrefix("draft ")))
        assertEquals("Film", draft.title); assertEquals(at("2027-01-05T18:00"), draft.start); assertEquals(at("2027-01-05T19:00"), draft.end); assertEquals("Odeon", draft.place); assertEquals(listOf("a@example.com"), draft.people.map { it.link }); assertEquals("", draft.rule)
        val whole = Event.load(org.json.JSONObject(asked(Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, ZonedDateTime.parse("2027-01-05T00:00Z").toInstant().toEpochMilli()))!!.removePrefix("draft ")))
        assertEquals(at("2027-01-05T00:00"), whole.start); assertEquals(at("2027-01-06T00:00"), whole.end)
        assertEquals("day 2027-01-05", asked(Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/time/$begin")))); assertEquals("add webcal://a.example/x.ics", asked(Intent(Intent.ACTION_VIEW, Uri.parse("webcal://a.example/x.ics")))); assertNull(asked(Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/events/7"))))
    }

    @Test fun opensAReminder() { val id = dinner(); go("2026-12-26T19:30"); wake(); assertEquals("event $id 2026-12-26T20:30", asked(Intent(Intent.ACTION_VIEW, Uri.fromParts("yiucal", "told $id 2026-12-26T20:30", null)))); assertTrue(words().isEmpty()) }

    @Test fun reachesOtherApps() {
        val page = open(Intent()); val phone = shadowOf(page); val id = dinner(); val event = model.find(id)!!
        page.alarm(model.shown(event, event.start)); phone.nextStartedActivity.run { assertEquals("org.yiuos.clock", `package`); assertEquals("2026-12-26", getStringExtra("org.yiuos.clock.DATE")); assertEquals(20, getIntExtra("android.intent.extra.alarm.HOUR", 0)) }
        page.way("Aegean 12, Athens"); assertEquals("geo:0,0?q=Aegean%2012%2C%20Athens", phone.nextStartedActivity.dataString)
        page.invite(event, Person("Nikos", "6900000000")); phone.nextStartedActivity.run { assertEquals("smsto:6900000000", dataString); assertTrue(getStringExtra("sms_body")!!.startsWith("Will you come?\nDinner with Eleni\nSaturday, 26 December 2026, 20:30")) }
        page.invite(event, Person("Eleni", "e@example.com")); phone.nextStartedActivity.run { assertEquals("mailto:", selector!!.dataString); @Suppress("DEPRECATION") val link = getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!; val text = app.contentResolver.openInputStream(link)!!.reader().readText(); assertTrue("SUMMARY:Dinner with Eleni" in text); assertFalse("ATTENDEE" in text) }
    }

    // Widgets

    private fun View.all(): List<String> = when { visibility != View.VISIBLE -> emptyList(); this is TextView -> listOf("$text").filter { it.isNotBlank() && '•' !in it }; this is android.view.ViewGroup -> (0 until childCount).flatMap { getChildAt(it).all() }; else -> emptyList() }
    private fun show(views: android.widget.RemoteViews) = views.apply(app, FrameLayout(app))

    @Test @Config(sdk = [29, 36], qualifiers = "xhdpi") @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE) fun drawsWidgets() {
        event("Coffee with Nikos", "2026-12-26T11:00", "2026-12-26T12:00"); val id = dinner(); event("Bank", "2026-12-28T09:30", "2026-12-28T10:00"); val eve = event("New Year’s Eve", "2026-12-31T00:00", "2027-01-01T00:00") { copy(allDay = true, zone = "") }
        assertEquals(listOf("December") + (1..31).map { "$it" }, show(Widgets.month(app)).all())
        assertEquals(listOf("Today", "Second Day of Christmas", "All day", "Coffee with Nikos", "11:00", "Dinner with Eleni", "20:30"), show(Widgets.soon(app, 170)).all()); assertEquals(listOf("Bank", "Mon 09:30"), show(Widgets.soon(app, 210)).all().takeLast(2))
        assertEquals(listOf("5", "days until New Year’s Eve"), show(Widgets.count(app, eve)).all()); assertEquals(listOf("10", "hours until Dinner with Eleni"), show(Widgets.count(app, id)).all()); assertEquals(listOf("0", "Open an event and turn on Count down"), show(Widgets.count(app, null)).all())
        assertEquals(listOf("Saturday", "26"), show(Widgets.date(app)).all())
        go("2026-12-26T21:00"); assertEquals("Now", show(Widgets.count(app, id)).all()[0]); go("2026-12-26T23:35"); assertEquals(listOf("1", "hour since Dinner with Eleni"), show(Widgets.count(app, id)).all()); go("2026-12-26T22:40"); assertEquals(listOf("10", "minutes since Dinner with Eleni"), show(Widgets.count(app, id)).all()); go("2026-12-28T21:00"); assertEquals(listOf("2", "days since Dinner with Eleni"), show(Widgets.count(app, id)).all()); go("2026-12-26T09:41")
        for ((name, views, size) in listOf(Triple("month", Widgets.month(app), 640 to 540), Triple("soon", Widgets.soon(app, 180), 640 to 380), Triple("count", Widgets.count(app, eve), 320 to 260), Triple("date", Widgets.date(app), 260 to 260))) {
            val view = show(views); val (w, h) = size; view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); view.layout(0, 0, w, h)
            val picture = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888); android.graphics.Canvas(picture).apply { drawColor(0xFF7A8AA0.toInt()); view.draw(this) }
            java.io.File("build/screens/widget-$name-${android.os.Build.VERSION.SDK_INT}.png").apply { parentFile!!.mkdirs() }.outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        Widgets.choose(app, 5, "$id"); assertEquals(id, Widgets.target(app, 5)); Widgets.Count().onDeleted(app, intArrayOf(5)); assertNull(Widgets.target(app, 5))
    }
}
