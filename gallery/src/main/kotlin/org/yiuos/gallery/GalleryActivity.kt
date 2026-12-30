package org.yiuos.gallery

import android.Manifest
import android.app.Activity
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.LruCache
import android.view.TextureView
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.widget.ImageView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.scale
import androidx.core.view.WindowCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.Kept
import org.yiuos.shared.Paper
import org.yiuos.shared.YiuTheme
import org.yiuos.shared.disk.goodName
import org.yiuos.shared.wholeScreen
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import androidx.media3.common.Player as Media

/** Few pictures at a time, so that the phone stays quick. */ private val few = Executors.newFixedThreadPool(3).asCoroutineDispatcher()
private val smalls = object : LruCache<String, Bitmap>(32_000_000) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount }

/** Another app wants one photo or more. */
class PickActivity : GalleryActivity()

open class GalleryActivity : ComponentActivity(), Outside {
    private val app get() = application as GalleryApp; private val model get() = app.model; private val asked = mutableStateOf<String?>(null)
    final override var allowed by mutableStateOf(false); private set
    final override var wanted = 0; private set

    override fun onCreate(state: Bundle?) {
        wholeScreen(); super.onCreate(state); allowed = app.allowed()
        if (this is PickActivity) wanted = if (intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)) 100 else 1 else if (state == null) take(intent)
        setContent { YiuTheme {
            GalleryScreens(model, this, asked)
            // What is locked does not show in the list of recent apps or in screenshots.
            LaunchedEffect(model.locker.open) { if (model.locker.open) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        } }
    }
    override fun fits(photo: Photo) = Sort.fits(intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList() ?: listOfNotNull(intent.type), kind(photo.name), photo.video)
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }
    override fun onStart() { super.onStart(); allowed = app.allowed(); if (allowed) model.look() }
    override fun onStop() { super.onStop(); if (!isChangingConfigurations) { if (!app.quiet) model.pause(); if (model.task == null) { model.locker.close(); endPeek() } } }

    /** Shows a photo that another app has. When it is a photo of this phone, all the others are there too. */
    private fun take(intent: Intent) { val link = intent.data ?: return; if (link.scheme == "yiugallery") { asked.value = "album *person ${link.schemeSpecificPart.toLongOrNull() ?: return}"; return }; if (intent.action == Intent.ACTION_MAIN || link.scheme != "content" || link.authority?.startsWith(packageName) == true) return
        app.scope.launch { val path = withContext(Dispatchers.IO) { own(link) ?: copied(link) }; if (path == null) return@launch app.say("This cannot be shown"); if (intent.action == Intent.ACTION_EDIT && model.photo(path) != null) asked.value = "edit $path" else asked.value = "view $path" } }
    @Suppress("DEPRECATION") private fun own(link: Uri): String? = if (!app.allowed()) null else try { (if (link.authority == MediaStore.AUTHORITY) link else MediaStore.getMediaUri(this, link))?.let { contentResolver.query(it, arrayOf(MediaStore.MediaColumns.DATA), null, null, null) }?.use { if (it.moveToFirst()) it.getString(0) else null }?.takeIf { File(it).canRead() } } catch (_: RuntimeException) { null }
    private fun copied(link: Uri): String? { val name = try { contentResolver.query(link, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } } catch (_: RuntimeException) { null }?.let(::goodName) ?: "Photo"; val end = MimeTypeMap.getSingleton().getExtensionFromMimeType(contentResolver.getType(link)) ?: "jpg"
        val file = File(app.given, "${System.nanoTime()}/${if (GalleryModel.ending(name) in GalleryModel.ENDINGS) name else "$name.$end"}"); return try { file.parentFile!!.mkdirs(); (contentResolver.openInputStream(link) ?: return null).use { from -> file.outputStream().use { from.copyTo(it) } }; file.path } catch (_: IOException) { null } catch (_: SecurityException) { null } }

    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { allowed = app.allowed(); if (!allowed && !shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE)) go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
    override fun allow() { if (Build.VERSION.SDK_INT >= 30) { if (!go(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", packageName, null)), false)) go(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } else permission.launch(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION)) }
    private fun go(intent: Intent, tell: Boolean = true) = try { startActivity(intent); true } catch (_: ActivityNotFoundException) { if (tell) app.say("No app on this phone can do that"); false } catch (_: SecurityException) { false }

    override suspend fun small(photo: Photo, size: Int): ImageBitmap? { val key = "${photo.path} ${photo.at} ${photo.size} $size"; smalls[key]?.let { return it.asImageBitmap() }; return withContext(few) { app.store.small(photo, size) }?.also { smalls.put(key, it) }?.asImageBitmap() }
    override suspend fun hidden(photo: Photo): ImageBitmap? = withContext(Dispatchers.IO) { app.store.hidden(photo) }?.asImageBitmap()
    override suspend fun picture(path: String, size: Int): ImageBitmap? = withContext(few) { app.store.picture(path, size) }?.asImageBitmap()
    override suspend fun facts(photo: Photo): Facts = withContext(Dispatchers.IO) { app.store.facts(photo) }
    override suspend fun strip(path: String, length: Long, count: Int): List<ImageBitmap> = withContext(Dispatchers.IO) { ArrayList<ImageBitmap>().also { out -> Film.strip(path, length, count, 160) { _, picture -> out += picture.asImageBitmap() } } }
    override suspend fun locked(kept: Kept, size: Int): ImageBitmap? { if (GalleryModel.ending(kept.name) in GalleryModel.FILMS) return null; return withContext(few) { try { val bytes = model.locker.read(kept).use { it.readBytes() }; app.store.decode(ImageDecoder.createSource(ByteBuffer.wrap(bytes)), size, false) } catch (_: IOException) { null } catch (_: RuntimeException) { null } catch (_: OutOfMemoryError) { null } }?.asImageBitmap() }
    private val peeked get() = File(cacheDir, "peek")
    override suspend fun peek(kept: Kept): String? = withContext(Dispatchers.IO) { val file = File(peeked, kept.name); try { peeked.mkdirs(); model.locker.read(kept).use { from -> file.outputStream().use { from.copyTo(it, 1 shl 16) } }; file.path } catch (_: IOException) { file.delete(); null } }
    override fun endPeek() { peeked.deleteRecursively() }

    @Composable override fun Moving(path: String, modifier: Modifier) { val picture by produceState<android.graphics.drawable.Drawable?>(null, path) { value = withContext(few) { try { ImageDecoder.decodeDrawable(ImageDecoder.createSource(File(path))) } catch (_: IOException) { null } catch (_: RuntimeException) { null } } }
        AndroidView({ ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } }, modifier) { view -> if (view.drawable !== picture) { view.setImageDrawable(picture); (picture as? AnimatedImageDrawable)?.start() } } }

    override fun player(path: String): Player = FilmPlayer(path)
    private inner class FilmPlayer(path: String) : Player {
        private val exo = ExoPlayer.Builder(this@GalleryActivity).build(); override var playing by mutableStateOf(false); private set
        override var at by mutableLongStateOf(0L); private set
        override var length by mutableLongStateOf(0L); private set
        private var ratio by mutableFloatStateOf(0f); private var clock: Job? = null
        init { exo.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path)))); exo.addListener(object : Media.Listener {
            override fun onIsPlayingChanged(on: Boolean) { playing = on; clock?.cancel(); at = exo.currentPosition; if (on) clock = app.scope.launch { while (true) { at = exo.currentPosition; delay(100) } } }
            override fun onPlaybackStateChanged(state: Int) { if (exo.duration > 0) length = exo.duration; if (state == Media.STATE_ENDED) { exo.pause(); at = length } }
            override fun onVideoSizeChanged(size: VideoSize) { if (size.height > 0) ratio = size.width * size.pixelWidthHeightRatio / size.height }
        }); exo.prepare() }
        override fun play() = exo.play(); override fun pause() = exo.pause(); override fun seek(at: Long) { exo.seekTo(at); this.at = at }; override fun speed(speed: Float) = exo.setPlaybackSpeed(speed); override fun quiet(on: Boolean) { exo.volume = if (on) 0f else 1f }; override fun close() { clock?.cancel(); exo.release() }
        /** The player learns the size only when it has a place to draw, so that place is there from the start. */
        @Composable override fun Picture(modifier: Modifier, fill: Boolean) = Box(modifier.clipToBounds(), Alignment.Center) { AndroidView({ TextureView(it).also(exo::setVideoTextureView) }, if (fill) Modifier.fillMaxSize().graphicsLayer { if (ratio > 0) { val room = size.width / size.height; if (ratio > room) scaleX = ratio / room else scaleY = room / ratio } } else if (ratio > 0) Modifier.aspectRatio(ratio) else Modifier.fillMaxSize()) }
    }

    private fun kind(name: String) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(GalleryModel.ending(name)) ?: "image/*"
    private fun link(file: File) = FileProvider.getUriForFile(this, "$packageName.files", file)
    /** Android's own link, so that the other app sees the photo under its real name. */ private fun link(photo: Photo) = if (photo.id > 0) ContentUris.withAppendedId(if (photo.video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, photo.id) else link(File(photo.path))
    private fun kindOf(names: List<String>) = names.map(::kind).distinct().let { all -> all.singleOrNull() ?: all.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*" }
    private val sent = HashMap<String, ResolveInfo>()
    override fun apps(photos: List<Photo>): List<App> { val send = Intent(if (photos.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).setType(kindOf(photos.map { it.name })); return packageManager.queryIntentActivities(send, PackageManager.MATCH_DEFAULT_ONLY).filter { it.activityInfo.packageName != packageName && it.activityInfo.exported }.distinctBy { it.activityInfo.packageName }.take(8).map { sent[it.activityInfo.packageName] = it; App(it.loadLabel(packageManager).toString(), it.activityInfo.packageName, it.loadIcon(packageManager).toBitmap(168, 168).asImageBitmap()) } }
    override fun share(photos: List<Photo>, place: Boolean, about: Boolean, faces: Boolean, limit: Int, app: App?) { if (faces && photos.any { !it.video }) { this.app.say("Blurring faces"); model.pause() }; this.app.scope.launch {
        val files = withContext(Dispatchers.IO) { try { val folder = File(this@GalleryActivity.app.given, "${System.nanoTime()}"); photos.map { this@GalleryActivity.app.store.copy(it, folder, place, about, faces, limit) } } catch (_: IOException) { null } finally { if (faces) { this@GalleryActivity.app.store.rest(); model.look() } } } ?: return@launch this@GalleryActivity.app.say("This cannot be shared. Is the phone full?")
        val links = files.map(::link); val send = if (links.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, links[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(links))
        send.setType(kindOf(files.map { it.name })).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); send.clipData = ClipData.newRawUri(null, links[0]).apply { for (link in links.drop(1)) addItem(ClipData.Item(link)) }
        val to = app?.let { sent[it.key]?.activityInfo }; if (to != null) go(send.setComponent(ComponentName(to.packageName, to.name))) else go(Intent.createChooser(send, null)) } }
    override fun openWith(photo: Photo) { go(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(link(photo), kind(photo.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }
    override fun useAs(photo: Photo) { val use = Intent.createChooser(Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(link(photo), kind(photo.name)).putExtra("mimeType", kind(photo.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Use as")
        if (photo.id > 0) try { val paper = WallpaperManager.getInstance(this).getCropAndSetWallpaperIntent(link(photo)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); if (paper.resolveActivity(packageManager) != null) use.putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(paper)) } catch (_: IllegalArgumentException) { }; go(use) }
    override fun setAsUsual() { val photo = model.shown.firstOrNull { !it.video } ?: return app.say("Take a photo first"); go(Intent(Intent.ACTION_VIEW).setDataAndType(link(photo), "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }

    private val tree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { link -> if (link != null) { val id = DocumentsContract.getTreeDocumentId(link)
        if (link.authority != "com.android.externalstorage.documents" || id.startsWith("primary:") || !id.endsWith(":")) app.say("Choose the card itself, not a folder in it")
        else { contentResolver.takePersistableUriPermission(link, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION); val root = "/storage/${id.dropLast(1)}"; model.set { copy(trees = trees.filter { it.first != root } + (root to link.toString())) } } } }
    override fun card() { try { tree.launch(null) } catch (_: ActivityNotFoundException) { app.say("No app on this phone can do that") } }

    override fun makeFilm(photo: Photo, cut: Cut) = model.make("Making the video", folder(photo), "${photo.name.substringBeforeLast('.')} cut.mp4", "The new video is next to the old one") { to, tell -> Film.make(app, photo.path, to, cut, if (photo.width > 0 && photo.height > 0) photo.width / photo.height.toFloat() else 16 / 9f, tell); model.disk.date(to, photo.at) }
    /** Its own folder when that is on the phone itself, so that it stays in the album. */ private fun folder(photo: Photo) = if (photo.folder.startsWith(model.main + "/")) photo.folder.removePrefix(model.main + "/") else "Pictures/Gallery"
    override fun makeGif(photo: Photo, cut: Cut) = model.make("Making a moving picture", "Pictures/Gallery", "${photo.name.substringBeforeLast('.')}.gif", "It is in the album Gallery") { to, tell -> withContext(Dispatchers.IO) { Film.gif(photo.path, cut, to, tell) } }
    override fun makeGif(photos: List<Photo>, time: Int) = model.make("Making a moving picture", "Pictures/Gallery", "${photos[0].name.substringBeforeLast('.')}.gif", "It is in the album Gallery") { to, tell -> withContext(Dispatchers.IO) { var gif: Gif? = null; var w = 0; var h = 0
        try { photos.forEachIndexed { i, photo -> val picture = app.store.picture(photo.path, 720, true) ?: return@forEachIndexed; if (gif == null) { val by = 480f / maxOf(picture.width, picture.height); w = (picture.width * by).toInt().coerceAtLeast(1); h = (picture.height * by).toInt().coerceAtLeast(1); gif = Gif(File(to).outputStream().buffered(1 shl 16), w, h) }
            // The others are put in the middle of the shape of the first.
            val page = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val by = minOf(w / picture.width.toFloat(), h / picture.height.toFloat()); val pw = picture.width * by; val ph = picture.height * by; android.graphics.Canvas(page).apply { drawColor(android.graphics.Color.BLACK); drawBitmap(picture, null, android.graphics.RectF((w - pw) / 2, (h - ph) / 2, (w + pw) / 2, (h + ph) / 2), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)) }; gif!!.add(page, time); tell((i + 1f) / photos.size) } } finally { gif?.close() }; if (gif == null) throw IOException("These photos cannot be read.") } }
    override fun moment(photo: Photo, at: Long) = model.make("Saving the photo", folder(photo), "${photo.name.substringBeforeLast('.')} at ${length(at).replace(':', '.')}.jpg", "Saved as a photo next to the video") { to, _ -> withContext(Dispatchers.IO) { app.store.save(Film.moment(photo.path, at) ?: throw IOException("This video cannot be read."), to); model.disk.date(to, photo.at + at) } }
    override fun makeTogether(photos: List<Photo>) = model.make("Making one photo", "Pictures/Gallery", "Together.jpg", "It is in the album Gallery") { to, _ -> withContext(Dispatchers.IO) { val all = photos.mapNotNull { app.store.picture(it.path, 1600, true) }; if (all.size < 2) throw IOException("These photos cannot be read."); app.store.save(Together.make(all, 2400), to) } }
    override fun makePdf(photos: List<Photo>) = model.make("Making a PDF", "Documents", "Photos.pdf", "The PDF is in Documents") { to, tell -> withContext(Dispatchers.IO) { Paper(File(to).outputStream().buffered(1 shl 16)).use { paper -> photos.forEachIndexed { i, photo -> val picture = app.store.picture(photo.path, 2000, true) ?: throw IOException("${photo.name} cannot be read."); paper.add(ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray(), picture.width, picture.height); picture.recycle(); tell((i + 1f) / photos.size) } } } }

    // Contacts. Android shows its own list, and Gallery learns only of the one that was tapped.
    private var chosen: ((String, String) -> Unit)? = null
    private val pick = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { got -> val link = got.data?.data; val done = chosen; chosen = null; if (got.resultCode == Activity.RESULT_OK && link != null && done != null) try { contentResolver.query(link, arrayOf(ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY, ContactsContract.Contacts._ID), null, null, null)?.use { if (it.moveToFirst()) done(ContactsContract.Contacts.getLookupUri(it.getLong(2), it.getString(0)).toString(), it.getString(1).orEmpty()) } } catch (_: RuntimeException) { app.say("This contact cannot be read") } }
    private fun ask(intent: Intent, done: (String, String) -> Unit) { chosen = done; try { pick.launch(intent) } catch (_: ActivityNotFoundException) { chosen = null; app.say("No app on this phone has contacts") } }
    override fun contact(done: (link: String, name: String) -> Unit) = ask(Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI), done)
    override fun openContact(link: String) { go(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
    private suspend fun cut(face: Face, size: Int): ByteArray? = withContext(Dispatchers.IO) { val all = app.store.picture(face.photo, 2400, true) ?: return@withContext null; val at = around(face, all.width, all.height); val part = Bitmap.createBitmap(all, at.left, at.top, at.width(), at.height()); val small = if (part.width > size) part.scale(size, size) else part; ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray() }
    override fun newContact(face: Face, name: String) { val person = face.person; app.scope.launch { val picture = cut(face, 360); val new = Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI).putExtra(ContactsContract.Intents.Insert.NAME, name).putExtra("finishActivityOnSaveCompleted", true)
        if (picture != null) new.putParcelableArrayListExtra(ContactsContract.Intents.Insert.DATA, arrayListOf(ContentValues().apply { put(ContactsContract.Data.MIMETYPE, CommonDataKinds.Photo.CONTENT_ITEM_TYPE); put(CommonDataKinds.Photo.PHOTO, picture) })); ask(new) { link, saved -> model.name(person, saved.ifEmpty { name }, link) } } }
    private var facing: (() -> Unit)? = null; private val contacts = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { given -> val act = facing; facing = null; if (given.values.all { it }) act?.invoke() else app.say("Without this permission the picture of a contact cannot be changed") }
    override fun facePicture(link: String, face: Face) { val act = { app.scope.launch { val picture = cut(face, 720); val good = picture != null && withContext(Dispatchers.IO) { try { val id = ContactsContract.Contacts.lookupContact(contentResolver, Uri.parse(link))?.let(ContentUris::parseId); val raws = if (id == null) emptyList() else contentResolver.query(ContactsContract.RawContacts.CONTENT_URI, arrayOf(ContactsContract.RawContacts._ID), "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0", arrayOf("$id"), null)?.use { all -> List(all.count) { all.moveToPosition(it); all.getLong(0) } }.orEmpty()
            raws.isNotEmpty() && raws.any { raw -> try { contentResolver.openAssetFileDescriptor(Uri.withAppendedPath(ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, raw), ContactsContract.RawContacts.DisplayPhoto.CONTENT_DIRECTORY), "rw")!!.use { file -> file.createOutputStream().use { it.write(picture) } }; true } catch (_: IOException) { false } } } catch (_: RuntimeException) { false } }; app.say(if (good) "The contact has this picture now" else "The picture of this contact cannot be changed") }; Unit }
        val need = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS); if (need.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) act() else { facing = act; contacts.launch(need) } }

    override fun dark(on: Boolean) { val light = !on && resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK != android.content.res.Configuration.UI_MODE_NIGHT_YES; WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light } }
    override fun bright(on: Boolean) { window.attributes = window.attributes.apply { screenBrightness = if (on) 1f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
    override fun awake(on: Boolean) { if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    override fun give(photos: List<Photo>) { if (photos.isEmpty()) return; val links = photos.map(::link); setResult(RESULT_OK, Intent().setData(links[0]).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(null, links[0]).apply { for (link in links.drop(1)) addItem(ClipData.Item(link)) } }); finish() }
}
