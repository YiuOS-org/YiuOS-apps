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

@Composable internal fun SiteScreen() { val stage = LocalStage.current; val model = stage.model; val outside = stage.outside; val link = model.page.link; val h = model.here(link); fun set(change: (Here) -> Here) { model.here(link, change) }
    ScrollPage("Page", stage.back, "This site", bottom = 40.dp) { Small(Address.site(Address.host(link)), Modifier.padding(bottom = 10.dp))
        YiuCard { val may = May.entries.map { it.shown to it }; Choices("Your place", "Roughly, never exactly", may, h.place) { v -> set { it.copy(place = v) }; outside.rights(false) }; Choices("Camera and microphone", "", may, h.cam) { v -> set { it.copy(cam = v) } }
            Choices("Notices", "Only while the page is open. No Google service is used", listOf("Yes" to May.Yes, "No" to May.No), if (h.note == May.Yes) May.Yes else May.No) { v -> set { it.copy(note = v) }; outside.rights(v == May.Yes) }; Choices("Play by itself", "", Plays.entries.map { it.shown to it }, h.play, true) { v -> set { it.copy(play = v) }; outside.rights(false) } }
        Spacer(Modifier.height(12.dp)); YiuCard { SwitchRow("Always the computer page", "", h.computer) { v -> set { it.copy(computer = v) } }; SwitchRow("Always in reading view", "When there is an article", h.reader) { v -> set { it.copy(reader = v) } }; if (model.options.look.invert) SwitchRow("Never turn it dark", "If the page looks wrong", h.bright) { v -> set { it.copy(bright = v) }; model.reload() }; SwitchRow("Scripts", "Some pages need them", model.scripts(link)) { model.scriptsHere(it) }
            Choices("Text size here", "", listOf<Pair<String, Size?>>("Like everywhere" to null) + Size.entries.map { "${it.part}%" to it }, h.size, true) { v -> set { it.copy(size = v) } } }
        Spacer(Modifier.height(12.dp)); YiuCard { LinkRow("Forget this site", "Cookies, sign-ins, copies, history and these rights", symbol = Symbols.Delete, last = true) { outside.forgetSite(link); stage.page() } }
        if (outside.hidden) Small("Private pages forget all of this when you close them.", Modifier.padding(top = 14.dp)) } }

/** The strip above the bar. */
@Composable internal fun OfferStrip(page: Page) { val stage = LocalStage.current; val model = stage.model; val soon = page.spoken == Spoken.Soon; if (!page.offer && !soon) return; val name = Tongue.name(page.tongue)
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).appear().clip(RoundedCornerShape(24.dp)).background(Yiu.colors.surface).padding(start = 18.dp, end = 4.dp).heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) { Label(if (soon) "Translating on the phone" else "This page is in $name", Yiu.button, modifier = Modifier.weight(1f)); if (!soon) { TextButton("Translate") { stage.sheet(Asked.Translate) }; Plain(Symbols.Close, "Not now", size = 48.dp, big = 20.dp) { page.offer = false } } } }

@Composable internal fun TranslateSheet() { val stage = LocalStage.current; val model = stage.model; val outside = stage.outside; val page = model.page; var all by remember { mutableStateOf<List<Tongue>?>(null) }; var asked by remember { mutableStateOf(false) }; var from by remember { mutableStateOf(page.tongue) }; var to by remember { mutableStateOf(model.speaks) }; var weight by remember { mutableStateOf<Long?>(null) }; var pick by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { outside.tongues { l -> asked = true; all = l; if (l != null) { if (l.none { it.code == from }) from = ""; if (l.none { it.code == to } || to == from) to = if (from == "en") l.firstOrNull { it.code != "en" }?.code.orEmpty() else "en" } } }
    LaunchedEffect(from, to, all) { weight = null; if (all != null && from.isNotEmpty() && from != to) outside.weight(from, to) { weight = it } }
    if (pick.isNotEmpty()) { SheetTitle(if (pick == "from") "From" else "To"); val some = all.orEmpty(); some.forEachIndexed { i, t -> PickRow(t.name, t.code == (if (pick == "from") from else to), i == some.lastIndex) { if (pick == "from") from = t.code else { to = t.code; if (!outside.hidden) model.set { it.copy(tongue = t.code) } }; pick = "" } }; return }
    SheetTitle("Translate this page"); Label("Done on the phone. Nobody else reads the page.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 8.dp)); if (asked && all == null) { Label("The list of languages did not answer. Try again when you are online.", modifier = Modifier.padding(vertical = 14.dp)); return }
    LinkRow("From", end = if (from.isEmpty()) "Choose" else Tongue.name(from)) { pick = "from" }; LinkRow("To", end = if (to.isEmpty()) "Choose" else Tongue.name(to)) { pick = "to" }
    val good = from.isNotEmpty() && to.isNotEmpty() && from != to; if (from.isNotEmpty()) SwitchRow("Always translate ${Tongue.name(from)}", "", from in model.options.always) { model.always(from, it) }; if (page.offer && from.isNotEmpty()) SwitchRow("Never offer it for ${Tongue.name(from)}", "", from in model.options.never) { model.never(from); stage.sheet(null) }
    SwitchRow("Offer it by itself", "When a page is not in your language", model.options.offer, true) { v -> model.set { it.copy(offer = v) } }
    val w = weight; Small(if (!good) "Choose two languages." else if (w == null) "Looking what is needed" else if (w == 0L) "Both languages are on the phone. Long pages take a moment." else "The languages are ${Say.size(w)}, fetched once from Mozilla." + (if (outside.metered()) " You are not on Wi-Fi now." else "") + " Long pages take a moment.", Modifier.padding(top = 6.dp, bottom = 14.dp))
    WideButton("Translate", Modifier.fillMaxWidth()) { if (good) { stage.sheet(null); model.translate(page, from, to) } } }
