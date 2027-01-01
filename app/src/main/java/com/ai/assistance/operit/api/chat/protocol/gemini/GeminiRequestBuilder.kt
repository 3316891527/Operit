package com.ai.assistance.operit.api.chat.protocol.gemini

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.protocol.gemini.content.GeminiContentSerializer
import com.ai.assistance.operit.api.chat.protocol.gemini.tool.buildToolDefinitionsForGemini
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelParameter
import com.ai.assistance.operit.data.config.model.ParameterCategory
import com.ai.assistance.operit.util.logging.RequestBodyLogFormatter
import okhttp3.MediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

internal class GeminiRequestBuilder(
    private val apiEndpoint: String,
    private val modelName: String,
    private val providerType: ApiProviderType,
    private val enableGoogleSearch: Boolean,
    private val enableToolCall: Boolean,
    private val thinkingConfigurations: String,
    private val thinkingOptionId: String,
    private val JSON: MediaType,
    private val history: GeminiContentSerializer,
) {
    /** 创建请求体 */
    fun createRequestBody(
            context: Context,
            chatHistory: List<PromptTurn>,
            modelParameters: List<ModelParameter<*>>,
            enableThinking: Boolean,
            thinkingOptionId: String? = null,
            availableTools: List<ToolPrompt>? = null,
            preserveThinkInHistory: Boolean = false
    ): RequestBody {
        val json = JSONObject()
        // 添加工具定义
        val tools = JSONArray()

        // 添加 Function Calling 工具（如果启用且有可用工具）
        if (enableToolCall && availableTools != null && availableTools.isNotEmpty()) {
            val functionDeclarations = buildToolDefinitionsForGemini(availableTools)
            if (functionDeclarations.length() > 0) {
                tools.put(JSONObject().apply {
                    put("function_declarations", functionDeclarations)
                })
                logDebug("已添加 ${functionDeclarations.length()} 个 Function Declarations")
            }
        }

        // 添加 Google Search grounding 工具（如果启用）
        if (enableGoogleSearch) {
            tools.put(JSONObject().apply {
                put("googleSearch", JSONObject())
            })
            logDebug("已启用 Google Search Grounding")
        }

        // 将 tools 添加到请求中，并保存用于token计算
        val toolsJson = if (tools.length() > 0) {
            json.put("tools", tools)
            tools.toString()
        } else {
            null
        }

        val (contentsResult, _) = history.buildContentsAndCountTokens(chatHistory, toolsJson, preserveThinkInHistory) {
            context.getString(R.string.ai_message_image_attached_multimodal_notice)
        }
        val (contentsArray, systemInstruction) = contentsResult

        // 过滤后必须保留至少一条有效消息；全空请求直接说明原因，不发送并重复重试。
        if (contentsArray.length() == 0) {
            logError("Gemini 请求没有任何可发送的 content：历史消息全部为空或只有思考内容")
            throw GeminiEmptyContentsException(context.getString(R.string.gemini_error_empty_contents))
        }

        if (systemInstruction != null) {
            json.put("systemInstruction", systemInstruction)
        }
        json.put("contents", contentsArray)

        // 添加生成配置
        val generationConfig = JSONObject()

        // 添加模型参数
        for (param in modelParameters) {
            if (param.isEnabled) {
                when (param.apiName) {
                    "temperature" ->
                            generationConfig.put(
                                    "temperature",
                                    (param.currentValue as Number).toFloat()
                            )
                    "top_p" ->
                            generationConfig.put("topP", (param.currentValue as Number).toFloat())
                    "top_k" -> generationConfig.put("topK", (param.currentValue as Number).toInt())
                    "max_tokens" ->
                            generationConfig.put(
                                    "maxOutputTokens",
                                    (param.currentValue as Number).toInt()
                            )
                    else -> {
                        when (param.valueType) {
                            com.ai.assistance.operit.data.config.model.ParameterValueType.OBJECT -> {
                                val raw = param.currentValue.toString().trim()
                                val parsed: Any? = try {
                                    when {
                                        raw.startsWith("{") -> JSONObject(raw)
                                        raw.startsWith("[") -> JSONArray(raw)
                                        else -> null
                                    }
                                } catch (e: Exception) {
                                    logError("Gemini OBJECT参数解析失败: ${param.apiName}", e)
                                    null
                                }
                                if (param.category == ParameterCategory.OTHER) {
                                    if (parsed != null) {
                                        json.put(param.apiName, parsed)
                                    } else {
                                        json.put(param.apiName, raw)
                                    }
                                } else {
                                    if (parsed != null) {
                                        generationConfig.put(param.apiName, parsed)
                                    } else {
                                        generationConfig.put(param.apiName, raw)
                                    }
                                }
                            }
                            else -> generationConfig.put(param.apiName, param.currentValue)
                        }
                    }
                }
            }
        }

        json.put("generationConfig", generationConfig)
        applyGeminiThinkingConfiguration(
            requestJson = json,
            providerTypeId = providerType.name,
            modelName = modelName,
            apiEndpoint = apiEndpoint,
            thinkingConfigurations = thinkingConfigurations,
            enableThinking = enableThinking,
            optionId = thinkingOptionId ?: this.thinkingOptionId,
        )

        val jsonString = json.toString()
        // 使用分块日志函数记录请求体（省略过长的tools字段）
        logLargeString(GEMINI_TAG, RequestBodyLogFormatter.format(json), context.getString(R.string.gemini_request_body_json))

        return jsonString.toByteArray(Charsets.UTF_8).toRequestBody(JSON)
    }
}
