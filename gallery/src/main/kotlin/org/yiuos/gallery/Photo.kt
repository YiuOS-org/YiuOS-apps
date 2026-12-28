package org.yiuos.gallery

import android.graphics.Color
import org.yiuos.shared.plain
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** A photo or a video. [at] is when it was taken, [length] is for videos. */
data class Photo(val path: String, val at: Long, val size: Long, val width: Int = 0, val height: Int = 0, val video: Boolean = false, val length: Long = 0, val id: Long = 0) {
    val name get() = path.substringAfterLast('/')
    val folder get() = path.substringBeforeLast('/')
    val album get() = folder.substringAfterLast('/')
    val ending get() = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val shot get() = plain(album).contains("screenshot") || plain(name).startsWith("screenshot")
    /** Can be written again after a change. */ val editable get() = !video && ending in setOf("jpg", "jpeg", "png", "webp", "heic", "heif")
}

/** What the phone saw when it looked through a photo. */
data class Seen(val town: String = "", val color: String = "", val things: List<String> = emptyList(), val hash: Long = 0, val sharp: Float = 0f)

data class Day(val date: LocalDate, val town: String, val photos: List<Photo>)
data class Memory(val name: String, val photos: List<Photo>)
enum class Mess { Same, Soft, Big, Shots }

/** Looks at the pixels of a small copy. */
object Look {
    /** Below this a photo is not sharp anywhere. */ const val SOFT = 14f
    private fun gray(c: Int) = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000

    /** The colour of most of it. Empty when it has none. */
    fun color(pixels: IntArray): String {
        val sums = FloatArray(4); val hsv = FloatArray(3)
        for (c in pixels) { Color.colorToHSV(c, hsv); if (hsv[1] < .18f || hsv[2] < .15f) continue; val h = hsv[0]; sums[if (h < 70 || h >= 335) 0 else if (h < 172) 1 else if (h < 252) 2 else 3] += hsv[1] * hsv[2] }
        val best = sums.indices.maxBy { sums[it] }; return if (sums[best] < pixels.size * .07f) "" else COLORS[best]
    }
    val COLORS = listOf("Orange", "Green", "Blue", "Purple")

    fun dark(pixels: IntArray) = pixels.sumOf { gray(it).toLong() } / pixels.size.coerceAtLeast(1) < 45

    /** How strong the edges are in the sharpest part, so that a soft background does not count. */
    fun sharp(pixels: IntArray, w: Int, h: Int): Float {
        val sides = 6; var best = 0f
        for (ty in 0 until sides) for (tx in 0 until sides) {
            var sum = 0L; var squares = 0L; var count = 0
            for (y in maxOf(1, ty * h / sides) until minOf(h - 1, (ty + 1) * h / sides)) for (x in maxOf(1, tx * w / sides) until minOf(w - 1, (tx + 1) * w / sides)) { val i = y * w + x; val v = 4 * gray(pixels[i]) - gray(pixels[i - 1]) - gray(pixels[i + 1]) - gray(pixels[i - w]) - gray(pixels[i + w]); sum += v; squares += (v * v).toLong(); count++ }
            if (count > 0) { val mean = sum.toFloat() / count; best = maxOf(best, squares.toFloat() / count - mean * mean) }
        }
        return best
    }

    /** 64 yes or no answers: is this spot brighter than the one on its right. Photos that look alike have nearly the same. */
    fun hash(pixels: IntArray, w: Int, h: Int): Long {
        val cells = Array(8) { y -> IntArray(9) { x -> var sum = 0L; var count = 0; for (yy in y * h / 8 until ((y + 1) * h / 8).coerceAtLeast(y * h / 8 + 1)) for (xx in x * w / 9 until ((x + 1) * w / 9).coerceAtLeast(x * w / 9 + 1)) { sum += gray(pixels[yy.coerceAtMost(h - 1) * w + xx.coerceAtMost(w - 1)]); count++ }; (sum * 4 / count).toInt() } }
        var out = 0L; for (y in 0..7) for (x in 0..7) out = out shl 1 or (if (cells[y][x] > cells[y][x + 1]) 1L else 0L); return out
    }
    fun apart(a: Long, b: Long) = java.lang.Long.bitCount(a xor b)
}

/** Puts photos in order. */
object Sort {
    /** Whether an app that asks for [types] takes this [kind] of file. */
    fun fits(types: List<String>, kind: String, video: Boolean) = types.isEmpty() || types.any { if (it.startsWith("vnd.android.cursor.dir")) it.endsWith("/video") == video else it == "*/*" || it == kind || it.endsWith("/*") && kind.startsWith(it.dropLast(1)) }
    private val month = DateTimeFormatter.ofPattern("MMMM", Locale.UK); private val whole = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.UK); private val near = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK); private val far = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.UK)
    fun day(at: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    fun say(date: LocalDate, today: LocalDate): String = when { date == today -> "Today"; date == today.minusDays(1) -> "Yesterday"; date.year == today.year -> near.format(date); else -> far.format(date) }
    fun month(date: LocalDate): String = whole.format(date)
    private fun most(words: List<String>) = words.filter { it.isNotEmpty() }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key.orEmpty()

    fun days(photos: List<Photo>, seen: Map<String, Seen>, zone: ZoneId, byDay: Boolean = true): List<Day> = photos.sortedByDescending { it.at }.groupBy { day(it.at, zone).let { date -> if (byDay) date else date.withDayOfMonth(1) } }.map { (date, all) -> Day(date, most(all.map { seen[it.path]?.town.orEmpty() }), all) }

    /** Of photos made right after each other that look alike, only the best one. */
    private fun single(photos: List<Photo>, seen: Map<String, Seen>) = alike(photos, seen).let { groups -> val gone = groups.flatMap { it.drop(1) }.map { it.path }.toSet(); photos.filter { it.path !in gone } }
    /** Groups of photos that are almost the same, the sharpest first. */
    fun alike(photos: List<Photo>, seen: Map<String, Seen>): List<List<Photo>> {
        val out = ArrayList<List<Photo>>(); var now = ArrayList<Photo>()
        fun end() { if (now.size > 1) out += now.sortedWith(compareByDescending<Photo> { seen[it.path]?.sharp ?: 0f }.thenByDescending { it.size }); now = ArrayList() }
        for (photo in photos.filter { !it.video && !it.shot && it.path in seen }.sortedBy { it.at }) { val last = now.lastOrNull(); if (last != null && (photo.at - last.at > 600_000 || now.none { Look.apart(seen.getValue(it.path).hash, seen.getValue(photo.path).hash) <= 6 })) end(); now += photo }
        end(); return out
    }

    fun memories(photos: List<Photo>, seen: Map<String, Seen>, liked: Set<String>, today: LocalDate, zone: ZoneId): List<Memory> {
        val own = photos.filter { !it.shot }; val out = ArrayList<Memory>(); val byDay = own.groupBy { day(it.at, zone) }
        for (years in 1..15) { val then = today.minusYears(years.toLong()); val all = single((-2L..2L).flatMap { byDay[then.plusDays(it)].orEmpty() }, seen); if (all.size >= 3) { out += Memory(if (years == 1) "One year ago" else "$years years ago", all.sortedBy { it.at }); if (out.size == 2) break } }
        for (back in 0L..1L) { val first = today.withDayOfMonth(1).minusMonths(back); val all = single(own.filter { !it.video && day(it.at, zone).let { d -> d >= first && d < first.plusMonths(1) } }, seen); if (all.size >= 8) { out += Memory("Best of ${month.format(first)}", all.sortedWith(compareByDescending<Photo> { it.path in liked }.thenByDescending { seen[it.path]?.sharp ?: 0f }).take(32)); break } }
        val home = most(seen.values.map { it.town }); val trips = own.filter { val town = seen[it.path]?.town.orEmpty(); town.isNotEmpty() && town != home }.groupBy { seen.getValue(it.path).town to java.time.YearMonth.from(day(it.at, zone)) }
        trips.entries.filter { it.value.size >= 10 }.sortedByDescending { it.key.second }.take(3).forEach { (key, all) -> out += Memory(key.first, single(all, seen).sortedBy { it.at }) }
        return out
    }

    fun find(photos: List<Photo>, words: String, color: String, seen: Map<String, Seen>, liked: Set<String>, people: Map<String, List<String>>, zone: ZoneId): List<Photo> {
        val asked = plain(words).split(' ', ',').filter { it.isNotEmpty() }; if (asked.isEmpty() && color.isEmpty()) return emptyList()
        return photos.filter { photo ->
            val saw = seen[photo.path]; if (color.isNotEmpty() && saw?.color != color) return@filter false; if (asked.isEmpty()) return@filter true
            val date = day(photo.at, zone); val about = plain(buildString { append(photo.album, ' ', photo.name, ' ', month.format(date), ' ', date.year, ' ', saw?.town, ' ', saw?.color, ' '); saw?.things?.forEach { append(it, ' ') }; people[photo.path]?.forEach { append(it, ' ') }; append(if (photo.video) "video film" else "photo picture"); if (photo.shot) append(" screenshot"); if (photo.path in liked) append(" favourite favorite") })
            val parts = about.split(' ', '_', '-', '.')
            // "dogs" finds a dog too.
            asked.all { word -> parts.any { it.startsWith(word) } || word.length > 3 && word.endsWith("s") && parts.any { it == word.dropLast(1) } || word.length > 4 && word in about }
        }.sortedByDescending { it.at }
    }

    /** Others that look like this one, the nearest first. */
    fun like(one: Photo, photos: List<Photo>, seen: Map<String, Seen>, people: Map<String, List<String>>): List<Photo> {
        val mine = seen[one.path] ?: return emptyList(); val names = people[one.path].orEmpty()
        return photos.mapNotNull { other -> val saw = seen[other.path] ?: return@mapNotNull null; if (other.path == one.path) return@mapNotNull null
            val points = saw.things.count { it in mine.things } * 3 + people[other.path].orEmpty().count { it in names } * 4 + (if (saw.color.isNotEmpty() && saw.color == mine.color) 1 else 0) + (if (saw.town.isNotEmpty() && saw.town == mine.town) 1 else 0) + (24 - Look.apart(saw.hash, mine.hash)).coerceAtLeast(0) / 4
            if (points >= 3) other to points else null
        }.sortedWith(compareByDescending<Pair<Photo, Int>> { it.second }.thenBy { abs(it.first.at - one.at) }).take(60).map { it.first }
    }

    /** What could go. Favourites and the best photo of each group are never in it. */
    fun mess(photos: List<Photo>, seen: Map<String, Seen>, liked: Set<String>, now: Long): Map<Mess, List<Photo>> {
        val same = alike(photos, seen).flatMap { it.drop(1) }.filter { it.path !in liked }; val taken = same.map { it.path }.toSet()
        return mapOf(
            Mess.Same to same, Mess.Soft to photos.filter { !it.video && !it.shot && it.path !in liked && it.path !in taken && (seen[it.path]?.sharp ?: Float.MAX_VALUE) < Look.SOFT },
            Mess.Big to photos.filter { it.video && it.size > 100_000_000 && it.path !in liked }.sortedByDescending { it.size }, Mess.Shots to photos.filter { it.shot && !it.video && it.path !in liked && now - it.at > 30 * 86_400_000L },
        )
    }
}
