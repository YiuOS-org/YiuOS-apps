package org.yiuos.store.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

@RunWith(RobolectricTestRunner::class)
class FileTest {
    private val net = FakeNet()
    private val folder = temp()
    private val data = ByteArray(5000) { it.toByte() }
    private val url = "https://apps.example/a.apk"
    private var free = 1_000_000_000L
    private val downloader = Downloader(net, folder) { free }

    @Test fun continuesAfterACut() {
        net.put(url, FakeNet.Page(data = data, cutAt = 3000), FakeNet.Page(data = data))
        assertThrows(IOException::class.java) { downloader.get("Maps", url, 5000, sha256(data)) }
        assertArrayEquals(data, downloader.get("Maps", url, 5000, sha256(data)).readBytes())
        assertEquals("bytes=3000-", net.asked[1].headers["Range"])
        downloader.get("Maps", url, 5000, sha256(data))
        assertEquals("a finished file is not fetched again", 2, net.asked.size)
    }

    @Test fun deletesADamagedFile() {
        for (bad in listOf(data.copyOf().also { it[9] = 0 }, data + 1)) {
            net.put(url, bad)
            val error = assertThrows(StoreError::class.java) { downloader.get("Maps", url, 5000, sha256(data)) }
            assertEquals("This file was damaged or changed, so it was not installed.", error.message)
            assertEquals(0, folder.list()!!.size)
        }
    }

    @Test fun saysHowMuchSpaceIsMissing() {
        free = 20_000_000
        val error = assertThrows(StoreError::class.java) { downloader.get("Maps", url, 10_000_000, KEY_A) }
        assertEquals("Maps needs 50 MB more space.", error.message)
        assertTrue(net.asked.isEmpty())
    }

    private fun app(vararg versions: String) = App.parse("s", "org.a", JSONObject("""{"metadata":{"preferredSigner":"$KEY_A"},"versions":{${versions.withIndex().joinToString { "\"${it.index}\":${it.value}" }}}}"""))
    private val phone = Phone(29, listOf("arm64-v8a", "armeabi-v7a"))

    @Test fun choosesTheNewestThatWorks() {
        assertEquals(3L, Chooser.best(app(versionJson(2), versionJson(3), versionJson(4, minSdk = 33)), phone)!!.code)
        assertEquals(3L, Chooser.best(app(versionJson(3), versionJson(4, abis = "x86")), phone)!!.code)
        assertEquals(3L, Chooser.best(app(versionJson(3), versionJson(4, more = ""","releaseChannels":["Beta"]""")), phone)!!.code)
        assertEquals("/app_4arm64-v8a.apk", Chooser.best(app(versionJson(4, abis = "armeabi-v7a"), versionJson(4, abis = "arm64-v8a")), phone)!!.file)
        assertNull(Chooser.best(app(versionJson(4, minSdk = 33)), phone))
    }

    @Test fun staysWithTheSameKey() {
        val both = app(versionJson(3, signer = KEY_A), versionJson(9, signer = KEY_B))
        assertEquals("the list's own choice", 3L, Chooser.best(both, phone)!!.code)
        assertEquals("the installed app's key", 9L, Chooser.best(both, phone, KEY_B)!!.code)
        assertNull(Chooser.best(both, phone, "c".repeat(64)))
    }

    @Test fun ignoresStrangeFileNames() {
        assertEquals(0, app(versionJson(3).replace("/app_3.apk", "/../app_3.apk")).versions.size)
        assertEquals(0, app(versionJson(3).replace("/app_3.apk", "https://bad.example/a.apk")).versions.size)
    }

    private fun facts(id: String = "org.a", version: Long = 3, signer: String = KEY_A) = ApkFacts(id, version, setOf(signer), emptySet())

    @Test fun checksTheFileItself() {
        val listed = ApkCheck.Expected("org.a", 3, KEY_A)
        fun problem(file: ApkFacts?, now: ApkFacts? = null, expected: ApkCheck.Expected = listed) = ApkCheck.problem("Maps", file, now, expected)
        assertNull(problem(facts()))
        assertNull(problem(facts(), now = facts(version = 2)))
        val damaged = "This file was damaged or changed, so it was not installed."
        for (bad in listOf(null, facts(id = "org.b"), facts(version = 4), facts(signer = KEY_B))) assertEquals(damaged, problem(bad))
        assertEquals("Remove the installed Maps first. Its data will be lost.", problem(facts(), now = facts(signer = KEY_B)))
        assertEquals("A newer version of Maps is already installed.", problem(facts(), now = facts(version = 9)))
        val github = ApkCheck.Expected("org.a", null, KEY_A)
        assertNull(problem(facts(version = 8), expected = github))
        assertEquals("This update comes from someone else, so it was not installed.", problem(facts(signer = KEY_B), expected = github))
    }

    private class FakeConnection(url: URL, val code: Int, val to: String?) : HttpURLConnection(url) {
        val sent = HashMap<String, String>()
        override fun setRequestProperty(key: String, value: String) { sent[key] = value }
        override fun getResponseCode() = code
        override fun getHeaderField(name: String) = if (name == "Location") to else null
        override fun getInputStream() = ByteArray(0).inputStream()
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
    }

    @Test fun signInStaysOnItsServer() {
        val made = ArrayList<FakeConnection>()
        val answers = ArrayDeque(listOf(302 to "https://api.github.com/two", 302 to "https://files.example/x", 200 to null))
        val https = HttpsNet { url -> answers.removeFirst().let { FakeConnection(url, it.first, it.second) }.also(made::add) }
        https.open("https://api.github.com/one", mapOf("Authorization" to "Bearer secret", "Range" to "bytes=1-")).close()
        assertEquals(listOf("Bearer secret", "Bearer secret", null), made.map { it.sent["Authorization"] })
        assertEquals("bytes=1-", made[2].sent["Range"])
        assertEquals("the phone's model is not sent", setOf("YiuStore"), made.map { it.sent["User-Agent"] }.toSet())
    }

    @Test fun neverUsesAnUnprotectedConnection() {
        assertThrows(IOException::class.java) { HttpsNet { FakeConnection(it, 200, null) }.open("http://apps.example/") }
        assertThrows(IOException::class.java) { HttpsNet { FakeConnection(it, 302, "http://apps.example/") }.open("https://apps.example/") }
    }
}
