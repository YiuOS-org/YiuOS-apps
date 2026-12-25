package org.yiuos.store.core

import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.util.jar.JarOutputStream
import java.util.zip.ZipEntry

/** Answers from memory and writes down what was asked. */
class FakeNet : Net {
    class Page(val code: Int = 200, val data: ByteArray, val headers: Map<String, String> = emptyMap(), val cutAt: Int = -1)
    class Asked(val url: String, val headers: Map<String, String>, val post: String?)

    val pages = HashMap<String, ArrayDeque<Page>>()
    val asked = ArrayList<Asked>()

    fun put(url: String, vararg page: Page) { pages[url] = ArrayDeque(page.toList()) }
    fun put(url: String, text: String, code: Int = 200) = put(url, Page(code, text.toByteArray()))
    fun put(url: String, data: ByteArray) = put(url, Page(200, data))

    override fun open(url: String, headers: Map<String, String>, post: String?): Answer {
        asked += Asked(url, headers, post)
        val queue = pages[url] ?: throw IOException("no connection to $url")
        val page = if (queue.size > 1) queue.removeFirst() else queue.first()
        val start = headers["Range"]?.removeSurrounding("bytes=", "-")?.toInt()
        val data = if (start != null) page.data.copyOfRange(start, page.data.size) else page.data
        val body: InputStream = if (page.cutAt < 0) ByteArrayInputStream(data) else object : InputStream() {
            var at = 0
            override fun read(): Int = if (at < page.cutAt) data[at++].toInt() and 255 else throw IOException("cut")
        }
        return Answer(if (start != null) 206 else page.code, body) { page.headers[it] }
    }
}

fun temp(): File = Files.createTempDirectory("store").toFile().apply { deleteOnExit() }

/** Makes keys and signed files with Java's own tools. */
object Signer {
    private val folder = temp()
    private val made = HashMap<String, String>()

    private fun run(vararg command: String): String {
        val process = ProcessBuilder(System.getProperty("java.home") + "/bin/" + command[0], *command.drop(1).toTypedArray())
            .redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { out }
        return out
    }

    /** The SHA-256 of a key, made on first use. */
    @Synchronized fun key(name: String): String = made.getOrPut(name) {
        val store = File(folder, "$name.p12").path
        run("keytool", "-genkeypair", "-keystore", store, "-storepass", "testtest", "-alias", "k", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=$name")
        val cert = File(folder, "$name.cert")
        run("keytool", "-exportcert", "-keystore", store, "-storepass", "testtest", "-alias", "k", "-file", cert.path)
        sha256(cert.readBytes())
    }

    fun jar(name: String, content: String, key: String?): ByteArray {
        val file = File.createTempFile("jar", ".jar", folder)
        JarOutputStream(file.outputStream()).use { it.putNextEntry(ZipEntry(name)); it.write(content.toByteArray()) }
        if (key != null) {
            key(key)
            run("jarsigner", "-keystore", File(folder, "$key.p12").path, "-storepass", "testtest", file.path, "k")
        }
        return file.readBytes()
    }
}

fun appJson(name: String, code: Long, extra: JSONObject.() -> Unit = {}): JSONObject = JSONObject(
    """{"metadata":{"name":{"en-US":"$name","de":"Deutsch"},"summary":{"en-US":"About $name"},"categories":["Internet"],"lastUpdated":5,"preferredSigner":"$KEY_A"},
    "versions":{"h$code":${versionJson(code)}}}""",
).apply(extra)

const val KEY_A = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
const val KEY_B = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"

fun versionJson(code: Long, minSdk: Int = 21, signer: String = KEY_A, abis: String = "", more: String = "") = """
    {"file":{"name":"/app_$code$abis.apk","sha256":"${"%064x".format(code)}","size":100},
    "manifest":{"versionName":"1.$code","versionCode":$code,"usesSdk":{"minSdkVersion":$minSdk,"targetSdkVersion":34},
    "signer":{"sha256":["$signer"]},"usesPermission":[{"name":"android.permission.INTERNET"}]
    ${if (abis.isEmpty()) "" else ""","nativecode":["$abis"]"""}}$more}"""
