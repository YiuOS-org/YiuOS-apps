package org.yiuos.gallery

import android.graphics.Bitmap
import java.io.Closeable
import java.io.OutputStream

/** Writes a moving picture, one frame after the other. Every frame has its own 256 colours. */
class Gif(private val out: OutputStream, private val wide: Int, private val high: Int) : Closeable {
    private fun two(value: Int) { out.write(value and 255); out.write(value shr 8 and 255) }
    init { out.write("GIF89a".toByteArray()); two(wide); two(high); out.write(0); out.write(0); out.write(0); out.write(byteArrayOf(0x21, 0xFF.toByte(), 11) + "NETSCAPE2.0".toByteArray() + byteArrayOf(3, 1, 0, 0, 0)) }

    /** [time] in milliseconds. */
    fun add(frame: Bitmap, time: Int) {
        val pixels = IntArray(wide * high); frame.getPixels(pixels, 0, wide, 0, 0, wide, high); val colors = colors(pixels); val near = ByteArray(32768); val known = BooleanArray(32768)
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 0)); two((time / 10).coerceAtLeast(2)); out.write(0); out.write(0); out.write(0x2C); two(0); two(0); two(wide); two(high); out.write(0x87); for (i in 0..255) { val c = colors.getOrElse(i) { 0 }; out.write(c shr 16 and 255); out.write(c shr 8 and 255); out.write(c and 255) }
        val spots = ByteArray(pixels.size); for (i in pixels.indices) { val k = key(pixels[i]); if (!known[k]) { near[k] = nearest(colors, k).toByte(); known[k] = true }; spots[i] = near[k] }
        pack(spots)
    }
    private fun key(c: Int) = (c shr 9 and 0x7C00) or (c shr 6 and 0x3E0) or (c shr 3 and 31)
    private fun part(k: Int, which: Int) = (k shr (10 - which * 5) and 31).let { it * 255 / 31 }
    private fun nearest(colors: IntArray, k: Int): Int { val r = part(k, 0); val g = part(k, 1); val b = part(k, 2); var best = 0; var least = Int.MAX_VALUE; for (i in colors.indices) { val c = colors[i]; val x = (c shr 16 and 255) - r; val y = (c shr 8 and 255) - g; val z = (c and 255) - b; val far = x * x * 2 + y * y * 4 + z * z; if (far < least) { least = far; best = i } }; return best }

    /** Cuts the colours that are there in two halves again and again, always where they differ most. */
    private fun colors(pixels: IntArray): IntArray {
        val counts = IntArray(32768); for (c in pixels) counts[key(c)]++; val all = counts.indices.filter { counts[it] > 0 }.toMutableList()
        class Heap(val keys: List<Int>) { val count = keys.sumOf { counts[it].toLong() }; val spread = (0..2).map { w -> keys.maxOf { part(it, w) } - keys.minOf { part(it, w) } }; val which = spread.indices.maxBy { spread[it] }; val worth = if (keys.size < 2) 0L else spread[which] * count }
        val heaps = arrayListOf(Heap(all)); while (heaps.size < 256) { val heap = heaps.maxBy { it.worth }; if (heap.worth == 0L) break; val sorted = heap.keys.sortedBy { part(it, heap.which) }; var half = heap.count / 2; var at = 0; while (at < sorted.size - 2 && half - counts[sorted[at]] > 0) half -= counts[sorted[at++]]; heaps -= heap; heaps += Heap(sorted.subList(0, at + 1)); heaps += Heap(sorted.subList(at + 1, sorted.size)) }
        return IntArray(heaps.size) { i -> val heap = heaps[i]; fun mean(w: Int) = (heap.keys.sumOf { part(it, w).toLong() * counts[it] } / heap.count).toInt()
            (mean(0) shl 16) or (mean(1) shl 8) or mean(2) }
    }

    /** The packing that GIF asks for (LZW): rows that came before get a number of their own. */
    private fun pack(spots: ByteArray) {
        out.write(8); val block = ByteArray(255); var filled = 0; var bits = 0; var have = 0
        fun put(value: Int, size: Int) { bits = bits or (value shl have); have += size; while (have >= 8) { block[filled++] = bits.toByte(); bits = bits ushr 8; have -= 8; if (filled == 255) { out.write(255); out.write(block); filled = 0 } } }
        val table = HashMap<Int, Int>(8192); var size = 9; var next = 258; put(256, size); var now = spots[0].toInt() and 255
        for (i in 1 until spots.size) { val spot = spots[i].toInt() and 255; val row = now shl 8 or spot; val number = table[row]; if (number != null) { now = number; continue }
            put(now, size); if (next < 4096) { table[row] = next; if (next == 1 shl size && size < 12) size++; next++ } else { put(256, size); table.clear(); size = 9; next = 258 }; now = spot }
        put(now, size); put(257, size); if (have > 0) put(0, 8 - have); if (filled > 0) { out.write(filled); out.write(block, 0, filled) }; out.write(0)
    }
    override fun close() { out.write(0x3B); out.close() }
}
