package org.yiuos.home

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color

/** The colours that apps are sorted by. */
enum class Shade(val color: Color) {
    Red(Color(0xFFD92F3C)), Orange(Color(0xFFF4701F)), Yellow(Color(0xFFF8C531)), Green(Color(0xFF23A55E)),
    Blue(Color(0xFF2F7DF0)), Purple(Color(0xFF7F5BE0)), Grey(Color(0xFF858996));

    companion object {
        private const val SIDE = 32

        /** The colour a person would name for an icon. White, grey and black icons are grey. */
        fun of(icon: Bitmap): Shade {
            // Pictures in the graphics memory cannot be read, so they are copied first.
            val plain = if (icon.config == Bitmap.Config.HARDWARE) icon.copy(Bitmap.Config.ARGB_8888, false) else icon
            val small = Bitmap.createScaledBitmap(plain, SIDE, SIDE, true)
            val dots = IntArray(SIDE * SIDE)
            small.getPixels(dots, 0, SIDE, 0, 0, SIDE, SIDE)
            val votes = FloatArray(entries.size)
            val hsv = FloatArray(3)
            var counted = 0
            var colour = 0f
            for (dot in dots) {
                if (dot ushr 24 < 128) continue
                android.graphics.Color.colorToHSV(dot, hsv)
                val strength = hsv[1] * hsv[2]
                // White is only the ground that a sign lies on, so it does not count.
                if (strength >= .2f || hsv[2] < .85f) counted++
                if (strength < .2f) continue
                colour += strength
                votes[byHue(hsv[0]).ordinal] += hsv[1]
            }
            return if (counted == 0 || colour / counted < .2f) Grey else entries[votes.indices.maxBy { votes[it] }]
        }

        private fun byHue(hue: Float) = when {
            hue < 16 || hue >= 335 -> Red
            hue < 36 -> Orange
            hue < 68 -> Yellow
            hue < 170 -> Green
            hue < 243 -> Blue
            else -> Purple
        }
    }
}
