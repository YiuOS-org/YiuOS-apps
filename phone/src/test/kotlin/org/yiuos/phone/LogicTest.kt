package org.yiuos.phone

import org.yiuos.shared.Line
import org.yiuos.shared.Person
import org.yiuos.shared.Cards
import org.yiuos.shared.twice
import org.yiuos.shared.Qr
import org.yiuos.shared.Keys
import org.yiuos.shared.Numbers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class LogicTest {
    @Test fun knowsTheSameNumber() {
        assertEquals("+306955550146", Numbers.clean("+30 (69) 5555-0146")); assertEquals("*123#", Numbers.clean("*123#"))
        for (other in listOf("6955550146", "+30 69 5555 0146", "0030 6955550146")) assertTrue(other, Numbers.same("69 5555 0146", other, "30"))
        assertTrue(Numbers.same("0171 555 0101", "+49 171 5550101", "49")); assertFalse(Numbers.same("6955550146", "+49 6955550146", "30")); assertFalse(Numbers.same("", "", "30")); assertFalse(Numbers.same("112", "+30112", "30"))
        assertTrue(Numbers.foreign("+44 20 5555 0101", "30")); assertTrue(Numbers.foreign("004420555501", "30")); assertFalse(Numbers.foreign("2155550199", "30")); assertFalse(Numbers.foreign("+302155550199", "30")); assertFalse(Numbers.foreign("+44", ""))
        assertEquals("69 5555 0146", Numbers.nice("6955550146", "30")); assertEquals("+30 69 5555 0146", Numbers.nice("+306955550146", "30")); assertEquals("+357 99 555501", Numbers.nice("+35799555501", "30")); assertEquals("112", Numbers.nice("112", "30")); assertEquals("*123#", Numbers.nice("*123#", "30"))
        assertEquals("30", Numbers.code("gr")); assertEquals("", Numbers.code(""))
    }

    @Test fun findsNamesOnTheKeypad() {
        assertEquals(0..1, Keys.find("Eleni", "35")); assertEquals(0..3, Keys.find("Ελένη", "3536")); assertEquals(6..8, Keys.find("Maria Papa", "727")); assertEquals(0..7, Keys.find("Eleni Pa", "3536472")); assertEquals(0..3, Keys.find("José", "5673"))
        assertNull(Keys.find("Eleni", "53")); assertNull(Keys.find("Eleni", "")); assertNull(Keys.find("Eleni", "3*")); assertNull(Keys.find("Eleni", "3536499"))
    }

    @Test fun stopsUnwantedCalls() {
        val sellers = setOf("+302155550199")
        fun ask(number: String, rules: Rules = Rules(), known: Boolean = false) = Guard.decide(number, known, rules, sellers, "30")
        assertEquals(Verdict.Ring, ask("2155550101")); assertEquals(Verdict.Stop, ask("21 5555 0199")); assertEquals(Verdict.Ring, ask("2155550199", Rules(sellers = false))); assertEquals(Verdict.Ring, ask("2155550199", known = true))
        assertEquals(Verdict.Ring, ask("")); assertEquals(Verdict.Stop, ask("", Rules(hidden = true))); assertEquals(Verdict.Quiet, ask("", Rules(rest = Rest.Quiet)))
        assertEquals(Verdict.Stop, ask("+4420555501", Rules(foreign = true))); assertEquals(Verdict.Ring, ask("+4420555501", Rules(foreign = true), true)); assertEquals(Verdict.Ring, ask("2155550101", Rules(foreign = true)))
        val list = Rules(list = listOf("+30 69 5555 0121", "801*")); assertEquals(Verdict.Stop, ask("6955550121", list, true)); assertEquals(Verdict.Stop, ask("8015550100", list)); assertEquals(Verdict.Stop, ask("+308015550100", list)); assertEquals(Verdict.Ring, ask("2108015550", list))
        assertEquals(Verdict.Quiet, ask("2155550101", Rules(rest = Rest.Quiet))); assertEquals(Verdict.Stop, ask("2155550101", Rules(rest = Rest.Stop))); assertEquals(Verdict.Ring, ask("2155550101", Rules(rest = Rest.Stop), true))
        assertFalse(Guard.blocked("2155550101", listOf("*"), "30"))
        val rules = Rules(true, true, Rest.Quiet, false, listOf("1", "2*")); assertEquals(rules, Rules.load(rules.json()))
    }

    @Test fun groupsCalls() {
        val zone = ZoneId.of("Europe/Athens"); fun at(time: String) = ZonedDateTime.parse("${time}:00+02:00").toInstant().toEpochMilli()
        val rows = Recents.rows(listOf(Call(1, "6955550112", Way.Missed, at("2026-12-26T08:40")), Call(2, "+306955550112", Way.Missed, at("2026-12-26T08:39")), Call(3, "6955550112", Way.In, at("2026-12-26T08:30")), Call(4, "", Way.In, at("2026-12-26T00:01")), Call(5, "", Way.In, at("2026-12-25T23:59"))), zone, "30")
        assertEquals(listOf(listOf(2, 1, 1), listOf(1)), rows.map { it.second.map { row -> row.calls.size } })
    }

    @Test fun findsDoublePeople() {
        fun one(id: Long, name: String, vararg numbers: String) = Person(id, name = name, numbers = numbers.map { Line(it) })
        val people = listOf(one(1, "Eleni P", "6955550146"), one(2, "eleni p"), one(3, "Papa Yannis", "2101"), one(4, "Yannis Papa"), one(5, "Dad", "2155550170"), one(6, "Mum", "2155550170"), one(7, "Nikos", "6955550158"), one(8, "Nikos Garage", "+306955550158"), one(9, "", "1"), one(10, "", "2"))
        assertEquals(setOf(setOf(1L, 2L), setOf(3L, 4L), setOf(7L, 8L)), twice(people, "30").map { all -> all.map { it.id }.toSet() }.toSet())
    }

    @Test fun writesAndReadsContactFiles() {
        val people = listOf(Person(name = "Ελένη, Παπά; του Γιώργου \\ και μια πολύ μεγάλη λέξη στο τέλος 🎂", numbers = listOf(Line("+306955550146"), Line("2155550104", "Work")), mails = listOf(Line("e@example.com", "Home")), address = "Aegean 12, Athens", birthday = "--06-03", nameDay = "--05-21", site = "https://example.com/a?b=1", note = "Nuts\nand; more", groups = listOf("Friends"), star = true), Person(name = "Dad", birthday = "1960-02-29"))
        val file = Cards.write(people); assertEquals(people, Cards.read(file)); assertTrue(file.split("\r\n").all { it.toByteArray().size <= 75 })
        val old = Cards.read("BEGIN:VCARD\nVERSION:2.1\nN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:;=CE=95=CE=\n=BB;;;\nTEL;CELL:69 5555 0146\nitem1.TEL;type=WORK;type=pref:21-5555\nBDAY:19900603\nEND:VCARD\nBEGIN:VCARD\nEND:VCARD\nTEL:1\n")
        assertEquals(1, old.size); assertEquals("Ελ", old[0].name); assertEquals(listOf(Line("6955550146"), Line("215555", "Work")), old[0].numbers); assertEquals("1990-06-03", old[0].birthday); assertEquals("", Cards.day("1990-02-30"))
    }

    @Test fun drawsQrCodes() {
        for ((at, text) in listOf("A", "BEGIN:VCARD\r\nFN:Ελένη\r\nTEL:+306955550146\r\nEND:VCARD\r\n", "https://example.com/" + "a".repeat(300)).withIndex()) {
            val code = Qr.make(text)!!; java.io.File("build/qr-$at.txt").writeText(code.joinToString("\n") { row -> row.joinToString("") { if (it) "1" else "0" } }); java.io.File("build/qr-$at.said").writeText(text)
        }
        assertEquals(21, Qr.make("A")!!.size); assertNull(Qr.make("a".repeat(5000)))
    }
}
