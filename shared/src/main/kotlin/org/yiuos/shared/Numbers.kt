package org.yiuos.shared

import java.text.Normalizer

/** Works with phone numbers as text. Nothing here asks a server. */
object Numbers {
    /** Only what can be dialled: digits, *, # and a + at the start. */
    fun clean(text: String): String { val digits = text.map { if (it.isDigit()) Character.getNumericValue(it).digitToChar() else it }.filter { it in '0'..'9' || it == '*' || it == '#' || it == ',' || it == ';' }.joinToString(""); return if (text.trim().startsWith("+")) "+$digits" else digits }

    /** The number with the code of its country, or as it is. */
    fun full(text: String, code: String): String {
        val number = clean(text)
        return when {
            number.startsWith("+") -> number
            number.startsWith("00") && number.length > 8 -> "+" + number.drop(2)
            number.length < 7 || '*' in number || '#' in number || code.isEmpty() -> number
            // Italy keeps the 0 in front, most others drop it.
            else -> "+$code" + if (code == "39") number else number.removePrefix("0")
        }
    }
    fun same(a: String, b: String, code: String) = clean(a).isNotEmpty() && full(a, code) == full(b, code)
    fun foreign(text: String, code: String) = code.isNotEmpty() && full(text, code).let { it.startsWith("+") && !it.startsWith("+$code") }

    /** Two, four and four digits, like numbers are said. */
    fun nice(text: String, code: String): String {
        val number = clean(text); if ('*' in number || '#' in number || ',' in number) return number
        val (front, rest) = when { code.isNotEmpty() && number.startsWith("+$code") -> "+$code " to number.drop(code.length + 1); number.startsWith("+") -> { val c = codeOf(number); "+$c " to number.drop(c.length + 1) } else -> "" to number }
        if (rest.length < 7) return (front + rest).trim()
        return front + (listOf(rest.take(2)) + rest.drop(2).chunked(4).let { parts -> if (parts.size > 1 && parts.last().length < 3) parts.dropLast(2) + (parts[parts.size - 2] + parts.last()) else parts }).joinToString(" ")
    }
    /** The calling code at the start of a number with a +. */
    private fun codeOf(number: String) = (3 downTo 1).map { number.drop(1).take(it) }.firstOrNull { it in all } ?: number.drop(1).take(2)
    fun code(country: String) = codes[country.uppercase()].orEmpty()
    private val codes: Map<String, String> = ("GR30 CY357 AL355 BG359 MK389 TR90 RS381 RO40 IT39 MT356 DE49 AT43 CH41 LI423 FR33 MC377 BE32 NL31 LU352 GB44 IE353 ES34 PT351 AD376 DK45 SE46 NO47 FI358 IS354 EE372 LV371 LT370 PL48 CZ420 SK421 HU36 SI386 HR385 BA387 ME382 XK383 UA380 MD373 BY375 RU7 KZ7 GE995 AM374 AZ994 " +
        "US1 CA1 MX52 BR55 AR54 CL56 CO57 PE51 VE58 UY598 PY595 BO591 EC593 CU53 CR506 PA507 GT502 HN504 SV503 NI505 IL972 PS970 JO962 LB961 SY963 IQ964 IR98 SA966 AE971 QA974 KW965 BH973 OM968 YE967 EG20 LY218 TN216 DZ213 MA212 SD249 ET251 KE254 UG256 TZ255 RW250 ZA27 ZW263 ZM260 NG234 GH233 CI225 SN221 CM237 " +
        "IN91 PK92 BD880 LK94 NP977 AF93 CN86 HK852 MO853 TW886 JP81 KR82 KP850 VN84 TH66 MY60 SG65 ID62 PH63 KH855 LA856 MM95 MN976 AU61 NZ64 FJ679 UZ998 TM993 TJ992 KG996 GI350 FO298 GL299 SM378 AO244 MZ258 MG261 MU230").split(' ').associate { it.take(2) to it.drop(2) }
    private val all = codes.values.toSet()
}

/** Finds names with the digits of the keypad, in Latin and Greek letters. */
object Keys {
    private val latin = listOf("ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ"); private val greek = listOf("ΑΒΓ", "ΔΕΖ", "ΗΘΙ", "ΚΛΜ", "ΝΞΟ", "ΠΡΣ", "ΤΥΦ", "ΧΨΩ")
    fun letters(digit: Char) = digit.digitToIntOrNull()?.takeIf { it >= 2 }?.let { latin[it - 2] }.orEmpty()
    fun greek(digit: Char) = digit.digitToIntOrNull()?.takeIf { it >= 2 }?.let { greek[it - 2] }.orEmpty()
    private fun digit(letter: Char): Char {
        if (letter.isDigit()) return letter
        val plain = Normalizer.normalize("$letter", Normalizer.Form.NFD).first().uppercaseChar()
        val at = latin.indexOfFirst { plain in it }.takeIf { it >= 0 } ?: greek.indexOfFirst { plain in it }
        return if (at < 0) ' ' else '2' + at
    }
    /** Where [typed] stands in the name: at the start of a word, or as the first letters of the words. */
    fun find(name: String, typed: String): IntRange? {
        if (typed.isEmpty() || typed.any { it !in '2'..'9' && it !in '0'..'1' }) return null
        val digits = name.map(::digit).joinToString("")
        for (at in name.indices) if ((at == 0 || !name[at - 1].isLetterOrDigit()) && digits.startsWith(typed, at)) return at until at + typed.length
        // Across a gap: "Eleni Papa" is found with 35364727.
        for (start in name.indices) if (start == 0 || !name[start - 1].isLetterOrDigit()) {
            var at = start; var k = 0
            while (at < name.length && k < typed.length) { if (!name[at].isLetterOrDigit()) { at++; continue }; if (digits[at] != typed[k]) break; at++; k++ }
            if (k == typed.length) return start until at
        }
        return null
    }
}

/** Lower case without accents, for searching. */
fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }.lowercase().replace('ς', 'σ')
