package com.ai.assistance.operit.ui.features.conversation.chat.modules.attachments

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.speech.audio.AudioAttachmentRecorder
import com.ai.assistance.operit.ui.features.conversation.chat.modules.voice.VoiceWaveform
import com.ai.assistance.operit.ui.features.conversation.chat.modules.voice.voiceDurationLabel
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

/** 附件录音只提供点按操作，遮罩拦截触摸但不发送消息，也不接管系统边缘手势。 */
@Composable
internal fun AudioAttachmentOverlay(
    levels: List<Float>,
    elapsedMs: Long,
    finishing: Boolean,
    onCancel: () -> Unit,
    onFinish: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val ready = elapsedMs > 0L && !finishing
    val surface = colors.surface
    Surface(modifier = Modifier.fillMaxSize(), color = Color.Transparent) {
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Brush.verticalGradient(
                0f to surface.copy(alpha = .24f), .48f to surface.copy(alpha = .88f),
                .78f to surface, 1f to surface,
            )).safeDrawingPadding(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            val compact = maxHeight < 460.dp
            val actionSpacing = if (compact) 16.dp else (maxHeight * .07f).coerceAtMost(65.dp)
            Column(
                Modifier.widthIn(max = 388.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(top = 12.dp, bottom = if (compact) 16.dp else (maxHeight * .10f).coerceAtMost(108.dp)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.fillMaxWidth(.68f).background(colors.primary, RoundedCornerShape(if (compact) 19.dp else 27.dp))
                        .padding(horizontal = 20.dp, vertical = if (compact) 8.dp else 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 9.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(voiceDurationLabel(elapsedMs), color = colors.onPrimary, style = MaterialTheme.typography.titleMedium)
                        Text(" / " + voiceDurationLabel(AudioAttachmentRecorder.MAX_DURATION_MS),
                            color = colors.onPrimary.copy(alpha = .8f), style = MaterialTheme.typography.labelMedium)
                    }
                    VoiceWaveform(levels, Modifier.fillMaxWidth().height(if (compact) 23.dp else 34.dp),
                        live = true, color = colors.onPrimary)
                }
                Canvas(Modifier.size(20.dp, 10.dp)) {
                    drawPath(Path().apply {
                        moveTo(0f, 0f)
                        lineTo(size.width, 0f)
                        lineTo(size.width / 2f, size.height)
                        close()
                    }, colors.primary)
                }
                Spacer(Modifier.height(if (compact) 8.dp else 18.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ready) Box(Modifier.size(7.dp).background(colors.error, CircleShape))
                    Text(stringResource(when {
                        finishing -> R.string.voice_message_finishing
                        ready -> R.string.voice_message_recording
                        else -> R.string.voice_message_preparing
                    }), style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                }
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.attachment_record_hint), style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
                Spacer(Modifier.height(actionSpacing))
                Row(Modifier.fillMaxWidth(.94f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    val size = Modifier.weight(1f).heightIn(min = if (compact) 44.dp else 52.dp)
                    val padding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    Button(onClick = onCancel, modifier = size, contentPadding = padding,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceContainerHighest,
                            contentColor = colors.onSurface)) {
                        Icon(Icons.Default.Close, null, Modifier.size(20.dp), tint = colors.onSurface)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.cancel), color = colors.onSurface)
                    }
                    Button(onClick = onFinish, enabled = ready, modifier = size, contentPadding = padding) {
                        val ink = if (ready) colors.onPrimary else colors.onSurface.copy(alpha = .38f)
                        Icon(Icons.Default.Check, null, Modifier.size(20.dp), tint = ink)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.done), color = ink)
                    }
                }
            }
        }
    }
}
