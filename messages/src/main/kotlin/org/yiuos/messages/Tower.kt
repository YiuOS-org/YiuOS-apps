package org.yiuos.messages

import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** The SIM cards, and everything that goes through them. */
class Tower(private val app: MessagesApp, private val post: AndroidPost) : Sender {
    private val home = File(app.cacheDir, "mail")
    /** Android's list of SIM cards, the first place first. */
    private fun cards(): List<SubscriptionInfo> = try { app.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList.orEmpty().sortedBy { it.simSlotIndex } } catch (_: SecurityException) { emptyList() }
    val sims get() = cards().size.coerceIn(1, 2)
    @Volatile private var slots = emptyMap<Int, Int>()
    fun look() { slots = cards().associate { it.subscriptionId to it.simSlotIndex + 1 } }
    fun slot(sub: Int) = if (sub < 0) 0 else slots[sub] ?: run { look(); slots[sub] ?: 0 }
    private fun sub(sim: Int): Int { val all = cards(); return (all.find { it.simSlotIndex + 1 == sim } ?: all.find { it.subscriptionId == SubscriptionManager.getDefaultSmsSubscriptionId() } ?: all.firstOrNull())?.subscriptionId ?: -1 }
    @Suppress("DEPRECATION") fun manager(sub: Int): SmsManager = if (Build.VERSION.SDK_INT >= 31) app.getSystemService(SmsManager::class.java).let { if (sub >= 0) it.createForSubscriptionId(sub) else it } else if (sub >= 0) SmsManager.getSmsManagerForSubscriptionId(sub) else SmsManager.getDefault()
    /** My own numbers. The company does not always tell, but a message to only one person was for me. */
    @Suppress("DEPRECATION") private fun mine(): Set<String> = (cards().mapNotNull { try { it.number } catch (_: SecurityException) { null } } + app.kept.getStringSet("mine", emptySet()).orEmpty()).filter { it.isNotBlank() }.toSet()

    /** Android tells us here what became of a message. It has to add to the note, so the note can be changed, but it only ever reaches us. */
    private fun news(action: String, key: String, more: Intent.() -> Unit = {}): PendingIntent = PendingIntent.getBroadcast(app, 0, Intent(app, News::class.java).setAction(action).setData(Uri.fromParts("yiumsg", key, null)).apply(more), PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)

    override fun send(thread: Long, numbers: List<String>, text: String, pieces: List<Piece>, sim: Int, alone: Boolean) {
        val sub = sub(sim); val at = app.time().toInstant().toEpochMilli()
        when {
            pieces.isEmpty() && (numbers.size == 1 || alone) -> for (number in numbers) { val key = post.addText(thread, number, text, at, true, 4, true, sub); if (key == null) app.tellTrouble(thread, "Android did not keep it") else text(key, number, text, sub) }
            alone -> for (number in numbers) big(post.thread(listOf(number)), listOf(number), text, pieces, sub, at)
            else -> big(thread, numbers, text, pieces, sub, at)
        }
    }
    private fun text(key: String, number: String, text: String, sub: Int) {
        try {
            val manager = manager(sub); val parts = manager.divideMessage(text); val report = app.model.state.options.report
            val sent = ArrayList(parts.indices.map { news(SENT, "$key/$it/${parts.size}") }); val arrived = ArrayList(parts.indices.map { if (report && it == parts.lastIndex) news(REACHED, key) else null })
            manager.sendMultipartTextMessage(number, null, parts, sent, if (report) arrived else null)
        } catch (e: RuntimeException) { failed(key, if (e is SecurityException) "Messages is not your app for messages" else if (e is UnsupportedOperationException) "This device cannot send messages" else "This number does not work") }
    }
    private fun big(thread: Long, numbers: List<String>, text: String, pieces: List<Piece>, sub: Int, at: Long, old: String? = null) {
        val small = fit(pieces, room(sub) - text.toByteArray().size - 2000); val message = Mms(Pdu.SEND, "T" + java.lang.Long.toHexString(at) + java.lang.Long.toHexString(System.nanoTime() and 0xFFFF), to = numbers, text = text, pieces = small ?: pieces, report = app.model.state.options.report, date = at / 1000)
        val key = old ?: post.addBig(thread, "", numbers, message, at, 4, true, sub) ?: return app.tellTrouble(thread, "There is no space for it")
        if (small == null) return failed(key, "It is too large for a message")
        try { val file = file(key).apply { writeBytes(Pdu.write(message)) }; manager(sub).sendMultimediaMessage(app, link(file), null, null, news(GONE, key)) } catch (_: IOException) { failed(key, "There is no space for it") } catch (_: RuntimeException) { failed(key, "This phone cannot send photos right now") }
    }
    private fun file(key: String) = File(home.apply { mkdirs() }, "$key.pdu")
    private fun link(file: File): Uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
    override fun again(message: Message) {
        val sub = sub(message.sim); post.change(message.key, ContentValues().apply { put(if (message.key.startsWith("m")) "msg_box" else "type", 4) })
        if (message.key.startsWith("m")) big(message.thread, post.numbers(message.thread), message.text, message.parts.map { Piece(it.type, it.name.ifEmpty { "file" }, post.bytes(it)) }, sub, app.time().toInstant().toEpochMilli(), message.key) else text(message.key, message.number, message.text, sub)
    }
    private fun failed(key: String, why: String) { post.change(key, ContentValues().apply { put(if (key.startsWith("m")) "msg_box" else "type", 5) }); post.one(key)?.let { app.tellTrouble(it.thread, why) } }

    // What became of them

    fun sent(what: String, code: Int) {
        val key = what.substringBefore('/'); val part = what.split('/').getOrNull(1)?.toIntOrNull() ?: 0; val parts = what.split('/').getOrNull(2)?.toIntOrNull() ?: 1
        if (code == android.app.Activity.RESULT_OK) { if (part == parts - 1 && post.one(key)?.way == Way.Sending) post.change(key, ContentValues().apply { put("type", 2) }) }
        else failed(key, when (code) { SmsManager.RESULT_ERROR_RADIO_OFF -> "The phone is in flight mode"; SmsManager.RESULT_ERROR_NO_SERVICE -> "There is no signal"; SmsManager.RESULT_ERROR_LIMIT_EXCEEDED -> "Too many messages at once"; else -> "Your phone company did not take it" })
    }
    fun reached(key: String, intent: Intent) { val message = android.telephony.SmsMessage.createFromPdu(intent.getByteArrayExtra("pdu") ?: return, intent.getStringExtra("format")) ?: return; if (message.status == 0) post.change(key, ContentValues().apply { put("status", 0) }) }
    fun gone(key: String, code: Int, data: ByteArray?) {
        file(key).delete(); val answer = data?.let(Pdu::read)
        if (code != android.app.Activity.RESULT_OK || answer?.trouble != null) failed(key, answer?.trouble ?: when (code) { SmsManager.MMS_ERROR_NO_DATA_NETWORK, SmsManager.MMS_ERROR_UNABLE_CONNECT_MMS -> "Photos need mobile data. Is it on?"; SmsManager.MMS_ERROR_INVALID_APN -> "The settings of your phone company for photos are missing"; else -> "Your phone company did not take it" })
        else post.change(key, ContentValues().apply { put("msg_box", 2); answer?.id?.takeIf { it.isNotEmpty() }?.let { put("m_id", it) } })
    }

    // Picture messages that come

    /** The company only says that there is a message. Gives the waiting message, if it is a new one. */
    fun came(bytes: ByteArray, sub: Int): Message? {
        val note = Pdu.read(bytes) ?: return null
        if (note.kind == Pdu.ARRIVED) { if (note.arrived) post.arrived(note.id); return null }
        if (note.kind != Pdu.NOTE || post.knows(note.where)) return null
        val key = post.addBig(post.thread(listOf(note.from.ifEmpty { "Unknown" })), note.from, emptyList(), note, app.time().toInstant().toEpochMilli(), 1, false, sub) ?: return null
        return post.one(key)
    }
    fun abroad(sub: Int) = try { app.getSystemService(TelephonyManager::class.java).let { if (sub >= 0) it.createForSubscriptionId(sub) else it }.isNetworkRoaming } catch (_: RuntimeException) { false }
    override fun fetch(message: Message) {
        val (where, transaction, sub) = post.waiting(message.key) ?: return
        try { val file = file(message.key).apply { writeBytes(ByteArray(0)) }; manager(sub).downloadMultimediaMessage(app, where, link(file), null, news(FETCHED, message.key) { putExtra("transaction", transaction).putExtra("sub", sub) }) } catch (_: IOException) { app.say("There is no space for it") } catch (_: RuntimeException) { app.say("This phone cannot get photos right now") }
    }
    /** Puts the whole message where the waiting one was. */
    fun fetched(key: String, code: Int, transaction: String, sub: Int): Message? {
        val file = file(key); val bytes = try { file.readBytes() } catch (_: IOException) { ByteArray(0) }; file.delete(); val note = post.one(key) ?: return null
        val message = if (code == android.app.Activity.RESULT_OK) Pdu.read(bytes)?.takeIf { it.kind == Pdu.CAME } else null; if (message == null) return null
        val from = message.from.ifEmpty { note.number }; if (message.to.size == 1 && '@' !in message.to[0]) app.kept.edit().putStringSet("mine", app.kept.getStringSet("mine", emptySet()).orEmpty() + message.to[0]).apply()
        val me = mine(); val people = if (message.to.size < 2) listOf(from) else (listOf(from) + message.to.filter { to -> me.none { org.yiuos.shared.Numbers.same(it, to, app.model.code) } }).distinct()
        val new = if (message.id.isNotEmpty() && post.knows("", message.id)) null else post.addBig(post.thread(people), from, message.to, message, note.at, 1, false, sub) ?: return null
        post.remove(listOf(key))
        try { val thanks = File(home, "$key.got").apply { writeBytes(Pdu.got(transaction)) }; manager(sub).sendMultimediaMessage(app, link(thanks), null, null, null) } catch (_: IOException) { } catch (_: RuntimeException) { }
        return new?.let(post::one)
    }

    // The size

    fun room(sub: Int = sub(0)): Int = try { manager(sub).carrierConfigValues?.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE, 0) } catch (_: RuntimeException) { null }?.takeIf { it > 10_000 } ?: (300 * 1024)
    /** Makes photos smaller until everything goes into [room]. Nothing comes back when that cannot be. */
    fun fit(pieces: List<Piece>, room: Int): List<Piece>? {
        if (pieces.sumOf { it.bytes.size } <= room) return pieces
        val photos = pieces.filter { it.type.startsWith("image/") }; val rest = room - pieces.filter { it !in photos }.sumOf { it.bytes.size }; if (photos.isEmpty() || rest < photos.size * 8000) return null
        val each = rest / photos.size; return pieces.map { if (it in photos && it.bytes.size > each) shrink(it, each) ?: return null else it }
    }
    private fun shrink(piece: Piece, most: Int): Piece? {
        val whole = BitmapFactory.decodeByteArray(piece.bytes, 0, piece.bytes.size) ?: return null; var side = minOf(maxOf(whole.width, whole.height), 1600)
        while (side >= 200) { val big = maxOf(whole.width, whole.height); val now = if (side == big) whole else Bitmap.createScaledBitmap(whole, (whole.width * side / big).coerceAtLeast(1), (whole.height * side / big).coerceAtLeast(1), true); for (good in listOf(85, 70, 55)) { val out = ByteArrayOutputStream(); now.compress(Bitmap.CompressFormat.JPEG, good, out); if (out.size() <= most) return Piece("image/jpeg", piece.name.substringBeforeLast('.') + ".jpg", out.toByteArray()) }; side = side * 3 / 4 }
        return null
    }

    // The message centre can only be read from Android 11

    fun center(): String? = if (Build.VERSION.SDK_INT < 30) null else try { manager(sub(0)).smscAddress?.let { Regex("\\+?\\d{5,}").find(it)?.value } } catch (_: RuntimeException) { null }
    fun center(number: String): Boolean = Build.VERSION.SDK_INT >= 30 && Regex("\\+?\\d{5,}").matches(number) && try { val manager = manager(sub(0)); val old = manager.smscAddress.orEmpty(); val now = Regex("\\+?\\d{5,}").find(old)?.value; manager.setSmscAddress(if (now == null) number else old.replace(now, number)) } catch (_: RuntimeException) { false }

    companion object { const val SENT = "sent"; const val REACHED = "reached"; const val GONE = "gone"; const val FETCHED = "fetched" }
}
