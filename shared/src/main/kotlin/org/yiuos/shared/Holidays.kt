package org.yiuos.shared

import java.time.DayOfWeek
import java.time.DayOfWeek.*
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.SortedMap

/** Public holidays, worked out on the phone. Only those that a whole country has. */
object Holidays {
    class Country(val code: String, val name: String)

    val countries = listOf(
        Country("GR", "Greece"), Country("CY", "Cyprus"), Country("AT", "Austria"), Country("FR", "France"), Country("DE", "Germany"), Country("IT", "Italy"),
        Country("NL", "Netherlands"), Country("ES", "Spain"), Country("GB", "United Kingdom"), Country("US", "United States"),
    )

    fun name(code: String) = countries.find { it.code == code }?.name

    fun on(code: String, day: LocalDate): String? = of(code, day.year)[day]

    private val known = HashMap<Pair<String, Int>, SortedMap<LocalDate, String>>()
    @Synchronized fun of(code: String, year: Int): SortedMap<LocalDate, String> = known.getOrPut(code to year) { Year(code, year).days.toSortedMap() }

    fun westernEaster(year: Int): LocalDate {
        val a = year % 19; val b = year / 100; val c = year % 100
        val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
        val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
        val n = h + l - 7 * ((a + 11 * h + 22 * l) / 451) + 114
        return LocalDate.of(year, n / 31, n % 31 + 1)
    }

    /** Right for 1900 to 2099. */
    fun orthodoxEaster(year: Int): LocalDate {
        val d = (19 * (year % 19) + 15) % 30
        val e = (2 * (year % 4) + 4 * (year % 7) - d + 34) % 7
        val n = d + e + 114
        return LocalDate.of(year, n / 31, n % 31 + 1).plusDays(13)
    }

    private class Year(code: String, val year: Int) {
        val days = HashMap<LocalDate, String>()

        private fun day(month: Int, day: Int, name: String) { days.putIfAbsent(LocalDate.of(year, month, day), name) }
        /** The [count]th [day] of a month. -1 is the last one. */
        private fun nth(month: Int, count: Int, day: DayOfWeek, name: String) { days[LocalDate.of(year, month, 1).with(TemporalAdjusters.dayOfWeekInMonth(count, day))] = name }
        private fun from(easter: LocalDate, vararg names: Pair<Int, String>) = names.forEach { (after, name) -> days[easter.plusDays(after.toLong())] = name }
        private fun christmas(second: String) { day(12, 25, "Christmas Day"); day(12, 26, second) }

        init {
            val west = westernEaster(year)
            when (code) {
                "GR", "CY" -> {
                    from(orthodoxEaster(year), -48 to "Clean Monday", -2 to "Good Friday", 0 to "Easter Sunday", 1 to "Easter Monday", 50 to "Whit Monday")
                    day(1, 1, "New Year's Day"); day(1, 6, "Epiphany"); day(3, 25, "Independence Day"); day(5, 1, "Labour Day"); day(8, 15, "Assumption of Mary"); day(10, 28, "Ochi Day")
                    if (code == "CY") { day(4, 1, "Cyprus National Day"); day(10, 1, "Cyprus Independence Day") }
                    christmas("Second Day of Christmas")
                }
                "DE" -> {
                    from(west, -2 to "Good Friday", 1 to "Easter Monday", 39 to "Ascension Day", 50 to "Whit Monday")
                    day(1, 1, "New Year's Day"); day(5, 1, "Labour Day"); day(10, 3, "German Unity Day"); christmas("Second Day of Christmas")
                }
                "AT" -> {
                    from(west, 1 to "Easter Monday", 39 to "Ascension Day", 50 to "Whit Monday", 60 to "Corpus Christi")
                    day(1, 1, "New Year's Day"); day(1, 6, "Epiphany"); day(5, 1, "National Holiday"); day(8, 15, "Assumption of Mary"); day(10, 26, "National Day")
                    day(11, 1, "All Saints' Day"); day(12, 8, "Immaculate Conception"); christmas("St Stephen's Day")
                }
                "FR" -> {
                    from(west, 1 to "Easter Monday", 39 to "Ascension Day", 50 to "Whit Monday")
                    day(1, 1, "New Year's Day"); day(5, 1, "Labour Day"); day(5, 8, "Victory Day"); day(7, 14, "Bastille Day"); day(8, 15, "Assumption of Mary")
                    day(11, 1, "All Saints' Day"); day(11, 11, "Armistice Day"); day(12, 25, "Christmas Day")
                }
                "IT" -> {
                    from(west, 0 to "Easter Sunday", 1 to "Easter Monday")
                    day(1, 1, "New Year's Day"); day(1, 6, "Epiphany"); day(4, 25, "Liberation Day"); day(5, 1, "Labour Day"); day(6, 2, "Republic Day"); day(8, 15, "Assumption of Mary")
                    if (year >= 2026) day(10, 4, "St Francis' Day")
                    day(11, 1, "All Saints' Day"); day(12, 8, "Immaculate Conception"); christmas("St Stephen's Day")
                }
                "NL" -> {
                    from(west, 0 to "Easter Sunday", 1 to "Easter Monday", 39 to "Ascension Day", 49 to "Whit Sunday", 50 to "Whit Monday")
                    day(1, 1, "New Year's Day"); day(4, if (LocalDate.of(year, 4, 27).dayOfWeek == SUNDAY) 26 else 27, "King's Day"); christmas("Second Day of Christmas")
                }
                "ES" -> {
                    from(west, -2 to "Good Friday")
                    day(1, 1, "New Year's Day"); day(1, 6, "Epiphany"); day(5, 1, "Labour Day"); day(8, 15, "Assumption of Mary"); day(10, 12, "National Day")
                    day(11, 1, "All Saints' Day"); day(12, 6, "Constitution Day"); day(12, 8, "Immaculate Conception"); day(12, 25, "Christmas Day")
                }
                "GB" -> {
                    from(west, -2 to "Good Friday", 1 to "Easter Monday")
                    nth(5, 1, MONDAY, "Early May Bank Holiday"); nth(5, -1, MONDAY, "Spring Bank Holiday"); nth(8, -1, MONDAY, "Summer Bank Holiday")
                    day(1, 1, "New Year's Day"); christmas("Boxing Day")
                    // A holiday at the weekend is made up for on the next working day.
                    for ((month, day) in listOf(1 to 1, 12 to 25, 12 to 26)) {
                        val real = LocalDate.of(year, month, day)
                        if (real.dayOfWeek != SATURDAY && real.dayOfWeek != SUNDAY) continue
                        var other = real.plusDays(if (month == 12) 2 else 1)
                        while (other.dayOfWeek == SATURDAY || other.dayOfWeek == SUNDAY || other in days) other = other.plusDays(1)
                        days[other] = days.getValue(real)
                    }
                }
                "US" -> {
                    nth(1, 3, MONDAY, "Martin Luther King Day"); nth(2, 3, MONDAY, "Presidents' Day"); nth(5, -1, MONDAY, "Memorial Day"); nth(9, 1, MONDAY, "Labor Day")
                    nth(10, 2, MONDAY, "Columbus Day"); nth(11, 4, THURSDAY, "Thanksgiving")
                    day(1, 1, "New Year's Day"); day(6, 19, "Juneteenth"); day(7, 4, "Independence Day"); day(11, 11, "Veterans Day"); day(12, 25, "Christmas Day")
                    for ((month, day) in listOf(1 to 1, 6 to 19, 7 to 4, 11 to 11, 12 to 25)) {
                        val real = LocalDate.of(year, month, day)
                        val other = when (real.dayOfWeek) { SATURDAY -> real.minusDays(1); SUNDAY -> real.plusDays(1); else -> continue }
                        if (other.year == year) days.putIfAbsent(other, days.getValue(real))
                    }
                }
            }
        }
    }
}
