package org.yiuos.phone

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.ZonedDateTime

/** What Phone asks of Android. */
@RunWith(RobolectricTestRunner::class)
class PhoneTest {
    private val app = RuntimeEnvironment.getApplication() as PhoneApp
    private val messages = app.getSystemService(NotificationManager::class.java)
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private var now = ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]")

    private val model by lazy { app.model }
    @Before fun start() { org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true); app.time = { now }; idle() }
    private fun idle(seconds: Long = 1) { for (i in 0..20) { shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(seconds * 50)); Thread.sleep(5) } }
    private fun words() = messages.activeNotifications.map { it.notification }.map { "${it.extras.getCharSequence(Notification.EXTRA_TITLE)}: ${it.extras.getCharSequence(Notification.EXTRA_TEXT)}" }
    private fun buttons() = messages.activeNotifications.flatMap { it.notification.actions?.toList().orEmpty() }.map { "${it.title}" }
    private fun wake(action: String, what: String = "") { Wakes().onReceive(app, Intent(app, Wakes::class.java).setAction(action).setData(Uri.fromParts("yiuphone", what, null))); idle() }
    private fun next(): Intent? = shadowOf(app).nextStartedActivity

    @Test @Config(sdk = [29, 36]) fun asksOnlyForWhatItNeeds() {
        val all = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList()
        assertFalse("android.permission.INTERNET" in all); assertFalse(all.any { "SMS" in it || "LOCATION" in it }); assertTrue("android.permission.READ_CONTACTS" in all)
    }

    @Test @Config(sdk = [29, 36]) fun canBeThePhoneApp() {
        fun finds(intent: Intent) = app.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).any { it.activityInfo.packageName == app.packageName }
        assertTrue(finds(Intent(Intent.ACTION_DIAL))); assertTrue(finds(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")))); assertTrue(finds(Intent(Intent.ACTION_VIEW, Uri.parse("tel:112")))); assertTrue(finds(Intent(Intent.ACTION_PICK).setType("vnd.android.cursor.dir/phone_v2"))); assertTrue(finds(Intent(Intent.ACTION_INSERT).setType("vnd.android.cursor.dir/contact")))
        val service = app.packageManager.queryIntentServices(Intent("android.telecom.InCallService"), PackageManager.GET_META_DATA).first { it.serviceInfo.packageName == app.packageName }.serviceInfo
        assertEquals("android.permission.BIND_INCALL_SERVICE", service.permission); assertTrue(service.metaData.getBoolean("android.telecom.IN_CALL_SERVICE_UI"))
    }

    @Test fun leavesPeopleToContacts() {
        fun door() = app.packageManager.getComponentEnabledSetting(android.content.ComponentName(app, "org.yiuos.phone.PeopleDoor"))
        app.doors(); assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, door()); app.contactsHere = { true }; app.doors(); assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, door()); app.contactsHere = { false }; app.doors(); assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, door())
    }

    @Test @Config(sdk = [29, 36]) fun tellsMissedCalls() {
        app.tellMissed(1, "6955550112"); assertEquals(listOf("69 5555 0112: Missed call"), words()); assertEquals(listOf("Call back", "Message", "In an hour"), buttons())
        val public = messages.activeNotifications[0].notification.publicVersion; assertEquals("Missed call", "${public.extras.getCharSequence(Notification.EXTRA_TITLE)}")
        wake(PhoneApp.HOUR, "6955550112"); assertTrue(words().isEmpty()); assertEquals(now.plusHours(1).toInstant().toEpochMilli(), model.state.reminders[0].at); assertEquals(model.state.reminders[0].at, shadowOf(alarms).scheduledAlarms.single().triggerAtMs)
        app.tellMissed(3, ""); assertEquals(listOf("3 missed calls: The last one from Hidden number"), words()); app.tellMissed(0, ""); assertTrue(words().isEmpty())
    }

    @Test fun reminds() {
        model.remind("6955550112", now.plusMinutes(10).toInstant().toEpochMilli()); idle(); assertTrue(words().isEmpty()); now = now.plusMinutes(11); wake(PhoneApp.DUE); idle(80); assertEquals(listOf("Call 69 5555 0112: You wanted to call now"), words()); assertTrue(model.state.reminders.isEmpty()); assertTrue(shadowOf(alarms).scheduledAlarms.isEmpty())
    }

    @Test fun showsTheCardOnTheLock() {
        assertTrue(words().isEmpty()); model.card(Card("0+", shown = true)); assertEquals(listOf("Emergency card: Tap if this person needs help"), words()); val message = messages.activeNotifications[0].notification; assertEquals(Notification.VISIBILITY_PUBLIC, message.visibility); assertFalse("0+" in "${message.extras}")
        model.card(Card("0+")); assertTrue(words().isEmpty())
    }
    @Test fun hidesTheCardWhenLocked() {
        shadowOf(app.getSystemService(android.app.KeyguardManager::class.java)).setKeyguardLocked(true); model.card(Card("0+")); assertTrue(Robolectric.buildActivity(HelpActivity::class.java).create().get().isFinishing); model.card(Card("0+", shown = true)); assertFalse(Robolectric.buildActivity(HelpActivity::class.java).create().get().isFinishing)
    }

    @Test @Config(sdk = [29, 36]) fun calls() {
        val telecom = app.getSystemService(TelecomManager::class.java)
        app.call("695 555 0112", 0); assertEquals(Intent.ACTION_DIAL, next()!!.action)
        shadowOf(app).grantPermissions(android.Manifest.permission.CALL_PHONE); app.call("695 555 0112", 0); assertEquals("tel:6955550112", "${shadowOf(telecom).allOutgoingCalls.last().address}")
        app.call("*#06#", 0); assertEquals(android.provider.Settings.ACTION_DEVICE_INFO_SETTINGS, next()!!.action); assertEquals(1, shadowOf(telecom).allOutgoingCalls.size); app.voicemail(); assertEquals("voicemail", shadowOf(telecom).allOutgoingCalls.last().address.scheme)
    }

    @Test fun decidesBeforeItRings() {
        fun verdict(number: String) = kotlinx.coroutines.runBlocking { app.verdict(number) }
        assertEquals(Verdict.Ring, verdict("6955550199")); model.block("6955550199"); assertEquals(Verdict.Stop, verdict("+306955550199".takeIf { model.code == "30" } ?: "6955550199")); model.rules { copy(hidden = true) }; assertEquals(Verdict.Stop, verdict(""))
        // Without the right to read contacts nobody is a stranger, so no friend is stopped by mistake.
        model.rules { copy(rest = Rest.Stop) }; assertEquals(Verdict.Ring, verdict("6955550112"))
    }

    @Test fun sharesTheListOfThePhone() {
        fun s(vararg all: String) = setOf(*all)
        assertEquals(Triple(s("1", "2"), s("1"), s()), Shared.merge(s("1"), s("2"), s()))
        // Taken away here, then taken away in Messages.
        assertEquals(Triple(s("2"), s(), s("1")), Shared.merge(s("2"), s("1", "2"), s("1", "2"))); assertEquals(Triple(s("2"), s(), s()), Shared.merge(s("1", "2"), s("2"), s("1", "2")))
    }

    @Test fun opensWhatOthersAsk() {
        for (intent in listOf(Intent(Intent.ACTION_DIAL, Uri.parse("tel:%2B306955550112")), Intent(Intent.ACTION_INSERT).setType("vnd.android.cursor.dir/contact").putExtra(ContactsContract.Intents.Insert.PHONE, "6955550112"), Intent(Intent.ACTION_VIEW, Uri.parse("tel:112")), Intent(Intent.ACTION_CALL_BUTTON), Intent("strange", Uri.parse("content://org.yiuos.phone.files/share/x")))) {
            val window = Robolectric.buildActivity(PhoneActivity::class.java, intent).setup(); idle(); assertFalse(window.get().isFinishing); window.pause().stop().destroy()
        }
        assertTrue(shadowOf(app.getSystemService(TelecomManager::class.java)).allOutgoingCalls.isEmpty())
    }

    @Test @Config(sdk = [29, 36]) fun aCallCoversEveryApp() {
        app.cover("6955550146"); val screen = next()!!
        assertEquals(CallActivity::class.java.name, screen.component!!.className); assertTrue(screen.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(app.coming); idle(2); assertFalse(app.coming)
    }
    @Test fun aSilencedCallDoesNotJumpUp() { app.hush("6955550146"); app.cover("6955550146"); assertNull(next()); assertFalse(app.coming); app.cover("6955550199"); assertEquals(CallActivity::class.java.name, next()!!.component!!.className) }
    @Test fun aSleepingPhoneStaysDarkWhenNobodyMayDisturb() {
        assertTrue(covers(false, false, false)); assertTrue(covers(false, false, true)); assertTrue(covers(false, true, true))
        assertFalse(covers(false, true, false)); assertFalse(covers(true, false, true))
    }
    @Test fun closesTheCallWindowWithoutACall() { val window = Robolectric.buildActivity(CallActivity::class.java).setup(); idle(); assertTrue(window.get().isFinishing) }
}
