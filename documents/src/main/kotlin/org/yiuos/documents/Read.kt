package org.yiuos.documents

import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.zip.ZipException
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.math.roundToLong

/** Goes through XML and HTML tag by tag. It never opens anything a file points to. */
class Tags(private val all: String) {
    /** The tag, without the part before a colon. */ var name = ""; private set
    var closes = false; private set
    /** Closed at once, like <br/>. */ var single = false; private set
    var text = ""; private set
    private var at = 0; private var from = 0; private var to = 0

    /** False at the end. Afterwards either [text] is not empty or it is a tag. */
    fun next(): Boolean {
        while (at < all.length) {
            if (all[at] != '<') { val end = all.indexOf('<', at).let { if (it < 0) all.length else it }; text = plain(all.substring(at, end)); at = end; name = ""; return true }
            if (all.startsWith("<!--", at)) { at = all.indexOf("-->", at + 4).let { if (it < 0) all.length else it + 3 }; continue }
            if (all.startsWith("<![CDATA[", at)) { val end = all.indexOf("]]>", at).let { if (it < 0) all.length else it }; text = all.substring(minOf(at + 9, end), end); at = minOf(end + 3, all.length); name = ""; if (text.isEmpty()) continue; return true }
            if (all.startsWith("<!", at) || all.startsWith("<?", at)) { at = all.indexOf('>', at).let { if (it < 0) all.length else it + 1 }; continue }
            var end = at + 1; var quote = ' '; while (end < all.length) { val c = all[end]; if (quote != ' ') { if (c == quote) quote = ' ' } else if (c == '"' || c == '\'') quote = c else if (c == '>') break; end++ }
            closes = all.getOrNull(at + 1) == '/'; val start = at + if (closes) 2 else 1; var stop = start; while (stop < end && !all[stop].isWhitespace() && all[stop] != '/') stop++
            name = all.substring(minOf(start, stop), stop).substringAfterLast(':'); from = stop; to = minOf(end, all.length); single = !closes && end > at && all[end - 1] == '/'; at = minOf(end + 1, all.length); text = ""
            if (name.isEmpty()) continue; return true
        }
        return false
    }
    /** What a tag says about itself. The name may leave out the part before a colon. */
    fun has(key: String): String? {
        var i = from; while (i < to) {
            while (i < to && (all[i].isWhitespace() || all[i] == '/')) i++; val start = i; while (i < to && all[i] != '=' && !all[i].isWhitespace() && all[i] != '/') i++; val word = all.substring(start, i); while (i < to && all[i].isWhitespace()) i++
            if (i >= to || all[i] != '=') { if (word.isEmpty()) return null; continue }
            i++; while (i < to && all[i].isWhitespace()) i++; if (i >= to) return null; val quote = all[i]; val end: Int; val value: String
            if (quote == '"' || quote == '\'') { end = all.indexOf(quote, i + 1).let { if (it < 0 || it > to) to else it }; value = all.substring(i + 1, maxOf(end, i + 1)); i = end + 1 } else { var e = i; while (e < to && !all[e].isWhitespace()) e++; value = all.substring(i, e); i = e }
            if (word == key || word.substringAfterLast(':') == key) return plain(value)
        }
        return null
    }
    /** Jumps behind the end of the tag that was just opened. */
    fun skip() { if (single) return; val what = name; var deep = 1; while (deep > 0 && next()) if (name == what) { if (closes) deep-- else if (!single) deep++ } }

    companion object {
        private val names = mapOf("lt" to "<", "gt" to ">", "amp" to "&", "quot" to "\"", "apos" to "'", "nbsp" to " ", "shy" to "", "mdash" to "—", "ndash" to "–", "hellip" to "…", "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”", "laquo" to "«", "raquo" to "»", "euro" to "€", "copy" to "©", "eacute" to "é", "egrave" to "è", "agrave" to "à", "ccedil" to "ç", "ouml" to "ö", "uuml" to "ü", "auml" to "ä", "szlig" to "ß", "deg" to "°", "middot" to "·", "bull" to "•", "times" to "×")
        private val signs = Regex("&(#[xX]?[0-9a-fA-F]+|\\w+);")
        fun plain(text: String) = if ('&' !in text) text else signs.replace(text) { m -> val it = m.groupValues[1]; if (it[0] != '#') names[it] ?: m.value else try { String(Character.toChars(if (it[1] in "xX") it.drop(2).toInt(16) else it.drop(1).toInt())) } catch (_: IllegalArgumentException) { "" } }
    }
}

/** Collects words with their looks into pieces. */
private class Sheaf(private val keeps: Boolean) {
    val pieces = ArrayList<Piece>(); private val text = StringBuilder(); private val looks = ArrayList<Look>(); var bold = 0; var slant = 0; var level = 0; var bullet = ""
    /** [meant] spaces stay, even many of them. */
    fun add(more: String, meant: Boolean = false) {
        val new = if (keeps || meant) more else more.replace(Regex("[ \\t\\r\\n]+"), " ").let { if (text.isEmpty() || text.last() == ' ' || text.last() == '\n') it.trimStart(' ') else it }; if (new.isEmpty()) return
        val from = text.length; text.append(new); if (bold > 0 || slant > 0) { val last = looks.lastOrNull(); if (last != null && last.to == from && last.bold == bold > 0 && last.slant == slant > 0) looks[looks.lastIndex] = last.copy(to = text.length) else looks += Look(from, text.length, bold > 0, slant > 0) }
    }
    fun line() { if (!keeps) while (text.endsWith(' ')) text.setLength(text.length - 1); if (text.isNotEmpty()) text.append('\n') }
    /** The piece ends here. */
    fun end(): String { val long = text.toString().trimEnd(); val said = long.trimStart(); val cut = long.length - said.length; if (said.isNotEmpty()) { pieces += Words(said, level, looks.mapNotNull { l -> l.copy(from = maxOf(l.from - cut, 0), to = minOf(l.to - cut, said.length)).takeIf { it.to > it.from } }, bullet); bullet = "" }; text.setLength(0); looks.clear(); return said }
    /** Everything since [from] as the words of a cell. */
    fun cell(from: Int): String { end(); val said = pieces.subList(from, pieces.size).joinToString("\n") { it.words }; while (pieces.size > from) pieces.removeAt(pieces.lastIndex); return said }
}

/** Reads the files of Word, Excel, OpenDocument, books and texts. What cannot be read ends in an [IOException] that says why. */
object Read {
    private const val MOST = 60_000_000; private const val OLD = "This is an old Word or Excel file from before 2007. Save it as a new one on a computer to read it here"
    private const val SECRET = "This file has a password. Only PDF files with a password can be opened here"

    private fun ZipFile.bytes(name: String, most: Int = MOST): ByteArray? { val part = getEntry(name) ?: return null; if (part.size > most) throw IOException("This file is too large to read here"); return getInputStream(part).use { from -> val out = java.io.ByteArrayOutputStream(); val some = ByteArray(1 shl 16); while (true) { val n = from.read(some); if (n < 0) break; out.write(some, 0, n); if (out.size() > most) throw IOException("This file is too large to read here") }; out.toByteArray() } }
    private fun ZipFile.words(name: String): String? = bytes(name)?.let(::decode)
    private fun <T> opened(file: File, read: (ZipFile) -> T): T {
        val head = ByteArray(4); file.inputStream().use { it.read(head) }; if (head[0] == 0xD0.toByte() && head[1] == 0xCF.toByte()) throw IOException(if (file.extension.length == 4) SECRET else OLD)
        return try { ZipFile(file).use(read) } catch (_: ZipException) { throw IOException("This file is damaged") } catch (_: IllegalArgumentException) { throw IOException("This file is damaged") }
    }
    /** Reads one part later, when a picture is on the screen. */
    private fun part(file: File): (String) -> ByteArray? = { name -> try { ZipFile(file).use { it.bytes(name, 40_000_000) } } catch (_: IOException) { null } }
    /** Greek files from old computers are often not UTF-8. */
    fun decode(bytes: ByteArray): String {
        if (bytes.size > 1 && (bytes[0] == (-1).toByte() && bytes[1] == (-2).toByte() || bytes[0] == (-2).toByte() && bytes[1] == (-1).toByte())) return String(bytes, Charsets.UTF_16)
        val text = bytes.decodeToString(); return (if ('\uFFFD' in text) String(bytes, charset("windows-1253")) else text).removePrefix("\uFEFF")
    }
    private fun beside(base: String, target: String): String { if (target.startsWith("/")) return target.drop(1); val way = base.substringBeforeLast('/', "").split('/').filter { it.isNotEmpty() }.toMutableList(); for (step in target.substringBefore('#').split('/')) when (step) { ".." -> way.removeLastOrNull(); ".", "" -> Unit; else -> way += step }; return way.joinToString("/") }
    private fun links(zip: ZipFile, name: String): Map<String, String> = buildMap { val tags = Tags(zip.words(name.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" } + "_rels/" + name.substringAfterLast('/') + ".rels") ?: return@buildMap); while (tags.next()) if (tags.name == "Relationship" && !tags.closes && tags.has("TargetMode") != "External") put(tags.has("Id") ?: continue, beside(name, tags.has("Target") ?: continue)) }

    // Word

    fun word(file: File): Doc = if (file.extension.lowercase() == "rtf") rtf(file) else opened(file) { zip -> if (zip.getEntry("word/document.xml") != null) docx(zip, file) else odt(zip, file) }

    private fun docx(zip: ZipFile, file: File): Doc {
        val levels = HashMap<String, Int>(); zip.words("word/styles.xml")?.let { all -> val tags = Tags(all); var id = ""; while (tags.next()) if (!tags.closes) when (tags.name) { "style" -> id = tags.has("styleId").orEmpty(); "name" -> { val name = tags.has("val").orEmpty().lowercase(); if (name == "title") levels[id] = 1 else if (name.startsWith("heading ")) name.drop(8).trim().toIntOrNull()?.let { levels[id] = it.coerceIn(1, 6) } } } }
        val counts = HashMap<String, List<String>>(); val lists = HashMap<String, String>(); zip.words("word/numbering.xml")?.let { all -> val tags = Tags(all); var id = ""; var num = ""; while (tags.next()) if (!tags.closes) when (tags.name) { "abstractNum" -> id = tags.has("abstractNumId").orEmpty(); "numFmt" -> counts[id] = counts[id].orEmpty() + tags.has("val").orEmpty(); "num" -> num = tags.has("numId").orEmpty(); "abstractNumId" -> lists[num] = tags.has("val").orEmpty() } }
        val links = links(zip, "word/document.xml"); val out = Sheaf(true); val tags = Tags(zip.words("word/document.xml") ?: throw IOException("This file is damaged")); val now = HashMap<String, Int>(); var deep = 0; val rows = ArrayList<ArrayList<String>>(); var cell = 0; var inText = false; var bold = false; var slant = false; var inLook = false; var list = ""; var step = 0
        fun on(tags: Tags) = tags.has("val") !in listOf("0", "false", "off")
        while (tags.next()) when (tags.name) {
            "" -> if (inText) { out.bold = if (bold) 1 else 0; out.slant = if (slant) 1 else 0; out.add(tags.text) }
            "t" -> inText = !tags.closes && !tags.single
            "del", "moveFrom", "Fallback", "instrText", "delText" -> if (!tags.closes) tags.skip()
            "p" -> if (tags.closes) { if (list.isNotEmpty() && list != "0") { val kind = counts[lists[list]]?.getOrNull(step) ?: "bullet"; out.bullet = if (kind == "bullet" || kind == "none") "•" else { val key = "$list $step"; now.keys.removeAll { it.startsWith("$list ") && it.substringAfter(' ').toInt() > step }; now[key] = (now[key] ?: 0) + 1; "${now[key]}." } }; out.end(); out.bullet = "" } else { out.level = 0; list = ""; step = 0 }
            "r" -> { bold = false; slant = false }
            "rPr" -> inLook = !tags.closes && !tags.single
            "b" -> if (inLook && !tags.closes) bold = on(tags); "i" -> if (inLook && !tags.closes) slant = on(tags)
            "pStyle" -> out.level = levels[tags.has("val")] ?: 0
            "ilvl" -> step = tags.has("val")?.toIntOrNull() ?: 0; "numId" -> list = tags.has("val").orEmpty()
            "tab" -> if (!tags.closes && !inLook && tags.has("val") == null) out.add("\t"); "br", "cr" -> if (!tags.closes) out.line(); "noBreakHyphen" -> if (!tags.closes) out.add("-")
            "blip" -> if (!tags.closes) links[tags.has("embed")]?.let { out.end(); out.pieces += Shown(it) }
            "tbl" -> if (tags.closes) { if (--deep == 0) { out.pieces += Table(rows.toList()); rows.clear() } } else if (!tags.single && deep++ == 0) out.end()
            "tr" -> if (!tags.closes && deep == 1) rows += ArrayList<String>()
            "tc" -> if (deep == 1) { if (tags.closes) rows.lastOrNull()?.add(out.cell(cell)) else cell = out.pieces.size }
        }
        out.end(); return Doc(out.pieces, open = part(file), chapters = heads(out.pieces))
    }

    private fun odt(zip: ZipFile, file: File): Doc {
        val out = Sheaf(false); val tags = Tags(zip.words("content.xml") ?: throw IOException("This file is damaged")); val looks = HashMap<String, Pair<Boolean, Boolean>>(); var style = ""; val spans = ArrayList<Pair<Boolean, Boolean>>(); var body = false; var deep = 0; val rows = ArrayList<ArrayList<String>>(); var cell = 0; var list = 0; val open = HashSet<String>()
        while (tags.next()) when (tags.name) {
            "" -> if (body && open.isNotEmpty()) out.add(tags.text)
            "style" -> if (!tags.closes) style = tags.has("name").orEmpty(); "text-properties" -> if (!tags.closes) looks[style] = (tags.has("fo:font-weight") == "bold") to (tags.has("fo:font-style") == "italic")
            "text" -> body = !tags.closes; "encrypted-data" -> throw IOException(SECRET)
            "tracked-changes", "annotation", "note", "sequence-decls" -> if (!tags.closes) tags.skip()
            "p", "h" -> if (tags.closes || tags.single) { open -= "p"; out.end(); spans.clear(); out.bold = 0; out.slant = 0 } else { open += "p"; out.level = if (tags.name == "h") tags.has("outline-level")?.toIntOrNull()?.coerceIn(1, 6) ?: 1 else 0; looks[tags.has("style-name")]?.let { spans += it; if (it.first) out.bold++; if (it.second) out.slant++ } }
            "span" -> if (tags.closes) spans.removeLastOrNull()?.let { if (it.first) out.bold--; if (it.second) out.slant-- } else if (!tags.single) { val it = looks[tags.has("style-name")] ?: (false to false); spans += it; if (it.first) out.bold++; if (it.second) out.slant++ }
            "s" -> if (!tags.closes) out.add(" ".repeat(tags.has("c")?.toIntOrNull()?.coerceIn(1, 200) ?: 1), true); "tab" -> if (!tags.closes) out.add("\t", true); "line-break" -> if (!tags.closes) out.line()
            "list-item" -> if (tags.closes) { out.bullet = ""; list-- } else { list++; out.bullet = "•" }
            "image" -> if (!tags.closes) tags.has("href")?.takeIf { !it.contains("://") }?.let { out.pieces += Shown(it.removePrefix("./")) }
            "table" -> if (tags.closes) { if (--deep == 0) { out.pieces += Table(rows.toList()); rows.clear() } } else if (body && !tags.single) deep++
            "table-row" -> if (!tags.closes && deep == 1) rows += ArrayList<String>()
            "table-cell" -> if (deep == 1) { if (tags.single) rows.lastOrNull()?.add("") else if (tags.closes) rows.lastOrNull()?.add(out.cell(cell)) else cell = out.pieces.size }
        }
        out.end(); return Doc(out.pieces, open = part(file), chapters = heads(out.pieces))
    }
    private fun heads(pieces: List<Piece>) = pieces.mapIndexedNotNull { i, it -> if (it is Words && it.level in 1..2) Chapter(it.text.replace('\n', ' '), i) else null }

    // Texts

    fun text(file: File): Doc {
        if (file.length() > 20_000_000) throw IOException("This text is too long to read here"); val all = decode(file.readBytes()).replace("\r\n", "\n").replace('\r', '\n')
        return when (file.extension.lowercase()) { "md", "markdown" -> marked(all); "htm", "html", "xhtml" -> page(all).let { Doc(it, chapters = heads(it)) }; "rtf" -> rtf(file); else -> Doc(all.split('\n').filter { it.isNotBlank() }.map { Words(it.trimEnd()) }) }
    }
    private fun marked(all: String): Doc {
        val out = ArrayList<Piece>(); val held = ArrayList<String>(); var bullet = ""
        fun look(text: String, level: Int = 0, dot: String = ""): Words { val clean = StringBuilder(); val looks = ArrayList<Look>(); var at = 0; for (m in Regex("(\\*\\*|__)(\\S(?:.*?\\S)?)\\1|(?<![\\w*])([*_])(\\S(?:.*?\\S)?)\\3(?![\\w*])|`([^`]+)`|!?\\[([^\\]]*)]\\(([^)]*)\\)", RegexOption.DOT_MATCHES_ALL).findAll(text)) { clean.append(text, at, m.range.first); val from = clean.length; val (_, bold, _, slant, code, link) = m.destructured; clean.append(bold + slant + code + link); if (bold.isNotEmpty() || slant.isNotEmpty()) looks += Look(from, clean.length, bold.isNotEmpty(), slant.isNotEmpty()); at = m.range.last + 1 }; clean.append(text, at, text.length); return Words(clean.toString(), level, looks, dot) }
        fun flush() { if (held.isNotEmpty()) out += look(held.joinToString(" "), dot = bullet); held.clear(); bullet = "" }
        for (line in all.split('\n')) { val it = line.trim(); val head = Regex("^(#{1,6}) +(.*?)#*$").matchEntire(it); val row = Regex("^([-*+]|\\d+[.)]) +(.*)$").matchEntire(it)
            when { it.isEmpty() -> flush(); head != null -> { flush(); out += look(head.groupValues[2].trim(), head.groupValues[1].length) }; Regex("^([-*_] ?){3,}$").matches(it) -> flush(); row != null -> { flush(); bullet = row.groupValues[1].let { b -> if (b[0].isDigit()) b.dropLast(1) + "." else "•" }; held += row.groupValues[2] }; else -> held += it.removePrefix("> ") } }
        flush(); return Doc(out, chapters = heads(out))
    }
    /** [base] is where the page lies in its book. */
    private fun page(all: String, base: String = ""): List<Piece> {
        val out = Sheaf(false); val tags = Tags(all); val counts = ArrayList<Int>(); var deep = 0; val rows = ArrayList<ArrayList<String>>(); var cell = 0
        while (tags.next()) { val name = tags.name.lowercase(); when (name) {
            "" -> out.add(tags.text)
            "script", "style", "head", "title", "svg", "template" -> if (name == "svg") { while (!tags.closes || tags.name.lowercase() != "svg") { if (tags.name == "image" && !tags.closes) tags.has("href")?.let { out.pieces += Shown(beside(base, URLDecoder.decode(it.replace("+", "%2B"), "UTF-8"))) }; if (!tags.next()) break } } else if (!tags.closes) tags.skip()
            "br" -> out.line()
            "h1", "h2", "h3", "h4", "h5", "h6" -> { out.end(); out.level = if (tags.closes) 0 else name[1] - '0' }
            "p", "div", "section", "article", "blockquote", "header", "footer", "pre", "figure", "figcaption", "dt", "dd", "hr", "body" -> if (deep == 0 || name == "p") { val dot = out.bullet; out.end(); if (!tags.closes && out.pieces.isNotEmpty() && dot.isNotEmpty()) out.bullet = dot }
            "ul" -> { out.end(); if (tags.closes) counts.removeLastOrNull() else counts += -1 }; "ol" -> { out.end(); if (tags.closes) counts.removeLastOrNull() else counts += 0 }
            "li" -> { out.end(); out.bullet = if (tags.closes) "" else if ((counts.lastOrNull() ?: -1) < 0) "•" else "${++counts[counts.lastIndex]}." }
            "b", "strong" -> if (tags.closes) out.bold = maxOf(out.bold - 1, 0) else out.bold++; "i", "em", "cite" -> if (tags.closes) out.slant = maxOf(out.slant - 1, 0) else out.slant++
            "img" -> if (!tags.closes) tags.has("src")?.takeIf { base.isNotEmpty() && ':' !in it }?.let { out.end(); out.pieces += Shown(beside(base, URLDecoder.decode(it.replace("+", "%2B"), "UTF-8")), tags.has("alt").orEmpty()) }
            "table" -> if (tags.closes) { if (deep > 0 && --deep == 0) { out.end(); if (rows.any { it.isNotEmpty() }) out.pieces += Table(rows.toList()); rows.clear() } } else if (deep++ == 0) out.end()
            "tr" -> if (!tags.closes && deep == 1) rows += ArrayList<String>()
            "td", "th" -> if (deep == 1) { if (tags.closes) rows.lastOrNull()?.add(out.cell(minOf(cell, out.pieces.size))) else cell = out.pieces.size.also { out.end() } }
        } }
        out.end(); return out.pieces
    }
    private fun rtf(file: File): Doc {
        val all = String(file.readBytes(), Charsets.ISO_8859_1); if (!all.startsWith("{\\rtf")) throw IOException("This file is damaged"); var set = charset("windows-1252"); val out = Sheaf(true); val held = java.io.ByteArrayOutputStream(); class Group(var bold: Boolean, var slant: Boolean, var skips: Boolean, var after: Int)
        val groups = arrayListOf(Group(false, false, false, 1)); var i = 0; var drop = 0; fun now() = groups.last()
        fun flush() { if (held.size() > 0) { out.bold = if (now().bold) 1 else 0; out.slant = if (now().slant) 1 else 0; out.add(String(held.toByteArray(), set)); held.reset() } }
        fun put(text: String) { flush(); if (!now().skips) { out.bold = if (now().bold) 1 else 0; out.slant = if (now().slant) 1 else 0; out.add(text) } }
        while (i < all.length) { val c = all[i++]; when {
            c == '{' -> { flush(); val g = now(); groups += Group(g.bold, g.slant, g.skips, g.after) }; c == '}' -> { flush(); if (groups.size > 1) groups.removeAt(groups.lastIndex) }
            c == '\\' && i < all.length -> { val d = all[i]; if (d.isLetter()) {
                val start = i; while (i < all.length && all[i].isLetter()) i++; val word = all.substring(start, i); val from = i; if (i < all.length && all[i] == '-') i++; while (i < all.length && all[i].isDigit()) i++; val number = all.substring(from, i).toIntOrNull(); if (i < all.length && all[i] == ' ') i++
                when (word) { "b" -> { flush(); now().bold = number != 0 }; "i" -> { flush(); now().slant = number != 0 }; "plain" -> { flush(); now().bold = false; now().slant = false }; "par", "sect", "page", "row" -> { flush(); if (!now().skips) out.end() }; "line" -> { flush(); if (!now().skips) out.line() }; "tab", "cell" -> put("\t"); "uc" -> now().after = number ?: 1
                    "u" -> { put((number ?: 63).let { if (it < 0) it + 65536 else it }.toChar().toString()); drop = now().after }; "ansicpg" -> set = try { charset("windows-$number") } catch (_: IllegalArgumentException) { set }; "emdash" -> put("—"); "endash" -> put("–"); "lquote" -> put("‘"); "rquote" -> put("’"); "ldblquote" -> put("“"); "rdblquote" -> put("”"); "bullet" -> put("•")
                    "fonttbl", "colortbl", "stylesheet", "info", "pict", "header", "footer", "object", "listtable", "listoverridetable" -> now().skips = true; "bin" -> i = minOf(i + (number ?: 0), all.length) }
            } else { i++; when (d) { '\'' -> { val byte = all.substring(i, minOf(i + 2, all.length)).toIntOrNull(16) ?: 63; i = minOf(i + 2, all.length); if (drop > 0) drop-- else if (!now().skips) held.write(byte) }; '*' -> now().skips = true; '~' -> put(" "); '_' -> put("-"); '\n', '\r' -> { flush(); if (!now().skips) out.end() }; '{', '}', '\\' -> put(d.toString()) } } }
            c == '\n' || c == '\r' -> Unit
            drop > 0 -> drop--
            else -> if (!now().skips) held.write(c.code)
        } }
        flush(); out.end(); return Doc(out.pieces)
    }

    // Books

    fun book(file: File): Doc = opened(file) { zip ->
        val root = zip.words("META-INF/container.xml")?.let { all -> val tags = Tags(all); var way: String? = null; while (way == null && tags.next()) if (tags.name == "rootfile" && !tags.closes) way = tags.has("full-path"); way } ?: throw IOException("This is not a book")
        val tags = Tags(zip.words(root) ?: throw IOException("This book is damaged")); val files = HashMap<String, Pair<String, String>>(); val order = ArrayList<String>(); var title = ""; var by = ""; var cover = ""; var now = ""
        while (tags.next()) when (tags.name) { "" -> if (now == "title" && title.isEmpty()) title = tags.text.trim() else if (now == "creator" && by.isEmpty()) by = tags.text.trim(); "title", "creator" -> now = if (tags.closes) "" else tags.name
            "item" -> if (!tags.closes) { val id = tags.has("id").orEmpty(); files[id] = beside(root, URLDecoder.decode(tags.has("href").orEmpty().replace("+", "%2B"), "UTF-8")) to tags.has("media-type").orEmpty(); if (tags.has("properties")?.contains("cover-image") == true) cover = id }
            "itemref" -> if (!tags.closes) order += tags.has("idref").orEmpty(); "meta" -> if (!tags.closes && tags.has("name") == "cover" && cover.isEmpty()) cover = tags.has("content").orEmpty() }
        val pages = order.mapNotNull { files[it]?.first }; val shut = zip.words("META-INF/encryption.xml")?.let { all -> buildSet { val each = Tags(all); while (each.next()) if (each.name == "CipherReference" && !each.closes) each.has("URI")?.let(::add) } }.orEmpty()
        if (pages.any { it in shut }) throw IOException("This book is locked by the shop it is from. Only that shop's app can open it")
        val pieces = ArrayList<Piece>(); val chapters = ArrayList<Chapter>(); val names = contents(zip, files.values.map { it.first })
        for (name in pages) { val new = page(zip.words(name) ?: continue, name); if (new.isEmpty()) continue; val head = names[name] ?: (new.firstOrNull { it is Words && it.level in 1..3 } as Words?)?.text; if (head != null) chapters += Chapter(head.replace('\n', ' '), pieces.size); pieces += new }
        if (pieces.isEmpty()) throw IOException("There is nothing to read in this book"); Doc(pieces, title, by, chapters, files[cover]?.first, open = part(file))
    }
    /** The names of the chapters, by the page they start on. */
    private fun contents(zip: ZipFile, files: List<String>): Map<String, String> { val list = files.find { it.endsWith(".ncx") } ?: return emptyMap(); val tags = Tags(zip.words(list) ?: return emptyMap()); var name = ""; var inText = false; return buildMap { while (tags.next()) when (tags.name) { "" -> if (inText && tags.text.isNotBlank()) name = tags.text.trim(); "text" -> inText = !tags.closes; "content" -> if (!tags.closes && name.isNotEmpty()) putIfAbsent(beside(list, URLDecoder.decode(tags.has("src").orEmpty().replace("+", "%2B"), "UTF-8")), name) } } }

    // Sheets

    private const val ROWS = 20_000; private const val COLUMNS = 200
    fun sheets(file: File): List<Sheet> = if (file.extension.lowercase() in setOf("csv", "tsv")) listOf(csv(decode(file.readBytes()))) else opened(file) { zip -> if (zip.getEntry("xl/workbook.xml") != null) xlsx(zip) else ods(zip) }.ifEmpty { throw IOException("There is no sheet in this file") }

    private fun xlsx(zip: ZipFile): List<Sheet> {
        val strings = ArrayList<String>(); zip.words("xl/sharedStrings.xml")?.let { all -> val tags = Tags(all); val one = StringBuilder(); var on = false; while (tags.next()) when (tags.name) { "" -> if (on) one.append(tags.text); "t" -> on = !tags.closes && !tags.single; "rPh" -> if (!tags.closes) tags.skip(); "si" -> if (tags.closes || tags.single) { strings += one.toString(); one.setLength(0) } } }
        val own = HashMap<Int, String>(); val styles = ArrayList<String>(); var old = false; zip.words("xl/styles.xml")?.let { all -> val tags = Tags(all); var on = false; while (tags.next()) when (tags.name) { "numFmt" -> if (!tags.closes) own[tags.has("numFmtId")?.toIntOrNull() ?: -1] = tags.has("formatCode").orEmpty(); "cellXfs" -> on = !tags.closes; "xf" -> if (on && !tags.closes) { val id = tags.has("numFmtId")?.toIntOrNull() ?: 0; styles += own[id] ?: usual(id) } } }
        val links = links(zip, "xl/workbook.xml"); val list = ArrayList<Pair<String, String>>(); val book = Tags(zip.words("xl/workbook.xml")!!); while (book.next()) if (!book.closes) when (book.name) { "workbookPr" -> old = book.has("date1904") in setOf("1", "true"); "sheet" -> if (book.has("state") in setOf(null, "visible")) links[book.has("r:id")]?.let { list += book.has("name").orEmpty() to it } }
        return list.mapNotNull { (name, part) ->
            val tags = Tags(zip.words(part) ?: return@mapNotNull null); val rows = ArrayList<List<Cell>>(); var row = ArrayList<Cell>(); var column = 0; var kind = ""; var style = ""; var formula = ""; val value = StringBuilder(); var on = ""; var full = false
            while (!full && tags.next()) when (tags.name) {
                "" -> if (on == "f") formula += tags.text else if (on == "v" || on == "t") value.append(tags.text)
                "row" -> if (tags.closes || tags.single) { rows += row.dropLastWhile { it.text.isEmpty() }; if (rows.size >= ROWS) full = true } else { val at = (tags.has("r")?.toIntOrNull() ?: (rows.size + 1)).coerceAtMost(ROWS); while (rows.size < at - 1) rows += emptyList<Cell>(); row = ArrayList(); column = 0 }
                "c" -> { if (!tags.closes) { tags.has("r")?.let { place -> column = place.takeWhile { it.isLetter() }.fold(0) { sum, c -> sum * 26 + (c.uppercaseChar() - 'A' + 1) } - 1 }; kind = tags.has("t").orEmpty(); style = tags.has("s")?.toIntOrNull()?.let(styles::getOrNull).orEmpty(); formula = ""; value.setLength(0) }
                    if ((tags.closes || tags.single) && column in 0 until COLUMNS) { while (row.size < column) row += Cell(""); val raw = value.toString(); val number = raw.toDoubleOrNull().takeIf { kind.isEmpty() || kind == "n" }; row += Cell(when (kind) { "s" -> raw.trim().toIntOrNull()?.let(strings::getOrNull).orEmpty(); "b" -> if (raw.trim() == "1") "Yes" else "No"; else -> if (number != null) Numbers.show(number, style, old) else raw }, number, formula); column++ } }
                "f", "v", "t" -> on = if (tags.closes || tags.single) "" else tags.name; "rPh" -> if (!tags.closes) tags.skip()
            }
            Sheet(name, rows.dropLastWhile { it.isEmpty() })
        }
    }
    private fun usual(id: Int) = when (id) { 1 -> "0"; 2 -> "0.00"; 3, 37, 38 -> "#,##0"; 4, 39, 40 -> "#,##0.00"; 9 -> "0%"; 10 -> "0.00%"; 11 -> ""; in 14..17 -> "d/m/yyyy"; in 18..21 -> "h:mm"; 22 -> "d/m/yyyy h:mm"; 44 -> "#,##0.00"; in 45..47 -> "h:mm"; else -> "" }

    private fun ods(zip: ZipFile): List<Sheet> {
        val tags = Tags(zip.words("content.xml") ?: throw IOException("This file is damaged")); val out = ArrayList<Sheet>(); var name = ""; var rows = ArrayList<List<Cell>>(); var row = ArrayList<Cell>(); var often = 1; var wide = 1; var number: Double? = null; var formula = ""; val text = StringBuilder(); var on = false
        while (tags.next()) when (tags.name) {
            "" -> if (on) text.append(tags.text); "encrypted-data" -> throw IOException(SECRET); "annotation" -> if (!tags.closes) tags.skip()
            "table" -> if (tags.closes) out += Sheet(name, rows.dropLastWhile { it.isEmpty() }) else { name = tags.has("name").orEmpty(); rows = ArrayList() }
            "table-row" -> if (tags.closes || tags.single) { val kept = row.dropLastWhile { it.text.isEmpty() }; repeat(minOf(often, ROWS - rows.size).let { if (kept.isEmpty() && it > 1000) 0 else it }) { rows += kept }; row = ArrayList() } else { often = tags.has("number-rows-repeated")?.toIntOrNull() ?: 1; row = ArrayList() }
            "table-cell", "covered-table-cell" -> { if (!tags.closes) { wide = tags.has("number-columns-repeated")?.toIntOrNull() ?: 1; number = tags.has("value")?.toDoubleOrNull(); formula = tags.has("formula").orEmpty().substringAfter('=').replace(Regex("\\[[^.\\]]*\\.([^]:]+)(?::\\.([^]]+))?]")) { m -> m.groupValues[1] + if (m.groupValues[2].isEmpty()) "" else ":" + m.groupValues[2] }; text.setLength(0) }
                if (tags.closes || tags.single) repeat(minOf(wide, COLUMNS - row.size)) { row += Cell(text.toString().trim(), number, formula) } }
            "p" -> { on = !tags.closes && !tags.single; if (on && text.isNotEmpty()) text.append('\n') }; "s" -> if (!tags.closes) text.append(' ')
        }
        return out
    }
    private fun csv(all: String): Sheet {
        val first = all.lineSequence().firstOrNull().orEmpty(); val by = listOf(';', '\t', ',').maxBy { c -> first.count { it == c } }; val rows = ArrayList<List<Cell>>(); var row = ArrayList<Cell>(); val text = StringBuilder(); var quoted = false; var i = 0
        fun put() { val it = text.toString(); val plain = it.trim().replace(" ", ""); row += Cell(it, (if (by != ',' && Regex("-?[\\d.]*\\d,\\d+").matches(plain)) plain.replace(".", "").replace(',', '.') else plain).takeIf { p -> Regex("-?\\d+(\\.\\d+)?").matches(p) }?.toDoubleOrNull()); text.setLength(0) }
        while (i < all.length && rows.size < ROWS) { val c = all[i]; when { quoted -> if (c == '"') { if (all.getOrNull(i + 1) == '"') { text.append('"'); i++ } else quoted = false } else text.append(c); c == '"' && text.isEmpty() -> quoted = true; c == by -> put(); c == '\n' -> { put(); rows += row; row = ArrayList() }; c != '\r' -> text.append(c) }; i++ }
        if (text.isNotEmpty() || row.isNotEmpty()) { put(); rows += row }; return Sheet("Table", rows.map { it.take(COLUMNS) }.dropLastWhile { r -> r.all { it.text.isEmpty() } })
    }
}

/** Shows a number the way Excel was told to. */
private object Numbers {
    fun show(number: Double, style: String, old: Boolean): String {
        val bare = style.substringBefore(';').replace(Regex("\"[^\"]*\"|\\[(?![€$£])[^]]*]|\\\\."), ""); if (Regex("[dmyhs]", RegexOption.IGNORE_CASE).containsMatchIn(bare.replace("General", ""))) return date(number, bare.lowercase(), old)
        if ('%' in bare) return fixed(number * 100, bare) + "%"; val sign = bare.firstOrNull { it in "€$£" }; val it = if ('0' !in bare) usual(number) else fixed(number, bare); return if (sign == null) it else if (bare.indexOf(sign) < bare.indexOf('0')) "$sign$it" else "$it $sign"
    }
    private fun usual(number: Double): String = if (number == number.roundToLong().toDouble() && abs(number) < 1e15) number.roundToLong().toString() else java.math.BigDecimal(number).round(java.math.MathContext(10)).stripTrailingZeros().toPlainString()
    private fun fixed(number: Double, style: String): String = String.format(Locale.ENGLISH, "%" + (if (',' in style.substringBefore('.')) "," else "") + "." + style.substringAfter('.', "").takeWhile { it in "0#" }.length + "f", number)
    private fun date(number: Double, style: String, old: Boolean): String {
        val at = LocalDateTime.of(if (old) 1904 else 1899, if (old) 1 else 12, if (old) 1 else 30, 0, 0).plus((number * 86400).roundToLong(), ChronoUnit.SECONDS); val day = "%02d.%02d.%d".format(Locale.ENGLISH, at.dayOfMonth, at.monthValue, at.year); val time = "%02d:%02d".format(Locale.ENGLISH, at.hour, at.minute)
        val days = 'd' in style || 'y' in style; val hours = 'h' in style || 's' in style; return if (days && hours) "$day $time" else if (hours) time else day
    }
}
