package org.yiuos.browser

import java.net.IDN
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

enum class Engine(val shown: String, val link: String) { Duck("DuckDuckGo", "https://duckduckgo.com/?q=%s"), Start("Startpage", "https://www.startpage.com/do/search?q=%s"), Mojeek("Mojeek", "https://www.mojeek.com/search?q=%s"), Wiki("Wikipedia", "https://en.wikipedia.org/w/index.php?title=Special:Search&search=%s"), Own("Your own", "") }

object Address {
    private val scheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:.*", RegexOption.DOT_MATCHES_ALL); private val host = Regex("^([\\p{L}\\p{N}_-]+\\.)+[\\p{L}][\\p{L}\\p{N}-]+\\.?$"); private val number = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
    /** What was typed as a link: an address, or a search. */
    fun read(typed: String, search: String): String { val text = typed.trim(); if (isLink(text)) return if (scheme.matches(text) && !Regex("^[^/]+:\\d+(/.*)?$").matches(text)) text else (if (plain(text)) "http://" else "https://") + text; return search.replace("%s", URLEncoder.encode(text, "UTF-8")) }
    private fun plain(text: String) = text.substringBefore('/').substringBefore(':').let { it == "localhost" || number.matches(it) || it.endsWith(".local") }
    fun isLink(typed: String): Boolean { val text = typed.trim(); if (text.isEmpty() || text.any { it.isWhitespace() }) return false; val low = text.lowercase(); if (low.startsWith("http://") || low.startsWith("https://")) return low.substringAfter("://").isNotEmpty(); if (low.startsWith("about:") || low.startsWith("view-source:")) return false
        val name = text.substringBefore('/').substringBefore('?').substringBefore('#').let { if (Regex(".*:\\d{1,5}$").matches(it)) it.substringBeforeLast(':') else it }; if ('@' in name || ':' in name) return false; return name.lowercase() == "localhost" || number.matches(name) && name.split('.').all { it.toInt() < 256 } || host.matches(name) }
    /** An own search page needs a place for the words. */
    fun goodSearch(link: String) = isLink(link) && link.startsWith("http") && "%s" in link
    fun host(link: String): String { val low = link.trim(); if (!low.startsWith("http://", true) && !low.startsWith("https://", true)) return ""; return low.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringBefore('\\').substringAfterLast('@').let { if (it.startsWith("[")) it.substringBefore(']') + "]" else it.substringBefore(':') }.lowercase().trimEnd('.') }
    /** The name of the site for the eye. Letters of other alphabets that imitate Latin ones stay in their raw form. */
    fun shown(link: String): String { val name = host(link).removePrefix("www."); if ("xn--" !in name) return name; val nice = try { IDN.toUnicode(name) } catch (_: IllegalArgumentException) { return name }; val good = nice.split('.').all { part -> val kinds = part.filter(Char::isLetter).map { Character.UnicodeScript.of(it.code) }.toSet(); kinds.size <= 1 && !(kinds == setOf(Character.UnicodeScript.CYRILLIC) && part.all { it in "аеорсухіјѕԁһӏԛԝ0123456789-" }) }; return if (good) nice else name }
    private val second = setOf("co", "com", "org", "net", "gov", "edu", "ac", "gob", "or", "ne", "go", "nom", "mil", "sch"); private val shared = setOf("github.io", "gitlab.io", "pages.dev", "workers.dev", "netlify.app", "vercel.app", "blogspot.com", "herokuapp.com", "web.app", "firebaseapp.com", "cloudfront.net", "azurewebsites.net", "neocities.org")
    /** The part of a host that one owner has. */
    fun site(host: String): String { if (number.matches(host) || host.startsWith("[")) return host; val p = host.split('.'); if (p.size <= 2) return host; val two = p.takeLast(2).joinToString("."); return if (two in shared || p.last().length == 2 && p[p.size - 2] in second) p.takeLast(3).joinToString(".") else two }
    private val follows = setOf("fbclid", "gclid", "gclsrc", "dclid", "wbraid", "gbraid", "msclkid", "yclid", "twclid", "ttclid", "igshid", "igsh", "mc_cid", "mc_eid", "_hsenc", "_hsmi", "__hstc", "__hssc", "__hsfp", "mkt_tok", "vero_id", "oly_anon_id", "oly_enc_id", "s_cid", "_openstat", "wickedid", "rb_clickid", "ml_subscriber", "ml_subscriber_hash", "srsltid", "ysclid", "epik", "_kx", "spm", "scm")
    /** The same link without what follows a person around. */
    fun clean(link: String): String { val hash = link.substringAfter('#', "").let { if (it.isEmpty()) "" else "#$it" }; val rest = link.substringBefore('#'); if ('?' !in rest || !rest.startsWith("http", true)) return link; val at = host(link); val left = rest.substringAfter('?').split('&').filter { val k = it.substringBefore('=').lowercase(); !(k in follows || k.startsWith("utm_") || k.startsWith("pk_") && k != "pk_id" || k == "si" && (at.endsWith("youtube.com") || at == "youtu.be" || at.endsWith("spotify.com"))) }; return rest.substringBefore('?') + (if (left.isEmpty()) "" else "?" + left.joinToString("&")) + hash }
    fun secure(link: String) = link.startsWith("https://", true)
    fun encrypted(link: String) = if (link.startsWith("http://", true)) "https://" + link.substring(7) else link
    /** This phone or the network at home, where encryption is rare. */
    fun near(link: String): Boolean { val h = host(link); if (h == "localhost" || h.endsWith(".local") || h == "[::1]") return true; if (!number.matches(h)) return false; val p = h.split('.').map { it.toInt() }; return p[0] == 10 || p[0] == 127 || p[0] == 192 && p[1] == 168 || p[0] == 172 && p[1] in 16..31 || p[0] == 169 && p[1] == 254 }
    /** The words of a search, if [link] is one. */
    fun words(link: String): String? { val h = host(link).removePrefix("www."); if (h !in setOf("duckduckgo.com", "startpage.com", "mojeek.com")) return null; val q = link.substringAfter('?', "").substringBefore('#').split('&').firstOrNull { it.startsWith("q=") || it.startsWith("query=") } ?: return null; return try { URLDecoder.decode(q.substringAfter('='), "UTF-8").trim().ifEmpty { null } } catch (_: IllegalArgumentException) { null } }
    /** The app link inside of an intent link, and the page to open if no app has it. */
    fun fallback(link: String): String? = Regex("S\\.browser_fallback_url=([^;]+)").find(link)?.groupValues?.get(1)?.let { try { URLDecoder.decode(it, "UTF-8") } catch (_: IllegalArgumentException) { null } }?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    fun fileName(link: String): String = try { URI(link).path?.substringAfterLast('/')?.ifEmpty { null } } catch (_: java.net.URISyntaxException) { null } ?: "download"
}
