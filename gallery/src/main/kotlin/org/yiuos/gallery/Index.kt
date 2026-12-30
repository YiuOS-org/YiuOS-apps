package org.yiuos.gallery

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.nio.ByteBuffer

/** Remembers what the phone saw in each photo, so that it has to look only once. */
class Index(context: Context, name: String?) : SQLiteOpenHelper(context, name, null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE photos (path TEXT PRIMARY KEY, at INTEGER, size INTEGER, town TEXT, color TEXT, things TEXT, hash INTEGER, sharp REAL, faced INTEGER)")
        db.execSQL("CREATE TABLE faces (id INTEGER PRIMARY KEY, photo TEXT, l REAL, t REAL, r REAL, b REAL, sign BLOB, person INTEGER)"); db.execSQL("CREATE INDEX of ON faces (photo)")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit

    class Row(val at: Long, val size: Long, val seen: Seen, val faced: Boolean)
    fun rows(): Map<String, Row> { val out = HashMap<String, Row>(); readableDatabase.rawQuery("SELECT * FROM photos", null).use { while (it.moveToNext()) out[it.getString(0)] = Row(it.getLong(1), it.getLong(2), Seen(it.getString(3), it.getString(4), it.getString(5).split('|').filter(String::isNotEmpty), it.getLong(6), it.getFloat(7)), it.getInt(8) == 1) }; return out }
    fun put(photo: Photo, seen: Seen, faced: Boolean) { writableDatabase.insertWithOnConflict("photos", null, ContentValues().apply { put("path", photo.path); put("at", photo.at); put("size", photo.size); put("town", seen.town); put("color", seen.color); put("things", seen.things.joinToString("|")); put("hash", seen.hash); put("sharp", seen.sharp); put("faced", if (faced) 1 else 0) }, SQLiteDatabase.CONFLICT_REPLACE) }

    fun faces(): List<Face> { val out = ArrayList<Face>(); readableDatabase.rawQuery("SELECT * FROM faces ORDER BY id", null).use { while (it.moveToNext()) { val bytes = ByteBuffer.wrap(it.getBlob(6)).asFloatBuffer(); out += Face(it.getString(1), Box(it.getFloat(2), it.getFloat(3), it.getFloat(4), it.getFloat(5)), FloatArray(bytes.remaining()).also(bytes::get), it.getLong(0), it.getLong(7)) } }; return out }
    /** How many photos show this person. */
    fun photosOf(person: Long): Int = readableDatabase.rawQuery("SELECT COUNT(DISTINCT photo) FROM faces WHERE person = ?", arrayOf("$person")).use { if (it.moveToFirst()) it.getInt(0) else 0 }
    fun put(face: Face) { writableDatabase.insertWithOnConflict("faces", null, ContentValues().apply { put("id", face.id); put("photo", face.photo); put("l", face.box.left); put("t", face.box.top); put("r", face.box.right); put("b", face.box.bottom); put("sign", ByteBuffer.allocate(face.sign.size * 4).apply { asFloatBuffer().put(face.sign) }.array()); put("person", face.person) }, SQLiteDatabase.CONFLICT_REPLACE) }
    fun persons(all: Map<Long, Long>) = together { for ((face, person) in all) execSQL("UPDATE faces SET person = ? WHERE id = ?", arrayOf(person, face)) }
    fun noFaces() = together { execSQL("DELETE FROM faces"); execSQL("UPDATE photos SET faced = 0") }

    fun drop(paths: Collection<String>) = together { for (path in paths) { execSQL("DELETE FROM photos WHERE path = ?", arrayOf(path)); execSQL("DELETE FROM faces WHERE photo = ?", arrayOf(path)) } }
    fun moved(paths: Map<String, String>) = together { for ((from, to) in paths) { execSQL("UPDATE OR REPLACE photos SET path = ? WHERE path = ?", arrayOf(to, from)); execSQL("UPDATE faces SET photo = ? WHERE photo = ?", arrayOf(to, from)) } }
    private inline fun together(act: SQLiteDatabase.() -> Unit) = writableDatabase.run { beginTransaction(); try { act(); setTransactionSuccessful() } finally { endTransaction() } }
}
