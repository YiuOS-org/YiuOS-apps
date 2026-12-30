package org.yiuos.shared

import android.content.ContentProviderClient
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowBinder

class SomeDoor : Door() { override fun tell(question: String) = if (question == "people") listOf(Told.write(ToldTest.anna)) else emptyList() }

@RunWith(RobolectricTestRunner::class)
class ToldTest {
    companion object { val anna = Person(-7, "own7", "Anna Kosta", listOf(Line("6900000000")), groups = listOf("Friends"), photo = "content://x/7", tone = "content://y", store = Told.STORE) }
    private val app = RuntimeEnvironment.getApplication()
    @Test fun carriesAPerson() { assertEquals(anna, Told.read(Told.write(anna))); val empty = anna.copy(name = ""); assertEquals(empty, Told.read(Told.write(empty))); assertNull(Told.read("{")) }
    @Suppress("DEPRECATION") private fun install(name: String, uid: Int, key: String) = org.robolectric.Shadows.shadowOf(app.packageManager).run { for ((app, sign, id) in listOf(Triple(name, key, uid), Triple(app.packageName, "ours", android.os.Process.myUid()))) { installPackage(android.content.pm.PackageInfo().apply { packageName = app; signatures = arrayOf(android.content.pm.Signature(sign.toByteArray())); applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = app; this.uid = id } }); setPackagesForUid(id, app) } }
    @Test fun knowsItsFriends() { install("org.other", 10_999, "theirs"); install("org.yiuos.phone", 10_998, "ours"); assertEquals(false, Doors.friend(app, 10_999)); assertEquals(true, Doors.friend(app, 10_998)) }
    @Test fun tellsOnlyFriends() {
        assertEquals(emptyList<Person>(), Told.people(app))
        Robolectric.buildContentProvider(SomeDoor::class.java).create(Doors.CONTACTS)
        assertEquals(listOf(anna), Told.people(app))
        ShadowBinder.setCallingUid(10_999); assertNull(Doors.ask(app, Doors.CONTACTS, "people")); assertThrows(SecurityException::class.java) { app.contentResolver.openFileDescriptor(Uri.parse("content://${Doors.CONTACTS}/picture/x"), "r") }
    }
}
