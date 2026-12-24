package com.ai.assistance.operit.data.preferences.messagestyle

/** 旧主题共用一个值的气泡选项。每项独立迁移，不能用宽度开关决定头像是否可见。 */
internal enum class BubbleSideSetting(val legacy: String, val user: String, val ai: String) {
    AVATAR("bubble_show_avatar", "bubble_user_show_avatar", "bubble_ai_show_avatar"),
    WIDE("bubble_wide_layout_enabled", "bubble_user_wide_layout_enabled", "bubble_ai_wide_layout_enabled");

    fun key(isUser: Boolean): String = if (isUser) user else ai

    companion object {
        /** 在补齐默认值之前展开旧键；单侧显式设置的 false 也必须保留。 */
        fun <T : Any> expandLegacy(stored: Map<String, T>): Map<String, T> {
            if (entries.none { it.legacy in stored }) return stored
            val expanded = stored.toMutableMap()
            for (setting in entries) {
                val shared = expanded.remove(setting.legacy) ?: continue
                if (setting.user !in expanded) expanded[setting.user] = shared
                if (setting.ai !in expanded) expanded[setting.ai] = shared
            }
            return expanded
        }
    }
}
