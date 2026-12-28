package org.yiuos.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** How one photo was taken. */
class Take(val way: Way, val options: Options, val look: Look, val front: Boolean, val at: Long, val place: Pair<Double, Double>?, val screen: Float, val phone: String)

/** Makes the photo out of what the camera gave. */
class Develop(private val person: (Bitmap) -> FloatArray) {
    /** [parts] are one file, or several of the same thing. When nothing has to change, the file stays as the camera wrote it. */
    fun make(parts: List<File>, take: Take, to: File): Pair<File, String?> {
        val first = parts[0]; var say: String? = null; val mirror = take.front && take.options.mirror; val cut = take.options.shape == Shape.Square || take.options.shape == Shape.Full; val night = take.way == Way.Night; val portrait = take.way == Way.Portrait
        val uneven = take.options.hdr && take.way == Way.Photo && Light.needs(read(first, 200))
        var file = first
        if (night || portrait || mirror || cut || uneven || !take.look.plain || take.options.stamp) try {
            var photo = if (night) Merge.join(parts.map { read(it, 3400) }, lift = true) else read(first, if (portrait) 4100 else Int.MAX_VALUE)
            if (portrait) { val mask = person(photo); if (Person.there(mask)) photo = Person.soften(photo, mask, Person.SIZE) else say = "Nobody was found, so the background stays sharp" }
            if (cut) photo = cut(photo, if (take.options.shape == Shape.Square) 1f else take.screen)
            if (mirror) photo = Bitmap.createBitmap(photo, 0, 0, photo.width, photo.height, Matrix().apply { setScale(-1f, 1f) }, false)
            if (uneven) photo = Light.even(photo)
            photo = Looks.paint(photo, take.look); if (take.options.stamp) photo = stamp(photo, take)
            write(photo, to); copy(first, to); file = to
        } catch (_: OutOfMemoryError) { say = "The phone had too little memory for that, so the photo is as the camera took it"; file = first }
        tag(file, take, plain = file === first); return file to say
    }
    fun tag(file: File, take: Take, plain: Boolean = false) {
        if (plain && take.place == null) return
        try { val exif = ExifInterface(file); if (!plain) { val time = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ROOT).format(Date(take.at)); for (name in listOf(ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL)) if (exif.getAttribute(name) == null) exif.setAttribute(name, time); exif.setAttribute(ExifInterface.TAG_ORIENTATION, "1") }
            take.place?.let { exif.setLatLong(it.first, it.second) }; exif.saveAttributes() } catch (_: IOException) { } // The photo itself is fine.
    }
    companion object {
        /** Upright, and not longer than [long]. */
        fun read(file: File, long: Int): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ -> decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; decoder.isMutableRequired = true; val by = long.toFloat() / maxOf(info.size.width, info.size.height); if (by < 1) decoder.setTargetSize((info.size.width * by).toInt().coerceAtLeast(1), (info.size.height * by).toInt().coerceAtLeast(1)) }
        fun write(photo: Bitmap, to: File) = to.outputStream().buffered(1 shl 16).use { if (!photo.compress(Bitmap.CompressFormat.JPEG, 94, it)) throw IOException("The photo cannot be written.") }
        private val KEPT = listOf(ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_EXPOSURE_BIAS_VALUE)
        private fun copy(from: File, to: File) = try { val a = ExifInterface(from); val b = ExifInterface(to); for (name in KEPT) a.getAttribute(name)?.let { b.setAttribute(name, it) }; b.saveAttributes() } catch (_: IOException) { }
        /** The middle. [ratio] is for a phone held upright, and is turned for a wide photo. */
        fun cut(photo: Bitmap, ratio: Float): Bitmap { val wide = photo.width > photo.height; val r = if (wide) 1 / ratio else ratio; val w = minOf(photo.width, Math.round(photo.height * r)); val h = minOf(photo.height, Math.round(photo.width / r)); return if (w == photo.width && h == photo.height) photo else Bitmap.createBitmap(photo, (photo.width - w) / 2, (photo.height - h) / 2, w, h) }
        private fun stamp(photo: Bitmap, take: Take): Bitmap { val out = if (photo.isMutable) photo else photo.copy(Bitmap.Config.ARGB_8888, true); val short = minOf(out.width, out.height).toFloat(); val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = short * .034f; typeface = Typeface.create(Typeface.DEFAULT, 600, false); setShadowLayer(short * .012f, 0f, 0f, 0xB0000000.toInt()) }
            val canvas = Canvas(out); val x = short * .045f; val y = out.height - short * .05f; canvas.drawText(SimpleDateFormat("d MMMM yyyy, HH:mm", Locale.UK).format(Date(take.at)), x, y, paint); paint.textSize = short * .042f; canvas.drawText(take.phone, x, y - short * .052f, paint); return out }
    }
}

/** Dark parts next to very light ones: the dark parts get lighter, and the light ones stay. */
object Light {
    fun needs(small: Bitmap): Boolean { val g = Grey.of(small); val dark = g.at.count { it < 46 } / g.at.size.toFloat(); val bright = g.at.count { it > 236 } / g.at.size.toFloat(); return dark > .28f && bright > .05f }
    fun even(photo: Bitmap): Bitmap {
        val w = photo.width; val h = photo.height; val n = 48; val small = photo.scale(n, n); val g = Grey.of(small); val soft = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val px = IntArray(n * n)
        for (y in 0 until n) for (x in 0 until n) { var sum = 0; var c = 0; for (j in -3..3) for (i in -3..3) if (x + i in 0 until n && y + j in 0 until n) { sum += g.at[(y + j) * n + x + i]; c++ }; px[y * n + x] = sum / c }; soft.recycle()
        val gain = FloatArray(n * n) { val l = px[it] / 255f; 1 + 1.5f * (1 - l) * (1 - l) * (1 - l) }; val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val strip = 32
        rows((h + strip - 1) / strip) { s -> val y0 = s * strip; val c = minOf(strip, h - y0); val line = IntArray(w * c); photo.getPixels(line, 0, w, 0, y0, w, c)
            for (j in 0 until c) { val v = ((y0 + j + .5f) / h * n - .5f).coerceIn(0f, n - 1.001f); val b = v.toInt(); val vf = v - b; for (i in 0 until w) { val u = ((i + .5f) / w * n - .5f).coerceIn(0f, n - 1.001f); val a = u.toInt(); val uf = u - a; val k = b * n + a; val f = (gain[k] * (1 - uf) + gain[k + 1] * uf) * (1 - vf) + (gain[k + n] * (1 - uf) + gain[k + n + 1] * uf) * vf
                // One number for all three colours, so that they stay the same colours.
                val p = line[j * w + i]; val l = light(p) / 255f; val t = f / (1 + l * (f - 1)); fun up(q: Int): Int { return (q * t + .5f).toInt().coerceAtMost(255) }; line[j * w + i] = (255 shl 24) or (up(p shr 16 and 255) shl 16) or (up(p shr 8 and 255) shl 8) or up(p and 255) } }
            synchronized(out) { out.setPixels(line, 0, w, 0, y0, w, c) } }
        return out
    }
}
