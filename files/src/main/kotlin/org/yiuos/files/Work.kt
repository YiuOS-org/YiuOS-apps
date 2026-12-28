package org.yiuos.files

import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Everything that is done with files. Slow, so never on the main thread. [tell] gets how many bytes are done and stops the work by throwing [Stopped]. */
class Work(private val disk: Disk, private val room: (String) -> Long = { Long.MAX_VALUE }, private val tell: (Long) -> Unit = {}) {
    private var done = 0L

    private fun join(folder: String, name: String) = folder.trimEnd('/') + "/" + name
    /** "Coast.jpg" becomes "Coast (2).jpg" when there is one already. */
    fun free(folder: String, name: String, isFolder: Boolean = false): String {
        val dot = if (isFolder) -1 else name.lastIndexOf('.').takeIf { it > 0 } ?: -1; val front = if (dot < 0) name else name.take(dot); val end = if (dot < 0) "" else name.drop(dot); var number = 1; var path = join(folder, name)
        while (disk.look(path) != null) path = join(folder, "$front (${++number})$end"); return path
    }

    fun size(path: String): Long { val entry = disk.look(path) ?: return 0; return if (entry.folder) disk.list(path).orEmpty().sumOf { size(it.path) } else entry.size }
    fun count(path: String): Int { val entry = disk.look(path) ?: return 0; return if (entry.folder) disk.list(path).orEmpty().sumOf { count(it.path) } else 1 }

    private fun inside(path: String, folder: String) = (folder.trimEnd('/') + "/").startsWith(path.trimEnd('/') + "/")
    private fun check(paths: List<String>, to: String) { if (paths.any { disk.look(it)?.folder == true && inside(it, to) }) throw IOException("A folder cannot go into itself.") }

    private fun pour(from: InputStream, path: String) {
        // Half a file never stays behind.
        try { from.use { disk.write(path).use { out -> val part = ByteArray(1 shl 17); while (true) { val count = it.read(part); if (count < 0) break; out.write(part, 0, count); done += count; tell(done) } } } } catch (e: IOException) { disk.delete(path); throw e }
    }
    private fun copyOne(from: Entry, to: String) {
        if (from.folder) { if (!disk.folder(to)) throw IOException("The folder ${from.name} could not be made."); for (each in disk.list(from.path) ?: throw IOException("${from.name} may not be read.")) copyOne(each, join(to, each.name)) }
        else { pour(disk.read(from.path), to); if (disk.look(to)?.size != from.size) { disk.delete(to); throw IOException("${from.name} could not be copied.") } }
        disk.date(to, from.at)
    }
    fun copy(paths: List<String>, to: String): List<String> {
        check(paths, to); if (paths.sumOf(::size) > room(to)) throw IOException("There is not enough space there.")
        return paths.mapNotNull(disk::look).map { from -> val new = free(to, from.name, from.folder); try { copyOne(from, new) } catch (e: IOException) { disk.delete(new); throw e }; new }
    }
    /** Between two storages it is a copy, and the original goes only after the copy is whole. */
    fun move(paths: List<String>, to: String): List<String> {
        check(paths, to)
        return paths.mapNotNull(disk::look).filter { it.parent != to.trimEnd('/') }.map { from -> val new = free(to, from.name, from.folder); if (!disk.rename(from.path, new)) { copy(listOf(from.path), to); disk.delete(from.path) }; new }
    }
    /** Gives the new path, or null when the name is taken or not possible. */
    fun rename(path: String, typed: String): String? {
        val name = goodName(typed) ?: return null; val old = disk.look(path) ?: return null; val to = join(old.parent, name); if (to == path) return path
        // "photo" and "Photo" are the same on most storages, so this goes in two steps.
        if (to.equals(path, true)) { val middle = "$to.renaming"; return if (disk.rename(path, middle) && disk.rename(middle, to)) to else null }
        return if (disk.look(to) == null && disk.rename(path, to)) to else null
    }

    fun zip(paths: List<String>, to: String) {
        try { ZipOutputStream(disk.write(to).buffered(1 shl 16)).use { out ->
            fun add(entry: Entry, name: String) {
                if (entry.path == to) return
                if (entry.folder) { out.putNextEntry(ZipEntry("$name/")); out.closeEntry(); for (each in disk.list(entry.path).orEmpty()) add(each, "$name/${each.name}") }
                else { if (entry.kind in packed) out.setLevel(1) else out.setLevel(6); out.putNextEntry(ZipEntry(name).apply { time = entry.at }); disk.read(entry.path).use { from -> val part = ByteArray(1 shl 16); while (true) { val count = from.read(part); if (count < 0) break; out.write(part, 0, count); done += count; tell(done) } }; out.closeEntry() }
            }
            val names = HashSet<String>(); for (entry in paths.mapNotNull(disk::look)) { var name = entry.name; var number = 1; while (!names.add(name)) name = "${++number} ${entry.name}"; add(entry, name) }
        } } catch (e: IOException) { disk.delete(to); throw e }
    }

    /** What is in an archive, without opening it. */
    fun contents(path: String): List<Entry> = letters { set -> contents(path, set) }
    /** Greek Windows writes names in its old alphabet. */
    private fun <T> letters(open: (Charset) -> T): T = try { open(Charsets.UTF_8) } catch (_: Letters) { open(if (Charset.isSupported("IBM737")) Charset.forName("IBM737") else Charsets.ISO_8859_1) }
    private class Letters : IOException()
    private fun contents(path: String, set: Charset): List<Entry> = ZipInputStream(disk.read(path).buffered(1 shl 16), set).use { all ->
        generateSequence { next(all) }.take(20_000).map { entry -> val size = if (entry.size >= 0) entry.size else { all.skip(Long.MAX_VALUE); entry.size.coerceAtLeast(0) }; Entry(entry.name.trimEnd('/'), entry.isDirectory, size, entry.time) }.toList()
    }
    private fun next(all: ZipInputStream): ZipEntry? = try { all.nextEntry } catch (e: ZipException) { throw if (listOf("malformed", "bad entry name").any { it in e.message.orEmpty().lowercase() }) Letters() else IOException(if ("ncrypted" in e.message.orEmpty()) "This archive has a password. Files cannot open those." else "This archive is damaged.") } catch (_: IllegalArgumentException) { throw Letters() }

    /** Unpacks into a new folder next to the archive. Names that point outside of it are not followed. */
    fun unzip(path: String): String = letters { set -> unzip(path, set) }
    private fun unzip(path: String, set: Charset): String {
        val from = disk.look(path) ?: throw IOException("This archive is gone."); val to = free(from.parent, from.name.substringBeforeLast('.'), true); if (!disk.folder(to)) throw IOException("The folder could not be made."); var some = false; val space = room(to)
        try { ZipInputStream(disk.read(path).buffered(1 shl 16), set).use { all ->
            while (true) {
                val entry = next(all) ?: break; val parts = entry.name.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }; if (".." in parts || parts.isEmpty()) continue; some = true; val name = parts.joinToString("/") { goodName(it) ?: "file" }
                if (entry.isDirectory) { disk.folder(join(to, name)); continue }
                if ('/' in name) disk.folder(join(to, name.substringBeforeLast('/')))
                val target = join(to, name).let { if (disk.look(it) != null) free(it.substringBeforeLast('/'), it.substringAfterLast('/')) else it }
                pour(object : InputStream() { override fun read() = all.read(); override fun read(b: ByteArray, off: Int, len: Int): Int { if (done > space - 50_000_000) throw IOException("There is not enough space for all of it."); return try { all.read(b, off, len) } catch (_: ZipException) { throw IOException("This archive is damaged.") } } }, target); disk.date(target, entry.time)
            }
        }; if (!some) throw IOException("This is not a ZIP archive, or it is empty.") } catch (e: IOException) { disk.delete(to); throw e }
        return to
    }
    private companion object { val packed = setOf(Kind.Picture, Kind.Video, Kind.Music, Kind.Archive, Kind.App) }
}

fun checksum(from: InputStream): Long = from.use { val sum = CRC32(); val part = ByteArray(1 shl 16); while (true) { val count = it.read(part); if (count < 0) break; sum.update(part, 0, count) }; sum.value }
