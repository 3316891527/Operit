package com.ai.assistance.operit.ui.features.extensions.packages.screens.mcp.loading

import androidx.compose.runtime.staticCompositionLocalOf
import com.ai.assistance.operit.core.tools.mcp.McpLoadingState

internal val LocalMcpLoadingState = staticCompositionLocalOf<McpLoadingState> {
    error("LocalMcpLoadingState not provided")
}
