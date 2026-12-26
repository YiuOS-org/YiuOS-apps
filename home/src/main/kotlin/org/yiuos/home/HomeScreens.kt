package org.yiuos.home

import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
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
}

/** A widget that can be added. */
class Offer(val packageName: String, val app: String, val name: String, val kind: String, val wide: Boolean, val rows: Int, val picture: () -> ImageBitmap?)

/** A thing on the screen that can be held or dropped on. Kinds: i icon on a page, d dock, f in the open folder, w widget, a in the app drawer. */
private class Spot(val kind: Char, val id: String, val page: Int, val index: Int, val area: Rect)

private class Drag(val kind: Char, val id: String, at: Offset, val from: Rect) {
    var at by mutableStateOf(at)
}

/** Everything the parts of the screen share. */
class Stage(val model: HomeModel, val outside: Outside) {
    private val spots = HashMap<String, Spot>()
    internal var ink by mutableStateOf(Color.White)
    private var dragged by mutableStateOf<Drag?>(null)
    internal var menuAt by mutableStateOf(Rect.Zero)
    internal var pageArea = Rect.Zero
    internal var dockArea = Rect.Zero
    internal var folderArea = Rect.Zero
    /** Makes "today" and the battery fresh. */
    internal var moment by mutableLongStateOf(System.currentTimeMillis())

    internal val dragging get() = dragged != null
    internal val dragPoint get() = dragged?.at
    internal val dragId get() = dragged?.id
    internal val dragKind get() = dragged?.kind
    internal val dragFrom get() = dragged?.from

    internal fun put(kind: Char, id: String, page: Int, index: Int, area: Rect) { spots["$kind$page/$id"] = Spot(kind, id, page, index, area) }
    internal fun drop(kind: Char, id: String, page: Int) { spots.remove("$kind$page/$id") }

    private fun spot(at: Offset, page: Int, kinds: String) = spots.values.firstOrNull { it.kind in kinds && (it.kind in "dfa" || it.page == page) && it.area.contains(at) }

    /** The person held a finger at a place. Says whether that means something here. */
    internal fun hold(at: Offset, page: Int): Boolean {
        val inFolder = model.over is Over.InFolder
        val inDrawer = model.over == Over.Drawer
        if (!inFolder && !inDrawer && model.over != null) return false
        val spot = spot(at, page, if (inFolder) "f" else if (inDrawer) "a" else "idw")
        if (spot == null) {
            if (inFolder || inDrawer) return false
            model.over = Over.HomeMenu
        } else {
            menuAt = spot.area
            held = spot
            model.over = Over.Menu(spot.kind, spot.id)
        }
        return true
    }
    private var held: Spot? = null

    internal fun drag(at: Offset) {
        val now = dragged
        if (now != null) { now.at = at; return }
        val spot = held ?: return
        model.over = null
        dragged = Drag(spot.kind, spot.id, at, spot.area)
    }

    internal fun release(page: Int, cancelled: Boolean) {
        val now = dragged
        val place = now?.let { target(it.at, page) }
        dragged = null
        held = null
        if (now == null || cancelled) return
        if (now.kind == 'w') { model.change { it.moveWidget(now.id.toInt(), page, widgetIndex(now.at, page)) }; return }
        if (place != null) model.change { it.place(now.id, place) }
    }

    private fun widgetIndex(at: Offset, page: Int): Int {
        val spot = spot(at, page, "w") ?: return Int.MAX_VALUE
        return if (at.x < spot.area.center.x) spot.index else spot.index + 1
    }

    internal fun target(at: Offset, page: Int): Target? {
        val now = dragged ?: return null
        val spot = spot(at, page, "id")
        if (spot != null && spot.id != now.id) {
            val part = (at.x - spot.area.left) / spot.area.width
            if (part in .28f..(.72f) && !now.id.startsWith("folder:")) return Target.Onto(spot.id)
            val index = if (part < .5f) spot.index else spot.index + 1
            return if (spot.kind == 'd') Target.Dock(index) else Target.At(page, index)
        }
        if (spot != null) return null
        if (dockArea.contains(at)) return Target.Dock(if (at.x < dockArea.center.x) 0 else Int.MAX_VALUE)
        return Target.At(page, Int.MAX_VALUE)
    }

    /** Where to draw the mark for a drop: a line between icons, or a square on one. */
    internal fun mark(at: Offset, page: Int): Rect? {
        val spot = spot(at, page, "id") ?: return null
        val icon = spot.area.width.coerceAtMost(spot.area.height) * .82f
        return when (target(at, page)) {
            null -> null
            is Target.Onto -> Rect(Offset(spot.area.center.x - icon / 2, spot.area.top), androidx.compose.ui.geometry.Size(icon, icon))
            else -> {
                val x = if (at.x < spot.area.center.x) spot.area.left else spot.area.right
                Rect(Offset(x - icon * .03f, spot.area.top), androidx.compose.ui.geometry.Size(icon * .06f, icon))
            }
        }
    }

    internal fun openApp(id: String) { model.over = null; model.device.open(id) }
}

internal val LocalStage = staticCompositionLocalOf<Stage> { error("No stage") }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreens(stage: Stage) = CompositionLocalProvider(LocalStage provides stage) {
    val model = stage.model
    val layout = model.layout
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val count by rememberUpdatedState((layout?.pages?.size ?: 1) + if (stage.dragging) 1 else 0)
    val pager = rememberPagerState { count }
    BackHandler { if (model.over != null) model.back() else scope.launch { pager.animateScrollToPage(0) } }
    LaunchedEffect(model) { model.toFirstPage = { scope.launch { pager.animateScrollToPage(0) } } }

    // Holding a dragged thing at the side turns the page.
    val side = stage.dragPoint?.let { at -> if (at.x < stage.pageArea.left + stage.pageArea.width * .07f) -1 else if (at.x > stage.pageArea.right - stage.pageArea.width * .07f) 1 else 0 } ?: 0
    LaunchedEffect(side) {
        while (side != 0) { delay(700); pager.animateScrollToPage((pager.currentPage + side).coerceIn(0, count - 1)) }
    }

    Box(
        Modifier.fillMaxSize().pointerInput(stage) {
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
                if (moved != null || !stage.hold(down.position, pager.currentPage)) return@awaitEachGesture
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
                stage.release(pager.currentPage, cancelled)
            }
        },
    ) {
        if (layout != null) {
            // What lies behind a menu or search is not there for a screen reader either.
            Column(Modifier.fillMaxSize().then(if (model.over != null) Modifier.clearAndSetSemantics { } else Modifier).pointerInput(Unit) {
                var way = 0f
                detectVerticalDragGestures(onDragStart = { way = 0f }, onDragEnd = { if (way < -40.dp.toPx()) model.over = Over.Drawer }) { _, by -> way += by }
            }.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
                BoxWithConstraints(
                    Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { stage.pageArea = it.boundsInRoot() },
                ) {
                    // Larger text needs higher rows.
                    val row = 78 + with(LocalDensity.current) { Yiu.second.lineHeight.toDp().value }.roundToInt()
                    val room = Room(maxHeight.value.toInt() - 14, row)
                    // The keyboard makes the screen smaller for a while. That must not move any icons.
                    val free = model.over == null && !WindowInsets.isImeVisible
                    LaunchedEffect(room, free) { if (free) { delay(300); model.fit(room) } }
                    HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { index ->
                        PageView(layout.pages.getOrNull(index) ?: Page(), index, room)
                    }
                }
                Dots(count, pager.currentPage)
                Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 14.dp), Alignment.Center) { SearchPill({ model.over = Over.Drawer }) { model.over = Over.Searching } }
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 8.dp).heightIn(min = 72.dp).onGloballyPositioned { stage.dockArea = it.boundsInRoot() }, Arrangement.SpaceEvenly) {
                    layout.dock.forEachIndexed { i, item -> Spotted('d', item.id, 0, i, Modifier.weight(1f)) { ItemView(item, 'd', label = false) } }
                }
            }
            if (stage.dragging && stage.dragKind != 'w') DropMark(pager.currentPage)
            Overlays(pager.currentPage)
            Dragged()
        }
    }
}

/** Tells the stage where a thing is, for as long as it is shown. */
@Composable
internal fun Spotted(kind: Char, id: String, page: Int, index: Int, modifier: Modifier, content: @Composable () -> Unit) {
    val stage = LocalStage.current
    DisposableEffect(kind, id, page) { onDispose { stage.drop(kind, id, page) } }
    Box(
        modifier.onGloballyPositioned { stage.put(kind, id, page, index, it.boundsInRoot()) }.alpha(if (stage.dragId == id && stage.dragKind == kind) 0f else 1f),
        Alignment.TopCenter,
    ) { content() }
}

@Composable
private fun PageView(page: Page, number: Int, room: Room) {
    // Scrolling is only needed when one thing alone is higher than the screen.
    Column(Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 14.dp).then(if (room.fits(page)) Modifier else Modifier.verticalScroll(rememberScrollState()))) {
        var index = 0
        for (line in page.lines) {
            Row(Modifier.fillMaxWidth().padding(bottom = Room.GAP.dp).height(Room.heightOf(line.maxOf { it.rows }).dp), Arrangement.spacedBy(Room.GAP.dp)) {
                for (widget in line) key(widget.number) { Spotted('w', "${widget.number}", number, index++, Modifier.weight(1f).fillMaxHeight()) { WidgetView(widget) } }
                if (line.size == 1 && !line[0].wide) Spacer(Modifier.weight(1f))
            }
        }
        if (room.fits(page)) Spacer(Modifier.weight(1f))
        page.items.chunked(Room.COLUMNS).forEachIndexed { r, row ->
            Row(Modifier.fillMaxWidth().height(room.iconRow.dp)) {
                row.forEachIndexed { c, item -> key(item.id) { Spotted('i', item.id, number, r * Room.COLUMNS + c, Modifier.weight(1f).fillMaxHeight()) { ItemView(item, 'i') } } }
                repeat(Room.COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun rememberIcon(id: String): ImageBitmap? {
    val model = LocalStage.current.model
    val icon by produceState<ImageBitmap?>(null, id, model.look) { value = withContext(Dispatchers.IO) { model.device.icon(id) } }
    return icon
}

@Composable
private fun AppIcon(id: String, size: Dp = 60.dp) {
    val icon = rememberIcon(id)
    Box(Modifier.size(size).clip(IconShape)) { if (icon != null) Image(icon, null, Modifier.fillMaxSize()) }
}

@Composable
private fun FolderIcon(folder: Folder) = Box(Modifier.size(60.dp).clip(IconShape).background(Color(0x66FFFFFF)).padding(8.dp)) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (row in folder.apps.take(4).chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { for (app in row) key(app) { AppIcon(app, 20.dp) } }
    }
}

/** Text on the wallpaper has a shadow, so that it can be read on any picture. */
@Composable
private fun OnWallpaper(text: String, modifier: Modifier = Modifier) {
    val ink = LocalStage.current.ink
    Label(text, Yiu.text(14, 19, 500).copy(shadow = if (ink == Color.White) Shadow(Color(0xB0000000), Offset(0f, 2f), 7f) else null), ink, modifier, 1, TextAlign.Center)
}

@Composable
internal fun ItemView(item: Item, kind: Char, label: Boolean = true, onOpen: (() -> Unit)? = null) {
    val stage = LocalStage.current
    val counts by Badges.counts.collectAsState()
    val apps = if (item is Folder) item.apps else listOf(item.id)
    val count = apps.mapNotNull { stage.model.apps[it]?.packageName }.distinct().sumOf { counts[it] ?: 0 }
    val name = if (item is Folder) item.name else stage.model.name(item.id)
    val open = onOpen ?: { if (item is Folder) stage.model.over = Over.InFolder(item.id) else stage.openApp(item.id) }
    Column(
        Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, onClick = open).clearAndSetSemantics {
            contentDescription = name + (if (item is Folder) ", folder" else "") + if (count > 0) ", $count new" else ""
            role = Role.Button
            onClick { open(); true }
            // Without this, a screen reader could not reach the menu.
            onLongClick("Options") { stage.model.over = Over.Menu(kind, item.id); true }
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            if (item is Folder) FolderIcon(item) else AppIcon(item.id)
            if (count > 0) Badge(count, Modifier.align(Alignment.TopEnd).offset(5.dp, (-5).dp))
        }
        if (label) { Spacer(Modifier.height(5.dp)); if (kind in "fa") Label(name, Yiu.text(14, 19, 500), lines = 1, align = TextAlign.Center) else OnWallpaper(name) }
    }
}

@Composable
private fun Dots(count: Int, current: Int) = Row(
    Modifier.fillMaxWidth().height(14.dp).clearAndSetSemantics { contentDescription = "Page ${current + 1} of $count" },
    Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
) {
    val ink = LocalStage.current.ink
    if (count > 1) repeat(count) { Box(Modifier.size(if (it == current) 18.dp else 7.dp, 7.dp).clip(CircleShape).background(ink.copy(alpha = if (it == current) 1f else .55f))) }
}

@Composable
private fun SearchPill(allApps: () -> Unit, onClick: () -> Unit) = Row(
    Modifier.height(48.dp).clip(CircleShape).background(Color(0x99191021)).clickable(role = Role.Button, onClick = onClick)
        // A screen reader cannot swipe up for the app drawer.
        .semantics { customActions = listOf(CustomAccessibilityAction("All apps") { allApps(); true }) }.padding(horizontal = 20.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) { Symbol(Symbols.Search, 18.dp, Color.White); Label("Search", Yiu.button, Color.White) }

/** Shows where a dragged icon will land. */
@Composable
private fun DropMark(page: Int) {
    val stage = LocalStage.current
    val mark = stage.dragPoint?.let { stage.mark(it, page) }
    if (mark != null) with(LocalDensity.current) {
        Box(
            Modifier.offset { IntOffset(mark.left.roundToInt(), mark.top.roundToInt()) }.size(mark.width.toDp(), mark.height.toDp())
                .clip(if (mark.width < 20.dp.toPx()) CircleShape else IconShape).background(Color.White.copy(alpha = if (mark.width < 20.dp.toPx()) .95f else .45f)),
        )
    }
}

@Composable
private fun Dragged() {
    val stage = LocalStage.current
    val id = stage.dragId
    if (id != null) {
        val from = stage.dragFrom!!
        with(LocalDensity.current) {
            val item = stage.model.layout?.folder(id) ?: AppItem(id)
            val widget = if (stage.dragKind == 'w') stage.model.layout!!.pages.flatMap { it.widgets }.find { "${it.number}" == id } else null
            Box(
                Modifier.zIndex(9f).offset {
                    val at = stage.dragPoint ?: Offset.Zero
                    IntOffset((at.x - from.width / 2).roundToInt(), (at.y - if (widget != null) from.height / 2 else 36.dp.toPx()).roundToInt())
                }.size(from.width.toDp(), from.height.toDp()),
                Alignment.TopCenter,
            ) {
                if (widget != null) Box(Modifier.fillMaxSize().clip(CardShape).background(Color(0x99FFFFFF)))
                else if (item is Folder) FolderIcon(item) else AppIcon(id, 66.dp)
            }
        }
    }
}

// Widgets

@Composable
private fun WidgetView(widget: Widget) {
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
    Box(Modifier.fillMaxSize()) {
        // The app drawer stays behind the menu of its apps.
        val menu = (stage.model.over as? Over.Menu)?.kind == 'a'
        if (menu || stage.model.over == Over.Drawer) DrawerView(menu)
        when (val over = stage.model.over) {
            null, Over.Drawer -> Unit
            is Over.InFolder -> FolderView(over.id)
            is Over.AddTo -> AddApps(over.folder)
            Over.Searching -> SearchView()
            is Over.Menu -> MenuView(over)
            Over.HomeMenu -> HomeMenu()
            is Over.Widgets -> WidgetSheet(over.packageName, page)
            Over.Wallpapers -> WallpaperSheet()
        }
    }
}

@Composable
private fun BoxScope.Dim() { val model = LocalStage.current.model; Scrim { model.back() } }

@Composable
private fun BoxScope.FolderView(id: String) {
    val stage = LocalStage.current
    val model = stage.model
    val folder = model.layout?.folder(id)
    LaunchedEffect(folder == null) { if (folder == null) model.over = null }
    if (folder != null) {
        Dim()
        Column(Modifier.align(Alignment.Center).safeDrawingPadding().padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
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
            Column(Modifier.fillMaxWidth().heightIn(max = 430.dp).clip(CardShape).background(Yiu.colors.surface).onGloballyPositioned { stage.folderArea = it.boundsInRoot() }.verticalScroll(rememberScrollState()).padding(top = 20.dp, start = 6.dp, end = 6.dp)) {
                (folder.apps + "").chunked(Room.COLUMNS).forEachIndexed { r, row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                        row.forEachIndexed { c, app ->
                            if (app.isEmpty()) Column(
                                Modifier.weight(1f).clickable(role = Role.Button) { model.over = Over.AddTo(id) }, horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(Modifier.size(60.dp).clip(IconShape).background(Yiu.colors.control), Alignment.Center) { Symbol(Symbols.Plus) }
                                Label("Add app", Yiu.text(14, 19, 500), modifier = Modifier.padding(top = 5.dp), lines = 1)
                            } else key(app) { Spotted('f', app, 0, r * 4 + c, Modifier.weight(1f)) { ItemView(AppItem(app), 'f') } }
                        }
                        repeat(Room.COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** A white card from the bottom. */
@Composable
private fun BoxScope.Sheet(title: String, content: @Composable ColumnScope.() -> Unit) {
    val model = LocalStage.current.model
    Dim()
    Column(
        Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.statusBars).fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(Yiu.colors.surface).clickable(remember { MutableInteractionSource() }, null) {}.windowInsetsPadding(WindowInsets.navigationBars).padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 16.dp),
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
    val all = remember(model.apps) { Search.apps(model.apps.values.toList(), "") }
    // The folder goes when it has fewer than two apps, so the last two cannot be taken out here.
    LazyColumn(Modifier.heightIn(max = 460.dp).padding(top = 8.dp)) {
        items(all, { it.id }) { app ->
            val on = now != null && app.id in now.apps
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Checkbox) {
                    if (!on) model.change { it.place(app.id, Target.Onto(folder)) }
                    else if (now.apps.size > 2) model.change { it.place(app.id, Target.At(it.pages.lastIndex, Int.MAX_VALUE)) }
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
private fun MenuRow(symbol: Symbols, text: String, danger: Boolean = false, onClick: () -> Unit) = Row(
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
    val layout = model.layout
    val folder = layout?.folder(menu.id)
    Dim()
    val density = LocalDensity.current
    var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var whole by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val at = stage.menuAt
    Box(Modifier.matchParentSize().safeDrawingPadding().onSizeChanged { whole = it })
    val gap = with(density) { 12.dp.toPx() }
    // The held icon stays bright on top of the dark screen.
    if (menu.kind != 'w') Box(Modifier.offset { IntOffset(at.left.roundToInt(), at.top.roundToInt()) }.size(with(density) { at.width.toDp() }, with(density) { at.height.toDp() }), Alignment.TopCenter) {
        if (folder != null) FolderIcon(folder) else AppIcon(menu.id)
    }
    Column(
        Modifier.offset {
            val x = (at.center.x - size.width / 2).coerceIn(gap, (whole.width - size.width - gap).coerceAtLeast(gap))
            val above = at.top - size.height - gap
            val y = if (above > gap * 3) above else (at.bottom + gap).coerceAtMost((whole.height - size.height).toFloat()).coerceAtLeast(gap * 3)
            IntOffset(x.roundToInt(), y.roundToInt())
        }.onSizeChanged { size = it }.width(226.dp).clip(CardShape).background(Yiu.colors.surface).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
    ) {
        when {
            menu.kind == 'w' -> MenuRow(Symbols.Delete, "Remove widget", true) {
                model.over = null
                model.change { it.removeWidget(menu.id.toInt()) }
                stage.outside.forget(menu.id.toInt())
            }
            folder != null -> {
                MenuRow(Symbols.Move, "Open") { model.over = Over.InFolder(menu.id) }
                MenuRow(Symbols.Plus, "Add apps") { model.over = Over.AddTo(menu.id) }
                MenuRow(Symbols.Delete, "Remove folder, keep apps", true) { model.over = null; model.change { it.open(menu.id) } }
            }
            else -> {
                val shortcuts by produceState(emptyList<Shortcut>(), menu.id) { value = withContext(Dispatchers.IO) { model.device.shortcuts(menu.id) } }
                val packageName = model.apps[menu.id]?.packageName.orEmpty()
                for (shortcut in shortcuts) MenuRow(Symbols.Forward, shortcut.name) { model.over = null; shortcut.open() }
                if (shortcuts.isNotEmpty()) Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).height(1.dp).background(Yiu.colors.line))
                if (remember(packageName) { stage.outside.offers().any { it.packageName == packageName } }) MenuRow(Symbols.Grid, "Add widget") { model.over = Over.Widgets(packageName) }
                MenuRow(Symbols.Info, "App details") { model.over = null; model.device.details(menu.id) }
                if (layout?.holds(menu.id) == true) MenuRow(Symbols.Delete, "Remove from Home", true) { model.back(); model.change { it.remove(menu.id) } }
                else MenuRow(Symbols.Plus, "Add to Home") { model.back(); model.change { it.place(menu.id, Target.At(it.pages.lastIndex, Int.MAX_VALUE)) } }
            }
        }
    }
}

@Composable
private fun BoxScope.HomeMenu() = Sheet("Home screen") {
    val stage = LocalStage.current
    val model = stage.model
    Spacer(Modifier.height(8.dp))
    LinkRow(Symbols.Grid, "Add a widget") { model.over = Over.Widgets(null) }
    LinkRow(Symbols.Theme, "Wallpaper") { model.over = Over.Wallpapers }
    LinkRow(Symbols.Bell, if (model.device.showsBadges) "Badges are on" else "Show badges for new messages") { model.over = null; stage.outside.askForBadges() }
    if (!model.device.isHome) LinkRow(Symbols.Check, "Make this your home screen") { model.over = null; stage.outside.askToBeHome() }
    LinkRow(Symbols.Settings, "Phone settings") { model.over = null; model.device.openSetting(android.provider.Settings.ACTION_SETTINGS) }
}

@Composable
private fun LinkRow(symbol: Symbols, text: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable(role = Role.Button, onClick = onClick), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) { Symbol(symbol); Label(text, Yiu.row) }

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
                    if (offer.packageName.isEmpty()) model.change { l -> l.add(Widget((l.pages.flatMap { it.widgets }.minOfOrNull { it.number } ?: 0).coerceAtMost(0) - 1, offer.kind, offer.wide, offer.rows), page) }
                    else stage.outside.add(offer) { widget -> model.change { it.add(widget, page) } }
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
    val apps = remember(words, model.apps) { Search.apps(model.apps.values.toList(), words) }
    val sum = remember(words) { Sums.answer(words) }
    val settings = remember(words) { Search.settings(words) }
    val people by produceState(emptyList<Person>(), words, stage.moment) { delay(80); value = withContext(Dispatchers.IO) { device.people(words) } }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun close() { model.over = null }

    Column(Modifier.matchParentSize().background(Yiu.colors.background).clickable(remember { MutableInteractionSource() }, null) {}.safeDrawingPadding().padding(horizontal = 16.dp)) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
            if (sum != null) item("sum") { Column { SectionTitle("Answer"); YiuCard { Label("= $sum", Yiu.text(30, 38, 500), modifier = Modifier.padding(vertical = 14.dp)) } } }
            if (apps.isNotEmpty()) {
                item("apps") { SectionTitle("Apps") }
                val shown = if (words.isBlank()) apps else apps.take(8)
                items(shown.chunked(4), { it[0].id }) { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                        for (app in row) Box(Modifier.weight(1f)) { ItemView(AppItem(app.id), 'f') { stage.openApp(app.id) } }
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
                if (sum == null) { if (apps.isNotEmpty() && words.isNotBlank()) stage.openApp(apps[0].id) else if (words.isNotBlank()) { close(); device.web(words.trim()) } }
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
