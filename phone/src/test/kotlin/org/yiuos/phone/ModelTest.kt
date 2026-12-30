package org.yiuos.phone

import org.yiuos.shared.Line
import org.yiuos.shared.Person
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.nio.file.Files
import java.time.ZonedDateTime

/** A phone book in memory. */
class PaperBook(start: List<Person> = emptyList(), var calls: List<Call> = emptyList()) : Book {
    var people = start.mapIndexed { at, person -> person.copy(id = at + 1L, key = "k${at + 1}") }; var works = true; val pictures = HashMap<String, ByteArray>()
    override fun people() = people
    override fun calls() = calls
    var told = Given(); override fun given() = told
    override fun save(person: Person, old: Person?, picture: ByteArray?): Boolean { if (!works) return false; val id = old?.id ?: ((people.maxOfOrNull { it.id } ?: 0) + 1); val new = person.copy(id = id, key = "k$id"); if (picture != null) pictures[new.key] = picture; people = people.filterNot { it.id == id } + new; return true }
    override fun remove(people: List<Person>): Boolean { this.people = this.people.filterNot { one -> people.any { it.id == one.id } }; return works }
    override fun join(people: List<Person>): Boolean { val first = people[0]; this.people = this.people.filterNot { one -> people.any { it.id == one.id } } + first.copy(numbers = people.flatMap { it.numbers }.distinct()); return works }
    override fun forget(calls: List<Call>): Boolean { this.calls = this.calls.filterNot { one -> calls.any { it.id == one.id } }; return works }
}

@RunWith(RobolectricTestRunner::class)
class ModelTest {
    @Test fun listensToContacts() { val model = model(); val dad = model.people.first { it.name == "Dad" }; book.told = Given(setOf(dad.key), listOf(dad.key, "gone")); model.load(); assertTrue(model.loud("6955550112")); assertFalse(model.loud("6955550127")); assertEquals(listOf("Dad"), model.front.map { it.name }) }
    @Test fun leavesPrivatePeopleApart() { val model = model(); book.people = book.people + one("Dad", "2100000000").copy(id = -7, key = "own1", store = "YiuOS"); model.load(); assertTrue(model.doubles().isEmpty()); assertEquals("Dad", model.name("2100000000")) }
    private var now = ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]")
    private val time get() = now.toInstant().toEpochMilli()
    private val folder = Files.createTempDirectory("phone").toFile()
    private fun one(name: String, number: String) = Person(name = name, numbers = listOf(Line(number)))
    private val book = PaperBook(listOf(one("Yannis", "69 5555 0127"), one("Ελένη", "69 5555 0146"), one("Dad", "69 5555 0112"), one("Maria Papa", "+30 69 5555 0133")))
    private fun model() = PhoneModel(Shelf(folder), book, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { now }, "30").also { it.load() }

    @Test fun knowsWhoCalls() {
        val model = model(); assertEquals(listOf("Dad", "Maria Papa", "Yannis", "Ελένη"), model.people.map { it.name })
        assertEquals("Maria Papa", model.name("6955550133")); assertEquals("Hidden number", model.name("")); assertEquals("21 5555 0199", model.name("2155550199")); assertNull(model.who(""))
        assertEquals(listOf("Ελένη"), model.typed("35").map { it.person.name }.take(1)); assertEquals(listOf("Maria Papa"), model.typed("0133").map { it.person.name }); assertTrue(model.typed("").isEmpty())
        assertEquals(listOf("Ελένη"), model.find("ελενη").map { it.name }); assertEquals(listOf("Maria Papa"), model.find("papa mar").map { it.name }); assertEquals(listOf("Dad"), model.find("5555 0112").map { it.name })
    }

    @Test fun putsTheLastCalledFirst() { book.people = book.people + one("Max", "2101234567").copy(id = 9, key = "k9"); book.calls = listOf(Call(1, "2101234567", Way.Out, time)); assertEquals(listOf("Max", "Maria Papa"), model().typed("62").map { it.person.name }) }

    @Test fun keepsEverything() {
        val model = model(); val dad = model.people[0]
        model.options { copy(sim = 2, hands = 5, speed = mapOf(2 to "6955550112"), quick = listOf("Hi")) }; model.extra(dad) { copy(sim = 1, loud = true) }; model.me(Person(name = "Me", numbers = listOf(Line("6900000000")))); model.card(Card("0+", "Nuts", shown = true)); model.note("6955550112", " Buy milk "); model.remind("6955550112", time + 1000); model.block("801*"); model.sellers("2155550199, shop\n# words\n+44 20 5555 0101\n12")
        val again = model(); assertEquals(model.state, again.state); assertEquals(setOf("+302155550199", "+442055550101"), again.sellers); assertEquals("Buy milk", again.notes("+306955550112").single().third)
        assertEquals(1, again.sim("6955550112")); assertEquals(2, again.sim("6955550146")); again.extra(dad) { Extra() }; assertTrue(again.state.extras.isEmpty())
    }

    @Test fun blocks() {
        val model = model(); model.block("6955550146"); model.block("+30 69 5555 0146"); model.block(" * "); model.block("+"); assertEquals(1, model.state.rules.list.size); assertEquals(Verdict.Stop, model.decide("6955550146"))
        model.free("+306955550146"); assertEquals(Verdict.Ring, model.decide("6955550146")); model.block("69*"); assertEquals(Verdict.Stop, model.decide("6955550112"))
    }

    @Test fun deletesAndBringsBack() {
        val model = model(); model.remove(model.people[0]); assertEquals(3, model.people.size); assertEquals("Dad deleted", model.undoable); model.undo(); assertEquals("Dad", model.people[0].name); assertTrue(model.state.bin.isEmpty())
        model.remove(model.people[0]); now = now.plusDays(31); assertTrue(model().state.bin.isEmpty())
    }

    @Test fun savesTidyPeople() {
        val model = model(); var worked = false; model.save(Person(name = " Nikos ", numbers = listOf(Line(" 69 "), Line(" ")), mails = listOf(Line("")))) { worked = it }; assertTrue(worked); assertEquals(Person(5, "k5", "Nikos", listOf(Line("69"))), model.people.first { it.name == "Nikos" })
        book.works = false; model.save(Person(name = "X")) { worked = it }; assertFalse(worked)
    }

    @Test fun bringsOnlyNewPeople() { var many = -1; val model = model(); model.bring(listOf(one("Dad", "+306955550112"), one("Zoe", "1234567"), one("Zoe", "1234567"))) { many = it }; assertEquals(1, many); assertEquals(5, model.people.size) }

    @Test fun joinsDoubles() {
        book.people = book.people + one("dad", "2101234567").copy(id = 9, key = "k9"); val model = model(); val all = model.doubles().single(); model.apart(all); assertTrue(model.doubles().isEmpty()); model.join(all); assertEquals(4, model.people.size)
    }

    @Test fun forgetsOldCalls() { book.calls = listOf(Call(1, "1", Way.In, time), Call(2, "1", Way.In, now.minusDays(40).toInstant().toEpochMilli())); val model = model(); assertEquals(2, model.calls.size); model.options { copy(keep = 1) }; model.load(); assertEquals(1, model.calls.size); assertEquals(1, book.calls.size) }

    @Test fun remindsOnce() { val model = model(); model.remind("6955550112", time + 600_000); assertTrue(model.due().isEmpty()); now = now.plusMinutes(10); assertEquals(1, model.due().size); assertTrue(model.due().isEmpty()) }

    @Test fun putsADamagedFileAside() { java.io.File(folder, "phone.json").writeText("{oops"); assertEquals(State(), model().state); assertTrue(folder.list()!!.any { "damaged" in it }) }
}
