package org.yiuos.camera

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import java.io.File
import java.io.OutputStream

/** The ways to take a picture. */
enum class Way(val says: String) { Night("Night"), Portrait("Portrait"), Photo("Photo"), Video("Video"), Pro("Pro"), Panorama("Panorama"), Slow("Slow motion"), Lapse("Time lapse"), Document("Document"), Code("Read a code") }

/** What the camera of this phone can do. Zero or null when it cannot. */
data class Can(val flash: Boolean = false, val sides: Boolean = false, val zoom: ClosedFloatingPointRange<Float> = 1f..1f, val light: IntRange = 0..0, val iso: IntRange? = null, val times: LongRange? = null, /** One by the metres to the nearest thing it can see. */ val near: Float = 0f, /** Which of [Pro.lights] it knows. */ val white: List<Int> = emptyList(), val raw: Boolean = false, val sizes: List<Int> = emptyList(), val steady: Boolean = false, val hevc: Boolean = false, /** Pictures a second. */ val slow: Int = 0, val pixels: Int = 0)
/** What is set by hand. The camera finds the rest by itself. */
data class Hand(val iso: Int? = null, val time: Long? = null, val white: Int? = null, val near: Float? = null)
/** What the camera uses right now. */
data class Seeing(val iso: Int = 0, val time: Long = 0, val near: Float = 0f)
data class Setup(val way: Way, val front: Boolean, val options: Options, /** Only videos need it from the start. */ val look: Look? = null)
/** One picture of what the camera sees now. [turn] says by how much it must be turned to be upright. */
class Frame(val light: ByteArray, val w: Int, val h: Int, val step: Int, val turn: Int, private val make: () -> Bitmap) {
    /** Upright. */ fun picture(): Bitmap = make()
    val ratio get() = if (turn % 180 == 0) w / h.toFloat() else h / w.toFloat()
    fun upright(x: Float, y: Float) = when (turn) { 90 -> 1 - y to x; 180 -> 1 - x to 1 - y; 270 -> y to 1 - x; else -> x to y }
    /** Small and upright, for finding things. */
    fun grey(long: Int): Grey { val by = maxOf(1, maxOf(w, h) / long); val a = w / by; val b = h / by; val sideways = turn % 180 != 0; val nw = if (sideways) b else a; val nh = if (sideways) a else b
        return Grey(nw, nh, IntArray(nw * nh) { val x = it % nw; val y = it / nw; val (u, v) = when (turn) { 90 -> y to b - 1 - x; 180 -> a - 1 - x to b - 1 - y; 270 -> a - 1 - y to x; else -> x to y }; light[v * by * step + u * by].toInt() and 255 }) }
}

/** A video that is being recorded. */ interface Tape { val ms: Long; fun pause(); fun resume(); fun stop() }
/** A video made of single pictures. */ interface Reel { fun add(picture: Bitmap); suspend fun finish(): String? }

/** The camera. */
interface Eye {
    val can: Can; val ready: Boolean; /** Why there is no picture. */ val trouble: String?; val seeing: Seeing
    fun open(setup: Setup); fun close()
    @Composable fun Picture(modifier: Modifier, look: Look)
    fun zoom(x: Float); /** Parts of what is seen. */ fun focus(x: Float, y: Float); fun light(steps: Int); /** 0 off, 1 by itself, 2 on. */ fun flash(mode: Int); fun torch(on: Boolean); fun hand(hand: Hand); fun turn(degrees: Int)
    suspend fun shoot(into: File, raw: File?): Boolean
    fun watch(every: Long, seen: ((Frame) -> Unit)?)
    /** [done] gets the link of the video and what went wrong. */ fun record(name: String, options: Options, sound: Boolean, place: Pair<Double, Double>?, asked: Asked?, done: (String?, String?) -> Unit): Tape?
}

/** Where photos go. A full phone throws an IOException whose words are for people. */
interface Keep {
    val card: Boolean; fun room(card: Boolean): Long
    suspend fun photo(file: File, name: String, kind: String, at: Long, card: Boolean): String
    suspend fun paper(name: String, write: (OutputStream) -> Unit): String
    fun reel(name: String, card: Boolean): Reel?
    suspend fun last(): String?; suspend fun small(link: String): ImageBitmap?
}
/** Another app wants a photo or a video, and maybe says where to. */ class Asked(val film: Boolean, val into: String?, /** Zero when it does not matter. */ val seconds: Int = 0, val bytes: Long = 0, val small: Boolean = false)
