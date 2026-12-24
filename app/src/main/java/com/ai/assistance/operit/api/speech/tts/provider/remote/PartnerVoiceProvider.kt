package com.ai.assistance.operit.api.speech.tts.provider.remote

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.speech.tts.QueuedTtsPlayback
import com.ai.assistance.operit.api.speech.tts.TtsException
import com.ai.assistance.operit.api.speech.tts.TtsService
import com.ai.assistance.operit.api.speech.tts.TtsServiceFactory.VoiceServiceType
import com.ai.assistance.operit.api.speech.tts.prefetch.PrefetchingTtsService
import com.ai.assistance.operit.api.speech.tts.prefetch.executeTtsRequest
import com.ai.assistance.operit.api.speech.tts.prefetch.writeTtsAudio
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfile
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

/** 合成层只处理请求与解码；分句、取消、按序播放和临时文件释放沿用统一队列。 */
internal class PartnerVoiceProvider(private val context: Context, private val profile: TtsProfile) : PrefetchingTtsService {
    private val type = profile.serviceType
    private val config = profile.httpConfig
    @Volatile private var voiceId = config.voiceId
    @Volatile override var isInitialized = false
        private set
    private val playback = QueuedTtsPlayback("PartnerVoiceProvider") { request ->
        val current = config.copy(
            voiceId = request.extraParams.getValue("voice"),
            modelName = request.extraParams.getValue("model"),
        )
        if (type == VoiceServiceType.DEEPSEEK_TTS) {
            DeepSeekTts.synthesize(context, current, request.text)
        } else {
            val call = PartnerSpeechRequest.build(type, current, request.text, request.rate ?: profile.speechRate)
            val response = client.executeTtsRequest(call)
            if (!response.isSuccessful) throw TtsException(
                context.getString(R.string.partner_tts_http_error, response.code), httpStatusCode = response.code,
            )
            val bytes = PartnerSpeechRequest.audio(type, response)
            File(context.cacheDir, "partner-tts-${UUID.randomUUID()}.mp3").writeTtsAudio(bytes)
        }
    }
    override val isSpeaking get() = playback.isSpeaking
    override val speakingStateFlow get() = playback.speakingStateFlow

    override suspend fun initialize(): Boolean {
        if (type == VoiceServiceType.DEEPSEEK_TTS) {
            require(config.apiKey.isNotBlank()) { context.getString(R.string.sv_deepseek_key_required) }
            require(DeepSeekVoice.accepts(voiceId)) { context.getString(R.string.sv_deepseek_voice_required) }
        } else {
            require(config.apiKey.isNotBlank()) { context.getString(R.string.openai_tts_error_api_key_not_set) }
            require(config.modelName.isNotBlank()) { context.getString(R.string.openai_tts_error_model_not_set) }
            require(type == VoiceServiceType.DEEPGRAM_TTS || voiceId.isNotBlank()) { context.getString(R.string.openai_tts_error_voice_not_set) }
        }
        if (type == VoiceServiceType.AZURE_TTS) require(config.urlTemplate.isNotBlank()) { context.getString(R.string.partner_azure_region) }
        isInitialized = true
        return true
    }
    override suspend fun speak(text: String, interrupt: Boolean, rate: Float?, pitch: Float?, extraParams: Map<String, String>): Boolean {
        val snapshot = mapOf("voice" to voiceId, "model" to config.modelName) + extraParams
        return playback.speak(text, interrupt, rate, pitch, snapshot)
    }
    override suspend fun stop() = playback.stop()
    override suspend fun pause() = playback.pause()
    override suspend fun resume() = playback.resume()
    override fun shutdown() { playback.shutdown(); isInitialized = false }
    override suspend fun getAvailableVoices(): List<TtsService.Voice> {
        if (type != VoiceServiceType.DEEPSEEK_TTS) return emptyList()
        return DeepSeekVoice.values().map { TtsService.Voice(it.id, context.getString(it.label), "", it.gender) }
    }
    override suspend fun setVoice(voiceId: String): Boolean {
        if (type == VoiceServiceType.DEEPGRAM_TTS || voiceId.isBlank()) return false
        if (type == VoiceServiceType.DEEPSEEK_TTS && !DeepSeekVoice.accepts(voiceId)) return false
        this.voiceId = voiceId
        return true
    }
    private companion object {
        val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .callTimeout(60, TimeUnit.SECONDS).build()
    }
}
