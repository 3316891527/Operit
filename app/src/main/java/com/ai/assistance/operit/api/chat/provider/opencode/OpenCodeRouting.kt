package com.ai.assistance.operit.api.chat.provider.opencode

import com.ai.assistance.operit.data.collects.OpenCodeCatalogRoutes
import com.ai.assistance.operit.data.config.model.ApiProviderType
import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object OpenCodeRouting {
    fun protocolFor(baseEndpoint: String, modelName: String): ApiProviderType {
        val modelId = modelName.trim().lowercase(Locale.ROOT).substringAfterLast('/')
        val isGoEndpoint = isGo(baseEndpoint)
        if (officialBase(baseEndpoint) != null) {
            OpenCodeCatalogRoutes.protocol(modelId, isGoEndpoint)?.let { return it }
        }
        return when {
            modelId.startsWith("gemini-") -> ApiProviderType.GEMINI_GENERIC
            modelId.startsWith("claude-") ||
                modelId.startsWith("qwen3.") ||
                (isGoEndpoint && modelId.startsWith("minimax-")) ||
                (!isGoEndpoint && modelId.startsWith("minimax-") && modelId.endsWith("-free")) ->
                ApiProviderType.ANTHROPIC_GENERIC
            modelId.startsWith("gpt-") ||
                modelId.startsWith("grok-") ||
                modelId.startsWith("muse-") ->
                ApiProviderType.OPENAI_RESPONSES_GENERIC
            !isGoEndpoint && modelId.startsWith("minimax-") -> ApiProviderType.OPENAI_GENERIC
            modelId.startsWith("big-pickle") ||
                modelId.startsWith("deepseek-") ||
                modelId.startsWith("glm-") ||
                modelId.startsWith("hy3") ||
                modelId.startsWith("hy4-") ||
                modelId.startsWith("kimi-") ||
                modelId.startsWith("ling-") ||
                modelId.startsWith("longcat-") ||
                modelId.startsWith("mimo-") ||
                modelId.startsWith("mistral-") ||
                modelId.startsWith("nemotron-") ||
                modelId.startsWith("omen-") ||
                modelId.startsWith("qwen3-coder") ||
                modelId.startsWith("ring-") ||
                modelId.startsWith("north-") ||
                modelId.startsWith("laguna-") ||
                modelId.startsWith("trinity-") ||
                modelId.startsWith("x-preview-") -> ApiProviderType.OPENAI_GENERIC
            else -> throw IllegalArgumentException("Unsupported OpenCode model protocol: $modelName")
        }
    }

    fun endpointFor(baseEndpoint: String, modelName: String): String {
        val base = officialBase(baseEndpoint)
        val protocol = protocolFor(baseEndpoint, modelName)
        if (base != null) {
            return when (protocol) {
                ApiProviderType.OPENAI_RESPONSES_GENERIC -> "$base/openai/v1/responses"
                ApiProviderType.ANTHROPIC_GENERIC -> "$base/anthropic/v1/messages"
                ApiProviderType.GEMINI_GENERIC -> "$base/google/v1beta/models/$modelName"
                else -> "$base/openai/v1/chat/completions"
            }
        }
        val configured = normalizedBase(baseEndpoint)
        return when (protocol) {
            ApiProviderType.OPENAI_RESPONSES_GENERIC -> "$configured/responses"
            ApiProviderType.ANTHROPIC_GENERIC -> "$configured/messages"
            ApiProviderType.GEMINI_GENERIC -> "$configured/models/$modelName"
            else -> "$configured/chat/completions"
        }
    }

    fun modelsEndpoint(baseEndpoint: String): String {
        val base = officialBase(baseEndpoint)
        return if (base != null) "$base/v1/models" else "${normalizedBase(baseEndpoint)}/models"
    }

    fun catalogProviderId(baseEndpoint: String): String =
        if (isGo(baseEndpoint)) "opencode-go" else "opencode"

    private fun normalizedBase(endpoint: String): String {
        val trimmed = endpoint.trim().removeSuffix("/")
        return if (trimmed.endsWith("/v1")) trimmed else "$trimmed/v1"
    }

    fun apiBase(endpoint: String): String = endpoint.substringBefore("/models/")

    // 已保存的官方 Zen 入口与 Console 使用同一服务。保留自定义域名的路径契约。
    private fun officialBase(endpoint: String): String? {
        val url = endpoint.trim().toHttpUrlOrNull() ?: return null
        if (!url.isHttps || url.host != "opencode.ai" || url.port != 443) return null
        return when (url.encodedPath.trimEnd('/').removeSuffix("/v1")) {
            "/zen", "/inference" -> "https://opencode.ai/inference"
            "/zen/go", "/inference/go" -> "https://opencode.ai/inference/go"
            else -> null
        }
    }

    fun isGo(endpoint: String): Boolean {
        val path = endpoint.trim().substringBefore('?').substringBefore('#').trimEnd('/').removeSuffix("/v1")
        return path.endsWith("/zen/go", ignoreCase = true) || path.endsWith("/inference/go", ignoreCase = true)
    }
}
