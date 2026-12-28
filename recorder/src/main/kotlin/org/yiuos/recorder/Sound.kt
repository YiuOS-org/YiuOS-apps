package org.yiuos.recorder

import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** How loud a sound is, from 0 to 100, ten times a second. */
object Levels {
    const val STEP = 100L

    fun of(sound: ShortArray, count: Int): Int {
        if (count == 0) return 0
        var sum = 0.0; for (i in 0 until count) sum += sound[i].toDouble() * sound[i]
        val part = sqrt(sum / count) / 32768
        return if (part < .001) 0 else ((20 * log10(part) + 60) / 60 * 100).roundToInt().coerceIn(0, 100)
    }

    /** The loudest moment of each of [count] equal parts. */
    fun bars(levels: ByteArray, count: Int): List<Int> = List(count) { bar ->
        if (levels.isEmpty()) return@List 0
        val from = (bar.toLong() * levels.size / count).toInt(); val to = ((bar + 1L) * levels.size / count).toInt().coerceIn(from + 1, levels.size.coerceAtLeast(from + 1))
        (from until minOf(to, levels.size)).maxOf { levels[it].toInt() }
    }

    /** Where nobody speaks for longer than two seconds, in milliseconds. A little of the silence stays. */
    fun silences(levels: ByteArray): List<LongRange> {
        val gate = Gate(); val found = ArrayList<LongRange>(); var from = -1
        fun end(at: Int) { if (from >= 0 && at - from > Gate.PAUSE) found += (from + 3) * STEP..(at - 3) * STEP; from = -1 }
        levels.forEachIndexed { i, level -> if (gate.speech(level.toInt())) end(i) else if (from < 0) from = i }
        end(levels.size); return found
    }

    /** Parts of at most 29 seconds, split at the quietest moment of their last eight. */
    fun parts(levels: ByteArray, length: Long): List<LongRange> {
        val parts = ArrayList<LongRange>(); var from = 0L
        while (length - from > MOST) {
            val moments = ((from + MOST - 8000) / STEP).toInt()..((from + MOST) / STEP).toInt()
            // The middle of the three quietest steps in a row, the later the better.
            val best = moments.filter { it + 1 < levels.size }.minWithOrNull(compareBy<Int> { levels[it - 1] + levels[it] * 2 + levels[it + 1] }.thenByDescending { it })
            val to = best?.let { it * STEP } ?: (from + MOST); parts += from..to; from = to
        }
        parts += from..length; return parts
    }
    private const val MOST = 29_000L
}

/** Decides what a recording that skips silence leaves out. It learns how loud the room is. */
class Gate {
    private var floor = 30.0
    private var quiet = 0
    /** Milliseconds that were left out. */
    var leftOut = 0L; private set
    private var held = 0

    fun speech(level: Int): Boolean {
        floor = if (level < floor) floor + (level - floor) * .3 else floor + minOf(.12, level - floor)
        return level > floor.coerceIn(4.0, LOUD) + 10
    }

    /** How many of the last steps to keep, this one included: none in a silence, and a few more when speech starts again. */
    fun put(level: Int): Int {
        if (speech(level)) { val more = minOf(held, LEAD); quiet = 0; held = 0; leftOut -= more * Levels.STEP; return 1 + more }
        if (++quiet <= PAUSE) return 1
        held++; leftOut += Levels.STEP; return 0
    }
    companion object { /** Someone who talks without a pause must not become the noise of the room. */ private const val LOUD = 36.0
        /** In steps. */ const val PAUSE = 20; const val LEAD = 3 }
}

/** Changes how many samples a second has, for one channel. Given piece by piece. */
class Resample(private val from: Int, private val to: Int) {
    private var at = 0.0; private var last = 0.0; private var smooth = 0.0
    fun put(sound: ShortArray, count: Int): ShortArray {
        if (from == to) return sound.copyOf(count)
        val step = from.toDouble() / to; val out = ShortArray(((count - at) / step).toInt().coerceAtLeast(0) + 2); var made = 0
        // Tones above what the new rate can hold would come back as whistling, so they are softened first.
        val soft = if (from > to) (2.2 * to / from).coerceAtMost(1.0) else 1.0
        for (i in 0 until count) {
            smooth += (sound[i] - smooth) * soft
            while (at <= i) { val part = at - (i - 1); out[made++] = (last + (smooth - last) * part).roundToInt().coerceIn(-32768, 32767).toShort(); at += step }
            last = smooth
        }
        at -= count; return out.copyOf(made)
    }
}

/** Plain sound, 16 bits. */
object Wav {
    class Info(val rate: Int, val channels: Int, val start: Long, val size: Long)

    fun head(rate: Int, channels: Int, size: Long): ByteArray = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt((size + 36).coerceAtMost(0xFFFFFFFFL).toInt()); put("WAVEfmt ".toByteArray()); putInt(16); putShort(1); putShort(channels.toShort()); putInt(rate); putInt(rate * channels * 2); putShort((channels * 2).toShort()); putShort(16)
        put("data".toByteArray()); putInt(size.coerceAtMost(0xFFFFFFFFL).toInt())
    }.array()

    fun read(file: File): Info? = try {
        RandomAccessFile(file, "r").use { all ->
            fun word(): Long { val b = ByteArray(4); all.readFully(b); return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL }
            fun name(): String { val b = ByteArray(4); all.readFully(b); return String(b, Charsets.ISO_8859_1) }
            if (name() != "RIFF") return null; word(); if (name() != "WAVE") return null
            var rate = 0; var channels = 0
            while (true) {
                val part = name(); val size = word(); val start = all.filePointer
                if (part == "fmt ") { val b = ByteArray(16); all.readFully(b); val f = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); if (f.getShort(0).toInt() != 1 || f.getShort(14).toInt() != 16) return null; channels = f.getShort(2).toInt(); rate = f.getInt(4) }
                if (part == "data") { val there = all.length() - start; return if (rate <= 0 || channels !in 1..2) null else Info(rate, channels, start, if (size == 0L || size > there) there else size) }
                all.seek(start + size + size % 2)
            }
            @Suppress("UNREACHABLE_CODE") null
        }
    } catch (_: IOException) { null }

    fun length(file: File) = read(file)?.let { it.size * 1000 / (it.rate * it.channels * 2) } ?: 0
    fun finish(file: File) { val info = read(file) ?: return; RandomAccessFile(file, "rw").use { it.seek(0); it.write(head(info.rate, info.channels, it.length() - 44)) } }
}

/** AAC sound where every frame says how long it is, so a file that ends suddenly still plays. */
object Adts {
    private val rates = listOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000)

    fun head(size: Int, rate: Int, channels: Int): ByteArray {
        val all = size + 7
        return byteArrayOf(-1, 0xF1.toByte(), (1 shl 6 or (rates.indexOf(rate) shl 2) or (channels shr 2)).toByte(), (channels and 3 shl 6 or (all shr 11)).toByte(), (all shr 3).toByte(), (all and 7 shl 5 or 0x1F).toByte(), 0xFC.toByte())
    }
    fun rate(head: ByteArray) = rates[head[2].toInt() shr 2 and 15]

    fun frames(source: InputStream): Sequence<ByteArray> = sequence {
        val data = DataInputStream(source); val head = ByteArray(7)
        while (true) {
            val frame = try {
                data.readFully(head); if (head[0].toInt() != -1 || head[1].toInt() and 0xF6 != 0xF0) return@sequence
                val size = (head[3].toInt() and 3 shl 11 or (head[4].toInt() and 255 shl 3) or (head[5].toInt() and 255 shr 5)) - 7
                ByteArray(size.coerceAtLeast(0)).also(data::readFully)
            } catch (_: EOFException) { return@sequence }
            yield(frame)
        }
    }
}
