package com.ai.assistance.operit.api.chat.provider.anthropic

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.AIService
import com.ai.assistance.operit.api.chat.error.HttpStatusCodeException
import com.ai.assistance.operit.api.chat.keypool.ApiKeyProvider
import com.ai.assistance.operit.api.chat.model.ModelListFetcher
import com.ai.assistance.operit.api.chat.protocol.anthropic.ClaudeParameters
import com.ai.assistance.operit.api.chat.protocol.anthropic.ClaudeRequestBuilder
import com.ai.assistance.operit.api.chat.protocol.anthropic.message.ClaudeMessageSerializer
import com.ai.assistance.operit.api.chat.protocol.anthropic.stream.ClaudeStreamProcessor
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
import com.ai.assistance.operit.util.stream.Stream
import java.io.IOException
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.json.JSONObject

open class ClaudeProvider(
    private val apiEndpoint: String,
    private val apiKeyProvider: ApiKeyProvider,
    private val modelName: String,
    private val client: OkHttpClient,
    private val customHeaders: Map<String, String> = emptyMap(),
    private val providerType: ApiProviderType = ApiProviderType.ANTHROPIC,
    private val enableToolCall: Boolean = false, // 是否启用Tool Call接口（预留，Claude有原生tool支持）
    private val enableClaude1hPromptCache: Boolean = false,
    private val thinkingConfigurations: String = "",
    private val thinkingOptionId: String = "",
    private val messagesDefaultMaxTokens: Int? = null,
    private val useBearerAuthentication: Boolean = false,
) : AIService {
    private val calls = ProviderCallState()

    internal val history by lazy {
        ClaudeMessageSerializer(
            enableToolCall = enableToolCall,
            enableClaude1hPromptCache = enableClaude1hPromptCache,
            tokenCacheManager = tokenCacheManager,
        )
    }

    private val requestBuilder by lazy {
        ClaudeRequestBuilder(
            apiEndpoint = apiEndpoint,
            modelName = modelName,
            providerType = providerType,
            enableToolCall = enableToolCall,
            thinkingConfigurations = thinkingConfigurations,
            thinkingOptionId = thinkingOptionId,
            messagesDefaultMaxTokens = messagesDefaultMaxTokens,
            JSON = JSON,
            history = history,
            addParametersHook = ::addParameters,
        )
    }

    internal val streamProcessor by lazy {
        ClaudeStreamProcessor(
            calls = calls,
            tokenCacheManager = tokenCacheManager,
            enableToolCall = enableToolCall,
            markOutputLimitHook = ::markOutputLimit,
        )
    }

    private val executor by lazy {
        ClaudeRequestExecutor(
            calls = calls,
            apiEndpoint = apiEndpoint,
            apiKeyProvider = apiKeyProvider,
            modelName = modelName,
            client = client,
            customHeaders = customHeaders,
            providerType = providerType,
            useBearerAuthentication = useBearerAuthentication,
            tokenCacheManager = tokenCacheManager,
            logFinalOutputHook = ::logFinalOutput,
            requestBuilder = requestBuilder,
            streamProcessor = streamProcessor,
        )
    }

    private val JSON = "application/json".toMediaType()

    /**
     * 带 HTTP 状态码的 API 异常，供统一重试日志和最终错误展示使用。
     */
    class HttpStatusException(
        message: String,
        override val statusCode: Int,
        override val retryAfterMs: Long? = null,
        cause: Throwable? = null
    ) : IOException(message, cause), HttpStatusCodeException

    // 添加token计数器
    private val tokenCacheManager = TokenCacheManager()

    // 公开token计数
    override val inputTokenCount: Long
        get() = tokenCacheManager.totalInputTokenCount

    override val cachedInputTokenCount: Long
        get() = tokenCacheManager.cachedInputTokenCount

    override val outputTokenCount: Long
        get() = tokenCacheManager.outputTokenCount

    // 供应商:模型标识符
    override val providerModel: String
        get() = "${providerType.name}:$modelName"

    // 重置token计数
    override fun resetTokenCounts() {
        tokenCacheManager.resetTokenCounts()
    }

    override val outputTruncatedByLimit: Boolean
        get() = calls.outputStoppedByLimit

    private fun markOutputLimit(reason: String) {
        val normalized = reason.trim()
        if (normalized.equals("max_tokens", ignoreCase = true) ||
            normalized.equals("length", ignoreCase = true)
        ) {
            calls.outputStoppedByLimit = true
        }
    }

    private fun logLargeString(tag: String, message: String, prefix: String = "") {
        val maxLogSize = 3000
        if (message.length > maxLogSize) {
            val chunkCount = message.length / maxLogSize + 1
            for (i in 0 until chunkCount) {
                val start = i * maxLogSize
                val end = minOf((i + 1) * maxLogSize, message.length)
                val chunkMessage = message.substring(start, end)
                AppLogger.d(tag, "$prefix Part ${i + 1}/$chunkCount: $chunkMessage")
            }
        } else {
            AppLogger.d(tag, "$prefix$message")
        }
    }

    private fun logFinalOutput(content: CharSequence, prefix: String = "Claude final output: ") {
        val finalOutput = content.toString()
        if (finalOutput.isBlank()) {
            AppLogger.d("AIService", "${prefix.trimEnd()}[empty]")
            return
        }
        logLargeString("AIService", finalOutput, prefix)
    }

    override fun cancelStreaming() = calls.cancel()

    override suspend fun calculateInputTokens(
            chatHistory: List<PromptTurn>,
            availableTools: List<ToolPrompt>?
    ): Long =
        history.calculateInputTokens(chatHistory, availableTools)

    protected open fun addParameters(jsonObject: JSONObject, modelParameters: List<ModelParameter<*>>) =
        ClaudeParameters.addParameters(jsonObject, modelParameters)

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

    /**
     * 获取模型列表 注意：此方法直接调用ModelListFetcher获取模型列表
     * @return 模型列表结果
     */
    override suspend fun getModelsList(context: Context): Result<List<ModelOption>> {
        // 调用ModelListFetcher获取模型列表
        return ModelListFetcher.getModelsList(
            context = context,
            apiKey = apiKeyProvider.getApiKey(),
            apiEndpoint = apiEndpoint,
            apiProviderType = providerType
        )
    }

    override suspend fun testConnection(context: Context): Result<String> {
        return try {
            // 通过发送一条短消息来测试完整的连接、认证和API端点。
            // 这比getModelsList更可靠，因为它直接命中了聊天API。
            // 提供一个通用的系统提示，以防止某些需要它的模型出现错误。
            val testHistory = listOf("system" to "You are a helpful assistant.").toPromptTurns()
            val stream = sendMessage(
                context,
                testHistory + PromptTurn(kind = PromptTurnKind.USER, content = "Hi"),
                emptyList(),
                false,
                onTokensUpdated = { _, _, _ -> },
                onUsageReported = null,
                onNonFatalError = {},
                enableRetry = false,
                recordTokenUsage = false,
            )

            // 消耗流以确保连接有效。
            // 对 "Hi" 的响应应该很短，所以这会很快完成。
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
}
