package org.yiuos.browser

import org.json.JSONObject
import org.yiuos.shared.Symbols

/** The colours of Browser. */
enum class Shade(val shown: String) { Phone("Like the phone"), Light("Light"), Dark("Dark"), Black("Black") }
/** When pages are dark. */
enum class Night(val shown: String) { Never("Never"), Night("At night"), Always("Always") }
/** What lies behind the first page. */
enum class Behind(val shown: String) { Plain("Plain"), Wall("Wallpaper"), Color("Colour") }
/** The buttons of the bar. */
enum class Tool(val shown: String, val symbol: Symbols) { Back("Back", Symbols.Back), Forward("Forward", Symbols.Forward), Extensions("Extensions", Symbols.Puzzle), Pages("Open pages", Symbols.Tabs), Menu("Menu", Symbols.Grip), Home("First page", Symbols.Home), Search("Search", Symbols.Search), New("New page", Symbols.Plus), Saved("Bookmarks", Symbols.Bookmark), Find("Find on this page", Symbols.Eye), Share("Share", Symbols.Share);
    companion object { val five = listOf(Back, Forward, Extensions, Pages, Menu) } }

/** How Browser looks. An empty list of [tools] means that there is only the address. */
data class Look(val color: Shade = Shade.Phone, val night: Night = Night.Night, /** Bright pages are turned dark too. */ val invert: Boolean = false, val tools: List<Tool> = Tool.five, val swipe: Boolean = true, val hide: Boolean = false, val sites: Boolean = true, val goOn: Boolean = true, val count: Boolean = true, val shelves: Boolean = true, val behind: Behind = Behind.Plain, val tint: Int = 0, /** Browser starts with the first page. */ val first: Boolean = false) {
    fun dark(phone: Boolean) = when (color) { Shade.Phone -> phone; Shade.Light -> false; else -> true }
    /** Whether sites are asked for a dark page. [now] is whether Browser is dark. */ fun asks(now: Boolean) = when (night) { Night.Never -> false; Night.Night -> now; Night.Always -> true }
    fun dims(now: Boolean) = invert && asks(now)
    /** Five, four or no buttons. The order of the person stays. */
    fun with(n: Int): Look { if (n == 0) return copy(tools = emptyList()); var l = tools.ifEmpty { Tool.five }; while (l.size > n) l = l - (listOf(Tool.Forward, Tool.Extensions).firstOrNull { it in l } ?: l.last { it != Tool.Menu }); while (l.size < n) l = l.toMutableList().apply { add(1, Tool.entries.first { it !in l }) }; return copy(tools = l) }
    fun move(t: Tool, by: Int): Look { val i = tools.indexOf(t); val to = i + by; if (i < 0 || to !in tools.indices) return this; return copy(tools = tools.toMutableList().apply { removeAt(i); add(to, t) }) }
    /** Another button in this place. If it is in the bar already, the two swap. The menu always stays. */
    fun change(from: Tool, to: Tool): Look = if (from == Tool.Menu && to !in tools) this else copy(tools = tools.map { if (it == from) to else if (it == to) from else it })
    fun write(): JSONObject = JSONObject().put("color", color.name).put("night", night.name).put("invert", invert).put("tools", tools.joinToString(" ") { it.name }.ifEmpty { "-" }).put("swipe", swipe).put("hide", hide).put("sites", sites).put("goOn", goOn).put("count", count).put("shelves", shelves).put("behind", behind.name).put("tint", tint).put("first", first)
    companion object {
        fun tools(t: String): List<Tool> { if (t == "-") return emptyList(); val l = t.split(' ').mapNotNull { n -> Tool.entries.find { it.name == n } }.distinct().take(5); return if (l.isEmpty()) Tool.five else if (Tool.Menu in l) l else l.take(4) + Tool.Menu }
        fun read(o: JSONObject?, dark: Boolean): Look { val d = Look(night = if (dark) Night.Night else Night.Never); if (o == null) return d; return Look(o.pick("color", d.color), o.pick("night", d.night), o.optBoolean("invert"), tools(o.optString("tools")), o.optBoolean("swipe", d.swipe), o.optBoolean("hide", d.hide), o.optBoolean("sites", true), o.optBoolean("goOn", true), o.optBoolean("count", true), o.optBoolean("shelves", true), o.pick("behind", d.behind), o.optInt("tint").coerceIn(0, 7), o.optBoolean("first")) }
    }
}

/** What stays out if the person chooses it alone. */
data class Mine(val ads: Boolean = true, val trackers: Boolean = true, val followers: Boolean = true, val prints: Boolean = true) { val any get() = ads || trackers || followers || prints
    fun write(): JSONObject = JSONObject().put("ads", ads).put("trackers", trackers).put("followers", followers).put("prints", prints)
    companion object { fun read(o: JSONObject?) = if (o == null) Mine() else Mine(o.optBoolean("ads", true), o.optBoolean("trackers", true), o.optBoolean("followers", true), o.optBoolean("prints", true)) } }

/** Who turns the name of a site into its number, over an encrypted line. */
enum class Dns(val shown: String, val link: String) { Off("Off", ""), Quad("Quad9", "https://dns.quad9.net/dns-query"), Mullvad("Mullvad", "https://dns.mullvad.net/dns-query"), Own("Your own", "");
    companion object { fun good(link: String) = link.startsWith("https://") && Address.host(link).let { '.' in it && ' ' !in it } } }

/** Hides the bar when the person reads on, and brings it back when they go up a little or reach the top. */
class Scroller(private val far: Int) { private var from: Int? = null; private var last = 0; private var hidden = false
    /** True hides the bar, false shows it, null changes nothing. */
    fun at(y: Int): Boolean? { val f = from; if (f == null) { from = y; last = y; return null }; if ((y > last) != (last > f) && last != f) from = last; last = y; val way = y - from!!
        return if (hidden && (y <= far || way <= -far)) { hidden = false; from = y; false } else if (!hidden && y > far && way >= far) { hidden = true; from = y; true } else null }
    /** The bar is there again, for example on a new page. */ fun again() { from = null; hidden = false }
}

/** Where files go. */ enum class Put(val shown: String) { Phone("Downloads"), Card("Memory card"), Ask("Ask") }
/** What a video does when the person leaves Browser. */ enum class Leave(val shown: String) { Small("Small window"), Sound("Only sound"), Stop("Stop") }
enum class Where { All, Pages, Saved, Past }
/** Something of the person that fits what they type. */
class Hit(val mark: Mark, val sort: Sort, val page: Page? = null, val kept: Kept? = null) { enum class Sort { Open, Saved, Offline, Past } }
