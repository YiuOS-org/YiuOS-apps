package org.yiuos.calculator

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import kotlin.math.abs

/** Works out sums that are written like on the keys, for example 84.5×3+12%. */
object Sum {
    /** Why there is no answer. */
    enum class Why(val words: String) {
        Unfinished("Finish the sum first"), Zero("Cannot divide by 0"), Never("This has no answer"), Large("The answer is too large"),
    }
    class Stop(val why: Why) : Exception(why.words)

    private val parts = Regex("""\d+\.?\d*|\.\d+|asinh|acosh|atanh|asin|acos|atan|sinh|cosh|tanh|sin|cos|tan|ln|log|abs|\S""")
    fun split(text: String) = parts.findAll(text).map { it.value }.toList()

    /** A number that is shown shorter than it is. It counts in full when the sum goes on. */
    data class Kept(val shown: String, val whole: Double)

    fun work(text: String, deg: Boolean, kept: Kept? = null): Double {
        val answer = Reader(split(text), deg, kept).all()
        if (answer.isNaN()) throw Stop(Why.Never)
        if (answer.isInfinite()) throw Stop(Why.Large)
        return answer
    }

    private class Reader(private val parts: List<String>, deg: Boolean, private val kept: Kept?) {
        private var at = 0
        private val turn = if (deg) Math.PI / 180 else 1.0
        private val now get() = parts.getOrNull(at)
        private fun number(part: String?) = part != null && (part[0].isDigit() || part.length > 1 && part[0] == '.')

        fun all(): Double { val answer = sum(); if (at < parts.size) throw Stop(Why.Unfinished); return answer }

        private fun sum(): Double {
            var a = times()
            while (now == "+" || now == "−") {
                val sign = if (parts[at++] == "+") 1 else -1
                val from = at
                val b = times()
                // 200 − 10% takes 10% of 200 off. In 200 + 5 × 10% the percent belongs to the 5.
                val part = parts[at - 1] == "%" && parts.subList(from, at).none { it == "×" || it == "÷" }
                a = add(a, sign * if (part) a * b else b)
            }
            return a
        }

        /** Without the last crumbs that a computer leaves in 0.1 + 0.2 − 0.3. */
        private fun add(a: Double, b: Double) = (a + b).let { if (abs(it) < 1e-15 * maxOf(abs(a), abs(b))) 0.0 else it }

        private fun times(): Double {
            var a = signed()
            while (true) {
                val next = now ?: return a
                when {
                    next == "×" -> { at++; a *= signed() }
                    next == "÷" -> { at++; val b = signed(); if (b == 0.0) throw Stop(Why.Zero); a /= b }
                    number(next) && number(parts[at - 1]) -> throw Stop(Why.Unfinished)
                    // 2(3+4) and 2π
                    number(next) || next[0].isLetter() || next in "(√∛" -> a *= power()
                    else -> return a
                }
            }
        }

        private fun signed(): Double = if (now == "−") { at++; -signed() } else power()

        private fun power(): Double {
            val a = after()
            if (now != "^") return a
            at++
            val b = signed()
            if (a == 0.0 && b < 0) throw Stop(Why.Zero)
            return Math.pow(a, b)
        }

        private fun after(): Double {
            var a = one()
            while (true) {
                when (now) { "%" -> a /= 100; "²" -> a *= a; "³" -> a = a * a * a; "!" -> a = factorial(a); else -> return a }
                at++
            }
        }

        private fun one(): Double {
            val part = now ?: throw Stop(Why.Unfinished)
            at++
            if (number(part)) return if (part == kept?.shown) kept.whole else part.toDouble()
            return when (part) {
                "(" -> { val inside = sum(); if (now == ")") at++; inside }
                "π" -> Math.PI
                "e" -> Math.E
                "√" -> Math.sqrt(after())
                "∛" -> Math.cbrt(after())
                "sin", "cos", "tan", "asin", "acos", "atan", "sinh", "cosh", "tanh", "asinh", "acosh", "atanh", "abs", "ln", "log" -> named(part, after())
                else -> throw Stop(Why.Unfinished)
            }
        }

        private fun clean(x: Double) = if (abs(x) < 1e-15) 0.0 else x

        private fun named(name: String, x: Double): Double = when (name) {
            "sin" -> clean(Math.sin(x * turn))
            "cos" -> clean(Math.cos(x * turn))
            "tan" -> if (clean(Math.cos(x * turn)) == 0.0) Double.NaN else clean(Math.tan(x * turn))
            "asin" -> Math.asin(x) / turn
            "acos" -> Math.acos(x) / turn
            "atan" -> Math.atan(x) / turn
            "sinh" -> Math.sinh(x)
            "cosh" -> Math.cosh(x)
            "tanh" -> Math.tanh(x)
            "asinh" -> kotlin.math.asinh(x)
            "acosh" -> kotlin.math.acosh(x)
            "atanh" -> if (abs(x) >= 1) Double.NaN else kotlin.math.atanh(x)
            "abs" -> abs(x)
            else -> if (x <= 0) Double.NaN else if (name == "ln") Math.log(x) else Math.log10(x)
        }

        private fun factorial(n: Double): Double {
            if (n < 0 || n % 1 != 0.0) throw Stop(Why.Never)
            if (n > 170) throw Stop(Why.Large)
            return (2..n.toInt()).fold(1.0) { all, one -> all * one }
        }
    }

    /** An answer in the way it is shown, with commas. Whole numbers are never rounded. */
    fun show(value: Double, digits: Int = 14): String {
        val exact = BigDecimal(value)
        val whole = value % 1 == 0.0 && abs(value) < 1e15
        val round = if (whole) exact else exact.round(MathContext(digits))
        if (round.signum() == 0) return "0"
        val size = round.abs()
        val sign = if (round.signum() < 0) "−" else ""
        if (size >= LARGE || size < SMALL) {
            val short = size.round(MathContext(10)).stripTrailingZeros()
            val power = short.precision() - short.scale() - 1
            return "$sign${short.movePointLeft(power).toPlainString()} × 10^${"$power".replace('-', '−')}"
        }
        return sign + commas(size.stripTrailingZeros().toPlainString())
    }
    private val LARGE = BigDecimal(BigInteger.TEN.pow(15))
    private val SMALL = BigDecimal("0.0000001")

    /** 1234.5 becomes 1,234.5 */
    fun commas(number: String): String {
        val whole = number.substringBefore('.')
        return whole.reversed().chunked(3).joinToString(",").reversed() + number.drop(whole.length)
    }
}

/** A sum in the way it is shown, and which place in it belongs to which place in the typed text. */
class Shown private constructor(val text: String, private val raw: IntArray, private val places: IntArray) {
    /** The place in the typed text for a place on the screen. */
    fun raw(place: Int) = raw[place.coerceIn(raw.indices)]
    /** The place on the screen for the cursor. */
    fun place(raw: Int) = places[raw.coerceIn(places.indices)]

    companion object {
        fun of(text: String): Shown {
            val out = StringBuilder()
            val raw = arrayListOf(0)
            val places = IntArray(text.length + 1)
            var at = 0
            var before: String? = null
            fun put(shown: String, end: Int) { out.append(shown); repeat(shown.length) { raw += end } }
            for (part in Sum.split(text)) {
                if (part[0].isDigit() || part.length > 1 && part[0] == '.') {
                    val whole = part.substringBefore('.').length
                    part.forEachIndexed { i, letter ->
                        if (i in 1 until whole && (whole - i) % 3 == 0) put(",", at)
                        at++
                        put("$letter", at)
                        places[at] = out.length
                    }
                } else {
                    val first = before == null || before in OPEN
                    val end = at + part.length
                    put(when {
                        part in "+−×÷" -> if (first) part else " $part "
                        part.length > 3 && part[0] == 'a' -> part.drop(1) + "⁻¹"
                        else -> part
                    }, end)
                    for (i in at + 1..end) places[i] = out.length
                    at = end
                }
                before = part
            }
            return Shown(out.toString(), raw.toIntArray(), places)
        }
        private val OPEN = setOf("+", "−", "×", "÷", "^", "(")
    }
}
