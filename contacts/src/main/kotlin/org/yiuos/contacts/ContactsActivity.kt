package org.yiuos.contacts

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.ContactsContract.Intents.Insert
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.MonthDay

/** What every window of Contacts can do. */
abstract class Window : ComponentActivity(), Outside {
    protected val app get() = application as ContactsApp
    protected val model get() = app.model
    override var allowed by mutableStateOf(false); protected set
    override var talks by mutableStateOf(false); protected set
    protected fun look() { allowed = app.allowed; talks = app.talks }
    override fun onStart() { super.onStart(); look(); app.freshen() }
    override fun onStop() { super.onStop(); app.scope.launch { model.flush() } }

    // Asking for something

    protected var afterwards: (() -> Unit)? = null
    private val rights = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        look(); app.freshen(); val next = afterwards; afterwards = null
        if (allowed) next?.invoke() else if (answers.isNotEmpty() && !shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS) && !app.may(Manifest.permission.READ_CONTACTS)) settings()
    }
    private fun settings() { say("Allow it under Permissions"); openReader(packageName) }
    override fun allow() = rights.launch((listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS, Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE) + if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()).toTypedArray())
    private val looks = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers -> look(); app.freshen(); if (answers.isNotEmpty() && !talks && !shouldShowRequestPermissionRationale(Manifest.permission.READ_CALL_LOG)) settings() }
    override fun allowTalks() = looks.launch(arrayOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_SMS))

    // People

    override fun call(number: String) { val link = Uri.fromParts("tel", number, null); if (!(app.may(Manifest.permission.CALL_PHONE) && app.start(Intent(Intent.ACTION_CALL, link), null))) app.start(Intent(Intent.ACTION_DIAL, link)) }
    override fun write(numbers: List<String>) { app.start(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", numbers.joinToString(";"), null))) }
    override fun mail(addresses: List<String>) { app.start(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + addresses.joinToString(",") { Uri.encode(it, "@") })).putExtra(Intent.EXTRA_EMAIL, addresses.toTypedArray())) }
    override fun web(address: String) { app.start(Intent(Intent.ACTION_VIEW, Uri.parse(if (address.startsWith("http://") || address.startsWith("https://")) address else "https://$address"))) }
    override fun map(address: String) { app.start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(address)))) }
    override fun day(day: String) {
        val text = Cards.day(day); if (text.isEmpty()) return; val now = app.time(); val today = now.toLocalDate(); val date = MonthDay.parse("--" + text.takeLast(5)); var next: LocalDate = date.atYear(today.year); if (next < today) next = date.atYear(today.year + 1)
        app.start(Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/time/${next.atTime(12, 0).atZone(now.zone).toInstant().toEpochMilli()}")))
    }
    override fun calls(number: String) { if (!app.start(Intent(Intent.ACTION_VIEW, Uri.fromParts("yiuphone", "number ${Numbers.clean(number)}", null)).setPackage("org.yiuos.phone"), null)) app.start(Intent(Intent.ACTION_VIEW).setType(android.provider.CallLog.Calls.CONTENT_TYPE)) }

    /** Gallery's name for this person, asked with the link that Gallery keeps. */
    private suspend fun gallery(person: Person): List<String>? = if (person.id <= 0) null else withContext(Dispatchers.IO) { val link = try { ContactsContract.Contacts.getLookupUri(contentResolver, ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, person.id)) } catch (_: RuntimeException) { null } ?: return@withContext null; Doors.ask(app, Doors.GALLERY, "person" + link.path.orEmpty())?.takeIf { it.size == 2 } }
    override suspend fun photos(person: Person): Int? = gallery(person)?.get(1)?.toIntOrNull()
    override fun openPhotos(person: Person) { app.scope.launch { val name = gallery(person)?.get(0) ?: return@launch; app.start(Intent("org.yiuos.gallery.PERSON", Uri.fromParts("yiugallery", name, null)).setPackage("org.yiuos.gallery")) } }

    /** Notes, groups and family are for you, so they stay here. */
    override fun share(people: List<Person>, name: String) { app.scope.launch {
        val folder = File(cacheDir, "share"); val file = File(folder, name.filter { it.isLetterOrDigit() || it == ' ' }.trim().take(40).ifEmpty { "Contact" } + ".vcf")
        val made = withContext(Dispatchers.IO) { try { folder.deleteRecursively(); folder.mkdirs(); file.writeText(model.cards(people.map { it.copy(note = "", groups = emptyList(), family = emptyList(), star = false, tone = "") })); true } catch (_: IOException) { false } }
        if (!made) { say("There is no space for this file"); return@launch }
        val link = FileProvider.getUriForFile(this@Window, "$packageName.files", file)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/x-vcard").putExtra(Intent.EXTRA_STREAM, link).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(null, link) }, null))
    } }

    private var photo: ((ByteArray) -> Unit)? = null
    private val photos = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { link ->
        val done = photo; photo = null
        if (link != null && done != null) app.scope.launch { val bytes = withContext(Dispatchers.IO) { app.decode("$link", 1080)?.let(::square) }; if (bytes == null) say("This picture could not be read") else done(bytes) }
    }
    override fun pickPhoto(done: (ByteArray) -> Unit) { photo = done; try { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } catch (_: ActivityNotFoundException) { say("There is no app for pictures") } }
    /** The middle of the picture, small enough for Contacts. */
    private fun square(from: Bitmap): ByteArray { val side = minOf(from.width, from.height); val cut = Bitmap.createBitmap(from, (from.width - side) / 2, (from.height - side) / 2, side, side); val small = if (side > 720) Bitmap.createScaledBitmap(cut, 720, 720, true) else cut; return ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray() }

    private var tone: ((String) -> Unit)? = null
    private val tones = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { answer ->
        val done = tone; tone = null
        if (answer.resultCode == Activity.RESULT_OK && done != null) { @Suppress("DEPRECATION") val link = answer.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI) as? Uri; done(if (link == null || RingtoneManager.isDefault(link)) "" else "$link") }
    }
    override fun pickTone(now: String, done: (String) -> Unit) {
        tone = done; val usual = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        try { tones.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false).putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, usual).putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, if (now.isEmpty()) usual else Uri.parse(now))) } catch (_: ActivityNotFoundException) { say("This phone cannot show its ringtones") }
    }
    override fun toneName(tone: String): String = try { RingtoneManager.getRingtone(this, Uri.parse(tone))?.getTitle(this) } catch (_: RuntimeException) { null } ?: "Own"

    override fun showOnHome(person: Person) {
        val shortcuts = getSystemService(ShortcutManager::class.java); if (!shortcuts.isRequestPinShortcutSupported) { say("Your home screen does not take shortcuts"); return }
        app.scope.launch {
            val picture = if (person.photo.isEmpty()) null else withContext(Dispatchers.IO) { app.decode(person.photo, 432) }
            shortcuts.requestPinShortcut(ShortcutInfo.Builder(this@Window, "person ${person.key}").setShortLabel(person.shown.take(30)).setIcon(Icon.createWithAdaptiveBitmap(face(person, picture))).setIntent(Intent(this@Window, ContactsActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromParts("yiucontacts", "person ${person.key}", null))).build(), null)
        }
    }
    private fun face(person: Person, picture: Bitmap?): Bitmap {
        val out = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888); val canvas = Canvas(out); canvas.drawColor(person.color); val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (picture != null) { val side = minOf(picture.width, picture.height); canvas.drawBitmap(picture, Rect((picture.width - side) / 2, (picture.height - side) / 2, (picture.width + side) / 2, (picture.height + side) / 2), Rect(0, 0, 432, 432), paint) }
        else { paint.color = android.graphics.Color.WHITE; paint.textSize = 150f; paint.textAlign = Paint.Align.CENTER; paint.typeface = resources.getFont(org.yiuos.shared.R.font.figtree); canvas.drawText(person.letter, 216f, 216 - (paint.ascent() + paint.descent()) / 2, paint) }
        return out
    }
    override fun scan() { val camera = Intent("android.media.action.STILL_IMAGE_CAMERA"); if (!app.start(Intent(camera).setPackage("org.yiuos.camera"), null)) app.start(camera) }
    override fun stores(): List<Pair<String, String>> { val cards = app.lines().size; return listOf("phone" to "This phone") + app.real.accounts().map { "${it.first}\n${it.second}" to it.first } + if (cards > 1) listOf("SIM 1" to "SIM 1", "SIM 2" to "SIM 2") else if (cards == 1) listOf("SIM 1" to "SIM card") else emptyList() }

    // Files

    private var opening = ""; private var password = ""
    private val opened = registerForActivityResult(ActivityResultContracts.OpenDocument()) { link -> if (link != null) if (opening == "locked") restore(link) else read(link) }
    override fun bring(from: String) {
        if (!allowed) { afterwards = { bring(from) }; allow(); return }
        if (from == "file") { opening = "people"; opened.launch(arrayOf("text/x-vcard", "text/vcard", "text/directory", "application/octet-stream", "text/plain")) }
        else app.scope.launch { val all = withContext(Dispatchers.IO) { (0 until app.lines().size.coerceIn(1, 2)).flatMap(app.real::onSim) }; if (all.isEmpty()) say("There are no contacts on the SIM card") else add(all.map { it.copy(id = 0, key = "", store = "phone") }) }
    }
    override fun bringLocked(password: String) { if (!allowed) { afterwards = { bringLocked(password) }; allow(); return }; this.password = password; opening = "locked"; opened.launch(arrayOf("*/*")) }
    private fun restore(link: Uri) { val word = password; password = ""; app.scope.launch { try { val count = withContext(Dispatchers.IO) { contentResolver.openInputStream(link) }?.use { model.restore(it, word) } ?: throw IOException(); say(if (count == 1) "1 person came back" else "$count people came back") } catch (_: IOException) { say("The password is wrong, or this is not a backup of Contacts") } catch (_: SecurityException) { say("This file could not be read") } } }
    private fun text(link: Uri, most: Int = 60_000_000): String? = try { contentResolver.openInputStream(link)?.use { from -> val out = ByteArrayOutputStream(); val part = ByteArray(65_536); while (true) { val n = from.read(part); if (n < 0) break; out.write(part, 0, n); if (out.size() > most) return null }; out.toString("UTF-8") } } catch (_: IOException) { null } catch (_: SecurityException) { null }
    protected fun read(link: Uri) { app.scope.launch { val people = withContext(Dispatchers.IO) { text(link)?.let(Cards::read) }; if (people.isNullOrEmpty()) say("There are no contacts in this file") else add(people) } }
    private fun add(people: List<Person>) {
        if (!allowed) { afterwards = { add(people) }; allow(); return }; if (isFinishing) return
        AlertDialog.Builder(this).setTitle(if (people.size == 1) "Add ${people[0].shown} to Contacts?" else "Add ${people.size} people to Contacts?").setMessage("People you have already are left out.").setPositiveButton("Add") { _, _ -> model.bring(people) { count -> say(if (count == 0) "You had all of them already" else if (count == 1) "1 person added" else "$count people added"); added() } }.setNegativeButton("Cancel", null).show()
    }
    protected open fun added() {}
    private val saved = registerForActivityResult(ActivityResultContracts.CreateDocument("text/x-vcard")) { link -> if (link != null) app.scope.launch { val count = model.people.size; val worked = withContext(Dispatchers.IO) { try { contentResolver.openOutputStream(link, "wt")?.use { it.write(model.cards().toByteArray()); true } ?: false } catch (_: IOException) { false } catch (_: SecurityException) { false } }; say(if (worked) "$count contacts saved" else "The file could not be written") } }
    override fun saveFile() { if (allowed) saved.launch("Contacts.vcf") else allow() }
    private val locked = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { link -> val word = password; password = ""; if (link != null && word.isNotEmpty()) app.scope.launch { val worked = try { withContext(Dispatchers.IO) { contentResolver.openOutputStream(link, "wt") }?.use { model.backup(it, word); true } ?: false } catch (_: IOException) { false } catch (_: SecurityException) { false }; say(if (worked) "Backup saved. Keep the password safe" else "The file could not be written") } }
    override fun saveLocked(password: String) { if (!allowed) { allow(); return }; this.password = password; locked.launch("Contacts ${app.time().toLocalDate()}.yiu") }

    override fun readers() = app.readers()
    override fun openReader(app: String) { this.app.start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app, null))) }
    override fun copy(text: String) { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text)); if (Build.VERSION.SDK_INT < 33) say("Copied") }
    override fun say(text: String) = app.say(text)
    override suspend fun picture(link: String): ImageBitmap? = app.picture(link)
}

class ContactsActivity : Window() {
    private val asked = mutableStateOf<String?>(null)
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); wholeScreen(); look(); if (savedInstanceState == null) handle(intent); setContent { YiuTheme { ContactsScreens(model, this, asked) } } }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }
    override fun added() { asked.value = "main" }

    // What other apps ask for

    private fun handle(intent: Intent) {
        val link = intent.data ?: return
        when {
            link.scheme == "yiucontacts" -> open(link.schemeSpecificPart)
            intent.action == ContactsContract.Intents.SHOW_OR_CREATE_CONTACT -> { val text = link.schemeSpecificPart.orEmpty().substringBefore('?'); val mail = link.scheme == "mailto"
                app.scope.launch { app.ready(); val known = if (mail) model.people.find { one -> one.mails.any { it.text.equals(text, true) } } else model.who(text); asked.value = if (known != null) "person ${known.key}" else if (mail) "new \n\n$text" else "new ${Numbers.clean(text)}" } }
            link.authority == ContactsContract.AUTHORITY && link.pathSegments.size > 1 -> app.scope.launch { val id = withContext(Dispatchers.IO) { app.real.behind(link) }; app.ready(); asked.value = model.people.find { it.id == id }?.let { (if (intent.action == Intent.ACTION_EDIT) "edit " else "person ") + it.key } ?: "main" }
            link.authority == ContactsContract.AUTHORITY -> asked.value = "main"
            // Only what another app offers. A path could point into Contacts itself.
            link.scheme == ContentResolver.SCHEME_CONTENT && link.authority != "$packageName.files" && link.authority != Doors.CONTACTS -> read(link)
        }
    }
    /** Waits for the people, so that a page does not close because nobody is known yet. */
    private fun open(place: String) { app.scope.launch { app.ready(); asked.value = place } }
}

/** Saves someone for another app, new or with a person you have. Only that contact goes back. */
class NewActivity : Window() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); wholeScreen(); look()
        fun text(name: String) = intent.getCharSequenceExtra(name)?.toString().orEmpty().replace('\n', ' ').trim().take(300)
        @Suppress("DEPRECATION") val more = try { intent.getParcelableArrayListExtra<ContentValues>(Insert.DATA) } catch (_: RuntimeException) { null }.orEmpty()
        val picture = more.firstNotNullOfOrNull { it.getAsByteArray(ContactsContract.CommonDataKinds.Photo.PHOTO) }?.takeIf { it.size < 2_000_000 }
        val asked = "${Numbers.clean(text(Insert.PHONE))}\n${text(Insert.NAME)}\n${text(Insert.EMAIL)}"; val both = intent.action == Intent.ACTION_INSERT_OR_EDIT
        if (!allowed) allow()
        setContent { YiuTheme { CompositionLocalProvider(LocalStage provides Stage(model, this, {}, ::finish)) { Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
            var who by rememberSaveable { mutableStateOf(if (both) null else "") }; val key = who
            if (key == null) OnePerson("Save to", ::finish, "New contact", { who = "" }) { who = it.key } else if (key.isEmpty() || model.person(key) != null) EditScreen(model.person(key), asked, picture, ::give)
        } } } }
    }
    private fun give(key: String) { app.scope.launch {
        val person = model.person(key); val link = if (person == null || person.id <= 0) null else withContext(Dispatchers.IO) { ContactsContract.Contacts.getLookupUri(contentResolver, ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, person.id)) }
        if (link != null) setResult(Activity.RESULT_OK, Intent().setData(link).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); finish()
    } }
}
