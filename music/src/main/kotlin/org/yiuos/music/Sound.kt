package org.yiuos.music

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow

enum class Sound(vararg bands: Int) { Flat(0, 0, 0, 0, 0), Bass(7, 4, 0, 0, 1), Voice(-3, 0, 5, 4, 0), Bright(0, 0, 1, 4, 6), Soft(2, 1, 0, -3, -5); val bands = bands
    companion object {
        val NAMES = listOf("Deep", "Low", "Middle", "High", "Air"); private val HERTZ = listOf(60, 230, 910, 3600, 14_000)
        /** Turns the five sliders into the bands this phone has, in thousandths of a decibel times ten. */
        fun spread(own: IntArray, phone: List<Int>, range: IntRange): IntArray = IntArray(phone.size) { i -> val f = ln(phone[i].coerceAtLeast(1).toFloat()); val k = HERTZ.indexOfLast { ln(it.toFloat()) <= f }; val v = when { k < 0 -> own[0].toFloat(); k == HERTZ.size - 1 -> own.last().toFloat(); else -> { val a = ln(HERTZ[k].toFloat()); val b = ln(HERTZ[k + 1].toFloat()); own[k] + (own[k + 1] - own[k]) * (f - a) / (b - a) } }; (v / 10 * 1500).toInt().coerceIn(range) }
    } }

/** Listens to parts of a song and says how much louder or softer it should be. */
class Loud(private val rate: Int, private val ways: Int) {
    private val parts = mutableListOf<Double>(); private var sum = 0.0; private var n = 0; private var low = 0.0; private var before = 0.0; private val keep = (-2 * Math.PI * 60 / rate).let { kotlin.math.exp(it) }
    fun add(sound: ShortArray, count: Int = sound.size) { for (i in 0 until count) { val v = sound[i] / 32768.0; low = keep * (low + v - before); before = v; sum += low * low; if (++n >= rate * ways * 2 / 5) { parts += sum / n; sum = 0.0; n = 0 } } }
    /** In decibels, towards -18 on average. Quiet parts do not count, so a soft start does not make a song loud. */
    val gain: Float get() { val heard = parts.filter { it > 1e-6 }; if (heard.isEmpty()) return 0f; val mean = heard.average(); val good = heard.filter { it > mean / 10 }; return (-18 - 10 * log10(good.average())).toFloat().coerceIn(-15f, 12f) }
    companion object {
        /** The volume for a gain. More than full does not exist, so soft songs are lifted elsewhere. */ fun level(gain: Float) = 10f.pow(gain.coerceIn(-20f, 12f) / 20)
        private fun loud(s: ShortArray, i: Int) = abs(s[i].toInt()) > 200
        fun quietStart(s: ShortArray, rate: Int, ways: Int): Long { for (i in s.indices) if (loud(s, i)) return i / ways * 1000L / rate; return s.size / ways * 1000L / rate }
        fun quietEnd(s: ShortArray, rate: Int, ways: Int): Long { for (i in s.indices.reversed()) if (loud(s, i)) return (s.size - 1 - i) / ways * 1000L / rate; return s.size / ways * 1000L / rate }
    }
}

enum class Press(val told: String) { Next("Next song"), Favourite("Favourite"), Before("Song before"), Shuffle("Shuffle") }

data class Options(val order: Order = Order.Newest, val bands: List<Int> = listOf(0, 0, 0, 0, 0), val same: Boolean = true, val noSilence: Boolean = false, val fade: Boolean = false, val mono: Boolean = false, val stopOut: Boolean = true, val goIn: Boolean = false, val remember: Boolean = true, val jump: Int = 15, val twice: Press = Press.Next, val thrice: Press = Press.Before, val without: Set<String> = emptySet(), val noShort: Boolean = true, val speed: Float = 1f, val repeat: Repeat = Repeat.Off, val nap: Int = 30, val finish: Boolean = true, val pick: Boolean = false, val words: Boolean = false) {
    val sound get() = Sound.entries.firstOrNull { it.bands.toList() == bands }
    fun write() = JSONObject().put("order", order.name).put("bands", JSONArray(bands)).put("same", same).put("noSilence", noSilence).put("fade", fade).put("mono", mono).put("stopOut", stopOut).put("goIn", goIn).put("remember", remember).put("jump", jump).put("twice", twice.name).put("thrice", thrice.name).put("without", JSONArray(without.toList())).put("noShort", noShort).put("speed", speed.toDouble()).put("repeat", repeat.name).put("nap", nap).put("finish", finish).put("pick", pick).put("words", words).toString()
    companion object {
        fun read(text: String): Options = try { val o = JSONObject(text); val d = Options(); fun on(k: String, old: Boolean) = o.optBoolean(k, old)
            fun <T : Enum<T>> pick(all: List<T>, k: String, old: T) = all.firstOrNull { it.name == o.optString(k) } ?: old
            Options(pick(Order.entries, "order", d.order), o.optJSONArray("bands")?.takeIf { it.length() == 5 }?.let { a -> List(5) { a.optInt(it).coerceIn(-10, 10) } } ?: d.bands, on("same", d.same), on("noSilence", d.noSilence), on("fade", d.fade), on("mono", d.mono), on("stopOut", d.stopOut), on("goIn", d.goIn), on("remember", d.remember), o.optInt("jump", d.jump), pick(Press.entries, "twice", d.twice), pick(Press.entries, "thrice", d.thrice), o.optJSONArray("without")?.let { a -> List(a.length()) { a.optString(it) }.toSet() } ?: d.without, on("noShort", d.noShort), o.optDouble("speed", 1.0).toFloat().coerceIn(.5f, 3f), pick(Repeat.entries, "repeat", d.repeat), o.optInt("nap", d.nap).coerceIn(5, 120), on("finish", d.finish), on("pick", d.pick), on("words", d.words)) } catch (_: JSONException) { Options() }
    }
}
