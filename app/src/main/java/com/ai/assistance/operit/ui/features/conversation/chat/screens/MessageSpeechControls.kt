package com.ai.assistance.operit.ui.features.conversation.chat.screens

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlin.math.roundToInt

/** 按可移动区域保存相对位置。收起、旋转和分屏后，操作按钮仍在可视范围内。 */
@Composable
internal fun MessageSpeechControls(
    bottomInset: Dp,
    role: String,
    excerpt: String,
    paused: Boolean,
    playing: Boolean,
    onToggle: () -> Unit,
    onStop: () -> Unit,
) {
    var compact by remember { mutableStateOf(false) }
    var x by rememberSaveable { mutableFloatStateOf(1f) }
    var y by rememberSaveable { mutableFloatStateOf(-1f) }
    val colors = MaterialTheme.colorScheme
    val status = stringResource(when {
        paused -> R.string.message_speech_paused
        playing -> R.string.message_speech_playing
        else -> R.string.read_message
    })
    BoxWithConstraints(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = bottomInset + 12.dp)) {
        val roomForExcerpt = maxHeight >= 172.dp
        var size by remember { mutableStateOf(IntSize.Zero) }
        val maxX = (constraints.maxWidth - size.width).coerceAtLeast(0)
        val maxY = (constraints.maxHeight - size.height).coerceAtLeast(0)
        val lift = with(LocalDensity.current) { 68.dp.roundToPx() }.coerceAtMost(maxY)
        val position = Modifier.absoluteOffset {
            val top = if (y < 0f) maxY - lift else (y * maxY).roundToInt()
            IntOffset((x * maxX).roundToInt(), top.coerceIn(0, maxY))
        }.onSizeChanged { size = it }
        val drag = Modifier.pointerInput(maxX, maxY, lift) {
            detectDragGestures { change, delta ->
                change.consume()
                if (maxX > 0) x = (x + delta.x / maxX).coerceIn(0f, 1f)
                if (maxY > 0) {
                    val top = if (y < 0f) (maxY - lift).toFloat() else y * maxY
                    y = ((top + delta.y) / maxY).coerceIn(0f, 1f)
                }
            }
        }
        if (compact) {
            Surface(onClick = { compact = false }, modifier = position.then(drag),
                shape = RoundedCornerShape(24.dp), shadowElevation = 5.dp, color = colors.surfaceContainerHigh) {
                Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.common_expand), tint = colors.onSurface)
                    Text(status, color = colors.onSurface, style = MaterialTheme.typography.labelLarge)
                }
            }
        } else {
            Surface(modifier = position.widthIn(max = 288.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp), shadowElevation = 7.dp, color = colors.surfaceContainerHigh) {
                Column(Modifier.padding(start = 16.dp, end = 8.dp, bottom = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(drag.weight(1f).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = colors.onSurface, modifier = Modifier.size(20.dp))
                            Text(role.ifBlank { stringResource(R.string.read_message) }, style = MaterialTheme.typography.titleSmall,
                                color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { compact = true }) {
                            Icon(Icons.Default.Close, stringResource(R.string.common_collapse), tint = colors.onSurface)
                        }
                    }
                    if (excerpt.isNotBlank() && roomForExcerpt) {
                        Text(excerpt, color = colors.onSurface, style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(end = 8.dp, bottom = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(status, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        FilledTonalIconButton(onClick = onToggle) {
                            Icon(if (paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                stringResource(if (paused) R.string.resume_reading else R.string.pause_reading))
                        }
                        FilledTonalIconButton(onClick = onStop) {
                            Icon(Icons.Default.Stop, stringResource(R.string.stop_reading))
                        }
                    }
                }
            }
        }
    }
}
