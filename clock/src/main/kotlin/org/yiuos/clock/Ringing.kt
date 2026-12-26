package org.yiuos.clock

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.yiuos.shared.YiuTheme
import java.util.Locale
import kotlin.math.roundToInt

private val AS_ALARM: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

/** Plays the sound of an alarm and vibrates. */
class Ringer(private val app: ClockApp) {
    private val audio = app.getSystemService(AudioManager::class.java)
    private val hand = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var before: Int? = null
    private var level = 1f
    private var low = false
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(AS_ALARM).build()

    /** Without [loud] it only vibrates, and then it always does. */
    fun play(tone: Tone, loud: Boolean, shake: Boolean = true) {
        stop()
        // A broken sound must not make an alarm silent.
        val worked = loud && sequenceOf(tone.sound, "classic").distinct().any(::start)
        if (worked) {
            before = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            volume((tone.volume / 100f * audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)).roundToInt().coerceAtLeast(1))
            audio.requestAudioFocus(focus)
            if (tone.louder) { level = .06f; hand.postDelayed(::louder, 500) }
            apply()
        }
        if (shake) buzz(app, if (!worked && tone.buzz == Buzz.Off) Buzz.Heartbeat else tone.buzz, true)
    }

    private fun start(sound: String): Boolean {
        val new = MediaPlayer()
        return try {
            new.setAudioAttributes(AS_ALARM)
            val own = RAW[sound]
            if (own != null) app.resources.openRawResourceFd(own).use { new.setDataSource(it.fileDescriptor, it.startOffset, it.length) } else new.setDataSource(app.model.shelf.own(sound).path)
            new.isLooping = true; new.setWakeMode(app, PowerManager.PARTIAL_WAKE_LOCK); new.prepare(); new.start()
            player = new; true
        } catch (_: java.io.IOException) { new.release(); false } catch (_: RuntimeException) { new.release(); false }
    }

    private fun louder() { if (player == null) return; level = (level + .94f / 60).coerceAtMost(1f); apply(); if (level < 1) hand.postDelayed(::louder, 500) }
    private fun apply() { val now = level * if (low) .25f else 1f; player?.setVolume(now, now) }
    /** Makes room for the voice. */
    fun low(on: Boolean) { low = on; apply() }

    private fun volume(to: Int) = try { audio.setStreamVolume(AudioManager.STREAM_ALARM, to, 0) } catch (_: SecurityException) { }

    fun stop() {
        hand.removeCallbacksAndMessages(null)
        low = false; level = 1f
        player?.let { try { it.stop() } catch (_: IllegalStateException) { }; it.release(); audio.abandonAudioFocusRequest(focus) }
        player = null
        before?.let(::volume); before = null
        app.getSystemService(Vibrator::class.java)?.cancel()
    }

    companion object {
        private val RAW = mapOf("light" to R.raw.light, "bells" to R.raw.bells, "birds" to R.raw.birds, "waves" to R.raw.waves, "classic" to R.raw.classic)

        /** During a call it only vibrates. When the phone is silent, the person decides. */
        fun sounds(context: Context, loud: Boolean): Boolean {
            val audio = context.getSystemService(AudioManager::class.java)
            if (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION) return false
            return loud || audio.ringerMode == AudioManager.RINGER_MODE_NORMAL
        }

        @Suppress("DEPRECATION") fun buzz(context: Context, buzz: Buzz, again: Boolean) {
            val motor = context.getSystemService(Vibrator::class.java)?.takeIf { it.hasVibrator() } ?: return
            motor.cancel()
            if (buzz != Buzz.Off) motor.vibrate(VibrationEffect.createWaveform(buzz.pattern, if (again) 0 else -1), AS_ALARM)
        }
    }
}

/** Runs while an alarm or a timer rings. */
class RingService : Service() {
    private val app get() = application as ClockApp
    private val ringer by lazy { Ringer(app) }
    private val hand = Handler(Looper.getMainLooper())
    private var voice: TextToSpeech? = null
    private var awake: PowerManager.WakeLock? = null
    private var playing = ""
    /** The ringing screen shows, so no banner should cover it. */
    var seen = false
        set(new) { if (field != new) { field = new; if (playing.isNotEmpty()) show() } }

    override fun onBind(intent: Intent?) = null
    override fun onCreate() {
        super.onCreate(); running = this
        awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "yiuos:ring").apply { setReferenceCounted(false); acquire(LONG + 60_000) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int { show(); update(); return START_NOT_STICKY }

    private fun show() {
        val model = app.model
        val ring = model.ring
        val name = if (ring != null) ring.name.ifEmpty { "Alarm" } else model.done.joinToString(" and ") { it.name }.ifEmpty { "Clock" }
        val open = PendingIntent.getActivity(this, 0, Intent(this, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val message = app.message(if (seen) ClockApp.RUNS else ClockApp.RINGS, name, if (ring != null) Say.time(app.time(), app.h24) else "Time is up").setCategory(Notification.CATEGORY_ALARM).setOngoing(true).setContentIntent(open).setOnlyAlertOnce(true)
        if (!seen) message.setFullScreenIntent(open, true)
        if (ring != null && ring.snoozes != 0) message.addAction(app.button("Snooze", ClockApp.SNOOZE))
        message.addAction(app.button("Stop", ClockApp.STOP))
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, message.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED) else startForeground(1, message.build())
    }

    /** Rings for what is due now, or ends. */
    fun update() {
        val model = app.model
        val ring = model.ring; val done = model.done
        if (ring == null && done.isEmpty()) return end()
        val now = if (ring != null) "alarms ${ring.alarms} ${ring.since}" else "timers"
        if (now == playing) return
        if (playing.isNotEmpty()) show()
        playing = now
        val alarm = ring?.alarms?.firstOrNull()?.let(model::find)
        ringer.play(alarm?.tone ?: model.state.options.timer, Ringer.sounds(this, model.state.options.loud))
        hand.removeCallbacksAndMessages(null)
        hand.postDelayed(::nobody, LONG)
        if (alarm?.say == true && Ringer.sounds(this, model.state.options.loud)) hand.postDelayed({ speak("It is ${Say.time(app.time(), app.h24)}. ${ring.name}") }, 5000)
    }

    /** Nobody stopped it. It rings again later, or it is told as missed. */
    private fun nobody() {
        val model = app.model
        for (timer in model.done) app.over(timer)
        model.stopTimers()
        if (model.ring != null) for (alarm in model.nobody()) app.missed(alarm)
    }

    private fun speak(words: String) {
        voice = TextToSpeech(this) { worked ->
            val voice = voice ?: return@TextToSpeech
            if (worked != TextToSpeech.SUCCESS || voice.setLanguage(Locale.UK) < 0) return@TextToSpeech
            voice.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            ringer.low(true); hand.postDelayed({ ringer.low(false) }, 5000)
            voice.speak(words, TextToSpeech.QUEUE_FLUSH, null, "time")
        }
    }

    private fun end() { quiet(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    private fun quiet() { hand.removeCallbacksAndMessages(null); playing = ""; ringer.stop(); voice?.shutdown(); voice = null; if (awake?.isHeld == true) awake?.release() }
    override fun onDestroy() { quiet(); if (running === this) running = null; super.onDestroy() }

    companion object {
        /** Ten minutes. */ private const val LONG = 10 * 60_000L
        var running: RingService? = null
            private set
    }
}

/** Over the lock screen, with the screen on. */
abstract class NightWindow : ComponentActivity() {
    protected val app get() = application as ClockApp
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true); setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(0), androidx.activity.SystemBarStyle.dark(0))
    }
}

class RingActivity : NightWindow() {
    override fun onStart() { super.onStart(); RingService.running?.seen = true }
    override fun onStop() { super.onStop(); RingService.running?.seen = false }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            YiuTheme(true) {
                val own = remember { app.model.ring?.alarms?.firstOrNull()?.let(app.model::find)?.scene == Scene.Own }
                val photo by produceState<ImageBitmap?>(null) { if (own) value = withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(app.model.shelf.own(PHOTO).path)?.asImageBitmap() } }
                RingScreen(app.model, photo, app.h24) { finishAndRemoveTask() }
            }
        }
    }
}

const val PHOTO = "photo.jpg"

/** The light before the alarm: ten minutes from dark to bright. */
class LightActivity : NightWindow() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val since = savedInstanceState?.getLong("since") ?: app.counter()
        this.since = since
        setContent {
            val part = remember { mutableFloatStateOf(0f) }
            LaunchedEffect(Unit) {
                while (true) {
                    val now = ((app.counter() - since) / 600_000f).coerceIn(0f, 1f)
                    part.floatValue = now
                    window.attributes = window.attributes.apply { screenBrightness = .01f + .99f * now * now }
                    // A little more every second is slow enough to be invisible, and easy for the phone.
                    if (now >= 1 && app.counter() - since > 720_000) finishAndRemoveTask()
                    delay(1000)
                }
            }
            LaunchedEffect(app.model.ring) { if (app.model.ring != null) { startActivity(Intent(this@LightActivity, RingActivity::class.java)); finishAndRemoveTask() } }
            Box(Modifier.fillMaxSize().clickable(onClickLabel = "Stop the light") { finishAndRemoveTask() }) { LightScreen { part.floatValue } }
        }
    }
    private var since = 0L
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putLong("since", since) }
}
