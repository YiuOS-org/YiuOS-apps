package org.yiuos.store.core

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** An app that the Store installed, and where its updates come from. */
data class Record(val id: String, val source: String, val signer: String, val repo: String? = null, val release: Long = 0)

/** The app lists, kept on the phone. Searching them sends nothing. */
class Catalog(context: Context, private val phone: Phone, name: String? = "lists.db") : SQLiteOpenHelper(context, name, null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE source(id TEXT PRIMARY KEY, time INTEGER NOT NULL, sdk INTEGER, extra TEXT)")
        db.execSQL(
            "CREATE TABLE app(source TEXT, id TEXT, name TEXT, summary TEXT, icon TEXT, categories TEXT, " +
                "updated INTEGER, works INTEGER, json BLOB, PRIMARY KEY(source, id)) WITHOUT ROWID",
        )
        db.execSQL("CREATE TABLE installed(id TEXT PRIMARY KEY, source TEXT, signer TEXT, repo TEXT, release INTEGER)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit

    /** When the list was made, or 0 to read it all again, for example after an Android upgrade. */
    fun time(source: String): Long =
        readableDatabase.rawQuery("SELECT time FROM source WHERE id = ? AND sdk = ${phone.sdk}", arrayOf(source)).use { if (it.moveToFirst()) it.getLong(0) else 0 }

    fun extra(source: String): JSONObject? =
        readableDatabase.rawQuery("SELECT extra FROM source WHERE id = ?", arrayOf(source))
            .use { if (it.moveToFirst()) it.getString(0) else null }?.let(::JSONObject)

    fun rows(sources: Collection<String>): List<AppRow> {
        if (sources.isEmpty()) return emptyList()
        val out = ArrayList<AppRow>()
        readableDatabase.rawQuery(
            "SELECT source, id, name, summary, icon, categories, updated, works FROM app WHERE source IN (${sources.joinToString { "?" }})",
            sources.toTypedArray(),
        ).use {
            while (it.moveToNext()) out += AppRow(
                it.getString(0), it.getString(1), it.getString(2), it.getString(3), it.getString(4),
                it.getString(5).split('\n').filter(String::isNotEmpty), it.getLong(6), it.getInt(7) == 1,
            )
        }
        return out
    }

    fun app(source: String, id: String): App? = json(readableDatabase, source, id)?.let { App.parse(source, id, it) }

    internal fun json(db: SQLiteDatabase, source: String, id: String): JSONObject? =
        db.rawQuery("SELECT json FROM app WHERE source = ? AND id = ?", arrayOf(source, id)).use {
            if (!it.moveToFirst()) return null
            JSONObject(String(GZIPInputStream(it.getBlob(0).inputStream()).readBytes()))
        }

    internal fun put(db: SQLiteDatabase, source: String, id: String, json: JSONObject) {
        val row = App.row(source, id, json)
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(json.toString().toByteArray()) } }
        db.replaceOrThrow("app", null, ContentValues().apply {
            put("source", source); put("id", id); put("name", row.name); put("summary", row.summary)
            put("icon", row.icon); put("categories", row.categories.joinToString("\n"))
            put("updated", row.updated); put("works", if (Chooser.best(App.parse(source, id, json), phone) != null) 1 else 0); put("json", packed.toByteArray())
        })
    }

    internal fun finish(db: SQLiteDatabase, source: String, time: Long, extra: JSONObject?) {
        db.replaceOrThrow("source", null, ContentValues().apply {
            put("id", source); put("time", time); put("sdk", phone.sdk); put("extra", extra?.toString())
        })
    }

    fun records(): List<Record> = readableDatabase.rawQuery("SELECT id, source, signer, repo, release FROM installed", null).use {
        buildList { while (it.moveToNext()) add(Record(it.getString(0), it.getString(1), it.getString(2), it.getString(3), it.getLong(4))) }
    }

    fun remember(record: Record) {
        writableDatabase.replaceOrThrow("installed", null, ContentValues().apply {
            put("id", record.id); put("source", record.source); put("signer", record.signer)
            put("repo", record.repo); put("release", record.release)
        })
    }

    fun forget(id: String) { writableDatabase.delete("installed", "id = ?", arrayOf(id)) }
}
