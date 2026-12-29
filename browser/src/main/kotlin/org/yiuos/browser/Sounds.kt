package org.yiuos.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.IBinder
import android.util.Rational
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.MediaSession

/** The video or music of a page. It makes way for calls and stops when the earphones are pulled out. */
class Sounds(private val app: BrowserApp) {
    var page: Page? = null; private set; private var media: MediaSession? = null; var on = false; private set; private var wide = 16; private var high = 9; private var title = ""
    private val audio = app.getSystemService(AudioManager::class.java); private var waits = false; private var listens = false
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()).setOnAudioFocusChangeListener({ c -> when (c) {
        AudioManager.AUDIOFOCUS_LOSS -> { waits = false; media?.pause() }; AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { waits = on; media?.pause() }; AudioManager.AUDIOFOCUS_GAIN -> if (waits) { waits = false; media?.play() } } }, app.main).build()
    private val pulled = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { media?.pause() } }
    /** How the small window is cut. Android takes no very long ones. */ val shape: Rational get() = Rational(wide, high).let { r -> if (r.toFloat() > 2.3f) Rational(23, 10) else if (r.toFloat() < .44f) Rational(44, 100) else r }
    /** Private pages do not say what they play. */ val name get() = page.let { p -> if (p == null || p.hidden) "A page is playing" else title.ifEmpty { p.shown } }
    fun plays(p: Page) = on && page === p
    fun flip() { if (on) media?.pause() else media?.play() }
    fun pause() { waits = false; media?.pause() }
    fun gone(p: Page) { if (page === p) set(false).also { page = null; media = null } }

    private fun set(now: Boolean) { if (on == now) return; on = now; if (now) { audio.requestAudioFocus(focus); if (!listens) { listens = true; app.registerReceiver(pulled, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)) } } else { if (!waits) audio.abandonAudioFocusRequest(focus); if (listens) { listens = false; app.unregisterReceiver(pulled) } }; SoundService.now?.look() }
    fun of(p: Page) = object : MediaSession.Delegate {
        override fun onPlay(s: GeckoSession, m: MediaSession) { if (page !== p) { media?.takeIf { on }?.pause(); on = false; title = "" }; page = p; media = m; set(true) }
        override fun onPause(s: GeckoSession, m: MediaSession) { if (page === p) set(false) }
        override fun onStop(s: GeckoSession, m: MediaSession) { if (page === p) set(false) }
        override fun onDeactivated(s: GeckoSession, m: MediaSession) = gone(p)
        override fun onMetadata(s: GeckoSession, m: MediaSession, d: MediaSession.Metadata) { if (page === p || page == null) { title = d.title.orEmpty(); SoundService.now?.look() } }
        override fun onFullscreen(s: GeckoSession, m: MediaSession, full: Boolean, of: MediaSession.ElementMetadata?) { if (of != null && of.width > 0 && of.height > 0) { wide = of.width.toInt(); high = of.height.toInt() } }
    }
}

/** Keeps the sound of a page going while Browser is away, with a notice to stop it. */
class SoundService : Service() { private val sounds get() = (application as BrowserApp).sounds
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int { now = this; when (i?.action) { "flip" -> sounds.flip(); "end" -> { sounds.pause(); end(); return START_NOT_STICKY } }
        try { startForeground(3, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) } catch (_: IllegalStateException) { stopSelf() }; return START_NOT_STICKY }
    override fun onDestroy() { now = null; super.onDestroy() }
    /** Browser was wiped away from the list of open apps. */ override fun onTaskRemoved(i: Intent?) { sounds.pause(); end() }
    fun look() = getSystemService(NotificationManager::class.java).notify(3, note())
    fun end() { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    private fun note(): Notification { getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("sound", "Sound of a page", NotificationManager.IMPORTANCE_LOW)); val same = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT; val hidden = sounds.page?.hidden == true
        fun act(name: String, what: String) = Notification.Action.Builder(null, name, PendingIntent.getService(this, what.length, Intent(this, SoundService::class.java).setAction(what), same)).build()
        return Notification.Builder(this, "sound").setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(sounds.name).setContentText("Browser").setOngoing(sounds.on).setOnlyAlertOnce(true).setVisibility(if (hidden) Notification.VISIBILITY_SECRET else Notification.VISIBILITY_PRIVATE)
            .setContentIntent(PendingIntent.getActivity(this, 5, Intent(this, if (hidden) PrivateActivity::class.java else BrowserActivity::class.java), same)).addAction(act(if (sounds.on) "Pause" else "Play", "flip")).addAction(act("Stop", "end")).setStyle(Notification.MediaStyle().setShowActionsInCompactView(0, 1)).build() }
    companion object { var now: SoundService? = null; private set
        /** Only while Browser is still in front. */ fun begin(c: Context) { try { c.startForegroundService(Intent(c, SoundService::class.java)) } catch (_: IllegalStateException) { } } }
}
