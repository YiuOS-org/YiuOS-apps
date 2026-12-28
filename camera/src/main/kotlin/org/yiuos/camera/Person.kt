package org.yiuos.camera

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.res.AssetManager
import android.graphics.Bitmap
import androidx.core.graphics.scale
import java.nio.FloatBuffer

/** Finds the person in a photo and makes everything else soft. */
class Person(private val assets: AssetManager) {
    /** How much each of the [SIZE] by [SIZE] points belongs to a person. */
    fun find(photo: Bitmap): FloatArray {
        val small = photo.scale(SIZE, SIZE); val all = IntArray(SIZE * SIZE); small.getPixels(all, 0, SIZE, 0, 0, SIZE, SIZE); val into = FloatArray(all.size * 3)
        for (i in all.indices) { val p = all[i]; into[i] = (p shr 16 and 255) / 255f; into[all.size + i] = (p shr 8 and 255) / 255f; into[all.size * 2 + i] = (p and 255) / 255f }
        val env = OrtEnvironment.getEnvironment(); return OrtSession.SessionOptions().use { options -> env.createSession(assets.open("person.onnx").use { it.readBytes() }, options).use { session ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(into), longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong())).use { tensor -> session.run(mapOf(session.inputNames.first() to tensor)).use { out -> (out[0] as OnnxTensor).floatBuffer.let { FloatArray(it.remaining()).also(it::get) } } } } }
    }
    companion object {
        const val SIZE = 256
        fun there(mask: FloatArray) = mask.count { it > .6f } > mask.size / 60
        private fun sure(v: Float): Float { val t = ((v - .35f) / .4f).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

        /** [mask] has [n] by [n] points. */
        fun soften(photo: Bitmap, mask: FloatArray, n: Int): Bitmap {
            val w = photo.width; val h = photo.height; val by = minOf(1f, 480f / maxOf(w, h)); val sw = (w * by).toInt().coerceAtLeast(8); val sh = (h * by).toInt().coerceAtLeast(8); val small = photo.scale(sw, sh); val p = IntArray(sw * sh); small.getPixels(p, 0, sw, 0, 0, sw, sh)
            fun mask(x: Float, y: Float): Float { val u = (x * n - .5f).coerceIn(0f, n - 1.001f); val v = (y * n - .5f).coerceIn(0f, n - 1.001f); val i = u.toInt(); val j = v.toInt(); val a = u - i; val b = v - j; val k = j * n + i; return sure((mask[k] * (1 - a) + mask[k + 1] * a) * (1 - b) + (mask[k + n] * (1 - a) + mask[k + n + 1] * a) * b) }
            // The person is left out before it gets soft, or there would be a glow around them.
            val part = Array(4) { FloatArray(sw * sh) }; for (i in p.indices) { val out = 1 - mask((i % sw + .5f) / sw, (i / sw + .5f) / sh) + .0004f; part[0][i] = (p[i] shr 16 and 255) * out; part[1][i] = (p[i] shr 8 and 255) * out; part[2][i] = (p[i] and 255) * out; part[3][i] = out }
            val far = (maxOf(sw, sh) * .013f).toInt().coerceAtLeast(2); for (one in part) repeat(3) { blur(one, sw, sh, far) }; for (i in p.indices) for (c in 0..2) part[c][i] /= part[3][i]
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val strip = 32
            rows((h + strip - 1) / strip) { s -> val y0 = s * strip; val c = minOf(strip, h - y0); val line = IntArray(w * c); photo.getPixels(line, 0, w, 0, y0, w, c)
                for (j in 0 until c) { val v = (y0 + j + .5f) / h; val ty = (v * sh - .5f).coerceIn(0f, sh - 1.001f); val yi = ty.toInt(); val yf = ty - yi
                    for (i in 0 until w) { val u = (i + .5f) / w; val m = mask(u, v); if (m >= .999f) continue; val tx = (u * sw - .5f).coerceIn(0f, sw - 1.001f); val xi = tx.toInt(); val xf = tx - xi; val k = yi * sw + xi; val at = line[j * w + i]
                        fun soft(c: Int): Float { val f = part[c]; return (f[k] * (1 - xf) + f[k + 1] * xf) * (1 - yf) + (f[k + sw] * (1 - xf) + f[k + sw + 1] * xf) * yf }
                        fun mix(c: Int, old: Int) = (old * m + soft(c) * (1 - m) + .5f).toInt().coerceIn(0, 255)
                        line[j * w + i] = (255 shl 24) or (mix(0, at shr 16 and 255) shl 16) or (mix(1, at shr 8 and 255) shl 8) or mix(2, at and 255) } }
                synchronized(out) { out.setPixels(line, 0, w, 0, y0, w, c) } }
            return out
        }
        /** The mean of everything within [far] points, first along the rows and then down. */
        private fun blur(at: FloatArray, w: Int, h: Int, far: Int) {
            fun along(count: Int, length: Int, start: Int, step: Int, next: Int) { val line = FloatArray(length); for (r in 0 until count) { val s = start + r * next; for (i in 0 until length) line[i] = at[s + i * step]; var sum = 0f; for (i in -far..far) sum += line[i.coerceIn(0, length - 1)]; for (i in 0 until length) { at[s + i * step] = sum / (2 * far + 1); sum += line[(i + far + 1).coerceAtMost(length - 1)] - line[(i - far).coerceAtLeast(0)] } } }
            along(h, w, 0, 1, w); along(w, h, 0, w, 1)
        }
    }
}
