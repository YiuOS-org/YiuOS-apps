package org.yiuos.store.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

class Downloader(private val net: Net, private val folder: File, private val copies: Int = 2, private val free: () -> Long = { folder.usableSpace }) {

    /** Fetches a file and checks it. A download that was cut continues where it stopped.
     *
     * [sha256] is null only when the source gives none. */
    fun get(name: String, url: String, size: Long, sha256: String?, headers: Map<String, String> = emptyMap(), progress: (Float) -> Unit = {}): File {
        folder.mkdirs()
        val key = key(sha256 ?: url)
        val done = File(folder, "$key.apk")
        if (done.length() == size && matches(done, sha256)) return done
        val part = File(folder, "$key.part")
        if (part.length() >= size) part.delete()

        // An app needs room twice: Android makes its own copy to install it.
        val missing = size * copies + SPARE - part.length() - free()
        if (missing > 0) throw StoreError("$name needs ${(missing + 999_999) / 1_000_000} MB more space.")

        val start = part.length()
        val range = if (start > 0) mapOf("Range" to "bytes=$start-", "Accept-Encoding" to "identity") else emptyMap()
        net.open(url, headers + range).use { answer ->
            if (answer.code != 200 && answer.code != 206) {
                part.delete()
                throw IOException("The download answered ${answer.code}")
            }
            val append = answer.code == 206 && start > 0
            var total = if (append) start else 0
            FileOutputStream(part, append).use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = answer.body.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > size) break
                    out.write(buffer, 0, n)
                    progress(total.toFloat() / size)
                }
            }
            if (total < size) throw IOException("The connection was cut")
            if (total > size || !matches(part, sha256)) {
                part.delete()
                throw StoreError(DAMAGED)
            }
        }
        if (!part.renameTo(done)) throw IOException("The file could not be kept")
        return done
    }

    private fun matches(file: File, sha256: String?): Boolean {
        if (sha256 == null) return true
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        return digest.digest().hex() == sha256.lowercase()
    }

    companion object {
        const val DAMAGED = "This file was damaged or changed, so it was not installed."
        fun key(name: String) = sha256(name.toByteArray()).take(32)
        const val SPARE = 50_000_000L
    }
}
