package org.yiuos.store.core

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import java.util.zip.ZipEntry

@RunWith(RobolectricTestRunner::class)
class ListTest {
    private val net = FakeNet()
    private val folder = temp()
    private val catalog = Catalog(RuntimeEnvironment.getApplication(), Phone(29, listOf("arm64-v8a")), null)
    private val updater = ListUpdater(catalog, net, folder)
    private val source = Source("list", "List", "https://list.example/repo", Signer.key("right"))

    @After fun nothingIsLeftBehind() {
        assertEquals(emptyList<String>(), folder.list()!!.toList())
        catalog.close()
    }

    private fun file(text: String) = """{"name":"/NAME","sha256":"${sha256(text.toByteArray())}","size":${text.length}}"""

    /** Publishes a list with these apps, and the change from an older one. */
    private fun publish(time: Long, apps: Map<String, Any>, change: Pair<Long, Map<String, Any>>? = null, key: String? = "right", to: Source = source, listTime: Long = time) {
        fun list(packages: Map<String, Any>) = JSONObject().put("repo", JSONObject().put("timestamp", listTime)).put("packages", JSONObject(packages)).toString()
        val index = list(apps)
        val diffs = change?.let {
            val text = list(it.second)
            net.put("${to.address}/diff/${it.first}.json", text)
            """"${it.first}":${file(text).replace("NAME", "diff/${it.first}.json")}"""
        } ?: ""
        val entry = """{"timestamp":$time,"index":${file(index).replace("NAME", "index-v2.json")},"diffs":{$diffs}}"""
        net.put("${to.address}/index-v2.json", index)
        net.put("${to.address}/entry.jar", Signer.jar("entry.json", entry, key))
    }

    private fun names() = catalog.rows(listOf("list")).associate { it.id to it.name }

    private fun refused() {
        val before = names() to catalog.time("list")
        val error = assertThrows(StoreError::class.java) { updater.update(source) }
        assertEquals("The app list could not be checked. Nothing was changed.", error.message)
        assertEquals(before, names() to catalog.time("list"))
    }

    @Test fun readsAList() {
        publish(10, mapOf("org.a" to appJson("Maps", 3), "org.b" to appJson("Mail", 4)))
        assertTrue(updater.update(source))
        assertEquals(mapOf("org.a" to "Maps", "org.b" to "Mail"), names())
        val app = catalog.app("list", "org.a")!!
        assertEquals("About Maps", app.row.summary)
        assertEquals(listOf("Internet"), app.row.categories)
        assertEquals(listOf(3L), app.versions.map { it.code })
        assertEquals(listOf("android.permission.INTERNET"), app.versions[0].permissions)
        assertFalse("other languages are left out", catalog.json(catalog.readableDatabase, "list", "org.a").toString().contains("Deutsch"))
        assertFalse("nothing new", updater.update(source))
    }

    @Test fun fetchesOnlyChanges() {
        publish(10, mapOf("org.a" to appJson("Maps", 3), "org.b" to appJson("Mail", 4), "org.c" to appJson("Notes", 1)))
        updater.update(source)
        val change = mapOf(
            "org.a" to JSONObject("""{"metadata":{"name":{"en-US":"New Maps"}},"versions":{"h3":null,"h5":${versionJson(5)}}}"""),
            "org.b" to JSONObject.NULL,
            "org.d" to appJson("Music", 1),
        )
        publish(20, mapOf("org.x" to appJson("Not used", 1)), change = 10L to change)
        net.pages.remove("${source.address}/index-v2.json")
        assertTrue(updater.update(source))
        assertEquals(mapOf("org.a" to "New Maps", "org.c" to "Notes", "org.d" to "Music"), names())
        assertEquals(listOf(5L), catalog.app("list", "org.a")!!.versions.map { it.code })
        assertEquals(20, catalog.time("list"))
    }

    @Test fun refusesAnotherKey() {
        publish(10, mapOf("org.a" to appJson("Maps", 3)))
        updater.update(source)
        publish(20, mapOf("org.a" to appJson("Fake", 3)), key = "wrong")
        refused()
        publish(20, mapOf("org.a" to appJson("Fake", 3)), key = null)
        refused()
    }

    @Test fun refusesAChangedFile() {
        publish(10, mapOf("org.a" to appJson("Maps", 3)))
        val list = "${source.address}/index-v2.json"
        val good = String(net.pages[list]!!.first().data)
        net.put(list, good.replace("Maps", "Fake"))
        refused()
        net.put(list, good + " ")
        refused()
        net.put(list, good)

        // Changes the content of a signed jar but keeps its signature.
        val url = "${source.address}/entry.jar"
        val signed = File.createTempFile("signed", ".jar").apply { writeBytes(net.pages[url]!!.first().data); deleteOnExit() }
        val changed = ByteArrayOutputStream()
        JarFile(signed, false).use { old ->
            JarOutputStream(changed).use { new ->
                for (entry in old.entries()) {
                    new.putNextEntry(ZipEntry(entry.name))
                    val data = old.getInputStream(entry).readBytes()
                    new.write(if (entry.name == "entry.json") String(data).replace("\"timestamp\":10", "\"timestamp\":99").toByteArray() else data)
                }
            }
        }
        net.put(url, changed.toByteArray())
        refused()
        net.put(url, "not a jar")
        refused()
    }

    @Test fun refusesAHiddenSecondArchive() {
        publish(10, mapOf("org.a" to appJson("Maps", 3)))
        val url = "${source.address}/entry.jar"
        val signed = net.pages[url]!!.first().data
        val forged = Signer.jar("entry.json", """{"timestamp":99}""", null)
        net.put(url, signed + forged)
        refused()
        val length = byteArrayOf((forged.size and 255).toByte(), (forged.size shr 8).toByte())
        net.put(url, signed.copyOf(signed.size - 2) + length + forged)
        refused()
    }

    @Test fun refusesAnOlderList() {
        publish(20, mapOf("org.a" to appJson("Maps", 3)))
        updater.update(source)
        publish(10, mapOf("org.a" to appJson("Old", 2)))
        refused()
        publish(30, mapOf("org.a" to appJson("Old", 2)), listTime = 10)
        refused()
    }

    @Test fun keepsTheListWithoutAConnection() {
        publish(10, mapOf("org.a" to appJson("Maps", 3)))
        updater.update(source)
        publish(20, mapOf("org.a" to appJson("New", 4)))
        net.put("${source.address}/index-v2.json", FakeNet.Page(data = net.pages["${source.address}/index-v2.json"]!!.first().data, cutAt = 40))
        assertThrows(IOException::class.java) { updater.update(source) }
        net.pages.clear()
        assertThrows(IOException::class.java) { updater.update(source) }
        assertEquals(mapOf("org.a" to "Maps"), names())
        // Only the part that arrived is kept, to continue later.
        val kept = folder.walk().filter { it.isFile }.toList()
        assertEquals(listOf(40L), kept.map { it.length() })
        kept[0].parentFile!!.deleteRecursively()
    }

    @Test fun theMakersListBringsRecommendedApps() {
        val maker = Source(Sources.MAKER, "Maker", "https://maker.example/repo", Signer.key("right"))
        publish(10, mapOf("org.a" to appJson("Maps", 3)), to = maker)
        val yiu = """{"timestamp":10,"recommended":[{"id":"com.termux","source":"fdroid"}],"permissions":{}}"""
        net.put("${maker.address}/yiu.jar", Signer.jar("yiu.json", yiu, "wrong"))
        assertThrows(StoreError::class.java) { updater.update(maker) }
        assertNull(catalog.extra(Sources.MAKER))
        net.put("${maker.address}/yiu.jar", Signer.jar("yiu.json", yiu.replace("10", "9"), "right"))
        assertThrows(StoreError::class.java) { updater.update(maker) }
        net.put("${maker.address}/yiu.jar", Signer.jar("yiu.json", yiu, "right"))
        assertTrue(updater.update(maker))
        assertEquals("com.termux", catalog.extra(Sources.MAKER)!!.getJSONArray("recommended").getJSONObject(0).getString("id"))
    }

    @Test fun theMakersSourceNeedsAKey() {
        assertEquals(listOf("fdroid", "izzy"), Sources.all("").map { it.id })
        assertEquals(listOf("maker", "fdroid", "izzy"), Sources.all(KEY_A).map { it.id })
    }
}
