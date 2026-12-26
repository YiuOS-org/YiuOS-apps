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
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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

/** All apps from A to Z, with a bar that shows only one colour. */
@Composable
internal fun DrawerView(onTop: Boolean) {
    val stage = LocalStage.current
    val model = stage.model
    LaunchedEffect(model.look) { model.findShades() }
    var picked by remember { mutableStateOf<Shade?>(null) }
    val shades = model.shades
    val settings = model.settings
    val there = remember(shades, model.apps, settings.secret, settings.colours) { if (!settings.colours) emptyList() else Shade.entries.filter { shade -> model.apps.keys.any { shades[it] == shade && it !in settings.secret } } }
    // The last app of a colour may be gone.
    val shade = picked?.takeIf { it in there }
    // The order changes only while the drawer is closed.
    var counts by remember { mutableStateOf(model.counts) }
    LaunchedEffect(model.over == null, model.counts) { if (model.over == null) counts = model.counts }
    val apps = remember(model.apps, shades, shade, settings, counts) { Drawers.sorted(model.apps.values, settings, counts).filter { shade == null || shades[it.id] == shade } }
    val most = remember(model.apps, shade, settings, counts) { if (shade != null || !settings.most || settings.order == Order.Most) emptyList() else Drawers.most(model.apps.values, settings, counts).take(settings.drawerColumns) }
    val columns = settings.drawerColumns
    val size = when (columns) { 4 -> 60; 5 -> 54; else -> 46 }.dp
    val clear = settings.seeThrough
    val ink = if (clear) Color.White else Yiu.colors.ink
    val card = if (clear) Color(0x33FFFFFF) else Yiu.colors.surface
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
        Modifier.untouchable().fillMaxSize().graphicsLayer { translationY = way * .7f }.then(if (onTop) Modifier else Modifier.clearAndSetSemantics { }).background(if (clear) Color(0xB30C0D11) else Yiu.colors.background)
            .clickable(remember { MutableInteractionSource() }, null) {}.safeDrawingPadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 16.dp, top = 8.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                Label(shade?.name ?: "Apps", Yiu.title, ink, modifier = Modifier.alignByBaseline().semantics { heading() }, lines = 1)
                if (shade != null) Label("${apps.size} ${if (apps.size == 1) "app" else "apps"}", Yiu.text(15, 21), if (clear) Color(0xFFD5D6DE) else Yiu.colors.muted, Modifier.alignByBaseline())
            }
            if (shade != null) RoundButton(Symbols.Close, "Show all apps", if (clear) card else Yiu.colors.control, ink) { picked = null }
            else RoundButton(Symbols.Search, "Search", if (clear) card else Yiu.colors.control, ink) { model.over = Over.Searching }
        }
        @Composable fun one(app: Entry, kind: Char, modifier: Modifier) = Spotted(kind, app.id, 0, 0, modifier) { ItemView(AppItem(app.id), 'a', settings.drawerNames, size, ink) }
        @Composable fun top() {
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp).clip(CardShape).background(card).padding(vertical = 12.dp)) {
                for (app in most) key(app.id) { one(app, 'a', Modifier.weight(1f)) }
                repeat(columns - most.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (settings.sideways) BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().nestedScroll(pull)) {
            val row = size + (if (settings.drawerNames) 26.dp else 0.dp) + gap
            val rows = (maxHeight / row).toInt().coerceAtLeast(1)
            val first = if (most.isEmpty()) 0 else 1
            // The apps that are used most take a row of the first page.
            val pages = remember(apps, rows, columns, first) { val head = apps.take((rows - first).coerceAtLeast(1) * columns); listOf(head) + apps.drop(head.size).chunked(rows * columns) }
            val pager = rememberPagerState { pages.size }
            LaunchedEffect(shade, model.over == null) { pager.scrollToPage(0) }
            HorizontalPager(pager, Modifier.fillMaxSize().verticalScroll(rememberScrollState()).height(maxHeight)) { index ->
                Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                    if (index == 0 && most.isNotEmpty()) top()
                    for (line in pages.getOrNull(index).orEmpty().chunked(columns)) Row(Modifier.height(row)) {
                        for (app in line) key(app.id) { one(app, 'a', Modifier.weight(1f)) }
                        repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            if (pages.size > 1) Label("${pager.currentPage + 1} of ${pages.size}", Yiu.second, if (clear) Color.White else Yiu.colors.muted, Modifier.align(Alignment.BottomCenter))
        } else LazyVerticalGrid(
            GridCells.Fixed(columns), Modifier.weight(1f).fillMaxWidth().nestedScroll(pull), grid,
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            if (most.isNotEmpty()) item("most", { GridItemSpan(maxLineSpan) }) { Box(Modifier.semantics { contentDescription = "Apps you use most" }) { top() } }
            items(apps, { it.id }) { app -> one(app, 'a', Modifier.animateItem(tween(Motion.QUICK), Motion.soft(), tween(90))) }
        }
        if (there.isNotEmpty()) Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp).height(60.dp).clip(CircleShape).background(card).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (one in there) Box(
                Modifier.weight(1f).fillMaxHeight().selectable(one == shade, remember { MutableInteractionSource() }, null, role = Role.Button) { picked = if (one == shade) null else one }
                    .semantics { contentDescription = "${one.name} apps" },
                Alignment.Center,
            ) {
                // The chosen dot shrinks into a ring.
                val part = animateFloatAsState(if (one == shade) 1f else 0f, Motion.bouncy(), label = "dot")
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
