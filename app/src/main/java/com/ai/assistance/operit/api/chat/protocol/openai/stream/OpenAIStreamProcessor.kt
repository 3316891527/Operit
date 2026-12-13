package com.ai.assistance.operit.api.chat.protocol.openai.stream

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.error.RequestFailureCode
import com.ai.assistance.operit.api.chat.error.RequestFailureException
import com.ai.assistance.operit.api.chat.error.ResponseJson
import com.ai.assistance.operit.api.chat.protocol.openai.chat.closeReasoningModeIfOpen
import com.ai.assistance.operit.api.chat.protocol.openai.chat.processResponseChunk
import com.ai.assistance.operit.api.chat.protocol.openai.media.flushImageBuffers
import com.ai.assistance.operit.api.chat.protocol.openai.media.tryHandleOpenAiImageResponse
import com.ai.assistance.operit.api.chat.protocol.openai.responses.processResponsesStreamingEvent
import com.ai.assistance.operit.api.chat.protocol.openai.throwIfOpenAiErrorPayload
import com.ai.assistance.operit.api.chat.protocol.openai.tool.closeAllOpenToolCalls
import com.ai.assistance.operit.api.chat.request.ProviderCallState
import com.ai.assistance.operit.api.chat.transport.readResponseLine
import com.ai.assistance.operit.core.chat.context.TokenCacheManager
import com.ai.assistance.operit.util.exceptions.UserCancellationException
import com.ai.assistance.operit.util.logging.AppLogger
import java.io.IOException
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import org.json.JSONObject

internal class OpenAIStreamProcessor(
    val calls: ProviderCallState,
    val tokenCacheManager: TokenCacheManager,
    val useResponsesApi: Boolean,
    val enableToolCall: Boolean,
    val client: OkHttpClient,
    val logLargeStringHook: (String, String, String) -> Unit,
    val formatResponsesWebSearchDisplayXmlHook: (Context, JSONObject, JSONObject?) -> String?,
    val createResponsesReasoningMetadataTagHook: (JSONObject) -> String?,
    val createResponsesMessageMetadataTagHook: (JSONObject, String) -> String?,
    val bufferResponsesOutputTextUntilItemDone: Boolean,
    val isResponsesCommentaryMessageHook: (JSONObject) -> Boolean,
) {
    // 工具函数：分块打印大型文本日志
    fun logLargeString(tag: String, message: String, prefix: String = "") =
        logLargeStringHook(tag, message, prefix)

    fun formatResponsesWebSearchDisplayXml(
        context: Context,
        item: JSONObject,
        response: JSONObject? = null
    ): String? =
        formatResponsesWebSearchDisplayXmlHook(context, item, response)

    fun createResponsesReasoningMetadataTag(item: JSONObject): String? =
        createResponsesReasoningMetadataTagHook(item)

    fun createResponsesMessageMetadataTag(
        item: JSONObject,
        bufferedText: String
    ): String? =
        createResponsesMessageMetadataTagHook(item, bufferedText)

    fun isResponsesCommentaryMessage(item: JSONObject): Boolean =
        isResponsesCommentaryMessageHook(item)

    /**
     * 处理 OpenAI 流式响应
     */
    suspend fun processStreamingResponse(
        reader: java.io.BufferedReader,
        emitter: StreamEmitter,
        onTokensUpdated: suspend (input: Long, cachedInput: Long, output: Long) -> Unit,
        context: Context,
        onUsageReported: (suspend (com.ai.assistance.operit.data.stats.ProviderUsageSnapshot, attempt: Int) -> Unit)? = null,
        attemptNumber: Int = 1
    ) {
        val state = StreamingState()
        val trace = emitter.failureTrace
        trace?.let {
            it.streamEventsParsed = 0L
            it.outputCharsParsed = 0L
            it.protocolCompleted = false
        }

        try {
            // 使用 while 循环读取流式响应
            while (true) {
                val line = reader.readResponseLine(state.streamCompletionConfirmed) {
                    calls.isManuallyCancelled || trace?.clientCancelled == true
                } ?: break

                if (!line.startsWith("data:")) {
                    continue
                }

                val data = line.substring(5).trim()
                if (data.isEmpty()) continue
                if (data == "[DONE]") {
                    flushImageBuffers(state, emitter)
                    closeAllOpenToolCalls(state, emitter)
                    closeReasoningModeIfOpen(state, emitter)
                    state.streamCompletionConfirmed = true
                    trace?.protocolCompleted = true
                    AppLogger.d("AIService", "【发送消息】收到流结束标记[DONE]")
                    break
                }

                state.chunkCount++
                // 每10个块或500ms记录一次日志
                val currentTime = System.currentTimeMillis()
                if (state.chunkCount % 10 == 0 || currentTime - state.lastLogTime > 500) {
                    state.lastLogTime = currentTime
                }

                try {
                    val jsonResponse = ResponseJson.parseObject(data, streaming = true)
                    throwIfOpenAiErrorPayload(context, jsonResponse)
                    trace?.streamEventsParsed = state.chunkCount.toLong()

                    if (useResponsesApi) {
                        processResponsesStreamingEvent(context, jsonResponse, state, emitter, onTokensUpdated, onUsageReported, attemptNumber)
                        if (state.streamCompletionConfirmed) {
                            trace?.protocolCompleted = true
                            // Responses 最终事件已含用量，协议不要求后续出现 [DONE] 或断开连接。
                            break
                        }
                        continue
                    }

                    if (!jsonResponse.has("choices")) {
                        val handled = tryHandleOpenAiImageResponse(jsonResponse, emitter, state)
                        if (handled) {
                            continue
                        }
                    }
                    processResponseChunk(jsonResponse, state, emitter, onTokensUpdated, onUsageReported, attemptNumber)
                    if (state.streamCompletionConfirmed) {
                        trace?.protocolCompleted = true
                        // Chat Completions 的 usage 可以晚于 finish_reason；收到后即可结束补读。
                        if (jsonResponse.optJSONObject("usage") != null) break
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.w("AIService", "【发送消息】JSON解析错误: ${e.message}")
                    logLargeString("AIService", data, "[Send message] Original data when JSON parsing failed: ")
                    throw ResponseJson.schemaFailure(e)
                }
            }

            if (!state.streamCompletionConfirmed) {
                throw RequestFailureException(RequestFailureCode.STREAM_COMPLETION_MISSING, context.getString(R.string.openai_error_network_interrupted))
            }

            closeAllOpenToolCalls(state, emitter)

            AppLogger.d(
                "AIService",
                "【发送消息】响应流处理完成，总块数: ${state.chunkCount}，输出token: ${tokenCacheManager.outputTokenCount}"
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 协程被取消（外层 scope 取消），直接退出
            AppLogger.d("AIService", "【发送消息】协程已取消")
            throw e
        } catch (e: IOException) {
            // 捕获IO异常，可能是由于 response.close() 导致的取消，也可能是网络中断
            if (calls.isManuallyCancelled) {
                AppLogger.d("AIService", "【发送消息】流式传输已被用户取消")
                throw UserCancellationException(context.getString(R.string.openai_error_request_cancelled), e)
            } else {
                // 网络中断，准备重试
                AppLogger.e("AIService", "【发送消息】流式读取时发生IO异常，准备重试", e)
                throw e
            }
        } finally {
            runCatching { flushImageBuffers(state, emitter) }
            // 确保 reader 被关闭
            try {
                reader.close()
            } catch (ignored: Exception) {
            }
        }
    }
}
