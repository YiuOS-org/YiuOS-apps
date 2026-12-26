package org.yiuos.shared

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** A round handle on a line, for whole numbers. [said] is what a screen reader says for the value. */
@Composable
fun Slider(value: Int, range: IntRange, name: String, modifier: Modifier = Modifier, step: Int = 1, said: String = "$value", onChange: (Int) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val now by rememberUpdatedState(value)
    val (accent, track) = Yiu.colors.accent to Yiu.colors.control
    fun to(part: Float) {
        val new = (range.first + ((range.last - range.first) * part.coerceIn(0f, 1f) / step).roundToInt() * step).coerceIn(range)
        if (new != now) change(new)
    }
    Canvas(
        modifier.fillMaxWidth().heightIn(min = 48.dp).pointerInput(range, step) {
            val edge = 12.dp.toPx()
            fun part(x: Float) = (x - edge) / (size.width - 2 * edge)
            // Moving up or down still scrolls the screen behind it.
            awaitEachGesture {
                val down = awaitFirstDown()
                val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { move, _ -> move.consume() }
                if (drag == null) { if (currentEvent.changes.none { it.pressed || it.isConsumed }) to(part(down.position.x)); return@awaitEachGesture }
                to(part(drag.position.x))
                horizontalDrag(drag.id) { it.consume(); to(part(it.position.x)) }
            }
        }.semantics {
            contentDescription = name
            stateDescription = said
            setProgress { target -> to((target - range.first) / (range.last - range.first)); true }
        }.progressSemantics(value.toFloat(), range.first.toFloat()..range.last.toFloat(), (range.last - range.first) / step - 1),
    ) {
        val edge = 12.dp.toPx()
        val at = edge + (size.width - 2 * edge) * (value - range.first) / (range.last - range.first)
        val high = 6.dp.toPx()
        val top = (size.height - high) / 2
        drawRoundRect(track, Offset(edge / 2, top), Size(size.width - edge, high), CornerRadius(high))
        drawRoundRect(accent, Offset(edge / 2, top), Size(at - edge / 2, high), CornerRadius(high))
        drawCircle(accent, 12.dp.toPx(), Offset(at, size.height / 2))
        drawCircle(Color.White, 5.dp.toPx(), Offset(at, size.height / 2))
    }
}
