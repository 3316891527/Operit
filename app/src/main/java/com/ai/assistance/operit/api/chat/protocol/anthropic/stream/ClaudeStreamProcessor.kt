package com.ai.assistance.operit.api.chat.protocol.anthropic.stream

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.error.ProviderResponseErrors
import com.ai.assistance.operit.api.chat.error.RequestFailureCode
import com.ai.assistance.operit.api.chat.error.RequestFailureException
import com.ai.assistance.operit.api.chat.error.ResponseJson
import com.ai.assistance.operit.api.chat.keypool.FirstTokenWatchdog
import com.ai.assistance.operit.api.chat.request.ProviderCallState
import com.ai.assistance.operit.core.chat.context.ChatUtils
import com.ai.assistance.operit.core.chat.context.TokenCacheManager
import com.ai.assistance.operit.core.chat.protocol.ChatMarkupRegex
import com.ai.assistance.operit.core.chat.protocol.StreamingJsonXmlConverter
import com.ai.assistance.operit.core.chat.protocol.ThinkingMarkup
import com.ai.assistance.operit.util.exceptions.UserCancellationException
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.*
import okhttp3.Response
import org.json.JSONObject

internal class ClaudeStreamProcessor(
    val calls: ProviderCallState,
    val tokenCacheManager: TokenCacheManager,
    val enableToolCall: Boolean,
    val markOutputLimitHook: (String) -> Unit,
) {
    private val usageReporter = ClaudeUsageReporter(tokenCacheManager)

    private fun markOutputLimit(reason: String) =
        markOutputLimitHook(reason)

    suspend fun processResponse(
        context: Context,
        response: Response,
        stream: Boolean,
        enableThinking: Boolean,
        currentAttempt: Int,
        watchdog: FirstTokenWatchdog,
        receivedContent: StringBuilder,
        onTokensUpdated: suspend (Long, Long, Long) -> Unit,
        onUsageReported: (suspend (com.ai.assistance.operit.data.stats.ProviderUsageSnapshot, Int) -> Unit)?,
        emit: suspend (String) -> Unit,
    ): Boolean {
        var streamCompletionConfirmed = !stream
        AppLogger.d("AIService", "连接成功，等待响应...")
        val responseBody = response.body ?: throw RequestFailureException(RequestFailureCode.RESPONSE_BODY_MISSING, context.getString(R.string.provider_error_response_empty))

        val contentType = response.header("Content-Type") ?: ""
        AppLogger.d(
            "AIService",
            "Claude响应状态: code=${response.code}, contentType=$contentType"
        )

        val preview = runCatching { response.peekBody(4096).string() }.getOrNull().orEmpty()
        val previewTrim = preview.trimStart()
        val looksLikeJson = previewTrim.startsWith("{") || previewTrim.startsWith("[")
        val looksLikeSse = previewTrim.startsWith("data:") || preview.contains("\ndata:")
        val isEventStream = contentType.contains("event-stream", ignoreCase = true)
        AppLogger.d(
            "AIService",
            "Claude响应格式检测: looksLikeJson=$looksLikeJson, looksLikeSse=$looksLikeSse, isEventStream=$isEventStream"
        )

        suspend fun processOpenAiCompatibleJsonLines(responseText: String) {
            for (jsonLine in responseText.lineSequence()) {
                val line = jsonLine.trim()
                if (!line.startsWith("{")) continue
                val jsonResponse = runCatching { JSONObject(line) }.getOrNull() ?: continue
                val choices = jsonResponse.optJSONArray("choices")
                val first = choices?.optJSONObject(0)
                val delta = first?.optJSONObject("delta")
                val content = delta?.optString("content", "").orEmpty()
                if (content.isNotEmpty()) {
                    tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(content))
                    onTokensUpdated(
                        tokenCacheManager.totalInputTokenCount,
                        tokenCacheManager.cachedInputTokenCount,
                        tokenCacheManager.outputTokenCount,
                    )
                    if (content.isNotEmpty()) watchdog.markFirstToken()
                    emit(content)
                    receivedContent.append(content)
                }
                val finishReason =
                    if (first != null && first.has("finish_reason") && !first.isNull("finish_reason")) {
                        first.optString("finish_reason", "").trim()
                    } else {
                        ""
                    }
                if (
                    finishReason.isNotEmpty() &&
                        !finishReason.equals("null", ignoreCase = true) &&
                        !finishReason.equals("none", ignoreCase = true)
                ) {
                    markOutputLimit(finishReason)
                    streamCompletionConfirmed = true
                }
                usageReporter.applyAnthropicUsage(
                    usage = jsonResponse.optJSONObject("usage"),
                    onTokensUpdated = onTokensUpdated,
                    source = "openai_compatible_jsonl",
                    overwriteOutputTokens = true,
                    onUsageReported = onUsageReported,
                    attemptNumber = currentAttempt,
                    completeSnapshot = true,
                    openAiCompatible = true,
                )
            }
        }

        if (stream && !looksLikeSse && looksLikeJson) {
            val responseText = responseBody.string().trim()
            val jsonLines =
                responseText
                    .lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toList()
            if (
                jsonLines.size > 1 &&
                    jsonLines.all { line -> runCatching { JSONObject(line) }.isSuccess }
            ) {
                processOpenAiCompatibleJsonLines(responseText)
                return streamCompletionConfirmed
            }
            val json = ProviderResponseErrors.check("claude", ResponseJson.parseObject(responseText, streaming = false))
            val resultText = parseAnthropicNonStreaming(json, enableThinking).ifBlank { parseOpenAiNonStreaming(json) }
            if (resultText.isNotBlank()) {
                emit(resultText)
                receivedContent.append(resultText)
                tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(resultText))
            }
            val usageApplied = usageReporter.applyAnthropicUsage(
                usage = json.optJSONObject("usage"),
                onTokensUpdated = onTokensUpdated,
                source = "non_streaming_json",
                overwriteOutputTokens = true,
                onUsageReported = onUsageReported,
                attemptNumber = currentAttempt,
                completeSnapshot = true,
                openAiCompatible = json.has("choices"),
            )
            if (resultText.isBlank() && !usageApplied) {
                throw RequestFailureException(RequestFailureCode.RESPONSE_SHAPE_INVALID, context.getString(R.string.provider_error_parsing_failed))
            }
            if (resultText.isNotBlank() && !usageApplied) {
                onTokensUpdated(
                    tokenCacheManager.totalInputTokenCount,
                    tokenCacheManager.cachedInputTokenCount,
                    tokenCacheManager.outputTokenCount
                )
            }
            if (shouldPropagateClaudeCancellation(calls.isManuallyCancelled)) {
                throw UserCancellationException(
                    context.getString(R.string.openai_error_request_cancelled)
                )
            }
            streamCompletionConfirmed = true
            return streamCompletionConfirmed
        }

        if (!stream) {
            val responseText = responseBody.string().trim()
            val json = ProviderResponseErrors.check("claude", ResponseJson.parseObject(responseText, streaming = false))
            val resultText = parseAnthropicNonStreaming(json, enableThinking).ifBlank { parseOpenAiNonStreaming(json) }
            if (resultText.isNotBlank()) {
                emit(resultText)
                receivedContent.append(resultText)
                tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(resultText))
            }
            val usageApplied = usageReporter.applyAnthropicUsage(
                usage = json.optJSONObject("usage"),
                onTokensUpdated = onTokensUpdated,
                source = "non_streaming_response",
                overwriteOutputTokens = true,
                onUsageReported = onUsageReported,
                attemptNumber = currentAttempt,
                completeSnapshot = true,
                openAiCompatible = json.has("choices"),
            )
            if (resultText.isNotBlank() && !usageApplied) {
                onTokensUpdated(
                    tokenCacheManager.totalInputTokenCount,
                    tokenCacheManager.cachedInputTokenCount,
                    tokenCacheManager.outputTokenCount
                )
            }
            return streamCompletionConfirmed
        }

        val reader = responseBody.charStream().buffered()
        var currentToolParser: StreamingJsonXmlConverter? = null
        var currentToolTagName: String? = null
        var isInToolCall = false
        var isInThinkingBlock = false
        var thinkingToken: String? = null
        var emittedAny = false
        val nonSseJsonLinesBuffer = StringBuilder()

        while (true) {
            val rawLine = reader.readLine() ?: break
            val line = rawLine.trim()
            if (calls.activeCall?.isCanceled() == true) {
                AppLogger.d("AIService", "流式传输已被取消，提前退出处理")
                break
            }
            if (!line.startsWith("data:")) {
                // 某些兼容端点可能直接返回 JSON/JSONL（不带 SSE 的 data: 前缀）
                if ((line.startsWith("{") || line.startsWith("[")) &&
                    nonSseJsonLinesBuffer.length < 2_000_000
                ) {
                    nonSseJsonLinesBuffer.append(line).append('\n')
                }
                continue
            }
            val data = line.substringAfter("data:").trimStart()
            if (data == "[DONE]") {
                streamCompletionConfirmed = true
                break
            }
            if (data.isBlank()) continue

            val jsonResponse = ProviderResponseErrors.check("claude", ResponseJson.parseObject(data, streaming = true))
            val type = jsonResponse.optString("type", "")

            // OpenAI-style chunk (no `type`)
            if (type.isBlank()) {
                val choices = jsonResponse.optJSONArray("choices")
                val first = choices?.optJSONObject(0)
                val delta = first?.optJSONObject("delta")
                val content = delta?.optString("content", "").orEmpty()
                if (content.isNotEmpty()) {
                    emittedAny = true
                    tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(content))
                    onTokensUpdated(
                        tokenCacheManager.totalInputTokenCount,
                        tokenCacheManager.cachedInputTokenCount,
                        tokenCacheManager.outputTokenCount
                    )
                    if (content.isNotEmpty()) watchdog.markFirstToken()
                    emit(content)
                    receivedContent.append(content)
                }
                val finishReason =
                    if (first != null && first.has("finish_reason") && !first.isNull("finish_reason")) {
                        first.optString("finish_reason", "").trim()
                    } else {
                        ""
                    }
                if (
                    finishReason.isNotEmpty() &&
                        !finishReason.equals("null", ignoreCase = true) &&
                        !finishReason.equals("none", ignoreCase = true)
                ) {
                    markOutputLimit(finishReason)
                    streamCompletionConfirmed = true
                }
                usageReporter.applyAnthropicUsage(
                    usage = jsonResponse.optJSONObject("usage"),
                    onTokensUpdated = onTokensUpdated,
                    source = "openai_compatible_streaming",
                    overwriteOutputTokens = true,
                    onUsageReported = onUsageReported,
                    attemptNumber = currentAttempt,
                    completeSnapshot = true,
                    openAiCompatible = true,
                )
                continue
            }

            when (type) {
                "ping" -> {
                }
                "message_start" -> {
                    usageReporter.applyAnthropicUsage(
                        usage = jsonResponse.optJSONObject("message")?.optJSONObject("usage"),
                        onTokensUpdated = onTokensUpdated,
                        source = "message_start",
                        overwriteOutputTokens = false,
                        onUsageReported = onUsageReported,
                        attemptNumber = currentAttempt
                    )
                }
                "content_block_start" -> {
                    val contentBlock = jsonResponse.optJSONObject("content_block")
                    if (contentBlock != null) {
                        when (contentBlock.optString("type")) {
                            "tool_use" -> {
                                if (enableToolCall) {
                                    val toolName = contentBlock.optString("name", "")
                                    if (toolName.isNotEmpty()) {
                                        val toolTagName = ChatMarkupRegex.generateRandomToolTagName()
                                        currentToolTagName = toolTagName
                                        val toolStartTag = "\n<$toolTagName name=\"$toolName\">"
                                        emittedAny = true
                                        emit(toolStartTag)
                                        receivedContent.append(toolStartTag)

                                        currentToolParser = StreamingJsonXmlConverter()
                                        isInToolCall = true

                                        val input = contentBlock.optJSONObject("input")
                                        if (input != null) {
                                            val events = currentToolParser!!.feed(input.toString())
                                            events.forEach { event ->
                                                when (event) {
                                                    is StreamingJsonXmlConverter.Event.Tag -> {
                                                        emit(event.text)
                                                        receivedContent.append(event.text)
                                                    }
                                                    is StreamingJsonXmlConverter.Event.Content -> {
                                                        emit(event.text)
                                                        receivedContent.append(event.text)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            // 与请求中的思考开关保持一致，防止未请求的思考内容漏到界面。
                            "thinking" -> if (enableThinking) {
                                val token = ThinkingMarkup.newToken()
                                thinkingToken = token
                                val thinkingStartTag = "\n" + ThinkingMarkup.openTag(token)
                                emittedAny = true
                                emit(thinkingStartTag)
                                receivedContent.append(thinkingStartTag)
                                isInThinkingBlock = true

                                val initialThinking = contentBlock.optString("thinking", "")
                                if (initialThinking.isNotEmpty()) {
                                    tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(initialThinking))
                                    onTokensUpdated(
                                        tokenCacheManager.totalInputTokenCount,
                                        tokenCacheManager.cachedInputTokenCount,
                                        tokenCacheManager.outputTokenCount
                                    )
                                    emit(initialThinking)
                                    receivedContent.append(initialThinking)
                                }
                            }
                            "redacted_thinking" -> {
                            }
                        }
                    }
                }
                "content_block_delta" -> {
                    val delta = jsonResponse.optJSONObject("delta")
                    if (delta != null) {
                        val deltaType = delta.optString("type", "")
                        if (deltaType == "text_delta" || delta.has("text")) {
                            val content = delta.optString("text", "")
                            if (content.isNotEmpty()) {
                                emittedAny = true
                                tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(content))
                                onTokensUpdated(
                                    tokenCacheManager.totalInputTokenCount,
                                    tokenCacheManager.cachedInputTokenCount,
                                    tokenCacheManager.outputTokenCount
                                )
                                emit(content)
                                receivedContent.append(content)
                            }
                        } else if (isInThinkingBlock && (deltaType == "thinking_delta" || delta.has("thinking"))) {
                            val thinking = delta.optString("thinking", "")
                            if (thinking.isNotEmpty()) {
                                emittedAny = true
                                tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(thinking))
                                onTokensUpdated(
                                    tokenCacheManager.totalInputTokenCount,
                                    tokenCacheManager.cachedInputTokenCount,
                                    tokenCacheManager.outputTokenCount
                                )
                                emit(thinking)
                                receivedContent.append(thinking)
                            }
                        } else if (enableToolCall && isInToolCall && currentToolParser != null && deltaType == "input_json_delta") {
                            val partialJson = delta.optString("partial_json", "")
                            if (partialJson.isNotEmpty()) {
                                val events = currentToolParser!!.feed(partialJson)
                                events.forEach { event ->
                                    when (event) {
                                        is StreamingJsonXmlConverter.Event.Tag -> {
                                            emit(event.text)
                                            receivedContent.append(event.text)
                                        }
                                        is StreamingJsonXmlConverter.Event.Content -> {
                                            emit(event.text)
                                            receivedContent.append(event.text)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                "content_block_stop" -> {
                    if (isInToolCall && currentToolParser != null) {
                        val events = currentToolParser!!.flush()
                        events.forEach { event ->
                            when (event) {
                                is StreamingJsonXmlConverter.Event.Tag -> {
                                    emit(event.text)
                                    receivedContent.append(event.text)
                                }
                                is StreamingJsonXmlConverter.Event.Content -> {
                                    emit(event.text)
                                    receivedContent.append(event.text)
                                }
                            }
                        }
                        val toolTagName =
                            requireNotNull(currentToolTagName) { "Missing Claude tool XML tag name" }
                        val toolEndTag = "\n</$toolTagName>\n"
                        emit(toolEndTag)
                        receivedContent.append(toolEndTag)

                        isInToolCall = false
                        currentToolParser = null
                        currentToolTagName = null
                    } else if (isInThinkingBlock) {
                        val thinkingEndTag = ThinkingMarkup.closeTag(requireNotNull(thinkingToken)) + "\n"
                        emit(thinkingEndTag)
                        receivedContent.append(thinkingEndTag)
                        isInThinkingBlock = false
                        thinkingToken = null
                        kotlin.coroutines.coroutineContext[com.ai.assistance.operit.core.chat.SamplingInterrupt]?.checkpoint()
                    }
                }
                "message_delta" -> {
                    markOutputLimit(
                        jsonResponse.optJSONObject("delta")
                            ?.optString("stop_reason", "")
                            .orEmpty()
                    )
                    usageReporter.applyAnthropicUsage(
                        usage = jsonResponse.optJSONObject("usage"),
                        onTokensUpdated = onTokensUpdated,
                        source = "message_delta",
                        overwriteOutputTokens = true,
                        onUsageReported = onUsageReported,
                        attemptNumber = currentAttempt,
                    )
                }
                "message_stop" -> {
                    if (isInToolCall && currentToolParser != null) {
                        val events = currentToolParser!!.flush()
                        events.forEach { event ->
                            when (event) {
                                is StreamingJsonXmlConverter.Event.Tag -> {
                                    emit(event.text)
                                    receivedContent.append(event.text)
                                }
                                is StreamingJsonXmlConverter.Event.Content -> {
                                    emit(event.text)
                                    receivedContent.append(event.text)
                                }
                            }
                        }
                        val toolTagName =
                            requireNotNull(currentToolTagName) { "Missing Claude tool XML tag name" }
                        val toolEndTag = "\n</$toolTagName>\n"
                        emit(toolEndTag)
                        receivedContent.append(toolEndTag)
                        isInToolCall = false
                        currentToolParser = null
                        currentToolTagName = null
                    }
                    if (isInThinkingBlock) {
                        val thinkingEndTag = ThinkingMarkup.closeTag(requireNotNull(thinkingToken)) + "\n"
                        emit(thinkingEndTag)
                        receivedContent.append(thinkingEndTag)
                        isInThinkingBlock = false
                        thinkingToken = null
                    }
                    streamCompletionConfirmed = true
                    break
                }
            }
        }

        if (shouldPropagateClaudeCancellation(calls.isManuallyCancelled)) {
            throw UserCancellationException(
                context.getString(R.string.openai_error_request_cancelled)
            )
        }

        if (!emittedAny && nonSseJsonLinesBuffer.isNotBlank()) {
            val buffered = nonSseJsonLinesBuffer.toString().trim()
            AppLogger.w(
                "AIService",
                "Claude流式返回疑似JSON/JSONL(无data:前缀)，尝试回退解析。preview=${buffered.take(200)}"
            )

            // 先尝试整体当成一个JSON对象解析
            val wholeJson = runCatching { JSONObject(buffered) }.getOrNull()
            if (wholeJson != null) {
                val resultText = parseAnthropicNonStreaming(wholeJson, enableThinking)
                    .ifBlank { parseOpenAiNonStreaming(wholeJson) }
                if (resultText.isNotBlank()) {
                    emittedAny = true
                    emit(resultText)
                    receivedContent.append(resultText)
                    tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(resultText))
                }
                val usageApplied = usageReporter.applyAnthropicUsage(
                    usage = wholeJson.optJSONObject("usage"),
                    onTokensUpdated = onTokensUpdated,
                    source = "buffered_json_fallback",
                    overwriteOutputTokens = true,
                    onUsageReported = onUsageReported,
                    attemptNumber = currentAttempt,
                    completeSnapshot = true,
                    openAiCompatible = wholeJson.has("choices"),
                )
                if (resultText.isNotBlank() && !usageApplied) {
                    onTokensUpdated(
                        tokenCacheManager.totalInputTokenCount,
                        tokenCacheManager.cachedInputTokenCount,
                        tokenCacheManager.outputTokenCount
                    )
                }
                if (resultText.isBlank() && !usageApplied) {
                    throw RequestFailureException(RequestFailureCode.RESPONSE_SHAPE_INVALID, context.getString(R.string.provider_error_parsing_failed))
                }
                streamCompletionConfirmed = true
            } else {
                // 再尝试逐行解析（JSONL），优先支持 OpenAI-style delta
                for (jsonLine in buffered.lineSequence()) {
                    val t = jsonLine.trim()
                    if (!t.startsWith("{")) continue
                    val obj = runCatching { JSONObject(t) }.getOrNull() ?: continue
                    val choices = obj.optJSONArray("choices")
                    val first = choices?.optJSONObject(0)
                    val delta = first?.optJSONObject("delta")
                    val content = delta?.optString("content", "").orEmpty()
                    if (content.isNotBlank()) {
                        emittedAny = true
                        tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(content))
                        onTokensUpdated(
                            tokenCacheManager.totalInputTokenCount,
                            tokenCacheManager.cachedInputTokenCount,
                            tokenCacheManager.outputTokenCount
                        )
                        emit(content)
                        receivedContent.append(content)
                    }
                    val finishReason =
                        if (first != null && first.has("finish_reason") && !first.isNull("finish_reason")) {
                            first.optString("finish_reason", "").trim()
                        } else {
                            ""
                        }
                    if (
                        finishReason.isNotEmpty() &&
                            !finishReason.equals("null", ignoreCase = true) &&
                            !finishReason.equals("none", ignoreCase = true)
                    ) {
                        markOutputLimit(finishReason)
                        streamCompletionConfirmed = true
                    }
                    usageReporter.applyAnthropicUsage(
                        usage = obj.optJSONObject("usage"),
                        onTokensUpdated = onTokensUpdated,
                        source = "openai_compatible_jsonl",
                        overwriteOutputTokens = true,
                        onUsageReported = onUsageReported,
                        attemptNumber = currentAttempt,
                        completeSnapshot = true,
                        openAiCompatible = true,
                    )
                }
            }
        }

        if (!emittedAny && previewTrim.isNotEmpty() && looksLikeJson) {
            AppLogger.w("AIService", "Claude流式响应未解析到任何内容，可能不是SSE，preview=${previewTrim.take(200)}")
        }
        return streamCompletionConfirmed
    }

    private fun parseAnthropicNonStreaming(jsonResponse: JSONObject, enableThinking: Boolean): String {
        markOutputLimit(jsonResponse.optString("stop_reason", ""))
        val content = jsonResponse.optJSONArray("content") ?: return ""
        if (content.length() <= 0) return ""
        val fullText = StringBuilder()
        for (i in 0 until content.length()) {
            val block = content.optJSONObject(i) ?: continue
            when (block.optString("type")) {
                "text" -> {
                    val text = block.optString("text", "")
                    if (text.isNotEmpty()) fullText.append(text)
                }
                // 思考关闭时忽略提供商仍然返回的思考块，避免它进入可见消息。
                "thinking" -> if (enableThinking) {
                    val thinking = block.optString("thinking", "")
                    if (thinking.isNotEmpty()) {
                        fullText.append("\n")
                        fullText.append(ThinkingMarkup.wrap(thinking))
                        fullText.append("\n")
                    }
                }
                "redacted_thinking" -> {
                }
                "tool_use" -> {
                    if (enableToolCall) {
                        val toolName = block.optString("name", "")
                        if (toolName.isNotEmpty()) {
                            val toolTagName = ChatMarkupRegex.generateRandomToolTagName()
                            fullText.append("\n<$toolTagName name=\"$toolName\">")
                            val input = block.optJSONObject("input")
                            if (input != null) {
                                val converter = StreamingJsonXmlConverter()
                                val events = converter.feed(input.toString())
                                events.forEach { event ->
                                    when (event) {
                                        is StreamingJsonXmlConverter.Event.Tag -> fullText.append(event.text)
                                        is StreamingJsonXmlConverter.Event.Content -> fullText.append(event.text)
                                    }
                                }
                                val flushEvents = converter.flush()
                                flushEvents.forEach { event ->
                                    when (event) {
                                        is StreamingJsonXmlConverter.Event.Tag -> fullText.append(event.text)
                                        is StreamingJsonXmlConverter.Event.Content -> fullText.append(event.text)
                                    }
                                }
                            }
                            fullText.append("\n</$toolTagName>\n")
                        }
                    }
                }
            }
        }
        return fullText.toString()
    }

    private fun parseOpenAiNonStreaming(jsonResponse: JSONObject): String {
        val choices = jsonResponse.optJSONArray("choices") ?: return ""
        if (choices.length() <= 0) return ""
        val first = choices.optJSONObject(0) ?: return ""
        markOutputLimit(first.optString("finish_reason", ""))
        val messageObj = first.optJSONObject("message")
        return messageObj?.optString("content", "") ?: ""
    }

}
