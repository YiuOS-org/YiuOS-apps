package org.yiuos.files

import org.yiuos.shared.disk.*
import java.io.IOException

enum class Mess { Twice, Installers, Left, Old, Big }

/** Finds what may go. */
object Clean {
    private const val MONTHS = 91 * 86_400_000L
    const val BIG = 100_000_000L

    /** [all] are the files of the phone. [installed] tells for an installer whether its app is here in this version or a newer one. [apps] are the packages on the phone. */
    fun find(all: List<Entry>, roots: List<String>, now: Long, apps: Set<String>, installed: (String) -> Boolean, disk: Disk): Map<Mess, List<Entry>> {
        val files = all.filter { !it.folder && "/${Bin.NAME}/" !in it.path }; val downloads = roots.map { it.trimEnd('/') + "/Download/" }
        return mapOf(
            Mess.Twice to twice(files.filter { !it.path.contains("/Android/") }, disk),
            Mess.Installers to files.filter { it.ending == "apk" && installed(it.path) },
            Mess.Left to roots.flatMap { root -> listOf("data", "obb", "media").flatMap { disk.list(root.trimEnd('/') + "/Android/$it").orEmpty() } }.filter { it.folder && '.' in it.name && !it.hidden && it.name !in apps },
            Mess.Old to files.filter { file -> now - file.at > MONTHS && downloads.any { file.path.startsWith(it) } },
            Mess.Big to files.filter { it.size >= BIG }.sortedByDescending { it.size },
        )
    }

    /** One of each stays: the one outside of Downloads, or else the oldest. */
    fun twice(files: List<Entry>, disk: Disk): List<Entry> = files.filter { it.size >= 10_000 }.groupBy { it.size }.values.filter { it.size > 1 }.flatMap { same ->
        // Only files of the same size are read, first a small piece, then all of it.
        fun split(all: List<Entry>, mark: (Entry) -> Any?) = all.groupBy { try { mark(it) } catch (_: IOException) { it.path } }.values.filter { it.size > 1 }
        split(same) { entry -> disk.read(entry.path).use { val part = ByteArray(4096); it.read(part); part.contentHashCode() } }.flatMap { near -> split(near) { hash(disk, it.path) } }.flatMap { twins -> twins.sortedWith(compareBy({ "/Download/" in it.path }, { it.at }, { it.path.length })).drop(1) }
    }
    private fun hash(disk: Disk, path: String): String { val all = java.security.MessageDigest.getInstance("SHA-256"); disk.read(path).use { val part = ByteArray(1 shl 17); while (true) { val count = it.read(part); if (count < 0) break; all.update(part, 0, count) } }; return all.digest().joinToString("") { "%02x".format(it) } }
}
