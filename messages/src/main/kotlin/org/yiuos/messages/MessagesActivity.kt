package org.yiuos.messages

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.InputType
import android.webkit.MimeTypeMap
import android.widget.EditText
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.YiuTheme
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What both windows of Messages can do. */
abstract class Window : ComponentActivity(), Outside {
    protected val app get() = application as MessagesApp
    protected val model get() = app.model
    override var main by mutableStateOf(false); protected set
    override var h24 by mutableStateOf(true); protected set
    override var sims by mutableStateOf(1); protected set
    override var playing by mutableStateOf<String?>(null); protected set
    override val bubbles = Build.VERSION.SDK_INT >= 30
    protected val given = mutableStateOf(emptyList<Piece>())
    protected fun look() { main = app.main; h24 = app.h24; sims = if (app.sender == null) app.tower.sims else 1 }
    override fun onStart() { super.onStart(); look(); app.front = true; app.freshen(); if (model.open >= 0) { app.seen(model.open); model.read(model.open) } }
    override fun onStop() { super.onStop(); app.front = false; stopSound(); if (!isChangingConfigurations) recorded(false); app.scope.launch { model.flush() } }

    override fun call(number: String) { app.start(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))) }
    override fun person(number: String) { app.start(Intent(ContactsContract.Intents.SHOW_OR_CREATE_CONTACT, Uri.fromParts("tel", number, null)), null) || app.start(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))) }
    override fun web(url: String) { app.start(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)) }
    override fun copy(text: String) = app.copy(text)
    override fun say(text: String) = app.say(text)
    override suspend fun picture(link: String, side: Int): ImageBitmap? = app.picture(link, side)

    // Pictures and files of a message

    private fun kind(part: Part) = part.type.substringBefore(';').lowercase(Locale.ROOT)
    /** A name that is only a name, with the right ending. */
    private fun fileName(part: Part): String { val clean = part.name.substringAfterLast('/').substringAfterLast('\\').filter { it.isLetterOrDigit() || it in " ._-()" }.trim(' ', '.').take(80); val end = MimeTypeMap.getSingleton().getExtensionFromMimeType(kind(part)) ?: when { "vcard" in kind(part) -> "vcf"; kind(part) == "audio/amr" -> "amr"; else -> null }; val name = clean.substringBeforeLast('.').ifEmpty { if (part.picture) "Photo" else if (part.sound) "Voice" else "File" }; return if (end != null) "$name.$end" else clean.ifEmpty { "File" } }
    private suspend fun lend(parts: List<Part>): List<Uri> = withContext(Dispatchers.IO) {
        val folder = File(cacheDir, "share").apply { mkdirs(); listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 3_600_000 }?.forEach { it.deleteRecursively() } }
        try { parts.map { part -> val file = File(File(folder, "${System.nanoTime()}").apply { mkdirs() }, fileName(part)); file.writeBytes(app.real.bytes(part)); FileProvider.getUriForFile(this@Window, "$packageName.files", file) } } catch (_: IOException) { say("There is no space for this file"); emptyList() }
    }
    private fun program(part: Part) = "package-archive" in part.type || part.name.endsWith(".apk", true)
    override fun show(part: Part) {
        // Nobody sends an honest app in a message.
        if (program(part)) { say("This is an app. Messages does not open it, because it could harm your phone"); return }
        app.scope.launch { val link = lend(listOf(part)).firstOrNull() ?: return@launch; app.start(Intent(Intent.ACTION_VIEW).setDataAndType(link, kind(part)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(null, link) }) }
    }
    override fun share(message: Message) { app.scope.launch {
        val links = if (message.parts.isEmpty()) emptyList() else lend(message.parts); val intent = Intent(if (links.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).setType(if (links.isEmpty()) "text/plain" else if (links.size == 1) kind(message.parts[0]) else "*/*")
        if (message.text.isNotBlank()) intent.putExtra(Intent.EXTRA_TEXT, message.text)
        if (links.size == 1) intent.putExtra(Intent.EXTRA_STREAM, links[0]) else if (links.size > 1) intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(links))
        if (links.isNotEmpty()) { intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); intent.clipData = ClipData.newRawUri(null, links[0]).apply { links.drop(1).forEach { addItem(ClipData.Item(it)) } } }
        app.start(Intent.createChooser(intent, null))
    } }
    override fun save(part: Part) { app.scope.launch {
        val worked = withContext(Dispatchers.IO) {
            val to = when { part.picture -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY); part.film -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY); else -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) }
            try { val link = contentResolver.insert(to, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, fileName(part)); put(MediaStore.MediaColumns.MIME_TYPE, kind(part)); put(MediaStore.MediaColumns.RELATIVE_PATH, (if (part.picture) "Pictures" else if (part.film) "Movies" else "Download") + "/Messages") }); if (link == null) false else contentResolver.openOutputStream(link)?.use { it.write(app.real.bytes(part)); true } ?: false } catch (_: IOException) { false } catch (_: RuntimeException) { false }
        }
        say(if (!worked) "It could not be saved" else if (part.picture || part.film) "Saved to your photos" else "Saved to Downloads")
    } }

    // Voices

    private var player: MediaPlayer? = null
    private fun stopSound() { player?.release(); player = null; playing = null }
    override fun play(part: Part) {
        val same = playing == part.link; stopSound(); if (same) return
        try { player = MediaPlayer().apply { setDataSource(this@Window, Uri.parse(part.link)); setOnCompletionListener { stopSound() }; setOnErrorListener { _, _, _ -> stopSound(); true }; prepare(); start() }; playing = part.link } catch (_: IOException) { stopSound(); say("This sound cannot be played") } catch (_: RuntimeException) { stopSound(); say("This sound cannot be played") }
    }
    private var recorder: MediaRecorder? = null
    private val voice get() = File(cacheDir, "voice.amr")
    private var heard: (() -> Unit)? = null
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { yes -> val go = heard; heard = null; if (yes) go?.let(::record) else say("Allow the microphone first") }
    @Suppress("DEPRECATION") override fun record(started: () -> Unit) {
        if (!app.may(Manifest.permission.RECORD_AUDIO)) { heard = started; microphone.launch(Manifest.permission.RECORD_AUDIO); return }
        stopSound(); val new = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
        // Every phone can play this kind, and two minutes fit in one message.
        try { new.setAudioSource(MediaRecorder.AudioSource.MIC); new.setOutputFormat(MediaRecorder.OutputFormat.AMR_NB); new.setAudioEncoder(MediaRecorder.AudioEncoder.AMR_NB); new.setOutputFile(voice); new.prepare(); new.start(); recorder = new; started() } catch (_: IOException) { new.release(); say("The microphone does not work") } catch (_: RuntimeException) { new.release(); say("Another app uses the microphone") }
    }
    override fun recorded(keep: Boolean): Piece? {
        val old = recorder ?: return null; recorder = null
        val whole = try { old.stop(); true } catch (_: RuntimeException) { false } finally { old.release() }
        val bytes = if (keep && whole) try { voice.readBytes() } catch (_: IOException) { null } else null; voice.delete(); if (keep && (bytes == null || bytes.size < 50)) { say("That was too short"); return null }; return bytes?.let { Piece("audio/amr", "voice.amr", it) }
    }

    // Asking for something

    private var piece: ((Piece) -> Unit)? = null
    private var backs = -1L
    /** A photo is written new, so the place where it was taken does not go with it. */
    private fun photo(link: Uri): Piece? = app.decode(link, 1600)?.let { picture -> val out = ByteArrayOutputStream(); picture.compress(Bitmap.CompressFormat.JPEG, 82, out); Piece("image/jpeg", "photo.jpg", out.toByteArray()) }
    private fun bytes(link: Uri, most: Int): ByteArray? = try { contentResolver.openInputStream(link)?.use { from -> val out = ByteArrayOutputStream(); val part = ByteArray(65_536); while (true) { val n = from.read(part); if (n < 0) break; out.write(part, 0, n); if (out.size() > most) return null }; out.toByteArray() } } catch (_: IOException) { null } catch (_: SecurityException) { null }
    /** Reads what another app offers, small enough to be sent. */
    protected suspend fun take(link: Uri): Piece? = withContext(Dispatchers.IO) {
        val type = contentResolver.getType(link) ?: "application/octet-stream"; val most = app.tower.room() - 4000
        if (type.startsWith("image/") && type != "image/gif") return@withContext photo(link)
        val name = try { contentResolver.query(link, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } } catch (_: RuntimeException) { null }
        bytes(link, most)?.let { Piece(type, name ?: "file", it) }
    }
    private fun got(link: Uri?) { val done = piece; piece = null; if (link == null || done == null) return; app.scope.launch { val new = take(link); if (new == null) say("This is too large for a message. The most is ${app.tower.room() / 1024} KB") else done(new) } }
    private val photos = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { link -> val thread = backs; backs = -1; if (thread < 0) got(link) else if (link != null) app.scope.launch { val worked = withContext(Dispatchers.IO) { app.decode(link, 1600)?.let { picture -> try { back(thread).outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 85, it) } } catch (_: IOException) { false } } ?: false }; if (worked) model.look(thread) { copy(picture = true) } else say("This picture could not be read") } }
    private val files = registerForActivityResult(ActivityResultContracts.OpenDocument()) { got(it) }
    private val shot get() = File(File(cacheDir, "share").apply { mkdirs() }, "camera.jpg")
    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { worked -> val file = shot; if (worked) { val done = piece; piece = null; app.scope.launch { val new = withContext(Dispatchers.IO) { photo(Uri.fromFile(file)).also { file.delete() } }; if (new != null) done?.invoke(new) else say("This picture could not be read") } } else { piece = null; file.delete() } }
    override fun pick(what: String, done: (Piece) -> Unit) {
        piece = done
        try { when (what) { "photo" -> photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)); "camera" -> camera.launch(FileProvider.getUriForFile(this, "$packageName.files", shot)); else -> files.launch(arrayOf("*/*")) } } catch (_: ActivityNotFoundException) { piece = null; say("There is no app for this") }
    }
    private fun back(thread: Long) = File(filesDir, "back-$thread.jpg")
    override suspend fun backdrop(thread: Long): ImageBitmap? = back(thread).takeIf { it.exists() }?.let { app.picture("${Uri.fromFile(it)}?${it.lastModified()}", 1600) }
    override fun pickBackdrop(thread: Long) { backs = thread; try { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } catch (_: ActivityNotFoundException) { backs = -1; say("There is no app for pictures") } }
    override fun dropBackdrop(thread: Long) { back(thread).delete(); model.look(thread) { copy(picture = false) } }

    private var words: ((String) -> Unit)? = null
    private val contacts = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { answer ->
        val done = words; words = null; val link = answer.data?.data ?: return@registerForActivityResult
        val text = try { contentResolver.query(link, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { if (it.moveToFirst()) "${it.getString(0)} ${it.getString(1)}" else null } } catch (_: RuntimeException) { null }; if (text == null) say("This contact could not be read") else done?.invoke(text)
    }
    override fun pickContact(done: (String) -> Unit) { words = done; try { contacts.launch(Intent(Intent.ACTION_PICK).setType(ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE)) } catch (_: ActivityNotFoundException) { words = null; say("There is no app for contacts") } }
    override fun pickDay(from: LocalDate, done: (LocalDate) -> Unit) { DatePickerDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert, { _, y, m, d -> done(LocalDate.of(y, m + 1, d)) }, from.year, from.monthValue - 1, from.dayOfMonth).apply { datePicker.minDate = System.currentTimeMillis() - 1000 }.show() }

    private var here: ((String) -> Unit)? = null
    private val place = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers -> val done = here; here = null; if (answers.values.any { it }) done?.let(::place) else say("Allow the location first") }
    override fun place(done: (String) -> Unit) {
        val fine = app.may(Manifest.permission.ACCESS_FINE_LOCATION); if (!fine && !app.may(Manifest.permission.ACCESS_COARSE_LOCATION)) { here = done; place.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)); return }
        val places = getSystemService(LocationManager::class.java); if (!places.isLocationEnabled) { say("Turn on the location first"); return }
        val all = places.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER && (fine || it != LocationManager.GPS_PROVIDER) }; if (all.isEmpty()) { say("Your place was not found"); return }
        say("Looking for your place"); var found = false; val stop = CancellationSignal(); val listeners = ArrayList<LocationListener>()
        fun end() { stop.cancel(); listeners.forEach(places::removeUpdates) }
        fun got(at: Location?) { if (at != null && !found) { found = true; end(); val lat = "%.5f".format(Locale.ROOT, at.latitude); val lon = "%.5f".format(Locale.ROOT, at.longitude); done("I am here: https://www.openstreetmap.org/?mlat=$lat&mlon=$lon") } }
        try { for (one in all) if (Build.VERSION.SDK_INT >= 30) places.getCurrentLocation(one, stop, mainExecutor, ::got) else { val listener = object : LocationListener { override fun onLocationChanged(at: Location) = got(at); override fun onProviderEnabled(name: String) {}; override fun onProviderDisabled(name: String) {}; @Deprecated("old") override fun onStatusChanged(name: String?, status: Int, extras: Bundle?) {} }; listeners += listener; @Suppress("DEPRECATION") places.requestSingleUpdate(one, listener, Looper.getMainLooper()) } } catch (_: SecurityException) { say("Allow the location first"); return }
        app.scope.launch { delay(30_000); if (!found) { found = true; end(); say("Your place was not found") } }
    }

    private var unlocked: (() -> Unit)? = null
    private val locks = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { answer -> val done = unlocked; unlocked = null; if (answer.resultCode == Activity.RESULT_OK) done?.invoke() }
    @Suppress("DEPRECATION") override fun unlock(done: () -> Unit) { val ask = getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent("Hidden conversations", "Show that it is you"); if (ask == null) { say("Your phone has no PIN, so nothing is really locked"); done() } else { unlocked = done; locks.launch(ask) } }

    override fun becomeMain() {}
    override fun saveTalk(thread: Long) {}
    override fun saveAll(password: String) {}
    override fun bringBack() {}
    override fun center(): String? = app.tower.center()
    override fun center(number: String) = app.tower.center(number)
}

class MessagesActivity : Window() {
    private val asked = mutableStateOf<String?>(null)
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); enableEdgeToEdge(); look(); if (savedInstanceState == null) handle(intent); setContent { YiuTheme { MessagesScreens(model, this, asked, given) } } }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private fun handle(intent: Intent) {
        val link = intent.data; val words = (intent.getCharSequenceExtra("sms_body") ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT))?.toString().orEmpty().take(10_000)
        when {
            // Another app could write this address too, so it opens only what is safe to open.
            link?.scheme == "yiumsg" -> link.schemeSpecificPart.takeIf { it.startsWith("chat ") }?.let { asked.value = it; it.drop(5).toLongOrNull()?.let(app::seen) }
            link?.scheme in setOf("sms", "smsto", "mms", "mmsto") -> { val all = link!!.schemeSpecificPart; val body = Regex("[?&]body=([^&]*)").find(link.encodedSchemeSpecificPart)?.groupValues?.get(1)?.let(Uri::decode); asked.value = "to ${all.substringBefore('?').replace("//", "")}\n${words.ifEmpty { body.orEmpty() }}" }
            intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION") val links = (if (intent.action == Intent.ACTION_SEND) listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri) else intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()).filter { it.scheme == ContentResolver.SCHEME_CONTENT && it.authority != "$packageName.files" }.take(10)
                asked.value = "new $words"; if (links.isNotEmpty()) app.scope.launch { val all = links.map { take(it) }; if (all.any { it == null }) say("Some of it is too large for a message"); given.value = all.filterNotNull() }
            }
        }
    }

    private val role = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { look(); app.freshen(); if (main && Build.VERSION.SDK_INT >= 33 && !app.may(Manifest.permission.POST_NOTIFICATIONS)) tells.launch(Manifest.permission.POST_NOTIFICATIONS) }
    private val tells = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    override fun becomeMain() { val roles = getSystemService(RoleManager::class.java); if (roles.isRoleAvailable(RoleManager.ROLE_SMS)) role.launch(roles.createRequestRoleIntent(RoleManager.ROLE_SMS)) else say("This device cannot send messages") }

    // Files

    private var saving = -1L; private var password = ""
    private fun name(thread: Long) = model.talk(thread)?.let(model::name).orEmpty().filter { it.isLetterOrDigit() || it in " ,+" }.trim().take(50).ifEmpty { "Conversation" }
    private val talkFile = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { link -> val thread = saving; if (link != null && thread >= 0) app.scope.launch {
        val zone = app.time().zone; val form = DateTimeFormatter.ofPattern("d MMM yyyy, H:mm", Locale.ENGLISH)
        val count = withContext(Dispatchers.IO) { try { val all = app.real.messages(thread, 1_000_000); contentResolver.openOutputStream(link, "wt")?.use { it.write(Backup.text(all, model::name) { at -> Instant.ofEpochMilli(at).atZone(zone).format(form) }.toByteArray()); all.size } ?: -1 } catch (_: IOException) { -1 } }; say(if (count < 0) "The file could not be written" else "$count messages saved")
    } }
    override fun saveTalk(thread: Long) { saving = thread; talkFile.launch("${name(thread)}.txt") }
    private val allFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { link -> val secret = password; password = ""; if (link != null && secret.isNotEmpty()) app.scope.launch {
        say("Saving. Leave Messages open"); val people = model.talks.associate { it.thread to it.numbers }
        val count = withContext(Dispatchers.IO) { try { contentResolver.openOutputStream(link, "wt")?.use { to -> val out = Vault.close(BufferedOutputStream(to), secret); Backup.write(out, app.real.oldest(), { people[it.thread] ?: listOf(it.number) }, app.real::bytes).also { out.close() } } ?: -1 } catch (_: IOException) { -1 } }; say(if (count < 0) "The file could not be written" else "$count messages saved. Keep the password")
    } }
    override fun saveAll(password: String) { this.password = password; allFile.launch("Messages ${app.time().toLocalDate()}.yiumsg") }
    private val oldFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { link ->
        if (link == null) return@registerForActivityResult; val field = EditText(this).apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; hint = "Password" }; val room = (20 * resources.displayMetrics.density).toInt()
        AlertDialog.Builder(this).setTitle("Password of this file").setView(FrameLayout(this).apply { setPadding(room, 0, room, 0); addView(field) }).setPositiveButton("Bring back") { _, _ -> restore(link, "${field.text}") }.setNegativeButton("Cancel", null).show()
    }
    override fun bringBack() { if (!main) { say("Make this your app for messages first"); return }; oldFile.launch(arrayOf("*/*")) }
    private fun restore(link: Uri, secret: String) { app.scope.launch {
        say("Bringing back. Leave Messages open"); var new = 0; var had = 0
        val trouble = withContext(Dispatchers.IO) { try { contentResolver.openInputStream(link)?.use { from -> val post = app.real; val threads = HashMap<List<String>, Long>()
            Backup.read(BufferedInputStream(Vault.open(BufferedInputStream(from), secret))) { numbers, message, pieces ->
                val thread = threads.getOrPut(numbers) { post.thread(numbers) }; val one = message.copy(thread = thread, parts = pieces.map { Part(it.type, "") }); val box = if (!message.mine) 1 else if (message.way == Way.Failed) 5 else 2
                if (thread < 0 || post.has(one, message.key.startsWith("m"))) had++ else { val key = if (message.key.startsWith("m")) post.addBig(thread, if (message.mine) "" else message.number, if (message.mine) numbers else emptyList(), Mms(if (message.mine) Pdu.SEND else Pdu.CAME, text = message.text, pieces = pieces), message.at, box, message.read, -1) else post.addText(thread, message.number, message.text, message.at, message.mine, box, message.read, -1); if (key != null) new++ }
            } }; null } catch (_: IOException) { if (new + had == 0) "The password is wrong, or this is another file" else "The file is damaged. $new messages came back" } }
        app.freshen(); say(trouble ?: if (new == 0) "You had all of them already" else "$new messages came back")
    } }
}

/** One conversation in a small bubble. */
class BubbleActivity : Window() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); enableEdgeToEdge(); look(); val thread = intent.data?.schemeSpecificPart?.substringAfter(' ')?.toLongOrNull(); if (thread == null || thread in model.state.hidden) { finish(); return }; setContent { YiuTheme { MessagesScreens(model, this, given = given, only = thread) } } }
}
