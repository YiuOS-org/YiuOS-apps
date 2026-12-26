package org.yiuos.calendar

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.YiuTheme
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

class CalActivity : ComponentActivity(), Outside {
    private val app get() = application as CalApp
    private val model get() = app.model
    private val asked = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        look()
        setContent { YiuTheme { CalScreens(model, this, asked) } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }
    override fun onStart() { super.onStart(); look(); app.readContacts(); app.freshen() }
    override fun onStop() { super.onStop(); app.scope.launch { model.flush() } }

    override var h24 by mutableStateOf(true); private set
    override var contacts by mutableStateOf(false); private set
    override var sound by mutableStateOf(""); private set
    private fun look() {
        h24 = app.h24; contacts = app.contacts
        val tone = getSystemService(NotificationManager::class.java).getNotificationChannel(CalApp.REMINDERS)?.sound
        sound = if (tone == null) "None" else if (tone == Settings.System.DEFAULT_NOTIFICATION_URI) "Usual" else try { RingtoneManager.getRingtone(this, tone)?.getTitle(this) } catch (_: RuntimeException) { null } ?: "Own"
    }

    // What other apps ask for

    override var file: String? = null; private set
    private fun handle(intent: Intent) {
        val link = intent.data
        when {
            link?.scheme == "yiucal" -> {
                val what = link.schemeSpecificPart
                if (what.startsWith("told ")) app.split(what.drop(5))?.let { (id, key) -> app.hide(what.drop(5)); model.answered(id, key); asked.value = "event $id $key" } else asked.value = what
            }
            intent.action == Intent.ACTION_INSERT || intent.action == Intent.ACTION_EDIT -> asked.value = "draft " + draft(intent).json()
            link?.scheme?.startsWith("webcal") == true -> asked.value = "add $link"
            link?.authority == CalendarContract.AUTHORITY -> asked.value = link.pathSegments.let { parts -> if (parts.firstOrNull() == "time") parts.getOrNull(1)?.toLongOrNull()?.let { "day ${Instant.ofEpochMilli(it).atZone(app.time().zone).toLocalDate()}" } else null }
            link != null || intent.action == Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION") val from = link ?: intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri ?: return
                // Only what another app offers. A path could point into Calendar itself.
                if (from.scheme != ContentResolver.SCHEME_CONTENT || from.authority == "$packageName.files") return
                app.scope.launch { val text = read(from); if (text != null && Ics.isCalendar(text)) { file = text; asked.value = "file" } else say("This is not a calendar file.") }
            }
        }
    }
    /** An event as another app describes it. */
    private fun draft(intent: Intent): Event {
        val zone = app.time().zone; val soft = listOfNotNull(model.state.options.soft)
        val allDay = intent.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false)
        // Whole days are counted in the time of London.
        fun at(name: String): LocalDateTime? = intent.getLongExtra(name, 0).takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(if (allDay && it % 86_400_000 == 0L) ZoneOffset.UTC else zone).toLocalDateTime().withNano(0) }
        val start = (at(CalendarContract.EXTRA_EVENT_BEGIN_TIME) ?: app.time().toLocalDateTime().plusHours(1).withMinute(0).withSecond(0).withNano(0)).let { if (allDay) it.toLocalDate().atStartOfDay() else it }
        val end = at(CalendarContract.EXTRA_EVENT_END_TIME)?.let { if (allDay) (if (it.toLocalTime() == java.time.LocalTime.MIDNIGHT) it else it.toLocalDate().plusDays(1).atStartOfDay()) else it }?.takeIf { it > start } ?: if (allDay) start.plusDays(1) else start.plusHours(1)
        fun text(name: String, most: Int) = intent.getStringExtra(name).orEmpty().take(most)
        val rule = text(CalendarContract.Events.RRULE, 300).takeIf { Rule.read(it) != null }.orEmpty()
        val people = text(Intent.EXTRA_EMAIL, 2000).split(',', ';').map { it.trim() }.filter { '@' in it }.map { Person(it, it) }
        return Event(0, model.state.cals.first { it.own }.id, text(CalendarContract.Events.TITLE, 500), start, end, allDay, if (allDay) "" else zone.id, rule = rule, tell = if (allDay) soft.map { if (it < 1440) 0 else it } else soft, place = text(CalendarContract.Events.EVENT_LOCATION, 500), notes = text(CalendarContract.Events.DESCRIPTION, 20_000), people = people)
    }
    private suspend fun read(link: Uri): String? = withContext(Dispatchers.IO) { bytes(link, 30_000_000)?.toString(Charsets.UTF_8) }
    private fun bytes(link: Uri, most: Int): ByteArray? = try {
        contentResolver.openInputStream(link)?.use { from -> val out = java.io.ByteArrayOutputStream(); val part = ByteArray(65_536); while (true) { val n = from.read(part); if (n < 0) break; out.write(part, 0, n); if (out.size() > most) return null }; out.toByteArray() }
    } catch (_: IOException) { null } catch (_: SecurityException) { null }

    // Asking for something

    private var afterContacts: (() -> Unit)? = null
    private val askContacts = registerForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        look(); val done = afterContacts; afterContacts = null
        if (yes) app.readContacts { done?.invoke() } else say("Without Contacts there are no birthdays and name days.")
    }
    override fun askForContacts(done: () -> Unit) { afterContacts = done; askContacts.launch(Manifest.permission.READ_CONTACTS) }
    private val messages = registerForActivityResult(ActivityResultContracts.RequestPermission()) { if (!it) say("Without messages Calendar cannot remind you.") else exact() }
    override fun askForMessages() { if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) messages.launch(Manifest.permission.POST_NOTIFICATIONS) else exact() }
    private fun exact() {
        if (Build.VERSION.SDK_INT !in 31..32 || getSystemService(AlarmManager::class.java).canScheduleExactAlarms() || app.kept.getBoolean("exact", false)) return
        app.kept.edit().putBoolean("exact", true).apply(); say("Allow this, so reminders come on time."); go(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", packageName, null)))
    }
    private fun go(intent: Intent, sorry: String = "No app on this phone can do this."): Boolean = try { startActivity(intent); true } catch (_: ActivityNotFoundException) { say(sorry); false } catch (_: SecurityException) { say(sorry); false }

    // The person picks in Android's own windows, so Calendar sees only what is picked

    private var person: ((Person) -> Unit)? = null
    private val people = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { answer ->
        val done = person; person = null; val link = answer.data?.data
        if (link != null && done != null) try { contentResolver.query(link, arrayOf(ContactsContract.Data.DISPLAY_NAME_PRIMARY, ContactsContract.Data.DATA1), null, null, null)?.use { if (it.moveToFirst()) done(Person(it.getString(0) ?: it.getString(1).orEmpty(), it.getString(1).orEmpty())) } } catch (_: SecurityException) { say("This contact could not be read.") }
    }
    override fun pickPerson(mail: Boolean, done: (Person) -> Unit) {
        person = done
        try { people.launch(Intent(Intent.ACTION_PICK).setType(if (mail) ContactsContract.CommonDataKinds.Email.CONTENT_TYPE else ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE)) } catch (_: ActivityNotFoundException) { say("There is no app for contacts.") }
    }

    private var paper: ((Paper) -> Unit)? = null
    private val papers = registerForActivityResult(ActivityResultContracts.OpenDocument()) { link ->
        val done = paper; paper = null
        if (link != null && done != null) app.scope.launch {
            val new = withContext(Dispatchers.IO) {
                val name = try { contentResolver.query(link, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } } catch (_: SecurityException) { null }
                bytes(link, 25_000_000)?.let { model.shelf.add(name ?: "File", it) }
            }
            if (new != null) done(new) else say("This file could not be added. The most is 25 MB.")
        }
    }
    override fun pickFile(done: (Paper) -> Unit) { paper = done; try { papers.launch(arrayOf("*/*")) } catch (_: ActivityNotFoundException) { say("No app on this phone can do this.") } }
    private fun kind(name: String) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
    private fun uri(file: File, name: String = file.name) = FileProvider.getUriForFile(this, "$packageName.files", file, name)
    override fun open(paper: Paper) { val file = model.shelf.paper(paper.kept); if (file.exists()) go(Intent(Intent.ACTION_VIEW).setDataAndType(uri(file, paper.name), kind(paper.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "No app on this phone opens this file.") else say("This file is gone.") }

    private var into = "mine"
    private val bring = registerForActivityResult(ActivityResultContracts.OpenDocument()) { link -> if (link != null) app.scope.launch { say(read(link)?.let { model.bring(it, into) }?.let { if (it == 0) "Nothing new in this file." else "${Words.some(it, "event")} added" } ?: "This is not a calendar file.") } }
    override fun bringFile(into: String) { this.into = into; try { bring.launch(arrayOf("text/calendar", "application/ics", "application/octet-stream", "text/plain")) } catch (_: ActivityNotFoundException) { say("No app on this phone can do this.") } }
    private val save = registerForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { link ->
        if (link != null) app.scope.launch {
            val text = model.export()
            val worked = withContext(Dispatchers.IO) { try { contentResolver.openOutputStream(link, "wt")?.use { it.write(text.toByteArray()) } != null } catch (_: IOException) { false } catch (_: SecurityException) { false } }
            say(if (worked) "Saved" else "The file could not be written.")
        }
    }
    override fun saveFile() { try { save.launch("Calendar ${model.today}.ics") } catch (_: ActivityNotFoundException) { say("No app on this phone can do this.") } }

    // Others

    override fun way(place: String) { go(CalApp.map(place), "There is no app for maps.") }
    override fun share(text: String) = startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    private fun ics(name: String, text: String): Uri? = try {
        val folder = File(cacheDir, "share").apply { deleteRecursively(); mkdirs() }
        uri(File(folder, name.replace(Regex("[^\\p{L}\\p{N} ._-]"), " ").trim().take(60).ifEmpty { "Event" } + ".ics").apply { writeText(text) })
    } catch (_: IOException) { say("There is no room on the phone."); null }
    override fun shareFile(name: String, text: String) { val link = ics(name, text) ?: return; startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/calendar").putExtra(Intent.EXTRA_STREAM, link).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }
    override fun invite(event: Event, person: Person) {
        val answers = event.host.isNotEmpty() && person.link == event.host
        val time = "${Words.full(event.start.toLocalDate())} ${event.start.year}" + if (event.allDay) "" else ", ${Words.time(event.start.toLocalTime(), h24)}"
        val text = if (answers) "${when (event.answer) { Answer.Yes -> "I will come"; Answer.Maybe -> "Maybe I will come"; else -> "I cannot come" }}: ${event.title}, $time" else listOf("Will you come?", event.title, time, event.place, event.notes).filter { it.isNotBlank() }.joinToString("\n")
        if ('@' in person.link) {
            val mail = Intent(Intent.ACTION_SEND).setType("text/calendar").putExtra(Intent.EXTRA_EMAIL, arrayOf(person.link)).putExtra(Intent.EXTRA_SUBJECT, event.title).putExtra(Intent.EXTRA_TEXT, text)
            if (!answers) ics(event.title, Ics.write(listOf(event.copy(people = emptyList(), tell = emptyList())), method = "PUBLISH"))?.let { mail.putExtra(Intent.EXTRA_STREAM, it).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).clipData = android.content.ClipData.newRawUri(null, it) }
            mail.selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")); go(mail, "There is no app for email.")
        } else go(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", person.link, null)).putExtra("sms_body", text), "There is no app for messages.")
    }
    override fun showOnHome(event: Event) { if (!Widgets.offer(app, "${event.id}")) say("Hold an empty place on Home, choose widgets, and add Count down.") }
    override fun alarm(shown: Shown) {
        val set = Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, shown.start.hour).putExtra(AlarmClock.EXTRA_MINUTES, shown.start.minute).putExtra(AlarmClock.EXTRA_MESSAGE, shown.event.title).putExtra("org.yiuos.clock.DATE", "${shown.day}")
        try { startActivity(Intent(set).setPackage("org.yiuos.clock")) } catch (_: ActivityNotFoundException) {
            // Other clocks only know hours.
            if (shown.start < app.time().toLocalDateTime().plusHours(24)) go(set, "There is no app for alarms.") else say("The clock on this phone cannot set an alarm for another day. Clock of YiuOS can.")
        }
    }
    override fun connect(address: String, user: String, password: String, done: (String?) -> Unit) { app.connect(address, user, password, done) }
    override fun subscribe(address: String, name: String, done: (String?) -> Unit) { app.subscribe(address, name, done) }
    override fun sync() { app.sync() }
    override fun forget(account: String) = app.forget(account)
    override fun pickSound() { go(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName).putExtra(Settings.EXTRA_CHANNEL_ID, CalApp.REMINDERS)) }
    override fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}

/** Asks what a new widget counts down to. */
class WidgetChoice : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as CalApp; val widget = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        val answer = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget)
        setResult(Activity.RESULT_CANCELED, answer)
        setContent { YiuTheme { WidgetChoiceScreen(app.model, app.h24) { Widgets.choose(app, widget, it); setResult(Activity.RESULT_OK, answer); finish() } } }
    }
}
