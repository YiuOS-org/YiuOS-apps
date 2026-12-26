package org.yiuos.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import org.yiuos.shared.*
import kotlin.math.abs
import kotlin.math.roundToInt

internal val Dark = Color(0xEB180E24)

/** What a person calls a thing. */
internal fun Stage.title(item: Item) = when (item) {
    is AppItem -> model.name(item.id)
    is Folder -> item.name
    is Widget -> when (item.kind) { "today" -> "Today"; "battery" -> "Battery"; else -> outside.title(item) }
    is Sticker -> item.picture
    is Words -> item.text
}

/** How small and how large a thing can become. */
private fun sizes(item: Item, room: Room) = when (item) { is Words -> 16..64; is Widget -> 100..(room.width - 16); is Folder -> 36..200; else -> 36..200 }

/** One page on which everything can be moved, sized and turned. */
@Composable
internal fun EditView(number: Int) {
    val stage = LocalStage.current
    val model = stage.model
    val layout = model.layout ?: return
    val room = model.room ?: return
    val page = layout.pages.getOrNull(number) ?: Page()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current.density
    var lines by remember { mutableStateOf(true) }
    var moving by remember { mutableStateOf(false) }
    var helpX by remember { mutableStateOf<Float?>(null) }
    var helpY by remember { mutableStateOf<Float?>(null) }
    /** Things on their way under the finger. They are kept in the layout once the finger is gone. */
    val live = remember { mutableStateMapOf<String, Thing>() }
    val now by rememberUpdatedState(page)
    val help by rememberUpdatedState(lines)
    // What was taken away, for example by "Undo", is not chosen any more.
    val picked = model.picked.filter { id -> page.things.any { it.id == id } }

    fun hit(at: Offset): Thing? = now.things.filter { it.placed }.lastOrNull { thing ->
        val box = room.box(thing)
        val x = at.x / density; val y = at.y / density
        // Small things are easier to hit than they look.
        val more = ((44 - (box.right - box.left)) / 2).coerceAtLeast(0f)
        x in box.left - more..box.right + more && y in box.top - more..box.bottom + more
    }
    fun nudge(id: String, x: Int, y: Int): Boolean {
        model.picked = listOf(id)
        model.step("nudge $id") { it.edit(id) { t -> if (t.locked) t else t.copy(x = (t.x + x * 4f / room.width).coerceIn(.02f, .98f), y = (t.y + y * 4f / room.height).coerceIn(.02f, .98f)) } }
        return true
    }

    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))) {
        val top = 60.dp
        // The page is a little smaller, so that the buttons above and below cover nothing.
        val part = ((maxHeight - top - 142.dp) / room.height.dp).coerceIn(.6f, .94f)
        // The panel covers the lower part. The page goes up until the chosen thing can be seen, and stays there while something moves.
        var panel by remember { mutableIntStateOf(0) }
        val low = picked.mapNotNull { id -> page.things.find { it.id == id }?.takeIf { it.placed } }.maxOfOrNull { room.box(it).bottom } ?: 0f
        val over = if (picked.isEmpty()) 0f else (top.value + low * part + 14 - (maxHeight.value - panel / density)).coerceAtLeast(0f)
        var up by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(over, moving) { if (!moving) up = over }
        val shift = animateFloatAsState(up, Motion.soft(), label = "shift")
        Box(
            Modifier.align(Alignment.TopCenter).graphicsLayer { translationY = -shift.value * density }.layout { it, limits ->
                val whole = it.measure(Constraints.fixed(room.width.dp.roundToPx(), room.height.dp.roundToPx()))
                layout(limits.maxWidth, whole.height) { whole.placeWithLayer((limits.maxWidth - whole.width) / 2, top.roundToPx()) { scaleX = part; scaleY = part; transformOrigin = TransformOrigin(.5f, 0f) } }
            }.drawBehind { drawRoundRect(Color(0x33FFFFFF), cornerRadius = CornerRadius(28.dp.toPx()), style = Stroke(1.5.dp.toPx())) },
        ) {
            val shown = page.copy(things = page.things.map { live[it.id] ?: it })
            // The things only show here. Taps on them belong to this screen.
            Box(Modifier.matchParentSize().clearAndSetSemantics { }) { PageView(shown, number, room, live = false) }
            Box(Modifier.matchParentSize().pointerInput(room) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val under = hit(down.position)
                    var moved = false
                    var two = false
                    var held = false
                    val held500 = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } != 1 || (event.changes[0].position - down.position).getDistance() > viewConfiguration.touchSlop) break
                        }
                        true
                    }
                    if (held500 == null && under != null) {
                        // Held things are chosen together.
                        held = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        model.picked = if (under.id in model.picked && model.picked.size > 1) model.picked - under.id else (model.picked - under.id) + under.id
                    }
                    val start = now.things.associateBy { it.id }
                    var pan = Offset.Zero
                    var zoom = 1f
                    var turn = 0f
                    var event = currentEvent
                    while (event.changes.any { it.pressed }) {
                        val fingers = event.changes.count { it.pressed }
                        if (fingers > 1) {
                            two = true
                            zoom *= event.calculateZoom(); turn += event.calculateRotation()
                            val one = model.picked.lastOrNull()?.let(start::get) ?: under
                            if (one != null && !one.locked) {
                                moving = true
                                if (model.picked.isEmpty()) model.picked = listOf(one.id)
                                live[one.id] = one.sized(room, zoom).copy(turn = snapped(one.turn + turn))
                            }
                        } else if (!two && under != null) {
                            pan += event.calculatePan()
                            if (moved || pan.getDistance() > viewConfiguration.touchSlop || (event.changes[0].position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                if (!moved) { moved = true; pan = event.changes[0].position - down.position; moving = true; if (under.id !in model.picked) model.picked = listOf(under.id) }
                                var dx = pan.x / density / room.width; var dy = pan.y / density / room.height
                                if (help) {
                                    val others = now.things.filter { it.id !in model.picked && it.placed }
                                    helpX = near(under.x + dx, others.map { it.x } + .5f, 6f / room.width)?.also { dx = it - under.x }
                                    helpY = near(under.y + dy, others.map { it.y }, 6f / room.height)?.also { dy = it - under.y }
                                }
                                for (id in model.picked) start[id]?.takeIf { !it.locked && it.placed }?.let { live[id] = it.copy(x = (it.x + dx).coerceIn(.02f, .98f), y = (it.y + dy).coerceIn(.02f, .98f)) }
                            }
                        }
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                        event = awaitPointerEvent()
                    }
                    if (live.isNotEmpty()) { val new = live.toMap(); model.step { l -> new.values.fold(l) { all, thing -> all.edit(thing.id) { thing } } } }
                    else if (!held && !moved && !two) model.picked = if (under == null) emptyList() else listOf(under.id)
                    live.clear(); moving = false; helpX = null; helpY = null
                }
            })
            for (thing in shown.things) if (thing.placed) key(thing.id) {
                val (wide, high) = room.size(thing)
                val on = thing.id in picked
                val name = stage.title(thing.item)
                Box(
                    Modifier.offset((thing.x * room.width - wide / 2 - 5).dp, (thing.y * room.height - high / 2 - 5).dp).size((wide + 10).dp, (high + 10).dp).graphicsLayer { rotationZ = thing.turn.toFloat() }
                        .then(if (on) Modifier.drawBehind { drawRoundRect(Color.White, cornerRadius = CornerRadius(minOf(size.width, size.height) * .26f), style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx())))) } else Modifier)
                        .onKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) false
                            else when (event.key) { Key.DirectionLeft -> nudge(thing.id, -1, 0); Key.DirectionRight -> nudge(thing.id, 1, 0); Key.DirectionUp -> nudge(thing.id, 0, -1); Key.DirectionDown -> nudge(thing.id, 0, 1); Key.Enter -> { model.picked = listOf(thing.id); true }; else -> false }
                        }.focusable().semantics {
                            contentDescription = "Move $name"
                            selected = on
                            onClick { model.picked = listOf(thing.id); true }
                            customActions = listOf("Left" to (-1 to 0), "Right" to (1 to 0), "Up" to (0 to -1), "Down" to (0 to 1)).map { (word, way) -> CustomAccessibilityAction("$word a little") { nudge(thing.id, way.first, way.second) } }
                        },
                ) {
                    if (thing.locked) Box(Modifier.align(Alignment.TopEnd).size(24.dp).clip(CircleShape).background(Color.White), Alignment.Center) { Symbol(Symbols.Lock, 14.dp, LightColors.ink) }
                }
            }
            Canvas(Modifier.matchParentSize()) {
                val dashes = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
                helpX?.let { drawLine(HelpLine, Offset(it * size.width, 0f), Offset(it * size.width, size.height), 2.dp.toPx(), pathEffect = dashes) }
                helpY?.let { drawLine(HelpLine, Offset(0f, it * size.height), Offset(size.width, it * size.height), 2.dp.toPx(), pathEffect = dashes) }
            }
        }

        // While something moves, nothing lies over the page.
        AnimatedVisibility(!moving, Modifier.fillMaxWidth(), fadeIn(tween(Motion.QUICK)), fadeOut(tween(90)), "top") {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Box(Modifier.graphicsLayer { alpha = if (model.steps > 0) 1f else .5f }) { RoundButton(Symbols.Undo, "Undo", Dark, Color.White) { model.undo() } }
                val color = if (lines) Color.White else Dark
                Row(
                    Modifier.height(48.dp).tapped(CircleShape, color, Role.Switch) { lines = !lines }.semantics { contentDescription = "Helping lines"; stateDescription = if (lines) "On" else "Off" }.padding(start = 13.dp, end = 16.dp),
                    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                ) { val ink = if (lines) LightColors.ink else Color.White; Symbol(Symbols.Grid, 20.dp, ink); Label("Lines", Yiu.button, ink, Modifier.clearAndSetSemantics { }) }
                Spacer(Modifier.weight(1f))
                Box(Modifier.height(48.dp).tapped(CircleShape, Yiu.colors.accent) { model.leave() }.padding(horizontal = 22.dp), Alignment.Center) { Label("Done", Yiu.section, Color.White) }
            }
        }
        AnimatedVisibility(!moving, Modifier.align(Alignment.BottomCenter), fadeIn(tween(Motion.QUICK)), fadeOut(tween(90)), "panel") {
            // The panel is dark on every wallpaper.
            YiuTheme(dark = true) {
                Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().onSizeChanged { panel = it.height }.padding(horizontal = 10.dp, vertical = 8.dp).clip(RoundedCornerShape(28.dp)).background(Dark).padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 8.dp)) {
                    if (picked.isEmpty()) {
                        Label("Drag anything to any place. Tap it to change it, or pinch it to size and turn it. Hold several to move them together.", Yiu.text(14, 19), modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 4.dp, bottom = 4.dp))
                        Row {
                            Tool(Symbols.App, "App") { model.over = Over.Apps }
                            Tool(Symbols.Widget, "Widget") { model.over = Over.Widgets(null) }
                            Tool(Symbols.Star, "Sticker") { model.over = Over.Stickers }
                            Tool(Symbols.Words, "Words") { model.over = Over.Writing }
                            Tool(Symbols.Grid, "Tidy up") { model.step { it.tidy(number, room) } }
                        }
                    } else Chosen(picked.mapNotNull { id -> page.things.find { it.id == id } }, room)
                }
            }
        }
    }
}

private fun snapped(turn: Float): Int { val whole = ((turn.roundToInt() + 540) % 360 + 360) % 360 - 180; return if (abs(whole) < 4) 0 else whole }

private fun Thing.sized(room: Room, by: Float): Thing {
    val (wide, high) = room.size(this)
    val old = if (item is Words) (if (size > 0) size else 30).toFloat() else wide
    val new = (old * by).roundToInt().coerceIn(sizes(item, room))
    return if (item is Widget) copy(size = new, high = (high * by).roundToInt().coerceIn(70, room.height)) else copy(size = new)
}

@Composable
private fun RowScope.Tool(symbol: Symbols, name: String, color: Color = Color.White, act: () -> Unit) = Column(
    Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = act).heightIn(min = 54.dp).padding(vertical = 5.dp), Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) { Symbol(symbol, 23.dp, color); Label(name, Yiu.text(12, 16, 500), color, lines = 1) }

/** What can be changed about the chosen things. */
@Composable
private fun Chosen(things: List<Thing>, room: Room) {
    val stage = LocalStage.current
    val model = stage.model
    val one = things.singleOrNull()
    fun all(name: String? = null, job: (Thing) -> Thing) = model.step(name) { l -> things.fold(l) { now, thing -> now.edit(thing.id, job) } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label(one?.let { stage.title(it.item) } ?: "${things.size} things", Yiu.row, modifier = Modifier.weight(1f).padding(start = 2.dp), lines = 1)
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { model.picked = emptyList() }.semantics { contentDescription = "Let go of it" }, Alignment.Center) { Symbol(Symbols.Close, 22.dp) }
    }
    if (one != null && !one.locked) {
        val (wide, high) = room.size(one)
        val range = sizes(one.item, room)
        if (one.item is Widget) {
            Measure("Width", wide.roundToInt(), range, "") { new -> all("width ${one.id}") { it.copy(size = new, high = if (it.high > 0) it.high else high.roundToInt()) } }
            Measure("Height", high.roundToInt(), 70..room.height, "") { new -> all("height ${one.id}") { it.copy(high = new, size = if (it.size > 0) it.size else wide.roundToInt()) } }
        } else Measure("Size", if (one.item is Words) (if (one.size > 0) one.size else 30) else wide.roundToInt(), range, "") { new -> all("size ${one.id}") { it.copy(size = new) } }
        Measure("Turn", one.turn, -180..180, "°") { new -> all("turn ${one.id}") { it.copy(turn = if (abs(new) < 4) 0 else new) } }
    }
    Row {
        Tool(Symbols.Front, "To front") { model.step { l -> things.fold(l) { now, thing -> now.toFront(thing.id) } } }
        Tool(Symbols.Behind, "Behind") { model.step { l -> things.fold(l) { now, thing -> now.toBack(thing.id) } } }
        val named = things.any { it.named }
        if (things.any { !it.loose && (it.item !is Widget || model.settings.widgetNames) }) Tool(Symbols.Words, if (named) "Hide name" else "Show name") { all { it.copy(named = !named) } }
        val locked = things.any { it.locked }
        Tool(Symbols.Lock, if (locked) "Unlock" else "Lock") { all { it.copy(locked = !locked) } }
        // Android keeps a removed widget until Home starts again, so that "Undo" can bring it back.
        Tool(Symbols.Delete, "Remove", Yiu.colors.danger) { model.step { l -> things.fold(l) { now, thing -> now.remove(thing.id) } } }
    }
}

@Composable
private fun Measure(name: String, value: Int, range: IntRange, unit: String, change: (Int) -> Unit) = Row(Modifier.height(42.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    Label(name, Yiu.button, modifier = Modifier.width(48.dp), lines = 1)
    Slider(value.coerceIn(range), range, name, Modifier.weight(1f), said = "$value$unit", onChange = change)
    Label("$value$unit", Yiu.text(14, 19), modifier = Modifier.width(42.dp), lines = 1, align = androidx.compose.ui.text.style.TextAlign.End)
}

/** Shows its content under a clear sheet: a finger never reaches it, but can still scroll what is around it. */
@Composable
internal fun Untouched(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) = Box(modifier) { content(); Box(Modifier.matchParentSize().pointerInput(Unit) { }) }

/** All pages, small and beside each other. */
@Composable
internal fun PagesView(start: Int) {
    val stage = LocalStage.current
    val model = stage.model
    val layout = model.layout ?: return
    val room = model.room ?: return
    val count = layout.pages.size
    val pager = rememberPagerState(start.coerceIn(0, count)) { count + 1 }
    val here = pager.currentPage
    Box(Modifier.fillMaxSize().background(Color(0x57140A1E)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { model.view = null }) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical)), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.padding(top = 10.dp, bottom = 12.dp).height(48.dp), Arrangement.spacedBy(8.dp)) {
                if (here < count) {
                    if (here != layout.main) RoundButton(Symbols.Home, "Open Home on this page", Dark, Color.White) { model.change { it.copy(main = here) } }
                    if (count > 1) RoundButton(Symbols.Delete, "Remove this page", Dark, Color.White) { if (layout.pages[here].things.isEmpty()) model.change { it.removePage(here) } else model.over = Over.RemovePage(here) }
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val part = minOf(maxHeight / room.height.dp, .68f * (maxWidth / room.width.dp)).coerceIn(.2f, .8f)
                val wide = room.width.dp * part
                HorizontalPager(pager, Modifier.fillMaxSize(), PaddingValues(horizontal = (maxWidth - wide) / 2), PageSize.Fill, 1, 18.dp) { index ->
                    Box(Modifier.fillMaxSize(), Alignment.Center) {
                        if (index == count) Box(Modifier.size(wide, room.height.dp * part).tapped(RoundedCornerShape(28.dp), Color(0x33FFFFFF)) { model.change { it.addPage(count) } }.semantics { contentDescription = "Add a page" }, Alignment.Center) { Symbol(Symbols.Plus, 40.dp, Color.White) }
                        else Box(
                            Modifier.size(wide, room.height.dp * part).clip(RoundedCornerShape(28.dp)).background(Color(0x33FFFFFF))
                                .clickable(role = Role.Button) { model.toPage(index); model.view = null }.semantics { contentDescription = "Page ${index + 1}" },
                        ) {
                            Box(Modifier.layout { it, _ ->
                                val whole = it.measure(Constraints.fixed(room.width.dp.roundToPx(), room.height.dp.roundToPx()))
                                layout((whole.width * part).roundToInt(), (whole.height * part).roundToInt()) { whole.placeWithLayer(0, 0) { scaleX = part; scaleY = part; transformOrigin = TransformOrigin(0f, 0f) } }
                            }.clearAndSetSemantics { }) { Untouched { PageView(layout.pages[index], index, room, live = false) } }
                        }
                    }
                }
            }
            Label(if (here == count) "A new page" else "Page ${here + 1}" + if (here == layout.main) ", the main page" else "", Yiu.button.copy(shadow = shadow(Color.White)), Color.White, Modifier.padding(vertical = 10.dp))
            Row(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 18.dp)) {
                @Composable fun one(symbol: Symbols, name: String, act: () -> Unit) = Column(Modifier.weight(1f).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, role = Role.Button, onClick = act), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                    Box(Modifier.size(58.dp).clip(IconShape).background(Dark), Alignment.Center) { Symbol(symbol, 26.dp, Color.White) }
                    Label(name, Yiu.text(13, 18, 500).copy(shadow = shadow(Color.White)), Color.White, lines = 1)
                }
                val page = here.coerceAtMost(count - 1)
                one(Symbols.Hand, "Place freely") { model.toPage(page); model.edit(page) }
                one(Symbols.Widget, "Widgets") { model.toPage(page); model.view = null; model.over = Over.Widgets(null) }
                one(Symbols.Photo, "Wallpaper") { model.over = Over.Wallpapers }
                one(Symbols.Settings, "Settings") { model.view = View.Settings }
            }
        }
    }
}
