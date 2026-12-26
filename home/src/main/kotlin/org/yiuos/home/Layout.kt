package org.yiuos.home

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Something on a page or in the dock. */
sealed interface Item { val id: String }
data class AppItem(override val id: String) : Item
data class Folder(val number: Int, val name: String, val apps: List<String>) : Item {
    override val id get() = "folder:$number"
}

/** [number] is Android's number for the widget. Widgets of Home itself have a number below zero. */
data class Widget(val number: Int, val kind: String, val wide: Boolean, val rows: Int)

data class Page(val widgets: List<Widget> = emptyList(), val items: List<Item> = emptyList()) {
    /** Widgets from top to bottom. Two narrow ones share a line. */
    val lines: List<List<Widget>> get() {
        val lines = ArrayList<MutableList<Widget>>()
        for (widget in widgets) {
            val last = lines.lastOrNull()
            if (!widget.wide && last?.size == 1 && !last[0].wide) last += widget else lines += mutableListOf(widget)
        }
        return lines
    }
}

/** How much fits on a page, in dp. */
data class Room(val height: Int, val iconRow: Int = 100) {
    fun fits(page: Page) = page.lines.sumOf { line -> heightOf(line.maxOf { it.rows }) + GAP } + (page.items.size + COLUMNS - 1) / COLUMNS * iconRow <= height

    companion object {
        const val COLUMNS = 4
        const val GAP = 12
        fun heightOf(rows: Int) = rows * 82 - GAP
    }
}

/** Where a dragged thing is dropped. Positions count the thing itself, if it is on the same page. */
sealed interface Target {
    data class At(val page: Int, val index: Int) : Target
    data class Onto(val id: String) : Target
    data class Dock(val index: Int) : Target
}

/** What is where on the home screen. Every change gives a new layout. */
data class Layout(
    val pages: List<Page> = listOf(Page()), val dock: List<Item> = emptyList(),
    /** Apps that were removed from Home. Search still finds them. */
    val hidden: Set<String> = emptySet(), private val next: Int = 1,
) {
    private val all get() = pages.flatMap { it.items } + dock
    fun folder(id: String) = all.filterIsInstance<Folder>().find { it.id == id }
    fun holds(app: String) = all.any { it.id == app || it is Folder && app in it.apps }

    private fun mapItems(change: (List<Item>) -> List<Item>) = copy(pages = pages.map { it.copy(items = change(it.items)) }, dock = change(dock))

    /** Folders with one app become that app, and empty ones go. */
    private fun List<Item>.tidied() = mapNotNull { if (it is Folder && it.apps.size < 2) it.apps.firstOrNull()?.let(::AppItem) else it }

    private fun without(id: String) = mapItems { items ->
        items.filter { it.id != id }.map { if (it is Folder && id in it.apps) it.copy(apps = it.apps - id) else it }
    }.copy(hidden = hidden - id)

    private fun List<Item>.with(item: Item, index: Int, before: List<Item>): List<Item> {
        val old = before.indexOfFirst { it.id == item.id }
        val at = if (old in 0 until index) index - 1 else index
        return toMutableList().apply { add(at.coerceIn(0, size), item) }
    }

    /** Moves or adds an app or folder. Nothing changes when there is no room for it. */
    fun place(id: String, target: Target): Layout {
        val item = folder(id) ?: AppItem(id)
        val rest = without(id)
        return when (target) {
            is Target.At -> {
                val grown = if (target.page < pages.size) rest else rest.copy(pages = rest.pages + Page())
                val page = target.page.coerceIn(grown.pages.indices)
                grown.copy(pages = grown.pages.mapIndexed { i, p ->
                    if (i == page) p.copy(items = p.items.with(item, target.index, pages.getOrNull(page)?.items.orEmpty())) else p
                })
            }
            is Target.Dock -> if (rest.dock.size >= Room.COLUMNS) return this else rest.copy(dock = rest.dock.with(item, target.index, dock))
            is Target.Onto -> {
                if (item is Folder || target.id == id) return this
                val folder = folder(target.id)
                // An app that lies on its own folder's place, or on nothing, stays.
                if (folder == null && all.none { it.id == target.id }) return this
                rest.mapItems { items ->
                    items.map {
                        when {
                            it.id != target.id -> it
                            it is Folder -> it.copy(apps = it.apps + id)
                            else -> Folder(next, "Folder", listOf(it.id, id))
                        }
                    }
                }.copy(next = if (folder == null) next + 1 else next)
            }
        }.tidy()
    }

    private fun tidy() = mapItems { it.tidied() }.trimmed()
    private fun trimmed() = copy(pages = pages.filterIndexed { i, page -> i == 0 || page.widgets.isNotEmpty() || page.items.isNotEmpty() })

    fun remove(app: String) = without(app).tidy().let { it.copy(hidden = it.hidden + app) }

    /** Puts the apps of a folder back on its page. */
    fun open(folder: String): Layout {
        val apps = folder(folder)?.apps.orEmpty()
        if (dock.any { it.id == folder }) {
            val rest = copy(dock = dock.filter { it.id != folder })
            return rest.copy(pages = rest.pages.mapIndexed { i, p -> if (i == 0) p.copy(items = p.items + apps.map(::AppItem)) else p })
        }
        return copy(pages = pages.map { page -> page.copy(items = page.items.flatMap { if (it.id == folder) apps.map(::AppItem) else listOf(it) }) })
    }

    fun rename(folder: String, name: String) = mapItems { items -> items.map { if (it is Folder && it.id == folder) it.copy(name = name) else it } }

    fun add(widget: Widget, page: Int) = copy(pages = pages.mapIndexed { i, p -> if (i == page.coerceIn(pages.indices)) p.copy(widgets = p.widgets + widget) else p })

    /** Adds a widget to the first page from [page] on with room for it, or to a new page. No app is pushed away. */
    fun add(widget: Widget, page: Int, room: Room): Layout {
        val free = (page.coerceIn(pages.indices)..pages.lastIndex).find { i -> room.fits(pages[i].copy(widgets = pages[i].widgets + widget)) }
        return if (free != null) add(widget, free) else (page + 1).coerceIn(1, pages.size).let { copy(pages = pages.take(it) + Page(listOf(widget)) + pages.drop(it)) }
    }
    fun pageOf(widget: Int) = pages.indexOfFirst { page -> page.widgets.any { it.number == widget } }.coerceAtLeast(0)
    fun removeWidget(number: Int) = copy(pages = pages.map { page -> page.copy(widgets = page.widgets.filter { it.number != number }) }).trimmed()
    fun moveWidget(number: Int, page: Int, index: Int): Layout {
        val widget = pages.flatMap { it.widgets }.find { it.number == number } ?: return this
        val grown = if (page < pages.size) pages else pages + Page()
        return copy(pages = grown.mapIndexed { i, p ->
            val old = p.widgets.indexOf(widget)
            val rest = p.widgets - widget
            if (i != page.coerceIn(grown.indices)) p.copy(widgets = rest)
            else p.copy(widgets = rest.toMutableList().apply { add((if (old in 0 until index) index - 1 else index).coerceIn(0, size), widget) })
        }).trimmed()
    }

    /** Follows apps that were installed or removed. New ones come to Home only with [everyApp]; the app drawer has them anyway. */
    fun sync(installed: List<String>, everyApp: Boolean = false): Layout {
        if (installed.isEmpty()) return this
        val there = installed.toSet()
        val left = mapItems { items ->
            items.mapNotNull { item ->
                if (item is Folder) item.copy(apps = item.apps.filter(there::contains)) else item.takeIf { it.id in there }
            }
        }.tidy().let { it.copy(hidden = it.hidden.filter(there::contains).toSet()) }
        return if (everyApp) left.append(installed.filter { it !in left.hidden }) else left
    }

    /** Puts what is not on Home yet at the end of the last page. */
    private fun append(apps: List<String>): Layout {
        val new = apps.filter { !holds(it) }.ifEmpty { return this }
        return copy(pages = pages.dropLast(1) + pages.last().let { it.copy(items = it.items + new.map(::AppItem)) })
    }

    /** Puts all apps on Home, also those that were removed from it. The first page stays as it is. */
    fun withEveryApp(installed: List<String>): Layout =
        if (installed.all(::holds)) copy(hidden = emptySet()) else copy(pages = if (pages.size == 1) pages + Page() else pages, hidden = emptySet()).append(installed)

    /** Moves what does not fit to the next page, in the same order. */
    fun settle(room: Room): Layout {
        val result = ArrayList<Page>()
        val waiting = ArrayDeque(pages)
        while (waiting.isNotEmpty()) {
            var page = waiting.removeFirst()
            val items = ArrayDeque<Item>()
            val widgets = ArrayDeque<Widget>()
            // One thing always stays, so that this ends on every screen.
            while (!room.fits(page) && page.items.size + page.widgets.size > 1) {
                if (page.items.isNotEmpty()) { items.addFirst(page.items.last()); page = page.copy(items = page.items.dropLast(1)) }
                else { widgets.addFirst(page.widgets.last()); page = page.copy(widgets = page.widgets.dropLast(1)) }
            }
            result += page
            if (items.isNotEmpty() || widgets.isNotEmpty()) {
                val after = waiting.removeFirstOrNull() ?: Page()
                waiting.addFirst(Page(widgets + after.widgets, items + after.items))
            }
        }
        return copy(pages = result)
    }

    fun save(): String {
        fun items(list: List<Item>) = JSONArray(list.map {
            if (it is Folder) JSONObject().put("folder", it.number).put("name", it.name).put("apps", JSONArray(it.apps)) else JSONObject().put("app", it.id)
        })
        return JSONObject().put("next", next).put("dock", items(dock)).put("hidden", JSONArray(hidden.toList())).put("pages", JSONArray(pages.map { page ->
            JSONObject().put("items", items(page.items)).put("widgets", JSONArray(page.widgets.map {
                JSONObject().put("number", it.number).put("kind", it.kind).put("wide", it.wide).put("rows", it.rows)
            }))
        })).toString()
    }

    companion object {
        /** Null when the text is damaged. */
        fun load(text: String): Layout? = try {
            val json = JSONObject(text)
            fun JSONArray.texts() = List(length()) { getString(it) }
            fun items(list: JSONArray) = List(list.length()) { i ->
                list.getJSONObject(i).let { if (it.has("folder")) Folder(it.getInt("folder"), it.getString("name"), it.getJSONArray("apps").texts()) else AppItem(it.getString("app")) }
            }
            val pages = json.getJSONArray("pages")
            Layout(
                List(pages.length()) { i ->
                    val page = pages.getJSONObject(i)
                    val widgets = page.getJSONArray("widgets")
                    Page(List(widgets.length()) { w -> widgets.getJSONObject(w).let { Widget(it.getInt("number"), it.getString("kind"), it.getBoolean("wide"), it.getInt("rows").coerceIn(1, 5)) } }, items(page.getJSONArray("items")))
                }.ifEmpty { listOf(Page()) },
                items(json.getJSONArray("dock")), json.getJSONArray("hidden").texts().toSet(), json.getInt("next"),
            )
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
            return Layout(listOf(Page(listOf(Widget(-1, "today", false, 2), Widget(-2, "battery", false, 2)), front.map(::AppItem) + folder)), dock.map(::AppItem), next = 2)
        }
    }
}
