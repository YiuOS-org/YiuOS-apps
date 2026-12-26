package org.yiuos.clock

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.YiuTheme
import java.io.File
import java.io.IOException
import java.time.DayOfWeek

class ClockActivity : ComponentActivity(), Outside {
    private val app get() = application as ClockApp
    private val model get() = app.model
    private val asked = mutableStateOf<String?>(null)
    private val preview by lazy { Ringer(app) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) asked.value = intent.getStringExtra("open")
        setContent {
            YiuTheme {
                ClockScreens(model, app.cities, this, asked)
                // Whoever looks at Clock already sees the alarm at once. It also works without permission for messages.
                LaunchedEffect(model.ring) { if (model.ring != null) startActivity(Intent(this@ClockActivity, RingActivity::class.java)) }
            }
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); intent.getStringExtra("open")?.let { asked.value = it } }
    override fun onStart() { super.onStart(); look(); app.seen(true) }
    override fun onResume() { super.onResume(); look(); if (model.ring != null) startActivity(Intent(this, RingActivity::class.java)) }
    override fun onStop() { super.onStop(); preview.stop(); if (!isChangingConfigurations) app.seen(false); app.scope.launch { model.flush() } }

    // What the person can allow in the settings of the phone

    override var h24 by mutableStateOf(true); private set
    override var quiet by mutableStateOf(false); private set
    override var over by mutableStateOf(false); private set
    override val canGrey get() = Quiet.canGrey(this)
    private fun look() {
        h24 = android.text.format.DateFormat.is24HourFormat(this)
        quiet = getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        over = Settings.canDrawOverlays(this)
        app.settingsSeen()
    }
    private fun open(intent: Intent) { try { startActivity(intent) } catch (_: ActivityNotFoundException) { say("This phone does not have this page in its settings.") } }
    override fun allowQuiet() { say("Allow Clock here, then come back."); open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
    override fun allowOver() { say("Allow Clock here, then turn it on."); open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", packageName, null))) }
    override fun dateSettings() = open(Intent(Settings.ACTION_DATE_SETTINGS))

    private val messages = registerForActivityResult(ActivityResultContracts.RequestPermission()) { if (!it) say("Without messages an alarm still rings, but you must open Clock to stop it.") else screen() }
    override fun askForMessages() { if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) messages.launch(Manifest.permission.POST_NOTIFICATIONS) else screen() }
    /** Since Android 14 the phone may not let an alarm fill the screen. */
    private fun screen() {
        if (Build.VERSION.SDK_INT < 34 || getSystemService(NotificationManager::class.java).canUseFullScreenIntent() || app.kept.getBoolean("screen", false)) return
        app.kept.edit().putBoolean("screen", true).apply()
        say("Allow this, so alarms can fill the screen."); open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.fromParts("package", packageName, null)))
    }

    // Sounds and photos. The person picks them in Android's own window, so Clock cannot see any others.

    override fun play(tone: Tone?) { if (tone == null) preview.stop() else preview.play(tone.copy(louder = false), true, false) }
    override fun buzz(buzz: Buzz) = Ringer.buzz(this, buzz, false)

    private var picked: ((String) -> Unit)? = null
    private val sounds = registerForActivityResult(ActivityResultContracts.OpenDocument()) { link ->
        val done = picked; picked = null
        if (link != null && done != null) app.scope.launch {
            val name = withContext(Dispatchers.IO) { keepSound(link) }
            if (name != null) done(name) else say("This sound could not be used.")
        }
    }
    override fun pickSound(done: (String) -> Unit) { picked = done; try { sounds.launch(arrayOf("audio/*")) } catch (_: ActivityNotFoundException) { say("No app on this phone can do this.") } }

    /** A copy inside Clock rings even if the file is deleted, and before the phone is unlocked. */
    private fun keepSound(link: Uri): String? = try {
        val title = contentResolver.query(link, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Sound"
        val name = "own " + title.replace('/', ' ').replace(Regex("\\p{Cntrl}"), "").take(80)
        val part = File(model.shelf.own(name).path + ".part")
        val whole = contentResolver.openInputStream(link)?.use { from -> part.outputStream().use { to -> val bytes = ByteArray(65_536); var all = 0L; while (all <= MOST) { val n = from.read(bytes); if (n < 0) break; to.write(bytes, 0, n); all += n }; all in 1..MOST } } == true
        if (whole && part.renameTo(model.shelf.own(name))) name else { part.delete(); null }
    } catch (_: IOException) { null } catch (_: SecurityException) { null }

    private var photo: (() -> Unit)? = null
    private val newPhotos = registerForActivityResult(ActivityResultContracts.PickVisualMedia(), ::keepPhoto)
    private val oldPhotos = registerForActivityResult(ActivityResultContracts.OpenDocument(), ::keepPhoto)
    override fun pickPhoto(done: () -> Unit) { photo = done; try { if (Build.VERSION.SDK_INT >= 33) newPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) else oldPhotos.launch(arrayOf("image/*")) } catch (_: ActivityNotFoundException) { say("No app on this phone can do this.") } }
    private fun keepPhoto(link: Uri?) {
        val done = photo; photo = null
        if (link == null || done == null) return
        app.scope.launch {
            val worked = withContext(Dispatchers.IO) {
                try {
                    val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, link)) { decoder, info, _ -> decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; val by = 1920f / maxOf(info.size.width, info.size.height); if (by < 1) decoder.setTargetSize((info.size.width * by).toInt().coerceAtLeast(1), (info.size.height * by).toInt().coerceAtLeast(1)) }
                    val part = model.shelf.own("$PHOTO.part")
                    part.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 88, it) } && part.renameTo(model.shelf.own(PHOTO))
                } catch (_: IOException) { false } catch (_: SecurityException) { false }
            }
            if (worked) done() else say("This photo could not be used.")
        }
    }

    private var voice: TextToSpeech? = null
    override fun checkVoice() { voice?.shutdown(); voice = TextToSpeech(this) { worked -> if (worked != TextToSpeech.SUCCESS) say("This phone has no voice. Install one, or the alarm only plays its sound."); voice?.shutdown(); voice = null } }

    // Others

    override fun copy(text: String) { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Clock", text)); if (Build.VERSION.SDK_INT < 33) say("Copied") }
    override fun share(text: String) = startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    override fun showOnHome(what: String) { if (!Widgets.offer(app, what)) say("Hold an empty place on Home, choose widgets, and add Clock.") }
    override fun refreshWeather() = app.refreshWeather()
    override fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private companion object { const val MOST = 60_000_000L }
}

/** Asks which alarm a new widget shows. */
class WidgetChoice : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as ClockApp
        val widget = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        val answer = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget)
        setResult(Activity.RESULT_CANCELED, answer)
        setContent { YiuTheme { WidgetChoiceScreen(app.model, app.h24) { Widgets.choose(app, widget, it); setResult(Activity.RESULT_OK, answer); finish() } } }
    }
}

/** Answers other apps, for example an assistant that sets an alarm. Only apps with the permission for that can ask. */
class AskActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val model = (application as ClockApp).model
        val quiet = intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)
        val name = intent.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().take(60)
        when (intent.action) {
            AlarmClock.ACTION_SET_ALARM -> {
                val hour = intent.getIntExtra(AlarmClock.EXTRA_HOUR, -1); val minute = intent.getIntExtra(AlarmClock.EXTRA_MINUTES, 0)
                if (!intent.hasExtra(AlarmClock.EXTRA_HOUR)) open("new")
                else if (hour in 0..23 && minute in 0..59) {
                    // Android counts the days from Sunday = 1.
                    val days = intent.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS).orEmpty().filter { it in 1..7 }.map { DayOfWeek.of((it + 5) % 7 + 1) }.toSet()
                    // Calendar of YiuOS also tells the day.
                    val date = intent.getStringExtra("org.yiuos.clock.DATE")?.let { try { java.time.LocalDate.parse(it) } catch (_: java.time.DateTimeException) { null } }?.takeIf { days.isEmpty() && it >= model.now().toLocalDate() }
                    val dates = setOfNotNull(date)
                    val same = model.state.alarms.find { it.hour == hour && it.minute == minute && it.days == days && it.name == name && it.dates == dates }
                    val id = if (same != null) same.id.also { model.set(it, true) } else model.keep(Alarm(0, hour, minute, days, dates = dates, name = name, tone = Tone(buzz = if (intent.getBooleanExtra(AlarmClock.EXTRA_VIBRATE, true)) Buzz.Heartbeat else Buzz.Off)))
                    model.find(id)?.let(model::ringsAt)?.let { Toast.makeText(this, "Rings in ${Say.until(it, model.now())}", Toast.LENGTH_LONG).show() }
                    if (!quiet) open("Alarms")
                }
            }
            AlarmClock.ACTION_SET_TIMER -> {
                val long = intent.getIntExtra(AlarmClock.EXTRA_LENGTH, -1)
                if (long in 1..359_999) { model.start(name.ifBlank { "Timer" }, long); if (!quiet) open("Timer") } else if (long == -1) open("Timer")
            }
            AlarmClock.ACTION_SHOW_TIMERS -> open("Timer")
            AlarmClock.ACTION_SNOOZE_ALARM -> if (model.ring != null) model.snooze()
            AlarmClock.ACTION_DISMISS_ALARM -> if (model.ring != null) model.stop() else open("Alarms")
            AlarmClock.ACTION_DISMISS_TIMER -> if (model.done.isNotEmpty()) model.stopTimers() else open("Timer")
            else -> open("Alarms")
        }
        finish()
    }
    private fun open(what: String) = startActivity(Intent(this, ClockActivity::class.java).putExtra("open", what).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
