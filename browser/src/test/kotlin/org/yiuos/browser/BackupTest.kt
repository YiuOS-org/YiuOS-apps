package org.yiuos.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class) @org.robolectric.annotation.Config(application = android.app.Application::class)
class BackupTest {
    private class Phone { val box = HashMap<String, String>(); val model = BrowserModel(false, { box[it].orEmpty() }, { k, v -> box[k] = v }, { 5000L }, ZoneId.of("Europe/Athens"), ::FakeFrame); val vault = Vault(FakeSafe(), { box[it].orEmpty() }, { k, v -> box[k] = v }, { 5000L }) }
    private fun file(p: Phone, all: Boolean = true) = ByteArrayOutputStream().also { Backup.write(it, "sea and sun", p.model, if (all) p.vault else null) }.toByteArray()

    @Test fun movesToANewPhone() { val a = Phone(); a.model.set { it.copy(size = Size.Big, dns = Dns.Quad) }; a.model.site("News", "https://news.gr/"); a.model.shelf("Trip", listOf(Mark("Naxos", "https://naxos.gr/"))); a.model.here("https://x.gr/") { it.copy(cam = May.Yes) }; a.vault.save("https://a.gr", "maria", "Secret-word-1"); a.vault.me(Person("Maria"))
        val f = file(a); assertFalse(f.decodeToString().contains("Secret")); val o = Backup.read(f.inputStream(), "sea and sun"); val b = Phone(); b.model.shelf("Trip", listOf(Mark("Paros", "https://paros.gr/"))); b.model.unpack(o.getJSONObject("model")); assertEquals(1, b.vault.unpack(o.getJSONObject("vault")))
        assertEquals(a.model.options, b.model.options); assertEquals("https://news.gr/", b.model.sites.last().link); assertEquals(2, b.model.shelves.single().marks.size); assertEquals(May.Yes, b.model.here("https://x.gr/").cam); assertEquals("Secret-word-1", b.vault.all.single().word); assertEquals("Maria", b.vault.person!!.name); assertEquals(0, b.vault.unpack(o.getJSONObject("vault"))); assertEquals(1, b.vault.all.size) }
    @Test fun aWrongPasswordOpensNothing() { val f = file(Phone(), false); assertThrows(IOException::class.java) { Backup.read(f.inputStream(), "wrong") }; assertThrows(IOException::class.java) { Backup.read("hello".byteInputStream(), "sea and sun") } }
    @Test fun writesAllOfItOut() { val out = ByteArrayOutputStream(); Backup.write(out.buffered(), "sea and sun", Phone().model, null); assertEquals(true, Backup.read(out.toByteArray().inputStream(), "sea and sun").has("model")) }
}
