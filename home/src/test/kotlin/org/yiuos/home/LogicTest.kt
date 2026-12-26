package org.yiuos.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class LogicTest {
    private fun apps(names: String) = names.split(" ").filter { it.isNotEmpty() }.map(::AppItem)
    private fun page(names: String) = Page(items = apps(names))
    private fun Layout.show() = pages.joinToString(" | ") { p -> p.items.joinToString(" ", transform = ::show) } + " / " + dock.joinToString(" ", transform = ::show)
    private fun show(item: Item) = if (item is Folder) "[${item.apps.joinToString(" ")}]" else item.id
    private val home = Layout(listOf(page("a b c d"), page("e f")), apps("x y"))

    @Test fun movesApps() {
        assertEquals("b c a d | e f / x y", home.place("a", Target.At(0, 3)).show())
        assertEquals("d a b c | e f / x y", home.place("d", Target.At(0, 0)).show())
        assertEquals("a b c d | e f / x y", home.place("b", Target.At(0, 1)).show())
        assertEquals("a c d | e b f / x y", home.place("b", Target.At(1, 1)).show())
        assertEquals("a b c d | e | f / x y", home.place("f", Target.At(2, 0)).show())
        assertEquals("a b c d | f / x e y", home.place("e", Target.Dock(1)).show())
        assertEquals("a b c d | e f / y x", home.place("x", Target.Dock(2)).show())
        assertEquals("a b c d x | e f / y", home.place("x", Target.At(0, 9)).show())
    }

    @Test fun aFullDockTakesNothingMore() {
        val full = home.copy(dock = apps("w x y z"))
        assertEquals(full, full.place("a", Target.Dock(1)))
        assertEquals("a b c d | e f / x w y z", full.place("w", Target.Dock(2)).show())
    }

    @Test fun anEmptyPageGoes() = assertEquals("a b c d e f / x y", home.place("e", Target.At(0, 4)).place("f", Target.At(0, 5)).show())

    @Test fun makesAndEmptiesFolders() {
        val one = home.place("a", Target.Onto("c"))
        assertEquals("b [c a] d | e f / x y", one.show())
        val id = one.pages[0].items[1].id
        val two = one.place("e", Target.Onto(id))
        assertEquals("b [c a e] d | f / x y", two.show())
        assertEquals("Games", two.rename(id, "Games").folder(id)!!.name)
        assertEquals("b c a e d | f / x y", two.open(id).show())
        val back = two.place("e", Target.At(1, 0)).place("c", Target.At(1, 0))
        assertEquals("b a d | c e f / x y", back.show())
        val again = back.place("d", Target.Onto("b"))
        assertFalse("a new folder has its own number", again.pages[0].items[0].id == id)
        assertEquals("a folder never goes into a folder", two, two.place(id, Target.Onto("b")))
        assertEquals(two, two.place("e", Target.Onto("missing")))
        assertEquals(home, home.place("a", Target.Onto("a")))
        assertEquals("a app that is already in the folder stays once", "b [c e a] d | f / x y", two.place("a", Target.Onto(id)).show())
        assertEquals("b d [c a] | e f / x y", one.place(id, Target.At(0, 3)).show())
        assertEquals("a b c d f e | / y".replace(" | ", " "), home.copy(dock = listOf(Folder(9, "n", listOf("f", "e")), AppItem("y")), pages = listOf(page("a b c d"))).open("folder:9").show())
    }

    @Test fun removedAppsStayAway() {
        val less = home.remove("a")
        assertEquals("b c d | e f / x y", less.show())
        val all = "a b c d e f x y".split(" ")
        assertEquals(less, less.sync(all, everyApp = true))
        assertEquals("the person asks for every app again", "b c d | e f a / x y", less.withEveryApp(all).show())
        assertEquals("b c d | e f a / x y", less.place("a", Target.At(1, 9)).show())
        assertTrue(less.place("a", Target.At(1, 9)).hidden.isEmpty())
    }

    @Test fun followsInstalledApps() {
        val folder = home.place("a", Target.Onto("c"))
        assertEquals("b c d | f new / x", folder.sync("b c d f x new".split(" "), everyApp = true).show())
        assertEquals("a new app stays in the app drawer", "b c d | f / x", folder.sync("b c d f x new".split(" ")).show())
        assertEquals("nothing is lost when Android gives no answer", folder, folder.sync(emptyList()))
        assertTrue(folder.remove("d").sync(listOf("a")).hidden.isEmpty())
    }

    @Test fun whatDoesNotFitMovesOn() {
        val room = Room(300) // three rows of icons
        val full = Layout(listOf(page((1..14).joinToString(" ")), page("z")))
        assertEquals("1 2 3 4 5 6 7 8 9 10 11 12 | 13 14 z / ", full.settle(room).show())
        val widgets = full.add(Widget(-1, "today", false, 2), 0).add(Widget(-2, "battery", false, 2), 0).settle(room)
        assertEquals("1 2 3 4 | 5 6 7 8 9 10 11 12 13 14 z / ", widgets.settle(Room(301)).show().replace("16 |", "16 |"))
        assertEquals(widgets, widgets.settle(room))
        assertEquals("one thing always stays on a page", 3, Layout(listOf(page("1 2 3"))).settle(Room(10)).pages.size)
    }

    @Test fun aLargeWidgetLeavesTheAppsAlone() {
        val room = Room(500)
        val now = Layout(listOf(page("1 2 3 4").copy(widgets = listOf(Widget(-1, "today", false, 2), Widget(-2, "battery", false, 2))), page("5 6")))
        val more = now.add(Widget(7, "notes", true, 4), 0, room)
        assertEquals("1 2 3 4 | 5 6 / ", more.show())
        assertEquals("page 2 has room", 1, more.pageOf(7))
        assertEquals(more, more.settle(room))
        val again = more.add(Widget(8, "notes", true, 4), 0, room)
        assertEquals("a new page, beside the one the person looks at", "1 2 3 4 |  | 5 6 / ", again.show())
        assertEquals(1, again.pageOf(8))
        assertEquals("a small one stays here", 0, now.add(Widget(9, "x", true, 2), 0, room).pageOf(9))
    }

    @Test fun widgetsShareALine() {
        fun w(n: Int, wide: Boolean = false) = Widget(n, "k", wide, 2)
        assertEquals(listOf(listOf(1, 2), listOf(3), listOf(4), listOf(5)), Page(listOf(w(1), w(2), w(3), w(4, true), w(5))).lines.map { l -> l.map { it.number } })
        val some = home.add(w(1), 0).add(w(2), 0).add(w(3), 7)
        assertEquals(listOf(listOf(2, 1), listOf(3)), some.moveWidget(1, 0, 2).pages.map { p -> p.widgets.map { it.number } })
        assertEquals(listOf(listOf(2), listOf(1, 3)), some.moveWidget(1, 1, 0).pages.map { p -> p.widgets.map { it.number } })
        assertEquals(listOf(listOf(1), listOf(3)), some.removeWidget(2).pages.map { p -> p.widgets.map { it.number } })
    }

    @Test fun savesAndLoads() {
        val all = home.place("a", Target.Onto("c")).add(Widget(-1, "today", false, 2), 0).remove("d").rename("folder:1", "\"Ελλάδα\"")
        assertEquals(all, Layout.load(all.save()))
        for (bad in listOf("", "{", "{}", "[]", all.save().dropLast(9), """{"pages":[{}]}""")) assertNull(bad, Layout.load(bad))
    }

    @Test fun nothingIsEverLostOrDoubled() {
        val random = Random(7)
        val names = ('a'..'t').map { "$it" }
        var layout = Layout.first(names, emptyMap()).withEveryApp(names)
        val room = Room(500)
        repeat(4000) { step ->
            val items = layout.pages.flatMap { it.items } + layout.dock
            val id = if (random.nextInt(5) == 0) items.random(random).id else names.random(random)
            layout = when (random.nextInt(8)) {
                0, 1 -> layout.place(id, Target.Onto(items.random(random).id))
                2 -> layout.place(id, Target.Dock(random.nextInt(5)))
                3 -> if (id in names) layout.remove(id) else layout.open(id)
                4 -> Layout.load(layout.save())!!
                else -> layout.place(id, Target.At(random.nextInt(layout.pages.size + 1), random.nextInt(20)))
            }.settle(room)
            val now = (layout.pages.flatMap { it.items } + layout.dock)
            val there = now.flatMap { if (it is Folder) it.apps else listOf(it.id) } + layout.hidden
            assertEquals("step $step", names, there.sorted())
            assertEquals(now.size, now.map { it.id }.toSet().size)
            assertTrue(layout.dock.size <= 4 && layout.pages.all(room::fits))
        }
    }

    @Test fun startsLikeTheDesign() {
        val usual = mapOf("Phone" to "phone", "Camera" to "cam", "Gallery" to "gal", "Files" to "files", "Settings" to "set", "Clock" to "clock", "Calculator" to "calc", "Notes" to "gone")
        val first = Layout.first("a cam calc clock files gal phone set z".split(" "), usual)
        assertEquals("the other apps are in the app drawer", "gal files set [calc clock] / phone cam", first.show())
        assertEquals("gal files set [calc clock] | a z / phone cam", first.withEveryApp("a cam calc clock files gal phone set z".split(" ")).show())
        assertEquals("with few usual apps too, nothing comes to Home by itself", " / ", Layout.first(listOf("a", "b"), emptyMap()).show())
        assertEquals("one app for two jobs is there once", "p / ", Layout.first(listOf("p"), mapOf("Gallery" to "p", "Files" to "p")).show())
    }

    @Test fun settingsAreKept() {
        assertFalse("the app drawer has the apps, unless the person wants all on Home", HomeSettings().everyApp)
        val all = HomeSettings(everyApp = true)
        assertEquals(all, HomeSettings.load(all.save()))
        for (bad in listOf("", "{", "[]", """{"everyApp":"what"}""")) assertEquals(bad, HomeSettings(), HomeSettings.load(bad))
    }

    private val entries = listOf("Calendar", "Calculator", "Local calls", "Αριθμοί", "Cal", "Vocal").map { Entry(it, it, it) }

    @Test fun findsApps() {
        assertEquals(listOf("Cal", "Calculator", "Calendar", "Local calls", "Vocal"), Search.apps(entries, "cal ").map { it.name })
        assertEquals(listOf("Αριθμοί"), Search.apps(entries, "ΑΡΙΘΜΟΙ").map { it.name })
        assertEquals(entries.size, Search.apps(entries, " ").size)
        assertEquals("Select", emptyList<Entry>(), Search.apps(entries, "zzz"))
        assertEquals(listOf("Mobile network"), Search.settings("sim").map { it.name })
        assertEquals(emptyList<Setting>(), Search.settings("s"))
    }

    @Test fun worksOutSums() {
        for ((sum, answer) in listOf(
            "2+3" to "5", "2+3*4" to "14", "(2+3)*4" to "20", "7/2" to "3.5", "1/3" to "0.333333333333", "0,1+0,2" to "0.3", "10-4-3+1" to "4",
            "-3+1" to "−2", "2^10" to "1024", "2^-1" to "0.5", "-2^2" to "−4", "250*4000" to "1\u202F000\u202F000", "20% of 50" to "10", "50+10%" to "55", "200-25%" to "150",
            "8 × 7 =" to "56", "9 ÷ 3" to "3", "5*-2" to "−10", "100*50%" to "50", "3-3" to "0",
        )) assertEquals(sum, answer, Sums.answer(sum))
        for (not in listOf("", "5", "-5", "notes", "2+", "(2+3", "2+3)", "1/0", "1..2+3", "a+b", "2310-555-123", "+30-210", "9^99999", "2^0.5", "*", "25-12-2026", "()+1", "1 2+3")) assertNull(not, Sums.answer(not))
    }

    @Test fun sortsTheIconsLikeTheDesign() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val groups = org.yiuos.shared.AppIcons.entries.groupBy({ Shade.of(android.graphics.BitmapFactory.decodeResource(context.resources, it.picture)) }, { it.name })
        assertEquals(mapOf(
            Shade.Red to listOf("Calendar", "Music", "Recorder"), Shade.Orange to listOf("Store"), Shade.Yellow to listOf("Files", "Notes"),
            Shade.Green to listOf("Phone", "Gallery"), Shade.Blue to listOf("Messages", "Browser", "Weather"), Shade.Purple to listOf("Themes"),
            Shade.Grey to listOf("Camera", "Settings", "Calculator", "Clock"),
        ), groups)
    }

    @Test fun everyIconHasAShade() {
        fun plain(color: Long) = Shade.of(android.graphics.Bitmap.createBitmap(9, 40, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(color.toInt()) })
        assertEquals(listOf(Shade.Grey, Shade.Grey, Shade.Grey, Shade.Red, Shade.Red, Shade.Blue),
            listOf(plain(0), plain(0xFFFFFFFF), plain(0xFF000000), plain(0xFFFF0000), plain(0xFFFF0040), plain(0xFF0000FF)))
    }
}
