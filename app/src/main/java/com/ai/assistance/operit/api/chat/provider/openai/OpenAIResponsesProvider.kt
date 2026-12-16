package com.ai.assistance.operit.api.chat.provider.openai

import android.content.Context
import com.ai.assistance.operit.api.chat.keypool.ApiKeyProvider
import com.ai.assistance.operit.api.chat.model.ThinkingConfigurationApplier
import com.ai.assistance.operit.api.chat.transport.StreamingJsonRequestBody
import com.ai.assistance.operit.core.chat.context.ChatUtils
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelParameter
import com.ai.assistance.operit.util.logging.AppLogger
import java.security.MessageDigest
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import org.json.JSONArray
import org.json.JSONObject

open class OpenAIResponsesProvider(
    private val responsesApiEndpoint: String,
    apiKeyProvider: ApiKeyProvider,
    modelName: String,
    client: OkHttpClient,
    customHeaders: Map<String, String> = emptyMap(),
    private val responsesProviderType: ApiProviderType = ApiProviderType.OPENAI_RESPONSES,
    supportsVision: Boolean = false,
    supportsAudio: Boolean = false,
    supportsVideo: Boolean = false,
    supportsFiles: Boolean = false,
    enableToolCall: Boolean = false,
    thinkingConfigurations: String = "",
    thinkingOptionId: String = "",
    private val enablePersistentClock: Boolean = false,
    clockProfileId: String? = null,
) : OpenAIProvider(
    apiEndpoint = responsesApiEndpoint,
    apiKeyProvider = apiKeyProvider,
    modelName = modelName,
    client = client,
    customHeaders = customHeaders,
    providerType = responsesProviderType,
    supportsVision = supportsVision,
    supportsAudio = supportsAudio,
    supportsVideo = supportsVideo,
    supportsFiles = supportsFiles,
    enableToolCall = enableToolCall,
    thinkingConfigurations = thinkingConfigurations,
    thinkingOptionId = thinkingOptionId,
    clockProfileId = clockProfileId,
) {
    override val useResponsesApi: Boolean = true

    override fun createRequestBody(
        context: Context,
        chatHistory: List<PromptTurn>,
        modelParameters: List<ModelParameter<*>>,
        enableThinking: Boolean,
        thinkingOptionId: String?,
        stream: Boolean,
        availableTools: List<ToolPrompt>?,
        preserveThinkInHistory: Boolean
    ): RequestBody {
        val requestChatHistory =
            if (enableThinking) {
                chatHistory
            } else {
                ChatUtils.stripOpenAiResponsesReasoningMetaTurns(chatHistory)
            }
        val jsonObject = super.createRequestBodyObject(
            context,
            requestChatHistory,
            modelParameters,
            stream,
            availableTools,
            preserveThinkInHistory
        )

        applyResponsesReasoningEffort(context, jsonObject, enableThinking, thinkingOptionId)

        logRequestBody("OpenAIResponsesProvider", jsonObject, "Final Responses request body: ")

        return StreamingJsonRequestBody(jsonObject, JSON)
    }

    override fun customizeFinalRequestObject(
        requestObject: JSONObject,
        messagesArray: JSONArray,
        toolsJson: String?
    ) {
        if (!shouldAttachPromptCacheKey()) {
            return
        }

        if (requestObject.has("prompt_cache_key")) {
            return
        }

        val promptCacheKey = buildPromptCacheKey(messagesArray, toolsJson) ?: return
        requestObject.put("prompt_cache_key", promptCacheKey)
        AppLogger.d("AIService", "Responses API自动附加prompt_cache_key: $promptCacheKey")
    }

    private fun applyResponsesReasoningEffort(
        context: Context,
        requestJson: JSONObject,
        enableThinking: Boolean,
        thinkingOptionId: String?
    ) {
        ThinkingConfigurationApplier.apply(
            context = context,
            requestJson = requestJson,
            providerTypeId = responsesProviderType.name,
            modelName = modelName,
            apiEndpoint = responsesApiEndpoint,
            thinkingConfigurations = thinkingConfigurations,
            enableThinking = enableThinking,
            optionId = thinkingOptionId ?: this.thinkingOptionId,
            enablePersistentClock = enablePersistentClock,
        )
    }

    private fun shouldAttachPromptCacheKey(): Boolean {
        // Codex 请求 store=false，没有服务端会话，缓存同样依赖这个稳定键。
        return responsesProviderType == ApiProviderType.OPENAI_RESPONSES ||
            responsesProviderType == ApiProviderType.OPENAI_CODEX
    }

    private fun buildPromptCacheKey(
        messagesArray: JSONArray,
        toolsJson: String?
    ): String? {
        if (messagesArray.length() == 0 && toolsJson.isNullOrBlank()) {
            return null
        }

        val anchorParts = mutableListOf<String>()
        var assistantOrToolSeen = false

        for (i in 0 until messagesArray.length()) {
            val message = messagesArray.optJSONObject(i) ?: continue
            val role = message.optString("role", "")
            if (role.isEmpty()) {
                continue
            }

            if (role == "assistant" || role == "tool") {
                assistantOrToolSeen = true
                break
            }

            if (role == "system" || role == "developer") {
                anchorParts.add("$role:${message.opt("content")}")
                continue
            }

            if (role == "user") {
                anchorParts.add("$role:${message.opt("content")}")
                break
            }
        }

        if (anchorParts.isEmpty() && assistantOrToolSeen) {
            val firstMessage = messagesArray.optJSONObject(0)
            if (firstMessage != null) {
                anchorParts.add(
                    "${firstMessage.optString("role", "unknown")}:${firstMessage.opt("content")}"
                )
            }
        }

        val digestInput =
            buildString {
                append("operit:responses_prompt_cache:v1")
                append("|model=").append(modelName)
                append("|toolCall=").append(enableToolCall)
                if (!toolsJson.isNullOrBlank()) {
                    append("|tools=").append(toolsJson)
                }
                anchorParts.forEach { part ->
                    append("|anchor=").append(part)
                }
            }

        val digest =
            MessageDigest.getInstance("SHA-256")
                .digest(digestInput.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }

        return "operit_resp_${digest.take(48)}"
    }
}
