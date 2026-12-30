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
    private fun page(names: String, vararg widgets: Widget) = Page((widgets.toList() + apps(names)).map { Thing(it) })
    private fun Layout.show() = pages.joinToString(" | ") { p -> p.items.joinToString(" ", transform = ::show) } + " / " + dock.joinToString(" ", transform = ::show)
    private fun show(item: Item) = if (item is Folder) "[${item.apps.joinToString(" ")}]" else item.id
    private val home = Layout(listOf(page("a b c d"), page("e f")), apps("x y"))
    /** 4 by 6 places of 83 by 98 dp. */
    private val room = Room(360, 600)
    private fun widget(n: Int, wide: Boolean = false, rows: Int = 2) = Widget(n, "k", wide, rows)
    /** What is in every place of a page, row by row. */
    private fun Layout.cells(page: Int, room: Room = this@LogicTest.room) = (0 until room.rows).map { r -> (0 until room.columns).joinToString("") { c ->
        val x = Room.SIDE + (c + .5f) * room.cellWidth; val y = Room.TOP + (r + .4f) * room.cellHeight
        pages[page].things.lastOrNull { t -> room.box(t).let { x in it.left..it.right && y in it.top..it.bottom } }?.let { if (it.item is Widget) "W" else if (it.item is Folder) "F" else it.id } ?: "."
    } }
    private fun at(page: Int, column: Int, row: Int, room: Room = this.room) = room.cell(AppItem("?"), column, row).let { (x, y) -> Target.At(page, x, y) }

    @Test fun newThingsFindTheirPlace() {
        val first = Layout(listOf(page("a b c d e", widget(-1), widget(-2)))).settle(room)
        assertEquals("widgets at the top, apps at the bottom", listOf("WWWW", "WWWW", "....", "....", "abcd", "e..."), first.cells(0))
        assertEquals(first, first.settle(room))
        val more = first.place("f", Target.Free(0)).settle(room)
        assertEquals("a new one comes after the last", listOf("abcd", "ef.."), more.cells(0).takeLast(2))
        val full = (1..20).fold(more) { all, i -> all.place("$i", Target.Free(0)).settle(room) }
        assertEquals("then the free places above, then a new page", listOf(true, 2), listOf(full.cells(0).none { "." in it }, full.pages.size))
        assertEquals(26, full.pages.sumOf { it.items.size })
    }

    @Test fun iconsGoAnywhere() {
        val now = home.settle(room).place("a", Target.At(1, .31f, .47f)).settle(room)
        val a = now.pages[1].things.last()
        assertEquals("exactly there, and on top", listOf("a", .31f, .47f), listOf(a.id, a.x, a.y))
        val turned = now.edit("a") { it.copy(size = 90, turn = 12, named = false) }.place("a", Target.At(0, .5f, .5f))
        assertEquals("it keeps its size and angle", listOf(90, 12, false), turned.thing("a")!!.let { listOf(it.size, it.turn, it.named) })
        val over = turned.place("b", Target.At(0, .52f, .5f)).settle(room)
        assertEquals("things may lie on each other", .5f, over.thing("a")!!.x)
        val edge = over.place("b", Target.At(0, 1.4f, -.3f)).settle(room).thing("b")!!
        assertTrue("but nothing leaves the screen", edge.x < 1f && edge.y > 0f)
        assertEquals("d", over.toFront("d").pages[0].things.last().id)
        assertEquals("b", over.toBack("b").pages[0].things[0].id)
    }

    @Test fun inAGridGapsStay() {
        val grid = room.copy(free = false)
        val some = Layout(listOf(page("a b c d e", widget(1)))).settle(grid)
        assertEquals(listOf("WW..", "WW..", "....", "....", "abcd", "e..."), some.cells(0, grid))
        val gap = some.place("b", at(0, 3, 2)).settle(grid)
        assertEquals(listOf("WW..", "WW..", "...b", "....", "a.cd", "e..."), gap.cells(0, grid))
        val taken = gap.place("e", at(0, 0, 4)).settle(grid)
        assertEquals("the one that was there steps aside", listOf("e", 5), listOf(taken.cells(0, grid)[4].take(1), taken.pages[0].items.size))
        assertTrue("$taken", taken.cells(0, grid).joinToString("").contains("a"))
        assertEquals("nearly in a place is in it", gap.cells(0, grid), some.place("b", at(0, 3, 2).copy(x = .84f)).settle(grid).cells(0, grid))
        val small = gap.settle(grid.copy(columns = 5))
        assertEquals("all are still there with other columns", 6, small.pages.sumOf { it.things.size })
        assertEquals(small, small.settle(grid.copy(columns = 5)))
        val free = gap.settle(room).place("b", Target.At(0, .4f, .5f)).edit("b") { it.copy(turn = 20, size = 80) }
        assertEquals("back in the grid, everything is straight", listOf(0, 0), free.settle(grid).thing("b")!!.let { listOf(it.turn, it.size) })
    }

    @Test fun tidiesAPage() {
        val messy = Layout(listOf(page("a b c", widget(1)))).settle(room).place("a", Target.At(0, .4f, .55f)).edit("a") { it.copy(turn = 30, size = 90) }.edit("b") { it.copy(locked = true, turn = 9) }
        val tidy = messy.tidy(0, room)
        assertEquals(listOf(0, 0), tidy.thing("a")!!.let { listOf(it.turn, it.size) })
        assertEquals("what is locked stays", messy.thing("b"), tidy.thing("b"))
        assertEquals(messy.thing("widget:1"), tidy.thing("widget:1"))
        assertEquals(tidy, tidy.tidy(0, room))
    }

    @Test fun theDockHoldsAFew() {
        assertEquals("a b c d | f / x e y", home.place("e", Target.Dock(1)).show())
        assertEquals("a b c d | e f / y x", home.place("x", Target.Dock(2)).show())
        assertEquals("a b c d x | e f / y", home.place("x", Target.Free(0)).show())
        val full = home.copy(dock = apps("w x y z"))
        assertEquals(full, full.place("a", Target.Dock(1)))
        assertEquals("a b c d | e f / x w y z", full.place("w", Target.Dock(2)).show())
        assertEquals("b c d | e f / w a x y z", full.place("a", Target.Dock(1), dockSize = 5).show())
        assertEquals("a smaller dock gives the rest to a page", "a b c d y z | e f / w x", full.dock(2).show())
        assertEquals("widgets do not fit in the dock", home, home.add(widget(3), 0).let { l -> home.takeIf { l.place("widget:3", Target.Dock(0)) == l } })
    }

    @Test fun anEmptyPageGoes() {
        assertEquals("a b c d e f / x y", home.place("e", Target.Free(0)).place("f", Target.Free(0)).show())
        val more = home.addPage(1)
        assertEquals("one that the person made stays", 3, more.place("a", Target.Free(0)).pages.size)
        assertEquals("a b c d |  | e f / x y", more.show())
        assertEquals("a b c d | e f / x y", more.removePage(1).show())
        assertEquals("the last page always stays", " / x y", home.removePage(0).removePage(0).show())
    }

    @Test fun homeOpensOnTheMainPage() {
        val two = home.copy(main = 1)
        assertEquals(1, two.place("a", Target.Free(1)).main)
        assertEquals("a page before it came", 2, two.addPage(0).main)
        assertEquals("a page before it went", 0, two.removePage(0).main)
        assertEquals("or by itself", 0, two.place("e", Target.Free(0)).place("f", Target.Free(0)).main)
    }

    @Test fun makesAndEmptiesFolders() {
        val one = home.place("a", Target.Onto("c"))
        assertEquals("b [c a] d | e f / x y", one.show())
        val id = one.pages[0].items[1].id
        val two = one.place("e", Target.Onto(id))
        assertEquals("b [c a e] d | f / x y", two.show())
        assertEquals("Games", two.rename(id, "Games").folder(id)!!.name)
        assertEquals("b c a e d | f / x y", two.open(id).show())
        val back = two.place("e", Target.Free(1)).place("c", Target.Free(1))
        assertEquals("b a d | f e c / x y", back.show())
        val again = back.place("d", Target.Onto("b"))
        assertFalse("a new folder has its own number", again.pages[0].items[0].id == id)
        assertEquals("a folder never goes into a folder", two, two.place(id, Target.Onto("b")))
        assertEquals(two, two.place("e", Target.Onto("missing")))
        assertEquals(home, home.place("a", Target.Onto("a")))
        assertEquals("an app that is already in the folder stays once", "b [c e a] d | f / x y", two.place("a", Target.Onto(id)).show())
        assertEquals("b d [c a] | e f / x y", one.place(id, Target.At(0, .5f, .5f)).show())
        assertEquals("a b c d f e / y", home.copy(dock = listOf(Folder(9, "n", listOf("f", "e")), AppItem("y")), pages = listOf(page("a b c d"))).open("folder:9").show())
    }

    @Test fun aNewFolderIsLargeWhereThereIsRoom() {
        val some = Layout(listOf(page("a b c"))).settle(room)
        val folder = some.place("a", Target.Onto("b"), large = room).settle(room)
        assertTrue(folder.pages[0].items.filterIsInstance<Folder>().single().large)
        assertEquals("nothing lies on anything", 5, folder.cells(0).joinToString("").count { it != '.' })
        val tight = Layout(listOf(page((1..24).joinToString(" ")))).settle(room)
        assertFalse(tight.place("1", Target.Onto("2"), large = room).pages[0].items.filterIsInstance<Folder>().single().large)
        assertFalse("not in the dock", home.settle(room).place("x", Target.Onto("y"), large = room).dock.filterIsInstance<Folder>().single().large)
    }

    @Test fun removedAppsStayAway() {
        val less = home.remove("a")
        assertEquals("b c d | e f / x y", less.show())
        val all = "a b c d e f x y".split(" ")
        assertEquals(less, less.sync(all, everyApp = true))
        assertEquals("the person asks for every app again", "b c d | e f a / x y", less.withEveryApp(all).show())
        assertEquals("b c d | e f a / x y", less.place("a", Target.Free(1)).show())
        assertTrue(less.place("a", Target.Free(1)).hidden.isEmpty())
    }

    @Test fun followsInstalledApps() {
        val folder = home.place("a", Target.Onto("c"))
        assertEquals("b c d | f new / x", folder.sync("b c d f x new".split(" "), everyApp = true).show())
        assertEquals("a new app stays in the app drawer", "b c d | f / x", folder.sync("b c d f x new".split(" ")).show())
        assertEquals("nothing is lost when Android gives no answer", folder, folder.sync(emptyList()))
        assertTrue(folder.remove("d").sync(listOf("a")).hidden.isEmpty())
        val drawn = home.addSticker("Sun", 0).addWords("Hi", 0)
        assertEquals("stickers and words are no apps", drawn, drawn.sync("a b c d e f x y".split(" ")))
    }

    @Test fun whatDoesNotFitMovesOn() {
        val low = Room(360, 300)
        assertEquals(3, low.rows)
        assertEquals("1 2 3 4 5 6 7 8 9 10 11 12 | 13 14 z / ", Layout(listOf(page((1..14).joinToString(" ")), page("z"))).settle(low).show())
        val tiny = Layout(listOf(page("1 2 3", widget(1, true, 5)))).settle(Room(360, 60))
        assertEquals("nothing is ever lost", 4, tiny.pages.sumOf { it.things.size })
    }

    @Test fun aLargeWidgetLeavesTheAppsAlone() {
        val now = Layout(listOf(page("1 2 3 4", widget(-1), widget(-2)), page("5 6"))).settle(room)
        val more = now.add(widget(7, true, 5), 0, room)
        assertEquals("page 2 has room", listOf("1 2 3 4 | 5 6 / ", 1), listOf(more.show(), more.pageOf("widget:7")))
        assertEquals(more, more.settle(room))
        val again = more.add(widget(8, true, 5), 0, room)
        assertEquals("a new page, beside the one the person looks at", listOf("1 2 3 4 |  | 5 6 / ", 1), listOf(again.show(), again.pageOf("widget:8")))
        assertEquals("a small one stays here", 0, now.add(widget(9, true, 2), 0, room).pageOf("widget:9"))
    }

    @Test fun stacksWidgets() {
        val some = home.add(widget(1), 0).add(widget(2), 0).add(widget(3, true), 1)
        val stack = some.place("widget:1", Target.Onto("widget:2"))
        val one = stack.pages[0].widgets.single()
        assertEquals(listOf(2, listOf(1)), listOf(one.number, one.more.map { it.number }))
        val all = stack.place("widget:3", Target.Onto("widget:2"))
        assertEquals(listOf(1, 3), all.pages[0].widgets.single().more.map { it.number })
        assertEquals(setOf(1, 2, 3), all.numbers)
        assertEquals("apps do not go on widgets", all, all.place("a", Target.Onto("widget:2")))
        assertEquals("a stack does not go on a stack", all.add(widget(5), 0), all.add(widget(5), 0).place("widget:2", Target.Onto("widget:5")))
        val out = all.unstack("widget:2", 1)
        assertEquals(listOf(listOf(2, 1), listOf(3)), out.pages[0].widgets.map { w -> listOf(w.number) + w.more.map { it.number } }.let { listOf(it[0].take(1) + 1, listOf(3)) })
        assertEquals("the first one can go too", setOf(1, 3), all.removeWidget(2).numbers)
        assertEquals(all, Layout.load(all.save()))
    }

    @Test fun savesAndLoads() {
        val all = home.settle(room).place("a", Target.Onto("c"), large = room).add(widget(-1), 0).addSticker("Sun", 1).addWords("Good \"morning\"", 0).addPage(2).remove("d")
            .rename("folder:1", "\"Ελλάδα\"").edit("b") { Thing(it.item, .123f, .9f, 77, 0, -12, false, true) }.edit("folder:1") { it.copy(item = (it.item as Folder).copy(color = 3)) }.copy(main = 1)
        assertEquals(all, Layout.load(all.save()))
        for (bad in listOf("", "{", "{}", "[]", all.save().dropLast(9), """{"pages":[{}]}""")) assertNull(bad, Layout.load(bad))
        val wild = Layout.load(all.save().replace("\"size\":77", "\"size\":99999").replace("\"main\":1", "\"main\":70"))!!
        assertTrue(wild.thing("b")!!.size <= 400 && wild.main < wild.pages.size)
    }

    @Test fun readsTheOldFile() {
        val old = """{"next":2,"dock":[{"app":"p"}],"hidden":["h"],"pages":[{"items":[{"app":"a"},{"folder":1,"name":"Tools","apps":["b","c"]}],"widgets":[{"number":-1,"kind":"today","wide":false,"rows":2}]},{"items":[{"app":"d"}],"widgets":[]}]}"""
        val now = Layout.load(old)!!.settle(room)
        assertEquals("a [b c] | d / p", now.show())
        assertEquals(listOf("WW..", "WW..", "....", "....", "....", "aF.."), now.cells(0))
        assertEquals(setOf("h"), now.hidden)
    }

    @Test fun nothingIsEverLostOrDoubled() {
        val random = Random(7)
        val names = ('a'..'t').map { "$it" }
        for (free in listOf(true, false)) {
            val room = Room(360, 500, free = free)
            var layout = Layout.first(names, emptyMap()).withEveryApp(names).addSticker("Sun", 0)
            repeat(2000) { step ->
                val items = layout.pages.flatMap { p -> p.things.map { it.item } } + layout.dock
                val id = if (random.nextInt(5) == 0) items.random(random).id else names.random(random)
                layout = when (random.nextInt(9)) {
                    0, 1 -> layout.place(id, Target.Onto(items.random(random).id), large = room.takeIf { random.nextBoolean() })
                    2 -> layout.place(id, Target.Dock(random.nextInt(5)))
                    3 -> if (id in names) layout.remove(id) else layout.open(id)
                    4 -> Layout.load(layout.save())!!
                    5 -> layout.place(id, Target.Free(random.nextInt(layout.pages.size + 1)))
                    else -> layout.place(id, Target.At(random.nextInt(layout.pages.size + 1), random.nextFloat(), random.nextFloat()))
                }.settle(room)
                val now = layout.pages.flatMap { it.items } + layout.dock
                val there = now.flatMap { if (it is Folder) it.apps else listOf(it.id) } + layout.hidden
                assertEquals("step $step", names, there.sorted())
                assertEquals(now.size, now.map { it.id }.toSet().size)
                assertEquals(layout, layout.settle(room))
                assertTrue(layout.dock.size <= 4 && layout.pages.all { p -> p.things.all { it.placed } })
                assertEquals("step $step, $free: ${layout.save()}", 2, layout.numbers.size)
                if (!free) for (page in layout.pages) { val solid = page.things.filter { it.item !is Sticker }; for (a in solid) for (b in solid) assertTrue("step $step: ${a.id} on ${b.id}", a === b || !room.touch(a, b)) }
            }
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

    @Test fun roomsFollowTheScreen() {
        assertEquals("as many rows as fit", listOf(6, 4, 3), listOf(Room(360, 600).rows, Room(360, 390).rows, Room(360, 300).rows))
        assertEquals(8, Room(360, 600, wantedRows = 8).rows)
        assertEquals("but never so many that icons touch", 5, Room(360, 390, wantedRows = 8).rows)
        assertTrue("icons become smaller for it", Room(360, 390, wantedRows = 8).icon < 60)
        assertEquals(listOf(4, 5), Room(360, 390).rowChoices.toList().filter { it in 4..5 })
        assertTrue(Room(360, 600, columns = 6, wantedIcon = 72).icon <= 55)
    }

    @Test fun settingsAreKept() {
        assertFalse("the app drawer has the apps, unless the person wants all on Home", HomeSettings().everyApp)
        val all = HomeSettings(
            everyApp = true, free = false, lock = true, icon = 70, shape = Shape.Round, columns = 6, rows = 7, names = false, letters = 17, ink = Ink.Dark, widgetNames = true, dock = false, dockApps = 6,
            dockGround = Ground.Glass, search = false, large = false, folderColor = 4, folderFull = true, inside = 5, drawer = false, order = Order.Own, sideways = true, drawerColumns = 5, colours = false, most = false,
            drawerNames = false, seeThrough = true, secret = setOf("a", "b"), own = listOf("c", "a"), gestures = Gesture.entries.associateWith { "Search" }, onIcon = OnIcon.Widget, page = Turn.Depth, open = Opening.Fade,
            speed = 60, round = true, badge = Mark.Dot, stack = false, rotate = true, peeks = mapOf("a" to Widget(4, "k", true, 3)),
        )
        assertEquals(all, HomeSettings.load(all.save()))
        assertEquals("everything in this test is not as on a new phone", emptyList<String>(), org.json.JSONObject(all.save()).let { a -> val b = org.json.JSONObject(HomeSettings().save()); a.keys().asSequence().filter { a.get(it).toString() == b.get(it).toString() }.toList() })
        for (bad in listOf("", "{", "[]", "{\"icon\":\"x\",\"gestures\":3}")) assertEquals(HomeSettings(), HomeSettings.load(bad))
        assertEquals(72, HomeSettings.load("{\"icon\":900}").icon)
        assertEquals("the old file", HomeSettings(everyApp = true), HomeSettings.load("{\"everyApp\":true}"))
    }

    @Test fun sortsTheDrawer() {
        val apps = listOf("Apple", "Banana", "Cherry").map { Entry(it, it, "p.$it") }
        fun names(settings: HomeSettings, counts: Map<String, Int> = emptyMap()) = Drawers.sorted(apps, settings, counts).map { it.name }
        assertEquals(listOf("Apple", "Banana", "Cherry"), names(HomeSettings()))
        assertEquals(listOf("Cherry", "Apple", "Banana"), names(HomeSettings(order = Order.Most), mapOf("Cherry" to 4)))
        assertEquals("new apps come last", listOf("Banana", "Apple", "Cherry"), names(HomeSettings(order = Order.Own, own = listOf("Banana"))))
        assertEquals(listOf("Apple", "Cherry"), names(HomeSettings(secret = setOf("Banana"))))
        assertEquals("only apps that were opened", listOf("Cherry"), Drawers.most(apps, HomeSettings(), mapOf("Cherry" to 4, "Gone" to 9)).map { it.name })
        assertEquals("counts fade, so that old habits do not stay", mapOf("a" to 50), Drawers.count(mapOf("a" to 99, "b" to 1), "a", 100))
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
            Shade.Green to listOf("Phone", "Gallery"), Shade.Blue to listOf("Documents", "Messages", "Browser", "Weather"), Shade.Purple to listOf("Contacts", "Themes"),
            Shade.Grey to listOf("Camera", "Settings", "Calculator", "Clock"),
        ), groups)
    }

    @Test fun everyIconHasAShade() {
        fun plain(color: Long) = Shade.of(android.graphics.Bitmap.createBitmap(9, 40, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(color.toInt()) })
        assertEquals(listOf(Shade.Grey, Shade.Grey, Shade.Grey, Shade.Red, Shade.Red, Shade.Blue),
            listOf(plain(0), plain(0xFFFFFFFF), plain(0xFF000000), plain(0xFFFF0000), plain(0xFFFF0040), plain(0xFF0000FF)))
    }

    @Test fun aWidgetKeepsItsHeight() {
        val low = Room(360, 457)
        val widget = Thing(Widget(1, "today", false, 2))
        assertEquals("as high as it wants", 152f, low.size(widget).second, .1f)
        assertTrue("in a grid it fills its places", low.copy(free = false).size(widget).second > 180f)
        val (_, y) = low.cell(widget.item, 0, 0)
        assertEquals("at the top of its places", (Room.TOP + Room.GAP / 2).toFloat(), low.box(widget.copy(x = .3f, y = y)).top, .1f)
    }
}
