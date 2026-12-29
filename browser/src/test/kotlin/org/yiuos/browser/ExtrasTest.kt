package org.yiuos.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The engine's part, played by the test. */
class FakeWorks(var here: List<Ext> = emptyList(), var shop: List<Offer>? = emptyList()) : Works {
    val did = mutableListOf<String>(); var wrong: String? = null; var wait: ((String?) -> Unit)? = null; var hold = false
    override fun list(done: (List<Ext>) -> Unit) = done(here)
    override fun add(link: String, file: Boolean, done: (String?) -> Unit) { did += "add $link"; if (hold) wait = done else done(wrong) }
    override fun on(id: String, on: Boolean, done: () -> Unit) { did += "on $id $on"; here = here.map { if (it.id == id) it.copy(on = on) else it }; done() }
    override fun hidden(id: String, on: Boolean, done: () -> Unit) { did += "hidden $id $on"; here = here.map { if (it.id == id) it.copy(hidden = on) else it }; done() }
    override fun remove(id: String, done: () -> Unit) { did += "remove $id"; here = here.filter { it.id != id }; done() }
    override fun renew(id: String, done: (String?) -> Unit) { did += "renew $id"; if (wrong == null) shop?.find { it.id == id }?.let { o -> here = here.map { if (it.id == id) it.copy(version = o.version) else it } }; done(wrong) }
    override fun click(id: String) { did += "click $id" }
    override fun options(id: String) { did += "options $id" }
    override fun offers(words: String, done: (List<Offer>?) -> Unit) { did += "offers $words"; done(shop?.filter { words.isEmpty() || it.name.contains(words, true) }) }
    override fun of(ids: List<String>, done: (List<Offer>?) -> Unit) { did += "of ${ids.joinToString()}"; done(shop?.filter { it.id in ids }) }
}
fun ext(id: String, name: String, version: String = "1.0", on: Boolean = true, rights: List<Right> = emptyList(), window: Boolean = true, options: Boolean = true) = Ext(id, name, "About $name", version, "Someone", "https://$id.example/", on, null, false, true, options, rights, true, window)

@RunWith(RobolectricTestRunner::class)
class ExtrasTest {
    private val box = HashMap<String, String>(); private var now = 1_800_000_000_000L
    private val text = javaClass.getResource("/extensions.json")!!.readText()
    private fun extras(w: Works) = Extras(w, { box[it].orEmpty() }, { k, v -> box[k] = v }, { now })
    private fun names(vararg asks: String, data: List<String> = emptyList()) = Rights.of(asks.toList(), data).map { it.name }

    @Test fun rightsInPlainWords() {
        assertEquals(listOf("See and change every page you open", "See the addresses you go to"), names("<all_urls>", "http://*/*", "webRequest", "webRequestBlocking", "storage", "alarms", "menus"))
        assertEquals(listOf("See and change pages of youtube.com"), names("https://*.youtube.com/*", "https://www.youtube.com/*", "storage"))
        assertEquals("a.gr, b.gr, c.gr and 2 more sites", Rights.of(listOf("*://a.gr/*", "*://b.gr/*", "*://c.gr/*", "*://d.gr/*", "*://e.gr/*"), emptyList())[0].name.removePrefix("See and change pages of "))
        assertEquals(listOf("Read what you copied", "Put things in your copy"), names("clipboardWrite", "clipboardRead"))
        assertEquals(listOf("Send your pages through another server"), names("proxy")); assertTrue(names("storage", "unlimitedStorage", "activeTab").isEmpty())
    }
    @Test fun rightsNobodyKnowsAreShownToo() { assertEquals(listOf("Something new: brainWaves"), names("brainWaves")) }
    @Test fun whatIsSentToTheMaker() { assertTrue(names(data = listOf("none")).isEmpty()); val r = Rights.of(emptyList(), listOf("browsingActivity", "locationInfo"))[0]; assertEquals("Send things about you to its maker", r.name); assertEquals("The pages you visit, where you are", r.second) }
    @Test fun olderAndNewer() { assertTrue(Offer.newer("1.10", "1.9")); assertFalse(Offer.newer("1.9", "1.10")); assertFalse(Offer.newer("1.0", "1.0.0")); assertTrue(Offer.newer("2026.12.1", "2026.11.30")); assertTrue(Offer.newer("1.0", "1.0b2")) }

    @Test fun readsTheList() { val all = Offer.read(text); assertEquals(8, all.size); val u = all[0]; assertEquals("uBlock0@raymondhill.net", u.id); assertEquals("uBlock Origin", u.name); assertEquals("11.1 million people", u.people); assertTrue(u.checked); assertTrue(u.privacy); assertTrue(u.link.startsWith("https://addons.mozilla.org/firefox/downloads/")); assertEquals("4.7 MB, open code", u.size); assertEquals("See and change every page you open", u.rights[0].name) }
    @Test fun namesWithoutAdverts() { assertEquals("SponsorBlock", bare("SponsorBlock - Skip Sponsorships on YouTube")); assertEquals("Read Aloud", bare("Read Aloud: A Text to Speech Voice Reader")); assertEquals("Terms of Service; Didn't Read", bare("Terms of Service; Didn't Read")); assertEquals("Auto-On Video Controls", bare("Auto-On Video Controls")) }
    @Test fun takesNothingFromElsewhere() { assertTrue(Offer.read(text.replace("https://addons.mozilla.org/firefox/downloads", "https://evil.example/x")).isEmpty()); assertTrue(Offer.read("nonsense").isEmpty()); assertTrue(Offer.read("{\"results\":[{}]}").isEmpty()) }

    @Test fun addsOnlyAfterAYes() { val w = FakeWorks(shop = Offer.read(text)); w.hold = true; val e = extras(w); e.look(); val o = e.offers!![0]; e.add(o); assertEquals(o.id, e.busy); assertEquals("add ${o.link}", w.did.last())
        var said: Pair<Boolean, Boolean>? = null; e.asked(ext(o.id, o.name), o.rights, false) { a, b -> said = a to b }; assertEquals("4.7 MB, open code", e.wish!!.size); e.wish!!.answer(true, false); assertNull(e.wish); assertEquals(true to false, said)
        w.here = listOf(ext(o.id, o.name)); w.wait!!(null); assertNull(e.busy); assertTrue(e.has(o.id)); assertEquals("uBlock Origin is added", e.said) }
    @Test fun aNoIsNoMistake() { val w = FakeWorks(shop = Offer.read(text)); w.hold = true; val e = extras(w); e.look(); e.add(e.offers!![0]); var said: Boolean? = null; e.asked(ext("x", "X"), emptyList(), false) { a, _ -> said = a }; e.wish!!.answer(false, true); assertEquals(false, said); w.wait!!(""); assertNull(e.said); assertNull(e.busy) }
    @Test fun saysWhyItDidNotWork() { val w = FakeWorks(shop = Offer.read(text)); w.wrong = "It is not signed"; val e = extras(w); e.look(); e.add(e.offers!![0]); assertEquals("It is not signed", e.said) }
    @Test fun aSecondQuestionIsANo() { val e = extras(FakeWorks()); var a: Boolean? = null; var b: Boolean? = null; e.asked(ext("x", "X"), emptyList(), false) { y, _ -> a = y }; e.asked(ext("y", "Y"), emptyList(), false) { y, _ -> b = y }; assertEquals(false, b); assertNull(a); assertEquals("X", e.wish!!.ext.name) }

    @Test fun renewsByItselfOnlyWithoutNewRights() { val all = Offer.read(text); val u = all[0]; val d = all[3]; val w = FakeWorks(listOf(ext(u.id, u.name, rights = u.rights), ext(d.id, d.name, rights = emptyList())), all); val e = extras(w); e.renewAll()
        assertTrue("renew ${u.id}" in w.did); assertFalse("renew ${d.id}" in w.did); assertEquals(listOf(d.id), e.old.map { it.id }); assertTrue(e.more(e.old[0]).isNotEmpty()); assertEquals(u.version, e.mine[0].version) }
    @Test fun leavesThoseThatShallNotRenew() { val u = Offer.read(text)[0]; val w = FakeWorks(listOf(ext(u.id, u.name, rights = u.rights)), listOf(u)); val e = extras(w); e.alone(u.id, false); e.renewAll(); assertFalse("renew ${u.id}" in w.did); assertEquals(1, e.old.size); assertFalse(extras(w).alone(u.id)); e.renew(e.old[0]); assertTrue("renew ${u.id}" in w.did); assertTrue(e.old.isEmpty()) }
    @Test fun asksOnlyOnceADay() { val u = Offer.read(text)[0]; val w = FakeWorks(listOf(ext(u.id, u.name)), listOf(u)); extras(w).daily(); extras(w).daily(); assertEquals(1, w.did.count { it.startsWith("of ") }); now += 90_000_000; extras(w).daily(); assertEquals(2, w.did.count { it.startsWith("of ") }) }
    @Test fun asksNobodyWithoutExtensions() { val w = FakeWorks(); extras(w).daily(); extras(w).renewAll(); assertTrue(w.did.isEmpty()) }
    @Test fun aRenewalInTheBackgroundGetsNoNewRights() { val e = extras(FakeWorks()); var said: Boolean? = null; e.asked(ext("x", "X"), listOf(Right(org.yiuos.shared.Symbols.Eye, "More")), true) { y, _ -> said = y }; assertEquals(false, said); assertNull(e.wish) }

    @Test fun badgesOfAPage() { val e = extras(FakeWorks(listOf(ext("x", "X"), ext("y", "Y", on = false)))); e.sign("x", null, Sign("", "X", null)); e.sign("x", 3, Sign("9", "X", null)); assertEquals("9 on this page", e.about(e.mine[0], 3)); assertEquals("About X", e.about(e.mine[0], 4)); assertEquals("Off", e.about(e.mine[1], 3)); assertEquals("9", e.badge(3)); assertEquals("", e.badge(4)); e.left(3); assertEquals("About X", e.about(e.mine[0], 3)) }
    @Test fun buttonsInTheBar() { val w = FakeWorks(listOf(ext("x", "X"), ext("y", "Y", on = false))); val e = extras(w); e.inBar("x", true); e.inBar("y", true); assertEquals(listOf("x"), e.bar.map { it.id }); assertEquals(listOf("x"), extras(w).bar.map { it.id }); e.remove("x"); assertTrue(e.bar.isEmpty()) }
    @Test fun countsForTheMenu() { val e = extras(FakeWorks(listOf(ext("x", "X"), ext("y", "Y", on = false)))); assertEquals("1 on", e.short); assertEquals("Block, change and read more", extras(FakeWorks()).short) }
    @Test fun findsByKind() { val w = FakeWorks(shop = Offer.read(text)); val e = extras(w); e.look(); assertEquals(8, e.shown("", Sort.Checked).size); assertTrue(e.shown("", Sort.Privacy).all { it.privacy }); assertEquals(listOf("Dark Reader"), e.shown("dark r", Sort.Checked).map { it.name }); w.shop = null; val f = extras(w); f.look(); assertTrue(f.deaf) }
}
