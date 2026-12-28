package org.yiuos.shared

import java.io.Closeable
import java.io.OutputStream
import java.util.Locale

/** Writes a PDF where every page is one JPEG picture. The pictures go in as they are, so nothing gets worse or larger. */
class Paper(private val out: OutputStream) : Closeable {
    private var at = 0L; private val starts = ArrayList<Long>(); private var pages = 0
    private fun put(bytes: ByteArray) { out.write(bytes); at += bytes.size }
    private fun put(text: String) = put(text.toByteArray(Charsets.ISO_8859_1))
    /** The list of pages is thing 2, and the pages come after it. */ private fun thing(number: Int, write: () -> Unit) { while (starts.size < number) starts += 0L; starts[number - 1] = at; put("$number 0 obj\n"); write(); put("\nendobj\n") }
    init { put("%PDF-1.4\n"); put(byteArrayOf(37, -30, -29, -49, -45, 10)) }

    /** [wide] and [high] are the pixels of the picture. On an A4 page, turned when the picture is wide, or on a page of its shape when [full]. */
    fun add(jpeg: ByteArray, wide: Int, high: Int, full: Boolean = false) {
        val a = if (wide > high) 842f to 595f else 595f to 842f; val by = minOf(a.first / wide, a.second / high) * if (full) 1f else .94f; val w = wide * by; val h = high * by; val (pw, ph) = if (full) w to h else a
        val first = 3 + pages * 3; pages++; fun n(value: Float) = "%.2f".format(Locale.ROOT, value)
        thing(first) { put("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${n(pw)} ${n(ph)}] /Resources << /XObject << /P ${first + 1} 0 R >> >> /Contents ${first + 2} 0 R >>") }
        thing(first + 1) { put("<< /Type /XObject /Subtype /Image /Width $wide /Height $high /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>\nstream\n"); put(jpeg); put("\nendstream") }
        val draw = "q ${n(w)} 0 0 ${n(h)} ${n((pw - w) / 2)} ${n((ph - h) / 2)} cm /P Do Q"; thing(first + 2) { put("<< /Length ${draw.length} >>\nstream\n$draw\nendstream") }
    }
    override fun close() {
        thing(1) { put("<< /Type /Catalog /Pages 2 0 R >>") }; thing(2) { put("<< /Type /Pages /Count $pages /Kids [${(0 until pages).joinToString(" ") { "${3 + it * 3} 0 R" }}] >>") }
        val list = at; put("xref\n0 ${starts.size + 1}\n0000000000 65535 f \n"); for (start in starts) put("%010d 00000 n \n".format(Locale.ROOT, start)); put("trailer\n<< /Size ${starts.size + 1} /Root 1 0 R >>\nstartxref\n$list\n%%EOF\n"); out.close()
    }
}
