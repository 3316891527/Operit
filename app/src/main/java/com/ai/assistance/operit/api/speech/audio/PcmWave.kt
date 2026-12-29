package com.ai.assistance.operit.api.speech.audio

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

internal data class CapturedAudio(val file: File, val durationMs: Long, val waveform: List<Float>)

/** 麦克风与听写共享的单声道、16 位小端 PCM 格式，不包含业务时长。 */
internal object PcmWave {
    const val SAMPLE_RATE = 16_000
    const val HEADER_SIZE = 44
    const val FRAME_SAMPLES = 512
    const val BYTES_PER_SAMPLE = 2

    fun durationMs(samples: Long) = samples * 1000 / SAMPLE_RATE
    fun samplesFor(milliseconds: Long) = milliseconds * SAMPLE_RATE / 1000
}

/** 业务方指定期限。单调时钟约束录制耗时，样本数约束输出文件。 */
internal class CaptureDeadline(val durationMs: Long) {
    val samples = PcmWave.samplesFor(durationMs)
    init { require(durationMs > 0 && samples > 0) }
    fun reached(elapsedMs: Long, written: Long) = elapsedMs >= durationMs || written >= samples
}

internal class PcmWaveWriter(private val output: RandomAccessFile) {
    private val buffer = ByteBuffer.allocate(PcmWave.FRAME_SAMPLES * PcmWave.BYTES_PER_SAMPLE)
        .order(ByteOrder.LITTLE_ENDIAN)
    private val levels = ArrayList<Float>()
    var samples = 0L
        private set

    init {
        output.setLength(0)
        output.seek(PcmWave.HEADER_SIZE.toLong())
    }

    fun append(frame: ShortArray, count: Int): Float {
        require(count in 1..minOf(frame.size, PcmWave.FRAME_SAMPLES))
        buffer.clear()
        var sum = 0.0
        for (i in 0 until count) {
            buffer.putShort(frame[i])
            val normalized = frame[i] / 32768.0
            sum += normalized * normalized
        }
        output.write(buffer.array(), 0, buffer.position())
        samples += count
        val level = (sqrt(sum / count) * 8).toFloat().coerceIn(0f, 1f)
        levels.add(level)
        return level
    }

    fun seal(file: File): CapturedAudio {
        val size = samples * PcmWave.BYTES_PER_SAMPLE
        require(size in 1L..(Int.MAX_VALUE - 36L))
        val header = ByteBuffer.allocate(PcmWave.HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(size.toInt() + 36).put("WAVEfmt ".toByteArray())
        header.putInt(16).putShort(1).putShort(1).putInt(PcmWave.SAMPLE_RATE)
        header.putInt(PcmWave.SAMPLE_RATE * PcmWave.BYTES_PER_SAMPLE).putShort(2).putShort(16)
        header.put("data".toByteArray()).putInt(size.toInt())
        output.seek(0)
        output.write(header.array())
        val buckets = minOf(48, levels.size)
        val waveform = List(buckets) { index ->
            levels.subList(index * levels.size / buckets, (index + 1) * levels.size / buckets).max()
        }
        return CapturedAudio(file, PcmWave.durationMs(samples), waveform)
    }
}
