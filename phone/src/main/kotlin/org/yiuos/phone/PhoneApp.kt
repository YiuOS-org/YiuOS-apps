package org.yiuos.phone

import org.yiuos.shared.Doors
import org.yiuos.shared.Told
import android.content.ComponentName
import org.yiuos.shared.Numbers
import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.text.format.DateFormat
import android.util.LruCache
import android.widget.Toast
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.ZonedDateTime
import java.util.Locale

class PhoneApp : Application() {
    val scope = MainScope()
    /** Tests set another time and other contacts. */
    var time: () -> ZonedDateTime = { ZonedDateTime.now() }
    val real by lazy { AndroidBook(this) { lines() } }
    var book: Book? = null
    val kept by lazy { getSharedPreferences("kept", MODE_PRIVATE) }
    val model by lazy { PhoneModel(Shelf(filesDir), book ?: real, scope, Dispatchers.IO.limitedParallelism(1), { time() }, code()) { changed() } }
    val talks by lazy { Talks(this) }
    val h24 get() = DateFormat.is24HourFormat(this)
    private val messages get() = getSystemService(NotificationManager::class.java)
    private val telecom get() = getSystemService(TelecomManager::class.java)
    private var ready = false
    private var reading: Job? = null

    fun may(what: String) = checkSelfPermission(what) == PackageManager.PERMISSION_GRANTED
    val main get() = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_DIALER)
    val allowed get() = may(Manifest.permission.READ_CONTACTS) && may(Manifest.permission.READ_CALL_LOG)
    /** Phone is a part of YiuOS, not an app that was installed later. */
    val system get() = may("android.permission.CAPTURE_AUDIO_OUTPUT") && may(Manifest.permission.RECORD_AUDIO)
    private fun code(): String { val phone = getSystemService(TelephonyManager::class.java); return Numbers.code(phone?.simCountryIso?.ifEmpty { null } ?: phone?.networkCountryIso?.ifEmpty { null } ?: Locale.getDefault().country) }

    override fun onCreate() {
        super.onCreate()
        fun channel(id: String, name: String, much: Int, silent: Boolean = false) = messages.createNotificationChannel(NotificationChannel(id, name, much).apply { if (silent) { setSound(null, null); enableVibration(false) }; lockscreenVisibility = Notification.VISIBILITY_PUBLIC })
        // Android itself rings, so the message of a call makes no sound of its own.
        channel(RINGS, "Someone calls", NotificationManager.IMPORTANCE_HIGH, true); channel(NOW, "During a call", NotificationManager.IMPORTANCE_LOW); channel(MISSED, "Missed calls", NotificationManager.IMPORTANCE_DEFAULT); channel(REMIND, "Reminders to call", NotificationManager.IMPORTANCE_HIGH); channel(HELP, "Emergency card", NotificationManager.IMPORTANCE_LOW)
        model; ready = true; changed(); doors()
        val watch = object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) = freshen(400) }
        try { contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, watch); contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, watch) } catch (_: SecurityException) { }
        Doors.watch(this, Doors.CONTACTS, watch); freshen()
    }
    /** Reads contacts and calls again, once for many changes. */
    var contactsHere: () -> Boolean = { Doors.here(this, Doors.CONTACTS) }
    /** The app Contacts opens people, cards and new contacts. Without it, Phone does. */
    fun doors() {
        val door = ComponentName(this, "org.yiuos.phone.PeopleDoor"); val now = packageManager.getComponentEnabledSetting(door); val off = contactsHere(); val disabled = now == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        if (off != disabled) packageManager.setComponentEnabledSetting(door, if (off) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
    }
    fun freshen(after: Long = 0) { if (after > 0 && reading?.isActive == true) return; reading = scope.launch { delay(after); model.load().join(); share() } }
    /** Waits until contacts are read, but never keeps a caller waiting for long. */
    suspend fun ready() { withTimeoutOrNull(2500) { while (!model.ready) delay(40) } }

    suspend fun verdict(number: String): Verdict { val known = number.isNotEmpty() && withContext(Dispatchers.IO) { model.who(number) != null || (book == null && (real.knows(number) || Told.people(this@PhoneApp).any { one -> one.numbers.any { Numbers.same(it.text, number, model.code) } })) }; return Guard.decide(number, known, model.state.rules, model.sellers, model.code) }

    private fun changed() { if (!ready) return; plan(); tellHelp(); if (system) powerButton(); scope.launch { share() } }
    private fun powerButton() { try { val want = if (model.state.options.power) 2 else 1; if (Settings.Secure.getInt(contentResolver, "incall_power_button_behavior", 1) != want) Settings.Secure.putInt(contentResolver, "incall_power_button_behavior", want) } catch (_: SecurityException) { } }

    /** Keeps the list of blocked numbers the same as the one of the whole phone, which Messages uses too. */
    private suspend fun share() {
        if (!main || book != null) return
        val mine = model.state.rules.list.filter { !it.endsWith("*") }.toSet(); val before = kept.getStringSet("blocked", emptySet()).orEmpty()
        val phone = withContext(Dispatchers.IO) { real.blocked() } ?: return
        val (list, on, off) = Shared.merge(mine, phone, before)
        withContext(Dispatchers.IO) { on.forEach { real.block(it, true) }; off.forEach { real.block(it, false) } }
        kept.edit().putStringSet("blocked", list).apply()
        if (list != mine) model.rules { copy(list = this.list.filter { it.endsWith("*") || it in list } + (list - mine)) }
    }

    // SIM cards

    private fun accounts(): List<PhoneAccountHandle> = try {
        val all = telecom.callCapablePhoneAccounts.orEmpty(); val phone = getSystemService(TelephonyManager::class.java)
        if (Build.VERSION.SDK_INT >= 30 && all.size > 1) all.sortedBy { SubscriptionManager.getSlotIndex(phone.getSubscriptionId(it)).let { slot -> if (slot < 0) 9 else slot } } else all
    } catch (_: SecurityException) { emptyList() }
    fun lines() = accounts().map { it.id }
    fun account(sim: Int) = accounts().getOrNull(sim - 1)

    // Calling

    fun urgent(number: String): Boolean = try { getSystemService(TelephonyManager::class.java).isEmergencyNumber(number) } catch (_: RuntimeException) { false } || number in listOf("112", "911")
    fun call(number: String, sim: Int) {
        val text = Numbers.clean(number); if (text.isEmpty()) return
        when {
            // Secret codes are no calls.
            text == "*#06#" -> { if (!start(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))) say("Open Settings, About phone"); return }
            main && text.startsWith("*#*#") && text.endsWith("#*#*") && text.length > 8 -> { try { getSystemService(TelephonyManager::class.java).sendDialerSpecialCode(text.drop(4).dropLast(4)) } catch (_: RuntimeException) { say("This code does nothing here") }; return }
        }
        place(Uri.fromParts("tel", text, null), sim, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", text, null)))
    }
    fun voicemail() = place(Uri.fromParts("voicemail", "", null), model.state.options.sim, null)
    private fun place(link: Uri, sim: Int, instead: Intent?) {
        if (!may(Manifest.permission.CALL_PHONE)) { if (instead != null) start(instead.setPackage(telecom.defaultDialerPackage?.takeIf { it != packageName })) else say("Make this your phone app first"); return }
        try { telecom.placeCall(link, Bundle().apply { account(sim)?.let { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it) } }) } catch (_: SecurityException) { say("Android did not allow this call") }
    }
    fun write(number: String, text: String) { start(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).putExtra("sms_body", text)) }
    fun start(intent: Intent, sorry: String? = "No app on this phone can do this"): Boolean = try { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: ActivityNotFoundException) { sorry?.let(::say); false } catch (_: SecurityException) { sorry?.let(::say); false }
    fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    /** The ringtone will not be heard. */
    fun isQuiet() = getSystemService(android.media.AudioManager::class.java).let { it.ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL || it.getStreamVolume(android.media.AudioManager.STREAM_RING) == 0 } || messages.currentInterruptionFilter.let { it == NotificationManager.INTERRUPTION_FILTER_PRIORITY || it == NotificationManager.INTERRUPTION_FILTER_ALARMS }

    private val pictures = LruCache<String, ImageBitmap>(80)
    suspend fun picture(link: String): ImageBitmap? = pictures[link] ?: withContext(Dispatchers.IO) { decode(Uri.parse(link), 720)?.asImageBitmap() }?.also { pictures.put(link, it) }
    /** A picture no larger than [side]. */
    fun decode(link: Uri, side: Int): Bitmap? = try { ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, link)) { decoder, info, _ -> decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; val most = maxOf(info.size.width, info.size.height); if (most > side) decoder.setTargetSize((info.size.width.toLong() * side / most).toInt().coerceAtLeast(1), (info.size.height.toLong() * side / most).toInt().coerceAtLeast(1)) } } catch (_: IOException) { null } catch (_: RuntimeException) { null }

    // Messages

    private fun quick(code: Int, intent: Intent, change: Boolean = false) = PendingIntent.getActivity(this, code, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun open(what: String): PendingIntent = quick(0, Intent(this, PhoneActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromParts("yiuphone", what, null)))
    fun send(action: String, what: String = ""): PendingIntent = PendingIntent.getBroadcast(this, 0, Intent(this, Wakes::class.java).setAction(action).setData(Uri.fromParts("yiuphone", what, null)), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun button(name: String, tap: PendingIntent) = Notification.Action.Builder(null, name, tap).build()
    private fun words(channel: String, title: String, text: String) = Notification.Builder(this, channel).setSmallIcon(R.drawable.notification).setColor(0xFFB53E0C.toInt()).setContentTitle(title).setContentText(text)

    /** The person looks at the call already. */ var watching = false
        set(on) { field = on; tellCalls() }
    /** The call screen is on its way, so no message comes first. */ var coming = false; private set
    private val hushed = HashSet<String>(); private var late: kotlinx.coroutines.Job? = null
    /** This call may ring only in silence. */
    fun hush(number: String) { hushed += number }
    /** Puts the call screen over whatever is open, also over the lock. If Android refuses, the message still comes. */
    fun cover(number: String) {
        val open = getSystemService(android.os.PowerManager::class.java).isInteractive && !getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
        if (!covers(hushed.remove(number), messages.currentInterruptionFilter.let { it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN }, open)) return
        coming = true; try { talks.show() } catch (_: RuntimeException) { coming = false; return }
        late?.cancel(); late = scope.launch { kotlinx.coroutines.delay(1500); coming = false; tellCalls() }
    }
    /** One message for all calls that are on now. */
    fun tellCalls() {
        val live = talks.calls.filter { it.talk != Talk.Over }; val rings = live.find { it.talk == Talk.Rings }; val one = rings ?: live.find { it.talk == Talk.Live || it.talk == Talk.Dials } ?: live.firstOrNull()
        if (one == null) { messages.cancel(CALL); return }
        val name = if (one.group > 0) "Group call" else model.name(one.number); val screen = quick(1, Intent(this, CallActivity::class.java))
        val message = words(if (rings != null && !watching && !coming) RINGS else NOW, name, when (one.talk) { Talk.Rings -> "is calling"; Talk.Dials -> "Calling"; Talk.Held -> "On hold"; else -> "Now talking" }).setCategory(Notification.CATEGORY_CALL).setOngoing(true).setContentIntent(screen).setVisibility(Notification.VISIBILITY_PUBLIC)
        if (rings != null) message.apply { if (!watching && !coming) setFullScreenIntent(screen, true) }.setShowWhen(false).addAction(button("Decline", send(DECLINE, one.id))).addAction(button("Answer", send(ANSWER, one.id)))
        else { if (one.talk == Talk.Live && one.since > 0) message.setUsesChronometer(true).setShowWhen(true).setWhen(one.since) else message.setShowWhen(false); message.addAction(button("End", send(END, one.id))); if (one.talk == Talk.Live) message.addAction(button(if (talks.muted) "Unmute" else "Mute", send(MUTE))) }
        messages.notify(CALL, message.build())
    }
    /** Android asks the phone app to tell about missed calls. */
    fun tellMissed(count: Int, number: String) {
        if (count <= 0) { messages.cancel(MISS); return }
        val name = model.name(number); val message = if (count == 1) words(MISSED, name, "Missed call") else words(MISSED, "$count missed calls", "The last one from $name")
        message.setCategory(if (Build.VERSION.SDK_INT >= 31) Notification.CATEGORY_MISSED_CALL else Notification.CATEGORY_CALL).setContentIntent(open("Recents")).setDeleteIntent(send(SEEN)).setAutoCancel(true)
            // A locked phone does not say who called.
            .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(words(MISSED, if (count == 1) "Missed call" else "$count missed calls", "").build())
        if (number.isNotEmpty() && count == 1) message.addAction(button("Call back", send(BACK, number))).addAction(button("Message", quick(2, Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))))).addAction(button("In an hour", send(HOUR, number)))
        messages.notify(MISS, message.build())
    }
    fun seen() { messages.cancel(MISS); try { if (main) telecom.cancelMissedCallsNotification() } catch (_: SecurityException) { } }

    /** The emergency card is a quiet message that opens without unlocking. */
    private fun tellHelp() {
        if (!model.state.card.shown) { messages.cancel(AID); return }
        messages.notify(AID, words(HELP, "Emergency card", "Tap if this person needs help").setOngoing(true).setShowWhen(false).setVisibility(Notification.VISIBILITY_PUBLIC).setContentIntent(quick(3, Intent(this, HelpActivity::class.java))).build())
    }

    // Reminders

    private fun plan() {
        val alarms = getSystemService(AlarmManager::class.java); val next = model.state.reminders.minOfOrNull { it.at }; val tap = send(DUE)
        if (next == null) alarms.cancel(tap) else if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, tap) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, tap)
    }
    suspend fun remind() {
        ready()
        for (one in model.due()) messages.notify(one.number, REMINDER, words(REMIND, "Call ${model.name(one.number)}", "You wanted to call now").setCategory(Notification.CATEGORY_REMINDER).setContentIntent(open("number ${one.number}")).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(words(REMIND, "Reminder to call", "").build()).addAction(button("Call", send(BACK, one.number))).addAction(button("In an hour", send(HOUR, one.number))).build())
        plan()
    }
    fun later(number: String) { messages.cancel(MISS); messages.cancel(number, REMINDER); model.remind(number, time().plusHours(1).toInstant().toEpochMilli()) }
    fun back(number: String) { seen(); messages.cancel(number, REMINDER); val sim = model.sim(number); if (lines().size > 1 && sim == 0 || !may(Manifest.permission.CALL_PHONE)) start(Intent(this, PhoneActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromParts("yiuphone", "number $number", null))) else call(number, sim) }

    companion object {
        const val RINGS = "rings"; const val NOW = "now"; const val MISSED = "missed"; const val REMIND = "remind"; const val HELP = "help"
        const val CALL = 1; const val MISS = 2; const val AID = 3; const val REMINDER = 4
        const val ANSWER = "answer"; const val DECLINE = "decline"; const val END = "end"; const val MUTE = "mute"; const val DUE = "due"; const val HOUR = "hour"; const val BACK = "back"; const val SEEN = "seen"
    }
}

/** Two lists of blocked numbers, and what both had last time. */
object Shared {
    /** Gives the list for both, then what the phone must add and what it must take away. */
    fun merge(mine: Set<String>, phone: Set<String>, before: Set<String>): Triple<Set<String>, Set<String>, Set<String>> { val list = mine - (before - phone) + (phone - before); return Triple(list, list - phone, phone - list) }
}

/** Buttons in messages, the time of a reminder, and a restart. */
class Wakes : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as PhoneApp; val what = intent.data?.schemeSpecificPart.orEmpty()
        when (intent.action) {
            PhoneApp.ANSWER -> { app.talks.answer(what); app.talks.show() }; PhoneApp.DECLINE -> app.talks.decline(what); PhoneApp.END -> app.talks.end(what); PhoneApp.MUTE -> app.talks.mute(!app.talks.muted)
            PhoneApp.HOUR -> app.later(what); PhoneApp.BACK -> app.back(what); PhoneApp.SEEN -> app.seen()
            PhoneApp.DUE -> { val wait = goAsync(); app.scope.launch { app.remind(); wait?.finish() } }
        }
    }
}
/** Only Android may send this. */
class MissedCalls : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION) return
        val app = context.applicationContext as PhoneApp; val wait = goAsync()
        app.scope.launch { app.ready(); app.tellMissed(intent.getIntExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 0), intent.getStringExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER).orEmpty()); wait?.finish() }
    }
}

/** Does a new call take the whole screen? With "Do not disturb" on a sleeping phone, Android decides. */
fun covers(hushed: Boolean, disturb: Boolean, open: Boolean) = !hushed && (!disturb || open)
