package org.yiuos.home

import android.graphics.Bitmap
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.yiuos.shared.*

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

/** All apps from A to Z, with a bar that shows only one colour. */
@Composable
internal fun DrawerView(onTop: Boolean) {
    val stage = LocalStage.current
    val model = stage.model
    LaunchedEffect(model.look) { model.findShades() }
    var picked by remember { mutableStateOf<Shade?>(null) }
    val shades = model.shades
    val there = remember(shades, model.apps) { Shade.entries.filter { shade -> model.apps.keys.any { shades[it] == shade } } }
    // The last app of a colour may be gone.
    val shade = picked?.takeIf { it in there }
    val apps = remember(model.apps, shades, shade) { model.apps.values.sortedBy { Search.plain(it.name) }.filter { shade == null || shades[it.id] == shade } }
    val grid = rememberLazyGridState()
    LaunchedEffect(shade) { grid.scrollToItem(0) }
    // Every opening starts with all apps, at the top.
    LaunchedEffect(model.over == null) { if (model.over == null) { delay(250); picked = null; grid.scrollToItem(0) } }

    // Pulling down at the top closes the drawer.
    var way by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(model.over == Over.Drawer) { if (model.over == Over.Drawer) way = 0f }
    val far = with(LocalDensity.current) { 70.dp.toPx() }
    val pull = remember(model) {
        object : NestedScrollConnection {
            // The drawer follows the finger down, and up again.
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || way <= 0f || available.y >= 0f) return Offset.Zero
                val take = available.y.coerceAtLeast(-way)
                way += take
                return Offset(0f, take)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && consumed.y == 0f && available.y > 0f) { way += available.y; return available }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (way <= 0f) return Velocity.Zero
                if ((way > far || available.y > 1500f) && model.over == Over.Drawer) model.over = null
                else animate(way, 0f, animationSpec = Motion.soft()) { value, _ -> way = value.coerceAtLeast(0f) }
                return available
            }
        }
    }
    val gap = if (LocalConfiguration.current.screenHeightDp < 700) 14.dp else 22.dp

    Column(
        Modifier.untouchable().fillMaxSize().graphicsLayer { translationY = way * .7f }.then(if (onTop) Modifier else Modifier.clearAndSetSemantics { }).background(Yiu.colors.background)
            .clickable(remember { MutableInteractionSource() }, null) {}.safeDrawingPadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 16.dp, top = 8.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                Label(shade?.name ?: "Apps", Yiu.title, modifier = Modifier.alignByBaseline().semantics { heading() }, lines = 1)
                if (shade != null) Label("${apps.size} ${if (apps.size == 1) "app" else "apps"}", Yiu.text(15, 21), Yiu.colors.muted, Modifier.alignByBaseline())
            }
            if (shade != null) RoundButton(Symbols.Close, "Show all apps") { picked = null }
            else RoundButton(Symbols.Search, "Search") { model.over = Over.Searching }
        }
        LazyVerticalGrid(
            GridCells.Fixed(4), Modifier.weight(1f).fillMaxWidth().nestedScroll(pull), grid,
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            items(apps, { it.id }) { app -> Spotted('a', app.id, 0, 0, Modifier.animateItem(tween(Motion.QUICK), Motion.soft(), tween(90))) { ItemView(AppItem(app.id), 'a') } }
        }
        if (there.isNotEmpty()) Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp).height(60.dp).clip(CircleShape).background(Yiu.colors.surface).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (one in there) Box(
                Modifier.weight(1f).fillMaxHeight().selectable(one == shade, remember { MutableInteractionSource() }, null, role = Role.Button) { picked = if (one == shade) null else one }
                    .semantics { contentDescription = "${one.name} apps" },
                Alignment.Center,
            ) {
                // The chosen dot shrinks into a ring.
                val part = animateFloatAsState(if (one == shade) 1f else 0f, Motion.bouncy(), label = "dot")
                val ink = Yiu.colors.ink
                Canvas(Modifier.size(38.dp)) {
                    val now = part.value
                    drawCircle(one.color, (15 - 2 * now).dp.toPx())
                    if (now < .5f) drawCircle(Color(0x2E000000), 14.5.dp.toPx(), style = Stroke(1.dp.toPx()))
                    if (now > .02f) drawCircle(ink, (13 + 4.5f * now).dp.toPx(), alpha = now.coerceIn(0f, 1f), style = Stroke(3.dp.toPx()))
                }
            }
        }
    }
}
