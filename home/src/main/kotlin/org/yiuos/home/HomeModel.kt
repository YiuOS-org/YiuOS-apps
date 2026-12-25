package org.yiuos.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
    data class Menu(val kind: Char, val id: String) : Over
    data object HomeMenu : Over
    data class Widgets(val packageName: String?) : Over
    data object Wallpapers : Over
}

/** The state of the home screen. Changes are saved at once. */
class HomeModel(val device: Device, private val file: File, private val scope: CoroutineScope, private val io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)) {
    var layout by mutableStateOf<Layout?>(null)
        private set
    var apps by mutableStateOf(emptyMap<String, Entry>())
        private set
    var over by mutableStateOf<Over?>(null)
    /** Grows when icons may have changed. */
    var look by mutableStateOf(0)
        private set
    internal var toFirstPage: () -> Unit = {}
    private var room: Room? = null

    /** Reads the apps on the phone, and puts new ones on the last page. */
    fun refresh() = scope.launch {
        val (list, saved) = withContext(io) { device.apps() to if (layout == null && file.exists()) Layout.load(file.readText()) else null }
        val ids = list.map { it.id }
        val old = layout ?: saved ?: Layout.first(ids, withContext(io) { device.usual(list) })
        apps = list.associateBy { it.id }
        look++
        change { old.sync(ids) }
    }

    fun change(job: (Layout) -> Layout) {
        val new = job(layout ?: Layout()).let { changed -> room?.let(changed::settle) ?: changed }
        if (new == layout) return
        layout = new
        val text = new.save()
        scope.launch(io) {
            // Written beside the old file first, so that a sudden switch-off leaves a whole file.
            val next = File(file.path + ".new")
            try { next.writeText(text); next.renameTo(file) } catch (_: IOException) { }
        }
    }

    fun fit(new: Room) {
        if (new == room) return
        room = new
        if (layout != null) change { it }
    }

    fun name(id: String) = apps[id]?.name.orEmpty()
}
