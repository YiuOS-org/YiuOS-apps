package org.yiuos.shared

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * How things move in every YiuOS app.
 *
 * Rules that keep it smooth on the Xperia XA1: only move, scale and fade (in a graphics layer or while drawing, so
 * nothing is measured again), at most two full screens at once, no blur, and nothing that moves without a reason.
 * When the person turns animations off in Android, Compose skips all of these too.
 */
object Motion {
    /** Starts fast and settles softly. */
    val settle = CubicBezierEasing(.2f, .8f, .2f, 1f)
    const val QUICK = 160
    const val SCREEN = 280

    fun <T> bouncy(): FiniteAnimationSpec<T> = spring(dampingRatio = .62f, stiffness = 520f)
    fun <T> soft(): FiniteAnimationSpec<T> = spring(dampingRatio = .86f, stiffness = 420f)

    private val slide = tween<IntOffset>(SCREEN, easing = settle)
    private fun appear(time: Int) = fadeIn(tween(time))
    private fun vanish(time: Int) = fadeOut(tween(time))

    /** A screen that is opened comes from the right, and goes back there. */
    fun screenIn(forward: Boolean): EnterTransition = slideInHorizontally(slide) { if (forward) it else -it / 4 } + appear(QUICK)
    fun screenOut(forward: Boolean): ExitTransition = slideOutHorizontally(slide) { if (forward) -it / 4 else it } + vanish(SCREEN)

    /** Tabs lie beside each other, so nothing slides in. */
    val tabIn: EnterTransition = appear(QUICK) + slideInVertically(slide) { it / 40 }
    val tabOut: ExitTransition = vanish(90)

    /** Things that come from the bottom. */
    val sheetIn: EnterTransition = slideInVertically(spring(dampingRatio = .88f, stiffness = 380f)) { it }
    val sheetOut: ExitTransition = slideOutVertically(tween(200, easing = CubicBezierEasing(.4f, 0f, 1f, 1f))) { it }
}

/** Makes a thing a little smaller for as long as a finger is on it. Goes before clip and background. */
@Composable
fun Modifier.bounce(touch: InteractionSource, to: Float = .95f): Modifier {
    val pressed by touch.collectIsPressedAsState()
    val size = animateFloatAsState(if (pressed) to else 1f, Motion.bouncy(), label = "bounce")
    return graphicsLayer { scaleX = size.value; scaleY = size.value }
}

/** A filled thing that can be tapped. */
@Composable
fun Modifier.tapped(shape: Shape, color: Color, role: Role = Role.Button, label: String? = null, onClick: () -> Unit): Modifier {
    val touch = remember { MutableInteractionSource() }
    return bounce(touch).clip(shape).background(color).clickable(touch, Press, role = role, onClickLabel = label, onClick = onClick)
}

/** Comes into view once, [place] after the things above it. It stays quiet when the person comes back to the screen. */
@Composable
fun Modifier.appear(place: Int = 0): Modifier {
    var done by rememberSaveable { mutableStateOf(false) }
    if (done) return this
    val part = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(place.coerceAtMost(8) * 35L)
        part.animateTo(1f, tween(Motion.SCREEN, easing = Motion.settle))
        done = true
    }
    return graphicsLayer {
        alpha = part.value
        translationY = (1 - part.value) * 18.dp.toPx()
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}

/** Grows from nothing with a small bounce, for example a badge. */
@Composable
fun Modifier.pop(): Modifier {
    val size = remember { Animatable(.3f) }
    LaunchedEffect(Unit) { size.animateTo(1f, Motion.bouncy()) }
    return graphicsLayer { scaleX = size.value; scaleY = size.value }
}

/** The soft shade under a finger. It fades in and out while drawing only. */
object Press : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 7

    private class Node(private val touch: InteractionSource) : Modifier.Node(), DrawModifierNode {
        private val shade = Animatable(0f)
        override fun onAttach() {
            coroutineScope.launch {
                touch.interactions.collect { now ->
                    val to = when (now) { is PressInteraction.Press -> .09f; is PressInteraction.Release, is PressInteraction.Cancel -> 0f; else -> return@collect }
                    launch { shade.animateTo(to, tween(if (to > 0) 60 else 220)) { invalidateDraw() } }
                }
            }
        }
        override fun ContentDrawScope.draw() {
            drawContent()
            if (shade.value > 0f) drawRect(Grey, alpha = shade.value)
        }
    }
    private val Grey = Color(0xFF7A7D88).copy(alpha = 1f)
}
