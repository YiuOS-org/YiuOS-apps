package org.yiuos.browser

import android.app.Application
import android.content.ComponentCallbacks2
import android.net.ConnectivityManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.channels.FileChannel
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/** Private pages have a model of their own that writes nothing down, and the engine keeps their cookies in memory only. */
class BrowserApp : Application() {
    val scope: CoroutineScope = MainScope(); val main = Handler(Looper.getMainLooper()); val lists by lazy { Lists(this) }; private val screens = arrayOfNulls<BrowserActivity>(2)
    private val folder by lazy { File(filesDir, "kept").apply { mkdirs() } }; val pages by lazy { File(filesDir, "pages").apply { mkdirs() } }
    /** Our own Chromium goes here once it is built (see cgv/README.md). Until then nothing of it is shown. */ private val second: ((Page) -> Frame)? = null
    val gecko by lazy { Gecko(this) }; val lent by lazy { Lent(contentResolver, File(cacheDir, "lent")) }
    private fun make(hidden: Boolean) = BrowserModel(hidden, ::old, ::keep, System::currentTimeMillis, ZoneId.systemDefault(), { GeckoFrame(this, it) }, second) { id -> main.post { drop(id) } }
    private val open by lazy { make(false) }; private var secret: BrowserModel? = null
    fun model(hidden: Boolean) = if (hidden) secret ?: make(true).also { secret = it } else open
    val works by lazy { GeckoWorks(this) }; val extras by lazy { works.start(); Extras(works, ::old, ::keep, System::currentTimeMillis).also { x -> main.postDelayed({ if (!getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) x.daily() }, 60_000) } }
    private val words by lazy { Vault(org.yiuos.shared.PhoneSafe("passwords"), ::old, ::keep, System::currentTimeMillis) }
    fun vault() = words; val allowed by lazy { Allowed(this) }; val sounds by lazy { Sounds(this) }; fun metered() = getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
    fun models() = listOfNotNull(open, secret); /** The private pages were on the screen last. */ var front = false
    fun screen(hidden: Boolean) = screens[if (hidden) 1 else 0]; fun screen(hidden: Boolean, now: BrowserActivity?) { screens[if (hidden) 1 else 0] = now }
    /** The private pages wait behind the phone's own lock. */ var locked by mutableStateOf(false)
    val loads by lazy { Loads(::old, ::keep, System::currentTimeMillis, Downloads(this), { act -> scope.launch(Dispatchers.IO) { act() } }, { main.post(it) }) { l, from, done -> val r = WebRequest.Builder(l.link).apply { if (from > 0) addHeader("Range", "bytes=$from-") }.build(); GeckoWebExecutor(gecko.runtime).fetch(r, if (l.private) GeckoWebExecutor.FETCH_FLAGS_PRIVATE else 0).tell { a -> done(a?.coming()) } }.also { all -> val net = getSystemService(ConnectivityManager::class.java); net.registerNetworkCallback(android.net.NetworkRequest.Builder().addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED).build(), object : ConnectivityManager.NetworkCallback() { override fun onAvailable(n: android.net.Network) { main.post { all.onWifi(); if (all.busy > 0) LoadService.begin(this@BrowserApp) } } }) } }

    override fun onCreate() { super.onCreate(); if (!isMain()) return; val o = Options.read(old("options")); val last = old("forgot").toLongOrNull() ?: 0; if (o.forget == Forget.Close && old("closed") != "yes" || o.forget == Forget.Week && System.currentTimeMillis() - last > 7 * 86_400_000L) forgetFiles(); keep("closed", ""); if (last == 0L) keep("forgot", "${System.currentTimeMillis()}")
        File(cacheDir, "shared").deleteRecursively(); lent.forget(true); lent.forget(false); scope.launch(Dispatchers.IO) { lists.renew() }; scope.launch(Dispatchers.IO) { pages.list()?.map { it.substringBefore('.') }?.distinct()?.let { all -> launch(Dispatchers.Main) { open.loose(all).forEach(::drop) } } } }
    /** The engine runs its pages in other processes. They need nothing of this. */ private fun isMain() = getProcessName() == packageName

    // Small files, written behind the scenes
    private val waiting = ConcurrentHashMap<String, String>(); private val writer by lazy { Handler(HandlerThread("write").apply { start() }.looper) }
    private fun old(name: String): String = waiting[name] ?: try { File(folder, name).readText() } catch (_: IOException) { "" }
    fun fresh(name: String): String = old(name)
    /** Does [act] beside the screen and gives the answer to it. */ fun <T> beside(act: () -> T, done: (T) -> Unit) { scope.launch { done(withContext(Dispatchers.IO) { act() }) } }
    private fun keep(name: String, text: String) { if (waiting.put(name, text) == null) writer.postDelayed({ val now = waiting.remove(name) ?: return@postDelayed; try { val new = File(folder, "$name.new"); new.writeText(now); new.renameTo(File(folder, name)) } catch (_: IOException) { } }, if (name == "options" || name == "secret" || name == "vault") 0 else 400) }
    private fun drop(id: String) { File(pages, "$id.html").delete(); File(pages, "$id.jpg").delete() }

    fun forgetAll() { open.forget(0); gecko.forget(); keep("forgot", "${System.currentTimeMillis()}") }
    /** Before the first page of this run opens. */
    private fun forgetFiles() { for (n in listOf("visits", "searches", "pages", "groups", "shut")) { waiting.remove(n); File(folder, n).delete() }; gecko.forget(); keep("forgot", "${System.currentTimeMillis()}") }
    fun closing(hidden: Boolean) { val m = model(hidden); if (hidden) { m.shut(m.pages); secret = null; locked = false; loads.forgetHidden(); lent.forget(true) } else if (m.options.forget == Forget.Close) { m.shut(m.pages); m.said = null; forgetAll(); m.store(); keep("closed", "yes") } else m.store() }
    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); if (isMain() && level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) for (m in listOfNotNull(open, secret)) for (p in m.pages) if (p !== m.page && p.frame != null) { p.old = p.frame?.close(); p.frame = null } }
    fun online() = getSystemService(ConnectivityManager::class.java).activeNetwork != null
    fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}

/** The block lists: those that came with Browser, or newer ones from their makers. */
class Lists(private val app: BrowserApp) {
    private class One(val name: String, val pack: String, val kind: Kind, val link: String, val least: Long)
    private val all = listOf(One("easylist", "ads", Kind.Ads, "https://easylist.to/easylist/easylist.txt", 900_000), One("easyprivacy", "ads", Kind.Trackers, "https://easylist.to/easylist/easyprivacy.txt", 700_000), One("greek", "ads", Kind.Ads, "https://www.void.gr/kargig/void-gr-filters.txt", 20_000), One("cookie", "cookies", Kind.Cookies, "https://secure.fanboy.co.nz/fanboy-cookiemonster_ubo.txt", 500_000))
    private val folder = File(app.filesDir, "lists").apply { mkdirs() }; private val ready = CountDownLatch(1); @Volatile private var ads: Filters? = null; @Volatile private var cookies: Filters? = null; private val built by lazy { app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime }
    /** When the lists were renewed, or 0 for those that came with Browser. */ var at by mutableLongStateOf(renewed("ads")); private set
    init { Thread({ try { load() } catch (_: IOException) { } finally { ready.countDown() } }, "lists").start() }
    /** A page waits for them at the start, so nothing slips through. */
    fun ads(): Filters? { hold(); return ads }
    fun cookies(): Filters? { hold(); return cookies }
    private fun hold() { if (Looper.myLooper() != Looper.getMainLooper()) ready.await(15, TimeUnit.SECONDS) }
    /** [act] runs on the screen once the lists are there. */ fun soon(act: () -> Unit) { Thread { ready.await(15, TimeUnit.SECONDS); app.main.post(act) }.start() }
    private fun renewed(pack: String) = File(folder, "$pack.new-lists").lastModified().takeIf { it > built } ?: 0
    private fun load() { ads = open("ads"); cookies = open("cookies") }
    private fun read(file: File) = try { file.inputStream().channel.use { Filters.open(it.map(FileChannel.MapMode.READ_ONLY, 0, it.size())) } } catch (_: IOException) { null }
    private fun open(pack: String): Filters? { if (renewed(pack) > 0) read(File(folder, "$pack.new-lists"))?.let { return it }; val file = File(folder, "$pack-$built"); read(file)?.let { return it }
        folder.listFiles()?.forEach { if (it.name.startsWith("$pack-")) it.delete() }; val new = File(folder, "$pack-${android.os.Process.myPid()}.part"); GZIPInputStream(app.assets.open("lists/$pack.bin")).use { from -> new.outputStream().use { from.copyTo(it, 1 shl 16) } }; new.renameTo(file); return read(file) }
    /** Every four days, only where it costs nothing. */
    fun renew(now: Long = System.currentTimeMillis(), must: Boolean = false): Boolean { val net = app.getSystemService(ConnectivityManager::class.java); if (net.activeNetwork == null || !must && (now - at < 4 * 86_400_000L || net.isActiveNetworkMetered)) return false; var good = 0
        for ((pack, some) in all.groupBy { it.pack }) { val files = some.map { File(folder, "${it.name}.part") }; try { if (some.zip(files).all { (one, file) -> fetch(one, file) }) { val new = File(folder, "$pack.part"); new.writeBytes(Filters.pack(some.zip(files).map { (one, file) -> one.kind to file.bufferedReader() })); if (new.renameTo(File(folder, "$pack.new-lists"))) good++ } } catch (_: IOException) { } finally { files.forEach { it.delete() } } }
        if (good > 0) { load(); app.main.post { at = renewed("ads") } }; return good == 2 }
    private fun fetch(one: One, file: File): Boolean { val link = URL(one.link).openConnection() as HttpURLConnection; link.connectTimeout = 20_000; link.readTimeout = 30_000; link.setRequestProperty("User-Agent", "Mozilla/5.0")
        try { if (link.responseCode != 200) return false; var size = 0L; link.inputStream.use { from -> file.outputStream().use { to -> val part = ByteArray(65536); while (true) { val n = from.read(part); if (n < 0) break; size += n; if (size > 12_000_000) return false; to.write(part, 0, n) } } }; return size > one.least && file.bufferedReader().use { it.readLine().orEmpty().startsWith("[Adblock") } } finally { link.disconnect() } }
}
