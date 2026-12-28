package org.yiuos.camera

import org.json.JSONException
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/** [ratio] is width by height, held upright. */ enum class Shape(val says: String, val ratio: Float) { Normal("3:4", 3 / 4f), Wide("16:9", 9 / 16f), Square("1:1", 1f), Full("Full", 0f) }
enum class Keys(val says: String) { Shoot("Take a photo"), Zoom("Zoom"), Sound("Loudness") }

data class Options(val shape: Shape = Shape.Normal, val raw: Boolean = false, val hdr: Boolean = true, val mirror: Boolean = false, val stamp: Boolean = false, val size: Int = 1080, val steady: Boolean = true, val hevc: Boolean = false, val place: Boolean = false, val codes: Boolean = true, val keys: Keys = Keys.Shoot, val lines: Boolean = true, val level: Boolean = true, val remember: Boolean = false, val sound: Boolean = false, val card: Boolean = false,
    /** Which of the other ways is on the first screen. */ val first: String = "", /** The way it was left in. */ val last: String = "") {
    fun text(): String = JSONObject().put("shape", shape.name).put("raw", raw).put("hdr", hdr).put("mirror", mirror).put("stamp", stamp).put("size", size).put("steady", steady).put("hevc", hevc).put("place", place).put("codes", codes).put("keys", keys.name).put("lines", lines).put("level", level).put("remember", remember).put("sound", sound).put("card", card).put("first", first).put("last", last).toString()
    companion object { fun from(text: String): Options = try { val o = JSONObject(text); val d = Options(); fun on(name: String, usual: Boolean) = o.optBoolean(name, usual)
        Options(Shape.entries.firstOrNull { it.name == o.optString("shape") } ?: d.shape, on("raw", d.raw), on("hdr", d.hdr), on("mirror", d.mirror), on("stamp", d.stamp), o.optInt("size", d.size), on("steady", d.steady), on("hevc", d.hevc), on("place", d.place), on("codes", d.codes), Keys.entries.firstOrNull { it.name == o.optString("keys") } ?: d.keys, on("lines", d.lines), on("level", d.level), on("remember", d.remember), on("sound", d.sound), on("card", d.card), o.optString("first"), o.optString("last")) } catch (_: JSONException) { Options() } }
}

private fun short(value: Double) = String.format(Locale.ROOT, "%.1f", value).removeSuffix(".0")

/** Words and numbers for taking a photo by hand. */
object Pro {
    private val all = listOf(8000, 4000, 2000, 1000, 500, 250, 125, 60, 30, 15, 8, 4, 2).map { 1_000_000_000L / it } + listOf(1L, 2, 4, 8, 15, 30).map { it * 1_000_000_000 }
    val isos = listOf(50, 64, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200, 6400)
    /** The times a phone can do, from short to long. */ fun times(can: LongRange) = all.filter { it in can }
    fun time(ns: Long): String { val s = ns / 1e9; return if (s > .3) "${short(s)} s" else "1/${(1 / s).roundToInt()} s" }
    /** [near] is one by the metres, as cameras count. */ fun focus(near: Float): String = when { near < .06f -> "Far"; near > 1 -> "${(100 / near).roundToInt()} cm"; else -> "${short(1.0 / near)} m" }
    /** Kinds of light that every camera knows, by how warm they are. */ val lights = listOf(2800, 4000, 5500, 6500, 7500)
}

object Room { /** What still fits, when a photo has [each] bytes. */ fun say(free: Long, each: Long): String { val count = free / each.coerceAtLeast(1); if (count < 25) return "Almost full"; var ten = 1L; while (count / ten >= 100) ten *= 10; return "${(free / 1e9).let { if (it >= 10) it.toInt().toString() else short(it) }} GB, about ${"%,d".format(Locale.UK, count / ten * ten)} photos" } }

object Level { /** How crooked the phone is in degrees, or null when it is straight, lies flat, or is held like that on purpose. The numbers are where down is. */
    fun say(x: Float, y: Float, z: Float): Int? { if (hypot(x, y) < abs(z) * 1.2f) return null; val angle = Math.toDegrees(atan2(x, y).toDouble()); val off = angle - (angle / 90).roundToInt() * 90; return if (abs(off) < 2 || abs(off) > 12) null else off.roundToInt() } }

object Lapse { const val RATE = 30; fun say(frames: Int) = "${frames / RATE} s of video" }
