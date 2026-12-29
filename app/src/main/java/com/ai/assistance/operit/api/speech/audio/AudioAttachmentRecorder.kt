package com.ai.assistance.operit.api.speech.audio

import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 附件保留非人声和停顿，不加载检测模型，也不经过转写或语音消息编码。 */
internal class AudioAttachmentRecorder {
    companion object {
        const val MAX_DURATION_MS = 300_000L
    }

    private val engine = AudioCaptureEngine()
    fun finish() = engine.finish()
    fun cancel() = engine.cancel()

    suspend fun record(onFrame: (Float, Long) -> Unit): CapturedAudio = try {
        withContext(Dispatchers.IO) {
            engine.capture(
                source = MediaRecorder.AudioSource.MIC,
                prefix = "recording-",
                deadline = CaptureDeadline(MAX_DURATION_MS),
                onFrame = onFrame,
            )
        }
    } catch (error: Throwable) {
        engine.cancel()
        throw error
    }
}
