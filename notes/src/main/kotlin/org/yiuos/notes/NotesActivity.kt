package org.yiuos.notes

import android.app.Activity
import android.app.DatePickerDialog
import android.app.KeyguardManager
import android.app.TimePickerDialog
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.text.format.DateFormat
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.YiuTheme
import java.io.IOException
import java.util.Date
import java.time.ZonedDateTime

/** What both screens of Notes can ask of Android. */
abstract class Guarded : ComponentActivity(), Outside {
    protected val app get() = application as NotesApp
    protected val model get() = app.model

    /** The person is in a window that Notes opened itself, for example to pick a photo. */
    private var busy = false
    private var opening: (() -> Unit)? = null
    private val credential = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == RESULT_OK) opening?.invoke(); opening = null }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
    }

    override fun onStart() { super.onStart(); busy = false }
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !busy) model.lockAgain()
        app.scope.launch { model.flush() }
    }

    protected fun <T> ActivityResultLauncher<T>.go(input: T) {
        busy = true
        try { launch(input) } catch (_: ActivityNotFoundException) { busy = false; say("No app on this phone can do this.") }
    }

    private val keyguard get() = getSystemService(KeyguardManager::class.java)
    override val canLock get() = keyguard.isDeviceSecure
    override val finger by lazy {
        val manager = getSystemService(BiometricManager::class.java)
        packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT) && manager != null &&
            (if (Build.VERSION.SDK_INT >= 30) manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) else @Suppress("DEPRECATION") manager.canAuthenticate()) == BiometricManager.BIOMETRIC_SUCCESS
    }

    override fun unlock(finger: Boolean, done: () -> Unit) {
        // Taking the screen lock off the phone needs the code itself, so nobody else can get here that way.
        if (!canLock) return done()
        if (!finger && Build.VERSION.SDK_INT < 30) {
            opening = done
            @Suppress("DEPRECATION") return credential.go(keyguard.createConfirmDeviceCredentialIntent("Open Notes", null) ?: return done())
        }
        val prompt = BiometricPrompt.Builder(this).setTitle("Open Notes")
        if (Build.VERSION.SDK_INT >= 30) prompt.setAllowedAuthenticators(if (finger) BiometricManager.Authenticators.BIOMETRIC_WEAK else BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        if (finger) prompt.setNegativeButton("Cancel", mainExecutor) { _, _ -> }
        prompt.build().authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = done()
        })
    }

    override fun clock(time: Long): String = DateFormat.getTimeFormat(this).format(Date(time))
    override fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    override fun pickPhotos(note: String) = Unit
    override fun pickTime(start: ZonedDateTime, done: (ZonedDateTime) -> Unit) = Unit
    override fun askForMessages() = Unit
    override fun share(note: Note) = Unit
    override fun showOnHome(note: Note) = Unit
    override fun saveAll() = Unit
    override fun bringBack() = Unit
}

class NotesActivity : Guarded() {
    private val asked = mutableStateOf<String?>(null)
    private var photosFor: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) asked.value = wanted(intent)
        photosFor = savedInstanceState?.getString("photosFor")
        setContent {
            YiuTheme {
                NotesScreens(model, this, asked)
                // No pictures of locked things in the list of recent apps.
                val secret = model.settings.lockAll || model.notes.any { it.locked && !model.hidden(it) }
                LaunchedEffect(secret) { if (secret) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); wanted(intent)?.let { asked.value = it } }

    /** What to open. Words that another app shares, such as a result from the Calculator, become a new note. */
    private fun wanted(intent: Intent): String? {
        if (intent.action != Intent.ACTION_SEND) return intent.getStringExtra("open")
        val words = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(100_000)?.takeIf { it.isNotBlank() } ?: return null
        // Started again from the list of recent apps, the same words come once more.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        return model.create(false).also { id -> model.edit(id) { it.copy(text = words) } }
    }
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putString("photosFor", photosFor) }

    // Photos. The person picks them in Android's own window, so Notes cannot see any others.

    private val newPicker = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(), ::add)
    private val oldPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::add)

    override fun pickPhotos(note: String) {
        photosFor = note
        if (Build.VERSION.SDK_INT >= 33) newPicker.go(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) else oldPicker.go(arrayOf("image/*"))
    }

    private fun add(links: List<Uri>) {
        val note = photosFor ?: return
        if (links.isEmpty()) return
        app.scope.launch {
            val names = withContext(Dispatchers.IO) { links.mapNotNull { try { model.shelf.add(ImageDecoder.createSource(contentResolver, it)) } catch (_: SecurityException) { null } } }
            model.edit(note) { it.copy(photos = it.photos + names) }
            if (names.size < links.size) say("Some photos could not be added.")
        }
    }

    // Reminders

    override fun pickTime(start: ZonedDateTime, done: (ZonedDateTime) -> Unit) {
        DatePickerDialog(this, { _, year, month, day ->
            TimePickerDialog(this, { _, hour, minute -> done(start.withDayOfMonth(1).withYear(year).withMonth(month + 1).withDayOfMonth(day).withHour(hour).withMinute(minute).withSecond(0).withNano(0)) }, start.hour, start.minute, DateFormat.is24HourFormat(this)).show()
        }, start.year, start.monthValue - 1, start.dayOfMonth).apply { datePicker.minDate = System.currentTimeMillis() - 1000 }.show()
    }

    private val messages = registerForActivityResult(ActivityResultContracts.RequestPermission()) { if (!it) say("Without messages, Notes cannot remind you. You can allow them in the settings of your phone.") }
    override fun askForMessages() { if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) messages.launch(android.Manifest.permission.POST_NOTIFICATIONS) }

    // Other apps

    override fun share(note: Note) {
        val photos = note.photos.map { FileProvider.getUriForFile(this, "$packageName.photos", model.shelf.photo(it)) }
        val send = Intent(if (photos.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).setType(if (photos.isEmpty()) "text/plain" else "image/jpeg").putExtra(Intent.EXTRA_TEXT, note.plain())
        if (photos.size > 1) send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(photos)) else if (photos.size == 1) send.putExtra(Intent.EXTRA_STREAM, photos[0])
        if (photos.isNotEmpty()) {
            send.clipData = ClipData.newRawUri(null, photos[0]).apply { photos.drop(1).forEach { addItem(ClipData.Item(it)) } }
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, null))
    }

    override fun showOnHome(note: Note) { if (!NotesWidget.offer(this, note.id)) say("Hold an empty place on Home, choose widgets, and add Notes.") }

    // The file with all notes

    private val saver = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { link ->
        if (link != null) app.scope.launch {
            val notes = model.notes
            val worked = withContext(Dispatchers.IO) { try { contentResolver.openOutputStream(link, "wt")!!.use { model.shelf.write(notes, it) }; true } catch (_: IOException) { false } catch (_: SecurityException) { false } }
            say(if (worked) "Saved ${count(notes.size)}." else "The file could not be saved.")
        }
    }
    private val opener = registerForActivityResult(ActivityResultContracts.OpenDocument()) { link ->
        if (link != null) app.scope.launch {
            val notes = withContext(Dispatchers.IO) { try { contentResolver.openInputStream(link)?.use(model.shelf::read) } catch (_: IOException) { null } catch (_: SecurityException) { null } }
            say(if (notes == null) "This is not a file from Notes." else when (val new = model.bringBack(notes)) { 0 -> "All ${count(notes.size)} are here already."; else -> "Brought back ${count(new)}." })
        }
    }
    private fun count(notes: Int) = if (notes == 1) "1 note" else "$notes notes"
    override fun saveAll() = saver.go("YiuOS Notes ${java.time.LocalDate.now()}.zip")
    override fun bringBack() = opener.go(arrayOf("application/zip", "application/octet-stream"))
}

/** Asks which note a new widget shows. */
class WidgetChoice : Guarded() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widget = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        val answer = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget)
        setResult(Activity.RESULT_CANCELED, answer)
        setContent { YiuTheme { WidgetChoiceScreen(model, this) { NotesWidget.choose(app, widget, it); setResult(Activity.RESULT_OK, answer); finish() } } }
    }
}
