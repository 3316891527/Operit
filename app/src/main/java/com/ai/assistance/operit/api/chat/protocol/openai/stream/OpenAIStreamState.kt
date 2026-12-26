package com.ai.assistance.operit.api.chat.protocol.openai.stream

import com.ai.assistance.operit.api.chat.error.RequestFailureTrace
import com.ai.assistance.operit.core.chat.context.ChatUtils
import com.ai.assistance.operit.core.chat.context.TokenCacheManager
import com.ai.assistance.operit.core.chat.protocol.ChatMarkupRegex
import com.ai.assistance.operit.core.chat.protocol.StreamingJsonXmlConverter
import com.ai.assistance.operit.core.chat.protocol.ThinkingMarkup
import com.ai.assistance.operit.util.stream.MutableSharedStream
import com.ai.assistance.operit.util.stream.TextStreamEvent
import com.ai.assistance.operit.util.stream.TextStreamEventType
import java.io.ByteArrayOutputStream
import org.json.JSONObject

internal data class ImageBufferState(
    val bytes: ByteArrayOutputStream = ByteArrayOutputStream(),
    var mimeType: String = "image/png"
)

/**
 * 字符串非空且非"null"检查
 */
internal fun String.isProtocolText() = this.isNotEmpty() && this != "null"

/**
 * Tool Call流式输出状态管理
 */
internal data class ToolCallState(
    val emitted: MutableMap<Int, Boolean> = mutableMapOf(),
    val nameEmitted: MutableMap<Int, Boolean> = mutableMapOf(),
    val parser: MutableMap<Int, StreamingJsonXmlConverter> = mutableMapOf(),
    val closed: MutableMap<Int, Boolean> = mutableMapOf(),
    val fedLength: MutableMap<Int, Int> = mutableMapOf(),
    val tagNames: MutableMap<Int, String> = mutableMapOf()
) {
    fun getParser(index: Int) = parser.getOrPut(index) { StreamingJsonXmlConverter() }

    fun getTagName(index: Int) =
        tagNames.getOrPut(index) { ChatMarkupRegex.generateRandomToolTagName() }

    fun clear() {
        emitted.clear()
        nameEmitted.clear()
        parser.clear()
        closed.clear()
        fedLength.clear()
        tagNames.clear()
    }
}

/**
 * 流式内容发送辅助类
 */
internal class StreamEmitter(
    private val tokenCacheManager: TokenCacheManager,
    private val receivedContent: StringBuilder,
    private val emit: suspend (String) -> Unit,
    private val eventChannel: com.ai.assistance.operit.util.stream.MutableSharedStream<TextStreamEvent>,
    private val onTokensUpdated: suspend (Long, Long, Long) -> Unit,
    private val onFirstOutput: () -> Unit = {}
) {
    private val savepointLengths = mutableMapOf<String, Int>()
    var failureTrace: RequestFailureTrace? = null

    private fun markFirstOutputIfNeeded() {
        // 思考标签会先写入缓冲，不能把缓冲为空当成还没收到输出。
        onFirstOutput()
    }
    private val savepointRawOffsets = mutableMapOf<String, Int>()

    private var discardedTotal = 0

    suspend fun emitContent(content: String) {
        if (content.isProtocolText()) emitParsedContent(content)
    }

    private suspend fun emitParsedContent(content: String) {
        markFirstOutputIfNeeded()
        failureTrace?.let { it.outputCharsParsed = (it.outputCharsParsed ?: 0L) + content.length }
        emit(content)
        receivedContent.append(content)
        tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(content))
        onTokensUpdated(
            tokenCacheManager.totalInputTokenCount,
            tokenCacheManager.cachedInputTokenCount,
            tokenCacheManager.outputTokenCount
        )
    }

    suspend fun emitThinkContent(thinkContent: String) {
        if (thinkContent.isProtocolText()) {
            markFirstOutputIfNeeded()
            failureTrace?.let { it.outputCharsParsed = (it.outputCharsParsed ?: 0L) + thinkContent.length }
            val wrapped = ThinkingMarkup.wrap(thinkContent)
            emit(wrapped)
            receivedContent.append(wrapped)
            tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(thinkContent))
            onTokensUpdated(
                tokenCacheManager.totalInputTokenCount,
                tokenCacheManager.cachedInputTokenCount,
                tokenCacheManager.outputTokenCount
            )
        }
    }

    suspend fun emitTag(tag: String) {
        emit(tag)
        receivedContent.append(tag)
    }

    /**
     * Provider protocol metadata must occupy its own line so the XML splitter does not
     * interpret it as ordinary response text when it follows content or tool arguments.
     */
    suspend fun emitMetadataTag(tag: String) {
        emitTag("\n")
        emitTag(tag)
        emitTag("\n")
    }

    suspend fun emitSavepoint(id: String) {
        val rawOffset = receivedContent.length + discardedTotal
        savepointLengths[id] = receivedContent.length
        savepointRawOffsets[id] = rawOffset
        eventChannel.emit(
            TextStreamEvent(
                eventType = TextStreamEventType.SAVEPOINT,
                id = id,
                contentLength = rawOffset
            )
        )
    }

    fun getSavepointLength(id: String): Int? = savepointLengths[id]

    suspend fun emitRollback(id: String): Boolean {
        val retainedLength = savepointLengths[id] ?: return false
        val rawOffset = savepointRawOffsets[id] ?: return false
        val discardedLength = (receivedContent.length - retainedLength).coerceAtLeast(0)
        if (discardedLength > 0) {
            receivedContent.setLength(retainedLength)
            discardedTotal += discardedLength
        }
        savepointRawOffsets[id] = rawOffset + discardedLength
        eventChannel.emit(
            TextStreamEvent(
                eventType = TextStreamEventType.ROLLBACK,
                id = id,
                contentLength = rawOffset,
                discardedLength = discardedLength
            )
        )
        return true
    }

    /**
     * 处理 StreamingJsonXmlConverter 事件，转换为 XML 输出
     */
    suspend fun handleJsonEvents(events: List<StreamingJsonXmlConverter.Event>) {
        for (event in events) {
            when (event) {
                is StreamingJsonXmlConverter.Event.Tag -> emitTag(event.text)
                // 这里是已解析的参数正文，分块恰好为 null 时同样属于命令或 JSON，不能按响应空值丢弃。
                is StreamingJsonXmlConverter.Event.Content -> emitParsedContent(event.text)
            }
        }
    }
}

/**
 * 流式响应处理状态
 */
internal data class StreamingState(
    var chunkCount: Int = 0,
    var lastLogTime: Long = System.currentTimeMillis(),
    var isInReasoningMode: Boolean = false,
    var thinkingToken: String? = null,
    var hasEmittedThinkStart: Boolean = false,
    var hasEmittedRegularContent: Boolean = false,
    var reasoningObserved: Boolean = false,
    var isFirstResponse: Boolean = true,
    var streamCompletionConfirmed: Boolean = false,
    val accumulatedToolCalls: MutableMap<Int, JSONObject> = mutableMapOf(),
    val toolCallState: ToolCallState = ToolCallState(),
    var emittingToolIndex: Int? = null,
    val completedToolCalls: MutableSet<Int> = mutableSetOf(),
    val imageBuffers: MutableMap<Int, ImageBufferState> = mutableMapOf(),
    val emittedResponsesReasoningTextKeys: MutableSet<String> = mutableSetOf(),
    val responsesWebSearchItems: MutableMap<Int, JSONObject> = linkedMapOf(),
    val emittedResponsesWebSearchKeys: MutableSet<String> = mutableSetOf(),
    val emittedResponsesOutputItemMetadataKeys: MutableSet<String> = mutableSetOf(),
    val responsesOutputTextBuffers: MutableMap<Int, StringBuilder> = linkedMapOf(),
    val responsesMessageItems: MutableMap<Int, JSONObject> = linkedMapOf(),
    val responsesLiveEmittedOutputIndexes: MutableSet<Int> = mutableSetOf()
)
