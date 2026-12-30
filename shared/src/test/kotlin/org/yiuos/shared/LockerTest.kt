package org.yiuos.shared

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class LockerTest {
    @get:Rule val rule = createComposeRule()
    private val folder = File(Files.createTempDirectory("lock").toFile(), "locked"); private val safe = object : Safe { override fun close(text: String) = text.reversed(); override fun open(text: String) = text.reversed() }; private var now = 1000L
    private fun locker() = Locker(folder, safe) { now }
    private fun bytes(size: Int) = ByteArray(size) { (it * 31 % 251).toByte() }

    @Test fun keepsFilesEncrypted() {
        val one = locker(); assertFalse(one.ready); one.pin("2468"); val data = bytes(200_000); val kept = one.add("Passport.pdf", 5, "/from/here") { data.inputStream() }; assertEquals(200_000L, kept.size); one.add("empty", 6) { ByteArray(0).inputStream() }
        val raw = File(folder, kept.id).readBytes(); assertFalse(raw.toList().windowed(16).contains(data.take(16))); assertFalse("the name is not there either", folder.listFiles()!!.any { "Passport" in it.readText(Charsets.ISO_8859_1) || "Passport" in it.name })
        val two = locker(); assertTrue(two.ready); assertEquals(0, two.all.size); assertFalse(two.open("1111")); assertTrue(two.open("2468")); assertEquals(listOf(kept, two.all[1]), two.all); assertArrayEquals(data, two.read(kept).use { it.readBytes() }); assertEquals(0, two.read(two.all[1]).use { it.readBytes() }.size)
        two.remove(kept); assertFalse(File(folder, kept.id).exists()); two.close(); try { two.read(kept); fail() } catch (_: IOException) { }
    }
    @Test fun changesANoteAndKeepsTheFile() { val one = locker(); one.pin("2468"); val data = bytes(500); val kept = one.add("a", 5, "old") { data.inputStream() }; one.change(kept, "b", "new"); val two = locker(); two.open("2468"); assertEquals(kept.copy(name = "b", note = "new"), two.all.single()); assertArrayEquals(data, two.read(two.all[0]).use { it.readBytes() }) }
    @Test fun noticesDamage() {
        val one = locker(); one.pin("2468"); val kept = one.add("a", 1) { bytes(150_000).inputStream() }; val file = File(folder, kept.id); val good = file.readBytes()
        for (bad in listOf(good.copyOf(good.size - 10), good.copyOf(65_536 + 16 + 5 + 16), good.copyOf().also { it[100_000] = (it[100_000] + 1).toByte() })) { file.writeBytes(bad); try { one.read(kept).use { it.readBytes() }; fail() } catch (_: IOException) { } }
    }
    @Test fun waitsAfterWrongPins() { locker().pin("2468"); val one = locker(); repeat(5) { assertFalse(one.open("0000")) }; assertEquals(30_000L, one.wait()); assertFalse("also not with the right one", one.open("2468")); assertEquals("also after a restart", 30_000L, locker().wait()); now += 30_000; assertTrue(one.open("2468")); assertEquals(0L, one.wait()) }
    @Test fun changesThePin() { val one = locker(); one.pin("2468"); val kept = one.add("a", 1) { bytes(10).inputStream() }; one.pin("1357"); val two = locker(); assertFalse(two.open("2468")); assertTrue(two.open("1357")); assertArrayEquals(bytes(10), two.read(kept).readBytes()); two.close(); try { two.pin("9999"); fail() } catch (_: IOException) { } }
    @Test fun asksForThePin() {
        val one = locker(); rule.setContent { YiuTheme { if (one.open) Label("inside") else PinPad(one, "folder") } }; fun type(pin: String) { for (key in pin) { rule.onNodeWithContentDescription("$key").performClick() }; rule.waitForIdle() }
        type("2468"); rule.onNodeWithText("Type it once more").assertExists(); type("2469"); rule.onNodeWithText("Those were not the same. Try again").assertExists(); type("2468"); type("2468"); rule.onNodeWithText("inside").assertExists(); one.close(); rule.waitForIdle(); type("1111"); rule.onNodeWithText("That is not the PIN").assertExists(); type("2468"); rule.onNodeWithText("inside").assertExists()
    }
}
