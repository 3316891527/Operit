package com.ai.assistance.operit.ui.features.management.settings.components.speech.workbench

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

/** 录音取真实音量历史；朗读仅表示播放活动与已用时间，不虚构远端音频总长。 */
@Composable
internal fun SpeechTransport(
    mic: Boolean, active: Boolean, enabled: Boolean, modifier: Modifier = Modifier,
    level: Float = 0f, onClick: () -> Unit,
) {
    var elapsed by remember { mutableIntStateOf(0) }
    var ticks by remember { mutableIntStateOf(0) }
    val samples = remember { FloatArray(48) }
    val amplitude by rememberUpdatedState(level)
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val start = SystemClock.elapsedRealtime()
        samples.fill(0f)
        while (true) {
            elapsed = ((SystemClock.elapsedRealtime() - start) / 1000).toInt()
            samples.copyInto(samples, 0, 1)
            samples[samples.lastIndex] = amplitude.coerceIn(0f, 1f)
            ticks++
            delay(85)
        }
    }
    val colors = MaterialTheme.colorScheme
    val label = stringResource(when { active -> R.string.sv_stop; mic -> R.string.sv_say; else -> R.string.sv_play })
    Row(modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.clickable(enabled = enabled, onClick = onClick).heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(Modifier.size(33.dp), shape = CircleShape, color = colors.primary) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(when { active -> Icons.Default.Stop; mic -> Icons.Default.Mic; else -> Icons.Default.PlayArrow },
                        null, Modifier.size(19.dp), tint = colors.onPrimary)
                }
            }
            Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
        }
        Canvas(Modifier.weight(1f).height(30.dp)) {
            val step = size.width / samples.size
            val frame = ticks
            for (i in samples.indices) {
                val x = (i + .5f) * step
                val amount = if (mic && active) samples[i] else abs(sin(i * .31f)) * (.4f + .46f * abs(sin(i * 1.3f)))
                val half = size.height * (.045f + amount * .4f)
                val lit = active && (mic || i <= frame % samples.size)
                drawLine(if (lit) colors.primary else colors.outlineVariant, Offset(x, center.y - half), Offset(x, center.y + half),
                    strokeWidth = minOf(2.dp.toPx(), step * .58f), cap = StrokeCap.Round)
            }
        }
        Text(String.format(Locale.ROOT, "%d:%02d", elapsed / 60, elapsed % 60), fontSize = 12.sp, color = colors.onSurfaceVariant)
    }
}
