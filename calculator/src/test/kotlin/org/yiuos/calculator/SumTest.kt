package org.yiuos.calculator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.math.BigDecimal
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class SumTest {
    private fun answer(sum: String, deg: Boolean = true) = try { Sum.show(Sum.work(sum, deg)) } catch (e: Sum.Stop) { e.why.name }

    @Test fun worksOutSums() {
        for ((sum, answer) in listOf(
            "84.50×3+12%" to "283.92", "200−10%" to "180", "50%" to "0.5", "200×10%" to "20", "100+5×10%" to "100.5", "√(144)+sin(30)" to "12.5", "5!" to "120", "2π" to "6.2831853071796",
            "2(3+4)" to "14", "8÷(2+2" to "2", "∛(27)" to "3", "∛(−8)" to "−2", "abs(−4)" to "4", "asin(0.5)" to "30", "atanh(0.5)" to "0.54930614433405", "cos(90)" to "0",
            "9999999×9999999" to "99,999,980,000,001", "−3²" to "−9", "2^3^2" to "512", "2^−1" to "0.5", "0.1+0.2−0.3" to "0", "1÷4" to "0.25", "10÷4×2" to "5", "log(1000)" to "3", "ln(e)" to "1",
            "sin(180)" to "0", "3³" to "27", "2×−3" to "−6", "(1+2)(3+4)" to "21", "3−3" to "0", "1−(2" to "−1",
        )) assertEquals(sum, answer, answer(sum))
        assertEquals("1", answer("sin(π÷2)", false))
    }

    @Test fun neverRoundsAWholeNumberQuietly() {
        assertEquals("123,456,789,012,346", answer("123456789012345+1"))
        assertEquals("999,999,999,999,998", answer("999999999999999−1"))
    }

    @Test fun showsVeryLargeAndSmallNumbers() {
        assertEquals("1 × 10^20", answer("10^20"))
        assertEquals("1 × 10^−20", answer("10^−20"))
        assertEquals("1.5 × 10^−8", answer("3÷2÷10^8"))
        assertEquals("0.0000001", answer("10^−7"))
        assertEquals("7.257415615 × 10^306", answer("170!"))
        assertEquals("1 × 10^15", answer("10^15"))
        assertEquals("a large answer can be used again", "2 × 10^20", answer("1×10^20×2"))
    }

    @Test fun saysWhyThereIsNoAnswer() {
        for (sum in listOf("1÷0", "5÷(3−3)", "0^−1", "1÷sin(180)")) assertEquals(sum, "Zero", answer(sum))
        for (sum in listOf("", "2+", "(", "sin(", "×2", "2..3", "1.23.4", ".", "()", "3)")) assertEquals(sum, "Unfinished", answer(sum))
        for (sum in listOf("√(−4)", "ln(0)", "log(−1)", "asin(2)", "2.5!", "(−1)!", "tan(90)", "(−8)^0.5")) assertEquals(sum, "Never", answer(sum))
        for (sum in listOf("171!", "10^400", "e^(999)")) assertEquals(sum, "Large", answer(sum))
    }

    @Test fun keepsWhatWasCutOff() {
        val third = Line().type("1÷3").equals(true)
        assertEquals("0.33333333333333", third.text)
        assertEquals("1", third.type("×3").equals(true).text)
    }

    private fun Line.type(keys: String) = keys.fold(this) { line, key -> line.add("$key") }

    @Test fun typesLikeTheDesign() {
        val line = Line().type("84.50×3+12%")
        assertEquals("84.50×3+12%", line.text)
        val done = line.equals(true)
        assertEquals(listOf("283.92", "84.50 × 3 + 12% ="), listOf(done.text, done.above))
        assertEquals("a digit starts a new sum", "7", done.add("7").text)
        assertEquals("a sign goes on", "283.92×", done.add("×").text)
        assertEquals("√(", done.add("√(").text)
        assertEquals(done, done.equals(true))
        val minus = Line().type("2−7").equals(true)
        assertEquals("the square of −5 is 25", "(−5)²", minus.add("²").text)
        assertEquals("(1×10^20)^", Line().type("10^20").equals(true).add("^").text)
    }

    @Test fun keepsSumsTidy() {
        assertEquals("one sign after another", "5×", Line().type("5+−×").text)
        assertEquals("but minus may follow times", "5×−2", Line().type("5×−2").text)
        assertEquals("5+", Line().type("5×−+").text)
        assertEquals("", Line().type("+").text)
        assertEquals("−", Line().type("−").text)
        assertEquals("(", Line().type("(×").text)
        assertEquals("1.5", Line().type("1.5.").text)
        assertEquals("0.5+0.", Line().type(".5+.").text)
        assertEquals("7", Line().type("007").text)
        assertEquals("a percent needs a number", "5+", Line().type("5+%").text)
        assertEquals("fifteen digits", "123456789012345", Line().type("1234567890123456").text)
        assertEquals("brackets", "(2+3)(", "(2+3".let { Line().add("()").type("2+3").add("()").add("()").text })
        assertEquals("5×10^(", Line().type("5").add("10^(").text)
        assertEquals("5×1÷", Line().type("5").add("1÷").text)
        assertTrue(Line().type("1+".repeat(400)).text.length <= 300)
    }

    @Test fun changesInTheMiddle() {
        val line = Line().type("12+34").moveTo(1)
        assertEquals(Line("192+34", 2), line.add("9"))
        assertEquals(Line("2+34", 0), line.back())
        val name = Line().add("asinh(").type("2")
        assertEquals("a name goes as one", "2", name.moveTo(6).back().text)
        assertEquals(Line("", 0), Line().type("5").back().back())
        assertEquals("the cursor never stands inside a name", 6, name.moveTo(3).at)
        assertEquals("1.5", Line("15", 1).add(".").text)
        assertEquals("only one point in a number", "1.5", Line("1.5", 0).add(".").text)
    }

    @Test fun changesTheSign() {
        assertEquals("−(5+3)", Line().type("5+3").flip().text)
        assertEquals("5+3", Line().type("5+3").flip().flip().text)
        assertEquals("−5", Line().type("5").flip().text)
        assertEquals("5", Line().type("5").flip().flip().text)
        assertEquals("−", Line().flip().text)
        assertEquals("these brackets are two pairs", "−(−(1)+(2))", Line("−(1)+(2)", 8).flip().text)
    }

    @Test fun saysWhatIsMissing() {
        assertEquals("Finish the sum first", Line().type("2+").equals(true).above)
        assertEquals("Cannot divide by 0", Line().type("2÷0").equals(true).above)
        assertEquals("2÷0", Line().type("2÷0").equals(true).text)
        assertEquals("", Line().equals(true).above)
    }

    @Test fun showsTheSumWithCommasAndSpaces() {
        val shown = Shown.of("1234567.5×−2+asinh(1)")
        assertEquals("1,234,567.5 × −2 + sinh⁻¹(1)", shown.text)
        assertEquals("a tap behind 1,2 is behind 2 digits", 2, shown.raw(3))
        assertEquals(shown.text.length, shown.place("1234567.5×−2+asinh(1)".length))
        for (i in 0..shown.text.length) assertTrue(shown.raw(i) in 0..21)
        assertEquals("inside a name goes to its end", 18, shown.raw(20))
    }

    @Test fun pastesNumbersAndSums() {
        for ((text, clean) in listOf(
            "1,284.60" to "1284.60", "1.284,60 €" to "1284.60", "€ 12,5" to "12.5", "1,284" to "1284", "1.284" to "1.284", "1.284.600" to "1284600", "Total: 45.90 for 3" to "45.90",
            "2 * 3 / 4 - 1" to "2×3÷4−1", "-7" to "−7", "(2+3)x4" to "(2+3)×4", "1 234 567" to "1234567", "283.92" to "283.92",
        )) assertEquals(text, clean, Paste.clean(text))
        for (text in listOf("", "hello", "...", "—")) assertEquals(text, null, Paste.clean(text))
        assertEquals("5×12", Line().type("5×").paste("12").text)
    }

    @Test fun convertsUnits() {
        fun turn(kind: String, a: String, b: String, n: String) = Units.show(Units.turn(kind, a, b, n))
        assertEquals("26.21876", turn("Length", "km", "mi", "42.195"))
        assertEquals("1", turn("Area", "στρ", "m²", "0.001"))
        assertEquals("212", turn("Temperature", "°C", "°F", "100"))
        assertEquals("−40", turn("Temperature", "°F", "°C", "−40"))
        assertEquals("0", turn("Temperature", "K", "K", "0"))
        assertEquals("37.77778", turn("Temperature", "°F", "°C", "100"))
        assertEquals("4.54609", turn("Volume", "UK gal", "l", "1"))
        assertEquals("2.204623", turn("Weight", "kg", "lb", "1"))
        assertEquals("1,000", turn("Data", "GB", "MB", "1"))
        assertEquals("3.6", turn("Speed", "m/s", "km/h", "1"))
        assertEquals("8,760", turn("Time", "yr", "h", "1"))
        assertEquals("large numbers keep their digits", "123,456.79", turn("Length", "m", "km", "123456789"))
        for (kind in Units.all) for (a in kind.units) for (b in kind.units) {
            val there = Units.turn(kind.name, a.short, b.short, "12.5")
            assertEquals("${a.short} ${b.short}", 12.5, Units.turn(kind.name, b.short, a.short, BigDecimal(there).toPlainString()), 1e-9)
        }
        assertTrue("every kind starts with two of its units", Units.all.all { kind -> kind.units.any { it.short == kind.from } && kind.units.any { it.short == kind.to } && kind.from != kind.to })
    }

    @Test fun typesPlainNumbers() {
        assertEquals("7", Plain.add("0", "7"))
        assertEquals("0.", Plain.add("0", "."))
        assertEquals("1.5", Plain.add("1.5", "."))
        assertEquals("−7", Plain.add("−0", "7"))
        assertEquals("0", Plain.back("7"))
        assertEquals("0", Plain.back("−7"))
        assertEquals("12345678901", Plain.add("12345678901", "2"))
        assertEquals("cents have two digits", "1.25", Plain.add("1.25", "9", decimals = 2))
    }

    @Test fun splitsBills() {
        fun split(bill: String, tip: Int, people: Int) = Bill.split(BigDecimal(bill), tip, people)
        assertEquals(listOf("€23.76", "€95.04"), split("86.40", 10, 4).let { listOf(Bill.money(it.first), Bill.money(it.second)) })
        assertEquals("rounded up, so that it is enough", "€3.34", Bill.money(split("10", 0, 3).first))
        assertEquals("€69.12, you save €17.28", Bill.discount(BigDecimal("86.40"), 20).let { "${Bill.money(it.first)}, you save ${Bill.money(it.second)}" })
        assertEquals("€124.00 €24.00", Bill.vat(BigDecimal("100"), 24, add = true).let { "${Bill.money(it.first)} ${Bill.money(it.second)}" })
        assertEquals("€100.00 €24.00", Bill.vat(BigDecimal("124"), 24, add = false).let { "${Bill.money(it.first)} ${Bill.money(it.second)}" })
        assertEquals("€1,234,567.80", Bill.money(BigDecimal("1234567.8")))
    }

    @Test fun historyIsKeptForThirtyDays() {
        val day = 86_400_000L
        val all = listOf(Entry(1, 100 * day, "1 + 1", "2", "2"), Entry(2, 71 * day, "2 + 2", "4", "4", "Paint"), Entry(3, 69 * day, "3 + 3", "6", "6"))
        assertEquals(listOf(1L, 2L), History.fresh(all, 100 * day).map { it.id })
        assertEquals(all, History.load(History.save(all)))
        for (bad in listOf("", "[", """[{"id":1}]""")) assertEquals(bad, null, History.load(bad))
        val today = LocalDate.of(2026, 12, 26)
        assertEquals(listOf("Today", "Yesterday", "Thursday 24 December"), listOf(0L, 1, 2).map { History.day(today.minusDays(it), today) })
    }
}
