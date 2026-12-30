package org.yiuos.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.yiuos.shared.*

// What to do when a page does not work, and the second engine. Its parts are only there if the phone has one.

@Composable internal fun HelpSheet() { val stage = LocalStage.current; val model = stage.model; val page = model.page; val link = page.link; var always by remember { mutableStateOf(model.withOther(link)) }
    fun shut() = stage.sheet(null)
    LaunchedEffect(Unit) { model.well(page) }
    SheetTitle(if (page.other) "This page is open with the other engine" else "This page does not work"); if (!page.other) Label(if (model.two) "Try these one after the other. The page opens again each time." else "Try it without protection. The page opens again.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 6.dp))
    SwitchRow("Protect me here", "It blocks a little too much on some pages", model.block(link) != Block.Off, !model.two) { v -> if (v && !model.options.guards) stage.outside.tell("Blocking is off in Settings") else model.blockHere(v) }
    if (!model.two) { Spacer(Modifier.height(14.dp)); WideButton("Close", main = false) { shut() }; return }
    if (!page.other) Row(Modifier.fillMaxWidth().rowLine(false).padding(vertical = 14.dp), Arrangement.spacedBy(14.dp)) { Symbol(Symbols.Beside); Column(Modifier.weight(1f)) { Label("Open with the other engine", Yiu.row); Label("Some pages are made for Chromium only", Yiu.second, Yiu.colors.muted)
        Spacer(Modifier.height(8.dp)); Label("You may have to sign in again there", Yiu.second); Label("Your extensions stay here, blocking works in both", Yiu.second) } }
    SwitchRow("Always for this site", Address.site(Address.host(link)), always, true) { always = it; if (page.other) model.withOther(link, it) }; Spacer(Modifier.height(12.dp))
    if (page.other) WideButton("Go back to the first engine") { shut(); model.swap(page, false) }
    else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { WideButton("Not now", Modifier.weight(1f), false) { shut() }; WideButton("Open", Modifier.weight(1.5f)) { model.withOther(link, always); shut(); model.swap(page, true) } } }

/** Above the bar: a page in the other engine, or one that was opened anew again and again. */
@Composable internal fun HelpStrip(page: Page) { val stage = LocalStage.current; val model = stage.model; val ink = Color(0xFF11492F)
    if (page.other && !page.empty) Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).appear().clip(RoundedCornerShape(24.dp)).background(Color(0xFFD3EBDC)).heightIn(min = 48.dp).padding(start = 14.dp, end = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Symbol(Symbols.Beside, 20.dp, ink); Label("With the other engine", Yiu.button, ink, Modifier.weight(1f))
        Box(Modifier.heightIn(min = 48.dp).tapped(CircleShape, Color.Transparent) { model.swap(page, false) }.padding(horizontal = 14.dp), Alignment.Center) { Label("Go back", Yiu.button, ink) } }
    else if (page.unwell && page.kept == null && !page.empty) Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).appear().clip(RoundedCornerShape(24.dp)).background(Yiu.colors.surface).heightIn(min = 54.dp).padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) { Label("Does this page not work?", Yiu.button, modifier = Modifier.weight(1f)); TextButton("Help") { stage.sheet(Asked.Help) }; Plain(Symbols.Close, "Not now", size = 48.dp, big = 20.dp) { model.well(page) } } }

@Composable internal fun HelpChoice(last: Boolean) { val model = LocalStage.current.model; Choices("When a page does not work", if (model.options.help) "After opening it anew three times" else "In the menu of the page", listOf("Offer help" to true, "Only when I ask" to false), model.options.help, last) { v -> model.set { it.copy(help = v) } } }

@Composable internal fun EnginesScreen() { val stage = LocalStage.current; val model = stage.model
    @Composable fun engine(letter: String, color: Long, name: String, told: String, end: String, last: Boolean) = Row(Modifier.fillMaxWidth().rowLine(last).heightIn(min = 74.dp).padding(vertical = 6.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Tile(letter, color, 46.dp); Column(Modifier.weight(1f)) { Label(name, Yiu.row); Label(told, Yiu.second, Yiu.colors.muted) }; Label(end, Yiu.second, Yiu.colors.muted) }
    ScrollPage("Settings", stage.back, "Two engines", bottom = 40.dp) { Small("An engine draws the pages. Browser has two, so that a page made for only one still works.", Modifier.padding(bottom = 12.dp))
        YiuCard { engine("G", 0xFF46297F, "Gecko", "By Mozilla. Has your extensions", "First", false); engine("C", 0xFF2A5FA8, "Chromium", "Built by YiuOS, without Google", "Second", true) }; Spacer(Modifier.height(12.dp)); YiuCard { HelpChoice(true) }
        SectionTitle("Always with Chromium"); val all = model.rules.other.sorted(); if (all.isEmpty()) Nothing("None. All pages open with Gecko.") else YiuCard { all.forEachIndexed { i, s -> Row(Modifier.fillMaxWidth().rowLine(i == all.lastIndex).heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) { Label(s, Yiu.row, modifier = Modifier.weight(1f)); Plain(Symbols.Close, "Take out $s", size = 48.dp, big = 20.dp) { model.withOther("https://$s/", false) } } } }
        TextButton("Add a site", symbol = Symbols.Plus) { stage.sheet(Asked.NewOther) }
        Small("Each engine has its own cookies, so what you sign in to stays in one. Protection and secure pages work in both. New versions come through the Store.", Modifier.padding(top = 14.dp)) } }

@Composable internal fun NewOtherSheet() { val stage = LocalStage.current; val model = stage.model; var link by rememberSaveable { mutableStateOf("") }; var wrong by remember { mutableStateOf(false) }
    SheetTitle("Always with Chromium"); Field("Address", link, "example.org", kind = KeyboardType.Uri) { link = it; wrong = false }; if (wrong) Label("That is not an address", Yiu.second, Yiu.colors.danger, Modifier.padding(start = 6.dp, top = 6.dp)); Spacer(Modifier.height(14.dp))
    WideButton("Add") { if (Address.isLink(link)) { model.withOther(Address.read(link, model.options.search), true); stage.sheet(null) } else wrong = true } }
