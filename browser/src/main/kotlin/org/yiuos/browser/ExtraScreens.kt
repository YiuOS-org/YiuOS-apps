package org.yiuos.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.yiuos.shared.*

private fun shade(name: String) = tiles[(name.hashCode().let { it xor (it ushr 11) } and Int.MAX_VALUE) % tiles.size]
@Composable internal fun Face(name: String, picture: ImageBitmap?, size: Dp) = if (picture != null) Box(Modifier.size(size).clip(RoundedCornerShape(size * .3f)).background(Color(0xFFF1F1F5)), Alignment.Center) { Image(picture, null, Modifier.size(size * .7f)) } else Tile(letter(name), shade(name), size)
@Composable private fun Title(name: String, second: String, picture: ImageBitmap?, size: Dp, of: String = name) = Row(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Face(of, picture, size); Column(Modifier.weight(1f)) { Label(name, Yiu.text(24, 30, 600), modifier = Modifier.semantics { heading() }, lines = 2); if (second.isNotEmpty()) Label(second, Yiu.text(15, 20), Yiu.colors.muted, lines = 2) } }

/** The puzzle in the bar, and beside it the buttons a person put there. */
@Composable internal fun ExtrasButton(page: Page) { val stage = LocalStage.current; val extras = stage.outside.extras; val n = extras.badge(page.id)
    Box(Modifier.size(54.dp), Alignment.Center) { Box(Modifier.fillMaxSize().tapped(CircleShape, Color.Transparent) { stage.go("extensions") }.semantics { contentDescription = if (page.other) "Extensions work only in the first engine" else "Extensions" + if (n.isEmpty()) "" else ", $n" }, Alignment.Center) { Symbol(Symbols.Puzzle, 24.dp, if (page.other) Yiu.colors.muted.copy(alpha = .5f) else Yiu.colors.ink) }; if (n.isNotEmpty() && !page.other) Label(n.take(4), digits(10, 13, 700).capped(1f), Color.White, Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 2.dp).clip(CircleShape).background(Yiu.colors.accent).padding(horizontal = 5.dp, vertical = 1.dp), 1) }
    if (!page.empty && !page.other) for (e in extras.bar) if (!stage.outside.hidden || e.hidden) Box(Modifier.size(48.dp).tapped(CircleShape, Color.Transparent) { extras.click(e.id) }.semantics { contentDescription = e.name }, Alignment.Center) { Face(e.name, e.picture, 32.dp) } }
@Composable internal fun MenuExtras(go: () -> Unit) { val extras = LocalStage.current.outside.extras; Row(Modifier.padding(bottom = 6.dp).fillMaxWidth().heightIn(min = 68.dp).tapped(RoundedCornerShape(24.dp), Yiu.colors.control, onClick = go).padding(start = 18.dp, end = 14.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Label("Extensions", Yiu.row); Label(extras.short, Yiu.second, Yiu.colors.muted) }; for (e in extras.mine.filter { it.on }.take(3)) Face(e.name, e.picture, 34.dp); Symbol(Symbols.Forward, 18.dp, Yiu.colors.muted) } }

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun ExtrasScreen() { val stage = LocalStage.current; val model = stage.model; val extras = stage.outside.extras; val page = model.page; LaunchedEffect(Unit) { if (model.now() - extras.at > 600_000) extras.renewAll() }
    Box(Modifier.fillMaxSize()) { ScrollPage(if (page.empty) "First page" else "Page", stage.back, "Extensions", { RoundButton(Symbols.Search, "Look for extensions") { stage.go("get") } }, 120.dp) {
        if (extras.mine.isEmpty()) Nothing("None yet. Extensions can block more, make pages dark, skip adverts in videos and much else.") else {
            YiuCard { if (extras.old.isEmpty()) Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 8.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { ShieldTile(44.dp); Column { Label(if (extras.at == 0L) "Yours are here" else "All are up to date", Yiu.row); if (extras.at != 0L) Label("Looked ${Say.small(Say.day(extras.at, model.now(), model.zone))}", Yiu.second, Yiu.colors.muted) } }
                else extras.old.forEachIndexed { i, o -> val more = extras.more(o); Row(Modifier.fillMaxWidth().rowLine(i == extras.old.lastIndex).heightIn(min = 66.dp).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Label("${o.name} has a new version", Yiu.row); Label(if (more.isEmpty()) "It asks for no new rights" else "New: ${more.joinToString { it.name.replaceFirstChar(Char::lowercase) }}", Yiu.second, Yiu.colors.muted) }; PillButton(if (extras.busy == o.id) "Wait" else "Renew", o.name, true) { extras.renew(o) } } } }
            SectionTitle("Yours"); YiuCard { extras.mine.forEachIndexed { i, e -> Row(Modifier.fillMaxWidth().rowLine(i == extras.mine.lastIndex).heightIn(min = 70.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Row(Modifier.weight(1f).combinedClickable(role = Role.Button, onLongClickLabel = "Its settings", onLongClick = { stage.go("one ${e.id}") }) { if (e.on && e.window && !page.empty) { stage.page(); extras.click(e.id) } else stage.go("one ${e.id}") }.heightIn(min = 60.dp).padding(vertical = 6.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Box(Modifier.alpha(if (e.on) 1f else .45f)) { Face(e.name, e.picture, 44.dp) }; Column(Modifier.weight(1f)) { Label(e.name, Yiu.row, lines = 1); Label(if (stage.outside.hidden && e.on && !e.hidden) "Not on private pages" else extras.about(e, page.id), Yiu.second, Yiu.colors.muted, lines = 2) } }
                Switch(e.on, e.name) { extras.on(e.id, it) } } } }
            Small("Tap one for its window, hold it for its settings. They work inside pages, so add only those you trust.", Modifier.padding(top = 12.dp)) } }
        Below(120.dp) { WideButton("Get more", Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth()) { stage.go("get") } } } }

@Composable internal fun GetScreen() { val stage = LocalStage.current; val extras = stage.outside.extras; var typed by rememberSaveable { mutableStateOf("") }; var sort by rememberSaveable { mutableStateOf(Sort.Checked) }
    // Mozilla hears a word only when typing has stopped.
    LaunchedEffect(typed.trim()) { if (typed.isBlank()) { if (extras.offers == null || extras.deaf) extras.look() } else if (typed.trim().length > 2) { delay(900); extras.look(typed) } }
    val list = extras.shown(typed, sort)
    Page(bottom = 40.dp) {
        item { BackLink("Extensions", stage.back); ScreenTitle("Get more"); SearchField(typed, "Look for an extension", { typed = it }) { extras.look(typed) }; Row(Modifier.fillMaxWidth().padding(vertical = 12.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (s in Sort.entries) Chip(s.name, s == sort) { sort = s } } }
        itemsIndexed(list, { _, o -> o.id }) { i, o -> Box(Modifier.inCard(i == 0, i == list.lastIndex).padding(horizontal = 16.dp)) { Row(Modifier.fillMaxWidth().rowLine(i == list.lastIndex).heightIn(min = 78.dp).padding(vertical = 8.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { var picture by remember { mutableStateOf<ImageBitmap?>(null) }; LaunchedEffect(o.picture) { if (o.picture.isNotEmpty()) stage.outside.picture(o.picture) { picture = it } }; Face(o.name, picture, 48.dp)
            Column(Modifier.weight(1f)) { Label(o.name, Yiu.row, lines = 2); Label(o.about, Yiu.second, Yiu.colors.muted, lines = 2); Label(if (o.checked) o.people else "Not checked. ${o.people}", Yiu.text(13, 18), Yiu.colors.muted, lines = 1) }; val have = extras.has(o.id); PillButton(if (have) "Yours" else if (extras.busy == o.id) "Wait" else "Add", o.name, !have) { if (have) stage.go("one ${o.id}") else extras.add(o) } } } }
        if (list.isEmpty()) item { if (extras.deaf) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Nothing("Mozilla's list did not answer. Is there internet?"); PillButton("Try again") { extras.look(typed) } } else Nothing(if (extras.offers == null) "Fetching the list" else "Nothing here with that name") }
        item { Spacer(Modifier.height(12.dp)); YiuCard { LinkRow("Add one from a file", "For extensions you were given", symbol = Symbols.Folder, last = true) { stage.outside.addFile() } }; Small("The ones shown first were checked by people at Mozilla. The list comes from addons.mozilla.org. It is asked only while you are here and for renewals.", Modifier.padding(top = 14.dp)) } } }

@Composable internal fun OneScreen(id: String) { val stage = LocalStage.current; val extras = stage.outside.extras; val e = extras.of(id) ?: run { LaunchedEffect(Unit) { stage.back() }; return }
    ScrollPage("Extensions", stage.back, bottom = 40.dp) { Row(Modifier.padding(horizontal = 6.dp, vertical = 12.dp), Arrangement.spacedBy(15.dp), Alignment.CenterVertically) { Face(e.name, e.picture, 68.dp); Column(Modifier.weight(1f)) { Label(e.name, Yiu.text(28, 34, 600), modifier = Modifier.semantics { heading() }, lines = 3); Label(e.version + if (e.checked) ", checked by Mozilla" else "", Yiu.text(15, 20), Yiu.colors.muted) } }
        if (e.why != null) { WarningCard(e.why); Spacer(Modifier.height(12.dp)) }
        YiuCard { SwitchRow("On", "", e.on) { extras.on(e.id, it) }; SwitchRow("On private pages", if (!e.mayHide) "It says itself that it does not work there" else if (e.hidden) "It sees them too" else "Off, so it does not see them", e.hidden) { if (e.mayHide) extras.hidden(e.id, it) }
            SwitchRow("Button in the bar", "Next to the number of pages", extras.inBar(e.id)) { extras.inBar(e.id, it) }; SwitchRow("Renew by itself", "Asks you first if it wants new rights", extras.alone(e.id), true) { extras.alone(e.id, it) } }
        if (e.options && e.on) { Spacer(Modifier.height(12.dp)); YiuCard { LinkRow("Its own options", "Drawn by the extension itself", last = true) { extras.options(e.id) } } }
        Spacer(Modifier.height(12.dp)); YiuCard { LinkRow("What it may do", e.rights.firstOrNull()?.name ?: "Nothing special", if (e.rights.isEmpty()) "" else "${e.rights.size}") { stage.sheet(Asked.Rights(e)) }; LinkRow("About it", "What it is and who made it", last = true) { stage.sheet(Asked.About(e)) } }
        Spacer(Modifier.height(12.dp)); YiuCard { MenuRow(Symbols.Delete, "Take it out", true, Yiu.colors.danger) { stage.sheet(Asked.Out(e)) } } } }

// Cards
@Composable private fun Rows(all: List<Right>) { if (all.isEmpty()) Label("Nothing special. It asks for no rights.", color = Yiu.colors.muted, modifier = Modifier.padding(vertical = 10.dp)); all.forEachIndexed { i, r -> FactRow(r.symbol, r.name, r.second, i == all.lastIndex) } }
@Composable internal fun AddSheet(w: Wish) { var hidden by remember(w.ext.id) { mutableStateOf(false) }; Title(if (w.new) "Add ${w.ext.name}?" else "More rights for ${w.ext.name}?", w.size.ifEmpty { w.ext.version }, w.ext.picture, 60.dp, w.ext.name); Label(if (w.new) "What it may do" else "What it wants now", Yiu.section); Rows(w.rights); if (w.new && w.ext.mayHide) SwitchRow("Also on private pages", "You can change this later", hidden, true) { hidden = it }
    Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp)) { WideButton("No", Modifier.weight(1f), false) { w.answer(false, false) }; WideButton(if (w.new) "Add it" else "Allow it", Modifier.weight(1.5f)) { w.answer(true, hidden) } } }
@Composable internal fun OutSheet(e: Ext) { val stage = LocalStage.current; SheetTitle("Take ${e.name} out?"); Label("What you set in it goes too.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 16.dp)); WideButton("Take it out") { stage.sheet(null); stage.outside.extras.remove(e.id) }; Spacer(Modifier.height(10.dp)); WideButton("Keep it", main = false) { stage.sheet(null) } }
@Composable internal fun RightsSheet(e: Ext) { Title("What it may do", e.name, e.picture, 52.dp, e.name); Rows(e.rights) }
@Composable internal fun AboutSheet(e: Ext) { val stage = LocalStage.current; Title(e.name, listOf(e.version, if (e.maker.isEmpty()) "" else "by ${e.maker}").filter { it.isNotEmpty() }.joinToString(), e.picture, 52.dp); Label(e.about.ifEmpty { "It says nothing about itself." }, modifier = Modifier.padding(bottom = 14.dp)); if (e.home.isNotEmpty()) WideButton("Open its page", main = false) { stage.sheet(null); stage.model.fresh(e.home); stage.page() } }

/** The extension draws inside. Around it is the app, so that a person knows whose window it is. */
@Composable internal fun BoxScope.ExtraWindow(w: Window) { val stage = LocalStage.current; val extras = stage.outside.extras; val e = extras.of(w.id); fun shut() { extras.window = null }; BackHandler(onBack = ::shut)
    @Composable fun Top() = Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Face(w.name, e?.picture, 40.dp); Column(Modifier.weight(1f)) { Label(w.name, Yiu.row, lines = 1); Label("Its own window", Yiu.second, Yiu.colors.muted, lines = 1) }; if (!w.whole) RoundButton(Symbols.Settings, "Its settings") { shut(); stage.go("one ${w.id}") }; RoundButton(Symbols.Close, "Close") { shut() } }
    if (w.whole) Column(Modifier.fillMaxSize().background(Yiu.colors.background).clickable(remember { MutableInteractionSource() }, null) {}.safeDrawingPadding().padding(top = 8.dp)) { Box(Modifier.padding(horizontal = 12.dp)) { Top() }; stage.outside.Drawn(w, Modifier.fillMaxSize()) }
    else { Scrim(::shut); BoxWithConstraints(Modifier.fillMaxSize()) { val high = maxHeight * .62f; Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().appear().clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).background(Yiu.colors.background).clickable(remember { MutableInteractionSource() }, null) {}.navigationBarsPadding().imePadding().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp)) { Top(); Box(Modifier.fillMaxWidth().height(high).clip(RoundedCornerShape(22.dp)).background(Color.White).border(1.dp, Yiu.colors.line, RoundedCornerShape(22.dp))) { stage.outside.Drawn(w, Modifier.fillMaxSize()) } } } } }
