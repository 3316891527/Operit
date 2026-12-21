package com.ai.assistance.operit.api.chat.provider.openai
import com.ai.assistance.operit.api.chat.protocol.openai.responses.astra.PersistentReasoning

import com.ai.assistance.operit.api.chat.protocol.openai.responses.astra.ClockCompatibility
import com.ai.assistance.operit.api.chat.protocol.openai.responses.astra.ClockProtocolStore
import com.ai.assistance.operit.api.chat.provider.openai.astra.AstraClientVideo
import com.ai.assistance.operit.api.chat.provider.openai.astra.AstraMedia
import com.ai.assistance.operit.api.chat.provider.openai.astra.AstraVideoReader
import android.content.Context
import com.ai.assistance.operit.api.chat.transport.StreamingJsonRequestBody
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.LlmRequestTraceContext
import com.ai.assistance.operit.api.chat.error.FirstTokenTimeoutException
import com.ai.assistance.operit.api.chat.error.RequestFailure
import com.ai.assistance.operit.api.chat.error.RequestFailureCode
import com.ai.assistance.operit.api.chat.error.RequestFailureException
import com.ai.assistance.operit.api.chat.error.RequestFailureTrace
import com.ai.assistance.operit.api.chat.keypool.*
import com.ai.assistance.operit.api.chat.keypool.ApiKeyAttemptReport
import com.ai.assistance.operit.api.chat.keypool.ApiKeyErrorClass
import com.ai.assistance.operit.api.chat.keypool.ApiKeyProvider
import com.ai.assistance.operit.api.chat.keypool.ApiKeyRequestElement
import com.ai.assistance.operit.api.chat.keypool.FirstTokenWatchdog
import com.ai.assistance.operit.api.chat.keypool.currentApiKeySession
import com.ai.assistance.operit.api.chat.keypool.parseRetryAfterMs
import com.ai.assistance.operit.api.chat.protocol.openai.responses.OpenAIResponsesPayloadAdapter
import com.ai.assistance.operit.api.chat.protocol.openai.stream.OpenAIStreamProcessor
import com.ai.assistance.operit.api.chat.protocol.openai.stream.StreamEmitter
import com.ai.assistance.operit.api.chat.protocol.openai.stream.processNonStreamingResponse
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
import com.ai.assistance.operit.util.stream.stream
import com.ai.assistance.operit.util.stream.withEventChannel
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject

internal class OpenAIRequestExecutor(
    private val calls: ProviderCallState,
    private val clockProfileId: String?,
    private val thinkingConfigurations: String,
    private val useResponsesApi: Boolean,
    private val apiEndpoint: String,
    private val apiKeyProvider: ApiKeyProvider,
    private val modelName: String,
    private val client: OkHttpClient,
    private val customHeaders: Map<String, String>,
    private val providerType: ApiProviderType,
    private val tokenCacheManager: TokenCacheManager,
    private val parseResponsesNonStreamingResponseHook: (JSONObject) -> OpenAIResponsesPayloadAdapter.ParsedResponseOutput,
    private val applyAuthenticationHeadersHook: (Request.Builder, String) -> Unit,
    private val logLargeStringHook: (String, String, String) -> Unit,
    private val logFinalOutputHook: (String, CharSequence, String) -> Unit,
    private val createRequestBodyHook: (Context, List<PromptTurn>, List<ModelParameter<*>>, Boolean, String?, Boolean, List<ToolPrompt>?, Boolean) -> RequestBody,
    private val prepareMediaForRequestHook: suspend (Context, List<PromptTurn>) -> Unit,
    private val streamProcessor: OpenAIStreamProcessor,
) {

    private val supportsClock by lazy {
        useResponsesApi && PersistentReasoning.supportsClock(providerType.name, modelName, apiEndpoint, thinkingConfigurations)
    }

    fun applyAuthenticationHeaders(
        builder: Request.Builder,
        currentApiKey: String
    ) =
        applyAuthenticationHeadersHook(builder, currentApiKey)

    // 工具函数：分块打印大型文本日志
    fun logLargeString(tag: String, message: String, prefix: String = "") =
        logLargeStringHook(tag, message, prefix)

    fun logFinalOutput(tag: String, content: CharSequence, prefix: String = "Final output: ") =
        logFinalOutputHook(tag, content, prefix)

    // 创建请求体
    fun createRequestBody(
        context: Context,
        chatHistory: List<PromptTurn>,
        modelParameters: List<ModelParameter<*>> = emptyList(),
        enableThinking: Boolean = false,
        thinkingOptionId: String? = null,
        stream: Boolean = true,
        availableTools: List<ToolPrompt>? = null,
        preserveThinkInHistory: Boolean = false
    ): RequestBody =
        createRequestBodyHook(
            context,
            chatHistory,
            modelParameters,
            enableThinking,
            thinkingOptionId,
            stream,
            availableTools,
            preserveThinkInHistory,
        )

    /**
     * 在构建请求体之前预处理消息中的媒体内容（基类为空实现）。
     * 子类可覆写以执行媒体上传等前置操作（例如 DeepSeek 将图片上传至 Files API）。
     * 此方法在 sendMessage 的重试循环之前调用一次，位于挂起上下文中。
     * @param context Android上下文
     * @param chatHistory 聊天历史
     */
    suspend fun prepareMediaForRequest(
        context: Context,
        chatHistory: List<PromptTurn>
    ) =
        prepareMediaForRequestHook(context, chatHistory)

    /**
     * 检查是否已被取消，如果是则抛出异常
     */
    private fun checkCancellation(context: Context, exception: Exception? = null) {
        if (calls.isManuallyCancelled) {
            AppLogger.d("AIService", "请求被用户取消，停止重试。")
            throw UserCancellationException(context.getString(R.string.openai_error_request_cancelled), exception)
        }
    }

    private fun resolveRetryErrorText(context: Context, exception: Exception): String {
        return when (exception) {
            is SocketTimeoutException -> context.getString(R.string.openai_error_timeout)
            is UnknownHostException -> context.getString(R.string.openai_error_cannot_resolve_host)
            else -> exception.message?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.openai_error_network_interrupted)
        }
    }

    /**
     * 处理可重试错误的统一逻辑
     */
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
        checkCancellation(context, exception)
        reportFailedAttemptAndRetry(
            context, exception, modelName, stream, attemptNumber, watchdog,
            enableRetry, onNonFatalError, onRetryAccepted, buildRetryMessage, "AIService",
        )
        return retryCount + 1
    }

    // 创建请求
    private suspend fun createRequest(
        currentApiKey: String,
        requestBody: RequestBody,
        requestTraceId: String,
        stream: Boolean,
        attemptNumber: Int
    ): Pair<Request, AstraClientVideo?> {
        val endpointUrl = EndpointCompleter.completeEndpoint(apiEndpoint, providerType)
        val traceContext =
            LlmRequestTraceContext(
                requestId = requestTraceId,
                provider = providerType.name,
                model = modelName,
                stream = stream,
                attempt = attemptNumber,
                endpointLabel = endpointUrl.substringBefore('?')
            )
        val builder = Request.Builder()
            .url(endpointUrl)
            .tag(LlmRequestTraceContext::class.java, traceContext)
            .addHeader("Content-Type", "application/json")

        applyAuthenticationHeaders(builder, currentApiKey)

        // 添加自定义请求头
        customHeaders.forEach { (key, value) ->
            builder.addHeader(key, value)
        }

        val request = builder.post(requestBody).build()
        var video: AstraClientVideo? = null
        if (useResponsesApi && requestBody is StreamingJsonRequestBody && AstraMedia.matches(modelName)) {
            val interrupt = currentCoroutineContext()[com.ai.assistance.operit.core.chat.SamplingInterrupt]
            video = AstraMedia.prepare(requestBody.root, request) { upload ->
                val call = client.newCall(upload)
                calls.activeCall = call
                try {
                    interrupt?.bindAbort { call.cancel() }
                    if (calls.isManuallyCancelled) call.cancel()
                    AstraMedia.upload(call)
                } finally {
                    interrupt?.clear()
                    calls.activeCall = null
                }
            }
        }
        if (video != null) AppLogger.d("AIService", "Astra Files 返回 404，改用本轮客户端视频读取")
        val bodyBytes = runCatching { requestBody.contentLength() }.getOrDefault(-1L)
        AppLogger.d(
            "AIService",
            "[req=$requestTraceId] Request trace summary: provider=${traceContext.provider}, model=${traceContext.model}, stream=$stream, attempt=$attemptNumber, bodyBytes=$bodyBytes, endpoint=${traceContext.endpointLabel}"
        )
        logLargeString("AIService", "Request headers: \n${HttpLogSanitizer.headersForLog(request.headers)}", "")
        return request to video
    }

    private suspend fun completeClientVideo(
        context: Context,
        video: AstraClientVideo,
        request: Request,
        first: String,
        watchdog: FirstTokenWatchdog,
        track: (Call) -> Unit,
    ): String {
        val execution = currentCoroutineContext()
        val interrupt = execution[com.ai.assistance.operit.core.chat.SamplingInterrupt]
        fun checkpoint() {
            execution.ensureActive()
            interrupt?.throwIfInterrupted()
            checkCancellation(context)
        }
        watchdog.cancel()
        return AstraVideoReader(context).use { reader ->
            video.complete(first, read = { url, command ->
                reader.read(url, command, ::checkpoint)
            }, post = { root ->
                checkpoint()
                // 每次重放都重新计长，沿用本次已选定的端点、密钥及追踪信息。
                val body = StreamingJsonRequestBody(root, checkNotNull(request.body?.contentType()))
                val next = request.newBuilder().removeHeader("Content-Length").post(body).build()
                val call = client.newCall(next)
                track(call)
                calls.activeCall = call
                try {
                    interrupt?.bindAbort { call.cancel() }
                    checkpoint()
                    watchdog.start(call)
                    call.execute().use { response ->
                        calls.activeResponse = response
                        if (!response.isSuccessful) throw OpenAIProvider.HttpStatusException(
                            "Astra 视频读取续传失败：HTTP ${response.code}", response.code, parseRetryAfterMs(response))
                        response.body?.string() ?: throw IOException("Astra 视频读取未返回内容")
                    }
                } finally {
                    watchdog.cancel()
                    interrupt?.clear()
                    calls.activeResponse = null
                    calls.activeCall = null
                }
            }).also { checkpoint() }
        }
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
            // 重置输出token计数（输入token由TokenCacheManager管理）
            tokenCacheManager.addOutputTokens(-tokenCacheManager.outputTokenCount)
            onTokensUpdated(
                tokenCacheManager.totalInputTokenCount,
                tokenCacheManager.cachedInputTokenCount,
                tokenCacheManager.outputTokenCount
            )

            AppLogger.d(
                "AIService",
                "【发送消息】开始处理sendMessage请求，历史记录数量: ${chatHistory.size}，最后一条长度: ${chatHistory.lastOrNull()?.content?.length ?: 0}"
            )
            // 先准备媒体，再为本次请求建立密钥池会话，保留图片上传与重试调度。
            prepareMediaForRequest(context, chatHistory)

            val session = apiKeyProvider.createRequestSession(modelName, stream)
            val maxRetries = (session.maxAttempts() - 1).coerceAtLeast(0)
            var switchedRoute: String? = null
            var retryCount = 0
            var lastException: Exception? = null
            val watchdog = FirstTokenWatchdog(CoroutineScope(currentCoroutineContext() + SupervisorJob()))
            withContext(ApiKeyRequestElement(session)) {

            // 用于保存当前 attempt 已接收到的内容；一旦需要重试，会整体回滚到请求起点
            val receivedContent = StringBuilder()
            val emitter = StreamEmitter(tokenCacheManager, receivedContent, ::emit, eventChannel, onTokensUpdated) { watchdog.markFirstToken() }
            val requestSavepointId = "attempt_${UUID.randomUUID().toString().replace("-", "")}"
            emitter.emitSavepoint(requestSavepointId)

            while (retryCount <= maxRetries) {
                // 在循环开始时检查是否已被取消
                checkCancellation(context)

                reportRequestAttemptStarted(retryCount + 1)
                var attemptCall: okhttp3.Call? = null
                try {
                    calls.outputStoppedByLimit = false
                    if (retryCount > 0) {
                        AppLogger.d(
                            "AIService",
                            "【重试】原子回滚后重新请求，本轮已撤回内容长度: ${receivedContent.length}"
                        )
                    }

                    val currentHistory = chatHistory

                AppLogger.d(
                    "AIService",
                    "【发送消息】准备构建请求体，模型参数数量: ${modelParameters.size}，已启用参数: ${modelParameters.count { it.isEnabled }}"
                )
                // 直接传递原始历史记录给createRequestBody，让具体的Provider决定如何处理（例如 DeepSeek 需要独立的 reasoning_content）
                val requestBody = createRequestBody(
                    context,
                    currentHistory,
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
                val attemptNumber = retryCount + 1
                val requestTraceId = "llm_${attemptNumber}_${UUID.randomUUID().toString().substring(0, 8)}"
                // 每个常规尝试只选钥一次，协议记录必须对应此刻实际使用的凭据。
                val currentApiKey = apiKeyProvider.getApiKey().trim()
                val persistentBody = (requestBody as? StreamingJsonRequestBody)?.takeIf {
                    useResponsesApi && ClockCompatibility.isPersistent(it.root) && supportsClock
                }
                val route = persistentBody?.let {
                    ClockProtocolStore.key(clockProfileId.orEmpty(), providerType.name, apiEndpoint, modelName,
                        currentApiKey, ClockCompatibility.hasClock(it.root), customHeaders)
                }
                val records = if (route != null && clockProfileId != null) ClockProtocolStore.local(context) else null
                val revision = if (route != null) records?.revision(route) else null
                val cached = route != null && records?.lookup(route) == true
                if (persistentBody != null && (cached || route == switchedRoute)) {
                    ClockCompatibility.useCodex(persistentBody.root)
                }
                val (request, clientVideo) = createRequest(currentApiKey, requestBody, requestTraceId, stream, attemptNumber)
                checkCancellation(context)
                AppLogger.d(
                    "AIService",
                    "[req=$requestTraceId] 【发送消息】请求体构建完成，目标模型: $modelName，API端点: $apiEndpoint"
                )

                AppLogger.d("AIService", "[req=$requestTraceId] 【发送消息】准备连接到AI服务...")

                var tracedRequest = RequestFailureTrace.attach(request, requestTraceId)
                emitter.failureTrace = tracedRequest.tag(RequestFailureTrace::class.java)
                suspend fun execute(): okhttp3.Response {
                    currentCoroutineContext().ensureActive()
                    val interrupt = currentCoroutineContext()[com.ai.assistance.operit.core.chat.SamplingInterrupt]
                    interrupt?.throwIfInterrupted()
                    val call = client.newCall(tracedRequest)
                    attemptCall = call
                    calls.activeCall = call
                    interrupt?.bindAbort { call.cancel() }
                    checkCancellation(context)
                    watchdog.start(call)
                    return call.execute().also { calls.activeResponse = it }
                }

                withContext(Dispatchers.IO) {
                    val executeStartNs = System.nanoTime()
                    var response = execute()
                    try {
                        // 只处理首个请求的参数拒绝。复用已上传的媒体和本次密钥，不消耗普通重试次数。
                        if (switchedRoute == null && !cached && persistentBody != null && response.code == 400 &&
                            ClockCompatibility.switchIfRejected(persistentBody.root, response.code, response.peekBody(8192L).string())
                        ) {
                            response.close()
                            calls.activeResponse = null
                            calls.activeCall = null
                            watchdog.cancel()
                            checkCancellation(context)
                            switchedRoute = checkNotNull(route)
                            onNonFatalError(context.getString(R.string.astra_switch_request_protocol))
                            // 旧请求体缓存了字节长度，切换协议后重新计长。
                            val nextBody = StreamingJsonRequestBody(persistentBody.root, persistentBody.contentType())
                            val next = request.newBuilder().removeHeader("Content-Length").post(nextBody).build()
                            tracedRequest = RequestFailureTrace.attach(next, requestTraceId)
                            emitter.failureTrace = tracedRequest.tag(RequestFailureTrace::class.java)
                            response = execute()
                        }
                        val executeElapsedMs = (System.nanoTime() - executeStartNs) / 1_000_000
                        AppLogger.d("AIService", "[req=$requestTraceId] 请求返回，耗时=${executeElapsedMs}ms")
                        if (!response.isSuccessful) {
                            val errorBody =
                                response.body?.string()
                                    ?: context.getString(R.string.openai_error_no_error_details)
                            if (cached && route != null && ClockCompatibility.rejectsDisabled(response.code, errorBody)) {
                                records?.forget(route)
                            }
                            AppLogger.e(
                                "AIService",
                                "【发送消息】API请求失败，状态码: ${response.code}，错误信息: $errorBody"
                            )
                            // 状态码错误保留状态码信息，随后进入统一重试循环。
                            throw OpenAIProvider.HttpStatusException(
                                if (clientVideo != null) "Astra Files 返回 404，客户端视频请求失败：HTTP ${response.code}"
                                else context.getString(R.string.openai_error_api_request_failed_with_status, response.code, errorBody),
                                statusCode = response.code,
                                retryAfterMs = parseRetryAfterMs(response),
                            )
                        }

                        AppLogger.d(
                            "AIService",
                            "[req=$requestTraceId] 【发送消息】连接成功(状态码: ${response.code})，准备处理响应..."
                        )
                        val responseBody = response.body ?: throw RequestFailureException(RequestFailureCode.RESPONSE_BODY_MISSING, context.getString(R.string.openai_error_response_empty))

                        // 根据stream参数处理响应
                        if (stream && clientVideo == null) {
                            AppLogger.d("AIService", "[req=$requestTraceId] 【发送消息】开始读取流式响应")
                            val reader = responseBody.charStream().buffered()
                            streamProcessor.processStreamingResponse(
                                reader,
                                emitter,
                                onTokensUpdated,
                                context,
                                onUsageReported,
                                attemptNumber
                            )
                        } else {
                            AppLogger.d("AIService", "[req=$requestTraceId] 【发送消息】开始读取非流式响应")
                            val first = responseBody.string()
                            val responseText = if (clientVideo == null) first else {
                                completeClientVideo(context, clientVideo, tracedRequest, first, watchdog) { attemptCall = it }
                            }
                            AppLogger.d("AIService", "[req=$requestTraceId] 收到完整响应，长度: ${responseText.length}")

                            streamProcessor.processNonStreamingResponse(
                                context, responseText, requestTraceId, emitter, onTokensUpdated,
                                onUsageReported, attemptNumber, parseResponsesNonStreamingResponseHook,
                            )
                        }
                    } finally {
                        response.close()
                        AppLogger.d("AIService", "[req=$requestTraceId] 【发送消息】关闭响应连接")
                    }
                }

                // 清理活跃引用
                calls.activeCall = null
                calls.activeResponse = null
                AppLogger.d("AIService", "【发送消息】响应处理完成，已清理活跃引用")
                logFinalOutput("AIService", receivedContent, "Final output summary: ")

                // 成功处理后返回
                checkCancellation(context)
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
                        attemptIndex = attemptNumber,
                    )
                )
                onUsageFinalized?.invoke(attemptNumber)
                // 命中时不续期，避免高频使用导致永远无法重新确认官方协议。
                if (route != null && route == switchedRoute && !cached && revision != null) {
                    records?.remember(route, revision)
                }
                AppLogger.d(
                    "AIService",
                    "【发送消息】请求成功完成，输入token: ${tokenCacheManager.totalInputTokenCount}(缓存:${tokenCacheManager.cachedInputTokenCount})，输出token: ${tokenCacheManager.outputTokenCount}"
                )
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
                    onRetryAccepted = { emitter.emitRollback(requestSavepointId) },
                    buildRetryMessage = { errorText, retryNumber, _ ->
                        "【${context.getString(R.string.openai_retry_with_count, errorText, retryNumber)}】"
                    },
                    attemptNumber = retryCount + 1,
                    watchdog = watchdog,
                    stream = stream,
                )
            }
            }

            // 所有重试都失败
            lastException?.let { ex ->
                AppLogger.e(
                    "AIService",
                    "【发送消息】重试失败，请检查网络连接，最大重试次数: $maxRetries",
                    ex
                )
            } ?: AppLogger.e(
                "AIService",
                "【发送消息】重试失败，请检查网络连接，最大重试次数: $maxRetries"
            )
            throw IOException(
                context.getString(
                    R.string.openai_error_connection_timeout,
                    maxRetries,
                    lastException?.message ?: context.getString(R.string.openai_error_network_interrupted)
                ),
                lastException
            )
            }
        }
        return responseStream.withEventChannel(eventChannel)
    }
}
