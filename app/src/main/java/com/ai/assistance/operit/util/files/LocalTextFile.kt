package com.ai.assistance.operit.util.files

import java.io.File
import java.io.IOException
import java.io.Reader

internal data class LocalTextFile(val content: String, val byteCount: Long)

internal fun readLocalTextFile(file: File, checkActive: () -> Unit): LocalTextFile? {
    checkActive()
    return file.inputStream().use { raw ->
        val input = raw.buffered()
        // 在同一文件描述符上复用已探测的字节，避免按路径重复查询和打开。
        input.mark(TEXT_SAMPLE_BYTES)
        if (!FileUtils.isTextLike(input, TEXT_SAMPLE_BYTES)) return@use null
        input.reset()
        input.reader(Charsets.UTF_8).use { reader ->
            val content = readUtf8Text(reader, checkActive)
            LocalTextFile(content, raw.channel.position())
        }
    }
}

private const val TEXT_SAMPLE_BYTES = 512
private const val TEXT_CHUNK_CHARS = 8 * 1024

private fun readUtf8Text(reader: Reader, checkActive: () -> Unit): String {
    val chunks = ArrayList<String>()
    val buffer = CharArray(TEXT_CHUNK_CHARS)
    var buffered = 0
    var totalChars = 0
    while (true) {
        checkActive()
        val count = reader.read(buffer, buffered, buffer.size - buffered)
        if (count < 0) break
        if (count > Int.MAX_VALUE - totalChars) throw IOException("File text exceeds the String length limit")
        totalChars += count
        buffered += count
        if (buffered == buffer.size) {
            // 字符串保留运行时的紧凑表示，ASCII 块不需要常驻双字节字符数组。
            chunks.add(buffer.concatToString())
            buffered = 0
        }
    }
    checkActive()
    if (chunks.isEmpty()) return buffer.concatToString(0, buffered)
    if (chunks.size == 1 && buffered == 0) return chunks.single()

    // 解码完成后已知字符数，一次分配合并缓冲，避免反复扩容。
    return buildString(totalChars) {
        for (chunk in chunks) {
            checkActive()
            append(chunk)
        }
        append(buffer, 0, buffered)
    }
}