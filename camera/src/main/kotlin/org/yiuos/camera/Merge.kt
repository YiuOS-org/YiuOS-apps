package org.yiuos.camera

import android.graphics.Bitmap
import androidx.core.graphics.scale
import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

internal fun rows(count: Int, act: (Int) -> Unit) = IntStream.range(0, count).parallel().forEach(act)
internal fun light(p: Int) = ((p shr 16 and 255) * 77 + (p shr 8 and 255) * 150 + (p and 255) * 29) shr 8

/** How light each point of a picture is. */
class Grey(val w: Int, val h: Int, val at: IntArray) {
    fun half(): Grey { val a = w / 2; val b = h / 2; return Grey(a, b, IntArray(a * b) { val x = it % a * 2; val y = it / a * 2; (at[y * w + x] + at[y * w + x + 1] + at[(y + 1) * w + x] + at[(y + 1) * w + x + 1]) / 4 }) }
    val mean by lazy { at.average() }
    companion object {
        fun of(picture: Bitmap, long: Int = Int.MAX_VALUE): Grey { val by = long.toFloat() / maxOf(picture.width, picture.height); val small = if (by < 1) picture.scale((picture.width * by).toInt().coerceAtLeast(2), (picture.height * by).toInt().coerceAtLeast(2)) else picture; val all = IntArray(small.width * small.height); small.getPixels(all, 0, small.width, 0, 0, small.width, small.height); for (i in all.indices) all[i] = light(all[i]); return Grey(small.width, small.height, all) }
    }
}

/** Finds how far a picture moved. */
object Align {
    /** The mean difference when [b] lies on [a] with its point 0 0 at [x] [y]. */
    fun gap(a: Grey, b: Grey, x: Int, y: Int, step: Int = 1, bias: Int = 0): Double {
        val l = maxOf(0, -x); val t = maxOf(0, -y); val r = minOf(b.w, a.w - x); val u = minOf(b.h, a.h - y); if (r - l < 6 || u - t < 6) return Double.MAX_VALUE
        var sum = 0L; var n = 0; var j = t; while (j < u) { var i = l; val p = (j + y) * a.w + x; val q = j * b.w; while (i < r) { sum += abs(a.at[p + i] - b.at[q + i] - bias); n++; i += step }; j += step }; return sum.toDouble() / n
    }
    /** Where the point 0 0 of [b] is on [a], from coarse to fine. The parts say how much of the width and the height it may have moved. */
    fun shift(a: Grey, b: Grey, wide: Float, high: Float): Triple<Int, Int, Double> {
        val all = generateSequence(a to b) { (p, q) -> if (minOf(p.w, p.h) < 56) null else p.half() to q.half() }.toList(); var x = 0; var y = 0; var best = Double.MAX_VALUE
        for (level in all.indices.reversed()) { val (p, q) = all[level]; val bias = 0; val step = (minOf(p.w, p.h) / 90).coerceAtLeast(1)
            if (level == all.lastIndex) { val rx = (p.w * wide).toInt() + 1; val ry = (p.h * high).toInt() + 1; for (j in -ry..ry) for (i in -rx..rx) { val gap = gap(p, q, i, j, 1, bias); if (gap < best) { best = gap; x = i; y = j } } }
            else { val fx = x * 2; val fy = y * 2; best = Double.MAX_VALUE; for (j in fy - 2..fy + 2) for (i in fx - 2..fx + 2) { val gap = gap(p, q, i, j, step, bias); if (gap < best) { best = gap; x = i; y = j } } }
        }
        return Triple(x, y, best)
    }
}

/** Lays several photos of the same thing over each other. Grain goes away, and what moved stays sharp. */
object Merge {
    private const val ACROSS = 8; private const val DOWN = 6
    private class Bent(val picture: Bitmap, val dx: FloatArray, val dy: FloatArray, val noise: Float, val farX: Int, val farY: Int)

    private fun bend(base: Grey, picture: Bitmap, by: Float): Bent {
        val other = Grey.of(picture, maxOf(base.w, base.h)); val (gx, gy, _) = Align.shift(base, other, .12f, .12f)
        val dx = FloatArray((ACROSS + 1) * (DOWN + 1)); val dy = FloatArray(dx.size); val tw = base.w / ACROSS; val th = base.h / DOWN
        for (j in 0..DOWN) for (i in 0..ACROSS) { // Every knot looks around itself: a hand also turns the phone a little.
            val cx = (i * base.w / ACROSS).coerceIn(tw / 2, base.w - tw / 2 - 1); val cy = (j * base.h / DOWN).coerceIn(th / 2, base.h - th / 2 - 1)
            fun here(x: Int, y: Int): Double { var sum = 0L; var n = 0; var v = cy - th / 2; while (v < cy + th / 2) { var u = cx - tw / 2; while (u < cx + tw / 2) { val p = u - x; val q = v - y; if (p in 0 until other.w && q in 0 until other.h) { sum += abs(base.at[v * base.w + u] - other.at[q * other.w + p]); n++ }; u += 2 }; v += 2 }; return if (n < 20) Double.MAX_VALUE else sum.toDouble() / n }
            val plain = here(gx, gy); var best = plain * .93; var bx = gx; var by2 = gy; for (y in gy - 3..gy + 3) for (x in gx - 3..gx + 3) { val gap = here(x, y); if (gap < best) { best = gap; bx = x; by2 = y } }
            dx[j * (ACROSS + 1) + i] = bx * by; dy[j * (ACROSS + 1) + i] = by2 * by
        }
        val noise = Align.gap(base, other, gx, gy, 2).toFloat().coerceIn(3f, 40f)
        return Bent(picture, dx, dy, noise, dx.maxOf { abs(it) }.toInt() + 2, dy.maxOf { abs(it) }.toInt() + 2)
    }

    /** The first photo says where everything is. With [lift] the dark parts get lighter, as eyes do at night. */
    fun join(frames: List<Bitmap>, lift: Boolean): Bitmap {
        val first = frames[0]; val w = first.width; val h = first.height; val long = minOf(maxOf(w, h), 1000); val base = Grey.of(first, long); val by = w / base.w.toFloat(); val bent = frames.drop(1).map { bend(base, it, by) }
        val curve = FloatArray(1021) { 1f }; if (lift) { val mean = (base.mean / 255).coerceIn(.004, .9); val power = (ln(minOf(maxOf(.42, mean), mean * 2.6)) / ln(mean)).coerceIn(.45, 1.0); for (i in 1..1020) curve[i] = ((i / 1020.0).pow(power) / (i / 1020.0)).toFloat() }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val strip = 32
        rows((h + strip - 1) / strip) { s ->
            val y0 = s * strip; val n = minOf(strip, h - y0); val ref = IntArray(w * n); first.getPixels(ref, 0, w, 0, y0, w, n); val r = IntArray(w * n); val g = IntArray(w * n); val b = IntArray(w * n); val much = IntArray(w * n)
            for (i in ref.indices) { val p = ref[i]; r[i] = (p shr 16 and 255) * 16; g[i] = (p shr 8 and 255) * 16; b[i] = (p and 255) * 16; much[i] = 16 }
            for (one in bent) {
                val top = (y0 - one.farY).coerceIn(0, h - 1); val end = (y0 + n + one.farY).coerceIn(top + 1, h); val from = IntArray(w * (end - top)); one.picture.getPixels(from, 0, w, 0, top, w, end - top); val near = one.noise * 2.6f; val wide = one.noise * 2.6f
                for (j in 0 until n) { val v = (y0 + j) * DOWN.toFloat() / h; val vi = v.toInt().coerceAtMost(DOWN - 1); val vf = v - vi; val a = vi * (ACROSS + 1)
                    for (i in 0 until w) { val u = i * ACROSS.toFloat() / w; val ui = u.toInt().coerceAtMost(ACROSS - 1); val uf = u - ui; val k = a + ui
                        fun mix(f: FloatArray) = (f[k] * (1 - uf) + f[k + 1] * uf) * (1 - vf) + (f[k + ACROSS + 1] * (1 - uf) + f[k + ACROSS + 2] * uf) * vf
                        val x = i - Math.round(mix(one.dx)); val y = y0 + j - Math.round(mix(one.dy)); if (x < 0 || y < top || x >= w || y >= end) continue
                        val p = from[(y - top) * w + x]; val at = j * w + i; val gap = abs(light(p) - light(ref[at])); val weight = (16 * (1 - (gap - near) / wide)).toInt().coerceIn(0, 16); if (weight == 0) continue
                        r[at] += (p shr 16 and 255) * weight; g[at] += (p shr 8 and 255) * weight; b[at] += (p and 255) * weight; much[at] += weight } }
            }
            for (i in ref.indices) { val m = much[i].toFloat(); var x = r[i] / m; var y = g[i] / m; var z = b[i] / m; if (lift) { val gain = curve[((x * .3f + y * .59f + z * .11f) * 4).toInt().coerceIn(0, 1020)]; x *= gain; y *= gain; z *= gain }; ref[i] = (255 shl 24) or ((x + .5f).toInt().coerceAtMost(255) shl 16) or ((y + .5f).toInt().coerceAtMost(255) shl 8) or (z + .5f).toInt().coerceAtMost(255) }
            synchronized(out) { out.setPixels(ref, 0, w, 0, y0, w, n) }
        }
        return out
    }
}
