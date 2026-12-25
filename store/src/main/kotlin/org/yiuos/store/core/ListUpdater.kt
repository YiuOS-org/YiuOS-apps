package org.yiuos.store.core

import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStreamReader

/** Brings the app lists up to date. After any failure the old list is still there, unchanged. */
class ListUpdater(private val catalog: Catalog, private val net: Net, private val folder: File) {

    /** True if the list changed. Throws StoreError if it could not be trusted, IOException without a connection. */
    fun update(source: Source, progress: (Float) -> Unit = {}): Boolean {
        val entry = signed(source, "entry")
        val time = entry.optLong("timestamp")
        val last = catalog.time(source.id)
        if (time < last || time <= 0) throw StoreError(SignedJar.DAMAGED)
        if (time == last) return false

        val change = entry.optJSONObject("diffs")?.optJSONObject("$last")
        val wanted = change ?: entry.optJSONObject("index") ?: throw StoreError(SignedJar.DAMAGED)
        val extra = if (source.id == Sources.MAKER) signed(source, "yiu") else null
        if (extra != null && extra.optLong("timestamp") != time) throw StoreError(SignedJar.DAMAGED)

        val file = fetch(source, wanted, progress)
        try {
            store(source, file, time, onlyChanges = change != null, extra)
        } catch (e: StoreError) {
            throw e
        } catch (e: Exception) { // a file that is not a list
            throw StoreError(SignedJar.DAMAGED, e)
        } finally {
            file.delete()
            file.parentFile?.delete()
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

    private fun fetch(source: Source, wanted: JSONObject, progress: (Float) -> Unit): File {
        val name = wanted.optString("name")
        val size = wanted.optLong("size")
        val sha256 = wanted.optString("sha256").lowercase()
        if (!Regex("(/[A-Za-z0-9_-][A-Za-z0-9_.-]*)+\\.json").matches(name) || size !in 1..MAX_LIST || !Regex("[0-9a-f]{64}").matches(sha256)) throw StoreError(SignedJar.DAMAGED)
        // A download that was cut continues later, unless there is a newer list by then.
        val own = File(folder, "list-${source.id}")
        own.listFiles()?.filter { !it.name.startsWith(Downloader.key(sha256)) }?.forEach(File::delete)
        return try {
            Downloader(net, own, copies = 1).get("The app list", source.address + name, size, sha256, progress = progress)
        } catch (e: StoreError) {
            throw if (e.message == Downloader.DAMAGED) StoreError(SignedJar.DAMAGED, e) else e
        } finally {
            own.delete() // only works on an empty folder, so a cut download stays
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
