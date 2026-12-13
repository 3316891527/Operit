package com.ai.assistance.operit.api.chat.protocol.gemini.content

import com.ai.assistance.operit.api.chat.protocol.StructuredToolCallBridge
import com.ai.assistance.operit.api.chat.protocol.gemini.GEMINI_TAG
import com.ai.assistance.operit.api.chat.protocol.gemini.buildGeminiFunctionCallPart
import com.ai.assistance.operit.api.chat.protocol.gemini.logDebug
import com.ai.assistance.operit.api.chat.protocol.gemini.media.buildPartsArray
import com.ai.assistance.operit.api.chat.protocol.gemini.tool.buildToolDefinitionsForGemini
import com.ai.assistance.operit.core.chat.context.ChatUtils
import com.ai.assistance.operit.core.chat.context.TokenCacheManager
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.core.chat.protocol.ChatMarkupRegex
import com.ai.assistance.operit.core.chat.protocol.ToolCallMarkup
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.toolmarkup.ToolResultMarkup
import org.json.JSONArray
import org.json.JSONObject

internal class GeminiContentSerializer(
    private val enableGoogleSearch: Boolean,
    private val enableToolCall: Boolean,
    private val tokenCacheManager: TokenCacheManager,
) {
    suspend fun calculateInputTokens(
            chatHistory: List<PromptTurn>,
            availableTools: List<ToolPrompt>?
    ): Long {
        // 构建工具定义的JSON字符串
        val toolsJson = buildToolsJson(availableTools)
        val comparableHistory =
            ChatUtils.stripGeminiThoughtSignatureMeta(
                chatHistory.map { turn ->
                    val comparableRole =
                        when (turn.kind) {
                            PromptTurnKind.SYSTEM -> "system"
                            PromptTurnKind.USER -> "user"
                            PromptTurnKind.ASSISTANT -> "assistant"
                            PromptTurnKind.TOOL_CALL -> "tool_call"
                            PromptTurnKind.TOOL_RESULT -> "tool_result"
                            PromptTurnKind.SUMMARY -> "summary"
                        }
                    val rawComparableContent =
                        if (turn.kind == PromptTurnKind.ASSISTANT) {
                            ChatUtils.removeThinkingContent(turn.content)
                        } else {
                            turn.content
                        }
                    val comparableContent =
                        ChatUtils.stripOpenAiResponsesProtocolMarkup(rawComparableContent)
                    comparableRole to comparableContent
                }
            )
        return tokenCacheManager.calculateInputTokens(
            comparableHistory,
            toolsJson,
            updateState = false
        )
    }

    /**
     * 构建工具定义的JSON字符串，用于token计算
     */
    fun buildToolsJson(availableTools: List<ToolPrompt>?): String? {
        if (!enableToolCall || availableTools == null || availableTools.isEmpty()) {
            return if (enableGoogleSearch) {
                // 只有 Google Search
                JSONArray().apply {
                    put(JSONObject().apply {
                        put("googleSearch", JSONObject())
                    })
                }.toString()
            } else {
                null
            }
        }

        val tools = JSONArray()

        // 添加 Function Calling 工具
        val functionDeclarations = buildToolDefinitionsForGemini(availableTools)
        if (functionDeclarations.length() > 0) {
            tools.put(JSONObject().apply {
                put("function_declarations", functionDeclarations)
            })
        }

        // 添加 Google Search grounding 工具（如果启用）
        if (enableGoogleSearch) {
            tools.put(JSONObject().apply {
                put("googleSearch", JSONObject())
            })
        }

        return if (tools.length() > 0) tools.toString() else null
    }

    private data class GeminiFunctionCallPayload(
        val textContent: String,
        val functionCalls: List<JSONObject>,
        val thoughtSignature: String?
    )

    /**
     * 解析XML格式的tool调用，转换为Gemini FunctionCall格式
     * @return 文本内容、functionCall对象列表、以及挂在Part级别的thought signature
     */
    private fun parseXmlToolCalls(content: String): GeminiFunctionCallPayload {
        if (!enableToolCall) {
            return GeminiFunctionCallPayload(
                textContent = content,
                functionCalls = emptyList(),
                thoughtSignature = null
            )
        }

        val thoughtSignaturePayload = extractGeminiThoughtSignaturePayload(content)
        val sanitizedContent = thoughtSignaturePayload.contentWithoutMeta
        val matches = ToolCallMarkup.findCalls(sanitizedContent)

        if (matches.isEmpty()) {
            return GeminiFunctionCallPayload(
                textContent = sanitizedContent,
                functionCalls = emptyList(),
                thoughtSignature = null
            )
        }

        val functionCalls =
            matches.map { match ->
                val toolName = match.groupValues[2]
                val toolBody = match.groupValues[3]
                val args = StructuredToolCallBridge.parseXmlToolParameters(toolName, toolBody)

                AppLogger.d(GEMINI_TAG, "XML→GeminiFunctionCall: $toolName")
                JSONObject().apply {
                    put("name", toolName)
                    put("args", args)
                }
            }

        val textContent = ToolCallMarkup.removeCalls(sanitizedContent, matches).trim()

        return GeminiFunctionCallPayload(
            textContent = textContent,
            functionCalls = functionCalls,
            thoughtSignature = thoughtSignaturePayload.thoughtSignature
        )
    }

    /**
     * 解析XML格式的tool_result，转换为Gemini FunctionResponse格式
     * @return Pair<文本内容, functionResponse对象列表>
     */
    private fun parseXmlToolResults(content: String): Pair<String, List<JSONObject>?> {
        if (!enableToolCall) return Pair(content, null)

        val matches = ChatMarkupRegex.toolResultWithNameAnyPattern.findAll(content)

        if (!matches.any()) {
            return Pair(content, null)
        }

        val functionResponses = mutableListOf<JSONObject>()
        var textContent = content

        matches.forEach { match ->
            val toolName = match.groupValues[2]
            val fullContent = match.groupValues[3].trim()
            val resultContent = ToolResultMarkup.contentFromBody(fullContent).trim()

            // 构建functionResponse对象（Gemini格式）
            val functionResponse = JSONObject().apply {
                put("name", toolName)
                put("response", JSONObject().apply {
                    put("result", resultContent)
                })
            }

            functionResponses.add(functionResponse)
            AppLogger.d(GEMINI_TAG, "解析Gemini functionResponse: $toolName, content length=${resultContent.length}")

            textContent = textContent.replace(match.value, "").trim()
        }

        return Pair(textContent, functionResponses)
    }

    fun buildContentsAndCountTokens(
            chatHistory: List<PromptTurn>,
            toolsJson: String? = null,
            preserveThinkInHistory: Boolean = false
    ): Pair<Pair<JSONArray, JSONObject?>, Long> {
        val contentsArray = JSONArray()
        var systemInstruction: JSONObject? = null

        val providerReadyHistory =
            StructuredToolCallBridge.compileHistoryForProvider(
                chatHistory,
                useToolCall = enableToolCall
            )

        // 使用TokenCacheManager计算token数量
        val sanitizedHistoryForTokenCount =
            ChatUtils.stripGeminiThoughtSignatureMeta(
                providerReadyHistory.map { turn ->
                    val comparableRole =
                        when (turn.kind) {
                            PromptTurnKind.SYSTEM -> "system"
                            PromptTurnKind.USER -> "user"
                            PromptTurnKind.ASSISTANT -> "assistant"
                            PromptTurnKind.TOOL_CALL -> "tool_call"
                            PromptTurnKind.TOOL_RESULT -> "tool_result"
                            PromptTurnKind.SUMMARY -> "summary"
                        }
                    val rawComparableContent =
                        if (!preserveThinkInHistory && turn.kind == PromptTurnKind.ASSISTANT) {
                            ChatUtils.removeThinkingContent(turn.content)
                        } else {
                            turn.content
                        }
                    val comparableContent =
                        ChatUtils.stripOpenAiResponsesProtocolMarkup(rawComparableContent)
                    comparableRole to comparableContent
                }
            )
        val tokenCount = tokenCacheManager.calculateInputTokens(
            sanitizedHistoryForTokenCount,
            toolsJson
        )

        val effectiveHistory = providerReadyHistory

        // Find and process system message first
        val systemMessages = effectiveHistory.filter { it.kind == PromptTurnKind.SYSTEM }
        if (systemMessages.isNotEmpty()) {
            val systemTexts =
                systemMessages
                    .map { turn -> ChatUtils.stripOpenAiResponsesProtocolMarkup(turn.content) }
                    .filter { text -> text.isNotBlank() }
            // 空白系统提示同样会生成无效文本 Part，因此不写入请求。
            if (systemTexts.isNotEmpty()) {
                val systemContent = systemTexts.joinToString("\n\n")
                logDebug("发现系统消息: ${systemContent.take(50)}...")

                systemInstruction = JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", systemContent) })
                    })
                }
            }
        }

        // Process the rest of the history
        val historyWithoutSystem = effectiveHistory.filter { it.kind != PromptTurnKind.SYSTEM }
        var queuedAssistantToolText: String? = null
        var queuedAssistantThoughtSignature: String? = null
        val queuedFunctionCalls = mutableListOf<JSONObject>()
        val openFunctionCalls = mutableListOf<StructuredToolCallBridge.OpenToolCall>()

        fun appendParts(target: JSONArray, parts: JSONArray) {
            for (index in 0 until parts.length()) {
                target.put(parts.get(index))
            }
        }

        /** 仅发送至少含一个 Part 的消息，避免纯思考或失效媒体产生空 parts。 */
        fun putContent(role: String, parts: JSONArray) {
            if (parts.length() == 0) {
                logDebug("跳过没有有效 Part 的 Gemini content: role=$role")
                return
            }
            contentsArray.put(
                JSONObject().apply {
                    put("role", role)
                    put("parts", parts)
                }
            )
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

        fun queueFunctionCalls(
            textContent: String,
            functionCalls: List<JSONObject>,
            thoughtSignature: String? = null
        ) {
            appendQueuedAssistantToolText(textContent)
            if (queuedAssistantThoughtSignature == null && !thoughtSignature.isNullOrBlank()) {
                queuedAssistantThoughtSignature = thoughtSignature
            }
            queuedFunctionCalls.addAll(functionCalls)
        }

        fun emitQueuedFunctionCallsIfNeeded() {
            if (queuedFunctionCalls.isEmpty()) return

            val partsArray = JSONArray()
            if (!queuedAssistantToolText.isNullOrBlank()) {
                appendParts(partsArray, buildPartsArray(queuedAssistantToolText!!))
            }
            queuedFunctionCalls.forEachIndexed { index, functionCall ->
                partsArray.put(
                    buildGeminiFunctionCallPart(
                        functionCall = functionCall,
                        thoughtSignature =
                            if (index == 0) queuedAssistantThoughtSignature else null,
                    )
                )
            }

            putContent("model", partsArray)

            queuedFunctionCalls.forEach { functionCall ->
                val functionName = functionCall.optString("name", "").trim()
                openFunctionCalls.add(
                    StructuredToolCallBridge.OpenToolCall(
                        id = functionName,
                        matchingName = StructuredToolCallBridge.toolCallName(functionCall),
                    )
                )
            }
            queuedAssistantToolText = null
            queuedAssistantThoughtSignature = null
            queuedFunctionCalls.clear()
        }

        fun appendUnmatchedOpenFunctionResponses(target: JSONArray, reason: String): Boolean {
            emitQueuedFunctionCallsIfNeeded()
            if (openFunctionCalls.isEmpty()) return false

            logDebug("发现未匹配的Gemini functionCall，按工具结果未匹配处理: count=${openFunctionCalls.size}, reason=$reason")
            openFunctionCalls.forEach { openFunctionCall ->
                target.put(
                    JSONObject().apply {
                        put(
                            "functionResponse",
                            JSONObject().apply {
                                put("name", openFunctionCall.id.ifBlank { "unmatched_function" })
                                put(
                                    "response",
                                    JSONObject().apply {
                                        put(
                                            "result",
                                            StructuredToolCallBridge.unmatchedToolResultContent(
                                                reason,
                                                openFunctionCall.matchingName
                                            )
                                        )
                                    }
                                )
                            }
                        )
                    }
                )
            }
            openFunctionCalls.clear()
            return true
        }

        fun flushOpenFunctionCallsAsUnmatched(reason: String) {
            val partsArray = JSONArray()
            if (!appendUnmatchedOpenFunctionResponses(partsArray, reason)) return
            putContent("user", partsArray)
        }

        for (turn in historyWithoutSystem) {
            val rawContent =
                if (!preserveThinkInHistory && turn.kind == PromptTurnKind.ASSISTANT) {
                    ChatUtils.removeThinkingContent(turn.content)
                } else {
                    turn.content
                }
            val content = ChatUtils.stripOpenAiResponsesProtocolMarkup(rawContent)
            val contentWithoutGeminiMeta = ChatMarkupRegex.removeGeminiThoughtSignatureMeta(content)

            if (enableToolCall) {
                when (turn.kind) {
                    PromptTurnKind.ASSISTANT -> {
                        val functionCallPayload = parseXmlToolCalls(content)
                        if (functionCallPayload.functionCalls.isNotEmpty()) {
                            if (openFunctionCalls.isNotEmpty()) {
                                flushOpenFunctionCallsAsUnmatched("assistant_function_call_before_result")
                            }
                            queueFunctionCalls(
                                functionCallPayload.textContent,
                                functionCallPayload.functionCalls,
                                functionCallPayload.thoughtSignature
                            )
                        } else {
                            flushOpenFunctionCallsAsUnmatched("assistant_boundary")
                            putContent("model", buildPartsArray(contentWithoutGeminiMeta))
                        }
                    }

                    PromptTurnKind.TOOL_CALL -> {
                        val functionCallPayload = parseXmlToolCalls(content)
                        if (functionCallPayload.functionCalls.isNotEmpty()) {
                            if (openFunctionCalls.isNotEmpty()) {
                                flushOpenFunctionCallsAsUnmatched("typed_function_call_before_result")
                            }
                            queueFunctionCalls(
                                functionCallPayload.textContent,
                                functionCallPayload.functionCalls,
                                functionCallPayload.thoughtSignature
                            )
                        } else {
                            flushOpenFunctionCallsAsUnmatched("typed_tool_call_without_payload")
                            putContent("model", buildPartsArray(contentWithoutGeminiMeta))
                        }
                    }

                    PromptTurnKind.USER,
                    PromptTurnKind.SUMMARY -> {
                        val partsArray = JSONArray()
                        appendUnmatchedOpenFunctionResponses(partsArray, "user_boundary")
                        appendParts(partsArray, buildPartsArray(contentWithoutGeminiMeta))
                        putContent("user", partsArray)
                    }

                    PromptTurnKind.TOOL_RESULT -> {
                        emitQueuedFunctionCallsIfNeeded()
                        val (textContent, functionResponses) = parseXmlToolResults(contentWithoutGeminiMeta)
                        val responsesList = functionResponses ?: emptyList()

                        if (responsesList.isNotEmpty() && openFunctionCalls.isNotEmpty()) {
                            val partsArray = JSONArray()
                            val resultNames = responsesList.map { it.optString("name", "") }
                            val matchedCalls =
                                StructuredToolCallBridge.consumeMatchingToolCalls(
                                    openFunctionCalls,
                                    resultNames
                                )
                            matchedCalls.forEach { matchedCall ->
                                val response = JSONObject(responsesList[matchedCall.resultIndex].toString())
                                val pendingName = matchedCall.call.id
                                if (pendingName.isNotBlank()) {
                                    response.put("name", pendingName)
                                }
                                partsArray.put(
                                    JSONObject().apply {
                                        put("functionResponse", response)
                                    }
                                )
                                logDebug("历史XML→GeminiFunctionResponse: ${response.optString("name")}")
                            }

                            if (matchedCalls.size < responsesList.size) {
                                logDebug("发现未匹配的Gemini functionResponse: ${responsesList.size - matchedCalls.size}")
                            }

                            appendUnmatchedOpenFunctionResponses(partsArray, "tool_result_partial_batch")

                            if (textContent.isNotEmpty()) {
                                appendParts(partsArray, buildPartsArray(textContent))
                            }

                            putContent("user", partsArray)
                        } else {
                            val partsArray = JSONArray()
                            appendUnmatchedOpenFunctionResponses(partsArray, "tool_result_without_structured_match")
                            if (textContent.isNotEmpty()) {
                                appendParts(partsArray, buildPartsArray(textContent))
                            }
                            putContent("user", partsArray)
                        }
                    }

                    PromptTurnKind.SYSTEM -> Unit
                }
            } else {
                val geminiRole =
                    when (turn.kind) {
                        PromptTurnKind.ASSISTANT,
                        PromptTurnKind.TOOL_CALL -> "model"
                        else -> "user"
                    }
                putContent(geminiRole, buildPartsArray(contentWithoutGeminiMeta))
            }
        }

        flushOpenFunctionCallsAsUnmatched("history_end")

        return Pair(Pair(contentsArray, systemInstruction), tokenCount)
    }
}
