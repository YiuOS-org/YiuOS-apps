package org.yiuos.browser

import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.format.DateFormat
import android.view.WindowManager
import android.view.textclassifier.TextClassifier
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebResponse
import org.yiuos.shared.Yiu
import org.yiuos.shared.YiuTheme
import org.yiuos.shared.DarkColors
import org.yiuos.shared.LightColors
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import org.yiuos.shared.wholeScreen
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.Locale

open class BrowserActivity : ComponentActivity(), Outside {
    private val app get() = application as BrowserApp; private val model get() = app.model(hidden); override val hidden get() = false; private val open = mutableStateOf<String?>(null); private var own = false
    override fun onCreate(state: Bundle?) { clear = !hidden && app.model(false).options.look.behind == Behind.Wall; if (clear) { window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0)); window.setFormat(android.graphics.PixelFormat.TRANSLUCENT); window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) }; wholeScreen(); super.onCreate(state); app.screen(hidden, this); app.front = hidden; app.gecko; app.extras; if (state == null) take(intent); guard()
        setContent { if (hidden) YiuTheme(SecretColors) { if (app.locked) LockedScreen(::unlock) else BrowserScreens(model, this, open) } else { val look = model.options.look; val dark = look.dark(isSystemInDarkTheme()); SideEffect { model.dusk = dark; WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }; YiuTheme(if (look.color == Shade.Black) BlackColors else if (dark) DarkColors else LightColors) { BrowserScreens(model, this, open) } } } }
    /** Android decides at the start of a window if one can see through it. */ private var clear = false
    override fun wall(on: Boolean) { val wish = !hidden && model.options.look.behind == Behind.Wall; if (wish != clear) return recreate(); val flag = WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER; if (on) window.addFlags(flag) else if (window.attributes.flags and flag != 0) window.clearFlags(flag) }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }
    private fun take(intent: Intent) { intent.getStringExtra("open")?.let { open.value = it; intent.removeExtra("open") }; @Suppress("DEPRECATION") intent.getParcelableExtra<org.mozilla.geckoview.WebNotification>("notice")?.let { it.click(); intent.removeExtra("notice"); open.value = "page" }; val link = when (intent.action) { Intent.ACTION_VIEW -> intent.dataString; Intent.ACTION_WEB_SEARCH -> intent.getStringExtra(android.app.SearchManager.QUERY); else -> null } ?: return; if (link.isBlank()) return; intent.action = null; if (Address.isLink(link)) model.visit(Address.read(link, "")) else { if (!model.page.empty) model.fresh(); model.go(link) }; open.value = "page" }
    override fun onStart() { super.onStart(); app.screen(hidden, this); app.front = hidden; app.works.awake(); if (System.currentTimeMillis() - left > 60_000) app.vault().open = false; own = false; wipe(); model.again(app.fresh("options")); ticks++ }
    override fun onResume() { super.onResume(); SoundService.now?.end(); for (p in model.pages) p.frame?.show(p === model.page) }
    override fun onPause() { super.onPause(); val s = app.sounds; if (isInPictureInPictureMode) return; val p = s.page; val stays = s.on && p != null && p in model.pages && model.options.leave != Leave.Stop && !isFinishing; if (!stays && p != null && p in model.pages) s.pause(); for (q in model.pages) if (!stays || q !== p) q.frame?.show(false); if (stays) SoundService.begin(this) }
    /** A video that fills the screen goes on in a small window. */
    override fun onUserLeaveHint() { super.onUserLeaveHint(); if (own || model.options.leave != Leave.Small || !model.whole || !app.sounds.plays(model.page)) return; try { enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(app.sounds.shape).build()) } catch (_: IllegalStateException) { } catch (_: IllegalArgumentException) { } }
    override fun onPictureInPictureModeChanged(on: Boolean, c: android.content.res.Configuration) { super.onPictureInPictureModeChanged(on, c); /* The small window was closed, not opened again. */ if (!on && lifecycle.currentState < androidx.lifecycle.Lifecycle.State.STARTED) { app.sounds.pause(); for (p in model.pages) p.frame?.show(false) } }
    private var left = Long.MAX_VALUE; override fun onStop() { super.onStop(); model.store(); left = System.currentTimeMillis(); if (!own) app.vault().open = false; if (hidden && !own && model.options.lock && hasPin() && model.some.isNotEmpty()) app.locked = true }
    override fun onDestroy() { super.onDestroy(); voice?.shutdown(); voice = null; if (app.screen(hidden) === this) { for (p in model.pages) p.frame?.show(false); if (isFinishing) app.closing(hidden); app.screen(hidden, null) } }
    /** Private pages stay out of pictures of the screen and of the list of open apps. */
    override fun guard() { if (!hidden) return; if (model.options.shots) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }

    // Other apps
    private fun go(intent: Intent): Boolean = try { own = true; startActivity(intent); true } catch (_: ActivityNotFoundException) { tell("No app on this phone can do that"); false } catch (_: SecurityException) { tell("Android did not allow it"); false }
    private fun <T> ActivityResultLauncher<T>.go(with: T) = try { own = true; launch(with) } catch (_: ActivityNotFoundException) { tell("No app on this phone can do that") }
    override fun tell(text: String) = app.say(text)
    override fun share(link: String, name: String) { go(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, model.link(link)).putExtra(Intent.EXTRA_SUBJECT, name), null)) }
    override fun copy(link: String) { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Link", model.link(link))); if (Build.VERSION.SDK_INT < 33) tell("Copied") }
    override fun other(at: String, link: String?) { val i = Intent(this, if (hidden) BrowserActivity::class.java else PrivateActivity::class.java).putExtra("open", at); if (link != null) i.setAction(Intent.ACTION_VIEW).data = Uri.parse(link); go(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    override fun leavePrivate() { finishAndRemoveTask() }
    fun leave(link: String, page: Page) { val intent = try { Intent.parseUri(link, if (link.startsWith("intent:")) Intent.URI_INTENT_SCHEME else 0) } catch (_: java.net.URISyntaxException) { return }; intent.addCategory(Intent.CATEGORY_BROWSABLE); intent.component = null; intent.selector = null; intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK; val back = Address.fallback(link)
        val to = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY); if (to == null || to.activityInfo.packageName == packageName) { if (back != null) model.load(back, page) else tell("No app on this phone opens this"); return }; if (model.question == null) model.question = Question.Leave(Address.shown(page.link), if (to.activityInfo.packageName == "android") "another app" else "${to.loadLabel(packageManager)}") { go(intent) } }

    private var chosen: ((List<Uri>) -> Unit)? = null; private val chooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> val d = r.data; val all = d?.clipData?.let { c -> List(c.itemCount) { c.getItemAt(it).uri } } ?: listOfNotNull(d?.data); val back = chosen; chosen = null; back?.invoke(if (r.resultCode == RESULT_OK) all.filter { it.scheme == "content" } else emptyList()) }
    fun choose(what: List<String>, many: Boolean, done: (List<Uri>) -> Unit) { chosen?.invoke(emptyList()); chosen = done; val types = what.flatMap { it.split(',') }.map { it.trim() }.mapNotNull { if (it.startsWith(".")) MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.drop(1).lowercase()) else it.takeIf { t -> '/' in t } }.distinct()
        val i = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(types.singleOrNull() ?: "*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, many); if (types.size > 1) i.putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray()); try { own = true; chooser.launch(i) } catch (_: ActivityNotFoundException) { chosen = null; done(emptyList()); tell("No app on this phone can do that") } }
    private var permitted: (Boolean) -> Unit = {}; private val permits = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> permitted(enough(r.keys) { r[it] == true }); permitted = {} }
    fun permit(all: List<String>, done: (Boolean) -> Unit) { if (enough(all) { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) done(true) else { permitted = done; permits.go(all.toTypedArray()) } }

    // A video over the whole screen
    fun whole(on: Boolean) { val bars = WindowCompat.getInsetsController(window, window.decorView)
        if (on) { bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; bars.hide(WindowInsetsCompat.Type.systemBars()); window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR } else { bars.show(WindowInsetsCompat.Type.systemBars()); window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED } }

    // The lock of the phone
    private var known: ((Boolean) -> Unit)? = null; private val knower = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> val ok = r.resultCode == RESULT_OK; if (ok) app.vault().open = true; val k = known; known = null; k?.invoke(ok) }
    override val vault get() = app.vault()
    override fun tongues(done: (List<Tongue>?) -> Unit) = Tongues.all(done); override fun weight(from: String, to: String, done: (Long?) -> Unit) = Tongues.weight(from, to, done); override fun metered() = app.metered()
    override fun rights(ask: Boolean) { app.allowed.soon(); if (ask && Build.VERSION.SDK_INT >= 33) permit(listOf("android.permission.POST_NOTIFICATIONS")) { if (!it) tell("Android does not let Browser show notices. You can change that in its settings") } }
    override fun unlock(why: String, done: (Boolean) -> Unit) { if (vault.open) return done(true); @Suppress("DEPRECATION") val i = getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent(why, "Your phone PIN opens them"); if (i == null || !hasPin()) { vault.open = true; return done(true) }; known?.invoke(false); known = done; knower.go(i) }
    override fun cover(on: Boolean) { if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else if (hidden) guard() else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    private var copiedAt = 0L
    /** Newer Android does not show it. It leaves the copy after a minute, or when Browser is opened again. */
    override fun copyWord(word: String) { val clip = ClipData.newPlainText(WORD, word); clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }; getSystemService(ClipboardManager::class.java).setPrimaryClip(clip); copiedAt = System.currentTimeMillis(); app.main.postDelayed(::wipe, 61_000); if (Build.VERSION.SDK_INT < 33) tell("Copied for a minute") }
    private fun wipe() { if (copiedAt == 0L || System.currentTimeMillis() - copiedAt < 60_000) return; val board = getSystemService(ClipboardManager::class.java); val about = board.primaryClipDescription ?: return; if (about.label == WORD) board.clearPrimaryClip(); copiedAt = 0 }
    private val bringer = registerForActivityResult(ActivityResultContracts.OpenDocument()) { link -> if (link != null) app.beside({ try { contentResolver.openInputStream(link)?.use { it.readBytes().decodeToString() } } catch (_: IOException) { null } catch (_: RuntimeException) { null } }) { t -> val n = t?.let(vault::bring) ?: 0; tell(if (n == 0) "There are no new passwords in this file" else (if (n == 1) "1 password is" else "$n passwords are") + " here now. Delete the file: anyone can read it") } }
    override fun bringWords() = bringer.go(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*"))
    override fun hasPin() = getSystemService(KeyguardManager::class.java).isDeviceSecure
    private val unlocker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == RESULT_OK) app.locked = false }
    private fun unlock() { @Suppress("DEPRECATION") val i = getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent("Private pages", "Your phone PIN opens them again"); if (i == null) app.locked = false else unlocker.go(i) }

    // Files
    private var ticks by mutableIntStateOf(0); private val loads get() = app.loads
    /** A page gives a file instead of a page. The engine has it open already, so it waits for the answer. */
    fun offer(r: WebResponse, page: Page) { if (r.uri.startsWith(Offer.HOME) && r.head("content-type").orEmpty().startsWith("application/x-xpinstall")) { r.body?.close(); return app.extras.add(r.uri, false) }; val name = name(r); val o = model.options; val big = o.wifi && r.uri.startsWith("http") && r.long("content-length") > BIG && app.metered(); fun go(later: Boolean = false) { if (o.put == Put.Ask) { placed = { at -> if (at == null) r.body?.close() else bring(r, name, at, later) }; own = true; placer.go(name) } else bring(r, name, later = later) }; if (r.skipConfirmation && !big || model.question != null) go() else model.question = Question.Load(Address.shown(if (r.uri.startsWith("http")) r.uri else page.link), name, r.long("content-length"), if (big) { { go(true) } } else null) { go() } }
    /** A file from an extension. */ fun take(r: WebResponse, called: String?): String { val name = called?.ifEmpty { null }?.let { Names.of("", "filename=\"${it.replace("\"", "'")}\"", null) } ?: name(r); bring(r, name); return name }
    fun toPage() { open.value = "page" }
    override val extras get() = app.extras; override fun picture(link: String, done: (ImageBitmap?) -> Unit) = app.works.picture(link, done)
    override fun addFile() = choose(listOf("*/*"), false) { all -> if (all.isNotEmpty()) app.beside({ app.lent.take(all, false) }) { l -> l.firstOrNull()?.let { app.extras.add("$it", true) } } }
    private fun name(r: WebResponse) = Names.of(r.uri, r.head("content-disposition"), r.head("content-type")) { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
    private var placed: ((String?) -> Unit)? = null; private val placer = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { link -> placed?.invoke(link?.toString()); placed = null }
    private fun bring(r: WebResponse, name: String, at: String? = null, later: Boolean = false) { val c = r.coming(); val good = c != null && loads.start(r.uri, name, r.head("content-type").orEmpty().substringBefore(';').trim(), hidden, c, model.options.put == Put.Card, at, later); model.say(if (good) (if (later) "$name comes when you are on Wi-Fi" else "Downloading $name") else "This file cannot be downloaded"); if (good && !later) LoadService.begin(this) }
    override fun openFiles() { val i = packageManager.getLaunchIntentForPackage("org.yiuos.files") ?: Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS); go(i) }
    override fun picture(link: String) { if (link.startsWith("data:")) keepData(link) else GeckoWebExecutor(app.gecko.runtime).fetch(WebRequest.Builder(link).referrer(model.page.link).build(), if (hidden) GeckoWebExecutor.FETCH_FLAGS_PRIVATE else 0).tell { r -> if (r == null || r.statusCode !in 200..299) model.say("This file cannot be downloaded") else bring(r, name(r)) } }
    private fun keepData(data: String) { val head = data.substringBefore(','); val rest = data.substringAfter(','); val type = head.removePrefix("data:").substringBefore(';'); val bytes = try { if (head.endsWith(";base64")) Base64.getMimeDecoder().decode(rest.replace("%3D", "=")) else Uri.decode(rest).toByteArray() } catch (_: IllegalArgumentException) { return model.say("This file cannot be downloaded") }; val name = "picture." + (MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: "png"); model.say(if (loads.start("", name, type, hidden, Coming(bytes.inputStream(), bytes.size.toLong(), false))) "Downloading $name" else "This file cannot be downloaded") }
    override fun downloads(): List<Got> = loads.all.filter { hidden || !it.private }.map { Got(it.id, it.name, it.size, when (it.state) { State.Done -> null; State.Failed -> -1; else -> it.part }, it.begun, it.state == State.Paused, it.have, it.wifi) }
    private fun of(got: Got) = loads.all.firstOrNull { it.id == got.id }
    override fun waitGot(got: Got) { of(got)?.let(loads::pause) }
    override fun goOnGot(got: Got) { of(got)?.let { if (it.link.startsWith("http")) { loads.more(it); LoadService.begin(this) } else tell("The page has to give this file again") } }
    override fun openGot(got: Got) { val l = of(got) ?: return; val link = Uri.parse(l.at); if (try { contentResolver.openFileDescriptor(link, "r")?.close(); false } catch (_: IOException) { true } catch (_: SecurityException) { true }) return tell("The file is not there any more"); go(Intent(Intent.ACTION_VIEW).setDataAndType(link, l.type.ifEmpty { contentResolver.getType(link) ?: "*/*" }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
    override fun dropGot(got: Got) { of(got)?.let(loads::drop) }
    override fun thumb(id: String): ImageBitmap? = try { BitmapFactory.decodeFile(File(app.pages, "$id.jpg").path)?.asImageBitmap() } catch (_: OutOfMemoryError) { null }

    private val bring = registerForActivityResult(ActivityResultContracts.OpenDocument()) { link -> if (link != null) app.scope.launch { val t = withContext(Dispatchers.IO) { try { contentResolver.openInputStream(link)?.use { it.readBytes().decodeToString() } } catch (_: IOException) { null } catch (_: RuntimeException) { null } }; val n = t?.let(model::bring) ?: 0; tell(if (n == 0) "There are no new bookmarks in this file" else if (n == 1) "1 bookmark is here now" else "$n bookmarks are here now") } }
    override fun bringMarks() = bring.go(arrayOf("text/html", "*/*"))
    private val put = registerForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { link -> if (link != null) app.scope.launch { val text = MarkFile.write(model.marks); val ok = withContext(Dispatchers.IO) { try { contentResolver.openOutputStream(link, "wt")!!.use { it.write(text.toByteArray()) }; true } catch (_: IOException) { false } catch (_: RuntimeException) { false } }; tell(if (ok) "Your bookmarks are saved" else "The file could not be written") } }
    override fun saveMarks() = put.go("Bookmarks.html")

    // The locked file. Its password is never kept.
    private var secret = ""; private var with = false
    private val outer = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { link -> val s = secret; secret = ""; val v = if (with) vault else null; if (link != null && s.isEmpty()) tell("Browser was closed meanwhile. Please try again") else if (link != null) { tell("Writing the file. Please wait"); app.beside({ try { Backup.write(contentResolver.openOutputStream(link, "wt")!!.buffered(), s, model, v); /* It counts only if it can be opened again. */ contentResolver.openInputStream(link)!!.use { Backup.read(it.buffered(), s) }.has("model") } catch (_: IOException) { false } catch (_: RuntimeException) { false } }) { tell(if (it) "Everything is in the file. Without the password nobody can open it" else "The file could not be written") } } }
    override fun saveAll(password: String) { if (vault.lost) return tell("The phone does not open your passwords now, so nothing was saved. Start the phone again"); fun go(all: Boolean) { with = all; secret = password; outer.go("Browser ${java.time.LocalDate.now()}.yiu") }; if (vault.all.isEmpty() && vault.person == null) go(false) else unlock("Put your passwords in the file") { if (it) go(true) } }
    private val inner = registerForActivityResult(ActivityResultContracts.OpenDocument()) { link -> val s = secret; secret = ""; if (link != null && s.isNotEmpty()) tell("Opening the file"); if (link != null) app.beside({ try { contentResolver.openInputStream(link)?.use { Backup.read(it.buffered(), s) } } catch (_: IOException) { null } catch (_: RuntimeException) { null } }) { o -> if (o == null) tell("The password is wrong, or this is not such a file") else { o.optJSONObject("model")?.let(model::unpack); val n = o.optJSONObject("vault")?.let(vault::unpack) ?: 0; tell("Everything is here again" + if (n == 0) "" else if (n == 1) ", with 1 password" else ", with $n passwords") } } }
    override fun bringAll(password: String) { secret = password; inner.go(arrayOf("*/*")) }

    // Small things
    override fun copied(): Copied? { val board = getSystemService(ClipboardManager::class.java); val about = board.primaryClipDescription ?: return null; if (!about.hasMimeType("text/*") && !about.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)) return null
        // Newer Android tells what it is without giving it away. It is read only after a tap.
        if (Build.VERSION.SDK_INT >= 31) return if (about.classificationStatus == ClipDescription.CLASSIFICATION_COMPLETE && about.getConfidenceScore(TextClassifier.TYPE_URL) > .7f) Copied(null, about.timestamp) else null
        return paste()?.let { Copied(it, about.timestamp) } }
    override fun paste(): String? = getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()?.takeIf { it.length < 4000 && Address.isLink(it) }
    override fun toHome(mark: Mark, color: Long) { val m = getSystemService(ShortcutManager::class.java); if (!m.isRequestPinShortcutSupported) return tell("Your home screen does not take pages"); val size = 432; val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(color.toInt()); c.drawText(mark.letter, size / 2f, size * .62f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = -1; textSize = size * .34f; textAlign = Paint.Align.CENTER; typeface = resources.getFont(org.yiuos.shared.R.font.figtree); isFakeBoldText = true })
        m.requestPinShortcut(ShortcutInfo.Builder(this, "page ${mark.link}").setShortLabel(mark.name.take(24)).setLongLabel(mark.name).setIcon(Icon.createWithAdaptiveBitmap(b)).setIntent(Intent(Intent.ACTION_VIEW, Uri.parse(mark.link), this, BrowserActivity::class.java)).build(), null) }
    override val h24 get() = DateFormat.is24HourFormat(this)
    override fun main() = ticks >= 0 && getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_BROWSER)
    private val role = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { ticks++; if (!main() && it.resultCode != RESULT_OK) tell("You can choose it in the settings of Android too") }
    override fun makeMain() { val r = getSystemService(RoleManager::class.java); if (r.isRoleAvailable(RoleManager.ROLE_BROWSER) && !main()) role.go(r.createRequestRoleIntent(RoleManager.ROLE_BROWSER)) else go(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
    override fun forgetAll() = app.forgetAll()
    override fun forgetSite(link: String) { val site = Address.site(Address.host(link)); model.forgetSite(link); app.gecko.forget(site) { model.say("$site is forgotten"); model.reload() } }
    override val listsAt get() = app.lists.at; override var renewing by mutableStateOf(false)
    override fun renew() { if (renewing) return; renewing = true; app.scope.launch { val ok = withContext(Dispatchers.IO) { app.lists.renew(must = true) }; renewing = false; tell(if (ok) "The lists are new" else "The lists did not all answer. Try again later") } }
    fun readNow() { model.page.frame?.read { a -> if (a != null) { model.article = a; open.value = "read" } } }

    // Reading aloud
    private var voice: TextToSpeech? = null; override var speaking by mutableStateOf<Int?>(null)
    override fun speak(article: Article, from: Int) { fun begin(v: TextToSpeech) { val text = article.pieces.joinToString(" ") { it.text }.take(600); if (Build.VERSION.SDK_INT >= 29) { val l = Locale.getAvailableLocales().firstOrNull { it.language == (if (text.count { c -> c in 'Ͱ'..'Ͽ' } > text.length / 4) "el" else null) } ?: Locale.getDefault(); if (v.isLanguageAvailable(l) >= 0) v.language = l }
            v.setOnUtteranceProgressListener(object : UtteranceProgressListener() { override fun onStart(id: String) { val i = id.toInt(); app.main.post { if (speaking != null) speaking = i } }; override fun onDone(id: String) { if (id.toInt() == article.pieces.lastIndex) app.main.post { speaking = null } }; @Deprecated("old") override fun onError(id: String) { app.main.post { speaking = null } } })
            speaking = from; for (i in from..article.pieces.lastIndex) for ((n, part) in article.pieces[i].text.chunked(3500).withIndex()) v.speak(part, if (i == from && n == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "$i") }
        val v = voice; if (v != null) begin(v) else voice = TextToSpeech(this) { s -> app.main.post { val now = voice; if (s == TextToSpeech.SUCCESS && now != null) begin(now) else { voice?.shutdown(); voice = null; tell("There is no voice on this phone. An app like SherpaTTS in Store adds one") } } } }
    override fun quiet() { voice?.stop(); speaking = null }

    @Composable override fun Web(page: Page, modifier: Modifier) { val frame = page.frame as? GeckoFrame ?: return; val back = Yiu.colors.background.toArgb()
        AndroidView({ c -> GeckoView(c).apply { setActivityContextDelegate { this@BrowserActivity }; coverUntilFirstPaint(back) } }, modifier, update = { v -> if (v.session !== frame.session) show(v, frame) }, onRelease = { it.releaseSession() }); DisposableEffect(page.id, frame) { frame.show(true); onDispose { if (page.frame === frame) frame.show(false) } } }
    @Composable override fun Drawn(window: Window, modifier: Modifier) { val w = window.session as GeckoWindow; AndroidView({ c -> GeckoView(c).apply { setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW); setActivityContextDelegate { this@BrowserActivity }; coverUntilFirstPaint(-1) } }, modifier, update = { v -> if (v.session !== w.session) draw(v, w) }, onRelease = { it.releaseSession() }) }
    private fun draw(v: GeckoView, w: GeckoWindow) { if (app.extras.window?.session !== w) return; if (!w.session.isOpen) { v.postDelayed({ if (v.isAttachedToWindow) draw(v, w) }, 30); return }; v.setSession(w.session); w.session.setActive(true); w.session.setFocused(true) }
    /** A page that another page opened belongs to the engine for a moment longer. */
    private fun show(v: GeckoView, f: GeckoFrame) { if (!f.session.isOpen) { v.postDelayed({ if (v.isAttachedToWindow && model.page.frame === f) show(v, f) }, 30); return }; v.releaseSession(); f.view?.let { if (it !== v && it.session === f.session) it.releaseSession() }; v.setSession(f.session); f.view = v; f.show(true) }
}
private const val WORD = "Password"; private const val BIG = 50_000_000L
class PrivateActivity : BrowserActivity() { override val hidden get() = true }
