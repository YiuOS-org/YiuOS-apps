package org.yiuos.files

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
import android.app.usage.StorageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.StatFs
import android.os.storage.StorageManager
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.yiuos.shared.Locker
import org.yiuos.shared.PhoneSafe
import rikka.shizuku.Shizuku
import java.io.File
import java.io.IOException

class FilesApp : Application(), Phone {
    val scope = MainScope(); val given by lazy { File(cacheDir, "given") }
    val helper by lazy { Helper(this) }
    @Suppress("DEPRECATION") private val main: String get() = Environment.getExternalStorageDirectory().path
    private var trees = emptyMap<String, Disk>(); private var treesOf: Any? = null
    /** Opened cards that are here now. */
    private fun trees(): Map<String, Disk> { val all = model.options.trees; if (treesOf !== all) { trees = all.associate { (root, _, link) -> root to TreeDisk(root, Uri.parse(link), contentResolver) }; treesOf = all }; return trees }
    val disk: Disk by lazy { PhoneDisk(PlainDisk(), main, { trees() }, { if (model.options.more) helper.hand?.let(::HandDisk) else null }) }
    val model: FilesModel by lazy { PDFBoxResourceLoader.init(this); FilesModel(disk, this, Reader(disk, cacheDir), Words(this), Locker(File(filesDir, "locked"), PhoneSafe("locker")), filesDir, scope, Dispatchers.IO, say = ::say).also { built = it } }
    /** Null while the model is being made, which asks for the places. */ private var built: FilesModel? = null

    override fun onCreate() {
        super.onCreate(); if (getProcessName() != packageName) return
        getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(NotificationChannel("work", "Copying and moving", NotificationManager.IMPORTANCE_LOW), NotificationChannel("space", "Space is low", NotificationManager.IMPORTANCE_DEFAULT)))
        getSystemService(JobScheduler::class.java).let { jobs -> if (jobs.getPendingJob(1) == null) jobs.schedule(JobInfo.Builder(1, ComponentName(this, LowSpaceJob::class.java)).setPeriodic(86_400_000L).setPersisted(true).build()) }
        // Nothing that was opened from the locked folder stays behind.
        scope.launch(Dispatchers.IO) { given.deleteRecursively(); File(cacheDir, "peek").deleteRecursively() }
        // Short work needs no notice.
        scope.launch { snapshotFlow { model.task != null }.distinctUntilChanged().collectLatest { on -> if (on) { delay(1500); try { startForegroundService(Intent(this@FilesApp, WorkService::class.java)) } catch (_: IllegalStateException) { } } } }
    }
    fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    fun allowed() = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    override fun places(): List<Place> {
        val stats = getSystemService(StorageStatsManager::class.java); val storage = getSystemService(StorageManager::class.java)
        val all = storage.storageVolumes.mapNotNull { volume ->
            if (volume.state != Environment.MEDIA_MOUNTED && volume.state != Environment.MEDIA_MOUNTED_READ_ONLY) return@mapNotNull null
            if (volume.isPrimary) Place("This phone", main, try { stats.getFreeBytes(StorageManager.UUID_DEFAULT) } catch (_: IOException) { StatFs(main).availableBytes }, try { stats.getTotalBytes(StorageManager.UUID_DEFAULT) } catch (_: IOException) { StatFs(main).totalBytes }, true)
            else { val root = "/storage/${volume.uuid ?: return@mapNotNull null}"; val size = try { StatFs(root) } catch (_: IllegalArgumentException) { null }; Place(if (volume.getDescription(this).contains("USB", true)) "USB stick" else "Memory card", root, size?.availableBytes ?: 0, size?.totalBytes ?: 0, false) }
        }.sortedByDescending { it.main }
        // Sticks that Android shows only through its own window.
        return all + built?.options?.trees.orEmpty().filter { (root, _, _) -> all.none { it.root == root } && trees()[root]?.look(root) != null }.map { (root, name, _) -> Place(name, root, 0, 0, false) }
    }
    override fun apps() = packageManager.getInstalledPackages(0).map { it.packageName }.toSet()
    override fun installed(path: String): Boolean { val file = packageManager.getPackageArchiveInfo(path, 0) ?: return false; return try { packageManager.getPackageInfo(file.packageName, 0).longVersionCode >= file.longVersionCode } catch (_: PackageManager.NameNotFoundException) { false } }
    override fun changed(paths: List<String>) { val all = ArrayList<String>(); for (path in paths) { val file = File(path); if (file.isDirectory) file.walk().take(5000).filterTo(ArrayList()) { it.isFile }.mapTo(all) { it.path } else all += path }; if (all.isNotEmpty()) MediaScannerConnection.scanFile(this, all.toTypedArray(), null, null) }
}

/** Shows how far long work is, so that Android lets it finish. */
class WorkService : Service() {
    private val scope = MainScope()
    override fun onBind(intent: Intent?): IBinder? = null
    private fun notice(task: Task?): Notification = Notification.Builder(this, "work").setSmallIcon(R.drawable.folder).setContentTitle(task?.title ?: "Files").setProgress(100, ((task?.part ?: 0f) * 100).toInt(), (task?.part ?: 0f) == 0f).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(page(this, null))
        .addAction(Notification.Action.Builder(null, "Stop", PendingIntent.getService(this, 2, Intent(this, WorkService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)).build()).build()
    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        val model = (application as FilesApp).model; startForeground(1, notice(model.task), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC); if (intent?.action == "stop") model.stop()
        scope.launch { snapshotFlow { model.task }.collectLatest { task -> if (task == null) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() } else { getSystemService(NotificationManager::class.java).notify(1, notice(task)); delay(500) } } }
        return START_NOT_STICKY
    }
    override fun onTimeout(startId: Int, type: Int) = stopSelf()
    override fun onDestroy() { scope.coroutineContext[kotlinx.coroutines.Job]?.cancel(); super.onDestroy() }
}
fun page(context: Context, open: String?): PendingIntent = PendingIntent.getActivity(context, open.hashCode(), Intent(context, FilesActivity::class.java).putExtra("open", open).setAction("page $open"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

/** Looks once a day if space is low. */
class LowSpaceJob : JobService() {
    override fun onStartJob(job: JobParameters): Boolean {
        val app = application as FilesApp; val place = app.places().firstOrNull { it.main }; val notices = getSystemService(NotificationManager::class.java)
        if (place != null && app.model.options.low && place.free < 2_000_000_000L) notices.notify(2, Notification.Builder(this, "space").setSmallIcon(R.drawable.folder).setContentTitle("Only ${megabytes(place.free)} free").setContentText("Files can show what may go.").setAutoCancel(true).setContentIntent(page(this, "clean")).build()) else notices.cancel(2)
        return false
    }
    override fun onStopJob(job: JobParameters) = false
}

/** The link to Shizuku. It is not touched until the hidden option is on. */
class Helper(private val app: FilesApp) {
    var hand by mutableStateOf<IHand?>(null); private set
    var help by mutableStateOf(Help.Missing); private set
    private val args = Shizuku.UserServiceArgs(ComponentName(app.packageName, HandService::class.java.name)).daemon(false).processNameSuffix("hand").version(app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode.toInt())
    private val link = object : ServiceConnection { override fun onServiceConnected(name: ComponentName, binder: IBinder?) { hand = if (binder?.pingBinder() == true) IHand.Stub.asInterface(binder) else null; look() }; override fun onServiceDisconnected(name: ComponentName) { hand = null; look() } }
    private var listening = false
    private fun state(): Help = when { app.packageManager.getLaunchIntentForPackage(PACKAGE) == null -> Help.Missing; !Shizuku.pingBinder() || Shizuku.isPreV11() -> Help.Asleep; Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> Help.Ask; hand == null -> Help.Asleep; else -> Help.Ready }
    fun look() {
        if (!app.model.options.more) { if (hand != null) { try { Shizuku.unbindUserService(args, link, true) } catch (_: RuntimeException) { }; hand = null }; return }
        if (!listening) { listening = true; Shizuku.addBinderReceivedListenerSticky { look() }; Shizuku.addBinderDeadListener { hand = null; look() }; Shizuku.addRequestPermissionResultListener { _, _ -> look() } }
        help = try { state() } catch (_: RuntimeException) { Help.Asleep }
        if (hand == null && help == Help.Asleep) try { if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) Shizuku.bindUserService(args, link) } catch (_: RuntimeException) { }
    }
    fun ask() = try { if (Shizuku.shouldShowRequestPermissionRationale()) false else { Shizuku.requestPermission(1); true } } catch (_: RuntimeException) { false }
    companion object { const val PACKAGE = "moe.shizuku.privileged.api" }
}
