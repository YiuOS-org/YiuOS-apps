package org.yiuos.shared

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize

/** Two fingers make it bigger, a double tap too. [down] moves what is below by hand while it is big. */
@Composable
fun Zoom(modifier: Modifier = Modifier, down: (Float) -> Unit = {}, tap: (() -> Unit)? = null, /** With hands off, one finger belongs to what is inside. */ free: Boolean = false, content: @Composable () -> Unit) {
    val now by rememberUpdatedState(tap); var scale by remember { mutableFloatStateOf(1f) }; var x by remember { mutableFloatStateOf(0f) }; var y by remember { mutableFloatStateOf(0f) }; var size by remember { mutableStateOf(IntSize.Zero) }
    fun put(new: Float, dx: Float, dy: Float) { scale = new.coerceIn(1f, 6f); val wide = size.width * (scale - 1) / 2; val high = size.height * (scale - 1) / 2; x = (x + dx).coerceIn(-wide, wide); val to = y + dy; y = to.coerceIn(-high, high); if (to != y) down((y - to) / scale) }
    Box(modifier.clipToBounds().onSizeChanged { size = it }.pointerInput(free, tap != null) { if (!free) detectTapGestures(onTap = { now?.invoke() }, onDoubleTap = { if (scale > 1f) { scale = 1f; x = 0f; y = 0f } else put(2.5f, (size.width / 2 - it.x) * 1.5f, (size.height / 2 - it.y) * 1.5f) }) }.pointerInput(free) {
        awaitEachGesture { awaitFirstDown(false); do { val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); if (event.changes.size > 1 || scale > 1f && !free) { val pan = event.calculatePan(); put(scale * event.calculateZoom(), pan.x, pan.y); if (event.changes.size > 1 || pan.getDistance() > 2f) event.changes.forEach { it.consume() } } } while (event.changes.any { it.pressed }) }
    }.graphicsLayer { scaleX = scale; scaleY = scale; translationX = x; translationY = y }) { content() }
}
