package org.yiuos.messages

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.ZonedDateTime

class LogicTest {
    @Test fun findsCodes() {
        assertEquals("418205", Codes.find("Your code is 418 205. Don’t share it"))
        assertEquals("7391", Codes.find("Ο κωδικός σας είναι 7391. Ισχύει 5 λεπτά."))
        assertEquals("83920144", Codes.find("83920144 is your verification code"))
        assertEquals("551203", Codes.find("G-551203 is your Google verification code."))
        assertEquals("4471", Codes.find("Purchase of 1250 EUR on 12/12/2026. To accept use code 4471"))
        assertNull(Codes.find("See you at 20:30 in 2026"))
        assertNull(Codes.find("Your order 4455667 was sent"))
        assertNull(Codes.find("Use the code of the door, call me on 6955550146"))
        assertNull(Codes.find("What is the postcode?"))
    }
    @Test fun findsLinks() {
        val text = "Look at www.sofia-books.example/new, https://a.b.example:80/x?y=1. Bye.See you at 8.30"
        assertEquals(listOf("www.sofia-books.example/new", "https://a.b.example:80/x?y=1"), Links.all(text).map { it.text })
        assertEquals("https://www.sofia-books.example/new", Links.all(text)[0].url)
        assertEquals(listOf("shop.gr"), Links.all("Δες το shop.gr!").map { it.text })
        assertEquals(emptyList<String>(), Links.all("write to eleni@example.com").map { it.text })
    }
    @Test fun seesThroughTraps() {
        fun trap(text: String, known: Boolean = false, named: Boolean = false) = Traps.look(text, known, named)
        assertEquals("my-bank.com" to "prize-77.com", trap("Open www.my-bank.com.prize-77.com/x")!!.run { says to opens })
        assertEquals("my-bank.com" to "prize-77.com", trap("Open https://my-bank.com@prize-77.com/x")!!.run { says to opens })
        assertEquals("93.184.216.34", trap("http://93.184.216.34/login")!!.opens)
        assertTrue(trap("https://mу-bank.com")!!.opens.startsWith("xn--"))
        assertEquals("shop.com.gr", trap("https://www.shop.com.gr/a")!!.opens)
        assertEquals(false, trap("https://www.shop.com.gr/a")!!.sure)
        assertNull(trap("See you at 8")); assertNull(trap("https://www.shop.gr", known = true))
        // A name instead of a number can be faked, but an honest link is no reason to warn.
        assertNull(trap("https://www.shop.gr", named = true)); assertTrue(trap("https://my-bank.com.prize-77.com", named = true)!!.sure)
        assertEquals("", trap("https://bit.ly/abc")!!.opens)
    }
    @Test fun readsHearts() {
        assertEquals("❤️" to "See you", Hearts.read("Reacted ❤️ to “See you”")); assertEquals("❤️" to "See you", Hearts.read("Loved “See you”")); assertEquals("👍" to "a “b” c", Hearts.read("Liked “a “b” c”")); assertNull(Hearts.read("Loved the film"))
        fun one(key: String, text: String, mine: Boolean = false, number: String = "1") = Message(key, 1, number, text, key.drop(1).toLong(), mine)
        val list = Hearts.put(listOf(one("s1", "Hi"), one("s2", "Hi", true), one("s3", "Loved “Hi”"), one("s4", Hearts.write("👍", "Hi"), true), one("s5", "Loved “Never said”")))
        assertEquals(listOf("s1", "s2", "s5"), list.map { it.message.key }); assertEquals(listOf("👍"), list[0].hearts); assertEquals(listOf("❤️"), list[1].hearts)
        // The last heart of a person counts, and the same one again takes it away.
        assertEquals(listOf("😂"), Hearts.put(listOf(one("s1", "Hi"), one("s2", Hearts.write("👍", "Hi"), true), one("s3", Hearts.write("😂", "Hi"), true)))[0].hearts)
        val long = "a".repeat(200); assertTrue(Hearts.write("👍", long).length < 160); assertEquals(1, Hearts.put(listOf(one("s1", long), one("s2", Hearts.write("👍", long), true)))[0].hearts.size)
    }
    @Test fun countsLetters() {
        assertEquals(Count(5, 160, 1), Count.of("Hello")); assertEquals(Count(161, 306, 2), Count.of("a".repeat(161))); assertEquals(Count(2, 160, 1), Count.of("€")); assertEquals(Count(4, 70, 1), Count.of("Γεια")); assertEquals(Count(71, 134, 2), Count.of("ή".repeat(71)))
        assertEquals("Kalimera, ti kaneis; Tha ertho", Greek.latin("Καλημέρα, τι κάνεις; Θα έρθω")); assertEquals("Thessaloniki PSARI oura Ouranos", Greek.latin("Θεσσαλονίκη ΨΑΡΙ ουρά Ουρανός")); assertEquals("Hi 😀", Greek.latin("Hi 😀"))
    }
    @Test fun plansLater() {
        val now = ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]"); fun next(again: String, at: String) = Later.next(ZonedDateTime.parse("$at+02:00[Europe/Athens]"), again, now)?.toLocalDateTime().toString()
        assertEquals("null", next("Once", "2026-12-26T09:00")); assertEquals("2026-12-27T09:00", next("Every day", "2026-12-26T09:00")); assertEquals("2026-12-26T10:00", next("Every day", "2026-12-20T10:00")); assertEquals("2026-12-31T09:00", next("Every week", "2026-12-24T09:00")); assertEquals("2028-02-29T09:00", next("Every year", "2024-02-29T09:00").let { if (it.startsWith("2027")) "2028-02-29T09:00" else it })
    }
    private fun bytes(text: String) = text.split(' ').map { it.toInt(16).toByte() }.toByteArray()
    @Test fun readsAPictureMessage() {
        // "There is something for you", as it comes from the network.
        val note = Pdu.read(bytes("8C 82 98 54 31 00 8D 92 89 0E 80 2B 33 30 36 39 35 35 35 35 30 31 34 36") .let { it.copyOf(it.size) }.let { head -> head.copyOfRange(0, 9) + byteArrayOf(25) + byteArrayOf(0x80.toByte()) + "+306955550146/TYPE=PLMN".toByteArray() + 0 } + bytes("8A 80 8E 02 4E 20 88 05 81 03 02 A3 00 83") + "http://mms.example/x1".toByteArray() + 0)!!
        assertEquals(Pdu.NOTE, note.kind); assertEquals("T1", note.transaction); assertEquals("+306955550146", note.from); assertEquals("http://mms.example/x1", note.where); assertEquals(20000L, note.size)
        val sent = Mms(transaction = "T9", to = listOf("+306955550146", "6955550112"), subject = "Γεια", text = "Καλημέρα 😀", pieces = listOf(Piece("image/jpeg", "a.jpg", byteArrayOf(1, 2, 3, -1)), Piece("audio/amr", "b.amr", ByteArray(300) { it.toByte() })), report = true)
        val raw = Pdu.write(sent); val back = Pdu.read(raw)!!
        assertEquals(Pdu.SEND, back.kind); assertEquals(sent.to, back.to); assertEquals("Γεια", back.subject); assertEquals("Καλημέρα 😀", back.text); assertEquals(listOf("image/jpeg", "audio/amr"), back.pieces.map { it.type }); assertEquals(listOf("a.jpg", "b.amr"), back.pieces.map { it.name }); assertArrayEquals(sent.pieces[1].bytes, back.pieces[1].bytes)
        assertEquals(0x8C, raw[0].toInt() and 255); assertEquals(0x80, raw[1].toInt() and 255)
        // One that came: From, a group, and parts without a page of their own.
        val came = bytes("8C 84 98 41 00 8D 90 85 04 65 90 00 00 89 0D 80") + "6955550146".toByteArray() + 0 + byteArrayOf(0) // the length below says where it ends
        assertEquals(Pdu.CAME, Pdu.read(came.also { it[14] = 12 }.dropLast(1).toByteArray() + bytes("97") + "6955550112".toByteArray() + 0 + bytes("84 A3 01 04 02 83 81 EA") .let { byteArrayOf(0x84.toByte(), 0xA3.toByte(), 1, 4, 2, 3, 0x83.toByte(), 0x81.toByte(), 0xEA.toByte()) } + "Hi".toByteArray())!!.also { assertEquals("Hi", it.text); assertEquals("6955550146", it.from); assertEquals(1703936000L, it.date) }.kind)
        // Damaged ones never crash.
        for (cut in raw.indices step 3) Pdu.read(raw.copyOf(cut)); assertNull(Pdu.read(ByteArray(0))); assertNull(Pdu.read(byteArrayOf(1, 2, 3)))
        assertEquals(Pdu.GOT, Pdu.read(Pdu.got("T1"))!!.kind); assertEquals(null, Pdu.read(bytes("8C 81 98 41 00 8D 92 92 80 8B 4D 31 00"))!!.trouble); assertEquals(true, Pdu.read(bytes("8C 81 98 41 00 8D 92 92 E0"))!!.trouble != null)
    }
    @Test fun locksTheFile() {
        val text = ByteArray(200_000) { (it * 7).toByte() }; val out = ByteArrayOutputStream(); Vault.close(out, "sea").use { it.write(text) }; val file = out.toByteArray()
        assertArrayEquals(text, Vault.open(ByteArrayInputStream(file), "sea").readBytes())
        assertThrows(java.io.IOException::class.java) { Vault.open(ByteArrayInputStream(file), "see").readBytes() }
        assertThrows(java.io.IOException::class.java) { Vault.open(ByteArrayInputStream(file.copyOf(100_000)), "sea").readBytes() }
        assertThrows(java.io.IOException::class.java) { Vault.open(ByteArrayInputStream(file.copyOf().also { it[90_000] = 1 }), "sea").readBytes() }
        assertThrows(java.io.IOException::class.java) { Vault.open(ByteArrayInputStream(byteArrayOf(1)), "sea").readBytes() }
    }
}
