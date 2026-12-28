package org.yiuos.files

import org.yiuos.shared.disk.*
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.storage.StorageManager
import android.os.Environment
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
import android.util.LruCache
import android.util.Size
import android.view.WindowManager
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import org.yiuos.shared.wholeScreen
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.Kept
import org.yiuos.shared.YiuTheme
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

class FilesActivity : ComponentActivity(), Outside {
    private val app get() = application as FilesApp; private val model get() = app.model; private val disk get() = app.disk
    private val asked = mutableStateOf<String?>(null); private val incoming = mutableStateOf<Incoming?>(null)
    override var allowed by mutableStateOf(false); private set
    override val opened get() = model.options.trees.map { it.first }.toSet()
    override val help get() = app.helper.help

    override fun onCreate(state: Bundle?) {
        wholeScreen(); super.onCreate(state); allowed = app.allowed(); if (state == null) take(intent)
        setContent { YiuTheme {
            FilesScreens(model, this, asked, incoming)
            // What is locked does not show in the list of recent apps or in screenshots.
            LaunchedEffect(model.locker.open) { if (model.locker.open) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
            LaunchedEffect(model.options.more) { app.helper.look() }
        } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }
    override fun onStart() { super.onStart(); allowed = app.allowed(); if (allowed) { model.look(); app.helper.look() } }
    override fun onStop() { super.onStop(); if (!isChangingConfigurations && model.task == null) { model.locker.close(); endPeek() } }

    @Suppress("DEPRECATION") private fun take(intent: Intent) {
        // Other apps can send a page, but only these.
        intent.getStringExtra("open")?.let { if (it == "clean" || it == "main") asked.value = it }
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let(::guest)
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> { val links = (if (intent.action == Intent.ACTION_SEND) listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)) else intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()).filter(::foreign); val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (links.isNotEmpty()) { val names = links.map(::name); incoming.value = Incoming(names) { to -> model.save(names.zip(links).map { (name, link) -> name to { from(link) } }, to) } } else if (!text.isNullOrBlank()) incoming.value = Incoming(listOf("Text.txt")) { to -> model.save(listOf("Text.txt" to { text.byteInputStream() }), to) } }
        }
    }
    /** Never one of Files' own links, which could point at something private. */
    private fun foreign(link: Uri) = link.scheme == "content" && link.authority?.startsWith(packageName) != true
    private fun name(link: Uri) = try { contentResolver.query(link, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } } catch (_: RuntimeException) { null }?.let(::goodName) ?: ("File" + (MimeTypeMap.getSingleton().getExtensionFromMimeType(contentResolver.getType(link))?.let { ".$it" } ?: ""))
    private fun from(link: Uri) = try { contentResolver.openInputStream(link) ?: throw FileNotFoundException() } catch (e: SecurityException) { throw IOException(e) }
    /** Shows a file that another app has. */
    private fun guest(link: Uri) { if (!foreign(link)) return; app.scope.launch { val file = File(app.given, name(link)); val good = withContext(Dispatchers.IO) { try { app.given.mkdirs(); from(link).use { a -> file.outputStream().use { a.copyTo(it) } }; true } catch (_: IOException) { false } }; if (good) asked.value = (if (file.extension.lowercase() in setOf("zip", "jar")) "zip " else "open ") + file.path else app.say("This file cannot be read") } }

    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { allowed = app.allowed(); if (!allowed && !shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE)) go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) else if (allowed) model.look() }
    override fun allow() { if (Build.VERSION.SDK_INT >= 30) { if (!go(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", packageName, null)), false)) go(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } else permission.launch(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE)) }
    private val notice = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    override fun notices() { if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) notice.launch(Manifest.permission.POST_NOTIFICATIONS) }

    private fun go(intent: Intent, tell: Boolean = true) = try { startActivity(intent); true } catch (_: ActivityNotFoundException) { if (tell) app.say("No app on this phone can do that"); false } catch (_: SecurityException) { false }
    override fun copy(text: String) { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Files", text)); if (Build.VERSION.SDK_INT < 33) app.say("Copied") }

    private val small = object : LruCache<String, Bitmap>(24_000_000) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount }
    override suspend fun picture(entry: Entry, size: Int): ImageBitmap? {
        val key = "${entry.path} ${entry.at} $size"; small[key]?.let { return it.asImageBitmap() }
        return withContext(few) { try { val local = local(entry.path); when (entry.kind) {
            Kind.App -> packageManager.getPackageArchiveInfo(local.path, 0)?.applicationInfo?.let { it.sourceDir = local.path; it.publicSourceDir = local.path; it.loadIcon(packageManager).toBitmap(size, size) }
            Kind.Video -> ThumbnailUtils.createVideoThumbnail(local, Size(size, size), null)
            else -> ImageDecoder.decodeBitmap(ImageDecoder.createSource(local)) { decoder, info, _ -> val by = maxOf(info.size.width, info.size.height) / size; if (by > 1) decoder.setTargetSampleSize(by); if (size < 500) decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
        } } catch (_: IOException) { null } catch (_: RuntimeException) { null } catch (_: OutOfMemoryError) { null } }?.also { if (size < 500) small.put(key, it) }?.asImageBitmap()
    }
    /** A file that Android's own readers can open. Files at other places are copied for a moment. */
    private fun local(path: String): File { val file = File(path); if (file.canRead()) return file; val copy = File(app.given, "${path.hashCode()}/${file.name}"); if (!copy.exists()) { copy.parentFile!!.mkdirs(); try { disk.read(path).use { from -> copy.outputStream().use { from.copyTo(it) } } } catch (e: IOException) { copy.delete(); throw e } }; return copy }

    override suspend fun pages(path: String): Pages? = withContext(Dispatchers.IO) { try { PdfPages(PdfRenderer(ParcelFileDescriptor.open(local(path), ParcelFileDescriptor.MODE_READ_ONLY))) } catch (_: IOException) { null } catch (_: SecurityException) { null } catch (_: RuntimeException) { null } }
    private class PdfPages(private val all: PdfRenderer) : Pages {
        private var closed = false; override val count = all.pageCount; private val shapes = HashMap<Int, Float>()
        @Synchronized override fun shape(number: Int) = shapes.getOrPut(number) { if (closed) 1.41f else all.openPage(number).use { it.height.toFloat() / it.width } }
        @Synchronized override fun page(number: Int, wide: Int): ImageBitmap? = if (closed) null else try { all.openPage(number).use { page -> val picture = createBitmap(wide, (wide * page.height / page.width).coerceIn(1, wide * 4)); picture.eraseColor(-1); page.render(picture, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); picture.asImageBitmap() } } catch (_: OutOfMemoryError) { null }
        @Synchronized override fun close() { if (!closed) { closed = true; all.close() } }
    }

    private fun kind(name: String) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
    private fun link(file: File) = FileProvider.getUriForFile(this, "$packageName.files", file)
    override fun share(paths: List<String>) { app.scope.launch {
        val links = withContext(Dispatchers.IO) { try { val files = paths.flatMap { path -> val entry = disk.look(path); if (entry == null) emptyList() else if (entry.folder) { app.given.mkdirs(); val zip = File(app.given, entry.name + ".zip"); Work(disk).zip(listOf(path), zip.path.also { zip.delete() }); listOf(zip) } else listOf(local(path)) }; files.map(::link) } catch (_: IOException) { null } catch (_: IllegalArgumentException) { null } } ?: return@launch app.say("This cannot be shared. Is the phone full?")
        if (links.isEmpty()) return@launch; val kinds = links.map { contentResolver.getType(it) ?: "*/*" }.distinct()
        val send = if (links.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, links[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(links))
        send.setType(kinds.singleOrNull() ?: kinds.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); send.clipData = ClipData.newRawUri(null, links[0]).apply { for (link in links.drop(1)) addItem(ClipData.Item(link)) }; go(Intent.createChooser(send, null))
    } }
    override fun open(path: String) { app.scope.launch { val file = withContext(Dispatchers.IO) { try { local(path) } catch (_: IOException) { null } } ?: return@launch app.say("This file cannot be read"); val open = Intent(Intent.ACTION_VIEW).setDataAndType(link(file), kind(file.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); if (kind(file.name) == "application/octet-stream") open.setDataAndType(link(file), "*/*"); go(Intent.createChooser(open, null).takeIf { file.extension.lowercase() in Entry.texts || file.extension.lowercase() == "pdf" } ?: open) } }
    override fun install(path: String) { app.scope.launch { val file = withContext(Dispatchers.IO) { try { local(path) } catch (_: IOException) { null } } ?: return@launch; go(Intent(Intent.ACTION_VIEW).setDataAndType(link(file), "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } }
    override fun gallery() { val open = packageManager.getLaunchIntentForPackage("org.yiuos.gallery"); if (open != null) go(open) else app.say("Gallery is not on this phone yet") }

    /** The place that was asked for. */ private var wanted: String? = null
    private val tree = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result -> val link = result.data?.data; if (link != null) {
        // Only a whole card or stick of Android's own storage can stand for a place.
        val id = DocumentsContract.getTreeDocumentId(link); val root = "/storage/${id.substringBefore(':')}"
        if (link.authority != "com.android.externalstorage.documents" || id.startsWith("primary:") || !id.endsWith(":")) app.say(if (opens) "Choose the card or stick itself, not a folder in it" else "Choose the stick itself, not a folder in it")
        else { contentResolver.takePersistableUriPermission(link, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION); model.set { copy(trees = trees.filter { it.first != root } + Triple(root, "USB stick", link.toString())) }; model.look(); if (model.shut != null) model.opened() else if (wanted == null) asked.value = "folder $root" }
    } }
    override val opens = Build.VERSION.SDK_INT < 30
    /** Android's window opens right on the card. Without that it opens on Downloads, where nothing can be chosen. */
    override fun card(place: Place?) {
        wanted = place?.root; val cards = getSystemService(StorageManager::class.java).storageVolumes.filter { !it.isPrimary && it.state == Environment.MEDIA_MOUNTED }
        val card = if (place != null) cards.find { place.root == "/storage/${it.uuid}" } else if (opens) cards.firstOrNull { "/storage/${it.uuid}" !in opened } ?: cards.firstOrNull() else null
        try { tree.launch(card?.createOpenDocumentTreeIntent() ?: Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)) } catch (_: ActivityNotFoundException) { app.say("No app on this phone can do that") }
    }

    private val peeked get() = File(cacheDir, "peek")
    override suspend fun peek(kept: Kept): String? = withContext(Dispatchers.IO) { val file = File(peeked, kept.name); try { peeked.mkdirs(); model.locker.read(kept).use { from -> file.outputStream().use { from.copyTo(it) } }; file.path } catch (_: IOException) { file.delete(); null } }
    override fun endPeek() { peeked.deleteRecursively() }

    override fun helpLook() = app.helper.look()
    override fun helpNow() { when (help) { Help.Missing -> { val store = packageManager.getLaunchIntentForPackage("org.yiuos.store"); if (store != null) go(store) else go(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/"))) }; Help.Ask -> if (!app.helper.ask()) openShizuku(); else -> openShizuku() } }
    private fun openShizuku() { packageManager.getLaunchIntentForPackage(Helper.PACKAGE)?.let { go(it) } }
    override fun clearCaches() { val hand = app.helper.hand ?: return app.say("Shizuku is not ready"); app.say("Clearing"); app.scope.launch { val before = app.places().first().free; val good = withContext(Dispatchers.IO) { try { hand.clearCaches() } catch (_: android.os.RemoteException) { false } }; val more = app.places().first().free - before; app.say(if (!good) "Android did not allow that" else if (more > 1_000_000) "${megabytes(more)} are free again" else "The caches are clear"); model.look() } }

    /** Pictures and texts become a PDF first. */
    override fun print(path: String) { app.scope.launch {
        val file = withContext(Dispatchers.IO) { try { val entry = Entry(path, false); if (entry.kind == Kind.Pdf) local(path) else paper(entry) } catch (_: IOException) { null } catch (_: RuntimeException) { null } } ?: return@launch app.say("This cannot be printed")
        val name = path.substringAfterLast('/')
        getSystemService(PrintManager::class.java).print(name, object : PrintDocumentAdapter() {
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes, stop: CancellationSignal?, done: LayoutResultCallback, extras: Bundle?) { if (stop?.isCanceled == true) done.onLayoutCancelled() else done.onLayoutFinished(PrintDocumentInfo.Builder(name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), old != new) }
            override fun onWrite(pages: Array<PageRange>, to: ParcelFileDescriptor, stop: CancellationSignal?, done: WriteResultCallback) { try { file.inputStream().use { from -> ParcelFileDescriptor.AutoCloseOutputStream(to).use { from.copyTo(it) } }; done.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) } catch (e: IOException) { done.onWriteFailed(e.message) } }
        }, null)
    } }
    private suspend fun paper(entry: Entry): File { val all = PdfDocument(); val wide = 595; val high = 842; val edge = 40
        if (entry.kind == Kind.Picture) { val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(local(entry.path))) { decoder, info, _ -> val by = maxOf(info.size.width, info.size.height) / 2400; if (by > 1) decoder.setTargetSampleSize(by); decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }; val turned = picture.width > picture.height; val page = all.startPage(PdfDocument.PageInfo.Builder(if (turned) high else wide, if (turned) wide else high, 1).create()); val w = page.canvas.width - 2f * edge; val h = page.canvas.height - 2f * edge; val by = minOf(w / picture.width, h / picture.height); val x = (page.canvas.width - picture.width * by) / 2; val y = (page.canvas.height - picture.height * by) / 2; page.canvas.drawBitmap(picture, null, android.graphics.RectF(x, y, x + picture.width * by, y + picture.height * by), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)); all.finishPage(page) }
        else { val text = model.text(entry) ?: throw IOException(); val brush = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f }; val lines = android.text.StaticLayout.Builder.obtain(text, 0, text.length, brush, wide - 2 * edge).setLineSpacing(3f, 1f).build(); var line = 0; var number = 1
            while (line < lines.lineCount) { val top = lines.getLineTop(line); var end = line; while (end < lines.lineCount && lines.getLineBottom(end) - top <= high - 2 * edge) end++; end = maxOf(end, line + 1); val page = all.startPage(PdfDocument.PageInfo.Builder(wide, high, number++).create()); page.canvas.translate(edge.toFloat(), edge.toFloat() - top); page.canvas.clipRect(0, top, wide, lines.getLineBottom(end - 1)); lines.draw(page.canvas); all.finishPage(page); line = end } }
        app.given.mkdirs(); return File(app.given, "print.pdf").also { file -> file.outputStream().use(all::writeTo); all.close() }
    }

    override suspend fun sign(path: String, page: Int, spot: Pair<Float, Float>, lines: List<List<Pair<Float, Float>>>): String? {
        app.say("Making a signed copy"); val new = withContext(Dispatchers.IO) { val entry = Entry(path, false); val to = Work(disk).free(entry.parent, entry.name.substringBeforeLast('.') + " signed.pdf"); try { disk.read(path).use { signed(it, page, spot, lines) { all -> disk.write(to).use(all::save) } }; app.changed(listOf(to)); to } catch (_: IOException) { disk.delete(to); null } catch (_: RuntimeException) { disk.delete(to); null } }
        if (new == null) app.say("This document cannot be signed") else model.look(); return new
    }
    private companion object { val few = Dispatchers.IO.limitedParallelism(3) }
}

/** Draws the name on the page as lines, so it stays sharp. [spot] is the middle of it, from the left and the top. */
fun signed(from: java.io.InputStream, page: Int, spot: Pair<Float, Float>, lines: List<List<Pair<Float, Float>>>, save: (PDDocument) -> Unit) = PDDocument.load(from).use { all ->
    val sheet = all.getPage(page); val box = sheet.cropBox; val turn = ((sheet.rotation % 360) + 360) % 360; val aside = turn == 90 || turn == 270; val wide = if (aside) box.height else box.width; val high = if (aside) box.width else box.height; val w = wide * SIGN; val h = w / 2
    /** From what is seen to what the file counts in: from below, and before the page is turned. */
    fun place(x: Float, y: Float): Pair<Float, Float> = when (turn) { 90 -> box.lowerLeftX + y to box.lowerLeftY + x; 180 -> box.upperRightX - x to box.lowerLeftY + y; 270 -> box.upperRightX - y to box.upperRightY - x; else -> box.lowerLeftX + x to box.upperRightY - y }
    PDPageContentStream(all, sheet, PDPageContentStream.AppendMode.APPEND, true, true).use { pen -> pen.setStrokingColor(20, 33, 61); pen.setLineWidth(w / 90); pen.setLineCapStyle(1); pen.setLineJoinStyle(1); for (line in lines) { line.forEachIndexed { i, (x, y) -> val (a, b) = place(spot.first * wide - w / 2 + x * w, spot.second * high - h / 2 + y * h); if (i == 0) pen.moveTo(a, b) else pen.lineTo(a, b) }; pen.stroke() } }; save(all)
}
