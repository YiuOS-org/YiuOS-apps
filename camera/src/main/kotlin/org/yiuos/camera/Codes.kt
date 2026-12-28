package org.yiuos.camera

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import java.net.IDN
import java.net.URLDecoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

enum class Kind(val says: String, val act: String) { Page("This code opens a page", "Open"), Wifi("This code opens a Wi-Fi network", "Connect"), Contact("This code is a contact", "Save contact"), Call("This code calls a number", "Call"), Message("This code writes a message", "Write"), Mail("This code writes an email", "Write"), Place("This code is a place", "Show the map"), Event("This code is an event", "Put in the calendar"), Text("This code says", "Share") }
/** What a code means. [note] says what to look out for, and [careful] that it matters. */
data class Meaning(val kind: Kind, val title: String, val whole: String, val note: String = "", val careful: Boolean = false, val parts: Map<String, String> = emptyMap())
/** A code in the picture, with its corners as parts of the picture. */
class Seen(val text: String, val points: List<Pair<Float, Float>>)

object Codes {
    private val reader = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE, BarcodeFormat.AZTEC, BarcodeFormat.DATA_MATRIX, BarcodeFormat.PDF_417, BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.CODE_128, BarcodeFormat.CODE_39), DecodeHintType.CHARACTER_SET to "UTF-8")) }
    /** [light] has [step] bytes in each row, [w] of them are the picture. */
    @Synchronized fun find(light: ByteArray, w: Int, h: Int, step: Int): Seen? = try { val r = reader.decodeWithState(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(light, step, h, 0, 0, w, h, false)))); Seen(r.text, r.resultPoints.orEmpty().filterNotNull().map { it.x / w to it.y / h }) } catch (_: ReaderException) { null } catch (_: RuntimeException) { null } finally { reader.reset() }
    fun read(light: ByteArray, w: Int, h: Int, step: Int) = find(light, w, h, step)?.text

    fun understand(text: String): Meaning {
        val t = text.trim(); val low = t.lowercase()
        return when {
            low.startsWith("http://") || low.startsWith("https://") -> page(t)
            low.startsWith("www.") && ' ' !in t && '\n' !in t -> page("https://$t")
            low.startsWith("wifi:") -> wifi(t)
            low.startsWith("begin:vcard") -> contact(t, lines(t).let { all -> all["FN"] ?: all["N"]?.split(';')?.take(2)?.reversed()?.joinToString(" ")?.trim() ?: "Contact" }, lines(t))
            low.startsWith("mecard:") -> { val all = marked(t.substring(7)); contact(t, all["N"]?.split(',')?.reversed()?.joinToString(" ")?.trim() ?: "Contact", all) }
            low.startsWith("begin:vevent") || low.startsWith("begin:vcalendar") -> event(t)
            low.startsWith("tel:") -> t.substring(4).let { Meaning(Kind.Call, it, t, "Some numbers cost money. Nothing is called before you press the green button") }
            low.startsWith("smsto:") || low.startsWith("sms:") -> t.substringAfter(':').let { rest -> val to = rest.substringBefore(':').substringBefore('?'); Meaning(Kind.Message, to, t, "Some numbers cost money. You see the message before it is sent", parts = mapOf("text" to if (':' in rest) rest.substringAfter(':') else word(rest.substringAfter("body=", "")))) }
            low.startsWith("mailto:") -> Meaning(Kind.Mail, word(t.substring(7).substringBefore('?')), t)
            low.startsWith("geo:") -> Meaning(Kind.Place, t.substring(4).substringBefore('?').substringBefore(';').split(',').take(2).joinToString(", "), t)
            else -> Meaning(Kind.Text, t, t)
        }
    }
    private fun word(text: String) = try { URLDecoder.decode(text, "UTF-8") } catch (_: IllegalArgumentException) { text }

    /** The name in front is what counts. Everything that hides it is told. */
    private fun page(link: String): Meaning {
        val open = link.startsWith("http://", true); val rest = link.substringAfter("://"); val front = rest.takeWhile { it !in "/?#\\" }; val back = '\\' in rest; val name = front.substringAfterLast('@').let { if (it.startsWith("[")) it.substringBefore(']') + "]" else it.substringBefore(':') }.lowercase()
        val plain = try { IDN.toUnicode(name) } catch (_: IllegalArgumentException) { name }; val number = name.startsWith("[") || name.matches(Regex("[0-9.]+|0x[0-9a-f]+")); val whole = link.replaceFirst(Regex("^[a-zA-Z]+"), if (open) "http" else "https")
        fun say(note: String, careful: Boolean) = Meaning(Kind.Page, plain, whole, note, careful)
        return when {
            '@' in front || back -> say("Careful: this link is written so that it looks like another page. It really opens $plain", true)
            number -> say("Careful: this is only a number, not a name. Pages you know have a name", true)
            name != plain || plain.any { it > '\u007f' } -> say("Careful: this name has letters that can look like others. Written plainly it is ${try { IDN.toASCII(plain) } catch (_: IllegalArgumentException) { name }}", true)
            open -> say("Not encrypted: others can read and change what you see there", true)
            else -> say("Encrypted, but check that you know this name", false)
        }
    }
    /** A:b;C:d; where a backslash keeps the next letter as it is. */
    private fun marked(text: String): Map<String, String> { val out = LinkedHashMap<String, String>(); val now = StringBuilder(); var key: String? = null; var i = 0
        while (i < text.length) { val c = text[i]; when { c == '\\' && i + 1 < text.length -> { now.append(text[++i]) }; c == ':' && key == null -> { key = now.toString().uppercase(); now.clear() }; c == ';' -> { key?.let { out.putIfAbsent(it, now.toString()) }; key = null; now.clear() }; else -> now.append(c) }; i++ }; key?.let { out.putIfAbsent(it, now.toString()) }; return out }
    private fun wifi(text: String): Meaning { val all = marked(text.substring(5)); val type = all["T"].orEmpty().ifEmpty { "nopass" }; val free = type.equals("nopass", true); return Meaning(Kind.Wifi, all["S"].orEmpty(), text, if (free) "No password: others near you may see what you do" else "With a password, which is in the code", free, mapOf("type" to type, "password" to all["P"].orEmpty(), "hidden" to all["H"].orEmpty().lowercase())) }
    /** NAME;MORE:value on each line. A line that starts with a space goes on from the last one. */
    private fun lines(text: String): Map<String, String> { val out = LinkedHashMap<String, String>(); for (line in text.replace("\r", "").replace(Regex("\n[ \t]"), "").split('\n')) if (':' in line) out.putIfAbsent(line.substringBefore(':').substringBefore(';').uppercase().substringAfter('.'), line.substringAfter(':').trim().replace("\\n", "\n").replace("\\,", ",").replace("\\;", ";")); return out }
    private fun contact(text: String, name: String, all: Map<String, String>) = Meaning(Kind.Contact, name, listOfNotNull(all["TEL"], all["EMAIL"], all["ORG"], all["ADR"]?.replace(Regex(";+"), " ")?.trim()).filter { it.isNotEmpty() }.joinToString("\n").ifEmpty { text }, parts = mapOf("phone" to all["TEL"].orEmpty(), "email" to all["EMAIL"].orEmpty(), "work" to all["ORG"].orEmpty(), "address" to all["ADR"].orEmpty().replace(Regex(";+"), " ").trim()))
    private fun event(text: String): Meaning { val inside = text.substringAfter("BEGIN:VEVENT", text); val all = lines(inside); val start = time(all["DTSTART"]); val end = time(all["DTEND"]); return Meaning(Kind.Event, all["SUMMARY"].orEmpty().ifEmpty { "Event" }, listOfNotNull(start?.let { DateTimeFormatter.ofPattern("d MMMM yyyy, H:mm", java.util.Locale.UK).withZone(ZoneId.systemDefault()).format(java.time.Instant.ofEpochMilli(it)) }, all["LOCATION"]).joinToString("\n"), parts = mapOf("start" to (start?.toString() ?: ""), "end" to (end?.toString() ?: ""), "place" to all["LOCATION"].orEmpty())) }
    private fun time(text: String?): Long? = try { when { text == null -> null; text.length == 8 -> LocalDate.parse(text, DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(); else -> LocalDateTime.parse(text.removeSuffix("Z"), DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")).atZone(if (text.endsWith("Z")) ZoneOffset.UTC else ZoneId.systemDefault()).toInstant().toEpochMilli() } } catch (_: DateTimeParseException) { null }
}
