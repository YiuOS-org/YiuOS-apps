package org.yiuos.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.yiuos.shared.Safe

/** Turns the text around instead of locking it. [key] false is a phone that lost its key. */
class FakeSafe(var key: Boolean = true) : Safe { override fun close(text: String): String { if (!key) throw java.security.KeyStoreException("no key"); return "locked" + text.reversed() }; override fun open(text: String) = if (key && text.startsWith("locked")) text.removePrefix("locked").reversed() else null }

@RunWith(RobolectricTestRunner::class)
class VaultTest {
    private val box = HashMap<String, String>(); private var now = 1_800_000_000_000L; private val safe = FakeSafe()
    private fun vault() = Vault(safe, { box[it].orEmpty() }, { k, v -> box[k] = v }) { now }
    private val market = "https://market.example"; private val library = "https://login.library.example"

    @Test fun keepsThemLocked() { val v = vault(); assertTrue(v.save("$market/login?x=1", "maria.k", "Basket-Rain-88")); assertFalse(box.values.any { "Basket" in it || "maria" in it || "market" in it }); val again = vault(); assertEquals(listOf(market), again.all.map { it.site }); assertEquals("Basket-Rain-88", again.all[0].word) }
    @Test fun aNewWordTakesTheOldPlace() { val v = vault(); v.save(market, "maria", "one-old-Word-1"); now += 5; v.save(market, "maria", "one-new-Word-2"); assertEquals(1, v.all.size); assertEquals("one-new-Word-2", v.all[0].word); v.save(market, "nikos", "another-Word-3"); assertEquals(2, v.all.size) }
    @Test fun knowsWhenToAsk() { val v = vault(); assertEquals(Wants.New, v.wants(market, "maria", "Word-1-xyz")); v.save(market, "maria", "Word-1-xyz"); assertEquals(Wants.No, v.wants(market, "maria", "Word-1-xyz")); assertEquals(Wants.Change, v.wants(market, "maria", "Word-2-xyz")); assertEquals(Wants.New, v.wants(market, "nikos", "Word-2-xyz"))
        assertEquals(Wants.No, v.wants(market, "maria", Vault.DOTS)); assertEquals(Wants.No, v.wants(market, "maria", "")); assertEquals(Wants.No, v.wants("file:///x", "maria", "a")); v.never(market); assertEquals(Wants.No, v.wants(market, "new", "Word-9")); assertEquals(Wants.New, vault().wants(library, "new", "Word-9")); assertEquals(Wants.No, vault().wants(market, "new", "Word-9")); v.set(offer = false); assertEquals(Wants.No, vault().wants(library, "new", "Word-9")) }
    @Test fun aNewAccountDoesNotTakeTheOldPassword() { val v = vault(); v.save(market, "maria", "Word-1-xyz"); assertEquals("maria", v.whose(market, "")); v.save(market, "", "Word-2-xyz", apart = true); assertEquals(listOf("Word-1-xyz", "Word-2-xyz"), v.all.map { it.word }.sorted()) }
    @Test fun aWordWithoutANameIsTheSamePerson() { val v = vault(); v.save(market, "maria", "Word-1-xyz"); assertEquals(Wants.No, v.wants(market, "", "Word-1-xyz")); assertEquals(Wants.Change, v.wants(market, "", "Word-2-xyz")); v.save(market, "", "Word-2-xyz"); assertEquals(1, v.all.size); assertEquals("maria", v.all[0].name); assertEquals("Word-2-xyz", v.all[0].word) }

    @Test fun givesOnlyWhatBelongsToTheSite() { val v = vault(); v.save(market, "m", "a"); v.save(library, "l", "b"); v.save("https://notlibrary.example", "n", "c"); v.save("http://10.0.2.2:8099", "home", "d")
        assertEquals(listOf("l"), v.of("library.example").map { it.name }); assertEquals(listOf("home"), v.of("10.0.2.2").map { it.name }); assertTrue(v.of("example").isEmpty()); assertTrue(v.of("").isEmpty()); assertTrue(v.of("evil-market.example").isEmpty()); v.set(fill = false); assertTrue(v.of("market.example").isEmpty()) }
    @Test fun theOneUsedLastIsFirst() { val v = vault(); v.save(market, "a", "1"); v.save(market, "b", "2"); now += 10; v.used(v.all.first { it.name == "a" }.id); assertEquals("a", v.of("market.example")[0].name) }

    @Test fun warnsAboutWeakOnes() { val v = vault(); v.save(market, "m", "123456"); v.save(library, "l", "Orange-Kite-41"); v.save("https://uni.example", "u", "Orange-Kite-41"); v.save("https://good.example", "g", "Quiet-Shelf-07-Rain"); fun of(n: String) = v.weak(v.all.first { it.name == n })
        assertEquals("Easy to guess", of("m")); assertEquals("Also used at uni.example", of("l")); assertEquals("Also used at login.library.example", of("u")); assertNull(of("g")); assertEquals(3, v.weak); v.set(warn = false); assertNull(of("m")); assertEquals(0, v.weak) }
    @Test fun whatIsEasyToGuess() { for (w in listOf("password", "Password1", "qwerty123", "aaaaaaaaaaaa", "abc123", "kostas1", "12345678901")) assertTrue(w, Vault.easy(w)); for (w in listOf("Orange-Kite-41", "correct horse battery staple", "xK9#mQ2$")) assertFalse(w, Vault.easy(w)) }
    @Test fun makesStrongOnes() { val all = List(200) { Vault.strong() }; assertEquals(200, all.toSet().size); for (w in all) { assertFalse(Vault.easy(w)); assertTrue(w.length in 18..24 && w.any { it.isDigit() } && w.any { it.isUpperCase() } && w.any { it.isLowerCase() } && '-' in w); assertTrue(w.none { it in "0O1lI" }) } }

    @Test fun changesAndDeletes() { val v = vault(); v.save(market, "m", "a"); val e = v.all[0]; assertTrue(v.put(e.copy(name = "maria", word = "b"))); assertEquals("maria", vault().all[0].name); v.drop(e.id); assertTrue(vault().all.isEmpty()); v.put(e); assertEquals(1, vault().all.size); assertEquals(listOf(e.id), v.find("mark").map { it.id }); assertTrue(v.find("zzz").isEmpty()) }
    @Test fun readsAnAddressThatWasTyped() { assertEquals("https://market.example", Vault.site("market.example/login")); assertEquals("http://10.0.2.2:8099", Vault.site("http://10.0.2.2:8099/t/")); assertEquals("https://market.example", Vault.site("https://user:pw@Market.example:443/x")); assertNull(Vault.site("not an address")); assertNull(Vault.site("android://abc@com.app/")) }

    @Test fun bringsThemIn() { val v = vault(); v.save(market, "maria", "same")
        val chrome = "name,url,username,password,note\r\nmarket.example,https://market.example/login,maria,same,\r\nUni,https://uni.example/,\"kal, m\",\"a\"\"b,c\nd\",\"my, note\"\r\nApp,android://hash@com.app/,x,y,\r\n"; assertEquals(1, v.bring(chrome)); assertEquals("a\"b,c\nd", v.all.first { it.site == "https://uni.example" }.word); assertEquals("kal, m", v.all.first { it.site == "https://uni.example" }.name)
        val fox = "\"url\",\"username\",\"password\",\"httpRealm\",\"formActionOrigin\",\"guid\"\n\"https://fox.example\",\"f\",\"w1\",,\"https://fox.example\",\"{1}\"\n"; assertEquals(1, v.bring(fox))
        val warden = "folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp\n,,login,Bank,,,0,\"https://bank.example/a,https://b.example\",b,w2,\n,,note,Secret,hello,,0,,,,\n"; assertEquals(1, v.bring(warden)); assertEquals("Bank", v.all.first { it.word == "w2" }.shown)
        assertEquals(0, v.bring("hello")); assertEquals(0, v.bring("")); assertEquals(0, v.bring(chrome)); assertEquals(4, vault().all.size) }
    @Test fun aNewerWordOnThePhoneStays() { val v = vault(); v.save(market, "maria", "new"); assertEquals(0, v.bring("url,username,password\nhttps://market.example,maria,old\n")); assertEquals("new", v.all[0].word) }

    @Test fun neverWritesOverWhatItCannotRead() { vault().save(market, "m", "a"); val was = box["vault"]; safe.key = false; val v = vault(); assertTrue(v.lost); assertTrue(v.all.isEmpty()); assertFalse(v.save(library, "l", "b")); assertEquals(was, box["vault"]); assertEquals(Wants.No, v.wants(library, "l", "b"))
        safe.key = true; v.again(); assertFalse(v.lost); assertEquals(1, v.all.size); safe.key = false; val w = vault(); safe.key = true; w.anew(); assertFalse(w.lost); assertTrue(w.save(library, "l", "b")); assertEquals(1, vault().all.size) }
    @Test fun saysIfItCouldNotLock() { val v = vault(); safe.key = false; assertFalse(v.save(market, "m", "a")); assertTrue(v.all.isEmpty()); assertNull(box["vault"]) }

    @Test fun addressForForms() { val v = vault(); assertNull(v.person); v.me(Person("Maria K", "Odos 5", "84300", "Naxos", "Greece", "+302285012345", "m@example.org")); val p = vault().person!!; assertEquals("GR", p.code); assertEquals("GR", p.copy(country = "Ελλάδα").code); assertEquals("DE", p.copy(country = "de").code); assertEquals("", p.copy(country = "Nowhere").code); assertNotNull(p); v.me(Person()); assertNull(vault().person) }
}
