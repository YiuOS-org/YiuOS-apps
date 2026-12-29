package org.yiuos.browser

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import org.json.JSONArray
import org.json.JSONObject
import org.yiuos.shared.Symbols

/** One thing an extension may do, in plain words. */
data class Right(val symbol: Symbols, val name: String, val second: String = "")
object Rights {
    private val everywhere = setOf("<all_urls>", "*://*/*", "http://*/*", "https://*/*", "*://*:*/*")
    /** Things that touch nobody: its own memory, its own menus. */
    private val quiet = setOf("storage", "unlimitedStorage", "alarms", "menus", "contextMenus", "menus.overrideContext", "activeTab", "scripting", "theme", "idle", "publicSuffix", "dns", "identity", "nativeMessaging", "tabGroups", "contextualIdentities", "search", "mozillaAddons", "offscreen", "sidePanel", "power", "wakeLock", "webRequestBlocking", "webRequestAuthProvider", "telemetry", "trialML")
    private val known = listOf(
        listOf("webRequest", "webNavigation", "declarativeNetRequestFeedback", "webRequestFilterResponse", "webRequestFilterResponse.serviceWorkerScript") to Right(Symbols.Globe, "See the addresses you go to", "Also those that pages load by themselves"),
        listOf("proxy") to Right(Symbols.Sync, "Send your pages through another server", "Its owner sees which sites you visit"),
        listOf("userScripts") to Right(Symbols.Code, "Run scripts that it gets later", "Nobody checked them before"),
        listOf("clipboardRead") to Right(Symbols.Copy, "Read what you copied"), listOf("clipboardWrite") to Right(Symbols.Copy, "Put things in your copy"),
        listOf("declarativeNetRequest", "declarativeNetRequestWithHostAccess") to Right(Symbols.Block, "Keep things out of pages", "It gives rules and does not see the pages for that"),
        listOf("tabs", "tabHide", "sessions") to Right(Symbols.Tabs, "See your open pages", "Their names and addresses"),
        listOf("history", "topSites") to Right(Symbols.Clock, "See where you were", "Your history"), listOf("bookmarks") to Right(Symbols.Bookmark, "See and change your bookmarks"), listOf("cookies") to Right(Symbols.Lock, "Read and change cookies", "They keep you signed in"),
        listOf("browsingData") to Right(Symbols.Erase, "Forget things", "History, cookies and what pages keep"), listOf("downloads", "downloads.open") to Right(Symbols.Down, "Save files on your phone"), listOf("notifications") to Right(Symbols.Bell, "Show notices"), listOf("geolocation") to Right(Symbols.Pin, "Ask where you are"),
        listOf("privacy", "browserSettings", "captivePortal") to Right(Symbols.Settings, "Change settings of Browser", "Those about privacy and pages"), listOf("management") to Right(Symbols.App, "See your other extensions"), listOf("devtools", "debugger", "pkcs11", "find", "pageCapture") to Right(Symbols.Page, "Look closely at open pages"))
    private val facts = mapOf("browsingActivity" to "the pages you visit", "websiteActivity" to "what you do on pages", "websiteContent" to "what is on the pages", "searchTerms" to "what you search", "bookmarksInfo" to "your bookmarks", "locationInfo" to "where you are", "personallyIdentifyingInfo" to "who you are", "personalCommunications" to "your messages", "authenticationInfo" to "how you sign in", "financialAndPaymentInfo" to "how you pay", "healthInfo" to "your health", "technicalAndInteraction" to "how you use it")

    fun of(asks: List<String>, data: List<String>): List<Right> { val all = asks.toSet(); val out = ArrayList<Right>(); val sites = all.filter { "://" in it && it !in everywhere && !it.startsWith("file:") }.map { it.substringAfter("://").substringBefore('/').removePrefix("*.").removePrefix("www.") }.filter { it.isNotEmpty() }.distinct()
        val sent = data.filter { it != "none" }; if (sent.isNotEmpty()) out += Right(Symbols.Outgoing, "Send things about you to its maker", sent.joinToString { facts[it] ?: it }.replaceFirstChar { it.uppercase() })
        if (all.any { it in everywhere }) out += Right(Symbols.Eye, "See and change every page you open", "Also what you type there") else if (sites.isNotEmpty()) out += Right(Symbols.Eye, "See and change pages of " + if (sites.size <= 4) sites.joinToString() else sites.take(3).joinToString() + " and ${sites.size - 3} more sites")
        for ((some, right) in known) if (some.any { it in all }) out += right
        for (p in all) if ("://" !in p && p !in everywhere && p !in quiet && known.none { p in it.first }) out += Right(Symbols.Warning, "Something new: $p")
        return out }
}

/** An extension on this phone. [why] tells why it cannot run. [window] is true if it has a button of its own. */
data class Ext(val id: String, val name: String, val about: String, val version: String, val maker: String, val home: String, val on: Boolean, val why: String?, val hidden: Boolean, val mayHide: Boolean, val options: Boolean, val rights: List<Right>, val checked: Boolean, val window: Boolean, val picture: ImageBitmap? = null) { val letter get() = letter(name) }
/** Many makers write an advert behind the name. */ internal fun bare(name: String): String { val cut = listOf(" - ", " – ", " — ", ": ", " | ").map { name.indexOf(it) }.filter { it > 2 }.minOrNull(); return (if (cut == null) name else name.take(cut)).trim() }
internal fun letter(name: String) = (name.firstOrNull { it.isLetterOrDigit() } ?: '?').uppercase()

/** An extension in Mozilla's list. */
data class Offer(val id: String, val name: String, val about: String, val people: String, val version: String, val link: String, val picture: String, val size: String, val rights: List<Right>, val kinds: Set<String>, val checked: Boolean, val page: String) { val letter get() = letter(name)
    val privacy get() = "privacy-security" in kinds
    companion object { const val HOME = "https://addons.mozilla.org/"
        /** Only what is whole and comes from Mozilla itself. */
        fun read(text: String): List<Offer> = obj(text).optJSONArray("results")?.let { a -> List(a.length()) { a.optJSONObject(it) } }.orEmpty().mapNotNull { o -> val v = o?.optJSONObject("current_version") ?: return@mapNotNull null; val f = v.optJSONObject("file") ?: return@mapNotNull null; val id = o.optString("guid"); val link = f.optString("url"); if (id.isEmpty() || !link.startsWith(HOME + "firefox/downloads/")) return@mapNotNull null
            val free = v.optJSONObject("license")?.optString("slug").orEmpty().let { it.isNotEmpty() && it != "null" && it != "all-rights-reserved" && !it.startsWith("cc-") }
            Offer(id, bare(o.said("name")).ifEmpty { id }, o.said("summary"), people(o.optInt("average_daily_users")), v.optString("version"), link, o.optString("icon_url").takeIf { it.startsWith(HOME) }.orEmpty(), Say.size(f.optLong("size")) + if (free) ", open code" else "", Rights.of(f.list("permissions") + f.list("host_permissions"), f.list("data_collection_permissions")), o.list("categories").toSet(), o.optJSONArray("promoted")?.let { p -> (0 until p.length()).any { p.optJSONObject(it)?.optString("category") == "recommended" } } == true, o.optString("url").takeIf { it.startsWith(HOME) }.orEmpty()) }
        private fun JSONObject.said(k: String): String { val t = optJSONObject(k); return (if (t != null) t.optString("en-US").ifEmpty { t.keys().asSequence().firstOrNull()?.let(t::optString).orEmpty() } else if (isNull(k)) "" else optString(k)).replace(Regex("\\s+"), " ").trim() }
        private fun JSONObject.list(k: String): List<String> = optJSONArray(k)?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
        fun people(n: Int) = when { n >= 1_000_000 -> "${n / 1_000_000}.${n / 100_000 % 10} million people"; n >= 1000 -> "${n / 1000} thousand people"; else -> "$n people" }
        /** The way Mozilla counts: 1.10 comes after 1.9, and 1.0b2 comes before 1.0. */
        fun newer(new: String, old: String): Boolean { val a = new.split('.'); val b = old.split('.'); for (i in 0 until maxOf(a.size, b.size)) { val x = a.getOrElse(i) { "0" }; val y = b.getOrElse(i) { "0" }; val n = (x.takeWhile { it.isDigit() }.toBigIntegerOrNull() ?: 0.toBigInteger()).compareTo(y.takeWhile { it.isDigit() }.toBigIntegerOrNull() ?: 0.toBigInteger()); if (n != 0) return n > 0
            val r = x.dropWhile { it.isDigit() }; val s = y.dropWhile { it.isDigit() }; if (r != s) return if (r.isEmpty()) true else if (s.isEmpty()) false else r > s }; return false }
    }
}
enum class Sort(val takes: (Offer) -> Boolean) { Checked({ true }), Privacy({ it.privacy }), Reading({ "appearance" in it.kinds || "language-support" in it.kinds || "feeds-news-blogging" in it.kinds }), Videos({ "photos-music-videos" in it.kinds }) }
/** What the button of an extension shows. */ data class Sign(val badge: String, val title: String, val picture: ImageBitmap?)
/** Before an extension comes or gets new rights. */ class Wish(val ext: Ext, val rights: List<Right>, val size: String, val new: Boolean, val answer: (yes: Boolean, hidden: Boolean) -> Unit)
/** A window that an extension draws. [whole] fills the screen. */ class Window(val id: String, val name: String, val whole: Boolean, val hidden: Boolean, val session: Any, val end: () -> Unit = {})

/** What the engine and the internet do. A text is what went wrong, "" is a no of the person, null is well. */
private const val LATER = "Open pages change when you reload them"
interface Works { fun list(done: (List<Ext>) -> Unit); fun add(link: String, file: Boolean, done: (String?) -> Unit); fun on(id: String, on: Boolean, done: () -> Unit); fun hidden(id: String, on: Boolean, done: () -> Unit); fun remove(id: String, done: () -> Unit); fun renew(id: String, done: (String?) -> Unit); fun click(id: String); fun options(id: String); fun offers(words: String, done: (List<Offer>?) -> Unit); fun of(ids: List<String>, done: (List<Offer>?) -> Unit) }

/** The extensions of Browser. Open and private pages share them. */
class Extras(private val works: Works, private val old0: (String) -> String, private val keep: (String, String) -> Unit, private val time: () -> Long) {
    var mine by mutableStateOf(emptyList<Ext>()); private set; var offers by mutableStateOf<List<Offer>?>(null); private set; /** Mozilla did not answer. */ var deaf by mutableStateOf(false); private set
    /** What is being added or renewed. */ var busy by mutableStateOf<String?>(null); private set; var wish by mutableStateOf<Wish?>(null); private set; private var win by mutableStateOf<Window?>(null); var window: Window? get() = win; set(new) { if (new !== win) win?.end?.invoke(); win = new }; var said by mutableStateOf<String?>(null)
    /** Newer ones that wait for a person. */ var old by mutableStateOf(emptyList<Offer>()); private set; var at by mutableStateOf(rules().optLong("at")); private set
    private var still by mutableStateOf(rules().set("still")); private var pinned by mutableStateOf(rules().set("bar").toList()); private val signs = mutableStateMapOf<Pair<String, Int?>, Sign>(); private var byHand: String? = null; private var asked = ""
    private fun rules() = obj(old0("extensions")); private fun JSONObject.set(k: String) = optJSONArray(k)?.let { a -> List(a.length()) { a.optString(it) }.toSet() }.orEmpty()
    private fun write() = keep("extensions", JSONObject().put("at", at).put("still", JSONArray(still)).put("bar", JSONArray(pinned)).toString())
    init { fresh() }
    fun fresh(then: () -> Unit = {}) = works.list { mine = it; then() }
    fun has(id: String) = mine.any { it.id == id }; fun of(id: String) = mine.find { it.id == id }

    fun look(words: String = "") { val w = words.trim(); asked = w; works.offers(w) { a -> if (asked == w) { deaf = a == null; if (a != null) offers = if (w.isEmpty()) a else (offers.orEmpty() + a).distinctBy { it.id } } } }
    fun shown(words: String, sort: Sort): List<Offer> { val w = words.trim().lowercase(); return offers.orEmpty().filter { o -> sort.takes(o) && if (w.isEmpty()) o.checked else w.split(' ').all { it in (o.name + " " + o.about).lowercase() } }.sortedBy { if (w.isNotEmpty() && w !in it.name.lowercase()) 1 else 0 } }
    fun add(o: Offer) = add(o.id, o.link, o.name, false)
    /** One from a file, or from a link on Mozilla's own page. */ fun add(link: String, file: Boolean) = add(link, link, "", file)
    private fun add(id: String, link: String, name: String, file: Boolean) { if (busy != null) return; busy = id; works.add(link, file) { wrong -> busy = null; if (wrong == null) { val was = mine; fresh { said = "${name.ifEmpty { mine.find { m -> was.none { it.id == m.id } }?.name ?: "It" }} is added" } } else if (wrong.isNotEmpty()) said = wrong } }
    /** The engine asks. New rights are only given when a person wanted the renewal. */
    fun asked(ext: Ext, rights: List<Right>, renewal: Boolean, known: Boolean = renewal, answer: (Boolean, Boolean) -> Unit) { if (wish != null || renewal && byHand != ext.id) return answer(false, false); wish = Wish(ext, rights, offers?.find { it.id == ext.id }?.size.orEmpty(), !known) { yes, hidden -> wish = null; answer(yes, hidden) } }

    /** Its picture comes a moment later. */ fun pictured(b: ImageBitmap) { wish = wish?.let { Wish(it.ext.copy(picture = b), it.rights, it.size, it.new, it.answer) } }

    fun on(id: String, on: Boolean) = works.on(id, on) { fresh(); if (!on) said = "Off. $LATER" }
    fun hidden(id: String, on: Boolean) = works.hidden(id, on) { fresh() }
    fun remove(id: String) { val name = of(id)?.name ?: return; works.remove(id) { old = old.filter { it.id != id }; still = still - id; pinned = pinned - id; signs.keys.filter { it.first == id }.forEach(signs::remove); write(); fresh { said = "$name is taken out. $LATER" } } }
    fun alone(id: String) = id !in still
    fun alone(id: String, on: Boolean) { still = if (on) still - id else still + id; write() }
    fun inBar(id: String) = id in pinned
    fun inBar(id: String, on: Boolean) { pinned = if (on) pinned - id + id else pinned - id; write() }
    val bar by derivedStateOf { pinned.mapNotNull { id -> mine.find { it.id == id && it.on } }.take(2) }
    fun click(id: String) = works.click(id); fun options(id: String) = works.options(id)

    // Renewals
    fun daily() { if (time() - at > 86_400_000L) renewAll() }
    fun renewAll() { if (mine.isEmpty()) return; works.of(mine.map { it.id }) { all -> if (all == null) return@of; at = time(); write(); old = all.filter { o -> of(o.id)?.let { Offer.newer(o.version, it.version) } == true }; for (o in old) if (alone(o.id) && more(o).isEmpty()) works.renew(o.id) { wrong -> if (wrong == null) done(o) } } }
    /** What the new one may do and the old one may not. */ fun more(o: Offer) = o.rights - of(o.id)?.rights.orEmpty().toSet()
    fun renew(o: Offer) { if (busy != null) return; busy = o.id; byHand = o.id; works.renew(o.id) { wrong -> busy = null; byHand = null; if (wrong == null) { done(o); said = "${o.name} is renewed" } else if (wrong.isNotEmpty()) said = wrong } }
    private fun done(o: Offer) { old = old.filter { it.id != o.id }; fresh() }

    // Buttons, for all pages or for one
    fun sign(id: String, page: Int?, sign: Sign) { signs[id to page] = sign }
    fun signOf(id: String, page: Int): Sign? = signs[id to page] ?: signs[id to null]
    fun left(page: Int) { signs.keys.filter { it.second == page }.forEach(signs::remove) }
    fun about(e: Ext, page: Int): String = e.why ?: if (!e.on) "Off" else signOf(e.id, page)?.badge?.takeIf { it.isNotBlank() }?.let { "$it on this page" } ?: e.about
    /** The number at the button for all of them: that of the first one with one. */ fun badge(page: Int): String = mine.firstNotNullOfOrNull { e -> if (e.on) signOf(e.id, page)?.badge?.takeIf { it.isNotBlank() } else null }.orEmpty()
    val short get() = if (mine.isEmpty()) "Block, change and read more" else "${mine.count { it.on }} on" + if (old.isEmpty()) "" else ", ${old.size} to renew"
}
