package org.yiuos.shared.disk

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale

enum class Kind { Folder, Picture, Video, Music, Pdf, Document, Archive, App, Other }

/** A file or folder. */
data class Entry(val path: String, val folder: Boolean, val size: Long = 0, val at: Long = 0) {
    val name get() = path.substringAfterLast('/')
    val parent get() = path.substringBeforeLast('/', "").ifEmpty { "/" }
    val ending get() = if (folder) "" else name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val hidden get() = name.startsWith(".")
    val kind get() = if (folder) Kind.Folder else kinds[ending] ?: Kind.Other

    companion object {
        private val kinds = mapOf(
            Kind.Picture to "jpg jpeg png gif webp heic heif avif bmp svg dng", Kind.Video to "mp4 mkv webm mov avi 3gp m4v ts", Kind.Music to "mp3 m4a ogg oga opus flac wav aac amr mid", Kind.Pdf to "pdf",
            Kind.Document to "txt md csv log json xml html htm ini conf srt vcf ics doc docx odt rtf xls xlsx ods ppt pptx odp epub", Kind.Archive to "zip jar 7z rar tar gz tgz bz2 xz zst", Kind.App to "apk apks xapk apkm",
        ).flatMap { (kind, all) -> all.split(' ').map { it to kind } }.toMap()
        /** Files that are only text. */
        val texts = "txt md csv log json xml html htm ini conf srt vcf ics".split(' ').toSet()
    }
}

/** Where files are. Every place of the phone answers the same questions. */
interface Disk {
    /** Null when it may not be looked at. */
    fun list(path: String): List<Entry>?
    fun look(path: String): Entry?
    fun read(path: String): InputStream
    fun write(path: String): OutputStream
    /** Also a folder with everything in it. */
    fun delete(path: String): Boolean
    /** Only inside the same storage. Never writes over something. */
    fun rename(from: String, to: String): Boolean
    fun folder(path: String): Boolean
    /** Gives a copy the date of the original. */
    fun date(path: String, at: Long) = Unit
}

/** The files Android lets the app reach directly. */
open class PlainDisk : Disk {
    private fun entry(file: File) = Entry(file.path, file.isDirectory, if (file.isDirectory) 0 else file.length(), file.lastModified())
    override fun list(path: String) = File(path).listFiles()?.map(::entry)
    override fun look(path: String) = File(path).takeIf(File::exists)?.let(::entry)
    override fun read(path: String): InputStream = FileInputStream(path)
    override fun write(path: String): OutputStream = FileOutputStream(path)
    override fun delete(path: String): Boolean = File(path).let { file -> if (file.isDirectory && !java.nio.file.Files.isSymbolicLink(file.toPath())) file.listFiles()?.forEach { delete(it.path) }; file.delete() || !file.exists() }
    override fun rename(from: String, to: String) = !File(to).exists() && File(from).renameTo(File(to))
    override fun folder(path: String) = File(path).let { it.isDirectory || it.mkdirs() }
    override fun date(path: String, at: Long) { if (at > 0) File(path).setLastModified(at) }
}

/** One storage of the phone. */
data class Place(val name: String, val root: String, val free: Long, val size: Long, val main: Boolean)

class Stopped : IOException("stopped")

fun megabytes(bytes: Long): String = when { bytes == 1L -> "1 byte"; bytes < 1000 -> "$bytes bytes"; bytes < 1_000_000 -> "${bytes / 1000} KB"; bytes < 9_950_000 -> "%.1f MB".format(Locale.ROOT, bytes / 1e6).replace(".0 ", " "); bytes < 1_000_000_000 -> "${(bytes + 500_000) / 1_000_000} MB"; else -> "%.1f GB".format(Locale.ROOT, bytes / 1e9).replace(".0 ", " ") }
fun files(count: Int) = if (count == 1) "1 file" else "$count files"

/** A name that a file can have everywhere, also on a memory card. Null when nothing is left of it. */
fun goodName(typed: String): String? = typed.trim().replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]"), "").trimEnd('.', ' ').let { name -> if (name.isEmpty() || name.all { it == '.' }) null else name.take(120) }
