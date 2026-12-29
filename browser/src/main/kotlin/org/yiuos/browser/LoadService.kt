package org.yiuos.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import org.mozilla.geckoview.WebResponse
import java.io.IOException
import java.io.OutputStream

internal fun WebResponse.head(name: String) = headers.entries.firstOrNull { it.key.equals(name, true) }?.value
internal fun WebResponse.long(name: String) = head(name)?.trim()?.toLongOrNull() ?: 0
internal fun WebResponse.coming(): Coming? { val from = body ?: return null; if (statusCode !in 200..299) { from.close(); return null }; setReadTimeoutMillis(60_000); return Coming(from, if (head("content-encoding") == null) long("content-length") else 0, statusCode == 206) }

/** Downloads of the phone, through the list of files that Android keeps. */
class Downloads(private val c: Context) : Disk { private val files get() = c.contentResolver
    /** The memory card, as Android calls it. */ private fun card() = try { MediaStore.getExternalVolumeNames(c).firstOrNull { it != MediaStore.VOLUME_EXTERNAL_PRIMARY } } catch (_: RuntimeException) { null }
    override fun make(name: String, type: String, card: Boolean): String { val v = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, name); if ('/' in type) put(MediaStore.Downloads.MIME_TYPE, type); put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS); put(MediaStore.Downloads.IS_PENDING, 1) }; val on = if (card) card() else null; if (on != null) try { files.insert(MediaStore.Downloads.getContentUri(on), v)?.let { return "$it" } } catch (_: RuntimeException) { }; return (files.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: throw IOException("no place")).toString() }
    private fun ours(at: String) = Uri.parse(at).authority == MediaStore.AUTHORITY
    override fun open(at: String, more: Boolean): OutputStream = files.openOutputStream(Uri.parse(at), if (more) "wa" else "wt") ?: throw IOException("no file")
    override fun whole(at: String) { if (ours(at)) files.update(Uri.parse(at), ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null) }
    override fun drop(at: String) { try { if (ours(at)) files.delete(Uri.parse(at), null, null) else android.provider.DocumentsContract.deleteDocument(files, Uri.parse(at)) } catch (_: RuntimeException) { } catch (_: IOException) { } }
}

/** Keeps Browser awake while files are on their way, and shows how far they are. */
class LoadService : Service() { private val app get() = application as BrowserApp; private val main = Handler(Looper.getMainLooper())
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int { if (i?.action == "stop") app.loads.all.filter { it.state == State.Now }.forEach(app.loads::pause); try { startForeground(1, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) } catch (e: IllegalStateException) { stopSelf(); return START_NOT_STICKY }; main.removeCallbacksAndMessages(null); look(); return START_NOT_STICKY }
    private fun look() { if (app.loads.busy == 0) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() } else { getSystemService(NotificationManager::class.java).notify(1, note()); main.postDelayed(::look, 1000) } }
    override fun onTimeout(id: Int, type: Int) { app.loads.all.filter { it.state == State.Now }.forEach(app.loads::pause); stopSelf() }
    override fun onDestroy() { main.removeCallbacksAndMessages(null); super.onDestroy() }
    private fun note(): Notification { val all = app.loads.all.filter { it.state == State.Now }; val one = all.singleOrNull(); getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("loads", "Downloads", NotificationManager.IMPORTANCE_LOW)); val same = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT; val size = all.sumOf { it.size }
        return Notification.Builder(this, "loads").setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(if (one != null && !one.private) one.name else if (all.size <= 1) "A file is on its way" else "${all.size} files are on their way").setOngoing(true).setOnlyAlertOnce(true).setProgress(100, if (size > 0) (all.sumOf { it.have } * 100 / size).toInt() else 0, size <= 0 || all.any { it.size <= 0 })
            .setContentIntent(PendingIntent.getActivity(this, 1, Intent(this, BrowserActivity::class.java).putExtra("open", "saved Downloads"), same)).addAction(Notification.Action.Builder(null, "Pause", PendingIntent.getService(this, 2, Intent(this, LoadService::class.java).setAction("stop"), same)).build()).build() }
    companion object { fun begin(c: Context) { try { c.startForegroundService(Intent(c, LoadService::class.java)) } catch (e: IllegalStateException) { } } }
}
