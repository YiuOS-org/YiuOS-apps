package org.yiuos.recorder

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.sin

class SoundTest {
    private fun tone(rate: Int, seconds: Double, loud: Double = .5) = ShortArray((rate * seconds).toInt()) { (sin(it * 2 * PI * 440 / rate) * loud * 32767).toInt().toShort() }

    @Test fun measuresHowLoud() {
        assertEquals(0, Levels.of(ShortArray(4800), 4800))
        val half = Levels.of(tone(48000, .1), 4800); val quiet = Levels.of(tone(48000, .1, .01), 4800)
        assertTrue("$half", half in 80..90); assertTrue("$quiet", quiet in 20..35)
        assertEquals(100, Levels.of(ShortArray(100) { Short.MIN_VALUE }, 100))
    }

    @Test fun leavesOutSilenceButNotShortPauses() {
        val gate = Gate(); val kept = ArrayList<Int>()
        fun hear(level: Int, times: Int) = repeat(times) { kept += gate.put(level) }
        hear(60, 20); hear(12, 10); hear(60, 10)
        assertEquals("a pause of a second stays", List(40) { 1 }, kept)
        kept.clear(); hear(12, 100); val inSilence = kept.sum(); kept.clear(); hear(60, 1)
        assertEquals("two seconds of a long silence stay", Gate.PAUSE, inSilence)
        assertEquals("the start of the next word stays", 1 + Gate.LEAD, kept.single())
        assertEquals((100 - Gate.PAUSE - Gate.LEAD) * 100L, gate.leftOut)
    }

    @Test fun aLoudRoomIsNotSpeech() {
        val gate = Gate(); repeat(50) { gate.put(38) }; assertEquals(0, gate.put(39))
        assertTrue("someone speaks over the noise", gate.put(62) > 0)
    }

    @Test fun findsTheSilencesOfARecording() {
        val levels = ByteArray(300) { if (it in 100..199) 8 else 60 }
        val quiet = Levels.silences(levels).single()
        assertTrue("$quiet", quiet.first in 10_000L..10_600L && quiet.last in 19_400L..20_000L)
        assertEquals(emptyList<LongRange>(), Levels.silences(ByteArray(300) { 60 }))
    }

    @Test fun drawsAsManyBarsAsAsked() {
        assertEquals(listOf(10, 90), Levels.bars(byteArrayOf(5, 10, 90, 20), 2))
        assertEquals(4, Levels.bars(byteArrayOf(50), 4).size); assertEquals(listOf(0, 0), Levels.bars(ByteArray(0), 2))
    }

    @Test fun splitsWhereNobodySpeaks() {
        // 100 seconds, with breaths at 26 and 51 seconds
        val levels = ByteArray(1000) { if (it in 258..262 || it in 508..512) 3 else 60 }
        val parts = Levels.parts(levels, 100_000)
        assertEquals(0L, parts.first().first); assertEquals(100_000L, parts.last().last)
        assertTrue(parts.all { it.last - it.first <= 29_000 }); assertTrue("${parts[0]}", parts[0].last in 25_800L..26_300L); assertTrue("${parts[1]}", parts[1].last in 50_800L..51_300L)
        parts.zipWithNext().forEach { (a, b) -> assertEquals(a.last, b.first) }
        assertEquals("a recording without levels is still split", 4, Levels.parts(ByteArray(0), 100_000).size)
    }

    @Test fun changesTheRate() {
        val in48 = tone(48000, 1.0); val change = Resample(48000, 16000); val out = ArrayList<Short>()
        for (at in in48.indices step 1000) out += change.put(in48.copyOfRange(at, minOf(at + 1000, in48.size)), minOf(1000, in48.size - at)).toList()
        assertEquals(16000.0, out.size.toDouble(), 2.0)
        val crossings = out.zipWithNext().count { (a, b) -> a < 0 && b >= 0 }; assertEquals("the note stays the same", 440.0, crossings.toDouble(), 3.0)
        val same = Resample(16000, 16000); assertArrayEquals(shortArrayOf(1, 2, 3), same.put(shortArrayOf(1, 2, 3), 3))
        assertEquals(32000.0, Resample(16000, 32000).put(ShortArray(16000), 16000).size.toDouble(), 3.0)
    }

    @Test fun wavTellsItsLengthAlsoAfterASuddenEnd() {
        val file = File.createTempFile("aaa", ".wav"); val head = Wav.head(48000, 2, 0); assertEquals(44, head.size)
        file.writeBytes(head + ByteArray(192_000 * 2)); assertEquals("the head was never finished", 2000L, Wav.length(file))
        Wav.finish(file); val wav = Wav.read(file)!!; assertEquals(48000, wav.rate); assertEquals(2, wav.channels); assertEquals(384_000L, wav.size)
        RandomAccessFile(file, "r").use { it.seek(40); val b = ByteArray(4); it.readFully(b); assertEquals(384_000, (b[0].toInt() and 255) or (b[1].toInt() and 255 shl 8) or (b[2].toInt() and 255 shl 16)) }
        assertNull(Wav.read(File.createTempFile("bbb", ".wav").apply { writeText("not a sound") }))
    }

    @Test fun findsTheFramesOfASuddenlyEndedRecording() {
        fun frame(size: Int) = Adts.head(size, 48000, 1) + ByteArray(size)
        assertEquals(7, Adts.head(10, 48000, 1).size)
        val all = frame(100) + frame(50) + frame(80).copyOf(40)
        assertEquals("the half written one is left out", listOf(100, 50), Adts.frames(ByteArrayInputStream(all)).map { it.size }.toList())
        assertEquals(48000, Adts.rate(frame(3))); assertEquals(24000, Adts.rate(Adts.head(3, 24000, 1)))
    }
}
