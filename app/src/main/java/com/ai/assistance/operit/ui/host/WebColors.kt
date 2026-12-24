package com.ai.assistance.operit.ui.host

import android.content.Context
import androidx.compose.ui.graphics.toArgb
import com.ai.assistance.operit.data.preferences.ThemePreferenceSnapshot
import com.ai.assistance.operit.integrations.http.WebThemePalette
import com.ai.assistance.operit.integrations.http.colorToCss
import com.ai.assistance.operit.ui.theme.resolveThemeColorScheme

internal fun webColors(context: Context, snapshot: ThemePreferenceSnapshot): WebThemePalette {
    val colorScheme = resolveThemeColorScheme(context, snapshot)
    fun composeColorToCss(color: androidx.compose.ui.graphics.Color) = requireNotNull(colorToCss(color.toArgb()))
    return WebThemePalette(
        backgroundColor = composeColorToCss(colorScheme.background),
        surfaceColor = composeColorToCss(colorScheme.surface),
        surfaceVariantColor = composeColorToCss(colorScheme.surfaceVariant),
        surfaceContainerColor = composeColorToCss(colorScheme.surfaceContainer),
        surfaceContainerHighColor = composeColorToCss(colorScheme.surfaceContainerHigh),
        primaryColor = composeColorToCss(colorScheme.primary),
        secondaryColor = composeColorToCss(colorScheme.secondary),
        primaryContainerColor = composeColorToCss(colorScheme.primaryContainer),
        onPrimaryContainerColor = composeColorToCss(colorScheme.onPrimaryContainer),
        onSurfaceColor = composeColorToCss(colorScheme.onSurface),
        onSurfaceVariantColor = composeColorToCss(colorScheme.onSurfaceVariant),
        outlineColor = composeColorToCss(colorScheme.outline),
        outlineVariantColor = composeColorToCss(colorScheme.outlineVariant)
    )
}
