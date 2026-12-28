package org.yiuos.cgv

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import org.mozilla.geckoview.WebRequestError

/** What a page tells, whichever engine draws it. */
interface Told { fun moved(link: String) {}; fun titled(title: String) {}; fun ready(well: Boolean) {}; fun crashed() {}; fun backs(can: Boolean) {} }

/** One page. The rest of the app does not know which engine is behind it. */
interface Frame { val engine: Engine; val view: View; fun load(link: String); fun test(); fun back(); fun forget(done: () -> Unit); fun close() }

/** Mozilla's engine. Nothing is reported to anyone, and Google's lists of bad sites are off. */
object Gecko {
    private var made: GeckoRuntime? = null
    fun runtime(context: Context): GeckoRuntime = made ?: GeckoRuntime.create(context.applicationContext, GeckoRuntimeSettings.Builder()
        .contentBlocking(ContentBlocking.Settings.Builder().safeBrowsing(ContentBlocking.SafeBrowsing.NONE).cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS).build())
        .extensionsProcessEnabled(true).globalPrivacyControlEnabled(true).lowMemoryDetection(true).build()).also { made = it
        // Passkeys would go through Google's library, which is left out. A page is told that there are none.
        GeckoPreferenceController.setGeckoPref("security.webauth.webauthn", false, GeckoPreferenceController.PREF_BRANCH_DEFAULT) }
    private const val BLOCKER = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"
    fun blocker(context: Context, done: (WebExtension?) -> Unit) { runtime(context).webExtensionController.list().accept({ all -> done(all?.firstOrNull { it.id == "uBlock0@raymondhill.net" }) }, { done(null) }) }
    /** [on] adds the blocker, or takes it out again. The person asked for it with the switch. */
    fun block(context: Context, on: Boolean, done: (Boolean) -> Unit) { val c = runtime(context).webExtensionController
        c.promptDelegate = object : WebExtensionController.PromptDelegate { override fun onInstallPromptRequest(e: WebExtension, a: Array<String>, b: Array<String>, d: Array<String>): GeckoResult<WebExtension.PermissionPromptResponse> = GeckoResult.fromValue(WebExtension.PermissionPromptResponse(true, false, false)) }
        if (on) c.install(BLOCKER).accept({ done(true) }, { done(false) }) else blocker(context) { e -> if (e == null) done(false) else c.uninstall(e).accept({ done(false) }, { done(true) }) } }
}

class GeckoFrame(context: Context, told: Told) : Frame {
    override val engine = Engine.Gecko
    private val runtime = Gecko.runtime(context); private val session = GeckoSession(); override val view = GeckoView(context)
    init {
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(s: GeckoSession, title: String?) = told.titled(title.orEmpty())
            override fun onCrash(s: GeckoSession) = told.crashed()
            override fun onKill(s: GeckoSession) = told.crashed()
        }
        session.progressDelegate = object : GeckoSession.ProgressDelegate { override fun onPageStop(s: GeckoSession, well: Boolean) = told.ready(well) }
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(s: GeckoSession, link: String?, rights: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, gesture: Boolean) = told.moved(link.orEmpty())
            override fun onCanGoBack(s: GeckoSession, can: Boolean) = told.backs(can)
            override fun onLoadRequest(s: GeckoSession, r: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny> = GeckoResult.fromValue(if (r.uri.substringBefore(':') in setOf("http", "https", "about", "blob", "data", "resource")) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
            override fun onNewSession(s: GeckoSession, link: String): GeckoResult<GeckoSession>? { session.loadUri(link); return null }
            override fun onLoadError(s: GeckoSession, link: String?, e: WebRequestError): GeckoResult<String>? { told.ready(false); return null }
        }
        session.open(runtime); view.setSession(session)
    }
    override fun load(link: String) = session.loadUri(link)
    override fun test() = session.loadUri("resource://android/assets/race/test.html")
    override fun back() = session.goBack()
    override fun forget(done: () -> Unit) { runtime.storageController.clearData(StorageController.ClearFlags.ALL_CACHES).accept({ done() }, { done() }) }
    override fun close() { view.releaseSession(); session.close() }
}

/** Chromium, with V8, as Android keeps it for all apps. */
@SuppressLint("SetJavaScriptEnabled")
class ChromiumFrame(context: Context, told: Told) : Frame {
    override val engine = Engine.Chromium; override val view = WebView(context); private var gone = false; private var well = true
    init {
        val s = view.settings; s.javaScriptEnabled = true; s.domStorageEnabled = true; s.builtInZoomControls = true; s.displayZoomControls = false; s.useWideViewPort = true; s.loadWithOverviewMode = true; s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW; s.allowContentAccess = false; s.safeBrowsingEnabled = false
        s.userAgentString = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${Regex("Chrome/(\\d+)").find(s.userAgentString)?.groupValues?.get(1) ?: "120"}.0.0.0 Mobile Safari/537.36"
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, false)
        view.webChromeClient = object : WebChromeClient() { override fun onReceivedTitle(v: WebView, title: String?) = told.titled(title.orEmpty()) }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.scheme !in setOf("http", "https", "about", "blob", "data")
            override fun onPageStarted(v: WebView, link: String, icon: Bitmap?) { well = true; told.moved(link) }
            override fun onPageFinished(v: WebView, link: String) = told.ready(well)
            override fun doUpdateVisitedHistory(v: WebView, link: String, again: Boolean) { told.moved(link); told.backs(v.canGoBack()) }
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) { if (r.isForMainFrame) well = false }
            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { gone = true; told.crashed(); return true }
        }
    }
    override fun load(link: String) { view.settings.allowFileAccess = false; view.loadUrl(link) }
    override fun test() { view.settings.allowFileAccess = true; view.loadUrl("file:///android_asset/race/test.html") }
    override fun back() { if (view.canGoBack()) view.goBack() }
    override fun forget(done: () -> Unit) { if (!gone) view.clearCache(true); done() }
    override fun close() { (view.parent as? android.view.ViewGroup)?.removeView(view); if (!gone) view.stopLoading(); view.destroy() }
}
