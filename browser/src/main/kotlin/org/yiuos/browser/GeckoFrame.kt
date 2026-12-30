package org.yiuos.browser

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONObject
import org.mozilla.geckoview.*
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.*
import java.io.File
import java.io.IOException

/** One page, drawn by GeckoView. */
class GeckoFrame(private val app: BrowserApp, private val page: Page) : Frame {
    private val gecko = app.gecko; private val model get() = app.model(page.hidden); private val screen get() = app.screen(page.hidden); private var closed = false; private var options = Options()
    val session = GeckoSession(GeckoSessionSettings.Builder().usePrivateMode(page.hidden).suspendMediaWhenInactive(false).build()); /** Where it is drawn now. */ var view: GeckoView? = null; set(v) { field = v; clip() }
    private var high = 0; private var away = false
    override fun bar(high: Int, away: Boolean) { this.high = high; this.away = away; clip() }
    private fun clip() { val v = view ?: return; v.setDynamicToolbarMaxHeight(high); v.setVerticalClipping(if (away) -high else 0) }
    private val fresh = page.handed || page.old == null

    init {
        session.navigationDelegate = Ways(); session.progressDelegate = Progress(); session.contentDelegate = Content(); session.promptDelegate = Asks(app, { model }, { page.link }, { model.page === page && page.kept == null }, { page.filled = true }) { model.blocked(page, Kind.Ads) }; session.permissionDelegate = Rights(); session.mediaSessionDelegate = app.sounds.of(page); session.scrollDelegate = object : GeckoSession.ScrollDelegate { override fun onScrollChanged(s: GeckoSession, x: Int, y: Int) = model.scrolled(page, y) }; session.translationsSessionDelegate = Speech()
        session.contentBlockingDelegate = object : ContentBlocking.Delegate { override fun onContentBlocked(s: GeckoSession, e: ContentBlocking.BlockEvent) { if (page.kept == null) gecko.guard.kept(page, e.uri, Guard.kind(e.antiTrackingCategory, e.cookieBehaviorCategory)) } }
        if (page.handed) page.handed = false else session.open(gecko.runtime)
        gecko.helper { if (!closed) session.webExtensionController.setMessageDelegate(it, Helper(), "browser") }
        app.works.dress(this, page)
        if (!fresh && page.kept == null) GeckoSession.SessionState.fromString(page.old!!)?.let { s -> rules(page.link); gecko.soon { if (!closed) session.restoreState(s) } }
    }
    private inner class Helper : WebExtension.MessageDelegate { override fun onMessage(app0: String, m: Any, from: WebExtension.MessageSender): GeckoResult<Any>? { val o = m as? JSONObject ?: return null; if (from.session !== session || !from.isTopLevel) return null
        when (o.optString("t")) { "tab" -> gecko.guard.told(o.optInt("tab"), page); "answered" -> model.answered(page); "readable" -> { val was = page.readable; page.readable = o.optBoolean("on"); if (page.readable && !was && (options.reader && o.optBoolean("long") || model.here(page.link).reader) && model.page === page) screen?.readNow() } }; return null } }

    /** What a site may do is set before it loads. */
    private fun rules(link: String) { session.settings.allowJavascript = page.kept == null && model.scripts(link); session.settings.useTrackingProtection = page.kept == null && model.block(link) != Block.Off; wide(model.wide(page, link)) }
    private fun wide(on: Boolean) { session.settings.userAgentMode = if (on) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE; session.settings.viewportMode = if (on) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE }
    override val wide get() = session.settings.userAgentMode == GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
    override fun load(link: String) { page.kept = null; rules(link); gecko.soon { if (!closed) session.loadUri(link) } }
    override fun back() = session.goBack()
    override fun forward() = session.goForward()
    override fun reload() { rules(page.link); session.reload() }
    override fun stop() { session.stop(); page.part = 100 }
    override fun computer(on: Boolean) { wide(on); if (page.link.isNotEmpty() && page.part >= 100) session.reload() }
    override fun set(options: Options, block: Block, scripts: Boolean) { this.options = options; if (model.page === page) dress() }
    /** The engine has one look for all pages, so the page in front decides. */
    private fun dress() = gecko.dress(options, model.dusk)
    override fun find(text: String) { if (text.isEmpty()) findEnd() else look(text, 0) }
    override fun findNext(down: Boolean) = look(null, if (down) 0 else GeckoSession.FINDER_FIND_BACKWARDS)
    private fun look(text: String?, how: Int) { if (session.finder.displayFlags != GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL) session.finder.displayFlags = GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL; session.finder.find(text, how).tell { r -> if (r != null) { val n = Say.found(r.found, r.current, r.total); if (n == null && text != null) recount() else model.found = n } } }
    /** The first search in a page comes back without a number. One step on and back again brings it. */
    private fun recount() { session.finder.find(null, 0).tell { if (!closed) session.finder.find(null, GeckoSession.FINDER_FIND_BACKWARDS).tell { r -> if (r != null) model.found = Say.found(r.found, r.current, r.total) } } }
    override fun findEnd() { session.finder.clear(); model.found = null }
    override fun read(done: (Article?) -> Unit) = gecko.job("read", page, 15_000) { done(Article.read(it, page.link)) }
    override fun save(id: String, done: (Long) -> Unit) = gecko.job("save", page, 60_000) { t -> if (t == null) done(0) else shot { p -> app.beside({ val file = File(app.pages, "$id.html"); try { file.writeText(t); if (p != null) File(app.pages, "$id.jpg").outputStream().use { p.compress(Bitmap.CompressFormat.JPEG, 85, it) }; file.length() } catch (_: IOException) { file.delete(); 0L } }, done) } }
    /** A saved page is one file. Nothing in it can run or load. */
    override fun open(kept: Kept) { rules(""); gecko.soon { if (!closed) session.loadUri(Uri.fromFile(File(app.pages, kept.id + ".html")).toString()) } }
    private fun shot(done: (Bitmap?) -> Unit) { val v = view; if (v == null || v.session !== session || !v.isAttachedToWindow || v.width == 0) return done(null); try { v.capturePixels().tell { b -> done(b?.let { val high = minOf(it.height, it.width * 10 / 9); val cut = Bitmap.createBitmap(it, 0, 0, it.width, high); Bitmap.createScaledBitmap(cut, 360, 360 * high / it.width, true) }) } } catch (_: IllegalStateException) { done(null) } }
    override fun picture(done: (ImageBitmap?) -> Unit) = shot { b -> done(b?.asImageBitmap()) }
    override fun print() = session.printPageContent()
    override fun show(on: Boolean) { if (closed || !session.isOpen) return; if (on) dress(); session.setActive(on); session.setFocused(on); gecko.runtime.webExtensionController.setTabActive(session, on) }
    override fun translate(from: String, to: String, alone: Boolean, done: (String?) -> Unit) { fun go() { session.sessionTranslation?.translate(from, to, TranslationsController.SessionTranslation.TranslationOptions.Builder().downloadModel(true).build())?.accept({ done(null) }, { e -> done(when ((e as? TranslationsController.TranslationsException)?.code) { TranslationsController.TranslationsException.ERROR_LANGUAGE_NOT_SUPPORTED -> "This language cannot be translated yet"; TranslationsController.TranslationsException.ERROR_MODEL_COULD_NOT_DOWNLOAD -> "The languages did not arrive. Try again when you are online"; TranslationsController.TranslationsException.ERROR_ENGINE_NOT_SUPPORTED -> "This phone cannot translate"; else -> "This page could not be translated" }) }) ?: done("This page could not be translated") }
        if (alone && app.metered()) Tongues.weight(from, to) { if (it == 0L) go() else done("") } else go() }
    override fun original() { session.sessionTranslation?.restoreOriginalPage() }
    override fun small() = session.exitFullScreen()
    override fun close(): String? { closed = true; gecko.guard.gone(page); app.works.gone(page); app.sounds.gone(page); view?.let { if (it.session === session) it.releaseSession() }; view = null; if (session.isOpen) session.close(); return page.old.takeIf { page.kept == null } }
    /** The engine closed the page to save memory, or because something in it broke. */
    private fun lost(broke: Boolean) { if (closed) return; closed = true; gecko.guard.gone(page); app.works.gone(page); app.sounds.gone(page); view?.let { if (it.session === session) it.releaseSession() }; view = null; if (page.frame === this) page.frame = null; if (model.whole) { model.whole = false; screen?.whole(false) }; if (broke) { page.old = null; page.part = 100; page.trouble = Trouble.Tired } }

    private inner class Ways : GeckoSession.NavigationDelegate { private var back = false; private var forward = false
        override fun onLoadRequest(s: GeckoSession, r: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? { val link = r.uri; val kind = link.substringBefore(':').lowercase()
            fun no() = GeckoResult.fromValue(AllowOrDeny.DENY)
            if (page.kept != null) { if (kind == "file") return null; if (kind == "http" || kind == "https") app.main.post { model.load(link, page) }; return no() }
            if (kind == "http" || kind == "https") { if (r.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) return null; if (model.crosses(link, page)) { app.main.post { if (!closed) model.over(page, link) }; return no() }; if (model.leaves(link, page)) return no(); rules(link); return null }
            if (kind in setOf("about", "blob", "data", "javascript", "moz-extension")) return null; if (kind in setOf("file", "content", "resource", "chrome", "jar")) return no()
            if (r.hasUserGesture || r.isRedirect || r.isDirectNavigation) screen?.leave(link, page); return no() }
        override fun onLocationChange(s: GeckoSession, link: String?, rights: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, gesture: Boolean) { at = link.orEmpty(); model.moved(page, at, back, forward) }
        override fun onCanGoBack(s: GeckoSession, can: Boolean) { back = can; model.moved(page, page.link, back, forward) }
        override fun onCanGoForward(s: GeckoSession, can: Boolean) { forward = can; model.moved(page, page.link, back, forward) }
        override fun onNewSession(s: GeckoSession, link: String): GeckoResult<GeckoSession>? { val new = model.fresh(); new.fromPage = true; new.handed = true; new.link = link; return GeckoResult.fromValue((model.frame(new) as GeckoFrame).session) }
        override fun onLoadError(s: GeckoSession, link: String?, e: WebRequestError): GeckoResult<String>? { if (page.kept == null || link?.startsWith("file:") == true) model.broken(page, when { e.category == WebRequestError.ERROR_CATEGORY_SECURITY -> Trouble.Fake; !app.online() && !Address.near(link.orEmpty()) -> Trouble.Offline; else -> Trouble.Gone }); return null }
    }
    private var at = ""; /** The page that was told where the person is. */ private var placed: String? = null
    private inner class Progress : GeckoSession.ProgressDelegate {
        override fun onPageStart(s: GeckoSession, link: String) { at = link; if (link.startsWith("http")) model.started(page, link) }
        override fun onProgressChange(s: GeckoSession, part: Int) { if (at.startsWith("http") || page.kept != null) model.progress(page, part) }
        override fun onPageStop(s: GeckoSession, well: Boolean) { if (at.startsWith("http") || page.kept != null) { if (well) { model.finished(page, at); if (model.page === page) app.main.postDelayed({ if (!closed && model.page === page) picture { p: ImageBitmap? -> if (p != null) page.picture = p } }, 900) } else page.part = 100 } }
        override fun onSecurityChange(s: GeckoSession, i: GeckoSession.ProgressDelegate.SecurityInformation) { page.checked = if (i.isSecure) voucher(i.certificate?.issuerX500Principal?.getName("RFC2253").orEmpty()) else "" }
        override fun onSessionStateChange(s: GeckoSession, state: GeckoSession.SessionState) { if (page.kept == null && !closed) page.old = state.toString() }
    }
    private inner class Content : GeckoSession.ContentDelegate {
        override fun onTitleChange(s: GeckoSession, title: String?) = model.named(page, title.orEmpty())
        override fun onCloseRequest(s: GeckoSession) = model.shut(listOf(page))
        override fun onFullScreen(s: GeckoSession, on: Boolean) { model.whole = on; screen?.whole(on) }
        override fun onCrash(s: GeckoSession) = lost(true)
        override fun onKill(s: GeckoSession) = lost(false)
        override fun onContextMenu(s: GeckoSession, x: Int, y: Int, e: GeckoSession.ContentDelegate.ContextElement) { val link = e.linkUri?.takeIf { it.startsWith("http") }; val picture = e.srcUri?.takeIf { e.type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE && (it.startsWith("http") || it.startsWith("data:image")) }; if (link != null || picture != null) model.question = Question.Hold(Address.shown(link ?: page.link), link, picture, (e.linkText ?: e.altText ?: e.title).orEmpty().trim().take(120)) }
        override fun onExternalResponse(s: GeckoSession, r: WebResponse) { val go = screen ?: return; if (page.link == r.uri && !page.back) app.main.post { model.shut(listOf(page)); model.said = null }; go.offer(r, page) }
    }

    private inner class Speech : TranslationsController.SessionTranslation.Delegate { override fun onTranslationStateChange(s: GeckoSession, t: TranslationsController.SessionTranslation.TranslationState?) { val d = t?.detectedLanguages ?: return; if (!closed) model.tongue(page, d.docLangTag.orEmpty(), d.isDocLangTagSupported == true) } }
    private inner class Rights : GeckoSession.PermissionDelegate {
        override fun onAndroidPermissionsRequest(s: GeckoSession, all: Array<String>?, back: GeckoSession.PermissionDelegate.Callback) { val on = screen; if (on == null || all == null) back.reject() else on.permit(all.toList()) { if (it) back.grant() else back.reject() } }
        override fun onContentPermissionRequest(s: GeckoSession, p: GeckoSession.PermissionDelegate.ContentPermission): GeckoResult<Int>? { val yes = GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW; val no = GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY; val h = model.here(p.uri); app.allowed.soon(); fun be(ok: Boolean) = GeckoResult.fromValue(if (ok) yes else no)
            return when (p.permission) { GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE -> be(h.play != Plays.No); GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE -> be(h.play == Plays.Yes); GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> be(h.note == May.Yes && !page.hidden)
                GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION -> { if (h.place != May.Ask) return be(h.place == May.Yes); if (at == placed) return be(true); if (screen == null || model.page !== page || model.question != null) return GeckoResult.fromValue(no); val r = GeckoResult<Int>(); model.question = Question.May(Address.shown(p.uri), "place", "Where you are now, only this time") { a -> if (a) placed = at; r.complete(if (a) yes else no); app.allowed.soon() }; r }
                else -> GeckoResult.fromValue(no) } }
        override fun onMediaPermissionRequest(s: GeckoSession, link: String, video: Array<GeckoSession.PermissionDelegate.MediaSource>?, audio: Array<GeckoSession.PermissionDelegate.MediaSource>?, back: GeckoSession.PermissionDelegate.MediaCallback) { val cam = video?.filter { it.source == GeckoSession.PermissionDelegate.MediaSource.SOURCE_CAMERA }.orEmpty(); val mic = audio?.filter { it.source == GeckoSession.PermissionDelegate.MediaSource.SOURCE_MICROPHONE }.orEmpty(); val on = screen
            if (cam.isEmpty() && mic.isEmpty() || on == null || model.page !== page || model.question != null) return back.reject(); if (model.here(link).cam == May.No) return back.reject()
            model.question = Question.May(Address.shown(link), if (cam.isNotEmpty() && mic.isNotEmpty()) "camera and microphone" else if (cam.isNotEmpty()) "camera" else "microphone", "Only until you leave this page") { a -> if (!a) back.reject() else grant(on, cam, mic, back) }; if (model.here(link).cam == May.Yes) { model.question = null; grant(on, cam, mic, back) } }
        private fun grant(on: BrowserActivity, cam: List<GeckoSession.PermissionDelegate.MediaSource>, mic: List<GeckoSession.PermissionDelegate.MediaSource>, back: GeckoSession.PermissionDelegate.MediaCallback) { on.permit(listOfNotNull("android.permission.CAMERA".takeIf { cam.isNotEmpty() }, "android.permission.RECORD_AUDIO".takeIf { mic.isNotEmpty() })) { ok -> if (ok) back.grant(cam.firstOrNull { "front" in it.name.orEmpty().lowercase() } ?: cam.firstOrNull(), mic.firstOrNull()) else back.reject() } }
    }
}
/** What a page asks through the engine: lists, dates, files and small questions. */
class Asks(private val app: BrowserApp, private val of: () -> BrowserModel, private val link: () -> String, private val ok: () -> Boolean, private val filled: () -> Unit = {}, private val hit: () -> Unit = {}) : PromptDelegate { private val model get() = of(); private val screen get() = app.screen(model.hidden)
    private fun <P : BasePrompt> ask(p: P, make: (done: (() -> PromptResponse) -> Unit) -> Question): GeckoResult<PromptResponse> { if (!ok() || model.question != null) return GeckoResult.fromValue(p.dismiss()); val r = GeckoResult<PromptResponse>(); val q = make { a -> if (!p.isComplete) r.complete(a()) }; p.setDelegate(object : PromptInstanceDelegate { override fun onPromptDismiss(old: BasePrompt) { if (model.question === q) model.question = null } }); model.question = q; return r }
    private fun site(uri: String? = null) = uri?.let(Address::shown) ?: link().let { if (it.startsWith("http")) Address.shown(it) else it }
    override fun onAlertPrompt(s: GeckoSession, p: AlertPrompt) = ask(p) { done -> Question.Tell(site(), p.message ?: p.title.orEmpty(), false, null) { done { p.dismiss() } } }
    override fun onButtonPrompt(s: GeckoSession, p: ButtonPrompt) = ask(p) { done -> Question.Tell(site(), p.message ?: p.title.orEmpty(), true, null) { a -> done { p.confirm(if (a == null) ButtonPrompt.Type.NEGATIVE else ButtonPrompt.Type.POSITIVE) } } }
    override fun onTextPrompt(s: GeckoSession, p: TextPrompt) = ask(p) { done -> Question.Tell(site(), p.message ?: p.title.orEmpty(), true, p.defaultValue.orEmpty()) { a -> done { if (a == null) p.dismiss() else p.confirm(a) } } }
    override fun onBeforeUnloadPrompt(s: GeckoSession, p: BeforeUnloadPrompt) = ask(p) { done -> Question.Tell(site(), "What you typed here is not saved yet. Leave the page?", true, null) { a -> done { p.confirm(if (a == null) AllowOrDeny.DENY else AllowOrDeny.ALLOW) } } }
    override fun onRepostConfirmPrompt(s: GeckoSession, p: RepostConfirmPrompt) = ask(p) { done -> Question.Tell(site(), "This sends what you typed once more, for example an order. Go on?", true, null) { a -> done { p.confirm(if (a == null) AllowOrDeny.DENY else AllowOrDeny.ALLOW) } } }
    override fun onAuthPrompt(s: GeckoSession, p: AuthPrompt) = ask(p) { done -> val only = p.authOptions.flags and AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD != 0; Question.Login(site(p.authOptions.uri), { a, b -> done { if (only) p.confirm(b) else p.confirm(a, b) } }) { done { p.dismiss() } } }
    override fun onPopupPrompt(s: GeckoSession, p: PopupPrompt): GeckoResult<PromptResponse> { hit(); return GeckoResult.fromValue(p.confirm(AllowOrDeny.DENY)) }
    /** What was chosen before the PIN screen came. The engine forgets its question then and asks again. */ private var chosen: Pair<String, Long>? = null
    /** The engine knows only the names. The password comes from the vault, after the phone PIN. */
    override fun onLoginSelect(s: GeckoSession, p: AutocompleteRequest<Autocomplete.LoginSelectOption>): GeckoResult<PromptResponse> { val vault = app.vault(); val on = screen; val here = Vault.site(link()); val made = p.options.firstOrNull { it.hint and Autocomplete.SelectOption.Hint.GENERATED != 0 && it.value.password.isNotEmpty() }.takeIf { vault.offer && !model.hidden && !vault.lost }
        val mine = p.options.filter { it.hint and Autocomplete.SelectOption.Hint.GENERATED == 0 }.mapNotNull { o -> vault.all.firstOrNull { it.id == o.value.guid } }.distinctBy { it.id }; if (on == null || mine.isEmpty() && made == null) return GeckoResult.fromValue(p.dismiss())
        val before = chosen?.takeIf { vault.open && model.now() - it.second < 20_000 }?.first; chosen = null; mine.firstOrNull { it.id == before }?.let { e -> vault.used(e.id); return GeckoResult.fromValue(p.confirm(filled(e))) }
        val all = mine.map { Choice(it.id, it.name.ifEmpty { "Without a name" }, if (it.site == here) "" else Address.shown(it.site)) } + listOfNotNull(made?.let { Choice(null, "Use a new strong password", "Browser keeps it for you") })
        return ask(p) { done -> Question.Fill(site(), "Sign in to ${site()}", all, link().let { Address.secure(it) || Address.near(it) }) { c -> val e = mine.firstOrNull { it.id == c?.id }
            if (c != null && c.id == null && made != null) done { p.confirm(made) } else if (e == null) done { p.dismiss() } else { val asks = !vault.open; on.unlock("Fill in your password") { ok -> if (ok && asks) chosen = e.id to model.now(); done { if (ok) { vault.used(e.id); p.confirm(filled(e)) } else p.dismiss() } } } } } }
    private fun filled(e: Entry): Autocomplete.LoginSelectOption { filled(); return Autocomplete.LoginSelectOption(Forms.entry(e, e.word)) }
    /** Asked by Browser itself, because the page is often gone by then. */
    override fun onLoginSave(s: GeckoSession, p: AutocompleteRequest<Autocomplete.LoginSaveOption>): GeckoResult<PromptResponse> { val o = p.options.firstOrNull(); val e = o?.value; val no = GeckoResult.fromValue(p.dismiss()); if (e == null || o.hint and Autocomplete.SaveOption.Hint.LOW_CONFIDENCE != 0 || model.hidden || model.question != null || !ok()) return no; val vault = app.vault(); val w = vault.wants(e.origin, e.username, e.password); if (w == Wants.No) return no
        fun put(apart: Boolean) { model.say(if (vault.save(e.origin, e.username, e.password, apart)) "The password is kept" else "The phone could not lock it, so it is not saved") }; val whose = if (w == Wants.Change) vault.whose(e.origin, e.username) else ""
        model.question = Question.Keep(Address.shown(e.origin), e.username.ifEmpty { whose }, w == Wants.New, { vault.never(e.origin) }, if (e.username.isEmpty() && whose.isNotEmpty()) ({ put(true) }) else null) { if (it) put(false) }; return no }
    override fun onAddressSelect(s: GeckoSession, p: AutocompleteRequest<Autocomplete.AddressSelectOption>): GeckoResult<PromptResponse> { val me = app.vault().person; val o = p.options.firstOrNull(); if (me == null || o == null) return GeckoResult.fromValue(p.dismiss()); return ask(p) { done -> Question.Fill(site(), "Fill in your address?", listOf(Choice("me", me.name, listOf(me.street, me.city, me.phone, me.mail).filter { it.isNotEmpty() }.joinToString())), link().let { Address.secure(it) || Address.near(it) }, true) { c -> done { if (c == null) p.dismiss() else { filled(); p.confirm(o) } } } } }
    override fun onChoicePrompt(s: GeckoSession, p: ChoicePrompt): GeckoResult<PromptResponse> { val all = ArrayList<Pick>(); fun add(some: Array<ChoicePrompt.Choice>) { for (c in some) if (!c.separator) { val inside = c.items; all += Pick(c.id, c.label, c.selected, c.disabled, inside != null); if (inside != null) add(inside) } }; add(p.choices); val many = p.type == ChoicePrompt.Type.MULTIPLE
        return ask(p) { done -> Question.Choose(site(), p.title ?: p.message.orEmpty(), all.take(3000), many) { a -> done { if (a == null) p.dismiss() else p.confirm(a.toTypedArray()) } } } }
    override fun onDateTimePrompt(s: GeckoSession, p: DateTimePrompt) = ask(p) { done -> Question.Date(site(), when (p.type) { DateTimePrompt.Type.DATE -> When.Kind.Day; DateTimePrompt.Type.TIME -> When.Kind.Time; DateTimePrompt.Type.MONTH -> When.Kind.Month; DateTimePrompt.Type.WEEK -> When.Kind.Week; else -> When.Kind.Both }, p.defaultValue.orEmpty()) { a -> done { if (a == null) p.dismiss() else p.confirm(a) } } }
    override fun onColorPrompt(s: GeckoSession, p: ColorPrompt) = ask(p) { done -> Question.Paint(site(), p.defaultValue.orEmpty()) { a -> done { if (a == null) p.dismiss() else p.confirm(a) } } }
    override fun onFilePrompt(s: GeckoSession, p: FilePrompt): GeckoResult<PromptResponse> { val on = screen ?: return GeckoResult.fromValue(p.dismiss()); val r = GeckoResult<PromptResponse>(); on.choose(p.mimeTypes.orEmpty().toList(), p.type == FilePrompt.Type.MULTIPLE) { picked -> app.beside({ app.lent.take(picked, model.hidden) }) { all -> r.complete(if (all.isEmpty()) p.dismiss() else if (p.type == FilePrompt.Type.MULTIPLE) p.confirm(on, all.toTypedArray()) else p.confirm(on, all[0])) } }; return r }
    override fun onSharePrompt(s: GeckoSession, p: SharePrompt): GeckoResult<PromptResponse> { screen?.share(p.uri ?: link(), p.text ?: p.title.orEmpty()); return GeckoResult.fromValue(p.confirm(SharePrompt.Result.SUCCESS)) }
}
