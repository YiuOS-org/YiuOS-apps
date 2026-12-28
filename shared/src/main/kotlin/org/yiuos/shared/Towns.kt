package org.yiuos.shared

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sqrt

/** The names of 160,000 places from GeoNames, kept on the phone, so that no service learns where a photo was taken or where you are. Made by gallery/tools/towns.py. An app that uses it adds the folder shared/towns to its assets. */
class Towns(private val open: () -> InputStream) {
    private class All(val lat: ShortArray, val lon: ShortArray, val size: ByteArray, val names: ByteArray, val starts: IntArray)
    private val all by lazy { val bytes = GZIPInputStream(open()).use { it.readBytes() }; val from = DataInputStream(ByteArrayInputStream(bytes)); val count = from.readInt(); val lat = ShortArray(count); val lon = ShortArray(count); val size = ByteArray(count); for (i in 0 until count) { lat[i] = from.readShort(); lon[i] = from.readShort(); size[i] = from.readByte() }; val names = bytes.copyOfRange(4 + count * 5, bytes.size); val starts = IntArray(count + 1); var at = 1; names.forEachIndexed { i, b -> if (b == '\n'.code.toByte()) starts[at++] = i + 1 }; starts[count] = names.size + 1; All(lat, lon, size, names, starts) }

    /** The town it is in, or the nearest one. A large city reaches further than a village. Empty when nothing is near. */
    fun near(lat: Double, lon: Double): String {
        if (lat == 0.0 && lon == 0.0 || lat !in -90.0..90.0 || lon !in -180.0..180.0) return ""
        val low = ((lat - .35) * 364).toInt(); val high = ((lat + .35) * 364).toInt(); var a = 0; var b = all.lat.size; while (a < b) { val m = (a + b) / 2; if (all.lat[m] < low) a = m + 1 else b = m }
        var best = -1; var least = Double.MAX_VALUE; val turn = cos(Math.toRadians(lat)); var i = a
        while (i < all.lat.size && all.lat[i] <= high) {
            val km = 111.2 * hypot(all.lat[i] / 364.0 - lat, (all.lon[i] / 182.0 - lon) * turn); val reach = 1 + .12 * sqrt(10.0.pow((all.size[i].toInt() and 255) / 20.0) / 100)
            if (km < 25 + reach && km / reach < least) { least = km / reach; best = i }; i++
        }
        return if (best < 0) "" else all.names.decodeToString(all.starts[best], all.starts[best + 1] - 1)
    }
}
