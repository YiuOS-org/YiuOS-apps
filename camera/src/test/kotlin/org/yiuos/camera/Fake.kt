package org.yiuos.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream

fun view(w: Int, h: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { val c = Canvas(it); val p = Paint(1); p.shader = LinearGradient(0f, 0f, 0f, h * .6f, 0xFF6FB1DC.toInt(), 0xFFD9EAF2.toInt(), Shader.TileMode.CLAMP); c.drawPaint(p); p.shader = null
    p.color = 0xFF1F6E93.toInt(); c.drawRect(0f, h * .55f, w.toFloat(), h.toFloat(), p); p.color = 0xFFFAFAF6.toInt(); for (i in 0..5) c.drawRect(w * (.05f + i * .16f), h * (.42f - i % 3 * .05f), w * (.2f + i * .16f), h * .6f, p); p.color = 0xFF2C68B0.toInt(); for (i in 0..5) c.drawRect(w * (.1f + i * .16f), h * .48f, w * (.13f + i * .16f), h * .56f, p); p.color = 0xFFE7C98F.toInt(); c.drawRect(0f, h * .82f, w.toFloat(), h.toFloat(), p) }

/** A camera without a phone. */
class FakeEye : Eye {
    override var can by mutableStateOf(Can(flash = true, sides = true, zoom = .6f..8f, light = -6..6, iso = 100..3200, times = 100_000L..15_000_000_000L, near = 10f, white = Pro.lights, raw = true, sizes = listOf(720, 1080, 2160), steady = true, hevc = true, slow = 120, pixels = 12_000_000)); override var ready by mutableStateOf(true); override var trouble by mutableStateOf<String?>(null); override var seeing by mutableStateOf(Seeing(200, 8_000_000, 0f))
    val calls = ArrayList<String>(); var setup: Setup? = null; var picture = view(600, 800); var works = true; var seen: ((Frame) -> Unit)? = null; var taped: ((String?, String?) -> Unit)? = null
    override fun open(setup: Setup) { this.setup = setup; calls += "open ${setup.way}" }; override fun close() { calls += "close" }
    @Composable override fun Picture(modifier: Modifier, look: Look) = Box(modifier) { Image(remember { picture.asImageBitmap() }, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, colorFilter = if (look.plain) null else ColorFilter.colorMatrix(ColorMatrix(look.matrix))) }
    override fun zoom(x: Float) { calls += "zoom $x" }; override fun focus(x: Float, y: Float) { calls += "focus" }; override fun light(steps: Int) { calls += "light $steps" }; override fun flash(mode: Int) { calls += "flash $mode" }; override fun torch(on: Boolean) { calls += "torch $on" }; override fun hand(hand: Hand) { calls += "hand $hand" }; override fun turn(degrees: Int) { calls += "turn $degrees" }
    override suspend fun shoot(into: File, raw: File?): Boolean { calls += "shoot"; if (works) { into.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 92, it) }; raw?.writeText("raw") }; return works }
    override fun watch(every: Long, seen: ((Frame) -> Unit)?) { this.seen = seen }
    fun sees(bitmap: Bitmap) { val all = IntArray(bitmap.width * bitmap.height); bitmap.getPixels(all, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height); seen?.invoke(Frame(ByteArray(all.size) { Color.green(all[it]).toByte() }, bitmap.width, bitmap.height, bitmap.width, 0) { bitmap }) }
    override fun record(name: String, options: Options, sound: Boolean, place: Pair<Double, Double>?, asked: Asked?, done: (String?, String?) -> Unit): Tape { calls += "record $sound ${asked?.into}"; taped = done; return object : Tape { override var ms by mutableLongStateOf(12_000L); override fun pause() { calls += "pause" }; override fun resume() { calls += "resume" }; override fun stop() { calls += "stop"; done("film", null) } } }
}
class FakeKeep : Keep {
    class Kept(val name: String, val kind: String, val bytes: ByteArray, val card: Boolean) { val picture: Bitmap get() = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
    val all = ArrayList<Kept>(); var full = false; override var card = true
    private fun put(name: String, kind: String, bytes: ByteArray, card: Boolean): String { if (full) throw IOException("The phone is full."); all += Kept(name, kind, bytes, card); return "link ${all.size}" }
    override suspend fun photo(file: File, name: String, kind: String, at: Long, card: Boolean) = put(name, kind, file.readBytes(), card)
    override suspend fun paper(name: String, write: (OutputStream) -> Unit) = put(name, "application/pdf", ByteArrayOutputStream().also(write).toByteArray(), false)
    override suspend fun last(): String? = all.lastOrNull()?.let { "link ${all.size}" }; override suspend fun small(link: String): ImageBitmap? = view(160, 160).asImageBitmap(); override fun room(card: Boolean) = 18_000_000_000L
    val frames = ArrayList<Bitmap>(); override fun reel(name: String, card: Boolean) = object : Reel { override fun add(picture: Bitmap) { frames += picture }; override suspend fun finish(): String? { return if (frames.size < 2) null else put("$name.mp4", "video/mp4", ByteArray(3), card) } }
}
