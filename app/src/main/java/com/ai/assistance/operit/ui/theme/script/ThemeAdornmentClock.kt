package com.ai.assistance.operit.ui.theme.script

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.data.theme.script.ThemeMessageAdornments
import com.ai.assistance.operit.ui.theme.LocalIsolatedThemeCapture
import java.time.ZoneId
import kotlinx.coroutines.delay

/** 整个主题会话共享一个时钟，时间变化只触发读取该值的文字节点重组。 */
internal class ThemeAdornmentClock(private val now: State<Long>, val zone: State<ZoneId>) {
    // 秒级标签和分钟标签共用唤醒源，后者不必随着每一秒重排。
    private val minutes = derivedStateOf { now.value / 60_000L * 60_000L }
    fun read(precisionMillis: Long) = if (precisionMillis == 60_000L) minutes.value else now.value
}

internal val LocalAdornmentClock = staticCompositionLocalOf<ThemeAdornmentClock?> { null }

@Composable
internal fun rememberAdornmentClock(template: ThemeMessageAdornments?): ThemeAdornmentClock? {
    val step = template?.tickMillis
    if (step == null && template?.systemZone != true) return null
    val zone = remember { mutableStateOf(ZoneId.systemDefault()) }
    if (LocalIsolatedThemeCapture.current) {
        return remember(zone) { ThemeAdornmentClock(mutableStateOf(34_860_000L), zone) }
    }
    if (template?.systemZone == true) {
        val context = LocalContext.current
        DisposableEffect(context) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) { zone.value = ZoneId.systemDefault() }
            }
            context.registerReceiver(receiver, IntentFilter(Intent.ACTION_TIMEZONE_CHANGED))
            onDispose { context.unregisterReceiver(receiver) }
        }
    }
    if (step == null) return remember(zone) { ThemeAdornmentClock(mutableStateOf(0L), zone) }
    val owner = LocalLifecycleOwner.current
    val initial = remember { System.currentTimeMillis() }
    val time = produceState(initial, step, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = System.currentTimeMillis()
                value = now - now % step
                delay(step - now % step)
            }
        }
    }
    return remember(time, zone) { ThemeAdornmentClock(time, zone) }
}
