package com.ai.assistance.operit.util.stream

import com.ai.assistance.operit.util.markdown.SmartString

/** 使用原始输出坐标删除失败尝试的区间，保证文本和事件先后到达时结果一致。 */
class TextStreamRevisionTracker(initialContent: String = "") {
    private val rawBuffer = SmartString(initialContent)
    private val visibleBuffer = SmartString(initialContent)
    private val revisions = StreamingTextRevisions(visibleBuffer)

    internal val rawContentLength: Int get() = revisions.rawContentLength
    internal fun contentRange(start: Int, end: Int): String = visibleBuffer.substring(start, end)
    internal fun visibleOffsetAt(rawOffset: Int): Int = revisions.visibleOffsetAt(rawOffset)
    fun currentContent(): SmartString = visibleBuffer

    fun append(chunk: String): SmartString {
        rawBuffer.append(chunk)
        revisions.append(chunk)
        return visibleBuffer
    }

    fun savepoint(id: String, contentLength: Int) = revisions.savepoint(id, contentLength)

    fun rollback(id: String, contentLength: Int, discardedLength: Int): SmartString? =
        revisions.rollback(id, contentLength, discardedLength)

    fun replace(content: String) {
        rawBuffer.replace(content)
        revisions.replace(content)
    }

    fun applyEventHistory(events: List<TextStreamEvent>): SmartString {
        revisions.replay(rawBuffer, events)
        return visibleBuffer
    }
}

/** 按序消费修订时只需要原始长度和区间；已丢弃的原文不再驻留。 */
internal class StreamingTextRevisions(val visibleBuffer: SmartString = SmartString()) {
    private val savepoints = linkedMapOf<String, Int>()
    private val discardedRanges = mutableListOf<DiscardedRange>()

    private data class DiscardedRange(val start: Int, val end: Int)

    var rawContentLength: Int = visibleBuffer.length
        private set


    /** 将原始偏移投影到保留文本，重叠的丢弃区间只计算一次。 */
    internal fun visibleOffsetAt(rawOffset: Int): Int {
        val limit = rawOffset.coerceIn(0, rawContentLength)
        var removed = 0
        var consumed = 0
        for (range in discardedRanges) {
            val start = maxOf(consumed, range.start)
            val end = minOf(limit, range.end)
            if (end > start) removed += end - start
            consumed = maxOf(consumed, end)
            if (consumed >= limit) break
        }
        return limit - removed
    }


    /** 未裁剪时沿用上游字符串，尤其不要复制大块协议数据。 */
    fun appendDelta(chunk: String): String {
        val previousLength = visibleBuffer.length
        append(chunk)
        if (visibleBuffer.length - previousLength == chunk.length) return chunk
        return visibleBuffer.substring(previousLength)
    }

    fun append(chunk: String) {
        val start = rawContentLength
        val end = start + chunk.length
        rawContentLength = end
        if (discardedRanges.isEmpty()) {
            visibleBuffer.append(chunk)
            return
        }
        var cursor = start
        for (range in discardedRanges) {
            if (range.end <= cursor) continue
            if (range.start >= end) break
            val retainedEnd = minOf(range.start, end)
            if (retainedEnd > cursor) visibleBuffer.append(chunk.substring(cursor - start, retainedEnd - start))
            cursor = maxOf(cursor, minOf(end, range.end))
        }
        if (cursor < end) visibleBuffer.append(chunk.substring(cursor - start))
    }
    fun savepoint(id: String, contentLength: Int) {
        savepoints[id] = contentLength
    }

    fun rollback(id: String, contentLength: Int, discardedLength: Int): SmartString? {
        if (savepoints[id] == null) return null
        if (discardedLength > 0) {
            // 先按旧区间映射坐标，再登记本次回滚，避免重复删除重叠区间。
            val start = visibleOffsetAt(contentLength)
            val end = visibleOffsetAt(contentLength + discardedLength)
            visibleBuffer.removeRange(start, end)
            discardedRanges += DiscardedRange(contentLength, contentLength + discardedLength)
            discardedRanges.sortBy { it.start }
        }
        savepoints.entries.removeAll { it.value > contentLength }
        return visibleBuffer
    }
    fun replace(content: String) {
        visibleBuffer.replace(content)
        rawContentLength = content.length
        discardedRanges.clear()
        savepoints.entries.removeAll { it.value > content.length }
    }

    /** 只有允许替换整段历史的跟踪器持有原文。 */
    fun replay(rawBuffer: SmartString, events: List<TextStreamEvent>) {
        val previouslyDiscarded = discardedRanges.isNotEmpty()
        discardedRanges.clear()
        savepoints.clear()
        events.forEach { event ->
            when (event.eventType) {
                TextStreamEventType.SAVEPOINT -> savepoint(event.id, event.contentLength)
                TextStreamEventType.ROLLBACK -> if (event.id in savepoints) {
                    if (event.discardedLength > 0) {
                        discardedRanges += DiscardedRange(event.contentLength, event.contentLength + event.discardedLength)
                    }
                    savepoints.entries.removeAll { it.value > event.contentLength }
                }
            }
        }
        discardedRanges.sortBy { it.start }
        if (!previouslyDiscarded && discardedRanges.isEmpty()) return
        val raw = rawBuffer.toString()
        visibleBuffer.clear()
        rawContentLength = 0
        append(raw)
    }
}
