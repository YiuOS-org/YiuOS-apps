package org.yiuos.documents

import android.app.AlarmManager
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
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.widget.Toast
import androidx.compose.runtime.snapshotFlow
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import java.io.File
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.yiuos.shared.Locker
import org.yiuos.shared.PhoneSafe
import org.yiuos.shared.PhoneSpeaker
import org.yiuos.shared.Safe
import org.yiuos.shared.Speaker
import org.yiuos.shared.disk.phonePlaces

class DocsApp : Application(), Phone {
    val scope = MainScope(); private val eyes by lazy { Eyes(this) }
    /** Tests set another time, safe and voice. */
    var time: () -> ZonedDateTime = { ZonedDateTime.now() }; var safe: Safe? = null; var voice: Speaker? = null
    val model by lazy { PDFBoxResourceLoader.init(this); DocsModel(filesDir, this, Pdf(cacheDir), Index(this), Locker(File(filesDir, "locked"), safe ?: PhoneSafe("papers")), voice ?: PhoneSpeaker(this), scope, Dispatchers.IO) { time() } }
    /** Files of other apps, for as long as they are read. */ val given by lazy { File(cacheDir, "given") }
    private val notices get() = getSystemService(NotificationManager::class.java)

    override fun onCreate() {
        super.onCreate(); if (getProcessName() != packageName) return
        notices.createNotificationChannels(listOf(NotificationChannel("papers", "Papers that run out", NotificationManager.IMPORTANCE_DEFAULT), NotificationChannel("aloud", "Reading aloud", NotificationManager.IMPORTANCE_LOW)))
        // Nothing that was opened from behind the PIN stays there.
        for (name in listOf("open", "share", "work")) File(filesDir, name).deleteRecursively(); given.deleteRecursively(); plan()
        // Locking the phone locks the papers.
        registerReceiver(object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = model.close() }, IntentFilter(Intent.ACTION_SCREEN_OFF))
        scope.launch { snapshotFlow { model.options.scans }.distinctUntilChanged().collectLatest { on -> val jobs = getSystemService(JobScheduler::class.java); if (!on) jobs.cancel(1) else if (jobs.getPendingJob(1) == null) jobs.schedule(JobInfo.Builder(1, ComponentName(this@DocsApp, ScanJob::class.java)).setRequiresCharging(true).setPeriodic(6 * 3_600_000L).setPersisted(true).build()) } }
        scope.launch { snapshotFlow { model.aloud.on }.distinctUntilChanged().collectLatest { on -> if (on) try { startForegroundService(Intent(this@DocsApp, AloudService::class.java)) } catch (_: IllegalStateException) { } } }
    }

    fun allowed() = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    override fun places() = phonePlaces(this).map { Spotted(it.name, it.root, it.main) }
    override fun changed(paths: List<String>) = MediaScannerConnection.scanFile(this, paths.toTypedArray(), null, null)
    override fun writes(path: String): Boolean { if (!allowed() || path.startsWith(cacheDir.path)) return false; val place = places().find { path.startsWith(it.path + "/") } ?: return false; return place.main || File(path).parentFile?.canWrite() == true }
    override fun say(text: String) { scope.launch { Toast.makeText(this@DocsApp, text, Toast.LENGTH_LONG).show() } }
    override suspend fun read(file: File, page: Int, password: String?): String? = eyes.read(file, page, password, model.pdf)

    // The morning

    private fun plan() {
        val now = time(); val today = now.toLocalDate().atTime(9, 0).atZone(now.zone); val next = if (now < today) today else today.plusDays(1)
        getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), PendingIntent.getBroadcast(this, 0, Intent(this, Morning::class.java).setAction(MORNING), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }
    suspend fun morning() {
        plan(); if (time().hour < 9) return
        // It does not say which paper. That is known only with the PIN.
        model.morning()?.let { notices.notify(2, Notification.Builder(this, "papers").setSmallIcon(R.drawable.notification).setColor(0xFFB53E0C.toInt()).setContentTitle(it).setContentText("Open your papers to see which one").setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER).setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(page("papers")).build()) }; model.flush()
    }
    fun page(place: String?): PendingIntent = PendingIntent.getActivity(this, if (place == null) 3 else 4, Intent(this, DocumentsActivity::class.java).putExtra("open", place), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    companion object { const val MORNING = "org.yiuos.documents.MORNING" }
}

class Morning : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) { val app = context.applicationContext as DocsApp; val wait = goAsync(); app.scope.launch { try { app.morning() } finally { wait?.finish() } } } }

/** Reads the words in scans while the phone charges. */
class ScanJob : JobService() {
    private var work: Job? = null
    override fun onStartJob(params: JobParameters): Boolean { val app = application as DocsApp; if (!app.allowed()) return false; work = app.scope.launch { app.model.look().join(); app.model.readScans(); jobFinished(params, false) }; return true }
    override fun onStopJob(params: JobParameters): Boolean { work?.cancel(); return true }
}

/** Keeps reading aloud when another app is open. */
class AloudService : Service() {
    private val scope = MainScope(); private var watch: Job? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        val app = application as DocsApp; val aloud = app.model.aloud; val hidden = app.model.isPaper(aloud.path)
        startForeground(1, Notification.Builder(this, "aloud").setSmallIcon(R.drawable.notification).setColor(0xFFB53E0C.toInt()).setContentTitle("Reading aloud").setContentText(if (hidden) "One of your papers" else aloud.title).setOngoing(true).setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(app.page(null))
            .addAction(Notification.Action.Builder(null, "Stop", PendingIntent.getService(this, 2, Intent(this, AloudService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)).build()).build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        if (intent?.action == "stop") aloud.stop()
        if (watch == null) watch = scope.launch { snapshotFlow { aloud.on }.collectLatest { on -> if (!on) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() } } }
        return START_NOT_STICKY
    }
    override fun onDestroy() { scope.coroutineContext[Job]?.cancel(); super.onDestroy() }
}
