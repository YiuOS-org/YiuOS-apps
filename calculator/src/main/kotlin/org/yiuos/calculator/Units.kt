package org.yiuos.calculator

import kotlin.math.abs
import kotlin.math.log10

/** [size] is how many of the plain unit it is. */
class Measure(val short: String, val name: String, val size: Double = 1.0)
class Kind(val name: String, val from: String, val to: String, vararg val units: Measure) {
    fun unit(short: String) = units.find { it.short == short } ?: units[0]
}

object Units {
    val all = listOf(
        Kind(
            "Length", "km", "mi", Measure("mm", "Millimetres", .001), Measure("cm", "Centimetres", .01), Measure("m", "Metres"), Measure("km", "Kilometres", 1000.0), Measure("in", "Inches", .0254),
            Measure("ft", "Feet", .3048), Measure("yd", "Yards", .9144), Measure("mi", "Miles", 1609.344), Measure("nmi", "Nautical miles", 1852.0),
        ),
        Kind(
            "Area", "m²", "ft²", Measure("cm²", "Square centimetres", .0001), Measure("m²", "Square metres"), Measure("στρ", "Stremmata", 1000.0), Measure("ha", "Hectares", 10_000.0), Measure("km²", "Square kilometres", 1e6),
            Measure("in²", "Square inches", .00064516), Measure("ft²", "Square feet", .09290304), Measure("yd²", "Square yards", .83612736), Measure("ac", "Acres", 4046.8564224),
        ),
        Kind(HEAT, "°C", "°F", Measure("°C", "Celsius"), Measure("°F", "Fahrenheit"), Measure("K", "Kelvin")),
        Kind(
            "Volume", "l", "gal", Measure("ml", "Millilitres", .001), Measure("l", "Litres"), Measure("m³", "Cubic metres", 1000.0), Measure("tsp", "US teaspoons", .00492892159375), Measure("tbsp", "US tablespoons", .01478676478125),
            Measure("fl oz", "US fluid ounces", .0295735295625), Measure("cup", "US cups", .2365882365), Measure("pt", "US pints", .473176473), Measure("qt", "US quarts", .946352946), Measure("gal", "US gallons", 3.785411784), Measure("UK gal", "UK gallons", 4.54609),
        ),
        Kind(
            "Weight", "kg", "lb", Measure("mg", "Milligrams", 1e-6), Measure("g", "Grams", .001), Measure("kg", "Kilos"), Measure("t", "Tonnes", 1000.0), Measure("oz", "Ounces", .028349523125), Measure("lb", "Pounds", .45359237), Measure("st", "Stones", 6.35029318),
        ),
        Kind(
            "Data", "GB", "MB", Measure("bit", "Bits", .125), Measure("B", "Bytes"), Measure("KB", "Kilobytes", 1e3), Measure("MB", "Megabytes", 1e6), Measure("GB", "Gigabytes", 1e9), Measure("TB", "Terabytes", 1e12),
            Measure("KiB", "Kibibytes", 1024.0), Measure("MiB", "Mebibytes", 1048576.0), Measure("GiB", "Gibibytes", 1073741824.0),
        ),
        Kind("Speed", "km/h", "mph", Measure("km/h", "Kilometres an hour", 1 / 3.6), Measure("m/s", "Metres a second"), Measure("mph", "Miles an hour", .44704), Measure("ft/s", "Feet a second", .3048), Measure("kn", "Knots", 1852 / 3600.0)),
        Kind(
            "Time", "h", "min", Measure("ms", "Milliseconds", .001), Measure("s", "Seconds"), Measure("min", "Minutes", 60.0), Measure("h", "Hours", 3600.0), Measure("d", "Days", 86_400.0), Measure("wk", "Weeks", 604_800.0), Measure("yr", "Years of 365 days", 31_536_000.0),
        ),
    )
    const val HEAT = "Temperature"
    fun kind(name: String) = all.find { it.name == name } ?: all[0]

    fun turn(kind: String, from: String, to: String, number: String): Double {
        val n = number.replace('−', '-').toDouble()
        if (kind != HEAT) return kind(kind).let { n * it.unit(from).size / it.unit(to).size }
        if (from == to) return n
        val kelvin = when (from) { "K" -> n; "°C" -> n + 273.15; else -> (n + 459.67) / 1.8 }
        return when (to) { "K" -> kelvin; "°C" -> kelvin - 273.15; else -> kelvin * 1.8 - 459.67 }
    }

    /** Seven digits, and always two after the point of a larger number. */
    fun show(value: Double) = Sum.show(value, if (abs(value) < 1) 7 else (log10(abs(value)).toInt() + 3).coerceIn(7, 14))
}
