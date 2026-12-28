package org.yiuos.shared.disk

import java.io.IOException

/** Something that was deleted. */
data class Gone(val path: String, val from: String, val at: Long, val folder: Boolean, val size: Long) { val name get() = from.substringAfterLast('/') }

/** Each storage has its own bin, so deleting is quick and also works on a memory card. The bin is a hidden folder that tells by itself where everything came from. */
class Bin(private val disk: Disk, private val roots: () -> List<String>, private val now: () -> Long) {
    private fun home(root: String) = root.trimEnd('/') + "/$NAME"
    private fun root(path: String) = roots().filter { path.startsWith(it.trimEnd('/') + "/") }.maxByOrNull { it.length }

    /** Gives what could be put away. */
    fun put(paths: List<String>): List<Gone> = paths.mapNotNull { path ->
        val entry = disk.look(path) ?: return@mapNotNull null; val home = home(root(path) ?: return@mapNotNull null); if (path == home || path.startsWith("$home/")) return@mapNotNull null
        if (disk.look(home) == null) { if (!disk.folder(home)) return@mapNotNull null; write("$home/.nomedia", "") }
        var at = now(); while (disk.look("$home/$at") != null) at++; val place = "$home/$at"; val size = Work(disk).size(path); if (!disk.folder(place)) return@mapNotNull null
        write("$place/from.txt", "$size\n$path"); val to = "$place/${entry.name}"; if (disk.rename(path, to)) Gone(to, path, at, entry.folder, size) else { disk.delete(place); null }
    }
    private fun write(path: String, text: String) { try { disk.write(path).use { it.write(text.toByteArray()) } } catch (_: IOException) { } }

    fun list(): List<Gone> = roots().flatMap { root -> disk.list(home(root)).orEmpty().mapNotNull { place ->
        val at = place.name.toLongOrNull() ?: return@mapNotNull null; val text = try { disk.read("${place.path}/from.txt").use { it.readBytes() }.decodeToString() } catch (_: IOException) { return@mapNotNull null }
        val from = text.substringAfter('\n'); val entry = disk.look("${place.path}/${from.substringAfterLast('/')}") ?: return@mapNotNull null; Gone(entry.path, from, at, entry.folder, text.substringBefore('\n').toLongOrNull() ?: 0)
    } }.sortedByDescending { it.at }

    /** Puts it where it was, also when the folder is gone by now. */
    fun back(all: List<Gone>): Int = all.count { gone -> val folder = gone.from.substringBeforeLast('/'); disk.folder(folder) && disk.rename(gone.path, Work(disk).free(folder, gone.name, gone.folder)) && disk.delete(gone.path.substringBeforeLast('/')) }
    fun delete(all: List<Gone>) = all.forEach { disk.delete(it.path.substringBeforeLast('/')) }
    fun tidy(days: Int) = delete(list().filter { now() - it.at >= days * 86_400_000L })

    companion object { const val NAME = ".yiu-bin" }
}
