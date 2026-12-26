package org.yiuos.messages

import org.yiuos.shared.plain
import java.net.IDN
import java.time.ZonedDateTime

/** Finds the code in a message from a bank or a site. */
object Codes {
    private val word = Regex("\\bcode\\b|\\bcodes\\b|κωδικ|\\botp\\b|\\bpin\\b|\\btan\\b|passcode|password|verification|επαληθευσ")
    private val number = Regex("(?<![\\d.,/+:€$£#*-])(\\d{3}[ -]\\d{3}|\\d{4,8})(?![\\d/:]|[.,]\\d| ?(€|eur|ευρω|\\$|£|usd))|(?<=\\bg-)\\d{4,8}\\b", RegexOption.IGNORE_CASE)
    fun find(text: String): String? {
        if (text.length > 600) return null
        val low = plain(text).takeIf { it.length == text.length } ?: text.lowercase()
        val words = word.findAll(low).map { it.range.first }.toList(); if (words.isEmpty()) return null
        // The number closest to the word is the code.
        return number.findAll(low).minByOrNull { hit -> words.minOf { kotlin.math.abs(it - hit.range.first) } + if (hit.value.length == 4 && hit.value.toInt() in 1990..2050) 60 else 0 }?.takeIf { hit -> words.any { kotlin.math.abs(it - hit.range.first) < 90 } }?.value?.filter(Char::isDigit)
    }
}

class Link(val at: IntRange, val text: String, val url: String)
object Links {
    private val ends = ("com org net edu gov info biz io co me app dev shop site online store xyz top club live link news tv eu gr cy uk de fr it es pt nl be at ch pl cz sk hu ro bg rs mk al tr ru ua se no fi dk ie us ca au nz jp cn in br mx example").split(' ').toSet()
    private val shape = Regex("(?<![\\w@.-])(https?://)?((?:[\\p{L}\\d_-]+\\.)+[\\p{L}\\d-]{2,}|\\d{1,3}(?:\\.\\d{1,3}){3})(@[^\\s/?#]+)?(:\\d{2,5})?([/?#][^\\s<>“”\"]*)?(?![\\w@])", RegexOption.IGNORE_CASE)
    fun all(text: String): List<Link> = shape.findAll(text).mapNotNull { hit ->
        val (scheme, host, _, _, rest) = hit.destructured
        val fine = scheme.isNotEmpty() || host.substringAfterLast('.').lowercase() in ends && host.none(Char::isUpperCase).let { small -> small || host.all { !it.isLetter() || it.isUpperCase() } }
        if (!fine || scheme.isEmpty() && host.all { it.isDigit() || it == '.' }) return@mapNotNull null
        val shown = hit.value.trimEnd('.', ',', ';', ')', '!', '?', ':', '\'').let { if (rest.isEmpty()) it else it }
        Link(hit.range.first until hit.range.first + shown.length, shown, if (scheme.isEmpty()) "https://$shown" else shown)
    }.toList()
    /** Where a browser would really go. */
    fun host(url: String): String = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@').substringBefore(':').lowercase().trimEnd('.')
}

/** What is strange about a link. [sure] means that the address itself plays a trick. */
data class Trap(val link: String, /** What the eye reads. */ val says: String, /** Where it goes, or nothing when only opening it would show that. */ val opens: String, val sure: Boolean)
object Traps {
    private val two = setOf("com", "co", "org", "net", "gov", "edu", "ac", "ltd", "plc", "gob", "or", "ne")
    private val short = setOf("bit.ly", "t.co", "tinyurl.com", "goo.gl", "ow.ly", "is.gd", "cutt.ly", "rb.gy", "rebrand.ly", "shorturl.at", "t.ly", "s.id", "buff.ly", "tiny.cc", "v.gd", "qr.ae", "lnkd.in")
    private fun owner(host: String): String { val parts = host.split('.'); if (parts.size <= 2 || parts.all { p -> p.all(Char::isDigit) }) return host; return parts.takeLast(if (parts.last().length == 2 && parts[parts.size - 2] in two) 3 else 2).joinToString(".") }
    private fun name(host: String) = host.removePrefix("www.")

    /** [known] is someone in Contacts. [named] is a sender with a name instead of a number, which anyone can fake. */
    fun look(text: String, known: Boolean, named: Boolean): Trap? {
        if (known) return null
        val all = Links.all(text).map(::judge)
        return all.find { it.sure } ?: all.firstOrNull()?.takeIf { !named || it.opens.isEmpty() }
    }
    private fun judge(link: Link): Trap {
        val host = Links.host(link.url); val before = link.url.substringAfter("://").substringBefore('/').substringBeforeLast('@', "").substringBefore(':').lowercase()
        val plain = try { IDN.toASCII(host) } catch (_: IllegalArgumentException) { host }; val owner = owner(plain); val shown = name(host)
        // A second address in front of the real one, like bank.com.thief.com
        val front = shown.removeSuffix(owner).trimEnd('.').let { f -> Links.all(f).firstOrNull()?.text ?: f.takeIf { it.contains('.') && it.substringAfterLast('.') in setOf("com", "gr", "net", "org", "eu") } }
        return when {
            before.contains('.') -> Trap(link.url, name(before), owner, true)
            host.all { it.isDigit() || it == '.' } -> Trap(link.url, host, host, true)
            plain.split('.').any { it.startsWith("xn--") } && mixed(host) -> Trap(link.url, shown, plain, true)
            front != null -> Trap(link.url, name(front), owner, true)
            owner in short -> Trap(link.url, shown, "", false)
            else -> Trap(link.url, shown, owner, false)
        }
    }
    /** Letters of two alphabets in one word: the oldest trick there is. */
    private fun mixed(host: String) = host.startsWith("xn--") || host.contains(".xn--") || host.split('.').any { part -> part.filter { it.isLetter() }.map { Character.UnicodeScript.of(it.code) }.distinct().size > 1 } || host.any { it.isLetter() && Character.UnicodeScript.of(it.code) == Character.UnicodeScript.CYRILLIC }
}

/** Answers with a heart go as normal words, the same ones that other phones understand. */
object Hearts {
    class Shown(val message: Message, val hearts: List<String>)
    private val named = mapOf("Loved" to "❤️", "Liked" to "👍", "Disliked" to "👎", "Laughed at" to "😂", "Emphasized" to "‼️", "Questioned" to "❓")
    private val shape = Regex("^(?:Reacted (\\S{1,12}) to|(Loved|Liked|Disliked|Laughed at|Emphasized|Questioned)) “(.*)”$", RegexOption.DOT_MATCHES_ALL)
    fun write(heart: String, text: String) = "Reacted $heart to “${if (text.length > 40) text.take(39).trimEnd() + "…" else text}”"
    fun read(text: String): Pair<String, String>? = shape.find(text)?.let { hit -> (hit.groupValues[1].ifEmpty { named.getValue(hit.groupValues[2]) }) to hit.groupValues[3] }
    private fun same(whole: String, part: String) = whole == part || part.endsWith('…') && whole.startsWith(part.dropLast(1).trimEnd())
    /** Puts hearts on the messages they belong to, and leaves their words out. */
    fun put(all: List<Message>): List<Shown> {
        val out = ArrayList<Pair<Message, LinkedHashMap<String, String>>>()
        for (message in all) {
            val heart = if (message.parts.isEmpty()) read(message.text) else null
            val to = heart?.let { (_, words) -> out.findLast { same(it.first.words, words) && (it.first.mine != message.mine) } ?: out.findLast { same(it.first.words, words) } }
            if (to == null) out += message to LinkedHashMap() else { val who = if (message.mine) "" else message.number; if (to.second[who] == heart.first) to.second.remove(who) else to.second[who] = heart.first }
        }
        return out.map { (message, hearts) -> Shown(message, hearts.values.toList()) }
    }
}

/** Letters written, letters that fit, and how many messages it takes. */
data class Count(val used: Int, val room: Int, val parts: Int) {
    companion object {
        private const val PLAIN = "@£\$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà"
        private const val DOUBLE = "^{}\\[~]|€"
        fun of(text: String): Count {
            val plain = text.all { it in PLAIN || it in DOUBLE }; val used = if (plain) text.sumOf { (if (it in DOUBLE) 2 else 1).toInt() } else text.length; val (one, more) = if (plain) 160 to 153 else 70 to 67
            return if (used <= one) Count(used, one, 1) else { val parts = (used + more - 1) / more; Count(used, parts * more, parts) }
        }
    }
}

object Greek {
    private val two = mapOf("ου" to "ou", "αυ" to "au", "ευ" to "eu"); private val one = "αβγδεζηθικλμνξοπρσςτυφχψω".toList().zip("a v g d e z i th i k l m n x o p r s s t y f ch ps o".split(' ')).toMap()
    /** Greek with Latin letters, so that more fits in one message. */
    fun latin(text: String): String {
        val bare = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD).filter { it != '\u0301' && it != '\u0308' }; val out = StringBuilder(); var at = 0
        while (at < bare.length) {
            val letter = bare[at]; val low = letter.lowercaseChar(); val pair = if (at + 1 < bare.length) two["$low${bare[at + 1].lowercaseChar()}"] else null; val word = pair ?: one[low]
            val loud = letter.isUpperCase() && (bare.getOrNull(at + 1)?.isUpperCase() == true || bare.getOrNull(at - 1)?.isUpperCase() == true)
            out.append(if (word == null) if (letter == ';' && bare.any { it.lowercaseChar() in one }) ";" else letter else if (loud) word.uppercase() else if (letter.isUpperCase()) word.replaceFirstChar(Char::uppercase) else word)
            at += if (pair != null) 2 else 1
        }
        return java.text.Normalizer.normalize(out, java.text.Normalizer.Form.NFC)
    }
}

/** A message that waits for its time. */
data class Later(val id: Long, val numbers: List<String>, val text: String, val at: Long, val again: String = "Once", val sim: Int = 0) {
    companion object {
        val AGAIN = listOf("Once", "Every day", "Every week", "Every month", "Every year")
        /** The first time after [now], or nothing when it goes only once. */
        fun next(at: ZonedDateTime, again: String, now: ZonedDateTime): ZonedDateTime? {
            for (n in 1..20_000L) { val next = when (again) { "Every day" -> at.plusDays(n); "Every week" -> at.plusWeeks(n); "Every month" -> at.plusMonths(n); "Every year" -> at.plusYears(n); else -> return null }; if (next > now) return next }
            return null
        }
    }
}
