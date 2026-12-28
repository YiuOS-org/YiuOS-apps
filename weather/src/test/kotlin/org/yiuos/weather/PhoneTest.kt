package org.yiuos.weather

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.TimeZone

/** The parts that touch the phone. Nothing here goes to the internet. */
@RunWith(RobolectricTestRunner::class) @Config(application = WeatherApp::class, sdk = [29, 36])
class PhoneTest {
    private val app: WeatherApp = ApplicationProvider.getApplicationContext(); private val s = Sample(); private val asked = mutableListOf<String>(); private var answers = true
    private val athens = Place("1", "Athens", 37.98, 23.72, "Greece", 70)

    @Before fun start() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Athens")); app.time = { s.time(9, 41) }; shadowOf(app).grantPermissions("android.permission.POST_NOTIFICATIONS")
        android.provider.Settings.System.putString(app.contentResolver, android.provider.Settings.System.TIME_12_24, "24")
        app.get = { link -> synchronized(asked) { asked += link }; if (!answers) null else if ("air-quality" in link) s.air() else s.text() }
    }
    private fun settle(until: () -> Boolean) { repeat(200) { shadowOf(app.mainLooper).idle(); if (until()) return; Thread.sleep(20) }; throw AssertionError("nothing happened") }
    private fun renew() { app.renew(1); settle { !app.model.busy } }
    private val notices get() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications

    @Test fun asksForEachPlaceOnce() {
        app.model.add(athens); renew(); assertEquals(2, asked.size); assertNotNull(app.model.of(athens)); assertFalse(app.model.failed); app.renew(60); settle { !app.model.busy }; assertEquals(2, asked.size)
        app.model.add(Place("2", "Naxos", 37.1, 25.4)); renew(); assertEquals(6.coerceAtMost(asked.size), asked.size); assertTrue(asked.any { "longitude=25.40" in it })
        answers = false; app.time = { s.time(12, 0) }; renew(); assertTrue(app.model.failed); assertNotNull(app.model.of(athens))
    }

    @Test fun tellsBeforeItRains() {
        app.model.add(athens); renew(); assertEquals(0, notices.size); assertEquals(listOf(s.time(16, 0), s.time(16, 0)), shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.map { it.triggerAtMs })
        app.time = { s.time(16, 1) }; app.sendBroadcast(Intent(app, Wakes::class.java).setAction(WeatherApp.LOOK)); settle { notices.isNotEmpty() }
        assertEquals("Rain at 17:00", notices.single().extras.getString("android.title")); app.look(); assertEquals(1, notices.size)
    }

    @Test fun looksInTheBackgroundOnlyWhenThatIsOfUse() {
        val jobs = app.getSystemService(JobScheduler::class.java); app.model.add(athens); renew(); assertEquals(3_600_000L, jobs.allPendingJobs.single().intervalMillis)
        app.model.change(app.model.options.copy(renew = 3)); app.plan(); assertEquals(3 * 3_600_000L, jobs.allPendingJobs.single().intervalMillis)
        app.model.change(app.model.options.copy(rain = false, strong = false)); app.plan(); assertEquals(0, jobs.allPendingJobs.size); app.model.change(app.model.options.copy(rain = true, renew = 0)); app.plan(); assertEquals(0, jobs.allPendingJobs.size)
    }

    private fun texts(view: View): List<String> = if (view.visibility != View.VISIBLE) emptyList() else if (view is ViewGroup) (0 until view.childCount).flatMap { texts(view.getChildAt(it)) } else if (view is TextView) listOf(view.text.toString()) else emptyList()
    @Test fun widgets() {
        fun show(kind: String) = texts(Widgets.views(app, kind, 320, 150).apply(app, FrameLayout(app))).filter { it.isNotBlank() }
        assertEquals(listOf("Tap to choose a place"), show("Strip")); app.model.add(athens); renew()
        assertEquals(listOf("Athens", "14°", "12", "17°", "15", "16°", "17", "14°", "20", "12°", "Take an umbrella. Rain at 17:00"), show("Hours")); assertEquals(listOf("Athens", "14°", "Rain at 17:00"), show("Degrees")); assertEquals(listOf("Take it", "From 17 to 21"), show("Umbrella")); assertEquals(listOf("Rain in 7 hours", "14°"), show("Strip"))
        val manager = AppWidgetManager.getInstance(app); val id = shadowOf(manager).createWidget(Widgets.Umbrella::class.java, R.layout.widget_umbrella); Widgets.draw(app); assertTrue("Take it" in texts(shadowOf(manager).getViewFor(id)))
    }

    @Test fun knowsTheTownWithoutAskingAnybody() { app.found(37.98, 23.73); settle { app.model.places.isNotEmpty() }; assertEquals("Athens", app.model.places[0].name); settle { !app.model.busy }; assertTrue(asked.toString(), asked.all { "latitude=38.00&longitude=23.75" in it }) }

    @Test fun startsAgainAfterARestart() { app.model.add(athens); renew(); val alarms = shadowOf(app.getSystemService(AlarmManager::class.java)); alarms.scheduledAlarms.clear(); Wakes().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED)); settle { alarms.scheduledAlarms.isNotEmpty() }; assertNull(app.model.said) }
}
