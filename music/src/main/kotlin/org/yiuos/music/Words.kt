package org.yiuos.music

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream

/** One line of a song. [at] is -1 when nobody wrote down when it is sung. */
data class Line(val at: Long, val text: String)

object Words {
    private val time = Regex("""^\s*\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]"""); private val inside = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>"""); private val note = Regex("""^\s*\[[a-zA-Z#]+:.*]\s*$"""); private val offset = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    fun read(text: String): List<Line> {
        if (text.isBlank()) return emptyList(); val off = offset.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0; val timed = mutableListOf<Line>(); val plain = mutableListOf<Line>()
        for (raw in text.removePrefix("\uFEFF").lines()) { if (note.matches(raw)) continue; var rest = raw; val times = mutableListOf<Long>()
            while (true) { val m = time.find(rest) ?: break; val (a, b, c) = m.destructured; times += (a.toLong() * 60 + b.toLong()) * 1000 + if (c.isEmpty()) 0 else c.padEnd(3, '0').toLong(); rest = rest.substring(m.range.last + 1) }
            val said = rest.replace(inside, "").trim(); if (times.isEmpty()) plain += Line(-1, said) else times.forEach { timed += Line(maxOf(0, it - off), said) } }
        return if (timed.isNotEmpty()) timed.sortedBy { it.at } else plain.dropWhile { it.text.isEmpty() }.dropLastWhile { it.text.isEmpty() }
    }
    fun timed(words: List<Line>) = words.any { it.at >= 0 }
    /** The line that is sung now, -1 before the first. */ fun now(words: List<Line>, at: Long) = if (!timed(words)) -1 else words.indexOfLast { it.at <= at + 80 }
}

/** What Android does not read from a song: its words and how loud it is. */
class Tags(val words: String? = null, val gain: Float? = null) {
    companion object {
        private const val MOST = 4_000_000
        fun read(from: InputStream): Tags = try { val s = BufferedInputStream(from, 65536); s.mark(16); val head = s.bytes(12); s.reset()
            when { head.text(0, 3) == "ID3" -> mp3(s); head.text(0, 4) == "fLaC" -> flac(s); head.text(4, 4) == "ftyp" -> m4a(s); head.text(0, 4) == "OggS" -> ogg(s); else -> Tags() } } catch (_: IOException) { Tags() } catch (_: IndexOutOfBoundsException) { Tags() } catch (_: IllegalArgumentException) { Tags() } catch (_: NegativeArraySizeException) { Tags() }

        private fun InputStream.bytes(n: Int): ByteArray { if (n < 0 || n > MOST) throw IOException(); val all = ByteArray(n); var at = 0; while (at < n) { val r = read(all, at, n - at); if (r < 0) throw EOFException(); at += r }; return all }
        private fun InputStream.jump(n: Long) { var left = n; if (n < 0) throw IOException(); while (left > 0) { val r = skip(left); if (r > 0) left -= r else if (read() < 0) throw EOFException() else left-- } }
        private fun ByteArray.text(at: Int, n: Int) = String(this, at, n, Charsets.ISO_8859_1); private fun ByteArray.u(i: Int) = this[i].toInt() and 255
        private fun ByteArray.big(at: Int, n: Int = 4): Int { var r = 0; for (i in 0 until n) r = r shl 8 or u(at + i); return r }; private fun ByteArray.safe(at: Int) = u(at) shl 21 or (u(at + 1) shl 14) or (u(at + 2) shl 7) or u(at + 3); private fun ByteArray.little(at: Int) = u(at) or (u(at + 1) shl 8) or (u(at + 2) shl 16) or (u(at + 3) shl 24)
        private fun db(text: String) = Regex("""[+-]?\d+(?:[.,]\d+)?""").find(text)?.value?.replace(',', '.')?.toFloatOrNull()?.takeIf { it in -40f..40f }

        private fun mp3(s: InputStream): Tags {
            val head = s.bytes(10); val v = head.u(3); var body = s.bytes(minOf(head.safe(6), MOST)); if (head.u(5) and 0x80 != 0 && v < 4) body = whole(body); var at = if (head.u(5) and 0x40 != 0 && v > 2) if (v == 4) body.safe(0) else body.big(0) + 4 else 0; var words: String? = null; var timed: String? = null; var gain: Float? = null
            val idSize = if (v == 2) 3 else 4; val headSize = if (v == 2) 6 else 10
            while (at + headSize < body.size && body[at] != 0.toByte()) { val id = body.text(at, idSize); val size = when (v) { 2 -> body.big(at + 3, 3); 3 -> body.big(at + 4); else -> body.safe(at + 4) }; val start = at + headSize; if (size <= 0 || start + size > body.size) break
                var part = body.copyOfRange(start, start + size); if (v == 4) { val flag = body.u(at + 9); if (flag and 1 != 0) part = part.copyOfRange(4, part.size); if (flag and 2 != 0) part = whole(part) }
                when (id) { "USLT", "ULT" -> if (words == null) words = pair(part, 4).second; "SYLT", "SLT" -> if (part.u(4) == 2) timed = sung(part); "TXXX", "TXX" -> pair(part, 1).let { (n, t) -> if (n.equals("replaygain_track_gain", true)) gain = db(t) else if (words == null && (n.equals("LYRICS", true) || n.equals("UNSYNCEDLYRICS", true))) words = t } }
                at = start + size }
            return Tags((timed ?: words)?.trim('\u0000', ' ', '\n', '\r')?.ifBlank { null }, gain)
        }
        /** Takes out the zeros some programs put behind every 255. */ private fun whole(b: ByteArray): ByteArray { val o = ByteArray(b.size); var n = 0; var i = 0; while (i < b.size) { o[n++] = b[i]; if (b.u(i) == 255 && i + 1 < b.size && b.u(i + 1) == 0) i++; i++ }; return o.copyOf(n) }
        private fun set(b: ByteArray, from: Int, n: Int, kind: Int) = when (kind) { 1 -> if (n >= 2 && b.u(from) == 0xFE) String(b, from + 2, n - 2, Charsets.UTF_16BE) else if (n >= 2 && b.u(from) == 0xFF) String(b, from + 2, n - 2, Charsets.UTF_16LE) else String(b, from, n, Charsets.UTF_16LE); 2 -> String(b, from, n, Charsets.UTF_16BE); 3 -> String(b, from, n, Charsets.UTF_8); else -> loose(b, from, n) }
        /** Many old files say Latin and mean UTF-8. */ private fun loose(b: ByteArray, from: Int, n: Int): String { val t = String(b, from, n, Charsets.UTF_8); return if ('\uFFFD' in t) String(b, from, n, Charsets.ISO_8859_1) else t }
        private fun end(b: ByteArray, from: Int, kind: Int): Int { var i = from; if (kind == 1 || kind == 2) { while (i + 1 < b.size && (b[i] != 0.toByte() || b[i + 1] != 0.toByte())) i += 2 } else while (i < b.size && b[i] != 0.toByte()) i++; return i }
        private fun pair(b: ByteArray, from: Int): Pair<String, String> { val kind = b.u(0); val e = end(b, from, kind); val next = e + if (kind == 1 || kind == 2) 2 else 1; return set(b, from, e - from, kind) to if (next >= b.size) "" else set(b, next, b.size - next, kind) }
        private fun sung(b: ByteArray): String { val kind = b.u(0); val wide = if (kind == 1 || kind == 2) 2 else 1; var at = end(b, 6, kind) + wide; val lines = StringBuilder(); while (at < b.size) { val e = end(b, at, kind); if (e + wide + 4 > b.size) break; val text = set(b, at, e - at, kind); val ms = b.big(e + wide); at = e + wide + 4; if (text.startsWith("\n") || lines.isEmpty()) lines.append("\n[%02d:%02d.%03d]".format(java.util.Locale.ROOT, ms / 60_000, ms / 1000 % 60, ms % 1000)); lines.append(text.trim('\n', '\r')) }; return lines.toString().trim() }

        private fun notes(b: ByteArray, from: Int): Tags { var at = from + 4 + b.little(from); val n = b.little(at); at += 4; var words: String? = null; var gain: Float? = null
            for (i in 0 until minOf(n, 2000)) { val size = b.little(at); at += 4; if (size < 0 || at + size > b.size) break; val text = String(b, at, size, Charsets.UTF_8); at += size; val key = text.substringBefore('=').uppercase(); val value = text.substringAfter('=', ""); when (key) { "LYRICS", "SYNCEDLYRICS" -> words = value; "UNSYNCEDLYRICS" -> if (words == null) words = value; "REPLAYGAIN_TRACK_GAIN" -> gain = db(value); "R128_TRACK_GAIN" -> gain = value.toIntOrNull()?.let { it / 256f + 5 } } }
            return Tags(words?.ifBlank { null }, gain) }
        private fun flac(s: InputStream): Tags { s.bytes(4); while (true) { val h = s.bytes(4); val size = h.big(1, 3); if (h.u(0) and 127 == 4) return notes(s.bytes(size), 0); if (h.u(0) and 128 != 0) return Tags(); s.jump(size.toLong()) } }
        private fun ogg(s: InputStream): Tags { val packet = java.io.ByteArrayOutputStream(); var number = 0
            while (packet.size() < MOST) { val h = s.bytes(27); if (h.text(0, 4) != "OggS") return Tags(); val table = s.bytes(h.u(26)); for (part in table) { val n = part.toInt() and 255; val b = s.bytes(n); if (number == 1) packet.write(b); if (n < 255 && ++number == 2) { val all = packet.toByteArray(); return when { all.text(0, 8) == "OpusTags" -> notes(all, 8); all.text(1, 6) == "vorbis" -> notes(all, 7); else -> Tags() } } } }
            return Tags() }
        private fun m4a(s: InputStream): Tags { while (true) { val h = s.bytes(8); var size = h.big(0).toLong() and 0xFFFFFFFFL; var head = 8; if (size == 1L) { val l = s.bytes(8); size = l.big(0).toLong() shl 32 or (l.big(4).toLong() and 0xFFFFFFFFL); head = 16 }; if (size < head) return Tags(); if (h.text(4, 4) == "moov") { val b = s.bytes((size - head).toInt()); val list = listOf("udta", "meta", "ilst").fold(0 to b.size) { (from, to), name -> val r = find(b, from, to, name) ?: return Tags(); if (name == "meta") r.first + 4 to r.second else r }; val l = find(b, list.first, list.second, "\u00A9lyr") ?: return Tags(); val d = find(b, l.first, l.second, "data") ?: return Tags(); return Tags(String(b, d.first + 8, d.second - d.first - 8, Charsets.UTF_8).ifBlank { null }) }; s.jump(size - head) } }
        private fun find(b: ByteArray, from: Int, to: Int, name: String): Pair<Int, Int>? { var at = from; while (at + 8 <= to) { val size = b.big(at); if (size < 8 || at + size > to) return null; if (b.text(at + 4, 4) == name) return at + 8 to at + size; at += size }; return null }
    }
}
