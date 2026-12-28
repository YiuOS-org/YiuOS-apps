package org.yiuos.files

import org.yiuos.shared.disk.*
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.text.Normalizer
import java.util.zip.ZipInputStream

/** Without accents and capitals, letter by letter, so that places stay the same. */
fun fold(text: String): String = String(CharArray(text.length) { i -> val c = text[i]; if (c < '\u0080') c.lowercaseChar() else Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0].lowercaseChar().let { if (it == 'ς') 'σ' else it } })

/** What is written inside a file. Pages are divided by a form feed. */
class Reader(private val disk: Disk, private val cache: File) {
    fun knows(entry: Entry) = !entry.folder && (entry.ending in Entry.texts && entry.size < 2_000_000 || entry.kind == Kind.Pdf && entry.size < 60_000_000 || entry.ending in zipped && entry.size < 30_000_000)
    fun text(entry: Entry): String? = try { when { entry.kind == Kind.Pdf -> pdf(entry.path); entry.ending in zipped -> letter(entry.path); else -> disk.read(entry.path).use { it.readBytes() }.let(::decode).let { if (entry.ending.startsWith("htm")) strip(it) else it } } } catch (_: IOException) { null } catch (_: RuntimeException) { null } catch (_: OutOfMemoryError) { null }

    private fun pdf(path: String): String = disk.read(path).use { from ->
        PDDocument.load(from, "", null, null, MemoryUsageSetting.setupMixed(8_000_000).setTempDir(cache)).use { all -> val out = StringBuilder(); val reader = PDFTextStripper(); for (page in 1..minOf(all.numberOfPages, 300)) { reader.startPage = page; reader.endPage = page; if (page > 1) out.append('\u000C'); out.append(reader.getText(all).trim()); if (out.length > MOST) break }; out.take(MOST).toString() }
    }
    /** Word and LibreOffice files are ZIP archives with the text in one of their parts. */
    private fun letter(path: String): String? = ZipInputStream(disk.read(path).buffered()).use { all -> while (true) { val part = all.nextEntry ?: return null; if (part.name == "word/document.xml" || part.name == "content.xml") return strip(all.most(12_000_000).decodeToString()) }; @Suppress("UNREACHABLE_CODE") null }
    private fun InputStream.most(count: Int): ByteArray { val out = java.io.ByteArrayOutputStream(); val part = ByteArray(1 shl 16); while (out.size() < count) { val size = read(part); if (size < 0) break; out.write(part, 0, size) }; return out.toByteArray() }

    companion object {
        const val MOST = 400_000; private val zipped = setOf("docx", "odt")
        fun decode(bytes: ByteArray): String { if (bytes.size > 1 && bytes[0] == (-1).toByte() && bytes[1] == (-2).toByte()) return String(bytes, Charsets.UTF_16); val text = bytes.decodeToString(); return (if ('\uFFFD' in text) String(bytes, charset("windows-1253")) else text).removePrefix("\uFEFF").take(MOST) }
        fun strip(xml: String): String = xml.replace(Regex("(?is)<(script|style)\\b.*?</\\1>"), "").replace(Regex("</(w:p|text:p|text:h|p|div|li|h\\d|tr)>|<br ?/?>"), "\n").replace(Regex("<[^>]*>"), "").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&nbsp;", " ").replace("&amp;", "&").replace(Regex("[ \\t]+"), " ").replace(Regex("\\n\\s+"), "\n").trim().take(MOST)
    }
}

/** A place in a text: its page, when there is more than one, and some words around it. */
data class Found(val page: Int, val around: String)
fun around(text: String, asked: String): Found? { val at = fold(text).indexOf(fold(asked)); if (at < 0) return null; val from = (at - 18).coerceAtLeast(0).let { if (it == 0) 0 else text.indexOf(' ', it).let { s -> if (s in 0 until at) s + 1 else it } }; val to = (at + asked.length + 26).coerceAtMost(text.length); return Found(if ('\u000C' in text) text.take(at).count { it == '\u000C' } + 1 else 0, (if (from > 0) "…" else "") + text.substring(from, to).replace(Regex("\\s+"), " ").trim() + if (to < text.length) "…" else "") }

/** Remembers the words of all files, so that each file is read only once. */
class Words(context: Context, name: String? = "words") : SQLiteOpenHelper(context, name, null, 1) {
    override fun onCreate(db: SQLiteDatabase) { db.execSQL("CREATE TABLE words (path TEXT PRIMARY KEY, size INTEGER, at INTEGER, text TEXT, plain TEXT)") }
    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) = Unit
    fun known(): Map<String, Pair<Long, Long>> = readableDatabase.rawQuery("SELECT path, size, at FROM words", null).use { all -> buildMap { while (all.moveToNext()) put(all.getString(0), all.getLong(1) to all.getLong(2)) } }
    fun put(entry: Entry, text: String) { writableDatabase.insertWithOnConflict("words", null, ContentValues().apply { put("path", entry.path); put("size", entry.size); put("at", entry.at); put("text", text); put("plain", fold(text)) }, SQLiteDatabase.CONFLICT_REPLACE) }
    fun drop(paths: Collection<String>) { val db = writableDatabase; db.beginTransaction(); try { for (path in paths) db.delete("words", "path = ?", arrayOf(path)); db.setTransactionSuccessful() } finally { db.endTransaction() } }
    fun find(asked: String): Map<String, Found> = try { readableDatabase.rawQuery("SELECT path, substr(text, max(1, instr(plain, ?1) - 60), 200), length(substr(plain, 1, instr(plain, ?1))) - length(replace(substr(plain, 1, instr(plain, ?1)), char(12), '')), instr(plain, char(12)) FROM words WHERE instr(plain, ?1) > 0 LIMIT 200", arrayOf(fold(asked))).use { all -> buildMap { while (all.moveToNext()) { val piece = all.getString(1); around(piece.replace('\u000C', ' '), asked)?.let { put(all.getString(0), Found(if (all.getInt(3) > 0) all.getInt(2) + 1 else 0, it.around)) } } } } } catch (_: SQLiteException) { emptyMap() }
}
