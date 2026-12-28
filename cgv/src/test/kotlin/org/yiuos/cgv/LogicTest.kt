package org.yiuos.cgv

import org.junit.Assert.*
import org.junit.Test

class LogicTest {
    @Test fun geckoOpensPagesUntilThereIsAReason() {
        val c = Choice(); assertEquals(Engine.Gecko, c.of("news.example"))
        c.choose("news.example", Engine.Chromium); assertEquals(Engine.Chromium, c.of("news.example")); assertEquals("only that site", Engine.Gecko, c.of("other.example")); assertEquals("not its neighbour", Engine.Gecko, c.of("badnews.example"))
        c.choose("news.example", null); assertEquals(Engine.Gecko, c.of("news.example"))
    }
    @Test fun aSiteThatBreaksAnEngineTwiceGetsTheOther() {
        val c = Choice(); c.crashed("a.example", Engine.Gecko); assertEquals("once can happen", Engine.Gecko, c.of("a.example")); c.crashed("a.example", Engine.Gecko); assertEquals(Engine.Chromium, c.of("a.example"))
        c.crashed("a.example", Engine.Chromium); c.crashed("a.example", Engine.Chromium); assertEquals("both fail: the usual one", Engine.Gecko, c.of("a.example"))
        c.choose("b.example", Engine.Gecko); repeat(3) { c.crashed("b.example", Engine.Gecko) }; assertEquals("what the person chose stays", Engine.Gecko, c.of("b.example"))
    }
    @Test fun remembersTheChoice() {
        val c = Choice(); c.choose("a.example", Engine.Chromium); repeat(2) { c.crashed("b.example", Engine.Gecko) }
        val again = Choice(c.text()); assertEquals(Engine.Chromium, again.of("a.example")); assertEquals(Engine.Chromium, again.of("b.example")); assertEquals(Engine.Gecko, Choice("rubbish\n\u0000\t\t").of("a.example"))
    }
    @Test fun bothEnginesStartEquallyOften() {
        val r = Race.plan(listOf("https://a.example", "https://b.example"), 4); assertEquals(16, r.size)
        for (e in Engine.entries) { assertEquals(8, r.count { it.engine == e }); assertEquals("first as often as second", 4, r.filterIndexed { i, _ -> i % 2 == 0 }.count { it.engine == e }) }
        assertTrue(r.chunked(2).all { (x, y) -> x.link == y.link && x.engine != y.engine })
    }
    @Test fun judgesByTheMiddleAndNotByLuck() {
        assertEquals(300L, Race.middle(listOf(9000, 100, 300))); assertEquals(200L, Race.middle(listOf(100, 300))); assertNull(Race.middle(emptyList()))
        assertEquals("Equal", Race.told(1000, 1080)); assertEquals("GeckoView, by 50%", Race.told(1000, 1500)); assertEquals("Chromium, by 50%", Race.told(1500, 1000)); assertEquals("Not known", Race.told(null, 1000))
    }
    @Test fun readsWhatTheTestPageSays() {
        assertEquals(listOf(120L, 45L, 300L), Race.scores("cgv:120,45,300")); assertNull(Race.scores("A page about cgv:1")); assertNull(Race.scores("cgv:1,x,3"))
    }
    @Test fun takesAddressesAsPeopleWriteThem() {
        assertEquals(listOf("https://a.example", "http://b.example/x"), links(" a.example \n\nhttp://b.example/x\n\njust words")); assertEquals("a.example", hostOf("https://www.A.example:8080/x?y")); assertEquals("", hostOf("about:blank"))
    }
    @Test fun neverPicksAnOldChromiumByItself() {
        assertTrue("2019", old("74.0.3729.185", "162.0")); assertTrue("missing", old(null, "162.0")); assertTrue(old("148.0.1", "162.0")); assertFalse("a few months are fine", old("155.0.1", "162.0"))
        val c = Choice(); repeat(2) { c.crashed("a.example", Engine.Gecko) }; assertEquals(Engine.Gecko, c.of("a.example", old = true)); assertEquals(Engine.Chromium, c.of("a.example", old = false))
        c.choose("a.example", Engine.Chromium); assertEquals("the person may", Engine.Chromium, c.of("a.example", old = true))
    }
}
