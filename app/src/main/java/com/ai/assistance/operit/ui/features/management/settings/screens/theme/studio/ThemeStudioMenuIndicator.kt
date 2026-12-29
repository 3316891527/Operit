package com.ai.assistance.operit.ui.features.management.settings.screens.theme.studio

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.theme.script.ThemeMenuIndicator
import com.ai.assistance.operit.data.theme.script.ThemeMenuRing
import com.ai.assistance.operit.data.theme.script.rotationFor
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlin.math.roundToInt

@Composable
internal fun StudioMenuIndicatorProperties(state: ThemeStudioState) {
    val id = state.target.id
    StudioPropertyGroup(
        state, "menuIndicator", stringResource(R.string.studio_menu_effect),
        stringResource(R.string.studio_menu_effect_hint), initiallyExpanded = false,
    ) {
        DisposableEffect(state, id) {
            state.previewMenuButton = id
            onDispose { if (state.previewMenuButton == id) state.previewMenuButton = null }
        }
        val indicator = state.surface().menuIndicator
        fun edit(change: (ThemeMenuIndicator) -> ThemeMenuIndicator) {
            state.updateSurface(id = id) { surface ->
                val next = change(surface.menuIndicator ?: ThemeMenuIndicator())
                surface.copy(menuIndicator = next.takeUnless { it.rotationDegrees == null && it.ring == null })
            }
        }
        StudioSlider(state, stringResource(R.string.studio_menu_angle), indicator.rotationFor(id), -180f..180f, "°") { value ->
            edit { it.copy(rotationDegrees = value.roundToInt().toFloat()) }
        }
        TextButton(onClick = { edit { it.copy(rotationDegrees = null) } }, enabled = indicator?.rotationDegrees != null) {
            Text(stringResource(R.string.reset))
        }
        // 关掉光圈不丢弃脚本定制的颜色；同次编辑重新打开时恢复原宽度。
        var lastWidth by rememberSaveable(id, state.mode) { mutableFloatStateOf(1f) }
        val width = indicator?.ring?.width ?: 1f
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.studio_menu_ring), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
            Switch(checked = width > 0f, onCheckedChange = { enabled ->
                if (!enabled) lastWidth = width
                edit { before ->
                    val ring = before.ring ?: ThemeMenuRing(1f)
                    before.copy(ring = ring.copy(width = if (enabled) lastWidth else 0f))
                }
            })
        }
    }
}
