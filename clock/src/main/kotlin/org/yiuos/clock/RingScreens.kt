package org.yiuos.clock

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Shadow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.yiuos.shared.*
import kotlin.random.Random

private val Shade = Color(0xFF180E24).copy(alpha = .92f)
private fun TextStyle.shaded() = copy(shadow = Shadow(Color.Black.copy(alpha = .75f), Offset(0f, 2f), 14f))

/** The picture behind an alarm. Rain, snow and clouds are drawn over it. Nothing here moves. */
@Composable
fun ScenePicture(scene: Scene, photo: ImageBitmap?, sky: Sky?) = Box(Modifier.fillMaxSize().background(Night)) {
    val picture = when (scene) { Scene.Dunes -> R.drawable.scene_dunes; Scene.Sea -> R.drawable.scene_sea; Scene.Night -> R.drawable.scene_night; else -> null }
    if (scene == Scene.Own && photo != null) Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    else if (picture != null) Image(painterResource(picture), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    if (scene == Scene.Dunes || scene == Scene.Sea) Canvas(Modifier.fillMaxSize()) {
        val rain = sky == Sky.Rain || sky == Sky.Storm
        if (rain || sky == Sky.Cloudy || sky == Sky.Fog || sky == Sky.Snow) drawRect(if (sky == Sky.Fog || sky == Sky.Snow) Color(0xFF8890A6) else Color(0xFF29324A), alpha = if (sky == Sky.Cloudy) .3f else .48f)
        val by = Random(5)
        if (rain) repeat(110) { val at = Offset(by.nextFloat() * size.width, by.nextFloat() * size.height); drawLine(Color.White, at, at + Offset(-5.dp.toPx(), 17.dp.toPx()), 1.2.dp.toPx(), StrokeCap.Round, alpha = .16f + by.nextFloat() * .2f) }
        if (sky == Sky.Snow) repeat(120) { drawCircle(Color.White, (1 + by.nextFloat() * 2.4f).dp.toPx(), Offset(by.nextFloat() * size.width, by.nextFloat() * size.height), .35f + by.nextFloat() * .5f) }
    }
    // Words stay readable over every photo.
    if (scene == Scene.Own) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .45f), Color.Black.copy(alpha = .1f)))))
}

private sealed interface Face {
    class Rings(val ring: Ring) : Face
    class Waits(val at: Long) : Face
    object Over : Face
    class Time(val timers: List<Timer>) : Face
}

/** What shows when an alarm or a timer rings. [gone] closes it. */
@Composable
fun RingScreen(model: ClockModel, photo: ImageBitmap?, h24: Boolean, gone: () -> Unit) {
    val ring = model.ring
    var last by remember { mutableStateOf(ring) }
    if (ring != null) last = ring
    val alarm = remember(last) { last?.alarms?.firstOrNull()?.let(model::find) }
    val waits = last?.alarms?.mapNotNull(model::snoozed)?.minByOrNull { it.at }
    val done = model.done
    val face = when { ring != null -> Face.Rings(ring); done.isNotEmpty() -> Face.Time(done); waits != null -> Face.Waits(waits.at); else -> Face.Over }
    if (face == Face.Over) LaunchedEffect(Unit) { delay(if (last == null) 0 else 3500); gone() }
    val weather = model.weather["here"]
    Box(Modifier.fillMaxSize()) {
        if (last == null) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF46386F), Color(0xFF17101F))))) else ScenePicture(alarm?.scene ?: Scene.Dunes, photo, weather?.sky)
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.fillMaxHeight(.07f))
            val now = remember(face is Face.Rings, face is Face.Time) { model.now() }
            Column(Modifier.weight(1f).appear(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (last != null) {
                    OneLine(Say.day(now.toLocalDate()), Yiu.text(19, 26, 600).shaded(), Color.White)
                    OneLine(Say.time(now, h24), digits(92, 100).shaded(), Color.White)
                    val name = last?.name.orEmpty()
                    if (name.isNotEmpty()) Label(name, Yiu.text(24, 32, 600).shaded(), Color.White, align = TextAlign.Center, lines = 3)
                    val snoozes = ring?.snoozes ?: 0
                    val line = listOfNotNull(weather?.let { "${it.sky.title}, ${it.degrees}" }, when { ring == null || snoozes == 0 -> null; snoozes < 0 -> "You can snooze as often as you like"; snoozes == 1 -> "You can snooze once more"; else -> "You can snooze $snoozes times" }).joinToString(". ")
                    if (line.isNotEmpty()) Label(line, Yiu.text(17, 24, 500).shaded(), Color.White, Modifier.padding(top = 8.dp), align = TextAlign.Center)
                } else done.firstOrNull()?.let {
                    Symbol(Symbols.Sand, 56.dp, Color.White, Modifier.pop()); Spacer(Modifier.height(18.dp))
                    Label(done.joinToString(" and ") { one -> one.name }, Yiu.text(40, 46, 500).shaded(), Color.White, align = TextAlign.Center, lines = 3)
                    Label("Time is up", Yiu.text(19, 26, 600).shaded(), Color.White, Modifier.padding(top = 8.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            AnimatedContent(face, transitionSpec = { fadeIn(tween(Motion.QUICK)) + scaleIn(Motion.soft(), .96f) togetherWith fadeOut(tween(90)) using null }, contentKey = { it::class }, contentAlignment = Alignment.BottomCenter, label = "ring") { shown ->
                Column(Modifier.widthIn(max = 460.dp).padding(bottom = 28.dp).onlyWhile { shown::class == face::class }, Arrangement.spacedBy(12.dp)) {
                    when (shown) {
                        is Face.Rings -> {
                            if (shown.ring.snoozes != 0) Panel({ model.snooze() }) { Label("Snooze", Yiu.text(28, 34, 600), Dark, align = TextAlign.Center); Label("Rings again in ${alarm?.every ?: 5} minutes", Yiu.body, Grey, align = TextAlign.Center) }
                            Stop(model.state.options.slide) { model.stop() }
                        }
                        is Face.Waits -> {
                            Panel(null) {
                                var left by remember { mutableLongStateOf(shown.at - model.now().toInstant().toEpochMilli()) }
                                LaunchedEffect(shown.at) { while (left > 0) { delay(left % 1000 + 5); left = shown.at - model.now().toInstant().toEpochMilli() } }
                                Label(((left.coerceAtLeast(0) + 999) / 1000).let { "${it / 60}:${"%02d".format(it % 60)}" }, digits(44, 50), Dark); Label("until it rings again", Yiu.body, Grey, align = TextAlign.Center)
                            }
                            Stop(false) { last?.alarms?.forEach(model::unsnooze) }
                        }
                        is Face.Time -> { Panel({ model.done.forEach { model.more(it.id) }; gone() }) { Label("1 more minute", Yiu.text(28, 34, 600), Dark, align = TextAlign.Center) }; Stop(false) { model.stopTimers(); gone() } }
                        Face.Over -> Panel(null) {
                            Label(when (now.hour) { in 4..11 -> "Good morning"; in 12..17 -> "Good afternoon"; else -> "Good evening" }, Yiu.text(28, 34, 600), Dark, align = TextAlign.Center)
                            val next = remember { model.next() }
                            Label(if (next == null) "No more alarms" else "Next: ${Say.time(next.at, h24)}${model.find(next.alarm)?.name?.takeIf { it.isNotBlank() }?.let { ", $it" }.orEmpty()}", Yiu.body, Grey, align = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

private val Dark = Color(0xFF17181D)
private val Grey = Color(0xFF5D606B)

@Composable
private fun Panel(onClick: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().heightIn(min = 132.dp).then(if (onClick != null) Modifier.tapped(RoundedCornerShape(44.dp), Color.White, onClick = onClick) else Modifier.background(Color.White, RoundedCornerShape(44.dp))).padding(16.dp), Arrangement.Center, Alignment.CenterHorizontally, content,
)

@Composable
private fun Stop(slide: Boolean, stop: () -> Unit) {
    if (!slide) return Box(Modifier.fillMaxWidth().heightIn(min = 64.dp).tapped(CircleShape, Shade, onClick = stop), Alignment.Center) { Label("Stop", Yiu.text(20, 26, 600), Color.White) }
    val at = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var wide by remember { mutableIntStateOf(0) }
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(72.dp).clip(CircleShape).background(Shade).onSizeChanged { wide = it.width }.pointerInput(Unit) {
            val room = { wide - 72.dp.toPx() }
            detectHorizontalDragGestures(onDragEnd = { if (at.value > room() * .7f) stop() else scope.launch { at.animateTo(0f, Motion.bouncy()) } }, onDragCancel = { scope.launch { at.animateTo(0f, Motion.bouncy()) } }) { change, by ->
                change.consume(); scope.launch { at.snapTo((at.value + by).coerceIn(0f, room())) }
            }
        }.semantics(true) { contentDescription = "Slide to stop"; onClick("Stop") { stop(); true } },
        Alignment.CenterStart,
    ) {
        Label("Slide to stop", Yiu.text(20, 26, 600), Color.White, Modifier.align(Alignment.Center).padding(start = 40.dp).graphicsLayer { alpha = 1 - at.value / size.width.coerceAtLeast(1f) }, 1)
        Box(Modifier.padding(6.dp).graphicsLayer { translationX = at.value }.size(60.dp).background(Color.White, CircleShape), Alignment.Center) { Symbol(Symbols.Forward, 26.dp, Dark) }
    }
}

/** A slow sunrise before the wake-up alarm. [part] goes from 0 to 1 in ten minutes. */
@Composable
fun LightScreen(part: () -> Float) = Canvas(Modifier.fillMaxSize()) {
    val now = part().coerceIn(0f, 1f)
    drawRect(Color(0xFF120B1C))
    drawRect(Brush.verticalGradient(listOf(Color(0xFF6A4A8E), Color(0xFFF08A4B), Color(0xFFFFE3A8)), startY = size.height * (.9f - now * .9f), endY = size.height * (1.7f - now * .7f)), alpha = now)
    drawCircle(Color(0xFFFFF4D6), size.width * (.12f + now * .2f), Offset(center.x, size.height * (1.1f - now * .55f)), alpha = (now * 1.4f).coerceAtMost(1f))
}
