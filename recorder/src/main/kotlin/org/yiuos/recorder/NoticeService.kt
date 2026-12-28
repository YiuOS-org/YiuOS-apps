package org.yiuos.recorder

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
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Runs while something is recorded, played, written down or saved, with a notice that says so. */
class NoticeService : Service() {
    private val app get() = application as RecorderApp
    private val model get() = app.model
    private val lock by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "yiuos:recorder").apply { setReferenceCounted(false) } }
    private var types = -1; private var session: MediaSession? = null; private var steps: Job? = null
    private val unplugged = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = model.pauseSound() }

    override fun onBind(intent: Intent?) = null
    override fun onCreate() { super.onCreate(); now = this; registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)) }
    override fun onDestroy() { now = null; unregisterReceiver(unplugged); steps?.cancel(); session?.release(); if (lock.isHeld) lock.release(); super.onDestroy() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android wants the notice first, whatever comes then.
        show()
        when (intent?.action) { "pause" -> model.pause(); "mark" -> model.markNow(); "stop" -> model.finish(); "flip" -> model.toggle(); "back" -> model.seek(model.play!!.at - 10_000); "on" -> model.seek(model.play!!.at + 10_000); "quit" -> model.stopHearing() }
        show(); return START_NOT_STICKY
    }

    private fun button(icon: Int, name: String, action: String) = Notification.Action.Builder(Icon.createWithResource(this, icon), name, PendingIntent.getService(this, 0, Intent(this, NoticeService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)).build()

    fun show() {
        val live = model.live; val play = model.play?.takeIf { it.on || session != null && live == null && model.hearing == null }; val hearing = model.hearing; val busy = model.busy
        val quiet = live == null && play?.on != true && hearing == null && busy == null
        val message = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.notification).setColor(0xFFB53E0C.toInt()).setOnlyAlertOnce(true).setOngoing(true).setShowWhen(false).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, RecorderActivity::class.java).putExtra("open", if (live != null) "record" else (hearing?.id ?: play?.id)?.let { "play $it" }).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        if (Build.VERSION.SDK_INT >= 31) message.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        if (live != null) {
            val off = live.paused || live.ringing
            message.setContentTitle(if (live.ringing) "Waits for the call" else if (off) "Paused at ${time(live.length)}" else "Recording").setContentText(when (val marks = live.marks.size) { 0 -> "Tap to open"; 1 -> "1 mark"; else -> "$marks marks" })
            if (!off && !live.skip) message.setShowWhen(true).setUsesChronometer(true).setWhen(System.currentTimeMillis() - live.length)
            message.addAction(button(if (live.paused) R.drawable.mic else R.drawable.pause, if (live.paused) "Go on" else "Pause", "pause")).addAction(button(R.drawable.flag, "Mark", "mark")).addAction(button(R.drawable.stop, "Stop and save", "stop"))
        } else if (play != null) {
            val tape = model.find(play.id); val session = session ?: MediaSession(this, "Recorder").also { session = it; it.isActive = true; it.setCallback(object : MediaSession.Callback() {
                override fun onPlay() { if (model.play?.on == false) model.toggle() }
                override fun onPause() = model.pauseSound()
                override fun onSeekTo(to: Long) = model.seek(to)
                override fun onRewind() { model.play?.let { model.seek(it.at - 10_000) } }
                override fun onFastForward() { model.play?.let { model.seek(it.at + 10_000) } }
            }) }
            session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, tape?.name.orEmpty()).putLong(MediaMetadata.METADATA_KEY_DURATION, tape?.length ?: 0).build())
            session.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_REWIND or PlaybackState.ACTION_FAST_FORWARD).setState(if (play.on) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, play.at, if (play.on) play.speed else 0f).build())
            message.setContentTitle(tape?.name).setContentText(tape?.let { time(it.length) }).addAction(button(R.drawable.back, "10 seconds back", "back")).addAction(button(if (play.on) R.drawable.pause else R.drawable.play, if (play.on) "Pause" else "Play", "flip")).addAction(button(R.drawable.on, "10 seconds on", "on")).setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
        } else if (hearing != null) message.setContentTitle("Writing it down, ${(hearing.part * 100).toInt()}%").setContentText(model.find(hearing.id)?.name).setProgress(100, (hearing.part * 100).toInt(), hearing.part == 0f).addAction(button(R.drawable.stop, "Stop here", "quit"))
        else message.setContentTitle(busy ?: "Recorder")

        val want = (if (live != null && Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0) or (if (play?.on == true) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0) or
            (if (hearing != null || busy != null || live != null && Build.VERSION.SDK_INT < 30 || quiet) (if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else 0)
        // The types are told again only when they change: the microphone may not be asked for from behind.
        if (want != types) { types = want; startForeground(1, message.build(), want) } else getSystemService(NotificationManager::class.java).notify(1, message.build())
        if (live != null || hearing != null || busy != null || play?.on == true) { if (!lock.isHeld) lock.acquire(24 * 3_600_000L) } else if (lock.isHeld) lock.release()
        if (hearing != null) { if (steps?.isActive != true) steps = app.scope.launch { while (model.hearing != null) { delay(3000); show() } } } else { steps?.cancel(); steps = null }
        if (play == null) { session?.release(); session = null }
        if (quiet) { if (play != null) { stopForeground(STOP_FOREGROUND_DETACH); getSystemService(NotificationManager::class.java).notify(1, message.setOngoing(false).build()); types = -1 } else { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() } }
    }
    /** Only so many hours a day are allowed for this. What is written down stays. */
    override fun onTimeout(startId: Int, type: Int) { model.stopHearing(); if (model.live == null && model.play?.on != true) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() } }

    companion object {
        const val CHANNEL = "now"
        private var now: NoticeService? = null
        fun look(app: RecorderApp) {
            val running = now; if (running != null) return running.show(); val model = app.model; if (model.live == null && model.play?.on != true && model.hearing == null && model.busy == null) return
            app.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "While Recorder works", NotificationManager.IMPORTANCE_LOW))
            try { app.startForegroundService(Intent(app, NoticeService::class.java)) } catch (_: IllegalStateException) { }
        }
    }
}
