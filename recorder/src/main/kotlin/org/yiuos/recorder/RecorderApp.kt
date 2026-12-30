package org.yiuos.recorder

import org.yiuos.shared.*
import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.text.format.DateFormat
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class RecorderApp : Application() {
    val scope = MainScope()
    val better by lazy { File(filesDir, "better.bin") }
    private val studio by lazy { PhoneStudio(this) }
    val model by lazy { RecorderModel(Shelf(filesDir), Options(getSharedPreferences("kept", MODE_PRIVATE)), studio, scope, Dispatchers.IO, cacheDir, { ZonedDateTime.now() }, ::clock, ::say, ::changed) }
    private var ticks: Job? = null

    override fun onCreate() {
        super.onCreate()
        // Files of a cut that never ended belong to nothing. Then a recording that ended suddenly is saved.
        val old = model.tapes; val shelf = model.shelf; model.rescue(); model.tidy(); if (old.isNotEmpty() && model.busy == null) shelf.tidy(old)
        scope.launch(Dispatchers.IO) { listOf("share", "say").forEach { File(cacheDir, it).deleteRecursively() } }
    }
    fun clock(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(this)) "H:mm" else "h:mm a", Locale.ENGLISH))
    fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    private fun changed() {
        if (model.play?.on == true) { if (ticks?.isActive != true) ticks = scope.launch { while (isActive) { model.tick(); delay(100) } } } else { ticks?.cancel(); ticks = null }
        NoticeService.look(this)
    }
}

class PhoneStudio(private val app: RecorderApp) : Studio {
    override fun mic(part: File, options: Options, tell: Listener): Mic = PhoneMic(app, part, options, tell)
    override fun finish(part: File, to: File) = Media.finish(part, to)
    override fun make(pieces: List<Piece>, to: File, quality: Quality?) = Media.make(pieces, to, quality)
    override fun length(file: File) = Media.length(file)
    override fun levels(file: File, length: Long) = Media.levels(file, length)
    override fun player(): Player = PhonePlayer(app) { app.model.pauseSound() }
    override val ear by lazy { PhoneEar(app.assets, app.better) }
    override val speaker by lazy { PhoneSpeaker(app) }
}

/** [quiet] is called when something more important makes a sound. */
class PhonePlayer(context: Context, private val quiet: () -> Unit) : Player {
    private var player: MediaPlayer? = null; private var fx: LoudnessEnhancer? = null; private var rate = 1f; private val audio = context.getSystemService(AudioManager::class.java)
    private val voice = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(voice).setWillPauseWhenDucked(true).setOnAudioFocusChangeListener { if (it < 0) quiet() }.build()
    override val at get() = try { player?.currentPosition?.toLong() ?: 0 } catch (_: IllegalStateException) { 0 }
    override fun open(file: File, end: () -> Unit): Boolean {
        close(); val new = MediaPlayer()
        return try { new.setAudioAttributes(voice); new.setDataSource(file.path); new.setOnCompletionListener { audio.abandonAudioFocusRequest(focus); end() }; new.setOnErrorListener { _, _, _ -> quiet(); true }; new.prepare(); player = new; rate = 1f; true } catch (_: IOException) { new.release(); false } catch (_: IllegalStateException) { new.release(); false }
    }
    // Setting the speed also starts it, so that waits until it plays.
    override fun play() { val now = player ?: return; audio.requestAudioFocus(focus); try { now.start(); now.playbackParams = now.playbackParams.setSpeed(rate) } catch (_: IllegalStateException) { } }
    override fun pause() { try { player?.pause() } catch (_: IllegalStateException) { }; audio.abandonAudioFocusRequest(focus) }
    override fun seek(to: Long) { try { player?.seekTo(to, MediaPlayer.SEEK_CLOSEST) } catch (_: IllegalStateException) { } }
    override fun speed(to: Float) { rate = to; val now = player ?: return; try { if (now.isPlaying) now.playbackParams = now.playbackParams.setSpeed(to) } catch (_: IllegalStateException) { } }
    override fun loud(on: Boolean) { fx?.release(); fx = null; val now = player ?: return; if (on) fx = try { LoudnessEnhancer(now.audioSessionId).apply { setTargetGain(1200); enabled = true } } catch (_: RuntimeException) { null } }
    override fun close() { fx?.release(); fx = null; player?.release(); player = null; audio.abandonAudioFocusRequest(focus) }
}

