package org.yiuos.contacts

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.util.LruCache
import android.widget.Toast
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.yiuos.shared.AddressBook
import org.yiuos.shared.Door
import org.yiuos.shared.Doors
import org.yiuos.shared.Numbers
import org.yiuos.shared.Person
import org.yiuos.shared.Told
import java.io.File
import java.io.IOException
import java.time.ZonedDateTime
import java.util.Locale

/** Contacts as Android keeps them, and when you last talked. */
class AndroidPeople(context: Context, private val now: () -> Long, sims: () -> List<String>) : AddressBook(context, sims), Book {
    override fun talks(): List<Talk> {
        val calls = if (!may(Manifest.permission.READ_CALL_LOG)) emptyList() else ask(CallLog.Calls.CONTENT_URI.buildUpon().appendQueryParameter(CallLog.Calls.LIMIT_PARAM_KEY, "3000").build(), arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.TYPE, CallLog.Calls.DURATION), order = "${CallLog.Calls.DATE} DESC") { Talk(it.getString(0).orEmpty(), it.getLong(1), true, it.getInt(2) == CallLog.Calls.OUTGOING_TYPE, it.getLong(3)) }
        // Only who and when. The words of a message are not read.
        val messages = if (!may(Manifest.permission.READ_SMS)) emptyList() else ask(Uri.parse("content://sms"), arrayOf("address", "date", "type"), "date>? AND type IN (1,2)", listOf("${now() - 730 * DAY}"), "date DESC") { Talk(it.getString(0).orEmpty(), it.getLong(1), false, it.getInt(2) == 2) }
        return calls + messages
    }
    override fun picture(person: Person): ByteArray? = try { home.openInputStream(Uri.parse(person.photo))?.use { it.readBytes() } } catch (_: IOException) { null } catch (_: RuntimeException) { null }
}

class ContactsApp : Application() {
    val scope = MainScope()
    /** Tests set another time and other contacts. */
    var time: () -> ZonedDateTime = { ZonedDateTime.now() }
    var book: Book? = null
    val real by lazy { AndroidPeople(this, { time().toInstant().toEpochMilli() }) { lines() } }
    val model by lazy { ContactsModel(Shelf(filesDir), book ?: real, scope, Dispatchers.IO.limitedParallelism(1), { time() }, code()) { told() } }
    private val messages get() = getSystemService(NotificationManager::class.java)
    private var reading: Job? = null
    private var telling: Job? = null

    fun may(what: String) = checkSelfPermission(what) == PackageManager.PERMISSION_GRANTED
    val allowed get() = may(Manifest.permission.READ_CONTACTS) && may(Manifest.permission.WRITE_CONTACTS)
    val talks get() = may(Manifest.permission.READ_CALL_LOG)
    private fun code(): String { val phone = getSystemService(TelephonyManager::class.java); return Numbers.code(phone?.simCountryIso?.ifEmpty { null } ?: phone?.networkCountryIso?.ifEmpty { null } ?: Locale.getDefault().country) }
    /** One name for every SIM card. */
    fun lines(): List<String> = if (!may(Manifest.permission.READ_PHONE_STATE)) emptyList() else try { getSystemService(TelecomManager::class.java).callCapablePhoneAccounts.orEmpty().map { it.id } } catch (_: SecurityException) { emptyList() }

    override fun onCreate() {
        super.onCreate()
        messages.createNotificationChannel(NotificationChannel(DAYS, "Birthdays, name days and people to call", NotificationManager.IMPORTANCE_DEFAULT))
        val watch = object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) = freshen(400) }
        for (link in listOf(ContactsContract.Contacts.CONTENT_URI, CallLog.Calls.CONTENT_URI, Uri.parse("content://sms"))) try { contentResolver.registerContentObserver(link, true, watch) } catch (_: SecurityException) { }
        plan(); freshen()
    }
    /** Reads contacts and talks again, once for many changes. */
    fun freshen(after: Long = 0) { if (after > 0 && reading?.isActive == true) return; reading = scope.launch { delay(after); model.load().join(); tell(); told() } }
    /** Waits until contacts are read, but never keeps a caller waiting for long. */
    suspend fun ready() { withTimeoutOrNull(2500) { while (!model.ready) delay(40) } }
    /** Phone, Messages and Calendar look again. */
    private fun told() { if (telling?.isActive == true) return; telling = scope.launch { delay(200); model.flush(); Doors.changed(this@ContactsApp, Doors.CONTACTS) } }

    // The morning

    private fun plan() {
        val now = time(); val today = now.toLocalDate().atTime(9, 0).atZone(now.zone); val next = if (now < today) today else today.plusDays(1)
        getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), PendingIntent.getBroadcast(this, 0, Intent(this, Morning::class.java).setAction(MORNING), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }
    private fun tell() {
        if (time().hour < 9 || book == null && !allowed || !model.ready) return
        for (one in model.morning()) messages.notify(one.key, DAY_NOTICE, Notification.Builder(this, DAYS).setSmallIcon(R.drawable.notification).setColor(0xFFB53E0C.toInt()).setContentTitle(one.title).setContentText(one.text).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, ContactsActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromParts("yiucontacts", "person ${one.key}", null)), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            // A locked phone does not say who.
            .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(Notification.Builder(this, DAYS).setSmallIcon(R.drawable.notification).setContentTitle("Stay in touch").build()).build())
    }
    suspend fun morning() { plan(); model.load().join(); tell(); model.flush() }

    // Android

    fun start(intent: Intent, sorry: String? = "No app on this phone can do this"): Boolean = try { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: ActivityNotFoundException) { sorry?.let(::say); false } catch (_: SecurityException) { sorry?.let(::say); false }
    fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    private val pictures = LruCache<String, ImageBitmap>(80)
    suspend fun picture(link: String): ImageBitmap? = pictures[link] ?: withContext(Dispatchers.IO) { decode(link, 720)?.asImageBitmap() }?.also { pictures.put(link, it) }
    /** A picture no larger than [side]. */
    fun decode(link: String, side: Int): Bitmap? = try {
        val own = link.startsWith("content://${Doors.CONTACTS}/"); val file = if (own) model.pictureFile(Uri.parse(link).lastPathSegment.orEmpty()) ?: return null else null
        ImageDecoder.decodeBitmap(if (file != null) ImageDecoder.createSource(file) else ImageDecoder.createSource(contentResolver, Uri.parse(link))) { decoder, info, _ -> decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; val most = maxOf(info.size.width, info.size.height); if (most > side) decoder.setTargetSize((info.size.width.toLong() * side / most).toInt().coerceAtLeast(1), (info.size.height.toLong() * side / most).toInt().coerceAtLeast(1)) }
    } catch (_: IOException) { null } catch (_: RuntimeException) { null }

    /** Apps that may read contacts now. Parts of Android that nobody can open are left out. */
    fun readers(): List<Reader> {
        @Suppress("DEPRECATION") val all = packageManager.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        return all.filter { one -> one.packageName != packageName && one.requestedPermissions.orEmpty().withIndex().any { (at, name) -> name == Manifest.permission.READ_CONTACTS && (one.requestedPermissionsFlags?.getOrNull(at) ?: 0) and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 } }
            .mapNotNull { one -> val app = one.applicationInfo ?: return@mapNotNull null; if (app.flags and ApplicationInfo.FLAG_SYSTEM != 0 && packageManager.getLaunchIntentForPackage(one.packageName) == null) null else Reader("${packageManager.getApplicationLabel(app)}", one.packageName, one.packageName.startsWith("org.yiuos.") && Doors.friend(this, app.uid)) }.sortedBy { it.name.lowercase() }
    }

    companion object { const val DAYS = "days"; const val MORNING = "org.yiuos.contacts.MORNING"; const val DAY_NOTICE = 1 }
}
const val DAY = 86_400_000L

class Morning : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { val app = context.applicationContext as ContactsApp; val wait = goAsync(); app.scope.launch { try { app.morning() } finally { wait?.finish() } } }
}

/** What Contacts tells the other apps of YiuOS. */
class ContactsDoor : Door() {
    private val app get() = context!!.applicationContext as ContactsApp
    override fun tell(question: String): List<String> = when (question) {
        "people" -> app.model.state.own.map(Told::write)
        "loud" -> { runBlocking { app.ready() }; app.model.loud().toList() }
        "front" -> { runBlocking { app.ready() }; app.model.front() }
        else -> emptyList()
    }
    override fun file(name: String): File? = app.model.pictureFile(name)
}
