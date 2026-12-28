package org.yiuos.gallery

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.exp
import kotlin.math.sqrt

/** A part of a picture, from 0 to 1, or in pixels. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) { val wide get() = right - left; val high get() = bottom - top }

/** A face in a photo. [sign] is 128 numbers that are nearly the same for the same person. */
class Face(var photo: String, val box: Box, val sign: FloatArray, var id: Long = 0, var person: Long = 0)
/** [link] is the contact. */
data class Person(val id: Long, val name: String = "", val link: String = "", val hidden: Boolean = false)

/** Puts faces of the same person together. Everything stays on the phone. */
class People(faces: List<Face> = emptyList(), people: List<Person> = emptyList(), private val nots: HashSet<Pair<Long, Long>> = HashSet()) {
    val faces = ArrayList(faces); val people = people.associateBy { it.id }.toMutableMap(); private val sums = HashMap<Long, FloatArray>()
    private var next = maxOf(people.maxOfOrNull { it.id } ?: 0, 0) + 1; private var nextFace = maxOf(faces.maxOfOrNull { it.id } ?: 0, 0) + 1
    init { this.faces.forEach { put(it, it.person) } }

    private fun put(face: Face, person: Long) { face.person = person; val sum = sums.getOrPut(person) { FloatArray(face.sign.size) }; for (i in sum.indices) sum[i] += face.sign[i] }
    private fun take(face: Face) { val sum = sums[face.person] ?: return; for (i in sum.indices) sum[i] -= face.sign[i]; if (faces.none { it !== face && it.person == face.person }) sums -= face.person }
    private fun alike(face: Face, sum: FloatArray): Float { var dot = 0f; var long = 0f; for (i in sum.indices) { dot += sum[i] * face.sign[i]; long += sum[i] * sum[i] }; return if (long > 0) dot / sqrt(long) else 0f }
    private fun best(face: Face): Long = sums.entries.filter { (face.id to it.key) !in nots }.map { it.key to alike(face, it.value) }.maxByOrNull { it.second }?.takeIf { it.second > SAME }?.first ?: next++.also { people[it] = Person(it) }

    fun add(face: Face): Face { face.id = nextFace++; put(face, best(face)); faces += face; return face }
    /** This is somebody else. */
    fun not(face: Face) { nots += face.id to face.person; take(face); put(face, best(face)); tidy() }
    /** Two groups are the same person. */
    fun join(keep: Long, other: Long) {
        if (keep == other) return; val a = people[keep] ?: return; val b = people[other] ?: return
        nots.removeAll { it.second == other || it.second == keep && faces.any { face -> face.id == it.first && face.person == other } }; faces.filter { it.person == other }.forEach { put(it, keep) }; sums -= other; people -= other; if (a.name.isEmpty()) people[keep] = a.copy(name = b.name, link = b.link)
    }
    fun name(person: Long, name: String, link: String = people[person]?.link.orEmpty()) { people[person]?.let { people[person] = it.copy(name = name, link = link) } }
    fun hide(person: Long, hidden: Boolean) { people[person]?.let { people[person] = it.copy(hidden = hidden) } }
    fun gone(photos: Set<String>) { val away = faces.filter { it.photo in photos }; away.forEach { face -> take(face); faces -= face; nots.removeAll { it.first == face.id } }; tidy() }
    private fun tidy() { val used = faces.map { it.person }.toSet(); people.values.removeAll { it.id !in used && it.name.isEmpty() } }

    /** With a name first, then who is on most photos. */
    fun all(): List<Pair<Person, List<Face>>> = faces.groupBy { it.person }.mapNotNull { (id, all) -> people[id]?.let { it to all } }.sortedWith(compareBy<Pair<Person, List<Face>>> { it.first.name.isEmpty() }.thenByDescending { it.second.size }.thenBy { it.first.id })
    /** The names on each photo. */
    fun names(): Map<String, List<String>> = faces.groupBy { it.photo }.mapValues { (_, all) -> all.mapNotNull { people[it.person]?.name?.ifEmpty { null } }.distinct() }.filterValues { it.isNotEmpty() }

    fun json(): String = JSONObject().put("people", JSONArray(people.values.map { JSONObject().put("id", it.id).put("name", it.name).put("link", it.link).put("hidden", it.hidden) })).put("nots", JSONArray(nots.map { JSONArray(listOf(it.first, it.second)) })).toString()
    companion object {
        /** Measured with 413 photos of 150 people: at this limit nobody was put with somebody else. */ const val SAME = .5f
        fun from(json: String, faces: List<Face>): People { val all = JSONObject(json); val people = all.getJSONArray("people").let { rows -> List(rows.length()) { rows.getJSONObject(it).run { Person(getLong("id"), getString("name"), getString("link"), getBoolean("hidden")) } } }; val nots = all.getJSONArray("nots").let { rows -> (0 until rows.length()).mapTo(HashSet()) { rows.getJSONArray(it).run { getLong(0) to getLong(1) } } }; val known = people.map { it.id }.toSet(); return People(faces, people + faces.map { it.person }.toSet().filter { it !in known }.map { Person(it) }, nots) }
    }
}

/** Understands what the models of the OpenCV Zoo say. */
object Faces {
    val STEPS = listOf(8, 16, 32)
    /** Where eyes, nose and mouth have to be in the 112 by 112 picture that the second model wants. */ val GOAL = floatArrayOf(38.2946f, 51.6963f, 73.5318f, 51.5014f, 56.0252f, 71.7366f, 41.5493f, 92.3655f, 70.7299f, 92.2041f)
    /** [points] are the eyes, the nose and the ends of the mouth, as x and y. */ class Found(val score: Float, val box: FloatArray, val points: FloatArray)

    /** For each step: is it a face, is there anything, the box, and the points. Gives what is really there, in pixels of the 640 by 640 picture. */
    fun read(out: Map<Int, List<FloatArray>>, limit: Float = .7f): List<Found> {
        val all = ArrayList<Found>()
        for ((step, answers) in out) { val (face, sure, box, points) = answers; val side = 640 / step
            for (i in face.indices) { val score = sqrt(face[i].coerceIn(0f, 1f) * sure[i].coerceIn(0f, 1f)); if (score < limit) continue; val x = i % side; val y = i / side; val w = exp(box[i * 4 + 2]) * step; val h = exp(box[i * 4 + 3]) * step
                all += Found(score, floatArrayOf((x + box[i * 4]) * step - w / 2, (y + box[i * 4 + 1]) * step - h / 2, w, h), FloatArray(10) { (points[i * 10 + it] + if (it % 2 == 0) x else y) * step }) } }
        val kept = ArrayList<Found>(); for (one in all.sortedByDescending { it.score }) if (kept.none { over(it.box, one.box) > .3f }) kept += one; return kept
    }
    private fun over(a: FloatArray, b: FloatArray): Float { val w = minOf(a[0] + a[2], b[0] + b[2]) - maxOf(a[0], b[0]); val h = minOf(a[1] + a[3], b[1] + b[3]) - maxOf(a[1], b[1]); if (w <= 0 || h <= 0) return 0f; return w * h / (a[2] * a[3] + b[2] * b[3] - w * h) }

    /** How to turn, size and move the picture so that the points come as near to [GOAL] as possible: x = a*x - b*y + c, y = b*x + a*y + d. */
    fun straight(points: FloatArray): FloatArray {
        val mx = (0..4).sumOf { points[it * 2].toDouble() } / 5; val my = (0..4).sumOf { points[it * 2 + 1].toDouble() } / 5; val gx = (0..4).sumOf { GOAL[it * 2].toDouble() } / 5; val gy = (0..4).sumOf { GOAL[it * 2 + 1].toDouble() } / 5
        var a = 0.0; var b = 0.0; var size = 0.0; for (i in 0..4) { val x = points[i * 2] - mx; val y = points[i * 2 + 1] - my; val u = GOAL[i * 2] - gx; val v = GOAL[i * 2 + 1] - gy; a += x * u + y * v; b += x * v - y * u; size += x * x + y * y }
        a /= size; b /= size; return floatArrayOf(a.toFloat(), b.toFloat(), (gx - a * mx + b * my).toFloat(), (gy - b * mx - a * my).toFloat())
    }
}
