package com.ai.assistance.operit.api.chat.provider.google

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.error.FirstTokenTimeoutException
import com.ai.assistance.operit.api.chat.error.RequestFailure
import com.ai.assistance.operit.api.chat.error.RequestFailureTrace
import com.ai.assistance.operit.api.chat.keypool.*
import com.ai.assistance.operit.api.chat.keypool.ApiKeyAttemptReport
import com.ai.assistance.operit.api.chat.keypool.ApiKeyErrorClass
import com.ai.assistance.operit.api.chat.keypool.ApiKeyProvider
import com.ai.assistance.operit.api.chat.keypool.ApiKeyRequestElement
import com.ai.assistance.operit.api.chat.keypool.FirstTokenWatchdog
import com.ai.assistance.operit.api.chat.keypool.currentApiKeySession
import com.ai.assistance.operit.api.chat.keypool.parseRetryAfterMs
import com.ai.assistance.operit.api.chat.protocol.gemini.GEMINI_TAG
import com.ai.assistance.operit.api.chat.protocol.gemini.GeminiEmptyContentsException
import com.ai.assistance.operit.api.chat.protocol.gemini.GeminiPromptBlockedException
import com.ai.assistance.operit.api.chat.protocol.gemini.GeminiRequestBuilder
import com.ai.assistance.operit.api.chat.protocol.gemini.logDebug
import com.ai.assistance.operit.api.chat.protocol.gemini.logError
import com.ai.assistance.operit.api.chat.protocol.gemini.logFinalOutput
import com.ai.assistance.operit.api.chat.protocol.gemini.stream.GeminiStreamProcessor
import com.ai.assistance.operit.api.chat.request.ProviderCallState
import com.ai.assistance.operit.api.chat.request.reportFailedAttemptAndRetry
import com.ai.assistance.operit.api.chat.request.reportRequestAttemptStarted
import com.ai.assistance.operit.core.chat.context.TokenCacheManager
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import com.ai.assistance.operit.data.config.model.ModelParameter
import com.ai.assistance.operit.util.exceptions.UserCancellationException
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.stream.MutableSharedStream
import com.ai.assistance.operit.util.stream.Stream
import com.ai.assistance.operit.util.stream.StreamCollector
import com.ai.assistance.operit.util.stream.TextStreamEvent
import com.ai.assistance.operit.util.stream.TextStreamEventType
import com.ai.assistance.operit.util.stream.stream
import com.ai.assistance.operit.util.stream.withEventChannel
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody

internal class GeminiRequestExecutor(
    private val calls: ProviderCallState,
    private val apiKeyProvider: ApiKeyProvider,
    private val modelName: String,
    private val client: OkHttpClient,
    private val tokenCacheManager: TokenCacheManager,
    private val createRequestHook: suspend (Context, RequestBody, Boolean, String) -> Request,
    private val requestBuilder: GeminiRequestBuilder,
    private val streamProcessor: GeminiStreamProcessor,
) {
    /** 创建HTTP请求 */
    suspend fun createRequest(
            context: Context,
            requestBody: RequestBody,
            isStreaming: Boolean,
            requestId: String
    ): Request =
        createRequestHook(context, requestBody, isStreaming, requestId)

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
        if (exception is UserCancellationException || exception is kotlinx.coroutines.CancellationException) {
            throw exception
        }
        if (exception is GeminiPromptBlockedException || exception is GeminiEmptyContentsException) {
            throw exception
        }
        if (calls.isManuallyCancelled) {
            logError("请求被用户取消，停止重试。", exception)
            throw UserCancellationException(context.getString(R.string.gemini_error_request_cancelled), exception)
        }
        reportFailedAttemptAndRetry(
            context, exception, modelName, stream, attemptNumber, watchdog,
            enableRetry, onNonFatalError, onRetryAccepted, buildRetryMessage, GEMINI_TAG,
        )
        return retryCount + 1
    }

    /** 发送消息到Gemini API */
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
        val streamScope = this
        calls.isManuallyCancelled = false
        calls.outputStoppedByLimit = false
        val requestId = System.currentTimeMillis().toString()
        // 重置输出token计数（保留输入历史缓存）
        tokenCacheManager.addOutputTokens(-tokenCacheManager.outputTokenCount)
        onTokensUpdated(
                tokenCacheManager.totalInputTokenCount,
                tokenCacheManager.cachedInputTokenCount,
                tokenCacheManager.outputTokenCount
        )

        AppLogger.d(GEMINI_TAG, "发送消息到Gemini API, 模型: $modelName")

        val session = apiKeyProvider.createRequestSession(modelName, stream)
        val maxRetries = (session.maxAttempts() - 1).coerceAtLeast(0)
        var retryCount = 0
        var lastException: Exception? = null
        val watchdog = FirstTokenWatchdog(CoroutineScope(currentCoroutineContext() + SupervisorJob()))
        withContext(ApiKeyRequestElement(session)) {

        // 用于保存已接收到的内容，以便在重试时使用
        val receivedContent = StringBuilder()
        val savepointLengths = mutableMapOf<String, Int>()
        val savepointRawOffsets = mutableMapOf<String, Int>()
        var discardedTotal = 0
        val requestSavepointId = "attempt_${UUID.randomUUID().toString().replace("-", "")}"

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

        val streamCollector = object : StreamCollector<String> {
            override suspend fun emit(value: String) {
                if (value.isNotEmpty()) {
                    watchdog.markFirstToken()
                }
                streamScope.emit(value)
            }
        }

        // 状态更新函数 - 在Stream中我们使用emit来传递连接状态
        val emitConnectionStatus: (String) -> Unit = { status ->
            // 这里可以根据需要处理连接状态，例如记录日志
            logDebug("连接状态: $status")
        }

        emitConnectionStatus(context.getString(R.string.gemini_connecting))
        emitSavepoint(requestSavepointId)

        while (retryCount <= maxRetries) {
            // 在循环开始时检查是否已被取消
            if (calls.isManuallyCancelled) {
                logError("请求被用户取消，停止重试。")
                throw UserCancellationException(context.getString(R.string.gemini_error_request_cancelled))
            }

            var attemptCall: okhttp3.Call? = null
            reportRequestAttemptStarted(retryCount + 1)
            try {
                calls.outputStoppedByLimit = false
                if (retryCount > 0) {
                    AppLogger.d(
                        GEMINI_TAG,
                        "【Gemini 重试】原子回滚后重新请求，本轮已撤回内容长度: ${receivedContent.length}"
                    )
                }

                val requestBody = requestBuilder.createRequestBody(context, chatHistory, modelParameters, enableThinking, thinkingOptionId, availableTools, preserveThinkInHistory)
                onTokensUpdated(
                        tokenCacheManager.totalInputTokenCount,
                        tokenCacheManager.cachedInputTokenCount,
                        tokenCacheManager.outputTokenCount
                )
                val request = createRequest(context, requestBody, stream, requestId) // 根据stream参数决定使用流式还是非流式

                val call = client.newCall(RequestFailureTrace.attach(request))
                attemptCall = call
                calls.activeCall = call
                kotlin.coroutines.coroutineContext[com.ai.assistance.operit.core.chat.SamplingInterrupt]
                    ?.bindAbort { call.cancel() }
                watchdog.start(call)

                emitConnectionStatus(context.getString(R.string.gemini_connecting))

                val startTime = System.currentTimeMillis()
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val response = call.execute()
                    calls.activeResponse = response
                    try {
                        val duration = System.currentTimeMillis() - startTime
                        AppLogger.d(GEMINI_TAG, "收到初始响应, 耗时: ${duration}ms, 状态码: ${response.code}")

                        emitConnectionStatus(context.getString(R.string.gemini_connected_success))

                        if (!response.isSuccessful) {
                            val errorBody = response.body?.string() ?: context.getString(R.string.gemini_error_no_error_details)
                            logError("API请求失败: ${response.code}, $errorBody")
                            // 状态码错误保留状态码信息，随后进入统一重试循环。
                            throw GeminiProvider.HttpStatusException(
                                context.getString(R.string.gemini_error_api_request_failed, response.code, errorBody),
                                statusCode = response.code,
                                retryAfterMs = parseRetryAfterMs(response),
                            )
                        }

                        // 根据stream参数处理响应
                        if (stream) {
                            // 处理流式响应
                            streamProcessor.processStreamingResponse(
                                context,
                                response,
                                streamCollector,
                                requestId,
                                onTokensUpdated,
                                receivedContent,
                                enableThinking,
                                onUsageReported,
                                retryCount + 1,
                            )
                        } else {
                            // 处理非流式响应并转换为Stream
                            streamProcessor.processNonStreamingResponse(
                                context,
                                response,
                                streamCollector,
                                requestId,
                                onTokensUpdated,
                                receivedContent,
                                enableThinking,
                                onUsageReported,
                                retryCount + 1,
                            )
                        }
                    } finally {
                        response.close()
                        AppLogger.d(GEMINI_TAG, "关闭响应连接")
                    }
                }

                // 清理活跃引用
                calls.activeCall = null
                calls.activeResponse = null
                logFinalOutput(receivedContent, "Gemini final output summary: ")
                if (calls.isManuallyCancelled) {
                    throw UserCancellationException(context.getString(R.string.gemini_error_request_cancelled))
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
                        attemptIndex = retryCount + 1,
                    )
                )
                onUsageFinalized?.invoke(retryCount + 1)
                return@withContext
            } catch (e: Exception) {
                lastException = e
                kotlin.coroutines.coroutineContext[com.ai.assistance.operit.core.chat.SamplingInterrupt]?.throwIfInterrupted()
                retryCount = handleRetryableError(
                    context = context,
                    exception = RequestFailure.capture(
                        if (watchdog.timedOut) FirstTokenTimeoutException(e.message ?: "", e) else e,
                        attemptCall,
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
                    attemptNumber = retryCount + 1,
                    watchdog = watchdog,
                    stream = stream,
                )
            }
        }

        logError("重试${maxRetries}次后仍然失败", lastException)
        throw IOException(
            context.getString(
                R.string.gemini_error_connection_timeout,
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
