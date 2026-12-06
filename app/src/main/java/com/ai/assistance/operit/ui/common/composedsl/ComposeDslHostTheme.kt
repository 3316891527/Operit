package com.ai.assistance.operit.ui.common.composedsl

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.ai.assistance.operit.ui.theme.LocalOperitDarkTheme
import com.ai.assistance.operit.ui.theme.script.themeColorTokens

internal const val COMPOSE_DSL_HOST_THEME_OPTION = "__operit_compose_host_theme"

@Composable
internal fun rememberComposeDslHostTheme(): Map<String, Any> {
    val darkTheme = LocalOperitDarkTheme.current
    val scheme = MaterialTheme.colorScheme
    return remember(darkTheme, scheme) {
        val colors = themeColorTokens(scheme).mapValues { (_, argb) ->
            // 主题脚本颜色使用 AARRGGBB，二代 Compose 快照使用 RRGGBBAA。
            "#" + argb.substring(3) + argb.substring(1, 3)
        }
        mapOf("brightness" to if (darkTheme) "dark" else "light", "colors" to colors)
    }
}
