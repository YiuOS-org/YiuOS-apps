package org.yiuos.gallery

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import java.nio.FloatBuffer
import kotlin.math.exp
import kotlin.math.sqrt

/** Runs the three small models of the OpenCV Zoo on the phone: one finds faces, one knows them again, one names things. */
class Brain(private val assets: AssetManager) {
    private val sessions = HashMap<String, OrtSession>(); private val env by lazy { OrtEnvironment.getEnvironment() }
    private fun session(name: String) = sessions.getOrPut(name) { env.createSession(assets.open("$name.onnx").use { it.readBytes() }, OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }) }
    /** Gives the memory back. */ @Synchronized fun rest() { sessions.values.forEach(OrtSession::close); sessions.clear() }

    /** The three colours one after the other, as the models want them. */
    private fun numbers(picture: Bitmap, blueFirst: Boolean, change: (Int, Float) -> Float = { _, v -> v }): FloatBuffer {
        val n = picture.width * picture.height; val pixels = IntArray(n); picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height); val out = FloatArray(n * 3)
        for (place in 0..2) { val shift = if (blueFirst) place * 8 else 16 - place * 8; for (i in 0 until n) out[place * n + i] = change(place, (pixels[i] shr shift and 255).toFloat()) }; return FloatBuffer.wrap(out)
    }
    private fun <T> run(name: String, input: FloatBuffer, wide: Int, high: Int, read: (OrtSession.Result) -> T): T { val session = session(name); return OnnxTensor.createTensor(env, input, longArrayOf(1, 3, high.toLong(), wide.toLong())).use { tensor -> session.run(mapOf(session.inputNames.first() to tensor)).use(read) } }
    private fun floats(value: ai.onnxruntime.OnnxValue) = (value as OnnxTensor).floatBuffer.let { FloatArray(it.remaining()).also(it::get) }

    @Synchronized fun things(picture: Bitmap): List<String> {
        val scale = 256f / minOf(picture.width, picture.height); val small = createBitmap(224, 224); Canvas(small).drawBitmap(picture, Matrix().apply { postTranslate(-picture.width / 2f, -picture.height / 2f); postScale(scale, scale); postTranslate(112f, 112f) }, Paint(Paint.FILTER_BITMAP_FLAG))
        return Things.read(run("name", numbers(small, false) { place, v -> (v / 255 - MEAN[place]) / SPREAD[place] }, 224, 224) { floats(it[0]) })
    }

    /** Finds faces and what makes each one special. Very small ones are left out, they look too much alike. */
    @Synchronized fun faces(photo: String, picture: Bitmap): List<Face> = find(picture).filter { minOf(it.box[2], it.box[3]) > 28 }.map { found ->
        val scale = scale(picture); val (a, b, c, d) = Faces.straight(FloatArray(10) { found.points[it] / scale }).toList(); val straight = createBitmap(112, 112); Canvas(straight).drawBitmap(picture, Matrix().apply { setValues(floatArrayOf(a, -b, c, b, a, d, 0f, 0f, 1f)) }, Paint(Paint.FILTER_BITMAP_FLAG))
        val sign = run("know", numbers(straight, false), 112, 112) { floats(it[0]) }; val long = sqrt(sign.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-6f); for (i in sign.indices) sign[i] /= long
        Face(photo, box(found, picture), sign)
    }
    /** Only where faces are, small ones too. */ @Synchronized fun boxes(picture: Bitmap): List<Box> = find(picture).map { box(it, picture) }
    private fun scale(picture: Bitmap) = minOf(640f / picture.width, 640f / picture.height)
    private fun box(found: Faces.Found, picture: Bitmap): Box { val w = picture.width * scale(picture); val h = picture.height * scale(picture); return Box((found.box[0] / w).coerceIn(0f, 1f), (found.box[1] / h).coerceIn(0f, 1f), ((found.box[0] + found.box[2]) / w).coerceIn(0f, 1f), ((found.box[1] + found.box[3]) / h).coerceIn(0f, 1f)) }
    private fun find(picture: Bitmap): List<Faces.Found> {
        val scale = scale(picture); val sheet = createBitmap(640, 640); Canvas(sheet).apply { drawColor(android.graphics.Color.BLACK); drawBitmap(picture, Matrix().apply { postScale(scale, scale) }, Paint(Paint.FILTER_BITMAP_FLAG)) }
        val out = run("find", numbers(sheet, true), 640, 640) { all -> Faces.STEPS.associateWith { step -> listOf("cls", "obj", "bbox", "kps").map { floats(all.get("${it}_$step").get()) } } }
        return Faces.read(out)
    }
    private companion object { val MEAN = floatArrayOf(.485f, .456f, .406f); val SPREAD = floatArrayOf(.229f, .224f, .225f) }
}

/** Turns the 1000 names that the model knows into the few that people search for. */
object Things {
    private val groups: Map<String, List<Int>> = mapOf(
        "Sea" to listOf(460, 525, 536, 718, 973, 977, 978, 976), "Boat" to listOf(403, 472, 484, 510, 536, 554, 576, 625, 628, 724, 780, 814, 871, 914, 449), "Lake" to listOf(975), "Mountain" to listOf(970, 972, 979, 980, 672, 671), "Snow" to listOf(537, 795, 796, 802, 803, 450, 970), "Flower" to listOf(984, 985, 986, 738, 883),
        "Dog" to (151..268).toList(), "Cat" to (281..285).toList(), "Bird" to (7..24) + (80..100) + (127..146), "Animal" to (0..397).toList(), "Horse" to listOf(339, 603), "Fish" to (0..6) + (389..397), "Insect" to (300..326).toList(),
        "Food" to (924..969) + listOf(415, 509, 532, 762, 923, 567, 809, 987), "Drink" to listOf(440, 441, 503, 504, 505, 572, 737, 898, 901, 907, 966, 967, 968, 969), "Cake" to listOf(927, 960, 415, 470), "Pizza" to listOf(963), "Coffee" to listOf(504, 505, 550, 967),
        "Car" to listOf(407, 436, 468, 479, 511, 609, 627, 656, 661, 717, 734, 751, 817, 864, 475, 581, 705), "Bus" to listOf(654, 779, 874), "Bike" to listOf(444, 671, 870, 880), "Motorbike" to listOf(665, 670), "Train" to listOf(466, 547, 565, 705, 820, 829), "Plane" to listOf(404, 895, 908), "Building" to listOf(425, 449, 483, 497, 498, 500, 538, 660, 663, 668, 682, 698, 706, 743, 832, 873, 900, 915, 442, 437, 853, 858), "Church" to listOf(406, 442, 497, 663, 668), "Bridge" to listOf(821, 839, 888), "Street" to listOf(829, 919, 920, 704, 640),
        "Screen" to listOf(527, 590, 620, 664, 681, 782, 851, 916), "Paper" to listOf(549, 916, 917, 918, 921, 922, 692, 446), "Book" to listOf(453, 454, 624, 917, 921), "Toy" to listOf(850, 865, 611, 417), "Music" to listOf(401, 402, 420, 432, 486, 541, 546, 558, 566, 579, 594, 641, 642, 683, 684, 687, 699, 776, 822, 875, 881, 889, 819), "Sport" to listOf(416, 422, 429, 430, 522, 560, 574, 602, 610, 702, 722, 736, 746, 747, 752, 768, 781, 795, 805, 852, 890, 981), "Garden" to listOf(410, 448, 580, 716, 738, 706, 562, 621), "Mushroom" to listOf(947) + (991..997), "Wedding" to listOf(578, 689, 982),
    )
    fun read(scores: FloatArray): List<String> { val most = scores.max(); val all = FloatArray(scores.size) { exp(scores[it] - most) }; val sum = all.sum(); return groups.map { (name, which) -> name to which.sumOf { (all[it] / sum).toDouble() } }.filter { it.second > .35 }.sortedByDescending { it.second }.map { it.first } }
}
