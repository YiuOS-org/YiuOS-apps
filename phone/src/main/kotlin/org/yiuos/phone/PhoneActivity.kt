package org.yiuos.phone

import org.yiuos.shared.Person
import org.yiuos.shared.Cards
import org.yiuos.shared.Numbers
import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.yiuos.shared.wholeScreen
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.BackLink
import org.yiuos.shared.Label
import org.yiuos.shared.ScreenTitle
import org.yiuos.shared.SearchField
import org.yiuos.shared.Yiu
import org.yiuos.shared.YiuTheme
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.MonthDay

/** What every window of Phone can do. */
abstract class Window : ComponentActivity(), Outside {
    protected val app get() = application as PhoneApp
    protected val model get() = app.model
    override var main by mutableStateOf(false); protected set
    override var allowed by mutableStateOf(false); protected set
    override var h24 by mutableStateOf(true); protected set
    override var sims by mutableStateOf(1); protected set
    override val system get() = app.system
    protected fun look() { main = app.main; allowed = app.allowed; h24 = app.h24; sims = app.lines().size.coerceIn(1, 2) }
    override fun onStart() { super.onStart(); look() }

    override fun becomeMain() {}
    override fun allow() {}
    override fun call(number: String, sim: Int) = app.call(number, sim)
    override fun urgent(number: String) = app.urgent(number)
    override fun voicemail() = app.voicemail()
    override fun write(number: String, text: String) = app.write(number, text)
    override fun mail(address: String) { app.start(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", address, null))) }
    override fun web(address: String) { app.start(Intent(Intent.ACTION_VIEW, Uri.parse(if (address.startsWith("http://") || address.startsWith("https://")) address else "https://$address"))) }
    override fun map(address: String) { app.start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(address)))) }
    override fun day(day: String) {
        val text = Cards.day(day); if (text.isEmpty()) return; val today = app.time().toLocalDate(); val date = MonthDay.parse("--" + text.takeLast(5)); var next: LocalDate = date.atYear(today.year); if (next < today) next = date.atYear(today.year + 1)
        app.start(Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/time/${next.atTime(12, 0).atZone(app.time().zone).toInstant().toEpochMilli()}")))
    }
    override fun shareCard(person: Person) {
        val folder = File(cacheDir, "share").apply { deleteRecursively(); mkdirs() }; val file = File(folder, person.shown.filter { it.isLetterOrDigit() || it == ' ' }.trim().take(40).ifEmpty { "Contact" } + ".vcf")
        try { file.writeText(Cards.write(listOf(person.copy(note = "", groups = emptyList(), family = emptyList(), star = false, tone = "", photo = "")))) } catch (_: IOException) { say("There is no space for this file"); return }
        val link = FileProvider.getUriForFile(this, "$packageName.files", file)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/x-vcard").putExtra(Intent.EXTRA_STREAM, link).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(null, link) }, null))
    }
    override fun toneName(tone: String): String = try { RingtoneManager.getRingtone(this, Uri.parse(tone))?.getTitle(this) } catch (_: RuntimeException) { null } ?: "Own"
    override fun pickPhoto(done: (ByteArray) -> Unit) {}
    override fun pickTone(now: String, done: (String) -> Unit) {}
    override fun showOnHome(person: Person) {}
    override fun stores(): List<Pair<String, String>> = listOf("phone" to "This phone") + app.real.accounts().map { "${it.first}\n${it.second}" to it.first } + (if (app.lines().size > 1) listOf("SIM 1" to "SIM 1", "SIM 2" to "SIM 2") else if (app.lines().size == 1) listOf("SIM 1" to "SIM card") else emptyList())
    override fun settings(what: String) { app.start(Intent(if (what == "voicemail") "android.telephony.action.CONFIGURE_VOICEMAIL" else TelecomManager.ACTION_SHOW_CALL_SETTINGS), null) || app.start(Intent(TelecomManager.ACTION_SHOW_CALL_SETTINGS)) }
    override fun bring(from: String) {}
    override fun saveFile() {}
    override fun sellersFile() {}
    override fun loud(done: () -> Unit) = done()
    override fun copy(text: String) { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text)); if (Build.VERSION.SDK_INT < 33) say("Copied") }
    private var beeper: ToneGenerator? = null
    override fun beep(key: Char) {
        if (Settings.System.getInt(contentResolver, Settings.System.DTMF_TONE_WHEN_DIALING, 1) != 1 || getSystemService(AudioManager::class.java).ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val tone = when (key) { in '0'..'9' -> key - '0'; '*' -> ToneGenerator.TONE_DTMF_S; '#' -> ToneGenerator.TONE_DTMF_P; else -> return }
        try { (beeper ?: ToneGenerator(AudioManager.STREAM_DTMF, 60).also { beeper = it }).startTone(tone, 130) } catch (_: RuntimeException) { }
    }
    override fun onStop() { super.onStop(); beeper?.release(); beeper = null; app.scope.launch { model.flush() } }
    override fun say(text: String) = app.say(text)
    override fun contacts(place: String) = app.contactsHere() && app.start(Intent(Intent.ACTION_VIEW, Uri.fromParts("yiucontacts", place, null)).setPackage("org.yiuos.contacts"), null)
    override suspend fun picture(link: String): ImageBitmap? = app.picture(link)
}

class PhoneActivity : Window() {
    private val asked = mutableStateOf<String?>(null)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); wholeScreen(); look()
        if (savedInstanceState == null) handle(intent)
        setContent { YiuTheme { PhoneScreens(model, this, asked) } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }
    override fun onStart() { super.onStart(); app.doors(); app.freshen() }
    override fun onResume() { super.onResume(); app.seen() }

    // What other apps ask for

    private fun handle(intent: Intent) {
        val link = intent.data; val type = intent.type.orEmpty()
        when {
            link?.scheme == "yiuphone" -> asked.value = link.schemeSpecificPart
            link?.scheme == "tel" -> asked.value = if (intent.action == ContactsContract.Intents.SHOW_OR_CREATE_CONTACT) "number ${Numbers.clean(link.schemeSpecificPart)}" else "dial ${Numbers.clean(link.schemeSpecificPart)}"
            link?.scheme == "voicemail" -> asked.value = "Keypad"
            intent.action == Intent.ACTION_DIAL -> asked.value = "Keypad"
            intent.action == Intent.ACTION_CALL_BUTTON || link?.authority == CallLog.AUTHORITY || type == CallLog.Calls.CONTENT_TYPE -> asked.value = "Recents"
            intent.action == Intent.ACTION_INSERT || intent.action == Intent.ACTION_INSERT_OR_EDIT -> { fun text(name: String) = intent.getCharSequenceExtra(name)?.toString().orEmpty().replace('\n', ' ').trim().take(300)
                asked.value = "new ${Numbers.clean(text(ContactsContract.Intents.Insert.PHONE))}\n${text(ContactsContract.Intents.Insert.NAME)}\n${text(ContactsContract.Intents.Insert.EMAIL)}"
            }
            link?.authority == ContactsContract.AUTHORITY && link.pathSegments.size > 1 -> app.scope.launch { val id = withContext(Dispatchers.IO) { app.real.behind(link) }; app.ready(); asked.value = model.people.find { it.id == id }?.let { (if (intent.action == Intent.ACTION_EDIT) "edit " else "person ") + it.key } ?: "Contacts" }
            link?.authority == ContactsContract.AUTHORITY || intent.hasCategory(Intent.CATEGORY_APP_CONTACTS) -> asked.value = "Contacts"
            // Only what another app offers. A path could point into Phone itself.
            link != null && link.scheme == ContentResolver.SCHEME_CONTENT && link.authority != "$packageName.files" -> read(link)
        }
    }
    private fun text(link: Uri, most: Int = 30_000_000): String? = try { contentResolver.openInputStream(link)?.use { from -> val out = ByteArrayOutputStream(); val part = ByteArray(65_536); while (true) { val n = from.read(part); if (n < 0) break; out.write(part, 0, n); if (out.size() > most) return null }; out.toString("UTF-8") } } catch (_: IOException) { null } catch (_: SecurityException) { null }
    private var waiting: List<Person>? by mutableStateOf(null)
    private fun read(link: Uri) { app.scope.launch { val people = withContext(Dispatchers.IO) { text(link)?.let(Cards::read) }; if (people.isNullOrEmpty()) say("There are no contacts in this file") else add(people) } }
    private fun add(people: List<Person>) {
        if (!allowed) { afterwards = { add(people) }; allow(); return }
        android.app.AlertDialog.Builder(this).setTitle(if (people.size == 1) "Add ${people[0].shown} to Contacts?" else "Add ${people.size} people to Contacts?").setMessage("People you have already are left out.").setPositiveButton("Add") { _, _ -> model.bring(people) { count -> say(if (count == 0) "You had all of them already" else if (count == 1) "1 person added" else "$count people added"); asked.value = "Contacts" } }.setNegativeButton("Cancel", null).show()
    }

    // Asking for something

    private var afterwards: (() -> Unit)? = null
    private val role = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { look(); app.freshen(); if (main) messages() }
    override fun becomeMain() {
        val roles = getSystemService(RoleManager::class.java)
        if (roles.isRoleAvailable(RoleManager.ROLE_DIALER)) role.launch(roles.createRequestRoleIntent(RoleManager.ROLE_DIALER)) else say("This device cannot call")
    }
    private val rights = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        look(); app.freshen(); val next = afterwards; afterwards = null
        if (allowed) next?.invoke() else if (answers.isNotEmpty() && !shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS) && !app.may(Manifest.permission.READ_CONTACTS)) { say("Allow it under Permissions"); app.start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
    }
    override fun allow() = rights.launch(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS, Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG, Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE))
    private val tells = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private fun messages() { if (Build.VERSION.SDK_INT >= 33 && !app.may(Manifest.permission.POST_NOTIFICATIONS)) tells.launch(Manifest.permission.POST_NOTIFICATIONS) }

    private var photo: ((ByteArray) -> Unit)? = null
    private val photos = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { link ->
        val done = photo; photo = null
        if (link != null && done != null) app.scope.launch { val bytes = withContext(Dispatchers.IO) { app.decode(link, 1080)?.let(::square) }; if (bytes == null) say("This picture could not be read") else done(bytes) }
    }
    override fun pickPhoto(done: (ByteArray) -> Unit) { photo = done; try { photos.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } catch (_: ActivityNotFoundException) { say("There is no app for pictures") } }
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
    override fun showOnHome(person: Person) {
        val shortcuts = getSystemService(ShortcutManager::class.java); if (!shortcuts.isRequestPinShortcutSupported) { say("Your home screen does not take shortcuts"); return }
        app.scope.launch {
            val picture = if (person.photo.isEmpty()) null else withContext(Dispatchers.IO) { app.decode(Uri.parse(person.photo), 432) }
            shortcuts.requestPinShortcut(ShortcutInfo.Builder(this@PhoneActivity, "person ${person.key}").setShortLabel(person.shown.take(30)).setIcon(Icon.createWithAdaptiveBitmap(face(person, picture))).setIntent(Intent(this@PhoneActivity, PhoneActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromParts("yiuphone", "person ${person.key}", null))).build(), null)
        }
    }
    private fun face(person: Person, picture: Bitmap?): Bitmap {
        val out = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888); val canvas = Canvas(out); canvas.drawColor(person.color); val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (picture != null) { val side = minOf(picture.width, picture.height); canvas.drawBitmap(picture, android.graphics.Rect((picture.width - side) / 2, (picture.height - side) / 2, (picture.width + side) / 2, (picture.height + side) / 2), android.graphics.Rect(0, 0, 432, 432), paint) }
        else { paint.color = android.graphics.Color.WHITE; paint.textSize = 150f; paint.textAlign = Paint.Align.CENTER; paint.typeface = resources.getFont(org.yiuos.shared.R.font.figtree); canvas.drawText(person.letter, 216f, 216 - (paint.ascent() + paint.descent()) / 2, paint) }
        return out
    }

    private var opening = ""
    private val opened = registerForActivityResult(ActivityResultContracts.OpenDocument()) { link -> if (link == null) return@registerForActivityResult; if (opening == "people") read(link) else app.scope.launch { val all = withContext(Dispatchers.IO) { text(link) }; val count = all?.let(model::sellers) ?: 0; say(if (count == 0) "There are no numbers in this file" else "$count numbers will be stopped") } }
    override fun bring(from: String) {
        if (!allowed) { afterwards = { bring(from) }; allow(); return }
        if (from == "file") { opening = "people"; opened.launch(arrayOf("text/x-vcard", "text/vcard", "text/directory", "application/octet-stream", "text/plain")) }
        else app.scope.launch { val all = withContext(Dispatchers.IO) { (0 until sims).flatMap(app.real::onSim) }; if (all.isEmpty()) say("There are no contacts on the SIM card") else add(all.map { it.copy(id = 0, key = "", store = "phone") }) }
    }
    override fun sellersFile() { opening = "sellers"; opened.launch(arrayOf("text/*", "application/octet-stream")) }
    private val saved = registerForActivityResult(ActivityResultContracts.CreateDocument("text/x-vcard")) { link ->
        if (link != null) app.scope.launch { val people = model.people; val worked = withContext(Dispatchers.IO) { try { contentResolver.openOutputStream(link, "wt")?.use { it.write(Cards.write(people).toByteArray()); true } ?: false } catch (_: IOException) { false } }; say(if (worked) "${people.size} contacts saved, without pictures" else "The file could not be written") }
    }
    override fun saveFile() { if (allowed) saved.launch("Contacts.vcf") else allow() }
}

/** The screen of a call. It shows over the lock. */
class CallActivity : Window() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(0), androidx.activity.SystemBarStyle.dark(0)); setShowWhenLocked(true); setTurnScreenOn(true); look()
        setContent { LaunchedEffect(app.talks.calls.isEmpty()) { if (app.talks.calls.isEmpty()) finishAndRemoveTask() }; CallScreen(model, app.talks, this) }
    }
    override fun onStart() { super.onStart(); app.watching = true }
    override fun onStop() { super.onStop(); app.watching = false }
}

/** The emergency card, for whoever finds the phone. It shows over the lock only if the person wants that. */
class HelpActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); val app = application as PhoneApp; val card = app.model.state.card
        if (!card.shown && getSystemService(KeyguardManager::class.java).isKeyguardLocked) { finish(); return }
        setShowWhenLocked(true); wholeScreen()
        setContent { YiuTheme { HelpScreen(card, app.model::nice, { app.call(card.helperNumber, app.model.sim(card.helperNumber).coerceAtLeast(1)) }) { finish() } } }
    }
}

/** Another app wants one contact, number or email. It gets only that one. */
class PickActivity : Window() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); wholeScreen(); look()
        val type = intent.type ?: intent.data?.let(contentResolver::getType).orEmpty(); val mail = type.endsWith("/email_v2"); val number = type.endsWith("/phone_v2") || type.endsWith("/phone")
        setContent { YiuTheme { CompositionLocalProvider(LocalStage provides Stage(model, this, {}, ::finish, {})) { PickScreen(if (mail) "Choose an address" else if (number) "Choose a number" else "Choose a person", mail, number) { person, text -> give(person, text, mail) } } } }
    }
    private fun give(person: Person, text: String?, mail: Boolean) { app.scope.launch {
        val link = withContext(Dispatchers.IO) { if (text != null) app.real.link(person, text, mail) else ContactsContract.Contacts.getLookupUri(contentResolver, ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, person.id)) }
        if (link != null) setResult(Activity.RESULT_OK, Intent().setData(link).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); finish()
    } }
}
@Composable
fun PickScreen(title: String, mail: Boolean, number: Boolean, done: (Person, String?) -> Unit) = Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
    val stage = LocalStage.current; val model = stage.model; var words by remember { mutableStateOf("") }
    val all = remember(words, model.people) { model.find(words).filter { it.id > 0 }.flatMap { person -> if (mail) person.mails.map { person to it } else if (number) person.numbers.map { person to it } else listOf(person to null) } }
    BackLink("Cancel", stage.back); ScreenTitle(title); SearchField(words, "Name or number", { words = it })
    if (all.isEmpty()) Label(if (stage.outside.allowed) "Nobody here" else "Open Phone first and allow contacts", Yiu.body, Yiu.colors.muted, Modifier.padding(16.dp))
    LazyColumn(contentPadding = PaddingValues(vertical = 12.dp)) { items(all.size) { at -> val (person, line) = all[at]; PersonRow(person, at == all.lastIndex, line?.let { if (mail) it.text else model.nice(it.text) } ?: "") { done(person, line?.text) } } }
}
