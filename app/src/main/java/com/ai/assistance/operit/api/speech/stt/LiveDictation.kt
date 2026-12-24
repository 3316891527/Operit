package com.ai.assistance.operit.api.speech.stt

import android.content.Context
import android.media.MediaRecorder
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.speech.audio.VoiceMessageRecorder
import com.ai.assistance.operit.api.speech.stt.SttService.RecognitionState
import com.ai.assistance.operit.api.speech.stt.SttServiceFactory.SpeechServiceType
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.ai.assistance.operit.util.android.LocaleUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.sqrt

/** 一次听写固定使用开始时选中的识别配置；不走语音消息发送和附件持久化。 */
internal class LiveDictation {
    val level = MutableStateFlow(0f)
    val stopping = MutableStateFlow(false)
    fun finish() { stopping.value = true }

    suspend fun listen(context: Context, onText: (String) -> Unit): Unit = withContext(Dispatchers.IO) {
        val profile = SpeechServiceProfilesPreferences(context).getCurrentSttProfile()
        val type = profile.serviceType
        val language = LocaleUtils.getLocalizedContext(context).resources.configuration.locales[0].toLanguageTag()
        val service = SttServiceFactory.createSpeechService(context, type, profile.httpConfig)
        val transcript = DictationTranscript(cumulative = type == SpeechServiceType.SHERPA_ONNX)
        suspend fun publish(result: SttService.RecognitionResult): Unit = withContext(Dispatchers.Main.immediate) {
            val previous = transcript.text
            transcript.update(result)
            if (transcript.text != previous) onText(transcript.text)
        }
        try {
            check(service.currentState !in setOf(RecognitionState.PREPARING, RecognitionState.RECOGNIZING, RecognitionState.PROCESSING)) {
                context.getString(R.string.voice_message_stt_busy)
            }
            check(service.initialize()) { context.getString(R.string.voice_message_stt_failed) }
            currentCoroutineContext().ensureActive()
            if (stopping.value) return@withContext
            when (type) {
                SpeechServiceType.SHERPA_NCNN, SpeechServiceType.SHERPA_ONNX ->
                    stream(context, service, language, type, ::publish)
                SpeechServiceType.OPENAI_STT, SpeechServiceType.DEEPGRAM_STT, SpeechServiceType.DEEPSEEK_STT ->
                    segments(context, service, language, ::publish)
            }
            check(transcript.text.isNotBlank()) { context.getString(R.string.voice_message_no_text) }
        } finally {
            level.value = 0f
            service.shutdown()
        }
    }

    private suspend fun stream(
        context: Context, service: SttService, language: String,
        type: SpeechServiceType, publish: suspend (SttService.RecognitionResult) -> Unit,
    ) {
        var ownsMicrophone = false
        try {
            ownsMicrophone = service.startRecognition(
                languageCode = language, continuousMode = true, partialResults = true,
                audioSource = MediaRecorder.AudioSource.VOICE_RECOGNITION,
            )
            check(ownsMicrophone) { context.getString(R.string.voice_message_record_failed) }
            coroutineScope {
                val volume = launch {
                    service.volumeLevelFlow.collect { value ->
                        // NCNN 已按分贝归一化，ONNX 给出线性均方根幅度。
                        level.value = if (type == SpeechServiceType.SHERPA_ONNX) sqrt(value.coerceIn(0f, 1f)) else value
                    }
                }
                val ended = launch {
                    service.recognitionStateFlow.first { it == RecognitionState.IDLE || it == RecognitionState.ERROR }
                    finish()
                }
                var last: SttService.RecognitionResult? = null
                // 在同一个主线程回合内更新草稿和记录已消费结果，避免收尾时重复追加端点。
                val results = launch(Dispatchers.Main.immediate) {
                    service.recognitionResultFlow.collect { result ->
                        publish(result)
                        last = result
                    }
                }
                withTimeoutOrNull(VoiceMessageRecorder.MAX_DURATION_MS) { stopping.first { it } }
                finish()
                ended.cancelAndJoin()
                volume.cancelAndJoin()
                results.cancelAndJoin()
                check(service.currentState != RecognitionState.ERROR) { context.getString(R.string.voice_message_stt_failed) }
                if (service.currentState == RecognitionState.RECOGNIZING) {
                    check(service.stopRecognition()) { context.getString(R.string.voice_message_stt_failed) }
                    ownsMicrophone = false
                }
                check(service.currentState != RecognitionState.ERROR) { context.getString(R.string.voice_message_stt_failed) }
                val tail = service.recognitionResultFlow.value
                if (tail != last) publish(tail)
            }
        } finally {
            // 共享本地服务时只取消本次成功启动的录音，不能打断其他会话。
            if (ownsMicrophone) withContext(NonCancellable) { service.cancelRecognition() }
        }
    }

    private suspend fun segments(
        context: Context, service: SttService, language: String,
        publish: suspend (SttService.RecognitionResult) -> Unit,
    ) = coroutineScope {
        val recorder = VoiceMessageRecorder(context)
        // 录音有 60 秒硬上限。网络慢时排队而非阻塞采样，按原顺序单路识别。
        val queue = Channel<FloatArray>((VoiceMessageRecorder.MAX_DURATION_MS / 1000).toInt() + 1)
        val splitter = DictationSegments { queue.trySend(it).getOrThrow() }
        val stop = launch { stopping.first { it }; recorder.finish() }
        launch {
            for (pcm in queue) {
                ensureActive()
                service.recognize(pcm, language)
                val result = service.recognitionResultFlow.value
                check(service.recognitionErrorFlow.value.code == 0 && result.isFinal) {
                    context.getString(R.string.voice_message_stt_failed)
                }
                publish(result)
            }
        }
        try {
            recorder.record(stopOnSilence = false, onPcmFrame = splitter::accept) { amplitude, _ -> level.value = amplitude }
            splitter.flush()
        } finally {
            finish()
            stop.cancel()
            queue.close()
            recorder.cancel()
        }
    }
}
