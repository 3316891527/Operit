package com.ai.assistance.operit.ui.features.management.settings.model

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.config.model.RequestCapability
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

internal const val ToolCallPath = "m14 6 4-4m-4 4 4 4 4-4a6 6 0 0 1-8.3 7.2l-7.4 7.4a2.1 2.1 0 0 1-3-3l7.4-7.4A6 6 0 0 1 18 2"
private const val StreamPath = "M2 7h12m-9 5h13m-8 5h12M3 17h1"
internal const val ImagePath = "M6 3h12q3 0 3 3v12q0 3-3 3H6q-3 0-3-3V6q0-3 3-3Zm-3 14 5-5 4 4 3-3 6 6M17 8a1.5 1.5 0 1 1-3 0 1.5 1.5 0 1 1 3 0"
internal const val AudioPath = "M3 10v4m4.5-8v12M12 3v18m4.5-14v10M21 10v4"
internal const val VideoPath = "M5 5h9q2 0 2 2v10q0 2-2 2H5q-3 0-3-3V8q0-3 3-3Zm11 5 6-3v10l-6-3"

private const val SearchPath = "M20 20l-5-5M17 10a7 7 0 1 1-14 0 7 7 0 0 1 14 0"
internal const val ClockPath = "M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0M12 7v5l3 2"
private const val CachePath = "M4 5a8 3 0 1 0 16 0 8 3 0 1 0-16 0M4 5v14a8 3 0 0 0 16 0V5M4 12a8 3 0 0 0 16 0"

private data class CapabilityMark(val flag: Int, val path: String, val label: Int)

private val capabilityMarks = listOf(
    CapabilityMark(RequestCapability.STREAM, StreamPath, R.string.model_workspace_streaming),
    CapabilityMark(RequestCapability.TOOLS, ToolCallPath, R.string.model_workspace_tool_call),
    CapabilityMark(RequestCapability.IMAGE, ImagePath, R.string.model_workspace_images),
    CapabilityMark(RequestCapability.AUDIO, AudioPath, R.string.model_workspace_audio),
    CapabilityMark(RequestCapability.VIDEO, VideoPath, R.string.model_workspace_video),
    CapabilityMark(RequestCapability.CLOCK, ClockPath, R.string.mo_clock_icon),
    CapabilityMark(RequestCapability.GOOGLE_SEARCH, SearchPath, R.string.enable_google_search),
    CapabilityMark(RequestCapability.CODEX_SEARCH, SearchPath, R.string.enable_codex_web_search),
    CapabilityMark(RequestCapability.CLAUDE_CACHE, CachePath, R.string.enable_claude_1h_prompt_cache),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ModelCapabilityIcons(
    mask: Int,
    modifier: Modifier = Modifier.padding(top = 4.dp),
    iconSize: Dp = 15.dp,
    spacing: Dp = 9.dp,
) {
    if (mask == 0) return
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        capabilityMarks.forEach { mark ->
            if (mask and mark.flag != 0) {
                val label = stringResource(mark.label)
                Box(Modifier.semantics { contentDescription = label }) {
                    CapabilityIcon(mark.path, tint, iconSize)
                }
            }
        }
    }
}

internal data class ProviderCapabilitySwitch(
    val capability: ProviderCapability,
    val title: String,
    val description: String,
    val checked: Boolean,
    val onChange: (Boolean) -> Unit,
)

/** 每项能力直接随当前配置保存；不支持的媒体能力仍展示，但不可操作。 */
@Composable
internal fun ModelRequestCapabilities(
    streaming: Boolean,
    onStreamingChange: (Boolean) -> Unit,
    toolCall: Boolean,
    onToolCallChange: (Boolean) -> Unit,
    images: Boolean,
    onImagesChange: (Boolean) -> Unit,
    audio: Boolean,
    onAudioChange: (Boolean) -> Unit,
    video: Boolean,
    onVideoChange: (Boolean) -> Unit,
    supportsAudioVideo: Boolean,
    providerSwitch: ProviderCapabilitySwitch?,
) {
    val states = listOfNotNull(toolCall, streaming, images, audio && supportsAudioVideo, video && supportsAudioVideo, providerSwitch?.checked)
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 38.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.model_workspace_capabilities), Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall, color = secondary)
            Text(stringResource(R.string.model_workspace_capabilities_count, states.count { it }, states.size),
                style = MaterialTheme.typography.labelSmall, color = secondary)
        }
        CapabilityRow(StreamPath, stringResource(R.string.model_workspace_streaming), streaming, onStreamingChange,
            description = stringResource(R.string.model_link_hint_stream))
        CapabilityDivider()
        CapabilityRow(ToolCallPath, stringResource(R.string.model_workspace_tool_call), toolCall, onToolCallChange,
            description = stringResource(R.string.model_link_hint_tools))
        CapabilityDivider()
        CapabilityRow(ImagePath, stringResource(R.string.model_workspace_images), images, onImagesChange,
            description = stringResource(R.string.model_link_hint_images))
        CapabilityDivider()
        CapabilityRow(AudioPath, stringResource(R.string.model_workspace_audio), audio && supportsAudioVideo, onAudioChange, supportsAudioVideo,
            description = stringResource(R.string.model_link_hint_audio))
        CapabilityDivider()
        CapabilityRow(VideoPath, stringResource(R.string.model_workspace_video), video && supportsAudioVideo, onVideoChange, supportsAudioVideo,
            description = stringResource(R.string.model_link_hint_video))
        if (providerSwitch != null) {
            CapabilityDivider()
            val path = when (providerSwitch.capability) {
                ProviderCapability.CODEX_SEARCH, ProviderCapability.GOOGLE_SEARCH -> SearchPath
                ProviderCapability.CLAUDE_CACHE -> CachePath
            }
            CapabilityRow(path, providerSwitch.title, providerSwitch.checked, providerSwitch.onChange,
                description = providerSwitch.description)
        }
        if (!supportsAudioVideo) {
            Text(
                stringResource(R.string.model_workspace_media_unavailable),
                modifier = Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = secondary,
            )
        }
    }
}

@Composable
private fun CapabilityDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
}

@Composable
internal fun CapabilityRow(
    iconPath: String,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    description: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 48.dp)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CapabilityIcon(iconPath, colors.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.45f))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface.copy(alpha = if (enabled) 1f else 0.45f))
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        ModelLinkSwitch(checked, enabled)
    }
}

@Composable
internal fun CapabilityIcon(pathData: String, tint: Color, sizeDp: Dp = 16.dp) {
    val path = remember(pathData) { PathParser().parsePathString(pathData).toPath() }
    Canvas(Modifier.size(sizeDp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            drawPath(path, tint, style = Stroke(width = 1.75f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** 视觉轨道与原型等宽；无障碍与触控区域由整行提供。 */
@Composable
internal fun ModelLinkSwitch(checked: Boolean, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val track by animateColorAsState(
        when {
            !enabled -> colors.surfaceContainerHighest
            checked -> colors.primary
            else -> colors.onSurfaceVariant.copy(alpha = 0.42f)
        },
        label = "modelSwitchTrack",
    )
    val fraction by animateFloatAsState(if (checked != rtl) 1f else 0f, label = "modelSwitchThumb")
    val thumb = if (!enabled) colors.onSurface.copy(alpha = 0.35f)
        else if (checked) colors.onPrimary else colors.surface
    Canvas(Modifier.size(width = 36.dp, height = 21.dp)) {
        drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
        val radius = 7.5.dp.toPx()
        val inset = size.height / 2
        drawCircle(thumb, radius, center = Offset(inset + (size.width - 2 * inset) * fraction, center.y))
    }
}
