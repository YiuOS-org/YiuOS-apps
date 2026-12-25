package org.yiuos.store.core

import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.security.MessageDigest

/** Brings the app lists up to date. After any failure the old list is still there, unchanged. */
class ListUpdater(private val catalog: Catalog, private val net: Net, private val folder: File) {

    /** True if the list changed. Throws StoreError if it could not be trusted, IOException without a connection. */
    fun update(source: Source): Boolean {
        val entry = signed(source, "entry")
        val time = entry.optLong("timestamp")
        val last = catalog.time(source.id)
        if (time < last || time <= 0) throw StoreError(SignedJar.DAMAGED)
        if (time == last) return false

        val change = entry.optJSONObject("diffs")?.optJSONObject("$last")
        val wanted = change ?: entry.optJSONObject("index") ?: throw StoreError(SignedJar.DAMAGED)
        val extra = if (source.id == Sources.MAKER) signed(source, "yiu") else null
        if (extra != null && extra.optLong("timestamp") != time) throw StoreError(SignedJar.DAMAGED)

        val file = fetch(source, wanted)
        try {
            store(source, file, time, onlyChanges = change != null, extra)
        } catch (e: StoreError) {
            throw e
        } catch (e: Exception) { // a file that is not a list
            throw StoreError(SignedJar.DAMAGED, e)
        } finally {
            file.delete()
        }
        return true
    }

    private fun signed(source: Source, name: String): JSONObject {
        val jar = File.createTempFile("entry", ".jar", folder)
        try {
            jar.writeBytes(net.bytes("${source.address}/$name.jar", 2_000_000))
            return SignedJar.read(jar, "$name.json", source.fingerprint)
        } finally {
            jar.delete()
        }
    }

    private fun fetch(source: Source, wanted: JSONObject): File {
        val name = wanted.optString("name")
        val size = wanted.optLong("size")
        if (!Regex("(/[A-Za-z0-9_-][A-Za-z0-9_.-]*)+\\.json").matches(name) || size !in 1..MAX_LIST) throw StoreError(SignedJar.DAMAGED)
        val file = File.createTempFile("list", ".json", folder)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            net.open(source.address + name).use { answer ->
                if (answer.code != 200) throw IOException("The list answered ${answer.code}")
                file.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = answer.body.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > size) throw StoreError(SignedJar.DAMAGED)
                        digest.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                    }
                }
            }
            if (total < size) throw IOException("The connection was cut")
            if (digest.digest().hex() != wanted.optString("sha256").lowercase()) throw StoreError(SignedJar.DAMAGED)
            return file
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    // The full lists are about 80 MB, so they are read one app at a time.
    private fun store(source: Source, file: File, time: Long, onlyChanges: Boolean, extra: JSONObject?) {
        val db = catalog.writableDatabase
        db.beginTransaction()
        try {
            if (!onlyChanges) db.delete("app", "source = ?", arrayOf(source.id))
            var listTime = 0L
            JsonReader(InputStreamReader(file.inputStream().buffered(), Charsets.UTF_8)).use { reader ->
                reader.objectOf { key ->
                    when (key) {
                        "repo" -> listTime = (reader.value() as JSONObject).optLong("timestamp")
                        "packages" -> reader.objectOf { id ->
                            val app = reader.value()
                            if (app !is JSONObject) {
                                db.delete("app", "source = ? AND id = ?", arrayOf(source.id, id))
                            } else {
                                val old = if (onlyChanges) catalog.json(db, source.id, id) else null
                                // Merging into nothing also drops the nulls of an app that is new here.
                                catalog.put(db, source.id, id, App.slim(merge(old ?: JSONObject(), app)))
                            }
                        }
                        else -> reader.skipValue()
                    }
                }
            }
            if (listTime != time) throw StoreError(SignedJar.DAMAGED)
            catalog.finish(db, source.id, time, extra)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private inline fun JsonReader.objectOf(each: (String) -> Unit) {
        beginObject()
        while (hasNext()) each(nextName())
        endObject()
    }

    private fun JsonReader.value(): Any = when (peek()) {
        JsonToken.BEGIN_OBJECT -> JSONObject().also { out -> objectOf { out.put(it, value()) } }
        JsonToken.BEGIN_ARRAY -> JSONArray().also { beginArray(); while (hasNext()) it.put(value()); endArray() }
        JsonToken.BOOLEAN -> nextBoolean()
        JsonToken.NUMBER -> nextString().let { it.toLongOrNull() ?: it.toDouble() }
        JsonToken.NULL -> { nextNull(); JSONObject.NULL }
        else -> nextString()
    }

    private companion object { const val MAX_LIST = 400_000_000L }
}
