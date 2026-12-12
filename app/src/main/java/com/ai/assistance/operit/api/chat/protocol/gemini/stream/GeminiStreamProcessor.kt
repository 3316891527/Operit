package com.ai.assistance.operit.api.chat.protocol.gemini.stream

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.error.ProviderResponseErrors
import com.ai.assistance.operit.api.chat.error.RequestFailure
import com.ai.assistance.operit.api.chat.error.RequestFailureCode
import com.ai.assistance.operit.api.chat.error.RequestFailureException
import com.ai.assistance.operit.api.chat.error.ResponseJson
import com.ai.assistance.operit.api.chat.protocol.gemini.GEMINI_TAG
import com.ai.assistance.operit.api.chat.protocol.gemini.logDebug
import com.ai.assistance.operit.api.chat.protocol.gemini.logError
import com.ai.assistance.operit.api.chat.request.ProviderCallState
import com.ai.assistance.operit.core.chat.context.TokenCacheManager
import com.ai.assistance.operit.core.chat.protocol.ThinkingMarkup
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.stream.StreamCollector
import java.io.IOException
import kotlinx.coroutines.CancellationException
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

internal class GeminiStreamProcessor(
    val calls: ProviderCallState,
    val enableGoogleSearch: Boolean,
    val enableToolCall: Boolean,
    val tokenCacheManager: TokenCacheManager,
    val unwrapStreamingPayloadHook: (JSONObject) -> JSONObject,
) {
    /** Antigravity 的 SSE 把 Gemini 响应包在 response 里，普通 Gemini 保持原样。 */
    fun unwrapStreamingPayload(json: JSONObject): JSONObject =
        unwrapStreamingPayloadHook(json)

    private fun buildGeminiErrorDetail(error: JSONObject, fallback: String): String {
        val message = error.optString("message", "").trim().ifEmpty { fallback }
        val status = error.opt("status")?.toString()?.trim().orEmpty()
        val code = error.opt("code")?.toString()?.trim().orEmpty()

        if (status.isEmpty() && code.isEmpty()) {
            return message
        }

        return buildString {
            append(message)
            append(" [")
            if (status.isNotEmpty()) {
                append("status=").append(status)
            }
            if (status.isNotEmpty() && code.isNotEmpty()) {
                append(", ")
            }
            if (code.isNotEmpty()) {
                append("code=").append(code)
            }
            append("]")
        }
    }

    fun throwIfGeminiErrorPayload(context: Context, json: JSONObject) {
        val error = json.optJSONObject("error") ?: return
        val detail = buildGeminiErrorDetail(error, context.getString(R.string.gemini_unknown_error))
        val exceptionMessage = context.getString(R.string.gemini_error_response_failed, detail)

        logError("API返回错误: $detail")
        throw ProviderResponseErrors.exception("gemini", error, exceptionMessage)
    }

    /** 处理API流式响应 */
    suspend fun processStreamingResponse(
            context: Context,
            response: Response,
            streamCollector: StreamCollector<String>,
            requestId: String,
            onTokensUpdated: suspend (input: Long, cachedInput: Long, output: Long) -> Unit,
            receivedContent: StringBuilder,
            includeThoughtsInOutput: Boolean,
            onUsageReported: (suspend (com.ai.assistance.operit.data.stats.ProviderUsageSnapshot, attempt: Int) -> Unit)? = null,
            attemptNumber: Int = 1
    ) {
        AppLogger.d(GEMINI_TAG, "开始处理响应流")
        val responseBody = response.body ?: throw RequestFailureException(RequestFailureCode.RESPONSE_BODY_MISSING, context.getString(R.string.gemini_response_empty))
        val reader = responseBody.charStream().buffered()
        val responseState = GeminiResponseState()

        // 注意：不再使用fullContent累积所有内容
        var lineCount = 0
        var dataCount = 0
        var jsonCount = 0
        var contentCount = 0
        var streamCompletionConfirmed = false

        suspend fun reportUsage(usage: com.ai.assistance.operit.data.stats.ProviderUsageSnapshot?) {
            usage?.let { onUsageReported?.invoke(it, attemptNumber) }
        }

        // 恢复JSON累积逻辑，用于处理分段JSON
        val completeJsonBuilder = StringBuilder()
        var isCollectingJson = false
        var jsonDepth = 0
        var jsonStartSymbol = ' ' // 记录JSON是以 { 还是 [ 开始的

        try {
            reader.useLines { lines ->
                lines.forEach { line ->
                    lineCount++
                    // 检查是否已取消
                    if (calls.activeCall?.isCanceled() == true) {
                        return@forEach
                    }

                    // 处理SSE数据
                    if (line.startsWith("data: ")) {
                        val data = line.substring(6).trim()
                        if (data.isEmpty()) return@forEach
                        dataCount++

                        // 跳过结束标记
                        if (data == "[DONE]") {
                            logDebug("收到流结束标记 [DONE]")
                            streamCompletionConfirmed = true
                            return@forEach
                        }

                        try {
                            // 立即解析每个SSE数据行的JSON
                            val json = unwrapStreamingPayload(ResponseJson.parseObject(data, streaming = true))
                            jsonCount++

                            val extraction = extractContentFromJson(
                                context,
                                json,
                                requestId,
                                onTokensUpdated,
                                responseState,
                                includeThoughtsInOutput,
                            )
                            if (extraction.completionConfirmed) {
                                streamCompletionConfirmed = true
                            }
                            val content = extraction.content
                            if (content.isNotEmpty()) {
                                contentCount++
                                logDebug("提取SSE内容，长度: ${content.length}")
                                receivedContent.append(content)

                                // 只发送新增的内容
                                streamCollector.emit(content)
                            }
                            reportUsage(extraction.usage)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: IOException) {
                            throw e
                        } catch (e: Exception) {
                            logError("解析SSE响应数据失败: ${e.message}", e)
                            throw ResponseJson.schemaFailure(e)
                        }
                    } else if (line.trim().isNotEmpty()) {
                        // 处理可能分段的JSON数据
                        val trimmedLine = line.trim()

                        // 检查是否开始收集JSON
                        if (!isCollectingJson &&
                                        (trimmedLine.startsWith("{") || trimmedLine.startsWith("["))
                        ) {
                            isCollectingJson = true
                            jsonDepth = 0
                            completeJsonBuilder.clear()
                            jsonStartSymbol = trimmedLine[0]
                            logDebug("开始收集JSON，起始符号: $jsonStartSymbol")
                        }

                        if (isCollectingJson) {
                            completeJsonBuilder.append(trimmedLine)

                            // 更新JSON深度
                            for (char in trimmedLine) {
                                if (char == '{' || char == '[') jsonDepth++
                                if (char == '}' || char == ']') jsonDepth--
                            }

                            // 尝试作为完整JSON解析
                            val possibleComplete = completeJsonBuilder.toString()
                            try {
                                if (jsonDepth == 0) {
                                    logDebug("尝试解析完整JSON: ${possibleComplete.take(50)}...")
                                    val jsonContent =
                                            if (jsonStartSymbol == '[') {
                                                ResponseJson.parseArray(possibleComplete, streaming = true)
                                            } else {
                                                ResponseJson.parseObject(possibleComplete, streaming = true)
                                            }

                                    // 解析成功，处理内容
                                    logDebug("成功解析完整JSON，长度: ${possibleComplete.length}")

                                    when (jsonContent) {
                                        is JSONArray -> {
                                            // 处理JSON数组
                                            for (i in 0 until jsonContent.length()) {
                                                val jsonObject = jsonContent.optJSONObject(i)
                                                if (jsonObject != null) {
                                                    jsonCount++
                                                    val extraction =
                                                            extractContentFromJson(
                                                                    context,
                                                                    jsonObject,
                                                                    requestId,
                                                                    onTokensUpdated,
                                                                    responseState,
                                                                    includeThoughtsInOutput,
                                                            )
                                                    if (extraction.completionConfirmed) {
                                                        streamCompletionConfirmed = true
                                                    }
                                                    val content = extraction.content
                                                    if (content.isNotEmpty()) {
                                                        contentCount++
                                                        logDebug(
                                                                "从JSON数组[$i]提取内容，长度: ${content.length}"
                                                        )
                                                        receivedContent.append(content)

                                                        // 只发送这个单独对象产生的内容
                                                        streamCollector.emit(content)
                                                    }
                                                    reportUsage(extraction.usage)
                                                }
                                            }
                                        }
                                        is JSONObject -> {
                                            jsonCount++
                                            val extraction =
                                                extractContentFromJson(
                                                    context,
                                                    jsonContent,
                                                    requestId,
                                                    onTokensUpdated,
                                                    responseState,
                                                    includeThoughtsInOutput,
                                                )
                                            if (extraction.completionConfirmed) {
                                                streamCompletionConfirmed = true
                                            }
                                            val content = extraction.content
                                            if (content.isNotEmpty()) {
                                                contentCount++
                                                receivedContent.append(content)
                                                streamCollector.emit(content)
                                            }
                                            reportUsage(extraction.usage)
                                        }
                                    }

                                    // 解析成功后重置收集器
                                    isCollectingJson = false
                                    completeJsonBuilder.clear()
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: IOException) {
                                throw e
                            } catch (e: Exception) {
                                // JSON尚未完整，继续收集
                                if (jsonDepth > 0) {
                                    // 仍在收集，这是预期的
                                    logDebug("继续收集JSON，当前深度: $jsonDepth")
                                } else {
                                    // 深度为0但解析失败，可能是无效JSON
                                    logError("JSON解析失败: ${e.message}", e)
                                    throw ResponseJson.schemaFailure(e)
                                }
                            }
                        }
                    }
                }
            }

            AppLogger.d(GEMINI_TAG, "响应处理完成: 共${lineCount}行, ${jsonCount}个JSON块, 提取${contentCount}个内容块")

            // 检查是否还有未解析完的JSON
            if (isCollectingJson && completeJsonBuilder.isNotEmpty()) {
                try {
                    val finalJson = completeJsonBuilder.toString()
                    AppLogger.d(GEMINI_TAG, "处理最终收集的JSON，长度: ${finalJson.length}")

                    val jsonContent =
                            if (jsonStartSymbol == '[') {
                                ResponseJson.parseArray(finalJson, streaming = true)
                            } else {
                                ResponseJson.parseObject(finalJson, streaming = true)
                            }
                    // 处理内容
                    when (jsonContent) {
                        is JSONArray -> {
                            for (i in 0 until jsonContent.length()) {
                                val jsonObject = jsonContent.optJSONObject(i) ?: continue
                                jsonCount++
                                val extraction = extractContentFromJson(
                                    context,
                                    jsonObject,
                                    requestId,
                                    onTokensUpdated,
                                    responseState,
                                    includeThoughtsInOutput,
                                )
                                if (extraction.completionConfirmed) {
                                    streamCompletionConfirmed = true
                                }
                                val content = extraction.content
                                if (content.isNotEmpty()) {
                                    contentCount++
                                    logDebug("从最终JSON数组[$i]提取内容，长度: ${content.length}")
                                    receivedContent.append(content)
                                    streamCollector.emit(content)
                                }
                                reportUsage(extraction.usage)
                            }
                        }
                        is JSONObject -> {
                            jsonCount++
                            val extraction = extractContentFromJson(
                                context,
                                jsonContent,
                                requestId,
                                onTokensUpdated,
                                responseState,
                                includeThoughtsInOutput,
                            )
                            if (extraction.completionConfirmed) {
                                streamCompletionConfirmed = true
                            }
                            val content = extraction.content
                            if (content.isNotEmpty()) {
                                contentCount++
                                logDebug("从最终JSON对象提取内容，长度: ${content.length}")
                                receivedContent.append(content)
                                streamCollector.emit(content)
                            }
                            reportUsage(extraction.usage)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    throw e
                } catch (e: Exception) {
                    logError("解析最终收集的JSON失败: ${e.message}", e)
                    throw ResponseJson.schemaFailure(e)
                }
            }

            if (!streamCompletionConfirmed) {
                throw RequestFailureException(RequestFailureCode.STREAM_COMPLETION_MISSING, context.getString(R.string.provider_error_network_interrupted))
            }

            // 确保思考模式正确结束
            if (responseState.isInThinkingMode) {
                logDebug("流结束时仍在思考模式，添加结束标签")
                val closingTag = responseState.endThinking()
                receivedContent.append(closingTag)
                streamCollector.emit(closingTag)
            }

            // 确保至少发送一次内容
            if (contentCount == 0) {
                logDebug("未检测到内容，发送空格")
                streamCollector.emit(" ")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("处理响应时发生异常: ${e.message}", e)
            throw RequestFailure.captureFromRequest(ResponseJson.schemaFailure(e), response.request)
        } finally {
            calls.activeCall = null
        }
    }

    /** 处理API非流式响应 */
    suspend fun processNonStreamingResponse(
            context: Context,
            response: Response,
            streamCollector: StreamCollector<String>,
            requestId: String,
            onTokensUpdated: suspend (input: Long, cachedInput: Long, output: Long) -> Unit,
            receivedContent: StringBuilder,
            includeThoughtsInOutput: Boolean,
            onUsageReported: (suspend (com.ai.assistance.operit.data.stats.ProviderUsageSnapshot, attempt: Int) -> Unit)? = null,
            attemptNumber: Int = 1
    ) {
        AppLogger.d(GEMINI_TAG, "开始处理非流式响应")
        val responseBody = response.body ?: throw RequestFailureException(RequestFailureCode.RESPONSE_BODY_MISSING, context.getString(R.string.gemini_response_empty))
        val responseState = GeminiResponseState()

        suspend fun reportUsage(usage: com.ai.assistance.operit.data.stats.ProviderUsageSnapshot?) {
            usage?.let { onUsageReported?.invoke(it, attemptNumber) }
        }

        try {
            val responseText = responseBody.string()
            logDebug("收到完整响应，长度: ${responseText.length}")

            // 解析JSON响应，并通过 unwrapStreamingPayload 解包外层 response（兼容 Antigravity 等提供商）
            val json = unwrapStreamingPayload(ResponseJson.parseObject(responseText, streaming = false))

            // 提取内容
            val extraction = extractContentFromJson(
                context,
                json,
                requestId,
                onTokensUpdated,
                responseState,
                includeThoughtsInOutput,
            )
            val content = extraction.content

            if (content.isNotEmpty()) {
                receivedContent.append(content)

                // 直接发送整个内容块，下游会自己处理
                streamCollector.emit(content)

                logDebug("非流式响应处理完成，总长度: ${content.length}")
            } else {
                logDebug("未检测到内容，发送空格")
                streamCollector.emit(" ")
            }
            reportUsage(extraction.usage)

            // 确保思考模式正确结束
            if (responseState.isInThinkingMode) {
                logDebug("非流式响应结束时仍在思考模式，添加结束标签")
                val closingTag = responseState.endThinking()
                receivedContent.append(closingTag)
                streamCollector.emit(closingTag)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("处理非流式响应时发生异常: ${e.message}", e)
            throw RequestFailure.captureFromRequest(ResponseJson.schemaFailure(e), response.request)
        } finally {
            calls.activeCall = null
        }
    }
}

internal data class GeminiContentExtractionResult(
    val content: String,
    val usage: com.ai.assistance.operit.data.stats.ProviderUsageSnapshot?,
    val completionConfirmed: Boolean = false,
)

/** 思考状态与 token 只属于当前请求，避免并发请求串用结束边界。 */
internal data class GeminiResponseState(
    var isInThinkingMode: Boolean = false,
    var thinkingToken: String? = null,
) {
    fun beginThinking(): String {
        check(!isInThinkingMode)
        val token = ThinkingMarkup.newToken()
        thinkingToken = token
        isInThinkingMode = true
        return ThinkingMarkup.openTag(token)
    }

    fun endThinking(): String {
        val token = requireNotNull(thinkingToken)
        thinkingToken = null
        isInThinkingMode = false
        return ThinkingMarkup.closeTag(token)
    }
}
