package org.yiuos.cgv

enum class Engine(val title: String) { Gecko("GeckoView"), Chromium("Chromium"); val other get() = if (this == Gecko) Chromium else Gecko }

/** Decides which engine opens a site: what the person chose, else the one that did not break there, else Gecko, because only it has extensions. */
class Choice(text: String = "") {
    private val chosen = HashMap<String, Engine>(); private val crashes = HashMap<Pair<String, Engine>, Int>()
    init { for (line in text.lines()) { val (site, name, kind) = line.split('\t').takeIf { it.size == 3 && it[0].isNotEmpty() } ?: continue; val engine = Engine.entries.firstOrNull { it.name == name } ?: continue
        if (kind == "chosen") chosen[site] = engine else kind.toIntOrNull()?.takeIf { it > 0 }?.let { crashes[site to engine] = it } } }
    private fun broken(site: String, engine: Engine) = (crashes[site to engine] ?: 0) >= 2
    fun of(site: String, old: Boolean = false) = chosen[site] ?: if (!old && broken(site, Engine.Gecko) && !broken(site, Engine.Chromium)) Engine.Chromium else Engine.Gecko
    fun choose(site: String, engine: Engine?) { if (site.isEmpty()) return; if (engine == null) chosen.remove(site) else chosen[site] = engine }
    fun crashed(site: String, engine: Engine) { if (site.isNotEmpty()) crashes.merge(site to engine, 1, Int::plus) }
    fun text() = (chosen.map { "${it.key}\t${it.value.name}\tchosen" } + crashes.map { "${it.key.first}\t${it.key.second.name}\t${it.value}" }).joinToString("\n")
}

/** Both engines count their versions alike, one about every four weeks. One that is a year behind has holes that everybody knows. */
fun old(chromium: String?, gecko: String) = (chromium?.substringBefore('.')?.toIntOrNull() ?: 0) < gecko.substringBefore('.').toInt() - 13

fun hostOf(link: String) = try { java.net.URI(link).host.orEmpty().lowercase().removePrefix("www.") } catch (_: java.net.URISyntaxException) { "" }
/** One address on each line. */
fun links(text: String) = text.lines().map { it.trim() }.filter { it.isNotEmpty() && ' ' !in it && '.' in it }.map { if ("://" in it) it else "https://$it" }.filter { hostOf(it).isNotEmpty() }
