package org.yiuos.calculator

/** The sum that is being typed. [at] is the place of the cursor. After "=", [text] is the answer and [done] is on. */
data class Line(val text: String = "", val at: Int = text.length, val done: Boolean = false, val above: String = "", val kept: Sum.Kept? = null) {
    private val head get() = text.take(at)
    private val tail get() = text.drop(at)
    private fun new(head: String, tail: String) = if (head.length + tail.length > MOST) this else Line(head + tail, head.length, kept = kept)

    /** Types one key: a digit, a sign, a name with its bracket, or "()" for the bracket that fits. */
    fun add(key: String): Line {
        val sign = key in SIGNS
        val after = key in AFTER
        var head = head
        var tail = tail
        if (done) {
            if (!sign && !after) return Line().add(key)
            // The square of the answer −5 is 25, so the answer goes into brackets.
            if ((after || key == "^") && (text.startsWith("−") || '×' in text)) { head = "($text)"; tail = "" }
        }
        var put = key
        when {
            sign -> {
                val before = head.trimEnd { "$it" in SIGNS }
                if (key != "−") { if (before.isEmpty() || before.endsWith("(")) return this; head = before }
                else if (head.endsWith("+") || head.endsWith("−") || head.length - before.length > 1) head = before
            }
            after -> if (!ended(head)) return this
            key == "()" -> put = if (head.count { it == '(' } > head.count { it == ')' } && ended(head)) ")" else "("
            key == "." -> {
                if ('.' in number(head) || '.' in tail.takeWhile { it.isDigit() || it == '.' }) return this
                if (number(head).isEmpty()) put = "0."
            }
            key[0].isDigit() && key.length == 1 -> {
                val whole = number(head) + tail.takeWhile { it.isDigit() || it == '.' }
                if (whole.count { it.isDigit() } >= 15) return this
                if (number(head) == "0") head = head.dropLast(1)
            }
            // 1÷ and 10^( begin with a digit, which must not stick to a number before them.
            key[0].isDigit() && number(head).isNotEmpty() -> put = "×$key"
        }
        return new(head + put, tail)
    }

    private fun number(text: String) = text.takeLastWhile { it.isDigit() || it == '.' }
    private fun ended(text: String) = text.isNotEmpty() && (text.last().isDigit() || text.last() in ".)πe%²³!")

    /** Deletes what is before the cursor. A name goes as one. */
    fun back(): Line = if (at == 0) copy(done = false, above = "") else new(NAME.find(head)?.let { head.dropLast(it.value.length) } ?: head.dropLast(1), tail)

    /** Puts the cursor somewhere, but never inside a name. */
    fun moveTo(place: Int): Line {
        var end = 0
        val parts = Sum.split(text)
        parts.forEachIndexed { i, part ->
            // The bracket belongs to the name before it.
            if (part == "(" && i > 0 && parts[i - 1].let { it.length > 1 && it[0].isLetter() }) return@forEachIndexed
            val start = end
            end += part.length + if (part.length > 1 && part[0].isLetter() && parts.getOrNull(i + 1) == "(") 1 else 0
            if (place <= start) return at(start)
            if (place <= end) return at(if (part[0].isDigit() || part[0] == '.') place else end)
        }
        return at(end)
    }
    private fun at(place: Int) = Line(text, place, kept = kept)

    fun flip(): Line = if (text.isEmpty()) Line("−") else Line(whole(text) ?: if (text.all { it.isDigit() || it == '.' }) "−$text" else "−($text)", kept = kept)

    /** What the minus belongs to, if it belongs to everything. */
    private fun whole(text: String): String? {
        if (!text.startsWith("−")) return null
        val rest = text.drop(1)
        if (rest.isNotEmpty() && rest.all { it.isDigit() || it == '.' }) return rest
        if (!rest.startsWith("(") || !rest.endsWith(")")) return null
        var open = 0
        rest.forEachIndexed { i, letter -> if (letter == '(') open++ else if (letter == ')' && --open == 0) return if (i == rest.lastIndex) rest.drop(1).dropLast(1) else null }
        return null
    }

    fun equals(deg: Boolean): Line {
        if (done || text.isEmpty()) return this
        return try {
            val answer = Sum.work(text, deg, kept)
            val shown = Sum.show(answer)
            val short = shown.filter { it != ',' && it != ' ' }
            Line(short, done = true, above = Shown.of(text).text + " =", kept = if ('×' in short) null else Sum.Kept(short.removePrefix("−"), kotlin.math.abs(answer)))
        } catch (stop: Sum.Stop) { copy(above = stop.why.words) }
    }

    /** What to show below while typing, or nothing. */
    fun live(deg: Boolean): String = if (done || text.all { it.isDigit() || it == '.' }) "" else try { "= " + Sum.show(Sum.work(text, deg, kept)) }
    catch (stop: Sum.Stop) { if (stop.why == Sum.Why.Unfinished) "" else stop.why.words }

    fun paste(clean: String): Line = (if (done) Line() else this).let { line ->
        // Two numbers beside each other would become one wrong number.
        val stuck = line.number(line.head).isNotEmpty() && (clean[0].isDigit() || clean[0] == '.')
        line.new(line.head + (if (stuck) "×" else "") + clean, line.tail)
    }

    companion object {
        const val MOST = 300
        private val SIGNS = setOf("+", "−", "×", "÷", "^")
        private val AFTER = setOf("%", "²", "³", "!")
        private val NAME = Regex("""(a?(sin|cos|tan)h?|ln|log|abs)\(?$""")
    }
}

/** Finds a number or a sum in copied words. */
object Paste {
    fun clean(text: String): String? {
        val plain = text.take(1000).trim().replace(Regex("[\\s\u00A0\u202F']"), " ").replace('*', '×').replace('·', '×').replace('/', '÷').replace(Regex("[-–]"), "−").replace(Regex("(?<=[\\d)]) ?[xX] ?(?=[\\d(])"), "×")
        val sum = plain.replace(Regex("[€$£=]"), "").replace(" ", "")
        val found = if (sum.isNotEmpty() && sum.all { it.isDigit() || it in ".,+−×÷()%^" }) sum else Regex("−?\\d[\\d.,]*").find(plain)?.value ?: return null
        val clean = Regex("\\d[\\d.,]*").replace(found) { point(it.value) }
        return clean.takeIf { it.any(Char::isDigit) && it.length <= Line.MOST }
    }

    /** 1.284,60 and 1,284.60 are both 1284.60. */
    private fun point(number: String): String {
        val last = number.indexOfLast { it == ',' || it == '.' }
        if (last < 0) return number
        val sign = number[last]
        val both = number.any { it == ',' } && number.any { it == '.' }
        val thousands = !both && (number.count { it == sign } > 1 || sign == ',' && number.length - last == 4)
        if (thousands || last == number.lastIndex) return number.filter { it.isDigit() }
        return number.take(last).filter { it.isDigit() } + "." + number.drop(last + 1)
    }
}

/** Plain numbers in Convert and Bill, without signs between them. */
object Plain {
    fun add(number: String, key: String, decimals: Int = 11): String {
        if (key == ".") return if ('.' in number) number else "$number."
        if (number.count { it.isDigit() } >= 11 || '.' in number && number.substringAfter('.').length >= decimals) return number
        return if (number.trimStart('−') == "0") number.dropLast(1) + key else number + key
    }
    fun back(number: String) = number.dropLast(1).let { if (it.isEmpty() || it == "−") "0" else it }
    fun flip(number: String) = if (number.startsWith("−")) number.drop(1) else "−$number"
}
