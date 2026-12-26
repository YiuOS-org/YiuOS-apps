package org.yiuos.calendar

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetSocketAddress
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.util.Base64

/** Talks to a small server that behaves like a real one. */
@RunWith(RobolectricTestRunner::class)
class DavTest {
    private val files = sortedMapOf<String, String>()
    private val asked = ArrayList<String>()
    private var password = "secret"
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { call ->
            val path = call.requestURI.path; val body = call.requestBody.readBytes().decodeToString(); asked += "${call.requestMethod} $path"
            fun answer(code: Int, text: String = "", vararg heads: Pair<String, String>) { for ((name, value) in heads) call.responseHeaders.add(name, value); val bytes = text.toByteArray(); call.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong()); if (bytes.isNotEmpty()) call.responseBody.write(bytes); call.close() }
            fun tag(text: String) = "\"${text.hashCode()}\""
            fun many(vararg parts: Pair<String, String>) = answer(207, """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav" xmlns:a="http://apple.com/ns/ical/" xmlns:s="http://calendarserver.org/ns/">""" + parts.joinToString("") { (href, prop) -> "<d:response><d:href>$href</d:href><d:propstat><d:prop>$prop</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat><d:propstat><d:prop><d:quota/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat></d:response>" } + "</d:multistatus>")
            val good = "Basic " + Base64.getEncoder().encodeToString("me:$password".toByteArray())
            when {
                path == "/.well-known/caldav" -> answer(301, "", "Location" to "/dav/")
                path == "/web.ics" -> if (call.requestHeaders.getFirst("If-None-Match") == "\"w\"") answer(304) else answer(200, "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:w\r\nDTSTART:20261226T100000Z\r\nSUMMARY:Play\r\nEND:VEVENT\r\nEND:VCALENDAR", "ETag" to "\"w\"")
                path == "/" -> answer(405)
                call.requestHeaders.getFirst("Authorization") != good -> answer(401, "", "WWW-Authenticate" to "Basic realm=\"x\"")
                call.requestMethod == "PROPFIND" && path == "/dav/" -> many("/dav/" to "<d:current-user-principal><d:href>/dav/me/</d:href></d:current-user-principal>")
                call.requestMethod == "PROPFIND" && path == "/dav/me/" -> many("/dav/me/" to "<c:calendar-home-set><d:href>/dav/cals/</d:href></c:calendar-home-set>")
                call.requestMethod == "PROPFIND" && path == "/dav/cals/" -> many("/dav/cals/" to "<d:resourcetype><d:collection/></d:resourcetype>",
                    "/dav/cals/home/" to "<d:resourcetype><d:collection/><c:calendar/></d:resourcetype><d:displayname>Home &amp; garden</d:displayname><a:calendar-color>#2F6FD6FF</a:calendar-color><s:getctag>${tag(files.toString()).trim('"')}</s:getctag><c:supported-calendar-component-set><c:comp name=\"VEVENT\"/></c:supported-calendar-component-set>",
                    "/dav/cals/todo/" to "<d:resourcetype><d:collection/><c:calendar/></d:resourcetype><d:displayname>Tasks</d:displayname><c:supported-calendar-component-set><c:comp name=\"VTODO\"/></c:supported-calendar-component-set>",
                    "/dav/cals/team/" to "<d:resourcetype><d:collection/><c:calendar/></d:resourcetype><d:displayname>Team</d:displayname><d:current-user-privilege-set><d:privilege><d:read/></d:privilege></d:current-user-privilege-set>")
                call.requestMethod == "PROPFIND" && path == "/dav/cals/team/" -> many("/dav/cals/team/" to "<d:resourcetype><d:collection/></d:resourcetype>")
                call.requestMethod == "PROPFIND" -> many("/dav/cals/home/" to "<d:resourcetype><d:collection/></d:resourcetype>", *files.map { (name, text) -> name.replace(" ", "%20") to "<d:getetag>${tag(text)}</d:getetag>" }.toTypedArray())
                call.requestMethod == "REPORT" -> many(*files.filter { body.contains(it.key.replace(" ", "%20")) }.map { (name, text) -> name.replace(" ", "%20") to "<d:getetag>${tag(text)}</d:getetag><c:calendar-data><![CDATA[$text]]></c:calendar-data>" }.toTypedArray())
                call.requestMethod == "PUT" && (!path.endsWith(".ics") || "SUMMARY:Bad" in body) -> answer(403)
                call.requestMethod == "PUT" -> { val old = files[path]; val match = call.requestHeaders.getFirst("If-Match"); if (call.requestHeaders.getFirst("If-None-Match") == "*" && old != null || match != null && match != old?.let(::tag)) answer(412) else { files[path] = body; answer(201, "", "ETag" to tag(body)) } }
                call.requestMethod == "DELETE" -> if (files.remove(path) != null) answer(204) else answer(404)
                else -> answer(404)
            }
        }
        start()
    }
    @After fun stop() = server.stop(0)
    private val address = "http://127.0.0.1:${server.address.port}"
    private val dav = Dav(plain = true)
    private var now = ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]")
    private val model = CalModel(Shelf(Files.createTempDirectory("calendar").toFile()), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { now }) { }
    private fun sync() = model.synced(dav.sync(model.state.accounts.single(), password, model.state, now.zone))
    private fun titles() = model.state.events.filter { it.binned == 0L }.map { it.title }.sorted()
    private fun ics(uid: String, title: String) = "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:$uid\r\nDTSTART;TZID=Europe/Athens:20261228T100000\r\nSUMMARY:$title\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
    private fun connect(): Cal { val found = dav.find(address, "me", password) as Dav.Found; model.addServer(address, "me", found); return model.state.cals.first { it.name == "Home & garden" } }

    @Test fun findsCalendars() {
        val home = connect()
        assertEquals(listOf("Home & garden", "Team"), model.state.cals.filter { it.kind == Kind.Server }.map { it.name }); assertEquals(0xFF2F6FD6.toInt(), home.color); assertTrue(model.state.cals.first { it.name == "Team" }.locked)
        assertEquals("The name or the password is not right.", (dav.find(address, "me", "wrong") as Dav.Failed).why)
        assertEquals("Only addresses with https keep your password safe.", (Dav().find("http://example.com", "me", "x") as Dav.Failed).why)
        assertTrue((dav.find("http://127.0.0.1:1", "me", "x") as Dav.Failed).why.startsWith("The server does not answer"))
    }

    @Test fun goesBothWays() {
        val home = connect(); files["/dav/cals/home/a b.ics"] = ics("a", "Theirs")
        val start = LocalDateTime.parse("2026-12-26T20:30"); val id = model.keep(Event(0, home.id, "Dinner", start, start.plusHours(2), zone = "Europe/Athens", files = listOf(Paper("x", "x", 1))))
        assertEquals(null, sync()); assertEquals(listOf("Dinner", "Theirs"), titles()); assertEquals(2, files.size); assertTrue(files.values.any { "SUMMARY:Dinner" in it }); assertTrue(!model.find(id)!!.fresh)
        // Nothing new: only the list of calendars is read.
        sync(); asked.clear(); sync(); assertEquals(listOf("PROPFIND /dav/cals/", "PROPFIND /dav/cals/team/"), asked)
        val name = files.entries.first { "Dinner" in it.value }.key; files[name] = files.getValue(name).replace("Dinner", "Late dinner"); sync(); assertEquals(listOf("Late dinner", "Theirs"), titles())
        assertEquals("what only this phone knows stays", 1, model.state.events.first { it.title == "Late dinner" }.files.size)
        files.remove("/dav/cals/home/a b.ics"); sync(); assertEquals(listOf("Late dinner"), titles())
        val mine = model.state.events.single(); model.delete(model.shown(mine, mine.start), Which.All); sync(); assertTrue(files.isEmpty())
        model.restore(mine.id); sync(); assertEquals("back from the bin, it is new to the server", 1, files.size)
    }

    @Test fun keepsBothWhenBothChanged() {
        val home = connect(); files["/dav/cals/home/a.ics"] = ics("a", "Plan"); sync()
        val plan = model.state.events.single(); assertEquals(home.id, plan.cal); model.change(model.shown(plan, plan.start), plan.copy(title = "My plan"), Which.All); files["/dav/cals/home/a.ics"] = ics("a", "Their plan")
        sync(); sync(); assertEquals(listOf("My plan (from this phone)", "Their plan"), titles()); assertEquals(2, files.size)
    }

    @Test fun movesBetweenCalendars() {
        val home = connect(); val start = LocalDateTime.parse("2026-12-26T20:30"); val id = model.keep(Event(0, home.id, "Dinner", start, start.plusHours(2), zone = "Europe/Athens")); sync(); assertEquals(1, files.size)
        val one = model.find(id)!!; model.change(model.shown(one, start), one.copy(cal = "mine"), Which.All); sync(); assertTrue(files.isEmpty()); assertEquals(listOf("Dinner"), titles())
        password = "new"; assertEquals("The name or the password is not right.", model.synced(dav.sync(model.state.accounts.single(), "old", model.state, now.zone))); assertEquals(listOf("Dinner"), titles())
    }

    @Test fun tellsWhatTheServerRefuses() {
        val home = connect(); val start = LocalDateTime.parse("2026-12-26T20:30"); for (title in listOf("Bad", "Good")) model.keep(Event(0, home.id, title, start, start.plusHours(2), zone = "Europe/Athens"))
        assertEquals("The server did not take “Bad”.", sync()); assertEquals(1, files.size); assertEquals(listOf("Bad", "Good"), titles())
    }

    @Test fun readsWebAddresses() {
        val new = dav.web("$address/web.ics", "") as Dav.Page; assertEquals("Play", Ics.read(new.text!!, now.zone).single().title); assertNull((dav.web("$address/web.ics", new.tag) as Dav.Page).text)
        assertEquals("This is not a calendar.", (dav.web("$address/none", "") as Dav.Failed).why.replace("There is no calendar at this address.", "This is not a calendar."))
    }
}
