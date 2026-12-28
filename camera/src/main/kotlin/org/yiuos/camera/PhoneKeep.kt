package org.yiuos.camera

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.graphics.ImageDecoder
import android.net.Uri
import android.opengl.EGLSurface
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Size
import android.view.Surface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Saves in DCIM/Camera through Android, so no permission for files is needed. */
class PhoneKeep(private val context: Context) : Keep {
    private val all get() = context.contentResolver; private val notes = context.getSharedPreferences("camera", Context.MODE_PRIVATE)
    private fun cardName(): String? = try { MediaStore.getExternalVolumeNames(context).firstOrNull { it != MediaStore.VOLUME_EXTERNAL_PRIMARY && it != MediaStore.VOLUME_EXTERNAL } } catch (_: RuntimeException) { null }
    fun volume(card: Boolean) = (if (card) cardName() else null) ?: MediaStore.VOLUME_EXTERNAL_PRIMARY
    override val card get() = cardName() != null
    override fun room(card: Boolean): Long { val folders = context.getExternalFilesDirs(null).filterNotNull(); return ((if (card) folders.getOrNull(1) else null) ?: folders.firstOrNull() ?: context.filesDir).usableSpace }
    fun values(name: String, kind: String, folder: String) = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, kind); put(MediaStore.MediaColumns.RELATIVE_PATH, folder) }
    private fun save(where: Uri, values: ContentValues, size: Long, card: Boolean, write: (OutputStream) -> Unit): String {
        if (size + 5_000_000 > room(card)) throw IOException("The ${if (card) "card" else "phone"} is full. The photo is kept until there is room")
        values.put(MediaStore.MediaColumns.IS_PENDING, 1); val link = try { all.insert(where, values) } catch (e: RuntimeException) { throw IOException("The photo cannot be saved there", e) } ?: throw IOException("The photo cannot be saved there")
        try { (all.openOutputStream(link) ?: throw IOException("The photo cannot be saved there")).use(write); all.update(link, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) } catch (e: Exception) { try { all.delete(link, null, null) } catch (_: RuntimeException) { }; throw if (e is IOException) e else IOException("The photo cannot be saved there", e) }
        return link.toString()
    }
    override suspend fun photo(file: File, name: String, kind: String, at: Long, card: Boolean): String = withContext(Dispatchers.IO) { save(MediaStore.Images.Media.getContentUri(volume(card)), values(name, kind, "DCIM/Camera").apply { put(MediaStore.MediaColumns.DATE_TAKEN, at) }, file.length(), card) { to -> file.inputStream().use { it.copyTo(to, 1 shl 16) } }.also { if (kind == "image/jpeg") remember(it) } }
    override suspend fun paper(name: String, write: (OutputStream) -> Unit): String = withContext(Dispatchers.IO) { save(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values(name, "application/pdf", "Documents/Scans"), 0, false) { it.buffered(1 shl 16).use(write) } }
    fun remember(link: String) = notes.edit().putString("last", link).apply()
    override suspend fun last(): String? = withContext(Dispatchers.IO) { notes.getString("last", null)?.takeIf(::there) }
    fun there(link: String) = try { all.openFileDescriptor(Uri.parse(link), "r")?.use { true } ?: false } catch (_: IOException) { false } catch (_: RuntimeException) { false }
    /** Photos are made small here: Android's own small pictures can come late when it has much to do. */
    override suspend fun small(link: String): ImageBitmap? = withContext(Dispatchers.IO) { val from = Uri.parse(link); try { if (all.getType(from)?.startsWith("video/") == true) all.loadThumbnail(from, Size(220, 220), null).asImageBitmap()
        else ImageDecoder.decodeBitmap(ImageDecoder.createSource(all, from)) { it, info, _ -> it.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; it.setTargetSampleSize((minOf(info.size.width, info.size.height) / 220).coerceAtLeast(1)) }.asImageBitmap() } catch (_: IOException) { null } catch (_: RuntimeException) { null } }
    /** A place for a video that nobody sees before it is ready. */
    fun film(name: String, card: Boolean): Uri? = try { all.insert(MediaStore.Video.Media.getContentUri(volume(card)), values(name, "video/mp4", "DCIM/Camera").apply { put(MediaStore.MediaColumns.IS_PENDING, 1); put(MediaStore.MediaColumns.DATE_TAKEN, System.currentTimeMillis()) }) } catch (_: RuntimeException) { null }
    fun ready(link: Uri) { all.update(link, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null); remember(link.toString()) }
    fun drop(link: Uri) { try { all.delete(link, null, null) } catch (_: RuntimeException) { } }
    override fun reel(name: String, card: Boolean): Reel? { val link = film("$name.mp4", card) ?: return null; return PhoneReel({ all.openFileDescriptor(link, "rw") ?: throw IOException("The video cannot be written") }, { ready(link); link.toString() }, { drop(link) }) }
}

/** Makes a video out of single pictures, thirty in a second. */
class PhoneReel(private val open: () -> ParcelFileDescriptor, private val done: () -> String, private val drop: () -> Unit) : Reel {
    private val thread = Executors.newSingleThreadExecutor(); private var codec: MediaCodec? = null; private var glass: Glass? = null; private var window: EGLSurface? = null; private var surface: Surface? = null; private var texture = 0; private var file: ParcelFileDescriptor? = null; private var out: MediaMuxer? = null; private var track = -1; private var wide = 0; private var high = 0; private var count = 0; private var written = 0; private var broken = false
    override fun add(picture: Bitmap) { thread.submit(Callable { if (!broken) try { if (codec == null) start(picture); val glass = glass!!; glass.current(null); glass.fill(texture, picture); glass.draw(window!!, wide, high, texture, false, UPRIGHT, Looks.all[0].matrix, count * 1_000_000_000L / Lapse.RATE); count++; drain(false) } catch (_: Exception) { broken = true } }).get() }
    private fun start(first: Bitmap) {
        val by = minOf(1f, 1920f / maxOf(first.width, first.height)); wide = (first.width * by).toInt() / 16 * 16; high = (first.height * by).toInt() / 16 * 16
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, wide, high).apply { setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface); setInteger(MediaFormat.KEY_BIT_RATE, minOf(16_000_000, wide * high * 8)); setInteger(MediaFormat.KEY_FRAME_RATE, Lapse.RATE); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1) }
        val made = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC); codec = made; made.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); val on = made.createInputSurface(); surface = on; made.start(); val glass = Glass(); this.glass = glass; window = glass.window(on); texture = glass.texture(false); file = open(); out = MediaMuxer(file!!.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }
    private fun drain(end: Boolean) { val codec = codec!!; if (end) codec.signalEndOfInputStream(); val info = MediaCodec.BufferInfo(); val until = System.nanoTime() + 20_000_000_000L
        while (System.nanoTime() < until) { val at = codec.dequeueOutputBuffer(info, if (end) 100_000 else 0); if (at == MediaCodec.INFO_TRY_AGAIN_LATER) { if (end) continue else return }; if (at == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = out!!.addTrack(codec.outputFormat); out!!.start(); continue }; if (at < 0) continue
            val last = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0; if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && track >= 0) { out!!.writeSampleData(track, codec.getOutputBuffer(at)!!, info); written++ }; codec.releaseOutputBuffer(at, false); if (last) return } }
    override suspend fun finish(): String? { val good = thread.submit(Callable { var good = false; try { if (count > 1 && !broken) { drain(true); if (written > 1) { out!!.stop(); good = true } } } catch (_: Exception) { }
        try { out?.release() } catch (_: RuntimeException) { }; try { codec?.stop() } catch (_: RuntimeException) { }; codec?.release(); window?.let { glass?.drop(it) }; glass?.close(); surface?.release(); try { file?.close() } catch (_: IOException) { }; good }).get(); thread.shutdown(); return if (good) done() else { drop(); null } }
}
