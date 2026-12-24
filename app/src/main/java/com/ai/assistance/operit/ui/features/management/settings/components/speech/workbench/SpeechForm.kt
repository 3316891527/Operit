package com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench

import com.ai.assistance.operit.api.speech.emptyTtsConfig
import com.ai.assistance.operit.api.speech.emptySttConfig
import com.ai.assistance.operit.api.speech.tts.provider.remote.DeepSeekVoice
import com.ai.assistance.operit.api.speech.stt.SttServiceFactory
import com.ai.assistance.operit.api.speech.stt.SttServiceFactory.SpeechServiceType
import com.ai.assistance.operit.api.speech.tts.TtsServiceFactory
import com.ai.assistance.operit.api.speech.tts.TtsServiceFactory.VoiceServiceType
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.SttProfile
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfile
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 详情归属由档案 ID 决定，不由当前服务决定。新建草稿不占用持久化 ID。 */
internal sealed class SpeechForm(val id: String, val name: String, val type: String, val updated: Long) {
    data class Read(val draft: TtsProfileDraft) : SpeechForm(
        draft.profile.id, draft.profile.name, draft.profile.serviceType.name, draft.profile.updatedAt,
    )
    data class Listen(val profile: SttProfile) : SpeechForm(
        profile.id, profile.name, profile.serviceType.name, profile.updatedAt,
    )

    fun renamed(value: String): SpeechForm = when (this) {
        is Read -> Read(draft.copy(profile = draft.profile.copy(name = value)))
        is Listen -> Listen(profile.copy(name = value))
    }

    fun ready(): Boolean = when (this) {
        is Read -> draft.profile.readyForSpeech()
        is Listen -> with(profile.httpConfig) {
            when (profile.serviceType) {
                SpeechServiceType.SHERPA_NCNN -> true
                SpeechServiceType.SHERPA_ONNX -> localModelKey.isNotBlank()
                SpeechServiceType.DEEPSEEK_STT -> apiKey.isNotBlank()
                SpeechServiceType.OPENAI_STT, SpeechServiceType.DEEPGRAM_STT ->
                    endpointUrl.isHttp() && apiKey.isNotBlank() && modelName.isNotBlank() &&
                        (profile.serviceType != SpeechServiceType.OPENAI_STT || endpointUrl.contains("/audio/transcriptions"))
            }
        }
    }
}

private fun String.isHttp() = startsWith("https://") || startsWith("http://")

internal fun TtsProfile.readyForSpeech(): Boolean = with(httpConfig) {
    val credentials = apiKey.isNotBlank() && modelName.isNotBlank()
    when (serviceType) {
        VoiceServiceType.SIMPLE_TTS -> true
        VoiceServiceType.VITS_TTS -> vitsConfig.packagePath.isNotBlank()
        VoiceServiceType.SHERPA_ONNX_TTS -> vitsConfig.installedModelKey.isNotBlank()
        VoiceServiceType.HTTP_TTS -> urlTemplate.isHttp()
        VoiceServiceType.OPENAI_TTS -> urlTemplate.isHttp() && urlTemplate.contains("/audio/speech") && credentials && voiceId.isNotBlank()
        VoiceServiceType.OPENAI_WS_TTS -> (urlTemplate.startsWith("wss://") || urlTemplate.startsWith("ws://")) && credentials && voiceId.isNotBlank()
        VoiceServiceType.ELEVENLABS_TTS -> credentials && voiceId.trim() !in listOf("", ".", "..")
        VoiceServiceType.DEEPSEEK_TTS -> apiKey.isNotBlank() && DeepSeekVoice.accepts(voiceId)
        VoiceServiceType.DEEPGRAM_TTS -> credentials
        VoiceServiceType.AZURE_TTS -> credentials && voiceId.isNotBlank() && urlTemplate.isNotBlank()
        VoiceServiceType.INWORLD_TTS -> credentials && voiceId.isNotBlank()
        VoiceServiceType.DOUBAO_TTS -> credentials
        VoiceServiceType.SILICONFLOW_TTS -> apiKey.isNotBlank() && voiceId.isNotBlank()
        VoiceServiceType.MINIMAX_TTS, VoiceServiceType.MIMO_TTS -> apiKey.isNotBlank()
    }
}

/** 切换协议时重建结构化文本，防止旧请求头、正文和本地推理参数被草稿重新写回。 */
internal fun TtsProfileDraft.withProvider(selected: VoiceServiceType): TtsProfileDraft {
    if (selected == profile.serviceType) return this
    return TtsProfileDraft(profile.copy(
        serviceType = selected,
        httpConfig = emptyTtsConfig(selected),
        vitsConfig = SpeechServicesPreferences.DEFAULT_VITS_TTS_PACKAGE_CONFIG,
        speechRate = if (selected == VoiceServiceType.INWORLD_TTS) profile.speechRate.coerceIn(.5f, 1.5f) else profile.speechRate,
    ))
}

internal fun newSpeechForm(tts: Boolean, type: String, name: String): SpeechForm =
    if (tts) {
        val service = VoiceServiceType.valueOf(type)
        SpeechForm.Read(TtsProfileDraft(TtsProfile(
            id = "", name = name, serviceType = service,
            httpConfig = emptyTtsConfig(service),
            vitsConfig = SpeechServicesPreferences.DEFAULT_VITS_TTS_PACKAGE_CONFIG,
            cleanerRegexs = SpeechServicesPreferences.DEFAULT_TTS_CLEANER_REGEXS,
            speechRate = SpeechServicesPreferences.DEFAULT_TTS_SPEECH_RATE,
            pitch = SpeechServicesPreferences.DEFAULT_TTS_PITCH, createdAt = 0L, updatedAt = 0L,
        )))
    } else {
        val service = SpeechServiceType.valueOf(type)
        SpeechForm.Listen(SttProfile("", name, service, emptySttConfig(service), 0L, 0L))
    }

internal fun uniqueSpeechName(base: String, names: Collection<String>): String {
    if (base !in names) return base
    var number = 2
    while ("$base $number" in names) number++
    return "$base $number"
}

internal suspend fun SpeechForm.insert(prefs: SpeechServiceProfilesPreferences, activate: Boolean): String {
    val created = when (this) {
        is SpeechForm.Read -> prefs.addTtsProfile(name, draft.toProfile(), activate).id
        is SpeechForm.Listen -> prefs.addSttProfile(name, profile, activate).id
    }
    if (activate) resetSpeechEngine(this is SpeechForm.Read)
    return created
}

internal suspend fun SpeechForm.update(prefs: SpeechServiceProfilesPreferences): SpeechForm {
    val saved = when (this) {
        is SpeechForm.Read -> SpeechForm.Read(TtsProfileDraft(prefs.updateTtsProfile(draft.toProfile())))
        is SpeechForm.Listen -> SpeechForm.Listen(prefs.updateSttProfile(profile))
    }
    val active = when (this) {
        is SpeechForm.Read -> prefs.getCurrentTtsProfile().id == id
        is SpeechForm.Listen -> prefs.getCurrentSttProfile().id == id
    }
    if (active) resetSpeechEngine(this is SpeechForm.Read)
    return saved
}

internal suspend fun resetSpeechEngine(tts: Boolean) = withContext(Dispatchers.IO) {
    if (tts) TtsServiceFactory.resetInstance() else SttServiceFactory.resetInstance()
}
