package org.yiuos.browser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import org.yiuos.shared.Safe
import org.yiuos.shared.plain
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID

/** A password for one site. [site] is its start, like https://market.example. */
data class Entry(val id: String, val site: String, val name: String, val word: String, val at: Long, val used: Long = 0, val title: String = "") { val shown get() = title.ifEmpty { Address.shown(site) }
    override fun toString() = "Entry of $site" // the password never ends up in a log
}
/** What forms ask for. */
data class Person(val name: String = "", val street: String = "", val postal: String = "", val city: String = "", val country: String = "", val phone: String = "", val mail: String = "") {
    /** The two letters that forms know a country by. */ val code: String get() { val c = plain(country.trim()); if (c.isEmpty()) return ""; return Locale.getISOCountries().firstOrNull { it.lowercase() == c || listOf(Locale.ENGLISH, Locale.getDefault(), Locale("el")).any { l -> plain(Locale("", it).getDisplayCountry(l)) == c } }.orEmpty() }
    override fun toString() = "Person"
}
enum class Wants { No, New, Change }

/** The passwords. They are written down only locked, with a key that never leaves this phone. */
class Vault(private val safe: Safe, private val old: (String) -> String, private val keep: (String, String) -> Unit, private val time: () -> Long) {
    var all by mutableStateOf(emptyList<Entry>()); private set; var offer by mutableStateOf(true); private set; var fill by mutableStateOf(true); private set; var warn by mutableStateOf(true); private set; private var not = emptySet<String>(); var person by mutableStateOf<Person?>(null); private set
    /** They are there, but the phone does not open them now. Nothing is written then. */ var lost by mutableStateOf(false); private set
    /** The phone PIN was given since Browser was opened. */ var open by mutableStateOf(false)
    init { again() }
    fun again() { val t = old("vault"); lost = false; if (t.isEmpty()) return; val o = try { safe.open(t)?.let(::JSONObject) } catch (_: org.json.JSONException) { null } catch (_: ProviderException) { null }; if (o == null) { lost = true; return }; read(o) }
    /** Starts with an empty one, after the person said so. */ fun anew() { lost = false; all = emptyList(); person = null; not = emptySet(); write() }

    private fun read(o: JSONObject) { val a = o.optJSONArray("all") ?: JSONArray(); all = List(a.length()) { a.getJSONObject(it) }.map { Entry(it.getString("i"), it.getString("s"), it.optString("n"), it.optString("w"), it.optLong("a"), it.optLong("u"), it.optString("t")) }; offer = o.optBoolean("offer", true); fill = o.optBoolean("fill", true); warn = o.optBoolean("warn", true); val n = o.optJSONArray("not") ?: JSONArray(); not = List(n.length()) { n.getString(it) }.toSet()
        person = o.optJSONArray("me")?.let { p -> Person(p.optString(0), p.optString(1), p.optString(2), p.optString(3), p.optString(4), p.optString(5), p.optString(6)) } }
    private fun plain(now: List<Entry> = all): JSONObject { val p = person; val o = JSONObject().put("all", JSONArray(now.map { JSONObject().put("i", it.id).put("s", it.site).put("n", it.name).put("w", it.word).put("a", it.at).put("u", it.used).put("t", it.title) })).put("offer", offer).put("fill", fill).put("warn", warn).put("not", JSONArray(not)); if (p != null) o.put("me", JSONArray(listOf(p.name, p.street, p.postal, p.city, p.country, p.phone, p.mail))); return o }
    private fun write(now: List<Entry> = all): Boolean { if (lost) return false; val o = plain(now)
        val t = try { safe.close(o.toString()) } catch (_: GeneralSecurityException) { return false } catch (_: ProviderException) { return false }; keep("vault", t); all = now; return true }

    fun set(offer: Boolean = this.offer, fill: Boolean = this.fill, warn: Boolean = this.warn) { this.offer = offer; this.fill = fill; this.warn = warn; write() }
    fun never(link: String) { not = not + (site(link) ?: return); write() }
    fun me(p: Person) { person = p.takeIf { it != Person() }; write() }

    private fun same(site: String, name: String) = all.firstOrNull { it.site == site && it.name == name } ?: if (name.isEmpty()) all.filter { it.site == site }.singleOrNull() else all.firstOrNull { it.site == site && it.name.isEmpty() }
    /** Whether a password that was typed on a page is worth a question. */
    fun wants(link: String, name: String, word: String): Wants { val s = site(link); if (lost || !offer || s == null || s in not || word.isEmpty() || word == DOTS) return Wants.No; val e = same(s, name) ?: return Wants.New; return if (e.word != word) Wants.Change else if (e.name.isEmpty() && name.isNotEmpty()) Wants.Change else Wants.No }
    /** Whose password would change. A page that asks for no name could mean another one, so the person sees it first. */ fun whose(link: String, name: String): String = site(link)?.let { same(it, name) }?.name.orEmpty()
    /** [apart] keeps it next to the old one. */ fun save(link: String, name: String, word: String, apart: Boolean = false): Boolean { val s = site(link) ?: return false; val e = if (apart) null else same(s, name); return write(if (e == null) all + Entry(UUID.randomUUID().toString(), s, name, word, time()) else all.map { if (it.id == e.id) it.copy(name = name.ifEmpty { it.name }, word = word, at = time()) else it }) }
    fun put(e: Entry) = write(if (all.any { it.id == e.id }) all.map { if (it.id == e.id) e else it } else all + e)
    fun drop(id: String) = write(all.filter { it.id != id })
    fun used(id: String) { write(all.map { if (it.id == id) it.copy(used = time()) else it }) }
    /** Those of one owner of sites, the one used last first. The engine asks with the owner's part, like market.example. */
    fun of(owner: String): List<Entry> { if (!fill || '.' !in owner && owner != "localhost") return emptyList(); val o = owner.lowercase(); return all.filter { val h = Address.host(it.site); h == o || h.endsWith(".$o") && !h.first().isDigit() }.sortedByDescending { maxOf(it.used, it.at) } }
    fun find(words: String): List<Entry> { val w = plain(words.trim()); return all.filter { w.isEmpty() || w in plain(it.shown + " " + it.site + " " + it.name) }.sortedBy { plain(it.shown) } }

    fun weak(e: Entry): String? { if (!warn) return null; if (easy(e.word)) return "Easy to guess"; val o = Address.site(Address.host(e.site)); return all.firstOrNull { it.word == e.word && it.id != e.id && Address.site(Address.host(it.site)) != o }?.let { "Also used at ${it.shown}" } }
    val weak get() = all.count { weak(it) != null }

    /** Reads the file of another browser or of Bitwarden. What is here already stays as it is. Gives the number of new ones. */
    fun bring(text: String): Int { val rows = table(text); val head = rows.firstOrNull()?.map { it.trim().trimStart('\uFEFF').lowercase() } ?: return 0; fun at(vararg n: String): Int { return n.map { head.indexOf(it) }.firstOrNull { it >= 0 } ?: -1 }; val u = at("url", "login_uri", "website", "web site", "uri"); val n = at("username", "login_username", "user name", "login", "email"); val w = at("password", "login_password"); val t = at("name", "title"); if (u < 0 || w < 0) return 0
        val new = ArrayList<Entry>(); for (r in rows.drop(1)) { val s = site(r.getOrElse(u) { "" }.substringBefore(",http").trim()) ?: continue; val word = r.getOrElse(w) { "" }; val name = r.getOrElse(n) { "" }; if (word.isEmpty() || (all + new).any { it.site == s && it.name == name }) continue; val title = r.getOrElse(t) { "" }.trim().takeIf { it.isNotEmpty() && !Address.isLink(it) }.orEmpty(); new += Entry(UUID.randomUUID().toString(), s, name, word, time(), 0, title) }
        return if (new.isEmpty() || !write(all + new)) 0 else new.size }

    /** All of it, for a file that is locked in another way. */ fun pack() = plain()
    /** Adds what is not here yet. Gives how many passwords are new. */
    fun unpack(o: JSONObject): Int { val a = o.optJSONArray("all") ?: JSONArray(); val new = List(a.length()) { a.optJSONObject(it) }.filterNotNull().map { Entry(UUID.randomUUID().toString(), it.optString("s"), it.optString("n"), it.optString("w"), it.optLong("a"), it.optLong("u"), it.optString("t")) }.filter { n -> n.site.isNotEmpty() && n.word.isNotEmpty() && all.none { it.site == n.site && it.name == n.name } }
        val was = person; if (was == null) o.optJSONArray("me")?.let { p -> person = Person(p.optString(0), p.optString(1), p.optString(2), p.optString(3), p.optString(4), p.optString(5), p.optString(6)) }; if (write(all + new)) return new.size; person = was; return 0 }

    companion object {
        /** What the engine gets instead of a password until the person chose one. */ const val DOTS = "••••••••"
        /** The start of an address that a password belongs to, or null. */
        fun site(link: String): String? { val text = link.trim(); val full = if ("://" in text) text else if (Address.isLink(text)) Address.read(text, "") else return null; val kind = full.substringBefore("://").lowercase(); if (kind != "http" && kind != "https") return null; val h = Address.host(full); if (h.isEmpty() || h.any { it.isWhitespace() }) return null
            val port = full.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@').substringAfterLast(']').substringAfter(':', "").toIntOrNull(); return "$kind://$h" + if (port == null || port == 443 && kind == "https" || port == 80 && kind == "http") "" else ":$port" }
        private val common = listOf("password", "passwort", "qwerty", "azerty", "letmein", "iloveyou", "welcome", "admin", "monkey", "dragon", "football", "olympiakos", "panathinaikos", "kodikos", "abc123", "123456")
        fun easy(word: String): Boolean { val low = word.lowercase(); val kinds = word.map { when { it.isLowerCase() -> 1; it.isUpperCase() -> 2; it.isDigit() -> 3; else -> 4 } }.toSet().size; return word.length < 8 || word.toSet().size < 5 || word.all { it.isDigit() } || common.any { it in low && word.length < it.length + 5 } || word.length < 12 && kinds < 3 }
        private const val LOW = "abcdefghijkmnpqrstuvwxyz"; private const val HIGH = "ABCDEFGHJKLMNPQRSTUVWXYZ"; private const val NUMBERS = "23456789"; private val chance = SecureRandom()
        /** Four groups of five, without letters that look alike. */
        fun strong(): String { while (true) { val all = LOW + HIGH + NUMBERS; val w = (1..4).joinToString("-") { (1..5).map { all[chance.nextInt(all.length)] }.joinToString("") }; if (w.any { it in LOW } && w.any { it in HIGH } && w.any { it in NUMBERS } && !easy(w)) return w } }
        /** Rows of a file with commas, where quotes can hold commas and new lines. */
        internal fun table(text: String): List<List<String>> { val rows = ArrayList<List<String>>(); var row = ArrayList<String>(); val cell = StringBuilder(); var inside = false; var i = 0; fun cell() { row.add(cell.toString()); cell.clear() }; fun row() { cell(); if (row.size > 1 || row[0].isNotEmpty()) rows.add(row); row = ArrayList() }
            while (i < text.length) { val c = text[i]; if (inside) { if (c == '"') { if (text.getOrNull(i + 1) == '"') { cell.append('"'); i++ } else inside = false } else cell.append(c) } else when (c) { '"' -> inside = true; ',' -> cell(); '\r' -> Unit; '\n' -> row(); else -> cell.append(c) }; i++ }; if (cell.isNotEmpty() || row.isNotEmpty()) row(); return rows }
    }
}
