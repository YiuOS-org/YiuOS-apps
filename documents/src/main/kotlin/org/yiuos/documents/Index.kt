package org.yiuos.documents

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import org.yiuos.shared.fold

/** A page with the words that were looked for. [row] counts the lines before them. */
class Found(val path: String, val page: Int, val name: String, val scan: Boolean, val around: String, val row: Int, val often: Int)

/** The words of all documents, page by page, so that each file is read only once. It lies in this app only. */
class Index(context: Context, name: String? = "words") : SQLiteOpenHelper(context, name, null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE files (path TEXT PRIMARY KEY, size INTEGER, at INTEGER, pages INTEGER)")
        // [scan] is 1 for a page that is only a picture and was not read yet, and 2 when it was read.
        db.execSQL("CREATE TABLE pages (path TEXT, page INTEGER, name TEXT, scan INTEGER, text TEXT, plain TEXT, PRIMARY KEY (path, page))")
    }
    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) = Unit
    /** Path to size, date and pages. */
    fun known(): Map<String, Triple<Long, Long, Int>> = readableDatabase.rawQuery("SELECT path, size, at, pages FROM files", null).use { all -> buildMap { while (all.moveToNext()) put(all.getString(0), Triple(all.getLong(1), all.getLong(2), all.getInt(3))) } }

    private inline fun together(work: (SQLiteDatabase) -> Unit) { val db = writableDatabase; db.beginTransaction(); try { work(db); db.setTransactionSuccessful() } finally { db.endTransaction() } }
    /** [pages] are the words with a name for the place, if there is one. Null means a picture of a page. */
    fun put(item: Item, count: Int, pages: List<Pair<String, String?>>) = together { db ->
        db.delete("pages", "path = ?", arrayOf(item.path)); db.insertWithOnConflict("files", null, ContentValues().apply { put("path", item.path); put("size", item.size); put("at", item.at); put("pages", count) }, SQLiteDatabase.CONFLICT_REPLACE)
        // A row of the database must stay below 2 MB.
        pages.forEachIndexed { i, (name, text) -> if (text == null || text.isNotBlank()) { val some = text.orEmpty().take(300_000); db.insert("pages", null, ContentValues().apply { put("path", item.path); put("page", i); put("name", name); put("scan", if (text == null) 1 else 0); put("text", some); put("plain", fold(some)) }) } }
    }
    fun drop(paths: Collection<String>) = together { db -> for (path in paths) for (table in listOf("files", "pages")) db.delete(table, "path = ?", arrayOf(path)) }
    fun scans(): List<Pair<String, Int>> = readableDatabase.rawQuery("SELECT path, page FROM pages WHERE scan = 1", null).use { all -> buildList { while (all.moveToNext()) add(all.getString(0) to all.getInt(1)) } }
    fun read(path: String, page: Int, text: String) { writableDatabase.update("pages", ContentValues().apply { put("scan", 2); put("text", text); put("plain", fold(text)) }, "path = ? AND page = ?", arrayOf(path, "$page")) }
    /** The words of a page that was a picture. */
    fun scan(path: String, page: Int): String? = readableDatabase.rawQuery("SELECT text FROM pages WHERE path = ? AND page = ? AND scan = 2", arrayOf(path, "$page")).use { if (it.moveToFirst()) it.getString(0) else null }

    fun find(asked: String): List<Found> = try { readableDatabase.rawQuery("SELECT path, page, name, scan, text, plain FROM pages WHERE instr(plain, ?) > 0 ORDER BY path, page LIMIT 1500", arrayOf(fold(asked))).use { all -> buildList { val word = fold(asked); while (all.moveToNext()) { val text = all.getString(4); val plain = all.getString(5); val at = plain.indexOf(word); if (at < 0) continue; var often = 0; var next = at; while (next >= 0 && often < 1000) { often++; next = plain.indexOf(word, next + word.length) }
        add(Found(all.getString(0), all.getInt(1) + 1, all.getString(2).orEmpty(), all.getInt(3) == 2, around(text, at, word.length), text.substring(0, at).count { it == '\n' }, often)) } } } } catch (_: SQLiteException) { emptyList() }

    companion object {
        fun around(text: String, at: Int, long: Int): String { var from = (at - 24).coerceAtLeast(0); if (from > 0) from = text.indexOfAny(charArrayOf(' ', '\n'), from).let { if (it in 0 until at) it + 1 else from }; val to = (at + long + 40).coerceAtMost(text.length); val end = if (to < text.length) text.lastIndexOfAny(charArrayOf(' ', '\n'), to).let { if (it > at + long) it else to } else to; return text.substring(from, end).replace(Regex("\\s+"), " ").trim() }
    }
}
