package org.yiuos.calculator

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.yiuos.shared.YiuTheme
import java.io.File
import java.nio.file.Files
import java.time.ZonedDateTime

/** Uses the Calculator like a person would. The pictures in build/screens are for looking at. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class ScreensTest : Outside {
    @get:Rule val rule = createComposeRule()
    private val context: Context = RuntimeEnvironment.getApplication()
    private val folder = Files.createTempDirectory("calculator").toFile()
    private var now = ZonedDateTime.parse("2026-12-26T09:41+02:00[Europe/Athens]")
    private fun model() = CalculatorModel(File(folder, "calculator.json"), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined) { now }
    private val model = model()
    private val done = ArrayList<String>()
    private var clip: String? = null

    override fun copied() = clip != null
    override fun paste() = clip
    override fun copy(text: String) { done += "copy $text" }
    override fun toNotes(text: String) { done += "notes $text" }
    override fun say(text: String) { done += text }

    private fun start(dark: Boolean = false) { rule.setContent { YiuTheme(dark) { CalculatorScreens(model, this) } }; rule.waitForIdle() }
    private fun shoot(name: String) {
        rule.waitForIdle()
        File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private val names = mapOf('+' to "Plus", '−' to "Minus", '×' to "Times", '÷' to "Divide", '%' to "Percent", '=' to "Equals", '⌫' to "Delete the last one", 'C' to "Clear", '.' to "Point")
    private fun key(name: String) = rule.onNode(hasContentDescription(name) and hasClickAction())
    private fun press(keys: String) = keys.forEach { key(names[it] ?: "$it").performClick() }

    @Test fun worksOutASum() {
        clip = "12"
        start()
        press("84.50×3+12%")
        rule.onNodeWithText("= 283.92").assertIsDisplayed()
        shoot("main")
        press("=")
        rule.onNodeWithText("84.50 × 3 + 12% =").assertIsDisplayed()
        shoot("answer")
        assertEquals(listOf("84.50 × 3 + 12%" to "283.92"), model.history.map { it.sum to it.value })
        press("C5÷0=")
        rule.onAllNodesWithText("Cannot divide by 0").onFirst().assertIsDisplayed()
        assertEquals(1, model.history.size)
    }

    @Test @Config(qualifiers = "w360dp-h568dp-xhdpi") fun fitsTheXa1() {
        start(dark = true)
        press("1250÷4−60")
        shoot("xa1")
        for (one in listOf("Equals", "Clear", "0")) key(one).assertIsDisplayed()
        key("More keys").performClick()
        key("Brackets").performClick()
        shoot("xa1-science")
        for (one in listOf("sin", "Factorial", "Equals", "0")) if (one != "Factorial") key(one).assertIsDisplayed()
        key("Second page of keys").performClick()
        for (one in listOf("sin⁻¹", "tanh⁻¹", "Factorial")) key(one).assertIsDisplayed()
        shoot("xa1-second")
        rule.onNodeWithText("Convert").performClick(); shoot("xa1-convert")
        key("0").assertIsDisplayed()
        rule.onNodeWithText("Bill").performClick(); shoot("xa1-bill")
        key("0").assertIsDisplayed()
        rule.onNodeWithText("each").assertIsDisplayed()
    }

    @Test fun moreKeysStayOpen() {
        start()
        key("More keys").performClick()
        key("Square root").performClick(); press("144"); key("Brackets").performClick(); press("+"); key("sin").performClick(); press("30")
        rule.onNodeWithText("= 12.5").assertIsDisplayed()
        shoot("science")
        key("Angles in degrees. Change to radians").performClick()
        rule.onNodeWithText("= 11.011968375907").assertIsDisplayed()
        key("Fewer keys").performClick()
        key("sin").assertDoesNotExist()
    }

    @Test fun theCursorMoves() {
        start()
        press("1234")
        val sum = rule.onNodeWithContentDescription("1,234")
        sum.performTouchInput { click(androidx.compose.ui.geometry.Offset(2f, height / 2f)) }
        press("9")
        assertEquals("91234", model.line.text)
        rule.onNodeWithContentDescription("91,234").performTouchInput { longClick() }
        assertEquals(listOf("copy 91234"), done)
    }

    @Test fun holdingDeleteClears() {
        start()
        press("1234")
        key("Delete the last one").performTouchInput { longClick() }
        assertEquals("", model.line.text)
    }

    @Test fun pastesOnlyWhenAsked() {
        start()
        rule.onNodeWithText("Paste what you copied").assertDoesNotExist()
        clip = "€ 1.284,60"
        rule.runOnIdle { model.looked() }
        rule.onNodeWithText("Paste what you copied").performClick()
        assertEquals("1284.60", model.line.text)
        rule.onNodeWithText("Paste what you copied").assertDoesNotExist()
        clip = "hello"
        rule.runOnIdle { model.change(Line()); model.looked() }
        rule.onNodeWithText("Paste what you copied").performClick()
        assertEquals("There is no number in what you copied.", done.last())
    }

    @Test @Config(qualifiers = "w780dp-h336dp-land-xhdpi") fun turnsSideways() {
        start()
        press("12+")
        key("sin").performClick(); press("90")
        rule.onNodeWithText("= 13").assertIsDisplayed()
        shoot("wide")
        for (one in listOf("Equals", "Close bracket", "Clear", "Second page of keys")) key(one).assertIsDisplayed()
        rule.onNodeWithText("Convert").performClick(); shoot("wide-convert")
        rule.onNodeWithText("Bill").performClick(); shoot("wide-bill")
        key("0").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w800dp-h1200dp-xhdpi") fun fitsATablet() { start(); press("12+4"); shoot("tablet") }
    @Test @Config(fontScale = 1.8f) fun largeText() {
        start(); press("12345678×9"); key("More keys").performClick(); shoot("large")
        key("0").assertIsDisplayed()
        rule.onNodeWithText("Convert").performClick(); shoot("large-convert"); key("0").assertIsDisplayed()
        rule.onNodeWithText("Bill").performClick(); shoot("large-bill"); key("0").assertIsDisplayed()
    }

    @Test fun convertsUnits() {
        start()
        rule.onNodeWithText("Convert").performClick()
        press("42.195")
        rule.onNodeWithText("26.21876").assertIsDisplayed()
        shoot("convert")
        key("Swap the two units").performClick()
        rule.onNodeWithText("67.90627").assertIsDisplayed()
        rule.onNodeWithText("Temperature").performScrollTo().performClick()
        key("Change the sign").performClick()
        rule.onNodeWithText("−43.951").assertIsDisplayed()
        shoot("convert-heat")
        rule.onNodeWithText("Bill").performClick()
        assertEquals("what was converted is in the history", "−42.195 °C" to "−43.951 °F", model.history[0].run { sum to value })
        rule.onNodeWithText("Convert").performClick()
        rule.onNodeWithText("−42.195").assertIsDisplayed()
    }

    @Test fun splitsABill() {
        start()
        rule.onNodeWithText("Bill").performClick()
        press("86.40")
        repeat(3) { key("One person more").performClick() }
        rule.onNodeWithText("€19.01").assertDoesNotExist()
        rule.onNodeWithText("5 people").assertIsDisplayed()
        key("One person less").performClick()
        rule.onNode(hasContentDescription("Tip")).performSemanticsAction(SemanticsActions.SetProgress) { it(10f) }
        rule.onNodeWithText("€23.76").assertIsDisplayed()
        shoot("bill")
        rule.onNodeWithText("Discount").performClick()
        rule.onNodeWithText("€69.12").assertIsDisplayed()
        shoot("discount")
        rule.onNodeWithText("VAT").performClick()
        rule.onNodeWithText("Take VAT off").performClick()
        rule.onNodeWithText("€69.68").assertIsDisplayed()
        shoot("vat")
        key("History").performClick()
        assertEquals("€86.40 without 24% VAT", model.history[0].sum)
    }

    @Test fun theTipFollowsTheFinger() {
        start()
        rule.onNodeWithText("Bill").performClick()
        val tip = rule.onNode(hasContentDescription("Tip"))
        tip.performTouchInput { swipe(Offset(24f, centerY), Offset(width - 24f, centerY), 500) }
        assertEquals(30, model.money.tip)
        tip.performTouchInput { click(center) }
        assertEquals(15, model.money.tip)
    }

    @Test fun historyIsUseful() {
        model.record("42.195 km", "26.21876 mi", "26.21876")
        now = now.plusDays(1)
        model.record("1,250 ÷ 4 − 60", "252.5", "252.5")
        model.record("84.50 × 3 + 12%", "283.92", "283.92")
        start()
        key("History").performClick()
        shoot("history")
        rule.onNodeWithText("Yesterday").assertIsDisplayed()
        rule.onNodeWithText("283.92").performClick()
        shoot("hold")
        rule.onNodeWithText("Change the name").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("Paint")
        shoot("name")
        rule.onNodeWithText("Save").performClick(); rule.waitForIdle()
        assertEquals("Paint", model.history[0].name)
        rule.onNodeWithText("283.92").performClick()
        rule.onNodeWithText("Save to Notes").performClick(); rule.waitForIdle()
        assertEquals("notes Paint\n84.50 × 3 + 12% = 283.92", done.last())
        rule.onNodeWithText("283.92").performClick()
        rule.onNodeWithText("Copy").performClick(); rule.waitForIdle()
        assertEquals("copy 283.92", done.last())
        rule.onNodeWithText("252.5").performClick()
        rule.onNodeWithText("Delete").performClick(); rule.waitForIdle()
        assertEquals(2, model.history.size)
        rule.onNodeWithText("26.21876 mi").performClick()
        rule.onNodeWithText("Use in a new sum").performClick(); rule.waitForIdle()
        press("×2")
        rule.onNodeWithText("= 52.43752").assertIsDisplayed()
        key("History").performClick()
        rule.onNodeWithText("Clear").performClick()
        rule.onNodeWithText("Clear history").performClick(); rule.waitForIdle()
        assertTrue(model.history.isEmpty())
        shoot("history-empty")
    }

    @Test fun keepsEverythingButOnlyWhenWanted() {
        model.change(Line().add("7")); model.record("1 + 1", "2", "2"); model.set { it.copy(buzz = true) }; model.save()
        model().let { again -> assertEquals(listOf("7", 1, true), listOf(again.line.text, again.history.size, again.choices.buzz)) }
        now = now.plusDays(31)
        assertEquals("old ones go", 0, model().history.size)
        now = now.minusDays(31)
        model.set { it.copy(keep = false) }
        model.record("1 + 1", "2", "2"); model.save()
        model().let { again -> assertEquals(listOf("", 0, false), listOf(again.line.text, again.history.size, again.choices.keep)) }
        assertTrue("nothing stays in the file", "1 + 1" !in File(folder, "calculator.json").readText())
        File(folder, "calculator.json").writeText("{\"line\":3")
        assertEquals("a damaged file starts anew", "", model().line.text)
    }

    @Test fun asksForNothing() = assertEquals(null, context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions?.filter { "DYNAMIC_RECEIVER" !in it }?.ifEmpty { null })
}
