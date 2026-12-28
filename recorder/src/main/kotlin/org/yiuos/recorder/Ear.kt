package org.yiuos.recorder

import android.content.res.AssetManager
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** whisper.cpp, see src/main/cpp. */
object Whisper {
    init { System.loadLibrary("ear") }
    @JvmStatic external fun openInside(assets: AssetManager, name: String): Long
    @JvmStatic external fun openFile(path: String): Long
    @JvmStatic external fun hear(at: Long, sound: FloatArray, language: String, threads: Int): ByteArray?
    @JvmStatic external fun stop(at: Long)
    @JvmStatic external fun close(at: Long)
}

/** Writes down what is said. Nothing leaves the phone. */
interface Ear {
    /** [tell] gets the lines until now, how far it is and the language. Returns false when it was stopped. */
    fun write(file: File, length: Long, levels: ByteArray, language: String, tell: (List<Line>, Float, String) -> Unit): Boolean
    fun stop()
}

class PhoneEar(private val assets: AssetManager, private val better: File) : Ear {
    @Volatile private var at = 0L
    @Volatile private var over = false
    override fun stop() { over = true; synchronized(this) { if (at != 0L) Whisper.stop(at) } }

    override fun write(file: File, length: Long, levels: ByteArray, language: String, tell: (List<Line>, Float, String) -> Unit): Boolean {
        over = false
        val ear = (if (better.exists()) Whisper.openFile(better.path) else 0L).let { if (it == 0L) Whisper.openInside(assets, "ear.bin") else it }; if (ear == 0L) throw IOException("the phone has too little memory")
        synchronized(this) { at = ear }
        try {
            // More threads than fast cores make it slower, and one core stays free for everything else.
            val threads = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 4); var spoken = language; val lines = ArrayList<Line>()
            for (part in Levels.parts(levels, length)) {
                if (over) return false
                val steps = (part.first / Levels.STEP).toInt() until minOf(levels.size, (part.last / Levels.STEP).toInt())
                if (levels.isEmpty() || steps.any { levels[it] > 22 }) {
                    val sound = FloatArray(((part.last - part.first) * 16).toInt() + 16_000); var have = 0
                    Media.read(file, part, 16_000, 1) { some, count -> val size = minOf(count, sound.size - have); for (i in 0 until size) sound[have + i] = some[i] / 32768f; have += size; !over }
                    val told = Whisper.hear(ear, sound.copyOf(maxOf(have, 17_600)), spoken, threads)?.decodeToString() ?: return false
                    val rows = told.split('\n'); if (spoken == "auto") spoken = rows[0]
                    rows.drop(1).mapNotNullTo(lines) { row -> val words = row.split(' ', limit = 3); if (words.size < 3) null else Line(part.first + words[0].toLong(), minOf(part.first + words[1].toLong(), length), words[2]) }
                }
                tell(Words.clean(lines), if (length == 0L) 1f else part.last.toFloat() / length, spoken)
            }
            return !over
        } finally { synchronized(this) { at = 0 }; Whisper.close(ear) }
    }

    companion object {
        /** The larger model of whisper.cpp. It is added as a file, because Recorder cannot go online. */
        const val BETTER = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small-q5_1.bin"
        const val BETTER_SHA = "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb"
        fun sum(file: File): String { val all = MessageDigest.getInstance("SHA-256"); file.inputStream().use { val part = ByteArray(1 shl 16); while (true) { val count = it.read(part); if (count < 0) break; all.update(part, 0, count) } }; return all.digest().joinToString("") { "%02x".format(it) } }
    }
}
