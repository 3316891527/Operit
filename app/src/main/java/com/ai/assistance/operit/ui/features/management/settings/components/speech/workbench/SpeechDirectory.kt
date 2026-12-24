package com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench

import com.ai.assistance.operit.api.speech.tts.provider.remote.DeepSeekVoice
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.speech.stt.SttServiceFactory.SpeechServiceType
import com.ai.assistance.operit.api.speech.tts.TtsServiceFactory.VoiceServiceType
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.SttProfile
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfile
import com.ai.assistance.operit.ui.common.icons.ProviderLogo
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import java.util.Locale

internal data class SpeechEntry(
    val id: String, val name: String, val type: String, val detail: String, val tts: Boolean, val model: String,
) {
    fun matches(query: String) = listOf(name, type, detail, model).any { it.contains(query, ignoreCase = true) }
}
internal val SpeechServiceType.onDevice: Boolean get() = this == SpeechServiceType.SHERPA_NCNN || this == SpeechServiceType.SHERPA_ONNX
internal fun speechGroup(type: String) = when (type) {
    "SIMPLE_TTS", "SHERPA_ONNX_TTS", "VITS_TTS", "SHERPA_ONNX", "SHERPA_NCNN" -> R.string.sv_device
    "HTTP_TTS", "OPENAI_TTS", "OPENAI_STT" -> R.string.sv_generic
    else -> R.string.sv_cloud
}
private fun providerSubtitle(context: Context, type: String): String = when (type) {
    "SIMPLE_TTS" -> "Android"
    "SHERPA_ONNX_TTS", "SHERPA_ONNX" -> "Sherpa ONNX"
    "VITS_TTS" -> context.getString(R.string.sv_legacy)
    "HTTP_TTS" -> context.getString(R.string.sv_template)
    "OPENAI_TTS", "OPENAI_STT" -> "HTTP"
    "OPENAI_WS_TTS" -> "WebSocket"
    else -> ""
}

internal fun TtsProfile.entry(context: Context): SpeechEntry {
    val provider = context.getString(serviceType.titleRes())
    val sound = when (serviceType) {
        VoiceServiceType.SHERPA_ONNX_TTS -> vitsConfig.installedModelKey
        VoiceServiceType.VITS_TTS -> vitsConfig.packagePath.substringAfterLast('/')
        VoiceServiceType.HTTP_TTS -> httpConfig.httpMethod
        VoiceServiceType.DEEPSEEK_TTS -> DeepSeekVoice.values().firstOrNull { it.id == httpConfig.voiceId }
            ?.let { context.getString(it.label) }.orEmpty()
        else -> httpConfig.voiceId.ifBlank { httpConfig.modelName }
    }
    val detail = listOfNotNull(provider.takeUnless { it == name }, sound.takeIf(String::isNotBlank),
        if (TtsProfileDraft(this).adjustmentControls().rate) String.format(Locale.ROOT, "%.2f×", speechRate) else null)
    return SpeechEntry(id, name, serviceType.name, detail.joinToString(" · "), true, httpConfig.modelName)
}
internal fun SttProfile.entry(context: Context): SpeechEntry {
    val provider = context.getString(serviceType.titleRes())
    val model = if (serviceType.onDevice) httpConfig.localModelKey else httpConfig.modelName
    return SpeechEntry(id, name, serviceType.name, listOf(provider, model).filter { it.isNotBlank() && it != name }.joinToString(" · "), false, model)
}

@Composable
internal fun SpeechMark(key: String, size: Dp = 25.dp) {
    val brand = when (key) {
        "DEEPSEEK_TTS", "DEEPSEEK_STT" -> "DEEPSEEK"
        "OPENAI_TTS", "OPENAI_WS_TTS", "OPENAI_STT" -> "OPENAI"
        "SILICONFLOW_TTS", "DOUBAO_TTS", "MIMO_TTS", "MINIMAX_TTS" -> key.removeSuffix("_TTS")
        else -> null
    }
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        when {
            brand != null -> ProviderLogo(brand, size = size)
            key.startsWith("DEEPGRAM_") -> Canvas(Modifier.fillMaxSize()) {
                val u = this.size.width / 24
                val ink = Color(0xFF11B99A)
                drawPath(Path().apply {
                    moveTo(4*u, 15*u); lineTo(4*u, 4*u); lineTo(12*u, 4*u)
                    cubicTo(23*u,4*u,23*u,20*u,12*u,20*u); lineTo(3*u,20*u)
                }, ink, style = Stroke(width = u*3))
                drawCircle(ink, u*3.2f, Offset(u*11.5f, u*12))
            }
            key.startsWith("SHERPA_ONNX") -> Canvas(Modifier.fillMaxSize()) {
                val u = this.size.width / 24
                drawPath(Path().apply {
                    moveTo(2*u,19*u); lineTo(10*u,5*u); lineTo(14*u,12*u); lineTo(16*u,9*u); lineTo(22*u,19*u); close()
                    moveTo(10*u,19*u); lineTo(14*u,12*u)
                }, colors.primary, style = Stroke(width = u*1.7f))
            }
            key == "ELEVENLABS_TTS" -> Text("Ⅱ", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            else -> Icon(when (key) {
                "SIMPLE_TTS" -> Icons.Default.Android
                "SHERPA_NCNN" -> Icons.Default.Memory
                "VITS_TTS" -> Icons.Default.Layers
                "HTTP_TTS" -> Icons.Default.Code
                "INWORLD_TTS" -> Icons.Default.Public
                else -> Icons.Default.Cloud
            }, null, Modifier.size(size), tint = when (key) {
                "SIMPLE_TTS" -> Color(0xFF38B982)
                "AZURE_TTS" -> Color(0xFF2587DF)
                else -> colors.onSurfaceVariant
            })
        }
    }
}

@Composable
internal fun SpeechEntryRow(entry: SpeechEntry, selected: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 70.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        SpeechMark(entry.type)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(entry.name, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                if (speechGroup(entry.type) == R.string.sv_device) Text(stringResource(R.string.sv_local),
                    Modifier.border(.5.dp, colors.outlineVariant, RoundedCornerShape(5.dp)).padding(horizontal = 5.dp),
                    fontSize = 11.sp, color = colors.onSurfaceVariant)
            }
            if (entry.detail.isNotEmpty()) Text(entry.detail, fontSize = 12.sp, color = colors.onSurfaceVariant,
                overflow = TextOverflow.Ellipsis, maxLines = 1)
        }
        Icon(if (selected) Icons.Default.Check else Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
            Modifier.size(17.dp), tint = if (selected) colors.primary else colors.onSurfaceVariant)
    }
}

@Composable
internal fun SpeechProviderPicker(
    tts: Boolean, added: Set<String>, selected: String = "", onDismiss: () -> Unit, onSelect: (String) -> Unit,
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val options = if (tts) VoiceServiceType.values().map { it.name to context.getString(it.titleRes()) }
        else SpeechServiceType.values().map { it.name to context.getString(it.titleRes()) }
    val filtered = options.filter { (key, title) ->
        listOf(key, title, providerSubtitle(context, key), context.getString(speechGroup(key))).any { it.contains(query.trim(), true) }
    }
    val colors = MaterialTheme.colorScheme
    SpeechWorkbenchSheet(stringResource(if (tts) R.string.sv_tts_providers else R.string.sv_stt_providers) + "  ${filtered.size}", onDismiss) {
        SpeechWorkbenchField(stringResource(R.string.search), query, { query = it }, placeholder = stringResource(R.string.sv_search_hint))
        if (filtered.isEmpty()) Text(stringResource(R.string.speech_workbench_empty_choices), color = MaterialTheme.colorScheme.onSurface)
        listOf(R.string.sv_cloud, R.string.sv_device, R.string.sv_generic).forEach { group ->
            val items = filtered.filter { speechGroup(it.first) == group }
            if (items.isNotEmpty()) {
                Column {
                    SpeechSectionLabel(stringResource(group), items.size.toString())
                    items.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            pair.forEach { (key, label) ->
                                val shape = RoundedCornerShape(9.dp)
                                Row(Modifier.weight(1f).clip(shape)
                                    .then(if (selected == key) Modifier.border(1.dp, colors.primary, shape) else Modifier)
                                    .clickable { onSelect(key) }.heightIn(min = 54.dp).padding(horizontal = 5.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    SpeechMark(key, 21.dp)
                                    Column(Modifier.weight(1f, fill = false)) {
                                        Text(label, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                                        val subtitle = providerSubtitle(context, key)
                                        if (subtitle.isNotBlank()) Text(subtitle, fontSize = 11.sp, lineHeight = 14.sp, color = colors.onSurfaceVariant)
                                    }
                                    if (key in added) AddedDot()
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AddedDot(); Text(stringResource(R.string.sv_added), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun AddedDot() = Box(Modifier.size(6.dp).background(Color(0xFF36B984), CircleShape))
