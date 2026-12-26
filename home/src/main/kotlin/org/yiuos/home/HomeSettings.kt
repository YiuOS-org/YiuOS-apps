package org.yiuos.home

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A choice with the words that the person sees. */
interface Named { val label: String }

enum class Shape(val percent: Int) : Named { Soft(31), Round(50), Square(16); override val label get() = name }
enum class Ink : Named { Automatic, White, Dark; override val label get() = name }
enum class Ground : Named { None, Glass, Solid; override val label get() = name }
enum class Order(override val label: String) : Named { Alphabet("A to Z"), Most("Most used"), Own("My own") }
enum class Turn : Named { Slide, Fade, Depth; override val label get() = name }
enum class Opening : Named { Grow, Fade, None; override val label get() = name }
enum class Mark : Named { Number, Dot, Off; override val label get() = name }
enum class OnIcon(override val label: String) : Named { Nothing("Nothing"), Shortcuts("Its shortcuts"), Widget("Its widget") }
enum class Gesture(override val label: String, internal val new: Act) : Named { Up("Swipe up", Act.Drawer), Down("Swipe down", Act.Notifications), Double("Double tap", Act.Lock), Two("Two fingers down", Act.Controls) }
/** What a gesture does. Opening an app is saved as "app:" and its id. */
enum class Act(override val label: String) : Named {
    Nothing("Nothing"), Drawer("App drawer"), Search("Search"), Notifications("Notifications"), Controls("Controls"), Lock("Lock the screen"), Settings("Home settings");
    companion object { const val APP = "app:"; fun of(text: String?) = entries.find { it.name == text } }
}

/** What the person chose in the settings of Home. */
data class HomeSettings(
    /** Whether every app gets an icon on Home. Otherwise Home has what the person puts there, and the app drawer has everything. */
    val everyApp: Boolean = false,
    /** Whether icons go anywhere, or only in a grid. */
    val free: Boolean = true, val lock: Boolean = false,
    val icon: Int = 60, val shape: Shape = Shape.Soft, val columns: Int = 4, /** 0 is as many as fit. */ val rows: Int = 0,
    val names: Boolean = true, val letters: Int = 14, val ink: Ink = Ink.Automatic, val widgetNames: Boolean = false,
    val dock: Boolean = true, val dockApps: Int = 4, val dockGround: Ground = Ground.None, val search: Boolean = true,
    /** Whether new folders are large. */
    val large: Boolean = true, val folderColor: Int = 0, val folderFull: Boolean = false, val inside: Int = 4,
    val drawer: Boolean = true, val order: Order = Order.Alphabet, val sideways: Boolean = false, val drawerColumns: Int = 4,
    val colours: Boolean = true, val most: Boolean = true, val drawerNames: Boolean = true, val seeThrough: Boolean = false,
    /** Apps that only show after the screen lock. */
    val secret: Set<String> = emptySet(), /** The order of the app drawer that the person made. */ val own: List<String> = emptyList(),
    val gestures: Map<Gesture, String> = emptyMap(), /** If this is on, a swipe that starts on an icon does not open the app drawer. */ val onIcon: OnIcon = OnIcon.Nothing,
    val page: Turn = Turn.Slide, val open: Opening = Opening.Grow, val speed: Int = 100, val round: Boolean = false,
    val badge: Mark = Mark.Number, val stack: Boolean = true, val rotate: Boolean = false,
    /** Widgets that show when the person swipes up on an icon. */
    val peeks: Map<String, Widget> = emptyMap(),
) {
    /** The name of an [Act], or an app. */
    fun gesture(one: Gesture) = gestures[one] ?: one.new.name

    fun save(): String = JSONObject().put("everyApp", everyApp).put("free", free).put("lock", lock).put("icon", icon).put("shape", shape.name).put("columns", columns).put("rows", rows).put("names", names)
        .put("letters", letters).put("ink", ink.name).put("widgetNames", widgetNames).put("dock", dock).put("dockApps", dockApps).put("dockGround", dockGround.name).put("search", search).put("large", large)
        .put("folderColor", folderColor).put("folderFull", folderFull).put("inside", inside).put("drawer", drawer).put("order", order.name).put("sideways", sideways).put("drawerColumns", drawerColumns)
        .put("colours", colours).put("most", most).put("drawerNames", drawerNames).put("seeThrough", seeThrough).put("secret", JSONArray(secret.toList())).put("own", JSONArray(own))
        .put("gestures", JSONObject(gestures.mapKeys { it.key.name })).put("onIcon", onIcon.name).put("page", page.name).put("open", open.name).put("speed", speed).put("round", round)
        .put("badge", badge.name).put("stack", stack).put("rotate", rotate)
        .put("peeks", JSONObject(peeks.mapValues { (_, it) -> JSONObject().put("number", it.number).put("kind", it.kind).put("wide", it.wide).put("rows", it.rows) })).toString()

    companion object {
        /** What is missing or damaged is as on a new phone. */
        fun load(text: String): HomeSettings {
            val json = try { JSONObject(text) } catch (_: JSONException) { return HomeSettings() }
            val new = HomeSettings()
            fun on(name: String, old: Boolean) = json.optBoolean(name, old)
            fun number(name: String, old: Int, range: IntRange) = json.optInt(name, old).coerceIn(range)
            fun <T : Enum<T>> one(name: String, all: List<T>, old: T) = all.find { it.name == json.optString(name) } ?: old
            fun texts(name: String) = json.optJSONArray(name)?.let { list -> List(list.length()) { list.optString(it) } }.orEmpty()
            fun keys(name: String) = json.optJSONObject(name)?.let { it to it.keys().asSequence().toList() }
            return HomeSettings(
                on("everyApp", new.everyApp), on("free", new.free), on("lock", new.lock), number("icon", new.icon, 40..72), one("shape", Shape.entries, new.shape), number("columns", new.columns, 4..6), number("rows", new.rows, 0..8),
                on("names", new.names), number("letters", new.letters, 11..17), one("ink", Ink.entries, new.ink), on("widgetNames", new.widgetNames),
                on("dock", new.dock), number("dockApps", new.dockApps, 4..6), one("dockGround", Ground.entries, new.dockGround), on("search", new.search),
                on("large", new.large), number("folderColor", new.folderColor, 0..5), on("folderFull", new.folderFull), number("inside", new.inside, 3..5),
                on("drawer", new.drawer), one("order", Order.entries, new.order), on("sideways", new.sideways), number("drawerColumns", new.drawerColumns, 4..6),
                on("colours", new.colours), on("most", new.most), on("drawerNames", new.drawerNames), on("seeThrough", new.seeThrough), texts("secret").toSet(), texts("own"),
                keys("gestures")?.let { (all, names) -> names.mapNotNull { name -> Gesture.entries.find { it.name == name }?.let { it to all.optString(name) } }.toMap() }.orEmpty(), one("onIcon", OnIcon.entries, new.onIcon),
                one("page", Turn.entries, new.page), one("open", Opening.entries, new.open), number("speed", new.speed, 50..150), on("round", new.round),
                one("badge", Mark.entries, new.badge), on("stack", new.stack), on("rotate", new.rotate),
                keys("peeks")?.let { (all, names) -> names.mapNotNull { name -> all.optJSONObject(name)?.let { name to Widget(it.optInt("number"), it.optString("kind"), it.optBoolean("wide"), it.optInt("rows", 2).coerceIn(1, 5)) } }.toMap() }.orEmpty(),
            )
        }
    }
}

/** What is in the app drawer, and in which order. */
object Drawers {
    fun sorted(apps: Collection<Entry>, settings: HomeSettings, counts: Map<String, Int>): List<Entry> {
        val names = apps.filter { it.id !in settings.secret }.sortedBy { Search.plain(it.name) }
        return when (settings.order) {
            Order.Alphabet -> names
            Order.Most -> names.sortedByDescending { counts[it.id] ?: 0 }
            Order.Own -> { val place = settings.own.withIndex().associate { it.value to it.index }; names.sortedBy { place[it.id] ?: Int.MAX_VALUE } }
        }
    }

    /** The apps that are opened most. */
    fun most(apps: Collection<Entry>, settings: HomeSettings, counts: Map<String, Int>) =
        apps.filter { it.id !in settings.secret && (counts[it.id] ?: 0) > 0 }.sortedByDescending { counts[it.id] }

    /** Counts an opened app. When one reaches [most], all counts are halved, so that new habits soon win. */
    fun count(counts: Map<String, Int>, app: String, most: Int = 200): Map<String, Int> {
        val new = counts + (app to (counts[app] ?: 0) + 1)
        return if (new.getValue(app) < most) new else new.mapValues { it.value / 2 }.filterValues { it > 0 }
    }
}
