package org.yiuos.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import org.yiuos.shared.*

/** The page above, the bar below. If the bar lies [over] the page, it can slide [away] without moving the page. */
@Composable internal fun BarLayout(over: Boolean, away: Boolean, modifier: Modifier, onBar: (Int) -> Unit, bar: @Composable () -> Unit, page: @Composable () -> Unit) { val gone = animateFloatAsState(if (over && away) 1f else 0f, tween(if (away) Motion.QUICK else Motion.SCREEN, easing = Motion.settle), label = "bar")
    Layout({ Box { page() }; Box { bar() } }, modifier) { (a, b), room -> val foot = b.measure(room.copy(minWidth = 0, minHeight = 0)); val main = a.measure(room.copy(minHeight = 0, maxHeight = (room.maxHeight - if (over) 0 else foot.height).coerceAtLeast(0)).let { it.copy(minHeight = it.maxHeight, minWidth = it.maxWidth) }); onBar(foot.height)
        layout(room.maxWidth, room.maxHeight) { main.place(0, 0); foot.placeWithLayer(0, room.maxHeight - foot.height) { translationY = gone.value * foot.height } } } }

/** Holding the bar opens [onHold]. Swiping it goes to the page beside this one, or up to all pages. */
@Composable internal fun Modifier.barMoves(swipe: Boolean, onHold: () -> Unit, onSide: (Int) -> Boolean, onUp: () -> Unit): Modifier { val shift = remember { Animatable(0f) }; val scope = rememberCoroutineScope(); val hold by rememberUpdatedState(onHold); val side by rememberUpdatedState(onSide); val up by rememberUpdatedState(onUp)
    return graphicsLayer { translationX = shift.value }.pointerInput(swipe) { val far = 56.dp.toPx(); val slop = viewConfiguration.touchSlop
        awaitEachGesture { val down = awaitFirstDown(false, PointerEventPass.Initial); var way = Offset.Zero; var ended = false
            try { withTimeout(viewConfiguration.longPressTimeoutMillis) { while (true) { val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }; if (c == null || !c.pressed) { ended = true; break }; way += c.positionChange(); if (way.getDistance() > slop) break } } } catch (_: PointerEventTimeoutCancellationException) { hold(); do { val e = awaitPointerEvent(PointerEventPass.Initial); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed }); return@awaitEachGesture }
            if (ended || !swipe) return@awaitEachGesture
            while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); val c = e.changes.firstOrNull { it.id == down.id } ?: break; way += c.positionChange(); e.changes.forEach { it.consume() }; if (!c.pressed) { if (abs(way.x) > far && abs(way.x) > abs(way.y) * 1.5f) side(if (way.x < 0) 1 else -1) else if (way.y < -far && -way.y > abs(way.x)) up(); break }; if (abs(way.x) > abs(way.y)) { val x = way.x * .3f; scope.launch { shift.snapTo(x) } } }
            scope.launch { shift.animateTo(0f, tween(Motion.QUICK)) } } } }

/** The number of open pages in its little frame. */
@Composable internal fun PagesButton(page: Page, size: Dp = 54.dp) { val stage = LocalStage.current; val n = maxOf(1, stage.model.some.size); Box(Modifier.size(size).tapped(CircleShape, Color.Transparent) { toPages(stage, page) }.semantics { contentDescription = "Open pages, $n" }, Alignment.Center) { Box(Modifier.size(24.dp).border(2.dp, Yiu.colors.ink, RoundedCornerShape(8.dp)), Alignment.Center) { Label(if (n > 99) "∞" else "$n", Yiu.text(12, 14, 700).capped(1f), lines = 1) } } }
internal fun toPages(stage: Stage, page: Page) { if (page.trouble == null && page.part == 100) page.frame?.picture { if (it != null) page.picture = it }; stage.go("tabs") }

@Composable internal fun ToolButton(tool: Tool, page: Page, back: () -> Unit, find: () -> Unit) { val stage = LocalStage.current; val model = stage.model; when (tool) {
    Tool.Back -> Plain(tool.symbol, "Back", !page.empty, 54.dp, onClick = back); Tool.Forward -> Plain(tool.symbol, "Forward", page.forward && !page.empty, 54.dp) { page.trouble = null; page.frame?.forward() }
    Tool.Extensions -> ExtrasButton(page); Tool.Pages -> PagesButton(page); Tool.Menu -> Plain(tool.symbol, "Menu", size = 54.dp) { stage.sheet(Asked.Menu) }
    Tool.Home -> Plain(tool.symbol, "First page", !page.empty, 54.dp) { model.home() }; Tool.Search -> Plain(tool.symbol, "Search", size = 54.dp) { stage.go("search") }; Tool.New -> Plain(tool.symbol, "New page", size = 54.dp) { model.fresh() }
    Tool.Saved -> Plain(tool.symbol, "Bookmarks", size = 54.dp) { stage.go("saved Bookmarks") }; Tool.Find -> Plain(tool.symbol, "Find on this page", !page.empty && page.trouble == null, 54.dp, onClick = find); Tool.Share -> Plain(tool.symbol, "Share", !page.empty && page.kept == null, 54.dp) { stage.outside.share(model.link(page.link), page.shown) } } }

/** Moves and changes the buttons of the bar. */
@Composable internal fun BarSheet() { val stage = LocalStage.current; val model = stage.model; val look = model.options.look; var of by remember { mutableStateOf<Tool?>(null) }
    val from = of; if (from != null) { SheetTitle("Instead of ${from.shown}"); val all = Tool.entries.filter { it != from }; all.forEachIndexed { i, t -> MenuRow(t.symbol, t.shown, i == all.lastIndex, second = if (t in look.tools) "Changes places" else "") { model.look { it.change(from, t) }; of = null } }; return }
    SheetTitle("The buttons of the bar"); Label("From left to right. Tap one to take another.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 6.dp)); val count = listOf("Five" to 5, "Four" to 4, "Only the address" to 0); Choices("", "", count, look.tools.size) { n -> model.look { it.with(n) } }
    look.tools.forEachIndexed { i, t -> Row(Modifier.fillMaxWidth().rowLine(i == look.tools.lastIndex).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) { Row(Modifier.weight(1f).heightIn(min = 56.dp).clickable(enabled = t != Tool.Menu, role = Role.Button) { of = t }, Arrangement.spacedBy(15.dp), Alignment.CenterVertically) { Symbol(t.symbol); Label(t.shown, Yiu.row) }; Plain(Symbols.Up, "${t.shown} more to the left", i > 0, big = 20.dp) { model.look { it.move(t, -1) } }; Plain(Symbols.Expand, "${t.shown} more to the right", i < look.tools.lastIndex, big = 20.dp) { model.look { it.move(t, 1) } } } }
    if (look.tools.isEmpty()) Small("Open pages and the menu stand beside the address.", Modifier.padding(vertical = 12.dp)) }
