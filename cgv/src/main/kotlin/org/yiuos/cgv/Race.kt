package org.yiuos.cgv

import kotlin.math.roundToInt

/** Lets both engines open the same pages in turns, so that neither gains from what the other already fetched. */
object Race {
    class Run(val link: String, val engine: Engine)
    /** [ready]: after how many milliseconds the page had everything, or null if it never came. */
    class Time(val run: Run, val ready: Long?)
    fun plan(links: List<String>, rounds: Int) = links.flatMapIndexed { i, link -> (0 until rounds).flatMap { r -> val first = Engine.entries[(i + r) % 2]; listOf(Run(link, first), Run(link, first.other)) } }
    fun middle(times: List<Long>): Long? { if (times.isEmpty()) return null; val s = times.sorted(); return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2 }
    /** Less than 15 percent is luck. */
    fun told(gecko: Long?, chromium: Long?): String { if (gecko == null || chromium == null || gecko <= 0 || chromium <= 0) return "Not known"; val more = maxOf(gecko, chromium) / minOf(gecko, chromium).toDouble() - 1; return if (more < .15) "Equal" else (if (gecko < chromium) Engine.Gecko else Engine.Chromium).title + ", by ${(more * 100).roundToInt()}%" }
    /** The test page puts its times in its title. */
    fun scores(title: String): List<Long>? { if (!title.startsWith("cgv:")) return null; val all = title.removePrefix("cgv:").split(','); return all.mapNotNull { it.toLongOrNull() }.takeIf { it.size == all.size } }
}
