package org.yiuos.gallery

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.widget.Toast
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.yiuos.shared.Locker
import org.yiuos.shared.PhoneSafe
import org.yiuos.shared.disk.Disk
import org.yiuos.shared.disk.PhoneDisk
import org.yiuos.shared.disk.PlainDisk
import org.yiuos.shared.disk.TreeDisk
import java.io.File

class GalleryApp : Application() {
    val scope = MainScope(); val given by lazy { File(cacheDir, "given") }; val store by lazy { PhotoStore(this) }
    /** The phone charges and nobody uses it, so it may look through photos. */ var quiet = false
    private var trees = emptyMap<String, Disk>(); private var treesOf: Any? = null
    /** Memory cards that the person opened for Gallery. */
    private fun trees(): Map<String, Disk> { val all = model.options.trees; if (treesOf !== all) { trees = all.associate { (root, link) -> root to TreeDisk(root, Uri.parse(link), contentResolver) }; treesOf = all }; return trees }
    @Suppress("DEPRECATION") private val disk: Disk by lazy { PhoneDisk(PlainDisk(), Environment.getExternalStorageDirectory().path, { trees() }, { null }) }
    val model: GalleryModel by lazy { GalleryModel(disk, store, Index(this, "photos.db"), Locker(File(filesDir, "locked"), PhoneSafe("locker")), filesDir, scope, Dispatchers.IO, say = ::say) }

    override fun onCreate() {
        super.onCreate(); if (getProcessName() != packageName) return
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("work", "Copying and making", NotificationManager.IMPORTANCE_LOW))
        getSystemService(JobScheduler::class.java).let { jobs -> if (jobs.getPendingJob(1) == null) jobs.schedule(JobInfo.Builder(1, ComponentName(this, LookJob::class.java)).setPeriodic(6 * 3_600_000L).setRequiresCharging(true).setRequiresDeviceIdle(true).setPersisted(true).build()) }
        // Copies that were sent, and what was open from the locked album.
        scope.launch(Dispatchers.IO) { given.deleteRecursively(); File(cacheDir, "peek").deleteRecursively() }
        // Short work needs no notice.
        scope.launch { snapshotFlow { model.task != null }.distinctUntilChanged().collectLatest { on -> if (on) { delay(1500); try { startForegroundService(Intent(this@GalleryApp, WorkService::class.java)) } catch (_: IllegalStateException) { } } } }
    }
    fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    fun allowed() = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
}

/** Shows how far long work is, so that Android lets it finish. */
class WorkService : Service() {
    private val scope = MainScope()
    override fun onBind(intent: Intent?): IBinder? = null
    private fun notice(task: Task?): Notification = Notification.Builder(this, "work").setSmallIcon(R.drawable.photo).setContentTitle(task?.title ?: "Gallery").setProgress(100, ((task?.part ?: 0f) * 100).toInt(), (task?.part ?: 0f) == 0f).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(PendingIntent.getActivity(this, 1, Intent(this, GalleryActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .addAction(Notification.Action.Builder(null, "Stop", PendingIntent.getService(this, 2, Intent(this, WorkService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)).build()).build()
    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        val model = (application as GalleryApp).model; startForeground(1, notice(model.task), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC); if (intent?.action == "stop") model.stop()
        scope.launch { snapshotFlow { model.task }.collectLatest { task -> if (task == null) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() } else { getSystemService(NotificationManager::class.java).notify(1, notice(task)); delay(500) } } }
        return START_NOT_STICKY
    }
    override fun onTimeout(startId: Int, type: Int) = stopSelf()
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}

/** Looks through new photos while the phone charges and nobody uses it. */
class LookJob : JobService() {
    private val app get() = application as GalleryApp
    override fun onStartJob(job: JobParameters): Boolean { if (!app.allowed()) return false; app.quiet = true; app.scope.launch { app.model.look().join(); app.quiet = false; jobFinished(job, false) }; return true }
    override fun onStopJob(job: JobParameters): Boolean { app.quiet = false; app.model.pause(); return true }
}

/** Tells Contacts how many photos show someone: "person" and the path of the link to the contact. */
class GalleryDoor : org.yiuos.shared.Door() {
    override fun tell(question: String): List<String> {
        val asked = question.removePrefix("person/").split('/'); if (!question.startsWith("person/contacts/lookup/") || asked.size < 4) return emptyList()
        // The number of a contact can change, its key can too, but not both at once.
        val id = try { val all = org.json.JSONObject(File(context!!.filesDir, "people.json").readText()).getJSONArray("people"); List(all.length()) { all.getJSONObject(it) }.find { one -> val link = Uri.parse(one.getString("link")).pathSegments; link.size > 3 && (link[2] == asked[2] || link[3] == asked[3]) }?.getLong("id") } catch (_: java.io.IOException) { null } catch (_: org.json.JSONException) { null } ?: return emptyList()
        return Index(context!!, "photos.db").use { listOf("$id", "${it.photosOf(id)}") }
    }
}
