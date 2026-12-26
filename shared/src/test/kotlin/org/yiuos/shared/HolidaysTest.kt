package org.yiuos.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HolidaysTest {
    private fun day(text: String) = LocalDate.parse(text)

    @Test fun knowsBothEasters() {
        assertEquals(listOf("2024-05-05", "2025-04-20", "2026-04-12", "2027-05-02").map(::day), (2024..2027).map(Holidays::orthodoxEaster))
        assertEquals(listOf("2024-03-31", "2025-04-20", "2026-04-05", "2027-03-28").map(::day), (2024..2027).map(Holidays::westernEaster))
    }

    @Test fun knowsGreekHolidays() {
        val year = Holidays.of("GR", 2027)
        assertEquals(
            listOf("2027-01-01", "2027-01-06", "2027-03-15", "2027-03-25", "2027-04-30", "2027-05-01", "2027-05-02", "2027-05-03", "2027-06-21", "2027-08-15", "2027-10-28", "2027-12-25", "2027-12-26").map(::day),
            year.keys.toList(),
        )
        assertEquals("Clean Monday", year[day("2027-03-15")])
        assertEquals("Christmas Day", Holidays.on("GR", day("2026-12-25")))
        assertNull(Holidays.on("GR", day("2026-12-28"))); assertNull(Holidays.on("", day("2026-12-25")))
    }

    @Test fun knowsOtherCountries() {
        assertEquals("Thanksgiving", Holidays.on("US", day("2026-11-26")))
        // A holiday on a Saturday moves in the United Kingdom.
        assertEquals("Boxing Day", Holidays.on("GB", day("2026-12-28"))); assertEquals("Christmas Day", Holidays.on("GB", day("2027-12-27")))
        assertEquals("Ascension Day", Holidays.on("DE", day("2026-05-14")))
        assertTrue(Holidays.countries.all { Holidays.of(it.code, 2027).size >= 8 })
    }
}
