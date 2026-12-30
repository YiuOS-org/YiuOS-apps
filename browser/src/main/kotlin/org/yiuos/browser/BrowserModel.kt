package org.yiuos.browser

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

/** One page in the engine. */
interface Frame {
    fun load(link: String); fun back(); fun forward(); fun reload(); fun stop(); fun computer(on: Boolean); fun set(options: Options, block: Block, scripts: Boolean)
    fun find(text: String); fun findNext(down: Boolean); fun findEnd(); fun read(done: (Article?) -> Unit); fun save(id: String, done: (Long) -> Unit); fun open(kept: Kept); fun picture(done: (ImageBitmap?) -> Unit); fun print(); fun show(on: Boolean); /** Leaves the whole screen. */ fun small(); /** Whether it shows pages like a computer. */ val wide: Boolean; /** Null means that it worked. */ /** [alone] means that nobody asked just now, so nothing is fetched over a paid connection. */ fun translate(from: String, to: String, alone: Boolean, done: (String?) -> Unit); fun original(); /** The bar lies over the last [high] pixels of the page, or is [away]. */ fun bar(high: Int, away: Boolean); /** Gives back where the page was. */ fun close(): String?
}
/** What a page or Browser wants to know. */
sealed interface Question { val site: String
    class Tell(override val site: String, val text: String, val ask: Boolean, val start: String?, val done: (String?) -> Unit) : Question
    class May(override val site: String, val what: String, val why: String, val done: (Boolean) -> Unit) : Question
    class Load(override val site: String, val name: String, val bytes: Long, /** Set if the file is big and this is not Wi-Fi. */ val later: (() -> Unit)? = null, val go: () -> Unit) : Question
    class Leave(override val site: String, val link: String, val go: () -> Unit) : Question
    class Login(override val site: String, val done: (String, String) -> Unit, val no: () -> Unit) : Question
    class Keep(override val site: String, val name: String, val new: Boolean, val never: () -> Unit, /** Set if the page told no name. */ val apart: (() -> Unit)? = null, val done: (Boolean) -> Unit) : Question
    class Fill(override val site: String, val title: String, val all: List<Choice>, val safe: Boolean, val person: Boolean = false, val done: (Choice?) -> Unit) : Question
    class Choose(override val site: String, val title: String, val all: List<Pick>, val many: Boolean, val done: (List<String>?) -> Unit) : Question
    class Date(override val site: String, val kind: When.Kind, val start: String, val done: (String?) -> Unit) : Question
    class Paint(override val site: String, val start: String, val done: (String?) -> Unit) : Question
    class Hold(override val site: String, val link: String?, val picture: String?, val name: String) : Question }
/** One line of a list on a page. [head] is only a title, [off] cannot be chosen. */ data class Pick(val id: String, val name: String, val on: Boolean = false, val off: Boolean = false, val head: Boolean = false)
/** Why a page is not there. */
enum class Trouble(val title: String, val told: String) { Offline("No internet", "Your saved pages still open"), Gone("The page did not answer", "Check the address, or try again later"), Plain("This page is not encrypted", "Others in your network can read what you do there"), Fake("Do not open this page", "It cannot prove that it is who it says it is. Someone may be reading along"), Tired("The page used too much memory", "It was closed. Open it again") }

/** Whether a page is translated. */ enum class Spoken { No, Soon, Yes }
class Page(val id: Int, link: String = "", name: String = "", val hidden: Boolean = false) {
    var link by mutableStateOf(link); var name by mutableStateOf(name); var part by mutableIntStateOf(100); var back by mutableStateOf(false); var forward by mutableStateOf(false); var readable by mutableStateOf(false); var trouble by mutableStateOf<Trouble?>(null); var wanted = ""; var asked = ""; var computer by mutableStateOf(false); var picture by mutableStateOf<ImageBitmap?>(null); var kept by mutableStateOf<Kept?>(null)
    var blocked by mutableStateOf(mapOf<Kind, Int>()); var answered by mutableStateOf(false); val count get() = blocked.values.sum(); var frame by mutableStateOf<Frame?>(null); /** Where the page was, with its way back, as the engine writes it. */ var old: String? = null; /** What the engine really shows. A page that failed never replaced it. */ var there = ""; /** The engine opens this one itself. */ var handed = false; var seen = 0L; var mark: Mark? = null; /** Opened from another page, so Back leads there. */ var fromPage = false
    /** The group it is in. */ var group by mutableStateOf(""); /** When it was used last. */ var at by mutableLongStateOf(0L); /** An address or a password was filled in here. */ var filled = false
    /** Shown by the second engine. */ var other by mutableStateOf(false); /** Where the first engine was, and with which page. */ var before: String? = null; var from = ""; /** Stays with the first engine, though its site is set to the other. */ var firm = false; /** Opened anew again and again, so it seems not to work. */ var unwell by mutableStateOf(false); var tries = emptyList<Long>()
    /** The bar is hidden while the person reads. */ var away by mutableStateOf(false); val scroll = Scroller(40); /** Who vouches for the connection. */ var checked by mutableStateOf(""); /** The language of the page. */ var tongue by mutableStateOf(""); var spoken by mutableStateOf(Spoken.No); /** The strip that offers a translation. */ var offer by mutableStateOf(false)
    val empty get() = link.isEmpty() && kept == null; val shown get() = name.ifEmpty { Address.shown(link).ifEmpty { "First page" } }
}

/** Everything Browser knows. With [hidden] nothing of it is ever written down. */
class BrowserModel(val hidden: Boolean, private val old: (String) -> String, keep: (String, String) -> Unit, private val time: () -> Long, val zone: ZoneId, private val make: (Page) -> Frame, /** The second engine, once the phone has one. */ private val second: ((Page) -> Frame)? = null, private val files: (String) -> Unit = {}) {
    private val own = keep; private val keep = if (hidden) { _: String, _: String -> } else keep; private var last = 0; private fun read(k: String) = if (hidden && k != "options" && k != "rules") "" else old(k)
    var options by mutableStateOf(Options.read(old("options")).let { o -> val s = old("secret"); if (hidden && s.isNotEmpty()) Options.read(s).let { o.copy(lock = it.lock, shots = it.shots) } else o }); private set; var rules by mutableStateOf(Rules.read(read("rules"))); private set
    var sites by mutableStateOf(Mark.read(read("sites"))); private set; var marks by mutableStateOf(Mark.read(read("marks"))); private set; var visits by mutableStateOf(Mark.read(read("visits"))); private set; var saved by mutableStateOf(Kept.read(read("saved"))); private set
    var searches by mutableStateOf(Mark.read(read("searches"))); private set; var count by mutableStateOf(Count.read(read("count"))); private set; private var waiting = 0
    var pages by mutableStateOf(open()); private set; var here by mutableIntStateOf(old("here").toIntOrNull()?.takeIf { h -> !hidden && pages.any { it.id == h } } ?: pages.last().id); private set
    val page by derivedStateOf { pages.firstOrNull { it.id == here } ?: pages.last() }
    var question by mutableStateOf<Question?>(null); var said by mutableStateOf<Pair<String, (() -> Unit)?>?>(null); /** A video fills the screen. */ var whole by mutableStateOf(false); var article by mutableStateOf<Article?>(null); var found by mutableStateOf<Pair<Int, Int>?>(null)
    private var bunches by mutableStateOf(Group.read(read("groups"))); /** Only those with pages. */ val groups get() = bunches.filter { g -> pages.any { it.group == g.id && !it.empty } }
    var closed by mutableStateOf(Mark.read(read("shut"))); private set; var shelves by mutableStateOf(Shelf.read(read("shelves"))); private set
    init { if (!hidden && options.look.first && !page.empty) { val p = Page(++last); pages = pages + p; here = p.id } }
    fun now() = time(); private fun today() = Instant.ofEpochMilli(time()).atZone(zone).toLocalDate(); val week get() = count.week(today())
    fun say(text: String, undo: (() -> Unit)? = null) { said = text to undo }

    private fun open(): List<Page> { val all = if (hidden) emptyList() else arr(old("pages")).map { o -> Page(++last, o.optString("l"), o.optString("n")).also { p -> p.kept = saved0(o.optString("k")); p.other = second != null && o.optBoolean("o"); p.old = o.optString("s").ifEmpty { null }?.takeIf { p.other == o.optBoolean("o") }; p.group = o.optString("g"); p.at = o.optLong("t", time()) } }.filter { !it.empty }; return all.ifEmpty { listOf(Page(++last, hidden = hidden)) } }
    private fun saved0(id: String) = if (id.isEmpty()) null else Kept.read(old("saved")).find { it.id == id }
    private fun write() { val some = pages.filter { !it.empty }; keep("pages", JSONArray(some.map { JSONObject().put("l", it.link).put("n", it.name).put("k", it.kept?.id ?: "").put("s", it.old?.takeIf { s -> s.length < 200_000 }?.let { s -> if (it.filled) without(s) else s } ?: "").put("g", it.group).put("t", it.at).put("o", it.other) }).toString()); keep("here", "${some.indexOfFirst { it.id == here } + 1}") }

    // Pages
    fun frame(p: Page = page): Frame { p.seen = ++last0; p.frame?.let { return it }; p.there = ""; val f = (if (p.other) second else null)?.invoke(p) ?: make(p); p.frame = f; f.set(fit(p.link), block(p.link), scripts(p.link)); if (p.computer) f.computer(true); val live = pages.filter { it.frame != null && it !== p }.sortedBy { it.seen }; for (x in live.dropLast(LIVE - 1)) rest(x); return f }
    private var last0 = 0L; private fun rest(p: Page) { p.old = p.frame?.close(); p.frame = null }
    /** The page that is open again after a while continues where it was. */
    fun wake(p: Page = page) { if (p.empty || p.frame != null) return; if (p.old == null && p.kept == null && !p.firm && goes(p.link)) p.other = true; val f = frame(p); val k = p.kept; if (p.old == null) { if (k != null) f.open(k) else f.load(p.link) } }
    fun go(typed: String) { val link = Address.read(typed, options.search); if (!Address.isLink(typed)) search(typed.trim()); load(link) }
    fun load(link: String, p: Page = page, other: Boolean = goes(link)) { if (p.other != other) { p.frame?.close(); p.frame = null; p.other = other; p.back = false; p.forward = false }; p.before = null; p.firm = !other && goes(link); if (host(link) != host(p.link)) well(p); p.at = time(); p.wanted = ""; p.trouble = null; p.kept = null; p.link = link; p.name = ""; p.part = 5; p.readable = false; p.old = null; clear(p); val f = frame(p); if (!allowed(link, p)) return; f.load(link); write() }
    /** False if the page would travel open for everyone to read, and that was not wished. */
    private fun allowed(link: String, p: Page): Boolean { if (!options.secure || !link.startsWith("http://", true) || Address.near(link) || Address.site(Address.host(link)) in rules.plain) return true; p.frame?.load(Address.encrypted(link)); p.wanted = link; write(); return false }
    /** Asked before each new page. */
    fun leaves(link: String, p: Page): Boolean { if (!link.startsWith("http://", true) || !options.secure || Address.near(link) || Address.site(Address.host(link)) in rules.plain) return false; p.wanted = link; p.frame?.load(Address.encrypted(link)); return true }
    // Two engines
    val two get() = second != null
    /** This site always opens with the other engine. */ fun withOther(link: String) = host(link) in rules.other
    fun withOther(link: String, on: Boolean) { val h = host(link).ifEmpty { return }; rules = rules.copy(other = if (on) rules.other + h else rules.other - h); keep("rules", rules.write()) }
    private fun goes(link: String) = second != null && withOther(link)
    /** A link in the first engine leads to a site of the other one. */ fun crosses(link: String, p: Page) = !p.other && !p.firm && goes(link)
    /** Follows such a link. */ fun over(p: Page, link: String) { cross(p, link) }
    private fun cross(p: Page, link: String) { val from = p.link; val before = p.frame?.close() ?: p.old; p.frame = null; load(link, p, true); p.before = before; p.from = from }
    /** Shows this page with the other engine, or again with the first one. */
    fun swap(p: Page = page, on: Boolean) { if (p.other == on || p.kept != null || p.empty) return; if (on) { if (second != null) cross(p, p.link.let { l -> p.wanted.ifEmpty { l } }); return }
        val before = p.before; val link = p.link; if (before == null || link != p.from) load(link, p, false) else restore(p, before) ; p.firm = goes(link) }
    private fun restore(p: Page, before: String) { p.frame?.close(); p.frame = null; p.other = false; p.before = null; p.back = false; p.forward = false; p.trouble = null; p.wanted = ""; p.link = p.from; p.name = ""; p.old = before; clear(p); frame(p); write() }
    fun well(p: Page) { p.tries = emptyList(); p.unwell = false }
    fun anyway() { val p = page; val link = p.wanted.ifEmpty { return }; rules = rules.copy(plain = rules.plain + Address.site(Address.host(link))); if (!hidden) keep("rules", rules.write()); load(link, p, p.other) }
    fun fresh(link: String = "", front: Boolean = true, group: String = ""): Page { val p = Page(++last, link, hidden = hidden); p.at = time(); p.fromPage = !page.empty && link.isNotEmpty(); p.group = group.ifEmpty { if (p.fromPage) page.group else "" }; val at = pages.indexOfFirst { it.id == here } + 1; pages = pages.filter { !it.empty || it.id == here && !front }.let { l -> l.toMutableList().apply { add(at.coerceAtMost(size), p) } }; if (front) here = p.id; if (link.isNotEmpty()) load(link, p) else write(); if (!front) say("Opened behind this page"); return p }
    /** A link from another app. The page that shows it already is enough. */ fun visit(link: String) { val p = pages.firstOrNull { it.link == link && it.kept == null }; if (p != null) { see(p); if (p.trouble != null) reload() } else if (page.empty) load(link) else fresh(link).let { it.fromPage = false; it.group = ""; write() } }
    fun scrolled(p: Page, y: Int) { if (options.look.hide) p.scroll.at(y)?.let { p.away = it } }
    fun see(p: Page) { p.away = false; p.scroll.again(); page.at = time(); here = p.id; p.at = time(); write() }
    fun shut(gone: List<Page>) { if (gone.isEmpty()) return; val before = pages; val was = here; val shut = closed; if (!hidden) gone.filter { !it.empty && it.kept == null }.map(::markOf).let { new -> closed(new + closed.filter { c -> new.none { it.link == c.link } }) }; for (p in gone) if (hidden) { p.frame?.close(); p.frame = null } else rest(p); val left = pages - gone.toSet(); val at = pages.indexOfFirst { it.id == here }; pages = left.ifEmpty { listOf(Page(++last, hidden = hidden)) }; if (pages.none { it.id == here }) here = pages[(at - 1).coerceIn(pages.indices)].id; write(); if (!hidden && gone.any { !it.empty }) say(if (gone.size == 1) "Closed" else "${gone.size} pages are closed") { pages = before.filter { b -> b in left || b in gone } + pages.filter { it !in before && !it.empty }; here = was; closed(shut); write() } }
    fun reload() { val p = page; if (options.help && p.kept == null) { p.tries = p.tries.filter { time() - it < 60_000 } + time(); if (p.tries.size >= 3) p.unwell = true }; p.trouble = null; val k = p.kept; if (k != null) frame(p).open(k) else if (p.frame == null || p.wanted.isNotEmpty() || p.part >= 100 && p.link.isEmpty()) load(p.link, p, p.other) else p.frame?.reload() }
    /** One step back in this page. False if there is none. */
    fun back(p: Page): Boolean { if (p.kept != null || p.trouble == Trouble.Tired) return false; val under = p.there; if (p.trouble != null && p.frame != null && under.isNotEmpty() && under != p.link) { p.trouble = null; p.wanted = ""; p.link = under; p.frame?.reload(); write(); return true }; if (!p.back) { val before = p.before; if (!p.other || before == null) return false; val link = p.from; restore(p, before); p.firm = goes(link); return true }; p.trouble = null; p.frame?.back(); return true }
    fun home() { if (!page.empty) pages.firstOrNull { it.empty }?.let { see(it) } ?: fresh() }
    fun computer() { val p = page; if (here(p.link).computer) { p.computer = false; here(p.link) { it.copy(computer = false) } } else { p.computer = !p.computer; p.frame?.computer(p.computer) } }
    private fun clear(p: Page) { p.blocked = emptyMap(); p.answered = false }

    // What a page tells
    fun started(p: Page, link: String) { if (p.kept != null) return; if (host(link) != host(p.link)) well(p); p.link = link; p.trouble = null; p.readable = false; p.tongue = ""; p.spoken = Spoken.No; p.offer = false; p.checked = ""; p.away = false; p.scroll.again(); p.part = 10; p.mark = null; if (p.asked != link) clear(p); p.asked = ""; p.frame?.set(fit(link), block(link), scripts(link)) }
    /** The first request of a new page. What is blocked from now on belongs to it. */ fun begun(p: Page, link: String) { p.asked = link; clear(p) }
    fun progress(p: Page, part: Int) { p.part = part }
    fun named(p: Page, name: String) { if (p.kept != null) return; p.name = if (name == p.link || name.startsWith("http")) "" else name; p.mark?.let { m -> if (p.name.isNotEmpty()) { val new = m.copy(name = p.name); visits = visits.map { if (it === m) new else it }; p.mark = new; keep("visits", Mark.write(visits)) } }; write() }
    fun moved(p: Page, link: String, back: Boolean, forward: Boolean) { p.back = back; p.forward = forward; if (link.startsWith("http")) p.there = link; if (p.kept == null && link.startsWith("http") && link != p.link) { p.link = link; p.readable = false; write() } }
    fun finished(p: Page, link: String) { p.part = 100; if (p.trouble != null || p.kept != null || !link.startsWith("http")) return; p.wanted = ""; p.link = link; visit(p); write() }
    fun broken(p: Page, why: Trouble) { p.part = 100; p.trouble = if (p.wanted.isNotEmpty() && why != Trouble.Offline) Trouble.Plain else why }
    fun blocked(p: Page, kind: Kind, n: Int = 1) { p.blocked = p.blocked + (kind to (p.blocked[kind] ?: 0) + n); if (hidden || kind == Kind.Cookies || kind == Kind.Foreign) return; count = count.add(today(), n); if (++waiting >= 20) store() }
    // Languages
    /** The engine found out in which language the page is. */
    fun tongue(p: Page, code: String, known: Boolean) { val c = code.substringBefore('-').lowercase(); if (c == p.tongue || p.kept != null) return; p.tongue = c; val to = speaks; if (c.isEmpty() || c == to || !known || p.spoken != Spoken.No) return; if (c in options.always) translate(p, c, to, true) else if (options.offer && c !in options.never) p.offer = true }
    /** The language of the person, as far as it can be translated. */ val speaks get() = options.tongue.ifEmpty { java.util.Locale.getDefault().language }
    fun translate(p: Page, from: String, to: String, alone: Boolean = false) { val f = p.frame ?: return; if (from == to) return; p.offer = false; p.spoken = Spoken.Soon; f.translate(from, to, alone) { wrong -> if (p.spoken == Spoken.Soon) p.spoken = if (wrong == null) Spoken.Yes else Spoken.No; if (wrong == "") p.offer = true else if (wrong != null) say(wrong) } }
    fun original(p: Page) { p.spoken = Spoken.No; p.frame?.original() }
    fun always(code: String, on: Boolean) = set { it.copy(always = if (on) it.always + code else it.always - code, never = it.never - code) }
    fun never(code: String) { page.offer = false; set { it.copy(never = it.never + code, always = it.always - code) } }

    fun answered(p: Page) { if (!p.answered) { p.answered = true; blocked(p, Kind.Cookies) } }
    /** Numbers are written now and then, not for each request. */
    fun store() { write(); waiting = 0; keep("count", count.write()) }
    private fun visit(p: Page) { if (hidden) return; val now = time(); val words = Address.words(p.link); if (words != null) { search(words); return }; val top = visits.firstOrNull(); val new = Mark(p.name, p.link, now); p.mark = new; visits = listOf(new) + (if (top != null && top.link == p.link) visits.drop(1) else visits).take(2999); keep("visits", Mark.write(visits)) }
    private fun search(words: String) { if (hidden) return; searches = (listOf(Mark(words, "?", time())) + searches.filter { !it.name.equals(words, true) }).take(200); keep("searches", Mark.write(searches)) }

    // Sites and what they may
    fun set(change: (Options) -> Options) { options = change(options); if (hidden) own("secret", options.write()) else keep("options", options.write()); for (p in pages) p.frame?.set(fit(p.link), block(p.link), scripts(p.link)) }
    private fun host(link: String) = Address.site(Address.host(link))
    /** Off for one site means everything off. */ private fun fit(link: String): Options { val o = options.copy(size = here(link).size ?: options.size); return if (host(link) in rules.open) o.copy(cookies = false) else o }
    /** What this site may do. */ fun here(link: String) = rules.here[host(link)] ?: Here()
    fun here(link: String, change: (Here) -> Here) { val h = host(link); if (h.isEmpty()) return; val new = change(here(link)); rules = rules.copy(here = if (new == Here()) rules.here - h else rules.here + (h to new)); keep("rules", rules.write()); for (p in pages) if (host(p.link) == h) { p.frame?.set(fit(p.link), block(p.link), scripts(p.link)); if (new.computer != p.frame?.wide) p.frame?.reload() } }
    /** The page as a computer sees it. */ fun wide(p: Page, link: String = p.link) = p.computer || here(link).computer
    /** Cookie questions are answered here. */ fun asks(link: String) = fit(link).cookies
    fun block(link: String) = if (host(link) in rules.open) Block.Off else options.block; fun scripts(link: String) = host(link) !in rules.still
    fun blockHere(on: Boolean) = rule { it.copy(open = if (on) it.open - host(page.link) else it.open + host(page.link)) }; fun scriptsHere(on: Boolean) = rule { it.copy(still = if (on) it.still - host(page.link) else it.still + host(page.link)) }
    private fun rule(change: (Rules) -> Rules) { rules = change(rules); keep("rules", rules.write()); val p = page; p.frame?.set(fit(p.link), block(p.link), scripts(p.link)); clear(p); p.frame?.reload() }
    /** Takes a site out of what is remembered. The cookies are the job of the phone. */
    fun forgetSite(link: String) { val h = host(link); closed(closed.filter { host(it.link) != h }); visits = visits.filter { host(it.link) != h }; rules = Rules(rules.open - h, rules.still - h, rules.plain - h, rules.here - h, rules.other - h); keep("visits", Mark.write(visits)); keep("rules", rules.write()) }
    /** Forgets what is younger than [since]. */
    fun forget(since: Long) { closed(closed.filter { it.at < since }); visits = visits.filter { it.at < since }; searches = searches.filter { it.at < since }; keep("visits", Mark.write(visits)); keep("searches", Mark.write(searches)) }
    fun forgetVisit(m: Mark) { val was = visits; visits = visits - m; keep("visits", Mark.write(visits)); say("Forgotten") { visits = was; keep("visits", Mark.write(visits)) } }

    /** What a backup holds: the settings and what was saved on purpose. */
    fun pack(): JSONObject = JSONObject().put("options", JSONObject(options.write())).put("rules", JSONObject(rules.write())).put("marks", JSONArray(Mark.write(marks))).put("sites", JSONArray(Mark.write(sites))).put("shelves", JSONArray(Shelf.write(shelves)))
    /** The settings of the file count, the rest comes to what is here. */
    fun unpack(o: JSONObject) { o.optJSONObject("options")?.let { new -> set { Options.read("$new") } }; o.optJSONObject("rules")?.let { r -> val n = Rules.read("$r"); rules = Rules(rules.open + n.open, rules.still + n.still, rules.plain + n.plain, rules.here + n.here, rules.other + n.other); keep("rules", rules.write()) }
        fun more(old: List<Mark>, k: String): List<Mark> { return (old + Mark.read("${o.optJSONArray(k) ?: ""}")).distinctBy { it.link } }; marks = more(marks, "marks"); keep("marks", Mark.write(marks)); sites = more(sites, "sites"); keep("sites", Mark.write(sites))
        for (s in Shelf.read("${o.optJSONArray("shelves") ?: ""}")) { val here = shelves.find { it.name == s.name }; if (here != null) put(here, s.marks) else shelves(shelves + s.copy(id = "s${time()}${++last}")) } }

    // How it looks
    /** Whether Browser is dark now. */ var dusk = false; set(on) { if (field == on) return; field = on; for (p in pages) p.frame?.set(fit(p.link), block(p.link), scripts(p.link)) }
    fun look(change: (Look) -> Look) = set { it.copy(look = change(it.look)) }
    fun dims(link: String) = options.look.dims(dusk) && !here(link).bright
    /** The page to the left or right of this one. False if there is none. */ fun beside(by: Int): Boolean { val all = some.ifEmpty { return false }; val i = all.indexOf(page); if (i < 0) { if (by < 0) see(all.last()); return by < 0 }; see(all.getOrNull(i + by) ?: return false); return true }

    // Groups, sleeping pages, closed ones and collections
    private fun closed(all: List<Mark>) { closed = all.take(50); keep("shut", Mark.write(closed)) }
    /** Brings a closed page back. */ fun again(m: Mark) { closed(closed - m); if (page.empty) load(m.link) else { fresh(); load(m.link) } }
    fun markOf(p: Page) = Mark(Address.words(p.link)?.takeIf { p.name.isEmpty() } ?: p.shown, link(p.link), time())
    fun inside(g: Group) = pages.filter { it.group == g.id && !it.empty }
    /** Not opened for long. A page in a group stays there. */ val asleep get() = if (options.sleep == 0) emptyList() else pages.filter { !it.empty && it.id != here && it.group.isEmpty() && time() - it.at >= options.sleep * DAY }
    /** In no group and awake. */ val loose: List<Page> get() { val tired = asleep; val all = groups.map { it.id }; return pages.filter { !it.empty && it.group !in all && it !in tired } }
    fun group(some: List<Page>, name: String): Group { val g = Group("g${time()}${++last}", name.trim().ifEmpty { "Group" }, nextColor(groups.map { it.color })); bunches = bunches + g; join(some, g.id); return g }
    /** Without [to] the pages leave their group. */ fun join(some: List<Page>, to: String) { for (p in some) p.group = to; keep("groups", Group.write(groups)); write() }
    fun rename(g: Group, name: String) { if (name.isBlank()) return; bunches = bunches.map { if (it.id == g.id) it.copy(name = name.trim()) else it }; keep("groups", Group.write(groups)) }
    private fun shelves(all: List<Shelf>) { shelves = all; keep("shelves", Shelf.write(all)) }
    fun shelf(name: String, some: List<Mark> = emptyList()): Shelf { val s = Shelf("s${time()}${++last}", name.trim().ifEmpty { "Collection" }, nextColor(shelves.map { it.color }), some.distinctBy { it.link }); shelves(listOf(s) + shelves); return s }
    fun put(to: Shelf, some: List<Mark>) = shelves(shelves.map { s -> if (s.id == to.id) s.copy(marks = (s.marks + some).distinctBy { it.link }) else s })
    fun take(from: Shelf, m: Mark) { val was = shelves; shelves(shelves.map { s -> if (s.id == from.id) s.copy(marks = s.marks - m) else s }); say("Taken out") { shelves(was) } }
    fun name(of: Shelf, name: String) { if (name.isNotBlank()) shelves(shelves.map { s -> if (s.id == of.id) s.copy(name = name.trim()) else s }) }
    fun drop(gone: Shelf) { val was = shelves; shelves(shelves.filter { it.id != gone.id }); say("${gone.name} is gone") { shelves(was) } }
    /** All its pages in one group. Only the first one loads, the others when they are looked at. */ fun openAll(s: Shelf) { if (s.marks.isEmpty()) return; val new = s.marks.map { m -> Page(++last, m.link, m.name, hidden).also { it.at = time() } }; pages = pages.filter { !it.empty } + new; here = new[0].id; group(new, s.name); wake() }
    /** The last pages, for the first page. */ val goOn get() = loose.sortedByDescending { it.at }.take(if (lastGroup == null) 2 else 1)
    val lastGroup get() = groups.maxByOrNull { g -> inside(g).maxOf { it.at } }

    // Bookmarks and offline pages
    val marked get() = marks.any { it.link == page.link }
    fun mark() { val p = page; if (p.link.isEmpty()) return; val was = marks; marks = if (marked) marks.filter { it.link != p.link } else listOf(Mark(p.shown, link(p.link), time())) + marks; keep("marks", Mark.write(marks)); say(if (was.size < marks.size) "Bookmark is saved" else "Bookmark is gone") { marks = was; keep("marks", Mark.write(marks)) } }
    fun unmark(m: Mark) { val was = marks; marks = marks - m; keep("marks", Mark.write(marks)); say("Bookmark is gone") { marks = was; keep("marks", Mark.write(marks)) } }
    fun bring(text: String): Int { val new = MarkFile.read(text).filter { n -> marks.none { it.link == n.link } }; marks = marks + new; keep("marks", Mark.write(marks)); return new.size }
    fun site(name: String, link: String) { val good = Address.read(link, options.search); sites = sites.filter { it.link != good } + Mark(name.trim().ifEmpty { Address.shown(good) }, good, time()); keep("sites", Mark.write(sites)) }
    fun unsite(m: Mark) { val was = sites; sites = sites - m; keep("sites", Mark.write(sites)); say("${m.name} is gone") { sites = was; keep("sites", Mark.write(sites)) } }
    fun sooner(m: Mark) { val i = sites.indexOf(m); if (i > 0) { sites = sites.toMutableList().apply { removeAt(i); add(i - 1, m) }; keep("sites", Mark.write(sites)) } }
    fun link(l: String) = if (options.clean) Address.clean(l) else l
    fun save(p: Page = page, done: (Kept?) -> Unit = {}) { val f = p.frame ?: return done(null); if (p.kept != null) return done(p.kept); val before = saved.find { it.link == p.link }; val id = "p${time()}"; f.read { a -> f.save(id) { bytes -> if (bytes <= 0) { say("This page cannot be saved"); done(null) } else { val new = Kept(id, p.shown, p.link, time(), bytes, a?.minutes ?: 0); if (before != null) files(before.id); saved = listOf(new) + saved.filter { it != before }; keep("saved", Kept.write(saved)); say("Saved for offline"); done(new) } } } }
    fun unsave(k: Kept) { val was = saved; saved = saved - k; keep("saved", Kept.write(saved)); say("The saved page is gone") { saved = was; keep("saved", Kept.write(saved)) } }
    /** Files that no saved page needs any more. */
    fun loose(ids: Collection<String>) = ids.filter { id -> saved.none { it.id == id } }
    fun open(k: Kept) { val p = if (page.empty) page else fresh(); p.kept = k; p.link = k.link; p.name = k.name; p.trouble = null; clear(p); frame(p).open(k); write() }
    fun online() { val p = page; val l = p.link; p.kept = null; load(l, p) }

    /** Own pages first: bookmarks, squares, visits and earlier searches. */
    fun mine(typed: String): List<Mark> { val t = typed.trim().lowercase(); if (t.isEmpty()) return emptyList(); val w = t.split(' ').filter { it.isNotEmpty() }; fun hit(m: Mark) = (m.name + " " + m.link.removePrefix("https://")).lowercase().let { x -> w.all { it in x } }
        return ((sites + marks).filter(::hit) + visits.filter(::hit) + searches.filter(::hit)).distinctBy { it.link.takeIf { l -> l != "?" } ?: it.name }.take(6) }
    /** Everything of the person that fits. An open page comes first, and is there only once. */
    fun hits(typed: String, where: Where): List<Hit> { val w = typed.trim().lowercase().split(' ').filter { it.isNotEmpty() }; fun fits(m: Mark) = (m.name + " " + m.link.removePrefix("https://")).lowercase().let { x -> w.all { it in x } }
        val open = if (where == Where.All || where == Where.Pages) some.filter { it.kept == null }.sortedByDescending { it.at }.map { Hit(Mark(it.shown, it.link, it.at), Hit.Sort.Open, it) } else emptyList()
        val kept = if (where == Where.All || where == Where.Saved) (sites + marks + shelves.flatMap { it.marks }).map { Hit(it, Hit.Sort.Saved) } + saved.map { Hit(Mark(it.name, it.link, it.at), Hit.Sort.Offline, kept = it) } else emptyList()
        val past = if (where == Where.All || where == Where.Past) (visits + searches).sortedByDescending { it.at }.map { Hit(it, Hit.Sort.Past) } else emptyList()
        return (open + kept + past).filter { fits(it.mark) }.distinctBy { it.mark.link.takeIf { l -> l != "?" } ?: it.mark.name.lowercase() }.take(if (where == Where.All) 8 else 40) }
    val lately get() = (searches.take(4) + visits.distinctBy { it.link }.take(6)).sortedByDescending { it.at }.take(6)
    /** The settings may have changed on the other side. */ fun again(text: String) { val o = Options.read(text); val new = if (hidden) o.copy(lock = options.lock, shots = options.shots) else o; if (new != options) { options = new; for (p in pages) p.frame?.set(fit(p.link), block(p.link), scripts(p.link)) } }
    val some: List<Page> get() = pages.filter { !it.empty }
    companion object { const val DAY = 86_400_000L; /** So many pages stay in memory. The others open again when they are wanted. */ private const val LIVE = 3 }
}
