package org.yiuos.messages

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.Locale

/** A picture, a voice or a file inside a message. */
class Piece(val type: String, val name: String, val bytes: ByteArray)
class Mms(val kind: Int = Pdu.SEND, val transaction: String = "", val from: String = "", val to: List<String> = emptyList(), val subject: String = "", val text: String = "", val pieces: List<Piece> = emptyList(), val report: Boolean = false,
    /** Seconds. */ val date: Long = 0, val id: String = "", /** Where the message waits. */ val where: String = "", val size: Long = 0, /** What went wrong while sending. */ val trouble: String? = null, /** It arrived at the other phone. */ val arrived: Boolean = false)

/** Reads and writes picture messages the way the phone companies send them (OMA MMS encapsulation, WAP-230). */
object Pdu {
    const val SEND = 0x80; const val ANSWER = 0x81; const val NOTE = 0x82; const val GOT = 0x83; const val CAME = 0x84; const val ARRIVED = 0x86
    private val media = mapOf(0x02 to "text/html", 0x03 to "text/plain", 0x06 to "text/x-vcalendar", 0x07 to "text/x-vcard", 0x1D to "image/gif", 0x1E to "image/jpeg", 0x1F to "image/tiff", 0x20 to "image/png", 0x23 to "application/vnd.wap.multipart.mixed", 0x26 to "application/vnd.wap.multipart.alternative", 0x33 to "application/vnd.wap.multipart.related")
    private fun charset(id: Int): Charset = when (id) { 3 -> Charsets.US_ASCII; 4 -> Charsets.ISO_8859_1; 10 -> Charset.forName("ISO-8859-7"); 1000, 1015 -> Charsets.UTF_16; else -> Charsets.UTF_8 }

    // Writing

    private class Out : ByteArrayOutputStream() {
        fun put(vararg all: Int) = all.forEach(::write)
        fun text(text: String) { write(text.toByteArray()); write(0) }
        fun number(value: Int) { var left = 28; while (left > 0 && value ushr left == 0) left -= 7; while (left > 0) { write((value ushr left and 127) or 128); left -= 7 }; write(value and 127) }
        fun long(value: Long) { val all = (7 downTo 0).map { (value ushr it * 8 and 255).toInt() }.dropWhile { it == 0 }.ifEmpty { listOf(0) }; write(all.size); all.forEach(::write) }
        fun length(size: Int) { if (size < 31) write(size) else { write(31); number(size) } }
        /** Text of any language. */
        fun words(text: String) { val bytes = text.toByteArray(); length(bytes.size + 2); write(0xEA); write(bytes); write(0) }
    }
    private fun number(to: String) = if ('@' in to) to else "$to/TYPE=PLMN"
    fun write(message: Mms): ByteArray = Out().apply {
        put(0x8C, SEND, 0x98); text(message.transaction); put(0x8D, 0x92)
        if (message.date > 0) { put(0x85); long(message.date) }
        put(0x89, 1, 0x81); for (to in message.to) { put(0x97); text(number(to)) }
        if (message.subject.isNotEmpty()) { put(0x96); words(message.subject) }
        put(0x86, if (message.report) 0x80 else 0x81, 0x90, 0x81)
        val pages = ArrayList<Pair<String, Piece>>(); if (message.text.isNotEmpty()) pages += "text" to Piece("text/plain", "text.txt", message.text.toByteArray()); message.pieces.forEachIndexed { at, piece -> pages += "part$at" to piece }
        val all = listOf("smil" to Piece("application/smil", "smil.xml", smil(pages).toByteArray())) + pages
        // All parts belong together, and the first one says how they are shown.
        val kind = Out().apply { put(0xB3, 0x8A); text("<smil>"); put(0x89); text("application/smil") }.toByteArray()
        put(0x84); length(kind.size); write(kind); number(all.size)
        for ((id, piece) in all) {
            val head = Out().apply {
                val type = Out().apply { val known = media.entries.find { it.value == piece.type }?.key; if (known != null) put(known or 128) else text(piece.type); if (piece.type.startsWith("text/")) put(0x81, 0xEA); if (piece.name.all { it.code in 32..126 }) { put(0x85); text(piece.name) } }.toByteArray()
                length(type.size); write(type); put(0xC0, '"'.code); text("<$id>"); put(0x8E); text(piece.name)
            }.toByteArray()
            number(head.size); number(piece.bytes.size); write(head); write(piece.bytes)
        }
    }.toByteArray()
    private fun smil(pages: List<Pair<String, Piece>>) = "<smil><head><layout><root-layout/><region id=\"Image\" top=\"0\" left=\"0\" height=\"80%\" width=\"100%\" fit=\"meet\"/><region id=\"Text\" top=\"80%\" left=\"0\" height=\"20%\" width=\"100%\" fit=\"scroll\"/></layout></head><body><par dur=\"8000ms\">" +
        pages.joinToString("") { (_, piece) -> val name = piece.name.replace("&", "").replace("\"", "").replace("<", ""); when (piece.type.substringBefore('/')) { "image" -> "<img src=\"$name\" region=\"Image\"/>"; "audio" -> "<audio src=\"$name\"/>"; "video" -> "<video src=\"$name\" region=\"Image\"/>"; "text" -> if (piece.type == "text/plain") "<text src=\"$name\" region=\"Text\"/>" else "<ref src=\"$name\"/>"; else -> "<ref src=\"$name\"/>" } } + "</par></body></smil>"
    /** Tells the phone company that the message was fetched, so it does not come again. */
    fun got(transaction: String): ByteArray = Out().apply { put(0x8C, GOT, 0x98); text(transaction); put(0x8D, 0x92, 0x95, 0x81) }.toByteArray()

    // Reading

    private class In(val all: ByteArray, var at: Int = 0, val end: Int = all.size) {
        fun more() = at < end
        fun peek() = all[at].toInt() and 255
        fun next(): Int { if (at >= end) throw IndexOutOfBoundsException(); return all[at++].toInt() and 255 }
        fun number(): Int { var out = 0; repeat(5) { val byte = next(); out = out shl 7 or (byte and 127); if (byte < 128) return out }; throw IndexOutOfBoundsException() }
        fun length(): Int { val first = next(); return if (first == 31) number() else first }
        fun bytes(size: Int): ByteArray { if (size < 0 || size > end - at) throw IndexOutOfBoundsException(); return all.copyOfRange(at, at + size).also { at += size } }
        fun part(size: Int): In { if (size < 0 || size > end - at) throw IndexOutOfBoundsException(); return In(all, at, at + size).also { at += size } }
        fun raw(): ByteArray { val from = at; while (next() != 0) Unit; return all.copyOfRange(from, at - 1) }
        fun text(charset: Charset = Charsets.UTF_8): String { val bytes = raw(); val skip = if (bytes.isNotEmpty() && (bytes[0].toInt() == 0x7F || bytes[0].toInt() == '"'.code)) 1 else 0; return String(bytes, skip, bytes.size - skip, charset) }
        fun long(): Long { val size = length(); var out = 0L; for (byte in bytes(size)) out = out shl 8 or (byte.toLong() and 255); return out }
        /** Text that may name its letters first. */
        fun words(): String { if (peek() > 31) return text(); val part = part(length()); val id = if (part.peek() >= 128) part.next() and 127 else part.long().toInt(); val rest = part.bytes(part.end - part.at); val size = if (id == 1000 || id == 1015) rest.size and 1.inv() else rest.indexOf(0).let { if (it < 0) rest.size else it }; return String(rest, 0, size, charset(id)).trimEnd('\u0000') }
        fun skip() { val first = peek(); when { first < 32 -> bytes(length()); first < 128 -> raw(); else -> next() } }
    }
    private fun plain(address: String) = address.substringBefore("/TYPE=").trim()
    private class Kind(val name: String, val charset: Int, val file: String)
    private fun kind(from: In): Kind {
        fun name(part: In) = if (part.peek() >= 128) media[part.next() and 127] ?: "application/octet-stream" else part.text().lowercase(Locale.ROOT)
        if (from.peek() > 31) return Kind(name(from), 106, "")
        val part = from.part(from.length()); val name = name(part); var charset = 106; var file = ""
        while (part.more()) when (val what = part.next()) {
            0x81 -> charset = if (part.peek() >= 128) part.next() and 127 else if (part.peek() < 32) part.long().toInt() else { part.text(); 106 }
            0x85, 0x97 -> file = if (part.peek() < 32) part.words() else part.text()
            else -> if (what < 128 && what > 31) { part.at--; part.text(); if (part.more()) part.skip() } else if (part.more()) part.skip()
        }
        return Kind(name, charset, file)
    }
    /** Gives nothing when this is no such message, or a damaged one. */
    fun read(bytes: ByteArray): Mms? = try { read(In(bytes)) } catch (_: IndexOutOfBoundsException) { null } catch (_: NegativeArraySizeException) { null }
    private fun read(from: In): Mms? {
        var kind = 0; var transaction = ""; var sender = ""; val to = ArrayList<String>(); var subject = ""; var date = 0L; var id = ""; var where = ""; var size = 0L; var status = 0; var got = 0; var note = ""; val text = StringBuilder(); val pieces = ArrayList<Piece>(); var whole = false
        if (from.next() != 0x8C) return null
        kind = from.next()
        while (from.more()) when (from.next()) {
            0x98 -> transaction = from.text(); 0x85 -> date = from.long(); 0x8B -> id = from.text(); 0x83 -> where = from.text(); 0x8E -> size = from.long(); 0x92 -> status = from.next(); 0x93 -> note = from.words(); 0x95 -> got = from.next()
            0x96 -> subject = from.words(); 0x97, 0x82 -> to += plain(from.words())
            0x89 -> { val part = from.part(from.length()); if (part.next() == 0x80 && part.more()) sender = plain(part.words()) }
            0x84 -> { val main = kind(from); if ("multipart" in main.name) parts(from, text, pieces, 0) else { val rest = from.bytes(from.end - from.at); if (main.name == "text/plain") text.append(String(rest, charset(main.charset))) else pieces += Piece(main.name, main.file, rest) }; whole = true; from.at = from.end }
            else -> from.skip()
        }
        if (kind !in SEND..0x88 || (kind == NOTE && where.isEmpty()) || ((kind == SEND || kind == CAME) && !whole)) return null
        return Mms(kind, transaction, sender, to, subject, "$text", pieces, false, date, id, where, size, if (kind == ANSWER && status != 0x80) note.ifEmpty { "The phone company refused it ($status)" } else null, kind == ARRIVED && got == 0x81)
    }
    private fun parts(from: In, text: StringBuilder, pieces: MutableList<Piece>, deep: Int) {
        repeat(from.number()) {
            val head = from.number(); val size = from.number(); val top = from.part(head); val kind = kind(top); var name = kind.file; val body = from.part(size)
            while (top.more()) when (val what = top.next()) { 0x8E -> { val place = top.text(); if (name.isEmpty()) name = place }; 0xC0 -> top.text(); else -> if (what < 128) { top.at--; top.text(); top.text() } else top.skip() }
            when {
                "multipart" in kind.name -> if (deep < 3) parts(body, text, pieces, deep + 1)
                kind.name == "application/smil" -> Unit
                kind.name == "text/plain" -> { if (text.isNotEmpty()) text.append('\n'); text.append(String(body.bytes(size), charset(kind.charset))) }
                else -> pieces += Piece(kind.name, name, body.bytes(size))
            }
        }
    }
}
