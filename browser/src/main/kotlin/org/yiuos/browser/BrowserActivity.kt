package org.yiuos.browser

import android.app.DownloadManager
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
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
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.format.DateFormat
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.textclassifier.TextClassifier
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebStorage
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.YiuTheme
import org.yiuos.shared.wholeScreen
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.Locale

open class BrowserActivity : ComponentActivity(), Outside {
    private val app get() = application as BrowserApp; private val model get() = app.model; override val hidden get() = app.hidden; private val open = mutableStateOf<String?>(null); private var own = false
    override fun onCreate(state: Bundle?) { wholeScreen(); super.onCreate(state); app.activity = this; if (state == null) take(intent); guard(); onBackPressedDispatcher.addCallback(this, wholeBack)
        setContent { if (hidden) YiuTheme(SecretColors) { if (app.locked) LockedScreen(::unlock) else BrowserScreens(model, this, open) } else YiuTheme { BrowserScreens(model, this, open) } } }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }
    private fun take(intent: Intent) { intent.getStringExtra("open")?.let { open.value = it; intent.removeExtra("open") }; val link = when (intent.action) { Intent.ACTION_VIEW -> intent.dataString; Intent.ACTION_WEB_SEARCH -> intent.getStringExtra(android.app.SearchManager.QUERY); else -> null } ?: return; if (link.isBlank()) return; intent.action = null; if (Address.isLink(link)) model.visit(Address.read(link, "")) else { if (!model.page.empty) model.fresh(); model.go(link) }; open.value = "page" }
    override fun onStart() { super.onStart(); app.activity = this; own = false; model.again(app.fresh("options")); ticks++ }
    override fun onResume() { super.onResume(); for (p in model.pages) p.frame?.show(p === model.page) }
    override fun onPause() { super.onPause(); for (p in model.pages) if (p !== model.page || !playing()) p.frame?.show(false) }
    private fun playing() = false
    override fun onStop() { super.onStop(); model.store(); CookieManager.getInstance().flush(); if (hidden && !own && model.options.lock && hasPin() && model.some.isNotEmpty()) app.locked = true }
    override fun onDestroy() { super.onDestroy(); voice?.shutdown(); voice = null; if (app.activity === this) { app.activity = null; for (p in model.pages) p.frame?.show(false) }; if (isFinishing) app.closing() }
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

    private var chosen: ValueCallback<Array<Uri>>? = null; private val chooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> val d = r.data; val all = d?.clipData?.let { c -> List(c.itemCount) { c.getItemAt(it).uri } } ?: listOfNotNull(d?.data); chosen?.onReceiveValue(all.filter { it.scheme == "content" }.toTypedArray().takeIf { r.resultCode == RESULT_OK && it.isNotEmpty() }); chosen = null }
    fun choose(what: WebChromeClient.FileChooserParams, done: ValueCallback<Array<Uri>>) { chosen?.onReceiveValue(null); chosen = done; val types = what.acceptTypes.flatMap { it.split(',') }.map { it.trim() }.mapNotNull { if (it.startsWith(".")) android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.drop(1).lowercase()) else it.takeIf { t -> '/' in t } }.distinct()
        val i = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(types.singleOrNull() ?: "*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, what.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE); if (types.size > 1) i.putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray()); try { own = true; chooser.launch(i) } catch (_: ActivityNotFoundException) { chosen = null; done.onReceiveValue(null); tell("No app on this phone can do that") } }
    private var permitted: (Boolean) -> Unit = {}; private val permits = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> permitted(r.values.all { it }); permitted = {} }
    fun permit(all: List<String>, done: (Boolean) -> Unit) { if (all.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) done(true) else { permitted = done; permits.go(all.toTypedArray()) } }

    // A video over the whole screen
    private var big: View? = null; private var bigDone: () -> Unit = {}; private val wholeBack = object : OnBackPressedCallback(false) { override fun handleOnBackPressed() { val d = bigDone; whole(null) {}; d() } }
    fun whole(v: View?, done: () -> Unit) { val deck = window.decorView as ViewGroup; val bars = WindowCompat.getInsetsController(window, window.decorView); big?.let(deck::removeView); big = v; bigDone = done; wholeBack.isEnabled = v != null
        if (v != null) { v.setBackgroundColor(android.graphics.Color.BLACK); deck.addView(v, FrameLayout.LayoutParams(-1, -1)); bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; bars.hide(WindowInsetsCompat.Type.systemBars()); window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR } else { bars.show(WindowInsetsCompat.Type.systemBars()); window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED } }

    // The lock of the phone
    override fun hasPin() = getSystemService(KeyguardManager::class.java).isDeviceSecure
    private val unlocker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == RESULT_OK) app.locked = false }
    private fun unlock() { @Suppress("DEPRECATION") val i = getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent("Private pages", "Your phone PIN opens them again"); if (i == null) app.locked = false else unlocker.go(i) }

    // Files
    private val manager get() = getSystemService(DownloadManager::class.java); private var ticks by mutableIntStateOf(0)
    fun load(link: String, name: String, type: String?, agent: String, from: String, frame: WebFrame) { when { link.startsWith("http") -> try { val r = DownloadManager.Request(Uri.parse(link)).setTitle(name).setMimeType(type?.takeIf { '/' in it }).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED).setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name).addRequestHeader("User-Agent", agent); CookieManager.getInstance().getCookie(link)?.let { r.addRequestHeader("Cookie", it) }; if (Address.site(Address.host(from)) == Address.site(Address.host(link))) r.addRequestHeader("Referer", from); manager.enqueue(r); ticks++; model.say("Downloading $name") } catch (_: RuntimeException) { model.say("This file cannot be downloaded") }
        link.startsWith("data:") -> keepData(link, name); else -> frame.carry(link) { if (it == null) model.say("This file cannot be downloaded") else keepData(it, name) } } }
    private fun keepData(data: String, name: String) = app.scope.launch { val ok = withContext(Dispatchers.IO) { try { val head = data.substringBefore(','); val rest = data.substringAfter(','); val bytes = if (head.endsWith(";base64")) Base64.getMimeDecoder().decode(rest.replace("%3D", "=")) else Uri.decode(rest).toByteArray(); val v = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, head.removePrefix("data:").substringBefore(';').ifEmpty { "application/octet-stream" }) }; val to = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!; contentResolver.openOutputStream(to)!!.use { it.write(bytes) }; true } catch (_: RuntimeException) { false } catch (_: IOException) { false } }; model.say(if (ok) "$name is in Downloads" else "This file cannot be downloaded") }
    override fun picture(link: String) { val f = model.page.frame as? WebFrame ?: return; load(link, android.webkit.URLUtil.guessFileName(link, null, if (link.startsWith("data:")) link.substringAfter(':').substringBefore(';') else null), null, f.view.settings.userAgentString, model.page.link, f) }
    override fun downloads(): List<Got> { ticks; return try { manager.query(DownloadManager.Query())?.use { c -> fun n(k: String): Int { return c.getColumnIndexOrThrow(k) }; buildList<Got> { while (c.moveToNext()) { val all = c.getLong(n(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)); val now = c.getLong(n(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)); val s = c.getInt(n(DownloadManager.COLUMN_STATUS)); add(Got(c.getLong(n(DownloadManager.COLUMN_ID)), c.getString(n(DownloadManager.COLUMN_TITLE)).orEmpty(), if (s == DownloadManager.STATUS_SUCCESSFUL) maxOf(all, now) else all, when (s) { DownloadManager.STATUS_SUCCESSFUL -> null; DownloadManager.STATUS_FAILED -> -1; else -> if (all > 0) (now * 100 / all).toInt() else 0 }, c.getLong(n(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)))) } }.sortedByDescending { it.at } }.orEmpty() } catch (_: RuntimeException) { emptyList() } }
    override fun openGot(got: Got) { val link = manager.getUriForDownloadedFile(got.id) ?: return tell("The file is not there any more"); go(Intent(Intent.ACTION_VIEW).setDataAndType(link, manager.getMimeTypeForDownloadedFile(got.id)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
    override fun dropGot(got: Got) { manager.remove(got.id); ticks++ }
    override fun thumb(id: String): ImageBitmap? = try { BitmapFactory.decodeFile(File(app.pages, "$id.jpg").path)?.asImageBitmap() } catch (_: OutOfMemoryError) { null }

    private val bring = registerForActivityResult(ActivityResultContracts.OpenDocument()) { link -> if (link != null) app.scope.launch { val t = withContext(Dispatchers.IO) { try { contentResolver.openInputStream(link)?.use { it.readBytes().decodeToString() } } catch (_: IOException) { null } catch (_: RuntimeException) { null } }; val n = t?.let(model::bring) ?: 0; tell(if (n == 0) "There are no new bookmarks in this file" else if (n == 1) "1 bookmark is here now" else "$n bookmarks are here now") } }
    override fun bringMarks() = bring.go(arrayOf("text/html", "*/*"))
    private val put = registerForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { link -> if (link != null) app.scope.launch { val text = MarkFile.write(model.marks); val ok = withContext(Dispatchers.IO) { try { contentResolver.openOutputStream(link, "wt")!!.use { it.write(text.toByteArray()) }; true } catch (_: IOException) { false } catch (_: RuntimeException) { false } }; tell(if (ok) "Your bookmarks are saved" else "The file could not be written") } }
    override fun saveMarks() = put.go("Bookmarks.html")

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
    override fun forgetSite(link: String) { val c = CookieManager.getInstance(); val host = Address.host(link); val site = Address.site(host); for (at in setOf("https://$host/", "http://$host/", "https://$site/", "https://www.$site/", link)) c.getCookie(at)?.split(';')?.map { it.substringBefore('=').trim() }?.forEach { n -> for (d in listOf("", "; Domain=$host", "; Domain=$site")) c.setCookie(at, "$n=; Max-Age=0; Path=/$d") }; c.flush(); for (o in listOf("https://$host", "http://$host", "https://$site", "https://www.$site")) WebStorage.getInstance().deleteOrigin(o); model.forgetSite(link); model.say("$site is forgotten"); model.reload() }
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

    @Composable override fun Web(page: Page, modifier: Modifier) { val frame = page.frame as? WebFrame ?: return; AndroidView({ c -> FrameLayout(c) }, modifier, update = { box -> val v = frame.view; if (v.parent !== box) { (v.parent as? ViewGroup)?.removeView(v); box.removeAllViews(); box.addView(v) } }, onRelease = { it.removeAllViews() }); DisposableEffect(page.id, frame) { frame.show(true); onDispose { if (page.frame === frame) frame.show(false) } } }
}
class PrivateActivity : BrowserActivity()
