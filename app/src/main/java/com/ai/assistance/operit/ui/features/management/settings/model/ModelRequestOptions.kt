package com.ai.assistance.operit.ui.features.management.settings.model

import com.ai.assistance.operit.api.chat.model.ThinkingQualityControl
import com.ai.assistance.operit.api.chat.model.ThinkingQualityMapping
import com.ai.assistance.operit.api.chat.model.ThinkingQualityMappingRegistry
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping

internal enum class ProviderCapability { CODEX_SEARCH, GOOGLE_SEARCH, CLAUDE_CACHE, PERSISTENT_CLOCK }

internal fun providerCapability(provider: ApiProviderType?): ProviderCapability? = when (provider) {
    ApiProviderType.OPENAI_CODEX -> ProviderCapability.CODEX_SEARCH
    ApiProviderType.GOOGLE, ApiProviderType.GEMINI_GENERIC -> ProviderCapability.GOOGLE_SEARCH
    ApiProviderType.ANTHROPIC, ApiProviderType.ANTHROPIC_GENERIC -> ProviderCapability.CLAUDE_CACHE
    ApiProviderType.OPENAI_RESPONSES, ApiProviderType.OPENAI_RESPONSES_GENERIC -> ProviderCapability.PERSISTENT_CLOCK
    else -> null
}

// 主对话绑定按模型 ID 解析，不使用列表展示顺序，也不借用其他配置中的索引。
internal fun ModelConfigData.chatThinkingMapping(binding: FunctionConfigMapping?): ThinkingQualityMapping? {
    if (binding == null || binding.configId != id) return null
    val model = binding.resolveModelId(modelName).takeIf { it.isNotBlank() } ?: return null
    val mapping = ThinkingQualityMappingRegistry.resolve(apiProviderTypeId, model, apiEndpoint, thinkingConfigurations)
    require(mapping.control != ThinkingQualityControl.LEVELS || mapping.options.isNotEmpty())
    return mapping
}
