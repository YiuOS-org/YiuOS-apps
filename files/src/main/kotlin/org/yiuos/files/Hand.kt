package org.yiuos.files

import org.yiuos.shared.disk.*
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

private fun row(entry: Entry) = "${if (entry.folder) 'd' else 'f'}\t${entry.size}\t${entry.at}\t${entry.name}"
private fun entry(folder: String, row: String): Entry { val parts = row.split('\t', limit = 4); return Entry(if (folder == "/") "/" + parts[3] else "$folder/${parts[3]}", parts[0] == "d", parts[1].toLong(), parts[2].toLong()) }

/** Shizuku starts this in its own process. It does what Files asks, and nothing by itself. */
class HandService : IHand.Stub() {
    private val disk = PlainDisk()
    override fun destroy() = kotlin.system.exitProcess(0)
    override fun list(path: String, from: Int): Array<String>? = disk.list(path)?.sortedBy { it.name }?.drop(from)?.take(500)?.map(::row)?.toTypedArray()
    override fun look(path: String): String? = disk.look(path)?.let(::row)
    override fun open(path: String, write: Boolean): ParcelFileDescriptor? = try { ParcelFileDescriptor.open(File(path), if (write) ParcelFileDescriptor.parseMode("wt") else ParcelFileDescriptor.MODE_READ_ONLY) } catch (_: IOException) { null }
    override fun delete(path: String) = disk.delete(path)
    override fun rename(from: String, to: String) = disk.rename(from, to)
    override fun folder(path: String) = disk.folder(path)
    override fun clearCaches() = try { ProcessBuilder("pm", "trim-caches", "999G").redirectErrorStream(true).redirectOutput(File("/dev/null")).start().let { it.waitFor(60, TimeUnit.SECONDS) && it.exitValue() == 0 } } catch (_: IOException) { false }
}

/** The places that only Shizuku can reach. */
class HandDisk(private val hand: IHand) : Disk {
    private fun <T> ask(none: T, work: () -> T): T = try { work() } catch (_: RemoteException) { none }
    override fun list(path: String): List<Entry>? = ask(null) { val all = ArrayList<Entry>(); while (true) { val part = hand.list(path, all.size) ?: return@ask null; part.mapTo(all) { entry(path.trimEnd('/').ifEmpty { "/" }, it) }; if (part.size < 500) break }; all }
    override fun look(path: String) = ask(null) { hand.look(path)?.let { entry(path.substringBeforeLast('/').ifEmpty { "/" }, it) } }
    private fun open(path: String, write: Boolean) = ask(null) { hand.open(path, write) } ?: throw IOException("Android does not open this file, also not for Shizuku.")
    override fun read(path: String) = ParcelFileDescriptor.AutoCloseInputStream(open(path, false))
    override fun write(path: String) = ParcelFileDescriptor.AutoCloseOutputStream(open(path, true))
    override fun delete(path: String) = ask(false) { hand.delete(path) }
    override fun rename(from: String, to: String) = ask(false) { hand.rename(from, to) }
    override fun folder(path: String) = ask(false) { hand.folder(path) }
}
