package org.yiuos.messages

import android.app.Activity
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.app.role.RoleManager
import android.content.ClipboardManager
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.Telephony
import android.telephony.SmsManager
import kotlinx.coroutines.launch
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.ZonedDateTime

/** A small copy of the store for messages that Android has. */
class Drawer : ContentProvider() {
    companion object { var db: SQLiteDatabase? = null; val threads = LinkedHashMap<Set<String>, Long>(); fun clear() { db?.close(); db = null; threads.clear() } }
    private val it get() = db ?: SQLiteDatabase.create(null).also { new ->
        new.execSQL("CREATE TABLE sms(_id INTEGER PRIMARY KEY, thread_id INTEGER, address TEXT, body TEXT, date INTEGER, date_sent INTEGER, type INTEGER, read INTEGER DEFAULT 0, seen INTEGER, status INTEGER DEFAULT -1, sub_id INTEGER DEFAULT -1)")
        new.execSQL("CREATE TABLE pdu(_id INTEGER PRIMARY KEY, thread_id INTEGER, date INTEGER, msg_box INTEGER, read INTEGER DEFAULT 0, seen INTEGER, m_type INTEGER, sub_id INTEGER DEFAULT -1, st INTEGER, sub TEXT, sub_cs INTEGER, tr_id TEXT, ct_l TEXT, ct_t TEXT, m_id TEXT, m_size INTEGER, v INTEGER, text_only INTEGER)")
        new.execSQL("CREATE TABLE addr(_id INTEGER PRIMARY KEY, msg_id INTEGER, address TEXT, type INTEGER, charset INTEGER)"); new.execSQL("CREATE TABLE part(_id INTEGER PRIMARY KEY, mid INTEGER, seq INTEGER, ct TEXT, name TEXT, chset INTEGER, cl TEXT, cid TEXT, text TEXT)"); db = new
    }
    private fun file(id: String) = File(context!!.cacheDir, "part$id")
    override fun onCreate() = true
    private fun place(uri: Uri): Pair<String, String?> { val path = uri.pathSegments; return if (uri.authority == "sms") "sms" to path.firstOrNull() else when { path.firstOrNull() == "part" -> "part" to path.getOrNull(1); path.getOrNull(1) == "addr" -> "addr" to null; path.getOrNull(1) == "part" -> "part" to null; else -> "pdu" to path.firstOrNull() } }
    override fun query(uri: Uri, what: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor {
        if (uri.authority == "mms-sms") when (uri.pathSegments.first()) {
            "threadID" -> { val people = uri.getQueryParameters("recipient").toSet(); val id = threads.getOrPut(people) { threads.size + 1L }; return MatrixCursor(arrayOf("_id")).apply { addRow(arrayOf(id)) } }
            "canonical-addresses" -> return MatrixCursor(arrayOf("_id", "address")).apply { threads.keys.flatten().distinct().forEachIndexed { at, number -> addRow(arrayOf<Any?>(at + 1, number)) } }
            else -> { val all = threads.keys.flatten().distinct(); return MatrixCursor(arrayOf("_id", "recipient_ids")).apply { threads.forEach { (people, id) -> addRow(arrayOf<Any?>(id, people.joinToString(" ") { "${all.indexOf(it) + 1}" })) } } }
        }
        val (table, id) = place(uri); val more = if (id != null) "_id = $id" else if (table == "addr") "msg_id = ${uri.pathSegments[0]}" else null
        return it.query(table, what, listOfNotNull(more, where?.let { "($it)" }).joinToString(" AND ").ifEmpty { null }, args, null, null, order)
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri { val (table, _) = place(uri); if (table == "addr") values!!.put("msg_id", uri.pathSegments[0].toLong()); if (table == "part") values!!.put("mid", uri.pathSegments[0].toLong()); val id = it.insertOrThrow(table, null, values); return ContentUris.withAppendedId(if (table == "part") Uri.parse("content://mms/part") else if (table == "sms") Uri.parse("content://sms") else Uri.parse("content://mms"), id) }
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?): Int { val (table, id) = place(uri); return it.update(table, values, id?.let { "_id = $it" } ?: where, args) }
    override fun delete(uri: Uri, where: String?, args: Array<String>?): Int { val (table, id) = place(uri); return it.delete(table, id?.let { "_id = $it" } ?: where, args) }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor { val file = file(uri.lastPathSegment!!); return ParcelFileDescriptor.open(file, if ('w' in mode) ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE else ParcelFileDescriptor.MODE_READ_ONLY) }
    override fun getType(uri: Uri): String? = null
}

/** Robolectric has no phone to ask how a text is cut. */
@org.robolectric.annotation.Implements(SmsManager::class)
class Radio : org.robolectric.shadows.ShadowSmsManager() { @org.robolectric.annotation.Implementation fun divideMessage(text: String): ArrayList<String> = ArrayList(text.chunked(160)) }

/** What Messages asks of Android. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 36], shadows = [Radio::class])
class PhoneTest {
    private val app = RuntimeEnvironment.getApplication() as MessagesApp
    private val notes = app.getSystemService(NotificationManager::class.java)
    private var now = ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]")
    private val model by lazy { app.model }
    private val post get() = app.real
    @Before fun start() {
        Drawer.clear(); for (name in listOf("sms", "mms", "mms-sms")) Robolectric.buildContentProvider(Drawer::class.java).create(name)
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true); shadowOf(app.getSystemService(RoleManager::class.java)).addHeldRole(RoleManager.ROLE_SMS); app.time = { now }; idle()
    }
    private fun idle(seconds: Long = 1) { for (i in 0..25) { shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(seconds * 40)); Thread.sleep(14) } }
    private fun words() = notes.activeNotifications.map { it.notification }.map { "${it.extras.getCharSequence(Notification.EXTRA_TITLE)}: ${it.extras.getCharSequence(Notification.EXTRA_TEXT)}" }
    private fun note() = notes.activeNotifications.first { it.id == MessagesApp.MESSAGE }.notification
    private fun buttons() = note().actions?.map { "${it.title}" }.orEmpty()
    private fun came(number: String, text: String) { now = now.plusSeconds(20); val job = app.scope.launch { app.textCame(number, text, 5, -1) }; for (i in 0..200) { idle(); if (job.isCompleted) break }; assertTrue(job.isCompleted) }
    private fun kotlinx.coroutines.CoroutineScope.launchIn(run: suspend () -> Unit) { launch { run() } }
    private fun news(action: String, what: String = "", more: Intent.() -> Unit = {}) { News().onReceive(app, Intent(app, News::class.java).setAction(action).setData(Uri.fromParts("yiumsg", what, null)).apply(more)); idle() }
    private val sms get() = shadowOf(app.tower.manager(-1))

    @Test fun asksOnlyForWhatItNeeds() {
        val all = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList(); assertFalse("android.permission.INTERNET" in all); assertFalse(all.any { "CALL_LOG" in it || "STORAGE" in it || "MEDIA" in it }); assertTrue("android.permission.SEND_SMS" in all)
    }
    @Test fun canBeTheAppForMessages() {
        val p = app.packageManager; val me = app.packageName
        assertTrue(p.queryIntentActivities(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:112")), PackageManager.MATCH_DEFAULT_ONLY).any { it.activityInfo.packageName == me })
        assertEquals("android.permission.BROADCAST_SMS", p.queryBroadcastReceivers(Intent(Telephony.Sms.Intents.SMS_DELIVER_ACTION), 0).first { it.activityInfo.packageName == me }.activityInfo.permission)
        assertEquals("android.permission.BROADCAST_WAP_PUSH", p.queryBroadcastReceivers(Intent(Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION).setType("application/vnd.wap.mms-message"), 0).first { it.activityInfo.packageName == me }.activityInfo.permission)
        assertEquals("android.permission.SEND_RESPOND_VIA_MESSAGE", p.queryIntentServices(Intent("android.intent.action.RESPOND_VIA_MESSAGE", Uri.parse("smsto:1")), 0).first { it.serviceInfo.packageName == me }.serviceInfo.permission)
    }
    @Test fun keepsAndTellsATextThatCame() {
        came("+306955550146", "See you at 20:30!"); assertEquals("See you at 20:30!", post.messages(1, 10).single().text); assertEquals(listOf("+30 69 5555 0146: See you at 20:30!"), words()); assertEquals(listOf("Answer", "Mark read"), buttons()); assertEquals(1, model.talk(1)!!.unread)
        came("+306955550146", "Bring cake"); assertEquals(1, notes.activeNotifications.size); assertEquals(2, note().extras.getParcelableArray(Notification.EXTRA_MESSAGES)!!.size)
        news(MessagesApp.READ, "1"); assertTrue(words().isEmpty()); assertEquals(0, model.talk(1)!!.unread); assertTrue(post.messages(1, 10).all { it.read })
    }
    @Test fun copiesACode() { came("MyBank", "Your code is 418 205"); assertEquals(listOf("Copy 418205", "Mark read"), buttons()); news(MessagesApp.COPY, "1 418205"); assertEquals("418205", "${app.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text}"); assertTrue(words().isEmpty()) }
    @Test fun answersFromTheNotification() {
        came("+306955550146", "Hi"); news(MessagesApp.ANSWER, "1") { RemoteInput.addResultsToIntent(arrayOf(RemoteInput.Builder(MessagesApp.WORDS).build()), this, Bundle().apply { putCharSequence(MessagesApp.WORDS, "Hello!") }) }
        val mine = post.messages(1, 10).last(); assertEquals("Hello!", mine.text); assertEquals(Way.Sending, mine.way); assertEquals("+306955550146", sms.lastSentMultipartTextMessageParams.destinationAddress); assertEquals(listOf("Hello!"), sms.lastSentMultipartTextMessageParams.parts); assertTrue(words().isEmpty())
        app.tower.sent("${mine.key}/0/1", Activity.RESULT_OK); assertEquals(Way.Done, post.one(mine.key)!!.way); app.tower.sent("${mine.key}/0/1", SmsManager.RESULT_ERROR_NO_SERVICE); idle(); assertEquals(Way.Failed, post.one(mine.key)!!.way); assertEquals(listOf("Not sent to +30 69 5555 0146: There is no signal"), words())
    }
    @Test fun keepsSecretsOffTheLock() {
        came("+306955550146", "Secret plan"); assertEquals(Notification.VISIBILITY_PUBLIC, note().visibility); model.options { copy(lock = "Name") }; came("+306955550146", "Secret plan"); assertEquals(Notification.VISIBILITY_PRIVATE, note().visibility); assertEquals("New message", "${note().publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT)}")
        model.hide(1, true); came("+306955550146", "Secret plan"); assertFalse(notes.activeNotifications.any { "Secret" in "${it.notification.extras}" || "6955" in "${it.notification.extras}" }); assertEquals("New message: ", words().single())
    }
    @Test fun takesOldNotesAway() {
        came("+306955550146", "Hi"); app.tellTrouble(1, "There is no signal"); idle(); assertEquals(2, notes.activeNotifications.size); model.hide(1, true); idle(); assertTrue(words().isEmpty())
        model.hide(1, false); app.tellTrouble(1, "There is no signal"); idle(); assertEquals(1, notes.activeNotifications.size); app.front = true; model.open(1); idle(); assertTrue(words().isEmpty())
    }
    @Test fun staysQuiet() { came("+306955550146", "One"); assertEquals(MessagesApp.NEW, note().channelId); model.mute(1, Long.MAX_VALUE); came("+306955550146", "Two"); assertEquals(MessagesApp.QUIET, note().channelId) }
    @Test fun warnsInTheNotification() { came("2155550199", "You won! www.my-bank.com.prize-77.com"); assertEquals("Be careful with this link. You won! www.my-bank.com.prize-77.com", "${note().extras.getCharSequence(Notification.EXTRA_TEXT)}"); assertFalse(note().allowSystemGeneratedContextualActions); assertEquals(listOf("Mark read"), buttons()) }
    @Test fun getsAPictureMessage() {
        val note = byteArrayOf(0x8C.toByte(), 0x82.toByte(), 0x98.toByte()) + "T1\u0000".toByteArray() + byteArrayOf(0x8D.toByte(), 0x92.toByte(), 0x89.toByte(), 25, 0x80.toByte()) + "+306955550146/TYPE=PLMN\u0000".toByteArray() + byteArrayOf(0x8E.toByte(), 2, 1, 0) + byteArrayOf(0x83.toByte()) + "http://mms/1\u0000".toByteArray()
        assertEquals("http://mms/1", Pdu.read(note)?.where); app.scope.launchIn { app.pictureCame(note, -1) }; idle(); val waits = post.messages(1, 10).single(); assertEquals(Way.Waiting, waits.way); assertEquals("+306955550146", waits.number); assertNull(app.tower.came(note, -1))
        // The company gives the whole message, which looks almost like one that is sent.
        val whole = Pdu.write(Mms(transaction = "T1", to = listOf("+306955550101"), text = "Look!", pieces = listOf(Piece("image/jpeg", "sea.jpg", byteArrayOf(1, 2, 3))))).also { it[1] = 0x84.toByte() }
        val file = File(File(app.cacheDir, "mail").apply { mkdirs() }, "${waits.key}.pdu"); file.writeBytes(whole); app.scope.launchIn { app.pictureFetched(waits.key, Activity.RESULT_OK, "T1", -1) }; idle()
        val got = post.messages(1, 10).single(); assertEquals("Look!", got.text); assertEquals("+306955550146", got.number); assertArrayEquals(byteArrayOf(1, 2, 3), post.bytes(got.parts.single())); assertEquals(listOf("+30 69 5555 0146: Look!"), words()); assertFalse(file.exists()); assertEquals(got.key, post.files(1, 5).single().key)
    }
    @Test fun saysThatAPictureWaits() { val key = post.addBig(post.thread(listOf("+306955550146")), "+306955550146", emptyList(), Mms(Pdu.NOTE, where = "http://x"), now.toInstant().toEpochMilli(), 1, false, -1)!!; app.scope.launchIn { app.pictureFetched(key, SmsManager.MMS_ERROR_NO_DATA_NETWORK, "", -1) }; idle(); assertEquals(listOf("+30 69 5555 0146: Picture message"), words()); assertEquals(Way.Waiting, post.one(key)!!.way) }
    @Test fun sendsToEveryoneAlone() {
        val thread = post.thread(listOf("6955550146", "6955550112")); model.look(thread) { copy(alone = true) }; model.send(listOf("6955550146", "6955550112"), "Happy new year!"); idle(); assertEquals(2, post.messages(thread, 9).size); model.open(thread); idle(); assertEquals(1, model.chat.size)
        app.tower.sent("${post.messages(thread, 9)[1].key}/0/1", SmsManager.RESULT_ERROR_NO_SERVICE); model.load(); idle(); assertEquals(Way.Failed, model.chat.single().message.way); model.delete(listOf(model.chat[0].message)); idle(); assertEquals(0, model.chat.size)
    }
    @Test fun sendsLaterAndReminds() {
        came("+306955550146", "Good luck tomorrow"); news(MessagesApp.READ, "1"); model.later(listOf("+306955550146"), "Thanks", now.plusMinutes(5), "Every day", 0); model.remind(post.messages(1, 1)[0], model.time + 60_000); assertEquals(model.time + 60_000, shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.single { it.type == AlarmManager.RTC_WAKEUP }.triggerAtMs)
        now = now.plusMinutes(6); news(MessagesApp.DUE); assertEquals("Thanks", post.messages(1, 9).last().text); assertEquals(1, model.state.later.size); assertEquals(listOf("+30 69 5555 0146: Good luck tomorrow"), words()); notes.cancelAll()
        now = now.plusDays(3); news(Intent.ACTION_BOOT_COMPLETED); assertEquals(1, post.messages(1, 9).count { it.text == "Thanks" }); assertEquals("Thanks", model.state.drafts[1]); assertTrue(words().single().contains("The phone was off"))
    }
    @Test fun remindsOnceMore() { model.options { copy(nag = true) }; came("+306955550146", "Hi"); notes.cancelAll(); news(MessagesApp.NAG, "1"); assertEquals(1, words().size); news(MessagesApp.READ, "1"); news(MessagesApp.NAG, "1"); assertTrue(words().isEmpty()) }
    @Test fun doesNotSendWhatIsTooLarge() { assertNull(app.tower.fit(listOf(Piece("application/pdf", "a.pdf", ByteArray(400_000))), 300_000)); assertEquals(1, app.tower.fit(listOf(Piece("application/pdf", "a.pdf", ByteArray(4000))), 300_000)!!.size) }
    @Test fun savesAndBringsBack() {
        came("+306955550146", "One"); post.addBig(1, "", listOf("+306955550146"), Mms(text = "Two", pieces = listOf(Piece("image/png", "a.png", byteArrayOf(9, 8)))), now.plusSeconds(2).toInstant().toEpochMilli(), 2, true, -1); val out = ByteArrayOutputStream(); val lock = Vault.close(out, "sea and sun"); assertEquals(2, Backup.write(lock, post.oldest(), { listOf(it.number.ifEmpty { "+306955550146" }) }, post::bytes)); lock.close()
        val back = ArrayList<String>(); Backup.read(Vault.open(ByteArrayInputStream(out.toByteArray()), "sea and sun")) { numbers, message, pieces -> back += "$numbers ${message.text} ${message.mine} ${pieces.map { it.bytes.toList() }}" }; assertEquals(listOf("[+306955550146] One false []", "[+306955550146] Two true [[9, 8]]"), back)
        try { Backup.read(Vault.open(ByteArrayInputStream(out.toByteArray()), "wrong")) { _, _, _ -> }; org.junit.Assert.fail() } catch (_: IOException) { }
        assertTrue(post.has(post.messages(1, 9)[0], false)); assertTrue(post.has(post.messages(1, 9)[1], true)); assertFalse(post.has(post.messages(1, 9)[0].copy(text = "x"), false))
    }
    @Test fun findsGreekWords() { came("+306955550146", "Καλά Χριστούγεννα"); assertEquals(1, post.find("ΧΡΙΣΤΟΥΓΕΝΝΑ", 9).size); assertEquals(0, post.find("πάσχα", 9).size) }
    @Test fun opensFromOtherApps() {
        fun start(intent: Intent) = Robolectric.buildActivity(MessagesActivity::class.java, intent.setClass(app, MessagesActivity::class.java)).setup().also { idle() }
        start(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:6955550146")).putExtra("sms_body", "On my way")); assertEquals("On my way", model.state.drafts[1]); assertEquals(1L, model.open)
        // Another app may not walk past the PIN.
        model.hide(1, true); model.open(-1); start(Intent(Intent.ACTION_VIEW, Uri.fromParts("yiumsg", "hidden", null))).get().finish(); start(Intent(Intent.ACTION_VIEW, Uri.fromParts("yiumsg", "about 1", null))); assertEquals(-1L, model.open)
    }
    @Test fun declinesACallWithAMessage() { Robolectric.buildService(AnswerService::class.java, Intent("android.intent.action.RESPOND_VIA_MESSAGE", Uri.parse("smsto:6955550146")).putExtra(Intent.EXTRA_TEXT, "Can’t talk now")).create().startCommand(0, 1); idle(); assertEquals("Can’t talk now", post.messages(1, 5).single().text) }
}
