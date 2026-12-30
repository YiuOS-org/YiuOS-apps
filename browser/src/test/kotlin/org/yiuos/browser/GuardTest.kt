package org.yiuos.browser

import org.mozilla.geckoview.ContentBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId

/** What the helper inside the engine asks, and what it is told. */
@RunWith(RobolectricTestRunner::class) @org.robolectric.annotation.Config(application = android.app.Application::class)
class GuardTest {
    private fun list(vararg lines: String, kind: Kind) = Filters.read(listOf(kind to lines.joinToString("\n").reader().buffered()))
    private val ads = list("||ads.net^", "@@||ads.net/ok^", "##.ad-box", "a.gr##.mine", "@@||calm.gr^\$generichide", "@@||open.gr^\$document", kind = Kind.Ads); private val cookies = list("||ask.net^", "##.cookie-bar", kind = Kind.Cookies)
    private val box = HashMap<String, String>(); private fun model(hidden: Boolean) = BrowserModel(hidden, { box[it].orEmpty() }, { k, v -> box[k] = v }, { 0 }, ZoneId.of("UTC"), ::FakeFrame)
    private val m = model(false); private val s = model(true); private val g = Guard({ ads }, { cookies }) { if (it) s else m }
    private fun no(link: String, top: String = "https://a.gr/x", type: String = "script", hidden: Boolean = false, tab: Int = 1) = g.no(tab, link, top, type, hidden)

    @Test fun keepsAdsOut() { assertTrue(no("https://ads.net/x.js")); assertFalse(no("https://ads.net/ok/x.js")); assertTrue(no("https://ask.net/x.js")); assertFalse(no("https://a.gr/x.js")); assertFalse(no("https://ads.net/x.js", "https://open.gr/")) }
    @Test fun listensToTheRulesOfASite() { m.load("https://a.gr/x"); m.blockHere(false); assertFalse(no("https://ads.net/x.js")); assertFalse(no("https://ask.net/x.js")); assertTrue(no("https://ads.net/x.js", "https://b.gr/")); m.set { it.copy(block = Block.Strong, cookies = false) }; assertTrue(no("https://ads.net/ok/x.js", "https://b.gr/")); assertFalse(no("https://ask.net/x.js", "https://b.gr/")) }
    @Test fun countsForTheRightPage() { val a = m.page; m.load("https://a.gr/x"); g.new(1, "https://a.gr/x", false); no("https://ads.net/1.js"); assertEquals(0, a.count); g.told(1, a); assertEquals(1, a.count); no("https://ads.net/2.js"); assertEquals(2, a.count); no("https://ads.net/3.js", tab = 2); assertEquals(2, a.count); g.new(1, "https://a.gr/y", false); assertEquals(0, a.count); val b = s.page; s.load("https://a.gr/x"); g.told(3, b); no("https://ads.net/1.js", hidden = true, tab = 3); assertEquals(1, b.count) }
    @Test fun countsTheSameLinkOnce() { val a = m.page; m.load("https://a.gr/x"); g.told(1, a); repeat(3) { assertTrue(no("https://ads.net/1.js")) }; assertEquals(1, a.count); g.new(1, "https://a.gr/x", false); assertTrue(no("https://ads.net/1.js")); assertEquals(1, a.count) }
    @Test fun tellsWhenAPageHasNoScripts() { m.load("https://a.gr/x"); g.told(1, m.page); assertFalse(g.hide("https://a.gr/x", emptyList(), true, false).still); m.scriptsHere(false); assertTrue(g.hide("https://a.gr/x", emptyList(), true, false).still) }
    @Test fun forgetsPagesThatAreClosed() { val a = m.page; g.told(1, a); assertEquals(1, g.tab(a)); g.gone(a); assertNull(g.tab(a)); no("https://ads.net/1.js"); assertEquals(0, a.count) }
    @Test fun hides() { assertEquals(".mine{display:none!important}", g.hide("https://a.gr/", emptyList(), true, false).css); assertEquals(".ad-box{display:none!important}\n.cookie-bar{display:none!important}", g.hide("https://b.gr/", listOf(".ad-box", ".cookie-bar", ".x"), false, false).css); assertEquals("", g.hide("https://calm.gr/", listOf(".ad-box"), false, false).css); assertTrue(g.hide("https://b.gr/", emptyList(), true, false).asks); m.set { it.copy(cookies = false) }; assertFalse(g.hide("https://b.gr/", emptyList(), true, false).asks); m.set { it.copy(block = Block.Off) }; assertFalse(g.hide("https://b.gr/", emptyList(), true, false).names) }
    @Test fun knowsTheKinds() { assertEquals(Ask.FRAME, Ask.kind("sub_frame")); assertEquals(Ask.PICTURE, Ask.kind("imageset")); assertEquals(Ask.DATA, Ask.kind("xmlhttprequest")); assertEquals(Ask.STYLE, Ask.kind("stylesheet")); assertEquals(Ask.OTHER, Ask.kind("ping")) }

    @Test fun whatTheEngineTells() { val a = ContentBlocking.AntiTracking.AD; val none = ContentBlocking.CookieBehavior.ACCEPT_ALL
        assertEquals(Kind.Prints, Guard.kind(ContentBlocking.AntiTracking.CRYPTOMINING, none)); assertEquals(Kind.Prints, Guard.kind(ContentBlocking.AntiTracking.FINGERPRINTING or a, none)); assertEquals(Kind.Trackers, Guard.kind(ContentBlocking.AntiTracking.SOCIAL, none)); assertEquals(Kind.Ads, Guard.kind(a, none))
        assertEquals(Kind.Foreign, Guard.kind(0, ContentBlocking.CookieBehavior.ACCEPT_NON_TRACKERS)); assertEquals("blocked, but of a list the engine has no name for", Kind.Trackers, Guard.kind(0, none)) }
    @Test fun theEngineAndTheListsCountOnce() { val p = m.page; m.load("https://a.gr/"); g.new(5, "https://a.gr/", false); g.told(5, p); assertTrue(g.no(5, "https://ads.net/x.js", "https://a.gr/", "script", false)); assertEquals(1, p.count)
        g.kept(p, "https://ads.net/x.js", Kind.Trackers); assertEquals(1, p.count); g.kept(p, "https://spy.example/y", Kind.Prints); assertEquals(2, p.count)
        repeat(2) { g.kept(p, "https://x.net/$it", Kind.Foreign) }; assertEquals(1, p.blocked[Kind.Foreign]); assertEquals(3, p.count); g.new(5, "https://b.gr/", false); assertEquals(0, p.count); g.kept(p, "https://x.net/0", Kind.Foreign); assertEquals(1, p.count) }
}
