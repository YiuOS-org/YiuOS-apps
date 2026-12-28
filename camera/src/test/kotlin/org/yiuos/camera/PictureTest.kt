package org.yiuos.camera

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PictureTest {
    /** A made-up place with large and small things in it. */
    private fun scene(w: Int, h: Int, seed: Int = 3): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { out ->
        val canvas = Canvas(out); val paint = Paint(Paint.ANTI_ALIAS_FLAG); val luck = Random(seed); paint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF7FA9C9.toInt(), 0xFF4A5B3E.toInt(), Shader.TileMode.CLAMP); canvas.drawPaint(paint); paint.shader = null
        repeat(w * h / 2500) { paint.color = Color.rgb(luck.nextInt(40, 230), luck.nextInt(40, 230), luck.nextInt(40, 230)); val x = luck.nextFloat() * w; val y = luck.nextFloat() * h; val s = 4 + luck.nextFloat() * 34; if (it % 2 == 0) canvas.drawRect(x, y, x + s, y + s * .7f, paint) else canvas.drawCircle(x, y, s * .5f, paint) }
    }
    private fun pixels(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
    private fun gap(a: Bitmap, b: Bitmap): Double { assertEquals(a.width to a.height, b.width to b.height); val p = pixels(a); val q = pixels(b); return p.indices.sumOf { abs(Color.green(p[it]) - Color.green(q[it])) }.toDouble() / p.size }
    private fun part(from: Bitmap, x: Int, y: Int, w: Int, h: Int) = Bitmap.createBitmap(from, x, y, w, h)

    // Night
    private fun noisy(from: Bitmap, seed: Int, by: Float = 1f, much: Int = 26): Bitmap { val luck = Random(seed); val p = pixels(from); for (i in p.indices) { val n = luck.nextInt(-much, much + 1); fun c(v: Int): Int { return (v * by + n).toInt().coerceIn(0, 255) }; p[i] = Color.rgb(c(Color.red(p[i])), c(Color.green(p[i])), c(Color.blue(p[i]))) }; return Bitmap.createBitmap(p, from.width, from.height, Bitmap.Config.ARGB_8888) }
    @Test fun joinsShakenPhotosIntoACleanOne() {
        val whole = scene(520, 420); val moves = listOf(20 to 20, 27 to 15, 11 to 24, 24 to 31, 17 to 12, 33 to 22); val clean = part(whole, 20, 20, 480, 360)
        val frames = moves.mapIndexed { i, (x, y) -> noisy(part(whole, x, y, 480, 360), i) }; val before = gap(frames[0], clean); val after = gap(Merge.join(frames, lift = false), clean)
        assertTrue("$before -> $after", after < before * .55)
    }
    @Test fun somebodyWhoWalksLeavesNoGhost() {
        val base = scene(400, 300); val frames = List(5) { i -> base.copy(Bitmap.Config.ARGB_8888, true).also { Canvas(it).drawRect(20f + i * 70, 100f, 60f + i * 70, 200f, Paint().apply { color = Color.WHITE }) } }
        val out = Merge.join(frames, lift = false); val there = Color.green(out.getPixel(40, 150)); assertTrue("$there", there > 225); assertTrue(gap(out, frames[0]) < 5)
    }
    @Test fun liftsTheDarkAndKeepsTheLight() { val dark = noisy(scene(300, 200), 1, .16f, 3).copy(Bitmap.Config.ARGB_8888, true); Canvas(dark).drawCircle(150f, 100f, 14f, Paint().apply { color = Color.WHITE }); val out = Merge.join(listOf(dark, dark), lift = true); fun mean(b: Bitmap): Double { return pixels(b).map { Color.green(it) }.average() }; assertTrue("${mean(dark)} ${mean(out)}", mean(out) > mean(dark) * 1.9); assertTrue(Color.green(out.getPixel(150, 100)) > 245) }

    // Document
    private val corners = floatArrayOf(150f, 90f, 520f, 130f, 560f, 700f, 95f, 660f)
    private fun paper(at: FloatArray = corners, table: Int = 0xFF6B4A35.toInt()): Bitmap { val out = noisy(Bitmap.createBitmap(640, 800, Bitmap.Config.ARGB_8888).also { it.eraseColor(table) }, 5, 1f, 9).copy(Bitmap.Config.ARGB_8888, true)
        val page = Bitmap.createBitmap(420, 594, Bitmap.Config.ARGB_8888); Canvas(page).apply { drawColor(0xFFEFE6D2.toInt()); val ink = Paint().apply { color = 0xFF2B2A28.toInt() }; drawRect(40f, 40f, 230f, 58f, ink); for (i in 0 until 22) drawRect(40f, 90f + i * 20, 40f + 340 - i % 5 * 40, 95f + i * 20, ink) }
        val m = android.graphics.Matrix(); m.setPolyToPoly(floatArrayOf(0f, 0f, 420f, 0f, 420f, 594f, 0f, 594f), 0, at, 0, 4); Canvas(out).drawBitmap(page, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)); return out }
    private fun far(found: Quad, at: FloatArray) = found.points().indices.maxOf { hypot(found.points()[it].first * 640 - at[it * 2], found.points()[it].second * 800 - at[it * 2 + 1]) }
    @Test fun findsThePage() { val found = Pages.find(paper())!!; val off = far(found, corners); assertTrue("$found $off", off < 14) }
    @Test fun findsAWhitePageOnALightTable() { val found = Pages.find(paper(table = 0xFFB9B2A4.toInt()))!!; val off = far(found, corners); assertTrue("$found $off", off < 14) }
    @Test fun findsNoPageWhereNoneIs() { assertNull(Pages.find(Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.GRAY) })) }
    @Test fun makesItStraight() { val at = corners; val out = Pages.straight(paper(), Quad(at[0] / 640, at[1] / 800, at[2] / 640, at[3] / 800, at[4] / 640, at[5] / 800, at[6] / 640, at[7] / 800)); assertEquals(1.414f, out.height / out.width.toFloat(), .02f)
        // The heading is where it was on the page.
        val w = out.width; val h = out.height; assertTrue(Color.green(out.getPixel((w * .3f).toInt(), (h * 49 / 594f).toInt())) < 90); assertTrue(Color.green(out.getPixel((w * .8f).toInt(), (h * 49 / 594f).toInt())) > 180) }
    @Test fun takesTheShadowAway() { val page = Bitmap.createBitmap(400, 560, Bitmap.Config.ARGB_8888); Canvas(page).apply { drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 400f, 560f, 0xFFF4ECD9.toInt(), 0xFF7A7264.toInt(), Shader.TileMode.CLAMP) }); val ink = Paint().apply { color = 0xFF1C1B1A.toInt() }; for (i in 0 until 24) drawRect(40f, 40f + i * 20, 340f, 45f + i * 20, ink) }
        val out = Pages.look(page, Pages.Look.Clean); assertTrue(Color.green(out.getPixel(370, 530)) > 235); assertTrue(Color.green(out.getPixel(370, 20)) > 235); assertTrue(Color.green(out.getPixel(200, 482)) < 70); val p = out.getPixel(200, 482); assertEquals(Color.red(p), Color.blue(p)) }

    // Panorama
    @Test fun joinsATurnIntoAWidePicture() {
        val whole = scene(1500, 460, 8); val sweep = Sweep(300, 400); var x = 60; val luck = Random(2); var first = 0; while (x + 300 < 1400) { val y = 30 + luck.nextInt(-6, 7); if (x == 60) first = y; sweep.add(part(whole, x, y, 300, 400)); x += 30 + luck.nextInt(0, 12) }; val end = x - 1
        val out = sweep.finish()!!; assertTrue("${out.width}", abs(out.width - (end - 60 + 265)) < 90); assertTrue("${out.height}", out.height in 370..400)
        // Somewhere in the original the same picture is found.
        var best = 999.0; for (dy in 20..56) { if (dy + out.height > 460) break; best = minOf(best, gap(out, part(whole, 60, dy, out.width, out.height))) }; assertTrue("$best $first", best < 9)
    }
    @Test fun joinsToTheLeftToo() { val whole = scene(1100, 400, 9); val sweep = Sweep(300, 400); var x = 780; while (x >= 100) { sweep.add(part(whole, x, 0, 300, 400)); x -= 40 }; val out = sweep.finish()!!; assertTrue("${out.width}", out.width in 880..1000); assertTrue(gap(out, part(whole, 1080 - out.width, 0, out.width, 400)) < 9) }
    @Test fun aTurnThatNeverStartedIsNoPicture() { val sweep = Sweep(300, 400); repeat(4) { sweep.add(scene(300, 400)) }; assertNull(sweep.finish()) }

    // Portrait
    @Test fun softensOnlyWhatIsBehind() { val photo = scene(400, 500); val mask = FloatArray(64 * 64) { val x = it % 64; val y = it / 64; if (x in 20..43 && y > 12) 1f else 0f }; val out = Person.soften(photo, mask, 64); val inside = gap(part(out, 160, 200, 80, 250), part(photo, 160, 200, 80, 250)); fun rough(b: Bitmap): Double { return pixels(part(b, 10, 100, 80, 300)).toList().zipWithNext { p, q -> abs(Color.green(p) - Color.green(q)) }.filterIndexed { i, v -> i % 80 != 79 && v > 25 }.size.toDouble() }; assertTrue("$inside ${rough(photo)} ${rough(out)}", inside < 1 && rough(photo) > 100 && rough(out) < rough(photo) * .1) }
    @Test fun thePersonDoesNotGlowInTheBackground() { val photo = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888); photo.eraseColor(Color.BLACK); Canvas(photo).drawRect(150f, 0f, 250f, 400f, Paint().apply { color = Color.WHITE }); val mask = FloatArray(64 * 64) { if (it % 64 in 23..40) 1f else 0f }; val out = Person.soften(photo, mask, 64); assertTrue("${Color.green(out.getPixel(110, 200))}", Color.green(out.getPixel(110, 200)) < 30) }

    // Colours
    @Test fun filtersChangeTheColours() { val photo = scene(100, 100); for (look in Looks.all) { val out = Looks.paint(photo, look); if (look.name == "None") assertEquals(0.0, gap(out, photo), .01) else { val p = pixels(photo); val q = pixels(out); assertTrue(look.name, p.indices.any { p[it] != q[it] }) } }; val grey = Looks.paint(photo, Looks.all.first { it.name == "Black" }).getPixel(50, 50); assertTrue(abs(Color.red(grey) - Color.blue(grey)) < 3) }
}
