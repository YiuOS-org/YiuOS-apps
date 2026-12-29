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
import org.yiuos.shared.*

@Composable internal fun TabsScreen() { val stage = LocalStage.current; val model = stage.model; val hidden = stage.outside.hidden; var typed by rememberSaveable { mutableStateOf<String?>(null) }; var some by rememberSaveable { mutableStateOf<List<Int>?>(null) }; val all = model.some; val find = typed?.trim().orEmpty()
    val groups = if (find.isEmpty()) model.groups else emptyList(); val shown = if (find.isEmpty()) model.loose else all.filter { p -> (p.name + " " + p.link).contains(find, true) }; val tired = model.asleep.size; val chosen = some?.let { ids -> all.filter { it.id in ids } }
    LaunchedEffect(Unit) { delay(Motion.SCREEN.toLong()); for (p in all) if (p.trouble == null && p.part == 100) p.frame?.picture { if (it != null) p.picture = it } }; androidx.activity.compose.BackHandler(some != null) { some = null }
    Box(Modifier.fillMaxSize()) { Cards(bottom = 190.dp) {
            item(span = { GridItemSpan(maxLineSpan) }) { Column { ScreenTitle(if (chosen == null) "Open pages" else if (chosen.isEmpty()) "Choose pages" else "${chosen.size} chosen") { if (chosen == null) RoundButton(Symbols.Search, "Search open pages") { typed = if (typed == null) "" else null } else RoundButton(Symbols.Check, "Choose all") { some = if (chosen.size == shown.size) emptyList() else shown.map { it.id } } }; if (typed != null) { SearchField(typed!!, "Search open pages", { typed = it }); Spacer(Modifier.height(10.dp)) }; if (chosen == null) Three(listOf("Pages", "Private"), if (hidden) "Private" else "Pages") { if ((it == "Private") != hidden) stage.outside.other("tabs") } } }
            if (shown.isEmpty() && groups.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Nothing(if (find.isNotEmpty()) "Nothing found" else if (hidden) "No private page is open." else if (tired > 0) "All your pages are asleep" else "No page is open") }
            if (chosen == null) items(groups, { it.id }) { g -> GroupCard(g, Modifier.animateItem()) }
            items(shown, { it.id }) { p -> PageCard(p, Modifier.animateItem(), chosen?.contains(p), { some = (some ?: emptyList()) + p.id }) { some = some.orEmpty().let { if (p.id in it) it - p.id else it + p.id } } }
            if (chosen == null && find.isEmpty() && !hidden && (tired > 0 || model.closed.isNotEmpty())) item(span = { GridItemSpan(maxLineSpan) }) { YiuCard { val shut = model.closed.isNotEmpty(); if (tired > 0) LinkRow("Asleep", "Not opened for ${model.options.sleep} days", if (tired == 1) "1 page" else "$tired pages", Symbols.Moon, !shut) { stage.go("asleep") }; if (shut) LinkRow("Closed lately", "Bring back what you closed", symbol = Symbols.Undo, last = true) { stage.go("closed") } } }
        }
        Below(110.dp) { Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp)) { if (chosen != null) { if (chosen.isEmpty()) WideButton("Done", Modifier.weight(1f), false) { some = null } else { WideButton("Close", Modifier.weight(1f), false) { some = null; model.shut(chosen) }; WideButton("Group", Modifier.weight(1f)) { stage.sheet(Asked.ToGroup(chosen) { some = null }) }; if (!hidden) WideButton("Collect", Modifier.weight(1f), false) { stage.sheet(Asked.ToShelf(chosen.map(model::markOf)) { some = null }) } } }
            else { if (all.isNotEmpty()) { if (hidden) WideButton("Close all", Modifier.weight(1f), false) { model.shut(all); stage.outside.leavePrivate() } else WideButton("Choose", Modifier.weight(1f), false) { some = emptyList() } }; WideButton("New page", Modifier.weight(1.3f)) { if (!model.page.empty) model.fresh(); stage.page() } } } }
    } }
@Composable private fun Cards(bottom: Dp, content: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit) = LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottom), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
@Composable private fun Face(p: Page, modifier: Modifier, letter: Dp) { val picture = p.picture; Box(modifier.background(Yiu.colors.control), Alignment.Center) { if (picture != null) Image(picture, null, Modifier.fillMaxSize(), Alignment.TopCenter, ContentScale.Crop) else Tile(Mark(p.name, p.link).letter, colorOf(p.link), letter) } }
/** [on] is set while pages are being chosen. */
@OptIn(ExperimentalFoundationApi::class)
@Composable private fun PageCard(p: Page, modifier: Modifier, on: Boolean?, hold: () -> Unit, pick: () -> Unit) { val stage = LocalStage.current; val model = stage.model; val ring = on ?: (p.id == model.here); val shape = RoundedCornerShape(24.dp)
    Column(modifier.fillMaxWidth().height(180.dp).clip(shape).background(Yiu.colors.surface).combinedClickable(role = Role.Button, onLongClickLabel = "Choose", onLongClick = hold) { if (on != null) pick() else { model.see(p); stage.page() } }.semantics { selected = ring }.then(if (ring) Modifier.border(3.dp, Yiu.colors.accent, shape) else Modifier)) {
        Row(Modifier.fillMaxWidth().padding(start = 15.dp, top = 5.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) { Label(p.shown, Yiu.text(14, 18, 600).capped(1.1f), modifier = Modifier.weight(1f).height(38.dp).wrapContentHeight(), lines = 2); if (on == null) Plain(Symbols.Close, "Close ${p.shown}", size = 46.dp, big = 20.dp) { model.shut(listOf(p)) } else Box(Modifier.size(46.dp), Alignment.Center) { if (on) Box(Modifier.size(26.dp).clip(CircleShape).background(Yiu.colors.accent), Alignment.Center) { Symbol(Symbols.Check, 18.dp, Color.White) } else Box(Modifier.size(26.dp).border(2.dp, Yiu.colors.muted, CircleShape)) } }
        Face(p, Modifier.fillMaxWidth().weight(1f).padding(top = 5.dp), 56.dp) } }
@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun GroupCard(g: Group, modifier: Modifier = Modifier) { val stage = LocalStage.current; val model = stage.model; val all = model.inside(g); val on = all.any { it.id == model.here }; val shape = RoundedCornerShape(24.dp); val told = if (all.size == 1) "1 page" else "${all.size} pages"
    Column(modifier.fillMaxWidth().height(180.dp).clip(shape).background(Yiu.colors.surface).combinedClickable(role = Role.Button, onLongClickLabel = "More", onLongClick = { stage.sheet(Asked.OfGroup(g)) }) { stage.go("group ${g.id}") }.semantics(mergeDescendants = true) { contentDescription = "Group ${g.name}, $told"; selected = on }.then(if (on) Modifier.border(3.dp, Yiu.colors.accent, shape) else Modifier).padding(10.dp)) {
        Row(Modifier.fillMaxWidth().height(34.dp).padding(start = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.size(12.dp).clip(CircleShape).background(Color(g.color))); Label(g.name, Yiu.text(14, 18, 600).capped(1.1f), modifier = Modifier.weight(1f), lines = 1) }
        Column(Modifier.weight(1f).padding(top = 4.dp), Arrangement.spacedBy(6.dp)) { for (r in 0..1) Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(6.dp)) { for (c in 0..1) { val i = r * 2 + c; val cell = Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp)); val p = all.getOrNull(i); if (i == 3 && all.size > 4) Box(cell.background(Yiu.colors.control), Alignment.Center) { Label("+${all.size - 3}", digits(16, 20, 700).capped(1.1f)) } else if (p != null) Face(p, cell, 30.dp) else Box(cell.background(Yiu.colors.control)) } } } } }

@Composable internal fun GroupScreen(id: String) { val stage = LocalStage.current; val model = stage.model; val g = model.groups.find { it.id == id }; if (g == null) { LaunchedEffect(Unit) { stage.back() }; return }
    Box(Modifier.fillMaxSize()) { Cards(bottom = 190.dp) { item(span = { GridItemSpan(maxLineSpan) }) { Column { BackLink("Open pages", stage.back); ScreenTitle(g.name) { RoundButton(Symbols.Edit, "Change the group") { stage.sheet(Asked.OfGroup(g)) } } } }; items(model.inside(g), { it.id }) { p -> PageCard(p, Modifier.animateItem(), null, { stage.sheet(Asked.ToGroup(listOf(p)) {}) }) {} } }
        Below(110.dp) { WideButton("New page in this group", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) { model.fresh(group = g.id); stage.page() } } } }
@Composable internal fun AsleepScreen() { val stage = LocalStage.current; val model = stage.model; val all = model.asleep.sortedByDescending { it.at }
    Box(Modifier.fillMaxSize()) { ScrollPage("Open pages", stage.back, "Asleep", bottom = 190.dp) { if (all.isEmpty()) Nothing("No page is asleep") else { Small("They use no memory. A tap wakes a page where it was.", Modifier.padding(bottom = 10.dp)); YiuCard { all.forEachIndexed { i, p -> WebRow(p.shown, "${Address.shown(p.link)}, ${Say.small(Say.day(p.at, model.now(), model.zone))}", i == all.lastIndex, { Tile(Mark(p.name, p.link).letter, colorOf(p.link), 46.dp) }, tail = { Plain(Symbols.Close, "Close ${p.shown}", big = 20.dp) { model.shut(listOf(p)) } }) { model.see(p); stage.page() } } } } }
        if (all.isNotEmpty()) Below(110.dp) { Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp)) { WideButton("Collect", Modifier.weight(1f), false) { stage.sheet(Asked.ToShelf(all.map(model::markOf)) {}) }; WideButton("Close all", Modifier.weight(1f)) { model.shut(all) } } } } }
@Composable internal fun ClosedScreen() { val stage = LocalStage.current; val model = stage.model; val all = model.closed; ScrollPage("Open pages", stage.back, "Closed lately", bottom = 40.dp) { if (all.isEmpty()) Nothing("Nothing was closed") else YiuCard { all.forEachIndexed { i, m -> WebRow(m.name, m.site, i == all.lastIndex, { Tile(m.letter, colorOf(m.link), 46.dp) }, "${Say.day(m.at, model.now(), model.zone).takeIf { it != "Today" } ?: Say.time(m.at, model.zone, stage.outside.h24)}") { model.again(m); stage.page() } } } } }

// Collections
@Composable internal fun FolderTile(color: Long, size: Dp) = Box(Modifier.size(size).clip(RoundedCornerShape(size * .3f)).background(Color(color)), Alignment.Center) { Symbol(Symbols.Folder, size * .48f, Color.White) }
@Composable internal fun ShelfRow(s: Shelf, last: Boolean) { val stage = LocalStage.current; WebRow(s.name, s.told, last, { FolderTile(s.color, 46.dp) }, more = { stage.sheet(Asked.OfShelf(s)) }) { stage.go("shelf ${s.id}") } }
@Composable internal fun ShelfScreen(id: String) { val stage = LocalStage.current; val model = stage.model; val s = model.shelves.find { it.id == id }; if (s == null) { LaunchedEffect(Unit) { stage.back() }; return }; val page = model.page
    Box(Modifier.fillMaxSize()) { ScrollPage("Back", stage.back, s.name, bottom = 190.dp) { if (s.marks.isEmpty()) Nothing("Nothing in here yet. Open a page, then tap the menu and Save.") else YiuCard { s.marks.forEachIndexed { i, m -> WebRow(m.name.ifEmpty { m.site }, m.site, i == s.marks.lastIndex, { Tile(m.letter, colorOf(m.link), 46.dp) }, tail = { Plain(Symbols.Close, "Take out ${m.name.ifEmpty { m.site }}", big = 20.dp) { model.take(s, m) } }) { if (!model.page.empty) model.fresh(); model.load(m.link); stage.page() } } }
            Spacer(Modifier.height(12.dp)); YiuCard { val put = !page.empty && s.marks.none { it.link == model.link(page.link) }; if (put) LinkRow("Put this page in", page.shown, symbol = Symbols.Plus) { model.put(s, listOf(model.markOf(page))) }; LinkRow("Rename or delete", symbol = Symbols.Edit, last = true) { stage.sheet(Asked.OfShelf(s)) } } }
        if (s.marks.size > 1) Below(110.dp) { WideButton("Open all as a group", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) { model.openAll(s); stage.page() } } } }

// Cards from the bottom
@Composable private fun NameIt(title: String, start: String, button: String, type: Boolean = false, done: (String) -> Unit) { val focus = remember { androidx.compose.ui.focus.FocusRequester() }; if (type) LaunchedEffect(Unit) { delay(Motion.SCREEN.toLong()); try { focus.requestFocus() } catch (_: IllegalStateException) { } }; var name by rememberSaveable { mutableStateOf(start) }; SheetTitle(title); Field("Name", name, "Name", modifier = Modifier.focusRequester(focus)) { name = it.take(60) }; Spacer(Modifier.height(14.dp)); WideButton(button, Modifier.fillMaxWidth()) { if (start.isEmpty() || name.isNotBlank()) done(name) } }
@Composable internal fun ToGroupSheet(a: Asked.ToGroup) { val stage = LocalStage.current; val model = stage.model; fun end() { stage.sheet(null); a.end() }; val inside = a.pages.any { it.group.isNotEmpty() }; val others = model.groups.filter { g -> a.pages.any { it.group != g.id } }
    if (others.isNotEmpty() || inside) { SheetTitle(if (a.pages.size == 1) a.pages[0].shown else "Put ${a.pages.size} pages"); others.forEachIndexed { i, g -> Row(Modifier.fillMaxWidth().rowLine(i == others.lastIndex && !inside).clickable(role = Role.Button) { model.join(a.pages, g.id); end() }.heightIn(min = 54.dp), Arrangement.spacedBy(15.dp), Alignment.CenterVertically) { Box(Modifier.size(24.dp), Alignment.Center) { Box(Modifier.size(16.dp).clip(CircleShape).background(Color(g.color))) }; Label(g.name, Yiu.row, lines = 1) } }; if (inside) MenuRow(Symbols.Out, "Take out of the group", true) { model.join(a.pages, ""); end() }; Spacer(Modifier.height(14.dp)) }
    NameIt("A new group", "", "Make the group", others.isEmpty() && !inside) { model.group(a.pages, it); end() } }
@Composable internal fun ToShelfSheet(a: Asked.ToShelf) { val stage = LocalStage.current; val model = stage.model; fun end(name: String) { stage.sheet(null); a.end(); if (a.marks.isNotEmpty()) model.say("It is in $name") }; if (model.shelves.isNotEmpty() && a.marks.isNotEmpty()) { SheetTitle("Put it in"); model.shelves.forEachIndexed { i, s -> WebRow(s.name, s.told, i == model.shelves.lastIndex, { FolderTile(s.color, 40.dp) }) { model.put(s, a.marks); end(s.name) } }; Spacer(Modifier.height(14.dp)) }; NameIt("A new collection", "", "Make the collection", model.shelves.isEmpty() || a.marks.isEmpty()) { end(model.shelf(it, a.marks).name) } }
@Composable internal fun OfGroupSheet(g: Group) { val stage = LocalStage.current; val model = stage.model; fun shut() { stage.sheet(null) }; NameIt(g.name, g.name, "Rename") { model.rename(g, it); shut() }; Spacer(Modifier.height(8.dp)); if (!stage.outside.hidden) MenuRow(Symbols.Folder, "Keep as a collection") { val s = model.shelf(g.name, model.inside(g).map(model::markOf)); shut(); model.say("${s.name} is a collection now") }; MenuRow(Symbols.Out, "Take the group apart", second = "The pages stay open") { model.join(model.inside(g), ""); shut() }; MenuRow(Symbols.Close, "Close all its pages", true) { shut(); model.shut(model.inside(g)) } }
@Composable internal fun OfShelfSheet(s: Shelf) { val stage = LocalStage.current; val model = stage.model; NameIt(s.name, s.name, "Rename") { model.name(s, it); stage.sheet(null) }; Spacer(Modifier.height(8.dp)); MenuRow(Symbols.Delete, "Delete the collection", true, Yiu.colors.danger) { stage.sheet(null); model.drop(s) } }
