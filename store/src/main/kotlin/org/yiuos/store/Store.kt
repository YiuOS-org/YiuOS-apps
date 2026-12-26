package org.yiuos.store

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.yiuos.store.core.ApkCheck
import org.yiuos.store.core.App
import org.yiuos.store.core.AppRow
import org.yiuos.store.core.Catalog
import org.yiuos.store.core.Chooser
import org.yiuos.store.core.Downloader
import org.yiuos.store.core.GitHub
import org.yiuos.store.core.ListUpdater
import org.yiuos.store.core.Net
import org.yiuos.store.core.Record
import org.yiuos.store.core.Release
import org.yiuos.store.core.Repo
import org.yiuos.store.core.SignIn
import org.yiuos.store.core.Source
import org.yiuos.store.core.Sources
import org.yiuos.store.core.StoreError
import org.yiuos.store.core.Version
import org.yiuos.store.core.Words
import org.yiuos.store.core.objects
import org.yiuos.store.core.text
import java.io.File
import java.io.IOException
import java.text.DateFormat
import java.util.Date

/** What is happening to one app right now. */
sealed interface Work {
    data class Downloading(val part: Float) : Work
    data object Installing : Work
    data class Failed(val message: String) : Work
}

data class Update(val id: String, val name: String, val from: String, val to: String, val asks: String?)

data class Shelf(
    val ready: Boolean = false,
    val rows: List<AppRow> = emptyList(),
    val recommended: List<AppRow> = emptyList(),
    /** The developer's apps that come from GitHub, and those of them with nothing to download yet. */
    val own: List<Own> = emptyList(),
    val soon: Set<String> = emptySet(),
    val installed: List<Record> = emptyList(),
    val updates: List<Update> = emptyList(),
    /** A sentence about the lists, for example that there is no connection. */
    val notice: String? = null,
    /** The lists are large, and the person pays for data: ask first. */
    val asksForData: Boolean = false,
    /** What is loading now, in words. */
    val loading: String? = null,
)

/** The Store itself, without its screens. [key] in [work] is an app's name inside Android, or a project's path on GitHub. */
class Store(
    val platform: Platform, val settings: Settings, private val catalog: Catalog, net: Net, folder: File,
    val sources: List<Source>, clientId: String, private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
    private val own: List<Own> = emptyList(),
) {
    private val updater = ListUpdater(catalog, net, folder.apply { mkdirs() })
    private val files = File(folder, "apps")
    private val downloader = Downloader(net, files)
    val gitHub = GitHub(net, platform.phone.abis, settings::gitHub, signedOut = { settings.gitHub = null })
    val signIn = SignIn(net, clientId)

    private val state = MutableStateFlow(Shelf())
    val shelf: StateFlow<Shelf> = state
    private val working = MutableStateFlow<Map<String, Work>>(emptyMap())
    val work: StateFlow<Map<String, Work>> = working
    private val looking = Mutex()
    private val atOnce = Semaphore(2)
    /** The newest version of each app from GitHub, as far as known. */
    private val releases = HashMap<String, Release>()

    private fun used() = sources.filter { settings.uses(it.id) }

    /** Reads what is on the phone. Sends nothing. */
    suspend fun show() = withContext(io) {
        val order = used().map { it.id }
        val rows = catalog.rows(order).groupBy { it.id }.map { (_, same) -> same.minBy { order.indexOf(it.source) } }
            .sortedBy { it.name.lowercase() }
        val byId = rows.associateBy { it.id }
        val chosen = catalog.extra(Sources.MAKER)?.optJSONArray("recommended").objects()
            .mapNotNull { app -> app.text("id")?.let { it to app.text("summary") } }.ifEmpty { RECOMMENDED }
        val recommended = chosen.mapNotNull { (id, summary) -> byId[id]?.let { it.copy(summary = summary ?: it.summary) } }
        val fromGitHub = if (settings.uses(Sources.GITHUB)) own.filter { byId[it.id]?.source != Sources.MAKER } else emptyList()
        val records = known(byId, fromGitHub)
        state.update { it.copy(ready = true, rows = rows, recommended = recommended, own = fromGitHub, soon = settings.soon, installed = records, updates = updates(records)) }
    }

    /** Apps on the phone that the Store looks after: those it installed, and the maker's own. */
    private fun known(rows: Map<String, AppRow>, fromGitHub: List<Own>): List<Record> {
        val mine = catalog.records().filter { record -> (platform.installed(record.id) != null).also { if (!it) catalog.forget(record.id) } }
        val maker = rows.values.filter { it.source == Sources.MAKER && mine.none { r -> r.id == it.id } }.mapNotNull { row ->
            val here = platform.installed(row.id) ?: return@mapNotNull null
            val signer = here.signers.singleOrNull() ?: return@mapNotNull null
            if (catalog.app(row.source, row.id)?.versions.orEmpty().none { signer in it.signers }) null else Record(row.id, row.source, signer)
        }
        val gitHub = fromGitHub.filter { app -> mine.none { it.id == app.id } }.mapNotNull { app ->
            val signer = platform.installed(app.id)?.signers?.singleOrNull() ?: return@mapNotNull null
            if (app.signer != null && app.signer != signer) null else Record(app.id, Sources.GITHUB, signer, app.repo.path)
        }
        return mine + maker + gitHub
    }

    private fun updates(records: List<Record>): List<Update> = records.mapNotNull { record ->
        if (!settings.uses(record.source)) return@mapNotNull null
        val here = platform.installed(record.id) ?: return@mapNotNull null
        val from = platform.versionName(record.id)
        if (record.source == Sources.GITHUB) {
            val repo = Repo.parse(record.repo.orEmpty()) ?: return@mapNotNull null
            val release = releases[repo.path]?.takeIf { it.id != record.release } ?: return@mapNotNull null
            // The Store did not install this copy, so only the version's name tells whether it is the same one.
            if (record.release == 0L && Regex("(^|\\D)" + Regex.escape(from) + "$").containsMatchIn(release.name)) return@mapNotNull null
            Update(record.id, own.find { it.id == record.id }?.name ?: repo.name, from, release.name, null)
        } else {
            val app = catalog.app(record.source, record.id) ?: return@mapNotNull null
            val best = Chooser.best(app, platform.phone, record.signer)?.takeIf { it.code > here.version } ?: return@mapNotNull null
            Update(record.id, app.row.name, from, best.name, Words.newlyAsked(here.permissions, best.permissions))
        }
    }

    /** Asks every source that is on for news. [paid] allows a large download that the person pays for. */
    suspend fun look(paid: Boolean = false) = looking.withLock { lookNow(paid) }

    private suspend fun lookNow(paid: Boolean) = withContext(io) {
        if (emptyLists() && !paid && platform.paysForData()) {
            state.update { it.copy(ready = true, asksForData = true) }
            return@withContext
        }
        state.update { it.copy(loading = "Checking for news", asksForData = false, notice = null) }
        val problems = ArrayList<String>()
        try {
            // F-Droid's list is by far the largest, so it comes last. The others can be used meanwhile.
            for (source in used().sortedBy { it.id == Sources.FDROID }) {
                val name = if (source.id == Sources.MAKER) "The developer's list" else source.name
                try {
                    updater.update(source) { part ->
                        val percent = (part * 100).toInt()
                        state.update { it.copy(loading = if (percent < 100) "Loading $name, $percent%" else "Preparing $name") }
                    }
                } catch (e: StoreError) {
                    problems += "$name: ${e.message}"
                } catch (_: IOException) {
                    val last = catalog.time(source.id)
                    problems += "$name could not be reached." + if (last == 0L) "" else " Showing its list from ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(last))}."
                }
                show()
            }
            if (settings.uses(Sources.GITHUB)) for (path in (state.value.own.map { it.repo.path } + catalog.records().mapNotNull { it.repo }).distinct()) {
                try {
                    releases[path] = gitHub.release(Repo.parse(path) ?: continue)
                    settings.soon -= path
                } catch (e: StoreError) {
                    if (e.message == GitHub.NO_APP && own.any { it.repo.path == path }) settings.soon += path
                } catch (_: IOException) { }
            }
            // After a failure, the next opening tries again.
            settings.lastLook = if (problems.isEmpty()) now() else 0
        } finally {
            state.update { it.copy(loading = null, notice = problems.joinToString("\n").ifEmpty { null }) }
        }
        show()
    }

    private fun emptyLists() = used().any { catalog.time(it.id) == 0L }

    /** Looks again if the last time was a while ago, or did not work. */
    suspend fun lookIfOld() {
        if (!looking.tryLock()) return
        try {
            if (withContext(io) { emptyLists() } || now() - settings.lastLook > 6 * 3_600_000L || now() < settings.lastLook) lookNow(false)
        } finally {
            looking.unlock()
        }
    }

    suspend fun app(source: String, id: String): App? = withContext(io) { catalog.app(source, id) }
    suspend fun makersWords(id: String): Map<String, String> = withContext(io) {
        val all = catalog.extra(Sources.MAKER)?.optJSONObject("permissions")?.optJSONObject(id) ?: return@withContext emptyMap()
        all.keys().asSequence().associateWith { all.optString(it) }
    }

    /** The maker's warning about a recommended app. */
    suspend fun makersWarning(id: String): String? = withContext(io) {
        catalog.extra(Sources.MAKER)?.optJSONArray("recommended").objects().find { it.text("id") == id }?.text("warning")
    }

    fun best(app: App): Version? = Chooser.best(app, platform.phone, platform.installed(app.row.id)?.signers?.singleOrNull())

    /** Installs or updates an app from the lists. */
    suspend fun get(id: String) = run(id) {
        val record = catalog.records().find { it.id == id }
        val order = used().map { it.id }
        val source = record?.source?.takeIf { it != Sources.GITHUB }
            ?: catalog.rows(order).filter { it.id == id }.minByOrNull { order.indexOf(it.source) }?.source
        val app = source?.let { catalog.app(it, id) } ?: throw StoreError("This app is no longer in the lists.")
        val here = platform.installed(id)
        val version = Chooser.best(app, platform.phone, here?.signers?.singleOrNull())
            ?: throw StoreError(if (here != null && Chooser.best(app, platform.phone) != null) "Remove the installed ${app.row.name} first. Its data will be lost." else "${app.row.name} does not work on this phone.")
        val address = sources.first { it.id == source }.address
        val file = downloader.get(app.row.name, address + version.file, version.size, version.sha256) { progress(id, it) }
        val signer = version.signers.single()
        finish(id, app.row.name, file, ApkCheck.Expected(id, version.code, signer)) { Record(id, source, signer) }
    }

    /** Installs or updates an app from GitHub. */
    suspend fun get(repo: Repo) = run(repo.path) {
        val release = releases[repo.path] ?: gitHub.release(repo).also { releases[repo.path] = it }
        val record = catalog.records().find { it.repo.equals(repo.path, true) }
        val mine = own.find { it.repo.path.equals(repo.path, true) }
        val file = downloader.get(mine?.name ?: repo.name, release.asset.url, release.asset.size, release.asset.sha256) { progress(repo.path, it) }
        finish(repo.path, mine?.name ?: repo.name, file, ApkCheck.Expected(record?.id ?: mine?.id, null, record?.signer ?: mine?.signer)) {
            Record(it.id, Sources.GITHUB, it.signers.first(), repo.path, release.id)
        }
    }

    suspend fun get(record: Record) = if (record.source == Sources.GITHUB) get(Repo.parse(record.repo!!)!!) else get(record.id)

    private suspend fun finish(key: String, name: String, file: File, expected: ApkCheck.Expected, record: (org.yiuos.store.core.ApkFacts) -> Record) {
        working.update { it + (key to Work.Installing) }
        val facts = platform.inspect(file)
        val problem = ApkCheck.problem(name, facts, facts?.let { platform.installed(it.id) }, expected)
        if (problem != null) { file.delete(); throw StoreError(problem) }
        val refused = platform.install(name, facts!!.id, file)
        if (refused == null) { catalog.remember(record(facts)); file.delete() }
        else if (refused.isNotEmpty()) { file.delete(); throw StoreError(refused) }
    }

    private suspend fun run(key: String, job: suspend () -> Unit) {
        val now = working.value[key]
        if (now != null && now !is Work.Failed) return
        working.update { it + (key to Work.Downloading(0f)) }
        withContext(io) {
            try {
                atOnce.withPermit { job() }
                working.update { it - key }
            } catch (e: StoreError) {
                working.update { it + (key to Work.Failed(e.message!!)) }
            } catch (_: IOException) {
                working.update { it + (key to Work.Failed("The connection was lost. Try again to continue.")) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                working.update { it - key }
                throw e
            }
        }
        show()
    }

    /** Whole percents only, so that the screen is not drawn hundreds of times a second. */
    private fun progress(key: String, part: Float) = working.update { it + (key to Work.Downloading((part * 100).toInt() / 100f)) }

    suspend fun remove(id: String) {
        if (platform.remove(id) == null) withContext(io) { catalog.forget(id) }
        show()
    }

    suspend fun release(repo: Repo): Release = withContext(io) { releases[repo.path] ?: gitHub.release(repo).also { releases[repo.path] = it } }

    /** The daily check. Returns the updates that wait for the person. */
    suspend fun daily(): List<Update> {
        look()
        if (settings.automatic && platform.silent) for (update in state.value.updates) {
            // An update that asks for more waits until the person agrees.
            if (update.asks == null) state.value.installed.find { it.id == update.id }?.let { get(it) }
        }
        return state.value.updates
    }

    companion object {
        val RECOMMENDED = listOf(
            "moe.shizuku.privileged.api" to "Extra powers for apps", "com.aurora.store" to "Apps from Google Play",
            "com.termux" to "A Linux terminal", "com.hazel.android" to "Saves videos and images",
        )

        /** Finds apps by name first, then by what they do. Without words, the newest updates come first. */
        fun search(rows: List<AppRow>, words: String, group: String?): List<AppRow> {
            val some = if (group == null) rows else Words.groups.getValue(group).let { all -> rows.filter { row -> row.categories.any(all::contains) } }
            val parts = words.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (parts.isEmpty()) return some.sortedByDescending { it.updated }
            return some.mapNotNull { row ->
                val name = row.name.lowercase()
                val all = "$name ${row.summary.lowercase()} ${row.id.lowercase()}"
                if (!parts.all(all::contains)) null else row to when {
                    name == parts.joinToString(" ") -> 0
                    name.startsWith(parts[0]) -> 1
                    parts.all(name::contains) -> 2
                    parts.any(name::contains) -> 3
                    else -> 4
                }
            }.sortedBy { it.second }.map { it.first }
        }
    }
}
