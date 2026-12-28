package org.yiuos.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import kotlin.math.abs

/** Joins pictures of a slow turn into a wide one. Each picture is [w] by [h]. */
class Sweep(private val w: Int, private val h: Int, private val most: Int = 7) {
    private val room = h / 8; private val sheet = createBitmap(w * most, h + room * 2); private val canvas = Canvas(sheet)
    private var last: Grey? = null; private var way = 0; private var x = 0; private var y = 0; private var top = 0; private var under = 0; private var from = 0; private var to = 0
    var full = false; private set
    /** How far the turn is, from 0 to 1. */ val part get() = ((to - from - w).toFloat() / (w * (most - 1))).coerceIn(0f, 1f)
    /** How far the hand went up or down, as a part of the height. */ val drift get() = y / h.toFloat()
    private val by = (w / 160f).coerceAtLeast(1f)

    /** False when the phone was turned too fast to go on from the last picture. */
    fun add(picture: Bitmap): Boolean {
        if (full) return true
        val grey = Grey.of(picture, (maxOf(w, h) / by).toInt()); val old = last ?: run { last = grey; first = picture; return true }
        val (dx, dy, gap) = Align.shift(old, grey, .5f, .08f); val fx = fine(dx * w / old.w.toFloat()); val fy = fine(dy * h / old.h.toFloat())
        if (abs(fx) < w * .08f) return true; if (gap > 26) return false
        if (way == 0) { way = if (fx > 0) 1 else -1; x = if (way > 0) 0 else w * (most - 1); y = 0; from = x; to = x + w; canvas.drawBitmap(first!!, x.toFloat(), room.toFloat(), null); before = first!! }
        if (fx > 0 != way > 0) return true
        val (sx, sy) = exact(before!!, picture, fx, fy); x += sx; y = (y + sy).coerceIn(-room, room)
        if (x < 0 || x + w > sheet.width) { full = true; return true }
        top = maxOf(top, y); under = minOf(under, y); from = minOf(from, x); to = maxOf(to, x + w); last = grey; before = picture; put(picture)
        if (if (way > 0) x + w + w / 12 > sheet.width else x - w / 12 < 0) full = true
        return true
    }
    private var first: Bitmap? = null; private var before: Bitmap? = null
    private fun fine(v: Float) = Math.round(v)
    /** The small pictures say it to a few points; the large ones say it exactly. */
    private fun exact(old: Bitmap, new: Bitmap, dx: Int, dy: Int): Pair<Int, Int> {
        val a = Grey.of(old); val b = Grey.of(new); val far = by.toInt() + 2; var best = Double.MAX_VALUE; var x = dx; var y = dy; val step = (w / 110).coerceAtLeast(1)
        for (j in dy - far..dy + far) for (i in dx - far..dx + far) { val gap = Align.gap(a, b, i, j, step); if (gap < best) { best = gap; x = i; y = j } }; return x to y
    }
    /** From the middle of each picture on, because the middle is straightest. The seam is soft. */
    private fun put(picture: Bitmap) {
        val soft = w * .08f; val half = w / 2f; val piece = createBitmap(w, h); val on = Canvas(piece); on.drawBitmap(picture, 0f, 0f, null)
        val a = if (way > 0) half - soft else half + soft; val fade = LinearGradient(a, 0f, half, 0f, 0, -1, Shader.TileMode.CLAMP); on.drawPaint(Paint().apply { shader = fade; xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }); canvas.drawBitmap(piece, x.toFloat(), (room + y).toFloat(), null); piece.recycle()
    }
    fun finish(): Bitmap? { if (way == 0 || to - from < w * 1.15f) return null; val a = room + top; val high = h - (top - under); return Bitmap.createBitmap(sheet, from, a, to - from, high) }
}
