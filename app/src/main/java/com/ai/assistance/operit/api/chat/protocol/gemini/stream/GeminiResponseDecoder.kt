package com.ai.assistance.operit.api.chat.protocol.gemini.stream

import com.ai.assistance.operit.api.chat.runtime.writeOutputImage
import android.content.Context
import android.util.Base64
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.error.ResponseJson
import com.ai.assistance.operit.api.chat.protocol.gemini.GeminiPromptBlockedException
import com.ai.assistance.operit.api.chat.protocol.gemini.content.appendGeminiThoughtSignatureMeta
import com.ai.assistance.operit.api.chat.protocol.gemini.content.optGeminiThoughtSignature
import com.ai.assistance.operit.api.chat.protocol.gemini.logDebug
import com.ai.assistance.operit.api.chat.protocol.gemini.logError
import com.ai.assistance.operit.core.chat.context.ChatUtils
import com.ai.assistance.operit.core.chat.protocol.ChatMarkupRegex
import com.ai.assistance.operit.core.chat.protocol.StreamingJsonXmlConverter
import com.ai.assistance.operit.data.stats.ProviderUsageNormalizer
import java.io.IOException
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

private val terminalFinishReasons =
    setOf(
        "STOP",
        "MAX_TOKENS",
        "SAFETY",
        "RECITATION",
        "LANGUAGE",
        "OTHER",
        "BLOCKLIST",
        "PROHIBITED_CONTENT",
        "SPII",
        "MALFORMED_FUNCTION_CALL",
        "IMAGE_SAFETY",
        "IMAGE_PROHIBITED_CONTENT",
        "IMAGE_OTHER",
        "NO_IMAGE",
        "IMAGE_RECITATION",
        "UNEXPECTED_TOOL_CALL",
        "TOO_MANY_TOOL_CALLS",
        "MISSING_THOUGHT_SIGNATURE",
        "MALFORMED_RESPONSE",
        "ESCALATION",
    )

internal suspend fun GeminiStreamProcessor.extractContentFromJson(
    context: Context,
    json: JSONObject,
    requestId: String,
    onTokensUpdated: suspend (input: Long, cachedInput: Long, output: Long) -> Unit,
    responseState: GeminiResponseState,
    includeThoughtsInOutput: Boolean,
): GeminiContentExtractionResult {
    val contentBuilder = StringBuilder()
    val searchSourcesBuilder = StringBuilder()
    val pendingThoughtSignatures = mutableListOf<String>()
    var usage: com.ai.assistance.operit.data.stats.ProviderUsageSnapshot? = null

    try {
        throwIfGeminiErrorPayload(context, json)

        // 提取实际的token使用数据：必须先于 candidates/content 的提前返回执行，
        // 否则“无 candidates 但带 usageMetadata”的响应（如 prompt 被拦截）会漏记用量。
        var serverUsageApplied = false
        val usageMetadata = json.optJSONObject("usageMetadata")
        if (usageMetadata != null) {
            val promptTokenCount = usageMetadata.optLong("promptTokenCount", 0L)
            val cachedContentTokenCount = usageMetadata.optLong("cachedContentTokenCount", 0L)
            val candidatesTokenCount = usageMetadata.optLong("candidatesTokenCount", 0L)

            val hasServerUsage =
                usageMetadata.has("promptTokenCount") ||
                    usageMetadata.has("cachedContentTokenCount") ||
                    usageMetadata.has("candidatesTokenCount")
            if (hasServerUsage) {
                serverUsageApplied = true
                // 更新实际的token计数
                val actualInputTokens = (promptTokenCount - cachedContentTokenCount).coerceAtLeast(0)
                tokenCacheManager.updateActualTokens(actualInputTokens, cachedContentTokenCount)
                tokenCacheManager.setOutputTokens(candidatesTokenCount)

                logDebug("API实际Token使用: 输入=$actualInputTokens, 缓存=$cachedContentTokenCount, 输出=$candidatesTokenCount")

                // 更新回调，使用实际的token统计
                onTokensUpdated(
                    tokenCacheManager.totalInputTokenCount,
                    tokenCacheManager.cachedInputTokenCount,
                    tokenCacheManager.outputTokenCount
                )
                usage = ProviderUsageNormalizer.gemini(usageMetadata)
            }
        }

        // 提取候选项
        val candidates = json.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            val promptFeedback = json.optJSONObject("promptFeedback")
            if (promptFeedback != null) {
                throw GeminiPromptBlockedException(
                    context.getString(R.string.gemini_error_response_failed, promptFeedback.toString()),
                )
            }
            logDebug("未找到候选项")
            return GeminiContentExtractionResult("", usage)
        }

        // 处理第一个candidate
        val candidate = candidates.getJSONObject(0)
        val finishReason =
            if (candidate.has("finishReason") && !candidate.isNull("finishReason")) {
                candidate.optString("finishReason", "").trim()
            } else {
                ""
            }
        val completionConfirmed =
            finishReason in terminalFinishReasons

        // 提取 Google Search grounding metadata（搜索来源信息）
        if (enableGoogleSearch) {
            val groundingMetadata = candidate.optJSONObject("groundingMetadata")
            if (groundingMetadata != null) {
                // 提取搜索查询
                val webSearchQueries = groundingMetadata.optJSONArray("webSearchQueries")
                if (webSearchQueries != null && webSearchQueries.length() > 0) {
                    searchSourcesBuilder.append("\n<search>\n\n")
                    searchSourcesBuilder.append(context.getString(R.string.gemini_search_sources_title))

                    for (i in 0 until webSearchQueries.length()) {
                        val query = webSearchQueries.optString(i)
                        searchSourcesBuilder.append(context.getString(R.string.gemini_search_query, query))
                        logDebug("搜索查询 [$i]: $query")
                    }

                    // 提取搜索结果的URL来源
                    val groundingSupports = groundingMetadata.optJSONArray("groundingSupports")
                    if (groundingSupports != null && groundingSupports.length() > 0) {
                        searchSourcesBuilder.append(context.getString(R.string.gemini_reference_sources_title))

                        for (i in 0 until groundingSupports.length()) {
                            val support = groundingSupports.getJSONObject(i)
                            val segment = support.optJSONObject("segment")
                            val groundingChunkIndices = support.optJSONArray("groundingChunkIndices")

                            // 如果有chunk indices，提取对应的URL
                            if (groundingChunkIndices != null) {
                                for (j in 0 until groundingChunkIndices.length()) {
                                    val chunkIndex = groundingChunkIndices.getInt(j)
                                    val retrievalMetadata = groundingMetadata.optJSONObject("retrievalMetadata")
                                    if (retrievalMetadata != null) {
                                        val webDynamicRetrievalScore = retrievalMetadata.optDouble("webDynamicRetrievalScore", -1.0)
                                        if (webDynamicRetrievalScore > 0) {
                                            logDebug("搜索动态检索分数: $webDynamicRetrievalScore")
                                        }
                                    }
                                }
                            }
                        }

                        // 提取 grounding chunks（包含URL）
                        val groundingChunks = groundingMetadata.optJSONArray("groundingChunks")
                        if (groundingChunks != null && groundingChunks.length() > 0) {
                            for (i in 0 until groundingChunks.length()) {
                                val chunk = groundingChunks.getJSONObject(i)
                                val web = chunk.optJSONObject("web")
                                if (web != null) {
                                    val uri = web.optString("uri", "")
                                    val title = web.optString("title", "")
                                    if (uri.isNotEmpty()) {
                                        if (title.isNotEmpty()) {
                                            searchSourcesBuilder.append("${i + 1}. [${title}](${uri})\n")
                                        } else {
                                            searchSourcesBuilder.append("${i + 1}. <${uri}>\n")
                                        }
                                        logDebug("搜索来源 [$i]: $title - $uri")
                                    }
                                }
                            }
                        }
                    }

                    searchSourcesBuilder.append("\n</search>\n\n")
                }
            }
        }

        // 检查finish_reason
        if (finishReason.equals("MAX_TOKENS", ignoreCase = true)) {
            calls.outputStoppedByLimit = true
        }
        if (finishReason.isNotEmpty() && finishReason != "STOP") {
            logDebug("收到完成原因: $finishReason")
        }

        // 提取content对象
        val content = candidate.optJSONObject("content")
        if (content == null) {
            logDebug("未找到content对象")
            return GeminiContentExtractionResult("", usage, completionConfirmed)
        }

        // 提取parts数组
        val parts = content.optJSONArray("parts")
        if (parts == null || parts.length() == 0) {
            logDebug("未找到parts数组或为空")
            return GeminiContentExtractionResult("", usage, completionConfirmed)
        }

        // Yield only before a new non-thought part. Previous chunks (including metadata)
        // have been emitted; no function-call arguments from this chunk have been consumed.
        val firstPart = parts.optJSONObject(0)
        if (responseState.isInThinkingMode && firstPart != null &&
            !firstPart.optBoolean("thought", false) &&
            (firstPart.optString("text", "").isNotEmpty() || firstPart.has("functionCall") ||
                firstPart.has("inlineData") || firstPart.has("inline_data"))) {
            kotlin.coroutines.coroutineContext[com.ai.assistance.operit.core.chat.SamplingInterrupt]?.checkpoint()
        }

        // 遍历parts，提取text内容和functionCall
        for (i in 0 until parts.length()) {
            val part = parts.getJSONObject(i)
            val text = part.optString("text", "")
            val isThought = part.optBoolean("thought", false)
            val functionCall = part.optJSONObject("functionCall")

             val inlineData = part.optJSONObject("inline_data") ?: part.optJSONObject("inlineData")
             if (inlineData != null) {
                 val mimeType = inlineData.optString("mime_type", inlineData.optString("mimeType", ""))
                 val b64 = inlineData.optString("data", "")
                 if (mimeType.startsWith("image/", ignoreCase = true) && b64.isNotEmpty()) {
                     if (responseState.isInThinkingMode) {
                         contentBuilder.append(responseState.endThinking())
                     }
                     val bytes = try {
                         Base64.decode(b64, Base64.DEFAULT)
                     } catch (_: Exception) {
                         null
                     }
                     if (bytes != null && bytes.isNotEmpty()) {
                         val uri = writeOutputImage(bytes, mimeType, "gemini_image_$i")
                         if (uri != null) {
                             contentBuilder.append("\n![gemini_image_$i](${uri})\n")
                         }
                     }
                     continue
                 }
             }

            // 处理 functionCall（流式转换为XML）
            if (functionCall != null && enableToolCall) {
                val toolName = functionCall.optString("name", "")
                if (toolName.isNotEmpty()) {
                    // 工具调用必须在思考模式之外，如果当前在思考中，先关闭
                    if (responseState.isInThinkingMode) {
                        contentBuilder.append(responseState.endThinking())
                        logDebug("检测到工具调用，提前结束思考模式")
                    }

                    // 输出工具开始标签
                    val toolTagName = ChatMarkupRegex.generateRandomToolTagName()
                    contentBuilder.append("\n<$toolTagName name=\"$toolName\">")

                    // 使用 StreamingJsonXmlConverter 流式转换参数
                    val args = functionCall.optJSONObject("args")
                    if (args != null) {
                        val converter = StreamingJsonXmlConverter()
                        val argsJson = args.toString()
                        val events = converter.feed(argsJson)
                        events.forEach { event ->
                            when (event) {
                                is StreamingJsonXmlConverter.Event.Tag -> contentBuilder.append(event.text)
                                is StreamingJsonXmlConverter.Event.Content -> contentBuilder.append(event.text)
                            }
                        }
                        // 刷新剩余内容
                        val flushEvents = converter.flush()
                        flushEvents.forEach { event ->
                            when (event) {
                                is StreamingJsonXmlConverter.Event.Tag -> contentBuilder.append(event.text)
                                is StreamingJsonXmlConverter.Event.Content -> contentBuilder.append(event.text)
                            }
                        }
                    }

                    // 输出工具结束标签
                    contentBuilder.append("\n</$toolTagName>\n")
                    logDebug("Gemini FunctionCall流式转XML: $toolName")

                    part.optGeminiThoughtSignature()?.let { signature ->
                        pendingThoughtSignatures.add(signature)
                    }
                }
            }

            if (text.isNotEmpty()) {
                // 处理思考模式状态切换
                if (isThought && includeThoughtsInOutput && !responseState.isInThinkingMode) {
                    // 开始思考模式
                    contentBuilder.append(responseState.beginThinking())
                    logDebug("开始思考模式")
                } else if (!isThought && responseState.isInThinkingMode) {
                    // 结束思考模式
                    contentBuilder.append(responseState.endThinking())
                    logDebug("结束思考模式")
                }

                // A disabled-thinking caller must not receive provider thought text, even if
                // an intermediary ignores includeThoughts=false and sends thought parts anyway.
                if (!isThought || includeThoughtsInOutput) {
                    contentBuilder.append(text)
                }

                if (isThought) {
                    logDebug("提取思考内容，长度=${text.length}")
                } else {
                    logDebug("提取文本，长度=${text.length}")
                }

                // 估算token：本 chunk 已应用服务器累计实际值时不再叠加估算，
                // 否则会在 setOutputTokens 的累计实际值之上重复计数（原实现靠
                // 末尾覆盖避免重复，usage 提取提前后需显式跳过）
                if (!serverUsageApplied) {
                    val tokens = ChatUtils.estimateTokenCount(text)
                    tokenCacheManager.addOutputTokens(tokens)
                    onTokensUpdated(
                            tokenCacheManager.totalInputTokenCount,
                            tokenCacheManager.cachedInputTokenCount,
                            tokenCacheManager.outputTokenCount
                    )
                }
            }
        }

        pendingThoughtSignatures.forEach { signature ->
            appendGeminiThoughtSignatureMeta(contentBuilder, signature)
        }

        // 将搜索来源拼接到内容最前面
        val finalContent = if (searchSourcesBuilder.isNotEmpty()) {
            searchSourcesBuilder.toString() + contentBuilder.toString()
        } else {
            contentBuilder.toString()
        }

        return GeminiContentExtractionResult(finalContent, usage, completionConfirmed)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        logError("提取内容时发生错误: ${e.message}", e)
        throw ResponseJson.schemaFailure(e)
    }
}
