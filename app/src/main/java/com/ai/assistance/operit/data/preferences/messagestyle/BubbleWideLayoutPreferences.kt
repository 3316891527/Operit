package com.ai.assistance.operit.data.preferences.messagestyle

/** 仅在读取旧偏好和导入旧主题时展开共用键。显式配置的单侧值（包括 false）优先。 */
internal object BubbleWideLayoutPreferences {
    const val LEGACY = "bubble_wide_layout_enabled"
    const val USER = "bubble_user_wide_layout_enabled"
    const val AI = "bubble_ai_wide_layout_enabled"

    fun <T : Any> expandLegacy(stored: Map<String, T>): Map<String, T> {
        val shared = stored[LEGACY] ?: return stored
        return stored.toMutableMap().apply {
            remove(LEGACY)
            if (USER !in this) put(USER, shared)
            if (AI !in this) put(AI, shared)
        }
    }
}
