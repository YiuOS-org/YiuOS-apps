package org.yiuos.calendar

import android.icu.text.DateFormat
import android.icu.util.Calendar
import android.icu.util.TimeZone
import android.icu.util.ULocale
import java.time.LocalDate
import java.util.Date

/** The same day in another calendar. Android knows them all, so nothing is asked on the internet. */
object Second {
    val all = listOf("None", "Chinese", "Hijri", "Persian")
    private val kinds = mapOf("Chinese" to "chinese", "Hijri" to "islamic-umalqura", "Persian" to "persian")
    private fun calendar(kind: String, day: LocalDate): Calendar? = kinds[kind]?.let { name -> Calendar.getInstance(TimeZone.GMT_ZONE, ULocale("en@calendar=$name")).apply { timeInMillis = day.toEpochDay() * 86_400_000 + 43_200_000 } }

    /** The day of the month, and on its first day also the month. */
    fun short(kind: String, day: LocalDate): String? = calendar(kind, day)?.let { it.get(Calendar.DAY_OF_MONTH).let { n -> if (n == 1) "${it.get(Calendar.MONTH) + 1}/$n" else "$n" } }
    /** The day and the name of the month. */
    fun of(kind: String, day: LocalDate): String? = calendar(kind, day)?.let { calendar ->
        val n = calendar.get(Calendar.DAY_OF_MONTH)
        if (kind == "Chinese") "Month ${calendar.get(Calendar.MONTH) + 1}, day $n"
        else "$n " + DateFormat.getPatternInstance(calendar, "MMMM", ULocale("en")).apply { timeZone = TimeZone.GMT_ZONE }.format(Date(calendar.timeInMillis))
    }
}
