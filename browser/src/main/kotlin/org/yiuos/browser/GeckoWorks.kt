package org.yiuos.browser

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.mozilla.geckoview.*
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Extensions in the engine, and Mozilla's list of them. Nothing about the phone or the person is sent there. */
class GeckoWorks(private val app: BrowserApp) : Works {
    private val gecko get() = app.gecko; private val control get() = gecko.runtime.webExtensionController; private val all = LinkedHashMap<String, WebExtension>(); private val extras get() = app.extras
    private val general = HashMap<String, WebExtension.Action>(); private val special = HashMap<Pair<String, Int>, WebExtension.Action>(); private val pictures = HashMap<String, ImageBitmap?>(); private var tired = false

    fun start() { control.setPromptDelegate(Prompts()); control.setExtensionProcessDelegate(object : WebExtensionController.ExtensionProcessDelegate { override fun onDisabledProcessSpawning() { tired = true } }) }
    /** The engine stops the extensions when they broke several times. They get another try when Browser is opened again. */ fun awake() { if (tired) { tired = false; control.enableExtensionProcessSpawning() } }

    override fun list(done: (List<Ext>) -> Unit) { control.list().tell { l -> val some = l.orEmpty().filter { !it.isBuiltIn }; all.clear(); for (e in some) { all[e.id] = e; dress(e) }; for (m in app.models()) for (p in m.pages) (p.frame as? GeckoFrame)?.let { f -> dress(f, p) }
        done(some.map(::ext)); for (e in some) if (e.id !in pictures) { pictures[e.id] = null; e.metaData.icon.getBitmap(144).tell { b -> if (b != null) { pictures[e.id] = b.asImageBitmap(); extras.fresh() } } } } }
    private fun ext(e: WebExtension): Ext { val m = e.metaData; val off = m.disabledFlags; val why = when { off and (WebExtension.DisabledFlags.BLOCKLIST or WebExtension.DisabledFlags.SOFT_BLOCKLIST) != 0 -> "Stopped by Mozilla because it does harm"; off and WebExtension.DisabledFlags.SIGNATURE != 0 -> "Its signature is not right"; off and WebExtension.DisabledFlags.APP_VERSION != 0 -> "It does not fit this version of Browser"; else -> null }
        return Ext(e.id, bare(m.name ?: e.id), m.description.orEmpty().replace(Regex("\\s+"), " ").trim(), m.version, m.creatorName.orEmpty(), (m.homepageUrl ?: m.amoListingUrl).orEmpty().takeIf { it.startsWith("https://") }.orEmpty(), m.enabled, why, m.allowedInPrivateBrowsing, m.incognito != "not_allowed", m.optionsPageUrl != null, rights(m), m.isRecommended, e.id in general, pictures[e.id]) }
    private fun rights(m: WebExtension.MetaData) = Rights.of((m.requiredPermissions + m.requiredOrigins + m.grantedOptionalPermissions + m.grantedOptionalOrigins).toList(), (m.requiredDataCollectionPermissions + m.grantedOptionalDataCollectionPermissions).toList())

    // Adding and taking out
    override fun add(link: String, file: Boolean, done: (String?) -> Unit) { control.install(link, if (file) WebExtensionController.INSTALLATION_METHOD_FROM_FILE else WebExtensionController.INSTALLATION_METHOD_MANAGER).accept({ done(null) }, { e -> done(wrong(e)) }) }
    private fun wrong(e: Throwable?): String { return when ((e as? WebExtension.InstallException)?.code) { WebExtension.InstallException.ErrorCodes.ERROR_USER_CANCELED -> ""; WebExtension.InstallException.ErrorCodes.ERROR_NETWORK_FAILURE -> "It could not be fetched. Try again later"; WebExtension.InstallException.ErrorCodes.ERROR_SIGNEDSTATE_REQUIRED -> "Mozilla did not sign it, so the engine does not take it"; WebExtension.InstallException.ErrorCodes.ERROR_CORRUPT_FILE, WebExtension.InstallException.ErrorCodes.ERROR_UNEXPECTED_ADDON_TYPE, WebExtension.InstallException.ErrorCodes.ERROR_UNSUPPORTED_ADDON_TYPE, WebExtension.InstallException.ErrorCodes.ERROR_FILE_ACCESS -> "This file is not an extension"
        WebExtension.InstallException.ErrorCodes.ERROR_INCOMPATIBLE -> "It does not fit this version of Browser"; WebExtension.InstallException.ErrorCodes.ERROR_BLOCKLISTED, WebExtension.InstallException.ErrorCodes.ERROR_SOFT_BLOCKED -> "Mozilla stopped it because it does harm"; else -> "It could not be added" } }
    override fun on(id: String, on: Boolean, done: () -> Unit) { val e = all[id] ?: return done(); (if (on) control.enable(e, WebExtensionController.EnableSource.USER) else control.disable(e, WebExtensionController.EnableSource.USER)).tell { if (!on) forgetActions(id); done() } }
    override fun hidden(id: String, on: Boolean, done: () -> Unit) { val e = all[id] ?: return done(); control.setAllowedInPrivateBrowsing(e, on).tell { done() } }
    override fun remove(id: String, done: () -> Unit) { val e = all[id] ?: return done(); control.uninstall(e).accept({ forgetActions(id); pictures.remove(id); done() }, { done() }) }
    override fun renew(id: String, done: (String?) -> Unit) { val e = all[id] ?: return done(""); control.update(e).accept({ n -> pictures.remove(id); done(if (n == null) "There is nothing newer yet" else null) }, { x -> done(wrong(x)) }) }
    private fun forgetActions(id: String) { general.remove(id); special.keys.filter { it.first == id }.forEach(special::remove) }

    private inner class Prompts : WebExtensionController.PromptDelegate {
        override fun onInstallPromptRequest(e: WebExtension, permissions: Array<String>, origins: Array<String>, data: Array<String>): GeckoResult<WebExtension.PermissionPromptResponse> { val r = GeckoResult<WebExtension.PermissionPromptResponse>(); extras.asked(ext(e), Rights.of((permissions + origins).toList(), data.toList()), false) { yes, hidden -> r.complete(WebExtension.PermissionPromptResponse(yes, hidden, false)) }; e.metaData.icon.getBitmap(144).tell { b -> extras.wish?.let { w -> if (w.ext.id == e.id && b != null) extras.pictured(b.asImageBitmap()) } }; return r }
        override fun onUpdatePrompt(e: WebExtension, permissions: Array<String>, origins: Array<String>, data: Array<String>) = more(e, permissions + origins, data, true)
        override fun onOptionalPrompt(e: WebExtension, permissions: Array<String>, origins: Array<String>, data: Array<String>) = more(e, permissions + origins, data, false)
        private fun more(e: WebExtension, asks: Array<String>, data: Array<String>, renewal: Boolean): GeckoResult<AllowOrDeny> { val rights = Rights.of(asks.toList(), data.toList()); if (rights.isEmpty()) return GeckoResult.allow(); val r = GeckoResult<AllowOrDeny>(); extras.asked(ext(e), rights, renewal, true) { yes, _ -> r.complete(if (yes) AllowOrDeny.ALLOW else AllowOrDeny.DENY) }; return r }
    }

    // Their buttons and windows
    private fun dress(e: WebExtension) { e.setActionDelegate(Buttons(null)); e.setTabDelegate(object : WebExtension.TabDelegate {
        override fun onNewTab(from: WebExtension, d: WebExtension.CreateTabDetails): GeckoResult<GeckoSession>? { val link = d.url.orEmpty(); if (!link.startsWith("http")) return GeckoResult.fromValue(open(from, true, false).session)
            val m = app.model(app.front); val here = m.page.id; val new = m.fresh(); new.fromPage = true; new.handed = true; new.link = link; extras.window = null; val f = m.frame(new) as GeckoFrame; if (d.active == false) m.pages.find { it.id == here }?.let(m::see); return GeckoResult.fromValue(f.session) }
        override fun onOpenOptionsPage(from: WebExtension) = options(from.id) }); e.setDownloadDelegate(Files()) }
    /** Each page tells the extensions apart, so that a badge belongs to one page. */
    fun dress(f: GeckoFrame, p: Page) { for (e in all.values) { val c = f.session.webExtensionController; c.setActionDelegate(e, Buttons(p)); c.setTabDelegate(e, object : WebExtension.SessionTabDelegate {
        override fun onCloseTab(from: WebExtension?, s: GeckoSession): GeckoResult<AllowOrDeny> { app.model(p.hidden).shut(listOf(p)); return GeckoResult.allow() }
        override fun onUpdateTab(from: WebExtension, s: GeckoSession, d: WebExtension.UpdateTabDetails): GeckoResult<AllowOrDeny> { if (d.active == true) app.model(p.hidden).see(p); return if (d.url == null || d.url!!.startsWith("http") || d.url!!.startsWith("moz-extension:")) GeckoResult.allow() else GeckoResult.deny() } }) } }
    fun gone(p: Page) { special.keys.filter { it.second == p.id }.forEach(special::remove); extras.left(p.id) }
    private inner class Buttons(private val page: Page?) : WebExtension.ActionDelegate {
        override fun onBrowserAction(e: WebExtension, s: GeckoSession?, a: WebExtension.Action) { val base = general[e.id]; val fresh = page == null && base == null; if (page == null) general[e.id] = a else special[e.id to page.id] = a; val whole = if (page != null && base != null) a.withDefault(base) else a
            extras.sign(e.id, page?.id, Sign(whole.badgeText.orEmpty(), whole.title.orEmpty(), null)); if (fresh) extras.fresh() }
        override fun onTogglePopup(e: WebExtension, a: WebExtension.Action): GeckoResult<GeckoSession>? { if (extras.window?.id == e.id) { extras.window = null; return null }; return GeckoResult.fromValue(open(e, false, true).session) }
        override fun onOpenPopup(e: WebExtension, a: WebExtension.Action): GeckoResult<GeckoSession>? = GeckoResult.fromValue(open(e, false, true).session)
    }
    override fun click(id: String) { (general[id] ?: return).click() }
    override fun options(id: String) { val e = all[id] ?: return; val link = e.metaData.optionsPageUrl ?: return; open(e, true, true).session.loadUri(link) }
    private fun open(e: WebExtension, whole: Boolean, now: Boolean): GeckoWindow { val w = GeckoWindow(app, app.front) { extras.window?.let { x -> if (x.session === it) extras.window = null } }; if (now) w.session.open(gecko.runtime); extras.window = Window(e.id, bare(e.metaData.name ?: e.id), whole, app.front, w, w::close); return w }

    private inner class Files : WebExtension.DownloadDelegate {
        override fun onDownload(e: WebExtension, d: WebExtension.DownloadRequest): GeckoResult<WebExtension.DownloadInitData>? { val on = app.screen(app.front) ?: return null; val r = GeckoResult<WebExtension.DownloadInitData>(); GeckoWebExecutor(gecko.runtime).fetch(d.request, if (app.front) GeckoWebExecutor.FETCH_FLAGS_PRIVATE else 0).accept({ a -> if (a == null || !d.allowHttpErrors && a.statusCode !in 200..299) r.completeExceptionally(IOException("No answer")) else { val name = on.take(a, d.filename?.substringAfterLast('/')); r.complete(WebExtension.DownloadInitData(control.createDownload(++files), object : WebExtension.Download.Info { override fun filename() = name; override fun startTime() = System.currentTimeMillis(); override fun mime() = a.headers.entries.find { it.key.equals("content-type", true) }?.value ?: "application/octet-stream" })) } }, { x -> r.completeExceptionally(x ?: IOException()) }); return r }
    }
    private var files = 0

    // Mozilla's list
    override fun offers(words: String, done: (List<Offer>?) -> Unit) = ask("app=android&type=extension&page_size=50&" + if (words.isEmpty()) "promoted=recommended&sort=users" else "q=${Uri.encode(words.take(100))}", done)
    override fun of(ids: List<String>, done: (List<Offer>?) -> Unit) = ask("app=android&page_size=50&guid=${Uri.encode(ids.take(50).joinToString(","))}", done)
    private fun ask(what: String, done: (List<Offer>?) -> Unit) = app.beside({ bytes("${Offer.HOME}api/v5/addons/search/?lang=en-US&$what", 8_000_000)?.let { Offer.read(it.decodeToString()) } }, done)
    private val seen = HashMap<String, ImageBitmap?>()
    fun picture(link: String, done: (ImageBitmap?) -> Unit) { if (link in seen) return done(seen[link]); if (!link.startsWith(Offer.HOME)) return done(null); app.beside({ bytes(link, 1_000_000)?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() } }) { b -> if (b != null) seen[link] = b; done(b) } }
    private fun bytes(link: String, most: Int): ByteArray? { val c = try { URL(link).openConnection() as HttpURLConnection } catch (_: IOException) { return null }; c.connectTimeout = 15_000; c.readTimeout = 20_000; c.setRequestProperty("User-Agent", "Mozilla/5.0"); c.setRequestProperty("Accept-Language", "en")
        return try { if (c.responseCode != 200) null else c.inputStream.use { i -> val out = java.io.ByteArrayOutputStream(); val part = ByteArray(32768); while (true) { val n = i.read(part); if (n < 0) break; out.write(part, 0, n); if (out.size() > most) return null }; out.toByteArray() } } catch (_: IOException) { null } finally { c.disconnect() } }
}

/** A window that an extension draws itself: its button or its options. */
class GeckoWindow(private val app: BrowserApp, private val hidden: Boolean, private val end: (GeckoWindow) -> Unit) {
    val session = GeckoSession(GeckoSessionSettings.Builder().usePrivateMode(hidden).suspendMediaWhenInactive(true).build()); private var closed = false
    init { session.promptDelegate = Asks(app, { app.model(hidden) }, { "This extension" }, { !closed })
        session.contentDelegate = object : GeckoSession.ContentDelegate { override fun onCloseRequest(s: GeckoSession) = end(this@GeckoWindow); override fun onCrash(s: GeckoSession) = end(this@GeckoWindow); override fun onKill(s: GeckoSession) = end(this@GeckoWindow); override fun onExternalResponse(s: GeckoSession, r: WebResponse) { app.screen(hidden)?.take(r, null) } }
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLoadRequest(s: GeckoSession, r: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? { if (!r.uri.startsWith("http")) return null; app.main.post { out(r.uri) }; return GeckoResult.deny() }
            override fun onNewSession(s: GeckoSession, link: String): GeckoResult<GeckoSession>? { if (link.startsWith("http")) { app.main.post { out(link) }; return null }; return null } } }
    /** Links to the web open as pages. */ private fun out(link: String) { end(this); app.model(hidden).fresh(link); app.screen(hidden)?.toPage() }
    fun close() { if (closed) return; closed = true; session.close() }
}
