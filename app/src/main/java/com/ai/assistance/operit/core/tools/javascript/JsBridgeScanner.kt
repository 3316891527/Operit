package com.ai.assistance.operit.core.tools.javascript

import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.io.StringReader
import java.nio.CharBuffer
import java.nio.channels.Channels
import java.nio.channels.ReadableByteChannel
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import java.util.Scanner

/** 不能抛 IOException：Scanner 会把它当作输入结束，并可能成功返回半个词。 */
internal class ScannerWindowExceeded : IllegalStateException(JsBridgeScanner.LIMIT_MESSAGE)

internal object JsBridgeScanner {
    const val LIMIT_MESSAGE = "Scanner read exceeds the Java bridge memory budget; use smaller records or read in chunks"
    const val LIMIT_RESPONSE = """{"success":false,"message":"$LIMIT_MESSAGE"}"""

    private const val HEAP_RESERVE_BYTES = 8L * 1024 * 1024
    private const val INITIAL_WINDOW_CHARS = 1024
    private const val MAX_WINDOW_CHARS = 4 * 1024 * 1024
    private const val GROWTH_BYTES_PER_CHAR = 8L
    private const val RESULT_BYTES_PER_CHAR = 32L

    private fun availableHeap(): Long {
        val runtime = Runtime.getRuntime()
        return runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
    }

    internal fun windowLimit(availableBytes: Long): Int {
        if (availableBytes <= HEAP_RESERVE_BYTES) return 0
        // 分别为扩容和回传估算目标窗口，系数含最多两倍的容量对齐余量。
        val growth = (availableBytes - HEAP_RESERVE_BYTES) / GROWTH_BYTES_PER_CHAR
        val result = availableBytes / RESULT_BYTES_PER_CHAR
        val target = minOf(growth, result, MAX_WINDOW_CHARS.toLong()).toInt()
        if (target < INITIAL_WINDOW_CHARS) return 0
        // Scanner 只在整块写满后压缩已消费的词。卡在两档之间会让后续短词也无法读取。
        return Integer.highestOneBit(target - 1) shl 1
    }

    fun create(sourceType: Class<*>, args: Array<Any?>): Scanner {
        // 构造器已完成重载匹配。先校验字符集，避免无效编码打开文件后无法关闭。
        val charset = if (args.size == 1) Charset.defaultCharset() else {
            when (val encoding = args[1]) {
                is Charset -> encoding
                is String -> Charset.forName(encoding)
                else -> throw IllegalArgumentException("Scanner charset is required")
            }
        }
        // 同一个对象可能同时实现 Readable 和 ReadableByteChannel，以命中的签名为准。
        val input = requireNotNull(args[0]) { "Scanner source is required" }
        val source = when (sourceType) {
            String::class.java -> StringReader(input as String)
            InputStream::class.java -> InputStreamReader(input as InputStream, charset)
            File::class.java -> Channels.newReader(FileInputStream(input as File).channel, charset.newDecoder(), -1)
            Path::class.java -> InputStreamReader(Files.newInputStream(input as Path), charset)
            ReadableByteChannel::class.java -> Channels.newReader(input as ReadableByteChannel, charset.newDecoder(), -1)
            Readable::class.java -> input as Readable
            else -> throw IllegalArgumentException("Unsupported Scanner source: ${sourceType.name}")
        }
        return Scanner(WindowedSource(source))
    }

    fun canInvoke(name: String, availableBytes: Long = availableHeap()): Boolean {
        // 外部传入的 Scanner 无法更换数据源。只拦截读操作，不妨碍低内存时主动关闭。
        val readsInput = name.startsWith("next") || name.startsWith("hasNext") || name.startsWith("find") ||
            name == "skip" || name == "tokens" || name == "forEachRemaining"
        return !readsInput || windowLimit(availableBytes) > 0
    }

    internal class WindowedSource(
        private val source: Readable,
        private val heap: () -> Long = ::availableHeap,
    ) : Readable, Closeable {
        override fun read(target: CharBuffer): Int {
            // Scanner 写满后才压缩已消费的字符。按当前写入位置计量，而不是累计读取量。
            // 恰好写满时 Scanner 会先扩容再探测 EOF，不能因为新容量较大而拒绝合法的末尾。
            val limit = windowLimit(heap())
            if (limit == 0 || target.position() > limit) throw ScannerWindowExceeded()
            val originalLimit = target.limit()
            // 先让 Scanner 尝试匹配预算内已有的词，确实需要更多输入才探测下一个字符。
            val end = minOf(originalLimit, if (target.position() == limit) limit + 1 else limit)
            val count = if (source is Reader && target.hasArray()) {
                // Reader 默认会为 read(CharBuffer) 再分配等长字符数组，直接写到已有堆缓冲。
                val pos = target.position()
                val n = source.read(target.array(), target.arrayOffset() + pos, end - pos)
                if (n > 0) target.position(pos + n)
                n
            } else {
                target.limit(end)
                try {
                    source.read(target)
                } finally {
                    target.limit(originalLimit)
                }
            }
            // 多读一个字符只用于识别越界。阻塞期间预算也可能缩小，不把超限内容交给分词器。
            if (target.position() > minOf(limit, windowLimit(heap()))) throw ScannerWindowExceeded()
            return count
        }

        override fun close() {
            if (source is Closeable) source.close()
        }
    }
}
