package com.ai.assistance.operit.api.chat.protocol.openai.chat

import android.content.Context
import com.ai.assistance.operit.api.chat.protocol.openai.message.OpenAIMessageSerializer
import com.ai.assistance.operit.api.chat.protocol.openai.responses.OpenAIResponsesPayloadAdapter
import com.ai.assistance.operit.api.chat.protocol.openai.tool.OpenAIToolCodec.buildToolDefinitions
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import com.ai.assistance.operit.data.config.model.ModelParameter
import com.ai.assistance.operit.util.logging.AppLogger
import org.json.JSONArray
import org.json.JSONObject

internal class ChatCompletionsRequestBuilder(
    private val modelName: String,
    private val enableToolCall: Boolean,
    private val includeUsageInStream: Boolean,
    private val useResponsesApi: Boolean,
    private val customizeFinalRequestObjectHook: (JSONObject, JSONArray, String?) -> Unit,
    private val convertChatRequestToResponsesRequestHook: (JSONObject) -> JSONObject,
    private val logRequestBodyHook: (String, JSONObject, String) -> Unit,
    private val messageSerializer: OpenAIMessageSerializer,
) {
    fun customizeFinalRequestObject(
        requestObject: JSONObject,
        messagesArray: JSONArray,
        toolsJson: String?
    ) =
        customizeFinalRequestObjectHook(requestObject, messagesArray, toolsJson)

    fun convertChatRequestToResponsesRequest(requestObject: JSONObject): JSONObject =
        convertChatRequestToResponsesRequestHook(requestObject)

    fun logRequestBody(tag: String, body: JSONObject, prefix: String) =
        logRequestBodyHook(tag, body, prefix)

    // 直接传递可修改的请求对象，避免内置 Provider 先序列化再解析完整历史。
    fun createRequestBodyObject(
        context: Context,
        chatHistory: List<PromptTurn>,
        modelParameters: List<ModelParameter<*>> = emptyList(),
        stream: Boolean = true,
        availableTools: List<ToolPrompt>? = null,
        preserveThinkInHistory: Boolean = false
    ): JSONObject {
        val jsonObject = JSONObject()
        jsonObject.put("model", modelName)
        jsonObject.put("stream", stream) // 根据stream参数设置
        if (stream && includeUsageInStream) {
            jsonObject.put("stream_options", JSONObject().put("include_usage", true))
        }

        // 添加已启用的模型参数
        for (param in modelParameters) {
            if (param.isEnabled) {
                val mappedApiName =
                    if (useResponsesApi) {
                        OpenAIResponsesPayloadAdapter.mapParameterNameForResponses(param.apiName)
                    } else {
                        param.apiName
                    }
                when (param.valueType) {
                    com.ai.assistance.operit.data.config.model.ParameterValueType.INT ->
                        jsonObject.put(mappedApiName, param.currentValue as Int)

                    com.ai.assistance.operit.data.config.model.ParameterValueType.FLOAT ->
                        jsonObject.put(mappedApiName, param.currentValue as Float)

                    com.ai.assistance.operit.data.config.model.ParameterValueType.STRING ->
                        jsonObject.put(mappedApiName, param.currentValue as String)

                    com.ai.assistance.operit.data.config.model.ParameterValueType.BOOLEAN ->
                        jsonObject.put(mappedApiName, param.currentValue as Boolean)

                    com.ai.assistance.operit.data.config.model.ParameterValueType.OBJECT -> {
                        val raw = param.currentValue.toString().trim()
                        val parsed: Any? = try {
                            when {
                                raw.startsWith("{") -> JSONObject(raw)
                                raw.startsWith("[") -> JSONArray(raw)
                                else -> null
                            }
                        } catch (e: Exception) {
                            AppLogger.w("AIService", "OBJECT参数解析失败: ${param.apiName}", e)
                            null
                        }
                        if (parsed != null) {
                            jsonObject.put(mappedApiName, parsed)
                        } else {
                            // 解析失败则按字符串传递，避免崩溃
                            jsonObject.put(mappedApiName, raw)
                        }
                    }
                }
                AppLogger.d("AIService", "添加参数 ${param.apiName} = ${param.currentValue}")
            }
        }

        // 当工具为空时，将enableToolCall视为false
        val effectiveEnableToolCall =
            enableToolCall && availableTools != null && availableTools.isNotEmpty()

        // 如果启用Tool Call且传入了工具列表，添加tools定义
        var toolsJson: String? = null
        if (effectiveEnableToolCall) {
            val tools = buildToolDefinitions(availableTools!!)
            if (tools.length() > 0) {
                jsonObject.put("tools", tools)
                jsonObject.put("tool_choice", "auto") // 让模型自动决定是否使用工具
                toolsJson = tools.toString() // 保存工具定义用于token计算
                AppLogger.d("AIService", "Tool Call已启用，添加了 ${tools.length()} 个工具定义")
            }
        }

        // 使用新的核心逻辑构建消息并获取token计数
        val (messagesArray, tokenCount) = messageSerializer.buildMessagesAndCountTokens(
            context,
            chatHistory,
            effectiveEnableToolCall,
            toolsJson,
            preserveThinkInHistory
        )
        jsonObject.put("messages", messagesArray)

        val finalRequestObject =
            if (useResponsesApi) {
                convertChatRequestToResponsesRequest(jsonObject)
            } else {
                jsonObject
            }

        customizeFinalRequestObject(finalRequestObject, messagesArray, toolsJson)

        // 使用分块日志函数记录请求体（省略过长的tools字段）
        logRequestBody("AIService", finalRequestObject, "Request body: ")

        return finalRequestObject
    }
}
