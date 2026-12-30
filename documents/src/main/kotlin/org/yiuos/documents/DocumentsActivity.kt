package org.yiuos.documents

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.StaticLayout
import android.text.TextPaint
import android.view.WindowManager
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.YiuTheme
import org.yiuos.shared.wholeScreen

class DocumentsActivity : ComponentActivity(), Outside {
    private val app get() = application as DocsApp; private val model get() = app.model; private val asked = mutableStateOf<String?>(null)
    override var allowed by mutableStateOf(false); private set
    /** A window of Android is open for this app, so it is not left. */ private var away = false

    override fun onCreate(state: Bundle?) { wholeScreen(); super.onCreate(state); allowed = app.allowed(); if (state == null) take(intent); setContent { YiuTheme { DocsScreens(model, this, asked) } } }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }
    override fun onStart() { super.onStart(); away = false; allowed = app.allowed(); model.look() }
    override fun onStop() { super.onStop(); if (!isChangingConfigurations && !away) model.close(); app.scope.launch { model.flush() } }

    @Suppress("DEPRECATION") private fun take(intent: Intent) {
        // Other apps can send a page, but only these.
        intent.getStringExtra("open")?.let { if (it == "papers" || it == "main") asked.value = it }
        val link = when (intent.action) { Intent.ACTION_VIEW -> intent.data; Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri; else -> null } ?: return
        if (foreign(link)) app.scope.launch { val file = bring(link); if (file != null) asked.value = "read ${file.path}" else app.say("This document cannot be read") }
    }
    /** Never one of Documents' own links, which could point at something private. */
    private fun foreign(link: Uri) = link.scheme == "content" && link.authority?.startsWith(packageName) != true
    private fun name(link: Uri): String { val name = try { contentResolver.query(link, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } } catch (_: RuntimeException) { null }.orEmpty().replace(Regex("[/\\\\\\p{Cntrl}]"), "-").trim('.', ' ').takeLast(120).ifEmpty { "Document" }
        val end = MimeTypeMap.getSingleton().getExtensionFromMimeType(try { contentResolver.getType(link) } catch (_: RuntimeException) { null }); return if (Type.of(name) == null && end != null) "$name.$end" else name }
    /** The file itself when it lies on the phone or the card, so that changes stay in it. Otherwise a copy. */
    private suspend fun bring(link: Uri): File? = withContext(Dispatchers.IO) {
        if (link.authority == "com.android.externalstorage.documents") try { val (root, path) = DocumentsContract.getDocumentId(link).split(':', limit = 2); val place = app.places().find { if (root == "primary") it.main else it.path == "/storage/$root" }; val file = place?.let { File(it.path, path).canonicalFile }; if (file != null && file.path.startsWith(place.path + "/") && file.isFile && file.canRead()) return@withContext file } catch (_: IllegalArgumentException) { } catch (_: IndexOutOfBoundsException) { } catch (_: IOException) { }
        try { val file = File(app.given, "${UUID.randomUUID()}/${name(link)}"); file.parentFile!!.mkdirs(); (contentResolver.openInputStream(link) ?: throw IOException()).use { from -> file.outputStream().use { from.copyTo(it) } }; file } catch (_: IOException) { null } catch (_: SecurityException) { null }
    }

    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { allowed = app.allowed(); if (allowed) model.look() else if (!shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE)) go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
    override fun allow() { if (Build.VERSION.SDK_INT >= 30) { if (!go(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", packageName, null)), false)) go(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } else permission.launch(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE)) }
    private val notice = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    override fun notices() { if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) notice.launch(Manifest.permission.POST_NOTIFICATIONS) }
    private fun go(intent: Intent, tell: Boolean = true) = try { startActivity(intent); true } catch (_: ActivityNotFoundException) { if (tell) app.say("No app on this phone can do that"); false } catch (_: SecurityException) { false }

    private var wants: ((List<File>) -> Unit)? = null
    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { links -> val done = wants; wants = null; if (done != null && links.isNotEmpty()) later { val files = links.mapNotNull { bring(it) }; if (files.size < links.size) app.say("Some of them cannot be read"); if (files.isNotEmpty()) done(files) } }
    override fun pick(what: Bring, done: (List<File>) -> Unit) {
        wants = done; away = true
        try { picker.launch(when (what) { Bring.Pictures -> arrayOf("image/*"); Bring.Papers -> arrayOf("application/pdf"); Bring.Any -> arrayOf("application/pdf", "text/*", "application/epub+zip", "application/rtf", "application/vnd.oasis.opendocument.*", "application/vnd.openxmlformats-officedocument.*", "application/vnd.oasis.opendocument.text", "application/vnd.oasis.opendocument.spreadsheet", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/octet-stream") }) } catch (_: ActivityNotFoundException) { wants = null; away = false; app.say("No app on this phone can do that") }
    }
    override fun scan() { if (!go(Intent("org.yiuos.camera.PAPER"), false)) app.say("For this you need Camera from YiuOS") }

    override suspend fun leaves(path: String): Leaves? = withContext(Dispatchers.IO) { try { PdfLeaves(model.shown(path)) } catch (_: IOException) { null } catch (_: RuntimeException) { null } }
    override fun share(files: List<File>) {
        // Only files made for sharing go out, never the folder they came from.
        later { val links = withContext(Dispatchers.IO) { try { files.map { FileProvider.getUriForFile(this@DocumentsActivity, "$packageName.files", it) } } catch (_: IllegalArgumentException) { emptyList() } }; if (links.isEmpty()) return@later app.say("This cannot be shared")
            val send = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, links[0]).setType(contentResolver.getType(links[0]) ?: "application/octet-stream").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); send.clipData = ClipData.newRawUri(null, links[0]); go(Intent.createChooser(send, null)) }
    }
    override fun awake(on: Boolean) { if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    override fun secret(on: Boolean) { if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    override fun bars(dark: Boolean?) { val night = dark ?: (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES); WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !night }
    override fun later(work: suspend () -> Unit) { app.scope.launch { work() } }

    /** Everything that is not a PDF becomes one first. */
    override fun print(path: String) = later {
        val file = withContext(Dispatchers.IO) { try { app.given.mkdirs(); val to = File(app.given, "print.pdf"); if (Type.of(path) == Type.Pdf) { model.forPaper(path).copyTo(to, true); to } else when (val it = model.open(path)) { is Opened.Text -> paper(it.doc.text, to); is Opened.Sheets -> paper(it.all.joinToString("\n\n") { sheet -> sheet.name + "\n" + sheet.text }, to); else -> null } } catch (_: IOException) { null } catch (_: RuntimeException) { null } } ?: return@later app.say("This cannot be printed")
        val name = File(path).name; away = true
        getSystemService(PrintManager::class.java).print(name, object : PrintDocumentAdapter() {
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes, stop: CancellationSignal?, done: LayoutResultCallback, extras: Bundle?) { if (stop?.isCanceled == true) done.onLayoutCancelled() else done.onLayoutFinished(PrintDocumentInfo.Builder(name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), old != new) }
            override fun onWrite(pages: Array<PageRange>, to: ParcelFileDescriptor, stop: CancellationSignal?, done: WriteResultCallback) { try { file.inputStream().use { from -> ParcelFileDescriptor.AutoCloseOutputStream(to).use { from.copyTo(it) } }; done.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) } catch (e: IOException) { done.onWriteFailed(e.message) } }
            override fun onFinish() { file.delete() }
        }, null)
    }
}

/** Text on A4 pages. */
fun paper(text: String, to: File): File {
    val all = PdfDocument(); val wide = 595; val high = 842; val edge = 48; val lines = StaticLayout.Builder.obtain(text, 0, text.length, TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { textSize = 11f }, wide - 2 * edge).setLineSpacing(3f, 1f).build(); var line = 0; var number = 1
    while (line < lines.lineCount) { val top = lines.getLineTop(line); var end = line; while (end < lines.lineCount && lines.getLineBottom(end) - top <= high - 2 * edge) end++; end = maxOf(end, line + 1); val page = all.startPage(PdfDocument.PageInfo.Builder(wide, high, number++).create()); page.canvas.translate(edge.toFloat(), edge.toFloat() - top); page.canvas.clipRect(0, top, wide, lines.getLineBottom(end - 1)); lines.draw(page.canvas); all.finishPage(page); line = end }
    to.outputStream().use(all::writeTo); all.close(); return to
}
