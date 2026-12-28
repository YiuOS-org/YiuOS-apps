package org.yiuos.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.*
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Things only the activity can do. */
interface Outside {
    /** Widgets that apps offer. */
    fun offers(): List<Offer>
    fun add(offer: Offer, done: (Widget) -> Unit)
    fun forget(number: Int)
    @Composable fun Shown(widget: Widget, modifier: Modifier)
    fun ask(permission: String)
    fun askForBadges()
    fun askToBeHome()
    fun title(widget: Widget): String = "Widget"
    /** Whether Android still has this widget. */
    fun knows(widget: Widget) = false
    /** False if Android does not allow it yet. */
    fun lockScreen() = false
    fun askToLock() {}
    fun panel(controls: Boolean) {}
    /** Asks for the screen lock, and goes on when it is open. */
    fun unlock(done: () -> Unit) = done()
    fun saveFile(name: String, text: String) {}
    fun openFile(done: (String) -> Unit) {}
    fun say(text: String) {}
    /** Makes an app grow out of its icon. [area] is in the window. */
    fun opening(area: Rect): android.os.Bundle? = null
}

/** A widget that can be added. */
class Offer(val packageName: String, val app: String, val name: String, val kind: String, val wide: Boolean, val rows: Int, val picture: () -> ImageBitmap?)

/** A thing on the screen that can be held or dropped on. Kinds: i icon on a page, d dock, f in the open folder, w widget, s sticker or words, a in the app drawer. */
private class Spot(val kind: Char, val id: String, val page: Int, val index: Int, private val at: LayoutCoordinates) {
    /** Worked out only when a finger needs it. Doing that for every icon in every frame made swiping slow. */
    val area get() = if (at.isAttached) at.boundsInRoot() else Rect.Zero
}

/** [grab] is from the middle of the thing to the finger, and [size] how large the thing is, without its name. */
private class Drag(val kind: Char, val id: String, at: Offset, val grab: Offset, val size: Size) {
    var at by mutableStateOf(at)
    val middle get() = at - grab
}

/** Where a dragged thing lands: [mark] is the place or the thing below it, [x] and [y] are helping lines. All in the window. */
internal class Aim(val target: Target?, val mark: Rect? = null, val x: Float? = null, val y: Float? = null)

/** Everything the parts of the screen share. */
class Stage(val model: HomeModel, val outside: Outside) {
    private val spots = HashMap<String, Spot>()
    /** The colour of words on the wallpaper, if the person did not choose one. */
    internal var ink by mutableStateOf(Color.White)
    private var dragged by mutableStateOf<Drag?>(null)
    internal var menuAt by mutableStateOf(Rect.Zero)
    internal var pageArea by mutableStateOf(Rect.Zero)
    internal var dockArea = Rect.Zero
    internal var folderArea = Rect.Zero
    /** The icon of the open folder. The folder grows out of it. */
    internal var folderFrom: Rect? = null
    internal var whole = Size.Zero
    internal var density = 1f
    /** Whether the phone is turned. Then things can be used, but not moved. */
    internal var sideways = false
    internal fun origin(area: Rect?) = if (area == null || area.isEmpty || whole.isEmpty()) TransformOrigin.Center else TransformOrigin(area.center.x / whole.width, area.center.y / whole.height)
    /** Makes "today" and the battery fresh. */
    internal var moment by mutableLongStateOf(System.currentTimeMillis())
    /** Which widget of a stack is shown. */
    internal val shown = HashMap<String, Int>()

    internal val dragging get() = dragged != null
    internal val dragPoint get() = dragged?.at
    internal val dragMiddle get() = dragged?.middle
    internal val dragId get() = dragged?.id
    internal val dragKind get() = dragged?.kind
    internal val dragSize get() = dragged?.size

    internal fun put(kind: Char, id: String, page: Int, index: Int, at: LayoutCoordinates) { spots["$kind$page/$id"] = Spot(kind, id, page, index, at) }
    internal fun drop(kind: Char, id: String, page: Int) { spots.remove("$kind$page/$id") }

    /** The topmost thing at a place. */
    private fun spot(at: Offset, page: Int, kinds: String) = spots.values.filter { it.kind in kinds && (it.kind in "dfa" || it.page == page) && it.area.contains(at) }.maxByOrNull { it.index }
    internal fun iconAt(at: Offset, page: Int) = spot(at, page, "id")?.id?.takeIf(model::knows)

    /** The person held a finger at a place. Says whether that means something here. */
    internal fun hold(at: Offset, page: Int): Boolean {
        if (model.view != null) return false
        val inFolder = model.over is Over.InFolder
        val inDrawer = model.over == Over.Drawer
        if (!inFolder && !inDrawer && model.over != null) return false
        val spot = spot(at, page, if (inFolder) "f" else if (inDrawer) "a" else "idws")
        if (spot == null) {
            if (inFolder || inDrawer) return false
            model.view = View.Pages
        } else {
            menuAt = spot.area
            held = spot
            heldAt = at
            model.over = Over.Menu(spot.kind, spot.id)
        }
        return true
    }
    private var held: Spot? = null
    private var heldAt = Offset.Zero

    /** How large a thing is without its name, in pixels. */
    private fun sizeOf(spot: Spot): Size {
        val room = model.room ?: return Size(60 * density, 60 * density)
        val thing = if (spot.kind in "iws") model.layout?.thing(spot.id) else null
        if (thing?.item is Words) return spot.area.size
        return if (thing != null) room.size(thing).let { (w, h) -> Size(w * density, h * density) } else Size(room.icon * density, room.icon * density)
    }

    internal fun drag(at: Offset) {
        val now = dragged
        if (now != null) { now.at = at; return }
        val spot = held ?: return
        if (model.settings.lock || sideways) return
        model.over = null
        val size = sizeOf(spot)
        dragged = Drag(spot.kind, spot.id, at, heldAt - Offset(spot.area.center.x, spot.area.top + size.height / 2), size)
    }

    internal fun release(page: Int, cancelled: Boolean) {
        val now = dragged
        val aim = now?.let { aim(page) }
        // A dropped icon glides from the finger to its place.
        if (now != null && !cancelled) {
            val under = now.middle - Offset(0f, now.size.height / 2)
            seats["${now.kind.let { if (it in "ws") it else 'i' }}$page/${now.id}"] = under - pageArea.topLeft
            seats["d0/${now.id}"] = under - dockArea.topLeft
        }
        dragged = null
        held = null
        if (now == null || cancelled) return
        aim?.target?.let { model.place(now.id, it) }
    }

    /** Where the dragged thing would land now. */
    internal fun aim(page: Int): Aim {
        val now = dragged ?: return Aim(null)
        val room = model.room ?: return Aim(null)
        val middle = now.middle
        val app = model.knows(now.id)
        if (now.kind !in "ws") {
            val under = spots.values.firstOrNull { it.kind == 'd' && it.area.contains(now.at) }
            if (under != null) {
                if (under.id == now.id) return Aim(null)
                val icon = room.icon * density
                val part = (now.at.x - under.area.left) / under.area.width
                if (app && part in .28f..(.72f)) return Aim(Target.Onto(under.id), Rect(Offset(under.area.center.x - icon / 2, under.area.top), Size(icon, icon)))
                val x = if (part < .5f) under.area.left else under.area.right
                return Aim(Target.Dock(if (part < .5f) under.index else under.index + 1), Rect(Offset(x - 2 * density, under.area.top), Size(4 * density, icon)))
            }
            if (model.settings.dock && dockArea.contains(now.at)) return Aim(Target.Dock(if (now.at.x < dockArea.center.x) 0 else Int.MAX_VALUE))
        }
        // On the middle of another icon it makes a folder, and on a widget a stack.
        val onto = spots.values.filter { it.page == page && it.id != now.id && (if (now.kind == 'w') it.kind == 'w' && model.settings.stack else it.kind == 'i' && app) }.firstOrNull { spot ->
            val size = sizeOf(spot)
            val there = Offset(spot.area.center.x, spot.area.top + size.height / 2)
            abs(there.x - middle.x) < size.width * .24f && abs(there.y - middle.y) < size.height * .24f
        }
        if (onto != null) return Aim(Target.Onto(onto.id), Rect(Offset(onto.area.center.x - sizeOf(onto).width / 2, onto.area.top), sizeOf(onto)))
        var x = (middle.x - pageArea.left) / pageArea.width
        var y = (middle.y - pageArea.top) / pageArea.height
        val item = model.layout?.folder(now.id) ?: model.layout?.widget(now.id) ?: AppItem(now.id)
        if (now.kind == 's') return Aim(Target.At(page, x, y))
        val cells = room.cells(item)
        if (!room.free) {
            val (cx, cy) = cells.minBy { (cx, cy) -> val dx = (cx - x) * pageArea.width; val dy = (cy - y) * pageArea.height; dx * dx + dy * dy }
            return Aim(Target.At(page, cx, cy), Rect(Offset(pageArea.left + cx * pageArea.width - now.size.width / 2, pageArea.top + cy * pageArea.height - now.size.height / 2), now.size))
        }
        // Close to a neat place or in line with another thing, it snaps there.
        val others = model.layout?.pages?.getOrNull(page)?.things.orEmpty().filter { it.id != now.id && it.placed && !it.loose }
        val lineX = near(x, cells.map { it.first } + others.map { it.x } + .5f, 7f / room.width)
        val lineY = near(y, cells.map { it.second } + others.map { it.y }, 7f / room.height)
        x = lineX ?: x; y = lineY ?: y
        return Aim(Target.At(page, x, y), null, lineX?.let { pageArea.left + it * pageArea.width }, lineY?.let { pageArea.top + it * pageArea.height })
    }

    /** Does what the person chose for a gesture. */
    internal fun act(gesture: Gesture) {
        val name = model.settings.gesture(gesture)
        if (name.startsWith(Act.APP)) { openApp(name.removePrefix(Act.APP)); return }
        when (Act.of(name)) {
            Act.Drawer -> model.over = if (model.settings.drawer) Over.Drawer else Over.Searching
            Act.Search -> model.over = Over.Searching
            Act.Notifications -> outside.panel(false)
            Act.Controls -> outside.panel(true)
            Act.Lock -> if (!outside.lockScreen()) model.over = Over.AskLock
            Act.Settings -> model.view = View.Settings
            Act.Nothing, null -> Unit
        }
    }
    internal fun swipedUp(app: String) {
        when (model.settings.onIcon) {
            OnIcon.Nothing -> act(Gesture.Up)
            OnIcon.Shortcuts -> { spots.values.find { it.id == app && it.kind in "id" }?.let { menuAt = it.area; model.over = Over.Menu(it.kind, app) } }
            OnIcon.Widget -> model.over = Over.Peek(app)
        }
    }

    /** What lies on top stays until the app covers it: closing it here would only take time from the app's start. */
    internal fun openApp(id: String, area: Rect? = null) {
        launched = true
        model.opened(id)
        model.device.open(id, area, area?.let(outside::opening))
    }
    private var launched = false
    /** Home comes back: grows into view. Off while nobody can see it. */
    internal var arriving by mutableStateOf(false)
    /** Whether changes happen at once, because nobody sees them. */
    internal var quiet by mutableStateOf(false)

    /** Another app covers Home now. */
    fun left() {
        if (launched) { quiet = true; model.over = null }
        launched = false
        arriving = true
    }

    /** Where every icon was last, on its page. An icon glides from there to its new place. */
    internal val seats = HashMap<String, Offset>()
    internal val glides = HashMap<String, () -> Float>()
    /** The part of the way that an icon still has to go, for tests. */
    internal fun gliding(id: String) = glides[id]?.invoke() ?: 0f
}

internal val LocalStage = staticCompositionLocalOf<Stage> { error("No stage") }

/** The nearest of [all] that is less than [far] away. */
internal fun near(value: Float, all: List<Float>, far: Float) = all.minByOrNull { abs(it - value) }?.takeIf { abs(it - value) < far }

private const val LOOPS = 500

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreens(stage: Stage) = CompositionLocalProvider(LocalStage provides stage) {
    val model = stage.model
    val layout = model.layout
    val settings = model.settings
    val real = layout?.pages?.size ?: 1
    // After the last page comes the first: the pages are there many times. A page more to drop things on would shift them all.
    val round = settings.round && real > 1
    val count by rememberUpdatedState(if (round) real else real + if (stage.dragging) 1 else 0)
    val pager = key(round, if (round) real else 0) { rememberPagerState(if (round) LOOPS / 2 * real + (layout?.main ?: 0) else 0) { if (round) LOOPS * real else count } }
    val page = pager.currentPage % count.coerceAtLeast(1)
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    stage.density = LocalDensity.current.density
    fun nearest(to: Int) = if (round) pager.currentPage - pager.currentPage % real + to else to
    BackHandler { if (model.over != null) model.back() else if (model.view != null) model.leave() else scope.launch { pager.animateScrollToPage(nearest(layout?.main ?: 0)) } }
    LaunchedEffect(model, pager) { model.toPage = { to -> scope.launch { pager.animateScrollToPage(nearest(to)) } } }
    // Home opens on its main page.
    LaunchedEffect(layout == null) { if (layout != null && !round) pager.scrollToPage(layout.main) }

    // Holding a dragged thing at the side turns the page.
    val side = stage.dragPoint?.let { at -> if (at.x < stage.pageArea.left + stage.pageArea.width * .07f) -1 else if (at.x > stage.pageArea.right - stage.pageArea.width * .07f) 1 else 0 } ?: 0
    LaunchedEffect(side) {
        while (side != 0) { delay(700); pager.animateScrollToPage((pager.currentPage + side).coerceIn(0, pager.pageCount - 1)) }
    }

    val covered = model.over == Over.Drawer || model.over == Over.Searching || (model.over as? Over.Menu)?.kind == 'a' || model.view != null
    val behind = animateFloatAsState(if (covered) 1f else 0f, if (stage.quiet) snap() else tween(Motion.SCREEN, easing = Motion.settle), label = "behind")
    val here = remember { Animatable(1f) }
    LaunchedEffect(stage.arriving) {
        if (!stage.arriving) return@LaunchedEffect
        here.snapTo(0f)
        withFrameNanos { }
        withFrameNanos { }
        stage.quiet = false
        stage.arriving = false
    }
    LaunchedEffect(stage.arriving) { if (!stage.arriving) here.animateTo(1f, tween(340, easing = Motion.settle)) }

    Box(
        Modifier.fillMaxSize().onSizeChanged { stage.whole = Size(it.width.toFloat(), it.height.toFloat()); stage.sideways = it.width > it.height }.pointerInput(stage, pager) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val moved = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val finger = event.changes.firstOrNull { it.id == down.id }
                        if (finger == null || !finger.pressed || event.changes.size > 1 || (finger.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                    }
                    true
                }
                if (moved != null || !stage.hold(down.position, pager.currentPage % count)) return@awaitEachGesture
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                var cancelled = true
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    // Nothing else on the screen reacts to this finger any more.
                    event.changes.forEach { it.consume() }
                    val finger = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!finger.pressed) { cancelled = false; break }
                    if (stage.dragging || (finger.position - down.position).getDistance() > viewConfiguration.touchSlop * 1.5f) stage.drag(finger.position)
                }
                stage.release(pager.currentPage % count, cancelled)
            }
        },
    ) {
        if (layout != null) {
            // What lies behind a menu or search is not there for a screen reader either.
            BoxWithConstraints(Modifier.fillMaxSize().then(if (model.over != null || model.view != null) Modifier.clearAndSetSemantics { } else Modifier).gestures(stage) { pager.currentPage % count }.graphicsLayer {
                // Home steps back while the drawer or search lies on it, and forward again when it comes back.
                val size = 1f - .07f * behind.value - .1f * (1f - here.value)
                scaleX = size; scaleY = size
                alpha = if (stage.arriving) 0f else (1f - behind.value) * here.value
            }.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
                val wide = maxWidth > maxHeight
                val pages = @Composable { modifier: Modifier ->
                    BoxWithConstraints(modifier.onGloballyPositioned { stage.pageArea = it.boundsInRoot() }) {
                        // Larger letters need higher rows.
                        val room = Room(
                            maxWidth.value.toInt(), maxHeight.value.toInt(), settings.columns, settings.rows, settings.icon,
                            if (settings.names) 6 + with(LocalDensity.current) { nameStyle(settings).lineHeight.toDp().value }.roundToInt() else 0, settings.free,
                        )
                        // The keyboard makes the screen smaller for a while. That must not move any icons.
                        val free = model.over == null && !WindowInsets.isImeVisible && !wide
                        LaunchedEffect(room, free) { if (free) { if (model.room != null) delay(300); model.fit(room) } }
                        // Things lie as they do upright, in two halves beside each other.
                        LaunchedEffect(wide) { if (wide && model.room == null) model.fit(room.copy(width = 360, height = 560)) }
                        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { index ->
                            Box(Modifier.fillMaxSize().graphicsLayer {
                                val off = pager.getOffsetDistanceInPages(index)
                                val far = abs(off).coerceAtMost(1f)
                                when (settings.page) {
                                    // Pages to the side are a little smaller and paler.
                                    Turn.Slide -> { scaleX = 1f - .1f * far; alpha = 1f - .5f * far }
                                    Turn.Fade -> { translationX = off.coerceIn(-1f, 1f) * size.width; alpha = (1f - 2f * far).coerceAtLeast(0f) }
                                    // The next page lies below and comes nearer.
                                    Turn.Depth -> if (off < 0) { translationX = off.coerceAtLeast(-1f) * size.width; scaleX = 1f - .3f * far; alpha = 1f - far }
                                }
                                scaleY = scaleX
                                compositingStrategy = CompositingStrategy.ModulateAlpha
                            }) { model.room?.let { PageView(layout.pages.getOrNull(index % count) ?: Page(), index % count, it, wide) } }
                        }
                    }
                }
                val search = @Composable { if (settings.search) SearchPill(wide, { model.over = Over.Drawer }) { model.over = Over.Searching } }
                if (wide) Row(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f)) { pages(Modifier.weight(1f).fillMaxWidth()); Dots(count, page) { pager.currentPage % count + pager.currentPageOffsetFraction } }
                    Column(Modifier.width(92.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                        search()
                        if (settings.dock) layout.dock.forEachIndexed { i, item -> Spotted('d', item.id, 0, i, Modifier) { ItemView(item, 'd', label = false, size = 52.dp) } }
                    }
                } else Column(Modifier.fillMaxSize()) {
                    pages(Modifier.weight(1f).fillMaxWidth())
                    Dots(count, page) { pager.currentPage % count + pager.currentPageOffsetFraction }
                    if (settings.search) Box(Modifier.fillMaxWidth().padding(top = 8.dp), Alignment.Center) { search() }
                    Spacer(Modifier.height(14.dp))
                    if (settings.dock) {
                        val icon = settings.icon.coerceAtMost(328 / settings.dockApps.coerceAtLeast(4) - 6).dp
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 8.dp).clip(RoundedCornerShape(26.dp)).background(ground(settings.dockGround)).padding(vertical = if (settings.dockGround == Ground.None) 0.dp else 8.dp)
                                .heightIn(min = icon + 4.dp).onGloballyPositioned { stage.dockArea = it.boundsInRoot() },
                            Arrangement.SpaceEvenly, Alignment.CenterVertically,
                        ) {
                            layout.dock.forEachIndexed { i, item -> key(item.id) { Spotted('d', item.id, 0, i, Modifier.weight(1f)) { ItemView(item, 'd', label = false, size = icon) } } }
                        }
                    }
                }
            }
            if (stage.dragging) DropMark(page)
            Views(page)
            Overlays((model.view as? View.Edit)?.page ?: page)
            Dragged()
        }
    }
}

/** The see-through or full ground of the dock. */
private fun ground(ground: Ground) = when (ground) { Ground.None -> Color.Transparent; Ground.Glass -> Color(0x52FFFFFF); Ground.Solid -> Color.White }

/** Swipes up and down with one or two fingers, and double taps, on the pages. */
private fun Modifier.gestures(stage: Stage, page: () -> Int) = pointerInput(stage) {
    var last = 0L
    var lastAt = Offset.Zero
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val far = 40.dp.toPx()
        var fingers = 1
        var way = Offset.Zero
        var done = false
        var foreign = false
        var time = down.uptimeMillis
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            fingers = maxOf(fingers, event.changes.count { it.pressed })
            way = change.position - down.position
            time = change.uptimeMillis
            if (!done && change.isConsumed) foreign = true
            val upright = way.getDistance() > viewConfiguration.touchSlop && abs(way.y) > abs(way.x)
            // From here on, this is a swipe and no tap on an icon.
            if (!foreign && upright) event.changes.forEach { it.consume() }
            if (!done && !foreign && upright && abs(way.y) > far && stage.model.over == null && stage.model.view == null) {
                done = true
                val app = if (way.y < 0 && fingers == 1) stage.iconAt(down.position, page()) else null
                if (app != null) stage.swipedUp(app) else if (way.y < 0) stage.act(Gesture.Up) else stage.act(if (fingers > 1) Gesture.Two else Gesture.Down)
            }
            if (event.changes.none { it.pressed }) break
        }
        val tap = !foreign && !done && way.getDistance() < viewConfiguration.touchSlop && time - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis
        if (tap && down.uptimeMillis - last < viewConfiguration.doubleTapTimeoutMillis && (down.position - lastAt).getDistance() < far && stage.model.over == null && stage.model.view == null) { last = 0; stage.act(Gesture.Double) }
        else { last = if (tap) time else 0; lastAt = down.position }
    }
}

/** Tells the stage where a thing is, for as long as it is shown. */
@Composable
internal fun Spotted(kind: Char, id: String, page: Int, index: Int, modifier: Modifier, content: @Composable () -> Unit) {
    val stage = LocalStage.current
    DisposableEffect(kind, id, page) { onDispose { stage.drop(kind, id, page) } }
    val scope = rememberCoroutineScope()
    // How far the thing still is from its place. Only drawing reads it.
    val from = remember { mutableStateOf(Offset.Zero) }
    val left = remember { Animatable(0f) }
    Box(
        modifier.onPlaced {
            stage.put(kind, id, page, index, it)
            if (kind !in "idws") return@onPlaced
            val base = it.findRootCoordinates()
            // Where it lies on its page, no matter how far the pages are swiped or how small they are drawn.
            val holder = generateSequence(it) { one -> one.parentLayoutCoordinates }.firstOrNull { one -> one == base || one.size.width >= base.size.width } ?: base
            val seat = holder.localPositionOf(it, Offset(it.size.width / 2f, 0f))
            val old = stage.seats.put("$kind$page/$id", seat)
            if (old != null && (old - seat).getDistance() > 2f) {
                from.value = old - seat
                stage.glides[id] = { left.value }
                scope.launch { left.snapTo(1f); left.animateTo(0f, Motion.soft()) }
            }
        }.graphicsLayer {
            alpha = if (stage.dragId == id && stage.dragKind == kind) 0f else 1f
            translationX = from.value.x * left.value
            translationY = from.value.y * left.value
        },
        Alignment.TopCenter,
    ) { content() }
}

/** The things of a page in their places. [wide] puts the lower half beside the upper one, for a turned phone. */
@Composable
internal fun PageView(page: Page, number: Int, room: Room, wide: Boolean = false, live: Boolean = true) {
    val things = page.things.filter { it.placed }
    Layout({
        things.forEachIndexed { i, thing ->
            key(thing.id) {
                val kind = if (thing.loose) 's' else if (thing.item is Widget) 'w' else 'i'
                if (live) Spotted(kind, thing.id, number, i, Modifier) { ThingView(thing, room) } else ThingView(thing, room)
            }
        }
    }, Modifier.fillMaxSize()) { parts, limits ->
        val width = limits.maxWidth; val height = limits.maxHeight
        val all = parts.map { it.measure(Constraints()) }
        layout(width, height) {
            all.forEachIndexed { i, part ->
                val thing = things[i]
                val high = if (thing.item is Words) part.height.toFloat() else room.size(thing).second.dp.toPx()
                if (!wide) { part.place((thing.x * width - part.width / 2f).roundToInt(), (thing.y * height - high / 2).roundToInt()); return@forEachIndexed }
                // Where half the screen is narrower than the upright page, everything is a little smaller.
                val small = (width / 2f / room.width.dp.toPx()).coerceAtMost(1f)
                val low = thing.y >= .5f
                val x = (thing.x + if (low) 1f else 0f) * width / 2
                val top = high / 2 * small; val bottom = height - (part.height - high / 2) * small
                val y = ((thing.y - if (low) .5f else 0f) * room.height.dp.toPx() * small).coerceIn(top, bottom.coerceAtLeast(top))
                part.placeWithLayer((x - part.width / 2f).roundToInt(), (y - high / 2).roundToInt()) {
                    scaleX = small; scaleY = small
                    transformOrigin = TransformOrigin(.5f, if (part.height == 0) .5f else high / 2 / part.height)
                }
            }
        }
    }
}

/** One thing with its size and angle. */
@Composable
internal fun ThingView(thing: Thing, room: Room) {
    val stage = LocalStage.current
    val settings = stage.model.settings
    val (width, height) = room.size(thing)
    val named = thing.named && settings.names
    val turned = if (thing.turn == 0) Modifier else Modifier.graphicsLayer {
        rotationZ = thing.turn.toFloat()
        // It turns around the middle of the icon, not of the icon and its name.
        transformOrigin = TransformOrigin(.5f, if (thing.item is Words || size.height == 0f) .5f else height.dp.toPx() / 2 / size.height)
    }
    Box(turned) {
        when (val item = thing.item) {
            is AppItem, is Folder -> Box(Modifier.width(maxOf(width, if (thing.size == 0 && !(item is Folder && item.large)) room.cellWidth else width + 12).dp)) { ItemView(item, 'i', named, width.dp) }
            is Widget -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(width.dp, height.dp)) { StackView(item) }
                if (settings.widgetNames && thing.named) OnWallpaper(stage.outside.title(item), Modifier.padding(top = 3.dp).widthIn(max = width.dp))
            }
            is Sticker -> StickerView(item.picture, width.dp)
            is Words -> Label(
                item.text, with(LocalDensity.current) { val size = (if (thing.size > 0) thing.size else 30).dp.toSp(); Yiu.text(30, 38, 700, (-.6).sp).copy(fontSize = size, lineHeight = size * 1.2f) }.copy(shadow = shadow(inkOnWallpaper())),
                inkOnWallpaper(), lines = 1,
            )
        }
    }
}

@Composable
private fun rememberIcon(id: String): ImageBitmap? {
    val model = LocalStage.current.model
    val icon by produceState(model.device.ready(id), id, model.look) { value = withContext(Dispatchers.IO) { model.device.icon(id) } }
    return icon
}

@Composable
private fun iconShape() = LocalStage.current.model.settings.shape.let { if (it == Shape.Soft) IconShape else RoundedCornerShape(it.percent) }

@Composable
internal fun AppIcon(id: String, size: Dp = 60.dp) {
    val icon = rememberIcon(id)
    Box(Modifier.size(size).clip(iconShape())) { if (icon != null) Image(icon, null, Modifier.fillMaxSize(), filterQuality = if (size > 90.dp) FilterQuality.High else FilterQuality.Low) }
}

/** The colours a folder can have. */
internal val folderColors = listOf("Clear" to Color(0x66FFFFFF), "White" to Color.White, "Purple" to Color(0xFF46386F), "Green" to Color(0xFF22694F), "Orange" to Color(0xFFB53E0C), "Dark" to Color(0xFF1B1C22))

@Composable
internal fun FolderIcon(folder: Folder, size: Dp = 60.dp, open: ((String, Rect?) -> Unit)? = null) {
    val settings = LocalStage.current.model.settings
    val color = folderColors.getOrElse(if (folder.color >= 0) folder.color else settings.folderColor) { folderColors[0] }.second
    val across = if (folder.large) 3 else 2
    val edge = size * (if (folder.large) .09f else .13f)
    val gap = size * .067f
    val one = (size - edge * 2 - gap * (across - 1)) / across
    Column(Modifier.size(size).clip(if (folder.large) RoundedCornerShape(24) else iconShape()).background(color).padding(edge), Arrangement.spacedBy(gap)) {
        // With more apps than places, the last place shows the rest, and opens the folder.
        val places = across * across
        val apps = if (folder.apps.size > places) folder.apps.take(places - 1) else folder.apps
        val rest = folder.apps.drop(apps.size).take(4)
        for (row in (apps + if (rest.isEmpty()) emptyList() else listOf("")).chunked(across)) Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            for (app in row) key(app) {
                if (app.isEmpty()) Column(Modifier.size(one), Arrangement.spacedBy(one * .08f)) { for (few in rest.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(one * .08f)) { for (small in few) AppIcon(small, one * .46f) } }
                else if (folder.large && open != null) {
                    val at = remember { Place() }
                    val touch = remember { MutableInteractionSource() }
                    val name = LocalStage.current.model.name(app)
                    Box(Modifier.onPlaced { at.now = it }.bounce(touch, .86f).clickable(touch, null, role = Role.Button) { open(app, at.area()) }.semantics { contentDescription = name }) { AppIcon(app, one) }
                } else AppIcon(app, one)
            }
        }
    }
}

@Composable
internal fun inkOnWallpaper(): Color {
    val stage = LocalStage.current
    return when (stage.model.settings.ink) { Ink.Automatic -> stage.ink; Ink.White -> Color.White; Ink.Dark -> Color(0xFF17181D) }
}
/** Words on the wallpaper have a shadow, so that they can be read on any picture. */
internal fun shadow(ink: Color) = if (ink == Color.White) Shadow(Color(0xB0000000), Offset(0f, 2f), 7f) else Shadow(Color(0x99FFFFFF), Offset.Zero, 9f)
internal fun nameStyle(settings: HomeSettings) = Yiu.text(settings.letters, (settings.letters * 1.36f).roundToInt(), 500)

@Composable
internal fun OnWallpaper(text: String, modifier: Modifier = Modifier) {
    val ink = inkOnWallpaper()
    Label(text, nameStyle(LocalStage.current.model.settings).copy(shadow = shadow(ink)), ink, modifier, 1, TextAlign.Center)
}

/** Remembers where an icon is, without drawing anything again. */
private class Place {
    var now: LayoutCoordinates? = null
    fun area(): Rect? = now?.takeIf { it.isAttached }?.boundsInWindow()
}

@Composable
internal fun ItemView(item: Item, kind: Char, label: Boolean = true, size: Dp = 60.dp, ink: Color? = null) {
    val stage = LocalStage.current
    val counts by Badges.counts.collectAsState()
    val mark = stage.model.settings.badge
    val apps = if (item is Folder) item.apps else listOf(item.id)
    val count = if (mark == Mark.Off) 0 else apps.mapNotNull { stage.model.apps[it]?.packageName }.distinct().sumOf { counts[it] ?: 0 }
    val name = if (item is Folder) item.name else stage.model.name(item.id)
    val at = remember { Place() }
    val open = { if (item is Folder) { stage.folderFrom = at.area(); stage.model.over = Over.InFolder(item.id) } else stage.openApp(item.id, at.area()) }
    val touch = remember { MutableInteractionSource() }
    val large = item is Folder && item.large
    val words: SemanticsPropertyReceiver.() -> Unit = {
        contentDescription = name + (if (item is Folder) ", folder" else "") + if (count > 0) ", $count new" else ""
        role = Role.Button
        onClick { open(); true }
        // Without this, a screen reader could not reach the menu.
        onLongClick("Options") { stage.model.over = Over.Menu(kind, item.id); true }
    }
    Column(
        // The apps in a large folder are buttons of their own.
        Modifier.fillMaxWidth().clickable(touch, null, onClick = open).then(if (large) Modifier.semantics(properties = words) else Modifier.clearAndSetSemantics(words)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.onPlaced { at.now = it }.bounce(touch, if (large) .96f else .86f)) {
            if (item is Folder) FolderIcon(item, size) { app, area -> stage.openApp(app, area) } else AppIcon(item.id, size)
            if (count > 0) {
                if (mark == Mark.Number) Badge(count, Modifier.align(Alignment.TopEnd).offset(5.dp, (-5).dp))
                else Box(Modifier.align(Alignment.TopEnd).offset(2.dp, (-2).dp).pop().size(14.dp).clip(CircleShape).background(Yiu.colors.badge).border(2.dp, Color.White, CircleShape))
            }
        }
        if (label) {
            Spacer(Modifier.height(5.dp))
            Box(if (large) Modifier.clearAndSetSemantics { } else Modifier) { if (kind in "fa") Label(name, Yiu.text(14, 19, 500), ink ?: Yiu.colors.ink, lines = 1, align = TextAlign.Center) else OnWallpaper(name) }
        }
    }
}

@Composable
private fun Dots(count: Int, current: Int, exact: () -> Float) {
    val ink = inkOnWallpaper()
    // The long dot follows the finger.
    Canvas(Modifier.fillMaxWidth().height(14.dp).clearAndSetSemantics { contentDescription = "Page ${current + 1} of $count" }) {
        if (count < 2) return@Canvas
        val dot = 7.dp.toPx(); val more = 11.dp.toPx(); val gap = 6.dp.toPx()
        var x = (size.width - count * dot - (count - 1) * gap - more) / 2
        repeat(count) {
            val near = (1f - abs(exact() - it)).coerceIn(0f, 1f)
            val wide = dot + more * near
            drawRoundRect(ink.copy(alpha = .55f + .45f * near), Offset(x, (size.height - dot) / 2), Size(wide, dot), CornerRadius(dot / 2))
            x += wide + gap
        }
    }
}

@Composable
private fun SearchPill(short: Boolean, allApps: () -> Unit, onClick: () -> Unit) = Row(
    Modifier.height(48.dp).tapped(CircleShape, Color(0x99191021), onClick = onClick)
        // A screen reader cannot swipe up for the app drawer.
        .semantics { customActions = listOf(CustomAccessibilityAction("All apps") { allApps(); true }); if (short) contentDescription = "Search" }.padding(horizontal = if (short) 15.dp else 20.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) { Symbol(Symbols.Search, 18.dp, Color.White); if (!short) Label("Search", Yiu.button, Color.White) }

/** Shows where a dragged thing will land: a line in the dock, a square on another icon or in the grid, or helping lines. */
@Composable
private fun DropMark(page: Int) {
    val stage = LocalStage.current
    stage.dragPoint
    val aim = stage.aim(page)
    val mark = aim.mark
    val line = mark != null && mark.width < 8 * stage.density
    val round = if (mark != null) minOf(mark.width, mark.height) * (if (stage.dragKind == 'w') .14f else .31f) else 0f
    Canvas(Modifier.fillMaxSize()) {
        if (mark != null) drawRoundRect(Color.White.copy(alpha = if (line) .95f else .45f), mark.topLeft, mark.size, CornerRadius(if (line) mark.width / 2 else round))
        val dashes = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
        aim.x?.let { drawLine(HelpLine, Offset(it, 0f), Offset(it, size.height), 2.dp.toPx(), pathEffect = dashes) }
        aim.y?.let { drawLine(HelpLine, Offset(0f, it), Offset(size.width, it), 2.dp.toPx(), pathEffect = dashes) }
    }
}
internal val HelpLine = Color(0xFFFF9A66)

@Composable
private fun Dragged() {
    val stage = LocalStage.current
    val id = stage.dragId ?: return
    val size = stage.dragSize!!
    val lift = remember { Animatable(0f) }
    LaunchedEffect(Unit) { lift.animateTo(1f, Motion.bouncy()) }
    with(LocalDensity.current) {
        val thing = stage.model.layout?.thing(id)
        val item = thing?.item ?: stage.model.layout?.folder(id) ?: AppItem(id)
        Box(
            Modifier.zIndex(9f).offset { val at = stage.dragMiddle ?: Offset.Zero; IntOffset((at.x - size.width / 2).roundToInt(), (at.y - size.height / 2).roundToInt()) }
                .size(size.width.toDp(), size.height.toDp()).graphicsLayer { val part = 1f + .08f * lift.value; scaleX = part; scaleY = part; rotationZ = (thing?.turn ?: 0).toFloat() },
        ) {
            when (item) {
                is Widget -> Box(Modifier.fillMaxSize().clip(CardShape).background(Color(0x99FFFFFF)))
                is Folder -> FolderIcon(item, size.width.toDp())
                is AppItem -> AppIcon(id, size.width.toDp())
                is Sticker, is Words -> ThingView(thing!!.copy(turn = 0), stage.model.room!!)
            }
        }
    }
}

// Widgets

/** A widget, or several on each other that the person swipes through. */
@Composable
private fun StackView(widget: Widget) {
    if (widget.more.isEmpty()) { WidgetView(widget); return }
    val stage = LocalStage.current
    val all = widget.all
    val pager = rememberPagerState((stage.shown[widget.id] ?: 0).coerceAtMost(all.lastIndex)) { all.size }
    LaunchedEffect(pager.currentPage) { stage.shown[widget.id] = pager.currentPage }
    val ink = inkOnWallpaper()
    Box(Modifier.semantics { stateDescription = "${pager.currentPage + 1} of ${all.size}" }) {
        VerticalPager(pager, Modifier.fillMaxSize().clip(CardShape), key = { all.getOrNull(it)?.number ?: it }) { WidgetView(all[it]) }
        Canvas(Modifier.align(Alignment.CenterEnd).offset(9.dp).size(6.dp, (all.size * 11).dp)) {
            repeat(all.size) { i -> drawCircle(ink.copy(alpha = if (i == pager.currentPage) 1f else .5f), 2.5.dp.toPx(), Offset(size.width / 2, (i * 11 + 5.5f).dp.toPx())) }
        }
    }
}

@Composable
internal fun WidgetView(widget: Widget) {
    val stage = LocalStage.current
    when (widget.kind) {
        "today" -> Today()
        "battery" -> BatteryCard()
        else -> stage.outside.Shown(widget, Modifier.fillMaxSize().clip(CardShape))
    }
}

@Composable
private fun CardFrame(background: Color, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().clip(CardShape).background(background).clickable(role = Role.Button, onClick = onClick).padding(16.dp), content = content)

@Composable
private fun Today() {
    val stage = LocalStage.current
    val device = stage.model.device
    val meeting by produceState<Meeting?>(null, stage.moment) { value = withContext(Dispatchers.IO) { device.nextMeeting(stage.moment) } }
    val zone = ZoneId.systemDefault()
    val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(stage.moment), zone)
    CardFrame(Yiu.colors.surface, { if (device.seesCalendar) device.openCalendar(meeting) else stage.outside.ask(android.Manifest.permission.READ_CALENDAR) }) {
        Label(now.format(DateTimeFormatter.ofPattern("EEEE d", Locale.ENGLISH)), Yiu.text(15, 20, 600), Yiu.colors.accentInk, lines = 1)
        Spacer(Modifier.height(5.dp))
        val next = meeting
        when {
            !device.seesCalendar -> Label("Tap to show your next event", Yiu.text(16, 21, 600), lines = 4)
            next == null -> Label("Nothing planned", Yiu.text(16, 21, 600), lines = 3)
            else -> {
                Label(next.title, Yiu.text(16, 21, 600), lines = 2)
                Label(Times.whenText(next, stage.moment, zone), Yiu.second, Yiu.colors.muted, lines = 2)
            }
        }
    }
}

object Times {
    /** "20:00, in 10 hours" */
    fun whenText(meeting: Meeting, now: Long, zone: ZoneId): String {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        if (meeting.allDay) return if (Instant.ofEpochMilli(meeting.start).atZone(ZoneId.of("UTC")).toLocalDate() <= today) "All day" else "Tomorrow, all day"
        val start = Instant.ofEpochMilli(meeting.start).atZone(zone)
        val time = start.format(DateTimeFormatter.ofPattern("HH:mm"))
        if (start.toLocalDate() == today.plusDays(1)) return "$time tomorrow"
        val minutes = (meeting.start - now + 59_999) / 60_000
        return when {
            minutes <= 0 -> "$time, now"
            minutes == 1L -> "$time, in 1 minute"
            minutes < 60 -> "$time, in $minutes minutes"
            minutes < 90 -> "$time, in 1 hour"
            else -> "$time, in ${(minutes + 30) / 60} hours"
        }
    }

    fun power(power: Power, now: LocalDateTime): String {
        val left = power.left ?: return if (!power.charging) "On battery" else if (power.percent >= 100) "Full" else "Charging"
        val end = now.plusSeconds(left)
        val day = when (end.toLocalDate()) { now.toLocalDate() -> ""; now.toLocalDate().plusDays(1) -> " tomorrow"; else -> " " + end.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)) }
        // An estimate, so it is rounded to half an hour.
        val time = end.withMinute(end.minute / 30 * 30).format(DateTimeFormatter.ofPattern("HH:mm"))
        return (if (power.charging) "Full at about " else "Lasts until about ") + time + day
    }
}

@Composable
private fun BatteryCard() {
    val stage = LocalStage.current
    val power = remember(stage.moment) { stage.model.device.power() }
    CardFrame(if (power.percent <= 15 && !power.charging) Color(0xFF9E2A20) else Color(0xFF226B4C), { stage.model.device.openSetting("android.intent.action.POWER_USAGE_SUMMARY") }) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Label("Battery", Yiu.text(15, 20, 600), Color.White)
            if (power.charging) Symbol(Symbols.Bolt, 20.dp, Color.White)
        }
        Label("${power.percent}%", Yiu.text(42, 50, 500), Color.White, lines = 1)
        Label(Times.power(power, LocalDateTime.now()), Yiu.second, Color.White, lines = 2)
    }
}

// Things on top of the pages

@Composable
private fun Overlays(page: Int) {
    val stage = LocalStage.current
    val model = stage.model
    val over = model.over
    val quiet = stage.quiet
    Box(Modifier.fillMaxSize()) {
        // The app drawer stays behind the menu of its apps.
        val menu = (over as? Over.Menu)?.kind == 'a'
        val open = menu || over == Over.Drawer
        // Building the drawer takes longer than one frame, so that happens once, while nothing else does. Opening only moves it.
        var built by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { delay(1200); built = true }
        val part = animateFloatAsState(if (open) 1f else 0f, if (quiet) snap() else tween(if (open) Motion.SCREEN else 200, easing = Motion.settle), label = "drawer")
        val seen by remember { derivedStateOf { part.value > 0f } }
        if (built || open || seen) Box(
            Modifier.layout { it, limits ->
                val all = it.measure(limits)
                layout(all.width, all.height) {
                    // Not placed is not drawn, and no finger finds it.
                    if (open || seen) all.placeWithLayer(0, 0) { alpha = (part.value * 1.6f).coerceAtMost(1f); translationY = (1f - part.value) * size.height / 5 }
                }
            },
        ) { While({ model.over == Over.Drawer || (model.over as? Over.Menu)?.kind == 'a' }) { DrawerView(over == Over.Drawer) } }
        // One dark ground for all, so that it does not flicker between a menu and what it opens.
        AnimatedVisibility(over != null && over != Over.Drawer && over != Over.Searching, enter = fadeIn(tween(Motion.QUICK)), exit = if (quiet) ExitTransition.None else fadeOut(tween(Motion.QUICK)), label = "ground") {
            Box(Modifier.fillMaxSize()) { Scrim { model.back() } }
        }
        AnimatedContent(
            over.takeIf { it != Over.Drawer }, Modifier.fillMaxSize(), label = "over",
            transitionSpec = { (into(targetState, stage) togetherWith if (quiet) ExitTransition.None else outOf(initialState, stage)) using null },
        ) { now ->
            While({ model.over == now }) {
                Box(Modifier.fillMaxSize()) {
                    when (now) {
                        null, Over.Drawer -> Unit
                        is Over.InFolder -> FolderView(now.id)
                        is Over.AddTo -> AddApps(now.folder)
                        Over.Searching -> SearchView()
                        is Over.Menu -> MenuView(now)
                        is Over.Colours -> ColourSheet(now.folder)
                        Over.Apps -> AppsSheet("Add an app", { model.layout?.holds(it) == true }) { app -> model.over = null; model.step { it.place(app, Target.At(page, .5f, .35f)) } }
                        Over.Stickers -> StickerSheet(page)
                        Over.Writing -> WordsSheet(page)
                        is Over.RemovePage -> AskSheet("Remove this page?", "Its icons go from Home. The apps stay in the app drawer.", "Remove page") { model.over = null; model.change { it.removePage(now.number) } }
                        is Over.Peek -> PeekView(now.app)
                        Over.AskLock -> LockSheet()
                        is Over.Pick -> PickSheet(now.gesture)
                        Over.StartAgain -> AskSheet("Start again?", "Home becomes as on a new phone. You can undo this for a day.", "Start again") { model.over = null; model.startAgain() }
                        is Over.Widgets -> WidgetSheet(now.packageName, page)
                        Over.Wallpapers -> WallpaperSheet()
                        is Over.Offered -> OfferedSheet(now.offer.name, now.offer.app, "this widget", now.offer.picture) { stage.outside.add(now.offer) { widget -> model.add(widget, page) } }
                        is Over.Pinning -> OfferedSheet(now.pin.entry.name, now.pin.app, "“${now.pin.entry.name}”", now.pin.picture, true) { model.add(now.pin, page) }
                    }
                }
            }
        }
    }
}

/** What is on its way out cannot be tapped again. */
@Composable
private fun While(there: () -> Boolean, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalThere provides rememberUpdatedState(there), content = content)

private val LocalThere = staticCompositionLocalOf<State<() -> Boolean>> { mutableStateOf({ true }) }

/** Goes on the parts of an overlay that can be tapped. From the moment it closes, it takes no more taps. */
@Composable
internal fun Modifier.untouchable(): Modifier {
    val there = LocalThere.current
    return pointerInput(there) {
        awaitPointerEventScope {
            while (true) { val event = awaitPointerEvent(PointerEventPass.Initial); if (!there.value()) event.changes.forEach { it.consume() } }
        }
    }
}

private fun into(over: Over?, stage: Stage): EnterTransition = when (over) {
    null, Over.Drawer -> EnterTransition.None
    is Over.Menu -> fadeIn(tween(90)) + scaleIn(Motion.bouncy(), .7f, stage.origin(stage.menuAt))
    is Over.Peek -> fadeIn(tween(120)) + scaleIn(Motion.soft(), .6f)
    is Over.InFolder -> fadeIn(tween(120)) + scaleIn(Motion.soft(), .35f, stage.origin(stage.folderFrom))
    Over.Searching -> fadeIn(tween(Motion.QUICK)) + slideInVertically(tween(Motion.SCREEN, easing = Motion.settle)) { it / 12 }
    else -> Motion.sheetIn
}

private fun outOf(over: Over?, stage: Stage): ExitTransition = when (over) {
    null, Over.Drawer -> ExitTransition.None
    is Over.Menu -> fadeOut(tween(110)) + scaleOut(tween(130), .85f, stage.origin(stage.menuAt))
    is Over.InFolder -> fadeOut(tween(150)) + scaleOut(tween(180), .4f, stage.origin(stage.folderFrom))
    is Over.Peek -> fadeOut(tween(130)) + scaleOut(tween(150), .8f)
    Over.Searching -> fadeOut(tween(130))
    else -> Motion.sheetOut
}

@Composable
private fun BoxScope.FolderView(id: String) {
    val stage = LocalStage.current
    val model = stage.model
    val folder = model.layout?.folder(id)
    LaunchedEffect(folder == null) { if (folder == null && model.over == Over.InFolder(id)) model.over = null }
    if (folder != null) {
        val settings = model.settings
        val full = settings.folderFull
        val (_, color) = folderColors[if (folder.color >= 0) folder.color.coerceAtMost(folderColors.lastIndex) else settings.folderColor]
        // Names in a dark folder are white.
        val tinted = folder.color.let { if (it >= 0) it else settings.folderColor } > 0
        val ground = if (full) Color.Transparent else if (tinted) color else Yiu.colors.surface
        val ink = if (full || tinted && color != Color.White) Color.White else if (tinted) LightColors.ink else Yiu.colors.ink
        if (full) Box(Modifier.matchParentSize().background(if (tinted && color != Color.White) color.copy(alpha = .94f) else Color(0xE60C0D11)).clickable(remember { MutableInteractionSource() }, null) { model.over = null })
        Column(Modifier.untouchable().align(Alignment.Center).then(if (full) Modifier.fillMaxHeight() else Modifier).safeDrawingPadding().padding(horizontal = 16.dp).widthIn(max = 560.dp), Arrangement.spacedBy(10.dp)) {
            Label("Folder name", Yiu.second, Color.White, Modifier.padding(start = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                var name by remember(id) { mutableStateOf(folder.name) }
                val focus = androidx.compose.ui.platform.LocalFocusManager.current
                BasicTextField(
                    name, { name = it.take(40); model.change { l -> l.rename(id, name) } }, Modifier.weight(1f).semantics { contentDescription = "Folder name" },
                    textStyle = Yiu.heading.copy(color = Color.White), singleLine = true, cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { focus.clearFocus() },
                    decorationBox = { field -> Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).background(Color(0x40FFFFFF)).padding(horizontal = 18.dp), Alignment.CenterStart) { field() } },
                )
                RoundButton(Symbols.Close, "Close", Color(0x40FFFFFF), Color.White) { model.over = null }
            }
            Column(Modifier.fillMaxWidth().then(if (full) Modifier.weight(1f) else Modifier.heightIn(max = 430.dp)).clip(CardShape).background(ground).onGloballyPositioned { stage.folderArea = it.boundsInRoot() }.verticalScroll(rememberScrollState()).padding(top = 20.dp, start = 6.dp, end = 6.dp)) {
                (folder.apps + "").chunked(settings.inside).forEachIndexed { r, row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                        row.forEachIndexed { c, app ->
                            if (app.isEmpty()) Column(
                                Modifier.weight(1f).clickable(role = Role.Button) { model.over = Over.AddTo(id) }, horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(Modifier.size(if (settings.inside == 5) 52.dp else 60.dp).clip(iconShape()).background(if (ink == Color.White) Color(0x33FFFFFF) else Yiu.colors.control), Alignment.Center) { Symbol(Symbols.Plus, color = ink) }
                                Label("Add app", Yiu.text(14, 19, 500), ink, modifier = Modifier.padding(top = 5.dp), lines = 1)
                            } else key(app) { Spotted('f', app, 0, r * settings.inside + c, Modifier.weight(1f)) { ItemView(AppItem(app), 'f', size = if (settings.inside == 5) 52.dp else 60.dp, ink = ink) } }
                        }
                        repeat(settings.inside - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** A white card from the bottom. */
@Composable
internal fun BoxScope.Sheet(title: String, content: @Composable ColumnScope.() -> Unit) {
    val model = LocalStage.current.model
    Column(
        Modifier.untouchable().align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.statusBars).widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(Yiu.colors.surface).clickable(remember { MutableInteractionSource() }, null) {}.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)).padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Label(title, Yiu.heading)
            RoundButton(Symbols.Close, "Close") { model.over = null }
        }
        content()
    }
}

@Composable
private fun BoxScope.AddApps(folder: String) = Sheet("Add apps") {
    val model = LocalStage.current.model
    val now = model.layout?.folder(folder)
    val all = remember(model.apps) { Search.apps(model.apps.values.filter { it.id !in model.settings.secret }, "") }
    // The folder goes when it has fewer than two apps, so the last two cannot be taken out here.
    LazyColumn(Modifier.heightIn(max = 460.dp).padding(top = 8.dp)) {
        items(all, { it.id }) { app ->
            val on = now != null && app.id in now.apps
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Checkbox) {
                    if (!on) model.change { it.place(app.id, Target.Onto(folder)) }
                    else if (now.apps.size > 2) model.change { it.place(app.id, Target.Free(it.pages.lastIndex)) }
                }.semantics { if (on) contentDescription = "${app.name}, in this folder" }.padding(vertical = 7.dp),
                Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
            ) {
                AppIcon(app.id, 46.dp)
                Label(app.name, Yiu.row, modifier = Modifier.weight(1f), lines = 1)
                if (on) Symbol(Symbols.Check, 24.dp, Yiu.colors.accentInk) else Symbol(Symbols.Plus, 24.dp, Yiu.colors.muted)
            }
        }
    }
}

@Composable
private fun MenuLine(symbol: Symbols, text: String, danger: Boolean = false, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    val color = if (danger) Yiu.colors.danger else Yiu.colors.ink
    Symbol(symbol, 21.dp, color)
    Label(text, Yiu.text(16, 21, 500), color, lines = 1)
}

/** The menu of the thing that is held, beside it. */
@Composable
private fun BoxScope.MenuView(menu: Over.Menu) {
    val stage = LocalStage.current
    val model = stage.model
    // The menu keeps its words while it fades away, even if the icon it belongs to has changed.
    val layout = remember { model.layout }
    val folder = layout?.folder(menu.id)
    val locked = model.settings.lock
    fun edit() { model.edit(layout?.pageOf(menu.id) ?: 0); model.picked = listOf(menu.id) }
    val density = LocalDensity.current
    var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var whole by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val at = remember { stage.menuAt }
    Box(Modifier.matchParentSize().safeDrawingPadding().onSizeChanged { whole = it })
    val gap = with(density) { 12.dp.toPx() }
    // The held icon stays bright on top of the dark screen.
    val icon = remember { layout?.thing(menu.id)?.takeIf { menu.kind == 'i' }?.let { model.room?.size(it)?.first } ?: if (menu.kind == 'd') at.width / density.density * .9f else 60f }.coerceIn(24f, 200f).coerceAtMost(if (menu.kind == 'd') model.settings.icon.toFloat() else 200f).dp
    if (menu.kind in "idaf") Box(Modifier.offset { IntOffset(at.left.roundToInt(), at.top.roundToInt()) }.size(with(density) { at.width.toDp() }, with(density) { at.height.toDp() }), Alignment.TopCenter) {
        if (folder != null) FolderIcon(folder, icon) else AppIcon(menu.id, icon)
    }
    Column(
        Modifier.offset {
            val x = (at.center.x - size.width / 2).coerceIn(gap, (whole.width - size.width - gap).coerceAtLeast(gap))
            val above = at.top - size.height - gap
            val y = if (above > gap * 3) above else (at.bottom + gap).coerceAtMost((whole.height - size.height).toFloat()).coerceAtLeast(gap * 3)
            IntOffset(x.roundToInt(), y.roundToInt())
        }.untouchable().onSizeChanged { size = it }.width(226.dp).clip(CardShape).background(Yiu.colors.surface).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
    ) {
        when {
            menu.kind == 'w' -> {
                val stack = layout?.widget(menu.id)
                val shown = stack?.all?.getOrNull(stage.shown[menu.id] ?: 0) ?: stack
                if (!locked) MenuLine(Symbols.Hand, "Size and place") { edit() }
                if (stack != null && stack.more.isNotEmpty()) MenuLine(Symbols.Widget, "Take out of the stack") { model.over = null; stage.shown.remove(menu.id); model.change { it.unstack(menu.id, stack.all.indexOf(shown)) } }
                if (!locked) MenuLine(Symbols.Delete, "Remove widget", true) {
                    model.over = null
                    val number = shown?.number ?: return@MenuLine
                    stage.shown.remove(menu.id)
                    model.change { it.removeWidget(number) }
                    if (number !in model.widgets()) stage.outside.forget(number)
                }
            }
            menu.kind == 's' -> {
                MenuLine(Symbols.Hand, "Size and place") { edit() }
                MenuLine(Symbols.Delete, "Remove", true) { model.over = null; model.change { it.remove(menu.id) } }
            }
            folder != null -> {
                MenuLine(Symbols.Move, "Open") { model.over = Over.InFolder(menu.id) }
                MenuLine(Symbols.Plus, "Add apps") { model.over = Over.AddTo(menu.id) }
                MenuLine(Symbols.Theme, "Colour") { model.over = Over.Colours(menu.id) }
                if (menu.kind == 'i') MenuLine(if (folder.large) Symbols.Minus else Symbols.App, if (folder.large) "Make it small" else "Make it large") {
                    model.over = null
                    if (folder.large) model.change { l -> l.editFolder(menu.id) { it.copy(large = false) }.edit(menu.id) { it.copy(size = 0) } }
                    else { model.change { l -> l.enlarged(menu.id, model.room!!) }; if (model.layout?.folder(menu.id)?.large != true) stage.outside.say("This page has no room for a large folder.") }
                }
                if (menu.kind == 'i' && !locked) MenuLine(Symbols.Hand, "Size and place") { edit() }
                if (!locked) MenuLine(Symbols.Delete, "Remove folder, keep apps", true) { model.over = null; model.change { it.open(menu.id) } }
            }
            else -> {
                val shortcuts by produceState(emptyList<Shortcut>(), menu.id) { value = withContext(Dispatchers.IO) { model.device.shortcuts(menu.id) } }
                val packageName = model.packageOf(menu.id)
                for (shortcut in shortcuts) MenuLine(Symbols.Forward, shortcut.name) { model.over = null; shortcut.open() }
                if (shortcuts.isNotEmpty()) Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).height(1.dp).background(Yiu.colors.line))
                if (remember(packageName) { stage.outside.offers().any { it.packageName == packageName } }) MenuLine(Symbols.Grid, "Add widget") { model.over = Over.Widgets(packageName) }
                MenuLine(Symbols.Info, "App details") { model.over = null; model.device.details(menu.id) }
                if (menu.kind == 'i' && !locked) MenuLine(Symbols.Hand, "Size and place") { edit() }
                if (locked) Unit
                else if (layout?.holds(menu.id) == true) MenuLine(Symbols.Delete, "Remove from Home", true) { model.back(); model.change { it.remove(menu.id) } }
                else MenuLine(Symbols.Plus, "Add to Home") { model.back(); model.change { it.place(menu.id, Target.Free(it.pages.lastIndex)) } }
            }
        }
    }
}

@Composable
private fun BoxScope.WidgetSheet(start: String?, page: Int) = Sheet("Add a widget") {
    val stage = LocalStage.current
    val model = stage.model
    val own = remember { listOf(Offer("", "YiuOS", "Today", "today", false, 2) { null }, Offer("", "YiuOS", "Battery", "battery", false, 2) { null }) }
    val all by produceState(own) { value = own + withContext(Dispatchers.IO) { stage.outside.offers() } }
    var chosen by remember { mutableStateOf(start.orEmpty()) }
    val groups = all.distinctBy { it.packageName }
    Label("Tap one to add it.", Yiu.second, Yiu.colors.muted, Modifier.padding(top = 4.dp, bottom = 12.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        for (group in groups) Chip(group.app, chosen == group.packageName, Yiu.colors.control) { chosen = group.packageName }
    }
    Column(Modifier.padding(top = 12.dp).heightIn(max = 420.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        for (row in all.filter { it.packageName == chosen }.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Many previews are white, so they need something dark behind them.
            for (offer in row) Column(
                Modifier.weight(1f).clip(CardShape).clickable(role = Role.Button) {
                    model.over = null
                    if (offer.packageName.isEmpty()) model.add(Widget((model.widgets().minOrNull() ?: 0).coerceAtMost(0) - 1, offer.kind, offer.wide, offer.rows), page)
                    else stage.outside.add(offer) { widget -> model.add(widget, page) }
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().height(152.dp).clip(CardShape).background(if (offer.packageName.isEmpty()) Yiu.colors.control else Color(0xFF565A68)).border(1.dp, Yiu.colors.line, CardShape), Alignment.Center) {
                    val picture by produceState<ImageBitmap?>(null, offer.kind) { value = withContext(Dispatchers.IO) { offer.picture() } }
                    when (offer.kind) { "today" -> Today(); "battery" -> BatteryCard(); else -> picture?.let { Image(it, null, Modifier.fillMaxSize().padding(10.dp), contentScale = ContentScale.Fit) } }
                }
                Label(offer.name, Yiu.text(15, 20, 600), modifier = Modifier.padding(top = 6.dp), align = TextAlign.Center, lines = 2)
                Label("${if (offer.wide) 4 else 2} × ${offer.rows}", Yiu.second, Yiu.colors.muted, Modifier.padding(bottom = 6.dp))
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun BoxScope.OfferedSheet(name: String, app: String, what: String, look: () -> ImageBitmap?, icon: Boolean = false, add: () -> Unit) = Sheet("Add to Home?") {
    val stage = LocalStage.current
    val model = stage.model
    val picture by produceState<ImageBitmap?>(null, look) { value = withContext(Dispatchers.IO) { look() } }
    Label("$app would like to put $what on Home.", Yiu.second, Yiu.colors.muted, Modifier.padding(top = 4.dp, bottom = 12.dp))
    Box(Modifier.fillMaxWidth().height(180.dp).clip(CardShape).background(Color(0xFF565A68)), Alignment.Center) { picture?.let { Image(it, name, if (icon) Modifier.size(104.dp).clip(RoundedCornerShape(30.dp)) else Modifier.fillMaxSize().padding(12.dp), contentScale = ContentScale.Fit) } }
    Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(10.dp)) {
        WideButton("Cancel", Modifier.weight(1f), main = false) { model.over = null }
        WideButton("Add", Modifier.weight(1.5f)) { model.over = null; add() }
    }
}

private val wallpapers = listOf(
    "Dunes" to R.drawable.wallpaper_dunes, "Aegean" to R.drawable.wallpaper_aegean, "Pines" to R.drawable.wallpaper_pines,
    "Night" to R.drawable.wallpaper_night, "Glow" to R.drawable.wallpaper_glow, "Paper" to R.drawable.wallpaper_paper,
)

@Composable
private fun BoxScope.WallpaperSheet() = Sheet("Wallpaper") {
    val stage = LocalStage.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 14.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        for (row in wallpapers.chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for ((name, picture) in row) Column(Modifier.weight(1f).clickable(enabled = !busy, role = Role.Button) {
                busy = true
                scope.launch {
                    withContext(Dispatchers.IO) { stage.model.device.setWallpaper(picture) }
                    stage.model.over = null
                }
            }, horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(picture), null, Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(18.dp)), contentScale = ContentScale.Crop)
                Label(name, Yiu.text(14, 19, 500), modifier = Modifier.padding(top = 5.dp))
            }
        }
        if (busy) Label("Setting the wallpaper", Yiu.second, Yiu.colors.muted)
    }
}

// Search

@Composable
private fun BoxScope.SearchView() {
    val stage = LocalStage.current
    val model = stage.model
    val device = model.device
    var words by remember { mutableStateOf("") }
    val apps = remember(words, model.apps, model.settings.secret) { Search.apps(model.apps.values.filter { it.id !in model.settings.secret }, words) }
    val sum = remember(words) { Sums.answer(words) }
    val settings = remember(words) { Search.settings(words) }
    val people by produceState(emptyList<Person>(), words, stage.moment) { delay(80); value = withContext(Dispatchers.IO) { device.people(words) } }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun close() { model.over = null }

    Column(Modifier.untouchable().matchParentSize().background(Yiu.colors.background).clickable(remember { MutableInteractionSource() }, null) {}.safeDrawingPadding().padding(horizontal = 16.dp)) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
            if (sum != null) item("sum") { Column { SectionTitle("Answer"); YiuCard { Label("= $sum", Yiu.text(30, 38, 500), modifier = Modifier.padding(vertical = 14.dp)) } } }
            if (apps.isNotEmpty()) {
                item("apps") { SectionTitle("Apps") }
                val shown = if (words.isBlank()) apps else apps.take(8)
                items(shown.chunked(4), { it[0].id }) { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                        for (app in row) Box(Modifier.weight(1f)) { ItemView(AppItem(app.id), 'f') }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            if (people.isNotEmpty()) item("people") {
                Column {
                    SectionTitle("People")
                    YiuCard {
                        people.forEachIndexed { i, person ->
                            Row(Modifier.fillMaxWidth().rowLine(i == people.lastIndex).padding(vertical = 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                                Box(Modifier.size(48.dp).clip(CircleShape).background(Yiu.colors.control), Alignment.Center) { Label(person.name.take(1).uppercase(), Yiu.button) }
                                Column(Modifier.weight(1f)) { Label(person.name, Yiu.row, lines = 1); Label(person.number, Yiu.second, Yiu.colors.muted, lines = 1) }
                                RoundButton(Symbols.Message, "Message ${person.name}") { close(); device.write(person.number) }
                                RoundButton(Symbols.Phone, "Call ${person.name}") { close(); device.call(person.number) }
                            }
                        }
                    }
                }
            }
            if (settings.isNotEmpty()) item("settings") {
                Column {
                    SectionTitle("Settings")
                    YiuCard { settings.forEachIndexed { i, it -> Found(Symbols.Settings, it.name, it.group, i == settings.lastIndex) { close(); device.openSetting(it.action) } } }
                }
            }
            if (words.isNotBlank()) item("more") {
                Column {
                    SectionTitle("More")
                    YiuCard {
                        if (!device.seesPeople) Found(Symbols.User, "Search your contacts too", "They stay on this phone", false) { stage.outside.ask(android.Manifest.permission.READ_CONTACTS) }
                        Found(Symbols.Browser, "Search the web", "DuckDuckGo, in your browser", true) { close(); device.web(words.trim()) }
                    }
                }
            }
        }
        Row(Modifier.padding(vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            SearchField(words, "Search apps, people, settings", { words = it }, Modifier.weight(1f).border(2.dp, Yiu.colors.accentInk, CircleShape).focusRequester(focus)) {
                if (sum == null) { if (apps.isNotEmpty() && words.isNotBlank()) { focus.freeFocus(); stage.openApp(apps[0].id) } else if (words.isNotBlank()) { close(); device.web(words.trim()) } }
            }
            RoundButton(Symbols.Close, "Close search") { close() }
        }
    }
}

@Composable
private fun Found(symbol: Symbols, title: String, second: String, last: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().rowLine(last).clickable(role = Role.Button, onClick = onClick).padding(vertical = 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(Yiu.colors.control), Alignment.Center) { Symbol(symbol, 20.dp) }
    Column(Modifier.weight(1f)) { Label(title, Yiu.row); Label(second, Yiu.second, Yiu.colors.muted) }
}
