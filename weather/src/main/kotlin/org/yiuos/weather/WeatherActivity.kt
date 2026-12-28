package org.yiuos.weather

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.yiuos.shared.YiuTheme
import org.yiuos.shared.wholeScreen

class WeatherActivity : ComponentActivity(), Outside {
    private val app get() = application as WeatherApp; private val model get() = app.model; private val open = mutableStateOf<String?>(null)
    override val looking get() = app.looking; override var mayTell by mutableStateOf(false); private set
    private val kept by lazy { getSharedPreferences("asked", MODE_PRIVATE) }

    override fun onCreate(state: Bundle?) {
        wholeScreen(); super.onCreate(state); if (state == null) take(intent)
        setContent { YiuTheme { WeatherScreens(model, this, open); val known = model.watched?.let(model::of) != null
            // Once, when there is something to tell about: may Weather tell it?
            LaunchedEffect(known) { if (known && Build.VERSION.SDK_INT >= 33 && !app.mayTell() && !kept.getBoolean("tell", false)) { kept.edit().putBoolean("tell", true).apply(); tell.launch(Manifest.permission.POST_NOTIFICATIONS) } } } }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { model.clock = app.time(); delay(60_000 - app.time() % 60_000) } } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }
    private fun take(intent: Intent) { if (intent.getStringExtra("open") == "watched") { model.watched?.let(model::show); open.value = "main" } }
    override fun onStart() { super.onStart(); mayTell = app.mayTell(); app.renew(); if (model.places.any { it.here } && app.mayFind()) app.find(true) }
    override fun onStop() { super.onStop(); app.look() }

    override fun renew() { if (!model.failed && model.stale(2).isEmpty()) model.said = "This is the newest" to null else app.renew(2) }
    override fun search(words: String, done: (List<Place>?) -> Unit) = app.search(words, done)

    private val place = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (app.mayFind()) app.find(false) else model.said = "Weather may not look where you are. You can type the name of your town" to null }
    override fun where() { if (!model.options.where) model.change(model.options.copy(where = true)); val needed = app.needed(); if (needed.all { checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED }) app.find(false) else place.launch(needed) }

    private val tell = registerForActivityResult(ActivityResultContracts.RequestPermission()) { mayTell = app.mayTell(); app.plan() }
    override fun askTell() {
        if (Build.VERSION.SDK_INT >= 33 && (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) || !kept.getBoolean("tell", false))) { kept.edit().putBoolean("tell", true).apply(); tell.launch(Manifest.permission.POST_NOTIFICATIONS) }
        else try { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) } catch (_: ActivityNotFoundException) { try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) } catch (_: ActivityNotFoundException) { } }
    }
    override fun widget(kind: String) { if (!Widgets.offer(app, kind)) model.said = "Hold an empty place on Home and choose Widgets" to null }
}
