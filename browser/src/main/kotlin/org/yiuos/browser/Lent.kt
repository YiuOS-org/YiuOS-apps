package org.yiuos.browser

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.util.UUID

/** Files that a person gives to a page. The engine reads only real files, so it gets copies that are deleted later. */
class Lent(private val files: ContentResolver, private val folder: File) {
    private fun of(hidden: Boolean) = File(folder, if (hidden) "private" else "open")
    fun take(all: List<Uri>, hidden: Boolean): List<Uri> = all.mapNotNull { u -> val home = File(of(hidden), UUID.randomUUID().toString()).apply { mkdirs() }; val to = File(home, name(u))
        try { val from = files.openInputStream(u) ?: throw IOException(); from.use { i -> to.outputStream().use { i.copyTo(it) } }; Uri.fromFile(to) } catch (_: IOException) { home.deleteRecursively(); null } catch (_: SecurityException) { home.deleteRecursively(); null } }
    fun forget(hidden: Boolean) { of(hidden).deleteRecursively() }
    private fun name(u: Uri): String { val said = try { files.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } } catch (_: RuntimeException) { null }; return Names.of("", "filename=\"${(said ?: u.lastPathSegment).orEmpty().replace("\"", "'")}\"", null) }
}
