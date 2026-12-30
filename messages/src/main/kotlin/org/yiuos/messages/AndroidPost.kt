package org.yiuos.messages

import org.yiuos.shared.Told
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.BlockedNumberContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Telephony.Mms as Store
import android.provider.Telephony.Sms
import android.provider.Telephony.Threads
import org.yiuos.shared.plain
import java.io.IOException

/** The store for messages that Android keeps. Every app that may read messages sees the same ones. [slot] turns Android's number of a SIM card into 1 or 2. */
class AndroidPost(private val context: Context, private val slot: (Int) -> Int) : Post {
    private val home get() = context.contentResolver
    private val whole: Uri = Uri.parse("content://mms-sms/")
    private fun <T> ask(link: Uri, what: Array<String>, where: String? = null, order: String? = null, args: Array<String>? = null, read: (Cursor) -> T): List<T> = try { home.query(link, what, where, args, order)?.use { c -> ArrayList<T>(c.count).also { while (c.moveToNext()) it += read(c) } }.orEmpty() } catch (_: SecurityException) { emptyList() } catch (_: RuntimeException) { emptyList() }

    // Conversations

    private var names = emptyMap<Long, String>()
    private fun recipients(): Map<Long, List<String>> {
        val threads = ask(whole.buildUpon().appendPath("conversations").appendQueryParameter("simple", "true").build(), arrayOf("_id", "recipient_ids")) { it.getLong(0) to it.getString(1).orEmpty().split(' ').mapNotNull(String::toLongOrNull) }
        if (threads.any { (_, ids) -> ids.any { it !in names } }) names = ask(Uri.parse("content://mms-sms/canonical-addresses"), arrayOf("_id", "address")) { it.getLong(0) to it.getString(1).orEmpty() }.toMap()
        return threads.associate { (id, ids) -> id to ids.mapNotNull { names[it]?.takeIf(String::isNotEmpty) } }
    }
    private class Newest(val key: String, val at: Long) { var unread = 0 }
    override fun talks(gone: (String, Long, Long) -> Boolean): List<Talk> {
        // First only numbers, because words are slow to read. Then the words of the newest messages.
        val best = HashMap<Long, Newest>()
        fun see(key: String, thread: Long, at: Long, unread: Boolean) { if (thread <= 0 || gone(key, thread, at)) return; val old = best[thread]; val now = if (old == null || at > old.at) Newest(key, at).also { it.unread = old?.unread ?: 0; best[thread] = it } else old; if (unread) now.unread++ }
        ask(Sms.CONTENT_URI, arrayOf("_id", "thread_id", "date", "type", "read"), "type != 3") { see("s${it.getLong(0)}", it.getLong(1), it.getLong(2), it.getInt(3) == 1 && it.getInt(4) == 0) }
        ask(Store.CONTENT_URI, arrayOf("_id", "thread_id", "date", "msg_box", "read"), "msg_box != 3 AND $KINDS") { see("m${it.getLong(0)}", it.getLong(1), it.getLong(2) * 1000, it.getInt(3) == 1 && it.getInt(4) == 0) }
        val words = some(best.values.map { it.key }).associateBy { it.key }; val people = recipients()
        return best.mapNotNull { (thread, new) -> words[new.key]?.let { Talk(thread, people[thread]?.takeIf { all -> all.isNotEmpty() } ?: listOf(it.number), it, new.unread) } }.sortedByDescending { it.last.at }
    }
    override fun numbers(thread: Long) = recipients()[thread].orEmpty()
    override fun thread(numbers: List<String>): Long = try { Threads.getOrCreateThreadId(context, numbers.toSet()) } catch (_: RuntimeException) { -1 }

    // Messages

    private val text = arrayOf("_id", "thread_id", "address", "body", "date", "type", "read", "status", "sub_id")
    private fun text(c: Cursor): Message { val type = c.getInt(5); val mine = type != 1; return Message("s${c.getLong(0)}", c.getLong(1), c.getString(2).orEmpty(), c.getString(3).orEmpty(), c.getLong(4), mine, when { !mine -> Way.Done; type == 5 -> Way.Failed; type == 4 || type == 6 -> Way.Sending; c.getInt(7) == 0 -> Way.Arrived; else -> Way.Done }, c.getInt(6) == 1, slot(if (c.isNull(8)) -1 else c.getInt(8))) }
    private class Big(val id: Long, val thread: Long, val at: Long, val box: Int, val read: Boolean, val type: Int, val sim: Int, val status: Int, val subject: String)
    private val big = arrayOf("_id", "thread_id", "date", "msg_box", "read", "m_type", "sub_id", "st", "sub", "sub_cs")
    private fun big(where: String, order: String? = null): List<Message> {
        val all = ask(Store.CONTENT_URI, big, "($where) AND msg_box != 3 AND $KINDS", order) { Big(it.getLong(0), it.getLong(1), it.getLong(2) * 1000, it.getInt(3), it.getInt(4) == 1, it.getInt(5), slot(if (it.isNull(6)) -1 else it.getInt(6)), it.getInt(7), it.getString(8).orEmpty()) }
        if (all.isEmpty()) return emptyList()
        val parts = HashMap<Long, MutableList<Part>>(); val words = HashMap<Long, StringBuilder>()
        for (some in all.map { it.id }.chunked(400)) ask(PARTS, arrayOf("_id", "mid", "ct", "name", "cl", "text"), "mid IN (${some.joinToString(",")})", "mid, seq, _id") {
            val id = it.getLong(1); val type = it.getString(2).orEmpty(); val link = ContentUris.withAppendedId(PARTS, it.getLong(0))
            when (type) { "application/smil" -> Unit; "text/plain" -> words.getOrPut(id) { StringBuilder() }.apply { if (isNotEmpty()) append('\n'); append(it.getString(5) ?: read(link)) }; else -> parts.getOrPut(id) { ArrayList() } += Part(type, "$link", it.getString(3) ?: it.getString(4).orEmpty()) }
        }
        return all.map { one -> val mine = one.box != 1; Message("m${one.id}", one.thread, if (mine) "" else from(one.id), listOf(subject(one.subject), "${words[one.id] ?: ""}").filter { it.isNotBlank() }.joinToString("\n"), one.at, mine, when { one.type == 130 -> Way.Waiting; !mine -> Way.Done; one.box == 5 -> Way.Failed; one.box == 4 -> Way.Sending; one.status == 129 -> Way.Arrived; else -> Way.Done }, one.read, one.sim, parts[one.id].orEmpty()) }
    }
    /** Android keeps subjects byte by byte. */
    private fun subject(text: String) = if (text.isEmpty() || text.any { it.code > 255 }) text else String(text.toByteArray(Charsets.ISO_8859_1))
    private fun from(id: Long) = ask(Store.CONTENT_URI.buildUpon().appendPath("$id").appendPath("addr").build(), arrayOf("address"), "type = 137") { it.getString(0).orEmpty() }.firstOrNull { it.isNotEmpty() && it != "insert-address-token" }.orEmpty()
    private fun read(link: Uri): String = try { home.openInputStream(link)?.use { String(it.readBytes()) }.orEmpty() } catch (_: IOException) { "" } catch (_: SecurityException) { "" }

    override fun messages(thread: Long, most: Int): List<Message> = (ask(Sms.CONTENT_URI, text, "thread_id = $thread AND type != 3", "date DESC, _id DESC LIMIT $most", read = ::text) + big("thread_id = $thread", "date DESC LIMIT $most")).sortedByDescending { it.at }.take(most).reversed()
    override fun some(keys: Collection<String>): List<Message> { fun ids(kind: Char) = keys.filter { it.firstOrNull() == kind }.mapNotNull { it.drop(1).toLongOrNull() }.chunked(400).map { it.joinToString(",") }
        return ids('s').flatMap { ask(Sms.CONTENT_URI, text, "_id IN ($it)", read = ::text) } + ids('m').flatMap { big("_id IN ($it)") } }
    /** Android itself only finds small and large letters in English, so the words are compared here. */
    override fun find(words: String, most: Int): List<Message> {
        val low = plain(words); val hits = ArrayList<Message>()
        try { home.query(Sms.CONTENT_URI, text, "type != 3", null, "date DESC")?.use { c -> while (hits.size < most && c.moveToNext()) if (low in plain(c.getString(3).orEmpty())) hits += text(c) } } catch (_: RuntimeException) { }
        val bigs = ask(PARTS, arrayOf("mid", "text"), "ct = 'text/plain'") { if (low in plain(it.getString(1).orEmpty())) it.getLong(0) else null }.filterNotNull().distinct().takeLast(most)
        return (hits + bigs.chunked(400).flatMap { big("_id IN (${it.joinToString(",")})") }).sortedByDescending { it.at }.take(most)
    }
    override fun files(thread: Long, most: Int): List<Message> = big(if (thread < 0) "1" else "thread_id = $thread", "date DESC LIMIT $most").filter { it.parts.isNotEmpty() }
    override fun came(from: Long, to: Long) = ask(Sms.CONTENT_URI, text, "type = 1 AND date >= $from AND date <= $to", read = ::text)

    override fun read(thread: Long, on: Boolean) {
        val values = ContentValues().apply { put("read", if (on) 1 else 0); if (on) put("seen", 1) }
        try {
            if (on) { home.update(Sms.CONTENT_URI, values, "thread_id = $thread AND read = 0", null); home.update(Store.CONTENT_URI, values, "thread_id = $thread AND read = 0", null) }
            else messages(thread, 30).lastOrNull { !it.mine }?.let { home.update(link(it.key), values, null, null) }
        } catch (_: RuntimeException) { }
    }
    fun link(key: String): Uri = ContentUris.withAppendedId(if (key.startsWith("m")) Store.CONTENT_URI else Sms.CONTENT_URI, key.drop(1).toLong())
    override fun remove(keys: Collection<String>) { for (key in keys) try { home.delete(link(key), null, null) } catch (_: RuntimeException) { } }
    override fun clear(thread: Long, until: Long) { try { home.delete(Sms.CONTENT_URI, "thread_id = $thread AND date <= $until", null); home.delete(Store.CONTENT_URI, "thread_id = $thread AND date <= ${until / 1000}", null) } catch (_: RuntimeException) { } }

    // Writing into the store

    /** Android's own number of the SIM card is [sub], or -1. */
    fun addText(thread: Long, number: String, body: String, at: Long, mine: Boolean, type: Int, read: Boolean, sub: Int, sentAt: Long = 0): String? = try {
        home.insert(Sms.CONTENT_URI, ContentValues().apply { put("address", number); put("body", body); put("date", at); if (sentAt > 0) put("date_sent", sentAt); put("type", type); put("read", if (read) 1 else 0); put("seen", if (read) 1 else 0); if (thread > 0) put("thread_id", thread); if (sub >= 0) put("sub_id", sub); if (mine) put("status", -1) })?.let { "s${ContentUris.parseId(it)}" }
    } catch (_: RuntimeException) { null }
    /** [box] is 1 for one that came, 2 for sent, 4 for sending. */
    fun addBig(thread: Long, from: String, to: List<String>, message: Mms, at: Long, box: Int, read: Boolean, sub: Int, status: Int = 0): String? = try {
        val link = home.insert(Store.CONTENT_URI, ContentValues().apply {
            put("thread_id", thread); put("date", at / 1000); put("msg_box", box); put("read", if (read) 1 else 0); put("seen", if (read) 1 else 0); put("m_type", if (message.kind == Pdu.NOTE) 130 else if (box == 1) 132 else 128); put("v", 18); put("ct_t", "application/vnd.wap.multipart.related"); put("text_only", if (message.pieces.isEmpty()) 1 else 0)
            if (message.subject.isNotEmpty()) { put("sub", String(message.subject.toByteArray(), Charsets.ISO_8859_1)); put("sub_cs", 106) }; if (message.transaction.isNotEmpty()) put("tr_id", message.transaction); if (message.where.isNotEmpty()) put("ct_l", message.where); if (message.id.isNotEmpty()) put("m_id", message.id); if (message.size > 0) put("m_size", message.size); if (sub >= 0) put("sub_id", sub); if (status > 0) put("st", status)
        })
        if (link == null) null else {
            val people = link.buildUpon().appendPath("addr").build(); fun person(address: String, type: Int) = home.insert(people, ContentValues().apply { put("address", address); put("type", type); put("charset", 106) })
            person(from.ifEmpty { "insert-address-token" }, 137); to.forEach { person(it, 151) }; parts(ContentUris.parseId(link), message); "m${ContentUris.parseId(link)}"
        }
    } catch (_: RuntimeException) { null }
    private fun parts(id: Long, message: Mms) {
        val place = Store.CONTENT_URI.buildUpon().appendPath("$id").appendPath("part").build(); var at = 0
        if (message.text.isNotEmpty()) home.insert(place, ContentValues().apply { put("ct", "text/plain"); put("text", message.text); put("chset", 106); put("cl", "text.txt"); put("cid", "<text>"); put("seq", at++) })
        for (piece in message.pieces) home.insert(place, ContentValues().apply { put("ct", piece.type); put("name", piece.name); put("cl", piece.name); put("cid", "<part$at>"); put("seq", at++) })?.let { link -> home.openOutputStream(link)?.use { it.write(piece.bytes) } }
    }
    fun change(key: String, values: ContentValues) { try { home.update(link(key), values, null, null) } catch (_: RuntimeException) { } }
    fun one(key: String) = some(listOf(key)).firstOrNull()
    fun bytes(part: Part): ByteArray = try { home.openInputStream(Uri.parse(part.link))?.use { it.readBytes() } ?: ByteArray(0) } catch (_: IOException) { ByteArray(0) } catch (_: SecurityException) { ByteArray(0) }
    /** What a message that waits needs to be fetched: where it is, its number at the company, and its SIM card. */
    fun waiting(key: String): Triple<String, String, Int>? = ask(link(key), arrayOf("ct_l", "tr_id", "sub_id"), "m_type = 130") { Triple(it.getString(0).orEmpty(), it.getString(1).orEmpty(), if (it.isNull(2)) -1 else it.getInt(2)) }.firstOrNull()
    /** The company tells about a message again until it was fetched. */
    fun knows(where: String, id: String = "") = ask(Store.CONTENT_URI, arrayOf("_id"), if (id.isEmpty()) "ct_l = ?" else "m_id = ? AND msg_box = 1", args = arrayOf(id.ifEmpty { where })) { it.getLong(0) }.isNotEmpty()
    /** Messages that were on their way when the phone went off are not sent. */
    fun stuck(before: Long) { try { home.update(Sms.CONTENT_URI, ContentValues().apply { put("type", 5) }, "type IN (4, 6) AND date < $before", null); home.update(Store.CONTENT_URI, ContentValues().apply { put("msg_box", 5) }, "msg_box = 4 AND date < ${before / 1000}", null) } catch (_: RuntimeException) { } }
    fun arrived(id: String) { try { home.update(Store.CONTENT_URI, ContentValues().apply { put("st", 129) }, "m_id = ? AND msg_box = 2", arrayOf(id)) } catch (_: RuntimeException) { } }
    fun oldest(): Sequence<Message> = sequence {
        val ids = (ask(Sms.CONTENT_URI, arrayOf("_id", "date"), "type != 3") { "s${it.getLong(0)}" to it.getLong(1) } + ask(Store.CONTENT_URI, arrayOf("_id", "date"), "msg_box != 3 AND m_type IN (128, 132)") { "m${it.getLong(0)}" to it.getLong(1) * 1000 }).sortedBy { it.second }
        for (part in ids.chunked(200)) yieldAll(some(part.map { it.first }).sortedBy { it.at })
    }
    /** The same message is in the store already. */
    fun has(message: Message, big: Boolean) = if (!big) ask(Sms.CONTENT_URI, arrayOf("_id"), "date = ${message.at} AND body = ? AND type ${if (message.mine) "!=" else "="} 1", args = arrayOf(message.text)) { 1 }.isNotEmpty() else ask(Store.CONTENT_URI, arrayOf("_id", "thread_id"), "date = ${message.at / 1000}") { it.getLong(1) }.contains(message.thread)

    // People

    override fun people(): List<Friend> = ask(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.PHOTO_THUMBNAIL_URI, Phone.LOOKUP_KEY)) { Friend(it.getString(0).orEmpty(), it.getString(1).orEmpty(), it.getString(2).orEmpty(), it.getString(3).orEmpty()) }.plus(Told.people(context).flatMap { one -> one.numbers.map { Friend(one.shown, it.text, one.photo, one.key) } }).filter { it.name.isNotBlank() && it.number.isNotBlank() }.distinctBy { it.key + it.number.filter(Char::isDigit) }.sortedBy { plain(it.name) }
    override fun blocked(): List<String> = ask(BlockedNumberContract.BlockedNumbers.CONTENT_URI, arrayOf(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER)) { it.getString(0).orEmpty() }.filter { it.isNotEmpty() }
    override fun block(number: String, on: Boolean) { try { val values = ContentValues().apply { put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number) }; if (on) home.insert(BlockedNumberContract.BlockedNumbers.CONTENT_URI, values) else home.delete(BlockedNumberContract.BlockedNumbers.CONTENT_URI, "${BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER} = ?", arrayOf(number)) } catch (_: RuntimeException) { } }

    private companion object { const val KINDS = "m_type IN (128, 130, 132)"; val PARTS: Uri = Uri.parse("content://mms/part") }
}
