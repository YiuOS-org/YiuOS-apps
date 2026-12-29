package org.yiuos.shared

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** A screen or sheet that is on its way out takes no more taps. */
@Composable
fun Modifier.onlyWhile(there: () -> Boolean): Modifier {
    val now by rememberUpdatedState(there)
    return pointerInput(Unit) {
        awaitPointerEventScope { while (true) { val event = awaitPointerEvent(PointerEventPass.Initial); if (!now()) event.changes.forEach { it.consume() } } }
    }
}

/** True while a sheet is open, so a bar that floats over the page can go away. */
val LocalCovered = staticCompositionLocalOf<MutableState<Boolean>?> { null }

/** A card that comes from the bottom while [sheet] says which one. */
@Composable
fun <T : Any> Sheets(sheet: T?, close: () -> Unit, content: @Composable ColumnScope.(T) -> Unit) {
    // It is made anew with each card, so that it comes before the handlers of the screen behind it.
    if (sheet != null) BackHandler(onBack = close)
    val covered = LocalCovered.current
    if (covered != null && sheet != null) DisposableEffect(Unit) { covered.value = true; onDispose { covered.value = false } }
    AnimatedVisibility(sheet != null, enter = fadeIn(tween(Motion.QUICK)), exit = fadeOut(tween(200)), label = "ground") { Box(Modifier.fillMaxSize()) { Scrim(close) } }
    val now by rememberUpdatedState(sheet)
    AnimatedContent(sheet, Modifier.fillMaxSize(), transitionSpec = { Motion.sheetIn togetherWith Motion.sheetOut using null }, contentAlignment = Alignment.BottomCenter, label = "sheet") { shown ->
        Box(Modifier.fillMaxSize()) {
            if (shown != null) Column(
                Modifier.align(Alignment.BottomCenter).onlyWhile { now == shown }.windowInsetsPadding(WindowInsets.statusBars).widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                    .background(Yiu.colors.surface).clickable(remember { MutableInteractionSource() }, null) {}.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                    .verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 20.dp),
            ) { content(shown) }
        }
    }
}

@Composable
fun SheetTitle(text: String) = Label(text, Yiu.heading, modifier = Modifier.padding(bottom = 8.dp).semantics { heading() }, lines = 2)

@Composable
fun MenuRow(symbol: Symbols, text: String, last: Boolean = false, color: Color = Yiu.colors.ink, second: String = "", onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().rowLine(last).clickable(role = Role.Button, onClick = onClick).heightIn(min = 54.dp), Arrangement.spacedBy(15.dp), Alignment.CenterVertically,
) { Symbol(symbol, color = color); if (second.isEmpty()) Label(text, Yiu.row, color) else Column(Modifier.weight(1f).padding(vertical = 5.dp)) { Label(text, Yiu.row, color); Label(second, Yiu.second, Yiu.colors.muted) } }
