package org.yiuos.shared

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LookTest {
    private fun contrast(a: Color, b: Color): Float {
        val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
        return (high + .05f) / (low + .05f)
    }

    @Test fun textIsEasyToRead() {
        for (c in listOf(LightColors, DarkColors)) {
            val pairs = buildList {
                for (ground in listOf(c.background, c.surface, c.control)) {
                    add(c.ink to ground); add(c.muted to ground); add(c.accentInk to ground)
                }
                add(c.danger to c.surface); add(Color.White to c.accent); add(Color.White to c.badge)
            }
            for ((ink, ground) in pairs) {
                assertTrue("dark=${c.dark} $ink on $ground: ${contrast(ink, ground)}", contrast(ink, ground) >= 4.5f)
            }
        }
    }

    @Test fun everySymbolFitsItsSquare() {
        for (symbol in Symbols.entries) for (part in symbol.parts) {
            val box = PathParser().parsePathString(part.path).toPath().getBounds()
            assertFalse(symbol.name, box.width == 0f && box.height == 0f)
            assertTrue("$symbol $box", box.left >= 1 && box.top >= 1 && box.right <= 23 && box.bottom <= 23)
        }
    }
}
