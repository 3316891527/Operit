package com.ai.assistance.operit.api.chat.protocol.openai.chat

import com.ai.assistance.operit.api.chat.protocol.openai.stream.OpenAIStreamProcessor
import com.ai.assistance.operit.api.chat.protocol.openai.stream.StreamEmitter
import com.ai.assistance.operit.api.chat.protocol.openai.stream.StreamingState
import com.ai.assistance.operit.api.chat.protocol.openai.stream.applyUsageToCounters
import com.ai.assistance.operit.api.chat.protocol.openai.stream.isProtocolText
import com.ai.assistance.operit.api.chat.protocol.openai.tool.closeAllOpenToolCalls
import com.ai.assistance.operit.api.chat.protocol.openai.tool.hasOpenToolCalls
import com.ai.assistance.operit.api.chat.protocol.openai.tool.processToolCallsDelta
import com.ai.assistance.operit.core.chat.protocol.ThinkingMarkup
import com.ai.assistance.operit.util.logging.AppLogger
import org.json.JSONObject

internal fun OpenAIStreamProcessor.isResponsesOutputLimit(
    responseObj: JSONObject?,
    eventObj: JSONObject?
): Boolean {
    val response = responseObj ?: eventObj
    val status = response?.optString("status", "")?.trim().orEmpty()
    if (!status.equals("incomplete", ignoreCase = true) &&
        eventObj?.optString("type", "") != "response.incomplete"
    ) {
        return false
    }
    val reason = response
        ?.optJSONObject("incomplete_details")
        ?.optString("reason", "")
        ?.trim()
        .orEmpty()
    return reason.equals("max_output_tokens", ignoreCase = true)
}

/**
 * 处理完成原因
 */
internal suspend fun OpenAIStreamProcessor.handleFinishReason(
    finishReason: String,
    state: StreamingState,
    emitter: StreamEmitter,
    onTokensUpdated: suspend (input: Long, cachedInput: Long, output: Long) -> Unit
) {
    val normalizedFinishReason = finishReason.trim()
    if (normalizedFinishReason.isEmpty() ||
        normalizedFinishReason.equals("null", ignoreCase = true) ||
        normalizedFinishReason.equals("none", ignoreCase = true)
    ) {
        return
    }
    state.streamCompletionConfirmed = true
    if (normalizedFinishReason.equals("length", ignoreCase = true)) {
        calls.outputStoppedByLimit = true
    }

    if (hasOpenToolCalls(state)) {
        closeAllOpenToolCalls(state, emitter)
        AppLogger.d("AIService", "Tool Call流式收尾，finish_reason=$normalizedFinishReason")

        onTokensUpdated(
            tokenCacheManager.totalInputTokenCount,
            tokenCacheManager.cachedInputTokenCount,
            tokenCacheManager.outputTokenCount
        )

        // 清空累积器
        state.accumulatedToolCalls.clear()
        state.emittingToolIndex = null
        state.completedToolCalls.clear()
    }
}

/**
 * 处理内容增量（思考和常规内容）
 */
internal suspend fun OpenAIStreamProcessor.processContentDelta(
    reasoningContent: String,
    regularContent: String,
    state: StreamingState,
    emitter: StreamEmitter
) {
    val hasReasoning = reasoningContent.isProtocolText()
    val hasRegular = regularContent.isProtocolText()

    // 处理思考内容
    if (hasReasoning && !state.hasEmittedRegularContent) {
        if (!state.isInReasoningMode) {
            state.isInReasoningMode = true
            if (!state.hasEmittedThinkStart) {
                val token = ThinkingMarkup.newToken()
                state.thinkingToken = token
                emitter.emitTag(ThinkingMarkup.openTag(token))
                state.hasEmittedThinkStart = true
            }
        }
        emitter.emitContent(reasoningContent)
    }
    // 处理常规内容
    if (hasRegular) {
        // 如果之前在思考模式，现在切换到了常规内容，需要关闭思考标签
        closeReasoningModeIfOpen(state, emitter)

        // 硬切策略：正文一旦开始输出，后续到达的推理内容全部忽略
        state.hasEmittedRegularContent = true

        // 当收到第一个有效内容时，标记不再是首次响应
        if (state.isFirstResponse) {
            state.isFirstResponse = false
            AppLogger.d("AIService", "【发送消息】收到首个有效内容片段")
        }

        emitter.emitContent(regularContent)
    }
}

internal suspend fun OpenAIStreamProcessor.closeReasoningModeIfOpen(
    state: StreamingState,
    emitter: StreamEmitter
) {
    if (!state.isInReasoningMode) {
        return
    }
    val token = requireNotNull(state.thinkingToken)
    emitter.emitTag(ThinkingMarkup.closeTag(token))
    state.thinkingToken = null
    state.isInReasoningMode = false
    state.hasEmittedThinkStart = false
    if (!useResponsesApi && !hasOpenToolCalls(state)) {
        kotlin.coroutines.coroutineContext[com.ai.assistance.operit.core.chat.SamplingInterrupt]?.checkpoint()
    }
}

/**
 * 处理单个响应块
 */
internal suspend fun OpenAIStreamProcessor.processResponseChunk(
    jsonResponse: JSONObject,
    state: StreamingState,
    emitter: StreamEmitter,
    onTokensUpdated: suspend (input: Long, cachedInput: Long, output: Long) -> Unit,
    onUsageReported: (suspend (com.ai.assistance.operit.data.stats.ProviderUsageSnapshot, attempt: Int) -> Unit)? = null,
    attemptNumber: Int = 1
) {
    val usage = jsonResponse.optJSONObject("usage")
    val choices = jsonResponse.optJSONArray("choices")
    if (choices == null || choices.length() == 0) {
        applyUsageToCounters(usage, onTokensUpdated, onUsageReported, attemptNumber)
        return
    }

    val choice = choices.getJSONObject(0)

    // 处理delta格式（流式响应）
    val delta = choice.optJSONObject("delta")
    if (delta != null) {
        val finishReason =
            if (choice.has("finish_reason") && !choice.isNull("finish_reason")) {
                choice.optString("finish_reason", "").trim()
            } else {
                ""
            }

        // 处理工具调用
        val toolCallsDeltas = delta.optJSONArray("tool_calls")
        if (toolCallsDeltas != null && toolCallsDeltas.length() > 0 && enableToolCall) {
            processToolCallsDelta(toolCallsDeltas, state, emitter)
        }

        // 处理完成原因
        if (finishReason.isNotEmpty()) {
            handleFinishReason(finishReason, state, emitter, onTokensUpdated)
        }

        // 处理内容
        val reasoningContent = delta.optString("reasoning_content", "").ifBlank {
            delta.optString("reasoning", "")
        }
        val regularContent = delta.optString("content", "")
        processContentDelta(reasoningContent, regularContent, state, emitter)
    }
    // 处理message格式（非流式响应）
    else {
        val finishReason =
            if (choice.has("finish_reason") && !choice.isNull("finish_reason")) {
                choice.optString("finish_reason", "").trim()
            } else {
                ""
            }
        if (finishReason.equals("length", ignoreCase = true)) {
            calls.outputStoppedByLimit = true
        }
        val message = choice.optJSONObject("message")
        if (message != null) {
            val reasoningContent = message.optString("reasoning_content", "").ifBlank {
                message.optString("reasoning", "")
            }
            val regularContent = message.optString("content", "")

            // 先处理思考内容（如果有）
            if (reasoningContent.isProtocolText() && !state.hasEmittedRegularContent) {
                emitter.emitThinkContent(reasoningContent)
            }
            // 然后处理常规内容
            if (regularContent.isProtocolText()) {
                state.hasEmittedRegularContent = true
                emitter.emitContent(regularContent)
            }
        }
    }

    applyUsageToCounters(usage, onTokensUpdated, onUsageReported, attemptNumber)
}
