package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import java.io.File
import java.io.RandomAccessFile

internal data class WorkspaceFontNames(val family: String?, val style: String?)

/** 读取 OpenType 的名称表。只取 Unicode 名称记录，长度和位置以表边界为准。 */
internal fun readWorkspaceFontNames(file: File): WorkspaceFontNames = RandomAccessFile(file, "r").use { font ->
    val empty = WorkspaceFontNames(null, null)
    if (font.length() < 12) return@use empty
    font.seek(4)
    val tableCount = font.readUnsignedShort()
    font.seek(12)
    if (tableCount * 16L > font.length() - 12) return@use empty
    repeat(tableCount) {
        val tag = font.readInt()
        font.skipBytes(4)
        val start = font.readInt().toLong() and 0xFFFFFFFFL
        val length = font.readInt().toLong() and 0xFFFFFFFFL
        if (tag == 0x6E616D65) {
            if (length < 6 || start + length > font.length()) return@use empty
            return@use font.readNameTable(start, length)
        }
    }
    empty
}

private fun RandomAccessFile.readNameTable(start: Long, length: Long): WorkspaceFontNames {
    seek(start)
    val format = readUnsignedShort()
    val recordCount = readUnsignedShort()
    val stringStart = readUnsignedShort().toLong()
    val recordsEnd = 6 + 12L * recordCount
    if (format !in 0..1 || stringStart !in recordsEnd..length) return WorkspaceFontNames(null, null)

    // 同一个名称优先选英文，其次选不依赖本地编码的其他 Unicode 记录。
    val names = mutableMapOf<Int, Pair<Int, String>>()
    repeat(recordCount) {
        val platform = readUnsignedShort()
        val encoding = readUnsignedShort()
        val language = readUnsignedShort()
        val id = readUnsignedShort()
        val byteCount = readUnsignedShort()
        val offset = stringStart + readUnsignedShort()
        val unicode = platform == 0 || (platform == 3 && encoding in setOf(0, 1, 10))
        if (id !in setOf(1, 2, 16, 17) || !unicode || byteCount !in 2..2048 || byteCount % 2 != 0 || offset + byteCount > length) {
            return@repeat
        }
        val priority = if (platform == 3 && language == 0x0409) 2 else 1
        if ((names[id]?.first ?: 0) >= priority) return@repeat
        val next = filePointer
        seek(start + offset)
        val bytes = ByteArray(byteCount)
        readFully(bytes)
        seek(next)
        val text = bytes.toString(Charsets.UTF_16BE).trim().filterNot(Char::isISOControl)
        if (text.isNotBlank()) names[id] = priority to text
    }
    return WorkspaceFontNames(names[16]?.second ?: names[1]?.second, names[17]?.second ?: names[2]?.second)
}
