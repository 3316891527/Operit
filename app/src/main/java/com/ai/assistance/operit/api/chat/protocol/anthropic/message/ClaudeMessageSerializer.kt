package com.ai.assistance.operit.api.chat.protocol.anthropic.message

import com.ai.assistance.operit.api.chat.protocol.StructuredToolCallBridge
import com.ai.assistance.operit.api.chat.protocol.anthropic.media.ClaudeContentBlocks.appendContentBlocks
import com.ai.assistance.operit.api.chat.protocol.anthropic.media.ClaudeContentBlocks.buildContentArray
import com.ai.assistance.operit.api.chat.protocol.anthropic.media.ClaudeContentBlocks.nonEmptyContentText
import com.ai.assistance.operit.api.chat.protocol.anthropic.tool.ClaudeToolCodec
import com.ai.assistance.operit.core.chat.context.ChatUtils
import com.ai.assistance.operit.core.chat.context.TokenCacheManager
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import com.ai.assistance.operit.util.logging.AppLogger
import org.json.JSONArray
import org.json.JSONObject

internal class ClaudeMessageSerializer(
    private val enableToolCall: Boolean,
    private val enableClaude1hPromptCache: Boolean,
    private val tokenCacheManager: TokenCacheManager,
) {
    private val PROMPT_CACHE_CONTROL_TYPE = "ephemeral"

    internal val tools = ClaudeToolCodec(enableToolCall)

    data class ClaudeSerializedHistory(
        val messagesArray: JSONArray,
        val systemBlocks: JSONArray?
    )

    private fun cacheControlObject(): JSONObject {
        return JSONObject().apply {
            put("type", PROMPT_CACHE_CONTROL_TYPE)
            if (enableClaude1hPromptCache) {
                put("ttl", "1h")
            }
        }
    }

    private fun attachCacheControlIfAbsent(block: JSONObject): Boolean {
        if (block.has("cache_control")) {
            return false
        }
        block.put("cache_control", cacheControlObject())
        return true
    }

    private fun findLastContentBlock(messagesArray: JSONArray): JSONObject? {
        for (messageIndex in messagesArray.length() - 1 downTo 0) {
            val messageObject = messagesArray.optJSONObject(messageIndex) ?: continue
            val contentArray = messageObject.optJSONArray("content") ?: continue
            for (contentIndex in contentArray.length() - 1 downTo 0) {
                val contentBlock = contentArray.optJSONObject(contentIndex)
                if (contentBlock != null) {
                    return contentBlock
                }
            }
        }
        return null
    }

    private fun applyStableCacheBreakpoints(
        tools: JSONArray?,
        systemBlocks: JSONArray?,
        messagesArray: JSONArray
    ): Int {
        var breakpoints = 0

        if (tools != null && tools.length() > 0) {
            val lastTool = tools.optJSONObject(tools.length() - 1)
            if (lastTool != null && attachCacheControlIfAbsent(lastTool)) {
                breakpoints++
            }
        }

        if (systemBlocks != null && systemBlocks.length() > 0) {
            val lastSystemBlock = systemBlocks.optJSONObject(systemBlocks.length() - 1)
            if (lastSystemBlock != null && attachCacheControlIfAbsent(lastSystemBlock)) {
                breakpoints++
            }
        }

        val lastMessageBlock = findLastContentBlock(messagesArray)
        if (lastMessageBlock != null && attachCacheControlIfAbsent(lastMessageBlock)) {
            breakpoints++
        }

        return breakpoints
    }

    private fun buildComparableHistory(
        systemBlocks: JSONArray?,
        messagesArray: JSONArray
    ): List<Pair<String, String>> {
        val comparableHistory = mutableListOf<Pair<String, String>>()

        if (systemBlocks != null && systemBlocks.length() > 0) {
            comparableHistory.add("system" to stableJsonValue(systemBlocks))
        }

        for (messageIndex in 0 until messagesArray.length()) {
            val messageObject = messagesArray.optJSONObject(messageIndex) ?: continue
            val role = messageObject.optString("role")
            val contentArray = messageObject.optJSONArray("content") ?: JSONArray()
            comparableHistory.add(role to stableJsonValue(contentArray))
        }

        return comparableHistory
    }

    private fun stableJsonValue(value: Any?): String {
        return when (value) {
            null -> "null"
            is JSONObject -> {
                val keys = mutableListOf<String>()
                val iterator = value.keys()
                while (iterator.hasNext()) {
                    keys.add(iterator.next())
                }
                keys.sort()
                keys.joinToString(prefix = "{", postfix = "}") { key ->
                    "\"$key\":${stableJsonValue(value.opt(key))}"
                }
            }
            is JSONArray -> {
                (0 until value.length()).joinToString(prefix = "[", postfix = "]") { index ->
                    stableJsonValue(value.opt(index))
                }
            }
            is String -> JSONObject.quote(value)
            is Number,
            is Boolean -> value.toString()
            else -> JSONObject.quote(value.toString())
        }
    }

    fun buildSerializedHistory(
        chatHistory: List<PromptTurn>,
        preserveThinkInHistory: Boolean,
        imageNotice: (() -> String)? = null,
    ): ClaudeSerializedHistory {
        val messagesArray = JSONArray()
        val effectiveHistory =
            StructuredToolCallBridge.compileHistoryForProvider(
                chatHistory,
                useToolCall = enableToolCall
            )

        val systemMessages = effectiveHistory.filter { it.kind == PromptTurnKind.SYSTEM }
        val systemPrompt =
            systemMessages
                .takeIf { it.isNotEmpty() }
                ?.joinToString("\n\n") { turn ->
                    ChatUtils.stripOpenAiResponsesProtocolMarkup(turn.content)
                }
        val systemBlocks =
            systemPrompt
                ?.takeIf { it.isNotBlank() }
                ?.let { prompt ->
                    JSONArray().put(
                        JSONObject().apply {
                            put("type", "text")
                            put("text", prompt)
                        }
                    )
                }

        val historyWithoutSystem = effectiveHistory.filter { it.kind != PromptTurnKind.SYSTEM }
        var queuedAssistantToolText: String? = null
        var queuedToolUses = JSONArray()
        val queuedOpenToolUses = mutableListOf<StructuredToolCallBridge.OpenToolCall>()
        val openToolUses = mutableListOf<StructuredToolCallBridge.OpenToolCall>()
        var nextToolUseOrdinal = 0

        fun generatedToolUseId(ordinal: Int): String {
            val raw = "${tools.stableIdHashPart("tool_use:$ordinal")}_$ordinal"
            val cleaned = raw.filter { it.isLetterOrDigit() }
            val suffix = when {
                cleaned.isEmpty() -> "toolu00000"
                cleaned.length == 9 -> cleaned
                cleaned.length > 9 -> cleaned.takeLast(9)
                else -> (cleaned + tools.stableIdHashPart(raw) + "000000000").take(9)
            }
            return "toolu_$suffix"
        }

        fun appendQueuedAssistantToolText(text: String) {
            if (text.isBlank()) return
            queuedAssistantToolText =
                if (queuedAssistantToolText.isNullOrBlank()) {
                    text
                } else {
                    queuedAssistantToolText + "\n" + text
                }
        }

        fun queueToolUses(textContent: String, toolUses: JSONArray) {
            appendQueuedAssistantToolText(textContent)
            for (i in 0 until toolUses.length()) {
                val sourceToolUse = toolUses.optJSONObject(i) ?: continue
                val toolUse = JSONObject(sourceToolUse.toString())
                val toolUseId = generatedToolUseId(nextToolUseOrdinal++)
                toolUse.put("id", toolUseId)
                queuedToolUses.put(toolUse)
                queuedOpenToolUses.add(
                    StructuredToolCallBridge.OpenToolCall(
                        toolUseId,
                        // Claude returns the proxy envelope as the call name but tool execution
                        // reports the concrete package tool; pairing must use that same concrete name.
                        StructuredToolCallBridge.toolCallName(sourceToolUse)
                    )
                )
            }
        }

        fun emitQueuedToolUsesIfNeeded() {
            if (queuedToolUses.length() == 0) return

            val contentArray = JSONArray()
            if (!queuedAssistantToolText.isNullOrBlank()) {
                appendContentBlocks(contentArray, buildContentArray(queuedAssistantToolText!!))
            }
            for (i in 0 until queuedToolUses.length()) {
                contentArray.put(queuedToolUses.getJSONObject(i))
            }

            messagesArray.put(
                JSONObject().apply {
                    put("role", "assistant")
                    put("content", contentArray)
                }
            )

            openToolUses.addAll(queuedOpenToolUses)
            queuedAssistantToolText = null
            queuedToolUses = JSONArray()
            queuedOpenToolUses.clear()
        }

        fun appendUnmatchedOpenToolUses(target: JSONArray, reason: String): Boolean {
            emitQueuedToolUsesIfNeeded()
            if (openToolUses.isEmpty()) return false

            AppLogger.w(
                "AIService",
                "发现未匹配的tool_use，按工具结果未匹配处理: count=${openToolUses.size}, reason=$reason"
            )
            for (openToolUse in openToolUses) {
                target.put(
                    JSONObject().apply {
                        put("type", "tool_result")
                        put("tool_use_id", openToolUse.id)
                        put(
                            "content",
                            StructuredToolCallBridge.unmatchedToolResultContent(
                                reason,
                                openToolUse.matchingName
                            )
                        )
                    }
                )
            }
            openToolUses.clear()
            return true
        }

        fun flushOpenToolUsesAsUnmatched(reason: String) {
            val contentArray = JSONArray()
            if (!appendUnmatchedOpenToolUses(contentArray, reason)) return
            messagesArray.put(
                JSONObject().apply {
                    put("role", "user")
                    put("content", contentArray)
                }
            )
        }

        for (turn in historyWithoutSystem) {
            val rawContent =
                if (!preserveThinkInHistory && turn.kind == PromptTurnKind.ASSISTANT) {
                    ChatUtils.removeThinkingContent(turn.content)
                } else {
                    turn.content
                }
            val content = ChatUtils.stripOpenAiResponsesProtocolMarkup(rawContent)

            if (enableToolCall) {
                when (turn.kind) {
                    PromptTurnKind.SYSTEM -> Unit

                    PromptTurnKind.ASSISTANT -> {
                        val (textContent, toolUses) = tools.parseXmlToolCalls(content)
                        if (toolUses != null && toolUses.length() > 0) {
                            if (openToolUses.isNotEmpty()) {
                                flushOpenToolUsesAsUnmatched("assistant_tool_use_before_result")
                            }
                            queueToolUses(textContent, toolUses)
                        } else {
                            flushOpenToolUsesAsUnmatched("assistant_boundary")
                            messagesArray.put(
                                JSONObject().apply {
                                    put("role", "assistant")
                                    put("content", buildContentArray(content))
                                }
                            )
                        }
                    }

                    PromptTurnKind.TOOL_CALL -> {
                        val (textContent, toolUses) = tools.parseXmlToolCalls(content)
                        if (toolUses != null && toolUses.length() > 0) {
                            if (openToolUses.isNotEmpty()) {
                                flushOpenToolUsesAsUnmatched("typed_tool_use_before_result")
                            }
                            queueToolUses(textContent, toolUses)
                        } else {
                            flushOpenToolUsesAsUnmatched("typed_tool_call_without_payload")
                            messagesArray.put(
                                JSONObject().apply {
                                    put("role", "assistant")
                                    put("content", buildContentArray(content))
                                }
                            )
                        }
                    }

                    PromptTurnKind.USER,
                    PromptTurnKind.SUMMARY -> {
                        val contentArray = JSONArray()
                        appendUnmatchedOpenToolUses(contentArray, "user_boundary")
                        appendContentBlocks(
                            contentArray,
                            buildContentArray(
                                content,
                                allowEmptyArray = contentArray.length() > 0,
                                imageNotice = imageNotice,
                            )
                        )
                        messagesArray.put(
                            JSONObject().apply {
                                put("role", "user")
                                put("content", contentArray)
                            }
                        )
                    }

                    PromptTurnKind.TOOL_RESULT -> {
                        emitQueuedToolUsesIfNeeded()
                        val (textContent, toolResults) = tools.parseXmlToolResults(content)
                        val resultsList = toolResults ?: emptyList()

                        if (resultsList.isNotEmpty() && openToolUses.isNotEmpty()) {
                            val contentArray = JSONArray()
                            val useOrder = openToolUses.mapIndexed { i, c -> c.id to i }.toMap()
                            val matchedCalls =
                                StructuredToolCallBridge.consumeMatchingToolCalls(
                                    openToolUses,
                                    resultsList.map { it.first }
                                ).sortedBy { matchedCall ->
                                    useOrder[matchedCall.call.id] ?: Int.MAX_VALUE
                                }
                            matchedCalls.forEach { matchedCall ->
                                val resultContent = resultsList[matchedCall.resultIndex].second
                                contentArray.put(
                                    JSONObject().apply {
                                        put("type", "tool_result")
                                        put("tool_use_id", matchedCall.call.id)
                                        put("content", nonEmptyContentText(resultContent))
                                    }
                                )
                                AppLogger.d(
                                    "AIService",
                                    "历史XML→ClaudeToolResult: ID=${matchedCall.call.id}, content length=${resultContent.length}"
                                )
                            }

                            if (matchedCalls.size < resultsList.size) {
                                AppLogger.w(
                                    "AIService",
                                    "发现未匹配的tool_result: ${resultsList.size - matchedCalls.size}"
                                )
                            }

                            appendUnmatchedOpenToolUses(contentArray, "tool_result_partial_batch")

                            if (textContent.isNotEmpty()) {
                                appendContentBlocks(contentArray, buildContentArray(textContent))
                            }

                            messagesArray.put(
                                JSONObject().apply {
                                    put("role", "user")
                                    put("content", contentArray)
                                }
                            )
                        } else {
                            val contentArray = JSONArray()
                            appendUnmatchedOpenToolUses(contentArray, "tool_result_without_structured_match")
                            if (textContent.isNotEmpty()) {
                                appendContentBlocks(contentArray, buildContentArray(textContent))
                            }
                            if (contentArray.length() > 0) {
                                messagesArray.put(
                                    JSONObject().apply {
                                        put("role", "user")
                                        put("content", contentArray)
                                    }
                                )
                            }
                        }
                    }
                }
            } else {
                val claudeRole =
                    when (turn.kind) {
                        PromptTurnKind.ASSISTANT,
                        PromptTurnKind.TOOL_CALL -> "assistant"
                        else -> "user"
                    }
                val contentArray = buildContentArray(
                    content,
                    imageNotice = if (StructuredToolCallBridge.carriesUserAttachments(turn)) imageNotice else null,
                )
                val messageObject = JSONObject()
                messageObject.put("role", claudeRole)
                messageObject.put("content", contentArray)
                messagesArray.put(messageObject)
            }
        }

        flushOpenToolUsesAsUnmatched("history_end")

        return ClaudeSerializedHistory(
            messagesArray = messagesArray,
            systemBlocks = systemBlocks
        )
    }

    /**
     * 构建Claude的消息体和计算Token的核心逻辑
     */
    fun buildMessagesAndCountTokens(
            chatHistory: List<PromptTurn>,
            preserveThinkInHistory: Boolean,
            tools: JSONArray? = null,
            imageNotice: (() -> String)? = null,
    ): Triple<JSONArray, JSONArray?, Long> {
        val serializedHistory = buildSerializedHistory(chatHistory, preserveThinkInHistory, imageNotice)
        val breakpointsApplied =
            applyStableCacheBreakpoints(
                tools = tools,
                systemBlocks = serializedHistory.systemBlocks,
                messagesArray = serializedHistory.messagesArray
            )
        val toolsJson = tools?.takeIf { it.length() > 0 }?.toString()
        val comparableHistory =
            buildComparableHistory(
                systemBlocks = serializedHistory.systemBlocks,
                messagesArray = serializedHistory.messagesArray
            )
        val tokenCount =
            tokenCacheManager.calculateInputTokens(
                comparableHistory,
                toolsJson
            )
        AppLogger.d("AIService", "Claude显式缓存断点已应用: count=$breakpointsApplied")
        return Triple(
            serializedHistory.messagesArray,
            serializedHistory.systemBlocks,
            tokenCount
        )
    }

    suspend fun calculateInputTokens(
            chatHistory: List<PromptTurn>,
            availableTools: List<ToolPrompt>?
    ): Long {
        val serializedHistory = buildSerializedHistory(chatHistory, preserveThinkInHistory = false)
        val tools =
            if (enableToolCall && availableTools != null && availableTools.isNotEmpty()) {
                this.tools.buildToolDefinitionsForClaude(availableTools).takeIf { it.length() > 0 }
            } else {
                null
            }
        applyStableCacheBreakpoints(
            tools = tools,
            systemBlocks = serializedHistory.systemBlocks,
            messagesArray = serializedHistory.messagesArray
        )
        val toolsJson = tools?.toString()
        val comparableHistory =
            buildComparableHistory(
                systemBlocks = serializedHistory.systemBlocks,
                messagesArray = serializedHistory.messagesArray
            )
        return tokenCacheManager.calculateInputTokens(
            comparableHistory,
            toolsJson,
            updateState = false
        )
    }
}
