package org.yiuos.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class) @org.robolectric.annotation.Config(application = android.app.Application::class)
class LookTest {
    private val box = HashMap<String, String>()
    private fun model(hidden: Boolean = false) = BrowserModel(hidden, { box[it].orEmpty() }, { k, v -> box[k] = v }, { 5000L }, ZoneId.of("Europe/Athens"), ::FakeFrame)
    private fun BrowserModel.visit(link: String, name: String = "") { load(link); started(page, link); named(page, name); finished(page, link) }

    private fun reader(t: String) = t.reader().buffered()
    @Test fun theLookIsKept() { val m = model(); m.look { it.copy(color = Shade.Black, night = Night.Always, invert = true, tools = listOf(Tool.Menu, Tool.Back), behind = Behind.Color, tint = 3, first = true, hide = true, sites = false) }; assertEquals(m.options.look, model().options.look) }
    @Test fun oldSettingsStay() { box["options"] = """{"dark":false,"block":"Off","top":true}"""; val o = model().options; assertEquals(Night.Never, o.look.night); assertTrue(o.top); assertEquals(Block.Own, o.block); assertEquals(Mine(false, false, false, false), o.mine); assertFalse(o.guards); box["options"] = "{}"; assertEquals(Night.Night, model().options.look.night); assertTrue(model().options.guards) }
    @Test fun menuNeverGoesAway() { assertEquals(Tool.five, Look.tools("nothing")); assertEquals(listOf(Tool.Back, Tool.Menu), Look.tools("Back Back")); assertEquals(emptyList<Tool>(), Look.tools("-")) }
    @Test fun moreAndFewerButtons() { val l = Look(tools = listOf(Tool.Menu, Tool.Back, Tool.Pages, Tool.Forward, Tool.Extensions)); assertEquals(listOf(Tool.Menu, Tool.Back, Tool.Pages, Tool.Extensions), l.with(4).tools); assertEquals(5, l.with(4).with(5).tools.toSet().size); assertEquals(emptyList<Tool>(), l.with(0).tools); assertEquals(Tool.five, l.with(0).with(5).tools); val o = Look(tools = listOf(Tool.Back, Tool.Search, Tool.Home, Tool.New, Tool.Menu)).with(4).tools; assertTrue(Tool.Menu in o && o.size == 4) }
    @Test fun buttonsMoveAndChange() { val l = Look(); assertEquals(listOf(Tool.Forward, Tool.Back), l.move(Tool.Back, 1).tools.take(2)); assertEquals(l, l.move(Tool.Back, -1)); val n = l.change(Tool.Forward, Tool.Search); assertEquals(Tool.Search, n.tools[1]); assertEquals(Tool.Pages, l.change(Tool.Back, Tool.Pages).tools[0]); assertEquals(Tool.Back, l.change(Tool.Back, Tool.Pages).tools[3]); assertEquals(l, l.change(Tool.Menu, Tool.Search)) }
    @Test fun darkOrBright() { assertEquals(true, Look(color = Shade.Black).dark(false)); assertEquals(false, Look(color = Shade.Light).dark(true)); assertEquals(true, Look().dark(true)); val l = Look(invert = true); assertTrue(l.dims(true)); assertFalse(l.dims(false)); assertTrue(l.copy(night = Night.Always).dims(false)); assertFalse(l.copy(night = Night.Never).dims(true)); assertFalse(Look().dims(true)); assertTrue(Look(night = Night.Always).asks(false)); assertFalse(Look(night = Night.Never).asks(true)) }
    @Test fun aSiteCanStayBright() { val m = model(); m.visit("https://a.gr/"); m.look { it.copy(invert = true) }; m.dusk = true; assertTrue(m.dims("https://a.gr/")); m.here("https://a.gr/") { it.copy(bright = true) }; assertFalse(m.dims("https://a.gr/x")); assertTrue(m.dims("https://b.gr/")) }
    @Test fun startsWithTheFirstPage() { val m = model(); m.visit("https://a.gr/"); m.look { it.copy(first = true) }; val n = model(); assertTrue(n.page.empty); assertEquals("https://a.gr/", n.some.single().link); n.look { it.copy(first = false) }; }
    @Test fun nextToThisPage() { val m = model(); m.visit("https://a.gr/"); val a = m.page; m.fresh("https://b.gr/"); val b = m.page; assertFalse(m.beside(1)); assertTrue(m.beside(-1)); assertEquals(a, m.page); assertFalse(m.beside(-1)); assertTrue(m.beside(1)); assertEquals(b, m.page) }
    @Test fun theBarHidesAndComesBack() { val s = Scroller(30); assertNull(s.at(0)); assertNull(s.at(20)); assertEquals(true, s.at(60)); assertNull(s.at(200)); assertNull(s.at(190)); assertEquals(false, s.at(160)); assertEquals(true, s.at(400)); assertEquals(false, s.at(5)); s.again(); assertNull(s.at(500)) }
    @Test fun myOwnProtection() { val f = Filters.open(Filters.pack(listOf(Kind.Ads to reader("||ads.example^\n##.ad-box"), Kind.Trackers to reader("||spy.example^"))).let(java.nio.ByteBuffer::wrap)); val m = model(); val g = Guard({ f }, { null }, { m }); fun no(l: String) = g.no(1, l, "https://a.gr/", "script", false)
        assertTrue(no("https://ads.example/1")); m.set { it.copy(block = Block.Own, mine = Mine(ads = false)) }; assertFalse(no("https://ads.example/2")); assertTrue(no("https://spy.example/1")); m.set { it.copy(mine = Mine(trackers = false)) }; assertFalse(no("https://spy.example/2")); assertTrue(no("https://ads.example/3")) }
    @Test fun whoNamesTheSites() { val m = model(); assertNull(m.options.names); m.set { it.copy(dns = Dns.Quad) }; assertEquals("https://dns.quad9.net/dns-query", model().options.names); m.set { it.copy(dns = Dns.Own) }; assertNull(m.options.names); m.set { it.copy(dnsOwn = "https://dns.a.gr/q") }; assertEquals("https://dns.a.gr/q", model().options.names); assertTrue(Dns.good("https://dns.a.gr/q")); assertFalse(Dns.good("http://dns.a.gr/q")); assertFalse(Dns.good("https://")) }
    @Test fun searchingOwnThings() { val m = model(); m.visit("https://ferry.gr/", "Ferry times"); m.mark(); m.fresh(); m.visit("https://old.gr/", "Old ferry"); m.shut(listOf(m.page)); m.fresh(); fun hits(t: String, w: Where) = m.hits(t, w).map { it.sort to it.mark.link }
        assertEquals(listOf(Hit.Sort.Open to "https://ferry.gr/", Hit.Sort.Past to "https://old.gr/"), hits("ferry", Where.All)); assertEquals(listOf(Hit.Sort.Saved to "https://ferry.gr/"), hits("ferry", Where.Saved)); assertEquals(2, hits("ferry", Where.Past).size); assertEquals(1, hits("", Where.Pages).size); assertEquals(emptyList<Any>(), hits("nothing", Where.All)); m.shelf("Trip", listOf(Mark("Ferry hotel", "https://hotel.gr/"))); assertEquals(2, hits("ferry", Where.Saved).size) }
    @Test fun wikipedia() { val m = model(); m.set { it.copy(engine = Engine.Wiki) }; assertTrue("wikipedia.org" in m.options.search) }
}
