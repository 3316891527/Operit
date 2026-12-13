package com.ai.assistance.operit.api.chat.provider.codex


object CodexModelPolicy {
    private val majorVersionModels = setOf("gpt-6-astra", "gpt-6-sol", "gpt-6-luna")
    // ChatGPT 登录的 Codex 目录按官方退役日期过滤旧型号。
    private val unavailableSubscriptionModels = setOf(
        "gpt-5.3-codex-spark", "gpt-5.4", "gpt-5.4-mini", "gpt-5.5", "gpt-5.5-pro",
    )
    private val versionPattern = Regex("^gpt-(\\d+\\.\\d+)")

    fun allows(modelId: String, reasoningMode: String? = null): Boolean {
        val normalized = CodexModelVariant.apiModelId(modelId.trim().lowercase())
        if (reasoningMode?.trim()?.equals("pro", ignoreCase = true) == true) return false
        if (normalized in unavailableSubscriptionModels) return false
        if (normalized in majorVersionModels) return true
        if (normalized == "gpt-5.6") return false
        val version = versionPattern.find(normalized)?.groupValues?.get(1)?.toDoubleOrNull()
            ?: return false
        return version > 5.4
    }
}
