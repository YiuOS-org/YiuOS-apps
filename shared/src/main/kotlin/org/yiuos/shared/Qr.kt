package org.yiuos.shared

import kotlin.math.abs

/** Draws text as a QR code (bytes, middle correction). True is a dark square. */
object Qr {
    private val fix = intArrayOf(10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26)
    private val blocks = intArrayOf(1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16)
    private fun raw(v: Int): Int { var n = (16 * v + 128) * v + 64; if (v >= 2) { val a = v / 7 + 2; n -= (25 * a - 10) * a - 55; if (v >= 7) n -= 36 }; return n }
    private fun room(v: Int) = raw(v) / 8 - fix[v - 1] * blocks[v - 1]
    private fun times(a: Int, b: Int): Int { var z = 0; for (i in 7 downTo 0) { z = (z shl 1) xor ((z ushr 7) * 0x11D); z = z xor (((b ushr i) and 1) * a) }; return z }

    /** Null if the text is too long. */
    fun make(text: String): Array<BooleanArray>? {
        val bytes = text.toByteArray(); val v = (1..20).firstOrNull { room(it) * 8 >= 4 + (if (it < 10) 8 else 16) + bytes.size * 8 } ?: return null
        val bits = ArrayList<Int>(); fun put(value: Int, size: Int) { for (i in size - 1 downTo 0) bits += (value ushr i) and 1 }
        put(4, 4); put(bytes.size, if (v < 10) 8 else 16); bytes.forEach { put(it.toInt() and 255, 8) }
        val most = room(v) * 8; put(0, minOf(4, most - bits.size)); put(0, (8 - bits.size % 8) % 8); var pad = 0xEC; while (bits.size < most) { put(pad, 8); pad = pad xor (0xEC xor 0x11) }
        val data = IntArray(bits.size / 8) { at -> (0 until 8).fold(0) { sum, i -> sum * 2 + bits[at * 8 + i] } }
        val all = weave(data, v); val size = v * 4 + 17
        val dark = Array(size) { BooleanArray(size) }; val fixed = Array(size) { BooleanArray(size) }
        fun set(x: Int, y: Int, on: Boolean) { dark[y][x] = on; fixed[y][x] = true }
        for (i in 0 until size) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
        for ((cx, cy) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) for (dy in -4..4) for (dx in -4..4) { val x = cx + dx; val y = cy + dy; val far = maxOf(abs(dx), abs(dy)); if (x in 0 until size && y in 0 until size) set(x, y, far != 2 && far != 4) }
        if (v > 1) { val n = v / 7 + 2; val step = (v * 8 + n * 3 + 5) / (n * 4 - 4) * 2; val at = listOf(6) + List(n - 1) { size - 7 - it * step }.reversed()
            for (i in at.indices) for (j in at.indices) if (!(i == 0 && j == 0 || i == 0 && j == n - 1 || i == n - 1 && j == 0)) for (dy in -2..2) for (dx in -2..2) set(at[i] + dx, at[j] + dy, maxOf(abs(dx), abs(dy)) != 1) }
        fun form(mask: Int) { var rem = mask; repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }; val b = ((mask shl 10) or rem) xor 0x5412; fun bit(i: Int) = (b ushr i) and 1 == 1
            for (i in 0..5) set(8, i, bit(i)); set(8, 7, bit(6)); set(8, 8, bit(7)); set(7, 8, bit(8)); for (i in 9..14) set(14 - i, 8, bit(i))
            for (i in 0..7) set(size - 1 - i, 8, bit(i)); for (i in 8..14) set(8, size - 15 + i, bit(i)); set(8, size - 8, true) }
        form(0)
        if (v >= 7) { var rem = v; repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }; val b = (v shl 12) or rem; for (i in 0..17) { val on = (b ushr i) and 1 == 1; val x = size - 11 + i % 3; set(x, i / 3, on); set(i / 3, x, on) } }
        var i = 0; var right = size - 1
        while (right >= 1) { if (right == 6) right = 5; for (vert in 0 until size) for (j in 0..1) { val x = right - j; val up = (right + 1) and 2 == 0; val y = if (up) size - 1 - vert else vert; if (!fixed[y][x] && i < all.size * 8) { dark[y][x] = (all[i ushr 3] ushr (7 - (i and 7))) and 1 == 1; i++ } }; right -= 2 }
        fun flip(mask: Int) { for (y in 0 until size) for (x in 0 until size) if (!fixed[y][x] && when (mask) { 0 -> (x + y) % 2; 1 -> y % 2; 2 -> x % 3; 3 -> (x + y) % 3; 4 -> (x / 3 + y / 2) % 2; 5 -> x * y % 2 + x * y % 3; 6 -> (x * y % 2 + x * y % 3) % 2; else -> ((x + y) % 2 + x * y % 3) % 2 } == 0) dark[y][x] = !dark[y][x] }
        val best = (0..7).minByOrNull { form(it); flip(it); val bad = bad(dark); flip(it); bad }!!
        form(best); flip(best)
        return dark
    }
    private fun weave(data: IntArray, v: Int): IntArray {
        val n = blocks[v - 1]; val ecc = fix[v - 1]; val total = raw(v) / 8; val short = n - total % n; val length = total / n
        val by = IntArray(ecc).also { it[ecc - 1] = 1 }; var root = 1; repeat(ecc) { for (j in by.indices) { by[j] = times(by[j], root); if (j + 1 < by.size) by[j] = by[j] xor by[j + 1] }; root = times(root, 2) }
        val parts = ArrayList<Pair<IntArray, IntArray>>(); var k = 0
        for (i in 0 until n) { val part = data.copyOfRange(k, k + length - ecc + if (i < short) 0 else 1); k += part.size; val rest = IntArray(ecc); for (b in part) { val f = b xor rest[0]; for (j in 0 until ecc - 1) rest[j] = rest[j + 1]; rest[ecc - 1] = 0; for (j in rest.indices) rest[j] = rest[j] xor times(by[j], f) }; parts += part to rest }
        val out = ArrayList<Int>(); for (i in 0..length - ecc) for (part in parts) if (i < part.first.size) out += part.first[i]; for (i in 0 until ecc) for (part in parts) out += part.second[i]
        return out.toIntArray()
    }
    /** How hard it is to read. Lower is better. */
    private fun bad(dark: Array<BooleanArray>): Int {
        val size = dark.size; var sum = 0
        for (turn in 0..1) for (a in 0 until size) {
            fun at(b: Int) = if (turn == 0) dark[a][b] else dark[b][a]
            var run = 1
            for (b in 1..size) { if (b < size && at(b) == at(b - 1)) run++ else { if (run >= 5) sum += run - 2; run = 1 } }
            fun like(b: Int, text: String) = text.indices.all { at(b + it) == (text[it] == '1') }
            for (b in 0..size - 11) if (like(b, "10111010000") || like(b, "00001011101")) sum += 40
        }
        for (y in 0 until size - 1) for (x in 0 until size - 1) if (dark[y][x] == dark[y][x + 1] && dark[y][x] == dark[y + 1][x] && dark[y][x] == dark[y + 1][x + 1]) sum += 3
        val on = dark.sumOf { row -> row.count { it } }; return sum + abs(on * 20 - size * size * 10) / (size * size) * 10
    }
}
