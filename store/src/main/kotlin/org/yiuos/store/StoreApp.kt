package org.yiuos.store

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.yiuos.shared.PhoneSafe
import org.yiuos.store.core.Catalog
import org.yiuos.store.core.HttpsNet
import org.yiuos.store.core.Sources
import java.io.File

class StoreApp : Application() {
    /** Downloads go on when the person leaves the screen. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val net = HttpsNet()
    val platform by lazy { AndroidPlatform(this) }
    val settings by lazy { Settings(this, PhoneSafe("github")) }
    val store by lazy {
        Store(platform, settings, Catalog(this, platform.phone), net, File(cacheDir, "work"), Sources.all(BuildConfig.MAKER_KEY), BuildConfig.GITHUB_APP, own = Own.all)
    }
    val pictures by lazy { Pictures(net, File(cacheDir, "pictures"), scope) }

    override fun onCreate() {
        super.onCreate()
        DailyCheck.plan(this, settings.automatic)
    }
}

/** Once a day, on Wi-Fi, while nobody is using the phone. */
class DailyCheck : JobService() {
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as StoreApp
        job = app.scope.launch {
            val waiting = app.store.daily()
            if (waiting.isNotEmpty()) tell(waiting)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return true
    }

    private fun tell(waiting: List<Update>) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("updates", "Updates", NotificationManager.IMPORTANCE_LOW))
        manager.notify(
            1,
            Notification.Builder(this, "updates").setSmallIcon(R.drawable.notification)
                .setContentTitle(if (waiting.size == 1) "1 update" else "${waiting.size} updates")
                .setContentText(waiting.joinToString { it.name })
                .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, StoreActivity::class.java).putExtra("screen", "Installed"), PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true).build(),
        )
    }

    companion object {
        fun plan(context: Context, on: Boolean) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            if (!on) return jobs.cancel(1)
            if (jobs.getPendingJob(1) != null) return
            jobs.schedule(
                JobInfo.Builder(1, ComponentName(context, DailyCheck::class.java)).setPeriodic(24 * 3_600_000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setRequiresDeviceIdle(true).setPersisted(true).build(),
            )
        }
    }
}
