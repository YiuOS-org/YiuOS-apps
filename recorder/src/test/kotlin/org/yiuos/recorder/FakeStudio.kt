package org.yiuos.recorder

import org.yiuos.shared.*
import java.io.File

/** A recording studio of paper: files hold text instead of sound. */
class FakeStudio : Studio {
    val done = ArrayList<String>(); var listener: Listener? = null; var broken = false; var lines = listOf(Line(0, 2000, "Καλημέρα."), Line(2000, 4000, "Light is a wave.")); var hold = false
    lateinit var part: File
    val mic = object : Mic { override var paused = false; override var skip = true; override fun stop() { done += "stop" } }
    override fun mic(part: File, options: Options, tell: Listener): Mic { listener = tell; this.part = part; part.writeText("sound"); mic.paused = false; mic.skip = options.skip; done += "mic ${options.quality} ${options.use}"; return mic }
    override fun finish(part: File, to: File) { if (broken) throw java.io.IOException(); part.renameTo(to) }
    override fun make(pieces: List<Piece>, to: File, quality: Quality?) { if (broken) throw java.io.IOException(); done += "make ${pieces.map { it.part }} ${quality ?: "copy"} ${to.name.substringAfterLast('.')}"; to.writeText(pieces.joinToString("+") { it.file.name }) }
    override fun length(file: File) = 5000L
    override fun levels(file: File, length: Long) = ByteArray((length / 100).toInt()) { 50 }
    class Machine : Player { var file: File? = null; var on = false; override var at = 0L; var rate = 1f; var louder = false; var end: () -> Unit = {}
        override fun open(file: File, end: () -> Unit): Boolean { this.file = file; this.end = end; at = 0; return true }
        override fun play() { on = true }; override fun pause() { on = false }; override fun seek(to: Long) { at = to }; override fun speed(to: Float) { rate = to }; override fun loud(on: Boolean) { louder = on }; override fun close() { file = null; on = false } }
    val machine = Machine(); override fun player() = machine
    override val ear = object : Ear {
        override fun write(file: File, length: Long, levels: ByteArray, language: String, tell: (List<Line>, Float, String) -> Unit): Boolean { done += "hear $language"; tell(lines.take(1), .5f, "el"); if (hold) return false; tell(lines, 1f, "el"); return true }
        override fun stop() { done += "ear stop" }
    }
    override val speaker = Mouth(); inner class Mouth : Speaker {
        var all = listOf(Speech("el-1", "Greek (Greece)", "el"), Speech("en-1", "English (United Kingdom)", "en")); override val from = "eSpeak"
        override suspend fun voices() = all
        override fun say(text: String, voice: String?, speed: Float, done: () -> Unit) { this@FakeStudio.done += "say $text $voice $speed" }
        override suspend fun write(text: String, voice: String?, speed: Float, folder: File) = listOf(File(folder, "say 0.wav").apply { writeText(text) })
        override fun stop() { this@FakeStudio.done += "hush" }
    }
}
