package org.yiuos.recorder

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import java.util.Locale

class Speech(val id: String, val name: String, val language: String)

/** Says text with the voices that are on the phone. */
interface Speaker {
    /** Only voices that work without the internet. */
    suspend fun voices(): List<Speech>
    /** The app the voices come from. */ val from: String
    fun say(text: String, voice: String?, speed: Float, done: () -> Unit)
    /** Writes each part of the text to its own file, one after the other. */
    suspend fun write(text: String, voice: String?, speed: Float, folder: File): List<File>
    fun stop()
}

class PhoneSpeaker(private val context: Context) : Speaker {
    private var ready: CompletableDeferred<Boolean>? = null; private var tool: TextToSpeech? = null; private val waits = java.util.concurrent.ConcurrentHashMap<String, (Boolean) -> Unit>(); private var count = 0
    override var from = ""; private set

    private suspend fun open(): TextToSpeech? {
        ready?.let { if (it.await()) return tool }
        val new = CompletableDeferred<Boolean>().also { ready = it }; val search = TextToSpeech(context) { }
        // Google's voices are used only when there are no others.
        val all = search.engines; val mine = search.defaultEngine; search.shutdown(); val engine = all.find { it.name == mine && GOOGLE !in it.name } ?: all.find { GOOGLE !in it.name } ?: all.firstOrNull(); if (engine == null) { ready = null; return null }
        from = engine.label.orEmpty()
        tool = TextToSpeech(context, { new.complete(it == TextToSpeech.SUCCESS) }, engine.name); if (!new.await()) { ready = null; return null }
        return tool!!.apply { setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()); setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = Unit
            override fun onDone(id: String) { waits.remove(id)?.invoke(true) }
            @Deprecated("old") override fun onError(id: String) { waits.remove(id)?.invoke(false) }
            override fun onError(id: String, why: Int) { waits.remove(id)?.invoke(false) }
            override fun onStop(id: String, cut: Boolean) { waits.remove(id)?.invoke(false) }
        }) }
    }
    override suspend fun voices(): List<Speech> = try {
        open()?.voices.orEmpty().filter { !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
            .sortedWith(nearest<android.speech.tts.Voice>(Locale.getDefault()) { it.locale }.thenBy { -it.quality }).groupBy { it.locale }.flatMap { (locale, all) -> all.mapIndexed { i, voice -> Speech(voice.name, locale.getDisplayName(Locale.ENGLISH) + if (all.size > 1) ", ${i + 1}" else "", locale.language) } }
    } catch (_: RuntimeException) { emptyList() }

    private fun TextToSpeech.with(voice: String?, speed: Float) { voices?.find { it.name == voice }?.let { this.voice = it }; setSpeechRate(speed) }
    override fun say(text: String, voice: String?, speed: Float, done: () -> Unit) {
        val tool = tool ?: return done(); tool.with(voice, speed); val parts = split(text)
        parts.forEachIndexed { i, part -> val id = "${++count}"; waits[id] = { if (i == parts.lastIndex || !it) done() }; tool.speak(part, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, Bundle(), id) }
    }
    override suspend fun write(text: String, voice: String?, speed: Float, folder: File): List<File> {
        val tool = open() ?: return emptyList(); tool.with(voice, speed)
        return split(text).mapIndexed { i, part -> val file = File(folder, "say $i.wav"); val done = CompletableDeferred<Boolean>(); val id = "${++count}"; waits[id] = { done.complete(it) }; if (tool.synthesizeToFile(part, Bundle(), file, id) != TextToSpeech.SUCCESS || !done.await()) return emptyList(); file }
    }
    override fun stop() { tool?.stop(); waits.values.toList().also { waits.clear() }.forEach { it(false) } }

    companion object {
        private const val GOOGLE = "com.google."
        /** Android's voices take only so much at once. Split after a sentence, or at least after a word. */
        fun split(text: String, most: Int = 3000): List<String> {
            val parts = ArrayList<String>(); var left = text.trim()
            while (left.length > most) { val head = left.take(most); val at = (Regex("[.!?;·\\n]\\s").findAll(head).lastOrNull()?.range?.last ?: head.lastIndexOf(' ')).let { if (it < most / 4) most - 1 else it }; parts += left.take(at + 1).trim(); left = left.drop(at + 1).trim() }
            if (left.isNotEmpty()) parts += left; return parts.filter { it.isNotEmpty() }
        }
    }
}

/** The person's own language and country first, then the same language, then the rest by name. */
internal fun <T> nearest(own: Locale, locale: (T) -> Locale): Comparator<T> = compareBy({ locale(it).language != own.language }, { locale(it).language != own.language || locale(it).country != own.country }, { locale(it).getDisplayName(Locale.ENGLISH) })
