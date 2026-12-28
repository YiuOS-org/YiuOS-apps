package org.yiuos.camera

import android.app.Application
import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class LogicTest {
    private fun read(text: String) = Codes.understand(text)
    @Test fun aLinkShowsWhereItGoes() { val it = read("https://taverna-avra.example/menu?table=7"); assertEquals(Kind.Page, it.kind); assertEquals("taverna-avra.example", it.title); assertEquals("https://taverna-avra.example/menu?table=7", it.whole); assertEquals("Encrypted, but check that you know this name", it.note); assertFalse(it.careful) }
    @Test fun anOpenLinkIsToldSo() { val it = read("HTTP://shop.example"); assertEquals("shop.example", it.title); assertTrue(it.careful); assertTrue("Not encrypted" in it.note) }
    @Test fun tricksAreTold() {
        assertTrue(read("https://google.com@evil.example/login").let { it.title == "evil.example" && it.careful }); assertTrue(read("https://192.168.1.4/x").careful); assertTrue(read("https://xn--pple-43d.example").careful); assertTrue(read("https://bank.example%2fok@evil.example").title == "evil.example")
        assertTrue(read("https://good.example\\@evil.example/").careful); assertTrue(read("https://аpple.example").careful)
    }
    @Test fun aNameWithoutHttpsIsAPageToo() { assertEquals("https://www.example.org/a", read("www.example.org/a").whole) }
    @Test fun wifi() { val it = read("WIFI:T:WPA;S:Kafe\\;neio;P:se\\:cret;H:true;;"); assertEquals(Kind.Wifi, it.kind); assertEquals("Kafe;neio", it.title); assertEquals("se:cret", it.parts["password"]); assertEquals("true", it.parts["hidden"]); assertEquals("WPA", it.parts["type"]); assertTrue(read("WIFI:S:Free;;").careful) }
    @Test fun contact() { val it = read("BEGIN:VCARD\r\nVERSION:3.0\r\nN:Papadopoulou;Maria\r\nFN:Maria Papadopoulou\r\nTEL;TYPE=CELL:+30 690 000 0000\r\nEMAIL:maria@example.org\r\nORG:Avra\r\nEND:VCARD"); assertEquals(Kind.Contact, it.kind); assertEquals("Maria Papadopoulou", it.title); assertEquals("+30 690 000 0000", it.parts["phone"]); assertEquals("maria@example.org", it.parts["email"]); assertEquals("Nikos Vlahos", read("MECARD:N:Vlahos,Nikos;TEL:2101234;;").title) }
    @Test fun others() { assertEquals(Kind.Call, read("tel:+302101234567").kind); assertEquals("+302101234567", read("tel:+302101234567").title); assertEquals(Kind.Mail, read("mailto:a@b.example?subject=Hi").kind); assertEquals("a@b.example", read("mailto:a@b.example?subject=Hi").title); read("SMSTO:123:Hello there").let { assertEquals(Kind.Message, it.kind); assertEquals("123", it.title); assertEquals("Hello there", it.parts["text"]) }; assertEquals(Kind.Place, read("geo:37.98,23.72?q=x").kind); assertEquals(Kind.Text, read("Just words. And more").kind); assertEquals(Kind.Text, read("javascript:alert(1)").kind); assertEquals(Kind.Text, read("intent://x#Intent;end").kind) }
    @Test fun event() { val it = read("BEGIN:VEVENT\nSUMMARY:Concert\nLOCATION:Athens\nDTSTART:20270103T190000Z\nDTEND:20270103T210000Z\nEND:VEVENT"); assertEquals(Kind.Event, it.kind); assertEquals("Concert", it.title); assertEquals("1799002800000", it.parts["start"]) }
    @Test fun readsACodeFromTheCamera() {
        val matrix = com.google.zxing.qrcode.QRCodeWriter().encode("https://example.org", com.google.zxing.BarcodeFormat.QR_CODE, 200, 200); val w = 640; val h = 480; val light = ByteArray(w * h) { -1 }; for (y in 0 until 200) for (x in 0 until 200) if (matrix[x, y]) light[(y + 140) * w + x + 220] = 10
        assertEquals("https://example.org", Codes.read(light, w, h, w)); assertNull(Codes.read(ByteArray(w * h) { 100 }, w, h, w))
    }

    @Test fun optionsAreKept() { val o = Options(shape = Shape.Wide, size = 2160, keys = Keys.Zoom, place = true, lines = false, first = "document"); assertEquals(o, Options.from(o.text())); assertEquals(Options(), Options.from("")); assertEquals(Options(), Options.from("{broken")) }
    @Test fun saysTheTimeOfAShot() { assertEquals("1/125 s", Pro.time(1_000_000_000L / 125)); assertEquals("4 s", Pro.time(4_000_000_000L)); assertEquals("0.5 s", Pro.time(500_000_000L)); assertEquals("1/30 s", Pro.time(33_000_000L)) }
    @Test fun onlyTimesThePhoneCanDo() { val all = Pro.times(100_000L..300_000_000L); assertTrue(all.first() >= 100_000 && all.last() <= 300_000_000); assertEquals("1/4 s", Pro.time(all.last())) }
    @Test fun saysHowFar() { assertEquals("Far", Pro.focus(0f)); assertEquals("50 cm", Pro.focus(2f)); assertEquals("2 m", Pro.focus(.5f)) }
    @Test fun countsWhatStillFits() { assertEquals("18 GB, about 4,200 photos", Room.say(18_000_000_000, 4_285_000)); assertEquals("Almost full", Room.say(40_000_000, 4_000_000)) }
    @Test fun crookedOnlyWhenNearlyStraight() { assertNull(Level.say(0f, 9.8f, 0f)); assertEquals(5, Level.say(.86f, 9.77f, 0f)); assertEquals(-5, Level.say(-.86f, 9.77f, 0f)); assertNull("lies on the table", Level.say(.1f, .3f, 9.8f)); assertNull("held on purpose", Level.say(6f, 7f, 0f)); assertEquals(4, Level.say(9.78f, -.7f, 0f)) }
    @Test fun lapseTimes() { assertEquals("12 s of video", Lapse.say(360)); assertEquals("0 s of video", Lapse.say(3)) }
}
