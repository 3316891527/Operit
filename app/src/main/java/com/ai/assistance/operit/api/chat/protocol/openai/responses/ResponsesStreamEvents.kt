package com.ai.assistance.operit.api.chat.protocol.openai.responses

import android.content.Context
import com.ai.assistance.operit.api.chat.error.ProviderResponseErrors
import com.ai.assistance.operit.api.chat.protocol.openai.chat.closeReasoningModeIfOpen
import com.ai.assistance.operit.api.chat.protocol.openai.chat.isResponsesOutputLimit
import com.ai.assistance.operit.api.chat.protocol.openai.chat.processContentDelta
import com.ai.assistance.operit.api.chat.protocol.openai.media.tryHandleOpenAiImageResponse
import com.ai.assistance.operit.api.chat.protocol.openai.stream.OpenAIStreamProcessor
import com.ai.assistance.operit.api.chat.protocol.openai.stream.StreamEmitter
import com.ai.assistance.operit.api.chat.protocol.openai.stream.StreamingState
import com.ai.assistance.operit.api.chat.protocol.openai.stream.applyUsageToCounters
import com.ai.assistance.operit.api.chat.protocol.openai.tool.closeAllOpenToolCalls
import com.ai.assistance.operit.api.chat.protocol.openai.tool.createToolCallAccumulator
import com.ai.assistance.operit.api.chat.protocol.openai.tool.emitAvailableToolCalls
import com.ai.assistance.operit.api.chat.protocol.openai.tool.hasOpenToolCalls
import com.ai.assistance.operit.api.chat.protocol.openai.tool.processToolCallChunk
import com.ai.assistance.operit.util.logging.AppLogger
import org.json.JSONObject

internal suspend fun OpenAIStreamProcessor.processResponsesStreamingEvent(
    context: Context,
    jsonResponse: JSONObject,
    state: StreamingState,
    emitter: StreamEmitter,
    onTokensUpdated: suspend (input: Long, cachedInput: Long, output: Long) -> Unit,
    onUsageReported: (suspend (com.ai.assistance.operit.data.stats.ProviderUsageSnapshot, attempt: Int) -> Unit)? = null,
    attemptNumber: Int = 1
) {
    val eventType = jsonResponse.optString("type", "")

    if (eventType.startsWith("response.image_generation_call.")) {
        val normalized = JSONObject(jsonResponse.toString())
        normalized.put(
            "type",
            eventType.removePrefix("response.").replace("image_generation_call.", "image_generation.")
        )
        if (tryHandleOpenAiImageResponse(normalized, emitter, state)) {
            return
        }
    }

    when (eventType) {
        "response.output_text.delta" -> {
            val delta = jsonResponse.optString("delta", "")
            if (delta.isNotEmpty()) {
                val outputIndex = jsonResponse.optInt("output_index", -1)
                if (bufferResponsesOutputTextUntilItemDone && outputIndex >= 0) {
                    // Keep a buffer for commentary metadata. Visible final text is emitted
                    // live once output_item.added has shown this item is not commentary.
                    state.responsesOutputTextBuffers.getOrPut(outputIndex) { StringBuilder() }
                        .append(delta)
                    emitLiveResponsesOutputText(outputIndex, delta, state, emitter)
                } else {
                    processResponsesRegularContentDelta(delta, state, emitter)
                }
            }
        }

        "response.reasoning_text.delta", "response.reasoning_summary_text.delta" -> {
            state.reasoningObserved = true
            val delta = jsonResponse.optString("delta", "")
            if (delta.isNotEmpty()) {
                responsesReasoningTextKey(jsonResponse)?.let { key ->
                    state.emittedResponsesReasoningTextKeys.add(key)
                }
                processContentDelta(delta, "", state, emitter)
            }
        }

        "response.reasoning_text.done", "response.reasoning_summary_text.done" -> {
            state.reasoningObserved = true
            val text = jsonResponse.optString("text", "")
            val key = responsesReasoningTextKey(jsonResponse)
            if (text.isNotEmpty() &&
                (key == null || state.emittedResponsesReasoningTextKeys.add(key))
            ) {
                processContentDelta(text, "", state, emitter)
            }
        }

        "response.reasoning_summary_part.done" -> {
            state.reasoningObserved = true
        }

        "response.output_item.added", "response.output_item.done" -> {
            val outputIndex = jsonResponse.optInt("output_index", -1)
            val item = jsonResponse.optJSONObject("item")
            if (item == null) {
                return
            }

            if (item.optString("type", "") == "web_search_call") {
                if (outputIndex >= 0) {
                    state.responsesWebSearchItems[outputIndex] = JSONObject(item.toString())
                }
                if (eventType == "response.output_item.done") {
                    emitResponsesOutputItemMetadata(item, outputIndex, state, emitter)
                }
                return
            }

            if (item.optString("type", "") == "message") {
                if (eventType == "response.output_item.added") {
                    // Responses output item 的顺序是 reasoning -> web search -> message。
                    // 消息边界只负责把已完成的搜索来源放到正文之前。
                    emitResponsesWebSearchDisplayFromResponse(context, null, state, emitter)
                    if (bufferResponsesOutputTextUntilItemDone && outputIndex >= 0) {
                        state.responsesMessageItems[outputIndex] = JSONObject(item.toString())
                        val pendingText =
                            state.responsesOutputTextBuffers[outputIndex]?.toString().orEmpty()
                        if (pendingText.isNotEmpty() &&
                            outputIndex !in state.responsesLiveEmittedOutputIndexes
                        ) {
                            emitLiveResponsesOutputText(
                                outputIndex,
                                pendingText,
                                state,
                                emitter
                            )
                        }
                    }
                } else if (eventType == "response.output_item.done") {
                    val bufferedText =
                        if (outputIndex >= 0) {
                            state.responsesOutputTextBuffers[outputIndex]?.toString().orEmpty()
                        } else {
                            ""
                        }
                    if (bufferResponsesOutputTextUntilItemDone) {
                        if (outputIndex in state.responsesLiveEmittedOutputIndexes) {
                            state.responsesOutputTextBuffers.remove(outputIndex)
                        } else {
                            emitBufferedResponsesMessageItemContent(
                                item,
                                outputIndex,
                                state,
                                emitter
                            )
                        }
                    }
                    // Some Responses providers attach opaque continuation state to a completed
                    // message item. The provider-specific hook owns both the encoding and replay.
                    createResponsesMessageMetadataTag(item, bufferedText)?.let { metadataTag ->
                        emitter.emitMetadataTag(metadataTag)
                    }
                }
                return
            }

            if (outputIndex < 0) {
                return
            }

            if (item.optString("type", "") == "reasoning") {
                state.reasoningObserved = true
                if (eventType == "response.output_item.done") {
                    // reasoning item 的边界负责结束思考；正文 delta 已经按事件实时输出。
                    emitResponsesReasoningItemContent(
                        item,
                        outputIndex,
                        state,
                        emitter
                    )
                    closeReasoningModeIfOpen(state, emitter)
                    createResponsesReasoningMetadataTag(item)?.let { metadataTag ->
                        emitter.emitMetadataTag(metadataTag)
                    }
                    if (!hasOpenToolCalls(state)) {
                        kotlin.coroutines.coroutineContext[com.ai.assistance.operit.core.chat.SamplingInterrupt]?.checkpoint()
                    }
                }
                return
            }

            if (!enableToolCall || item.optString("type", "") != "function_call") {
                return
            }

            closeReasoningModeIfOpen(state, emitter)

            val functionObj = JSONObject().apply {
                val name = item.optString("name", "")
                if (name.isNotEmpty()) {
                    put("name", name)
                }
            }

            val deltaCall = JSONObject().apply {
                put("index", outputIndex)
                val callId = item.optString("call_id", item.optString("id", ""))
                if (callId.isNotEmpty()) {
                    put("id", callId)
                }
                put("type", "function")
                put("function", functionObj)
            }

            // 对于 output_item 事件，仅更新工具元信息（name/id）。
            // 参数统一由 response.function_call_arguments.delta 通道累积，避免快照+增量混拼导致 JSON 破坏。
            processToolCallChunk(outputIndex, deltaCall, state, emitter)
            // 某些供应商会先发送 output_item.done，随后才发送 function_call_arguments.delta。
            // 因此不在 output_item.done 阶段关闭工具调用，改由
            // response.function_call_arguments.done / response.completed 统一收口。
        }

        "response.function_call_arguments.delta" -> {
            if (!enableToolCall) return
            val outputIndex = jsonResponse.optInt("output_index", -1)
            if (outputIndex < 0) return

            closeReasoningModeIfOpen(state, emitter)

            val deltaCall = JSONObject().apply {
                put("index", outputIndex)
                put("type", "function")
                put(
                    "function",
                    JSONObject().apply {
                        val name = jsonResponse.optString("name", "")
                        if (name.isNotEmpty()) {
                            put("name", name)
                        }
                        val delta = jsonResponse.optString("delta", "")
                        if (delta.isNotEmpty()) {
                            put("arguments", delta)
                        }
                    }
                )
            }

            processToolCallChunk(outputIndex, deltaCall, state, emitter)
        }

        "response.function_call_arguments.done" -> {
            if (!enableToolCall) return
            val outputIndex = jsonResponse.optInt("output_index", -1)
            if (outputIndex >= 0) {
                val snapshot = jsonResponse.optString("arguments", "")
                if (snapshot.isNotEmpty()) {
                    val accumulated = state.accumulatedToolCalls.getOrPut(outputIndex) { createToolCallAccumulator(outputIndex) }
                    val function = accumulated.getJSONObject("function")
                    val existing = function.optString("arguments", "")
                    check(snapshot.startsWith(existing)) { "Tool argument final snapshot conflicts with streamed prefix: index=$outputIndex" }
                    function.put("arguments", snapshot)
                }
                state.completedToolCalls.add(outputIndex)
                emitAvailableToolCalls(state, emitter)
            }
        }

        "response.completed", "response.incomplete" -> {
            val responseObj = jsonResponse.optJSONObject("response")
            if (eventType == "response.incomplete" &&
                isResponsesOutputLimit(responseObj, jsonResponse)
            ) {
                calls.outputStoppedByLimit = true
            }
            val usage = responseObj?.optJSONObject("usage")
            val reasoningTokens =
                usage
                    ?.optJSONObject("output_tokens_details")
                    ?.optLong("reasoning_tokens", 0L)
                    ?: 0L
            if (reasoningTokens > 0) {
                state.reasoningObserved = true
            }

            closeReasoningModeIfOpen(state, emitter)

            emitResponsesOutputItemMetadataFromResponse(responseObj, state, emitter)
            emitResponsesWebSearchDisplayFromResponse(context, responseObj, state, emitter)
            closeAllOpenToolCalls(state, emitter)
            applyUsageToCounters(usage, onTokensUpdated, onUsageReported, attemptNumber)
            state.streamCompletionConfirmed = true
        }

        "response.failed", "response.error" -> {
            val error = jsonResponse.optJSONObject("error")
            val responseObj = jsonResponse.optJSONObject("response")
            val errorMessage =
                error?.optString("message", "")
                    ?.takeIf { it.isNotBlank() }
                    ?: responseObj?.optJSONObject("error")
                        ?.optString("message", "")
                        ?.takeIf { it.isNotBlank() }
                    ?: responseObj?.optString("status", "")
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "Responses stream failed with status: $it" }
                    ?: "Responses stream returned $eventType"

            AppLogger.w("AIService", "Responses流式事件错误: $errorMessage")
            throw ProviderResponseErrors.exception(
                "openai_responses", error ?: responseObj?.optJSONObject("error"), errorMessage,
            )
        }
    }
}

internal fun OpenAIStreamProcessor.responsesReasoningTextKey(event: JSONObject): String? {
    val itemId = event.optString("item_id", "").trim()
    val outputIndex = event.optInt("output_index", -1)
    val contentIndex = event.optInt("content_index", -1)
    if (itemId.isNotEmpty()) {
        return "${itemId}_${contentIndex}"
    }
    if (outputIndex >= 0) {
        return "output_${outputIndex}_${contentIndex}"
    }
    return null
}

internal suspend fun OpenAIStreamProcessor.emitResponsesReasoningItemContent(
    item: JSONObject,
    outputIndex: Int,
    state: StreamingState,
    emitter: StreamEmitter
) {
    val content = item.optJSONArray("content") ?: return
    val itemId = item.optString("id", "").trim()
    for (contentIndex in 0 until content.length()) {
        val part = content.optJSONObject(contentIndex) ?: continue
        if (part.optString("type", "") != "reasoning_text") {
            continue
        }
        val text = part.optString("text", "")
        if (text.isEmpty()) {
            continue
        }
        val key =
            if (itemId.isNotEmpty()) {
                "${itemId}_${contentIndex}"
            } else if (outputIndex >= 0) {
                "output_${outputIndex}_${contentIndex}"
            } else {
                null
            }
        if (key == null || state.emittedResponsesReasoningTextKeys.add(key)) {
            processContentDelta(text, "", state, emitter)
        }
    }
}

internal suspend fun OpenAIStreamProcessor.processResponsesRegularContentDelta(
    regularContent: String,
    state: StreamingState,
    emitter: StreamEmitter
) {
    if (regularContent.isEmpty()) {
        return
    }
    // Responses 的 output_text.delta 就是正文通道；按事件到达顺序交给上层，
    // 不等待 output_item.done 或 response.completed，否则正文会被错误延迟。
    processContentDelta("", regularContent, state, emitter)
}

internal suspend fun OpenAIStreamProcessor.emitLiveResponsesOutputText(
    outputIndex: Int,
    text: String,
    state: StreamingState,
    emitter: StreamEmitter
) {
    if (text.isEmpty() || outputIndex < 0) {
        return
    }
    val item = state.responsesMessageItems[outputIndex] ?: return
    if (isResponsesCommentaryMessage(item)) {
        return
    }
    processResponsesRegularContentDelta(text, state, emitter)
    state.responsesLiveEmittedOutputIndexes.add(outputIndex)
}

internal suspend fun OpenAIStreamProcessor.emitBufferedResponsesMessageItemContent(
    item: JSONObject,
    outputIndex: Int,
    state: StreamingState,
    emitter: StreamEmitter
) {
    val bufferedText =
        if (outputIndex >= 0) {
            state.responsesOutputTextBuffers.remove(outputIndex)?.toString().orEmpty()
        } else {
            ""
        }
    if (bufferedText.isEmpty()) {
        return
    }

    if (isResponsesCommentaryMessage(item)) {
        // DeepSeek commentary is persisted as hidden metadata on output_item.done.
        // Emitting it as think would show a second thinking block next to the reasoning item.
        state.reasoningObserved = true
    } else {
        processResponsesRegularContentDelta(bufferedText, state, emitter)
    }
}
