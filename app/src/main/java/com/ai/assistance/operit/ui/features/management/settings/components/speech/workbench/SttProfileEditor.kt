package com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench

import com.ai.assistance.operit.api.speech.emptySttConfig
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.speech.stt.SttServiceFactory.SpeechServiceType
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.SttProfile

@Composable
internal fun SttProfileEditor(profile: SttProfile, added: Set<String>, onChange: (SttProfile) -> Unit) {
    var engines by remember { mutableStateOf(false) }
    val type = profile.serviceType
    val config = profile.httpConfig
    val local = type.onDevice
    val deepgram = type == SpeechServiceType.DEEPGRAM_STT
    Column {
        SpeechAttribute(stringResource(R.string.sv_provider), stringResource(type.titleRes())) { engines = true }
        CompositionLocalProvider(LocalSpeechProperties provides true) {
            if (type == SpeechServiceType.SHERPA_ONNX) {
                InstalledSpeechModelField(com.ai.assistance.operit.data.resources.models.SpeechModelPurpose.STT, config.localModelKey) { model ->
                    onChange(profile.copy(httpConfig = config.copy(localModelKey = model.key)))
                }
            }
            if (local) {
                Text(stringResource(if (type == SpeechServiceType.SHERPA_ONNX) R.string.hub_onnx_stt_hint else R.string.speech_workbench_local_stt_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (type == SpeechServiceType.DEEPSEEK_STT) {
                SpeechWorkbenchField(
                    stringResource(R.string.sv_secret), config.apiKey,
                    { onChange(profile.copy(httpConfig = config.copy(apiKey = it))) }, secret = true,
                )
                Text(stringResource(R.string.sv_deepseek_asr_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                SpeechWorkbenchField(
                    stringResource(R.string.sv_endpoint),
                    config.endpointUrl, { onChange(profile.copy(httpConfig = config.copy(endpointUrl = it))) },
                    placeholder = stringResource(if (deepgram) R.string.speech_services_deepgram_stt_url_placeholder else R.string.speech_services_openai_stt_url_placeholder),
                    hint = stringResource(if (deepgram) R.string.speech_services_deepgram_stt_url_hint else R.string.speech_services_openai_stt_url_hint),
                )
                SpeechWorkbenchField(
                    stringResource(R.string.sv_secret), config.apiKey, { onChange(profile.copy(httpConfig = config.copy(apiKey = it))) }, secret = true,
                )
                SpeechWorkbenchField(
                    stringResource(R.string.model), config.modelName, { onChange(profile.copy(httpConfig = config.copy(modelName = it))) },
                    placeholder = stringResource(if (deepgram) R.string.speech_services_deepgram_stt_model_placeholder else R.string.speech_services_openai_stt_model_placeholder),
                )
            }
        }
    }
    if (engines) SpeechProviderPicker(false, added, type.name, onDismiss = { engines = false }) { id ->
        val selected = SpeechServiceType.valueOf(id)
        if (selected != type) onChange(profile.copy(serviceType = selected, httpConfig = emptySttConfig(selected)))
        engines = false
    }
}
