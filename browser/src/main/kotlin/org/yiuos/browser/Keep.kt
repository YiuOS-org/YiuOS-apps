package org.yiuos.browser

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class Block(val shown: String) { Off("Off"), Normal("Normal"), Strong("Strong"), Own("My own") }
enum class Forget(val shown: String) { Never("Never"), Close("When I close"), Week("Each week") }
enum class Size(val shown: String, val part: Int) { Small("Small", 85), Normal("Normal", 100), Big("Big", 125), Huge("Very big", 150) }
enum class May(val shown: String) { Ask("Ask"), Yes("Yes"), No("No") }
enum class Plays(val shown: String) { Yes("Yes"), Quiet("Without sound"), No("No") }
/** What one site may do and how it looks. */
data class Here(val place: May = May.Ask, val cam: May = May.Ask, val note: May = May.No, val play: Plays = Plays.Quiet, val computer: Boolean = false, val reader: Boolean = false, val size: Size? = null, /** Never turned dark. */ val bright: Boolean = false) {
    fun write(): JSONObject = JSONObject().put("place", place.name).put("cam", cam.name).put("note", note.name).put("play", play.name).put("computer", computer).put("reader", reader).put("size", size?.name.orEmpty()).put("bright", bright)
    companion object { fun read(o: JSONObject): Here { val d = Here(); return Here(o.pick("place", d.place), o.pick("cam", d.cam), o.pick("note", d.note), o.pick("play", d.play), o.optBoolean("computer"), o.optBoolean("reader"), Size.entries.find { it.name == o.optString("size") }, o.optBoolean("bright")) } } }
internal inline fun <reified T : Enum<T>> JSONObject.pick(k: String, or: T): T = enumValues<T>().find { it.name == optString(k) } ?: or
enum class Paper(val back: Long, val ink: Long, val bar: Long) { White(0xFFFFFFFF, 0xFF17181D, 0xFFEEEEF2), Sand(0xFFF6ECDC, 0xFF33281A, 0xFFE9DAC2), Grey(0xFF2B2D35, 0xFFF3F3F6, 0xFF3D404B), Black(0xFF000000, 0xFFD9DBE3, 0xFF24262D) }

data class Options(val block: Block = Block.Normal, val cookies: Boolean = true, val secure: Boolean = true, val clean: Boolean = true, val forget: Forget = Forget.Never, val reader: Boolean = false, val size: Size = Size.Normal, val top: Boolean = false, val engine: Engine = Engine.Duck, val own: String = "", val paper: Paper = Paper.Sand, val serif: Boolean = true, val letters: Int = 18, val lock: Boolean = true, val shots: Boolean = false, /** After how many days a page falls asleep. 0 is never. */ val sleep: Int = 14, val look: Look = Look(), val mine: Mine = Mine(), /** Sites are told not to sell what they know. */ val sell: Boolean = true, val dns: Dns = Dns.Off, val dnsOwn: String = "", val put: Put = Put.Phone, /** Big files wait for Wi-Fi. */ val wifi: Boolean = true, val leave: Leave = Leave.Small, /** Offer help when a page does not work. */ val help: Boolean = true, /** Offer to translate. */ val offer: Boolean = true, /** Empty is the language of the phone. */ val tongue: String = "", val always: Set<String> = emptySet(), val never: Set<String> = emptySet()) {
    /** Something is kept out. */ val guards get() = block != Block.Off && (block != Block.Own || mine.any)
    /** The address that is asked for the numbers of sites, or null for that of the network. */ val names get() = (if (dns == Dns.Own) dnsOwn else dns.link).takeIf(Dns::good)
    val search get() = if (engine == Engine.Own) own.ifEmpty { Engine.Duck.link } else engine.link
    fun write() = JSONObject().put("block", block.name).put("cookies", cookies).put("secure", secure).put("clean", clean).put("forget", forget.name).put("look", look.write()).put("mine", mine.write()).put("sell", sell).put("dns", dns.name).put("dnsOwn", dnsOwn).put("put", put.name).put("wifi", wifi).put("leave", leave.name).put("reader", reader).put("size", size.name).put("top", top).put("engine", engine.name).put("own", own).put("paper", paper.name).put("serif", serif).put("letters", letters).put("lock", lock).put("shots", shots).put("sleep", sleep).put("offer", offer).put("help", help).put("tongue", tongue).put("always", always.joinToString(" ")).put("never", never.joinToString(" ")).toString()
    companion object { fun read(t: String): Options = obj(t).run { val d = Options(); val off = optString("block") == "Off"; Options(if (off) Block.Own else pick("block", d.block), optBoolean("cookies", d.cookies), optBoolean("secure", d.secure), optBoolean("clean", d.clean), pick("forget", d.forget), optBoolean("reader", d.reader), pick("size", d.size), optBoolean("top", d.top), pick("engine", d.engine), optString("own"), pick("paper", d.paper), optBoolean("serif", d.serif), optInt("letters", d.letters).coerceIn(14, 28), optBoolean("lock", d.lock), optBoolean("shots", d.shots), optInt("sleep", d.sleep).coerceIn(0, 365), Look.read(optJSONObject("look"), optBoolean("dark", true)), if (off) Mine(false, false, false, false) else Mine.read(optJSONObject("mine")), optBoolean("sell", d.sell), pick("dns", d.dns), optString("dnsOwn"), pick("put", d.put), optBoolean("wifi", d.wifi), pick("leave", d.leave), optBoolean("help", d.help), optBoolean("offer", d.offer), optString("tongue"), some("always"), some("never")) } }
}
internal fun obj(t: String) = try { JSONObject(t) } catch (_: JSONException) { JSONObject() }
internal fun arr(t: String): List<JSONObject> = try { val a = JSONArray(t); List(a.length()) { a.optJSONObject(it) }.filterNotNull() } catch (_: JSONException) { emptyList() }

private fun JSONObject.some(k: String) = optString(k).split(' ').filter { it.isNotEmpty() }.toSet()
/** Something with a name and a link: a square on the first page, a bookmark, a visit or an open page. */
data class Mark(val name: String, val link: String, val at: Long = 0) { val site get() = Address.shown(link); val letter get() = (name.firstOrNull { it.isLetterOrDigit() } ?: site.firstOrNull() ?: '?').uppercase()
    fun json(): JSONObject = JSONObject().put("n", name).put("l", link).put("t", at)
    companion object { fun of(o: JSONObject) = Mark(o.optString("n"), o.optString("l"), o.optLong("t")); fun read(t: String) = arr(t).map(::of).filter { it.link.isNotEmpty() }; fun write(all: List<Mark>) = JSONArray(all.map { it.json() }).toString() } }
data class Kept(val id: String, val name: String, val link: String, val at: Long, val bytes: Long, val minutes: Int) { val letter get() = Mark(name, link).letter
    fun json(): JSONObject = JSONObject().put("i", id).put("n", name).put("l", link).put("t", at).put("b", bytes).put("m", minutes)
    companion object { fun read(t: String) = arr(t).map { Kept(it.optString("i"), it.optString("n"), it.optString("l"), it.optLong("t"), it.optLong("b"), it.optInt("m")) }.filter { it.id.isNotEmpty() }; fun write(all: List<Kept>) = JSONArray(all.map { it.json() }).toString() } }
/** What a person decided for one site. */
data class Rules(val open: Set<String> = emptySet(), val still: Set<String> = emptySet(), val plain: Set<String> = emptySet(), val here: Map<String, Here> = emptyMap(), /** Always with the other engine. */ val other: Set<String> = emptySet()) { fun write() = JSONObject().put("other", JSONArray(other)).put("open", JSONArray(open)).put("still", JSONArray(still)).put("plain", JSONArray(plain)).put("here", JSONObject().also { o -> for ((k, v) in here) o.put(k, v.write()) }).toString()
    companion object { private fun JSONObject.set(k: String) = optJSONArray(k)?.let { a -> List(a.length()) { a.optString(it) }.toSet() } ?: emptySet(); fun read(t: String) = obj(t).run { Rules(set("open"), set("still"), set("plain"), optJSONObject("here")?.let { o -> o.keys().asSequence().mapNotNull { k -> o.optJSONObject(k)?.let { k to Here.read(it) } }.toMap() } ?: emptyMap(), set("other")) } } }
/** How much was blocked on each of the last days. */
data class Count(val days: Map<LocalDate, Int> = emptyMap()) {
    fun add(day: LocalDate, n: Int) = Count(days.filterKeys { it > day.minusDays(7) } + (day to (days[day] ?: 0) + n)); fun week(day: LocalDate) = days.filterKeys { it > day.minusDays(7) && it <= day }.values.sum()
    fun write() = JSONObject(days.entries.associate { "${it.key}" to it.value }).toString()
    companion object { /** A blocked request saves about this much. */ const val EACH = 75_000L; fun read(t: String) = obj(t).run { Count(keys().asSequence().mapNotNull { k -> try { LocalDate.parse(k) to optInt(k) } catch (_: java.time.DateTimeException) { null } }.toMap()) } }
}

object Say {
    /** Which of how many. Null while the engine has found something and not counted it yet. */
    fun found(any: Boolean, at: Int, all: Int): Pair<Int, Int>? = if (!any) 0 to 0 else if (all <= 0) null else at.coerceAtLeast(1) to all
    val months = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    fun day(at: Long, now: Long, zone: ZoneId): String { val d = Instant.ofEpochMilli(at).atZone(zone).toLocalDate(); val n = Instant.ofEpochMilli(now).atZone(zone).toLocalDate(); return when (d) { n -> "Today"; n.minusDays(1) -> "Yesterday"; else -> "${d.dayOfMonth} ${months[d.monthValue - 1]}" + if (d.year != n.year) " ${d.year}" else "" } }
    fun small(day: String) = if (day == "Today" || day == "Yesterday") day.lowercase() else day
    fun time(at: Long, zone: ZoneId, h24: Boolean): String { val t = Instant.ofEpochMilli(at).atZone(zone); return if (h24) "%d:%02d".format(t.hour, t.minute) else "%d:%02d %s".format((t.hour + 11) % 12 + 1, t.minute, if (t.hour < 12) "AM" else "PM") }
    fun size(b: Long) = when { b < 1_000 -> "$b bytes"; b < 1_000_000 -> "${b / 1000} KB"; b < 10_000_000 -> "%.1f MB".format(java.util.Locale.ROOT, b / 1e6); b < 1_000_000_000 -> "${b / 1_000_000} MB"; else -> "%.1f GB".format(java.util.Locale.ROOT, b / 1e9) }
    fun number(n: Int) = "%,d".format(java.util.Locale.ROOT, n); fun minutes(n: Int) = if (n == 1) "1 minute" else "$n minutes"
}

/** Bookmarks as every browser writes them. */
object MarkFile {
    private val row = Regex("<A\\s[^>]*?HREF\\s*=\\s*\"([^\"]*)\"([^>]*)>(.*?)</A>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)); private val date = Regex("ADD_DATE\\s*=\\s*\"(\\d+)\"", RegexOption.IGNORE_CASE)
    private fun plain(t: String) = t.replace(Regex("<[^>]*>"), "").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace(Regex("&#0*39;"), "'").replace("&amp;", "&").trim(); private fun safe(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    fun read(text: String): List<Mark> = row.findAll(text).mapNotNull { m -> val link = plain(m.groupValues[1]); if (!link.startsWith("http://", true) && !link.startsWith("https://", true)) null else Mark(plain(m.groupValues[3]).ifEmpty { Address.shown(link) }, link, (date.find(m.groupValues[2])?.groupValues?.get(1)?.toLongOrNull() ?: 0) * 1000) }.distinctBy { it.link }.toList()
    fun write(all: List<Mark>) = "<!DOCTYPE NETSCAPE-Bookmark-file-1>\n<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n" + all.joinToString("") { "    <DT><A HREF=\"${safe(it.link)}\" ADD_DATE=\"${it.at / 1000}\">${safe(it.name)}</A>\n" } + "</DL><p>\n"
}

/** The words of a page, without everything around them. */
data class Piece(val kind: Char, val text: String)
data class Article(val name: String, val by: String, val link: String, val pieces: List<Piece>) {
    val words get() = pieces.sumOf { p -> p.text.split(' ', '\n').count { it.isNotEmpty() } }; val minutes get() = ((words + 110) / 220).coerceAtLeast(1)
    fun write() = JSONObject().put("name", name).put("by", by).put("link", link).put("pieces", JSONArray(pieces.map { JSONArray(listOf("${it.kind}", it.text)) })).toString()
    companion object { /** [text] comes out of a page, so nothing in it is trusted. */ fun read(text: String?, link: String = ""): Article? { val o = obj(text ?: return null); val a = o.optJSONArray("pieces") ?: return null; val all = (0 until minOf(a.length(), 4000)).mapNotNull { a.optJSONArray(it) }.mapNotNull { p -> val t = p.optString(1).trim(); val k = p.optString(0).firstOrNull() ?: 'p'; if (t.isEmpty()) null else Piece(if (k in "phqlc") k else 'p', t.take(20_000)) }; if (all.isEmpty()) return null; return Article(o.optString("name").trim().take(300).ifEmpty { Address.shown(link) }, o.optString("by").trim().take(200), link.ifEmpty { o.optString("link") }, all) } }
}

/** Whether Android gave what a page needs. For the place, the rough one is enough. */
internal fun enough(asked: Collection<String>, given: (String) -> Boolean) = asked.all(given) || asked.isNotEmpty() && asked.all { it.endsWith("_LOCATION") } && asked.any(given)
