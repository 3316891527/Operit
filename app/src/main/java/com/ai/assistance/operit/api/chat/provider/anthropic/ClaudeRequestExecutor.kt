package com.ai.assistance.operit.api.chat.provider.anthropic

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.error.FirstTokenTimeoutException
import com.ai.assistance.operit.api.chat.error.RequestFailure
import com.ai.assistance.operit.api.chat.error.RequestFailureCode
import com.ai.assistance.operit.api.chat.error.RequestFailureException
import com.ai.assistance.operit.api.chat.error.RequestFailureTrace
import com.ai.assistance.operit.api.chat.error.ResponseJson
import com.ai.assistance.operit.api.chat.keypool.*
import com.ai.assistance.operit.api.chat.keypool.ApiKeyAttemptReport
import com.ai.assistance.operit.api.chat.keypool.ApiKeyErrorClass
import com.ai.assistance.operit.api.chat.keypool.ApiKeyProvider
import com.ai.assistance.operit.api.chat.keypool.ApiKeyRequestElement
import com.ai.assistance.operit.api.chat.keypool.FirstTokenWatchdog
import com.ai.assistance.operit.api.chat.keypool.currentApiKeySession
import com.ai.assistance.operit.api.chat.keypool.parseRetryAfterMs
import com.ai.assistance.operit.api.chat.protocol.anthropic.ClaudeRequestBuilder
import com.ai.assistance.operit.api.chat.protocol.anthropic.stream.ClaudeStreamProcessor
import com.ai.assistance.operit.api.chat.protocol.anthropic.stream.shouldPropagateClaudeCancellation
import com.ai.assistance.operit.api.chat.request.ProviderCallState
import com.ai.assistance.operit.api.chat.request.reportFailedAttemptAndRetry
import com.ai.assistance.operit.api.chat.request.reportRequestAttemptStarted
import com.ai.assistance.operit.api.chat.transport.EndpointCompleter
import com.ai.assistance.operit.core.chat.context.TokenCacheManager
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelParameter
import com.ai.assistance.operit.util.exceptions.UserCancellationException
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.logging.HttpLogSanitizer
import com.ai.assistance.operit.util.stream.MutableSharedStream
import com.ai.assistance.operit.util.stream.Stream
import com.ai.assistance.operit.util.stream.TextStreamEvent
import com.ai.assistance.operit.util.stream.TextStreamEventType
import com.ai.assistance.operit.util.stream.stream
import com.ai.assistance.operit.util.stream.withEventChannel
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody

internal class ClaudeRequestExecutor(
    private val calls: ProviderCallState,
    private val apiEndpoint: String,
    private val apiKeyProvider: ApiKeyProvider,
    private val modelName: String,
    private val client: OkHttpClient,
    private val customHeaders: Map<String, String>,
    private val providerType: ApiProviderType,
    private val useBearerAuthentication: Boolean,
    private val tokenCacheManager: TokenCacheManager,
    private val logFinalOutputHook: (CharSequence, String) -> Unit,
    private val requestBuilder: ClaudeRequestBuilder,
    private val streamProcessor: ClaudeStreamProcessor,
) {
    fun logFinalOutput(content: CharSequence, prefix: String = "Claude final output: ") =
        logFinalOutputHook(content, prefix)

    private val ANTHROPIC_VERSION = "2023-06-01" // Claude API版本

    // 创建请求
    private suspend fun createRequest(requestBody: RequestBody): Request {
        val currentApiKey = apiKeyProvider.getApiKey()
        val completedEndpoint = EndpointCompleter.completeEndpoint(apiEndpoint, providerType)
        val builder =
                Request.Builder()
                        .url(completedEndpoint)
                        .post(requestBody)
                        .apply {
                if (useBearerAuthentication) addHeader("Authorization", "Bearer $currentApiKey")
                else addHeader("x-api-key", currentApiKey)
            }
                        .addHeader("anthropic-version", ANTHROPIC_VERSION)
                        .addHeader("Content-Type", "application/json")

        // 添加自定义请求头
        customHeaders.forEach { (key, value) ->
            builder.addHeader(key, value)
        }

        val request = builder.build()
        AppLogger.d("AIService", "Claude请求URL: ${HttpLogSanitizer.urlForLog(request.url)}")
        AppLogger.d("AIService", "Claude请求头: \n${HttpLogSanitizer.headersForLog(request.headers)}")
        return request
    }

    private fun resolveRetryErrorText(context: Context, exception: Exception): String {
        return when (exception) {
            is SocketTimeoutException -> context.getString(R.string.provider_error_timeout)
            is UnknownHostException -> context.getString(R.string.provider_error_unknown_host)
            else -> exception.message?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.provider_error_network_interrupted)
        }
    }

    private suspend fun handleRetryableError(
        context: Context,
        exception: Exception,
        retryCount: Int,
        enableRetry: Boolean,
        onNonFatalError: suspend (String) -> Unit,
        onRetryAccepted: suspend () -> Unit,
        buildRetryMessage: (String, Int, Long) -> String,
        attemptNumber: Int,
        watchdog: FirstTokenWatchdog? = null,
        stream: Boolean = true,
    ): Int {
        if (exception is UserCancellationException || exception is CancellationException) {
            throw exception
        }
        if (calls.isManuallyCancelled) {
            AppLogger.d("AIService", "【Claude】请求被用户取消，停止重试。")
            throw UserCancellationException(context.getString(R.string.openai_error_request_cancelled), exception)
        }
        reportFailedAttemptAndRetry(
            context, exception, modelName, stream, attemptNumber, watchdog,
            enableRetry, onNonFatalError, onRetryAccepted, buildRetryMessage, "AIService",
        )
        return retryCount + 1
    }

    suspend fun sendMessage(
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
    ): Stream<String> {
        val eventChannel = MutableSharedStream<TextStreamEvent>(replay = Int.MAX_VALUE)
        val responseStream = stream {
        calls.isManuallyCancelled = false
        calls.outputStoppedByLimit = false
        tokenCacheManager.setOutputTokens(0)

        val session = apiKeyProvider.createRequestSession(modelName, stream)
        val maxRetries = (session.maxAttempts() - 1).coerceAtLeast(0)
        var retryCount = 0
        var lastException: Exception? = null
        val watchdog = FirstTokenWatchdog(CoroutineScope(currentCoroutineContext() + SupervisorJob()))
        withContext(ApiKeyRequestElement(session)) {
        val receivedContent = StringBuilder()
        val savepointLengths = mutableMapOf<String, Int>()
        val savepointRawOffsets = mutableMapOf<String, Int>()
        var discardedTotal = 0
        val requestSavepointId = "attempt_${UUID.randomUUID().toString().replace("-", "")}"
        var outboundAttempt = 0

        suspend fun emitSavepoint(id: String) {
            val rawOffset = receivedContent.length + discardedTotal
            savepointLengths[id] = receivedContent.length
            savepointRawOffsets[id] = rawOffset
            eventChannel.emit(
                TextStreamEvent(
                    eventType = TextStreamEventType.SAVEPOINT,
                    id = id,
                    contentLength = rawOffset
                )
            )
        }

        suspend fun emitRollback(id: String) {
            val retainedLength = savepointLengths[id] ?: return
            val rawOffset = savepointRawOffsets[id] ?: return
            val discardedLength = (receivedContent.length - retainedLength).coerceAtLeast(0)
            if (discardedLength > 0) {
                receivedContent.setLength(retainedLength)
                discardedTotal += discardedLength
            }
            savepointRawOffsets[id] = rawOffset + discardedLength
            eventChannel.emit(
                TextStreamEvent(
                    eventType = TextStreamEventType.ROLLBACK,
                    id = id,
                    contentLength = rawOffset,
                    discardedLength = discardedLength
                )
            )
        }

        emitSavepoint(requestSavepointId)

        AppLogger.d("AIService", "准备连接到Claude AI服务...")
        while (retryCount <= maxRetries) {
            if (calls.isManuallyCancelled) {
                AppLogger.d("AIService", "【Claude】请求被用户取消，停止重试。")
                throw UserCancellationException(context.getString(R.string.openai_error_request_cancelled))
            }

            val currentAttempt = ++outboundAttempt
            reportRequestAttemptStarted(currentAttempt)
            var streamCompletionConfirmed = !stream
            val call = try {
                calls.outputStoppedByLimit = false
                if (retryCount > 0) {
                    AppLogger.d(
                        "AIService",
                        "【Claude 重试】原子回滚后重新请求，本轮已撤回内容长度: ${receivedContent.length}"
                    )
                }

                val requestBody = requestBuilder.createRequestBody(
                    context,
                    chatHistory,
                    modelParameters,
                    enableThinking,
                    thinkingOptionId,
                    stream,
                    availableTools,
                    preserveThinkInHistory
                )
                onTokensUpdated(
                    tokenCacheManager.totalInputTokenCount,
                    tokenCacheManager.cachedInputTokenCount,
                    tokenCacheManager.outputTokenCount
                )
                val request = createRequest(requestBody)
                client.newCall(RequestFailureTrace.attach(request)).also { watchdog.start(it) }
            } catch (e: Exception) {
                throw e
            }

            calls.activeCall = call
                kotlin.coroutines.coroutineContext[com.ai.assistance.operit.core.chat.SamplingInterrupt]
                    ?.bindAbort { call.cancel() }
            try {
                AppLogger.d("AIService", "正在建立连接...")
                withContext(Dispatchers.IO) {
                    val response = call.execute()
                    calls.activeResponse = response
                    try {
                        if (!response.isSuccessful) {
                            val errorBody = response.body?.string() ?: context.getString(R.string.openai_error_no_error_details)
                            // 状态码错误保留状态码信息，随后进入统一重试循环。
                            throw ClaudeProvider.HttpStatusException(
                                context.getString(R.string.openai_error_api_request_failed_with_status, response.code, errorBody),
                                statusCode = response.code,
                                retryAfterMs = parseRetryAfterMs(response),
                            )
                        }

                        streamCompletionConfirmed = streamProcessor.processResponse(
                            context, response, stream, enableThinking, currentAttempt, watchdog, receivedContent,
                            onTokensUpdated, onUsageReported, { emit(it) },
                        )
                    } finally {
                        response.close()
                        AppLogger.d("AIService", "【Claude】关闭响应连接")
                    }
                }

                // Cancellation can race with fallback parsing after the stream loop. Recheck at
                // the final success boundary so a manually cancelled request is never completed.
                if (shouldPropagateClaudeCancellation(calls.isManuallyCancelled)) {
                    throw UserCancellationException(
                        context.getString(R.string.openai_error_request_cancelled)
                    )
                }
                if (stream && !streamCompletionConfirmed) {
                    throw RequestFailureException(RequestFailureCode.STREAM_COMPLETION_MISSING, context.getString(R.string.provider_error_network_interrupted))
                }
                watchdog.cancel()
                currentApiKeySession()?.reportOutcome(
                    ApiKeyAttemptReport(
                        success = true,
                        errorClass = ApiKeyErrorClass.NONE,
                        ttftMs = watchdog.ttftMs(),
                        tokensPerSec = watchdog.tokensPerSec(tokenCacheManager.outputTokenCount),
                        inputTokens = tokenCacheManager.totalInputTokenCount,
                        outputTokens = tokenCacheManager.outputTokenCount,
                        cachedInputTokens = tokenCacheManager.cachedInputTokenCount,
                        model = modelName,
                        stream = stream,
                        attemptIndex = currentAttempt,
                    )
                )
                onUsageFinalized?.invoke(currentAttempt)
                AppLogger.d("AIService", "【Claude】请求成功完成")
                logFinalOutput(receivedContent, "Claude final output summary: ")
                return@withContext
            } catch (e: Exception) {
                lastException = e
                kotlin.coroutines.coroutineContext[com.ai.assistance.operit.core.chat.SamplingInterrupt]?.throwIfInterrupted()

                retryCount = handleRetryableError(
                        context = context,
                        exception = RequestFailure.capture(
                            if (watchdog.timedOut) FirstTokenTimeoutException(e.message ?: "", e) else ResponseJson.schemaFailure(e),
                            call,
                        ),
                        retryCount = retryCount,
                        enableRetry = enableRetry,
                        onNonFatalError = onNonFatalError,
                        onRetryAccepted = { emitRollback(requestSavepointId) },
                        buildRetryMessage = { errorText, retryNumber, delayMs ->
                            context.getString(
                                R.string.provider_error_retry_message,
                                errorText,
                                retryNumber,
                                (delayMs + 999L) / 1000L,
                            )
                        },
                        attemptNumber = currentAttempt,
                        watchdog = watchdog,
                        stream = stream,
                    )
            } finally {
                calls.activeCall = null
                calls.activeResponse = null
            }
        }

        lastException?.let { ex ->
            AppLogger.e("AIService", "【Claude】重试失败，请检查网络连接", ex)
        } ?: AppLogger.e("AIService", "【Claude】重试失败，请检查网络连接")
        throw IOException(
            context.getString(
                R.string.openai_error_connection_timeout,
                maxRetries,
                lastException?.message ?: context.getString(R.string.provider_error_network_interrupted)
            ),
            lastException
        )
        }
        }
        return responseStream.withEventChannel(eventChannel)
    }
}
