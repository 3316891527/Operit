package com.ai.assistance.operit.core.tools.system.shell

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.SequenceInputStream
import java.util.Enumeration

internal const val DEFAULT_TOOL_SHELL_OUTPUT_LIMIT_BYTES = 256 * 1024
private const val SHELL_OUTPUT_CHUNK_BYTES = 8 * 1024

/** 按需分块捕获输出。超限时按调用方要求保留尾部或丢弃整个结果。 */
internal class ShellOutputBuffer(
    private val limit: Int,
    private val keepTailOnOverflow: Boolean = true,
) {
    init {
        require(limit > 0)
    }

    private val chunks = mutableListOf<ByteArray>()
    private var size = 0
    private var writeOffset = 0
    var truncated = false
        private set

    fun append(buffer: ByteArray, count: Int) {
        if (truncated && !keepTailOnOverflow) return
        val room = limit - size
        if (count > room) {
            truncated = true
            if (!keepTailOnOverflow) {
                // 调用方需要完整结果，超限后只排空管道，立即释放已捕获的数据。
                releaseChunks()
                return
            }
        }
        var remaining = minOf(count, limit)
        var readOffset = count - remaining
        size += minOf(room, remaining)
        while (remaining > 0) {
            val chunkIndex = writeOffset / SHELL_OUTPUT_CHUNK_BYTES
            val chunkOffset = writeOffset % SHELL_OUTPUT_CHUNK_BYTES
            if (chunkIndex == chunks.size) {
                chunks.add(ByteArray(minOf(SHELL_OUTPUT_CHUNK_BYTES, limit - writeOffset)))
            }
            val chunk = chunks[chunkIndex]
            val length = minOf(remaining, chunk.size - chunkOffset)
            buffer.copyInto(chunk, chunkOffset, readOffset, readOffset + length)
            remaining -= length
            readOffset += length
            writeOffset += length
            if (writeOffset == limit) writeOffset = 0
        }
    }

    /** 限制保留量后仍要消费到 EOF，否则写端可能阻塞在满管道上。 */
    fun drain(input: InputStream, checkActive: () -> Unit) {
        val chunk = ByteArray(SHELL_OUTPUT_CHUNK_BYTES)
        while (true) {
            checkActive()
            val count = input.read(chunk)
            if (count < 0) return
            append(chunk, count)
        }
    }

    /** 生成一次结果并释放原始字节；读取器连续解码跨块的 UTF-8 字符。 */
    fun takeText(trimEnd: Boolean = true): String {
        if (size == 0) return ""
        val streams = takeOrderedStreams()
        val parts = ArrayDeque<String>(streams.size)
        val input = SequenceInputStream(object : Enumeration<ByteArrayInputStream> {
            override fun hasMoreElements(): Boolean = streams.isNotEmpty()
            override fun nextElement(): ByteArrayInputStream = streams.removeFirst()
        })
        input.reader(Charsets.UTF_8).use { reader ->
            val decoded = CharArray(SHELL_OUTPUT_CHUNK_BYTES)
            while (true) {
                val count = reader.read(decoded)
                if (count < 0) break
                parts.addLast(String(decoded, 0, count))
            }
        }
        if (trimEnd) {
            while (parts.isNotEmpty()) {
                val last = parts.removeLast()
                val trimmed = last.trimEnd()
                if (trimmed.isNotEmpty()) {
                    parts.addLast(trimmed)
                    break
                }
            }
        }
        if (truncated) {
            val notice = "[Shell output truncated; showing last $limit bytes]\n"
            parts.addFirst(notice)
        }
        if (parts.size == 1) return parts.first()
        // 读取过程中逐块释放原始字节，拼接时只保留解码后的文本片段。
        return java.lang.String.join("", parts)
    }

    private fun takeOrderedStreams(): ArrayDeque<ByteArrayInputStream> {
        val streams = ArrayDeque<ByteArrayInputStream>(chunks.size)
        var offset = if (size == limit) writeOffset else 0
        var remaining = size
        var skipContinuation = truncated
        while (remaining > 0) {
            val chunk = chunks[offset / SHELL_OUTPUT_CHUNK_BYTES]
            val chunkOffset = offset % SHELL_OUTPUT_CHUNK_BYTES
            val length = minOf(remaining, chunk.size - chunkOffset)
            val end = chunkOffset + length
            var start = chunkOffset
            if (skipContinuation) {
                // 截断后的首字节可能落在 UTF-8 字符中间。
                while (start < end && (chunk[start].toInt() and 0xC0) == 0x80) start++
            }
            if (start < end) {
                streams.addLast(ByteArrayInputStream(chunk, start, end - start))
                skipContinuation = false
            }
            remaining -= length
            offset += length
            if (offset == limit) offset = 0
        }
        releaseChunks()
        return streams
    }

    private fun releaseChunks() {
        chunks.clear()
        size = 0
        writeOffset = 0
    }
}
