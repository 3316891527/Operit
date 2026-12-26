package com.ai.assistance.operit.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf

/** 工作室复用真实页面时，只呈现会话，不消费共享输入或触发主界面的会话操作。 */
val LocalIsThemePagePreview = staticCompositionLocalOf { false }

/** 自动取景只合成隔离样例，不向当前窗口输出失败横幅和个人资料。 */
internal val LocalIsolatedThemeCapture = staticCompositionLocalOf { false }
