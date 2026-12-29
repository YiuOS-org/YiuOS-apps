package org.yiuos.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class) @org.robolectric.annotation.Config(application = android.app.Application::class, qualifiers = "el")
class SiteTest {
    private val box = HashMap<String, String>(); private val a = "https://news.a.gr/x"
    private fun model(hidden: Boolean = false) = BrowserModel(hidden, { box[it].orEmpty() }, { k, v -> box[k] = v }, { 5000L }, ZoneId.of("Europe/Athens"), ::FakeFrame)
    private fun BrowserModel.visit(link: String) { load(link); started(page, link); finished(page, link) }; private val BrowserModel.did get() = (page.frame as FakeFrame).did

    @Test fun aSiteKeepsItsRights() { val m = model(); m.visit(a); assertEquals(Here(), m.here(a)); m.here(a) { it.copy(place = May.No, cam = May.Yes, play = Plays.Yes, size = Size.Huge) }; val n = model(); val h = n.here("https://a.gr/"); assertEquals(May.No, h.place); assertEquals(May.Yes, h.cam); assertEquals(Plays.Yes, h.play); assertEquals(Size.Huge, h.size); assertEquals(Here(), n.here("https://b.gr/")); m.here(a) { Here() }; assertFalse("a.gr" in box["rules"]!!) }
    @Test fun aForgottenSiteForgetsItsRights() { val m = model(); m.visit(a); m.here(a) { it.copy(cam = May.Yes) }; m.forgetSite(a); assertEquals(Here(), model().here(a)) }
    @Test fun rightsOfPrivatePagesAreNotWritten() { val m = model(true); m.visit(a); m.here(a) { it.copy(cam = May.Yes) }; assertEquals(May.Yes, m.here(a).cam); assertTrue(box["rules"] == null) }
    @Test fun alwaysLikeAComputer() { val m = model(); m.visit(a); m.here(a) { it.copy(computer = true) }; assertTrue(m.wide(m.page)); assertEquals("reload", m.did.last()); assertFalse(m.wide(m.page, "https://b.gr/")); m.computer(); assertFalse(m.wide(m.page)); assertFalse(m.here(a).computer); m.computer(); assertTrue(m.wide(m.page, "https://b.gr/")) }
    @Test fun offersToTranslate() { val m = model(); assertEquals("el", m.speaks); m.visit(a); m.tongue(m.page, "el-GR", true); assertFalse(m.page.offer); m.visit("https://b.de/"); m.tongue(m.page, "de-AT", true); assertTrue(m.page.offer); m.translate(m.page, "de", "el"); assertFalse(m.page.offer); assertEquals("translate de el", m.did.last()); assertEquals(Spoken.Yes, m.page.spoken); m.original(m.page); assertEquals("original", m.did.last()); assertEquals(Spoken.No, m.page.spoken); m.visit("https://b.de/2"); m.tongue(m.page, "de", false); assertFalse(m.page.offer) }
    @Test fun alwaysAndNever() { val m = model(); m.always("de", true); m.visit("https://b.de/"); m.tongue(m.page, "de", true); assertEquals(Spoken.Yes, m.page.spoken); m.never("de"); assertTrue(model().options.always.isEmpty()); m.visit("https://b.de/2"); m.tongue(m.page, "de", true); assertFalse(m.page.offer); assertEquals(Spoken.No, m.page.spoken); m.set { it.copy(offer = false) }; m.visit("https://f.fr/"); m.tongue(m.page, "fr", true); assertFalse(m.page.offer) }
    @Test fun saysWhenItCannotTranslate() { val m = model(); m.visit("https://b.de/"); (m.page.frame as FakeFrame).wrong = "No"; m.translate(m.page, "de", "el"); assertEquals(Spoken.No, m.page.spoken); assertEquals("No", m.said!!.first) }
    @Test fun whoVouches() { assertEquals("Let's Encrypt", voucher("CN=R11,O=Let's Encrypt,C=US")); assertEquals("DigiCert Inc", voucher("CN=X\\, O\\=no,OU=www,O=DigiCert Inc,C=US")); assertEquals("A, B", voucher("O=A\\, B,C=US")); assertEquals("", voucher("CN=self")) }
    @Test fun languagesHaveEnglishNames() { assertEquals("Greek", Tongue.name("el")); assertEquals("German", Tongue.name("de")) }
    @Test fun nothingIsFetchedByItselfOnAPaidLine() { val m = model(); m.always("de", true); m.visit("https://b.de/"); (m.page.frame as FakeFrame).wrong = ""; m.tongue(m.page, "de", true); assertTrue(m.page.offer); assertEquals(Spoken.No, m.page.spoken); assertTrue(m.said == null) }
    @Test fun aRoughPlaceIsEnough() { val fine = "android.permission.ACCESS_FINE_LOCATION"; val rough = "android.permission.ACCESS_COARSE_LOCATION"; assertTrue(enough(listOf(rough, fine)) { it == rough }); assertFalse(enough(listOf(rough, fine)) { false }); assertFalse(enough(listOf("android.permission.CAMERA", "android.permission.RECORD_AUDIO")) { it.endsWith("CAMERA") }); assertFalse(enough(listOf("android.permission.CAMERA", rough)) { it == rough }) }
}
