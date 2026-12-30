package org.yiuos.documents

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.yiuos.shared.Speaker
import org.yiuos.shared.Speech

/** Reads a document aloud, sentence by sentence, with the voices on the phone. */
class Aloud(private val speaker: Speaker, private val scope: CoroutineScope, private val options: () -> Options, private val say: (String) -> Unit) {
    var on by mutableStateOf(false); private set
    var path by mutableStateOf(""); private set
    var title by mutableStateOf(""); private set
    var piece by mutableIntStateOf(0); private set
    /** The letters of the piece that are read now. */ var part by mutableStateOf(IntRange.EMPTY); private set
    private var doc: Doc? = null; private var parts = emptyList<IntRange>(); private var at = 0; private var voices: List<Speech>? = null; private var turn = 0

    fun start(path: String, doc: Doc, from: Int, title: String = "") {
        stop(); val mine = ++turn; this.path = path; this.title = title; this.doc = doc; on = true
        scope.launch { if (voices.isNullOrEmpty()) voices = speaker.voices(); if (mine != turn) return@launch; if (voices.isNullOrEmpty()) { stop(); say("There is no voice on this phone yet. Settings, Text-to-speech") } else go(from) }
    }
    fun stop() { turn++; on = false; part = IntRange.EMPTY; speaker.stop() }
    /** Goes on with the same sentence, for example with another speed. */
    fun again() { if (on) { turn++; speaker.stop(); next() } }
    private fun go(from: Int) { val doc = doc ?: return; var i = from; while (i < doc.pieces.size && sentences(doc.pieces[i].words).isEmpty()) i++; if (i >= doc.pieces.size || i > from && options().chapter && doc.chapterOf(i) != doc.chapterOf(from)) return stop(); piece = i; parts = sentences(doc.pieces[i].words); at = 0; next() }
    private fun next() {
        val doc = doc ?: return; if (at >= parts.size) { val now = piece; if (now + 1 < doc.pieces.size && options().chapter && doc.chapterOf(now + 1) != doc.chapterOf(now)) return stop(); return go(now + 1) }
        part = parts[at]; val mine = turn; val text = doc.pieces[piece].words.substring(part); val language = if (text.count { it in '\u0370'..'\u03FF' || it in '\u1F00'..'\u1FFF' } > text.count { it.isLetter() } / 3) "el" else "en"; val all = voices.orEmpty(); val own = options().voice
        val voice = all.find { it.id == own && it.language == language } ?: all.find { it.language == language } ?: all.firstOrNull(); speaker.say(text, voice?.id, options().speed) { scope.launch { if (mine == turn && on) { at++; next() } } }
    }
    companion object {
        /** Where the sentences are, without the spaces between them. */
        fun sentences(text: String): List<IntRange> = buildList { var from = 0; fun add(to: Int) { var a = from; var b = to; while (a < b && text[a].isWhitespace()) a++; while (b > a && text[b - 1].isWhitespace()) b--; if (text.substring(a, b).any { it.isLetterOrDigit() }) add(a until b); from = to }; for (m in Regex("[.!?;·…]+[\"”»)]*\\s+|\\n+").findAll(text)) if (m.range.last + 1 - from > 3) add(m.range.last + 1); add(text.length) }
    }
}
