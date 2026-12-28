package org.yiuos.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/** Four corners as parts of the picture: left top, right top, right bottom, left bottom. */
data class Quad(val ax: Float, val ay: Float, val bx: Float, val by: Float, val cx: Float, val cy: Float, val dx: Float, val dy: Float) {
    fun points() = listOf(ax to ay, bx to by, cx to cy, dx to dy)
    fun with(corner: Int, x: Float, y: Float): Quad { val p = points().toMutableList(); p[corner] = x.coerceIn(0f, 1f) to y.coerceIn(0f, 1f); return of(p) }
    /** The page turned by a quarter, clockwise. */ fun turned() = of(points().map { (x, y) -> 1 - y to x }.let { listOf(it[3], it[0], it[1], it[2]) })
    companion object { fun of(p: List<Pair<Float, Float>>) = Quad(p[0].first, p[0].second, p[1].first, p[1].second, p[2].first, p[2].second, p[3].first, p[3].second); val WHOLE = Quad(.06f, .05f, .94f, .05f, .94f, .95f, .06f, .95f) }
}

/** Finds a sheet of paper in a photo, makes it straight and easy to read. */
object Pages {
    private class Line(val angle: Int, val far: Float, val votes: Float) { val c = cos(angle * PI / 180).toFloat(); val s = sin(angle * PI / 180).toFloat() }

    fun find(photo: Bitmap): Quad? = find(Grey.of(photo, 400))
    fun find(grey: Grey): Quad? {
        val w = grey.w; val h = grey.h; var at = grey.at
        repeat(2) { val out = IntArray(at.size); for (y in 1 until h - 1) for (x in 1 until w - 1) { var sum = 0; for (j in -1..1) for (i in -1..1) sum += at[(y + j) * w + x + i]; out[y * w + x] = sum / 9 }; for (x in 0 until w) { out[x] = at[x]; out[(h - 1) * w + x] = at[(h - 1) * w + x] }; for (y in 0 until h) { out[y * w] = at[y * w]; out[y * w + w - 1] = at[y * w + w - 1] }; at = out }
        val much = FloatArray(w * h); val turn = FloatArray(w * h)
        for (y in 3 until h - 3) for (x in 3 until w - 3) { val i = y * w + x; val gx = at[i - w + 1] + 2 * at[i + 1] + at[i + w + 1] - at[i - w - 1] - 2 * at[i - 1] - at[i + w - 1]; val gy = at[i + w - 1] + 2 * at[i + w] + at[i + w + 1] - at[i - w - 1] - 2 * at[i - w] - at[i - w + 1]; much[i] = hypot(gx.toFloat(), gy.toFloat()); turn[i] = ((atan2(gy.toFloat(), gx.toFloat()) * 180 / PI).toFloat() + 360) % 180 }
        val sorted = much.copyOf().also { it.sort() }; val least = sorted[(sorted.size * .86f).toInt()].coerceIn(22f, 60f); val edge = BooleanArray(w * h) { much[it] >= least }; if (edge.count { it } < 120) return null
        // Every edge point votes for the lines it can be on.
        val longest = hypot(w.toFloat(), h.toFloat()); val bins = (longest * 2 / STEP).toInt() + 2; val votes = FloatArray(180 * bins); val c = FloatArray(180) { cos(it * PI / 180).toFloat() }; val s = FloatArray(180) { sin(it * PI / 180).toFloat() }
        for (y in 0 until h) for (x in 0 until w) { val i = y * w + x; if (!edge[i]) continue; val vote = minOf(much[i], 120f) / 120f * .5f + .5f; for (d in -3..3) { val a = Math.floorMod(Math.round(turn[i]) + d, 180); votes[a * bins + ((x * c[a] + y * s[a] + longest) / STEP).toInt()] += vote } }
        val lines = ArrayList<Line>(); while (lines.size < 22) {
            var best = 0; for (i in votes.indices) if (votes[i] > votes[best]) best = i; if (votes[best] < minOf(w, h) * .16f) break
            val a = best / bins; val r = best % bins; lines += Line(a, (r + .5f) * STEP - longest, votes[best])
            for (d in -5..5) { val b = Math.floorMod(a + d, 180); val turned = a + d < 0 || a + d > 179; val mid = if (turned) bins - 1 - r else r; for (e in -5..5) if (mid + e in 0 until bins) votes[b * bins + mid + e] = 0f }
        }
        val flat = lines.filter { abs(it.s) > .72f }; val up = lines.filter { abs(it.c) > .72f }; var most = 0f; var found: Quad? = null
        fun cross(a: Line, b: Line): Pair<Float, Float>? { val d = a.c * b.s - b.c * a.s; if (abs(d) < .2f) return null; return (a.far * b.s - b.far * a.s) / d to (a.c * b.far - b.c * a.far) / d }
        fun held(p: Pair<Float, Float>, q: Pair<Float, Float>, line: Line): Float { val n = 40; var hit = 0; for (k in 0 until n) { val t = (k + .5f) / n; val x = (p.first + (q.first - p.first) * t).toInt(); val y = (p.second + (q.second - p.second) * t).toInt(); if ((-2..2).any { o -> val i = x + (line.c * o).toInt(); val j = y + (line.s * o).toInt(); i in 0 until w && j in 0 until h && edge[j * w + i] && abs((turn[j * w + i] - line.angle + 270) % 180 - 90) < 14 }) hit++ }; return hit / n.toFloat() }
        for (i in flat.indices) for (j in i + 1 until flat.size) for (k in up.indices) for (l in k + 1 until up.size) {
            fun mid(line: Line, vertical: Boolean) = if (vertical) (line.far - h / 2f * line.s) / line.c else (line.far - w / 2f * line.c) / line.s
            val (t, b) = listOf(flat[i], flat[j]).sortedBy { mid(it, false) }; val (le, r) = listOf(up[k], up[l]).sortedBy { mid(it, true) }
            val p = listOf(cross(t, le) ?: continue, cross(t, r) ?: continue, cross(b, r) ?: continue, cross(b, le) ?: continue); if (p.any { it.first < -w * .04f || it.first > w * 1.04f || it.second < -h * .04f || it.second > h * 1.04f }) continue
            var area = 0f; var bent = false; for (n in 0..3) { val a = p[n]; val z = p[(n + 1) % 4]; val y = p[(n + 2) % 4]; area += a.first * z.second - z.first * a.second; if ((z.first - a.first) * (y.second - z.second) - (z.second - a.second) * (y.first - z.first) <= 0) bent = true }; area = abs(area) / 2 / (w * h); if (bent || area < .12f) continue
            val sides = listOf(held(p[0], p[1], t), held(p[1], p[2], r), held(p[2], p[3], b), held(p[3], p[0], le)); if (sides.min() < .4f || sides.average() < .62) continue
            val score = ((sides.min() + sides.average().toFloat() * 2) / 3).pow(2) * area.pow(.4f); if (score > most) { most = score; found = Quad.of(p.map { (it.first / w).coerceIn(0f, 1f) to (it.second / h).coerceIn(0f, 1f) }) }
        }
        return found
    }
    private const val STEP = 1.6f

    /** Only the page, as if seen from right above. Almost A4 becomes exactly A4. */
    fun straight(photo: Bitmap, at: Quad): Bitmap {
        val p = at.points().map { it.first * photo.width to it.second * photo.height }; fun long(a: Int, b: Int) = hypot(p[a].first - p[b].first, p[a].second - p[b].second)
        var w = (long(0, 1) + long(2, 3)) / 2; var h = (long(1, 2) + long(3, 0)) / 2; val a4 = 1.4142f; val shape = maxOf(w, h) / minOf(w, h); if (abs(shape / a4 - 1) < .13f) { if (h > w) w = h / a4 else h = w / a4 }
        val by = minOf(1f, 2600 / maxOf(w, h)); val wide = (w * by).toInt().coerceAtLeast(16); val high = (h * by).toInt().coerceAtLeast(16)
        val m = Matrix(); m.setPolyToPoly(FloatArray(8) { if (it % 2 == 0) p[it / 2].first else p[it / 2].second }, 0, floatArrayOf(0f, 0f, wide.toFloat(), 0f, wide.toFloat(), high.toFloat(), 0f, high.toFloat()), 0, 4)
        return createBitmap(wide, high).also { Canvas(it).apply { drawColor(-1); drawBitmap(photo, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)) } }
    }

    enum class Look { Clean, Colour, Grey }
    fun look(page: Bitmap, look: Look): Bitmap = when (look) {
        Look.Colour -> page
        Look.Grey -> createBitmap(page.width, page.height).also { Canvas(it).drawBitmap(page, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) }) }
        Look.Clean -> clean(page)
    }
    /** White paper and dark ink, also where a shadow was. Each part is measured against the paper around it. */
    private fun clean(page: Bitmap): Bitmap {
        val w = page.width; val h = page.height; val size = (maxOf(w, h) / 48).coerceAtLeast(6); val cw = (w + size - 1) / size; val ch = (h + size - 1) / size; val paper = FloatArray(cw * ch)
        rows(ch) { cy -> val y0 = cy * size; val n = minOf(size, h - y0); val line = IntArray(w * n); page.getPixels(line, 0, w, 0, y0, w, n); for (cx in 0 until cw) { val count = IntArray(256); var all = 0; for (j in 0 until n) for (i in cx * size until minOf(w, (cx + 1) * size)) { count[light(line[j * w + i])]++; all++ }; var v = 255; var sum = 0; while (v > 0) { sum += count[v]; if (sum > all * .15f) break; v-- }; paper[cy * cw + cx] = v.toFloat() } }
        fun around(from: FloatArray, make: (List<Float>) -> Float) = FloatArray(from.size) { k -> val x = k % cw; val y = k / cw; make((-1..1).flatMap { j -> (-1..1).mapNotNull { i -> if (x + i in 0 until cw && y + j in 0 until ch) from[(y + j) * cw + x + i] else null } }) }
        val even = around(around(paper) { it.max() }) { it.average().toFloat() }; val out = createBitmap(w, h); val strip = 32
        rows((h + strip - 1) / strip) { s -> val y0 = s * strip; val n = minOf(strip, h - y0); val line = IntArray(w * n); page.getPixels(line, 0, w, 0, y0, w, n)
            for (j in 0 until n) { val v = ((y0 + j + .5f) / size - .5f).coerceIn(0f, ch - 1f); val b = v.toInt().coerceAtMost(maxOf(0, ch - 2)); val vf = v - b; val b2 = minOf(b + 1, ch - 1)
                for (i in 0 until w) { val u = ((i + .5f) / size - .5f).coerceIn(0f, cw - 1f); val a = u.toInt().coerceAtMost(maxOf(0, cw - 2)); val uf = u - a; val a2 = minOf(a + 1, cw - 1); val white = (even[b * cw + a] * (1 - uf) + even[b * cw + a2] * uf) * (1 - vf) + (even[b2 * cw + a] * (1 - uf) + even[b2 * cw + a2] * uf) * vf
                    val t = ((light(line[j * w + i]) / maxOf(white, 24f) - .42f) / .46f).coerceIn(0f, 1f); val g = (t * 255 + .5f).toInt(); line[j * w + i] = (255 shl 24) or (g * 0x10101) } }
            synchronized(out) { out.setPixels(line, 0, w, 0, y0, w, n) } }
        return out
    }
}
