package org.yiuos.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import org.yiuos.shared.*
import kotlin.math.roundToInt

/** What is shown in place of the pages: changing a page, all pages, or the settings. */
@Composable
internal fun Views(page: Int) {
    val stage = LocalStage.current
    val model = stage.model
    val quiet = stage.quiet
    fun settings(view: View?) = view != null && view !is View.Edit && view != View.Pages
    AnimatedContent(
        model.view, Modifier.fillMaxSize(), label = "view",
        transitionSpec = {
            val (from, to) = initialState to targetState
            val forward = to?.before == from || from !is View
            val into = if (to == null) EnterTransition.None else if (settings(to) && (settings(from) || from == View.Pages)) Motion.screenIn(forward) else fadeIn(tween(Motion.SCREEN))
            val out = if (from == null || quiet) ExitTransition.None else if (settings(from) && settings(to)) Motion.screenOut(forward) else fadeOut(tween(Motion.QUICK))
            into togetherWith out using null
        },
    ) { view ->
        // An empty layer would still take every touch.
        if (view != null) Box(Modifier.fillMaxSize().onlyWhile { model.view == view }.then(if (model.over != null) Modifier.clearAndSetSemantics { } else Modifier)) {
            when (view) {
                View.Pages -> PagesView(page)
                is View.Edit -> EditView(view.page)
                View.Settings -> MainSettings()
                View.Look -> LookSettings()
                View.Dock -> DockSettings()
                View.Drawer -> DrawerSettings()
                View.Gestures -> GestureSettings()
                View.Sort -> SortView()
                View.Secret -> SecretView()
            }
        }
    }
}

@Composable
private fun Screen(back: String, title: String, content: @Composable ColumnScope.() -> Unit) {
    val model = LocalStage.current.model
    Column(Modifier.fillMaxSize().background(Yiu.colors.background).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 32.dp)) {
            BackLink(back) { model.leave() }
            Label(title, Yiu.title, modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 14.dp).semantics { heading() })
            content()
        }
    }
}

/** A name with the few things to choose from below it. */
@Composable
private fun <T> Options(title: String, all: List<T>, chosen: T, second: String = "", last: Boolean = false, text: (T) -> String = { (it as? Named)?.label ?: "$it" }, pick: (T) -> Unit) = Column(Modifier.fillMaxWidth().rowLine(last).padding(top = 12.dp, bottom = 14.dp)) {
    Label(title, Yiu.row)
    if (second.isNotEmpty()) Label(second, Yiu.second, Yiu.colors.muted)
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(Modifier.padding(top = 9.dp).semantics { contentDescription = title }, Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { for (one in all) Chip(text(one), one == chosen, Yiu.colors.control) { pick(one) } }
}

@Composable
private fun Amount(title: String, value: Int, range: IntRange, unit: String = "", last: Boolean = false, step: Int = 1, pick: (Int) -> Unit) = Column(Modifier.fillMaxWidth().rowLine(last).padding(top = 10.dp, bottom = 2.dp)) {
    Row { Label(title, Yiu.row, modifier = Modifier.weight(1f)); Label("$value$unit", Yiu.text(17, 22, 500), Yiu.colors.muted, Modifier.clearAndSetSemantics { }) }
    Slider(value, range, title, step = step, said = "$value$unit", onChange = pick)
}

/** A row that leads somewhere. */
@Composable
private fun Lead(title: String, second: String = "", symbol: Symbols? = null, last: Boolean = false, end: String = "", act: () -> Unit) = Row(
    Modifier.fillMaxWidth().rowLine(last).clickable(role = Role.Button, onClick = act).heightIn(min = 64.dp).padding(vertical = 6.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically,
) {
    if (symbol != null) Symbol(symbol)
    Column(Modifier.weight(1f)) { Label(title, Yiu.row); if (second.isNotEmpty()) Label(second, Yiu.second, Yiu.colors.muted) }
    if (end.isNotEmpty()) Label(end, Yiu.button, Yiu.colors.accentInk, Modifier.widthIn(max = 150.dp), 1)
    Symbol(Symbols.Forward, 18.dp, Yiu.colors.muted)
}

@Composable
private fun MainSettings() = Screen("Home", "Home settings") {
    val stage = LocalStage.current
    val model = stage.model
    val now = model.settings
    YiuCard {
        Options("Icons go", listOf(true, false), now.free, if (now.free) "Any place, size and angle" else "Neat rows. Gaps stay where you leave them", text = { if (it) "Anywhere" else "In a grid" }) { new -> model.set { it.copy(free = new) } }
        SwitchRow("Lock the layout", "Nothing moves by accident", now.lock, true) { on -> model.set { it.copy(lock = on) } }
    }
    SectionTitle("Look")
    YiuCard {
        Lead("Icons and grid", "Size, shape, names, columns", Symbols.Theme) { model.view = View.Look }
        Lead("Dock and folders", "${now.dockApps} apps, ${if (now.large) "large" else "small"} folders", Symbols.Dock) { model.view = View.Dock }
        Lead("App drawer", if (now.drawer) now.order.label + if (now.colours) ", colour row" else "" else "Off", Symbols.Drawer) { model.view = View.Drawer }
        Lead("Gestures and motion", "Double tap, swipes, page change", Symbols.Hand, true) { model.view = View.Gestures }
    }
    SectionTitle("Pages")
    YiuCard {
        Options("New message badge", Mark.entries, now.badge) { new -> model.set { it.copy(badge = new) } }
        if (now.badge != Mark.Off && !model.device.showsBadges) Lead("Allow badges", "Android lets Home count your notifications. It keeps only the number") { stage.outside.askForBadges() }
        if (now.drawer) SwitchRow("Every app on Home", "Off: Home shows what you put there. The rest stay in the app drawer", now.everyApp) { on -> model.set { it.copy(everyApp = on) } }
        SwitchRow("Stack widgets", "Drop one on another, then swipe", now.stack) { on -> model.set { it.copy(stack = on) } }
        SwitchRow("Turn sideways", "When the phone turns", now.rotate, true) { on -> model.set { it.copy(rotate = on) } }
    }
    SectionTitle("Your copy")
    YiuCard {
        Lead("Save this Home to a file", "Places, sizes, folders and settings") { stage.outside.saveFile("YiuOS Home.json", model.export()) }
        Lead("Bring a Home back", "From a file you saved") { stage.outside.openFile { text -> stage.outside.say(if (model.bring(text, stage.outside::knows)) "Your Home is back." else "This file is not a saved Home.") } }
        Lead("Start again", "You can undo this for a day", last = !model.undoable) { model.over = Over.StartAgain }
        if (model.undoable) Lead("Undo", "Back to the Home from before", last = true) { model.undoAll(stage.outside::knows) }
    }
    SectionTitle("Phone")
    YiuCard {
        if (!model.device.isHome) Lead("Make this your home screen", symbol = Symbols.Home) { stage.outside.askToBeHome() }
        Lead("Phone settings", symbol = Symbols.Settings, last = true) { model.device.openSetting(android.provider.Settings.ACTION_SETTINGS) }
    }
}

/** A piece of Home that shows the choices below it. */
@Composable
private fun Preview(height: Int, content: @Composable BoxScope.() -> Unit) = Box(Modifier.padding(bottom = 14.dp).fillMaxWidth().height(height.dp).clip(CardShape).clearAndSetSemantics { }) {
    Image(painterResource(R.drawable.wallpaper_dunes), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    // Its icons only show how it looks.
    Untouched(Modifier.matchParentSize(), content)
}

@Composable
private fun LookSettings() = Screen("Home settings", "Icons and grid") {
    val model = LocalStage.current.model
    val now = model.settings
    val room = model.room ?: Room(360, 560, now.columns, now.rows, now.icon)
    Preview(200) {
        val apps = remember(model.apps, now.columns) { (model.layout?.pages.orEmpty().flatMap { it.items }.filterIsInstance<AppItem>().map { it.id } + model.apps.keys).distinct().take(now.columns * 2) }
        Column(Modifier.fillMaxSize().padding(horizontal = 6.dp), Arrangement.SpaceEvenly) {
            for (row in apps.chunked(now.columns)) Row { for (app in row) Box(Modifier.weight(1f)) { ItemView(AppItem(app), 'i', now.names, minOf(now.icon, 310 / now.columns - 6).dp) } }
        }
    }
    YiuCard {
        Amount("Icon size", now.icon, 40..72) { new -> model.set { it.copy(icon = new) } }
        Options("Shape", Shape.entries, now.shape) { new -> model.set { it.copy(shape = new) } }
        Options("Columns", listOf(4, 5, 6), now.columns, if (now.free) "For new apps and for “Tidy up”. Your icons stay where they are" else "") { new -> model.set { it.copy(columns = new) } }
        // Only as many rows as this screen can show.
        Options("Rows", (4..8).filter { it in room.rowChoices }.ifEmpty { listOf(room.rows) }, room.rows, last = true) { new -> model.set { it.copy(rows = new) } }
    }
    SectionTitle("Names")
    YiuCard {
        SwitchRow("Show names", "", now.names, !now.names) { on -> model.set { it.copy(names = on) } }
        if (now.names) {
            Amount("Letter size", now.letters, 11..17) { new -> model.set { it.copy(letters = new) } }
            Options("Colour", Ink.entries, now.ink, "Automatic picks what is easy to read") { new -> model.set { it.copy(ink = new) } }
            SwitchRow("Names under widgets", "", now.widgetNames, true) { on -> model.set { it.copy(widgetNames = on) } }
        }
    }
}

@Composable
private fun DockSettings() = Screen("Home settings", "Dock and folders") {
    val model = LocalStage.current.model
    val now = model.settings
    Preview(226) {
        val apps = remember(model.apps, model.layout) { (model.layout?.dock.orEmpty().flatMap { if (it is Folder) it.apps else listOf(it.id) } + model.apps.keys).distinct() }
        Box(Modifier.padding(start = 24.dp, top = 18.dp)) { FolderIcon(Folder(0, "", apps.take(9), now.large), if (now.large) 118.dp else 60.dp) }
        if (now.dock) Row(
            Modifier.align(Alignment.BottomCenter).padding(10.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(when (now.dockGround) { Ground.None -> Color.Transparent; Ground.Glass -> Color(0x52FFFFFF); Ground.Solid -> Color.White }).padding(vertical = 9.dp),
            Arrangement.SpaceEvenly,
        ) { for (app in apps.take(now.dockApps)) AppIcon(app, 44.dp) }
    }
    YiuCard {
        SwitchRow("Show the dock", "", now.dock) { on -> model.set { it.copy(dock = on) } }
        if (now.dock) {
            Options("Apps in the dock", listOf(4, 5, 6), now.dockApps) { new -> model.set { it.copy(dockApps = new) } }
            Options("Dock background", Ground.entries, now.dockGround) { new -> model.set { it.copy(dockGround = new) } }
        }
        SwitchRow("Search button", "Above the dock", now.search, true) { on -> model.set { it.copy(search = on) } }
    }
    SectionTitle("Folders")
    YiuCard {
        Options("New folders are", listOf(false, true), now.large, "In a large folder, one tap opens an app. It stays small where there is no room", text = { if (it) "Large" else "Small" }) { new -> model.set { it.copy(large = new) } }
        Column(Modifier.fillMaxWidth().rowLine(false).padding(top = 12.dp, bottom = 14.dp)) {
            Label("Folder colour", Yiu.row)
            Colours(now.folderColor) { new -> model.set { it.copy(folderColor = new) } }
        }
        Options("A folder opens as", listOf(false, true), now.folderFull, text = { if (it) "Full screen" else "A window" }) { new -> model.set { it.copy(folderFull = new) } }
        Options("Icons across, inside", listOf(3, 4, 5), now.inside, last = true) { new -> model.set { it.copy(inside = new) } }
    }
}

@Composable
private fun Colours(chosen: Int, pick: (Int) -> Unit) = Row(Modifier.fillMaxWidth().padding(top = 9.dp), Arrangement.SpaceBetween) {
    folderColors.forEachIndexed { i, (name, color) ->
        val on = i == chosen
        Box(Modifier.size(46.dp).clip(CircleShape).background(if (i == 0) Color(0xFFC9C6D2) else color).border(if (on) 4.dp else 1.dp, if (on) Yiu.colors.accentInk else Yiu.colors.muted, CircleShape).selectable(on, role = Role.RadioButton) { pick(i) }.semantics { contentDescription = name })
    }
}

@Composable
private fun DrawerSettings() = Screen("Home settings", "App drawer") {
    val stage = LocalStage.current
    val model = stage.model
    val now = model.settings
    YiuCard {
        SwitchRow("Use the app drawer", "Off: every app is on Home", now.drawer, !now.drawer) { on -> model.set { it.copy(drawer = on) } }
        if (now.drawer) {
            Options("Order", Order.entries, now.order) { new -> model.set { it.copy(order = new) } }
            if (now.order == Order.Own) Lead("Change my order", "Drag the apps up and down") { model.view = View.Sort }
            Options("Scroll", listOf(false, true), now.sideways, text = { if (it) "Sideways" else "Up and down" }) { new -> model.set { it.copy(sideways = new) } }
            Options("Columns", listOf(4, 5, 6), now.drawerColumns, last = true) { new -> model.set { it.copy(drawerColumns = new) } }
        }
    }
    if (now.drawer) {
        SectionTitle("Shown")
        YiuCard {
            SwitchRow("Colour row", "Find an app by its colour", now.colours) { on -> model.set { it.copy(colours = on) } }
            SwitchRow("Apps you use most", "At the top, counted on this phone only", now.most) { on -> model.set { it.copy(most = on) } }
            SwitchRow("Names", "", now.drawerNames) { on -> model.set { it.copy(drawerNames = on) } }
            Options("Background", listOf(false, true), now.seeThrough, last = true, text = { if (it) "See-through" else "Solid" }) { new -> model.set { it.copy(seeThrough = new) } }
        }
    }
    SectionTitle("Hidden")
    YiuCard {
        val count = now.secret.count { it in model.apps }
        Lead("Hidden apps", (if (count == 0) "None" else if (count == 1) "1 app" else "$count apps") + ". Opens with your screen lock", Symbols.Lock, true) { stage.outside.unlock { model.view = View.Secret } }
    }
}

/** Hidden apps. They can be opened from here, and nowhere else on Home. */
@Composable
private fun SecretView() = Screen("App drawer", "Hidden apps") {
    val stage = LocalStage.current
    val model = stage.model
    val hidden = model.settings.secret
    Label("These apps are not on Home, in the app drawer or in search. They still show in the phone's settings.", Yiu.second, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 12.dp))
    val all = remember(model.apps) { model.apps.values.sortedWith(compareBy({ it.id !in hidden }, { Search.plain(it.name) })) }
    YiuCard {
        all.forEachIndexed { i, app ->
            val on = app.id in hidden
            Row(Modifier.fillMaxWidth().rowLine(i == all.lastIndex).padding(vertical = 7.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                AppIcon(app.id, 44.dp)
                Label(app.name, Yiu.row, modifier = Modifier.weight(1f), lines = 1)
                if (on) PillButton("Open", app.name) { stage.openApp(app.id) }
                PillButton(if (on) "Show" else "Hide", app.name) { model.set { it.copy(secret = if (on) it.secret - app.id else it.secret + app.id) } }
            }
        }
    }
}

/** The person's own order of the app drawer. */
@Composable
private fun SortView() {
    val stage = LocalStage.current
    val model = stage.model
    val list = remember { mutableStateListOf<Entry>().apply { addAll(Drawers.sorted(model.apps.values, model.settings.copy(order = Order.Own), emptyMap())) } }
    val scroll = rememberLazyListState()
    var held by remember { mutableStateOf<String?>(null) }
    var way by remember { mutableFloatStateOf(0f) }
    fun keep() = model.set { it.copy(own = list.map { app -> app.id }) }
    fun move(id: String, by: Int): Boolean {
        val from = list.indexOfFirst { it.id == id }
        val to = (from + by).coerceIn(list.indices)
        if (from != to) list.add(to, list.removeAt(from))
        return from != to
    }
    Column(Modifier.fillMaxSize().background(Yiu.colors.background).safeDrawingPadding().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxWidth()) {
            BackLink("App drawer") { model.leave() }
            Label("My order", Yiu.title, modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 14.dp).semantics { heading() })
        }
        LazyColumn(Modifier.widthIn(max = 600.dp).fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(Yiu.colors.surface), scroll) {
            itemsIndexed(list, { _, app -> app.id }) { _, app ->
                val on = held == app.id
                Row(
                    Modifier.then(if (on) Modifier.zIndex(1f).graphicsLayer { translationY = way } else Modifier.animateItem()).background(if (on) Yiu.colors.control else Yiu.colors.surface).fillMaxWidth().height(62.dp).padding(start = 16.dp),
                    Arrangement.spacedBy(13.dp), Alignment.CenterVertically,
                ) {
                    AppIcon(app.id, 44.dp)
                    Label(app.name, Yiu.row, modifier = Modifier.weight(1f), lines = 1)
                    Box(
                        Modifier.size(56.dp).pointerInput(app.id) {
                            val row = 62.dp.toPx()
                            detectVerticalDragGestures({ held = app.id; way = 0f }, { held = null; keep() }, { held = null; keep() }) { change, by ->
                                change.consume()
                                way += by
                                val rows = (way / row).roundToInt()
                                if (rows != 0 && move(app.id, rows)) way -= rows * row
                            }
                        }.semantics {
                            contentDescription = "Move ${app.name}"
                            customActions = listOf(CustomAccessibilityAction("Up") { move(app.id, -1).also { keep() } }, CustomAccessibilityAction("Down") { move(app.id, 1).also { keep() } })
                        },
                        Alignment.Center,
                    ) { Symbol(Symbols.Grip, 22.dp, Yiu.colors.muted) }
                }
            }
        }
    }
}

@Composable
private fun GestureSettings() = Screen("Home settings", "Gestures and motion") {
    val model = LocalStage.current.model
    val now = model.settings
    YiuCard {
        for (gesture in Gesture.entries) Lead(gesture.label, end = now.gesture(gesture).let { name -> if (name.startsWith(Act.APP)) model.name(name.removePrefix(Act.APP)).ifEmpty { "Nothing" } else Act.of(name)?.label ?: "Nothing" }) { model.over = Over.Pick(gesture) }
        Options("Swipe up on an icon", OnIcon.entries, now.onIcon, last = true) { new -> model.set { it.copy(onIcon = new) } }
    }
    SectionTitle("Motion")
    YiuCard {
        Options("Page change", Turn.entries, now.page) { new -> model.set { it.copy(page = new) } }
        Options("Opening an app", Opening.entries, now.open) { new -> model.set { it.copy(open = new) } }
        Amount("Speed", now.speed, 50..150, "%", step = 10) { new -> model.set { it.copy(speed = new) } }
        SwitchRow("Go round", "After the last page comes the first", now.round, true) { on -> model.set { it.copy(round = on) } }
    }
    Label("If animations are off in the phone settings, they are off here too.", Yiu.second, Yiu.colors.muted, Modifier.padding(start = 6.dp, end = 6.dp, top = 12.dp))
}

// Small sheets

@Composable
internal fun BoxScope.ColourSheet(folder: String) = Sheet("Folder colour") {
    val model = LocalStage.current.model
    val color = model.layout?.folder(folder)?.color ?: -1
    Spacer(Modifier.height(8.dp))
    Colours(if (color >= 0) color else model.settings.folderColor) { new -> model.change { l -> l.editFolder(folder) { it.copy(color = new) } } }
    Spacer(Modifier.height(12.dp))
}

@Composable
internal fun BoxScope.AppsSheet(title: String, there: (String) -> Boolean, pick: (String) -> Unit) = Sheet(title) {
    val model = LocalStage.current.model
    val all = remember(model.apps) { Search.apps(model.apps.values.filter { it.id !in model.settings.secret }, "") }
    LazyColumn(Modifier.heightIn(max = 460.dp).padding(top = 8.dp)) {
        items(all, { it.id }) { app ->
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { pick(app.id) }.padding(vertical = 7.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                AppIcon(app.id, 46.dp)
                Label(app.name, Yiu.row, modifier = Modifier.weight(1f), lines = 1)
                if (there(app.id)) Label("On Home", Yiu.second, Yiu.colors.muted)
            }
        }
    }
}

@Composable
internal fun BoxScope.StickerSheet(page: Int) = Sheet("Add a sticker") {
    val model = LocalStage.current.model
    Column(Modifier.padding(top = 12.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        for (row in stickerNames.chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // White ones need something darker behind them.
            for (name in row) Box(Modifier.weight(1f).height(104.dp).tapped(CardShape, Color(0xFF6D7390)) { model.over = null; model.step { it.addSticker(name, page) }; model.picked = listOfNotNull(model.layout?.newest) }, Alignment.Center) { StickerView(name, 68.dp) }
        }
    }
}

@Composable
internal fun BoxScope.WordsSheet(page: Int) = Sheet("Add words") {
    val model = LocalStage.current.model
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun add() { if (text.isBlank()) return; model.over = null; model.step { it.addWords(text.trim(), page) }; model.picked = listOfNotNull(model.layout?.newest) }
    BasicTextField(
        text, { text = it.take(40) }, Modifier.padding(top = 12.dp).fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Words" }, textStyle = Yiu.text(17, 22, 500).copy(color = Yiu.colors.ink),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { add() }, singleLine = true, cursorBrush = SolidColor(Yiu.colors.accentInk),
        decorationBox = { field -> Box(Modifier.clip(CardShape).background(Yiu.colors.control).padding(horizontal = 18.dp, vertical = 15.dp)) { if (text.isEmpty()) Label("For example, Good morning", Yiu.text(17, 22, 500), Yiu.colors.muted); field() } },
    )
    WideButton("Add", Modifier.padding(top = 14.dp)) { add() }
}

@Composable
internal fun BoxScope.AskSheet(title: String, words: String, yes: String, act: () -> Unit) = Sheet(title) {
    val model = LocalStage.current.model
    Label(words, Yiu.body, Yiu.colors.muted, Modifier.padding(top = 6.dp))
    Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp)) {
        WideButton("Cancel", Modifier.weight(1f), main = false) { model.over = null }
        WideButton(yes, Modifier.weight(1.4f), onClick = act)
    }
}

@Composable
internal fun BoxScope.LockSheet() = Sheet("Lock with a gesture?") {
    val stage = LocalStage.current
    val model = stage.model
    Label("Android asks you to switch on “YiuOS Home: lock the screen” under Accessibility. Home uses it only to lock. It cannot see what is on your screen.", Yiu.body, Yiu.colors.muted, Modifier.padding(top = 6.dp))
    Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp)) {
        WideButton("No, thanks", Modifier.weight(1f), main = false) {
            model.over = null
            // The gesture does nothing from now on, so that this question does not come again.
            model.set { now -> now.copy(gestures = now.gestures + Gesture.entries.filter { now.gesture(it) == Act.Lock.name }.associateWith { Act.Nothing.name }) }
        }
        WideButton("Open settings", Modifier.weight(1.4f)) { model.over = null; stage.outside.askToLock() }
    }
}

@Composable
internal fun BoxScope.PickSheet(gesture: Gesture) {
    val model = LocalStage.current.model
    var apps by remember { mutableStateOf(false) }
    val now = model.settings.gesture(gesture)
    fun pick(name: String) { model.over = null; model.set { it.copy(gestures = it.gestures + (gesture to name)) } }
    if (apps) AppsSheet("Open an app", { false }) { pick(Act.APP + it) }
    else Sheet(gesture.label) {
        Column(Modifier.padding(top = 8.dp).verticalScroll(rememberScrollState())) {
            @Composable fun one(text: String, on: Boolean, last: Boolean = false, act: () -> Unit) = Row(Modifier.fillMaxWidth().rowLine(last).selectable(on, role = Role.RadioButton, onClick = act).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(text, Yiu.row, if (on) Yiu.colors.accentInk else Yiu.colors.ink, Modifier.weight(1f), 1)
                if (on) Symbol(Symbols.Check, 24.dp, Yiu.colors.accentInk)
            }
            for (act in Act.entries) one(act.label, now == act.name) { pick(act.name) }
            val app = now.startsWith(Act.APP)
            one("Open an app" + if (app) ": ${model.name(now.removePrefix(Act.APP))}" else "", app, true) { apps = true }
        }
    }
}

/** The widget of an app, after a swipe up on its icon. */
@Composable
internal fun BoxScope.PeekView(app: String) {
    val stage = LocalStage.current
    val model = stage.model
    val name = model.apps[app]?.packageName
    val widget = model.settings.peeks[app]
    LaunchedEffect(app) {
        if (widget != null) return@LaunchedEffect
        val offer = stage.outside.offers().find { it.packageName == name }
        // Without a widget, the menu of the icon is the next best thing.
        if (offer == null) { model.over = null; stage.outside.say("${model.name(app)} has no widget.") }
        else stage.outside.add(offer) { new -> model.set { it.copy(peeks = it.peeks + (app to new)) } }
    }
    if (widget != null) Column(Modifier.untouchable().align(Alignment.Center).safeDrawingPadding().padding(16.dp).widthIn(max = 420.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Label(model.name(app), Yiu.heading, Color.White)
        Box(Modifier.fillMaxWidth(if (widget.wide) 1f else .6f).height((widget.rows * 82 - Room.GAP).dp)) { WidgetView(widget) }
    }
}
