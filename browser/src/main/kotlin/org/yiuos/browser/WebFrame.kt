package org.yiuos.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Message
import android.print.PrintAttributes
import android.print.PrintManager
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.io.File

/** One page, drawn by the web view of Android. */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class WebFrame(private val app: BrowserApp, private val page: Page) : Frame {
    private val context = MutableContextWrapper(app.activity ?: app); val view = WebView(context); private val model get() = app.model
    @Volatile private var host = ""; @Volatile private var block = Block.Normal; @Volatile private var cookies = true; @Volatile private var calm = emptySet<String>(); private var options = Options(); private var scripts = true; private var number = 0; private var computer = false; private val plainAgent: String
    private var names = HashSet<String>()

    init {
        view.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        val s = view.settings; plainAgent = agent(s.userAgentString); s.userAgentString = plainAgent; s.domStorageEnabled = true; s.builtInZoomControls = true; s.displayZoomControls = false; s.useWideViewPort = true; s.loadWithOverviewMode = true; s.setSupportMultipleWindows(true); s.javaScriptCanOpenWindowsAutomatically = false; s.allowFileAccess = false; s.allowContentAccess = false; s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW; s.safeBrowsingEnabled = false
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, false)
        // Without these a site would learn which app and phone this is.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, emptySet())
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ATTRIBUTION_REGISTRATION_BEHAVIOR)) WebSettingsCompat.setAttributionRegistrationBehavior(s, WebSettingsCompat.ATTRIBUTION_BEHAVIOR_DISABLED)
        view.webViewClient = Client(); view.webChromeClient = Chrome(); view.setFindListener { at, all, done -> if (done) model.found = (if (all == 0) 0 else at + 1) to all }
        view.setDownloadListener { link, _, about, type, size -> download(link, about, type, size) }; view.setOnLongClickListener { hold() }
        page.old?.let { (it as? Bundle)?.let(view::restoreState) }
    }
    private fun agent(of: String): String { val chrome = Regex("Chrome/(\\d+)").find(of)?.groupValues?.get(1) ?: "120"; return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome.0.0.0 Mobile Safari/537.36" }
    private fun hints(mobile: Boolean) { if (!WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) return; val major = Regex("Chrome/(\\d+)").find(plainAgent)!!.groupValues[1]; fun brand(n: String, v: String) = UserAgentMetadata.BrandVersion.Builder().setBrand(n).setMajorVersion(v).setFullVersion("$v.0.0.0").build()
        try { WebSettingsCompat.setUserAgentMetadata(view.settings, UserAgentMetadata.Builder().setBrandVersionList(listOf(brand("Chromium", major), brand("Not A;Brand", "99"))).setFullVersion("$major.0.0.0").setPlatform(if (mobile) "Android" else "Linux").setPlatformVersion("").setArchitecture("").setModel("").setMobile(mobile).build()) } catch (_: RuntimeException) { } }

    override fun load(link: String) { page.old = null; view.settings.allowFileAccess = false; view.settings.javaScriptEnabled = scripts; host = Address.host(link)
        // An older web view adds the name of the app to each request. An empty one takes its place.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) view.loadUrl(link) else view.loadUrl(link, mapOf("X-Requested-With" to "")) }
    override fun back() = view.goBack()
    override fun forward() = view.goForward()
    override fun reload() = view.reload()
    override fun stop() { view.stopLoading(); page.part = 100 }
    override fun computer(on: Boolean) { computer = on;  hints(!on); view.settings.userAgentString = if (on) plainAgent.replace("Linux; Android 10; K", "X11; Linux x86_64").replace(" Mobile", "") else plainAgent; if (page.link.isNotEmpty() && view.url != null) view.reload() }
    override fun set(options: Options, block: Block, scripts: Boolean) { this.options = options; this.block = block; this.scripts = scripts; cookies = options.cookies; val s = view.settings; if (page.kept == null) s.javaScriptEnabled = scripts; s.textZoom = options.size.part
        val dark = options.dark; if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, dark) else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) { val night = app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES; @Suppress("DEPRECATION") WebSettingsCompat.setForceDark(s, if (dark && night) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF) }; if (!computer) hints(true) }
    override fun find(text: String) { if (text.isEmpty()) { view.clearMatches(); model.found = null } else view.findAllAsync(text) }
    override fun findNext(down: Boolean) = view.findNext(down)
    override fun findEnd() { view.clearMatches(); model.found = null }
    private fun asset(name: String) = app.assets.open(name).use { it.readBytes().decodeToString() }
    private fun ask(script: String, done: (String?) -> Unit) = view.evaluateJavascript(script) { r -> done(try { JSONTokener(r ?: "null").nextValue() as? String } catch (_: JSONException) { null }) }
    override fun read(done: (Article?) -> Unit) { val now = number; var told = false; val once = { a: Article? -> if (!told) { told = true; done(a) } }; if (!view.settings.javaScriptEnabled) return done(null); view.postDelayed({ once(null) }, 15_000); ask("(function(){var module;" + asset("read/Readability.js") + ";return " + asset("read/article.js").trim() + "})()") { t -> once(if (now == number) Article.read(t, page.link) else null) } }
    override fun save(id: String, done: (Long) -> Unit) { val file = File(app.pages, "$id.mht"); view.saveWebArchive(file.path, false) { path -> val size = if (path == null) 0 else file.length(); if (size > 0) picture(480, 480)?.let { p -> try { File(app.pages, "$id.jpg").outputStream().use { p.compress(Bitmap.CompressFormat.JPEG, 85, it) } } catch (_: java.io.IOException) { } } else file.delete(); done(size) } }
    /** A saved page may open its own file and nothing else. */
    override fun open(kept: Kept) { host = ""; view.settings.javaScriptEnabled = false; view.settings.allowFileAccess = true; view.loadUrl(Uri.fromFile(File(app.pages, kept.id + ".mht")).toString()) }
    private fun picture(wide: Int, high: Int): Bitmap? { if (view.width == 0 || view.height == 0) return null; return try { Bitmap.createBitmap(wide, high, Bitmap.Config.RGB_565).also { b -> val c = Canvas(b); c.drawColor(-1); val by = wide / view.width.toFloat(); c.scale(by, by); c.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat()); view.draw(c) } } catch (_: RuntimeException) { null } catch (_: OutOfMemoryError) { null } }
    override fun picture(done: (ImageBitmap?) -> Unit) = done(picture(360, 400)?.asImageBitmap())
    override fun print() { val now = app.activity ?: return; now.getSystemService(PrintManager::class.java).print(page.shown, view.createPrintDocumentAdapter(page.shown), PrintAttributes.Builder().build()) }
    override fun show(on: Boolean) { context.baseContext = app.activity ?: app; if (on) view.onResume() else view.onPause() }
    override fun close(): Any? { number++; val b = Bundle(); view.saveState(b); (view.parent as? ViewGroup)?.removeView(view); view.stopLoading(); if (app.hidden) { view.clearHistory(); view.clearFormData() }; view.destroy(); return b.takeIf { !it.isEmpty && page.kept == null } }

    /** Hides what is left of ads, says no to cookies, and looks if there is something to read. */
    private fun tidy(now: Int, first: Boolean) { if (now != number || page.kept != null || !view.settings.javaScriptEnabled) return; val lists = ArrayList<Filters>(2); if (block != Block.Off && "elemhide" !in calm) app.lists.ads()?.let(lists::add); if (cookies) app.lists.cookies()?.let(lists::add); if (lists.isEmpty()) return
        fun put(css: List<String>) { if (css.isEmpty()) return; val text = css.joinToString("\n") { "$it{display:none!important}" }; view.evaluateJavascript("(function(){var s=document.createElement('style');s.textContent=${JSONObject.quote(text)};(function add(){var r=document.head||document.documentElement;if(r)r.appendChild(s);else setTimeout(add,16)})()})()", null) }
        if (first) put(lists.flatMap { it.hides(host) + if ("generichide" in calm) emptyList() else it.hides(host, emptyList(), true) })
        if ("generichide" !in calm) ask(names0) { t -> if (now != number || t == null) return@ask; val new = t.split('\n').filter { it.isNotEmpty() && names.add(it) }; if (new.isNotEmpty()) put(lists.flatMap { it.hides(host, new) }) }
        if (cookies && !page.answered) ask(no) { if (now == number && it == "no") model.answered(page) } }
    private val names0 by lazy { asset("page/names.js") }; private val no by lazy { asset("page/no.js") }
    /** A computer has a wide window, whatever the page says about phones. */
    private fun widen(now: Int) { if (now == number && computer && page.kept == null) view.evaluateJavascript("(function(){var m=document.querySelectorAll('meta[name=viewport]');var t='width=1100,minimum-scale=0.2';for(var i=0;i<m.length;i++)if(m[i].content.indexOf('width=1100')!==0)m[i].content=t})()") { far(now) } }
    /** It starts zoomed out, so that the whole width can be seen. The person may zoom in after that. */
    private fun far(now: Int) { @Suppress("DEPRECATION") if (now == number && !wide) { if (view.scale > view.width / 1100f * 1.15f) view.zoomBy(.1f) else wide = true } }
    private var wide = false
    private fun begin(link: String) { number++; wide = false; names = HashSet(); val now = number; if (computer) for (t in listOf(0L, 200L, 500L, 1000L, 1800L, 3000L, 4500L, 7000L)) view.postDelayed({ widen(now) }, t); for ((i, t) in listOf(0L, 700L, 1800L, 4000L, 8000L).withIndex()) view.postDelayed({ tidy(now, i == 0) }, t) }

    private fun blocked(request: WebResourceRequest): Kind? { val link = request.url.toString(); if (!link.startsWith("http")) return null; val type = Ask.of(link, request.requestHeaders.entries.firstOrNull { it.key.equals("Accept", true) }?.value.orEmpty()); val at = host
        if (block != Block.Off && "document" !in calm) app.lists.ads()?.check(link, at, type, block == Block.Strong)?.let { return it }; if (cookies) app.lists.cookies()?.check(link, at, type)?.let { return it }; return null }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (page.kept != null) return if (request.url.scheme == "file" && request.url.path.orEmpty().startsWith(app.pages.path) || request.url.scheme in setOf("cid", "data")) null else nothing()
            if (request.isForMainFrame) { host = Address.host(request.url.toString()); calm = if (block == Block.Strong) emptySet() else app.lists.ads()?.calm(request.url.toString()).orEmpty(); app.main.post { model.begun(page, request.url.toString()) }; return null }
            val kind = blocked(request) ?: return null; app.main.post { model.blocked(page, kind) }; return nothing() }
        private fun nothing() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
        override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean { val link = request.url.toString(); val s = request.url.scheme?.lowercase()
            if (page.kept != null) { if (s == "http" || s == "https") model.load(link, page); return true }
            if (s == "http" || s == "https") return request.isForMainFrame && model.leaves(link, page); if (s in setOf("about", "blob", "data", "javascript")) return false; if (s == "file" || s == "content") return true
            if (request.isForMainFrame && (request.hasGesture() || request.isRedirect)) app.activity?.leave(link, page); return true }
        override fun onPageStarted(v: WebView, link: String, icon: Bitmap?) { host = Address.host(link); if (page.kept == null) { model.started(page, link); begin(link) } }
        override fun onPageCommitVisible(v: WebView, link: String) { tidy(number, true) }
        override fun onPageFinished(v: WebView, link: String) { model.finished(page, link); tidy(number, false); val now = number; if (page.kept == null && v.settings.javaScriptEnabled && link.startsWith("http")) v.evaluateJavascript("(function(){var module;" + asset("read/Readability-readerable.js") + ";return isProbablyReaderable(document)})()") { r -> if (now == number) { page.readable = r == "true"; if (page.readable && options.reader && model.page === page && java.net.URI.create(link.substringBefore('?').substringBefore('#').replace(Regex("[^\\x21-\\x7e]"), "a")).path.orEmpty().length > 12) app.activity?.readNow() } } }
        override fun doUpdateVisitedHistory(v: WebView, link: String, again: Boolean) { model.moved(page, link, v.canGoBack(), v.canGoForward()) }
        override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) { if (request.isForMainFrame && error.errorCode != -1 || request.isForMainFrame && page.wanted.isNotEmpty()) model.broken(page, if (error.errorCode == ERROR_HOST_LOOKUP && !app.online() || error.errorCode == ERROR_CONNECT && !app.online()) Trouble.Offline else Trouble.Gone) }
        override fun onReceivedSslError(v: WebView, handler: SslErrorHandler, error: SslError) { handler.cancel(); if (Address.host(error.url) == host) model.broken(page, Trouble.Fake) }
        override fun onReceivedHttpAuthRequest(v: WebView, handler: HttpAuthHandler, host: String, realm: String?) { model.question = Question.Login(host, { a, b -> handler.proceed(a, b) }, handler::cancel) }
        override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean { for (p in model.pages) if ((p.frame as? WebFrame)?.view === v) { (v.parent as? ViewGroup)?.removeView(v); p.frame = null; p.old = null; p.trouble = Trouble.Tired }; v.destroy(); return true }
        override fun onSafeBrowsingHit(v: WebView, r: WebResourceRequest, threat: Int, response: SafeBrowsingResponse) = response.proceed(false)
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(v: WebView, part: Int) = model.progress(page, part)
        override fun onReceivedTitle(v: WebView, title: String?) = model.named(page, title.orEmpty())
        override fun onCreateWindow(v: WebView, dialog: Boolean, gesture: Boolean, result: Message): Boolean { if (!gesture) { model.blocked(page, Kind.Ads); return false }; val new = model.fresh(); new.fromPage = true; val f = model.frame(new) as WebFrame; (result.obj as WebView.WebViewTransport).webView = f.view; result.sendToTarget(); return true }
        override fun onCloseWindow(v: WebView) = model.shut(listOf(page))
        private fun tell(text: String, ask: Boolean, start: String?, r: JsResult): Boolean { if (model.page !== page || page.kept != null || model.question != null) { r.cancel(); return true }; model.question = Question.Tell(Address.shown(page.link), text, ask, start) { a -> if (a == null) r.cancel() else if (r is JsPromptResult) r.confirm(a) else r.confirm() }; return true }
        override fun onJsAlert(v: WebView, l: String, t: String?, r: JsResult) = tell(t.orEmpty(), false, null, r)
        override fun onJsConfirm(v: WebView, l: String, t: String?, r: JsResult) = tell(t.orEmpty(), true, null, r)
        override fun onJsPrompt(v: WebView, l: String, t: String?, d: String?, r: JsPromptResult) = tell(t.orEmpty(), true, d.orEmpty(), r)
        override fun onJsBeforeUnload(v: WebView, l: String, t: String?, r: JsResult): Boolean { r.confirm(); return true }
        override fun onShowFileChooser(v: WebView, done: ValueCallback<Array<Uri>>, what: FileChooserParams): Boolean { val a = app.activity ?: return false; a.choose(what, done); return true }
        override fun onPermissionRequest(r: PermissionRequest) { val cam = PermissionRequest.RESOURCE_VIDEO_CAPTURE in r.resources; val mic = PermissionRequest.RESOURCE_AUDIO_CAPTURE in r.resources; val a = app.activity; if (!cam && !mic || a == null || model.page !== page || model.question != null) { r.deny(); return }
            model.question = Question.May(Address.shown(r.origin.toString()), if (cam && mic) "camera and microphone" else if (cam) "camera" else "microphone", "Only until you leave this page") { yes -> if (!yes) r.deny() else a.permit(listOfNotNull("android.permission.CAMERA".takeIf { cam }, "android.permission.RECORD_AUDIO".takeIf { mic })) { ok -> if (ok) r.grant(r.resources.filter { it == PermissionRequest.RESOURCE_VIDEO_CAPTURE || it == PermissionRequest.RESOURCE_AUDIO_CAPTURE }.toTypedArray()) else r.deny() } } }
        override fun onGeolocationPermissionsShowPrompt(origin: String, done: GeolocationPermissions.Callback) { val a = app.activity; if (a == null || model.page !== page || model.question != null) { done.invoke(origin, false, false); return }; model.question = Question.May(Address.shown(origin), "place", "Roughly where you are, only this time") { yes -> if (!yes) done.invoke(origin, false, false) else a.permit(listOf("android.permission.ACCESS_COARSE_LOCATION")) { done.invoke(origin, it, false) } } }
        override fun onShowCustomView(v: View, done: CustomViewCallback) { app.activity?.whole(v) { done.onCustomViewHidden() } ?: done.onCustomViewHidden() }
        override fun onHideCustomView() { app.activity?.whole(null) {} }
        override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8)
    }

    private fun hold(): Boolean { val hit = view.hitTestResult; val link = when (hit.type) { WebView.HitTestResult.SRC_ANCHOR_TYPE -> hit.extra; WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> null; WebView.HitTestResult.IMAGE_TYPE -> ""; else -> return false }; val picture = hit.extra.takeIf { hit.type != WebView.HitTestResult.SRC_ANCHOR_TYPE }
        if (hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE || hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE) { val back = android.os.Handler(android.os.Looper.getMainLooper()) { m -> val to = m.data.getString("url") ?: link; show(to, picture, m.data.getString("title").orEmpty()); true }; view.requestFocusNodeHref(back.obtainMessage()) } else show(null, picture, ""); return true }
    private fun show(link: String?, picture: String?, name: String) { val l = link?.takeIf { it.startsWith("http") }; val p = picture?.takeIf { it.startsWith("http") || it.startsWith("data:image") }; if (l != null || p != null) model.question = Question.Hold(Address.shown(l ?: page.link), l, p, name.trim()) }
    private fun download(link: String, about: String?, type: String?, size: Long) { val agent = view.settings.userAgentString; if (view.copyBackForwardList().size == 0 && model.pages.size > 1) app.main.post { model.shut(listOf(page)); model.said = null }; fun ask(name: String) { model.question = Question.Load(Address.shown(if (link.startsWith("http")) link else page.link), name, size) { app.activity?.load(link, name, type, agent, page.link, this) } }; val name = URLUtil.guessFileName(link, about, type)
        // A file that the page made has its name only in the page.
        if (link.startsWith("http")) ask(name) else ask("(function(){var l=document.links;for(var i=0;i<l.length;i++)if(l[i].href===${JSONObject.quote(link)})return l[i].download;return ''})()") { t -> ask(t?.replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]"), "-")?.trim('.', ' ')?.takeLast(120)?.ifEmpty { null } ?: name) } }
    /** Files that the page made itself exist only inside of it, so they are carried out in pieces. */
    fun carry(link: String, done: (String?) -> Unit) { val now = number; val key = "y" + java.util.UUID.randomUUID().toString().filter { it.isLetterOrDigit() }
        view.evaluateJavascript("(function(){window.$key='';fetch(${JSONObject.quote(link)}).then(function(r){return r.blob()}).then(function(b){if(b.size>40000000)throw 1;var f=new FileReader();f.onload=function(){window.$key=f.result};f.onerror=function(){window.$key='x'};f.readAsDataURL(b)}).catch(function(){window.$key='x'})})()", null); var tries = 0
        fun look() { if (now != number || tries++ > 100) return done(null); ask("window.$key") { t -> if (t.isNullOrEmpty()) view.postDelayed(::look, 200) else { view.evaluateJavascript("delete window.$key", null); done(t.takeIf { it.startsWith("data:") }) } } }
        look() }
}
