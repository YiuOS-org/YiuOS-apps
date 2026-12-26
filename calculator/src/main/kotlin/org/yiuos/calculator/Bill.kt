package org.yiuos.calculator

import java.math.BigDecimal
import java.math.RoundingMode

/** Sums with money. They count in cents, so nothing gets lost. */
object Bill {
    private fun part(percent: Int) = BigDecimal(percent).movePointLeft(2)
    private fun cents(value: BigDecimal) = value.setScale(2, RoundingMode.HALF_UP)

    /** What each one pays, rounded up so that it is enough, and the bill with the tip. */
    fun split(bill: BigDecimal, tip: Int, people: Int): Pair<BigDecimal, BigDecimal> {
        val whole = bill * (BigDecimal.ONE + part(tip))
        return whole.divide(BigDecimal(people), 2, RoundingMode.CEILING) to cents(whole)
    }

    /** The new price, and how much it is less. */
    fun discount(price: BigDecimal, off: Int) = cents(price * (BigDecimal.ONE - part(off))).let { it to cents(price) - it }

    /** The price with or without VAT, and the VAT. */
    fun vat(price: BigDecimal, rate: Int, add: Boolean): Pair<BigDecimal, BigDecimal> {
        val rest = BigDecimal.ONE + part(rate)
        return if (add) cents(price * rest).let { it to it - cents(price) } else price.divide(rest, 2, RoundingMode.HALF_UP).let { it to cents(price) - it }
    }

    fun money(value: BigDecimal) = "€" + Sum.commas(cents(value).toPlainString())
}
