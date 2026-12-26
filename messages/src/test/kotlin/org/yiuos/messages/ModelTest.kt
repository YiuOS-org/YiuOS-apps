package org.yiuos.messages

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(application = android.app.Application::class)
class ModelTest {
    private var now = ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]")
    private fun at(time: String) = ZonedDateTime.parse("2026-12-$time:00+02:00").toInstant().toEpochMilli()
    private val paper = Paper(listOf(
        Message("s1", 1, "+306955550146", "Are we still on?", at("26T09:18"), read = true), Message("s2", 1, "+306955550146", "Of course!", at("26T09:20"), true, Way.Arrived), Message("s3", 1, "+306955550146", "See you at 20:30!", at("26T09:32"), read = false),
        Message("m4", 2, "6955550170", "Who brings the cake?", at("26T09:05")), Message("s5", 3, "MyBank", "Your code is 418 205", at("26T08:51"), read = false), Message("s6", 4, "2155550199", "You won! www.my-bank.com.prize-77.com", at("24T14:02"), read = false), Message("s7", 3, "MyBank", "Your code is 111 222", at("23T08:51")),
    ), listOf(Friend("Eleni", "6955550146"), Friend("Grandma", "6955550170"), Friend("Dad", "6955550112")), mutableMapOf(2L to listOf("6955550170", "6955550112")))
    private val folder: File = Files.createTempDirectory("messages").toFile()
    private fun make() = MessagesModel(Shelf(folder), paper, paper, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { now }, "30").also { it.load() }
    private val model = make().also { it.options { copy(codes = 0) } }
    private fun names(kind: String = "All") = model.list(kind).map { model.name(it) }
    private fun talk(name: String) = model.talks.first { model.name(it) == name }

    @Test fun sortsConversations() {
        assertEquals(listOf("Eleni", "Grandma, Dad", "MyBank", "21 5555 0199"), names()); assertEquals(listOf("Eleni", "Grandma, Dad"), names("Personal")); assertEquals(listOf("MyBank"), names("Codes")); assertEquals(listOf("Eleni", "MyBank", "21 5555 0199"), names("Unread"))
        model.pin(3); assertEquals("MyBank", names()[0]); model.pin(3); assertEquals("Eleni", names()[0])
        assertEquals("See you at 20:30!", model.preview(talk("Eleni"))); assertEquals("Grandma: Who brings the cake?", model.preview(talk("Grandma, Dad")))
        paper.all += Message("s9", 1, "+306955550146", "OK", at("26T09:40"), true); model.load(); assertEquals("You: OK", model.preview(talk("Eleni")))
        // Someone unknown you wrote to is a person too.
        paper.all += Message("s10", 4, "2155550199", "Who is this?", at("26T09:41"), true); model.load(); assertTrue("21 5555 0199" in names("Personal"))
    }
    @Test fun putsAwayUntilTheNextMessage() { model.away(3, true); assertEquals(false, "MyBank" in names()); assertEquals(listOf(3L), model.awayTalks().map { it.thread }); paper.all += Message("s9", 3, "MyBank", "Hi", at("26T09:40")); model.load(); assertEquals(true, "MyBank" in names()); assertEquals(0, model.awayTalks().size) }
    @Test fun hidesBehindThePin() { model.hide(1, true); assertEquals(false, "Eleni" in names()); assertEquals(0, model.find("20:30", "All").size); assertEquals(listOf(1L), model.hiddenTalks().map { it.thread }); model.hide(1, false); assertEquals(1, model.find("20:30", "All").size) }
    @Test fun keepsTheBinForThirtyDays() {
        model.delete(3); assertEquals(false, "MyBank" in names()); assertEquals("MyBank deleted", model.undoable); model.undo(); assertEquals(true, "MyBank" in names())
        model.delete(3); paper.all += Message("s9", 3, "MyBank", "New", at("26T09:40")); model.load(); model.open(3); assertEquals(listOf("New"), model.chat.map { it.message.text })
        model.open(1); model.delete(listOf(paper.all.first { it.key == "s3" })); assertEquals("You: Of course!", model.preview(talk("Eleni"))); assertEquals(2, model.chat.size); assertEquals(2, model.binned().size)
        model.back(model.binned().first { it.message.key == "s3" }); assertEquals("See you at 20:30!", model.preview(talk("Eleni")))
        assertEquals(8, paper.all.size); now = now.plusDays(31); make(); assertEquals(6, paper.all.size); assertTrue(paper.all.any { it.key == "s9" })
    }
    @Test fun emptiesTheBin() { model.delete(3); model.empty(); assertEquals(5, paper.all.size); assertEquals(0, model.binned().size) }
    @Test fun throwsOldCodesAway() {
        model.star(paper.all.first { it.key == "s5" }); model.options { copy(codes = 1) }; now = now.plusDays(3); model.load(); model.sweep(); assertEquals(listOf("s7"), model.binned().map { it.message.key })
        // Friends are left alone.
        paper.all += Message("s20", 1, "+306955550146", "The code of the door is 4711", at("26T09:00")); model.load(); model.sweep(); assertEquals(1, model.binned().size)
    }
    @Test fun readsAndMutes() { assertEquals(1, talk("Eleni").unread); model.read(1); assertEquals(0, talk("Eleni").unread); model.unread(1); assertEquals(1, talk("Eleni").unread); model.mute(1, now.plusHours(1).toInstant().toEpochMilli()); assertEquals(true, model.muted(1)); now = now.plusHours(2); assertEquals(false, model.muted(1)); model.mute(1, Long.MAX_VALUE); now = now.plusYears(3); assertEquals(true, model.muted(1)) }
    @Test fun findsWords() { assertEquals(listOf("Eleni"), model.find("20:30", "All").map { model.name(it.thread, it.number) }); assertEquals(listOf("s6"), model.find("prize", "Links").map { it.key }); assertEquals(emptyList<String>(), model.find("see", "Photos").map { it.key }); assertEquals(listOf("m4"), model.find("grandma", "All").map { it.key }); assertEquals(0, model.find("", "All").size) }
    @Test fun sendsAndRemembersDrafts() {
        model.open(1); model.draft(1, "Half a wor"); assertEquals("Half a wor", make().state.drafts[1]); model.send(listOf("+306955550146"), "Καλημέρα!", sim = 2); assertEquals("[+306955550146]|Καλημέρα!||2|false", paper.sent.last()); assertNull(model.state.drafts[1]); assertEquals("Καλημέρα!", model.chat.last().message.text)
        model.options { copy(latin = true) }; model.send(listOf("+306955550146"), "Καλημέρα!"); assertEquals("[+306955550146]|Kalimera!||0|false", paper.sent.last())
        model.look(2) { copy(alone = true) }; model.send(listOf("6955550170", "6955550112"), "Hi"); assertEquals("[6955550170, 6955550112]|Hi||0|true", paper.sent.last())
        model.heart(paper.all.first { it.key == "s3" }, "❤️"); assertEquals("[+306955550146]|Reacted ❤️ to “See you at 20:30!”||0|false", paper.sent.last()); assertEquals(listOf("❤️"), model.chat.first { it.message.key == "s3" }.hearts)
    }
    @Test fun sendsLater() {
        val soon = now.plusMinutes(10); model.later(listOf("6955550112"), "Good luck!", soon, "Every week", 1); assertEquals(0, model.due().size); now = now.plusMinutes(10); assertEquals(listOf("Good luck!"), model.due().map { it.first.text }); assertEquals(true, model.due().isEmpty()); assertEquals(soon.plusWeeks(1).toInstant().toEpochMilli(), model.state.later[0].at)
        // The phone was off for a day: a wish for yesterday is not sent any more.
        model.later(listOf("6955550112"), "Happy birthday today!", now.plusMinutes(1), "Once", 0); now = now.plusDays(1); assertEquals(listOf(false), model.due().map { it.second }); assertEquals(1, model.state.later.size)
    }
    @Test fun remindsOnce() { model.remind(paper.all[0], now.plusHours(1).toInstant().toEpochMilli()); assertEquals(0, model.remindNow().size); now = now.plusHours(1); assertEquals(listOf("Are we still on?"), model.remindNow().map { it.text }); assertEquals(0, model.remindNow().size) }
    @Test fun survivesDamage() {
        model.pin(1); model.star(paper.all[0]); model.options { copy(lock = "Name", quick = listOf("Yes")) }; model.look(1) { copy(color = 2) }; model.remind(paper.all[0], 5e12.toLong())
        assertEquals(model.state, make().state); File(folder, "messages.json").writeText("{broken"); assertEquals(State(), make().state); assertTrue(folder.list()!!.any { "damaged" in it })
    }
    @Test fun blocksForTheWholePhone() { model.block(4); assertEquals(setOf("2155550199"), paper.stopped); assertEquals(false, "21 5555 0199" in names()); model.free("2155550199"); assertEquals(0, model.blocked.size) }
    @Test fun warns() { model.open(4); assertEquals("prize-77.com", model.trap(paper.all.first { it.key == "s6" })!!.opens); model.options { copy(warn = false) }; assertNull(model.trap(paper.all.first { it.key == "s6" })); model.options { copy(warn = true) }; model.trust(4); assertNull(model.trap(paper.all.first { it.key == "s6" })) }
}
