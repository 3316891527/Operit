package com.ai.assistance.operit.api.chat.protocol.openai.message

import android.content.Context
import com.ai.assistance.operit.api.chat.protocol.StructuredToolCallBridge
import com.ai.assistance.operit.api.chat.protocol.openai.media.OpenAIMediaEncoder
import com.ai.assistance.operit.api.chat.protocol.openai.tool.OpenAIToolCodec
import com.ai.assistance.operit.core.chat.context.ChatUtils
import com.ai.assistance.operit.core.chat.context.TokenCacheManager
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.util.logging.AppLogger
import org.json.JSONArray
import org.json.JSONObject

internal class OpenAIMessageSerializer(
    private val useResponsesApi: Boolean,
    private val tokenCacheManager: TokenCacheManager,
    private val parseXmlToolCallsHook: (String) -> Pair<String, JSONArray?>,
    private val media: OpenAIMediaEncoder,
) {
    fun comparableRoleForTurn(turn: PromptTurn): String {
        return when (turn.kind) {
            PromptTurnKind.SYSTEM -> "system"
            PromptTurnKind.USER -> "user"
            PromptTurnKind.ASSISTANT -> "assistant"
            PromptTurnKind.TOOL_CALL -> "tool_call"
            PromptTurnKind.TOOL_RESULT -> "tool_result"
            PromptTurnKind.SUMMARY -> "summary"
        }
    }

    fun providerRoleForTurn(turn: PromptTurn): String {
        return when (turn.kind) {
            PromptTurnKind.SYSTEM -> "system"
            PromptTurnKind.USER,
            PromptTurnKind.SUMMARY,
            PromptTurnKind.TOOL_RESULT -> "user"
            PromptTurnKind.ASSISTANT,
            PromptTurnKind.TOOL_CALL -> "assistant"
        }
    }

    fun comparableContentForTurn(
        turn: PromptTurn,
        preserveThinkInHistory: Boolean
    ): String {
        return if (!preserveThinkInHistory && turn.kind == PromptTurnKind.ASSISTANT) {
            ChatUtils.removeThinkingContent(turn.content)
        } else {
            turn.content
        }
    }

    fun buildComparableHistory(
        chatHistory: List<PromptTurn>,
        preserveThinkInHistory: Boolean
    ): List<Pair<String, String>> {
        return chatHistory.map { turn ->
            comparableRoleForTurn(turn) to comparableContentForTurn(turn, preserveThinkInHistory)
        }
    }

    fun buildEffectiveHistory(
        chatHistory: List<PromptTurn>
    ): List<PromptTurn> {
        return chatHistory
    }

    fun prepareHistoryForProvider(
        chatHistory: List<PromptTurn>,
        useToolCall: Boolean
    ): List<PromptTurn> {
        return StructuredToolCallBridge.compileHistoryForProvider(
            buildEffectiveHistory(chatHistory),
            useToolCall = useToolCall
        )
    }

    fun generatedToolCallId(ordinal: Int): String {
        return generatedShortToolCallId("tool_call:$ordinal", ordinal)
    }

    fun calculateAndStoreInputTokens(
        providerReadyHistory: List<PromptTurn>,
        toolsJson: String? = null,
        preserveThinkInHistory: Boolean = false
    ): Long {
        val comparableHistory = buildComparableHistory(providerReadyHistory, preserveThinkInHistory)
        return tokenCacheManager.calculateInputTokens(comparableHistory, toolsJson)
    }

    fun generatedShortToolCallId(seed: String, ordinal: Int): String =
        OpenAIToolCodec.generatedShortToolCallId(seed, ordinal)

    fun wrapPackageToolCallsWithProxy(toolCalls: JSONArray): JSONArray =
        StructuredToolCallBridge.wrapPackageToolCallsWithProxy(toolCalls, logTag = "AIService")

    /**
     * 解析XML格式的tool调用，转换为OpenAI Tool Call格式
     * @return Pair<文本内容, tool_calls数组>
     */
    /**
     * 解析XML格式的tool_result，转换为OpenAI Tool消息格式
     * @return List<Pair<tool_name, result_content>>，tool_name 用于把结果配回发起它的 tool_call
     */
    fun parseXmlToolResults(content: String): Pair<String, List<Pair<String, String>>?> =
        StructuredToolCallBridge.parseXmlToolResultsPairs(content)


    /**
     * 构建消息列表并计算token（核心逻辑）
     * @param message 用户消息
     * @param chatHistory 聊天历史
     * @param useToolCall 是否启用Tool Call格式转换（会根据工具可用性动态决定）
     * @param toolsJson 工具定义的JSON字符串，用于token计算
     * @return Pair(消息列表JSONArray, 输入token计数)
     */
    fun buildMessagesAndCountTokens(
        context: Context,
        chatHistory: List<PromptTurn>,
        useToolCall: Boolean = false,
        toolsJson: String? = null,
        preserveThinkInHistory: Boolean = false
    ): Pair<JSONArray, Long> {
        val messagesArray = JSONArray()
        val providerReadyHistory = prepareHistoryForProvider(chatHistory, useToolCall)

        // 使用TokenCacheManager计算token数量（包含工具定义）
        val tokenCount =
            calculateAndStoreInputTokens(
                providerReadyHistory,
                toolsJson,
                preserveThinkInHistory
            )
        val effectiveHistory = providerReadyHistory

        var queuedAssistantToolText: String? = null
        var queuedToolCalls = JSONArray()
        val queuedOpenToolCalls = mutableListOf<StructuredToolCallBridge.OpenToolCall>()
        val openToolCalls = mutableListOf<StructuredToolCallBridge.OpenToolCall>()
        var nextToolCallOrdinal = 0

        fun appendQueuedAssistantToolText(text: String) {
            if (text.isBlank()) return
            queuedAssistantToolText =
                if (queuedAssistantToolText.isNullOrBlank()) {
                    text
                } else {
                    queuedAssistantToolText + "\n" + text
                }
        }

        fun queueToolCalls(textContent: String, toolCalls: JSONArray) {
            appendQueuedAssistantToolText(textContent)
            for (i in 0 until toolCalls.length()) {
                val sourceToolCall = toolCalls.optJSONObject(i) ?: continue
                val toolCall = JSONObject(sourceToolCall.toString())
                val callId = generatedToolCallId(nextToolCallOrdinal++)
                toolCall.put("id", callId)
                queuedToolCalls.put(toolCall)
                queuedOpenToolCalls.add(
                    StructuredToolCallBridge.OpenToolCall(
                        callId,
                        StructuredToolCallBridge.toolCallName(toolCall)
                    )
                )
            }
        }

        fun emitQueuedToolCallsIfNeeded() {
            if (queuedToolCalls.length() == 0) return

            val historyMessage = JSONObject()
            historyMessage.put("role", "assistant")
            val effectiveContent = when {
                !queuedAssistantToolText.isNullOrBlank() -> queuedAssistantToolText
                else -> null
            }
            if (effectiveContent != null) {
                historyMessage.put("content", media.buildContentField(context, effectiveContent, role = "assistant"))
            }
            historyMessage.put("tool_calls", queuedToolCalls)
            messagesArray.put(historyMessage)

            openToolCalls.addAll(queuedOpenToolCalls)
            queuedAssistantToolText = null
            queuedToolCalls = JSONArray()
            queuedOpenToolCalls.clear()
        }

        fun flushOpenToolCallsAsUnmatched(reason: String) {
            emitQueuedToolCallsIfNeeded()
            if (openToolCalls.isEmpty()) return

            AppLogger.w(
                "AIService",
                "发现未匹配的tool_calls，按工具结果未匹配处理: count=${openToolCalls.size}, reason=$reason"
            )
            for (openToolCall in openToolCalls) {
                messagesArray.put(
                    JSONObject().apply {
                        put("role", "tool")
                        put("tool_call_id", openToolCall.id)
                        put(
                            "content",
                            StructuredToolCallBridge.unmatchedToolResultContent(
                                reason,
                                openToolCall.matchingName
                            )
                        )
                    }
                )
            }
            openToolCalls.clear()
        }

        // 添加聊天历史
        if (effectiveHistory.isNotEmpty()) {
            for (turn in effectiveHistory) {
                val content = comparableContentForTurn(turn, preserveThinkInHistory)
                // 当启用Tool Call API时，转换XML格式的工具调用
                if (useToolCall) {
                    when (turn.kind) {
                        PromptTurnKind.SYSTEM -> {
                            flushOpenToolCallsAsUnmatched("system_boundary")
                            messagesArray.put(
                                JSONObject().apply {
                                    put("role", "system")
                                    put("content", media.buildContentField(context, content, role = "system"))
                                }
                            )
                        }

                        PromptTurnKind.USER,
                        PromptTurnKind.SUMMARY -> {
                            flushOpenToolCallsAsUnmatched("user_boundary")
                            messagesArray.put(
                                JSONObject().apply {
                                    put("role", "user")
                                    put("content", media.buildContentField(context, content))
                                }
                            )
                        }

                        PromptTurnKind.ASSISTANT -> {
                            val (textContent, parsedToolCalls) = parseXmlToolCallsHook(content)
                            val toolCalls =
                                if (parsedToolCalls != null) {
                                    wrapPackageToolCallsWithProxy(parsedToolCalls)
                                } else {
                                    null
                                }

                            if (toolCalls != null && toolCalls.length() > 0) {
                                if (openToolCalls.isNotEmpty()) {
                                    flushOpenToolCallsAsUnmatched("assistant_tool_call_before_result")
                                }
                                queueToolCalls(textContent, toolCalls)
                            } else {
                                flushOpenToolCallsAsUnmatched("assistant_boundary")
                                val effectiveContent = if (content.isBlank()) {
                                    AppLogger.d("AIService", "发现空的assistant消息，填充为[空消息]")
                                    "[Empty]"
                                } else {
                                    content
                                }
                                messagesArray.put(
                                    JSONObject().apply {
                                        put("role", "assistant")
                                        put("content", media.buildContentField(context, effectiveContent, role = "assistant"))
                                    }
                                )
                                media.appendReadableImageMessageIfNeeded(
                                    messagesArray,
                                    effectiveContent,
                                    "assistant message"
                                )
                            }
                        }

                        PromptTurnKind.TOOL_CALL -> {
                            val (textContent, parsedToolCalls) = parseXmlToolCallsHook(content)
                            val toolCalls =
                                if (parsedToolCalls != null) {
                                    wrapPackageToolCallsWithProxy(parsedToolCalls)
                                } else {
                                    null
                                }

                            if (toolCalls != null && toolCalls.length() > 0) {
                                if (openToolCalls.isNotEmpty()) {
                                    flushOpenToolCallsAsUnmatched("typed_tool_call_before_result")
                                }
                                queueToolCalls(textContent, toolCalls)
                            } else {
                                flushOpenToolCallsAsUnmatched("typed_tool_call_without_payload")
                                val effectiveContent = if (content.isBlank()) "[Empty]" else content
                                messagesArray.put(
                                    JSONObject().apply {
                                        put("role", "assistant")
                                        put("content", media.buildContentField(context, effectiveContent, role = "assistant"))
                                    }
                                )
                                media.appendReadableImageMessageIfNeeded(
                                    messagesArray,
                                    effectiveContent,
                                    "assistant tool-call message"
                                )
                            }
                        }

                        PromptTurnKind.TOOL_RESULT -> {
                            emitQueuedToolCallsIfNeeded()
                            val (textContent, toolResults) = parseXmlToolResults(content)
                            val resultsList = toolResults ?: emptyList()

                            if (resultsList.isNotEmpty() && openToolCalls.isNotEmpty()) {
                                val readableImageSources = mutableListOf<String>()
                                val matchedCalls =
                                    StructuredToolCallBridge.consumeMatchingToolCalls(
                                        openToolCalls,
                                        resultsList.map { it.first }
                                    )
                                matchedCalls.forEach { matchedCall ->
                                    val resultContent = resultsList[matchedCall.resultIndex].second
                                    readableImageSources.add(resultContent)
                                    messagesArray.put(
                                        JSONObject().apply {
                                            put("role", "tool")
                                            put("tool_call_id", matchedCall.call.id)
                                            put("content", media.buildContentField(context, resultContent, role = "tool"))
                                        }
                                    )
                                }

                                if (matchedCalls.size < resultsList.size) {
                                    AppLogger.w(
                                        "AIService",
                                        "发现未匹配的tool_result: ${resultsList.size - matchedCalls.size}"
                                    )
                                }

                                flushOpenToolCallsAsUnmatched("tool_result_partial_batch")

                                if (!useResponsesApi) {
                                    media.appendReadableImageMessageIfNeeded(
                                        messagesArray,
                                        readableImageSources,
                                        "tool result"
                                    )
                                }

                                if (textContent.isNotEmpty()) {
                                    messagesArray.put(
                                        JSONObject().apply {
                                            put("role", "user")
                                            put("content", media.buildContentField(context, textContent, userAttachments = false))
                                        }
                                    )
                                }
                            } else {
                                flushOpenToolCallsAsUnmatched("tool_result_without_structured_match")
                                if (textContent.isNotEmpty()) {
                                    messagesArray.put(
                                        JSONObject().apply {
                                            put("role", "user")
                                            put("content", media.buildContentField(context, textContent, userAttachments = false))
                                        }
                                    )
                                }
                            }
                        }
                    }
                } else {
                    flushOpenToolCallsAsUnmatched("tool_call_api_disabled")
                    val role = providerRoleForTurn(turn)
                    // 不启用Tool Call API时，保持原样
                    val historyMessage = JSONObject()
                    historyMessage.put("role", role)

                    // 检查assistant角色的空消息
                    val effectiveContent = if (role == "assistant" && content.isBlank()) {
                        AppLogger.d("AIService", "发现空的assistant消息，填充为[空消息]")
                        "[Empty]"
                    } else {
                        content
                    }
                    historyMessage.put(
                    "content",
                    media.buildContentField(context, effectiveContent, role, StructuredToolCallBridge.carriesUserAttachments(turn))
                )
                    messagesArray.put(historyMessage)
                    if (role == "assistant") {
                        media.appendReadableImageMessageIfNeeded(
                            messagesArray,
                            effectiveContent,
                            "assistant message"
                        )
                    }
                }
            }
        }

        flushOpenToolCallsAsUnmatched("history_end")

        return Pair(messagesArray, tokenCount)
    }
}
