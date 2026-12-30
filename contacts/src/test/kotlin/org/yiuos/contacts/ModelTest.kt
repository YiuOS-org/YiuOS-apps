package org.yiuos.contacts

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.yiuos.shared.Cards
import org.yiuos.shared.Line
import org.yiuos.shared.Person
import org.yiuos.shared.Told
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZonedDateTime

/** The address book of a phone, in memory. */
class PaperBook(start: List<Person> = emptyList(), var talks: List<Talk> = emptyList()) : Book {
    var people = start.mapIndexed { at, person -> person.copy(id = at + 1L, key = "k${at + 1}", store = "") }; var works = true; val pictures = HashMap<String, ByteArray>()
    private var next = start.size + 1L
    override fun people() = people
    override fun talks() = talks
    override fun save(person: Person, old: Person?, picture: ByteArray?): Boolean { if (!works) return false; val id = old?.id ?: next++; val new = person.copy(id = id, key = "k$id", store = ""); if (picture != null) { if (picture.isEmpty()) pictures -= new.key else pictures[new.key] = picture }; people = people.filterNot { it.id == id } + new.copy(photo = if (new.key in pictures) "content://p/${new.key}" else ""); return true }
    override fun remove(people: List<Person>): Boolean { if (!works) return false; this.people = this.people.filterNot { one -> people.any { it.id == one.id } }; return true }
    override fun join(people: List<Person>): Boolean { val first = people.minBy { it.id }; this.people = this.people.filterNot { one -> people.any { it.id == one.id } } + first.copy(numbers = people.flatMap { it.numbers }.distinct(), mails = people.flatMap { it.mails }.distinct()); return works }
    override fun picture(person: Person) = pictures[person.key]
}

@RunWith(RobolectricTestRunner::class)
class ModelTest {
    private var now = ZonedDateTime.parse("2026-12-30T09:41+02:00[Europe/Athens]")
    private fun ago(days: Long) = now.minusDays(days).toInstant().toEpochMilli()
    private val folder = Files.createTempDirectory("contacts").toFile()
    private fun one(name: String, number: String = "", vararg groups: String) = Person(name = name, numbers = listOf(number).filter { it.isNotEmpty() }.map { Line(it) }, groups = groups.toList())
    private val eleni = one("Eleni Marinou", "+306940000000", "Family").copy(birthday = "1990-06-03", address = "Agiou Nikolaou 12, Patras", note = "Allergic to nuts", mails = listOf(Line("eleni@example.org", "Home")), star = true)
    private val book = PaperBook(listOf(eleni, one("Anna Kosta", "6900000000", "Friends"), one("Stavros", "+306970000001", "Family"), one("Ιωάννης Βλάχος", "2610000000", "Work").copy(job = "Library"), one("Maria Zervou", "+306970000002").copy(birthday = "1996-12-30")))
    private fun model() = ContactsModel(Shelf(folder), book, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { now }, "30").also { it.load() }
    private fun ContactsModel.one(name: String) = people.first { it.name == name }

    // The list

    @Test fun sortsByFirstOrLastName() {
        val model = model(); assertEquals(listOf("Anna Kosta", "Eleni Marinou", "Maria Zervou", "Stavros", "Ιωάννης Βλάχος"), model.people.map { it.name }); assertEquals("E", model.letter(model.one("Eleni Marinou")))
        model.options { copy(last = true) }; assertEquals(listOf("Anna Kosta", "Eleni Marinou", "Stavros", "Maria Zervou", "Ιωάννης Βλάχος"), model.people.map { it.name }); assertEquals("K", model.letter(model.one("Anna Kosta")))
    }
    @Test fun findsByAnything() {
        val model = model(); fun names(words: String) = model.find(words).map { it.name.substringBefore(' ') }
        assertEquals(listOf("Eleni"), names("patras")); assertEquals(listOf("Eleni"), names("nuts")); assertEquals(listOf("Eleni"), names("694 000")); assertEquals(listOf("Eleni", "Stavros"), names("family")); assertEquals(listOf("Ιωάννης"), names("ιωαννησ library")); assertEquals(listOf("Eleni"), names("mar el")); assertTrue(names("zzz").isEmpty()); assertEquals(5, names(" ").size)
    }
    @Test fun showsGroups() {
        val model = model(); assertEquals(listOf("Family", "Friends", "Work"), model.groups); assertEquals(listOf("Eleni Marinou", "Stavros"), model.members("Family").map { it.name }); assertEquals(listOf("Maria Zervou"), model.members("").map { it.name })
        model.addGroup(" Football "); assertEquals(listOf("Family", "Football", "Friends", "Work"), model.groups); assertEquals(listOf("Family", "Football", "Friends", "Work"), model().groups)
    }
    @Test fun saysOneThingUnderTheName() {
        val model = model(); assertEquals("Family, Patras", model.second(model.one("Eleni Marinou"))); assertEquals("Work, Library", model.second(model.one("Ιωάννης Βλάχος"))); assertEquals("", model.second(model.one("Maria Zervou")))
        model.extra(model.one("Eleni Marinou")) { copy(tie = "Sister") }; assertEquals("Sister, in Family", model.about(model.one("Eleni Marinou"))); assertEquals("Friends", model.about(model.one("Anna Kosta")))
    }

    // Changing

    @Test fun savesANewPerson() {
        val model = model(); var key: String? = ""; model.save(Person(name = " Zoe ", numbers = listOf(Line(" 6900000009 "), Line(""))), Extra(tie = "Aunt")) { key = it }
        val zoe = model.person(key!!)!!; assertEquals("Zoe", zoe.name); assertEquals(listOf(Line("6900000009")), zoe.numbers); assertEquals("Aunt", model.extra(zoe).tie)
        book.works = false; model.save(Person(name = "No"), Extra()) { key = it }; assertNull(key)
    }
    @Test fun knowsWhenANoteWasWritten() {
        val model = model(); val had = model.notes(model.one("Eleni Marinou")); assertEquals(listOf("Allergic to nuts" to null), had)
        model.note(model.one("Eleni Marinou"), "Blue cups\nfrom the market"); assertEquals(listOf("Blue cups from the market" to LocalDate.parse("2026-12-30"), "Allergic to nuts" to null), model.notes(model.one("Eleni Marinou"))); assertEquals("Blue cups from the market\nAllergic to nuts", book.people.first { it.name == "Eleni Marinou" }.note)
        model.unnote(model.one("Eleni Marinou"), "Allergic to nuts"); assertEquals(1, model.notes(model.one("Eleni Marinou")).size)
    }
    @Test fun givesBackWhatWasDeleted() {
        book.pictures["k1"] = byteArrayOf(4, 2); book.people = book.people.map { if (it.key == "k1") it.copy(photo = "content://p/k1", tone = "content://sea") else it }
        val model = model(); model.extra(model.one("Eleni Marinou")) { copy(tie = "Sister", days = 14) }; model.remove(listOf(model.one("Eleni Marinou"))); assertEquals(4, model.people.size); assertEquals("Eleni Marinou deleted", model.undoable); assertEquals(1, model.state.bin.size)
        model.undo(); val back = model.one("Eleni Marinou"); assertEquals("Sister", model.extra(back).tie); assertEquals("content://sea", back.tone); assertArrayEquals(byteArrayOf(4, 2), book.pictures[back.key]); assertTrue(model.state.bin.isEmpty())
        model.remove(listOf(back)); now = now.plusDays(31); assertTrue(model().state.bin.isEmpty()); assertEquals(0, File(folder, "bin").listFiles().orEmpty().size)
    }

    // Only in YiuOS

    @Test fun hidesAContactFromOtherApps() {
        val model = model(); book.pictures["k1"] = byteArrayOf(4, 2); book.people = book.people.map { if (it.key == "k1") it.copy(photo = "content://p/k1") else it }; model.load()
        var key: String? = null; model.extra(model.one("Eleni Marinou")) { copy(tie = "Sister") }; model.save(model.one("Eleni Marinou").copy(store = Told.STORE), null) { key = it }
        assertTrue(book.people.none { it.name == "Eleni Marinou" }); val hidden = model.person(key!!)!!; assertEquals(Told.STORE, hidden.store); assertEquals("Sister", model.extra(hidden).tie); assertTrue(hidden.photo.startsWith("content://org.yiuos.contacts.door/picture/")); assertArrayEquals(byteArrayOf(4, 2), model.pictureFile(hidden.key)!!.readBytes())
        assertEquals(listOf("Eleni Marinou"), model().people.filter { it.store == Told.STORE }.map { it.name }); assertEquals(5, model.people.size)
        // And back again.
        model.save(hidden.copy(store = ""), null) { key = it }; assertEquals("k6", key); assertArrayEquals(byteArrayOf(4, 2), book.pictures["k6"]); assertNull(model.pictureFile(hidden.key)); assertTrue(model.state.own.isEmpty()); assertEquals("Sister", model.extra(model.person("k6")!!).tie)
    }
    @Test fun changesAPrivateContact() {
        val model = model(); var key: String? = null; model.save(Person(name = "Doctor", numbers = listOf(Line("2100000000")), store = Told.STORE), Extra(), byteArrayOf(1)) { key = it }; val doctor = model.person(key!!)!!; assertTrue(doctor.id < 0)
        model.save(doctor.copy(name = "Dr. Pappas"), null, ByteArray(0)); val new = model.person(key!!)!!; assertEquals("Dr. Pappas", new.name); assertEquals("", new.photo); model.remove(listOf(new)); assertNull(model.person(key!!)); model.undo(); assertEquals(Told.STORE, model.one("Dr. Pappas").store)
    }
    @Test fun doesNotLosePeopleWhenSavingFails() { val model = model(); book.works = false; var key: String? = "x"; model.save(model.one("Anna Kosta").copy(store = Told.STORE), null) { key = it }; assertNull(key); assertEquals(1, model.people.count { it.name == "Anna Kosta" }); assertTrue(model.state.own.isEmpty()) }

    // Groups

    @Test fun givesAGroupItsRingtone() {
        val model = model(); model.save(model.one("Stavros").copy(tone = "content://own"), null); model.group("Family") { copy(tone = "content://sea") }; assertEquals("content://sea", model.one("Eleni Marinou").tone); assertEquals("content://own", model.one("Stavros").tone)
        model.members("Family", listOf(model.one("Eleni Marinou"), model.one("Stavros"), model.one("Anna Kosta"))); assertEquals("content://sea", model.one("Anna Kosta").tone); assertEquals(listOf("Friends", "Family"), model.one("Anna Kosta").groups)
        model.members("Family", listOf(model.one("Anna Kosta"))); assertEquals("", model.one("Eleni Marinou").tone); assertTrue(model.one("Eleni Marinou").groups.isEmpty())
        model.group("Family") { copy(tone = "") }; assertEquals("", model.one("Anna Kosta").tone)
    }
    @Test fun namesAGroupAnew() {
        val model = model(); model.group("Family") { copy(loud = true) }; model.renameGroup("Family", "Home"); assertEquals(listOf("Friends", "Home", "Work"), model.groups); assertEquals(2, model.members("Home").size); assertTrue(model.group("Home").loud)
        model.removeGroup("Home"); assertEquals(listOf("Friends", "Work"), model.groups); assertEquals(5, model.people.size)
    }
    @Test fun tellsPhoneWhoIsLoud() {
        val model = model(); model.group("Family") { copy(loud = true, front = true) }; model.extra(model.one("Anna Kosta")) { copy(loud = true) }
        assertEquals(setOf("k1", "k2", "k3"), model.loud()); assertEquals(listOf("k1", "k3"), model.front())
    }

    // Stay in touch

    @Test fun knowsWhenYouTalked() {
        book.talks = listOf(Talk("694 000 0000", ago(3), true, false, 720), Talk("+306940000000", ago(9), false, true), Talk("6900000000", ago(35), true, true, 60), Talk("6970000001", ago(1), true, false, 0))
        val model = model(); val last = model.last(model.one("Eleni Marinou"))!!; assertEquals("You talked 3 days ago" to "12 minutes, Eleni called", model.said(last, "Eleni")); assertEquals("You talked 5 weeks ago", model.said(model.last(model.one("Anna Kosta"))!!, "Anna").first)
        // A call that nobody took is no talk.
        assertNull(model.last(model.one("Stavros"))); assertEquals("You wrote yesterday" to "A message", model.said(Talk("1", ago(1), false, true), "X")); assertEquals("Eleni wrote today" to "A message", model.said(Talk("1", ago(0), false, false), "Eleni"))
        assertEquals(listOf("today", "yesterday", "13 days ago", "2 weeks ago", "8 weeks ago", "3 months ago", "a year ago", "2 years ago"), listOf(0L, 1, 13, 14, 60, 92, 366, 800).map { model.ago(ago(it)) })
    }
    @Test fun remindsAfterAWhile() {
        book.talks = listOf(Talk("6900000000", ago(35), true, true, 60), Talk("6940000000", ago(70), true, true, 60)); val model = model()
        model.touch(model.one("Anna Kosta"), 30); model.touch(model.one("Stavros"), 14); assertEquals("Eleni is a favourite, and nobody talked for two months", listOf("Eleni Marinou", "Anna Kosta"), model.away().map { it.name })
        assertEquals(listOf("Anna Kosta", "Stavros"), model.touched().map { it.name }); now = now.plusDays(15); assertEquals(listOf("Eleni Marinou", "Anna Kosta", "Stavros"), model.away().map { it.name })
        model.touch(model.one("Anna Kosta"), 0); assertEquals(listOf("Stavros"), model.touched().map { it.name })
    }
    @Test fun knowsTheDaysOfPeople() {
        val model = model(); val days = model.days(14); assertEquals(listOf("Maria turns 30" to 0L, "Ιωάννης has a name day" to 8L), days.map { it.title to it.wait }); assertEquals("Maria turns 30 today" to "", model.headline()); model.save(model.one("Anna Kosta").copy(nameDay = "--01-02"), null); model.save(model.one("Stavros").copy(birthday = "--01-01"), null); assertEquals("And a birthday and a name day this week", model.headline()!!.second)
        assertEquals("Stavros has a birthday", model.days(14)[1].title); assertEquals(155L, model.wait("1990-06-03")); assertEquals("Turns 37 in 155 days", model.birthday("1990-06-03")); assertEquals("In 3 days", model.birthday("--01-02")); assertEquals("Turns 30 today", model.birthday("1996-12-30"))
        now = ZonedDateTime.parse("2027-02-20T09:00+02:00[Europe/Athens]"); assertEquals(8L, model.wait("2000-02-29"))
    }
    @Test fun tellsInTheMorningOnce() {
        book.talks = listOf(Talk("6900000000", ago(35), true, true, 60)); val model = model(); model.touch(model.one("Anna Kosta"), 30)
        assertEquals(listOf("Maria turns 30 today", "You talked with Anna 5 weeks ago"), model.morning().map { it.title }); assertTrue(model.morning().isEmpty()); now = now.plusDays(1); assertTrue(model.morning().isEmpty()); now = now.plusDays(30); assertEquals(1, model.morning().count { "Anna" in it.title })
        model.options { copy(morning = false) }; now = ZonedDateTime.parse("2027-12-30T09:41+02:00[Europe/Athens]"); assertTrue(model.morning().none { "Maria" in it.title })
    }

    // Tidy up

    @Test fun mendsNumbersForAbroad() {
        book.people = book.people + one("Taxi", "14944").copy(id = 90, key = "k90") + one("Rosa", "0049 30 1234567").copy(id = 91, key = "k91"); val model = model(); assertEquals(listOf("Anna Kosta", "Ιωάννης Βλάχος"), model.homely().map { it.name })
        model.mend(); assertEquals("+306900000000", model.one("Anna Kosta").numbers[0].text); assertEquals("+302610000000", model.one("Ιωάννης Βλάχος").numbers[0].text); assertEquals("14944", model.one("Taxi").numbers[0].text); assertTrue(model.homely().isEmpty()); assertEquals("2 numbers mended", model.undoable)
        model.undo(); assertEquals("6900000000", model.one("Anna Kosta").numbers[0].text)
    }
    @Test fun findsDoublesAndEmptyOnes() {
        book.people = book.people + one("anna kosta", "2100000000").copy(id = 90, key = "k90") + one("", "2100000001").copy(id = 91, key = "k91") + one("Ghost").copy(id = 92, key = "k92"); val model = model()
        assertEquals(listOf(listOf("Anna Kosta", "anna kosta")), model.doubles().map { all -> all.map { it.name }.sorted() }); assertEquals(1, model.nameless().size); assertEquals(listOf("Ghost"), model.empty().map { it.name }); assertEquals(4 + 1 + 1 + 1, model.things())
        model.extra(model.person("k90")!!) { copy(tie = "Neighbour") }; model.join(model.doubles()[0]); assertTrue(model.doubles().isEmpty()); assertEquals("Neighbour", model.extra(model.one("Anna Kosta")).tie)
    }
    @Test fun leavesTwoPeopleApart() { book.people = book.people + one("Anna Kosta", "2100000000").copy(id = 90, key = "k90"); val model = model(); model.apart(model.doubles()[0]); assertTrue(model.doubles().isEmpty()); assertTrue(model().doubles().isEmpty()) }

    // Files

    @Test fun bringsPeopleWithTheirPictures() {
        val model = model(); var count = -1; val text = "BEGIN:VCARD\nFN:Zoe\nNOTE:Old note\nTEL:6900000009\nPHOTO;ENCODING=b;TYPE=JPEG:AQID\nEND:VCARD\nBEGIN:VCARD\nFN:Anna Kosta\nTEL:+30 690 000 0000\nEND:VCARD\n"
        model.bring(Cards.read(text)) { count = it }; assertEquals(1, count); assertNull("nobody knows when it was written", model.extra(model.one("Zoe")).dates["Old note"]); assertArrayEquals(byteArrayOf(1, 2, 3), book.pictures[model.one("Zoe").key]); assertTrue("PHOTO" in model.cards()); assertEquals(6, Cards.read(model.cards()).size)
    }
    @Test fun locksEverythingInAFile() {
        val model = model(); model.save(Person(name = "Secret", numbers = listOf(Line("2100000009")), store = Told.STORE), Extra(tie = "Friend"), byteArrayOf(7)); model.group("Family") { copy(loud = true) }; model.me(Person(name = "Me", numbers = listOf(Line("6911111111")))); model.touch(model.one("Anna Kosta"), 30)
        val out = ByteArrayOutputStream(); runBlocking { model.backup(out, "word") }; assertFalse("Secret" in out.toString())
        val other = PaperBook(listOf(one("Anna Kosta", "6900000000"))); val fresh = ContactsModel(Shelf(Files.createTempDirectory("c").toFile()), other, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { now }, "30").also { it.load() }
        assertThrowsIO { runBlocking { fresh.restore(ByteArrayInputStream(out.toByteArray()), "wrong") } }; assertEquals(1, fresh.people.size)
        assertEquals(5, runBlocking { fresh.restore(ByteArrayInputStream(out.toByteArray()), "word") }); assertEquals(6, fresh.people.size); assertEquals(Told.STORE, fresh.one("Secret").store); assertArrayEquals(byteArrayOf(7), fresh.pictureFile(fresh.one("Secret").key)!!.readBytes()); assertEquals("Friend", fresh.extra(fresh.one("Secret")).tie); assertTrue(fresh.group("Family").loud); assertEquals("Me", fresh.state.me.name); assertEquals(30, fresh.extra(fresh.one("Anna Kosta")).days)
    }
    private fun assertThrowsIO(work: () -> Unit) { try { work(); throw AssertionError("nothing went wrong") } catch (_: IOException) { } }

    // My cards

    @Test fun saysOnlyWhatACardShows() {
        val model = model(); val me = Person(name = "Maria K.", numbers = listOf(Line("6900000005")), mails = listOf(Line("maria@example.org", "Home")), address = "Patras", birthday = "1990-01-01", job = "Library", note = "secret"); model.me(me)
        assertEquals(listOf("For friends", "For work"), model.cardsOfMine.map { it.name }); val friends = model.myCard("For friends"); assertEquals(me.copy(address = "", birthday = "", job = "", note = ""), friends); assertEquals("Library", model.myCard("For work").job)
        model.show("For friends", "Address", true); assertEquals("Patras", model.myCard("For friends").address); model.addCard("Neighbours"); model.show("Neighbours", "Email", false); assertEquals(emptyList<Line>(), model().myCard("Neighbours").mails); model.removeCard("Neighbours"); assertEquals(2, model.cardsOfMine.size)
    }

    @Test fun keepsDamagedFiles() { model().options { copy(last = true) }; File(folder, "contacts.json").writeText("{"); assertFalse(model().state.options.last); assertNotNull(folder.listFiles()!!.find { "damaged" in it.name }) }
}
