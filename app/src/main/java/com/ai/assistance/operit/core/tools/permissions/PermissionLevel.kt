package com.ai.assistance.operit.core.tools.permissions

enum class PermissionLevel {
    ALLOW,      // 自动允许
    ASK,        // 始终询问
    FORBID;     // 禁止执行

    companion object {
        fun fromString(value: String?): PermissionLevel {
            return when (value) {
                "ALLOW" -> ALLOW
                "CAUTION" -> ASK
                "ASK" -> ASK
                "FORBID" -> FORBID
                else -> ASK  // 保留原来的询问策略
            }
        }
    }
}
