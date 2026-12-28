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
import android.content.Context
import android.graphics.Typeface
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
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

/** Figtree in one thickness. Letters it does not have, like Greek, come from Android in the same thickness. */
@OptIn(ExperimentalTextApi::class)
private class Cut(override val weight: FontWeight) : AndroidFont(FontLoadingStrategy.Blocking, Cutter, FontVariation.Settings()) {
    override val style = FontStyle.Normal
    override fun equals(other: Any?) = other is Cut && other.weight == weight
    override fun hashCode() = weight.hashCode()
}
private object Cutter : AndroidFont.TypefaceLoader {
    override fun loadBlocking(context: Context, font: AndroidFont): Typeface {
        val thick = font.weight.weight
        val file = android.graphics.fonts.Font.Builder(context.resources, R.font.figtree).setWeight(thick).setFontVariationSettings("'wght' $thick").build()
        return Typeface.CustomFallbackBuilder(android.graphics.fonts.FontFamily.Builder(file).build()).setStyle(android.graphics.fonts.FontStyle(thick, android.graphics.fonts.FontStyle.FONT_SLANT_UPRIGHT)).setSystemFallback("sans-serif").build()
    }
    override suspend fun awaitLoad(context: Context, font: AndroidFont) = loadBlocking(context, font)
}
private fun weight(weight: Int) = Cut(FontWeight(weight))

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
fun YiuTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) = YiuTheme(if (dark) DarkColors else LightColors, content)

/** The same with other colours, for a part of an app that must look different. */
@Composable
fun YiuTheme(colors: YiuColors, content: @Composable () -> Unit) {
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
