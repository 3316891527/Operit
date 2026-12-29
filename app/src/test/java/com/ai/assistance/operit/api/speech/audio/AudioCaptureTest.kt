package com.ai.assistance.operit.api.speech.audio

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AudioCaptureTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun speechAndAttachmentHaveIndependentLimits() {
        val voice = CaptureDeadline(VoiceMessageRecorder.MAX_DURATION_MS)
        val audio = CaptureDeadline(AudioAttachmentRecorder.MAX_DURATION_MS)
        assertEquals(960_000L, voice.samples)
        assertEquals(4_800_000L, audio.samples)
        assertFalse(voice.reached(59_999L, 959_999L))
        assertTrue(voice.reached(60_000L, 0))
        assertTrue(voice.reached(0, 960_000L))
        assertFalse(audio.reached(60_000L, voice.samples))
        assertFalse(audio.reached(299_999L, 4_799_999L))
        assertTrue(audio.reached(300_000L, 0))
        assertTrue(audio.reached(0, 4_800_000L))
    }

    @Test fun fiveMinutesOfSilenceIsValidAudioAndHasNoFakePeaks() {
        val file = folder.newFile()
        val frame = ShortArray(PcmWave.FRAME_SAMPLES)
        val output = RandomAccessFile(file, "rw").use {
            val writer = PcmWaveWriter(it)
            repeat(9375) { writer.append(frame, frame.size) }
            writer.seal(file)
        }
        assertEquals(300_000L, output.durationMs)
        assertEquals(List(48) { 0f }, output.waveform)
        assertEquals(9_600_044L, file.length())
        checkHeader(file, 9_600_000)
    }

    @Test fun partialLastFrameWritesOnlyActualSamplesInLittleEndian() {
        val file = folder.newFile()
        val output = RandomAccessFile(file, "rw").use {
            val writer = PcmWaveWriter(it)
            writer.append(ShortArray(512), 512)
            writer.append(shortArrayOf(0x1234, -1, 100), 2)
            writer.seal(file)
        }
        checkHeader(file, 1028)
        assertArrayEquals(byteArrayOf(0x34, 0x12, -1, -1), file.readBytes().takeLast(4).toByteArray())
        assertEquals(32L, output.durationMs)
        assertTrue(output.waveform.last() > 0f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun noSamplesIsNotARecording() {
        val file = folder.newFile()
        RandomAccessFile(file, "rw").use { PcmWaveWriter(it).seal(file) }
    }

    private fun checkHeader(file: File, size: Int) {
        val bytes = ByteArray(44)
        RandomAccessFile(file, "r").use { it.readFully(bytes) }
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(bytes, 0, 4))
        assertEquals("WAVEfmt ", String(bytes, 8, 8))
        assertEquals(size + 36, header.getInt(4))
        assertEquals(1, header.getShort(20).toInt())
        assertEquals(1, header.getShort(22).toInt())
        assertEquals(16_000, header.getInt(24))
        assertEquals(32_000, header.getInt(28))
        assertEquals(16, header.getShort(34).toInt())
        assertEquals("data", String(bytes, 36, 4))
        assertEquals(size, header.getInt(40))
    }
}
