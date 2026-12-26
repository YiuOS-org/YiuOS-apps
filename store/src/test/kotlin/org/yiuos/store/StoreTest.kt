package org.yiuos.store

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.yiuos.shared.Safe
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.yiuos.store.core.ApkFacts
import org.yiuos.store.core.AppRow
import org.yiuos.store.core.Catalog
import org.yiuos.store.core.FakeNet
import org.yiuos.store.core.KEY_A
import org.yiuos.store.core.KEY_B
import org.yiuos.store.core.Phone
import org.yiuos.store.core.Repo
import org.yiuos.store.core.Signer
import org.yiuos.store.core.Source
import org.yiuos.store.core.Words
import org.yiuos.store.core.sha256
import org.yiuos.store.core.temp
import java.io.File

/** An Android that only exists in memory. An app file is the text "name|version|key|permissions". */
class FakePlatform : Platform {
    override val phone = Phone(29, listOf("arm64-v8a"))
    override var silent = true
    val apps = HashMap<String, ApkFacts>()
    var metered = false
    var answer: String? = null
    val installs = ArrayList<String>()

    override fun installed(id: String) = apps[id]
    override fun versionName(id: String) = "1.${apps[id]?.version}"
    override fun inspect(file: File) = file.readText().split("|").let { ApkFacts(it[0], it[1].toLong(), setOf(it[2]), it.getOrElse(3) { "" }.split(",").filter(String::isNotEmpty).toSet()) }
    override fun canOpen(id: String) = id in apps
    override fun paysForData() = metered
    override suspend fun install(name: String, id: String, file: File): String? {
        if (answer == null) { apps[id] = inspect(file); installs += file.readText() }
        return answer
    }
    override suspend fun remove(id: String): String? { apps.remove(id); return null }
}

class FakeSafe : Safe {
    override fun close(text: String) = text.reversed()
    override fun open(text: String) = text.reversed()
}

/** Puts lists and app files on a pretend internet. */
class Lists(val net: FakeNet) {
    class Apk(val id: String, val version: Long, val key: String = KEY_A, val asks: String = "", val inside: String = "$id|$version|$key|$asks")

    fun publish(source: Source, time: Long, vararg apps: Apk) {
        val packages = JSONObject()
        for ((id, versions) in apps.groupBy { it.id }) {
            val all = JSONObject()
            for (apk in versions) {
                net.put("${source.address}/${id}_${apk.version}.apk", apk.inside)
                all.put("v${apk.version}", JSONObject("""{"file":{"name":"/${id}_${apk.version}.apk","sha256":"${sha256(apk.inside.toByteArray())}","size":${apk.inside.length}},
                    "manifest":{"versionName":"1.${apk.version}","versionCode":${apk.version},"signer":{"sha256":["${apk.key}"]}}}""").apply {
                    getJSONObject("manifest").put("usesPermission", JSONArray(apk.asks.split(",").filter(String::isNotEmpty).map { JSONObject().put("name", it) }))
                })
            }
            packages.put(id, JSONObject().put("metadata", JSONObject().put("name", JSONObject().put("en-US", id.substringAfterLast('.').replaceFirstChar(Char::uppercase)))).put("versions", all))
        }
        val index = JSONObject().put("repo", JSONObject().put("timestamp", time)).put("packages", packages).toString()
        net.put("${source.address}/index-v2.json", index)
        net.put("${source.address}/entry.jar", Signer.jar("entry.json", """{"timestamp":$time,"index":{"name":"/index-v2.json","sha256":"${sha256(index.toByteArray())}","size":${index.length}}}""", "right"))
    }
}

@RunWith(RobolectricTestRunner::class)
class StoreTest {
    private val net = FakeNet()
    private val lists = Lists(net)
    private val platform = FakePlatform()
    private val context: Context = RuntimeEnvironment.getApplication()
    private val one = Source("fdroid", "F-Droid", "https://one.example", Signer.key("right"))
    private val two = Source("izzy", "IzzyOnDroid", "https://two.example", Signer.key("right"))
    private val settings = Settings(context, FakeSafe())
    private val store = Store(platform, settings, Catalog(context, platform.phone, null), net, temp(), listOf(one, two), "", Dispatchers.Unconfined)
    private val shelf get() = store.shelf.value

    private fun looked(vararg first: Lists.Apk) = runBlocking {
        lists.publish(one, 10, *first)
        lists.publish(two, 10, Lists.Apk("org.maps", 9), Lists.Apk("org.mail", 1))
        store.look()
    }

    @Test fun showsEachAppOnce() = runBlocking {
        looked(Lists.Apk("org.maps", 3))
        assertEquals(listOf("org.mail" to "izzy", "org.maps" to "fdroid"), shelf.rows.map { it.id to it.source })
        settings.use("fdroid", false)
        store.show()
        assertEquals(listOf("izzy", "izzy"), shelf.rows.map { it.source })
        net.asked.clear()
        store.look()
        assertTrue("a source that is off is not contacted", net.asked.none { it.url.startsWith(one.address) })
    }

    @Test fun installsAndStaysWithTheSource() = runBlocking {
        looked(Lists.Apk("org.maps", 3))
        store.get("org.maps")
        assertEquals(3L, platform.apps["org.maps"]!!.version)
        assertEquals(emptyMap<String, Work>(), store.work.value)
        assertEquals("version 9 in the other list is not offered", emptyList<Update>(), shelf.updates)
        settings.use("fdroid", false)
        store.show()
        assertEquals(emptyList<Update>(), shelf.updates)
    }

    @Test fun updatesEveryDayWithoutAsking() = runBlocking {
        looked(Lists.Apk("org.maps", 3))
        store.get("org.maps")
        lists.publish(one, 20, Lists.Apk("org.maps", 4))
        assertEquals(emptyList<Update>(), store.daily())
        assertEquals(4L, platform.apps["org.maps"]!!.version)
    }

    @Test fun anUpdateThatAsksForMoreWaits() = runBlocking {
        looked(Lists.Apk("org.maps", 3, asks = "android.permission.INTERNET"))
        store.get("org.maps")
        lists.publish(one, 20, Lists.Apk("org.maps", 4, asks = "android.permission.INTERNET,android.permission.CAMERA"))
        assertEquals(listOf(Update("org.maps", "Maps", "1.3", "1.4", "camera")), store.daily())
        assertEquals(3L, platform.apps["org.maps"]!!.version)
        store.get("org.maps")
        assertEquals(4L, platform.apps["org.maps"]!!.version)
    }

    @Test fun updatesNothingWhenThatIsOff() = runBlocking {
        looked(Lists.Apk("org.maps", 3))
        store.get("org.maps")
        lists.publish(one, 20, Lists.Apk("org.maps", 4))
        settings.automatic = false
        assertEquals(1, store.daily().size)
        platform.silent = false; settings.automatic = true
        assertEquals(1, store.daily().size)
        assertEquals(3L, platform.apps["org.maps"]!!.version)
    }

    private fun failure() = (store.work.value["org.maps"] as? Work.Failed)?.message

    @Test fun refusesAFileThatIsAnotherApp() = runBlocking {
        for ((i, inside) in listOf("org.fake|3|$KEY_A|", "org.maps|3|$KEY_B|", "org.maps|4|$KEY_A|").withIndex()) {
            lists.publish(one, 10L + i, Lists.Apk("org.maps", 3, inside = inside))
            store.look()
            store.get("org.maps")
            assertEquals("This file was damaged or changed, so it was not installed.", failure())
            assertEquals(emptyList<String>(), platform.installs)
        }
    }

    @Test fun explainsWhatWentWrong() = runBlocking {
        looked(Lists.Apk("org.maps", 3))
        platform.apps["org.maps"] = ApkFacts("org.maps", 1, setOf(KEY_B), emptySet())
        store.get("org.maps")
        assertEquals("Remove the installed Maps first. Its data will be lost.", failure())
        platform.apps.clear()
        platform.answer = "This phone does not allow installing Maps."
        store.get("org.maps")
        assertEquals("This phone does not allow installing Maps.", failure())
        platform.answer = "" // the person said no
        store.get("org.maps")
        assertNull(failure())
        net.pages.keys.removeIf { it.endsWith(".apk") }
        store.get("org.maps")
        assertNull("the checked file from before is used", failure())
        platform.answer = null
        store.get("org.maps")
        assertTrue("org.maps" in platform.apps)
    }

    @Test fun worksWithoutAConnection() = runBlocking {
        looked(Lists.Apk("org.maps", 3))
        net.pages.clear()
        store.look()
        assertTrue(shelf.notice!!, "F-Droid could not be reached. Showing its list from " in shelf.notice!!)
        assertEquals(2, shelf.rows.size)
        store.get("org.maps")
        assertEquals("The connection was lost. Try again to continue.", failure())
    }

    @Test fun asksBeforeALargeDownloadThatCosts() = runBlocking {
        platform.metered = true
        looked(Lists.Apk("org.maps", 3))
        assertTrue(shelf.asksForData)
        assertTrue(net.asked.isEmpty())
        store.look(paid = true)
        assertFalse(shelf.asksForData)
        assertEquals(2, shelf.rows.size)
    }

    @Test fun forgetsRemovedApps() = runBlocking {
        looked(Lists.Apk("org.maps", 3))
        store.get("org.maps")
        assertEquals(1, shelf.installed.size)
        platform.apps.clear() // removed in Android's settings
        store.show()
        assertEquals(0, shelf.installed.size)
    }

    private val repo = Repo("owner", "app")
    private fun release(id: Int, inside: String) {
        net.put("https://github.com/owner/app/$id.apk", inside)
        net.put("https://api.github.com/repos/owner/app/releases/latest", """{"id":$id,"tag_name":"v$id","assets":[{"name":"app.apk","browser_download_url":"https://github.com/owner/app/$id.apk","size":${inside.length},"digest":"sha256:${sha256(inside.toByteArray())}"}]}""")
    }

    @Test fun installsAndUpdatesFromGitHub() = runBlocking {
        settings.gitHub = "secret"
        looked()
        release(1, "org.git|1|$KEY_A|")
        store.get(repo)
        assertEquals(1L, platform.apps["org.git"]!!.version)
        assertTrue("downloads never carry the sign-in", net.asked.filter { !it.url.startsWith("https://api.github.com/") }.none { "Authorization" in it.headers })
        release(2, "org.git|2|$KEY_B|")
        store.look()
        assertEquals(listOf(Update("org.git", "app", "1.1", "v2", null)), shelf.updates)
        store.get(shelf.installed.single())
        assertEquals("This file comes from someone else, so it was not installed.", (store.work.value["owner/app"] as Work.Failed).message)
        release(3, "org.git|3|$KEY_A|")
        store.look()
        store.get(shelf.installed.single())
        assertEquals(3L, platform.apps["org.git"]!!.version)
        net.asked.clear()
        settings.use("github", false)
        store.look()
        assertTrue(net.asked.none { "github" in it.url })
    }

    private val mine = Own("org.git", "Mine", "Does things", "", repo, KEY_A, 0)
    private fun storeWithMine() = Store(platform, settings, Catalog(context, platform.phone, null), net, temp(), listOf(one, two), "", Dispatchers.Unconfined, own = listOf(mine))

    @Test fun showsTheDevelopersAppsFromGitHub() = runBlocking {
        val store = storeWithMine()
        looked()
        net.put("https://api.github.com/repos/owner/app/releases/latest", "{}", 404)
        store.look()
        assertEquals(listOf(mine), store.shelf.value.own)
        assertTrue("nothing to download yet", "owner/app" in store.shelf.value.soon)
        release(1, "org.git|1|$KEY_B|")
        store.look()
        assertFalse("owner/app" in store.shelf.value.soon)
        store.get(repo)
        assertEquals("only the developer's key is accepted, also the first time", null, platform.apps["org.git"])
        release(2, "org.other|1|$KEY_A|")
        store.look()
        store.get(repo)
        assertTrue("only the right app is accepted", platform.apps.isEmpty())
        release(3, "org.git|1|$KEY_A|")
        store.look()
        store.get(repo)
        assertEquals(1L, platform.apps["org.git"]!!.version)
        settings.use("github", false)
        store.show()
        assertEquals("GitHub is off", emptyList<Own>(), store.shelf.value.own)
    }

    @Test fun findsTheDevelopersAppThatIsAlreadyThere() = runBlocking {
        val store = storeWithMine()
        looked()
        platform.apps["org.git"] = ApkFacts("org.git", 1, setOf(KEY_A), emptySet())
        fun named(name: String) { val inside = "org.git|2|$KEY_A|"; release(7, inside); net.pages["https://api.github.com/repos/owner/app/releases/latest"]!!.let { net.put("https://api.github.com/repos/owner/app/releases/latest", String(it.first().data).replace("\"v7\"", "\"$name\"")) } }
        named("Android-v1.1")
        store.look()
        assertEquals("the same version", emptyList<Update>(), store.shelf.value.updates)
        assertEquals("owner/app", store.shelf.value.installed.single().repo)
        named("v1.2")
        store.look()
        assertEquals("v1.2", store.shelf.value.updates.single().to)
        platform.apps["org.git"] = ApkFacts("org.git", 1, setOf(KEY_B), emptySet())
        store.show()
        assertEquals("someone else's app with the same name", 0, store.shelf.value.installed.size)
    }

    @Test fun findsApps() {
        fun row(name: String, about: String, updated: Long = 0, vararg groups: String) = AppRow("fdroid", "org.$name", name, about, null, groups.toList(), updated)
        val rows = listOf(row("Compass", "Works offline with maps", 1, "Navigation"), row("Maps", "Roads", 3, "Navigation"), row("Organic Maps", "Offline maps", 2, "Navigation"), row("Mail", "Email", 4, "Internet"))
        assertEquals(listOf("Maps", "Organic Maps", "Compass"), Store.search(rows, " maps", null).map { it.name })
        assertEquals(listOf("Organic Maps", "Compass"), Store.search(rows, "offline maps", null).map { it.name })
        assertEquals("newest first", listOf("Mail", "Maps", "Organic Maps", "Compass"), Store.search(rows, "", null).map { it.name })
        assertEquals(listOf("Mail"), Store.search(rows, "", "Internet").map { it.name })
        assertEquals(emptyList<AppRow>(), Store.search(rows, "zzz", null))
    }

    @Test fun plainWords() {
        fun titles(vararg names: String) = Words.facts(names.map { "android.permission.$it" }).map { it.title }
        assertEquals(listOf("Camera", "No internet"), titles("CAMERA"))
        assertEquals(listOf("Internet"), titles("INTERNET", "WAKE_LOCK"))
        assertEquals("Reads the codes", Words.facts(listOf("android.permission.CAMERA"), mapOf("android.permission.CAMERA" to "Reads the codes"))[0].second)
        assertEquals("internet", Words.newlyAsked(emptySet(), listOf("android.permission.INTERNET")))
        assertNull(Words.newlyAsked(setOf("android.permission.CAMERA"), listOf("android.permission.CAMERA", "android.permission.WAKE_LOCK")))
        assertEquals(1, Words.warnings("com.aurora.store", setOf("Tracking", "NonFreeNet")).size)
        assertEquals(2, Words.warnings("org.a", setOf("Tracking", "NonFreeNet", "Unknown")).size)
    }

    @Test fun theSignInIsNotKeptAsText() {
        settings.gitHub = "secret"
        assertEquals("secret", settings.gitHub)
        assertFalse(context.getSharedPreferences("settings", 0).all.values.any { "secret" in "$it" })
        settings.gitHub = null
        assertNull(settings.gitHub)
    }

    @Test fun triesAgainAfterAFailure() = runBlocking {
        store.lookIfOld() // no connection: nothing is on the pretend internet yet
        assertTrue(shelf.notice!!, "F-Droid could not be reached." in shelf.notice!!)
        lists.publish(one, 10, Lists.Apk("org.maps", 3))
        lists.publish(two, 10, Lists.Apk("org.mail", 1))
        store.lookIfOld()
        assertEquals("the lists load at the next opening", 2, shelf.rows.size)
        net.asked.clear()
        store.lookIfOld()
        assertTrue("but not again when all went well", net.asked.isEmpty())
    }

    @Test fun oneBrokenSourceDoesNotStopTheOther() = runBlocking {
        lists.publish(two, 10, Lists.Apk("org.mail", 1))
        store.look()
        assertEquals(listOf("org.mail"), shelf.rows.map { it.id })
        assertEquals("F-Droid could not be reached.", shelf.notice)
        assertNull(shelf.loading)
    }

    @Test fun aCutListContinues() = runBlocking {
        lists.publish(one, 10, Lists.Apk("org.maps", 3))
        lists.publish(two, 10, Lists.Apk("org.mail", 1))
        val address = net.pages.keys.single { it.startsWith(one.address) && it.endsWith(".json") }
        val whole = net.pages[address]!!.first().data
        // Cut on every try, so the first look fails.
        net.put(address, FakeNet.Page(data = whole, cutAt = 40))
        store.look()
        assertEquals(listOf("org.mail"), shelf.rows.map { it.id })
        net.put(address, whole)
        net.asked.clear()
        store.lookIfOld()
        assertEquals(2, shelf.rows.size)
        val start = net.asked.first { it.url == address }.headers["Range"]!!.removeSurrounding("bytes=", "-").toInt()
        assertTrue("continues at $start", start >= 40)
    }
}
