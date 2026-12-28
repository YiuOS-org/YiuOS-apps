package org.yiuos.weather

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.location.Location
import android.text.format.DateFormat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.yiuos.shared.Towns
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.ZoneId

class WeatherApp : Application() {
    val scope = MainScope()
    /** Tests put their own clock and answers here. */
    var time: () -> Long = System::currentTimeMillis
    var get: (String) -> String? = ::fetch
    private val shelf = object : Shelf {
        private fun file(name: String) = File(filesDir, name.replace(' ', '-') + ".txt")
        override fun load(name: String) = try { file(name).takeIf { it.exists() }?.readText() } catch (_: IOException) { null }
        override fun save(name: String, text: String?) { val to = file(name); if (text == null) { to.delete(); return }; try { val new = File(filesDir, to.name + ".new"); new.writeText(text); new.renameTo(to) } catch (_: IOException) { } }
    }
    val model by lazy { WeatherModel(shelf, { time() }, { DateFormat.is24HourFormat(this) }, { ZoneId.systemDefault() }) }
    private val towns = Towns { assets.open("towns.bin") }
    private val notices by lazy { getSystemService(NotificationManager::class.java).apply { createNotificationChannel(NotificationChannel(CHANNEL, "Rain, wind and the morning line", NotificationManager.IMPORTANCE_DEFAULT)) } }

    // Asking the service

    private var work: Job? = null; private var minutes = Int.MAX_VALUE
    /** Asks for the places whose forecast is older than [older] minutes. While it runs, it also takes places that are new. */
    fun renew(older: Int = usual()): Job {
        minutes = minOf(minutes, older); work?.takeIf { it.isActive }?.let { return it }
        model.busy = true
        return scope.launch {
            val tried = HashSet<Place>(); var good = true
            try {
                while (true) {
                    val place = model.stale(minutes).firstOrNull { it !in tried } ?: break; tried += place
                    val (forecast, air) = withContext(Dispatchers.IO) { get(Service.forecast(place)).let { it to if (it == null) null else get(Service.air(place)) } }
                    if (!model.take(place, forecast, air)) { good = false; if (forecast == null) break }
                }
                if (tried.isNotEmpty()) model.failed = !good
            } finally { minutes = Int.MAX_VALUE; model.busy = false; model.clock = time() }
            look()
        }.also { work = it }
    }
    /** When only opening the app renews, that should give something new. */
    fun usual() = if (model.options.renew == 0) 15 else model.options.renew * 60 - 5
    fun search(words: String, done: (List<Place>?) -> Unit) { scope.launch { done(withContext(Dispatchers.IO) { get(Service.search(words))?.let(Service::found) }) } }

    private fun fetch(link: String): String? = try {
        val line = URL(link).openConnection() as HttpURLConnection
        // Without this, Android would tell the model of the phone.
        line.setRequestProperty("User-Agent", "YiuOS"); line.connectTimeout = 10_000; line.readTimeout = 15_000; line.useCaches = false
        try { if (line.responseCode == 200) line.inputStream.use { from -> val out = ByteArrayOutputStream(); val part = ByteArray(8192); while (out.size() < 1_000_000) { val n = from.read(part); if (n < 0) break; out.write(part, 0, n) }; out.toString("UTF-8") } else null } finally { line.disconnect() }
    } catch (_: IOException) { null } catch (_: SecurityException) { null }

    // Notices, the next look and the widgets

    fun mayTell() = notices.areNotificationsEnabled() && (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    /** Tells what there is to tell, draws the widgets and plans the next look. */
    fun look() {
        if (mayTell()) for (n in model.due()) notices.notify(n.key.substringBefore(' '), 1, Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.notification).setContentTitle(n.title).setContentText(n.text).setStyle(Notification.BigTextStyle().bigText(n.text)).setAutoCancel(true).setContentIntent(open()).setShowWhen(true).setCategory(Notification.CATEGORY_REMINDER).build())
        Widgets.draw(this); plan()
    }
    fun open(): PendingIntent = PendingIntent.getActivity(this, 0, Intent(this, WeatherActivity::class.java).putExtra("open", "watched").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun wake(which: Int) = PendingIntent.getBroadcast(this, which, Intent(this, Wakes::class.java).setAction(LOOK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun plan() {
        val alarms = getSystemService(AlarmManager::class.java); val next = if (mayTell()) model.next() else null
        // The first comes at most ten minutes late, the second also reaches a phone that sleeps deeply. Neither needs a permission. What the first tells, the second does not tell again.
        if (next == null) { alarms.cancel(wake(0)); alarms.cancel(wake(1)) } else { alarms.setWindow(AlarmManager.RTC_WAKEUP, next, 10 * 60_000, wake(0)); alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, wake(1)) }
        val o = model.options; val jobs = getSystemService(JobScheduler::class.java); val use = o.renew > 0 && model.places.isNotEmpty() && (Widgets.any(this) || mayTell() && (o.rain || o.morning || o.strong)); val every = o.renew * 3_600_000L; val old = jobs.getPendingJob(1)
        if (!use) jobs.cancel(1) else if (old?.intervalMillis != every) jobs.schedule(JobInfo.Builder(1, ComponentName(this, RenewJob::class.java)).setPeriodic(every).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
    }

    // Where the phone is

    var looking by mutableStateOf(false); private set
    private fun has(name: String) = checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED
    fun mayFind() = has(Manifest.permission.ACCESS_COARSE_LOCATION)
    /** Without a service that knows the networks around, old Android gives a rough place only to apps that may have the exact one. Weather makes it rough itself. */
    fun needed(): Array<String> = if (Build.VERSION.SDK_INT <= 30 && LocationManager.NETWORK_PROVIDER !in getSystemService(LocationManager::class.java).allProviders) arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION) else arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION)

    /** [quiet] says nothing when it finds nothing. */
    @SuppressLint("MissingPermission")
    fun find(quiet: Boolean) {
        if (looking || !model.options.where) return; val all = getSystemService(LocationManager::class.java); fun say(text: String) { if (!quiet) model.said = text to null }
        if (!all.isLocationEnabled) { say("Location is turned off on this phone. You can also type the name of your town"); return }
        looking = true
        scope.launch {
            var got: Location? = null
            val listener = object : LocationListener { override fun onLocationChanged(new: Location) { got = new }; override fun onProviderEnabled(name: String) {}; override fun onProviderDisabled(name: String) {}; @Deprecated("Android 10 still calls it") override fun onStatusChanged(name: String?, status: Int, extras: Bundle?) {} }
            var any = false
            for (name in all.getProviders(true)) try { all.getLastKnownLocation(name)?.takeIf { time() - it.time in 0 until 10 * 60_000 }?.let { got = it }; if (name != LocationManager.PASSIVE_PROVIDER) { all.requestLocationUpdates(name, 0, 0f, listener, mainLooper); any = true } } catch (_: SecurityException) { } catch (_: IllegalArgumentException) { }
            if (any) withTimeoutOrNull(if (quiet) 30_000L else 90_000L) { while (got == null) delay(200) }
            all.removeUpdates(listener); looking = false; val at = got
            if (at == null) say("Could not find where you are. Outside it works better, or type the name of your town") else found(at.latitude, at.longitude)
        }
    }
    /** The name of the town comes from a list in the app. */
    fun found(lat: Double, lon: Double) { scope.launch { val name = withContext(Dispatchers.IO) { towns.near(lat, lon) }; if (model.here(lat, lon, name)) renew() } }

    companion object { const val LOOK = "org.yiuos.weather.LOOK"; private const val CHANNEL = "weather" }
}

/** Looks again when it is time, and after the phone starts. */
class Wakes : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as WeatherApp
        if (intent.action !in setOf(WeatherApp.LOOK, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) return
        if (intent.action != WeatherApp.LOOK || app.model.options.renew == 0) { app.look(); return }
        // The newest forecast first, if it comes quickly.
        val wait: PendingResult? = goAsync(); app.scope.launch { try { if (withTimeoutOrNull(8_000) { app.renew(20).join() } == null) app.look() } finally { wait?.finish() } }
    }
}

/** Renews in the background as often as the person wants. */
class RenewJob : JobService() {
    private var work: Job? = null
    override fun onStartJob(job: JobParameters): Boolean { val app = application as WeatherApp; work = app.scope.launch { app.renew().join(); jobFinished(job, false) }; return true }
    override fun onStopJob(job: JobParameters): Boolean { work?.cancel(); return false }
}
