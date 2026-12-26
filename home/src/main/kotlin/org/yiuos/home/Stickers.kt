package org.yiuos.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp

private class Layer(val path: String, val color: Color, val line: Float = 0f)

private fun round(x: Float, y: Float, r: Float) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

/** The pictures that can lie on Home, on a 100 by 100 grid. */
private val stickers = linkedMapOf(
    "Sun" to listOf(Layer(round(50f, 50f, 24f), Color(0xFFFFC93E)), Layer("M50 8v12M50 80v12M8 50h12M80 50h12M20 20l9 9M71 71l9 9M80 20l-9 9M29 71l-9 9", Color(0xFFFFC93E), 7f)),
    "Leaf" to listOf(Layer("M50 94C18 74 14 38 50 6c36 32 32 68 0 88z", Color(0xFF6FBF8B)), Layer("M50 92V34M50 62l16-14M50 74L34 58", Color(0xFF1F5B3C), 5f)),
    "Heart" to listOf(Layer("M50 88C20 66 8 50 8 33a21 21 0 0 1 42-6a21 21 0 0 1 42 6c0 17-12 33-42 55z", Color(0xFFE8506A)), Layer("M24 36c0-7 4-11 10-12", Color.White, 6f)),
    "Star" to listOf(Layer("M50 8l12.500 27 29.500 3.500-22 20 6 29L50 73 24 87.500l6-29-22-20L37.500 35z", Color(0xFFFFB02E))),
    "Moon" to listOf(Layer("M62 10a42 42 0 1 0 28 56A36 36 0 0 1 62 10z", Color(0xFFF6E7B4)), Layer(round(40f, 52f, 6f) + round(56f, 72f, 4f), Color(0xFFDDC98A))),
    "Cloud" to listOf(Layer("M28 78a20 20 0 0 1-2-40a26 26 0 0 1 49-4a22 22 0 0 1 1 44z", Color.White)),
    "Flower" to listOf(Layer(round(50f, 24f, 17f) + round(74f, 42f, 17f) + round(65f, 71f, 17f) + round(35f, 71f, 17f) + round(26f, 42f, 17f), Color(0xFFC79BFF)), Layer(round(50f, 51f, 14f), Color(0xFFFFC93E))),
    "Wave" to listOf(Layer("M6 38c11-14 22-14 33 0s22 14 33 0 14-11 22-8M6 64c11-14 22-14 33 0s22 14 33 0 14-11 22-8", Color(0xFF4FA8F5), 9f)),
    "Sailboat" to listOf(Layer("M46 10v54H14z", Color.White), Layer("M54 22v42h28z", Color(0xFFFFB02E)), Layer("M10 70h80c-4 14-12 20-22 20H32c-10 0-18-6-22-20z", Color(0xFFB53E0C))),
)
internal val stickerNames get() = stickers.keys.toList()

@Composable
internal fun StickerView(name: String, size: Dp) {
    val layers = remember(name) { stickers[name].orEmpty().map { it to PathParser().parsePathString(it.path).toPath() } }
    Canvas(Modifier.size(size).semantics { contentDescription = "$name sticker" }) {
        scale(this.size.width / 100, pivot = Offset.Zero) {
            for ((layer, path) in layers) drawPath(path, layer.color, style = if (layer.line > 0) Stroke(layer.line, cap = StrokeCap.Round) else Fill)
        }
    }
}
