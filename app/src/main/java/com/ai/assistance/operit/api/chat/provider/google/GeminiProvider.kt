package com.ai.assistance.operit.api.chat.provider.google

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.AIService
import com.ai.assistance.operit.api.chat.error.HttpStatusCodeException
import com.ai.assistance.operit.api.chat.keypool.ApiKeyProvider
import com.ai.assistance.operit.api.chat.model.ModelListFetcher
import com.ai.assistance.operit.api.chat.protocol.gemini.GEMINI_TAG
import com.ai.assistance.operit.api.chat.protocol.gemini.GeminiRequestBuilder
import com.ai.assistance.operit.api.chat.protocol.gemini.content.GeminiContentSerializer
import com.ai.assistance.operit.api.chat.protocol.gemini.logError
import com.ai.assistance.operit.api.chat.protocol.gemini.logLargeString
import com.ai.assistance.operit.api.chat.protocol.gemini.stream.GeminiStreamProcessor
import com.ai.assistance.operit.api.chat.request.ProviderCallState
import com.ai.assistance.operit.core.chat.context.TokenCacheManager
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.core.chat.hooks.toPromptTurns
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelOption
import com.ai.assistance.operit.data.config.model.ModelParameter
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.logging.HttpLogSanitizer
import com.ai.assistance.operit.util.stream.Stream
import java.io.IOException
import java.net.URL
import kotlinx.coroutines.CancellationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject

/** Google Gemini API的实现 支持标准Gemini接口流式传输 */
open class GeminiProvider(
    protected val apiEndpoint: String,
    protected val apiKeyProvider: ApiKeyProvider,
    protected val modelName: String,
    private val client: OkHttpClient,
    protected val customHeaders: Map<String, String> = emptyMap(),
    private val providerType: ApiProviderType = ApiProviderType.GOOGLE,
    private val enableGoogleSearch: Boolean = false,
    private val enableToolCall: Boolean = false, // 是否启用Tool Call接口（预留，Gemini有原生tool支持）
    private val thinkingConfigurations: String = "",
    private val thinkingOptionId: String = ""
) : AIService {
    private val calls = ProviderCallState()

    internal val history by lazy {
        GeminiContentSerializer(
            enableGoogleSearch = enableGoogleSearch,
            enableToolCall = enableToolCall,
            tokenCacheManager = tokenCacheManager,
        )
    }

    internal val requestBuilder by lazy {
        GeminiRequestBuilder(
            apiEndpoint = apiEndpoint,
            modelName = modelName,
            providerType = providerType,
            enableGoogleSearch = enableGoogleSearch,
            enableToolCall = enableToolCall,
            thinkingConfigurations = thinkingConfigurations,
            thinkingOptionId = thinkingOptionId,
            JSON = JSON,
            history = history,
        )
    }

    internal val streamProcessor by lazy {
        GeminiStreamProcessor(
            calls = calls,
            enableGoogleSearch = enableGoogleSearch,
            enableToolCall = enableToolCall,
            tokenCacheManager = tokenCacheManager,
            unwrapStreamingPayloadHook = ::unwrapStreamingPayload,
        )
    }

    private val executor by lazy {
        GeminiRequestExecutor(
            calls = calls,
            apiKeyProvider = apiKeyProvider,
            modelName = modelName,
            client = client,
            tokenCacheManager = tokenCacheManager,
            createRequestHook = ::createRequest,
            requestBuilder = requestBuilder,
            streamProcessor = streamProcessor,
        )
    }

    protected val JSON = "application/json".toMediaType()

    /**
     * 带 HTTP 状态码的 API 异常，供统一重试日志和最终错误展示使用。
     */
    class HttpStatusException(
        message: String,
        override val statusCode: Int,
        override val retryAfterMs: Long? = null,
        cause: Throwable? = null
    ) : IOException(message, cause), HttpStatusCodeException

    // Token计数
    private val tokenCacheManager = TokenCacheManager()

    override val inputTokenCount: Long
        get() = tokenCacheManager.totalInputTokenCount

    override val cachedInputTokenCount: Long
        get() = tokenCacheManager.cachedInputTokenCount

    override val outputTokenCount: Long
        get() = tokenCacheManager.outputTokenCount

    // 供应商:模型标识符
    override val providerModel: String
        get() = "${providerType.name}:$modelName"

    override fun cancelStreaming() = calls.cancel()

    // 重置Token计数
    override fun resetTokenCounts() {
        tokenCacheManager.resetTokenCounts()
    }

    override val outputTruncatedByLimit: Boolean
        get() = calls.outputStoppedByLimit

    override suspend fun calculateInputTokens(
            chatHistory: List<PromptTurn>,
            availableTools: List<ToolPrompt>?
    ): Long =
        history.calculateInputTokens(chatHistory, availableTools)

    /** 发送消息到Gemini API */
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

    /** 创建HTTP请求 */
    protected open suspend fun createRequest(
            context: Context,
            requestBody: RequestBody,
            isStreaming: Boolean,
            requestId: String
    ): Request {
        // 确定请求URL
        val baseUrl = determineBaseUrl(apiEndpoint)
        val method = if (isStreaming) "streamGenerateContent" else "generateContent"
        val requestUrl = "$baseUrl/v1beta/models/$modelName:$method"

        AppLogger.d(GEMINI_TAG, "请求URL: $requestUrl")

        // 创建Request Builder
        val builder = Request.Builder()

        // 添加自定义请求头
        customHeaders.forEach { (key, value) ->
            builder.addHeader(key, value)
        }

        // 添加API密钥
        val currentApiKey = apiKeyProvider.getApiKey()
        val finalUrl =
            if (requestUrl.contains("?")) {
                "$requestUrl&key=$currentApiKey"
            } else {
                "$requestUrl?key=$currentApiKey"
            }

        val request = builder.url(finalUrl)
                .post(requestBody)
                .addHeader("Content-Type", "application/json")
                .build()

        logLargeString(GEMINI_TAG, context.getString(R.string.gemini_request_headers, HttpLogSanitizer.headersForLog(request.headers)))
        return request
    }

    /** 确定基础URL */
    private fun determineBaseUrl(endpoint: String): String {
        return try {
            val url = URL(endpoint)
            val port = if (url.port != -1) ":${url.port}" else ""
            "${url.protocol}://${url.host}${port}"
        } catch (e: Exception) {
            logError("解析API端点失败", e)
            "https://generativelanguage.googleapis.com"
        }
    }

    /** Antigravity 的 SSE 把 Gemini 响应包在 response 里，普通 Gemini 保持原样。 */
    protected open fun unwrapStreamingPayload(json: JSONObject): JSONObject = json

    /** 获取模型列表 */
    override suspend fun getModelsList(context: Context): Result<List<ModelOption>> {
        return ModelListFetcher.getModelsList(
            context = context,
            apiKey = apiKeyProvider.getApiKey(),
            apiEndpoint = apiEndpoint,
            apiProviderType = ApiProviderType.GOOGLE
        )
    }

    override suspend fun testConnection(context: Context): Result<String> {
        return try {
            // 通过发送一条短消息来测试完整的连接、认证和API端点。
            // 这比getModelsList更可靠，因为它直接命中了聊天API。
            // 提供一个通用的系统提示，以防止某些需要它的模型出现错误。
            val testHistory = listOf("system" to "You are a helpful assistant.").toPromptTurns()
            val stream = sendMessage(
                context = context,
                chatHistory = testHistory + PromptTurn(kind = PromptTurnKind.USER, content = "Hi"),
                modelParameters = emptyList(),
                enableThinking = false,
                stream = false,
                onTokensUpdated = { _, _, _ -> },
                onUsageReported = null,
                onNonFatalError = {},
                enableRetry = false,
                recordTokenUsage = false,
            )

            // 消耗流以确保连接有效。
            // 对 "Hi" 的响应应该很短，所以这会很快完成。
            var hasReceivedData = false
            stream.collect {
                hasReceivedData = true
            }

            // 某些情况下，即使连接成功，也可能不会返回任何数据（例如，如果模型只处理了提示而没有生成响应）。
            // 因此，只要不抛出异常，我们就认为连接成功。
            Result.success(context.getString(R.string.gemini_connection_success))
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 取消必须原样传播，不能变成 Result.failure
            throw e
        } catch (e: Exception) {
            logError("连接测试失败", e)
            Result.failure(IOException(context.getString(R.string.gemini_connection_test_failed, e.message ?: ""), e))
        }
    }
}
