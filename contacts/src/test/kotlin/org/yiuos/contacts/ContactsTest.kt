package org.yiuos.contacts

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CallLog
import org.junit.Assert.assertArrayEquals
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
import org.yiuos.shared.Doors
import org.yiuos.shared.Line
import org.yiuos.shared.Person
import org.yiuos.shared.Told
import java.time.Duration
import java.time.ZonedDateTime

/** What Contacts asks of Android. */
@RunWith(RobolectricTestRunner::class)
class ContactsTest {
    private val app = RuntimeEnvironment.getApplication() as ContactsApp
    private val messages = app.getSystemService(NotificationManager::class.java)
    private var now = ZonedDateTime.parse("2026-12-30T08:41+02:00[Europe/Athens]")
    private val book = PaperBook(listOf(Person(name = "Maria Zervou", numbers = listOf(Line("+306940000013")), birthday = "1996-12-30"), Person(name = "Eleni Marinou", numbers = listOf(Line("+306940000000")))))

    @Before fun start() { app.time = { now }; app.book = book; idle() }
    private fun idle() { for (i in 0..20) { shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); Thread.sleep(5) } }
    private fun words() = messages.activeNotifications.map { it.notification }.map { "${it.extras.getCharSequence(Notification.EXTRA_TITLE)}: ${it.extras.getCharSequence(Notification.EXTRA_TEXT)}" }
    private fun next(): Intent? = shadowOf(app).nextStartedActivity

    @Test @Config(sdk = [29, 36]) fun hasNoInternet() {
        val all = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList()
        assertFalse("android.permission.INTERNET" in all); assertFalse("android.permission.ACCESS_NETWORK_STATE" in all); assertFalse(all.any { "LOCATION" in it || "SEND_SMS" in it }); assertTrue("android.permission.READ_CONTACTS" in all)
    }
    @Test @Config(sdk = [29, 36]) fun isTheContactsApp() {
        fun finds(intent: Intent) = app.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).any { it.activityInfo.packageName == app.packageName }
        assertTrue(finds(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CONTACTS))); assertTrue(finds(Intent(Intent.ACTION_INSERT).setType("vnd.android.cursor.dir/contact"))); assertTrue(finds(Intent(Intent.ACTION_INSERT_OR_EDIT).setType("vnd.android.cursor.item/contact")))
        assertTrue(finds(Intent(Intent.ACTION_VIEW, Uri.fromParts("yiucontacts", "person k1", null)))); assertTrue(finds(Intent("com.android.contacts.action.SHOW_OR_CREATE_CONTACT", Uri.parse("tel:123")))); assertTrue(finds(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://x/y"), "text/x-vcard")))
        assertFalse("Phone chooses people for other apps", finds(Intent(Intent.ACTION_PICK).setType("vnd.android.cursor.dir/phone_v2")))
    }

    @Test @Config(sdk = [29, 36]) fun tellsBirthdaysInTheMorning() {
        assertTrue("not before nine", words().isEmpty()); val alarms = shadowOf(app.getSystemService(AlarmManager::class.java)); assertTrue(alarms.scheduledAlarms.isNotEmpty())
        now = now.plusMinutes(20); Morning().onReceive(app, Intent(ContactsApp.MORNING)); idle(); assertEquals(listOf("Maria turns 30 today: Tap to call or write"), words())
        val notice = messages.activeNotifications[0].notification; assertFalse("a locked phone does not say who", "Maria" in "${notice.publicVersion.extras}"); assertEquals("yiucontacts:person k1", Uri.decode(shadowOf(notice.contentIntent).savedIntent.dataString))
        messages.cancelAll(); app.freshen(); idle(); assertTrue("once", words().isEmpty())
        assertEquals(9, java.time.Instant.ofEpochMilli(alarms.scheduledAlarms.maxOf { it.triggerAtMs }).atZone(now.zone).hour)
    }

    @Test fun tellsItsFriends() {
        Robolectric.buildContentProvider(ContactsDoor::class.java).create(Doors.CONTACTS)
        app.model.save(Person(name = "Secret", numbers = listOf(Line("+306940000099")), store = Told.STORE), null, byteArrayOf(1, 2, 3)); idle()
        val told = Told.people(app).single(); assertEquals("Secret", told.name); assertEquals("+306940000099", told.numbers[0].text); assertTrue(told.photo.startsWith("content://org.yiuos.contacts.door/picture/own"))
        assertArrayEquals(byteArrayOf(1, 2, 3), app.contentResolver.openInputStream(Uri.parse(told.photo))!!.readBytes()); assertTrue(book.people.none { it.name == "Secret" })
        app.model.extra(app.model.people.first { it.name == "Eleni Marinou" }) { copy(loud = true) }; assertEquals(listOf("k2"), Doors.ask(app, Doors.CONTACTS, "loud")); assertEquals(emptyList<String>(), Doors.ask(app, Doors.CONTACTS, "front")); assertEquals(emptyList<String>(), Doors.ask(app, Doors.CONTACTS, "all"))
    }

    /** The lists of calls and messages, as Android would give them. */
    class Lists : ContentProvider() {
        override fun onCreate() = true
        override fun query(link: Uri, columns: Array<out String>?, where: String?, with: Array<out String>?, order: String?): Cursor = MatrixCursor(columns!!).apply { if (link.authority == "sms") addRow(arrayOf<Any>("6940000000", 2000L, 2)) else addRow(arrayOf<Any>("+306940000000", 1000L, CallLog.Calls.INCOMING_TYPE, 61L)) }
        override fun getType(link: Uri): String? = null
        override fun insert(link: Uri, values: ContentValues?): Uri? = null
        override fun update(link: Uri, values: ContentValues?, where: String?, with: Array<out String>?) = 0
        override fun delete(link: Uri, where: String?, with: Array<out String>?) = 0
    }
    @Test fun readsTheLastTalksOnlyWhenAllowed() {
        Robolectric.buildContentProvider(Lists::class.java).create(CallLog.AUTHORITY); Robolectric.buildContentProvider(Lists::class.java).create("sms"); val real = AndroidPeople(app, { 0 }) { emptyList() }; assertTrue(real.talks().isEmpty())
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALL_LOG); assertEquals(listOf(Talk("+306940000000", 1000, true, false, 61)), real.talks()); shadowOf(app).grantPermissions(Manifest.permission.READ_SMS); assertEquals(Talk("6940000000", 2000, false, true), real.talks()[1])
    }

    @Test fun knowsWhoReadsContacts() {
        fun install(name: String, granted: Boolean, system: Boolean = false) = shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = name; requestedPermissions = arrayOf(Manifest.permission.READ_CONTACTS); requestedPermissionsFlags = intArrayOf(if (granted) PackageInfo.REQUESTED_PERMISSION_GRANTED else 0); applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = name; nonLocalizedLabel = name; if (system) flags = android.content.pm.ApplicationInfo.FLAG_SYSTEM } })
        install("org.chat", true); install("org.no", false); install("com.android.part", true, true); assertEquals(listOf("org.chat"), app.readers().map { it.app }.filter { it.startsWith("org.") || it.endsWith("part") })
    }

    @Test fun opensWhatOthersAsk() {
        val window = Robolectric.buildActivity(ContactsActivity::class.java, Intent(Intent.ACTION_VIEW, Uri.fromParts("yiucontacts", "person k2", null))).create().start().get(); idle()
        window.call("+306940000000"); assertEquals(Intent.ACTION_DIAL, next()!!.action); shadowOf(app).grantPermissions(Manifest.permission.CALL_PHONE); window.call("+306940000000"); assertEquals(Intent.ACTION_CALL, next()!!.action)
        window.write(listOf("1", "2")); assertEquals("smsto:1;2", Uri.decode(next()!!.dataString)); window.mail(listOf("a@example.org", "b@example.org")); assertEquals("mailto:a@example.org,b@example.org", next()!!.dataString); window.calls("+30 694"); assertEquals("yiuphone:number +30694", Uri.decode(next()!!.dataString))
        window.scan(); assertEquals("org.yiuos.camera", next()!!.`package`); window.openReader("org.chat"); assertEquals("package:org.chat", next()!!.dataString)
    }
    @Test fun sharesNoNotes() {
        book.people = book.people.map { it.copy(note = "Owes me 5", groups = listOf("Family")) }; app.model.load(); idle()
        val window = Robolectric.buildActivity(ContactsActivity::class.java).create().start().get(); window.share(listOf(app.model.people.first { it.name == "Eleni Marinou" }), "Eleni / Marinou"); idle()
        val text = java.io.File(app.cacheDir, "share/Eleni  Marinou.vcf").readText(); assertTrue("Eleni" in text); assertFalse("Owes" in text); assertFalse("Family" in text)
    }
    @Test fun savesForAnotherAppAndGivesTheLink() {
        val window = Robolectric.buildActivity(NewActivity::class.java, Intent(Intent.ACTION_INSERT).setType("vnd.android.cursor.dir/contact").putExtra("name", "Petros")).create().start().visible().get(); idle(); assertFalse(window.isFinishing); assertNull(shadowOf(window).resultIntent)
    }
}
