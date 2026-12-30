package org.yiuos.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId

/** Two engines: which one shows a page, and how to get back. */
@RunWith(RobolectricTestRunner::class) @org.robolectric.annotation.Config(application = android.app.Application::class)
class TwoTest {
    private val box = HashMap<String, String>(); private var now = 5_000_000L; private val made = ArrayList<Pair<Boolean, FakeFrame>>()
    private fun model(two: Boolean = true, hidden: Boolean = false) = BrowserModel(hidden, { box[it].orEmpty() }, { k, v -> box[k] = v }, { now }, ZoneId.of("Europe/Athens"), { p -> FakeFrame(p).also { made += false to it } }, if (two) { p -> FakeFrame(p).also { made += true to it } } else null)
    private val Page.did get() = (frame as FakeFrame).did
    private fun BrowserModel.see(link: String) { load(link); shown(link) }
    private fun BrowserModel.shown(link: String, p: Page = page) { started(p, link); moved(p, link, p.back, false); finished(p, link) }
    private val shop = "https://shop.example/a"; private val bank = "https://city-bank.example/"

    @Test fun opensOnceAndComesBack() { val m = model(); m.see(shop); m.moved(m.page, shop, true, false); m.swap(on = true); assertTrue(m.page.other); assertTrue(made.last().first); assertEquals(listOf("load $shop"), m.page.did); assertEquals("a way back of the first engine is none here", false, m.page.back)
        m.shown(shop); m.swap(on = false); assertFalse(m.page.other); assertFalse(made.last().first); assertEquals("the first engine goes on where it was", "old", m.page.old); assertTrue(m.page.did.none { it.startsWith("load") })
        m.load("https://other.example/"); assertFalse(m.page.other) }
    @Test fun comesBackToWhereThePersonIsNow() { val m = model(); m.see(shop); m.swap(on = true); m.shown(shop); m.shown("https://shop.example/b"); m.swap(on = false); assertEquals("load https://shop.example/b", m.page.did.last()) }
    @Test fun backLeadsOutOfTheOther() { val m = model(); m.see(shop); m.swap(on = true); m.shown(shop); m.shown("https://shop.example/b"); m.moved(m.page, "https://shop.example/b", true, false); assertTrue(m.back(m.page)); assertTrue(m.page.other); assertEquals("back", m.page.did.last()); m.shown(shop); m.moved(m.page, shop, false, false); assertTrue(m.back(m.page)); assertFalse(m.page.other); assertEquals(shop, m.page.link) }
    @Test fun remembersTheSite() { val m = model(); m.see(bank); m.withOther(bank, true); m.load("https://www.city-bank.example/in"); assertTrue("also with www", m.page.other); m.load(shop); assertFalse(m.page.other); assertTrue(model().withOther(bank)); m.withOther(bank, false); m.load(bank); assertFalse(m.page.other) }
    @Test fun aLinkLeadsOver() { val m = model(); m.withOther(bank, true); m.see(shop); m.moved(m.page, shop, true, false); assertFalse(m.crosses(shop, m.page)); assertTrue(m.crosses(bank, m.page)); m.over(m.page, bank); assertTrue(m.page.other); assertEquals("load $bank", m.page.did.last()); m.shown(bank); assertFalse("it stays for the pages that follow", m.crosses(shop, m.page))
        assertTrue(m.back(m.page)); assertFalse(m.page.other); assertEquals("Back leads to the page before", shop, m.page.link); assertTrue(m.page.did.none { it.startsWith("load") }) }
    @Test fun goBackHoldsForAnAlwaysSite() { val m = model(); m.withOther(bank, true); m.see(bank); assertTrue(m.page.other); m.swap(on = false); assertEquals("load $bank", m.page.did.last()); assertFalse("not sent over again at once", m.crosses(bank, m.page)); m.reload(); assertFalse(m.page.other); m.load(bank); assertTrue(m.page.other) }
    @Test fun openLinksStayEncrypted() { val m = model(); m.withOther(bank, true); m.see(shop); m.over(m.page, "http://city-bank.example/"); assertEquals("load https://city-bank.example/", m.page.did.last()) }
    @Test fun survivesTheEnd() { val m = model(); m.withOther(bank, true); m.see(bank); m.see(shop); m.fresh(bank); m.shown(bank); m.store(); val n = model(); assertEquals(listOf(false, true), n.some.map { it.other }); assertEquals("a phone without it opens them anew", listOf(false, false), model(two = false).some.map { it.other }) }
    @Test fun withoutTheSecondNothingChanges() { val m = model(two = false); m.withOther(bank, true); m.see(bank); assertFalse(m.page.other); assertFalse(m.crosses(bank, m.page)); m.swap(on = true); assertFalse(m.page.other) }
    @Test fun sleepingPagesOfTheSiteToo() { val m = model(); m.withOther(bank, true); val s = m.shelf("Money", listOf(Mark("Bank", bank), Mark("Shop", shop))); m.openAll(s); assertTrue(m.page.other); m.see(m.pages.last()); m.wake(); assertFalse(m.page.other) }
    @Test fun forgettingASiteTakesItOut() { val m = model(); m.withOther(bank, true); m.forgetSite(bank); assertFalse(m.withOther(bank)) }
    @Test fun aBackupBringsThem() { val m = model(); m.withOther(bank, true); val o = m.pack(); box.clear(); val n = model(); n.unpack(o); assertTrue(n.withOther(bank)) }
    @Test fun privatePagesWriteNoSite() { val m = model(hidden = true); m.see(bank); m.withOther(bank, true); m.load(bank); assertTrue(m.page.other); assertTrue(box.isEmpty()) }
    @Test fun offersHelpAfterThreeReloads() { val m = model(two = false); m.see(shop); repeat(2) { m.reload(); now += 5_000 }; assertFalse(m.page.unwell); m.reload(); assertTrue(m.page.unwell); m.see(bank); assertFalse("another site is another matter", m.page.unwell)
        repeat(3) { m.reload(); now += 40_000 }; assertFalse("slowly is no sign", m.page.unwell); m.set { it.copy(help = false) }; repeat(4) { m.reload() }; assertFalse(m.page.unwell); assertFalse(Options.read(m.options.write()).help) }
}
