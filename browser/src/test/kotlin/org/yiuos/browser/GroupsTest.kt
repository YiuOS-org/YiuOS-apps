package org.yiuos.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class) @org.robolectric.annotation.Config(application = android.app.Application::class)
class GroupsTest {
    private var now = 1_800_000_000_000L; private val day = 86_400_000L; private val box = HashMap<String, String>()
    private fun model(hidden: Boolean = false) = BrowserModel(hidden, { box[it].orEmpty() }, { k, v -> box[k] = v }, { now }, ZoneId.of("Europe/Athens"), ::FakeFrame)
    private fun BrowserModel.visit(link: String, name: String): Page { if (!page.empty) fresh(); val p = page; load(link, p); started(p, link); named(p, name); finished(p, link); now += 1000; return p }
    private fun three() = model().also { it.visit("https://a.gr/", "A"); it.visit("https://b.gr/", "B"); it.visit("https://c.gr/", "C") }
    private fun BrowserModel.named(n: String) = pages.first { it.name == n }

    @Test fun groupsStayAfterARestart() { val m = three(); val g = m.group(listOf(m.named("A"), m.named("B")), "Hikes"); assertEquals(listOf("A", "B"), m.inside(g).map { it.name }); assertEquals(listOf("C"), m.loose.map { it.name }); val n = model(); val h = n.groups.single(); assertEquals("Hikes", h.name); assertEquals(g.color, h.color); assertEquals(listOf("A", "B"), n.inside(h).map { it.name }) }
    @Test fun aGroupWithoutAName() { val m = three(); assertEquals("Group", m.group(listOf(m.named("A")), "  ").name); m.rename(m.groups[0], " Trip "); assertEquals("Trip", model().groups[0].name); m.rename(m.groups[0], ""); assertEquals("Trip", m.groups[0].name) }
    @Test fun eachGroupHasItsOwnColour() { val m = three(); val a = m.group(listOf(m.named("A")), "1"); val b = m.group(listOf(m.named("B")), "2"); assertTrue(a.color != b.color) }
    @Test fun aGroupGoesWithItsLastPage() { val m = three(); val g = m.group(listOf(m.named("A")), "X"); m.shut(m.inside(g)); assertTrue(m.groups.isEmpty()); m.said!!.second!!(); assertEquals("X", m.groups.single().name); m.join(m.inside(g), ""); assertTrue(m.groups.isEmpty()); assertEquals(3, m.loose.size); assertTrue(model().groups.isEmpty()) }
    @Test fun aLinkStaysInItsGroup() { val m = three(); val g = m.group(listOf(m.named("A")), "X"); m.see(m.named("A")); m.fresh("https://a.gr/2", false); assertEquals(2, m.inside(g).size); m.visit("https://mail.gr/"); assertEquals("", m.page.group); m.fresh(group = g.id); m.load("https://new.gr/"); assertEquals(3, m.inside(g).size) }
    @Test fun pagesFallAsleep() { val m = three(); val c = m.page; now += 13 * day; assertTrue(m.asleep.isEmpty()); now += day; assertEquals(listOf("A", "B"), m.asleep.map { it.name }); assertFalse(c in m.asleep); assertEquals(listOf("C"), m.loose.map { it.name }); m.see(m.named("A")); assertEquals(listOf("B"), m.asleep.map { it.name }); assertFalse(c in m.asleep); m.set { it.copy(sleep = 0) }; assertTrue(m.asleep.isEmpty()); m.set { it.copy(sleep = 7) }; assertEquals(7, model().options.sleep) }
    @Test fun sleepIsRememberedAndNewToOldOnes() { three(); now += 15 * day; assertEquals(listOf("A", "B"), model().asleep.map { it.name }); box["pages"] = box["pages"]!!.replace(Regex("\"t\":\\d+"), "\"x\":1"); assertTrue(model().asleep.isEmpty()) }
    @Test fun closedPagesCanComeBack() { val m = three(); m.shut(listOf(m.named("B"))); m.said = null; assertEquals(listOf("B"), model().closed.map { it.name }); m.again(m.closed[0]); assertEquals("https://b.gr/", m.page.link); assertTrue(m.closed.isEmpty()); m.shut(listOf(m.page)); m.said!!.second!!(); assertTrue(m.closed.isEmpty()) }
    @Test fun closedPagesAreForgottenToo() { val m = three(); m.shut(listOf(m.named("A"), m.named("B"))); m.forgetSite("https://a.gr/"); assertEquals(listOf("B"), m.closed.map { it.name }); m.forget(0); assertTrue(m.closed.isEmpty()); assertTrue(model().closed.isEmpty()); val s = model(true); s.visit("https://s.gr/", "S"); s.shut(s.pages); assertTrue(s.closed.isEmpty()); assertFalse("s.gr" in box.toString()) }
    @Test fun collections() { val m = three(); val s = m.shelf("Naxos", listOf(m.named("A"), m.named("B")).map { m.markOf(it) }); m.put(s, listOf(m.markOf(m.named("A")), m.markOf(m.named("C")))); assertEquals(3, m.shelves.single().marks.size); val n = model().shelves.single(); assertEquals("Naxos", n.name); m.take(m.shelves[0], m.shelves[0].marks[0]); assertEquals(2, m.shelves[0].marks.size); m.said!!.second!!(); assertEquals(3, m.shelves[0].marks.size); m.name(m.shelves[0], "Trip"); assertEquals("Trip", m.shelves[0].name); m.drop(m.shelves[0]); assertTrue(m.shelves.isEmpty()); m.said!!.second!!(); assertEquals("Trip", model().shelves.single().name) }
    @Test fun aCollectionOpensAsAGroup() { val m = three(); val s = m.shelf("Naxos", listOf(Mark("X", "https://x.gr/"), Mark("Y", "https://y.gr/"))); m.openAll(s); val g = m.groups.single(); assertEquals("Naxos", g.name); assertEquals(listOf("https://x.gr/", "https://y.gr/"), m.inside(g).map { it.link }); assertEquals("https://x.gr/", m.page.link); assertEquals(1, m.inside(g).count { it.frame != null }) }
    @Test fun goOn() { val m = three(); m.home(); assertEquals(listOf("C", "B"), m.goOn.map { it.name }); val g = m.group(listOf(m.named("C"), m.named("A")), "G"); assertEquals("B", m.goOn.single().name); assertEquals(g, m.lastGroup) }
    @Test fun whatWasFilledInIsNotWritten() { val m = three(); m.page.old = """{"history":{"entries":[{"url":"https://c.gr/"}]},"formdata":{"id":{"street":"Harbour 5"}}}"""; m.store(); assertTrue("Harbour 5" in box["pages"]!!); m.page.filled = true; m.store(); assertFalse("Harbour" in box["pages"]!!); assertTrue("c.gr" in model().page.old!!); m.page.old = "not json"; m.store(); assertFalse("not json" in box["pages"]!!) }
}
