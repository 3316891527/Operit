package com.ai.assistance.operit.integrations.http

import android.content.Context
import android.graphics.Color
import com.ai.assistance.operit.data.preferences.ThemePreferenceSnapshot
import java.util.Locale

internal object WebPaletteAdapter {
    lateinit var resolve: (Context, ThemePreferenceSnapshot) -> WebThemePalette
}

internal fun colorToCss(color: Int?): String? {
        if (color == null) {
            return null
        }
        val alpha = Color.alpha(color) / 255f
        val red = Color.red(color)
        val green = Color.green(color)
        val blue = Color.blue(color)
        return if (alpha >= 0.999f) {
            String.format(Locale.US, "#%02X%02X%02X", red, green, blue)
        } else {
            String.format(Locale.US, "rgba(%d, %d, %d, %.3f)", red, green, blue, alpha)
        }
    }
