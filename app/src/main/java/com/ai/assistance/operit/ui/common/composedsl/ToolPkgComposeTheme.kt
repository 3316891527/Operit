package com.ai.assistance.operit.ui.common.composedsl

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.ai.assistance.operit.ui.theme.LocalThemePreferenceSnapshot

/** SDK 使用 CSS 的 RRGGBBAA，Android 的 parseColor 则按 AARRGGBB 解释八位颜色。 */
private fun Color.cssRgba(): String = "#" + Integer.rotateLeft(toArgb(), 8).toUInt().toString(16).padStart(8, '0')

internal class ToolPkgComposeTheme(dark: Boolean, roles: Map<String, Color>) {
    val snapshot = mapOf("brightness" to if (dark) "dark" else "light", "colors" to roles.mapValues { it.value.cssRgba() })
    val resolved = roles.values.associateBy { it.cssRgba() }
}

internal val LocalToolPkgComposeTheme = staticCompositionLocalOf<ToolPkgComposeTheme?> { null }
internal val LocalComposeLayoutTracing = staticCompositionLocalOf { true }

@Composable
internal fun rememberToolPkgComposeTheme(): ToolPkgComposeTheme {
    val preferences = LocalThemePreferenceSnapshot.current
    val dark = if (preferences.useSystemTheme) isSystemInDarkTheme() else preferences.themeMode == "dark"
    val scheme = MaterialTheme.colorScheme
    return remember(scheme, dark) {
        ToolPkgComposeTheme(dark, with(scheme) {
            mapOf(
                "primary" to primary, "onPrimary" to onPrimary,
                "primaryContainer" to primaryContainer, "onPrimaryContainer" to onPrimaryContainer,
                "inversePrimary" to inversePrimary, "secondary" to secondary,
                "onSecondary" to onSecondary, "secondaryContainer" to secondaryContainer,
                "onSecondaryContainer" to onSecondaryContainer, "tertiary" to tertiary,
                "onTertiary" to onTertiary, "tertiaryContainer" to tertiaryContainer,
                "onTertiaryContainer" to onTertiaryContainer, "background" to background,
                "onBackground" to onBackground, "surface" to surface,
                "onSurface" to onSurface, "surfaceVariant" to surfaceVariant,
                "onSurfaceVariant" to onSurfaceVariant, "surfaceTint" to surfaceTint,
                "inverseSurface" to inverseSurface, "inverseOnSurface" to inverseOnSurface,
                "error" to error, "onError" to onError,
                "errorContainer" to errorContainer, "onErrorContainer" to onErrorContainer,
                "outline" to outline, "outlineVariant" to outlineVariant,
                "scrim" to scrim, "surfaceBright" to surfaceBright,
                "surfaceContainer" to surfaceContainer, "surfaceContainerHigh" to surfaceContainerHigh,
                "surfaceContainerHighest" to surfaceContainerHighest, "surfaceContainerLow" to surfaceContainerLow,
                "surfaceContainerLowest" to surfaceContainerLowest, "surfaceDim" to surfaceDim,
            )
        })
    }
}

internal data class ToolPkgHostFrame(val state: Map<String, Any?>, val theme: ToolPkgComposeTheme?) {
    fun options(previous: ToolPkgHostFrame?): Map<String, Any?> = buildMap {
        if (theme != null && theme !== previous?.theme) put("__operit_ui_theme", theme.snapshot)
        if (previous == null) {
            if (state.isNotEmpty()) put("state", state)
        } else {
            // 不回写没变化的输入，避免重置组件已经在本地修改的 useState。
            val changed = state.filter { (key, value) -> key !in previous.state || value != previous.state[key] }
            if (changed.isNotEmpty()) put("__operit_host_state", changed)
        }
    }
}
