package org.yiuos.recorder

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class Quality(val rate: Int, val channels: Int, val bits: Int, val kind: String) {
    Small(24_000, 1, 40_000, "m4a"), Good(48_000, 1, 120_000, "m4a"), Best(48_000, 2, 0, "wav");
    /** Bytes for each minute. */
    val minute get() = if (this == Best) rate.toLong() * channels * 2 * 60 else bits / 8L * 60
}
/** A piece of a file. */
class Piece(val file: File, val part: LongRange)

/** Takes plain sound and writes it down. */
interface Pen : Closeable { fun put(sound: ShortArray, count: Int) }

class WavPen(file: File, rate: Int, channels: Int) : Pen {
    private val file = file; private val out = BufferedOutputStream(file.outputStream(), 1 shl 16).apply { write(Wav.head(rate, channels, 0)) }
    private var bytes = ByteBuffer.allocate(0)
    override fun put(sound: ShortArray, count: Int) {
        if (bytes.capacity() < count * 2) bytes = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.clear(); bytes.asShortBuffer().put(sound, 0, count); out.write(bytes.array(), 0, count * 2)
    }
    override fun close() { out.close(); Wav.finish(file) }
}

/** Writes AAC, frame by frame, so nothing is lost when the phone switches off. */
class AacPen(out: OutputStream, private val rate: Int, private val channels: Int, bits: Int) : Pen {
    private val out = BufferedOutputStream(out, 1 shl 13); private var given = 0L; private val info = MediaCodec.BufferInfo()
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
        configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels).apply { setInteger(MediaFormat.KEY_BIT_RATE, bits); setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC) }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); start()
    }
    override fun put(sound: ShortArray, count: Int) {
        var at = 0
        while (at < count) {
            val slot = codec.dequeueInputBuffer(10_000); if (slot < 0) { take(false); continue }
            val room = codec.getInputBuffer(slot)!!.order(ByteOrder.nativeOrder()); val part = minOf(count - at, room.remaining() / 2); room.asShortBuffer().put(sound, at, part)
            codec.queueInputBuffer(slot, 0, part * 2, given * 1_000_000 / (rate * channels), 0); at += part; given += part; take(false)
        }
    }
    private fun take(all: Boolean) {
        while (true) {
            val slot = codec.dequeueOutputBuffer(info, if (all) 100_000 else 0)
            if (slot == MediaCodec.INFO_TRY_AGAIN_LATER) { if (all) continue else return }; if (slot < 0) continue
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) { val frame = ByteArray(info.size); codec.getOutputBuffer(slot)!!.apply { position(info.offset) }.get(frame); out.write(Adts.head(frame.size, rate, channels)); out.write(frame) }
            codec.releaseOutputBuffer(slot, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }
    /** What was said until now is safe on the phone. */
    fun flush() = out.flush()
    override fun close() {
        try { var slot = -1; while (slot < 0) { slot = codec.dequeueInputBuffer(10_000); if (slot < 0) take(false) }; codec.queueInputBuffer(slot, 0, 0, given * 1_000_000 / (rate * channels), MediaCodec.BUFFER_FLAG_END_OF_STREAM); take(true); codec.stop() } finally { codec.release(); out.close() }
    }
}

/** Everything that is done to a finished sound file. Slow, so never on the main thread. */
object Media {
    /** Puts AAC frames into a file that every player knows. */
    fun pack(frames: Sequence<ByteArray>, rate: Int, channels: Int, to: File) {
        val index = Adts.head(0, rate, channels)[2].toInt() shr 2 and 15; val setup = 2 shl 11 or (index shl 7) or (channels shl 3)
        val muxer = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val track = muxer.addTrack(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels).apply { setByteBuffer("csd-0", ByteBuffer.wrap(byteArrayOf((setup shr 8).toByte(), setup.toByte()))) })
            muxer.start(); val info = MediaCodec.BufferInfo(); var count = 0L
            for (frame in frames) { info.set(0, frame.size, count++ * 1024 * 1_000_000 / rate, MediaCodec.BUFFER_FLAG_KEY_FRAME); muxer.writeSampleData(track, ByteBuffer.wrap(frame), info) }
            if (count == 0L) throw IOException("nothing was recorded")
            muxer.stop()
        } catch (e: IllegalStateException) { throw IOException(e) } finally { muxer.release() }
    }

    /** Finishes a recording that was being written. */
    fun finish(part: File, to: File) {
        if (to.extension == "wav") { Wav.finish(part); if (Wav.length(part) == 0L) throw IOException("nothing was recorded"); if (!part.renameTo(to)) throw IOException("cannot rename"); return }
        val head = part.inputStream().use { val b = ByteArray(7); if (it.read(b) < 7) throw IOException("nothing was recorded"); b }
        part.inputStream().buffered(1 shl 16).use { pack(Adts.frames(it), Adts.rate(head), head[2].toInt() and 1 shl 2 or (head[3].toInt() and 255 shr 6), to) }; part.delete()
    }

    private fun MediaExtractor.sound(file: File): MediaFormat {
        setDataSource(file.path); for (i in 0 until trackCount) { val format = getTrackFormat(i); if (format.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) { selectTrack(i); return format } }; throw IOException("no sound in this file")
    }
    private inline fun <T> open(file: File, use: (MediaExtractor, MediaFormat) -> T): T { val all = MediaExtractor(); return try { use(all, all.sound(file)) } finally { all.release() } }

    fun length(file: File): Long {
        if (file.extension == "wav") Wav.length(file).takeIf { it > 0 }?.let { return it }
        val facts = MediaMetadataRetriever(); return try { facts.setDataSource(file.path); facts.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0 } catch (_: RuntimeException) { 0 } finally { facts.release() }
    }

    private fun MediaFormat.aac() = getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC && (!containsKey(MediaFormat.KEY_AAC_PROFILE) || getInteger(MediaFormat.KEY_AAC_PROFILE) == 2)

    /** Copies or changes pieces into one new file. Without a [quality] nothing gets worse: AAC is only copied. */
    fun make(pieces: List<Piece>, to: File, quality: Quality?, soft: Boolean = false) {
        if (quality == null && to.extension == "m4a") {
            val formats = pieces.map { open(it.file) { _, format -> Triple(format.aac(), format.getInteger(MediaFormat.KEY_SAMPLE_RATE), format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)) } }
            if (formats.first().first && formats.distinct().size == 1) return pack(sequence {
                var room = ByteBuffer.allocate(16_384)
                for (piece in pieces) open(piece.file) { all, _ ->
                    all.seekTo(piece.part.first * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    while (all.sampleTime in 0 until piece.part.last * 1000) {
                        if (all.sampleTime >= piece.part.first * 1000 - 12_000) { if (all.sampleSize > room.capacity()) room = ByteBuffer.allocate(all.sampleSize.toInt()); room.clear(); val size = all.readSampleData(room, 0); if (size < 0) break; yield(room.array().copyOf(size)) }
                        if (!all.advance()) break
                    }
                }
            }, formats[0].second, formats[0].third, to)
        }
        val best = quality ?: if (to.extension == "wav") Quality.Best else Quality.Good
        val rough = File(to.path + ".aac"); val pen = if (to.extension == "wav") WavPen(to, best.rate, best.channels) else AacPen(rough.outputStream(), best.rate, best.channels, best.bits)
        try {
            pen.use { for (piece in pieces) read(piece.file, piece.part, best.rate, best.channels) { sound, count -> pen.put(sound, count); !Thread.currentThread().isInterrupted } }
            if (to.extension != "wav") finish(rough, to)
        } finally { rough.delete() }
    }

    /** Hands out plain sound in small pieces, with as many samples and channels as asked. Goes on while [take] says so. */
    fun read(file: File, part: LongRange, rate: Int, channels: Int, take: (ShortArray, Int) -> Boolean) {
        val turn = Turn(rate, channels, take); val wav = if (file.extension == "wav") Wav.read(file) else null
        if (wav != null) return RandomAccessFile(file, "r").use { all ->
            val frame = wav.channels * 2; val end = minOf(wav.size / frame, part.last * wav.rate / 1000) * frame; var at = part.first * wav.rate / 1000 * frame; all.seek(wav.start + at); val bytes = ByteArray(wav.rate / 10 * frame); val sound = ShortArray(bytes.size / 2)
            while (at < end) { val size = all.read(bytes, 0, minOf(bytes.size.toLong(), end - at).toInt()); if (size < frame) return; at += size; ByteBuffer.wrap(bytes, 0, size).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(sound, 0, size / 2); if (!turn.put(sound, size / 2, wav.rate, wav.channels)) return }
        }
        open(file) { all, format ->
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            try {
                codec.configure(format, null, null, 0); codec.start(); all.seekTo(part.first * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                var fed = false; var from = format.getInteger(MediaFormat.KEY_SAMPLE_RATE); var wide = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT); val info = MediaCodec.BufferInfo(); var sound = ShortArray(8192)
                while (true) {
                    if (!fed) { val slot = codec.dequeueInputBuffer(5000); if (slot >= 0) { val size = all.readSampleData(codec.getInputBuffer(slot)!!, 0); if (size < 0) { codec.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { codec.queueInputBuffer(slot, 0, size, all.sampleTime, 0); all.advance() } } }
                    val slot = codec.dequeueOutputBuffer(info, 5000)
                    if (slot == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { from = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE); wide = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
                    if (slot < 0) continue
                    val count = info.size / 2; if (sound.size < count) sound = ShortArray(count)
                    if (count > 0) {
                        codec.getOutputBuffer(slot)!!.apply { position(info.offset) }.order(ByteOrder.nativeOrder()).asShortBuffer().get(sound, 0, count)
                        // Only what lies inside the part, to the sample.
                        val begin = info.presentationTimeUs * from / 1_000_000; val skip = (part.first * from / 1000 - begin).coerceIn(0, count.toLong() / wide).toInt() * wide; val stop = (part.last * from / 1000 - begin).coerceIn(0, count.toLong() / wide).toInt() * wide
                        if (stop > skip && !turn.put(if (skip == 0) sound else sound.copyOfRange(skip, stop), stop - skip, from, wide)) return
                        if (stop < count) return
                    }
                    codec.releaseOutputBuffer(slot, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            } catch (e: IllegalStateException) { throw IOException(e) } finally { codec.release() }
        }
    }

    /** How loud a file is, for its picture. */
    fun levels(file: File, length: Long): ByteArray {
        val out = ByteArrayOutputStream(); val step = ShortArray(1600); var have = 0
        read(file, 0..length, 16_000, 1) { sound, count -> for (i in 0 until count) { step[have++] = sound[i]; if (have == step.size) { out.write(Levels.of(step, have)); have = 0 } }; true }
        return out.toByteArray()
    }
}

/** Turns sound into the wanted rate and channels. */
class Turn(private val rate: Int, private val channels: Int, private val take: (ShortArray, Int) -> Boolean) {
    private var from = 0; private var sides = emptyList<Resample>()
    fun put(sound: ShortArray, count: Int, now: Int, wide: Int): Boolean {
        if (now == rate && wide == channels) return take(sound, count)
        val frames = count / wide; val kept = minOf(channels, wide)
        if (from != now || sides.size != kept) { from = now; sides = List(kept) { Resample(now, rate) } }
        val each = List(kept) { side -> sides[side].put(if (kept == wide) ShortArray(frames) { sound[it * wide + side] } else ShortArray(frames) { i -> ((0 until wide).sumOf { sound[i * wide + it].toInt() } / wide).toShort() }, frames) }
        val size = each.minOf { it.size }; return take(ShortArray(size * channels) { each[(it % channels).coerceAtMost(kept - 1)][it / channels] }, size * channels)
    }
}
