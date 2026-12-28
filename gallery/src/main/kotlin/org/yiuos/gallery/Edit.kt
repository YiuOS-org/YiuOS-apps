package org.yiuos.gallery

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import kotlin.math.pow
import kotlin.math.roundToInt

/** Something drawn on a photo. Places and sizes are parts of the photo as it was, sizes of its longer side. */
sealed interface Mark {
    data class Line(val points: List<Pair<Float, Float>>, val color: Int, val wide: Float) : Mark
    data class Blur(val points: List<Pair<Float, Float>>, val wide: Float) : Mark
    data class Words(val text: String, val x: Float, val y: Float, val color: Int, val size: Float) : Mark
}

/** Everything that is done to a photo: first [turns] to the right and [mirror], then [crop], then the light, then the marks. The photo itself is not touched until it is saved. */
data class Recipe(val light: Map<String, Int> = emptyMap(), val look: String = "None", val turns: Int = 0, val mirror: Boolean = false, val crop: Box = Box(0f, 0f, 1f, 1f), val marks: List<Mark> = emptyList()) {
    /** Where a spot of the photo is in the picture that comes out. */
    fun to(x: Float, y: Float): Pair<Float, Float> { var (a, b) = when (turns and 3) { 1 -> 1 - y to x; 2 -> 1 - x to 1 - y; 3 -> y to 1 - x; else -> x to y }; if (mirror) a = 1 - a; return (a - crop.left) / crop.wide to (b - crop.top) / crop.high }
    fun back(x: Float, y: Float): Pair<Float, Float> { var a = crop.left + x * crop.wide; val b = crop.top + y * crop.high; if (mirror) a = 1 - a; return when (turns and 3) { 1 -> b to 1 - a; 2 -> 1 - a to 1 - b; 3 -> 1 - b to a; else -> a to b } }
    val sideways get() = turns and 1 == 1
}

object Edit {
    val LIGHTS = listOf("Brightness", "Contrast", "Shadows", "Warmth", "Colour", "Sharpness"); val LOOKS = listOf("None", "Warm", "Cool", "Film", "Vivid", "Black")

    /** The largest part with this [shape] (width by height) in the middle of a photo that has the shape [photo]. */
    fun fit(photo: Float, shape: Float): Box = if (shape >= photo) { val h = photo / shape; Box(0f, (1 - h) / 2, 1f, (1 + h) / 2) } else { val w = shape / photo; Box((1 - w) / 2, 0f, (1 + w) / 2, 1f) }

    private class Tone(val r: IntArray, val g: IntArray, val b: IntArray, val color: Float)
    private fun tone(recipe: Recipe): Tone {
        fun v(name: String) = (recipe.light[name] ?: 0).toFloat()
        var bright = v("Brightness"); var contrast = v("Contrast"); var warm = v("Warmth"); var color = v("Colour").let { if (it < 0) 1 + it / 50 else 1 + it / 60 }; var lift = 0f
        when (recipe.look) { "Warm" -> { warm += 28; color *= 1.18f }; "Cool" -> { warm -= 22; color *= .9f; bright += 5 }; "Film" -> { warm += 9; color *= .82f; contrast -= 8; lift = .06f }; "Vivid" -> { color *= 1.55f; contrast += 8 }; "Black" -> { color = 0f; contrast += 12 } }
        val shadows = v("Shadows") / 50
        fun curve(gain: Float) = IntArray(256) { i -> var x = i / 255f; x = x.pow(if (bright >= 0) 1 / (1 + bright / 80) else 1 - bright / 60); x += shadows * .6f * x * (1 - x).pow(3); x = (x - .5f) * (if (contrast >= 0) 1 + contrast / 70 else 1 + contrast / 90) + .5f; x = lift + x.coerceIn(0f, 1f) * (1 - lift); (x * gain * 255).roundToInt().coerceIn(0, 255) }
        return Tone(curve(1 + warm / 250), curve(1f), curve(1 - warm / 250), color)
    }

    /** Changes the pixels where they are. */
    fun light(pixels: IntArray, w: Int, h: Int, recipe: Recipe): IntArray {
        val sharp = (recipe.light["Sharpness"] ?: 0) / 50f; val plain = recipe.look == "None" && recipe.light.all { it.value == 0 || it.key == "Sharpness" }; if (plain && sharp == 0f) return pixels
        if (sharp != 0f && w > 2 && h > 2) {
            // Each pixel against the ones around it. Only two old lines have to be remembered.
            var above = pixels.copyOfRange(0, w); val here = IntArray(w)
            for (y in 1 until h - 1) { System.arraycopy(pixels, y * w, here, 0, w); val below = (y + 1) * w
                for (x in 1 until w - 1) { val c = here[x]; var out = c and (255 shl 24); var shift = 16; while (shift >= 0) { val own = c shr shift and 255; val around = ((above[x] shr shift and 255) + (here[x - 1] shr shift and 255) + (here[x + 1] shr shift and 255) + (pixels[below + x] shr shift and 255)) / 4f; out = out or ((own + (own - around) * sharp * if (sharp > 0) 1.1f else .9f).roundToInt().coerceIn(0, 255) shl shift); shift -= 8 }; pixels[y * w + x] = out }
                System.arraycopy(here, 0, above, 0, w) }
        }
        if (plain) return pixels
        val tone = tone(recipe); val r = tone.r; val g = tone.g; val b = tone.b; val color = (tone.color * 256).roundToInt()
        for (i in pixels.indices) { val c = pixels[i]; var x = r[c shr 16 and 255]; var y = g[c shr 8 and 255]; var z = b[c and 255]
            if (color != 256) { val gray = (x * 77 + y * 151 + z * 28) shr 8; x = (gray + ((x - gray) * color shr 8)).coerceIn(0, 255); y = (gray + ((y - gray) * color shr 8)).coerceIn(0, 255); z = (gray + ((z - gray) * color shr 8)).coerceIn(0, 255) }
            pixels[i] = c and (255 shl 24) or (x shl 16) or (y shl 8) or z }
        return pixels
    }

    /** What would help this photo. */
    fun auto(pixels: IntArray): Map<String, Int> {
        val counts = IntArray(256); for (c in pixels) counts[((c shr 16 and 255) * 77 + (c shr 8 and 255) * 151 + (c and 255) * 28) shr 8]++
        fun at(part: Float): Float { var left = (pixels.size * part).toInt(); for (i in 0..255) { left -= counts[i]; if (left <= 0) return i / 255f }; return 1f }
        val low = at(.02f); val high = at(.98f); val middle = at(.5f); val range = (high - low).coerceAtLeast(.2f)
        return mapOf("Brightness" to ((.47f - middle) * 60).roundToInt().coerceIn(-12, 22), "Contrast" to ((.92f / range - 1) * 45).roundToInt().coerceIn(0, 24), "Shadows" to if (low < .06f && middle < .4f) 14 else 4, "Warmth" to 0, "Colour" to 10, "Sharpness" to 8)
    }

    /** Makes the finished picture. [limit] is for its longer side, 0 is as large as it is. */
    fun make(source: Bitmap, recipe: Recipe, limit: Int = 0): Bitmap {
        val tw = if (recipe.sideways) source.height else source.width; val th = if (recipe.sideways) source.width else source.height; val cw = tw * recipe.crop.wide; val ch = th * recipe.crop.high; val scale = if (limit > 0) minOf(1f, limit / maxOf(cw, ch)) else 1f
        val out = createBitmap((cw * scale).roundToInt().coerceAtLeast(1), (ch * scale).roundToInt().coerceAtLeast(1)); val canvas = Canvas(out)
        val way = Matrix(); way.postTranslate(-source.width / 2f, -source.height / 2f); way.postRotate(90f * (recipe.turns and 3)); if (recipe.mirror) way.postScale(-1f, 1f); way.postTranslate(tw / 2f - tw * recipe.crop.left, th / 2f - th * recipe.crop.top); way.postScale(out.width / cw, out.height / ch)
        canvas.drawBitmap(source, way, Paint(if (scale < 1f) Paint.FILTER_BITMAP_FLAG else 0)); val w = out.width; val rows = 192
        if (recipe.look != "None" || recipe.light.any { it.value != 0 }) { val part = IntArray(w * (rows + 2)); var last: IntArray? = null; var y = 0
            // In strips, so that a large photo does not need the memory twice. The line before a strip is kept as it was.
            while (y < out.height) { val from = if (y > 0) y - 1 else 0; val to = minOf(out.height, y + rows + 1); out.getPixels(part, 0, w, 0, from, w, to - from); last?.let { System.arraycopy(it, 0, part, 0, w) }; val end = minOf(out.height, y + rows); if (end < out.height) last = part.copyOfRange((end - 1 - from) * w, (end - from) * w); light(part, w, to - from, recipe); out.setPixels(part, (y - from) * w, w, 0, y, w, end - y); y = end } }
        val long = maxOf(source.width, source.height) * scale; for (mark in recipe.marks.sortedBy { it !is Mark.Blur }) draw(canvas, out, recipe, mark, long)
        return out
    }

    private fun path(points: List<Pair<Float, Float>>, recipe: Recipe, w: Int, h: Int) = Path().apply { points.forEachIndexed { i, (x, y) -> val (a, b) = recipe.to(x, y); if (i == 0) { moveTo(a * w, b * h); lineTo(a * w + .1f, b * h) } else lineTo(a * w, b * h) } }
    private fun line(wide: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = wide }
    private fun draw(canvas: Canvas, out: Bitmap, recipe: Recipe, mark: Mark, long: Float) {
        when (mark) {
            is Mark.Line -> canvas.drawPath(path(mark.points, recipe, out.width, out.height), line(mark.wide * long).apply { color = mark.color })
            is Mark.Blur -> canvas.drawPath(path(mark.points, recipe, out.width, out.height), line(mark.wide * long).apply { shader = soft(out, mark.wide) })
            is Mark.Words -> { val (x, y) = recipe.to(mark.x, mark.y); val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mark.color; textSize = mark.size * long; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER; setShadowLayer(textSize * .08f, 0f, textSize * .03f, 0x80000000.toInt()) }; mark.text.lines().let { lines -> lines.forEachIndexed { i, text -> canvas.drawText(text, x * out.width, y * out.height + paint.textSize * (.35f + (i - (lines.size - 1) / 2f) * 1.15f), paint) } } }
        }
    }
    private fun few(picture: Bitmap, most: Int): Bitmap { var small = picture; while (maxOf(small.width, small.height) > most) small = small.scale(((small.width + 1) / 2).coerceAtMost(maxOf(most, small.width / 2)), ((small.height + 1) / 2).coerceAtMost(maxOf(most, small.height / 2))); return small }
    private fun spots(small: Bitmap, x: Float, y: Float, w: Float, h: Float): Shader = BitmapShader(small, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(w / small.width, h / small.height); postTranslate(x, y) }) }
    /** So few and large spots that nobody can make out a face or a number again. A finger covers two or three of them. */
    private fun soft(picture: Bitmap, wide: Float): Shader = spots(few(picture, (2.5f / wide).toInt().coerceIn(5, 56)), 0f, 0f, picture.width.toFloat(), picture.height.toFloat())
    /** Hides these parts of a picture. Each has at most four spots each way, whatever its size, so nothing of a face is left. */
    fun hide(picture: Bitmap, boxes: List<Box>): Bitmap { val out = if (picture.isMutable) picture else picture.copy(Bitmap.Config.ARGB_8888, true); val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); val canvas = Canvas(out)
        for (box in boxes) { val x = ((box.left - box.wide * .15f) * out.width).toInt().coerceIn(0, out.width - 1); val y = ((box.top - box.high * .15f) * out.height).toInt().coerceIn(0, out.height - 1); val r = ((box.right + box.wide * .15f) * out.width).toInt().coerceIn(x + 1, out.width); val b = ((box.bottom + box.high * .15f) * out.height).toInt().coerceIn(y + 1, out.height)
            val part = Bitmap.createBitmap(out, x, y, r - x, b - y).let { if (it === out) it.copy(Bitmap.Config.ARGB_8888, false) else it }; paint.shader = spots(few(part, 4), x.toFloat(), y.toFloat(), (r - x).toFloat(), (b - y).toFloat()); canvas.drawOval(x.toFloat(), y.toFloat(), r.toFloat(), b.toFloat(), paint) }; return out }
}

/** Several photos in one. */
object Together {
    private val rows = mapOf(1 to listOf(1), 2 to listOf(2), 3 to listOf(1, 2), 4 to listOf(2, 2), 5 to listOf(2, 3), 6 to listOf(3, 3), 7 to listOf(2, 2, 3), 8 to listOf(2, 3, 3), 9 to listOf(3, 3, 3))
    fun boxes(count: Int): List<Box> { val all = rows[count.coerceIn(1, 9)]!!; return all.flatMapIndexed { y, wide -> List(wide) { x -> Box(x / wide.toFloat(), y / all.size.toFloat(), (x + 1) / wide.toFloat(), (y + 1) / all.size.toFloat()) } } }
    fun make(photos: List<Bitmap>, size: Int, line: Float = .008f): Bitmap {
        val out = createBitmap(size, if (photos.size == 2) size * 2 / 3 else size); val canvas = Canvas(out); canvas.drawColor(-1); val gap = size * line; val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        for ((photo, box) in photos.zip(boxes(photos.size))) { val left = box.left * (out.width - gap) + gap; val top = box.top * (out.height - gap) + gap; val w = box.wide * (out.width - gap) - gap; val h = box.high * (out.height - gap) - gap; val scale = maxOf(w / photo.width, h / photo.height); val pw = w / scale; val ph = h / scale
            canvas.drawBitmap(photo, Rect(((photo.width - pw) / 2).toInt(), ((photo.height - ph) / 2).toInt(), ((photo.width + pw) / 2).toInt(), ((photo.height + ph) / 2).toInt()), android.graphics.RectF(left, top, left + w, top + h), paint) }
        return out
    }
}
