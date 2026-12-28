package org.yiuos.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** What lies on top of the pages. */
sealed interface Over {
    data class InFolder(val id: String) : Over
    data class AddTo(val folder: String) : Over
    data object Searching : Over
    data object Drawer : Over
    data class Menu(val kind: Char, val id: String) : Over
    data class Colours(val folder: String) : Over
    /** Apps to put on the page that is being changed. */
    data object Apps : Over
    data object Stickers : Over
    data object Writing : Over
    data class RemovePage(val number: Int) : Over
    /** The widget of an app, over Home. */
    data class Peek(val app: String) : Over
    /** Android must allow Home to lock the screen. */
    data object AskLock : Over
    data class Pick(val gesture: Gesture) : Over
    data object StartAgain : Over
    data class Widgets(val packageName: String?) : Over
    data object Wallpapers : Over
    /** Another app offers a widget. Nothing is added before the person agrees. */
    class Offered(val offer: Offer) : Over
    /** The same for a page or a person. */
    class Pinning(val pin: Pin) : Over
}

/** What is shown in place of the pages. */
sealed interface View {
    /** Where "back" goes. */
    val before: View? get() = when (this) { Pages, is Edit, Settings -> null; Sort, Secret -> Drawer; else -> Settings }

    data object Pages : View
    /** Everything on a page can be moved, sized and turned. */
    data class Edit(val page: Int) : View
    data object Settings : View
    data object Look : View
    data object Dock : View
    data object Drawer : View
    data object Gestures : View
    data object Sort : View
    data object Secret : View
}

/** The state of the home screen. Changes are saved at once. */
class HomeModel(val device: Device, private val file: File, private val scope: CoroutineScope, private val io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)) {
    var layout by mutableStateOf<Layout?>(null)
        private set
    var settings by mutableStateOf(HomeSettings())
        private set
    private val settingsFile = File(file.path + ".settings")
    private var read = false
    var apps by mutableStateOf(emptyMap<String, Entry>())
        private set
    /** Pages and people that other apps put on Home. */
    private var pins by mutableStateOf(emptyMap<String, Entry>())
    /** What may lie on Home. Pins stay when Android does not tell which there are. */
    private val shown get() = apps.keys.filter { it !in settings.secret } + pins.keys
    var over by mutableStateOf<Over?>(null)
    /** Grows when icons may have changed. */
    var look by mutableStateOf(0)
        private set
    /** The colour of every icon, once the app drawer was opened. */
    var shades by mutableStateOf(emptyMap<String, Shade>())
        private set
    internal var toPage: (Int) -> Unit = {}
    var room by mutableStateOf<Room?>(null)
        private set
    var view by mutableStateOf<View?>(null)
    /** How often each app was opened, for "most used". It stays on this phone. */
    var counts by mutableStateOf(emptyMap<String, Int>())
        private set
    private val countsFile = File(file.path + ".counts")

    /** Reads the apps on the phone, and follows what was installed or removed. */
    fun refresh() = scope.launch {
        val found = withContext(io) { device.pins() }
        val (list, saved) = withContext(io) { device.apps() to if (layout == null && file.exists()) Layout.load(file.readText()) else null }
        if (!read) {
            read = true
            settings = withContext(io) { if (settingsFile.exists()) HomeSettings.load(settingsFile.readText()) else HomeSettings() }
            counts = withContext(io) { try { JSONObject(countsFile.readText()).let { json -> json.keys().asSequence().associateWith { json.optInt(it) } } } catch (_: IOException) { emptyMap() } catch (_: JSONException) { emptyMap() } }
            undoable = withContext(io) { canUndo() }
        }
        val ids = list.map { it.id }
        val old = layout ?: saved ?: Layout.first(ids, withContext(io) { device.usual(list) })
        apps = list.associateBy { it.id }
        pins = found?.associateBy { it.id } ?: (old.pins.associateWith { Entry(it, "", "") } + pins)
        look++
        change { old.sync(shown, settings.everyApp) }
        launch(io) { device.tidyIcons() }
    }

    fun tidy(): Job { val held = layout?.pins; return scope.launch(io) { device.tidyIcons(); if (held != null) device.keepPins(held) } }

    /** Puts a page or a person of another app on Home. */
    fun add(pin: Pin, page: Int) { if (!pin.accept()) return; pins = pins + (pin.entry.id to pin.entry); change { it.place(pin.entry.id, Target.Free(page)) }; toPage(layout!!.pageOf(pin.entry.id)) }
    /** Whether this is an app, or a page or person of one. */
    fun knows(id: String) = id in apps || id in pins
    fun packageOf(id: String) = (apps[id] ?: pins[id])?.packageName.orEmpty()

    /** Adds a widget and goes to where it landed. */
    fun add(widget: Widget, page: Int) {
        if (view is View.Edit) { step { it.add(widget, page).edit(widget.id) { thing -> thing.copy(x = .5f, y = .4f) } }; picked = listOf(widget.id); return }
        change { layout -> room?.let { layout.add(widget, page, it) } ?: layout.add(widget, page) }; toPage(layout!!.pageOf(widget.id)) }

    fun change(job: (Layout) -> Layout) {
        val new = job(layout ?: Layout()).let { changed -> room?.let(changed::settle) ?: changed }
        if (new == layout) return
        layout = new
        write(file, new.save())
    }

    /** Moves or adds something, as the settings want it. */
    fun place(id: String, target: Target) = change { it.place(id, target, room.takeIf { settings.large }, settings.dockApps) }

    /** Changes a setting. */
    fun set(job: (HomeSettings) -> HomeSettings) {
        val old = settings
        // Without an app drawer, an app that is not on Home could not be found.
        val new = job(old).let { if (it.drawer) it else it.copy(everyApp = true) }
        if (new == old) return
        settings = new
        write(settingsFile, new.save())
        if (layout == null) return
        change { now ->
            now.dock(new.dockApps).let { if (new.everyApp && !old.everyApp) it.withEveryApp(shown) else it.sync(shown, new.everyApp) }
        }
    }

    fun opened(app: String) { counts = Drawers.count(counts, app); write(countsFile, JSONObject(counts).toString()) }

    // Changing a page

    private val before = ArrayList<Layout>()
    private var step: String? = null
    /** How many steps can be undone. */
    var steps by mutableStateOf(0)
        private set

    /** What the person has chosen while changing a page. */
    var picked by mutableStateOf(emptyList<String>())

    fun edit(page: Int) {
        picked = emptyList(); before.clear(); steps = 0; step = null; over = null; if (!settings.free) set { it.copy(free = true) }; 
        // The page stays while it is changed, even if everything on it goes.
        wasKept = layout?.pages?.getOrNull(page)?.kept == true
        change { l -> l.keepPage(page, true) }
        view = View.Edit(page)
    }
    private var wasKept = false

    /** Goes back from what is shown in place of the pages. */
    fun leave() {
        val old = view ?: return
        view = old.before
        if (old is View.Edit) { picked = emptyList(); if (!wasKept) change { it.keepPage(old.page, false) } }
    }


    /** A change that can be undone. Changes with the same [name] after each other, such as moving a slider, are one step. */
    fun step(name: String? = null, job: (Layout) -> Layout) {
        val old = layout ?: return
        change(job)
        if (layout == old) return
        if (name == null || name != step) { before += old; if (before.size > 40) before.removeAt(0) }
        step = name
        steps = before.size
    }
    fun undo() { val old = before.removeLastOrNull() ?: return; step = null; steps = before.size; change { old.sync(shown) } }

    // A copy of Home

    private val lastFile = File(file.path + ".before")
    /** Whether the Home from before "Bring back" or "Start again" is still there. It is kept for a day. */
    var undoable by mutableStateOf(false)
        private set
    private fun canUndo() = lastFile.exists() && System.currentTimeMillis() - lastFile.lastModified() < 86_400_000

    /** Everything about this Home, for a file. Android's widgets belong to this phone, but come back on it. */
    fun export() = JSONObject().put("yiuosHome", 1).put("layout", JSONObject((layout ?: Layout()).save())).put("settings", JSONObject(settings.save())).toString(1)

    /** Brings a saved Home back. [known] says which widgets Android still has. False if the text is something else. */
    fun bring(text: String, known: (Widget) -> Boolean): Boolean {
        val json = try { JSONObject(text) } catch (_: JSONException) { return false }
        val new = Layout.load(json.optJSONObject("layout")?.toString() ?: return false) ?: return false
        keep()
        replace(new.onlyWidgets { it.number < 0 || known(it) }, HomeSettings.load(json.optJSONObject("settings")?.toString().orEmpty()).let { all -> all.copy(peeks = all.peeks.filterValues(known)) })
        return true
    }

    fun startAgain() {
        keep()
        scope.launch { val list = apps.values.toList(); replace(Layout.first(list.map { it.id }, withContext(io) { device.usual(list) }), HomeSettings()) }
    }

    fun undoAll(known: (Widget) -> Boolean) {
        val text = if (canUndo()) try { lastFile.readText() } catch (_: IOException) { null } else null
        undoable = false
        if (text != null && bring(text, known)) { lastFile.delete(); undoable = false }
    }

    private fun keep() { try { lastFile.writeText(export()); undoable = true } catch (_: IOException) { } }

    private fun replace(new: Layout, with: HomeSettings) {
        settings = with
        write(settingsFile, with.save())
        change { new.sync(shown, with.everyApp) }
        toPage(layout!!.main)
    }

    /** The widgets that Android must keep, also for undoing. */
    fun widgets(): Set<Int> = layout?.numbers.orEmpty() + settings.peeks.values.map { it.number } +
        (if (canUndo()) try { JSONObject(lastFile.readText()).optJSONObject("layout")?.let { Layout.load(it.toString()) }?.numbers } catch (_: IOException) { null } catch (_: JSONException) { null } else null).orEmpty()

    private fun write(file: File, text: String) = scope.launch(io) {
        // Written beside the old file first, so that a sudden switch-off leaves a whole file.
        val next = File(file.path + ".new")
        try { next.writeText(text); next.renameTo(file) } catch (_: IOException) { }
    }

    fun fit(new: Room) {
        if (new == room) return
        room = new
        if (layout != null) change { it }
    }

    /** Looks at the icons. They are read in the background, because there may be hundreds. */
    suspend fun findShades() {
        val ids = apps.keys
        shades = withContext(io) { ids.mapNotNull { id -> device.icon(id)?.let { id to Shade.of(it.asAndroidBitmap()) } }.toMap() }
    }

    /** Closes what lies on top. A menu in the app drawer goes back to the drawer. */
    fun back() { over = if ((over as? Over.Menu)?.kind == 'a') Over.Drawer else null }

    fun name(id: String) = (apps[id] ?: pins[id])?.name.orEmpty()
}
