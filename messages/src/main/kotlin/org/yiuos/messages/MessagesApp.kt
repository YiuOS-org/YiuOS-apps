package org.yiuos.messages

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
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
import org.yiuos.shared.Faces
import org.yiuos.shared.Numbers
import java.io.IOException
import java.time.ZonedDateTime
import java.util.Locale

class MessagesApp : Application() {
    val scope = MainScope()
    val disk = Dispatchers.IO.limitedParallelism(1)
    /** Tests set another time, and paper instead of a phone company. */
    var time: () -> ZonedDateTime = { ZonedDateTime.now() }
    var post: Post? = null
    var sender: Sender? = null
    val tower: Tower by lazy { Tower(this, real) }
    val real: AndroidPost by lazy { AndroidPost(this) { tower.slot(it) } }
    val kept by lazy { getSharedPreferences("kept", MODE_PRIVATE) }
    val model by lazy { MessagesModel(Shelf(filesDir), post ?: real, sender ?: tower, scope, disk, { time() }, code()) { changed() } }
    val h24 get() = DateFormat.is24HourFormat(this)
    private val notes get() = getSystemService(NotificationManager::class.java)
    private var ready = false
    private var reading: Job? = null

    fun may(what: String) = checkSelfPermission(what) == PackageManager.PERMISSION_GRANTED
    val main get() = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_SMS)
    private fun code(): String { val phone = getSystemService(TelephonyManager::class.java); return Numbers.code(phone?.simCountryIso?.ifEmpty { null } ?: phone?.networkCountryIso?.ifEmpty { null } ?: Locale.getDefault().country) }

    override fun onCreate() {
        super.onCreate()
        fun channel(id: String, name: String, much: Int) = notes.createNotificationChannel(NotificationChannel(id, name, much).apply { lockscreenVisibility = Notification.VISIBILITY_PUBLIC; if (Build.VERSION.SDK_INT >= 30) setAllowBubbles(true) })
        channel(NEW, "New messages", NotificationManager.IMPORTANCE_HIGH); channel(QUIET, "Conversations without sound", NotificationManager.IMPORTANCE_LOW); channel(REMIND, "Reminders", NotificationManager.IMPORTANCE_HIGH); channel(TROUBLE, "Messages that were not sent", NotificationManager.IMPORTANCE_DEFAULT)
        hid = model.state.hidden; ready = true; plan(); watch()
        scope.launch { if (main && post == null) withContext(disk) { real.stuck(System.currentTimeMillis() - 10 * 60_000) }; model.load().join(); model.sweep() }
    }
    private var watching = false
    private fun watch() {
        val eye = object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) = freshen(300) }
        try { if (!watching) { contentResolver.registerContentObserver(Uri.parse("content://mms-sms/"), true, eye); contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, eye); watching = true } } catch (_: SecurityException) { }
    }
    /** Reads everything again, once for many changes. */
    fun freshen(after: Long = 0) { watch(); if (after > 0 && reading?.isActive == true) return; reading = scope.launch { delay(after); model.load() } }
    suspend fun ready() { withTimeoutOrNull(4000) { while (!model.ready) delay(40) } }
    private fun changed() { if (!ready) return; plan(); clean() }

    fun start(intent: Intent, sorry: String? = "No app on this phone can do this"): Boolean = try { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: ActivityNotFoundException) { sorry?.let(::say); false } catch (_: SecurityException) { sorry?.let(::say); false }
    fun say(text: String) { scope.launch { Toast.makeText(this@MessagesApp, text, Toast.LENGTH_LONG).show() } }
    fun copy(text: String) { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text).apply { if (Codes.find(text) != null || text.all(Char::isLetterOrDigit)) description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) } }); if (Build.VERSION.SDK_INT < 33) say("Copied") }

    private val pictures = object : LruCache<String, ImageBitmap>(24_000_000) { override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 }
    suspend fun picture(link: String, side: Int): ImageBitmap? = pictures["$side $link"] ?: withContext(Dispatchers.IO) { decode(Uri.parse(link), side)?.asImageBitmap() }?.also { pictures.put("$side $link", it) }
    /** A picture no larger than [side]. */
    fun decode(link: Uri, side: Int): Bitmap? = try { ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, link)) { decoder, info, _ -> decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; val most = maxOf(info.size.width, info.size.height); if (most > side) decoder.setTargetSize((info.size.width.toLong() * side / most).toInt().coerceAtLeast(1), (info.size.height.toLong() * side / most).toInt().coerceAtLeast(1)) } } catch (_: IOException) { null } catch (_: RuntimeException) { null }

    // Notifications

    /** The person looks at the app. */ var front = false
    private fun looksAt(thread: Long) = front && model.open == thread
    private fun words(channel: String, title: String, text: String) = Notification.Builder(this, channel).setSmallIcon(R.drawable.notification).setColor(0xFFB53E0C.toInt()).setContentTitle(title).setContentText(text)
    private fun page(what: String) = Intent(this, MessagesActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromParts("yiumsg", what, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    private fun open(what: String): PendingIntent = PendingIntent.getActivity(this, 0, page(what), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun news(action: String, what: String = "", change: Boolean = false): PendingIntent = PendingIntent.getBroadcast(this, 0, Intent(this, News::class.java).setAction(action).setData(Uri.fromParts("yiumsg", what, null)), PendingIntent.FLAG_UPDATE_CURRENT or if (!change) PendingIntent.FLAG_IMMUTABLE else if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
    private fun button(name: String, tap: PendingIntent) = Notification.Action.Builder(null, name, tap).build()

    /** Tells about the new messages of a conversation. */
    suspend fun tell(thread: Long) {
        ready(); val options = model.state.options; val talk = model.talk(thread) ?: return
        if (looksAt(thread)) { model.read(thread); return }
        if (talk.unread == 0 || !talk.group && model.isBlocked(talk.numbers.firstOrNull().orEmpty())) return
        val quiet = model.muted(thread); val channel = if (quiet) QUIET else NEW; val tap = open("chat $thread")
        if (thread in model.state.hidden) { notes.notify("$thread", MESSAGE, words(channel, "New message", "").setContentIntent(tap).setAutoCancel(true).setCategory(Notification.CATEGORY_MESSAGE).build()); return }
        val new = model.latest(thread, talk.unread.coerceIn(1, 8)).ifEmpty { return }; val last = new.last(); val name = model.name(talk); val trap = model.trap(last); val one = talk.numbers.singleOrNull(); val people = withContext(Dispatchers.IO) { new.map { it.number }.distinct().associateWith(::person) }
        val style = Notification.MessagingStyle(Person.Builder().setName("Me").build()).also { if (talk.group) it.setGroupConversation(true).setConversationTitle(name) }; for (message in new) style.addMessage(Hearts.read(message.text)?.let { (heart, to) -> "$heart to “$to”" } ?: message.words, message.at, people[message.number])
        val warning = "Be careful with this link. ${last.words}"
        // Android would like to add a button that opens the link, also when it is a trap.
        val note = words(channel, name, if (trap != null) warning else last.words).setStyle(if (trap != null) Notification.BigTextStyle().bigText(warning) else style).setAllowSystemGeneratedContextualActions(false).setCategory(Notification.CATEGORY_MESSAGE).setContentIntent(tap).setAutoCancel(true).setWhen(last.at).setShowWhen(true)
        when (options.lock) { "All" -> note.setVisibility(Notification.VISIBILITY_PUBLIC); "Name" -> note.setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(words(channel, name, "New message").build()); else -> note.setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(words(channel, "New message", "").build()) }
        val code = if (options.copy) Codes.find(last.text) else null
        if (code != null) note.addAction(button("Copy $code", news(COPY, "$thread $code")))
        else if (trap == null && (one == null || !model.company(one))) note.addAction(Notification.Action.Builder(null, "Answer", news(ANSWER, "$thread", true)).addRemoteInput(RemoteInput.Builder(WORDS).setLabel("Answer").setChoices(options.quick.toTypedArray()).build()).setAllowGeneratedReplies(false).setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).build())
        note.addAction(button("Mark read", news(READ, "$thread")))
        if (Build.VERSION.SDK_INT >= 30 && model.look(thread).bubble && trap == null) bubble(note, thread, name, people[last.number])
        notes.notify("$thread", MESSAGE, note.build())
        if (options.nag && !quiet) getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, model.time + 10 * 60_000, news(NAG, "$thread"))
    }
    private fun person(number: String): Person { val name = model.name(number); val friend = model.who(number); val picture = friend?.photo?.takeIf { it.isNotEmpty() }?.let { decode(Uri.parse(it), 200) }; return Person.Builder().setName(name).setKey(number).setIcon(if (Build.VERSION.SDK_INT >= 30) Icon.createWithAdaptiveBitmap(face(name, picture)) else Icon.createWithBitmap(round(face(name, picture)))).also { if (friend != null) it.setImportant(true) }.build() }
    private fun nobody(name: String) = name.none(Char::isLetter)
    /** Android 10 does not cut pictures round by itself. The outer edge of the picture is only there for being cut. */
    private fun round(from: Bitmap): Bitmap = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888).also { out -> Canvas(out).apply { translate(-36f, -36f); drawCircle(108f, 108f, 72f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = android.graphics.BitmapShader(from, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP) }) } }
    private fun face(name: String, picture: Bitmap?): Bitmap {
        val out = Bitmap.createBitmap(216, 216, Bitmap.Config.ARGB_8888); val canvas = Canvas(out); canvas.drawColor(if (nobody(name)) 0xFF6C707C.toInt() else Faces.color(name)); val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (picture != null) { val side = minOf(picture.width, picture.height); canvas.drawBitmap(picture, Rect((picture.width - side) / 2, (picture.height - side) / 2, (picture.width + side) / 2, (picture.height + side) / 2), Rect(0, 0, 216, 216), paint) }
        else { paint.color = android.graphics.Color.WHITE; paint.textSize = 75f; paint.textAlign = Paint.Align.CENTER; paint.typeface = resources.getFont(org.yiuos.shared.R.font.figtree); canvas.drawText(if (nobody(name)) "?" else Faces.letter(name), 108f, 108 - (paint.ascent() + paint.descent()) / 2, paint) }
        return out
    }
    @androidx.annotation.RequiresApi(30) private fun bubble(note: Notification.Builder, thread: Long, name: String, person: Person?) {
        val icon = person?.icon ?: Icon.createWithAdaptiveBitmap(face(name, null)); val id = "chat $thread"
        try { getSystemService(ShortcutManager::class.java).pushDynamicShortcut(ShortcutInfo.Builder(this, id).setShortLabel(name.take(30)).setIcon(icon).setLongLived(true).setIntent(page(id)).also { if (person != null) it.setPerson(person) }.build()) } catch (_: RuntimeException) { return }
        val inside = PendingIntent.getActivity(this, 0, Intent(this, BubbleActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromParts("yiumsg", id, null)), PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        note.setShortcutId(id).setBubbleMetadata(Notification.BubbleMetadata.Builder(inside, icon).setDesiredHeight(600).build())
    }
    private var hid = emptySet<Long>()
    /** Takes away what was read somewhere else. */
    private fun clean() {
        val hidden = model.state.hidden - hid; hid = model.state.hidden
        // What was told before a conversation was hidden still has the name in it.
        for (note in notes.activeNotifications) { val thread = note.tag?.toLongOrNull() ?: continue; if (thread in hidden || note.id != MESSAGE && looksAt(thread)) notes.cancel(note.tag, note.id) }
        if (!model.ready) return
        for (note in notes.activeNotifications) if (note.id == MESSAGE) { val talk = note.tag?.toLongOrNull()?.let(model::talk); if (talk == null || talk.unread == 0) notes.cancel(note.tag, MESSAGE) }
    }
    /** A message was not sent. */
    fun tellTrouble(thread: Long, why: String) { scope.launch {
        if (looksAt(thread)) { say("Not sent. $why"); return@launch }; ready(); val talk = model.talk(thread); val secret = thread in model.state.hidden || model.state.options.lock != "All"
        notes.notify("$thread", FAILED, words(TROUBLE, if (secret || talk == null) "Message not sent" else "Not sent to ${model.name(talk)}", why).setContentIntent(open("chat $thread")).setAutoCancel(true).setCategory(Notification.CATEGORY_ERROR).build())
    } }
    fun seen(thread: Long) { notes.cancel("$thread", FAILED); notes.cancel("$thread", REMINDER) }

    // What comes

    suspend fun textCame(number: String, text: String, sentAt: Long, sub: Int) {
        ready(); val at = time().toInstant().toEpochMilli()
        val key = withContext(disk) { real.addText(real.thread(listOf(number)), number, text, at, false, 1, false, sub, sentAt) }
        // A message must never be lost without a word.
        if (key == null) { notes.notify(number, LOST, words(NEW, model.name(number), text).setStyle(Notification.BigTextStyle().bigText(text)).setSubText("Android could not keep this message").build()); return }
        model.load().join(); withContext(disk) { real.one(key) }?.let { tell(it.thread) }; model.sweep()
    }
    suspend fun pictureCame(bytes: ByteArray, sub: Int) {
        ready(); val message = withContext(disk) { tower.came(bytes, sub) } ?: return; if (model.isBlocked(message.number)) return
        if (model.state.options.roam || !tower.abroad(sub)) withContext(disk) { tower.fetch(message) } else { model.load().join(); tell(message.thread) }
    }
    suspend fun pictureFetched(key: String, code: Int, transaction: String, sub: Int) { ready(); val message = withContext(disk) { tower.fetched(key, code, transaction, sub) ?: real.one(key) }; model.load().join(); if (message != null) tell(message.thread) }
    suspend fun answer(thread: Long, text: String) { ready(); val talk = model.talk(thread) ?: return; model.send(talk.numbers, text, sim = talk.last.sim).join(); model.read(thread); notes.cancel("$thread", MESSAGE) }

    // Later

    private fun plan() {
        val alarms = getSystemService(AlarmManager::class.java); val next = (model.state.later.map { it.at } + model.state.reminders.map { it.at }).minOrNull(); val tap = news(DUE)
        if (next == null) alarms.cancel(tap) else if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, tap) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, tap)
    }
    suspend fun due() {
        ready()
        for ((one, right) in model.due()) if (right && (main || sender != null)) model.send(one.numbers, one.text, sim = one.sim).join() else { val thread = model.thread(one.numbers); model.draft(thread, one.text); tellTrouble(thread, if (right) "Messages is not your app for messages" else "The phone was off at the time. The words are still there") }
        for (one in model.remindNow()) {
            val secret = one.thread in model.state.hidden; val name = if (secret) "Look at a message" else model.name(one.thread, one.number)
            notes.notify("${one.thread}", REMINDER, words(REMIND, name, if (secret) "" else one.text).setSubText("Reminder").setContentIntent(open("chat ${one.thread}")).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER).setVisibility(if (model.state.options.lock == "All") Notification.VISIBILITY_PUBLIC else Notification.VISIBILITY_PRIVATE).setPublicVersion(words(REMIND, "Reminder", "").build()).build())
        }
        plan()
    }

    companion object {
        const val NEW = "new"; const val QUIET = "quiet"; const val REMIND = "remind"; const val TROUBLE = "trouble"
        const val MESSAGE = 1; const val FAILED = 2; const val REMINDER = 3; const val LOST = 4
        const val COPY = "copy"; const val ANSWER = "answer"; const val READ = "read"; const val NAG = "nag"; const val DUE = "due"; const val WORDS = "words"
    }
}
