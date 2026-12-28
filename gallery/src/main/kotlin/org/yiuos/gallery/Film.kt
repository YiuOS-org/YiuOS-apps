package org.yiuos.gallery

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.graphics.scale
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** What is done to a video. Times in milliseconds. */
data class Cut(val from: Long, val to: Long, val speed: Float = 1f, val quiet: Boolean = false, val turns: Int = 0, val shape: Float = 0f) { val length get() = ((to - from) / speed).toLong() }

@OptIn(UnstableApi::class)
object Film {
    /** Makes the new video with what the phone has for that. [shape] of the cut is width by height, [now] the shape it has. */
    suspend fun make(context: Context, from: String, to: String, cut: Cut, now: Float, tell: (Float) -> Unit) = withContext(Dispatchers.Main) { coroutineScope {
        val item = MediaItem.Builder().setUri(Uri.fromFile(File(from))).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(cut.from).setEndPositionMs(cut.to).build()).build()
        val looks = ArrayList<Effect>(); if (cut.turns % 4 != 0) looks += ScaleAndRotateTransformation.Builder().setRotationDegrees(-90f * cut.turns).build()
        val shape = if (cut.turns % 2 != 0) 1 / now else now; if (cut.shape > 0) { val box = Edit.fit(shape, cut.shape); looks += Crop(box.left * 2 - 1, box.right * 2 - 1, 1 - box.bottom * 2, 1 - box.top * 2) }; if (cut.speed != 1f) looks += SpeedChangeEffect(cut.speed)
        val sound = if (cut.speed != 1f && !cut.quiet) listOf(SonicAudioProcessor().apply { setSpeed(cut.speed) }) else emptyList()
        val edited = EditedMediaItem.Builder(item).setRemoveAudio(cut.quiet).setEffects(Effects(sound, looks)).build()
        val worker = Transformer.Builder(context).build(); val progress = launch { val part = ProgressHolder(); while (isActive) { if (worker.getProgress(part) == Transformer.PROGRESS_STATE_AVAILABLE) tell(part.progress / 100f); delay(400) } }
        try { suspendCancellableCoroutine { done ->
            worker.addListener(object : Transformer.Listener { override fun onCompleted(composition: Composition, result: ExportResult) = done.resume(Unit); override fun onError(composition: Composition, result: ExportResult, e: ExportException) = done.resumeWithException(IOException(e)) })
            done.invokeOnCancellation { worker.cancel(); File(to).delete() }; worker.start(edited, to)
        } } finally { progress.cancel() }
    } }

    fun <T> frames(path: String, use: (MediaMetadataRetriever) -> T): T? = try { MediaMetadataRetriever().use { it.setDataSource(path); use(it) } } catch (_: RuntimeException) { null } catch (_: IOException) { null }
    /** The picture at this moment, as large as the video. */ fun moment(path: String, at: Long): Bitmap? = frames(path) { it.getFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST) }
    fun strip(path: String, length: Long, count: Int, size: Int, each: (Int, Bitmap) -> Unit) { frames(path) { for (i in 0 until count) it.getScaledFrameAtTime(length * 1000 * (2 * i + 1) / (2 * count), MediaMetadataRetriever.OPTION_CLOSEST_SYNC, size, size)?.let { picture -> each(i, picture) } } }

    /** A moving picture from a part of a video: at most ten seconds, eight pictures a second. */
    fun gif(path: String, cut: Cut, to: String, tell: (Float) -> Unit) { val length = minOf(cut.length, 10_000L); val count = (length / 125).toInt().coerceAtLeast(2); val made = frames(path) { all -> var gif: Gif? = null; var w = 0; var h = 0; try { for (i in 0 until count) { val frame = all.getScaledFrameAtTime((cut.from + i * 125 * cut.speed).toLong() * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 360, 360) ?: continue; if (gif == null) { w = frame.width; h = frame.height; gif = Gif(File(to).outputStream().buffered(1 shl 16), w, h) }; gif.add(if (frame.width == w && frame.height == h) frame else frame.scale(w, h), 125); tell((i + 1f) / count) } } finally { gif?.close() }; gif != null }; if (made != true) { File(to).delete(); throw IOException("This video cannot be read.") } }
}
