package org.yiuos.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import androidx.core.graphics.createBitmap

/** A filter: how much red, green and blue go into each colour, and a fifth number that is added. */
class Look(val name: String, val matrix: FloatArray) { val plain get() = name == "None" }

object Looks {
    private fun of(saturation: Float = 1f, contrast: Float = 1f, light: Float = 0f, red: Float = 1f, green: Float = 1f, blue: Float = 1f): FloatArray {
        val out = ColorMatrix().apply { setSaturation(saturation) }; val base = 127.5f * (1 - contrast) + light
        out.postConcat(ColorMatrix(floatArrayOf(contrast * red, 0f, 0f, 0f, base, 0f, contrast * green, 0f, 0f, base, 0f, 0f, contrast * blue, 0f, base, 0f, 0f, 0f, 1f, 0f))); return out.array.copyOf()
    }
    val all = listOf(Look("None", of()), Look("Warm", of(1.12f, 1.02f, 2f, 1.09f, 1.01f, .84f)), Look("Cool", of(.9f, 1.02f, 4f, .92f, 1f, 1.1f)), Look("Film", of(.82f, .88f, 9f, 1.05f, 1f, .92f)), Look("Vivid", of(1.5f, 1.1f)), Look("Black", of(0f, 1.18f)), Look("Fade", of(.68f, .76f, 20f)))
    operator fun get(name: String) = all.firstOrNull { it.name == name } ?: all[0]
    fun paint(photo: Bitmap, look: Look): Bitmap = if (look.plain) photo else createBitmap(photo.width, photo.height).also { Canvas(it).drawBitmap(photo, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(look.matrix) }) }
}
