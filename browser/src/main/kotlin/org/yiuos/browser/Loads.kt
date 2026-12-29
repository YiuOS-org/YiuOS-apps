package org.yiuos.browser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder
import java.nio.charset.Charset

enum class State { Now, Paused, Done, Failed }
/** A file on its way. [at] is where it lies, [private] ones are not written down. */
data class Load(val id: Long, val link: String, val name: String, val type: String, val size: Long, val have: Long, val state: State, val begun: Long, val at: String, val private: Boolean, /** It starts when there is Wi-Fi. */ val wifi: Boolean = false) { val part get() = if (size > 0) (have * 100 / size).toInt().coerceIn(0, 100) else 0 }
/** What a site sends. [more] means that it goes on where the last one stopped. */
class Coming(val from: InputStream, val size: Long, val more: Boolean)
/** The folder Downloads of the phone. */
interface Disk { /** On the memory card, if there is one. */ fun make(name: String, type: String, card: Boolean): String; fun open(at: String, more: Boolean): OutputStream; fun whole(at: String); fun drop(at: String) }

/** Brings files. [work] runs beside the screen, [front] on it, [ask] asks a site for a file again, from a place on. */
class Loads(old: (String) -> String, private val keep: (String, String) -> Unit, private val time: () -> Long, private val disk: Disk, private val work: (() -> Unit) -> Unit, private val front: (() -> Unit) -> Unit, private val ask: (Load, Long, (Coming?) -> Unit) -> Unit) {
    var all by mutableStateOf(arr(old("loads")).map { o -> Load(o.optLong("i"), o.optString("l"), o.optString("n"), o.optString("t"), o.optLong("s"), o.optLong("h"), State.entries.find { it.name == o.optString("w") }.let { if (it == null || it == State.Now) State.Paused else it }, o.optLong("b"), o.optString("a"), false, o.optBoolean("f")) }); private set
    private val stop = java.util.Collections.synchronizedSet(HashSet<Long>()); val busy get() = all.count { it.state == State.Now }
    private fun write() = keep("loads", JSONArray(all.filter { !it.private }.take(200).map { JSONObject().put("i", it.id).put("l", it.link).put("n", it.name).put("t", it.type).put("s", it.size).put("h", it.have).put("w", it.state.name).put("b", it.begun).put("a", it.at).put("f", it.wifi) }).toString())
    private fun set(id: Long, save: Boolean = true, change: (Load) -> Load) { all = all.map { if (it.id == id) change(it) else it }; if (save) write() }

    /** [place] is a file that the person chose, [later] waits for Wi-Fi. */
    fun start(link: String, name: String, type: String, private: Boolean, coming: Coming, card: Boolean = false, place: String? = null, later: Boolean = false): Boolean { val at = place ?: try { disk.make(name, type, card) } catch (_: IOException) { coming.from.close(); return false } catch (_: RuntimeException) { coming.from.close(); return false }
        val new = Load(maxOf(time(), (all.maxOfOrNull { it.id } ?: 0) + 1), link, name, type, coming.size, 0, if (later) State.Paused else State.Now, time(), at, private, later); all = listOf(new) + all; write(); if (later) try { coming.from.close() } catch (_: IOException) { } else bring(new, coming); return true }
    /** There is Wi-Fi now. */ fun onWifi() { for (l in all) if (l.wifi && l.state == State.Paused) more(l) }
    private fun bring(l: Load, coming: Coming) = work { var have = if (coming.more) l.have else 0; val size = if (coming.more) l.size else coming.size; var good = false; var last = 0L
        try { coming.from.use { from -> disk.open(l.at, coming.more).use { to -> val part = ByteArray(1 shl 16); while (l.id !in stop) { val n = from.read(part); if (n < 0) { good = true; break }; to.write(part, 0, n); have += n; val now = time(); if (now - last > 400) { last = now; val h = have; front { set(l.id, false) { it.copy(have = h, size = size) } } } } } } } catch (_: IOException) { } catch (_: RuntimeException) { }
        val done = good && (size <= 0 || have >= size) && l.id !in stop; if (done) try { disk.whole(l.at) } catch (_: RuntimeException) { }
        val waits = stop.remove(l.id); front { if (all.any { it.id == l.id }) set(l.id) { it.copy(have = have, size = if (done) have else size, state = if (done) State.Done else if (waits) State.Paused else State.Failed) } else disk.drop(l.at) } }
    fun pause(l: Load) { stop += l.id }
    fun more(l: Load) { val now = all.find { it.id == l.id } ?: return; if (now.state != State.Paused && now.state != State.Failed) return; stop -= l.id; set(l.id) { it.copy(state = State.Now, wifi = false) }; ask(now, now.have) { c -> if (c == null) set(l.id) { it.copy(state = State.Failed) } else bring(now, c) } }
    /** Stops it, or deletes the file if it is whole. */
    fun drop(l: Load) { val now = all.find { it.id == l.id } ?: return; if (now.state == State.Now) stop += l.id; all = all.filter { it.id != l.id }; write(); if (now.state != State.Now) disk.drop(l.at) }
    /** Private pages are closed. Their files stay in Downloads, but Browser knows nothing about them. */
    fun forgetHidden() { for (l in all) if (l.private && l.state == State.Now) stop += l.id; all = all.filter { !it.private || it.state == State.Now } }
}

/** How a file is called. */
object Names {
    private val star = Regex("filename\\*\\s*=\\s*([^']*)'[^']*'([^;]+)", RegexOption.IGNORE_CASE); private val quoted = Regex("filename\\s*=\\s*\"((?:[^\"\\\\]|\\\\.)*)\"", RegexOption.IGNORE_CASE); private val bare = Regex("filename\\s*=\\s*([^;\"]+)", RegexOption.IGNORE_CASE)
    private fun open(t: String, set: String = "UTF-8"): String? = try { URLDecoder.decode(t.replace("+", "%2B"), Charset.forName(set.ifEmpty { "UTF-8" }).name()) } catch (_: IllegalArgumentException) { null }
    fun of(link: String, about: String?, type: String?, ending: (String) -> String? = { null }): String { val said = about.orEmpty().let { a -> star.find(a)?.let { open(it.groupValues[2].trim(), it.groupValues[1].trim()) } ?: quoted.find(a)?.groupValues?.get(1)?.replace(Regex("\\\\(.)"), "$1") ?: bare.find(a)?.groupValues?.get(1)?.trim() }
        val raw = said?.takeIf { it.isNotBlank() } ?: if (link.startsWith("http", true)) link.substringAfter("://").substringBefore('?').substringBefore('#').let { if ('/' in it) it.substringAfterLast('/') else "" }.let { open(it) ?: it } else ""
        val clean = raw.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[:*?\"<>|\\p{Cntrl}]"), "-").trim('.', ' ').ifEmpty { "download" }; val end = clean.substringAfterLast('.', "").takeIf { it.length in 1..8 && it.all(Char::isLetterOrDigit) } ?: type?.substringBefore(';')?.trim()?.lowercase()?.let(ending); val stem = if (end != null) clean.removeSuffix(".$end") else clean
        return if (end == null) stem.take(120) else stem.take(119 - end.length) + ".$end" }
}

/** The ways of writing a date that pages use. */
object When { enum class Kind { Day, Time, Both, Month, Week }
    fun date(kind: Kind, day: java.time.LocalDate, hour: Int, minute: Int): String { val clock = "%02d:%02d".format(java.util.Locale.ROOT, hour, minute); val w = java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR; return when (kind) { Kind.Day -> "$day"; Kind.Time -> clock; Kind.Both -> "${day}T$clock"; Kind.Month -> "$day".substringBeforeLast('-'); Kind.Week -> "%04d-W%02d".format(java.util.Locale.ROOT, day.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR), day.get(w)) } }
    fun read(text: String, now: java.time.LocalDateTime): java.time.LocalDateTime = try { when { text.isBlank() -> now; 'T' in text -> java.time.LocalDateTime.parse(text); 'W' in text -> now.with(java.time.LocalDate.parse("$text-1", java.time.format.DateTimeFormatter.ISO_WEEK_DATE)); ':' in text -> now.with(java.time.LocalTime.parse(text)); text.count { it == '-' } == 1 -> now.with(java.time.LocalDate.parse("$text-01")); else -> now.with(java.time.LocalDate.parse(text)) } } catch (_: java.time.DateTimeException) { now }
}
