package com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench



import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.speech.tts.TtsServiceFactory.VoiceServiceType
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfile
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.TtsHttpConfig
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import com.ai.assistance.operit.api.speech.tts.provider.remote.DoubaoVoiceProvider
import com.ai.assistance.operit.api.speech.tts.HttpTtsResponsePipelineStep
import com.ai.assistance.operit.api.speech.tts.provider.remote.MimoVoiceProvider
import com.ai.assistance.operit.api.speech.tts.provider.remote.OpenAIRealtimeVoiceProvider
import com.ai.assistance.operit.api.speech.tts.provider.remote.OpenAIVoiceProvider
import com.ai.assistance.operit.api.speech.tts.provider.remote.SiliconFlowVoiceProvider
import com.ai.assistance.operit.api.speech.tts.provider.local.SimpleVoiceProvider
import com.ai.assistance.operit.api.speech.tts.TtsService
import com.ai.assistance.operit.api.speech.tts.catalog.VoiceListFetcher

@Composable
internal fun TtsProfileEditor(draft: TtsProfileDraft, added: Set<String>, onChange: (TtsProfileDraft) -> Unit) {
    val profile = draft.profile
    val config = profile.httpConfig
    val type = profile.serviceType
    val adjustments = draft.adjustmentControls()
    var enginePanel by remember { mutableStateOf(false) }
    fun updateConfig(updated: TtsHttpConfig) { onChange(draft.copy(profile = profile.copy(httpConfig = updated))) }
    var advanced by remember(type) { mutableStateOf(false) }
    Column {
        SpeechAttribute(stringResource(R.string.sv_provider), stringResource(type.titleRes())) { enginePanel = true }
        key(type) {
            CompositionLocalProvider(LocalSpeechProperties provides true) {
                when (type) {
                    VoiceServiceType.SIMPLE_TTS -> SystemTtsFields(profile, ::updateConfig)
                    VoiceServiceType.SHERPA_ONNX_TTS -> {
                        InstalledSpeechModelField(com.ai.assistance.operit.data.resources.models.SpeechModelPurpose.TTS, profile.vitsConfig.installedModelKey) { model ->
                            onChange(draft.copy(profile = profile.copy(vitsConfig = profile.vitsConfig.copy(installedModelKey = model.key, speakerId = "0"))))
                        }
                        InstalledSpeechSpeakerField(profile.vitsConfig.installedModelKey, profile.vitsConfig.speakerId) { speakerId ->
                            onChange(draft.copy(profile = profile.copy(vitsConfig = profile.vitsConfig.copy(speakerId = speakerId))))
                        }
                    }
                    VoiceServiceType.ELEVENLABS_TTS,
                    VoiceServiceType.DEEPSEEK_TTS,
                    VoiceServiceType.DEEPGRAM_TTS,
                    VoiceServiceType.AZURE_TTS,
                    VoiceServiceType.INWORLD_TTS,
                    -> PartnerTtsFields(type, config, ::updateConfig)
                    VoiceServiceType.VITS_TTS -> {
                        SpeechWorkbenchField(stringResource(R.string.speech_services_vits_package_path), profile.vitsConfig.packagePath, { onChange(draft.copy(profile = profile.copy(vitsConfig = profile.vitsConfig.copy(packagePath = it)))) }, placeholder = stringResource(R.string.speech_services_vits_package_path_placeholder), hint = stringResource(R.string.speech_services_vits_package_path_hint))
                        SpeechWorkbenchField(stringResource(R.string.speech_services_vits_speaker_id), profile.vitsConfig.speakerId, { onChange(draft.copy(profile = profile.copy(vitsConfig = profile.vitsConfig.copy(speakerId = it)))) }, hint = stringResource(R.string.speech_services_vits_speaker_id_hint))
                    }
                    else -> {
                        if (type != VoiceServiceType.SILICONFLOW_TTS) SpeechWorkbenchField(
                            stringResource(if (type == VoiceServiceType.HTTP_TTS) R.string.speech_services_http_url_template else R.string.sv_endpoint), config.urlTemplate, { updateConfig(config.copy(urlTemplate = it)) },
                            placeholder = stringResource(type.urlPlaceholder()),
                            hint = if (type == VoiceServiceType.HTTP_TTS) "" else stringResource(type.urlHint()),
                        )
                        SpeechWorkbenchField(
                            stringResource(if (type == VoiceServiceType.DOUBAO_TTS) R.string.speech_services_doubao_token else R.string.sv_secret),
                            config.apiKey, { updateConfig(config.copy(apiKey = it)) }, secret = true,
                        )
                        if (type != VoiceServiceType.HTTP_TTS) OnlineTtsVoiceFields(profile, ::updateConfig)
                    }
                }
            }
        }
        if (type == VoiceServiceType.HTTP_TTS) {
            SpeechWorkbenchRow(stringResource(R.string.sv_request), config.httpMethod, { advanced = true }, icon = Icons.Default.Code)
            if (advanced) HttpSpeechOptions(draft, { advanced = false }, onChange)
        }
        if (type == VoiceServiceType.VITS_TTS) {
            val label = stringResource(R.string.speech_services_vits_options)
            val invalid = stringResource(R.string.speech_services_vits_options_error)
            SpeechWorkbenchRow(label, "JSON", { advanced = true })
            if (advanced) SpeechTextDialog(label, draft.options, { advanced = false }, multiline = true,
                validate = { if (runCatching { parseStringMap(it) }.isFailure) invalid else null }) {
                onChange(draft.copy(options = it))
            }
        }
        SpeechDivider()
        if (adjustments.rate || adjustments.pitch) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.sv_voice), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                TextButton(onClick = { onChange(draft.copy(profile = profile.copy(speechRate = 1f, pitch = 1f))) }) {
                    Text(stringResource(R.string.reset_to_default))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                if (adjustments.rate) Column(Modifier.weight(1f)) {
                    SpeechGain(stringResource(R.string.sv_rate), profile.speechRate, if (type == VoiceServiceType.INWORLD_TTS) 1.5f else 2f) {
                        onChange(draft.copy(profile = profile.copy(speechRate = it)))
                    }
                }
                if (adjustments.pitch) Column(Modifier.weight(1f)) {
                    SpeechGain(stringResource(R.string.sv_pitch), profile.pitch, 2f) {
                        onChange(draft.copy(profile = profile.copy(pitch = it)))
                    }
                }
            }
            if (type == VoiceServiceType.MIMO_TTS) Text(stringResource(R.string.speech_workbench_mimo_adjustment_hint),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SpeechRules(profile) { onChange(draft.copy(profile = it)) }
    }
    if (enginePanel) SpeechProviderPicker(
        tts = true, added = added,
        selected = type.name,
        onSelect = { name ->
            val selected = VoiceServiceType.valueOf(name)
            if (selected != type) onChange(draft.withProvider(selected))
            enginePanel = false
        },
        onDismiss = { enginePanel = false },
    )
}

@Composable
private fun SystemTtsFields(profile: TtsProfile, onChange: (TtsHttpConfig) -> Unit) {
    val context = LocalContext.current
    val config = profile.httpConfig
    var panel by remember { mutableStateOf<String?>(null) }
    var voices by remember { mutableStateOf<List<TtsService.Voice>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableStateOf(0) }
    LaunchedEffect(panel, revision) {
        if (panel == null) return@LaunchedEffect
        loading = true
        error = null
        var provider: SimpleVoiceProvider? = null
        try {
            provider = SimpleVoiceProvider(context.applicationContext, config.localeTag, config.voiceId)
            voices = provider.getAvailableVoices().distinctBy { it.id }
        } catch (failure: CancellationException) { throw failure
        } catch (failure: Exception) {
            AppLogger.e("SpeechTtsChoices", "读取系统音色失败", failure)
            error = failure.localizedMessage ?: failure.javaClass.simpleName
        } finally { provider?.shutdown(); loading = false }
    }
    SpeechWorkbenchRow(stringResource(R.string.speech_services_simple_tts_locale), config.localeTag.ifBlank { stringResource(R.string.speech_services_simple_tts_locale_follow_system) }, { panel = "language" })
    SpeechWorkbenchRow(stringResource(R.string.speech_services_simple_tts_voice), voices.firstOrNull { it.id == config.voiceId }?.name ?: config.voiceId.ifBlank { stringResource(R.string.speech_services_simple_tts_voice_default) }, { panel = "voice" })
    val selection = panel
    if (selection != null) {
        val choices = if (selection == "language") listOf(SpeechChoice("", context.getString(R.string.speech_services_simple_tts_locale_follow_system))) + voices.map { it.locale }.filter(String::isNotBlank).distinct().sorted().map { SpeechChoice(it, it) }
        else listOf(SpeechChoice("", context.getString(R.string.speech_services_simple_tts_voice_default))) + voices.filter { config.localeTag.isBlank() || it.locale.equals(config.localeTag, true) }.map { SpeechChoice(it.id, it.name, "${it.locale} · ${it.id}") }
        SpeechChoicePanel(
            title = stringResource(if (selection == "language") R.string.speech_services_simple_tts_locale else R.string.speech_services_simple_tts_voice_select),
            choices = choices, selected = if (selection == "language") config.localeTag else config.voiceId,
            loading = loading, error = error, onRefresh = { revision++ },
            manualValue = if (selection == "language") config.localeTag else config.voiceId,
            onSelect = { value ->
                if (selection == "language") onChange(config.copy(localeTag = value, voiceId = if (value.equals(config.localeTag, true)) config.voiceId else ""))
                else {
                    val selectedVoice = voices.firstOrNull { it.id == value }
                    val locale = if (config.localeTag.isBlank() && selectedVoice != null) selectedVoice.locale else config.localeTag
                    onChange(config.copy(voiceId = value, localeTag = locale))
                }
                panel = null
            }, onDismiss = { panel = null },
        )
    }
}

@Composable
private fun OnlineTtsVoiceFields(profile: TtsProfile, onChange: (TtsHttpConfig) -> Unit) {
    val context = LocalContext.current
    val config = profile.httpConfig
    val type = profile.serviceType
    var panel by remember(type) { mutableStateOf<String?>(null) }
    var remoteVoices by remember(type, config.urlTemplate, config.apiKey) { mutableStateOf<List<TtsService.Voice>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember(type, config.urlTemplate, config.apiKey) { mutableStateOf<String?>(null) }
    var revision by remember(type, config.urlTemplate, config.apiKey) { mutableStateOf(0) }
    val presets = remember(type) { when (type) {
        VoiceServiceType.SILICONFLOW_TTS -> SiliconFlowVoiceProvider.getAvailableVoices(context)
        VoiceServiceType.MIMO_TTS -> MimoVoiceProvider.AVAILABLE_VOICES
        VoiceServiceType.DOUBAO_TTS -> DoubaoVoiceProvider.AVAILABLE_VOICES
        VoiceServiceType.OPENAI_WS_TTS -> OpenAIRealtimeVoiceProvider.AVAILABLE_VOICES
        VoiceServiceType.OPENAI_TTS -> OpenAIVoiceProvider.AVAILABLE_VOICES
        else -> emptyList()
    } }
    LaunchedEffect(revision, type, config.urlTemplate, config.apiKey) {
        error = null
        if (revision == 0 || type != VoiceServiceType.OPENAI_TTS || config.urlTemplate.isBlank()) return@LaunchedEffect
        loading = true
        try {
            remoteVoices = VoiceListFetcher.getVoicesList(apiKey = config.apiKey, ttsEndpointUrl = config.urlTemplate).getOrThrow()
        } catch (failure: CancellationException) { throw failure
        } catch (failure: Exception) {
            AppLogger.e("SpeechTtsChoices", "读取服务音色失败", failure)
            error = failure.localizedMessage ?: failure.javaClass.simpleName
        } finally { loading = false }
    }
    SpeechWorkbenchField(
        stringResource(if (type == VoiceServiceType.DOUBAO_TTS) R.string.speech_services_doubao_appid else R.string.model),
        config.modelName, { onChange(config.copy(modelName = it)) },
    )
    SpeechAttribute(stringResource(R.string.sv_voice_id), config.voiceId) { panel = "voice" }
    if (panel != null) SpeechChoicePanel(
        title = stringResource(R.string.speech_services_openai_voice_select),
        choices = (remoteVoices + presets).distinctBy { it.id }.map { SpeechChoice(it.id, it.name, it.id) },
        selected = config.voiceId,
        onSelect = { onChange(config.copy(voiceId = it)); panel = null },
        onDismiss = { panel = null }, manualValue = config.voiceId,
        loading = loading, error = error,
        onRefresh = if (type == VoiceServiceType.OPENAI_TTS && config.urlTemplate.isNotBlank()) ({ revision++ }) else null,
    )
}

private fun VoiceServiceType.urlPlaceholder(): Int = when (this) {
    VoiceServiceType.HTTP_TTS -> R.string.speech_services_http_url_placeholder
    VoiceServiceType.MINIMAX_TTS -> R.string.speech_services_minimax_url_placeholder
    VoiceServiceType.MIMO_TTS -> R.string.speech_services_mimo_url_placeholder
    VoiceServiceType.DOUBAO_TTS -> R.string.speech_services_doubao_url_placeholder
    VoiceServiceType.OPENAI_WS_TTS -> R.string.speech_services_openai_ws_url_placeholder
    else -> R.string.speech_services_openai_url_placeholder
}
private fun VoiceServiceType.urlHint(): Int = when (this) {
    VoiceServiceType.MINIMAX_TTS -> R.string.speech_services_minimax_url_hint
    VoiceServiceType.MIMO_TTS -> R.string.speech_services_mimo_url_hint
    VoiceServiceType.DOUBAO_TTS -> R.string.speech_services_doubao_url_hint
    VoiceServiceType.OPENAI_WS_TTS -> R.string.speech_services_openai_ws_url_hint
    else -> R.string.speech_services_openai_url_hint
}

/** 高级字段在对话框中一并确认，避免把半段 JSON 或取消的请求头写入自动保存队列。 */
@Composable
private fun HttpSpeechOptions(original: TtsProfileDraft, dismiss: () -> Unit, apply: (TtsProfileDraft) -> Unit) {
    var config by remember { mutableStateOf(original.profile.httpConfig) }
    var headers by remember { mutableStateOf(original.headers) }
    var pipeline by remember { mutableStateOf(original.responsePipeline) }
    val validHeaders = remember(headers) { runCatching { parseStringMap(headers) }.isSuccess }
    val validPipeline = remember(pipeline) { runCatching { HttpTtsResponsePipelineStep.parseList(pipeline) }.isSuccess }
    SpeechWorkbenchSheet(stringResource(R.string.sv_request), dismiss) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("GET", "POST").forEach { method ->
                FilterChip(selected = config.httpMethod == method, label = { Text(method) },
                    onClick = { config = config.copy(httpMethod = method) })
            }
        }
        SpeechWorkbenchField(stringResource(R.string.speech_services_http_content_type), config.contentType,
            { config = config.copy(contentType = it) })
        SpeechWorkbenchField(stringResource(R.string.speech_services_http_headers), headers, { headers = it },
            multiline = true, error = if (!validHeaders) stringResource(R.string.speech_services_http_headers_error) else null)
        if (config.httpMethod == "POST") SpeechWorkbenchField(
            stringResource(R.string.speech_services_http_request_body), config.requestBody,
            { config = config.copy(requestBody = it) }, multiline = true,
            placeholder = stringResource(R.string.speech_services_http_request_body_placeholder),
        )
        SpeechWorkbenchField(stringResource(R.string.speech_services_http_response_pipeline), pipeline, { pipeline = it },
            multiline = true, hint = stringResource(R.string.speech_services_http_response_pipeline_hint),
            error = if (!validPipeline) stringResource(R.string.speech_services_http_response_pipeline_error) else null)
        SpeechActions(dismiss, validHeaders && validPipeline, {
            apply(original.copy(profile = original.profile.copy(httpConfig = config), headers = headers, responsePipeline = pipeline))
            dismiss()
        })
    }
}
