package com.ai.assistance.operit.api.chat.provider.deepseek

import android.content.Context
import com.ai.assistance.operit.api.chat.keypool.ApiKeyProvider
import com.ai.assistance.operit.api.chat.model.ThinkingConfigurationApplier
import com.ai.assistance.operit.api.chat.protocol.openai.responses.OpenAIResponsesPayloadAdapter
import com.ai.assistance.operit.api.chat.protocol.openai.responses.ResponsesWebSearchSource
import com.ai.assistance.operit.api.chat.provider.openai.OpenAIProvider
import com.ai.assistance.operit.core.chat.context.ChatUtils
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.media.ImageLink
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelParameter
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import org.json.JSONObject

internal class DeepseekResponsesProvider(
    private val responsesApiEndpoint: String,
    apiKeyProvider: ApiKeyProvider,
    modelName: String,
    client: OkHttpClient,
    customHeaders: Map<String, String>,
    supportsVision: Boolean,
    supportsAudio: Boolean,
    supportsVideo: Boolean,
    enableToolCall: Boolean,
    thinkingConfigurations: String,
    thinkingOptionId: String
) : OpenAIProvider(
    apiEndpoint = responsesApiEndpoint,
    apiKeyProvider = apiKeyProvider,
    modelName = modelName,
    client = client,
    customHeaders = customHeaders,
    providerType = ApiProviderType.DEEPSEEK,
    supportsVision = supportsVision,
    supportsAudio = supportsAudio,
    supportsVideo = supportsVideo,
    enableToolCall = enableToolCall,
    thinkingConfigurations = thinkingConfigurations,
    thinkingOptionId = thinkingOptionId
) {
    override val useResponsesApi: Boolean = true
    override val bufferResponsesOutputTextUntilItemDone: Boolean = true
    /** DeepSeek Files API 图片上传器（与 Chat Completions 协议线共用的抽取实现） */
    private val fileUploader =
        DeepseekFileUploader(responsesApiEndpoint, apiKeyProvider, client, customHeaders)

    /** 发送前把消息中的图片上传至 DeepSeek Files API 换取 file_id，失败回退 base64 */
    override suspend fun prepareMediaForRequest(context: Context, chatHistory: List<PromptTurn>) {
        fileUploader.prepareMedia(supportsVision, chatHistory, "DeepseekResponsesProvider")
    }

    /**
     * 上传图片使用 DeepSeek 文件块，由 DeepseekResponsesPayloadAdapter 转换为
     * Responses 协议的 input_image + file_id 引用。
     */
    override fun buildImageContentPart(link: ImageLink): JSONObject {
        val fileId = fileUploader.fileIdFor(link.id)
        if (fileId != null) {
            return JSONObject().apply {
                put("type", "file")
                put("file_id", fileId)
            }
        }
        return super.buildImageContentPart(link)
    }

    override fun isResponsesCommentaryMessage(item: JSONObject): Boolean {
        return item.optString("phase", "").trim().equals("commentary", ignoreCase = true)
    }

    override fun convertChatRequestToResponsesRequest(requestObject: JSONObject): JSONObject {
        return DeepseekResponsesPayloadAdapter.toResponsesRequest(requestObject)
    }

    override fun createResponsesReasoningMetadataTag(item: JSONObject): String? {
        return DeepseekResponsesPayloadAdapter.createReasoningMetadataTag(item)
    }

    override fun createResponsesMessageMetadataTag(item: JSONObject, bufferedText: String): String? {
        return DeepseekResponsesPayloadAdapter.createStreamingCommentaryMetadataTag(item, bufferedText)
    }

    override fun parseResponsesNonStreamingResponse(
        jsonResponse: JSONObject
    ): OpenAIResponsesPayloadAdapter.ParsedResponseOutput {
        return DeepseekResponsesPayloadAdapter.parseNonStreamingResponse(jsonResponse)
    }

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
        val requestJson = createRequestBodyObject(
            context = context,
            chatHistory = requestChatHistory,
            modelParameters = modelParameters,
            stream = stream,
            availableTools = availableTools,
            preserveThinkInHistory = preserveThinkInHistory
        )
        ThinkingConfigurationApplier.apply(
            context = context,
            requestJson = requestJson,
            providerTypeId = ApiProviderType.DEEPSEEK.name,
            modelName = modelName,
            apiEndpoint = responsesApiEndpoint,
            thinkingConfigurations = thinkingConfigurations,
            enableThinking = enableThinking,
            optionId = thinkingOptionId ?: this.thinkingOptionId,
        )
        return createJsonRequestBody(requestJson.toString())
    }

    override fun formatResponsesWebSearchDisplayXml(
        context: Context,
        item: JSONObject,
        response: JSONObject?
    ): String? {
        if (item.optString("type", "") != "web_search_call") {
            return null
        }

        val action = item.optJSONObject("action")
        val actionType = action?.optString("type", "")?.trim().orEmpty()
        val queries = collectResponsesWebSearchQueries(action, actionType)
        val status = item.optString("status", "").trim()
        val sources = mergeResponsesWebSearchSources(
            primary = collectResponsesWebSearchActionSources(action, actionType) +
                collectResponsesWebSearchSourceArray(action?.optJSONArray("sources")),
            additional = collectResponsesWebSearchSources(response)
        )
        if (queries.isEmpty() && sources.isEmpty()) {
            return null
        }

        return buildDeepseekSearchXml(
            actionType = actionType,
            queries = queries,
            status = status,
            sources = sources,
        )
    }

    private fun buildDeepseekSearchXml(
        actionType: String,
        queries: List<String>,
        status: String,
        sources: List<ResponsesWebSearchSource>
    ): String {
        return buildString {
            append("<search")
            appendXmlAttribute("provider", "deepseek")
            appendXmlAttribute("action", actionType)
            appendXmlAttribute("status", status)
            append(">")
            queries.forEach { query ->
                append("\n  <query>")
                append(escapeXmlText(query))
                append("</query>")
            }
            sources.forEach { source ->
                append("\n  <source")
                appendResponsesWebSearchSourceAttributes(this, source)
                append(" />")
            }
            append("\n</search>")
        }
    }

    private fun StringBuilder.appendXmlAttribute(name: String, value: String) {
        if (value.isEmpty()) {
            return
        }
        append(" ")
        append(name)
        append("=\"")
        append(escapeXmlAttribute(value))
        append("\"")
    }

    private fun escapeXmlAttribute(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    private fun escapeXmlText(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }

}
