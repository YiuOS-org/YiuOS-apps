package org.yiuos.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** What lies on top of the pages. */
sealed interface Over {
    data class InFolder(val id: String) : Over
    data class AddTo(val folder: String) : Over
    data object Searching : Over
    data object Drawer : Over
    data class Menu(val kind: Char, val id: String) : Over
    data object HomeMenu : Over
    data class Widgets(val packageName: String?) : Over
    data object Wallpapers : Over
    /** Another app offers a widget. Nothing is added before the person agrees. */
    class Offered(val offer: Offer) : Over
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
    var over by mutableStateOf<Over?>(null)
    /** Grows when icons may have changed. */
    var look by mutableStateOf(0)
        private set
    /** The colour of every icon, once the app drawer was opened. */
    var shades by mutableStateOf(emptyMap<String, Shade>())
        private set
    internal var toPage: (Int) -> Unit = {}
    private var room: Room? = null

    /** Reads the apps on the phone, and follows what was installed or removed. */
    fun refresh() = scope.launch {
        val (list, saved) = withContext(io) { device.apps() to if (layout == null && file.exists()) Layout.load(file.readText()) else null }
        if (!read) { read = true; settings = withContext(io) { if (settingsFile.exists()) HomeSettings.load(settingsFile.readText()) else HomeSettings() } }
        val ids = list.map { it.id }
        val old = layout ?: saved ?: Layout.first(ids, withContext(io) { device.usual(list) })
        apps = list.associateBy { it.id }
        look++
        change { old.sync(ids, settings.everyApp) }
        launch(io) { device.tidyIcons() }
    }

    fun tidy() = scope.launch(io) { device.tidyIcons() }

    /** Adds a widget and goes to where it landed. */
    fun add(widget: Widget, page: Int) { change { layout -> room?.let { layout.add(widget, page, it) } ?: layout.add(widget, page) }; toPage(layout!!.pageOf(widget.number)) }

    fun change(job: (Layout) -> Layout) {
        val new = job(layout ?: Layout()).let { changed -> room?.let(changed::settle) ?: changed }
        if (new == layout) return
        layout = new
        write(file, new.save())
    }

    /** Changes a setting. */
    fun set(job: (HomeSettings) -> HomeSettings) {
        val old = settings
        val new = job(old)
        if (new == old) return
        settings = new
        write(settingsFile, new.save())
        if (new.everyApp && !old.everyApp) change { it.withEveryApp(apps.keys.toList()) }
    }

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

    fun name(id: String) = apps[id]?.name.orEmpty()
}
