package org.yiuos.browser

import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.ContentBlocking.AntiTracking

/** Answers the helper that sits inside the engine (assets/guard): may this be loaded, and what should be hidden? */
class Guard(private val ads: () -> Filters?, private val cookies: () -> Filters?, private val model: (Boolean) -> BrowserModel) {
    /** [still] is a page without scripts: its own buttons do nothing. */ class Hidden(val css: String, val names: Boolean, val asks: Boolean, val still: Boolean, /** A bright page is to be turned dark. */ val dim: Boolean = false)
    private val pages = HashMap<Int, Page>(); private val early = HashMap<Int, ArrayList<(BrowserModel, Page) -> Unit>>()
    private val counted = HashMap<Int, HashSet<String>>(); private var calmAt = ""; private var calm = emptySet<String>()
    private fun calm(top: String): Set<String> { if (calmAt != top) { calm = if (model(false).options.block == Block.Strong) emptySet() else ads()?.calm(top).orEmpty(); calmAt = top }; return calm }

    /** The engine numbers its pages in its own way. A page tells its number when it starts to load. Until then what happens there waits. */
    fun told(tab: Int, page: Page) { pages.values.remove(page); pages[tab] = page; early.remove(tab)?.forEach { it(model(page.hidden), page) } }
    fun tab(page: Page) = pages.entries.firstOrNull { it.value === page }?.key
    fun gone(page: Page) { tab(page)?.let(counted::remove); pages.values.remove(page) }
    private fun at(tab: Int, act: (BrowserModel, Page) -> Unit) { val p = pages[tab]; if (p != null) act(model(p.hidden), p) else if (tab >= 0) { if (early.size > 20) early.clear(); early.getOrPut(tab, ::ArrayList).let { if (it.size < 500) it += act } } }

    fun new(tab: Int, link: String, @Suppress("UNUSED_PARAMETER") hidden: Boolean) { if (tab !in pages) early.remove(tab); calmAt = ""; counted.remove(tab); at(tab) { m, p -> m.begun(p, link) } }
    fun no(tab: Int, link: String, top: String, type: String, hidden: Boolean): Boolean { val m = model(hidden); val block = m.block(top); val host = Address.host(top); val kind = Ask.kind(type)
        val why = (if (block != Block.Off && "document" !in calm(top)) ads()?.check(link, host, kind, block == Block.Strong)?.takeIf { block != Block.Own || (if (it == Kind.Ads) m.options.mine.ads else m.options.mine.trackers) } else null) ?: (if (m.asks(top)) cookies()?.check(link, host, kind) else null) ?: return false
        if (tab >= 0 && counted.getOrPut(tab, ::HashSet).add(link)) at(tab) { n, p -> n.blocked(p, why) }; return true }
    /** The engine kept something out by itself. What the lists have already stopped is not counted again, and a site counts once for its cookies. */
    fun kept(page: Page, link: String, kind: Kind) { val tab = tab(page); if (tab == null || counted.getOrPut(tab, ::HashSet).add(if (kind == Kind.Foreign) "cookie ${Address.host(link)}" else link)) model(page.hidden).blocked(page, kind) }
    /** What to hide on a page. [first] is once for each page, [names] are the names its parts have. */
    fun hide(top: String, names: List<String>, first: Boolean, hidden: Boolean): Hidden { val m = model(hidden); val host = Address.host(top); val quiet = calm(top); val asks = m.asks(top)
        val lists = listOfNotNull(if (m.block(top).let { it != Block.Off && (it != Block.Own || m.options.mine.ads) } && "elemhide" !in quiet && "document" !in quiet) ads() else null, if (asks) cookies() else null); val all = "generichide" !in quiet
        val some = lists.flatMap { l -> if (first) l.hides(host) + (if (all) l.hides(host, emptyList(), true) else emptyList()) else if (all) l.hides(host, names) else emptyList() }
        return Hidden(some.joinToString("\n") { "$it{display:none!important}" }, lists.isNotEmpty() && all, asks, !m.scripts(top), m.dims(top)) }

    companion object { /** What the engine means, from its two numbers. What it blocked without a kind counts as a follower. */
        fun kind(tracking: Int, cookies: Int): Kind { fun any(what: Int) = (tracking and what) != 0
            return when { any(AntiTracking.FINGERPRINTING or AntiTracking.CRYPTOMINING) -> Kind.Prints; any(AntiTracking.ANALYTIC or AntiTracking.SOCIAL or AntiTracking.EMAIL or AntiTracking.CONTENT) -> Kind.Trackers; any(AntiTracking.AD) -> Kind.Ads; cookies != ContentBlocking.CookieBehavior.ACCEPT_ALL -> Kind.Foreign; else -> Kind.Trackers } } }
}
