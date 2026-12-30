package org.yiuos.documents

import android.app.Notification
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.view.WindowManager
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What Documents asks of Android. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DocsTest {
    private val app = RuntimeEnvironment.getApplication() as DocsApp; private val notices = app.getSystemService(NotificationManager::class.java); private var now = ZonedDateTime.parse("2027-01-20T08:41+02:00[Europe/Athens]"); private val mouth = Mouth()
    @Before fun start() { app.time = { now }; app.safe = PlainSafe(); app.voice = mouth; idle() }
    private fun idle() { for (i in 0..30) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); Thread.sleep(8) } }
    /** Runs on the main thread like the app does, while the test lets time pass. */
    private fun <T> work(what: suspend () -> T): T { var out: Result<T>? = null; app.scope.launch { out = runCatching { what() } }; for (i in 0..500) { if (out != null) break; shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(10) }; return out!!.getOrThrow() }
    private fun words() = notices.activeNotifications.map { it.notification }.map { "${it.extras.getCharSequence(Notification.EXTRA_TITLE)}: ${it.extras.getCharSequence(Notification.EXTRA_TEXT)}" }

    @Test @Config(sdk = [29, 36]) fun hasNoInternet() { val all = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList(); assertFalse("android.permission.INTERNET" in all); assertFalse("android.permission.ACCESS_NETWORK_STATE" in all) }
    @Test @Config(sdk = [29, 36]) fun opensDocumentsOfOtherApps() {
        fun finds(kind: String, action: String = Intent.ACTION_VIEW) = app.packageManager.queryIntentActivities(Intent(action).setDataAndType(if (action == Intent.ACTION_VIEW) Uri.parse("content://x/1") else null, kind), PackageManager.MATCH_DEFAULT_ONLY).any { it.activityInfo.packageName == app.packageName }
        for (kind in listOf("application/pdf", "application/epub+zip", "text/plain", "text/csv", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/vnd.oasis.opendocument.spreadsheet")) { assertTrue(kind, finds(kind)); assertTrue(kind, finds(kind, Intent.ACTION_SEND)) }
        assertFalse(finds("image/png")); assertFalse(finds("application/zip"))
    }
    @Test @Config(sdk = [29]) fun readsWhatAnotherAppSends() {
        val link = Uri.parse("content://org.other.files/7"); shadowOf(app.contentResolver).registerInputStream(link, "Hello from elsewhere".byteInputStream()); val it = Robolectric.buildActivity(DocumentsActivity::class.java, Intent(Intent.ACTION_VIEW).setDataAndType(link, "text/plain")).setup(); idle()
        val file = app.given.walk().single { it.isFile }; assertEquals("Hello from elsewhere", file.readText()); assertFalse("changes never go into a borrowed copy", app.writes(file.path)); it.pause().stop().destroy()
    }
    /** A link to one of its own files could show what is private. */
    @Test @Config(sdk = [29]) fun refusesItsOwnLinks() { val it = Robolectric.buildActivity(DocumentsActivity::class.java, Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://${app.packageName}.files/share/x.pdf"), "application/pdf")).setup(); idle(); assertFalse(app.given.exists() && app.given.walk().any { it.isFile }); it.pause().stop().destroy() }

    @Test @Config(sdk = [29, 36]) fun tellsInTheMorningButNotWhich() {
        app.model.locker.pin("2468"); work { app.model.addPaper("Passport", listOf(CONTRACT), until = LocalDate.of(2027, 2, 14)) }; app.model.close(); work { app.morning() }; assertTrue(words().isEmpty()); now = now.withHour(9); work { app.morning() }; assertEquals(listOf("A paper runs out in 25 days: Open your papers to see which one"), words()); assertEquals(Notification.VISIBILITY_PRIVATE, notices.activeNotifications[0].notification.visibility)
        notices.cancelAll(); work { app.morning() }; assertTrue(words().isEmpty())
    }
    @Test fun locksThePapersWithThePhone() { app.model.locker.pin("2468"); val file = work { app.model.show(app.model.addPaper("Passport", listOf(CONTRACT))!!) }!!; assertTrue(file.exists()); app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF)); idle(); assertFalse(file.exists()); assertFalse(app.model.locker.open) }
    @Test @Config(sdk = [29]) fun locksThePapersWhenItIsLeft() { val it = Robolectric.buildActivity(DocumentsActivity::class.java).setup(); app.model.locker.pin("2468"); it.get().secret(true); assertTrue(it.get().window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0); it.get().pick(Bring.Papers) { }; it.pause().stop(); assertTrue("choosing a file is not leaving", app.model.locker.open); it.start().resume().pause().stop(); assertFalse(app.model.locker.open); it.destroy() }
    @Test fun readsScansWhileCharging() { val job = app.getSystemService(JobScheduler::class.java).getPendingJob(1)!!; assertTrue(job.isRequireCharging); app.model.set { copy(scans = false) }; idle(); assertNull(app.getSystemService(JobScheduler::class.java).getPendingJob(1)) }
    @Test fun readsAloudWithANoticeToStop() {
        app.model.aloud.start("/x/Book.epub", Doc(listOf(Words("One. Two."))), 0, "Book"); idle(); assertEquals(AloudService::class.java.name, shadowOf(app).nextStartedService.component!!.className); val service = Robolectric.buildService(AloudService::class.java).create().startCommand(0, 1); idle(); val notice = shadowOf(service.get()).lastForegroundNotification; assertEquals("Book", notice.extras.getString(Notification.EXTRA_TEXT)); assertEquals("Stop", notice.actions.single().title)
        service.withIntent(Intent().setAction("stop")).startCommand(0, 2); idle(); assertFalse(app.model.aloud.on); assertTrue(shadowOf(service.get()).isStoppedBySelf)
    }
}
