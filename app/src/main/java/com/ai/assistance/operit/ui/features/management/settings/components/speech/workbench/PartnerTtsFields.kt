package com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench

import com.ai.assistance.operit.api.speech.tts.provider.remote.DeepSeekVoice
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.speech.tts.TtsServiceFactory.VoiceServiceType
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.TtsHttpConfig

@Composable
internal fun PartnerTtsFields(type: VoiceServiceType, config: TtsHttpConfig, update: (TtsHttpConfig) -> Unit) {
    val azure = type == VoiceServiceType.AZURE_TTS
    if (azure) SpeechWorkbenchField(
        stringResource(R.string.partner_azure_region), config.urlTemplate,
        { update(config.copy(urlTemplate = it)) }, placeholder = "eastus",
    )
    SpeechWorkbenchField(
        stringResource(R.string.speech_services_http_api_key), config.apiKey,
        { update(config.copy(apiKey = it)) }, secret = true,
        hint = if (type == VoiceServiceType.INWORLD_TTS) stringResource(R.string.partner_basic_hint) else "",
    )
    if (type == VoiceServiceType.DEEPSEEK_TTS) {
        var choosing by remember { mutableStateOf(false) }
        val voices = DeepSeekVoice.values().map { SpeechChoice(it.id, stringResource(it.label), it.id) }
        val title = stringResource(R.string.sv_voice_id)
        SpeechWorkbenchRow(title, voices.firstOrNull { it.id == config.voiceId }?.title.orEmpty(), { choosing = true })
        if (choosing) SpeechChoicePanel(
            title = title, choices = voices, selected = config.voiceId,
            onSelect = { update(config.copy(voiceId = it)); choosing = false },
            onDismiss = { choosing = false },
        )
        return
    }
    val modelHint = when (type) {
        VoiceServiceType.AZURE_TTS -> "en-US"
        VoiceServiceType.INWORLD_TTS -> "inworld-tts-2"
        VoiceServiceType.DEEPGRAM_TTS -> "aura-2-thalia-en"
        VoiceServiceType.ELEVENLABS_TTS -> "eleven_multilingual_v2"
        else -> error("非专用合成服务：$type")
    }
    SpeechWorkbenchField(
        stringResource(if (azure) R.string.partner_azure_locale else R.string.speech_services_openai_model),
        config.modelName, { update(config.copy(modelName = it)) }, placeholder = modelHint,
    )
    if (type != VoiceServiceType.DEEPGRAM_TTS) SpeechWorkbenchField(
        stringResource(R.string.speech_services_openai_voice_id), config.voiceId,
        { update(config.copy(voiceId = it)) }, placeholder = when (type) {
            VoiceServiceType.AZURE_TTS -> "en-US-ChristopherNeural"
            VoiceServiceType.INWORLD_TTS -> "Ashley"
            else -> "JBFqnCBsd6RMkjVDRZzb"
        },
    )
}
