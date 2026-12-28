package org.yiuos.home

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.ceil

/** Something on a page or in the dock. */
sealed interface Item { val id: String }
/** The start of the id of a page or a person that an app put on Home. Everything else about it is as with an app. */
const val PIN = "pin:"
data class AppItem(override val id: String) : Item
data class Folder(
    val number: Int, val name: String, val apps: List<String>,
    /** A large folder covers four places, and one tap opens an app in it. */
    val large: Boolean = false,
    /** Which of the folder colours, or -1 for the one in the settings. */
    val color: Int = -1,
) : Item {
    override val id get() = "folder:$number"
}

/**
 * [number] is Android's number for the widget. Widgets of Home itself have a number below zero.
 * [more] are the widgets that lie under this one in a stack.
 */
data class Widget(val number: Int, val kind: String, val wide: Boolean, val rows: Int, val more: List<Widget> = emptyList()) : Item {
    override val id get() = "widget:$number"
    val all get() = listOf(copy(more = emptyList())) + more
}
data class Sticker(val number: Int, val picture: String) : Item { override val id get() = "sticker:$number" }
data class Words(val number: Int, val text: String) : Item { override val id get() = "words:$number" }

/** An item and where it lies on its page. [x] and [y] are its middle, as parts of the page, so that they fit every screen. Below zero, it has no place yet. */
data class Thing(
    val item: Item, val x: Float = -1f, val y: Float = -1f,
    /** In dp: how wide it is, or how high its letters are. 0 is as in the settings. */
    val size: Int = 0,
    /** Only widgets have a height of their own. */
    val high: Int = 0,
    val turn: Int = 0, val named: Boolean = true, val locked: Boolean = false,
) {
    val id get() = item.id
    val placed get() = x >= 0f
    /** Stickers and words lie over the places and take none. */
    val loose get() = item is Sticker || item is Words
}

/** The things of a page, from the lowest to the topmost. [kept] pages stay when they are empty. */
data class Page(val things: List<Thing> = emptyList(), val kept: Boolean = false) {
    val items get() = things.map { it.item }.filter { it is AppItem || it is Folder }
    val widgets get() = things.map { it.item }.filterIsInstance<Widget>()
}

/** A place on a page in dp. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun meets(other: Box) = left < other.right - 2 && other.left < right - 2 && top < other.bottom - 2 && other.top < bottom - 2
}

/** How large a page is, in dp, and the places on it. */
data class Room(
    val width: Int, val height: Int, val columns: Int = 4,
    /** 0 is as many as fit well. */
    val wantedRows: Int = 0,
    val wantedIcon: Int = 60,
    /** The height of a name with the gap above it. 0 without names. */
    val label: Int = 24,
    /** Whether things lie anywhere, or only in the places. */
    val free: Boolean = true,
) {
    private val inner get() = (height - TOP).coerceAtLeast(40)
    /** How many rows this screen can show. */
    val rowChoices get() = 1..(inner / (MIN_ICON + label + 4)).coerceAtLeast(1)
    val rows get() = (if (wantedRows > 0) wantedRows else inner / (68 + label)).coerceIn(rowChoices)
    val cellWidth get() = (width - 2f * SIDE) / columns
    val cellHeight get() = inner.toFloat() / rows
    val icon get() = minOf(wantedIcon.toFloat(), cellWidth - 6, cellHeight - label - 4).toInt().coerceAtLeast(24)

    /** How many places an item covers. */
    fun span(item: Item): Pair<Int, Int> = when (item) {
        is Folder -> if (item.large && rows > 1) 2 to 2 else 1 to 1
        is Widget -> (if (item.wide) columns else columns / 2) to ceil((item.rows * 82f - 6) / cellHeight).toInt().coerceIn(1, rows)
        else -> 1 to 1
    }

    /** How wide and high a thing is drawn, without its name. */
    fun size(thing: Thing): Pair<Float, Float> {
        val (columns, rows) = span(thing.item)
        return when (val item = thing.item) {
            is Widget -> (if (thing.size > 0) thing.size.toFloat() else if (free && !item.wide) width / 2f - SIDE - GAP else columns * cellWidth - GAP) to (if (thing.high > 0) thing.high.toFloat() else high(item))
            is Folder -> (if (thing.size > 0) thing.size.toFloat() else if (item.large) minOf(2 * cellWidth - 20, 2 * cellHeight - label - 14) else icon.toFloat()).let { it to it }
            is Words -> (if (thing.size > 0) thing.size else 30).let { it * .55f * item.text.length to it * 1.3f }
            is Sticker -> (if (thing.size > 0) thing.size else 90).toFloat().let { it to it }
            is AppItem -> (if (thing.size > 0) thing.size else icon).toFloat().let { it to it }
        }
    }

    /** Only a grid makes a widget higher than it wants to be. */
    private fun high(widget: Widget) = (span(widget).second * cellHeight - GAP).let { if (free) minOf(it, widget.rows * 82f - GAP) else it }

    private fun under(item: Item) = if (item is AppItem || item is Folder) label else 0

    /** What a thing covers, with its name. */
    fun box(thing: Thing): Box {
        val (wide, high) = size(thing)
        val x = thing.x * width; val y = thing.y * height
        return Box(x - wide / 2, y - high / 2, x + wide / 2, y + high / 2 + if (thing.named) under(thing.item) else 0)
    }
    fun touch(a: Thing, b: Thing) = box(a).meets(box(b))

    /** The middle of an item in a place, as parts of the page. */
    fun cell(item: Item, column: Int, row: Int): Pair<Float, Float> {
        val (columns, rows) = span(item)
        // A widget that is lower than its places lies at their top.
        if (item is Widget) return (SIDE + (column + columns / 2f) * cellWidth) / width to (TOP + row * cellHeight + (GAP + high(item)) / 2f) / height
        return (SIDE + (column + columns / 2f) * cellWidth) / width to (TOP + (row + rows / 2f) * cellHeight - under(item) / 2f) / height
    }

    /** Every place an item can have, row by row. */
    fun cells(item: Item): List<Pair<Float, Float>> {
        val (wide, high) = span(item)
        return (0..rows - high).flatMap { r -> (0..columns - wide).map { c -> cell(item, c, r) } }
    }

    companion object {
        const val SIDE = 14
        const val TOP = 8
        const val GAP = 12
        private const val MIN_ICON = 44
    }
}

/** Where a dragged thing is dropped. */
sealed interface Target {
    data class At(val page: Int, val x: Float, val y: Float) : Target
    /** The first free place on a page. */
    data class Free(val page: Int) : Target
    data class Onto(val id: String) : Target
    data class Dock(val index: Int) : Target
}

/** What is where on the home screen. Every change gives a new layout. */
data class Layout(
    val pages: List<Page> = listOf(Page()), val dock: List<Item> = emptyList(),
    /** Apps that were removed from Home. Search still finds them. */
    val hidden: Set<String> = emptySet(), private val next: Int = 1,
    /** The page that Home opens on. */
    val main: Int = 0,
) {
    private val all get() = pages.flatMap { page -> page.things.map { it.item } } + dock
    fun folder(id: String) = all.filterIsInstance<Folder>().find { it.id == id }
    fun widget(id: String) = all.filterIsInstance<Widget>().find { it.id == id }
    fun thing(id: String) = pages.firstNotNullOfOrNull { page -> page.things.find { it.id == id } }
    /** Pages and people of other apps on Home. */
    val pins get() = all.flatMap { if (it is Folder) it.apps else listOf(it.id) }.filter { it.startsWith(PIN) }.toSet()
    fun holds(app: String) = all.any { it.id == app || it is Folder && app in it.apps }
    /** Android's numbers of all widgets. */
    val numbers get() = all.filterIsInstance<Widget>().flatMap { it.all }.map { it.number }.toSet()

    private fun mapItems(change: (Item) -> Item?) =
        copy(pages = pages.map { page -> page.copy(things = page.things.mapNotNull { thing -> change(thing.item)?.let { if (it === thing.item) thing else thing.copy(item = it) } }) }, dock = dock.mapNotNull(change))

    /** Folders with one app become that app, and empty ones go. */
    private fun tidied() = mapItems { if (it is Folder && it.apps.size < 2) it.apps.firstOrNull()?.let(::AppItem) else it }
        // An app that comes out of a large folder does not stay as large.
        .let { new -> new.copy(pages = new.pages.map { page -> page.copy(things = page.things.map { if (it.item is AppItem && folderWith(it.id) && it.size > 0) it.copy(size = 0) else it }) }) }.trimmed()
    private fun folderWith(app: String) = all.any { it is Folder && app in it.apps }

    private fun without(id: String) = mapItems { if (it.id == id) null else if (it is Folder && id in it.apps) it.copy(apps = it.apps - id) else it }.copy(hidden = hidden - id)

    private fun trimmed(): Layout {
        val stay = pages.indices.filter { pages[it].things.isNotEmpty() || pages[it].kept }.ifEmpty { listOf(0) }
        return if (stay.size == pages.size) this else copy(pages = stay.map(pages::get), main = stay.count { it < main }.coerceAtMost(stay.lastIndex))
    }

    private fun onPage(number: Int, job: (Page) -> Page) = copy(pages = pages.mapIndexed { i, page -> if (i == number) job(page) else page })
    private fun withPage(number: Int) = if (number < pages.size) this else copy(pages = pages + Page())

    /**
     * Moves or adds an app, folder or widget. Nothing changes when there is no room for it.
     * With [large], a new folder becomes a large one if that room has a free place for it.
     */
    fun place(id: String, target: Target, large: Room? = null, dockSize: Int = 4): Layout {
        val old = thing(id)
        val item = old?.item ?: dock.find { it.id == id } ?: AppItem(id)
        val thing = old ?: Thing(item)
        val rest = without(id)
        return when (target) {
            is Target.At -> rest.withPage(target.page).let { grown -> grown.onPage(target.page.coerceIn(grown.pages.indices)) { it.copy(things = it.things + thing.copy(x = target.x.coerceIn(0f, 1f), y = target.y.coerceIn(0f, 1f))) } }
            is Target.Free -> rest.withPage(target.page).let { grown -> grown.onPage(target.page.coerceIn(grown.pages.indices)) { it.copy(things = it.things + thing.copy(x = -1f, y = -1f)) } }
            is Target.Dock -> {
                if (item !is AppItem && item !is Folder || rest.dock.size >= dockSize) return this
                val before = dock.indexOfFirst { it.id == id }
                val index = if (before in 0 until target.index) target.index - 1 else target.index
                rest.copy(dock = rest.dock.toMutableList().apply { add(index.coerceIn(0, size), if (item is Folder) item.copy(large = false) else item) })
            }
            is Target.Onto -> {
                if (target.id == id) return this
                val under = all.find { it.id == target.id } ?: return this
                when {
                    item is Widget -> if (under !is Widget || item.more.isNotEmpty()) return this else rest.mapItems { if (it.id == target.id && it is Widget) it.copy(more = it.more + item) else it }
                    item !is AppItem -> return this
                    under is Folder -> rest.mapItems { if (it.id == target.id && it is Folder) it.copy(apps = it.apps + id) else it }
                    under !is AppItem -> return this
                    else -> rest.mapItems { if (it.id == target.id) Folder(next, "Folder", listOf(it.id, id)) else it }.copy(next = next + 1).let { new -> if (large != null) new.enlarged("folder:$next", large) else new }
                }
            }
        }.tidied()
    }

    /** Makes a folder large, beside its old place if other things are in the way. It stays small when the page is full. */
    fun enlarged(id: String, room: Room): Layout {
        val page = pages.indexOfFirst { page -> page.things.any { it.id == id } }
        val thing = pages.getOrNull(page)?.things?.find { it.id == id } ?: return this
        val big = thing.copy(item = (thing.item as? Folder ?: return this).copy(large = true), size = 0)
        val others = pages[page].things.filter { it.id != id && !it.loose }
        val place = room.cells(big.item).sortedBy { (x, y) -> abs(x - thing.x) * room.width + abs(y - thing.y) * room.height }
            .map { (x, y) -> big.copy(x = x, y = y) }.find { one -> others.none { it.placed && room.touch(it, one) } } ?: return this
        return onPage(page) { it.copy(things = it.things.map { one -> if (one.id == id) place else one }) }
    }

    fun remove(id: String) = without(id).tidied().let { if (thing(id)?.item !is AppItem && (folder(id) != null || thing(id) != null) || id.startsWith(PIN)) it else it.copy(hidden = it.hidden + id) }

    /** Changes how a thing lies on its page. */
    fun edit(id: String, job: (Thing) -> Thing) = copy(pages = pages.map { page -> page.copy(things = page.things.map { if (it.id == id) job(it) else it }) })
    fun editFolder(id: String, job: (Folder) -> Folder) = mapItems { if (it is Folder && it.id == id) job(it) else it }
    fun toFront(id: String) = copy(pages = pages.map { page -> page.copy(things = page.things.sortedBy { it.id == id }) })
    fun toBack(id: String) = copy(pages = pages.map { page -> page.copy(things = page.things.sortedBy { it.id != id }) })

    /** Puts the apps of a folder back on its page. */
    fun open(folder: String): Layout {
        val apps = (folder(folder) ?: return this).apps
        if (dock.any { it.id == folder }) return copy(dock = dock.filter { it.id != folder }).onPage(0) { it.copy(things = it.things + apps.map { app -> Thing(AppItem(app)) }) }
        return copy(pages = pages.map { page ->
            page.copy(things = page.things.flatMap { thing -> if (thing.id == folder) apps.mapIndexed { i, app -> if (i == 0) thing.copy(item = AppItem(app), size = 0) else Thing(AppItem(app)) } else listOf(thing) })
        })
    }

    fun rename(folder: String, name: String) = editFolder(folder) { it.copy(name = name) }

    // Pages

    fun addPage(at: Int) = copy(pages = pages.take(at) + Page(kept = true) + pages.drop(at), main = if (at <= main) main + 1 else main)
    fun removePage(number: Int): Layout {
        val left = pages.filterIndexed { i, _ -> i != number }.ifEmpty { listOf(Page()) }
        val gone = pages[number].items.flatMap { if (it is Folder) it.apps else listOf(it.id) }
        return copy(pages = left, main = (if (number < main) main - 1 else main).coerceAtMost(left.lastIndex), hidden = hidden + gone)
    }
    fun keepPage(number: Int, kept: Boolean) = onPage(number) { it.copy(kept = kept) }.trimmed()
    fun pageOf(id: String) = pages.indexOfFirst { page -> page.things.any { it.id == id } }.coerceAtLeast(0)

    // Widgets, stickers and words

    fun add(widget: Widget, page: Int) = onPage(page.coerceIn(pages.indices)) { it.copy(things = it.things + Thing(widget)) }

    /** Adds a widget to the first page from [page] on with room for it, or to a new page. Nothing is pushed away. */
    fun add(widget: Widget, page: Int, room: Room): Layout {
        for (i in page.coerceIn(pages.indices)..pages.lastIndex) place(Thing(widget), pages[i].things, room)?.let { thing -> return onPage(i) { it.copy(things = it.things + thing) } }
        val at = (page + 1).coerceIn(1, pages.size)
        return addPage(at).onPage(at) { Page(listOf(Thing(widget))) }.settle(room)
    }

    /** Takes one widget away, also out of a stack. */
    fun removeWidget(number: Int) = mapItems { item ->
        if (item !is Widget || item.all.none { it.number == number }) item
        else item.all.filter { it.number != number }.let { left -> left.firstOrNull()?.copy(more = left.drop(1)) }
    }.trimmed()

    fun onlyWidgets(stay: (Widget) -> Boolean) = mapItems { item -> if (item !is Widget || item.all.all(stay)) item else item.all.filter(stay).let { left -> left.firstOrNull()?.copy(more = left.drop(1)) } }.trimmed()

    /** Takes a widget out of a stack and puts it beside it. */
    fun unstack(id: String, index: Int): Layout {
        val out = widget(id)?.all?.getOrNull(index) ?: return this
        return removeWidget(out.number).let { rest -> rest.add(out, pageOf(id).coerceIn(rest.pages.indices)) }
    }

    fun addSticker(picture: String, page: Int) = onPage(page) { it.copy(things = it.things + Thing(Sticker(next, picture), .5f, .35f)) }.copy(next = next + 1)
    fun addWords(text: String, page: Int) = onPage(page) { it.copy(things = it.things + Thing(Words(next, text), .5f, .35f)) }.copy(next = next + 1)
    /** The thing that was added last. */
    val newest get() = pages.flatMap { it.things }.map { it.item }.find { it is Sticker && it.number == next - 1 || it is Words && it.number == next - 1 }?.id

    // Apps on the phone

    /** Follows apps that were installed or removed. New ones come to Home only with [everyApp]; the app drawer has them anyway. */
    fun sync(installed: List<String>, everyApp: Boolean = false): Layout {
        if (installed.isEmpty()) return this
        val there = installed.toSet()
        val left = mapItems { item -> if (item is Folder) (if (item.apps.all(there::contains)) item else item.copy(apps = item.apps.filter(there::contains))) else item.takeIf { it !is AppItem || it.id in there } }
            .tidied().let { it.copy(hidden = it.hidden.filter(there::contains).toSet()) }
        return if (everyApp) left.append(installed.filter { it !in left.hidden }) else left
    }

    /** Puts what is not on Home yet on the last page. */
    private fun append(apps: List<String>): Layout {
        val new = apps.filter { !holds(it) && !it.startsWith(PIN) }.ifEmpty { return this }
        return onPage(pages.lastIndex) { it.copy(things = it.things + new.map { app -> Thing(AppItem(app)) }) }
    }

    /** Puts all apps on Home, also those that were removed from it. The first page stays as it is. */
    fun withEveryApp(installed: List<String>): Layout =
        if (installed.all { holds(it) || it.startsWith(PIN) }) copy(hidden = emptySet()) else copy(pages = if (pages.size == 1) pages + Page() else pages, hidden = emptySet()).append(installed)

    /** The dock holds [count] at most. The rest goes to the main page. */
    fun dock(count: Int) = if (dock.size <= count) this else copy(dock = dock.take(count)).onPage(main) { it.copy(things = it.things + dock.drop(count).map { item -> Thing(item) }) }

    // Places

    /** Gives a thing the first free place, for apps after the last one on the page. Null when there is none. */
    private fun place(thing: Thing, others: List<Thing>, room: Room): Thing? {
        val solid = others.filter { it.placed && !it.loose }.map(room::box)
        val spots = room.cells(thing.item).map { (x, y) -> thing.copy(x = x, y = y) }
        val last = if (thing.item is Widget) null else others.filter { it.placed && (it.item is AppItem || it.item is Folder) }.maxWithOrNull(compareBy({ (it.y * room.height / room.cellHeight).toInt() }, { it.x }))
        val row = last?.let { (it.y * room.height / room.cellHeight).toInt() }
        val after = if (last == null) spots else spots.partition { spot -> (spot.y * room.height / room.cellHeight).toInt().let { it > row!! || it == row && spot.x > last.x } }.let { (a, b) -> a + b }
        return after.find { spot -> room.box(spot).let { box -> solid.none(box::meets) } }
    }

    /** Whether a thing lies exactly in one of the places. */
    private fun Thing.fits(room: Room) = size == 0 && high == 0 && turn == 0 && room.cells(item).any { (px, py) -> abs(px - x) * room.width < 1f && abs(py - y) * room.height < 1f }

    /** Puts everything on a page in the nearest free place of the grid. What finds none, comes without a place. */
    private fun List<Thing>.inPlaces(room: Room, stays: (Thing) -> Boolean): List<Thing> {
        val (still, moving) = partition { it.loose || !it.placed || stays(it) }
        val solid = still.filter { it.placed && !it.loose }.toMutableList()
        // What was moved last is topmost, and gets its place first. Large things need their place more than small ones.
        val done = HashMap<String, Thing>()
        val first = moving.lastOrNull()
        for (thing in listOfNotNull(first) + moving.filter { it !== first }.sortedWith(compareByDescending<Thing> { room.span(it.item).let { (a, b) -> a * b } }.thenByDescending { it.fits(room) })) {
            val plain = thing.copy(size = 0, high = 0, turn = 0)
            val new = room.cells(thing.item).map { (x, y) -> plain.copy(x = x, y = y) }.sortedBy { val dx = (it.x - thing.x) * room.width; val dy = (it.y - thing.y) * room.height; dx * dx + dy * dy }
                .find { spot -> solid.none { room.touch(it, spot) } }
            if (new != null) solid += new
            done[thing.id] = new ?: plain.copy(x = -1f, y = -1f)
        }
        return map { done[it.id] ?: it }
    }

    /** Puts the things of a page in neat rows. What is locked stays, and so do widgets and large folders. */
    fun tidy(page: Int, room: Room) = onPage(page) { one -> one.copy(things = one.things.inPlaces(room) { it.locked || it.item is Widget || it.item is Folder && it.item.large }) }.settle(room)

    /** Gives a place to everything that has none. What finds no place on its page goes to the next one. */
    fun settle(room: Room): Layout {
        val result = ArrayList<Page>()
        var waiting = emptyList<Thing>()
        var number = 0
        while (number < pages.size || waiting.isNotEmpty()) {
            val page = pages.getOrNull(number++) ?: Page()
            var things = waiting.filter { new -> page.things.none { it.id == new.id } } + page.things
            waiting = emptyList()
            things = if (room.free) things.map { it.inside(room) } else things.inPlaces(room) { false }
            val missing = things.filter { !it.placed }
            if (missing.isNotEmpty()) {
                val done = things.filter { it.placed }.toMutableList()
                val left = ArrayList<Thing>()
                val apps = missing.filter { it.item !is Widget }
                // A page of only new things has its widgets at the top and its icons at the bottom, where the thumb is.
                val low = apps.isNotEmpty() && done.none { !it.loose } && apps.all { room.span(it.item) == 1 to 1 }
                for (thing in missing.filter { it.item is Widget }) place(thing, done, room)?.let(done::add) ?: left.add(thing)
                val bottom = if (!low) null else apps.mapIndexed { i, thing ->
                    val rows = (apps.size + room.columns - 1) / room.columns
                    if (rows > room.rows) null else room.cell(thing.item, i % room.columns, room.rows - rows + i / room.columns).let { (x, y) -> thing.copy(x = x, y = y) }
                }.takeIf { all -> all.all { new -> new != null && done.none { !it.loose && room.touch(it, new) } } }?.filterNotNull()
                if (bottom != null) done += bottom else for (thing in apps) place(thing, done, room)?.let(done::add) ?: left.add(thing)
                // One thing always gets a place, so that this ends on every screen.
                if (done.none { !it.loose } && left.isNotEmpty()) left.removeAt(0).let { first -> done += room.cell(first.item, 0, 0).let { (x, y) -> first.copy(x = x.coerceIn(0f, 1f), y = y.coerceIn(0f, 1f)) } }
                val order = things.map { it.id }
                things = done.sortedBy { order.indexOf(it.id) }
                waiting = left
            }
            result += page.copy(things = things)
        }
        return if (result == pages) this else copy(pages = result)
    }

    /** At least the middle of a thing is on the screen. */
    private fun Thing.inside(room: Room): Thing {
        if (!placed) return this
        val side = (20f / room.width); val end = (20f / room.height)
        val nx = x.coerceIn(side, 1 - side); val ny = y.coerceIn(end, (1 - end).coerceAtLeast(end))
        return if (nx == x && ny == y) this else copy(x = nx, y = ny)
    }

    // The file

    fun save(): String {
        fun item(it: Item): JSONObject = when (it) {
            is AppItem -> JSONObject().put("app", it.id)
            is Folder -> JSONObject().put("folder", it.number).put("name", it.name).put("apps", JSONArray(it.apps)).put("large", it.large).put("color", it.color)
            is Widget -> JSONObject().put("widget", it.number).put("kind", it.kind).put("wide", it.wide).put("rows", it.rows).put("more", JSONArray(it.more.map(::item)))
            is Sticker -> JSONObject().put("sticker", it.number).put("picture", it.picture)
            is Words -> JSONObject().put("words", it.number).put("text", it.text)
        }
        return JSONObject().put("next", next).put("main", main).put("dock", JSONArray(dock.map(::item))).put("hidden", JSONArray(hidden.toList())).put("pages", JSONArray(pages.map { page ->
            JSONObject().put("kept", page.kept).put("things", JSONArray(page.things.map {
                item(it.item).put("x", it.x.toDouble()).put("y", it.y.toDouble()).put("size", it.size).put("high", it.high).put("turn", it.turn).put("named", it.named).put("locked", it.locked)
            }))
        })).toString()
    }

    companion object {
        /** Null when the text is damaged. */
        fun load(text: String): Layout? = try {
            val json = JSONObject(text)
            fun JSONArray.objects() = List(length()) { getJSONObject(it) }
            fun JSONArray.texts() = List(length()) { getString(it) }
            fun widget(it: JSONObject, number: String): Widget =
                Widget(it.getInt(number), it.getString("kind"), it.getBoolean("wide"), it.getInt("rows").coerceIn(1, 5), it.optJSONArray("more")?.objects().orEmpty().map { one -> widget(one, "widget") })
            fun item(it: JSONObject): Item = when {
                it.has("folder") -> Folder(it.getInt("folder"), it.getString("name"), it.getJSONArray("apps").texts(), it.optBoolean("large"), it.optInt("color", -1))
                it.has("widget") -> widget(it, "widget")
                it.has("sticker") -> Sticker(it.getInt("sticker"), it.getString("picture"))
                it.has("words") -> Words(it.getInt("words"), it.getString("text").take(80))
                else -> AppItem(it.getString("app"))
            }
            fun part(it: JSONObject, name: String) = it.optDouble(name, -1.0).toFloat().let { part -> if (part.isNaN() || part < 0) -1f else part.coerceAtMost(1f) }
            val pages = json.getJSONArray("pages").objects().map { page ->
                if (!page.has("things")) Page(page.getJSONArray("widgets").objects().map { Thing(widget(it, "number")) } + page.getJSONArray("items").objects().map { Thing(item(it)) }) // from before things had places
                else Page(page.getJSONArray("things").objects().map {
                    val x = part(it, "x"); val y = part(it, "y")
                    Thing(item(it), if (y < 0) -1f else x, if (x < 0) -1f else y, it.optInt("size").coerceIn(0, 400), it.optInt("high").coerceIn(0, 800), it.optInt("turn").coerceIn(-180, 180), it.optBoolean("named", true), it.optBoolean("locked"))
                }, page.optBoolean("kept"))
            }.ifEmpty { listOf(Page()) }
            Layout(pages, json.getJSONArray("dock").objects().map(::item), json.getJSONArray("hidden").texts().toSet(), json.getInt("next"), json.optInt("main").coerceIn(pages.indices))
        } catch (_: JSONException) {
            null
        }

        private val DOCK = listOf("Phone", "Messages", "Browser", "Camera")
        private val FIRST = listOf("Gallery", "Files", "Store", "Themes", "Settings", "Calendar", "Notes")
        private val TOOLS = listOf("Calculator", "Clock", "Recorder", "Weather")

        /** The layout of a new phone. The other apps are in the app drawer. [usual] says which app is the Phone app, the Camera and so on. */
        fun first(apps: List<String>, usual: Map<String, String>): Layout {
            fun some(names: List<String>) = names.mapNotNull(usual::get).filter(apps::contains).distinct()
            val dock = some(DOCK)
            val front = some(FIRST) - dock.toSet()
            val tools = some(TOOLS) - dock.toSet() - front.toSet()
            val folder = if (tools.size > 1) listOf(Folder(1, "Tools", tools)) else tools.map(::AppItem)
            return Layout(listOf(Page((listOf(Widget(-1, "today", false, 2), Widget(-2, "battery", false, 2)) + front.map(::AppItem) + folder).map { Thing(it) })), dock.map(::AppItem), next = 2)
        }
    }
}
