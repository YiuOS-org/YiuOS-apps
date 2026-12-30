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
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.delay
import org.yiuos.shared.*

/** One setting. It is found by its [words]. */
private class Row1(val group: String, val words: String, val draw: @Composable (Boolean) -> Unit)
@Composable private fun Rows(all: List<Row1>, typed: String) { val w = typed.trim().lowercase().split(' ').filter { it.isNotEmpty() }; val some = all.filter { r -> val x = (r.group + " " + r.words).lowercase(); w.all { it in x } }
    if (some.isEmpty()) Nothing("Nothing found"); for ((name, rows) in some.groupBy { it.group }) key(name) { SectionTitle(name); YiuCard { rows.forEachIndexed { i, r -> key(r.words) { r.draw(i == rows.lastIndex) } } } } }

@Composable internal fun SettingsScreen() { val stage = LocalStage.current; val model = stage.model; val outside = stage.outside; val o = model.options; var typed by rememberSaveable { mutableStateOf("") }; fun set(change: (Options) -> Options) = model.set(change)
    ScrollPage(if (model.page.empty) "First page" else "Page", stage.back, "Settings", bottom = 40.dp) { SearchField(typed, "Search settings", { typed = it }); Spacer(Modifier.height(if (outside.main() || typed.isNotBlank()) 0.dp else 14.dp))
        if (!outside.main() && typed.isBlank()) { YiuCard { LinkRow("Open links with Browser", "From messages, mail and other apps", symbol = Symbols.Globe, last = true) { outside.makeMain() } } }
        Rows(buildList {
            add(Row1("Privacy", "protection block ads trackers strong own") { l -> Choices("Protection", "Strong can break a few pages", listOf(Block.Normal, Block.Strong, Block.Own).map { it.shown to it }, o.block, l) { b -> set { it.copy(block = b) } } })
            if (o.block == Block.Own) { fun mine(change: (Mine) -> Mine) = set { it.copy(mine = change(it.mine)) }
                add(Row1("Privacy", "ads my own") { l -> SwitchRow("Ads", "", o.mine.ads, l) { v -> mine { it.copy(ads = v) } } }); add(Row1("Privacy", "trackers my own lists") { l -> SwitchRow("Trackers", "From the lists", o.mine.trackers, l) { v -> mine { it.copy(trackers = v) } } })
                add(Row1("Privacy", "followers social my own") { l -> SwitchRow("Followers from site to site", "Known to the engine, with social networks", o.mine.followers, l) { v -> mine { it.copy(followers = v) } } }); add(Row1("Privacy", "fingerprinting my own") { l -> SwitchRow("Recognising this phone", "Sites see less of what makes it special", o.mine.prints, l) { v -> mine { it.copy(prints = v) } } }) }
            add(Row1("Privacy", "say no to cookie questions banner") { l -> SwitchRow("Say no to cookie questions", "", o.cookies, l) { v -> set { it.copy(cookies = v) } } }); add(Row1("Privacy", "encrypted secure pages only https") { l -> SwitchRow("Secure pages only", "Asks before it opens others", o.secure, l) { v -> set { it.copy(secure = v) } } })
            add(Row1("Privacy", "clean links share tracking") { l -> SwitchRow("Clean links", "Takes the tracking part out when you share", o.clean, l) { v -> set { it.copy(clean = v) } } }); add(Row1("Privacy", "tell sites not to sell my data") { l -> SwitchRow("Tell sites not to sell my data", "", o.sell, l) { v -> set { it.copy(sell = v) } } })
            add(Row1("Privacy", "hide the names of sites from my provider dns quad9 mullvad") { l -> Choices("Hide the names of sites from my provider", when { o.dns == Dns.Off -> "Asks the one you choose, encrypted"; o.dns == Dns.Own -> Address.host(o.dnsOwn); else -> "If it does not answer, your provider is asked" }, Dns.entries.map { it.shown to it }, o.dns, l) { d -> if (d == Dns.Own) stage.sheet(Asked.Names) else set { it.copy(dns = d) } } })
            add(Row1("Privacy", "forget everything history cookies close week") { l -> Choices("Forget everything", if (o.forget == Forget.Never) "" else "Pages, searches and cookies. Bookmarks stay", Forget.entries.map { it.shown to it }, o.forget, l) { f -> set { it.copy(forget = f) } } })
            add(Row1("Pages", "extensions add-ons") { l -> LinkRow("Extensions", outside.extras.short, symbol = Symbols.Puzzle, last = l) { stage.go("extensions") } }); add(Row1("Pages", "two engines gecko chromium page does not work help") { l -> if (model.two) LinkRow("Two engines", "For a page that does not work with the first", symbol = Symbols.Wrench, last = l) { stage.go("engines") } else HelpChoice(l) }); add(Row1("Pages", "passwords and forms address") { l -> LinkRow("Passwords and forms", "Locked on this phone only", symbol = Symbols.Lock, last = l) { stage.go("passwords") } })
            add(Row1("Pages", "translation language translate") { l -> LinkRow("Translation", if (o.offer) "Offered when a page is not in your language" else "Only when you ask", Tongue.name(model.speaks), Symbols.Words, l) { stage.go("languages") } }); add(Row1("Pages", "make it yours look dark black colours bar buttons first page wallpaper start top bottom") { l -> LinkRow("Make it yours", "The bar, the first page and the colours", symbol = Symbols.Edit, last = l) { stage.go("look") } })
            add(Row1("Pages", "reading view by itself articles") { l -> SwitchRow("Reading view by itself", "For long articles", o.reader, l) { v -> set { it.copy(reader = v) } } }); add(Row1("Pages", "text size letters") { l -> Choices("Text size", "", Size.entries.map { it.shown to it }, o.size, l) { v -> set { it.copy(size = v) } } })
            add(Row1("Pages", "search with engine duckduckgo startpage mojeek wikipedia") { l -> Choices("Search with", if (o.engine == Engine.Own) Address.shown(o.own) else "", Engine.entries.map { it.shown to it }, o.engine, l) { e -> if (e == Engine.Own) stage.sheet(Asked.Own) else set { it.copy(engine = e) } } })
            add(Row1("Pages", "pages fall asleep after memory days") { l -> Choices("Pages fall asleep after", "They stay in the list, but use no memory", listOf("7 days" to 7, "14 days" to 14, "30 days" to 30, "Never" to 0), o.sleep, l) { v -> set { it.copy(sleep = v) } } })
            add(Row1("Pages", "video when i leave small window sound music background") { l -> Choices("Video when I leave", when (o.leave) { Leave.Small -> "If it fills the screen. Others go on as sound"; Leave.Sound -> "A notice stops it"; Leave.Stop -> "" }, Leave.entries.map { it.shown to it }, o.leave, l) { v -> set { it.copy(leave = v) } } })
            if (!outside.hidden) { add(Row1("Yours", "bring in bookmarks and passwords import chrome firefox backup file") { l -> LinkRow("Bring in bookmarks and passwords", "From other browsers, or a locked file", symbol = Symbols.Down, last = l) { stage.sheet(Asked.Bring) } }); add(Row1("Yours", "save everything to a locked file backup export") { l -> LinkRow("Save everything to a locked file", "For a new phone, or to be safe", symbol = Symbols.Outgoing, last = l) { stage.sheet(Asked.SaveAll) } }) }
            add(Row1("Block lists", "easylist easyprivacy renew ads") { l -> LinkRow("EasyList, EasyPrivacy", if (outside.renewing) "Fetching new ones" else if (outside.listsAt == 0L) "The ones that came with Browser" else "Renewed ${Say.small(Say.day(outside.listsAt, model.now(), model.zone))}", end = if (outside.renewing) "" else "Renew", last = l) { outside.renew() } })
        }, typed)
        if (typed.isBlank()) { Small("New lists come over Wi-Fi every few days, straight from their makers. With them are EasyList Cookie and Greek AdBlock Filter.", Modifier.padding(top = 10.dp)); Small("No account, no sync, no numbers sent to anyone. Pages are drawn by GeckoView, the open engine by Mozilla. YiuOS Browser is not Firefox and not made by Mozilla.", Modifier.padding(top = 14.dp))
            Small("The lists: EasyList and EasyPrivacy (CC BY-SA 3.0) and EasyList Cookie (CC BY 3.0) by their authors, Greek AdBlock Filter by Leonidas Kargiotakis (CC BY-SA 4.0). The reading view uses Readability by Mozilla (Apache License 2.0).", Modifier.padding(top = 14.dp)) }
    } }

@Composable internal fun LanguagesScreen() { val stage = LocalStage.current; val model = stage.model; val o = model.options; var all by remember { mutableStateOf<List<Tongue>?>(null) }; var asked by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { stage.outside.tongues { all = it; asked = true } }
    ScrollPage("Settings", stage.back, "Translation", bottom = 40.dp) { YiuCard { SwitchRow("Offer it by itself", "When a page is not in your language", o.offer, true) { v -> model.set { it.copy(offer = v) } } }
        val some = o.always.map { it to true } + o.never.map { it to false }; if (some.isNotEmpty()) { SectionTitle("What you chose"); YiuCard { some.forEachIndexed { i, (code, yes) -> LinkRow(Tongue.name(code), if (yes) "Always translated" else "Never offered", "Ask again", last = i == some.lastIndex) { model.set { it.copy(always = it.always - code, never = it.never - code) } } } } }
        SectionTitle("Translate to"); val l = all; if (l == null) { if (asked) Nothing("The list of languages did not answer. Try again when you are online.") } else YiuCard { l.forEachIndexed { i, t -> PickRow(t.name, t.code == model.speaks, i == l.lastIndex) { model.set { it.copy(tongue = t.code) } } } }
        Small("The phone does the work, no page is sent anywhere. Each language is fetched once from Mozilla. The translator is Bergamot (MPL 2.0).", Modifier.padding(top = 14.dp)) } }

@Composable internal fun LookScreen() { val stage = LocalStage.current; val model = stage.model; val o = model.options; val look = o.look; fun set(change: (Look) -> Look) = model.look(change)
    ScrollPage("Back", stage.back, "Make it yours", bottom = 40.dp) {
        SectionTitle("The bar"); YiuCard { Choices("Address", "", listOf("Bottom" to false, "Top" to true), o.top) { v -> model.set { it.copy(top = v) } }; Choices("Its buttons", "Hold the bar to move them", listOf("Five" to 5, "Four" to 4, "Only the address" to 0), look.tools.size) { n -> set { it.with(n) } }; if (look.tools.isNotEmpty()) LinkRow("Move or change the buttons") { stage.sheet(Asked.Bar) }
            SwitchRow("Swipe the bar to change pages", "Left and right. Up shows all pages", look.swipe) { v -> set { it.copy(swipe = v) } }; SwitchRow("Hide it while I scroll", "", look.hide, true) { v -> set { it.copy(hide = v) } } }
        SectionTitle("First page"); YiuCard { SwitchRow("Your sites", "", look.sites) { v -> set { it.copy(sites = v) } }; SwitchRow("Go on where you were", "", look.goOn) { v -> set { it.copy(goOn = v) } }; SwitchRow("What was blocked", "", look.count) { v -> set { it.copy(count = v) } }; SwitchRow("Collections and saved pages", "", look.shelves) { v -> set { it.copy(shelves = v) } }
            Choices("Behind it", if (look.behind == Behind.Wall) "The one of your home screen" else "", Behind.entries.map { it.shown to it }, look.behind, look.behind != Behind.Color) { v -> set { it.copy(behind = v) } }; if (look.behind == Behind.Color) Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.SpaceBetween) { tiles.forEachIndexed { i, c -> Box(Modifier.weight(1f).heightIn(min = 48.dp).tapped(CircleShape, Color.Transparent) { set { it.copy(tint = i) } }.semantics { contentDescription = "Colour ${i + 1}"; selected = i == look.tint }, Alignment.Center) { Box(Modifier.size(34.dp).clip(CircleShape).background(Color(c)), Alignment.Center) { if (i == look.tint) Symbol(Symbols.Check, 18.dp, Color.White) } } } } }
        SectionTitle("Pages"); YiuCard { Choices("Colours", "", Shade.entries.map { it.shown to it }, look.color) { v -> set { it.copy(color = v) } }; Choices("Dark pages", "Sites with a dark page of their own show it", Night.entries.map { it.shown to it }, look.night) { v -> set { it.copy(night = v) } }; if (look.night != Night.Never) SwitchRow("Turn bright pages dark too", "Can be slower on an old phone. You can leave a site out", look.invert) { v -> set { it.copy(invert = v) } }
            Choices("Start with", "", listOf("Last pages" to false, "First page" to true), look.first, true) { v -> set { it.copy(first = v) } } } } }

@Composable internal fun SaveAllSheet() { val stage = LocalStage.current; var a by remember { mutableStateOf("") }; var b by remember { mutableStateOf("") }; var wrong by remember { mutableStateOf("") }
    SheetTitle("Save everything"); Label("Settings, bookmarks, collections, your sites, what sites may do, passwords and your address. No history, no cookies, no extensions.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 12.dp)); Field("Password for the file", a, "A password for the file", kind = KeyboardType.Password, secret = true) { a = it; wrong = "" }; Spacer(Modifier.height(10.dp)); Field("The same again", b, "The same again", kind = KeyboardType.Password, secret = true) { b = it; wrong = "" }
    if (wrong.isNotEmpty()) Label(wrong, Yiu.second, Yiu.colors.danger, Modifier.padding(start = 6.dp, top = 6.dp)); Small("Write it down. If you forget it, nobody can open the file, not even YiuOS.", Modifier.padding(vertical = 12.dp)); WideButton("Choose where") { wrong = if (a.length < 10) "Take at least 10 letters or numbers" else if (a != b) "The two are not the same" else ""; if (wrong.isEmpty()) { stage.sheet(null); stage.outside.saveAll(a) } } }
@Composable internal fun BringSheet() { val stage = LocalStage.current; val outside = stage.outside; var locked by remember { mutableStateOf(false) }; var word by remember { mutableStateOf("") }
    if (locked) { SheetTitle("The password of the file"); Label("What is here already stays. The settings are taken from the file.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 12.dp)); Field("Password of the file", word, "Password", kind = KeyboardType.Password, secret = true) { word = it }; Spacer(Modifier.height(14.dp)); WideButton("Choose the file") { if (word.isNotEmpty()) { stage.sheet(null); outside.bringAll(word) } }; return }
    SheetTitle("Bring in"); MenuRow(Symbols.Bookmark, "Bookmarks", second = "A file from Chrome, Firefox or others") { stage.sheet(null); outside.bringMarks() }; MenuRow(Symbols.Lock, "Passwords", second = "A csv file. Delete it afterwards") { stage.sheet(null); outside.unlock("Bring in passwords") { if (it) outside.bringWords() } }; MenuRow(Symbols.Folder, "Everything", true, second = "The locked file of YiuOS Browser") { locked = true } }
