package com.ai.assistance.operit.api.chat.protocol.anthropic

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.model.ThinkingConfigurationApplier
import com.ai.assistance.operit.api.chat.protocol.anthropic.message.ClaudeMessageSerializer
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelParameter
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.logging.RequestBodyLogFormatter
import okhttp3.MediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

internal class ClaudeRequestBuilder(
    private val apiEndpoint: String,
    private val modelName: String,
    private val providerType: ApiProviderType,
    private val enableToolCall: Boolean,
    private val thinkingConfigurations: String,
    private val thinkingOptionId: String,
    private val messagesDefaultMaxTokens: Int?,
    private val JSON: MediaType,
    private val history: ClaudeMessageSerializer,
    private val addParametersHook: (JSONObject, List<ModelParameter<*>>) -> Unit,
) {
    // 添加模型参数
    fun addParameters(jsonObject: JSONObject, modelParameters: List<ModelParameter<*>>) =
        addParametersHook(jsonObject, modelParameters)

    private val DEFAULT_MAX_TOKENS = 16384

    // 创建Claude API请求体
    fun createRequestBody(
            context: Context,
            chatHistory: List<PromptTurn>,
            modelParameters: List<ModelParameter<*>> = emptyList(),
            enableThinking: Boolean,
            thinkingOptionId: String? = null,
            stream: Boolean = true,
            availableTools: List<ToolPrompt>? = null,
            preserveThinkInHistory: Boolean = false
    ): RequestBody {
        val jsonObject = JSONObject()
        jsonObject.put("model", modelName)
        jsonObject.put("stream", stream)

        // 添加已启用的模型参数
        addParameters(jsonObject, modelParameters)

        val maxTokensFromParams = modelParameters
            .firstOrNull { it.apiName == "max_tokens" }
            ?.currentValue
        val maxTokensValue = (maxTokensFromParams as? Number)?.toInt()?.takeIf { it > 0 }
            ?: jsonObject.optInt("max_tokens", 0).takeIf { it > 0 }
            ?: messagesDefaultMaxTokens
            ?: resolveOfficialAnthropicMaxTokens()
        if (maxTokensValue != null) {
            jsonObject.put("max_tokens", maxTokensValue)
        }

        // 添加 Tool Call 工具定义（如果启用且有可用工具）
        var tools: JSONArray? = null
        if (enableToolCall && availableTools != null && availableTools.isNotEmpty()) {
            val builtTools = history.tools.buildToolDefinitionsForClaude(availableTools)
            if (builtTools.length() > 0) {
                tools = builtTools
                jsonObject.put("tools", builtTools)
                AppLogger.d("AIService", "已添加 ${builtTools.length()} 个 Claude Tool Definitions")
            }
        }

        val (messagesArray, systemBlocks, _) =
            history.buildMessagesAndCountTokens(chatHistory, preserveThinkInHistory, tools) {
                context.getString(R.string.ai_message_image_attached_multimodal_notice)
            }

        jsonObject.put("messages", messagesArray)

        // Claude对系统消息的处理有所不同，它使用system参数
        if (systemBlocks != null) {
            jsonObject.put("system", systemBlocks)
        }

        ThinkingConfigurationApplier.apply(
            context = context,
            requestJson = jsonObject,
            providerTypeId = providerType.name,
            modelName = modelName,
            apiEndpoint = apiEndpoint,
            thinkingConfigurations = thinkingConfigurations,
            enableThinking = enableThinking,
            optionId = thinkingOptionId ?: this.thinkingOptionId,
        )

        // 日志输出时省略过长的tools字段
        AppLogger.d("AIService", "Claude请求体: ${RequestBodyLogFormatter.format(jsonObject)}")
        return jsonObject.toString().toByteArray(Charsets.UTF_8).toRequestBody(JSON)
    }

    private fun resolveOfficialAnthropicMaxTokens(): Int? {
        if (providerType != ApiProviderType.ANTHROPIC) {
            return null
        }

        val normalizedModelName = modelName.trim().lowercase()
        return when {
            normalizedModelName.startsWith("claude-opus-4-1") -> 32_000
            normalizedModelName.startsWith("claude-opus-4") -> 32_000
            normalizedModelName.startsWith("claude-sonnet-4") -> 64_000
            normalizedModelName.startsWith("claude-3-7-sonnet") -> 64_000
            normalizedModelName.startsWith("claude-3-5-sonnet") -> 8_192
            normalizedModelName.startsWith("claude-3-5-haiku") -> 8_192
            normalizedModelName.startsWith("claude-3-haiku") -> 4_096
            else -> DEFAULT_MAX_TOKENS
        }
    }
}
