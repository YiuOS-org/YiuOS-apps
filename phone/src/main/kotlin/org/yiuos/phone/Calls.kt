package org.yiuos.phone

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.telecom.CallAudioState
import android.telecom.CallScreeningService
import android.telecom.DisconnectCause
import android.telecom.InCallService
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import android.telecom.Call as Line

/** Android binds this while there are calls, if Phone is the phone app. */
class CallService : InCallService() {
    private val app get() = application as PhoneApp
    override fun onCallAdded(call: Line) { super.onCallAdded(call); app.talks.added(this, call) }
    override fun onCallRemoved(call: Line) { super.onCallRemoved(call); app.talks.removed(call) }
    @Deprecated("Android 14 has another one, and still tells this") @Suppress("DEPRECATION")
    override fun onCallAudioStateChanged(state: CallAudioState) { super.onCallAudioStateChanged(state); app.talks.heard(state) }
    override fun onBringToForeground(showDialpad: Boolean) { app.talks.show() }
    override fun onSilenceRinger() { app.talks.quiet() }
    override fun onDestroy() { app.talks.gone(this); super.onDestroy() }
}

/** Decides before the phone rings. No number leaves the phone. */
class Doorman : CallScreeningService() {
    override fun onScreenCall(details: Line.Details) {
        val app = application as PhoneApp
        if (details.callDirection != Line.Details.DIRECTION_INCOMING) { respondToCall(details, CallResponse.Builder().build()); return }
        app.scope.launch { val verdict = app.verdict(numberOf(details)); if (verdict == Verdict.Quiet) app.hush(numberOf(details)); respondToCall(details, answer(verdict)) }
    }
    companion object { fun answer(verdict: Verdict): CallResponse = CallResponse.Builder().run { when (verdict) { Verdict.Ring -> this; Verdict.Quiet -> setSilenceCall(true); Verdict.Stop -> setDisallowCall(true).setRejectCall(true).setSkipNotification(true) } }.build() }
}
fun numberOf(details: Line.Details?): String = if (details == null || details.handlePresentation != TelecomManager.PRESENTATION_ALLOWED && details.handlePresentation != 0) "" else details.handle?.schemeSpecificPart.orEmpty()

/** Holds the real calls and everything that happens around them. */
@Suppress("DEPRECATION")
class Talks(private val app: PhoneApp) : Exchange {
    private var service: CallService? = null
    private val lines = LinkedHashMap<String, Line>()
    private val watchers = HashMap<Line, Line.Callback>()
    private var number = 0
    private var ring: Ring? = null
    private var near: PowerManager.WakeLock? = null
    private var closing: Job? = null
    private var tape: MediaRecorder? = null
    private var tapeAt: Uri? = null

    override var calls by mutableStateOf(emptyList<Live>()); private set
    override var muted by mutableStateOf(false); private set
    override var sound by mutableStateOf(Sound.Ear); private set
    override var sounds by mutableStateOf(listOf(Sound.Ear, Sound.Speaker)); private set
    override var recording by mutableStateOf(false); private set
    override val canRecord get() = app.system && app.model.state.options.record

    fun added(from: CallService, line: Line) {
        service = from; closing?.cancel(); val id = "${++number}"; lines[id] = line
        if (line.parent == null) calls = calls.filter { it.talk != Talk.Over }
        val watcher = object : Line.Callback() {
            override fun onStateChanged(call: Line, state: Int) = look()
            override fun onDetailsChanged(call: Line, details: Line.Details) = look()
            override fun onConferenceableCallsChanged(call: Line, all: List<Line>) = look()
            override fun onParentChanged(call: Line, parent: Line?) = look()
            override fun onChildrenChanged(call: Line, children: List<Line>) = look()
        }
        if (line.state == Line.STATE_RINGING || line.state == Line.STATE_SIMULATED_RINGING) app.cover(numberOf(line.details))
        watchers[line] = watcher; line.registerCallback(watcher); from.callAudioState?.let(::heard); look()
        val live = calls.find { it.id == id } ?: return
        if (live.talk == Talk.Rings) ring = Ring(app, live).also { it.start() } else if (live.out) show()
    }
    fun removed(line: Line) { watchers.remove(line)?.let(line::unregisterCallback); look(); lines.values.remove(line); app.model.load(); after() }
    fun gone(from: CallService) { if (service === from) { service = null; stopTape(); if (lines.isEmpty()) after() } }

    /** Reads all calls again. */
    private fun look() {
        val old = calls.associateBy { it.id }; val now = app.time().toInstant().toEpochMilli()
        val fresh = lines.mapNotNull { (id, line) ->
            // People in a group call are part of that call.
            if (line.parent != null) return@mapNotNull null
            val details = line.details; val before = old[id]; val out = before?.out ?: (details.callDirection == Line.Details.DIRECTION_OUTGOING); val group = if (details.hasProperty(Line.Details.PROPERTY_CONFERENCE)) line.children.size.coerceAtLeast(2) else 0
            val talk = when (line.state) { Line.STATE_RINGING, Line.STATE_SIMULATED_RINGING -> Talk.Rings; Line.STATE_ACTIVE -> Talk.Live; Line.STATE_HOLDING -> Talk.Held; Line.STATE_DISCONNECTED -> Talk.Over; Line.STATE_DISCONNECTING -> before?.talk ?: Talk.Over; else -> Talk.Dials }
            val cause = details.disconnectCause; val since = details.connectTimeMillis.takeIf { it > 0 && (talk != Talk.Dials) } ?: before?.since ?: 0
            val failed = if (talk != Talk.Over || since > 0) "" else when (cause?.code) { DisconnectCause.BUSY -> "Busy"; DisconnectCause.ERROR, DisconnectCause.RESTRICTED -> cause.label?.toString()?.takeIf { it.isNotBlank() } ?: "The call did not work"; else -> "" }
            Live(id, numberOf(details), talk, since, app.lines().indexOf(details.accountHandle?.id.orEmpty()) + 1, out, details.can(Line.Details.CAPABILITY_HOLD) || talk == Talk.Held, line.conferenceableCalls.isNotEmpty() || details.can(Line.Details.CAPABILITY_MERGE_CONFERENCE), group, if (talk == Talk.Over) before?.over?.takeIf { it > 0 } ?: now else 0, failed, cause?.code == DisconnectCause.MISSED, line.state == Line.STATE_SELECT_PHONE_ACCOUNT)
        }
        val options = app.model.state.options
        for (live in fresh) {
            val before = old[live.id]
            if (live.talk == Talk.Live && before?.talk == Talk.Dials && options.buzz) buzz()
            if (live.talk != Talk.Rings && ring?.id == live.id) { ring?.stop(); ring = null }
            if (live.choose) app.model.sim(live.number).let { if (it > 0) choose(live.id, it) }
        }
        calls = fresh + calls.filter { it.talk == Talk.Over && it.id !in lines }.takeIf { fresh.isEmpty() }.orEmpty()
        proximity(); app.tellCalls()
    }
    /** What is left when a call is over. */
    private fun after() {
        if (lines.isNotEmpty()) { look(); return }
        ring?.stop(); ring = null; stopTape(); proximity(); app.tellCalls()
        val last = calls.lastOrNull()
        // A call that nobody answered here says nothing more. The rest stays a moment, for "Call again".
        if (last == null || last.talk != Talk.Over || last.since == 0L && !last.out) close() else { calls = listOf(last); closing?.cancel(); closing = app.scope.launch { delay(12_000); close() } }
    }
    override fun close() { closing?.cancel(); if (lines.isEmpty()) calls = emptyList() }
    fun show() { app.startActivity(Intent(app, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)) }

    // Buttons

    override fun answer(id: String) { ring?.stop(); lines[id]?.answer(VideoProfile.STATE_AUDIO_ONLY) }
    override fun decline(id: String, text: String?) {
        val line = lines[id] ?: return; ring?.stop()
        // Android writes the message itself, so Phone needs no permission for messages.
        val can = text != null && line.details.can(Line.Details.CAPABILITY_RESPOND_VIA_TEXT)
        if (can) line.reject(true, text) else { line.reject(false, null); if (text != null) app.write(numberOf(line.details), text) }
    }
    override fun end(id: String) { lines[id]?.disconnect() }
    override fun hold(id: String, on: Boolean) { lines[id]?.let { if (on) it.hold() else it.unhold() } }
    /** Android puts the other call on hold by itself. */
    override fun swap() { calls.find { it.talk == Talk.Held }?.let { lines[it.id]?.unhold() } }
    override fun merge() { val line = lines[calls.find { it.talk == Talk.Live }?.id] ?: return; val other = line.conferenceableCalls.firstOrNull(); if (other != null) line.conference(other) else line.mergeConference() }
    override fun mute(on: Boolean) { service?.setMuted(on) }
    override fun sound(to: Sound) { service?.setAudioRoute(when (to) { Sound.Speaker -> CallAudioState.ROUTE_SPEAKER; Sound.Air -> CallAudioState.ROUTE_BLUETOOTH; Sound.Wire -> CallAudioState.ROUTE_WIRED_HEADSET; else -> CallAudioState.ROUTE_WIRED_OR_EARPIECE }) }
    fun heard(state: CallAudioState) {
        muted = state.isMuted; val all = Sound.entries.filter { state.supportedRouteMask and bit(it) != 0 }; sounds = all.ifEmpty { listOf(Sound.Ear, Sound.Speaker) }; sound = Sound.entries.find { state.route == bit(it) } ?: Sound.Ear
        ring?.headset(sounds.any { it == Sound.Wire || it == Sound.Air }); proximity(); app.tellCalls()
    }
    private fun bit(sound: Sound) = when (sound) { Sound.Ear -> CallAudioState.ROUTE_EARPIECE; Sound.Speaker -> CallAudioState.ROUTE_SPEAKER; Sound.Wire -> CallAudioState.ROUTE_WIRED_HEADSET; Sound.Air -> CallAudioState.ROUTE_BLUETOOTH }
    override fun tone(id: String, key: Char) { val line = lines[id] ?: return; line.playDtmfTone(key); app.scope.launch { delay(180); line.stopDtmfTone() } }
    override fun silence() { ring?.quiet(); try { app.getSystemService(TelecomManager::class.java).silenceRinger() } catch (_: SecurityException) { } }
    fun quiet() { ring?.quiet() }
    override fun choose(id: String, sim: Int) { val line = lines[id] ?: return; if (sim == 0) line.disconnect() else app.account(sim)?.let { line.phoneAccountSelected(it, false) } }
    override fun another() { app.startActivity(Intent(app, PhoneActivity::class.java).setAction(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    override fun write(number: String) = app.write(number, "")
    override fun again(number: String) { close(); app.call(number, app.model.sim(number)) }

    private fun buzz() { app.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(70, VibrationEffect.DEFAULT_AMPLITUDE)) }
    /** The screen goes dark at the ear. */
    private fun proximity() {
        val ear = calls.any { it.talk == Talk.Live || it.talk == Talk.Dials || it.talk == Talk.Held } && sound == Sound.Ear; val lock = near
        if (ear && lock == null) { val power = app.getSystemService(PowerManager::class.java); if (power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) near = power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "yiuos:ear").also { it.acquire(4 * 3_600_000L) } }
        else if (!ear && lock != null) { near = null; if (lock.isHeld) lock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) }
    }

    // Recording works only when Phone is part of YiuOS. Android lets no other app hear both sides.

    override fun record(on: Boolean) {
        if (!on) { stopTape(); return }
        if (recording || !canRecord) return
        val live = calls.find { it.talk == Talk.Live } ?: return; val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, "${app.model.name(live.number)} ${app.time().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm"))}.m4a"); put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4"); put(MediaStore.MediaColumns.RELATIVE_PATH, if (Build.VERSION.SDK_INT >= 31) "Recordings/Calls" else "Music/Calls"); put(MediaStore.MediaColumns.IS_PENDING, 1) }
        val link = try { app.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) } catch (_: RuntimeException) { null }; val file = link?.let { app.contentResolver.openFileDescriptor(it, "w") }
        if (file == null) { app.say("This could not be recorded"); return }
        val new = MediaRecorder()
        try { new.setAudioSource(MediaRecorder.AudioSource.VOICE_CALL); new.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4); new.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); new.setAudioEncodingBitRate(64_000); new.setAudioSamplingRate(16_000); new.setOutputFile(file.fileDescriptor); new.prepare(); new.start(); tape = new; tapeAt = link; recording = true }
        catch (_: IOException) { new.release(); app.contentResolver.delete(link, null, null); app.say("This could not be recorded") } catch (_: RuntimeException) { new.release(); app.contentResolver.delete(link, null, null); app.say("This could not be recorded") }
        finally { file.close() }
    }
    private fun stopTape() {
        val old = tape ?: return; val link = tapeAt!!; tape = null; recording = false
        val good = try { old.stop(); true } catch (_: RuntimeException) { false }; old.release()
        if (good) { app.contentResolver.update(link, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null); app.say("Recording saved in Music") } else app.contentResolver.delete(link, null, null)
    }
}

/** What happens while one call rings: Android plays the ringtone, this does the rest. */
class Ring(private val app: PhoneApp, live: Live) : SensorEventListener {
    val id = live.id
    private val number = live.number
    private val options = app.model.state.options
    private val sensors = app.getSystemService(SensorManager::class.java)
    private var up = false
    private var player: MediaPlayer? = null
    private var voice: TextToSpeech? = null
    private var hands: Job? = null
    private var on = true

    fun start() {
        if (options.flip) sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        // The people may still be read from Contacts when the first call comes.
        app.scope.launch { app.ready(); if (on && app.model.extra(app.model.who(number)).loud && app.isQuiet()) loud() }
    }
    private fun loud() {
        val tone = app.model.who(number)?.tone?.takeIf { it.isNotEmpty() }?.let(Uri::parse) ?: RingtoneManager.getActualDefaultRingtoneUri(app, RingtoneManager.TYPE_RINGTONE) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: return
        val new = MediaPlayer()
        try { new.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()); new.setDataSource(app, tone); new.isLooping = true; new.setOnPreparedListener { if (on && player === it) it.start() }; new.prepareAsync(); player = new } catch (_: IOException) { new.release() } catch (_: RuntimeException) { new.release() }
    }
    /** Called when Android says where the sound can go. */
    fun headset(there: Boolean) {
        if (!there || hands != null || !on) return
        hands = app.scope.launch { app.ready(); if (options.sayName) sayName(); if (options.hands > 0) { delay(options.hands * 1000L); if (on) app.talks.answer(id) } }
    }
    private fun sayName() {
        val name = app.model.who(number)?.shown ?: "Someone who is not in Contacts"
        voice = TextToSpeech(app) { if (it == TextToSpeech.SUCCESS && on) { voice?.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()); voice?.speak("$name is calling", TextToSpeech.QUEUE_FLUSH, null, "name") } }
    }
    override fun onSensorChanged(event: SensorEvent) { val z = event.values[2]; if (z > 3) up = true else if (z < -8 && up) app.talks.silence() }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    fun quiet() { sensors?.unregisterListener(this); player?.release(); player = null; voice?.shutdown(); voice = null }
    fun stop() { on = false; hands?.cancel(); quiet() }
}
