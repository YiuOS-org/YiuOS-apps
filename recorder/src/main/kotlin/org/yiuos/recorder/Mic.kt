package org.yiuos.recorder

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Records on its own thread. */
interface Mic {
    var paused: Boolean; var skip: Boolean
    /** Ends the recording. It returns when everything is written. */
    fun stop()
}

/** What the microphone tells ten times a second: how long the recording is, how loud it is now, and whether that was kept. */
interface Listener { fun heard(length: Long, level: Int, kept: Int, leftOut: Long); fun ringing(on: Boolean); fun failed(why: String) }

@SuppressLint("MissingPermission")
class PhoneMic(private val context: Context, private val part: File, private val options: Options, private val tell: Listener) : Mic {
    @Volatile override var paused = false
    @Volatile override var skip = options.skip
    @Volatile private var over = false
    private val thread = Thread(::run, "recording").apply { priority = Thread.MAX_PRIORITY; start() }
    override fun stop() { over = true; thread.join(8000) }

    private fun run() {
        val quality = options.quality; val rate = quality.rate; val shape = if (quality.channels == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val source = when (options.use) { "Music" -> MediaRecorder.AudioSource.MIC; "Lecture" -> MediaRecorder.AudioSource.CAMCORDER; else -> MediaRecorder.AudioSource.VOICE_RECOGNITION }
        val block = rate / 10 * quality.channels
        val mic = try { AudioRecord(source, rate, shape, AudioFormat.ENCODING_PCM_16BIT, maxOf(AudioRecord.getMinBufferSize(rate, shape, AudioFormat.ENCODING_PCM_16BIT), block * 2 * 8)) } catch (_: IllegalArgumentException) { null } catch (_: SecurityException) { null }
        if (mic?.state != AudioRecord.STATE_INITIALIZED) { mic?.release(); tell.failed("The microphone does not work"); return }
        val fx = listOfNotNull(if (options.clean && NoiseSuppressor.isAvailable()) NoiseSuppressor.create(mic.audioSessionId)?.apply { enabled = true } else null, if (options.use == "Music" && AutomaticGainControl.isAvailable()) AutomaticGainControl.create(mic.audioSessionId)?.apply { enabled = false } else null)
        val audio = context.getSystemService(AudioManager::class.java); var pen: Pen? = null
        try {
            pen = if (quality.kind == "wav") WavPen(part, rate, quality.channels) else AacPen(FileOutputStream(part), rate, quality.channels, quality.bits)
            val gate = Gate(); val held = ArrayDeque<ShortArray>(); var kept = 0L; var ringing = false; var turn = 0
            mic.startRecording(); if (mic.recordingState != AudioRecord.RECORDSTATE_RECORDING) { tell.failed("Another app uses the microphone"); return }
            while (!over) {
                if (++turn % 5 == 0) {
                    val call = options.calls && audio.mode != AudioManager.MODE_NORMAL; if (call != ringing) { ringing = call; tell.ringing(call) }
                    if (turn % 20 == 0) (pen as? AacPen)?.flush()
                    if (turn % 100 == 0 && part.usableSpace < 30_000_000) { tell.failed("The phone is full. The recording is saved until here."); return }
                }
                if (paused || ringing) {
                    // The microphone is off while it waits, and Android shows that.
                    if (mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) mic.stop(); Thread.sleep(100); continue
                } else if (mic.recordingState != AudioRecord.RECORDSTATE_RECORDING) mic.startRecording()
                val sound = ShortArray(block); val count = mic.read(sound, 0, block); if (count < 0) { tell.failed("Another app took the microphone. The recording is saved until here."); return }; if (count == 0) continue
                val level = Levels.of(sound, count); val steps = if (skip) gate.put(level) else 1
                if (steps == 0) { held.addLast(sound); if (held.size > Gate.LEAD) held.removeFirst() } else { repeat(steps - 1) { held.removeFirstOrNull()?.let { pen.put(it, it.size); kept += it.size } }; held.clear(); pen.put(sound, count); kept += count }
                tell.heard(kept * 1000 / (rate * quality.channels), level, steps, gate.leftOut)
            }
        } catch (_: IOException) { tell.failed("The recording could not be saved.") } catch (_: IllegalStateException) { tell.failed("The microphone does not work") } finally {
            try { mic.stop() } catch (_: IllegalStateException) { }; fx.forEach { it.release() }; mic.release(); try { pen?.close() } catch (_: IOException) { } catch (_: IllegalStateException) { }
        }
    }
}
