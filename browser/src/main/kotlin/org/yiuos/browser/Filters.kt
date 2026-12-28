package org.yiuos.browser

import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

enum class Kind { Ads, Trackers, Cookies }
/** What a page asks for. */
object Ask { const val FRAME = 1; const val SCRIPT = 2; const val PICTURE = 4; const val STYLE = 8; const val DATA = 16; const val MEDIA = 32; const val FONT = 64; const val OTHER = 128; const val ALL = 255
    private val ends = mapOf("js" to SCRIPT, "mjs" to SCRIPT, "css" to STYLE, "png" to PICTURE, "jpg" to PICTURE, "jpeg" to PICTURE, "gif" to PICTURE, "webp" to PICTURE, "avif" to PICTURE, "svg" to PICTURE, "ico" to PICTURE, "woff" to FONT, "woff2" to FONT, "ttf" to FONT, "otf" to FONT, "mp4" to MEDIA, "webm" to MEDIA, "mp3" to MEDIA, "m3u8" to (MEDIA or DATA), "ts" to (MEDIA or DATA), "json" to DATA)
    /** The web view does not say what a link is for, so its headers and its ending must do. */
    fun of(link: String, accept: String): Int { val a = accept.lowercase(); if ("text/html" in a) return FRAME; if (a.startsWith("text/css")) return STYLE; if (a.startsWith("image/")) return PICTURE; if ("application/json" in a) return DATA; return ends[link.substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "").lowercase()] ?: (SCRIPT or DATA or MEDIA or FONT or OTHER) }
}

/** The block lists, ready for fast questions. They lie sorted in one piece of [b] that is only read where a question leads, so even a slow phone opens them at once. Reads the way of writing of Adblock Plus. */
class Filters private constructor(private val b: ByteBuffer) {
    private class Rule(val text: String, val kind: Kind, val types: Int, val third: Int, val on: List<String>, val off: List<String>, val exact: Boolean)
    private class Read(val rule: Rule, val good: Boolean, val quiet: List<String>, val blocks: Boolean)
    private val known = Array(2) { ConcurrentHashMap<Int, List<Rule>>() }; private val blob = b.getInt(4 + T * 8)
    val size get() = count(ANY) + count(OTHER) + count(BLOCK)
    private fun count(t: Int) = b.getInt(8 + t * 8); private fun start(t: Int) = b.getInt(4 + t * 8); private fun key(t: Int, i: Int) = b.getLong(start(t) + i * 12); private fun value(t: Int, i: Int) = b.getInt(start(t) + i * 12 + 8)
    private fun first(t: Int, k: Long): Int { var lo = 0; var hi = count(t); while (lo < hi) { val m = (lo + hi) ushr 1; if (key(t, m) < k) lo = m + 1 else hi = m }; return lo }
    private fun host(t: Int, k: Long): Int { val i = first(t, k); return if (i < count(t) && key(t, i) == k) value(t, i) else -1 }
    private fun <R> all(t: Int, k: Long, use: (Kind, String) -> R): List<R> { var i = first(t, k); if (i == count(t) || key(t, i) != k) return emptyList(); val out = ArrayList<R>(1); while (i < count(t) && key(t, i) == k) { val at = blob + value(t, i++); val n = b.getInt(at + 1); val part = ByteArray(n); val c = b.duplicate(); c.position(at + 5); c.get(part); out += use(Kind.entries[b.get(at).toInt()], String(part)) }; return out }
    private fun words(t: Int, k: String) = all(t, hash(k)) { _, s -> s }
    private fun rules(t: Int, k: Int): List<Rule> = known[t - BLOCK].getOrPut(k) { all(t, k.toLong()) { kind, s -> read(kind, s)?.rule }.filterNotNull() }
    private val calm by lazy { all(CALM, 0) { kind, s -> read(kind, s) }.filterNotNull() }

    /** Why a request must not leave the phone, or null if it may. */
    fun check(link: String, page: String, type: Int, strong: Boolean = false): Kind? {
        val host = Address.host(link); if (host.isEmpty()) return null; val third = Address.site(host) != Address.site(page); val low = link.lowercase(); val marks = marks(low)
        var kind: Kind? = null; for (part in ends(host)) { val h = hash(part); var k = host(ANY, h); if (k < 0 && third) k = host(OTHER, h); if (k >= 0) { kind = Kind.entries[k]; break } }
        if (kind == null) kind = find(BLOCK, marks, link, low, host, page, third, type)?.kind; if (kind == null) return if (strong && third && type == Ask.FRAME) Kind.Trackers else null
        return if (!strong && find(ALLOW, marks, link, low, host, page, third, type) != null) null else kind
    }
    private fun find(t: Int, marks: IntArray, link: String, low: String, host: String, page: String, third: Boolean, type: Int): Rule? { for (m in marks) for (r in rules(t, m)) if (fits(r, link, low, host, page, third, type)) return r; return null }
    private fun fits(r: Rule, link: String, low: String, host: String, page: String, third: Boolean, type: Int): Boolean { if (r.types and type == 0) return false; if (r.third == 1 && !third || r.third == -1 && third) return false; if (r.off.isNotEmpty() && ends(page).any { it in r.off }) return false; if (r.on.isNotEmpty() && ends(page).none { it in r.on }) return false; return matches(r.text, if (r.exact) link else low, host) }
    /** The page itself is allowed to show its ads: some pages only work so. */
    fun calm(link: String): Set<String> { if (calm.isEmpty()) return emptySet(); val low = link.lowercase(); val host = Address.host(link); val out = HashSet<String>(); for (c in calm) { val r = c.rule; if ((r.on.isEmpty() || ends(host).any { it in r.on }) && ends(host).none { it in r.off } && matches(r.text, low, host)) out += c.quiet }; return out }

    /** Styles that hide what is left of ads on [host]. */
    fun hides(host: String): List<String> { val not = ends(host).flatMap { words(SHOW_ON, it) }.toSet(); return ends(host).flatMap { words(HIDE_ON, it) }.filter { it !in not }.distinct() }
    /** The same for the names a page uses, and those that hold for every page. */
    fun hides(host: String, names: Collection<String>, everywhere: Boolean = false): List<String> { val not = (ends(host) + "").flatMap { words(SHOW_ON, it) }.toSet(); return (names.flatMap { words(HIDE_NAME, it) } + if (everywhere) all(HIDE_ALL, 0) { _, s -> s } else emptyList()).filter { it !in not }.distinct() }

    companion object {
        private const val FORM = 3; private const val ANY = 0; private const val OTHER = 1; private const val BLOCK = 2; private const val ALLOW = 3; private const val CALM = 4; private const val HIDE_NAME = 5; private const val HIDE_ALL = 6; private const val HIDE_ON = 7; private const val SHOW_ON = 8; private const val T = 9
        private val strange = listOf(":-abp-", ":has-text", ":contains", ":matches-", ":upward", ":xpath", ":style(", ":remove", ":min-text", ":watch-attr", ":others", ":if(", ":if-not", ":nth-ancestor", ":-ext-")
        /** How long the class or name at the start of a style is. */
        private fun plain(css: String): Int { if (css[0] != '.' && css[0] != '#') return 0; var i = 1; while (i < css.length && (css[i] in 'a'..'z' || css[i] in 'A'..'Z' || css[i] in '0'..'9' || css[i] == '_' || css[i] == '-')) i++; return if (i == 1) 0 else i }
        /** Where the hiding part of a line starts: ##, #@#, #?#, #$# or #%#. */
        private fun mark(line: String): Int { var i = line.indexOf('#'); while (i >= 0 && i < line.length - 1) { val c = line[i + 1]; if ((c == '#' || (c == '@' || c == '?' || c == '$' || c == '%') && line.indexOf('#', i + 1).let { it in i + 2..i + 4 }) && (i == 0 || line[i - 1] != '/')) return i; i = line.indexOf('#', i + 1) }; return -1 }
        /** The end of the host in a line that is nothing but `||host^`, negative with `$third-party`, or 0. */
        private fun whole(line: String): Int { if (!line.startsWith("||")) return 0; var i = 2; while (i < line.length && (line[i] in 'a'..'z' || line[i] in '0'..'9' || line[i] == '.' || line[i] == '-')) i++; return if (i == 2 || i == line.length || line[i] != '^') 0 else if (i == line.length - 1) i else if (line.length - i == 13 && line.endsWith("^\$third-party") || line.length - i == 4 && line.endsWith("^\$3p")) -i else 0 }
        fun hash(s: String): Long { var h = -3750763034362895579L; for (c in s) { h = h xor c.code.toLong(); h *= 1099511628211L }; return h }
        /** a.b.c → a.b.c, b.c, c */
        fun ends(host: String): List<String> { val out = ArrayList<String>(4); var at = 0; while (true) { out += host.substring(at); at = host.indexOf('.', at) + 1; if (at == 0) return out } }
        private fun word(c: Char) = c in 'a'..'z' || c in '0'..'9' || c == '%'
        private val common = setOf("https", "http", "www", "com", "net", "org", "js", "html", "php", "jpg", "png", "gif", "script", "scripts", "static", "assets", "images", "img", "api")
        /** The longest whole word of a rule. Only links that have it need a closer look. */
        internal fun token(rule: String): Int { val t = rule.lowercase(); var best = ""; var i = 0; while (i < t.length) { if (!word(t[i])) { i++; continue }; var e = i; while (e < t.length && word(t[e])) e++; val before = if (i == 0) false else t[i - 1] != '*'; val after = if (e == t.length) false else t[e] != '*'; val w = t.substring(i, e); if (before && after && w.length > 1 && (best.isEmpty() || (w !in common && (best in common || w.length > best.length)))) best = w; i = e }; return best.hashCode() }
        internal fun marks(low: String): IntArray { val out = LinkedHashSet<Int>(); var i = 0; while (i < low.length) { if (!word(low[i])) { i++; continue }; var e = i; while (e < low.length && word(low[e])) e++; if (e - i > 1) out += low.substring(i, e).hashCode(); i = e }; out += 0; return out.toIntArray() }
        private fun gap(c: Char) = !(c.isLetterOrDigit() || c == '_' || c == '-' || c == '.' || c == '%')
        /** `*` is anything, `^` a separator, `|` an end and `||` the start of a host. */
        internal fun matches(rule: String, link: String, host: String): Boolean {
            var r = rule; val stop = r.endsWith("|") && r.length > 1 && !r.endsWith("||"); if (stop) r = r.dropLast(1)
            if (r.startsWith("||")) { r = r.substring(2); val start = link.indexOf("://") + 3; if (start < 3) return false; val from = link.indexOf(host, start).coerceAtLeast(start); var at = from; while (true) { if (glob(r, 0, link, at, stop)) return true; val dot = link.indexOf('.', at); if (dot < 0 || dot >= from + host.length) return false; at = dot + 1 } }
            if (r.startsWith("|")) return glob(r.substring(1), 0, link, 0, stop)
            r = r.trimStart('*'); if (r.isEmpty()) return true; for (at in 0..link.length) if ((at == link.length || r[0] == '^' || r[0] == link[at]) && glob(r, 0, link, at, stop)) return true; return false
        }
        private fun glob(r: String, from: Int, s: String, at: Int, stop: Boolean): Boolean { var i = from; var j = at; while (i < r.length) { when (val c = r[i]) { '*' -> { while (i < r.length && r[i] == '*') i++; if (i == r.length) return true; for (k in j..s.length) if (glob(r, i, s, k, stop)) return true; return false }; '^' -> if (j == s.length) return r.substring(i).all { it == '^' || it == '*' } else if (!gap(s[j])) return false; else -> if (j >= s.length || s[j] != c) return false }; i++; j++ }; return !stop || j == s.length }

        private fun read(kind: Kind, whole: String): Read? {
        val good = whole.startsWith("@@"); var text = if (good) whole.substring(2) else whole; var types = 0; var no = 0; var third = 0; val on = ArrayList<String>(); val off = ArrayList<String>(); var exact = false; val quiet = ArrayList<String>(); var window = false; val cut = text.lastIndexOf('$')
        if (cut >= 0 && cut < text.length - 1 && !text.endsWith("/")) { val options = text.substring(cut + 1); text = text.substring(0, cut); for (o in options.split(',')) { val not = o.startsWith("~"); val name = o.removePrefix("~").substringBefore('=').lowercase()
            val t = when (name) { "script" -> Ask.SCRIPT; "image" -> Ask.PICTURE; "stylesheet", "css" -> Ask.STYLE; "xmlhttprequest", "xhr", "other" -> Ask.DATA or Ask.OTHER; "subdocument", "frame" -> Ask.FRAME; "media", "object" -> Ask.MEDIA; "font" -> Ask.FONT; "all" -> Ask.ALL; else -> 0 }
            when { t != 0 -> if (not) no = no or t else types = types or t; name == "third-party" || name == "3p" -> third = if (not) -1 else 1; name == "1p" -> third = if (not) 1 else -1; name == "match-case" -> exact = true; name == "important" -> Unit; name == "ping" || name == "websocket" -> if (!not && options.split(',').none { it in setOf("script", "image", "xmlhttprequest", "subdocument", "stylesheet") }) return null
                name == "domain" || name == "from" -> for (d in o.substringAfter('=').lowercase().split('|')) if (d.startsWith("~")) off += d.substring(1) else on += d
                good && !not && name in setOf("document", "doc", "elemhide", "ehide", "generichide", "ghide") -> quiet += name; name == "document" || name == "doc" || name == "popup" -> if (!not) window = true; else -> return null } } }
        if (window && types == 0 && no == 0 && quiet.isEmpty()) return null; if (text.startsWith("/") && text.endsWith("/") && text.length > 2) return null
        val all = if (types > 0) types else if (no != 0) Ask.ALL and no.inv() else Ask.ALL; val rule = Rule(if (exact) text else text.lowercase(), kind, all, third, on, off, exact); if (quiet.isEmpty() && rule.text.isEmpty() && on.isEmpty()) return null; return Read(rule, good, quiet, quiet.isEmpty() || types > 0)
        }

        /** Sorts the lists into one piece. */
        fun pack(lists: List<Pair<Kind, BufferedReader>>): ByteArray {
            class Table { var keys = LongArray(1024); var values = IntArray(1024); var n = 0; fun add(k: Long, v: Int) { if (n == keys.size) { keys = keys.copyOf(n * 2); values = values.copyOf(n * 2) }; keys[n] = k; values[n++] = v } }
            val all = Array(T) { Table() }; val blob = ByteArrayOutputStream(3 shl 20); val hosts = HashSet<Long>(120_000)
            fun put(t: Int, k: Long, kind: Kind, text: String) { all[t].add(k, blob.size()); val s = text.toByteArray(); blob.write(kind.ordinal); val n = s.size; blob.write(n ushr 24); blob.write(n ushr 16); blob.write(n ushr 8); blob.write(n); blob.write(s, 0, n) }
            fun hide(kind: Kind, line: String): Boolean { val at = mark(line); if (at < 0) return false; val good = line.startsWith("#@#", at); if (!good && !line.startsWith("##", at)) return true
                val css = line.substring(at + if (good) 3 else 2); if (css.isEmpty() || css[0] == '^' || css[0] == '+' && css.startsWith("+js") || ':' in css && strange.any { it in css } || '{' in css) return true
                val names = if (at == 0) emptyList() else line.substring(0, at).lowercase().split(',').filter { it.isNotEmpty() }; if (good) { for (n in names.ifEmpty { listOf("") }) put(SHOW_ON, hash(n), kind, css); return true }
                for (n in names) if (n[0] == '~') put(SHOW_ON, hash(n.substring(1)), kind, css) else put(HIDE_ON, hash(n), kind, css)
                if (names.all { it[0] == '~' }) { val n = plain(css); if (n > 1 && ',' !in css) put(HIDE_NAME, hash(css.substring(0, n)), kind, css) else put(HIDE_ALL, 0, kind, css) }; return true }
            for ((kind, from) in lists) from.use { r -> while (true) { val line = (r.readLine() ?: break).trim(); if (line.isEmpty() || line[0] == '!' || line[0] == '[') continue
                val n = whole(line); if (n != 0) { val h = hash(line.substring(2, if (n > 0) n else -n)); if (hosts.add(if (n > 0) h else h xor 1)) all[if (n > 0) ANY else OTHER].add(h, kind.ordinal) } else if (!hide(kind, line)) { val e = read(kind, line) ?: continue; if (e.quiet.isNotEmpty()) put(CALM, 0, kind, line); if (e.blocks) put(if (e.good) ALLOW else BLOCK, token(e.rule.text).toLong(), kind, line) } } }
            val head = 4 + T * 8 + 4; val out = ByteBuffer.allocate(head + all.sumOf { it.n } * 12 + blob.size()); out.putInt(FORM); var at = head; for (t in all) { out.putInt(at); out.putInt(t.n); at += t.n * 12 }; out.putInt(at)
            for (t in all) for (i in (0 until t.n).sortedBy { t.keys[it] }) { out.putLong(t.keys[i]); out.putInt(t.values[i]) }; out.put(blob.toByteArray()); return out.array()
        }
        /** What [pack] made, or null if it is from another version. */
        fun open(b: ByteBuffer): Filters? = if (b.limit() < 4 + T * 8 + 4 || b.getInt(0) != FORM) null else Filters(b)
        fun read(lists: List<Pair<Kind, BufferedReader>>) = open(ByteBuffer.wrap(pack(lists)))!!
    }
}
