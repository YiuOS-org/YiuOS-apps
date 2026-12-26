package org.yiuos.shared

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** The colours of the shared design. */
data class YiuColors(
    val dark: Boolean,
    val background: Color,
    val surface: Color,
    /** Quiet buttons and round buttons. */
    val control: Color,
    val line: Color,
    val ink: Color,
    val muted: Color,
    /** Fill of the main button and of switches that are on. Its text is white. */
    val accent: Color,
    /** Words that can be tapped. */
    val accentInk: Color,
    val danger: Color,
    /** A switch that is off. */
    val track: Color = Color(0xFF6C707C),
    val badge: Color = Color(0xFFC9253A),
)

val LightColors = YiuColors(
    dark = false,
    background = Color(0xFFF3F3F6), surface = Color.White, control = Color(0xFFE6E6EC),
    line = Color(0xFFE7E7EC), ink = Color(0xFF17181D), muted = Color(0xFF5D606B),
    accent = Color(0xFFB53E0C), accentInk = Color(0xFFB53E0C), danger = Color(0xFFB3261E),
)

val DarkColors = YiuColors(
    dark = true,
    background = Color(0xFF0C0D11), surface = Color(0xFF1B1C22), control = Color(0xFF26282F),
    line = Color(0xFF2B2D35), ink = Color(0xFFF3F3F6), muted = Color(0xFFA5A8B4),
    accent = Color(0xFFB53E0C), accentInk = Color(0xFFFF9A66), danger = Color(0xFFFF9D92),
)

@OptIn(ExperimentalTextApi::class)
private fun weight(weight: Int) = Font(
    R.font.figtree, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val Figtree = FontFamily(weight(400), weight(500), weight(600), weight(700))

private val LocalColors = staticCompositionLocalOf { LightColors }

object Yiu {
    val colors: YiuColors @Composable get() = LocalColors.current

    /** Text in the shared design is a size, a line height and a weight. */
    fun text(size: Int, line: Int, weight: Int = 400, spacing: TextUnit = 0.sp) = TextStyle(
        fontFamily = Figtree, fontSize = size.sp, lineHeight = line.sp,
        fontWeight = FontWeight(weight), letterSpacing = spacing,
    )

    val title = text(34, 40, 500, (-0.8).sp)
    val heading = text(21, 26, 600)
    val section = text(16, 22, 600)
    val row = text(17, 22, 600)
    val body = text(16, 23)
    val second = text(14, 19)
    val button = text(15, 20, 600)
}

@Composable
fun YiuTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) DarkColors else LightColors
    CompositionLocalProvider(
        LocalColors provides colors, LocalIndication provides Press,
        LocalTextSelectionColors provides TextSelectionColors(colors.accentInk, colors.accentInk.copy(alpha = .3f)), content = content,
    )
}

/** Text that is large already, or has little room, grows only a little with the text size of the phone. */
@Composable
fun TextStyle.capped(most: Float = 1.15f): TextStyle {
    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val part = scale.coerceIn(.85f, most) / scale
    return if (part == 1f) this else copy(fontSize = fontSize * part, lineHeight = lineHeight * part, letterSpacing = letterSpacing * part)
}
