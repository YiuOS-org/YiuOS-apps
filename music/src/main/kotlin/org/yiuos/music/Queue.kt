package org.yiuos.music

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import kotlin.random.Random

enum class Repeat { Off, All, One }

/** What plays now and what comes. When it is mixed, [plain] remembers the order from before. */
data class Queue(val all: List<String> = emptyList(), val at: Int = 0, val plain: List<String>? = null) {
    val now get() = all.getOrNull(at); val after get() = all.drop(at + 1); val mixed get() = plain != null
    /** The queue after one step, or null when it ends there. */
    fun step(by: Int, repeat: Repeat): Queue? = when (val to = at + by) { in all.indices -> copy(at = to); else -> if (all.isEmpty() || repeat == Repeat.Off) null else copy(at = to.mod(all.size)) }
    fun mix(random: Random = Random): Queue { val now = now ?: return this; return Queue(listOf(now) + (all - now).shuffled(random), 0, plain ?: all) }
    fun unmix(): Queue { val old = plain ?: return this; return Queue(old, old.indexOf(now).coerceAtLeast(0)) }
    fun without(i: Int): Queue { val gone = all.getOrNull(i) ?: return this; val left = all.toMutableList().apply { removeAt(i) }; return Queue(left, (if (i < at) at - 1 else at).coerceIn(0, maxOf(0, left.size - 1)), plain?.minus(gone)) }
    fun move(from: Int, to: Int): Queue { if (from !in all.indices || to !in all.indices) return this; val now = now; val new = all.toMutableList().apply { add(to, removeAt(from)) }; return copy(all = new, at = new.indexOf(now)) }
    fun sooner(i: Int) = if (i > at + 1) move(i, i - 1) else this
    fun next(songs: List<String>): Queue { val new = songs - setOfNotNull(now); val rest = all - new.toSet(); val at = rest.indexOf(now).coerceAtLeast(0); return Queue(rest.take(at + 1) + new + rest.drop(at + 1), at, plain?.let { it + (new - it.toSet()) }) }
    fun last(songs: List<String>): Queue { val new = songs - all.toSet(); return copy(all = all + new, plain = plain?.plus(new)) }
    /** Songs that were deleted leave. The next one that is there plays. */
    fun only(there: Set<String>): Queue { if (all.all { it in there }) return this; val now = (all.drop(at) + all.take(at).reversed()).firstOrNull { it in there }; val left = all.filter { it in there }; return Queue(left, left.indexOf(now).coerceAtLeast(0), plain?.filter { it in there }) }
    fun write() = JSONObject().put("all", JSONArray(all)).put("at", at).putOpt("plain", plain?.let { JSONArray(it) }).toString()
    companion object {
        fun of(songs: List<String>, at: Int = 0) = songs.distinct().let { d -> Queue(d, d.indexOf(songs.getOrNull(at)).coerceAtLeast(0)) }
        fun read(text: String): Queue = try { val o = JSONObject(text); fun JSONArray.list() = List(length()) { getString(it) }
            val all = o.getJSONArray("all").list(); Queue(all, o.getInt("at").coerceIn(0, maxOf(0, all.size - 1)), o.optJSONArray("plain")?.list()) } catch (_: JSONException) { Queue() }
    }
}

/** The sleep timer. It gets quieter for a minute, then the music stops. */
data class Nap(val end: Long, val finish: Boolean, val pick: Boolean) {
    /** From 1 to 0. [songLeft] is how much of the last song is left, when it may finish. */
    fun level(now: Long, songLeft: Long = Long.MAX_VALUE): Float = if (finish) if (due(now) && songLeft < 20_000) (songLeft / 20_000f).coerceIn(0f, 1f) else 1f else ((end - now) / 60_000f).coerceIn(0f, 1f)
    fun due(now: Long) = now >= end
    /** With [finish] the player stops by itself when the song ends. */ fun over(now: Long) = !finish && due(now)
    /** Someone holds the phone in the last minute: it goes on until it lies still for two. */ fun held(now: Long) = if (pick && now >= end - 60_000) copy(end = maxOf(end, now + 120_000)) else this
    fun left(now: Long) = "${maxOf(1, (end - now + 59_999) / 60_000)} min"
}

/** The end of one song and the start of the next, when they fade. */
object Fade { const val LONG = 4000L; fun level(at: Long, long: Long, on: Boolean): Float = if (!on || long < 5 * LONG) 1f else minOf(1f, .25f + at / LONG.toFloat() * .75f, (long - at) / LONG.toFloat()).coerceIn(0f, 1f) }
