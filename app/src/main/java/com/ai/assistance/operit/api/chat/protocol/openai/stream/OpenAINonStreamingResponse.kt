package com.ai.assistance.operit.api.chat.protocol.openai.stream

import android.content.Context
import com.ai.assistance.operit.api.chat.error.ResponseJson
import com.ai.assistance.operit.api.chat.protocol.openai.chat.isResponsesOutputLimit
import com.ai.assistance.operit.api.chat.protocol.openai.media.tryHandleOpenAiImageResponse
import com.ai.assistance.operit.api.chat.protocol.openai.responses.OpenAIResponsesPayloadAdapter
import com.ai.assistance.operit.api.chat.protocol.openai.responses.emitResponsesWebSearchDisplayFromResponse
import com.ai.assistance.operit.api.chat.protocol.openai.throwIfOpenAiErrorPayload
import com.ai.assistance.operit.api.chat.protocol.openai.tool.OpenAIToolCodec.convertToolCallsToXml
import com.ai.assistance.operit.util.logging.AppLogger
import java.io.IOException
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

internal suspend fun OpenAIStreamProcessor.processNonStreamingResponse(
    context: Context,
    responseText: String,
    requestTraceId: String,
    emitter: StreamEmitter,
    onTokensUpdated: suspend (Long, Long, Long) -> Unit,
    onUsageReported: (suspend (com.ai.assistance.operit.data.stats.ProviderUsageSnapshot, Int) -> Unit)?,
    attemptNumber: Int,
    parseResponsesNonStreamingResponse: (JSONObject) -> OpenAIResponsesPayloadAdapter.ParsedResponseOutput,
) {
    var hasEmittedRegularContent = false

    try {
        val jsonResponse = ResponseJson.parseObject(responseText, streaming = false)
        throwIfOpenAiErrorPayload(context, jsonResponse)
        val handledImages = tryHandleOpenAiImageResponse(jsonResponse, emitter, null)

        if (useResponsesApi) {
            if (isResponsesOutputLimit(jsonResponse, null)) {
                calls.outputStoppedByLimit = true
            }
            val parsed = parseResponsesNonStreamingResponse(jsonResponse)
            val responseDisplayState = StreamingState()

            parsed.reasoningChunks.forEach { reasoningChunk ->
                if (reasoningChunk.isNotEmpty()) {
                    emitter.emitThinkContent(reasoningChunk)
                }
            }
            parsed.reasoningMetadataTags.forEach { metadataTag ->
                emitter.emitMetadataTag(metadataTag)
            }
            parsed.outputItemMetadataTags.forEach { metadataTag ->
                emitter.emitMetadataTag(metadataTag)
            }
            emitResponsesWebSearchDisplayFromResponse(
                context,
                jsonResponse,
                responseDisplayState,
                emitter
            )

            if (!handledImages) {
                parsed.textChunks.forEach { textChunk ->
                    if (textChunk.isNotEmpty()) {
                        hasEmittedRegularContent = true
                        emitter.emitContent(textChunk)
                    }
                }
            }

            if (parsed.toolCalls.length() > 0 && enableToolCall) {
                val xmlToolCalls = convertToolCallsToXml(parsed.toolCalls)
                if (xmlToolCalls.isNotEmpty()) {
                    emitter.emitContent(xmlToolCalls)
                    AppLogger.d(
                        "AIService",
                        "Tool Call转XML (Responses非流式): $xmlToolCalls"
                    )
                }
            }
        } else if (!handledImages) {
            val choices = jsonResponse.getJSONArray("choices")

            if (choices.length() > 0) {
                val choice = choices.getJSONObject(0)
                val messageObj = choice.optJSONObject("message")

                if (messageObj != null) {
                    // 检查是否有tool_calls（Tool Call API）
                    val toolCalls = messageObj.optJSONArray("tool_calls")
                    if (toolCalls != null && toolCalls.length() > 0 && enableToolCall) {
                        val xmlToolCalls = convertToolCallsToXml(toolCalls)
                        if (xmlToolCalls.isNotEmpty()) {
                            emitter.emitContent(xmlToolCalls)
                            AppLogger.d(
                                "AIService",
                                "Tool Call转XML (非流式): $xmlToolCalls"
                            )
                        }
                    }

                    val reasoningContent =
                        messageObj.optString("reasoning_content", "")
                    val regularContent = messageObj.optString("content", "")

                    // 处理思考内容（如果有）
                    if (reasoningContent.isProtocolText() && !hasEmittedRegularContent) {
                        emitter.emitThinkContent(reasoningContent)
                    }

                    // 处理常规内容
                    if (regularContent.isProtocolText()) {
                        hasEmittedRegularContent = true
                        emitter.emitContent(regularContent)
                    }
                }
            }
        }

        applyUsageToCounters(jsonResponse.optJSONObject("usage"), onTokensUpdated, onUsageReported, attemptNumber)

        AppLogger.d("AIService", "[req=$requestTraceId] 【发送消息】非流式响应处理完成")
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        AppLogger.e("AIService", "【发送消息】解析非流式响应失败", e)
        throw ResponseJson.schemaFailure(e)
    }
}
