package com.ai.assistance.operit.api.chat.protocol.openai.tool

import com.ai.assistance.operit.api.chat.protocol.openai.chat.closeReasoningModeIfOpen
import com.ai.assistance.operit.api.chat.protocol.openai.stream.OpenAIStreamProcessor
import com.ai.assistance.operit.api.chat.protocol.openai.stream.StreamEmitter
import com.ai.assistance.operit.api.chat.protocol.openai.stream.StreamingState
import com.ai.assistance.operit.core.chat.protocol.XmlEscaper
import com.ai.assistance.operit.util.logging.AppLogger
import okhttp3.Call
import org.json.JSONArray
import org.json.JSONObject

/**
 * 创建 Tool Call 累积对象
 */
internal fun OpenAIStreamProcessor.createToolCallAccumulator(index: Int): JSONObject {
    return JSONObject().apply {
        put("index", index)
        put("id", "")
        put("type", "function")
        put("function", JSONObject().apply {
            put("name", "")
            put("arguments", "")
        })
    }
}

/** 先按索引累计，只有当前调用可以写入 XML，避免交错参数落到已关闭标签之外。 */
internal suspend fun OpenAIStreamProcessor.processToolCallChunk(
    index: Int,
    deltaCall: JSONObject,
    state: StreamingState,
    emitter: StreamEmitter
) {
    val accumulated = state.accumulatedToolCalls.getOrPut(index) { createToolCallAccumulator(index) }
    deltaCall.optString("id", "").takeIf { it.isNotEmpty() }?.let { accumulated.put("id", it) }
    deltaCall.optString("type", "").takeIf { it.isNotEmpty() }?.let { accumulated.put("type", it) }
    val deltaFunction = deltaCall.optJSONObject("function") ?: return
    val function = accumulated.getJSONObject("function")
    deltaFunction.optString("name", "").takeIf { it.isNotEmpty() }?.let { function.put("name", it) }
    val arguments = deltaFunction.optString("arguments", "")
    if (arguments.isNotEmpty()) {
        val previous = function.optString("arguments", "")
        val merged = mergeCanonicalArgs(previous, arguments)
        check(state.toolCallState.closed[index] != true || merged == previous) { "Arguments arrived after tool call completion: index=$index" }
        function.put("arguments", merged)
    }
    emitAvailableToolCalls(state, emitter)
}

/** 后续调用可以先到；前一个调用的完整对象到齐或收到结束事件后才切换输出。 */
internal suspend fun OpenAIStreamProcessor.emitAvailableToolCalls(
    state: StreamingState,
    emitter: StreamEmitter,
    finishAll: Boolean = false
) {
    while (true) {
        val index = state.emittingToolIndex
            ?: state.accumulatedToolCalls.keys.sorted().firstOrNull { state.toolCallState.closed[it] != true }
            ?: return
        state.emittingToolIndex = index
        val function = state.accumulatedToolCalls.getValue(index).getJSONObject("function")
        val name = function.optString("name", "")
        if (name.isEmpty()) return
        if (state.toolCallState.nameEmitted[index] != true) {
            val tag = state.toolCallState.getTagName(index)
            emitter.emitTag("\n<$tag name=\"${XmlEscaper.escape(name)}\">")
            state.toolCallState.emitted[index] = true
            state.toolCallState.nameEmitted[index] = true
        }
        val arguments = function.optString("arguments", "")
        feedParserFromCanonical(index, arguments, state, emitter)
        val completeObject = arguments.trimEnd().endsWith("}") && runCatching { JSONObject(arguments) }.isSuccess
        if (!finishAll && index !in state.completedToolCalls && !completeObject) return
        closeToolCallIfOpen(index, state, emitter)
        if (state.toolCallState.closed[index] != true) return
        // 只记录结构与长度，便于区分上游空参数和转换丢参，不输出命令内容。
        AppLogger.d("AIService", "Tool arguments delivered: index=$index name=$name argsLen=${arguments.length} calls=${state.accumulatedToolCalls.size}")
        state.emittingToolIndex = null
    }
}

/**
 * 合并 tool arguments（单一路径）：
 * - 默认将 incoming 视为增量追加；
 * - 若 incoming 为前缀扩展快照（incoming startsWith existing），则直接替换为快照。
 */
internal fun OpenAIStreamProcessor.mergeCanonicalArgs(existing: String, incoming: String): String {
    if (incoming.isEmpty()) return existing
    if (existing.isEmpty()) return incoming

    // 增量通道：默认直接追加；若供应商偶发回传完整快照，则直接切换为快照值。
    return if (incoming.startsWith(existing)) incoming else existing + incoming
}

/**
 * 基于 canonical arguments 与 fedLength 游标，向解析器仅喂入新增部分。
 */
internal suspend fun OpenAIStreamProcessor.feedParserFromCanonical(
    index: Int,
    canonicalArgs: String,
    state: StreamingState,
    emitter: StreamEmitter
): Int {
    val previousFedLength = (state.toolCallState.fedLength[index] ?: 0).coerceAtLeast(0)
    val safeFedLength = previousFedLength.coerceAtMost(canonicalArgs.length)
    if (safeFedLength == canonicalArgs.length) {
        state.toolCallState.fedLength[index] = safeFedLength
        return 0
    }

    val deltaToFeed = canonicalArgs.substring(safeFedLength)
    val events = state.toolCallState.getParser(index).feed(deltaToFeed)
    emitter.handleJsonEvents(events)
    state.toolCallState.fedLength[index] = canonicalArgs.length
    return deltaToFeed.length
}

internal fun OpenAIStreamProcessor.getAccumulatedToolArguments(state: StreamingState, index: Int): String {
    return state.accumulatedToolCalls[index]
        ?.optJSONObject("function")
        ?.optString("arguments", "")
        ?: ""
}

/**
 * 处理工具调用的增量数据
 */
internal suspend fun OpenAIStreamProcessor.processToolCallsDelta(
    toolCallsDeltas: JSONArray,
    state: StreamingState,
    emitter: StreamEmitter
) {
    // 如果正在思考模式，收到工具调用时应先关闭思考标签
    closeReasoningModeIfOpen(state, emitter)

    for (i in 0 until toolCallsDeltas.length()) {
        val deltaCall = toolCallsDeltas.getJSONObject(i)
        val index = deltaCall.optInt("index", -1)
        if (index < 0) continue

        // Chat Completions 的 tool_calls.arguments 为增量片段。
        processToolCallChunk(index, deltaCall, state, emitter)
    }
}

internal suspend fun OpenAIStreamProcessor.closeToolCallIfOpen(
    index: Int,
    state: StreamingState,
    emitter: StreamEmitter
) {
    if (state.toolCallState.closed[index] == true || state.toolCallState.nameEmitted[index] != true) {
        return
    }

    val accumulatedArgsBeforeFlush = getAccumulatedToolArguments(state, index)
    val toolTagName =
        requireNotNull(state.toolCallState.tagNames[index]) {
            "Missing tool XML tag name for streaming tool call index=$index"
        }

    val parser = state.toolCallState.getParser(index)
    val events = parser.flush()
    emitter.handleJsonEvents(events)

    if (parser.hasUnfinishedParam()) {
        val parsedAsJson = runCatching { JSONObject(accumulatedArgsBeforeFlush) }.isSuccess
        if (parsedAsJson) {
            AppLogger.w(
                "AIService",
                "Tool 参数解析器状态未闭合，但累计 arguments 已是合法 JSON，强制补全标签收尾，index=$index"
            )
            emitter.emitTag("</param>")
            emitter.emitTag("\n</$toolTagName>")
            state.toolCallState.closed[index] = true
            return
        }

        AppLogger.w(
            "AIService",
            "检测到未完成的 tool 参数，跳过自动补 </tool>，index=$index, argsLen=${accumulatedArgsBeforeFlush.length}"
        )
        return
    }

    emitter.emitTag("\n</$toolTagName>")
    state.toolCallState.closed[index] = true
}

internal fun OpenAIStreamProcessor.hasOpenToolCalls(state: StreamingState): Boolean {
    return state.accumulatedToolCalls.any { (index, call) ->
        call.optJSONObject("function")?.optString("name", "").orEmpty().isNotBlank() &&
            state.toolCallState.closed[index] != true
    }
}

internal suspend fun OpenAIStreamProcessor.closeAllOpenToolCalls(
    state: StreamingState,
    emitter: StreamEmitter
) {
    emitAvailableToolCalls(state, emitter, finishAll = true)
}
