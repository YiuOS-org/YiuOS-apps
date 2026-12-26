package org.yiuos.calendar

import android.util.Xml
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import java.time.Duration
import java.time.ZoneId

/** Calendars on the person's own server (CalDAV), and calendars at a web address. [plain] is only for tests. */
class Dav(private val plain: Boolean = false) {
    sealed interface Result
    class Failed(val why: String) : Result
    class Remote(val url: String, val name: String, val color: Int?, val locked: Boolean, val tag: String)
    class Found(val home: String, val cals: List<Remote>) : Result
    class File(val href: String, val tag: String, val events: List<Event>)
    class Sent(val uid: String, val href: String, val tag: String, val changed: Long)
    class News(val url: String, val tag: String, val files: List<File>, val gone: Set<String>, val sent: List<Sent>, val clashes: List<String>, val deleted: List<Pair<String, String>>, val refused: List<String>)
    class Synced(val account: String, val cals: List<Remote>, val news: List<News>) : Result
    /** [text] is null when nothing is new. */
    class Page(val text: String?, val tag: String) : Result

    private class Stop(val why: String) : IOException(why)
    private val client = OkHttpClient.Builder().connectTimeout(Duration.ofSeconds(15)).readTimeout(Duration.ofSeconds(40)).followSslRedirects(false).build()

    private fun <T : Result> trying(work: () -> T): Result = try { work() } catch (stop: Stop) { Failed(stop.why) } catch (_: IOException) { Failed("The server does not answer. Is the internet on, and is the address right?") }
    private fun link(text: String): HttpUrl {
        val whole = text.trim().replace(Regex("^webcals?://", RegexOption.IGNORE_CASE), "https://").let { if ("://" in it) it else "https://$it" }
        val link = whole.toHttpUrlOrNull() ?: throw Stop("This is not a web address.")
        if (!link.isHttps && !plain) throw Stop("Only addresses with https keep your password safe.")
        return link
    }

    // Questions

    private fun Response.text(most: Long = 30_000_000): String { val from = body.source(); if (from.request(most)) throw Stop("This calendar is too large."); return from.buffer.readUtf8() }
    private inner class Line(user: String, password: String) {
        private val key = Credentials.basic(user, password, Charsets.UTF_8)
        fun ask(method: String, link: HttpUrl, body: String? = null, kind: String = "application/xml; charset=utf-8", vararg heads: Pair<String, String>): Response {
            val request = Request.Builder().url(link).header("User-Agent", "YiuOS").header("Authorization", key).method(method, body?.toRequestBody(kind.toMediaType()))
            for ((name, value) in heads) request.header(name, value)
            val answer = client.newCall(request.build()).execute()
            if (answer.code == 401 || answer.code == 403 && method == "PROPFIND") { answer.close(); throw Stop("The name or the password is not right.") }
            return answer
        }
        fun props(link: HttpUrl, deep: Int, props: String): List<Part>? = ask("PROPFIND", link, "$HEAD<d:propfind $SPACES><d:prop>$props</d:prop></d:propfind>", heads = arrayOf("Depth" to "$deep")).use { if (it.code == 207) parts(it.text(), it.request.url) else null }
    }

    private class Node(val name: String, val with: Map<String, String>) { val inside = ArrayList<Node>(); var text = ""
        fun find(name: String): Node? = inside.firstNotNullOfOrNull { if (it.name == name) it else it.find(name) }
        fun all(name: String): List<Node> = inside.flatMap { if (it.name == name) listOf(it) else it.all(name) }
    }
    /** One thing on the server, with the properties that it has. */
    private class Part(val link: HttpUrl, val props: Node) {
        fun text(name: String) = props.find(name)?.text?.trim().orEmpty()
        fun href(name: String) = props.find(name)?.find("href")?.text?.trim()?.let(link::resolve)
        val calendar get() = props.find("resourcetype")?.find("calendar") != null
    }
    private fun parts(text: String, base: HttpUrl): List<Part> {
        val root = Node("", emptyMap()); val open = ArrayDeque(listOf(root))
        try {
            val xml = Xml.newPullParser(); xml.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true); xml.setInput(text.reader())
            while (true) when (xml.next()) {
                XmlPullParser.START_TAG -> { val node = Node(xml.name, List(xml.attributeCount) { xml.getAttributeName(it) to xml.getAttributeValue(it) }.toMap()); open.last().inside += node; open.addLast(node) }
                XmlPullParser.TEXT -> open.last().text += xml.text
                XmlPullParser.END_TAG -> open.removeLast()
                XmlPullParser.END_DOCUMENT -> break
            }
        } catch (_: XmlPullParserException) { throw Stop("This server does not speak CalDAV.") }
        return root.all("response").mapNotNull { one ->
            val link = one.inside.find { it.name == "href" }?.text?.trim()?.let(base::resolve) ?: return@mapNotNull null
            val good = one.inside.filter { it.name == "propstat" && it.find("status")?.text?.contains(" 200") != false }
            Part(link, Node("", emptyMap()).apply { good.forEach { inside += it.find("prop")?.inside.orEmpty() } })
        }
    }

    /** Finds the calendars of a person from the address of their server. */
    fun find(address: String, user: String, password: String): Result = trying {
        val start = link(address); val line = Line(user.trim(), password)
        val ask = "<d:current-user-principal/><c:calendar-home-set/><d:resourcetype/>"
        for (link in listOfNotNull(start, start.resolve("/.well-known/caldav"), start.resolve("/remote.php/dav/"), start.resolve("/dav/"))) {
            val me = line.props(link, 0, ask)?.firstOrNull() ?: continue
            var home = me.href("calendar-home-set") ?: me.href("current-user-principal")?.let { line.props(it, 0, ask)?.firstOrNull()?.href("calendar-home-set") }
            if (home == null && me.calendar) home = me.link
            if (home == null) continue
            val cals = calendars(line, home)
            if (cals.isEmpty()) throw Stop("There is no calendar on this server yet.")
            return@trying Found("$home", cals)
        }
        throw Stop("There is no calendar at this address.")
    }

    private fun calendars(line: Line, home: HttpUrl): List<Remote> {
        val all = line.props(home, 1, "<d:resourcetype/><d:displayname/><a:calendar-color/><s:getctag/><c:supported-calendar-component-set/><d:current-user-privilege-set/>") ?: throw Stop("The server does not show its calendars.")
        return all.filter { it.calendar }.filter { part -> part.props.find("supported-calendar-component-set")?.all("comp")?.let { kinds -> kinds.isEmpty() || kinds.any { it.with["name"]?.uppercase() == "VEVENT" } } != false }.map { part ->
            val rights = part.props.find("current-user-privilege-set")
            Remote("${part.link}", part.text("displayname").ifEmpty { part.link.pathSegments.last { it.isNotEmpty() } }, Regex("#([0-9A-Fa-f]{6})").find(part.text("calendar-color"))?.let { it.groupValues[1].toLong(16).toInt() or 0xFF000000.toInt() }, rights != null && listOf("write", "write-content", "all", "bind").none { rights.find(it) != null }, part.text("getctag"))
        }
    }

    /** Sends what is new here and reads what is new there. Nothing is changed in [state]. */
    fun sync(account: Account, password: String, state: State, here: ZoneId): Result = trying {
        val line = Line(account.user, password)
        val cals = calendars(line, link(account.home))
        Synced(account.id, cals, cals.mapNotNull { remote -> state.cals.find { it.account == account.id && it.url == remote.url }?.let { news(line, it, remote, state, here) } })
    }

    private fun news(line: Line, cal: Cal, remote: Remote, state: State, here: ZoneId): News {
        val home = link(cal.url); val mine = state.events.filter { it.cal == cal.id && it.binned == 0L }
        val sent = ArrayList<Sent>(); val clashes = ArrayList<String>(); val deleted = ArrayList<Pair<String, String>>(); val refused = ArrayList<String>()
        for (old in cal.gone) line.ask("DELETE", link(old.first), heads = if (old.second.isEmpty()) emptyArray() else arrayOf("If-Match" to old.second)).use { if (it.isSuccessful || it.code in setOf(403, 404, 410, 412)) deleted += old }
        if (!cal.locked) for ((uid, row) in mine.groupBy { it.uid }) {
            if (row.none { it.fresh }) continue
            val old = row.firstOrNull { it.href.isNotEmpty() }
            val link = old?.let { link(it.href) } ?: home.newBuilder().addPathSegment(uid.filter { it.isLetterOrDigit() || it in "-_@." }.ifEmpty { "${uid.hashCode()}" }.take(120) + ".ics").build()
            line.ask("PUT", link, Ics.write(row.sortedBy { it.instead != null }), "text/calendar; charset=utf-8", if (old == null) "If-None-Match" to "*" else if (old.tag.isEmpty()) "X-None" to "1" else "If-Match" to old.tag).use {
                if (it.isSuccessful) sent += Sent(uid, "$link", it.header("ETag").orEmpty(), row.maxOf { one -> one.changed }) else if (it.code == 412) clashes += uid else refused += row.first().title
            }
        }
        val quiet = remote.tag.isNotEmpty() && remote.tag == cal.tag && sent.isEmpty() && clashes.isEmpty() && deleted.isEmpty()
        if (quiet) return News(cal.url, cal.tag, emptyList(), emptySet(), sent, clashes, deleted, refused)
        val there = (line.props(home, 1, "<d:getetag/><d:resourcetype/>") ?: throw Stop("The server does not show this calendar.")).filter { it.props.find("resourcetype")?.find("collection") == null && it.link != home }.associate { "${it.link}" to it.text("getetag") }
        val known = mine.filter { it.href.isNotEmpty() }.associate { it.href to it.tag } + sent.associate { it.href to it.tag }
        val files = there.filter { (href, tag) -> tag.isEmpty() || known[href] != tag }.keys.chunked(50).flatMap { some ->
            val ask = "$HEAD<c:calendar-multiget $SPACES><d:prop><d:getetag/><c:calendar-data/></d:prop>" + some.joinToString("") { "<d:href>${xml(link(it).encodedPath)}</d:href>" } + "</c:calendar-multiget>"
            line.ask("REPORT", home, ask, heads = arrayOf("Depth" to "1")).use { answer -> if (answer.code != 207) throw Stop("The server did not send its events.") else parts(answer.text(), home) }
                .mapNotNull { part -> part.text("calendar-data").takeIf { it.isNotEmpty() }?.let { File("${part.link}", part.text("getetag"), Ics.read(it, here)) } }
        }
        // What was sent just now changes the tag, so the next sync looks once more.
        return News(cal.url, if (sent.isEmpty() && deleted.isEmpty()) remote.tag else "", files, known.keys - there.keys, sent, clashes, deleted, refused)
    }

    /** Reads a calendar at a web address. */
    fun web(address: String, tag: String): Result = trying {
        val request = Request.Builder().url(link(address)).header("User-Agent", "YiuOS").apply { if (tag.isNotEmpty()) header("If-None-Match", tag) }.build()
        client.newCall(request).execute().use {
            if (it.code == 304) return@trying Page(null, tag)
            if (!it.isSuccessful) throw Stop("There is no calendar at this address.")
            val text = it.text(); if (!Ics.isCalendar(text)) throw Stop("This is not a calendar.")
            Page(text, it.header("ETag").orEmpty())
        }
    }

    private companion object {
        const val HEAD = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
        const val SPACES = "xmlns:d=\"DAV:\" xmlns:c=\"urn:ietf:params:xml:ns:caldav\" xmlns:a=\"http://apple.com/ns/ical/\" xmlns:s=\"http://calendarserver.org/ns/\""
        fun xml(text: String) = text.replace("&", "&amp;").replace("<", "&lt;")
    }
}
