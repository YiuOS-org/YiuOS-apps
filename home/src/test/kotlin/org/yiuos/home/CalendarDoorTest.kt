package org.yiuos.home

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Calendar of YiuOS tells its next event, without the calendar permission. */
@RunWith(RobolectricTestRunner::class)
class CalendarDoorTest {
    class Next : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, columns: Array<String>?, where: String?, values: Array<String>?, order: String?): Cursor { if (stranger) throw SecurityException("no"); return MatrixCursor(arrayOf("title", "start", "allDay", "way")).apply { if (planned) addRow(arrayOf<Any>("Dinner", 5000L, 0, "event 7 2026-12-26T20:30")) } }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, values: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
        companion object { var planned = true; var stranger = false }
    }

    @Test fun asksCalendarFirst() {
        val app = RuntimeEnvironment.getApplication(); val device = AndroidDevice(app); assertFalse(device.seesCalendar)
        val info = ProviderInfo().apply { authority = "org.yiuos.calendar.next"; name = Next::class.java.name; packageName = "org.yiuos.calendar"; exported = true }
        shadowOf(app.packageManager).addOrUpdateProvider(info); Robolectric.buildContentProvider(Next::class.java).create(info)
        Next.planned = true; Next.stranger = false; assertTrue(device.seesCalendar)
        val meeting = device.nextMeeting(0)!!; assertEquals("Dinner", meeting.title); assertEquals(5000L, meeting.start); assertFalse(meeting.allDay)
        device.openCalendar(meeting); shadowOf(app).nextStartedActivity.run { assertEquals("org.yiuos.calendar", component!!.packageName); assertEquals("yiucal", data!!.scheme); assertEquals("event 7 2026-12-26T20:30", data!!.schemeSpecificPart) }
        Next.planned = false; assertNull(device.nextMeeting(0)); Next.stranger = true; assertNull(device.nextMeeting(0))
    }
}
