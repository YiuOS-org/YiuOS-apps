package org.yiuos.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

class LogicTest {
    private fun read(s: String) = Address.read(s, Engine.Duck.link)
    @Test fun tellsAddressesFromSearches() {
        assertEquals("https://island-notes.example", read(" island-notes.example ")); assertEquals("http://a.gr/x?y=1", read("http://a.gr/x?y=1")); assertEquals("https://taverna-avra.example/menu", read("taverna-avra.example/menu")); assertEquals("https://καφές.gr", read("καφές.gr"))
        assertEquals("http://192.168.1.1", read("192.168.1.1")); assertEquals("http://localhost:8080/a", read("localhost:8080/a")); assertEquals("https://a.gr:8443/x", read("a.gr:8443/x"))
        assertEquals("https://duckduckgo.com/?q=ferry+times+naxos", read("ferry times naxos")); assertEquals("https://duckduckgo.com/?q=3.5", read("3.5")); assertEquals("https://duckduckgo.com/?q=what+is+a.b", read("what is a.b")); assertEquals("https://duckduckgo.com/?q=a%26b%3Dc", read("a&b=c")); assertEquals("https://duckduckgo.com/?q=javascript%3Aalert%281%29", read("javascript:alert(1)")); assertEquals("https://duckduckgo.com/?q=me%40mail.gr", read("me@mail.gr"))
        assertTrue(Address.goodSearch("https://my.example/?q=%s")); assertFalse(Address.goodSearch("https://my.example/")); assertFalse(Address.goodSearch("%s"))
    }
    @Test fun showsWhoAPageReallyIs() {
        assertEquals("evil.example", Address.host("https://google.com@evil.example/login")); assertEquals("evil.example", Address.host("https://evil.example\\@google.com/")); assertEquals("a.gr", Address.shown("https://www.a.gr/x")); assertEquals("καφέ.gr", Address.shown("https://${java.net.IDN.toASCII("καφέ.gr")}/"))
        assertEquals("xn--80ak6aa92e.com", Address.shown("https://xn--80ak6aa92e.com/")); assertEquals("", Address.host("about:blank"))
        assertEquals("bbc.co.uk", Address.site("news.bbc.co.uk")); assertEquals("a.gr", Address.site("x.y.a.gr")); assertEquals("me.github.io", Address.site("me.github.io")); assertEquals("minedu.gov.gr", Address.site("www.minedu.gov.gr")); assertEquals("1.2.3.4", Address.site("1.2.3.4"))
        assertTrue(Address.near("http://192.168.1.1/")); assertTrue(Address.near("http://172.20.0.1/")); assertFalse(Address.near("http://172.40.0.1/")); assertEquals("https://a.gr/x", Address.encrypted("http://a.gr/x"))
    }
    @Test fun cleansLinks() {
        assertEquals("https://a.gr/x?id=5#top", Address.clean("https://a.gr/x?utm_source=mail&id=5&fbclid=abc#top")); assertEquals("https://a.gr/x", Address.clean("https://a.gr/x?gclid=1")); assertEquals("https://youtu.be/abc", Address.clean("https://youtu.be/abc?si=xyz")); assertEquals("https://a.gr/?si=1", Address.clean("https://a.gr/?si=1")); assertEquals("https://a.gr/x", Address.clean("https://a.gr/x"))
        assertEquals("ferry naxos", Address.words("https://duckduckgo.com/?q=ferry+naxos&ia=web")); assertNull(Address.words("https://a.gr/?q=1"))
        assertEquals("https://m.gr/x", Address.fallback("intent://x#Intent;scheme=foo;S.browser_fallback_url=https%3A%2F%2Fm.gr%2Fx;end")); assertNull(Address.fallback("intent://x#Intent;S.browser_fallback_url=javascript%3A1;end"))
    }

    private fun filters(vararg lines: String, kind: Kind = Kind.Ads) = Filters.read(listOf(kind to lines.joinToString("\n").reader().buffered()))
    private fun Filters.hit(link: String, page: String = "a.gr", type: Int = Ask.SCRIPT) = check(link, page, type) != null
    @Test fun blocksHosts() {
        val f = filters("||ads.net^", "||other.net^\$third-party", "! note", "[Adblock]")
        assertTrue(f.hit("https://ads.net/x.js")); assertTrue(f.hit("https://cdn.ads.net/x")); assertFalse(f.hit("https://myads.net/x")); assertFalse(f.hit("https://ads.net.gr/x")); assertTrue(f.hit("https://other.net/x")); assertFalse(f.hit("https://www.other.net/x", "other.net")); assertFalse(f.hit("https://a.gr/?u=https://ads.net/"))
    }
    @Test fun blocksByPattern() {
        val f = filters("/banner/ad.", "||a.gr/images/adds/", "|https://start.", "&rb=&uuid=\$third-party", "end.swf|", "||cdn.gr^*/pop-", "-ad-120x600.", "/x\$domain=b.gr|~c.b.gr", "||img.gr^\$image", "||noimg.gr^\$~image,third-party", "@@||a.gr/images/adds/good", "||case.gr/Big\$match-case")
        assertTrue(f.hit("https://q.gr/banner/ad.js")); assertFalse(f.hit("https://q.gr/banners/ad.js")); assertTrue(f.hit("https://www.a.gr/images/adds/1.png")); assertFalse(f.hit("https://www.a.gr/images/adds/good.png")); assertTrue(f.hit("https://start.gr/")); assertFalse(f.hit("https://x.gr/https://start."))
        assertTrue(f.hit("https://q.gr/?a=1&rb=&uuid=4")); assertTrue(f.hit("https://q.gr/end.swf")); assertFalse(f.hit("https://q.gr/end.swf?1")); assertTrue(f.hit("https://cdn.gr/a/b/pop-1")); assertFalse(f.hit("https://cdn.gr/a/pap-1")); assertTrue(f.hit("https://q.gr/i-ad-120x600.gif"))
        assertTrue(f.hit("https://q.gr/x", "b.gr")); assertFalse(f.hit("https://q.gr/x", "c.b.gr")); assertFalse(f.hit("https://q.gr/x", "a.gr")); assertTrue(f.hit("https://img.gr/1", type = Ask.PICTURE)); assertFalse(f.hit("https://img.gr/1")); assertFalse(f.hit("https://noimg.gr/1", type = Ask.PICTURE)); assertTrue(f.hit("https://noimg.gr/1")); assertTrue(f.hit("https://case.gr/Big")); assertFalse(f.hit("https://case.gr/big"))
    }
    @Test fun leavesOutWhatItCannotDo() { val f = filters("||pop.gr^\$popup", "||doc.gr^\$document", "||csp.gr^\$csp=script-src", "/regex[0-9]/", "||both.gr^\$popup,script"); assertFalse(f.hit("https://pop.gr/")); assertFalse(f.hit("https://doc.gr/")); assertFalse(f.hit("https://csp.gr/")); assertFalse(f.hit("https://q.gr/regex1")); assertTrue(f.hit("https://both.gr/")) }
    @Test fun strongAllowsNoExceptions() { val f = filters("||ads.net^", "@@||ads.net/ok^", kind = Kind.Trackers); assertNull(f.check("https://ads.net/ok/", "a.gr", Ask.SCRIPT)); assertEquals(Kind.Trackers, f.check("https://ads.net/ok/", "a.gr", Ask.SCRIPT, true)); assertEquals(Kind.Trackers, f.check("https://video.net/", "a.gr", Ask.FRAME, true)); assertNull(f.check("https://video.a.gr/", "a.gr", Ask.FRAME, true)) }
    @Test fun hides() {
        val f = filters("##.ad-box", "###promo", "##.ad > .in", "##div[id^=\"ad\"]", "a.gr##.mine", "a.gr,~b.a.gr##.not-b", "c.gr#@#.ad-box", "~d.gr##.wide", "a.gr#?#.x:has-text(1)", "a.gr##+js(a)", "@@||calm.gr^\$generichide", "a.gr##.evil{}body")
        assertEquals(listOf(".mine", ".not-b"), f.hides("www.a.gr")); assertEquals(listOf(".mine"), f.hides("b.a.gr")); assertEquals(listOf(".ad-box", "#promo"), f.hides("x.gr", listOf(".ad-box", "#promo", ".other"))); assertEquals(listOf(".ad > .in"), f.hides("x.gr", listOf(".ad"))); assertTrue(f.hides("c.gr", listOf(".ad-box")).isEmpty()); assertTrue(f.hides("d.gr", listOf(".wide")).isEmpty())
        assertEquals(listOf("div[id^=\"ad\"]"), f.hides("x.gr", emptyList(), true)); assertEquals(setOf("generichide"), f.calm("https://www.calm.gr/a")); assertTrue(f.calm("https://a.gr/").isEmpty())
    }
    @Test fun tellsWhatIsAsked() { assertEquals(Ask.FRAME, Ask.of("https://a.gr/", "text/html,application/xhtml+xml")); assertEquals(Ask.PICTURE, Ask.of("https://a.gr/x", "image/avif,image/webp,*/*")); assertEquals(Ask.STYLE, Ask.of("https://a.gr/x", "text/css,*/*;q=0.1")); assertEquals(Ask.SCRIPT, Ask.of("https://a.gr/x.js?v=2", "*/*")); assertEquals(0, Ask.of("https://a.gr/x", "*/*") and Ask.PICTURE) }
    /** The lists that come with Browser. */
    @Test fun knowsTheRealLists() {
        fun list(n: String) = GZIPInputStream(File("lists/$n.bin").inputStream()).bufferedReader()
        fun all() = listOf(Kind.Ads to list("easylist"), Kind.Trackers to list("easyprivacy"), Kind.Cookies to list("cookie"), Kind.Ads to list("greek"))
        val t = System.nanoTime(); val f = Filters.read(all()); println("read ${(System.nanoTime() - t) / 1_000_000} ms, ${f.size}"); assertTrue(f.size > 90_000)
        assertEquals(Kind.Trackers, f.check("https://www.google-analytics.com/analytics.js", "kathimerini.gr", Ask.SCRIPT)); assertNotNull(f.check("https://securepubads.g.doubleclick.net/tag/js/gpt.js", "in.gr", Ask.SCRIPT)); assertNotNull(f.check("https://connect.facebook.net/en_US/fbevents.js", "in.gr", Ask.SCRIPT)); assertNotNull(f.check("https://static.hotjar.com/c/hotjar-1.js?sv=6", "a.gr", Ask.SCRIPT))
        for (ok in listOf("https://en.wikipedia.org/w/load.php?modules=startup", "https://upload.wikimedia.org/wikipedia/commons/a/a1/Naxos.jpg", "https://fonts.googleapis.com/css2?family=Figtree", "https://duckduckgo.com/?q=naxos", "https://cdn.jsdelivr.net/npm/vue@3/dist/vue.global.js")) assertNull(ok, f.check(ok, "en.wikipedia.org", Ask.of(ok, "*/*")))
        val out = Filters.pack(all()); val t2 = System.nanoTime(); val again = Filters.open(java.nio.ByteBuffer.wrap(out))!!; println("again ${(System.nanoTime() - t2) / 1_000_000} ms, ${out.size}"); assertEquals(f.size, again.size); assertEquals(Kind.Trackers, again.check("https://www.google-analytics.com/analytics.js", "a.gr", Ask.SCRIPT))
        val t3 = System.nanoTime(); repeat(2000) { again.check("https://cdn.site$it.gr/static/js/main.$it.chunk.js?v=1&page=home", "site.gr", Ask.SCRIPT) }; println("check ${(System.nanoTime() - t3) / 2000 / 1000} us")
    }
    /** Browser carries the lists of `browser/lists` in sorted form. If they changed, this writes them anew and fails once. */
    @Test fun carriesTheListsSorted() { fun list(n: String): java.io.BufferedReader { return GZIPInputStream(File("lists/$n.bin").inputStream()).bufferedReader() }
        for ((pack, some) in listOf("ads" to listOf(Kind.Ads to "easylist", Kind.Trackers to "easyprivacy", Kind.Ads to "greek"), "cookies" to listOf(Kind.Cookies to "cookie"))) { val file = File("src/main/assets/lists/$pack.bin"); val new = Filters.pack(some.map { it.first to list(it.second) }); val old = if (file.exists()) GZIPInputStream(file.inputStream()).use { it.readBytes() } else ByteArray(0); if (!old.contentEquals(new)) { java.util.zip.GZIPOutputStream(file.apply { parentFile!!.mkdirs() }.outputStream()).use { it.write(new) }; throw AssertionError("$pack.bin was old and is new now. Run the test again") } } }
}
