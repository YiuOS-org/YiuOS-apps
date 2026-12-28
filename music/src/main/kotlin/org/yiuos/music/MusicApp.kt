@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package org.yiuos.music

import android.app.Application
import android.content.Intent
import android.database.ContentObserver
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

class MusicApp : Application(), SensorEventListener {
    val scope = MainScope(); val deck by lazy { PhoneDeck(this) }; val shelf by lazy { PhoneShelf(this) }; private val kept by lazy { getSharedPreferences("kept", MODE_PRIVATE) }
    val model: MusicModel by lazy { MusicModel(scope, Dispatchers.IO, deck, shelf, { kept.getString(it, "").orEmpty() }, { k, v -> kept.edit().putString(k, v).apply() }, System::currentTimeMillis).also(::follow) }
    private var reload: Job? = null; private var feels = false; private var still = 0f
    private fun follow(model: MusicModel) {
        scope.launch { snapshotFlow { model.on }.collectLatest { on -> if (on) { try { startService(Intent(this@MusicApp, MusicService::class.java)) } catch (_: IllegalStateException) { }; var last = SystemClock.elapsedRealtime(); while (true) { delay(model.pace()); val now = SystemClock.elapsedRealtime(); model.tick(now - last); last = now; feel(model) } } else feel(null) } }
        contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) { if (!model.ready) return; reload?.cancel(); reload = scope.launch { delay(1500); model.load() } } })
    }
    /** Feels only in the last minute if somebody holds the phone. */
    private fun feel(model: MusicModel?) { val want = model?.nap?.let { it.pick && it.end - System.currentTimeMillis() < 62_000 } == true; if (want == feels) return; feels = want; val sensors = getSystemService(SensorManager::class.java); if (want) { still = 0f; sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sensors.registerListener(this, it, 200_000) } } else sensors.unregisterListener(this) }
    override fun onSensorChanged(e: SensorEvent) { val v = e.values[0] * 1.3f + e.values[1] + e.values[2] * .7f; if (still != 0f && abs(v - still) > 1.4f) model.held(); still = if (still == 0f) v else still * .8f + v * .2f }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
