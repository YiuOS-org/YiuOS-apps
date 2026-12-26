package org.yiuos.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Makes an icon that matches YiuOS from an app's own icon. All of it happens on the phone.
 *
 * The sign and the colours stay, so that the app is still easy to know. What changes: every sign gets the same size
 * and a soft shadow, plain grounds get the light of the YiuOS icons, and old icons get a ground that fills the shape. */
object IconMaker {
    const val SIZE = 192
    /** Goes up when icons are made in a new way, so that the kept ones are made again. */
    const val STYLE = 1
    /** The part of the icon that a sign covers. */
    private const val SIGN = .6f

    fun make(icon: Drawable): Bitmap = if (icon is AdaptiveIconDrawable) adaptive(icon) else old(icon)

    private fun adaptive(icon: AdaptiveIconDrawable): Bitmap {
        // The outer part of these icons is only for movement.
        val edge = SIZE / 4
        fun layer(it: Drawable?) = blank { canvas -> it?.let { it.setBounds(-edge, -edge, SIZE + edge, SIZE + edge); it.draw(canvas) } }
        val ground = Look(layer(icon.background))
        val front = Look(layer(icon.foreground))
        return blank { canvas ->
            val plain = ground.plain()
            when {
                front.solid -> Unit // a picture that hides the ground
                plain != null -> canvas.light(plain)
                else -> { canvas.drawColor(Color.WHITE); canvas.drawBitmap(ground.picture, 0f, 0f, null) }
            }
            // A sign that touches the edge belongs to a drawing, so it stays where it is.
            if (front.solid || front.touchesEdge) canvas.drawBitmap(front.picture, 0f, 0f, null) else canvas.sign(front)
        }
    }

    private fun old(icon: Drawable): Bitmap {
        val look = Look(blank { icon.setBounds(0, 0, SIZE, SIZE); icon.draw(it) })
        if (look.box == null) return blank { it.light(Color.WHITE) }
        return blank { canvas ->
            if (look.isPlate()) {
                // The icon is a coloured plate, whose colours go on to the edge of the new shape.
                canvas.drawBitmap(look.spread(), 0f, 0f, null)
            } else {
                canvas.light(mix(look.main(), Color.WHITE, .86f))
                canvas.sign(look)
            }
        }
    }

    // Drawing

    private fun blank(job: (Canvas) -> Unit) = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also { job(Canvas(it)) }
    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private fun mix(a: Int, b: Int, part: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * part).toInt(), (Color.green(a) + (Color.green(b) - Color.green(a)) * part).toInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * part).toInt(),
    )

    /** The ground of the YiuOS icons: lighter at the top, deeper at the bottom. */
    private fun Canvas.light(color: Int) {
        val pale = Color.luminance(color) > .8f
        val top = mix(color, Color.WHITE, if (pale) .6f else .2f)
        val bottom = mix(color, if (pale) 0xFF9AA3BC.toInt() else Color.BLACK, if (pale) .16f else .14f)
        drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, SIZE.toFloat(), top, bottom, Shader.TileMode.CLAMP) })
    }

    private fun Canvas.place(picture: Bitmap, box: RectF, scale: Float, paint: Paint?) {
        val width = box.width() * scale / 2; val height = box.height() * scale / 2
        val middle = SIZE / 2f
        drawBitmap(picture, android.graphics.Rect(box.left.toInt(), box.top.toInt(), box.right.toInt(), box.bottom.toInt()), RectF(middle - width, middle - height, middle + width, middle + height), paint ?: paint())
    }

    private fun Canvas.sign(look: Look) {
        val box = look.box ?: return
        // Wide or high signs may be a little larger, so that all look equally heavy.
        val long = maxOf(box.width(), box.height()); val short = minOf(box.width(), box.height())
        val size = SIGN + (1 - short / long).coerceAtMost(.5f) * .16f
        val scale = (SIZE * size / long).coerceIn(.5f, 1.9f)
        val signed = blank { it.place(look.picture, box, scale, null) }
        val shadow = signed.extractAlpha()
        drawBitmap(shadow, 0f, SIZE * .02f, paint().apply { color = 0x3A000000; maskFilter = BlurMaskFilter(SIZE * .03f, BlurMaskFilter.Blur.NORMAL) })
        drawBitmap(signed, 0f, 0f, null)
    }

    /** What there is to know about one picture. */
    private class Look(val picture: Bitmap) {
        private val dots = IntArray(SIZE * SIZE).also { picture.getPixels(it, 0, SIZE, 0, 0, SIZE, SIZE) }
        private fun full(x: Int, y: Int) = dots[y * SIZE + x] ushr 24 > 100

        /** The part with something on it. */
        val box: RectF? = run {
            var left = SIZE; var top = SIZE; var right = -1; var bottom = -1
            for (y in 0 until SIZE) for (x in 0 until SIZE) if (dots[y * SIZE + x] ushr 24 > 24) { left = minOf(left, x); right = maxOf(right, x); top = minOf(top, y); bottom = maxOf(bottom, y) }
            if (right < 0) null else RectF(left.toFloat(), top.toFloat(), right + 1f, bottom + 1f)
        }
        val solid = dots.count { it ushr 24 > 240 } > dots.size * .97f
        val touchesEdge = box != null && (box.left < 3 || box.top < 3 || box.right > SIZE - 3 || box.bottom > SIZE - 3)

        /** The one colour of this picture, or null if there are more. */
        fun plain(): Int? {
            if (!solid) return null
            val first = dots[SIZE * 8 + 8]
            val same = dots.count { Math.abs(Color.red(it) - Color.red(first)) + Math.abs(Color.green(it) - Color.green(first)) + Math.abs(Color.blue(it) - Color.blue(first)) < 24 }
            return if (same > dots.size * .97f) first else null
        }

        /** A circle or a square with something on it, as old icons often are. */
        fun isPlate(): Boolean {
            val box = box ?: return false
            if (minOf(box.width(), box.height()) < maxOf(box.width(), box.height()) * .85f) return false
            var filled = 0
            for (y in box.top.toInt() until box.bottom.toInt()) for (x in box.left.toInt() until box.right.toInt()) if (full(x, y)) filled++
            return filled > box.width() * box.height() * .74f // a circle fills 78 % of its box
        }

        /** This plate as a full square. Its rim and shadow go, and the colours next to them take their place. */
        fun spread(): Bitmap {
            fun covered(x: Int, y: Int) = dots[y * SIZE + x] ushr 24 > 245
            var left = SIZE; var top = SIZE; var right = 0; var bottom = 0
            for (y in 0 until SIZE) for (x in 0 until SIZE) if (covered(x, y)) { left = minOf(left, x); right = maxOf(right, x); top = minOf(top, y); bottom = maxOf(bottom, y) }
            if (right <= left || bottom <= top) return picture
            val middleX = (left + right) / 2f; val middleY = (top + bottom) / 2f
            val step = maxOf(right - left, bottom - top) * .93f / SIZE
            val rim = SIZE * .045f
            val out = IntArray(SIZE * SIZE)
            for (y in 0 until SIZE) for (x in 0 until SIZE) {
                val dx = (x + .5f - SIZE / 2f) * step; val dy = (y + .5f - SIZE / 2f) * step
                val far = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(.01f)
                fun at(way: Float): Int {
                    val part = way.coerceAtLeast(0f) / far
                    return (middleY + dy * part).toInt().coerceIn(0, SIZE - 1) * SIZE + (middleX + dx * part).toInt().coerceIn(0, SIZE - 1)
                }
                // Clean here means that the plate still goes on a little further out.
                var way = far
                while (way > 0 && (dots[at(way)] ushr 24 <= 245 || dots[at(way + rim)] ushr 24 <= 245)) way -= 1f
                out[y * SIZE + x] = dots[at(way)] or (0xFF shl 24)
            }
            return Bitmap.createBitmap(out, SIZE, SIZE, Bitmap.Config.ARGB_8888)
        }

        /** The strongest colour. */
        fun main(): Int {
            var red = 0f; var green = 0f; var blue = 0f; var all = 0f
            val hsv = FloatArray(3)
            for (dot in dots) {
                if (dot ushr 24 < 128) continue
                Color.colorToHSV(dot, hsv)
                val weight = hsv[1] * hsv[2] + .02f
                red += Color.red(dot) * weight; green += Color.green(dot) * weight; blue += Color.blue(dot) * weight; all += weight
            }
            return if (all == 0f) Color.GRAY else Color.rgb((red / all).toInt(), (green / all).toInt(), (blue / all).toInt())
        }
    }
}

/** Keeps the icons that were made, so that each is made only once. The icon of a removed app stays for 20 days,
 * in case the app comes back. */
class IconShelf(private val folder: File, private val now: () -> Long = System::currentTimeMillis) {
    private val list = File(folder, "list.json")
    /** For every app: the version its icon was made for, and since when the app is gone (0: it is here). */
    private val known: JSONObject by lazy {
        folder.mkdirs()
        val saved = try { JSONObject(list.readText()) } catch (_: IOException) { null } catch (_: JSONException) { null }
        saved?.takeIf { it.optInt("style") == IconMaker.STYLE }?.optJSONObject("icons") ?: JSONObject().also { folder.listFiles()?.forEach(File::delete) }
    }

    private fun file(id: String) = File(folder, MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).take(16).joinToString("") { "%02x".format(it) } + ".png")

    @Synchronized fun get(id: String, version: Long): Bitmap? {
        if (known.optJSONObject(id)?.optLong("version", -1) != version) return null
        return BitmapFactory.decodeFile(file(id).path)
    }

    @Synchronized fun put(id: String, version: Long, icon: Bitmap) {
        known // makes the folder
        try {
            file(id).outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
            known.put(id, JSONObject().put("version", version).put("gone", 0L))
            save()
        } catch (_: IOException) { } // no room: it is made again next time
    }

    /** Notes which apps are gone, and deletes the icons of those that did not come back. */
    @Synchronized fun tidy(here: Set<String>) {
        var changed = false
        for (id in known.keys().asSequence().toList()) {
            val entry = known.getJSONObject(id)
            val gone = entry.optLong("gone")
            when {
                id in here -> if (gone != 0L) { entry.put("gone", 0L); changed = true }
                // A time that is still to come means that the clock was wrong.
                gone == 0L || gone > now() -> { entry.put("gone", now()); changed = true }
                now() - gone > KEEP -> { file(id).delete(); known.remove(id); changed = true }
            }
        }
        if (changed) save()
    }

    private fun save() {
        val next = File(folder, "list.new")
        try { next.writeText(JSONObject().put("style", IconMaker.STYLE).put("icons", known).toString()); next.renameTo(list) } catch (_: IOException) { }
    }

    private companion object { const val KEEP = 20 * 24 * 3_600_000L }
}
