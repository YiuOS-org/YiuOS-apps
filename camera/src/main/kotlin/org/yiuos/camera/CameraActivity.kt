package org.yiuos.camera

import android.Manifest
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.MediaActionSound
import android.net.Uri
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.PersistableBundle
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraInfo
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.wholeScreen
import java.io.IOException
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** Opened from the lock screen. */ class LockedCameraActivity : CameraActivity()
/** Opened by another app that wants one photo or video. */ class AskedCameraActivity : CameraActivity()

open class CameraActivity : ComponentActivity(), Outside, SensorEventListener {
    private val app get() = application as CameraApp; private val model get() = app.model; private fun has(name: String) = checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED
    final override var allowed by mutableStateOf(false); private set; final override var tilt by mutableStateOf<Int?>(null); private set; final override var turned by mutableIntStateOf(0); private set; final override var twice by mutableStateOf<Boolean?>(null); private set
    private val asks get() = this is AskedCameraActivity; private val film get() = intent.action == MediaStore.ACTION_VIDEO_CAPTURE; private val locked get() = getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private val sounds by lazy { MediaActionSound() }; private var place: Location? = null; private var askedSound = false

    override fun onCreate(state: Bundle?) {
        wholeScreen(); super.onCreate(state); volumeControlStream = android.media.AudioManager.STREAM_MUSIC; window.setBackgroundDrawableResource(android.R.color.black)
        if (state == null) start(intent)
        setContent {
            CameraScreens(model, this)
            LaunchedEffect(model.way, allowed) { if (allowed && model.way == Way.Video && !askedSound) { askedSound = true; wantSound() } }
            LaunchedEffect(model.glow) { window.attributes = window.attributes.apply { screenBrightness = if (model.glow) 1f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
            LaunchedEffect(model.busy, model.reading) { if (model.busy || model.reading) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); start(intent) }
    private var first: Way? = null
    private fun start(intent: Intent) { first = when (intent.action) { MediaStore.INTENT_ACTION_VIDEO_CAMERA, MediaStore.ACTION_VIDEO_CAPTURE -> Way.Video; MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA, MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE, MediaStore.ACTION_IMAGE_CAPTURE -> Way.Photo; /* Documents asks for a clean scan. */ "org.yiuos.camera.PAPER" -> Way.Document; else -> null } }

    override fun onStart() {
        super.onStart(); app.holder?.takeIf { it !== this }?.let { model.stop() }; app.holder = this; allowed = has(Manifest.permission.CAMERA); val model = model
        model.asked = if (asks) Asked(film, into?.toString(), intent.getIntExtra(MediaStore.EXTRA_DURATION_LIMIT, 0), intent.getLongExtra(MediaStore.EXTRA_SIZE_LIMIT, 0), intent.getIntExtra(MediaStore.EXTRA_VIDEO_QUALITY, 1) == 0) else null
        model.secret = locked; model.sound = has(Manifest.permission.RECORD_AUDIO); model.screen = resources.displayMetrics.let { minOf(it.widthPixels, it.heightPixels).toFloat() / maxOf(it.widthPixels, it.heightPixels) }
        model.where = { place?.takeIf { System.currentTimeMillis() - it.time < 15 * 60_000 }?.let { it.latitude to it.longitude } }; model.snap = { if (model.options.sound || CameraInfo.mustPlayShutterSound()) sounds.play(if (model.film || model.way == Way.Lapse) MediaActionSound.START_VIDEO_RECORDING else MediaActionSound.SHUTTER_CLICK) }; model.shake = { window.decorView.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS) }
        model.onFilm = { link -> if (asks) { setResult(RESULT_OK, Intent().setData(Uri.parse(link)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); finish() } }
        first?.let { if (model.way != it) model.pick(it) }; first = null; if (allowed) model.start(); findPlace(); lookTwice()
        val sensors = getSystemService(SensorManager::class.java); (sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER))?.let { sensors.registerListener(this, it, 100_000) }
    }
    override fun onStop() { super.onStop(); getSystemService(SensorManager::class.java).unregisterListener(this); try { getSystemService(LocationManager::class.java).removeUpdates(finder) } catch (_: SecurityException) { }; if (app.holder === this) { model.stop(); app.holder = null } }
    private val into get() = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT, Uri::class.java) else @Suppress("DEPRECATION") intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT))?.takeIf { it.scheme == "content" }

    // Permissions
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { given -> allowed = given; if (given) model.start() else if (!shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
    override fun allow() = permission.launch(Manifest.permission.CAMERA)
    private val soundPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { model.sound = it; if (!it) model.say = "Videos have no sound without the microphone" }
    override fun wantSound() { if (has(Manifest.permission.RECORD_AUDIO)) model.sound = true else soundPermission.launch(Manifest.permission.RECORD_AUDIO) }
    private var placed: (Boolean) -> Unit = {}
    private val placePermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { given -> val good = given.values.any { it }; placed(good); if (good) findPlace() else app.say("Without the permission, no place is written") }
    override fun wantPlace(done: (Boolean) -> Unit) { if (has(Manifest.permission.ACCESS_COARSE_LOCATION)) { done(true); findPlace() } else { placed = done; placePermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) } }
    private val finder = object : LocationListener { override fun onLocationChanged(new: Location) { place = new }; override fun onProviderDisabled(provider: String) = Unit; override fun onProviderEnabled(provider: String) = Unit; @Deprecated("Android 10 calls it") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit }
    private fun findPlace() { if (!model.options.place || !has(Manifest.permission.ACCESS_COARSE_LOCATION)) return; val all = getSystemService(LocationManager::class.java); try { for (name in all.getProviders(true)) { all.getLastKnownLocation(name)?.let { if (it.time > (place?.time ?: 0)) place = it }; if (name != LocationManager.PASSIVE_PROVIDER) all.requestLocationUpdates(name, 30_000, 20f, finder, Looper.getMainLooper()) } } catch (_: SecurityException) { } catch (_: IllegalArgumentException) { } }

    // Two presses of the power button
    private fun lookTwice() { twice = if (has(Manifest.permission.WRITE_SECURE_SETTINGS)) Settings.Secure.getInt(contentResolver, NOT_TWICE, 0) == 0 else null }
    override fun twice(on: Boolean) { try { Settings.Secure.putInt(contentResolver, NOT_TWICE, if (on) 0 else 1) } catch (_: SecurityException) { }; lookTwice() }

    // How the phone is held
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    override fun onSensorChanged(event: SensorEvent) { val (x, y, z) = event.values; tilt = Level.say(x, y, z); if (hypot(x, y) > abs(z)) { val angle = (360 - Math.toDegrees(atan2(x, y).toDouble()) + 360) % 360; val gap = abs((angle - turned + 540) % 360 - 180); if (gap > 55) { val new = Math.round(angle / 90).toInt() * 90 % 360; if (new != turned) { turned = new; model.eye.turn(new) } } } }

    // Buttons
    override fun onKeyDown(code: Int, event: KeyEvent): Boolean = when (code) {
        KeyEvent.KEYCODE_CAMERA, KeyEvent.KEYCODE_ENTER -> { if (event.repeatCount == 0) model.press(); true }
        KeyEvent.KEYCODE_FOCUS -> { if (event.repeatCount == 0) model.focus(.5f, .5f); true }
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN -> if (!allowed || model.options.keys == Keys.Sound) super.onKeyDown(code, event) else { if (event.repeatCount == 0 || model.options.keys == Keys.Zoom) model.key(code == KeyEvent.KEYCODE_VOLUME_UP); true }
        else -> super.onKeyDown(code, event)
    }
    override fun onKeyUp(code: Int, event: KeyEvent): Boolean = if ((code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) && allowed && model.options.keys != Keys.Sound) true else super.onKeyUp(code, event)

    // Other apps
    /** The phone is unlocked first, by its owner. */
    private fun unlocked(act: () -> Unit) { val guard = getSystemService(KeyguardManager::class.java); if (!guard.isKeyguardLocked) act() else guard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() { override fun onDismissSucceeded() = act() }) }
    private fun go(intent: Intent, tell: Boolean = true): Boolean = try { startActivity(intent); true } catch (_: ActivityNotFoundException) { if (tell) app.say("No app on this phone can do that"); false } catch (_: SecurityException) { if (tell) app.say("No app on this phone can do that"); false }
    override fun open(link: String) = unlocked { val to = Uri.parse(link); val kind = try { contentResolver.getType(to) } catch (_: RuntimeException) { null } ?: "image/*"; val look = Intent(Intent.ACTION_VIEW).setDataAndType(to, kind).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION); if (!app.keep.there(link)) { model.lost(link); app.say("It is not there any more") } else if (kind == "application/pdf" || !go(Intent(look).setPackage("org.yiuos.gallery"), false)) go(look) }
    override fun copy(text: String) { val clip = ClipData.newPlainText("Code", text); if (model.code?.kind == Kind.Wifi) clip.description.extras = PersistableBundle().apply { putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true) }; getSystemService(ClipboardManager::class.java).setPrimaryClip(clip) }
    override fun act(meaning: Meaning) = unlocked { val more = meaning.parts; when (meaning.kind) {
        Kind.Page -> go(Intent(Intent.ACTION_VIEW, Uri.parse(meaning.whole)).addCategory(Intent.CATEGORY_BROWSABLE))
        Kind.Call -> go(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", meaning.title, null)))
        Kind.Message -> go(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", meaning.title, null)).putExtra("sms_body", more["text"]))
        Kind.Mail -> go(Intent(Intent.ACTION_SENDTO, Uri.parse(meaning.whole)))
        Kind.Place -> go(Intent(Intent.ACTION_VIEW, Uri.parse(meaning.whole)))
        Kind.Contact -> go(Intent(ContactsContract.Intents.Insert.ACTION, ContactsContract.Contacts.CONTENT_URI).setType(ContactsContract.RawContacts.CONTENT_TYPE).putExtra(ContactsContract.Intents.Insert.NAME, meaning.title).putExtra(ContactsContract.Intents.Insert.PHONE, more["phone"]).putExtra(ContactsContract.Intents.Insert.EMAIL, more["email"]).putExtra(ContactsContract.Intents.Insert.COMPANY, more["work"]).putExtra(ContactsContract.Intents.Insert.POSTAL, more["address"]))
        Kind.Event -> go(Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.Events.TITLE, meaning.title).putExtra(CalendarContract.Events.EVENT_LOCATION, more["place"]).apply { more["start"]?.toLongOrNull()?.let { putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, it) }; more["end"]?.toLongOrNull()?.let { putExtra(CalendarContract.EXTRA_EVENT_END_TIME, it) } })
        Kind.Text -> go(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, meaning.whole), null))
        Kind.Wifi -> wifi(meaning)
    } }
    private fun wifi(meaning: Meaning) {
        val password = meaning.parts["password"].orEmpty(); if (Build.VERSION.SDK_INT >= 30) try { val one = WifiNetworkSuggestion.Builder().setSsid(meaning.title).setIsHiddenSsid(meaning.parts["hidden"] == "true"); when (meaning.parts["type"]?.uppercase()) { "WPA", "WPA2", "WPA/WPA2" -> one.setWpa2Passphrase(password); "SAE", "WPA3" -> one.setWpa3Passphrase(password); "NOPASS" -> Unit; else -> throw IllegalArgumentException() }
            if (go(Intent(Settings.ACTION_WIFI_ADD_NETWORKS).putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(one.build())), false)) return } catch (_: IllegalArgumentException) { }
        if (password.isNotEmpty()) { copy(password); app.say("The password is copied. Choose ${meaning.title} and paste it") }; go(Intent(Settings.ACTION_WIFI_SETTINGS)) }

    override fun cancel() { model.again(); setResult(RESULT_CANCELED); finish() }
    override fun use() { val file = model.proof ?: return; val to = into; app.scope.launch { val answer = withContext(Dispatchers.IO) { try { if (to != null) { (contentResolver.openOutputStream(to, "wt") ?: throw IOException()).use { out -> file.inputStream().use { it.copyTo(out) } }; Intent() } else Intent("inline-data").putExtra("data", Develop.read(file, 320).copy(Bitmap.Config.ARGB_8888, false)) } catch (_: IOException) { null } catch (_: SecurityException) { null } }; if (answer == null) app.say("The other app does not take the photo") else { setResult(RESULT_OK, answer); model.again(); finish() } } }
    private companion object { const val NOT_TWICE = "camera_double_tap_power_gesture_disabled" }
}
