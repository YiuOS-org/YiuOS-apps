package org.yiuos.music

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** The songs that Android knows. */
class PhoneShelf(private val context: Context) : Shelf {
    private val all = context.contentResolver; private val own = File(context.filesDir, "words"); private val pictures = File(context.filesDir, "pictures"); private val measures = context.getSharedPreferences("measures", Context.MODE_PRIVATE); private val one = Mutex()
    private val few = Dispatchers.IO.limitedParallelism(3); private val covers = object : LruCache<String, Bitmap>(24 shl 20) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount }; private val none = ConcurrentHashMap.newKeySet<String>(); private val paths = ConcurrentHashMap<Long, String>()

    override suspend fun songs(): List<Song> { val found = ArrayList<Song>(); val c = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val rows = arrayOf("_id", "title", "artist", "album", "year", "track", "duration", "relative_path", "date_added", "_display_name", "volume_name", "_data")
        try { all.query(c, rows, "is_music != 0 OR is_podcast != 0" + if (android.os.Build.VERSION.SDK_INT >= 29) " OR is_audiobook != 0" else "", null, null)?.use { r -> while (r.moveToNext()) {
            fun text(i: Int) = r.getString(i)?.trim().orEmpty()
            fun known(i: Int) = text(i).takeIf { it != "<unknown>" }.orEmpty()
            val id = r.getLong(0); val link = ContentUris.withAppendedId(c, id); val file = text(9); val path = text(11); paths[id] = path; val folder = (if (text(10).let { it.isEmpty() || it == "external_primary" }) "" else "Card/") + text(7).trim('/')
            found += Song(id, text(1).ifEmpty { file.substringBeforeLast('.') }, known(2).ifEmpty { "Unknown artist" }, known(3).takeIf { it != folder.substringAfterLast('/') }.orEmpty(), r.getInt(4), r.getInt(5), r.getLong(6).takeIf { it > 0 } ?: length(link), folder, r.getLong(8), link.toString(), file)
        } } } catch (_: SecurityException) { } catch (_: IllegalArgumentException) { }; none.clear(); return found }
    private fun length(link: Uri): Long { val r = MediaMetadataRetriever(); return try { r.setDataSource(context, link); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0 } catch (_: RuntimeException) { 0 } finally { try { r.release() } catch (_: IOException) { } } }
    /** A song that another app shows. */
    fun guest(link: Uri, name: String): Song { val r = MediaMetadataRetriever()
        fun tag(k: Int) = r.extractMetadata(k)?.trim()?.ifEmpty { null }
        return try { r.setDataSource(context, link); Song(-1, tag(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: name.substringBeforeLast('.'), tag(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: "Unknown artist", tag(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty(), 0, 0, tag(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0, "", 0, link.toString(), name) } catch (_: RuntimeException) { Song(-1, name.substringBeforeLast('.'), "Unknown artist", "", 0, 0, 0, "", 0, link.toString(), name) } finally { try { r.release() } catch (_: IOException) { } } }

    private fun kept(song: Song) = File(own, "%08x%08x.txt".format(song.sign.hashCode(), song.file.hashCode()))
    override suspend fun keepWords(song: Song, text: String) { try { own.mkdirs(); kept(song).writeText(text) } catch (_: IOException) { } }
    /** First the words that were brought in, then the file beside the song, then what is inside it. */
    override suspend fun words(song: Song): String? { kept(song).takeIf { it.exists() }?.let { return read(it) }; val path = paths[song.id]; if (!path.isNullOrEmpty()) for (end in listOf(".lrc", ".LRC")) read(File(path.substringBeforeLast('.') + end))?.let { return it }; return tags(song).words }
    private fun read(file: File): String? = try { if (!file.canRead() || file.length() > 1 shl 20) null else file.readBytes().let(::letters) } catch (_: IOException) { null } catch (_: SecurityException) { null }
    private fun tags(song: Song) = try { all.openInputStream(Uri.parse(song.link))?.use(Tags::read) } catch (_: IOException) { null } catch (_: RuntimeException) { null } ?: Tags()

    override suspend fun cover(song: Song, big: Boolean): ImageBitmap? = picture(song, big)?.asImageBitmap()
    suspend fun picture(song: Song, big: Boolean): Bitmap? { val key = "${song.key} ${song.picture} $big"; covers[key]?.let { return it }; if (key in none) return null; return withContext(few) { val size = if (big) 720 else 160
        val made = try { val mine = song.picture?.let(::File)?.takeIf { it.exists() }; when { mine != null -> ImageDecoder.decodeBitmap(ImageDecoder.createSource(mine)) { it, info, _ -> it.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; it.setTargetSampleSize((minOf(info.size.width, info.size.height) / size).coerceAtLeast(1)) }; song.id > 0 -> all.loadThumbnail(Uri.parse(song.link), Size(size, size), null); else -> inside(song) } } catch (_: IOException) { null } catch (_: RuntimeException) { null } catch (_: OutOfMemoryError) { null }
        if (made == null) none += key else covers.put(key, made); made } }
    private fun inside(song: Song): Bitmap? { val r = MediaMetadataRetriever(); return try { r.setDataSource(context, Uri.parse(song.link)); r.embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } } finally { r.release() } }
    override suspend fun keepPicture(link: String): String? = withContext(Dispatchers.IO) { try { val made = ImageDecoder.decodeBitmap(ImageDecoder.createSource(all, Uri.parse(link))) { it, info, _ -> it.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; it.setTargetSampleSize((minOf(info.size.width, info.size.height) / 720).coerceAtLeast(1)) }; pictures.mkdirs(); val file = File(pictures, "${System.nanoTime()}.jpg"); file.outputStream().use { made.compress(Bitmap.CompressFormat.JPEG, 88, it) }; file.path } catch (_: IOException) { null } catch (_: RuntimeException) { null } }

    /** Listens to small parts of the song, once. */
    override suspend fun measure(song: Song): Measure? { if (song.id < 0 || song.ms < 5000) return null; val key = song.sign; measures.getString(key, null)?.let { t -> val p = t.split(' '); return Measure(p[0].toFloat(), p[1].toLong(), p[2].toLong()) }
        return one.withLock { val found = try { listen(song) } catch (_: IOException) { null } catch (_: RuntimeException) { null } ?: Measure(tags(song).gain ?: 0f, 0, 0); measures.edit().putString(key, "${found.gain} ${found.start} ${found.end}").apply(); found } }
    private fun listen(song: Song): Measure? { val told = tags(song).gain; val from = MediaExtractor(); var codec: MediaCodec? = null
        try { from.setDataSource(context, Uri.parse(song.link), null); val track = (0 until from.trackCount).firstOrNull { from.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null; from.selectTrack(track); val format = from.getTrackFormat(track); codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!); codec.configure(format, null, null, 0); codec.start(); val c = codec
            var loud: Loud? = null; var rate = 44100; var ways = 2
            /** Sound from [at] on, at most [long]. */
            fun part(at: Long, long: Long): ShortArray { from.seekTo(at * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC); c.flush(); val info = MediaCodec.BufferInfo(); val out = java.io.ByteArrayOutputStream(); var fed = false; val until = (at + long) * 1000; val stop = System.nanoTime() + 6_000_000_000
                while (System.nanoTime() < stop) { if (!fed) { val i = c.dequeueInputBuffer(5000); if (i >= 0) { val n = from.readSampleData(c.getInputBuffer(i)!!, 0); if (n < 0 || from.sampleTime > until) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { c.queueInputBuffer(i, 0, n, from.sampleTime, 0); from.advance() } } }
                    val o = c.dequeueOutputBuffer(info, 5000); if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { val f = c.outputFormat; rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); ways = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT); if (f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT) throw IOException("other sound") }
                    else if (o >= 0) { if (info.size > 0 && info.presentationTimeUs >= at * 1000 - 100_000) { val b = c.getOutputBuffer(o)!!; val piece = ByteArray(info.size); b.position(info.offset); b.get(piece); out.write(piece) }; c.releaseOutputBuffer(o, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break } }
                val bytes = java.nio.ByteBuffer.wrap(out.toByteArray()).order(java.nio.ByteOrder.nativeOrder()).asShortBuffer(); return ShortArray(bytes.remaining()).also { bytes.get(it) } }
            val first = part(0, 6000); val start = Loud.quietStart(first, rate, ways); val last = part(song.ms - 6000, 8000); val end = if (last.isEmpty()) 0 else Loud.quietEnd(last, rate, ways)
            if (told == null) { loud = Loud(rate, ways); for (i in 1..8) loud.add(part(song.ms * i / 9, 1300)) }; return Measure(told ?: loud!!.gain, if (start >= 5900) 0 else start, if (end >= 5900) 0 else end)
        } finally { try { codec?.release() } catch (_: IllegalStateException) { }; from.release() } }
}
/** Old files are not always in UTF-8. */
fun letters(b: ByteArray): String = when { b.size > 1 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16LE); b.size > 1 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16BE); else -> { val t = String(b, Charsets.UTF_8).removePrefix("\uFEFF"); if ('\uFFFD' in t) String(b, charset("windows-1253")) else t } }
