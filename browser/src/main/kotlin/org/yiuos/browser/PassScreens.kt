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
import androidx.compose.ui.text.input.KeyboardType

/** One line of the card that fills a form in. [id] is null for a new strong password. */
data class Choice(val id: String?, val name: String, val second: String)

@Composable internal fun PassScreen() { val stage = LocalStage.current; val model = stage.model; val outside = stage.outside; val vault = outside.vault; var typed by rememberSaveable { mutableStateOf("") }; var seen by remember { mutableStateOf<String?>(null) }; var weak by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(Unit) { outside.cover(true); onDispose { outside.cover(false) } }
    if (vault.lost) return ScrollPage(if (model.page.empty) "First page" else "Page", stage.back, "Passwords") { Nothing("The phone does not open your passwords now. They are still here. Restart the phone and look again."); WideButton("Look again", Modifier.fillMaxWidth()) { vault.again() }; Spacer(Modifier.height(10.dp)); WideButton("Start with an empty list", Modifier.fillMaxWidth(), false) { stage.sheet(Asked.Anew) } }
    if (!vault.open) return Closed()
    val bad = vault.weak; if (bad == 0) weak = false; val all = vault.find(typed).filter { !weak || vault.weak(it) != null }
    ScrollPage(if (model.page.empty) "First page" else "Page", stage.back, "Passwords", { RoundButton(Symbols.Plus, "Add a password") { stage.sheet(Asked.Word(null)) } }, 40.dp) {
        if (vault.all.size > 3) SearchField(typed, "Search passwords", { typed = it }); if (bad > 0) { Spacer(Modifier.height(12.dp)); YiuCard { LinkRow(if (bad == 1) "1 should be changed" else "$bad should be changed", if (weak) "Tap to see all again" else "Easy to guess, or used twice", symbol = Symbols.Warning, last = true) { weak = !weak } } }
        if (all.isEmpty()) Nothing(if (vault.all.isEmpty()) "None yet. Browser offers to keep them when you sign in somewhere." else "Nothing found") else { Spacer(Modifier.height(12.dp)); YiuCard { all.forEachIndexed { i, e -> val on = seen == e.id
            Row(Modifier.fillMaxWidth().rowLine(i == all.lastIndex).heightIn(min = 68.dp), verticalAlignment = Alignment.CenterVertically) { Row(Modifier.weight(1f).tapped(RoundedCornerShape(16.dp), Color.Transparent) { stage.sheet(Asked.Word(e)) }.heightIn(min = 60.dp).padding(vertical = 6.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Tile(Mark(e.shown, e.site).letter, colorOf(e.site), 44.dp); Column { Label(e.shown, Yiu.row, lines = 1); Label(if (on) e.word else (if (weak) vault.weak(e) else null) ?: e.name.ifEmpty { "No name" }, Yiu.second, if (on) Yiu.colors.ink else Yiu.colors.muted, lines = if (on) 3 else 2) } }
                Plain(Symbols.Eye, (if (on) "Hide" else "Show") + " the password of ${e.shown}", size = 46.dp, color = if (on) Yiu.colors.accentInk else Yiu.colors.ink) { seen = if (on) null else e.id }; Plain(Symbols.Copy, "Copy the password of ${e.shown}", size = 46.dp) { outside.copyWord(e.word) } } } } }
        Spacer(Modifier.height(12.dp)); YiuCard { SwitchRow("Offer to save them", "", vault.offer) { vault.set(offer = it) }; SwitchRow("Fill them in", if (outside.hasPin()) "Your phone PIN, once each time you open Browser" else "", vault.fill) { vault.set(fill = it) }; SwitchRow("Warn me about weak and repeated ones", "", vault.warn, true) { vault.set(warn = it) } }
        Spacer(Modifier.height(12.dp)); YiuCard { LinkRow("Bring them in", "A file from Chrome, Firefox, Bitwarden", symbol = Symbols.Down) { outside.bringWords() }; LinkRow("Address and phone, to fill forms", vault.person?.name.orEmpty(), symbol = Symbols.User, last = true) { stage.go("me") } }
        if (!outside.hasPin()) { Spacer(Modifier.height(12.dp)); WarningCard("Your phone has no PIN. Anyone who holds it can open these.") }
        Small("Kept locked on this phone only. No account and no cloud: a lost phone means lost passwords.", Modifier.padding(top = 14.dp))
    } }

@Composable private fun Closed() { val stage = LocalStage.current; fun open() { stage.outside.unlock("Your passwords") { } }; LaunchedEffect(Unit) { open() }
    ScrollPage(if (stage.model.page.empty) "First page" else "Page", stage.back, "Passwords") { Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(84.dp).clip(RoundedCornerShape(28.dp)).background(Yiu.colors.surface), Alignment.Center) { Symbol(Symbols.Lock, 38.dp, Yiu.colors.accentInk) }; Label("Your phone PIN opens them", color = Yiu.colors.muted, modifier = Modifier.padding(top = 18.dp, bottom = 22.dp)); WideButton("Open", Modifier.fillMaxWidth()) { open() } } } }

@Composable internal fun MeScreen() { val stage = LocalStage.current; val vault = stage.outside.vault; var p by remember { mutableStateOf(vault.person ?: Person()) }
    @Composable fun name(n: String, v: String, k: KeyboardType, set: (String) -> Unit) { Field(n, v, n, kind = k, change = set); Spacer(Modifier.height(10.dp)) }
    ScrollPage("Passwords", stage.back, "Address and phone", bottom = 40.dp) { val t = KeyboardType.Text; name("Name", p.name, t) { p = p.copy(name = it) }; name("Street and number", p.street, t) { p = p.copy(street = it) }; name("Postal code", p.postal, KeyboardType.Ascii) { p = p.copy(postal = it) }; name("City", p.city, t) { p = p.copy(city = it) }; name("Country", p.country, t) { p = p.copy(country = it) }; name("Phone", p.phone, KeyboardType.Phone) { p = p.copy(phone = it) }; name("Mail", p.mail, KeyboardType.Email) { p = p.copy(mail = it) }
        Spacer(Modifier.height(4.dp)); WideButton("Save", Modifier.fillMaxWidth()) { vault.me(p); stage.model.say(if (p == Person()) "Nothing is kept" else "Browser offers it in forms now"); stage.back() }; if (vault.person != null) { Spacer(Modifier.height(10.dp)); WideButton("Delete", Modifier.fillMaxWidth(), false) { vault.me(Person()); stage.back() } }
        Small("Kept locked on this phone, next to your passwords. A page gets it only when you tap a field and choose it.", Modifier.padding(top = 14.dp)) } }

@Composable internal fun WordSheet(e: Entry?) { val stage = LocalStage.current; val vault = stage.outside.vault; var site by rememberSaveable { mutableStateOf(e?.site?.removePrefix("https://") ?: stage.model.page.link.let { Vault.site(it)?.removePrefix("https://") }.orEmpty()) }; var name by rememberSaveable { mutableStateOf(e?.name.orEmpty()) }; var word by remember { mutableStateOf(e?.word.orEmpty()) }; var wrong by remember { mutableStateOf("") }
    SheetTitle(e?.shown ?: "Add a password"); if (e != null) vault.weak(e)?.let { Label("$it. A new one is safer: change it on the site first.", Yiu.second, Yiu.colors.muted, Modifier.padding(bottom = 10.dp)) }
    Field("Site", site, "market.example", kind = KeyboardType.Uri) { site = it; wrong = "" }; Spacer(Modifier.height(10.dp)); Field("Name", name, "Name or mail", kind = KeyboardType.Email) { name = it }; Spacer(Modifier.height(10.dp)); Field("Password", word, "Password", kind = KeyboardType.Password) { word = it; wrong = "" }
    if (wrong.isNotEmpty()) Label(wrong, Yiu.second, Yiu.colors.danger, Modifier.padding(start = 6.dp, top = 6.dp)); Row(Modifier.padding(top = 10.dp, bottom = 14.dp)) { PillButton("Make a strong one") { word = Vault.strong(); wrong = "" } }
    WideButton("Save", Modifier.fillMaxWidth()) { val s = Vault.site(site); if (s == null) wrong = "That is not an address" else if (word.isEmpty()) wrong = "The password is missing" else if (e != null && vault.put(e.copy(site = s, name = name.trim(), word = word, at = if (word == e.word) e.at else stage.model.now())) || e == null && vault.save(s, name.trim(), word)) { stage.sheet(null); stage.model.say("Saved") } else wrong = "The phone could not lock it, so it is not saved" }
    if (e != null) { Spacer(Modifier.height(10.dp)); WideButton("Delete", Modifier.fillMaxWidth(), false) { vault.drop(e.id); stage.sheet(null); stage.model.say("${e.shown} is deleted") { vault.put(e) } } } }

@Composable internal fun AnewSheet() { val stage = LocalStage.current; SheetTitle("Start with an empty list?"); Label("The passwords that the phone cannot open now are deleted for good.", modifier = Modifier.padding(bottom = 16.dp)); WideButton("Keep them", Modifier.fillMaxWidth()) { stage.sheet(null) }; Spacer(Modifier.height(10.dp)); WideButton("Delete them", Modifier.fillMaxWidth(), false) { stage.outside.vault.anew(); stage.sheet(null) } }

/** Browser saw a sign-in and offers to keep the password. */
@Composable internal fun KeepSheet(q: Question.Keep, end: () -> Unit) { SheetTitle(if (q.new) "Keep the password for ${q.site}?" else "Change the password for ${q.site}?"); Label(q.name.ifEmpty { "Without a name" } + ". It stays locked on this phone.", color = Yiu.colors.muted, modifier = Modifier.padding(bottom = 16.dp)); WideButton(if (q.new) "Keep it" else "Change it", Modifier.fillMaxWidth()) { q.done(true); end() }; val apart = q.apart; if (apart != null) { Spacer(Modifier.height(10.dp)); WideButton("Keep it as a new one", Modifier.fillMaxWidth(), false) { apart(); end() } }; Spacer(Modifier.height(10.dp)); WideButton("Not now", Modifier.fillMaxWidth(), false) { end() }; Spacer(Modifier.height(6.dp)); Box(Modifier.fillMaxWidth(), Alignment.Center) { TextButton("Never for this site") { q.never(); end() } } }
/** A form wants a password or an address. */
@Composable internal fun FillSheet(q: Question.Fill, end: () -> Unit) { SheetTitle(q.title); if (!q.safe) Row(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Symbol(Symbols.Warning, 22.dp, Yiu.colors.danger); Label("This page is not encrypted. Others in your network can read along.", Yiu.second) }
    q.all.forEachIndexed { i, c -> MenuRow(if (c.id == null) Symbols.Wand else if (q.person) Symbols.User else Symbols.Lock, c.name, i == q.all.lastIndex, second = c.second) { q.done(c); end() } } }
