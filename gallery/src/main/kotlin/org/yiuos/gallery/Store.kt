package org.yiuos.gallery

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.media.ThumbnailUtils
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import org.yiuos.shared.Towns
import org.yiuos.shared.disk.Place
import org.yiuos.shared.disk.phonePlaces
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** What is written in a photo. */
data class Facts(val wide: Int = 0, val high: Int = 0, val camera: String = "", val light: String = "", val place: Pair<Double, Double>? = null)

/** Android's side of the model. */
class PhotoStore(private val context: Context) : Phone {
    private val brain = Brain(context.assets); val towns = Towns { context.assets.open("towns.bin") }
    override fun places(): List<Place> = phonePlaces(context)
    override fun rest() = brain.rest()

    @Suppress("DEPRECATION") override fun photos(): List<Photo> {
        val f = MediaStore.Files.FileColumns._ID; val columns = arrayOf(f, MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT, MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.MediaColumns.DURATION, MediaStore.MediaColumns.ORIENTATION)
        val out = ArrayList<Photo>(); context.contentResolver.query(MediaStore.Files.getContentUri("external"), columns, "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (1, 3)", null, null)?.use { all ->
            while (all.moveToNext()) { val path = all.getString(1) ?: continue; if ("/." in path || all.getLong(4) == 0L) continue; val taken = all.getLong(2); val turned = all.getInt(9) % 180 != 0; val w = all.getInt(5); val h = all.getInt(6)
                out += Photo(path, if (taken > 0) taken else all.getLong(3) * 1000, all.getLong(4), if (turned) h else w, if (turned) w else h, all.getInt(7) == 3, all.getLong(8), all.getLong(0)) } }
        return out
    }
    override fun changed(paths: List<String>) { if (paths.isEmpty()) return; val left = CountDownLatch(paths.size); MediaScannerConnection.scanFile(context, paths.toTypedArray(), null) { _, _ -> left.countDown() }; left.await(15, TimeUnit.SECONDS) }

    override fun look(photo: Photo, faces: Boolean): Looked? { val rank = android.os.Process.getThreadPriority(0); android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); return try { find(photo, faces) } finally { android.os.Process.setThreadPriority(rank) } }
    private fun find(photo: Photo, faces: Boolean): Looked? {
        val large = picture(photo.path, 640, true) ?: return null; val by = 640f / maxOf(large.width, large.height); val picture = if (by < 1) large.scale((large.width * by).toInt().coerceAtLeast(1), (large.height * by).toInt().coerceAtLeast(1)) else large; val w = picture.width; val h = picture.height
        val pixels = IntArray(w * h); picture.getPixels(pixels, 0, w, 0, 0, w, h); val things = (if (photo.shot) emptyList() else brain.things(picture)) + if (Look.dark(pixels) && !photo.shot) listOf("Night") else emptyList()
        val town = place(photo)?.let { towns.near(it.first, it.second) }.orEmpty()
        return Looked(Seen(town, Look.color(pixels), things, Look.hash(pixels, w, h), if (photo.video) Float.MAX_VALUE else Look.sharp(pixels, w, h)), if (faces) brain.faces(photo.path, picture) else emptyList())
    }
    private fun place(photo: Photo): Pair<Double, Double>? = try { if (photo.video) MediaMetadataRetriever().use { it.setDataSource(photo.path); it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let { text -> Regex("([+-][0-9.]+)([+-][0-9.]+)").find(text)?.destructured?.let { (a, b) -> a.toDouble() to b.toDouble() } } } else ExifInterface(photo.path).latLong?.let { it[0] to it[1] } } catch (_: IOException) { null } catch (_: RuntimeException) { null }

    fun facts(photo: Photo): Facts = try {
        if (photo.video) MediaMetadataRetriever().use { it.setDataSource(photo.path); val fps = it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull(); Facts(photo.width, photo.height, "", if (fps != null && fps > 0) "${fps.toInt()} pictures a second" else "", place(photo)) }
        else ExifInterface(photo.path).run { val time = getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0); val iso = getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY); val f = getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0); val maker = getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty(); val model = getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
            Facts(photo.width, photo.height, listOf(if (model.startsWith(maker, true)) model else "$maker $model".trim(), if (f > 0) "f/${"%.1f".format(java.util.Locale.ROOT, f)}" else "").filter { it.isNotEmpty() }.joinToString(", "), listOf(if (time <= 0) "" else if (time < .4) "1/${Math.round(1 / time)} s" else "${"%.1f".format(java.util.Locale.ROOT, time).removeSuffix(".0")} s", if (iso != null) "ISO $iso" else "").filter { it.isNotEmpty() }.joinToString(", "), place(photo)) }
    } catch (_: IOException) { Facts(photo.width, photo.height) } catch (_: RuntimeException) { Facts(photo.width, photo.height) }

    /** Decodes a photo, or one picture of a video, with its longer side near [size]. 0 is as large as it is. */
    fun picture(path: String, size: Int, soft: Boolean = false): Bitmap? = try {
        if (GalleryModel.ending(path) in GalleryModel.FILMS) ThumbnailUtils.createVideoThumbnail(File(path), Size(size.coerceIn(96, 1920), size.coerceIn(96, 1920)), null)?.let { if (it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it } else decode(ImageDecoder.createSource(File(path)), size, soft)
    } catch (_: IOException) { null } catch (_: RuntimeException) { null } catch (_: OutOfMemoryError) { null }
    @Throws(IOException::class) fun decode(from: ImageDecoder.Source, size: Int, soft: Boolean): Bitmap = ImageDecoder.decodeBitmap(from) { decoder, info, _ -> val long = maxOf(info.size.width, info.size.height); if (size in 1 until long) { val by = long / size; if (by > 1) decoder.setTargetSampleSize(by) }; if (soft || size in 1..700) decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
    /** From the list that Android keeps of small pictures. */
    fun small(photo: Photo, size: Int): Bitmap? = try { context.contentResolver.loadThumbnail(ContentUris.withAppendedId(if (photo.video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, photo.id), Size(size, size), null) } catch (_: IOException) { picture(photo.path, size) } catch (_: RuntimeException) { picture(photo.path, size) }

    private fun kind(path: String) = when (GalleryModel.ending(path)) { "png" -> Bitmap.CompressFormat.PNG; "webp" -> @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP; else -> Bitmap.CompressFormat.JPEG }
    fun save(picture: Bitmap, to: String, quality: Int = 95) { File(to).outputStream().buffered(1 shl 16).use { if (!picture.compress(kind(to), quality, it)) throw IOException("the picture cannot be written") } }
    /** Copies what is written in the photo, but not its size and how it was turned. */
    private fun facts(from: String, to: String) { val old = try { ExifInterface(from) } catch (_: IOException) { return }; try { val new = ExifInterface(to); for (tag in TAGS) old.getAttribute(tag)?.let { new.setAttribute(tag, it) }; new.setAttribute(ExifInterface.TAG_ORIENTATION, "1"); new.saveAttributes() } catch (_: IOException) { } }
    override fun write(from: String, to: String, recipe: Recipe) = try { val whole = decode(ImageDecoder.createSource(File(from)), 0, true); val made = Edit.make(whole, recipe); whole.recycle(); save(made, to); made.recycle(); facts(from, to) } catch (_: OutOfMemoryError) { throw IOException("This photo is too large for the memory of the phone.") }

    override fun place(path: String) { if (GalleryModel.ending(path) in GalleryModel.FILMS) { val new = "$path.new"; bare(path, new); if (!File(new).renameTo(File(path))) throw IOException() } else clean(path, true, false) }
    override fun date(path: String, at: Long) { if (GalleryModel.ending(path) in GalleryModel.FILMS) throw IOException(); val text = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss").format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())); ExifInterface(path).run { for (tag in listOf(ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED, ExifInterface.TAG_DATETIME)) setAttribute(tag, text); for (tag in listOf(ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED)) setAttribute(tag, null); saveAttributes() } }
    private fun clean(path: String, place: Boolean, about: Boolean) { ExifInterface(path).run { if (place) { for (tag in PLACES) setAttribute(tag, null) }; if (about) for (tag in TAGS) if (tag !in PLACES) setAttribute(tag, null); if (place || about) setAttribute(ExifInterface.TAG_XMP, null); saveAttributes() } }

    /** Makes the copy that is sent. The photo on the phone stays as it is. */
    @Throws(IOException::class) fun copy(photo: Photo, folder: File, place: Boolean, about: Boolean, faces: Boolean, limit: Int): File {
        folder.mkdirs(); var to = File(folder, photo.name); var n = 2; while (to.exists()) to = File(folder, "${photo.name.substringBeforeLast('.')} ${n++}.${photo.ending}")
        if (photo.video) { if (place && about) File(photo.path).copyTo(to) else bare(photo.path, to.path); return to }
        if (photo.ending in setOf("gif", "svg") || !faces && limit == 0 && place && about) { File(photo.path).copyTo(to); return to }
        if (!faces && limit == 0 && photo.ending in setOf("jpg", "jpeg", "png", "webp")) { File(photo.path).copyTo(to); try { clean(to.path, !place, !about); return to } catch (_: IOException) { to.delete() } }
        // Everything else is painted again. A new picture has nothing written in it.
        if (photo.ending !in setOf("jpg", "jpeg", "png", "webp")) to = File(folder, photo.name.substringBeforeLast('.') + ".jpg")
        try { var made = decode(ImageDecoder.createSource(File(photo.path)), limit, true); val long = maxOf(made.width, made.height); if (limit in 1 until long) made = made.scale(made.width * limit / long, made.height * limit / long); if (faces) made = Edit.hide(made, facesOn(made)); save(made, to.path, if (limit == 0) 95 else 84); if (place || about) { facts(photo.path, to.path); clean(to.path, !place, !about) } } catch (_: OutOfMemoryError) { throw IOException() }
        return to
    }
    /** How the copy with the faces blurred will look. */ fun hidden(photo: Photo): Bitmap? = picture(photo.path, 1280, true)?.let { Edit.hide(it, facesOn(it)) }
    private fun facesOn(picture: Bitmap): List<Box> { val by = 1280f / maxOf(picture.width, picture.height); val small = if (by < 1) picture.scale((picture.width * by).toInt(), (picture.height * by).toInt()) else picture
        // Once the whole photo, and once each quarter, for small faces far away.
        val out = brain.boxes(small).toMutableList(); if (maxOf(picture.width, picture.height) > 900) for (x in listOf(0f, .4f)) for (y in listOf(0f, .4f)) { val part = Bitmap.createBitmap(small, (small.width * x).toInt(), (small.height * y).toInt(), (small.width * .6f).toInt(), (small.height * .6f).toInt()); out += brain.boxes(part).map { Box(x + it.left * .6f, y + it.top * .6f, x + it.right * .6f, y + it.bottom * .6f) } }; return out }

    /** Copies picture and sound of a video into a new file, without what else was written in it. */
    @Suppress("WrongConstant") private fun bare(from: String, to: String) {
        val all = MediaExtractor(); try { all.setDataSource(from); val out = MediaMuxer(to, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); try {
            val turn = MediaMetadataRetriever().use { it.setDataSource(from); it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0 }; out.setOrientationHint(turn); val tracks = HashMap<Int, Int>(); var most = 1 shl 20
            for (i in 0 until all.trackCount) { val format = all.getTrackFormat(i); val mime = format.getString(android.media.MediaFormat.KEY_MIME).orEmpty(); if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue; tracks[i] = out.addTrack(format); all.selectTrack(i); if (format.containsKey(android.media.MediaFormat.KEY_MAX_INPUT_SIZE)) most = maxOf(most, format.getInteger(android.media.MediaFormat.KEY_MAX_INPUT_SIZE)) }
            out.start(); val part = ByteBuffer.allocateDirect(most); val info = MediaCodec.BufferInfo(); while (true) { val size = all.readSampleData(part, 0); if (size < 0) break; info.set(0, size, all.sampleTime, if (all.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0); out.writeSampleData(tracks.getValue(all.sampleTrackIndex), part, info); all.advance() }; out.stop()
        } finally { out.release() } } catch (e: RuntimeException) { File(to).delete(); throw IOException(e) } finally { all.release() }
    }

    private companion object {
        val PLACES = listOf(ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP, ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_AREA_INFORMATION, ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_SPEED_REF, ExifInterface.TAG_GPS_TRACK, ExifInterface.TAG_GPS_TRACK_REF, ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF, ExifInterface.TAG_GPS_DEST_LATITUDE, ExifInterface.TAG_GPS_DEST_LATITUDE_REF, ExifInterface.TAG_GPS_DEST_LONGITUDE, ExifInterface.TAG_GPS_DEST_LONGITUDE_REF, ExifInterface.TAG_GPS_DEST_BEARING, ExifInterface.TAG_GPS_DEST_BEARING_REF, ExifInterface.TAG_GPS_DEST_DISTANCE, ExifInterface.TAG_GPS_DEST_DISTANCE_REF, ExifInterface.TAG_GPS_MAP_DATUM, ExifInterface.TAG_GPS_SATELLITES, ExifInterface.TAG_GPS_STATUS, ExifInterface.TAG_GPS_MEASURE_MODE, ExifInterface.TAG_GPS_DOP, ExifInterface.TAG_GPS_DIFFERENTIAL, ExifInterface.TAG_GPS_H_POSITIONING_ERROR, ExifInterface.TAG_GPS_VERSION_ID)
        val TAGS = listOf(ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED, ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED, ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED, ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_SOFTWARE, ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT, ExifInterface.TAG_CAMERA_OWNER_NAME, ExifInterface.TAG_BODY_SERIAL_NUMBER, ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL, ExifInterface.TAG_LENS_SERIAL_NUMBER, ExifInterface.TAG_LENS_SPECIFICATION, ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_IMAGE_UNIQUE_ID, ExifInterface.TAG_USER_COMMENT, ExifInterface.TAG_MAKER_NOTE, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_EXPOSURE_PROGRAM, ExifInterface.TAG_EXPOSURE_BIAS_VALUE, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_APERTURE_VALUE, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_SHUTTER_SPEED_VALUE, ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_FLASH, ExifInterface.TAG_METERING_MODE, ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_LIGHT_SOURCE) + PLACES
    }
}
