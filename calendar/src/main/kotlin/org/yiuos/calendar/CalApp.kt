package org.yiuos.calendar

import org.yiuos.shared.Told
import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.provider.ContactsContract
import android.text.format.DateFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.yiuos.shared.PhoneSafe
import org.yiuos.shared.Safe
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.MonthDay
import java.time.ZonedDateTime

class CalApp : Application() {
    val scope = MainScope()
    /** Tests set another time, another safe and a server without a certificate. */
    var time: () -> ZonedDateTime = { ZonedDateTime.now() }
    var safe: Safe = PhoneSafe("calendar")
    var dav = Dav()

    val kept by lazy { getSharedPreferences("kept", MODE_PRIVATE) }
    val model by lazy { CalModel(Shelf(filesDir), scope, Dispatchers.IO.limitedParallelism(1), { time() }) { changed() } }
    val h24 get() = DateFormat.is24HourFormat(this)
    private val messages get() = getSystemService(NotificationManager::class.java)
    private var drawing: Job? = null
    private var ready = false

    override fun onCreate() {
        super.onCreate()
        messages.createNotificationChannel(NotificationChannel(REMINDERS, "Reminders", NotificationManager.IMPORTANCE_HIGH))
        // Reading the events tells about a change already, so nothing may answer before that.
        model; ready = true
        changed(); readContacts()
    }
    /** Widgets with a picture need new colours at night. */
    override fun onConfigurationChanged(new: Configuration) { super.onConfigurationChanged(new); drawSoon() }

    private fun changed() {
        if (!ready) return
        plan(); clean(); drawSoon()
        val waits = model.state.cals.any { it.kind == Kind.Server && (it.gone.isNotEmpty() || model.state.events.any { event -> event.cal == it.id && event.fresh }) }
        if (waits && !model.syncing) SyncJob.soon(this)
        SyncJob.often(this, model.state.cals.any { it.kind == Kind.Server || it.kind == Kind.Web })
    }
    private fun drawSoon() { if (drawing?.isActive != true) drawing = scope.launch { delay(250); Widgets.draw(this@CalApp); contentResolver.notifyChange(NextDoor.LINK, null) } }

    // Waking

    fun open(what: String): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, CalActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromParts("yiucal", what, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    fun send(action: String, what: String? = null): PendingIntent = PendingIntent.getBroadcast(this, 0, Intent(this, Wakes::class.java).setAction(action).apply { if (what != null) data = Uri.fromParts("yiucal", what, null) }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** One alarm at Android for the next reminder, and one that does not wake the phone, for the widgets. */
    fun plan() {
        val alarms = getSystemService(AlarmManager::class.java); val now = time()
        val bell = model.nextBell()?.atZone(now.zone)?.toInstant()?.toEpochMilli()
        val exact = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
        if (bell == null) alarms.cancel(send(RING)) else if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, bell, send(RING)) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, bell, send(RING))
        val draw = send(DRAW)
        if (!Widgets.any(this)) alarms.cancel(draw)
        else {
            val here = now.toLocalDateTime(); val today = here.toLocalDate()
            val next = (model.between(today, today).filter { !it.event.allDay }.flatMap { listOf(it.start, it.end) } + here.plusHours(1).withMinute(0) + today.plusDays(1).atStartOfDay()).filter { it > here }.min()
            alarms.set(AlarmManager.RTC, next.atZone(now.zone).toInstant().toEpochMilli() + 500, draw)
        }
    }

    /** Tells what is due. */
    fun ring() { for (shown in model.due()) tell(shown); plan() }

    private fun tell(shown: Shown) {
        val event = shown.event; val what = "${event.id} ${shown.key}"; val now = time().toLocalDateTime(); val today = now.toLocalDate()
        val date = if (shown.day == today) "" else "${Words.day(shown.day, today).let { if (it == "Tomorrow") it else Words.full(shown.day) }}, "
        val hours = when { event.allDay -> if (date.isEmpty()) "Today" else date.dropLast(2); event.type == Type.Todo -> date + Words.time(shown.start.toLocalTime(), h24); else -> "$date${Words.time(shown.start.toLocalTime(), h24)} to ${Words.time(shown.end.toLocalTime(), h24)}" }
        val text = listOfNotNull(hours, if (!event.allDay && shown.start > now) "in ${Words.left(now, shown.start)}" else null, event.place.ifEmpty { null }).joinToString(", ")
        val snooze = Notification.Action.Builder(null, "In 10 min", send(SNOOZE, what)).build()
        val second = if (event.type == Type.Todo) Notification.Action.Builder(null, "Done", send(TICK, what)).build() else if (event.place.isNotEmpty()) Notification.Action.Builder(null, "Show the way", way(what, event.place)).build() else null
        val message = Notification.Builder(this, REMINDERS).setSmallIcon(R.drawable.notification).setColor(model.cal(event.cal)?.color ?: 0xFFB53E0C.toInt()).setContentTitle((event.sticker + " " + event.title).trim()).setContentText(text).setStyle(Notification.BigTextStyle().bigText(listOf(text, event.notes).filter { it.isNotBlank() }.joinToString("\n")))
            .setCategory(if (event.type == Type.Todo) Notification.CATEGORY_REMINDER else Notification.CATEGORY_EVENT).setContentIntent(open("told $what")).setDeleteIntent(send(SEEN, what)).setAutoCancel(true).setShowWhen(false)
            // On a locked phone the name of an event is nobody's business.
            .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(Notification.Builder(this, REMINDERS).setSmallIcon(R.drawable.notification).setContentTitle("Reminder").setContentText(if (event.allDay) hours else "$date${Words.time(shown.start.toLocalTime(), h24)}").build())
            .addAction(snooze).apply { if (second != null) addAction(second) }.build()
        messages.notify(what, 0, message)
    }
    private fun way(what: String, place: String) = PendingIntent.getActivity(this, 0, map(place).setIdentifierSafe(what), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun Intent.setIdentifierSafe(what: String) = apply { identifier = what }
    fun hide(what: String) = messages.cancel(what, 0)
    /** Reminders of events that are gone or done. */
    private fun clean() { for (old in messages.activeNotifications) { val (id, key) = split(old.tag ?: continue) ?: continue; val event = model.find(id); if (event == null || event.binned > 0 || key in event.done) hide(old.tag) } }
    fun split(what: String): Pair<Long, LocalDateTime>? = try { what.split(' ').let { (id, key) -> id.toLong() to LocalDateTime.parse(key) } } catch (_: RuntimeException) { null }

    // Contacts, only after the person has said yes

    val contacts get() = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    fun readContacts(done: () -> Unit = {}) {
        if (!contacts) { model.people = emptyList(); return done() }
        scope.launch { model.people = withContext(Dispatchers.IO) { People.read(this@CalApp) }; drawSoon(); done() }
    }

    // Servers

    private fun password(account: String) = kept.getString("account $account", null)?.let(safe::open)
    fun connect(address: String, user: String, password: String, done: (String?) -> Unit) = scope.launch {
        when (val found = withContext(Dispatchers.IO) { dav.find(address, user, password) }) {
            is Dav.Failed -> done(found.why)
            is Dav.Found -> {
                model.addServer(address, user, found)
                val account = model.state.accounts.first { it.home == found.home && it.user == user }.id
                kept.edit().putString("account $account", safe.close(password)).apply(); done(null); sync()
            }
            else -> done("This server gave no calendar.")
        }
    }
    fun forget(account: String) = kept.edit().remove("account $account").apply()
    fun subscribe(address: String, name: String, done: (String?) -> Unit) = scope.launch {
        val link = address.replace(Regex("^webcals?://", RegexOption.IGNORE_CASE), "https://")
        when (val page = withContext(Dispatchers.IO) { dav.web(link, "") }) {
            is Dav.Failed -> done(page.why)
            is Dav.Page -> {
                val zone = time().zone; val events = withContext(Dispatchers.Default) { Ics.read(page.text.orEmpty(), zone) }
                val own = Regex("(?m)^X-WR-CALNAME[^:\\r\\n]*:(.{1,60})").find(page.text.orEmpty())?.groupValues?.get(1)?.trim()?.replace("\\", "")
                model.webRead(model.addWeb(link, name.ifBlank { own ?: Uri.parse(link).host ?: "Web calendar" }), events, page.tag); done(null)
            }
            else -> done("There is no calendar at this address.")
        }
    }
    /** Asks every server and web calendar for news, and sends what changed here. */
    fun sync(): Job = scope.launch {
        if (model.syncing) return@launch
        model.syncing = true
        val trouble = HashMap<String, String>()
        try {
            for (account in model.state.accounts) {
                // What was sent comes back once with its new name at the server, so ask again if something is left.
                val password = password(account.id)
                val why = if (password == null) "Its password is gone. Take it off and add it again." else { val state = model.state; model.synced(withContext(Dispatchers.IO) { dav.sync(account, password, state, time().zone) }) }
                if (why != null) trouble[account.id] = why
            }
            for (cal in model.state.cals.filter { it.kind == Kind.Web }) when (val page = withContext(Dispatchers.IO) { dav.web(cal.url, cal.tag) }) {
                is Dav.Page -> page.text?.let { text -> val zone = time().zone; val events = withContext(Dispatchers.Default) { Ics.read(text, zone) }; if (model.cal(cal.id) != null) model.webRead(cal.id, events, page.tag) }
                is Dav.Failed -> trouble[cal.id] = page.why
                else -> Unit
            }
            synced = time().toInstant().toEpochMilli()
        } finally { model.trouble = trouble; model.syncing = false }
    }
    private var synced = 0L
    /** When someone looks at Calendar and the last news are old. */
    fun freshen() { if (time().toInstant().toEpochMilli() - synced > 10 * 60_000 && model.state.cals.any { it.kind == Kind.Server || it.kind == Kind.Web }) sync() }

    companion object {
        const val REMINDERS = "reminders"
        private const val ME = "org.yiuos.calendar."
        const val RING = ME + "RING"; const val DRAW = ME + "DRAW"; const val SNOOZE = ME + "SNOOZE"; const val TICK = ME + "TICK"; const val SEEN = ME + "SEEN"; const val PLACED = ME + "PLACED"
        fun map(place: String) = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(place)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

object People {
    /** Names and birthdays of the contacts. */
    fun read(context: Context): List<Contact> {
        val names = LinkedHashMap<Long, String>(); val days = HashMap<Long, Pair<MonthDay, Int?>>()
        try {
            context.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY), null, null, null)?.use { while (it.moveToNext()) it.getString(1)?.let { name -> names[it.getLong(0)] = name } }
            val event = ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY
            context.contentResolver.query(ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data.CONTACT_ID, ContactsContract.CommonDataKinds.Event.START_DATE), "${ContactsContract.Data.MIMETYPE} = ? AND ${ContactsContract.CommonDataKinds.Event.TYPE} = $event", arrayOf(ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE), null)
                ?.use { while (it.moveToNext()) day(it.getString(1).orEmpty())?.let { day -> days[it.getLong(0)] = day } }
        } catch (_: SecurityException) { return emptyList() }
        return names.map { (id, name) -> Contact(name, days[id]?.first, days[id]?.second) } + Told.people(context).filter { it.name.isNotEmpty() }.map { one -> val day = day(one.birthday); Contact(one.name, day?.first, day?.second) }
    }
    /** "1990-12-14", "19901214", or without a year "--12-14". */
    fun day(text: String): Pair<MonthDay, Int?>? {
        val (year, month, day) = (Regex("^(\\d{4}|-)-?(\\d{2})-?(\\d{2})(?:T.*)?$").find(text.trim()) ?: return null).destructured
        return try { MonthDay.of(month.toInt(), day.toInt()) to year.toIntOrNull()?.takeIf { it > 1604 } } catch (_: java.time.DateTimeException) { null }
    }
}

/** Wakes for reminders, after a restart, when someone sets the clock, and for the buttons in messages and widgets. */
class Wakes : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as CalApp; val model = app.model
        val what = intent.data?.schemeSpecificPart; val one = what?.let(app::split)
        when (intent.action) {
            CalApp.SNOOZE -> one?.let { (id, key) -> app.hide(what); model.snooze(id, key, 10) }
            CalApp.SEEN -> one?.let { (id, key) -> model.answered(id, key) }
            CalApp.TICK -> one?.let { (id, key) -> app.hide(what); model.answered(id, key); model.find(id)?.let { if (key !in it.done) model.tick(model.shown(it, key)) } }
            CalApp.PLACED -> what?.let { Widgets.choose(app, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0), it) }
            CalApp.DRAW -> app.plan()
            else -> app.ring()
        }
        // Android may stop the app after this, so everything is saved and drawn first.
        val pending = goAsync()
        app.scope.launch { try { model.flush(); Widgets.draw(app) } finally { pending?.finish() } }
    }
}

/** Reads the servers when there is internet. Android chooses the moment, which saves the battery. */
class SyncJob : JobService() {
    private var work: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as CalApp
        work = app.scope.launch { app.sync().join(); app.model.flush(); jobFinished(params, app.model.trouble.isNotEmpty() && params.jobId == SOON) }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { work?.cancel(); return true }
    companion object {
        private const val OFTEN = 1; private const val SOON = 2
        private fun job(context: Context, id: Int) = JobInfo.Builder(id, ComponentName(context, SyncJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
        fun often(context: Context, on: Boolean) {
            val jobs = context.getSystemService(JobScheduler::class.java); val there = jobs.getPendingJob(OFTEN) != null
            if (on && !there) jobs.schedule(job(context, OFTEN).setPeriodic(3_600_000).build()) else if (!on && there) jobs.cancel(OFTEN)
        }
        fun soon(context: Context) { val jobs = context.getSystemService(JobScheduler::class.java); if (jobs.getPendingJob(SOON) == null) jobs.schedule(job(context, SOON).setMinimumLatency(3_000).build()) }
    }
}

/** Tells the next event to other apps of YiuOS, and to nobody else. Home shows it. */
class NextDoor : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, fields: Array<out String>?, where: String?, with: Array<out String>?, order: String?): Cursor? {
        val app = context!!.applicationContext as CalApp
        if (app.packageManager.checkSignatures(Binder.getCallingUid(), android.os.Process.myUid()) != PackageManager.SIGNATURE_MATCH) throw SecurityException("Only for YiuOS")
        val out = MatrixCursor(arrayOf("title", "start", "allDay", "way"))
        runBlocking(if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) kotlin.coroutines.EmptyCoroutineContext else Dispatchers.Main) {
            val now = app.time().toLocalDateTime(); val today = now.toLocalDate(); val all = app.model.between(today, today.plusDays(1)).filter { !it.done && !it.late && it.event.answer != Answer.No }
            val next = all.firstOrNull { !it.event.allDay && it.start > now.minusMinutes(15) } ?: all.firstOrNull { it.event.allDay }
            if (next != null) out.addRow(arrayOf<Any>(next.event.title.ifBlank { "Event" }, next.start.atZone(app.time().zone).toInstant().toEpochMilli(), if (next.event.allDay) 1 else 0, if (next.event.id > 0) "event ${next.event.id} ${next.key}" else "day ${next.day}"))
        }
        out.setNotificationUri(app.contentResolver, LINK); return out
    }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, where: String?, with: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, with: Array<out String>?) = 0
    companion object { val LINK: Uri = Uri.parse("content://org.yiuos.calendar.next/next") }
}
