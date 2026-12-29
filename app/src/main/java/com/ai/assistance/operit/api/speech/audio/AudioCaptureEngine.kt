package com.ai.assistance.operit.api.speech.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.os.SystemClock
import com.ai.assistance.operit.util.files.OperitPaths
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** 每次采集独占一个实例。业务方决定音源、截止条件和帧处理，不在这里识别人声。 */
internal class AudioCaptureEngine {
    private companion object {
        val microphoneInUse = AtomicBoolean(false)
    }

    @Volatile private var stopRequested = false
    @Volatile private var cancelled = false
    @Volatile private var activeFile: File? = null

    fun finish() { stopRequested = true }

    fun cancel() {
        cancelled = true
        stopRequested = true
        activeFile?.delete()
    }

    /** 调用方在 IO 调度器内管理帧分析器的生存期。返回前必定停止并释放麦克风。 */
    @SuppressLint("MissingPermission")
    suspend fun capture(
        source: Int,
        prefix: String,
        deadline: CaptureDeadline? = null,
        onFrame: (Float, Long) -> Unit,
        onPcm: (ShortArray, Long) -> Unit = { _, _ -> },
        shouldStop: (Long) -> Boolean = { false },
    ): CapturedAudio {
        check(!cancelled && microphoneInUse.compareAndSet(false, true))
        try {
            val directory = OperitPaths.cleanOnExitDir()
            check(directory.isDirectory || directory.mkdirs())
            val file = File.createTempFile(prefix, ".wav", directory)
            activeFile = file
            check(!cancelled)
            val minimum = AudioRecord.getMinBufferSize(PcmWave.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            check(minimum > 0)
            val mic = AudioRecord(source, PcmWave.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum * 2, 4096))
            try {
                check(mic.state == AudioRecord.STATE_INITIALIZED)
                return RandomAccessFile(file, "rw").use { out ->
                    val writer = PcmWaveWriter(out)
                    val frame = ShortArray(PcmWave.FRAME_SAMPLES)
                    var filled = 0
                    currentCoroutineContext().ensureActive()
                    check(!cancelled && !stopRequested)
                    mic.startRecording()
                    check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                    val started = SystemClock.elapsedRealtime()
                    while (!stopRequested) {
                        currentCoroutineContext().ensureActive()
                        val elapsed = SystemClock.elapsedRealtime() - started
                        if (deadline?.reached(elapsed, writer.samples) == true || shouldStop(elapsed)) break
                        val needed = if (deadline == null) frame.size else
                            minOf(frame.size.toLong(), deadline.samples - writer.samples).toInt()
                        val read = mic.read(frame, filled, needed - filled, AudioRecord.READ_NON_BLOCKING)
                        check(read >= 0)
                        if (read == 0) { delay(10); continue }
                        filled += read
                        if (filled < needed) continue
                        val level = writer.append(frame, filled)
                        // 分析器只消费完整帧，缓冲区会在下一次采集时复用。
                        if (filled == frame.size) onPcm(frame, elapsed)
                        filled = 0
                        withContext(Dispatchers.Main.immediate) { onFrame(level, PcmWave.durationMs(writer.samples)) }
                    }
                    currentCoroutineContext().ensureActive()
                    check(!cancelled)
                    if (filled > 0) writer.append(frame, filled)
                    writer.seal(file)
                }
            } finally {
                try {
                    if (mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) mic.stop()
                } finally {
                    mic.release()
                }
            }
        } catch (error: Throwable) {
            cancel()
            throw error
        } finally {
            microphoneInUse.set(false)
        }
    }
}
