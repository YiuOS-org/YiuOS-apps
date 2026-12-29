package org.yiuos.browser

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension
import java.io.File
import java.io.IOException

/** The engine that draws the pages: GeckoView by Mozilla. One for the whole app. */
class Gecko(private val app: BrowserApp) {
    private val main = Handler(Looper.getMainLooper()); private var line: WebExtension.Port? = null; private var count = 0; private val waiting = HashMap<Int, (String?) -> Unit>()
    private var helper: WebExtension? = null; private val met = ArrayList<(WebExtension) -> Unit>(); private val early = ArrayList<() -> Unit>(); private var ready = false
    val guard = Guard({ app.lists.ads() }, { app.lists.cookies() }, app::model)
    val runtime: GeckoRuntime = GeckoRuntime.create(app, GeckoRuntimeSettings.Builder().configFilePath(quiet().path)
        .contentBlocking(Quiet.blocking().build())
        .globalPrivacyControlEnabled(true).lowMemoryDetection(true).extensionsProcessEnabled(true).automaticFontSizeAdjustment(false).translationsOfferPopup(false).aboutConfigEnabled(false).loginAutofillEnabled(false).build()).also { it.setAutocompleteStorageDelegate(Forms(app::vault)); it.setWebNotificationDelegate(app.allowed) }

    private fun quiet() = File(app.filesDir, "engine.yaml").also { f -> val text = Quiet.text(); if (!f.exists() || f.readText() != text) f.writeText(text) }

    init {
        app.model(false).let { dress(it.options, it.dusk) }
        runtime.webExtensionController.ensureBuiltIn("resource://android/assets/guard/", "guard@yiuos.org").accept({ e -> helper = e; if (e != null) { met.forEach { it(e) }; met.clear() }; e?.setMessageDelegate(object : WebExtension.MessageDelegate { override fun onConnect(port: WebExtension.Port) = connected(port) }, "browser") }, { go() })
        // Pages open even if the helper does not answer.
        main.postDelayed(::go, 12_000); app.allowed.soon()
    }
    private var names: String? = null
    /** The settings that the engine has once for all pages. */
    fun dress(o: Options, dark: Boolean) { val s = runtime.settings; val c = s.contentBlocking; val own = if (o.block == Block.Own) o.mine else null; s.fontSizeFactor = o.size.part / 100f; s.preferredColorScheme = if (o.look.asks(dark)) GeckoRuntimeSettings.COLOR_SCHEME_DARK else GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
        c.setAntiTracking(if (own != null) (if (own.followers) FOLLOWERS and ContentBlocking.AntiTracking.FINGERPRINTING.inv() else 0) or (if (own.prints) ContentBlocking.AntiTracking.FINGERPRINTING else 0) else when (o.block) { Block.Off -> ContentBlocking.AntiTracking.NONE; Block.Strong -> ContentBlocking.AntiTracking.STRICT; else -> FOLLOWERS }); c.setQueryParameterStrippingEnabled(o.clean)
        s.setFingerprintingProtection(o.block == Block.Strong || own?.prints == true); s.setGlobalPrivacyControl(o.sell)
        if (names != o.names) { names = o.names; if (names != null) s.setTrustedRecursiveResolverUri(names!!); s.setTrustedRecursiveResolverMode(if (names != null) GeckoRuntimeSettings.TRR_MODE_FIRST else GeckoRuntimeSettings.TRR_MODE_OFF) } }
    private fun go() { if (ready) return; ready = true; early.forEach { it() }; early.clear() }
    /** The first page waits a moment, so that no ad slips through. */
    fun soon(act: () -> Unit) { if (ready) act() else early += act }
    /** The helper itself may come later than the first page. */
    fun helper(act: (WebExtension) -> Unit) { helper?.let(act) ?: met.add(act) }
    private fun connected(port: WebExtension.Port) { line = port; port.setDelegate(object : WebExtension.PortDelegate { override fun onPortMessage(m: Any, p: WebExtension.Port) { (m as? JSONObject)?.let(::heard) }; override fun onDisconnect(p: WebExtension.Port) { if (line === p) line = null } }) }
    private fun heard(m: JSONObject) { val tab = m.optInt("tab", -1); val hidden = m.optBoolean("hidden"); val top = m.optString("top"); fun back(o: JSONObject) { line?.postMessage(o.put("n", m.optInt("n"))) }
        when (m.optString("t")) {
            "ready" -> app.lists.soon(::go)
            "ask" -> back(JSONObject().put("no", guard.no(tab, m.optString("link"), top, m.optString("type"), hidden)))
            "hide" -> { val a = m.optJSONArray("names") ?: JSONArray(); val h = guard.hide(top, List(a.length()) { a.optString(it) }, m.optBoolean("first"), hidden); back(JSONObject().put("css", h.css).put("names", h.names).put("asks", h.asks).put("still", h.still).put("dim", h.dim)) }
            "new" -> guard.new(tab, m.optString("link"), hidden)
            "got" -> waiting.remove(m.optInt("n"))?.invoke(if (m.isNull("got")) null else m.optString("got"))
        } }
    /** Lets the helper do something in a page: "read" finds the article, "save" makes one file of it. */
    fun job(what: String, page: Page, most: Long, done: (String?) -> Unit) { val tab = guard.tab(page); val l = line; if (tab == null || l == null) return done(null); val n = ++count; waiting[n] = done; l.postMessage(JSONObject().put("what", what).put("tab", tab).put("n", n)); main.postDelayed({ waiting.remove(n)?.invoke(null) }, most) }

    /** What pages left behind: cookies, stores, copies. */
    fun forget(done: () -> Unit = {}) { runtime.storageController.clearData(StorageController.ClearFlags.ALL).accept({ done() }, { done() }) }
    fun forget(site: String, done: () -> Unit) { runtime.storageController.clearDataFromBaseDomain(site, StorageController.ClearFlags.ALL).accept({ done() }, { done() }) }

    companion object { /** What the engine keeps out by itself, besides our lists. */ const val FOLLOWERS = ContentBlocking.AntiTracking.AD or ContentBlocking.AntiTracking.ANALYTIC or ContentBlocking.AntiTracking.SOCIAL or ContentBlocking.AntiTracking.EMAIL or ContentBlocking.AntiTracking.CRYPTOMINING or ContentBlocking.AntiTracking.FINGERPRINTING }
}
/** The answer comes on the screen's own thread, or null. */
internal fun <T> GeckoResult<T>.tell(done: (T?) -> Unit) = accept({ done(it) }, { done(null) })
