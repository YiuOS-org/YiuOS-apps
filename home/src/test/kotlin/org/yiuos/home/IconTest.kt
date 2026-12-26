package org.yiuos.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
class IconTest {
    private val resources = RuntimeEnvironment.getApplication().resources
    private fun picture(job: (Canvas, Paint) -> Unit): Drawable =
        BitmapDrawable(resources, Bitmap.createBitmap(216, 216, Bitmap.Config.ARGB_8888).also { job(Canvas(it), Paint(Paint.ANTI_ALIAS_FLAG)) })
    private fun dot(radius: Float, color: Int = Color.WHITE) = picture { canvas, paint -> canvas.drawCircle(108f, 108f, radius, paint.apply { this.color = color }) }

    /** How much of the middle line is close to [color], from 0 to 1. */
    private fun Bitmap.wide(color: Int) = (0 until width).count { near(getPixel(it, height / 2), color) } / width.toFloat()
    private fun near(a: Int, b: Int) = maxOf(Math.abs(Color.red(a) - Color.red(b)), Math.abs(Color.green(a) - Color.green(b)), Math.abs(Color.blue(a) - Color.blue(b))) < 40
    private fun whole(icon: Bitmap) { for ((x, y) in listOf(0 to 0, 191 to 0, 0 to 191, 191 to 191, 96 to 1)) assertEquals("the ground reaches the edge", 255, Color.alpha(icon.getPixel(x, y))) }

    @Test fun signsGetTheSameSize() {
        val small = IconMaker.make(AdaptiveIconDrawable(ColorDrawable(0xFF2F7DF0.toInt()), dot(30f)))
        val large = IconMaker.make(AdaptiveIconDrawable(ColorDrawable(0xFF2F7DF0.toInt()), dot(62f)))
        whole(small); whole(large)
        assertTrue("small signs grow: ${small.wide(Color.WHITE)}", small.wide(Color.WHITE) in .5f..(.66f))
        assertTrue("large signs shrink: ${large.wide(Color.WHITE)}", large.wide(Color.WHITE) in .5f..(.66f))
    }

    @Test fun plainGroundsGetTheYiuOSLight() {
        val icon = IconMaker.make(AdaptiveIconDrawable(ColorDrawable(0xFF2F7DF0.toInt()), dot(30f)))
        assertTrue("lighter at the top", Color.luminance(icon.getPixel(96, 4)) > Color.luminance(icon.getPixel(96, 187)) + .05f)
        assertEquals("the colour stays", Shade.Blue, Shade.of(icon))
    }

    @Test fun picturesAreLeftAlone() {
        val art = picture { canvas, paint -> for (i in 0 until 216) { paint.color = Color.rgb(i, 255 - i, 90); canvas.drawRect(i.toFloat(), 0f, i + 1f, 216f, paint) } }
        val icon = IconMaker.make(AdaptiveIconDrawable(ColorDrawable(Color.BLACK), art))
        whole(icon)
        assertTrue(Color.red(icon.getPixel(180, 96)) > Color.red(icon.getPixel(10, 96)) + 80)
    }

    @Test fun oldRoundIconsFillTheShape() {
        val icon = IconMaker.make(dot(100f, 0xFFD92F3C.toInt()))
        whole(icon)
        assertTrue("no white ring: ${icon.wide(0xFFD92F3C.toInt())}", icon.wide(0xFFD92F3C.toInt()) > .9f)
    }

    @Test fun oldPlatesLoseTheirRim() {
        val top = 0xFF0B74BD.toInt(); val bottom = 0xFF03A9F4.toInt()
        val icon = IconMaker.make(picture { canvas, paint ->
            paint.color = 0x60000000; canvas.drawRoundRect(14f, 22f, 202f, 208f, 16f, 16f, paint) // its shadow
            paint.color = top; canvas.drawRoundRect(14f, 14f, 202f, 200f, 16f, 16f, paint)
            paint.color = bottom; canvas.drawRoundRect(14f, 108f, 202f, 200f, 16f, 16f, paint)
        })
        whole(icon)
        for (x in listOf(1, 60, 96, 130, 190)) {
            assertTrue("top at $x", near(icon.getPixel(x, 1), top))
            assertTrue("bottom at $x: ${Integer.toHexString(icon.getPixel(x, 190))}", near(icon.getPixel(x, 190), bottom))
        }
    }

    @Test fun oldSignsGetAPaleGround() {
        val icon = IconMaker.make(picture { canvas, paint -> paint.color = 0xFF23A55E.toInt(); canvas.drawRect(90f, 20f, 126f, 196f, paint); canvas.drawRect(20f, 90f, 196f, 126f, paint) })
        whole(icon)
        assertTrue(Color.luminance(icon.getPixel(4, 4)) > .75f)
        assertEquals(Shade.Green, Shade.of(icon))
    }

    // The place where made icons are kept

    private val folder: File = Files.createTempDirectory("icons").toFile()
    private var now = 1_000_000_000_000L
    private fun shelf() = IconShelf(folder) { now }
    private val day = 24 * 3_600_000L
    private val red get() = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }

    @Test fun keepsIconsForTheNextStart() {
        shelf().put("a", 3, red)
        assertEquals(Color.RED, shelf().get("a", 3)!!.getPixel(4, 4))
        assertNull("a new version may have a new icon", shelf().get("a", 4))
        assertNull(shelf().get("b", 3))
    }

    @Test fun keepsTheIconOfARemovedAppForTwentyDays() {
        shelf().apply { put("a", 3, red); put("b", 1, red) }
        shelf().tidy(setOf("b"))
        now += 19 * day
        shelf().tidy(setOf("b"))
        assertNotNull("installed again: the icon is still there", shelf().get("a", 3))
        now += 2 * day
        shelf().tidy(setOf("b"))
        assertNull(shelf().get("a", 3))
        assertEquals("and nothing is left behind", 2, folder.list()!!.size) // b, and the list
        assertNotNull(shelf().get("b", 1))
    }

    @Test fun startsCountingAgainAfterAReinstall() {
        shelf().put("a", 3, red)
        shelf().tidy(emptySet())
        now += 15 * day
        shelf().tidy(setOf("a"))
        now += 15 * day
        shelf().tidy(emptySet())
        now += 15 * day
        shelf().tidy(emptySet())
        assertNotNull(shelf().get("a", 3))
        now -= 400 * day // the phone's clock was wrong
        shelf().tidy(emptySet())
        now += 21 * day
        shelf().tidy(emptySet())
        assertNull("a wrong clock does not keep it for ever", shelf().get("a", 3))
    }

    @Test fun survivesDamagedFiles() {
        shelf().put("a", 3, red)
        folder.listFiles()!!.forEach { it.writeText("x") }
        assertNull(shelf().get("a", 3))
        shelf().put("a", 3, red)
        assertNotNull(shelf().get("a", 3))
    }
}
