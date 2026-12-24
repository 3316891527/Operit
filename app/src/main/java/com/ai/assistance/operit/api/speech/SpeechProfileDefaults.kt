package com.ai.assistance.operit.api.speech

import com.ai.assistance.operit.api.speech.stt.SttServiceFactory.SpeechServiceType
import com.ai.assistance.operit.api.speech.stt.provider.remote.DeepSeekAsr
import com.ai.assistance.operit.api.speech.tts.TtsServiceFactory.VoiceServiceType
import com.ai.assistance.operit.api.speech.tts.provider.remote.DeepSeekVoice
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences

/** 新建与切换使用同一份空配置，不在供应商之间转移凭据。 */
internal fun emptyTtsConfig(type: VoiceServiceType): SpeechServicesPreferences.TtsHttpConfig {
    val blank = SpeechServicesPreferences.DEFAULT_HTTP_TTS_PRESET
    return if (type == VoiceServiceType.DEEPSEEK_TTS) blank.copy(voiceId = DeepSeekVoice.STELLA.id) else blank
}

internal fun emptySttConfig(type: SpeechServiceType) = SpeechServicesPreferences.SttHttpConfig(
    endpointUrl = when (type) {
        SpeechServiceType.DEEPSEEK_STT -> DeepSeekAsr.ENDPOINT
        SpeechServiceType.DEEPGRAM_STT -> "https://api.deepgram.com/v1/listen"
        SpeechServiceType.OPENAI_STT -> "https://api.openai.com/v1/audio/transcriptions"
        SpeechServiceType.SHERPA_ONNX, SpeechServiceType.SHERPA_NCNN -> ""
    }, apiKey = "", modelName = "",
)
