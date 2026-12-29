package com.ai.assistance.operit.api.speech.audio

import android.content.Context
import android.media.MediaRecorder
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.chat.voice.VoiceSilenceGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 只有语音条和分段听写需要判断是否有人声；长按时不因思考停顿而结束。 */
internal class VoiceMessageRecorder(private val context: Context) {
    companion object {
        const val MAX_DURATION_MS = 60_000L
    }

    private val engine = AudioCaptureEngine()
    fun finish() = engine.finish()
    fun cancel() = engine.cancel()

    suspend fun record(
        stopOnSilence: Boolean,
        onPcmFrame: ((ShortArray, Boolean) -> Unit)? = null,
        onFrame: (Float, Long) -> Unit,
    ): CapturedAudio = try {
        withContext(Dispatchers.IO) {
            OnnxSileroVad(context, speechDurationMs = 0, silenceDurationMs = 0).use { vad ->
                val gate = VoiceSilenceGate(0L)
                val audio = engine.capture(
                    source = MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    prefix = "voice-",
                    deadline = CaptureDeadline(MAX_DURATION_MS),
                    onFrame = onFrame,
                    onPcm = { frame, elapsed ->
                        val speech = vad.isSpeech(frame)
                        gate.observe(speech, elapsed)
                        onPcmFrame?.invoke(frame, speech)
                    },
                    shouldStop = { elapsed -> stopOnSilence && gate.shouldFinish(elapsed) },
                )
                check(gate.heardSpeech) { context.getString(R.string.voice_message_no_speech) }
                audio
            }
        }
    } catch (error: Throwable) {
        engine.cancel()
        throw error
    }
}
