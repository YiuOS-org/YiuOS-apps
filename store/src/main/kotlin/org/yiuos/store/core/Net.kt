package org.yiuos.store.core

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Something that went wrong. The message is for the person using the phone. */
class StoreError(message: String, cause: Throwable? = null) : Exception(message, cause)

class Answer(val code: Int, val body: InputStream, private val headers: (String) -> String?) : Closeable {
    fun header(name: String) = headers(name)
    override fun close() = body.close()
}

/** The only way the Store reaches the internet. */
interface Net {
    /** Throws IOException when there is no connection. */
    fun open(url: String, headers: Map<String, String> = emptyMap(), post: String? = null): Answer
}

fun Net.bytes(url: String, limit: Int): ByteArray = open(url).use { answer ->
    if (answer.code != 200) throw IOException("$url answered ${answer.code}")
    val data = answer.body.readNBytesCompat(limit + 1)
    if (data.size > limit) throw IOException("$url is too big")
    data
}

// InputStream.readNBytes is missing on Android 10.
private fun InputStream.readNBytesCompat(count: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (out.size() < count) {
        val n = read(buffer, 0, minOf(buffer.size, count - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

class HttpsNet(private val connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }) : Net {
    override fun open(url: String, headers: Map<String, String>, post: String?): Answer {
        var current = URL(url)
        var send = headers
        repeat(MAX_REDIRECTS) {
            if (current.protocol != "https") throw IOException("Refused an unprotected connection to ${current.host}")
            val connection = connect(current).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                useCaches = false
                // Android would otherwise send the phone's model and version.
                setRequestProperty("User-Agent", "YiuStore")
                send.forEach(::setRequestProperty)
                if (post != null) {
                    requestMethod = "POST"
                    doOutput = true
                    outputStream.use { it.write(post.toByteArray()) }
                }
            }
            val code = connection.responseCode
            if (code !in 300..399 || code == 304) {
                val body = if (code >= 400) connection.errorStream ?: ByteArray(0).inputStream() else connection.inputStream
                return Answer(code, body, connection::getHeaderField)
            }
            val next = URL(current, connection.getHeaderField("Location") ?: throw IOException("Bad redirect"))
            connection.disconnect()
            // A sign-in belongs to one server and is never passed on to another.
            if (next.host != current.host) send = send.filterKeys { !it.equals("Authorization", true) }
            current = next
        }
        throw IOException("Too many redirects")
    }

    private companion object { const val MAX_REDIRECTS = 6 }
}
