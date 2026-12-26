package org.yiuos.notes

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.AtomicFile
import org.json.JSONException
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Keeps the notes in Notes' own folder on the phone. */
class Shelf(folder: File) {
    private val file = AtomicFile(File(folder, "notes.json"))
    private val photos = File(folder, "photos")

    /** A damaged file is put aside instead of being written over. */
    @Synchronized fun load(): List<Note> {
        val text = try { String(file.readFully()) } catch (_: IOException) { return emptyList() }
        return try { Note.load(text) } catch (_: JSONException) {
            file.baseFile.copyTo(File(file.baseFile.path + ".damaged-${System.currentTimeMillis()}"), overwrite = true)
            emptyList()
        }
    }

    /** Written beside the old file first, so a sudden switch-off leaves one whole file. False means there was no room. */
    @Synchronized fun save(notes: List<Note>): Boolean {
        val out = try { file.startWrite() } catch (_: IOException) { return false }
        return try { out.write(Note.save(notes).toByteArray()); file.finishWrite(out); true } catch (_: IOException) { file.failWrite(out); false }
    }

    fun photo(name: String) = File(photos, name)

    /** Keeps a smaller copy of a picture. Where and when it was taken is not copied. */
    fun add(source: ImageDecoder.Source): String? {
        val picture = try {
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val long = maxOf(info.size.width, info.size.height)
                if (long > LONG) decoder.setTargetSize((info.size.width * LONG / long).coerceAtLeast(1), (info.size.height * LONG / long).coerceAtLeast(1))
            }
        } catch (_: IOException) { return null }
        photos.mkdirs()
        val name = "${UUID.randomUUID()}.jpg"
        return try { photo(name).outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 85, it) }; name } catch (_: IOException) { photo(name).delete(); null }
    }

    /** Deletes pictures that no note uses. */
    fun tidy(notes: List<Note>) {
        val used = notes.flatMap { it.photos }.toSet()
        photos.listFiles()?.filter { it.name !in used }?.forEach(File::delete)
    }

    // The file with all notes

    fun write(notes: List<Note>, out: OutputStream) = ZipOutputStream(out).use { zip ->
        zip.putNextEntry(ZipEntry("notes.json")); zip.write(Note.save(notes).toByteArray()); zip.closeEntry()
        for (name in notes.flatMap { it.photos }.distinct()) {
            val photo = photo(name).takeIf { it.exists() } ?: continue
            zip.putNextEntry(ZipEntry("photos/$name")); photo.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
        }
    }

    /** The notes in a saved file, or null if it is not one. Pictures are copied to the phone. */
    fun read(source: InputStream): List<Note>? = try {
        var notes: List<Note>? = null
        ZipInputStream(source).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.removePrefix("photos/")
                when {
                    entry.name == "notes.json" -> notes = Note.load(String(ByteArrayOutputStream().also { zip.copyUpTo(it, 50_000_000) }.toByteArray()))
                    entry.name != name && Note.PHOTO.matches(name) && !photo(name).exists() -> {
                        photos.mkdirs()
                        val part = File(photos, "$name.part")
                        try { part.outputStream().use { zip.copyUpTo(it, 30_000_000) }; part.renameTo(photo(name)) } finally { part.delete() }
                    }
                }
            }
        }
        notes
    } catch (_: JSONException) { null } catch (_: ZipException) { null } catch (_: IOException) { null }

    /** A broken file could unpack to something endless. */
    private fun InputStream.copyUpTo(out: OutputStream, most: Long) {
        val part = ByteArray(16_384)
        var all = 0L
        while (true) {
            val count = read(part)
            if (count < 0) return
            all += count
            if (all > most) throw IOException("too large")
            out.write(part, 0, count)
        }
    }

    private companion object { const val LONG = 1600 }
}
