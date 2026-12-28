package org.yiuos.shared.disk

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** A memory card or USB stick that the person has opened for Files. Android 10 lets apps write there only this way. [root] is the path that stands for it. */
class TreeDisk(private val root: String, private val tree: Uri, private val resolver: ContentResolver) : Disk {
    private val top = DocumentsContract.getTreeDocumentId(tree)
    private fun link(path: String): Uri { val rest = path.removePrefix(root).trim('/'); return DocumentsContract.buildDocumentUriUsingTree(tree, if (rest.isEmpty()) top else if (top.endsWith(":")) top + rest else "$top/$rest") }
    private fun <T> ask(none: T, work: () -> T): T = try { work() } catch (_: IOException) { none } catch (_: RuntimeException) { none }
    private val asked = arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
    private fun rows(from: Uri, path: (String) -> String): List<Entry>? = ask(null) { resolver.query(from, asked, null, null, null)?.use { all -> List(all.count) { all.moveToPosition(it); val folder = all.getString(1) == Document.MIME_TYPE_DIR; Entry(path(all.getString(0)), folder, if (folder) 0 else all.getLong(2), all.getLong(3)) } } }
    override fun list(path: String) = rows(DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(link(path)))) { path.trimEnd('/') + "/" + it }
    override fun look(path: String) = rows(link(path)) { path }?.firstOrNull()
    override fun read(path: String): InputStream = ask(null) { resolver.openInputStream(link(path)) } ?: throw IOException("This file cannot be read.")
    private fun make(path: String, kind: String): Uri? = ask(null) { DocumentsContract.createDocument(resolver, link(path.substringBeforeLast('/')), kind, path.substringAfterLast('/')) }?.let { if (look(path) != null) it else { ask(false) { DocumentsContract.deleteDocument(resolver, it) }; null } }
    override fun write(path: String): OutputStream { val to = if (look(path) != null) link(path) else make(path, "application/octet-stream") ?: throw IOException("This cannot be saved there."); return ask(null) { resolver.openOutputStream(to, "wt") } ?: throw IOException("This cannot be saved there.") }
    override fun delete(path: String) = look(path) == null || ask(false) { DocumentsContract.deleteDocument(resolver, link(path)) }
    override fun folder(path: String): Boolean = look(path)?.folder ?: (path.length > root.length && folder(path.substringBeforeLast('/')) && make(path, Document.MIME_TYPE_DIR) != null)
    override fun rename(from: String, to: String): Boolean {
        if (look(to) != null) return false; val a = from.substringBeforeLast('/'); val b = to.substringBeforeLast('/'); val name = to.substringAfterLast('/')
        // The name first, so that a file with this name in the other folder is never in the way for long.
        val now = if (from.substringAfterLast('/') == name) from else { if (a != b && look("$a/$name") != null) return false; if (ask(null) { DocumentsContract.renameDocument(resolver, link(from), name) } == null) return false; "$a/$name" }
        return a == b || ask(null) { DocumentsContract.moveDocument(resolver, link(now), link(a), link(b)) } != null
    }
}

/** Sends every question to the one who can answer it. [trees] are opened cards by their path, [hand] is Shizuku. */
class PhoneDisk(private val plain: Disk, private val main: String, private val trees: () -> Map<String, Disk>, private val hand: () -> Disk?, private val writable: (String) -> Boolean = { File(it).canWrite() }) : Disk {
    private fun tree(path: String) = trees().entries.firstOrNull { path == it.key || path.startsWith(it.key + "/") }?.value
    /** Android keeps these to itself since version 11. */
    private fun shut(path: String) = path.startsWith("$main/Android/data") || path.startsWith("$main/Android/obb") || !(path == main || path.startsWith("$main/") || path.startsWith("/storage/"))
    private fun looks(path: String) = if (shut(path)) hand() ?: plain else plain
    private fun writes(path: String): Disk { val root = path.split('/').take(3).joinToString("/"); return if (shut(path)) hand() ?: plain else if (path.startsWith("$main/") || writable(root)) plain else tree(path) ?: plain }
    override fun list(path: String) = looks(path).list(path) ?: tree(path)?.list(path)
    override fun look(path: String) = looks(path).look(path) ?: tree(path)?.look(path)
    override fun read(path: String): InputStream = try { looks(path).read(path) } catch (e: IOException) { (tree(path) ?: throw e).read(path) }
    override fun write(path: String) = writes(path).write(path)
    override fun delete(path: String) = writes(path).delete(path)
    override fun rename(from: String, to: String): Boolean { val one = writes(from); return one === writes(to) && one.rename(from, to) }
    override fun folder(path: String) = look(path)?.folder ?: writes(path).folder(path)
    override fun date(path: String, at: Long) = writes(path).date(path, at)
}
