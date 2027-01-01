package com.ai.assistance.operit.api.chat.provider.openai

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.AIService
import com.ai.assistance.operit.api.chat.error.HttpStatusCodeException
import com.ai.assistance.operit.api.chat.keypool.ApiKeyProvider
import com.ai.assistance.operit.api.chat.model.ModelListFetcher
import com.ai.assistance.operit.api.chat.model.ThinkingConfigurationApplier
import com.ai.assistance.operit.api.chat.protocol.StructuredToolCallBridge
import com.ai.assistance.operit.api.chat.protocol.openai.chat.ChatCompletionsRequestBuilder
import com.ai.assistance.operit.api.chat.protocol.openai.media.OpenAIMediaEncoder
import com.ai.assistance.operit.api.chat.protocol.openai.message.OpenAIMessageSerializer
import com.ai.assistance.operit.api.chat.protocol.openai.responses.OpenAIResponsesPayloadAdapter
import com.ai.assistance.operit.api.chat.protocol.openai.responses.ResponsesSearchSources
import com.ai.assistance.operit.api.chat.protocol.openai.responses.ResponsesWebSearchSource
import com.ai.assistance.operit.api.chat.protocol.openai.stream.OpenAIStreamProcessor
import com.ai.assistance.operit.api.chat.protocol.openai.tool.OpenAIToolCodec
import com.ai.assistance.operit.api.chat.request.ProviderCallState
import com.ai.assistance.operit.core.chat.context.TokenCacheManager
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.core.chat.media.ImageLink
import com.ai.assistance.operit.core.chat.media.MediaLink
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelOption
import com.ai.assistance.operit.data.config.model.ModelParameter
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.logging.RequestBodyLogFormatter
import com.ai.assistance.operit.util.stream.Stream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * OpenAI API格式的实现，支持标准OpenAI接口和兼容此格式的其他提供商
 *
 * ## enableToolCall 参数说明
 *
 * `enableToolCall` 用于启用/禁用 OpenAI Tool Call API 原生格式。
 *
 * ### 工作原理
 *
 * 当 `enableToolCall = true` 时，本Provider会执行双向格式转换：
 *
 * 1. **发送请求前**：将内部XML格式的工具调用转换为OpenAI Tool Call格式
 *    - `<tool name="xxx"><param name="yyy">value</param></tool>`
 *    - → `{"tool_calls": [{"function": {"name": "xxx", "arguments": "{\"yyy\": \"value\"}"}}]}`
 *
 * 2. **接收响应后**：将API返回的Tool Call格式转换回XML格式
 *    - API返回的tool_calls对象 → XML格式
 *    - 保持上层代码对XML格式的兼容性
 *
 * ### 历史记录处理
 *
 * - **Assistant消息**：XML工具调用 → OpenAI `tool_calls` 字段
 * - **User消息**：XML `tool_result` → OpenAI `role: "tool"` 消息
 * - **tool_call_id追踪**：自动生成和匹配ID，确保工具调用与结果正确关联
 *
 * ### 适用场景
 *
 * - 使用支持原生Tool Call API的模型（GPT-4、Claude、Qwen等）
 * - 需要更结构化的工具调用处理
 * - 希望利用模型的自动工具选择功能
 *
 * ### 注意事项
 *
 * - 默认值为 `false`，需要显式启用
 * - 启用后会自动添加 `tools` 和 `tool_choice` 到请求体
 * - 流式响应中也支持增量工具调用数据的处理
 *
 * @param enableToolCall 是否启用Tool Call API格式转换（默认false）
 */
open class OpenAIProvider(
    private val apiEndpoint: String,
    private val apiKeyProvider: ApiKeyProvider,
    val modelName: String,
    private val client: OkHttpClient,
    private val customHeaders: Map<String, String> = emptyMap(),
    private val providerType: ApiProviderType = ApiProviderType.OPENAI,
    protected val supportsVision: Boolean = false, // 是否支持图片处理
    protected val supportsAudio: Boolean = false, // 是否支持音频输入
    protected val supportsVideo: Boolean = false, // 是否支持视频输入
    protected val supportsFiles: Boolean = false, // 是否支持文件输入
    val enableToolCall: Boolean = false, // 是否启用Tool Call接口
    private val includeUsageInStream: Boolean = false,
    protected val thinkingConfigurations: String = "",
    protected val thinkingOptionId: String = "",
    private val clockProfileId: String? = null,
) : AIService {
    private val calls = ProviderCallState()

    private val media by lazy {
        OpenAIMediaEncoder(
            supportsVision = supportsVision,
            supportsAudio = supportsAudio,
            supportsVideo = supportsVideo,
            supportsFiles = supportsFiles,
            useResponsesApi = useResponsesApi,
            buildAudioContentPartOverride = ::buildAudioContentPart,
            buildInputAudioPayloadOverride = ::buildInputAudioPayload,
            buildImageContentPartOverride = ::buildImageContentPart,
        )
    }

    private val messageSerializer by lazy {
        OpenAIMessageSerializer(
            useResponsesApi = useResponsesApi,
            tokenCacheManager = tokenCacheManager,
            parseXmlToolCallsHook = ::parseXmlToolCalls,
            media = media,
        )
    }

    private val requestBuilder by lazy {
        ChatCompletionsRequestBuilder(
            modelName = modelName,
            enableToolCall = enableToolCall,
            includeUsageInStream = includeUsageInStream,
            useResponsesApi = useResponsesApi,
            customizeFinalRequestObjectHook = ::customizeFinalRequestObject,
            convertChatRequestToResponsesRequestHook = ::convertChatRequestToResponsesRequest,
            logRequestBodyHook = ::logRequestBody,
            messageSerializer = messageSerializer,
        )
    }

    internal val streamProcessor by lazy {
        OpenAIStreamProcessor(
            calls = calls,
            tokenCacheManager = tokenCacheManager,
            useResponsesApi = useResponsesApi,
            enableToolCall = enableToolCall,
            client = client,
            logLargeStringHook = ::logLargeString,
            formatResponsesWebSearchDisplayXmlHook = ::formatResponsesWebSearchDisplayXml,
            createResponsesReasoningMetadataTagHook = ::createResponsesReasoningMetadataTag,
            createResponsesMessageMetadataTagHook = ::createResponsesMessageMetadataTag,
            bufferResponsesOutputTextUntilItemDone = bufferResponsesOutputTextUntilItemDone,
            isResponsesCommentaryMessageHook = ::isResponsesCommentaryMessage,
        )
    }

    private val executor by lazy {
        OpenAIRequestExecutor(
            clockProfileId = clockProfileId,
            thinkingConfigurations = thinkingConfigurations,
            useResponsesApi = useResponsesApi,
            calls = calls,
            apiEndpoint = apiEndpoint,
            apiKeyProvider = apiKeyProvider,
            modelName = modelName,
            client = client,
            customHeaders = customHeaders,
            providerType = providerType,
            tokenCacheManager = tokenCacheManager,
            parseResponsesNonStreamingResponseHook = ::parseResponsesNonStreamingResponse,
            applyAuthenticationHeadersHook = ::applyAuthenticationHeaders,
            logLargeStringHook = ::logLargeString,
            logFinalOutputHook = ::logFinalOutput,
            createRequestBodyHook = ::createRequestBody,
            prepareMediaForRequestHook = ::prepareMediaForRequest,
            streamProcessor = streamProcessor,
        )
    }

    protected val JSON = "application/json".toMediaType()

    override val outputTruncatedByLimit: Boolean
        get() = calls.outputStoppedByLimit

    /**
     * 带 HTTP 状态码的 API 异常，供统一重试日志和最终错误展示使用。
     */
    class HttpStatusException(
        message: String,
        override val statusCode: Int,
        override val retryAfterMs: Long? = null,
        cause: Throwable? = null
    ) : IOException(message, cause), HttpStatusCodeException

    // Token缓存管理器
    val tokenCacheManager = TokenCacheManager()

    protected open val useResponsesApi: Boolean = false

    // 公开token计数
    override val inputTokenCount: Long
        get() = tokenCacheManager.totalInputTokenCount

    override val outputTokenCount: Long
        get() = tokenCacheManager.outputTokenCount

    override val cachedInputTokenCount: Long
        get() = tokenCacheManager.cachedInputTokenCount

    // 供应商:模型标识符
    override val providerModel: String
        get() = "${providerType.name}:$modelName"

    // 重置token计数
    override fun resetTokenCounts() {
        tokenCacheManager.resetTokenCounts()
    }

    protected open fun customizeFinalRequestObject(
        requestObject: JSONObject,
        messagesArray: JSONArray,
        toolsJson: String?
    ) {
    }

    protected open fun convertChatRequestToResponsesRequest(requestObject: JSONObject): JSONObject {
        return OpenAIResponsesPayloadAdapter.toResponsesRequest(requestObject)
    }

    protected open fun createResponsesReasoningMetadataTag(item: JSONObject): String? {
        return OpenAIResponsesPayloadAdapter.createReasoningMetadataTag(item)
    }

    protected open fun createResponsesMessageMetadataTag(
        item: JSONObject,
        bufferedText: String
    ): String? = null

    protected open fun parseResponsesNonStreamingResponse(
        jsonResponse: JSONObject
    ): OpenAIResponsesPayloadAdapter.ParsedResponseOutput {
        return OpenAIResponsesPayloadAdapter.parseNonStreamingResponse(jsonResponse)
    }

    protected open fun applyAuthenticationHeaders(
        builder: Request.Builder,
        currentApiKey: String
    ) {
        if (currentApiKey.isNotEmpty()) {
            builder.addHeader("Authorization", "Bearer $currentApiKey")
        }
    }

    override fun cancelStreaming() = calls.cancel()

    override suspend fun getModelsList(context: Context): Result<List<ModelOption>> {
         return ModelListFetcher.getModelsList(
             context = context,
             apiKey = apiKeyProvider.getApiKey(),
             apiEndpoint = apiEndpoint,
             apiProviderType = providerType
         )
     }

    override suspend fun testConnection(context: Context): Result<String> {
         return try {
             val testHistory =
                 listOf(
                     PromptTurn(kind = PromptTurnKind.SYSTEM, content = "You are a helpful assistant."),
                     PromptTurn(kind = PromptTurnKind.USER, content = "Hi")
                 )
             val stream =
                 sendMessage(
                     context,
                     testHistory,
                     emptyList(),
                     false,
                     onTokensUpdated = { _, _, _ -> },
                      onUsageReported = null,
                      onNonFatalError = {},
                      enableRetry = false,
                      recordTokenUsage = false,
                 )

             stream.collect { _ -> }
             Result.success(context.getString(R.string.openai_connection_success))
         } catch (e: kotlinx.coroutines.CancellationException) {
             // 取消必须原样传播，不能变成 Result.failure
             throw e
         } catch (e: Exception) {
             AppLogger.e("AIService", "连接测试失败", e)
             Result.failure(IOException(context.getString(R.string.openai_connection_test_failed, e.message ?: ""), e))
         }
     }

    // 工具函数：分块打印大型文本日志
    protected fun logLargeString(tag: String, message: String, prefix: String = "") {
        // 设置单次日志输出的最大长度（Android日志上限约为4000字符）
        val maxLogSize = 3000

        // 如果消息长度超过限制，分块打印
        if (message.length > maxLogSize) {
            // 计算需要分多少块打印
            val chunkCount = message.length / maxLogSize + 1

            for (i in 0 until chunkCount) {
                val start = i * maxLogSize
                val end = minOf((i + 1) * maxLogSize, message.length)
                val chunkMessage = message.substring(start, end)

                // 打印带有编号的日志
                AppLogger.d(tag, "$prefix Part ${i + 1}/$chunkCount: $chunkMessage")
            }

        } else {
            // 消息长度在限制之内，直接打印
            AppLogger.d(tag, "$prefix$message")
        }
    }

    protected fun logRequestBody(tag: String, body: JSONObject, prefix: String) {
        logLargeString(tag, RequestBodyLogFormatter.format(body), prefix)
    }

    protected fun logFinalOutput(tag: String, content: CharSequence, prefix: String = "Final output: ") {
        val finalOutput = content.toString()
        if (finalOutput.isBlank()) {
            AppLogger.d(tag, "${prefix.trimEnd()}[empty]")
            return
        }
        logLargeString(tag, finalOutput, prefix)
    }

    // 创建请求体
    protected open fun createRequestBody(
        context: Context,
        chatHistory: List<PromptTurn>,
        modelParameters: List<ModelParameter<*>> = emptyList(),
        enableThinking: Boolean = false,
        thinkingOptionId: String? = null,
        stream: Boolean = true,
        availableTools: List<ToolPrompt>? = null,
        preserveThinkInHistory: Boolean = false
    ): RequestBody {
        val requestJson =
            createRequestBodyObject(context, chatHistory, modelParameters, stream, availableTools, preserveThinkInHistory)
        ThinkingConfigurationApplier.apply(
            context = context,
            requestJson = requestJson,
            providerTypeId = providerType.name,
            modelName = modelName,
            apiEndpoint = apiEndpoint,
            thinkingConfigurations = thinkingConfigurations,
            enableThinking = enableThinking,
            optionId = thinkingOptionId ?: this.thinkingOptionId,
        )
        return createJsonRequestBody(requestJson.toString())
    }

    protected fun createJsonRequestBody(jsonString: String): RequestBody {
        return jsonString.toByteArray(Charsets.UTF_8).toRequestBody(JSON)
    }

    /**
     * 内部方法，用于构建请求体的JSON字符串，以便子类可以重用和扩展。
     */
    protected fun createRequestBodyInternal(
        context: Context,
        chatHistory: List<PromptTurn>,
        modelParameters: List<ModelParameter<*>> = emptyList(),
        stream: Boolean = true,
        availableTools: List<ToolPrompt>? = null,
        preserveThinkInHistory: Boolean = false
    ): String = createRequestBodyObject(
        context, chatHistory, modelParameters, stream, availableTools, preserveThinkInHistory
    ).toString()

    // 直接传递可修改的请求对象，避免内置 Provider 先序列化再解析完整历史。
    protected fun createRequestBodyObject(
        context: Context,
        chatHistory: List<PromptTurn>,
        modelParameters: List<ModelParameter<*>> = emptyList(),
        stream: Boolean = true,
        availableTools: List<ToolPrompt>? = null,
        preserveThinkInHistory: Boolean = false
    ): JSONObject =
        requestBuilder.createRequestBodyObject(
            context,
            chatHistory,
            modelParameters,
            stream,
            availableTools,
            preserveThinkInHistory,
        )

    protected fun comparableContentForTurn(turn: PromptTurn, preserveThinkInHistory: Boolean) =
        messageSerializer.comparableContentForTurn(turn, preserveThinkInHistory)

    protected fun prepareHistoryForProvider(chatHistory: List<PromptTurn>, useToolCall: Boolean) =
        messageSerializer.prepareHistoryForProvider(chatHistory, useToolCall)

    protected fun generatedToolCallId(ordinal: Int) = messageSerializer.generatedToolCallId(ordinal)

    protected fun calculateAndStoreInputTokens(
        providerReadyHistory: List<PromptTurn>,
        toolsJson: String? = null,
        preserveThinkInHistory: Boolean = false,
    ) = messageSerializer.calculateAndStoreInputTokens(providerReadyHistory, toolsJson, preserveThinkInHistory)

    protected fun audioFormatFromMime(mimeType: String): String =
        media.audioFormatFromMime(mimeType)

    /** 音频内容类型由服务商协议决定，兼容接口不一定接受 OpenAI 的 input_audio。 */
    protected open fun buildAudioContentPart(link: MediaLink): JSONObject =
        media.buildAudioContentPart(link)

    protected open fun buildInputAudioPayload(link: MediaLink): JSONObject =
        media.buildInputAudioPayload(link)

    protected fun appendReadableImageMessageIfNeeded(
        messagesArray: JSONArray,
        sourceContent: String,
        sourceLabel: String
    ) =
        media.appendReadableImageMessageIfNeeded(messagesArray, sourceContent, sourceLabel)

    protected fun appendReadableImageMessageIfNeeded(
        messagesArray: JSONArray,
        sourceContents: List<String>,
        sourceLabel: String
    ) =
        media.appendReadableImageMessageIfNeeded(messagesArray, sourceContents, sourceLabel)

    /**
     * 构建content字段（可能是字符串或数组）
     * @param text 要处理的文本内容
     * @param role API消息角色；user/summary允许注入多媒体内容，Responses的tool输出可携带结构化图片
     * @return 纯文本字符串或包含图片和文本的JSONArray
     */
    fun buildContentField(context: Context, text: String, role: String = "user"): Any =
        media.buildContentField(context, text, role)

    internal fun buildUserContentField(context: Context, text: String, turn: PromptTurn): Any =
        media.buildContentField(context, text, userAttachments = StructuredToolCallBridge.carriesUserAttachments(turn))

    /**
     * 构建单张图片的内容块（OpenAI兼容格式：image_url + base64 data URL）。
     * 子类可覆写以改用其他传输方式（例如 DeepSeek Files API 的 file_id 引用）。
     * @param link 图片链接
     * @return 图片内容块 JSONObject
     */
    protected open fun buildImageContentPart(link: ImageLink): JSONObject =
        media.buildImageContentPart(link)

    /**
     * 在构建请求体之前预处理消息中的媒体内容（基类为空实现）。
     * 子类可覆写以执行媒体上传等前置操作（例如 DeepSeek 将图片上传至 Files API）。
     * 此方法在 sendMessage 的重试循环之前调用一次，位于挂起上下文中。
     * @param context Android上下文
     * @param chatHistory 聊天历史
     */
    protected open suspend fun prepareMediaForRequest(
        context: Context,
        chatHistory: List<PromptTurn>
    ) {
    }

    /**
     * 构建消息列表并计算token（核心逻辑）
     * @param message 用户消息
     * @param chatHistory 聊天历史
     * @param useToolCall 是否启用Tool Call格式转换（会根据工具可用性动态决定）
     * @param toolsJson 工具定义的JSON字符串，用于token计算
     * @return Pair(消息列表JSONArray, 输入token计数)
     */
    protected fun buildMessagesAndCountTokens(
        context: Context,
        chatHistory: List<PromptTurn>,
        useToolCall: Boolean = false,
        toolsJson: String? = null,
        preserveThinkInHistory: Boolean = false
    ): Pair<JSONArray, Long> =
        messageSerializer.buildMessagesAndCountTokens(
            context,
            chatHistory,
            useToolCall,
            toolsJson,
            preserveThinkInHistory,
        )

    override suspend fun calculateInputTokens(
        chatHistory: List<PromptTurn>,
        availableTools: List<ToolPrompt>?
    ): Long {
        // 构建工具定义的JSON字符串
        val toolsJson =
            if (enableToolCall && availableTools != null && availableTools.isNotEmpty()) {
                val tools = buildToolDefinitions(availableTools)
                if (tools.length() > 0) tools.toString() else null
            } else {
                null
        }
        // 使用TokenCacheManager计算token数量
        return tokenCacheManager.calculateInputTokens(
            messageSerializer.buildComparableHistory(chatHistory, preserveThinkInHistory = false),
            toolsJson,
            updateState = false
        )
    }

    /**
     * 从ToolPrompt列表构建Tool Call的JSON Schema定义
     */
    fun buildToolDefinitions(toolPrompts: List<ToolPrompt>): JSONArray =
        OpenAIToolCodec.buildToolDefinitions(toolPrompts)

    protected fun wrapPackageToolCallsWithProxy(toolCalls: JSONArray) =
        messageSerializer.wrapPackageToolCallsWithProxy(toolCalls)

    open fun parseXmlToolCalls(content: String): Pair<String, JSONArray?> =
        StructuredToolCallBridge.parseXmlToolCalls(content)

    fun parseXmlToolResults(content: String) = messageSerializer.parseXmlToolResults(content)

    protected open fun formatResponsesWebSearchDisplayXml(
        context: Context,
        item: JSONObject,
        response: JSONObject? = null
    ): String? = null

    protected open val bufferResponsesOutputTextUntilItemDone: Boolean = false

    protected open fun isResponsesCommentaryMessage(item: JSONObject): Boolean = false

    protected fun collectResponsesWebSearchSources(
        response: JSONObject?
    ): List<ResponsesWebSearchSource> =
        ResponsesSearchSources.collectResponsesWebSearchSources(response)

    protected fun collectResponsesWebSearchSourceArray(
        sources: JSONArray?
    ): List<ResponsesWebSearchSource> =
        ResponsesSearchSources.collectResponsesWebSearchSourceArray(sources)

    protected fun collectResponsesWebSearchActionSources(
        action: JSONObject?,
        actionType: String
    ): List<ResponsesWebSearchSource> =
        ResponsesSearchSources.collectResponsesWebSearchActionSources(action, actionType)

    protected fun mergeResponsesWebSearchSources(
        primary: List<ResponsesWebSearchSource>,
        additional: List<ResponsesWebSearchSource>
    ): List<ResponsesWebSearchSource> =
        ResponsesSearchSources.mergeResponsesWebSearchSources(primary, additional)

    protected fun appendResponsesWebSearchSourceAttributes(
        output: StringBuilder,
        source: ResponsesWebSearchSource
    ) =
        ResponsesSearchSources.appendResponsesWebSearchSourceAttributes(output, source)

    protected fun collectResponsesWebSearchQueries(
        action: JSONObject?,
        actionType: String
    ): List<String> =
        ResponsesSearchSources.collectResponsesWebSearchQueries(action, actionType)

    override suspend fun sendMessage(
        context: Context,
        chatHistory: List<PromptTurn>,
        modelParameters: List<ModelParameter<*>>,
        enableThinking: Boolean,
        thinkingOptionId: String?,
        stream: Boolean,
        availableTools: List<ToolPrompt>?,
        preserveThinkInHistory: Boolean,
        onTokensUpdated: suspend (input: Long, cachedInput: Long, output: Long) -> Unit,
        onUsageReported: (suspend (com.ai.assistance.operit.data.stats.ProviderUsageSnapshot, attempt: Int) -> Unit)?,
        onNonFatalError: suspend (error: String) -> Unit,
        enableRetry: Boolean,
        recordTokenUsage: Boolean,
        onUsageFinalized: (suspend (attempt: Int?) -> Unit)?,
    ): Stream<String> =
        executor.sendMessage(
            context,
            chatHistory,
            modelParameters,
            enableThinking,
            thinkingOptionId,
            stream,
            availableTools,
            preserveThinkInHistory,
            onTokensUpdated,
            onUsageReported,
            onNonFatalError,
            enableRetry,
            recordTokenUsage,
            onUsageFinalized,
        )
}
