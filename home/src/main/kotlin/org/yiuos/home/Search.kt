package org.yiuos.home

import java.math.BigDecimal
import java.math.MathContext
import java.text.Normalizer

/** One app on the phone. */
data class Entry(val id: String, val name: String, val packageName: String)

/** A screen of Android's settings that search can open. */
data class Setting(val name: String, val group: String, val action: String, val words: String = "")

object Search {
    /** Without accents and capitals, so that "αριθμοι" finds "Αριθμοί". */
    fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }.lowercase().trim()

    fun apps(all: List<Entry>, words: String): List<Entry> {
        val ask = plain(words)
        if (ask.isEmpty()) return all.sortedBy { plain(it.name) }
        return all.mapNotNull { entry ->
            val name = plain(entry.name)
            when {
                name == ask -> 0
                name.startsWith(ask) -> 1
                name.split(' ', '-', '.').any { it.startsWith(ask) } -> 2
                ask in name -> 3
                else -> null
            }?.let { it to entry }
        }.sortedWith(compareBy({ it.first }, { plain(it.second.name) })).map { it.second }
    }

    fun settings(words: String): List<Setting> {
        val ask = plain(words)
        if (ask.length < 2) return emptyList()
        return SETTINGS.filter { setting -> plain("${setting.name} ${setting.words}").split(' ').any { it.startsWith(ask) } || ask in plain(setting.name) }.take(4)
    }

    private const val S = "android.settings."
    val SETTINGS = listOf(
        Setting("Wi-Fi", "Network", S + "WIFI_SETTINGS", "internet wireless"),
        Setting("Bluetooth", "Connected devices", S + "BLUETOOTH_SETTINGS", "headphones pair"),
        Setting("Mobile network", "Network", S + "NETWORK_OPERATOR_SETTINGS", "sim data 4g operator roaming"),
        Setting("Data use", "Network", S + "DATA_USAGE_SETTINGS", "mobile"),
        Setting("Airplane mode", "Network", S + "AIRPLANE_MODE_SETTINGS", "flight"),
        Setting("Screen", "Display", S + "DISPLAY_SETTINGS", "brightness dark font sleep display"),
        Setting("Sound", "Sound", S + "SOUND_SETTINGS", "volume ringtone vibrate silent"),
        Setting("Notifications", "Apps", S + "ALL_APPS_NOTIFICATION_SETTINGS", "badges"),
        Setting("Battery", "Battery", "android.intent.action.POWER_USAGE_SUMMARY", "saver power"),
        Setting("Storage", "Storage", S + "INTERNAL_STORAGE_SETTINGS", "space memory"),
        Setting("Apps", "Apps", S + "MANAGE_ALL_APPLICATIONS_SETTINGS", "uninstall remove"),
        Setting("Default apps", "Apps", S + "MANAGE_DEFAULT_APPS_SETTINGS", "home browser phone"),
        Setting("Security", "Security", S + "SECURITY_SETTINGS", "lock fingerprint pin password"),
        Setting("Location", "Privacy", S + "LOCATION_SOURCE_SETTINGS", "gps"),
        Setting("Privacy", "Privacy", S + "PRIVACY_SETTINGS", "permissions"),
        Setting("Date and time", "System", S + "DATE_SETTINGS", "clock zone"),
        Setting("Language", "System", S + "LOCALE_SETTINGS", "greek english"),
        Setting("Keyboard", "System", S + "INPUT_METHOD_SETTINGS", "typing"),
        Setting("Accessibility", "Accessibility", S + "ACCESSIBILITY_SETTINGS", "talkback text zoom"),
        Setting("About phone", "System", S + "DEVICE_INFO_SETTINGS", "version model"),
    )
}

/** Works out sums that are typed into search. */
object Sums {
    private val exact = MathContext(16)

    /** Null if this is not a sum, or has no answer. */
    fun answer(text: String): String? {
        val sum = text.lowercase().replace('×', '*').replace('÷', '/').replace('−', '-').replace(',', '.').replace(" of ", "*").trim().trimEnd('=').trimEnd()
        if (sum.length > 100 || sum.none { it.isDigit() } || sum.drop(1).none { it in "+-*/^%" } || sum.any { !it.isDigit() && it !in "+-*/^%(). " }) return null
        // 12-5-2026 and 2310-555 are more likely a date or a phone number.
        if (Regex("\\+?\\d+(-\\d+)+").matches(sum) && (sum.startsWith("+") || sum.startsWith("0") || sum.count { it == '-' } > 1)) return null
        return try {
            val reader = Reader(sum)
            val value = reader.sum()
            if (!reader.done) null else show(value)
        } catch (_: ArithmeticException) { null } catch (_: NumberFormatException) { null }
    }

    private fun show(value: BigDecimal): String? {
        val short = value.round(MathContext(12)).stripTrailingZeros()
        if (short.signum() != 0 && short.precision() - short.scale() !in -8..15) return null
        val (whole, part) = short.abs().toPlainString().split('.').let { it[0] to it.getOrNull(1) }
        val grouped = if (whole.length < 5) whole else whole.reversed().chunked(3).joinToString("\u202F").reversed()
        return (if (short.signum() < 0) "−" else "") + grouped + if (part == null) "" else ".$part"
    }

    private class Reader(private val text: String) {
        private var at = 0
        private fun peek(): Char? { while (at < text.length && text[at] == ' ') at++; return text.getOrNull(at) }
        private fun take(c: Char) = (peek() == c).also { if (it) at++ }
        val done get() = peek() == null

        fun sum(): BigDecimal {
            var value = product()
            while (true) {
                val minus = when { take('+') -> false; take('-') -> true; else -> return value }
                val start = at
                var part = product()
                // 50 + 10% means 10% of 50.
                if (text[at - 1] == '%' && text.substring(start, at).trim().matches(Regex("[\\d.]+\\s*%"))) part = value.multiply(part, exact)
                value = if (minus) value.subtract(part, exact) else value.add(part, exact)
            }
        }

        private fun product(): BigDecimal {
            var value = signed()
            while (true) value = when {
                take('*') -> value.multiply(signed(), exact)
                take('/') -> value.divide(signed(), exact)
                else -> return value
            }
        }

        private fun signed(): BigDecimal = if (take('-')) signed().negate() else if (take('+')) signed() else power()

        private fun power(): BigDecimal {
            val base = percent()
            if (!take('^')) return base
            val by = signed().intValueExact()
            if (by !in -99..99) throw ArithmeticException()
            return base.pow(by, exact)
        }

        private fun percent(): BigDecimal {
            var value = number()
            while (take('%')) value = value.divide(BigDecimal(100), exact)
            return value
        }

        private fun number(): BigDecimal {
            if (take('(')) return sum().also { if (!take(')')) throw NumberFormatException() }
            peek()
            val start = at
            while (at < text.length && (text[at].isDigit() || text[at] == '.')) at++
            return BigDecimal(text.substring(start, at))
        }
    }
}
