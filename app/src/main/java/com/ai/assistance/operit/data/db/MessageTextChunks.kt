package com.ai.assistance.operit.data.db

/** 将 UTF-16 文本分块绑定到 SQLite，避免在块边界拆开代理对。 */
internal class MessageTextChunks(
    private val write: (ordinal: Int, text: String, stripPrefix: Boolean) -> Unit,
) : Appendable {
    private val buffer = CharArray(CHAR_COUNT + 1).apply { this[0] = PREFIX }
    private var size = 0
    private var ordinal = 0

    override fun append(value: CharSequence?): Appendable {
        val text = value ?: "null"
        return append(text, 0, text.length)
    }

    override fun append(value: CharSequence?, startIndex: Int, endIndex: Int): Appendable {
        val text = value ?: "null"
        require(startIndex >= 0 && endIndex >= startIndex && endIndex <= text.length)
        var offset = startIndex
        while (offset < endIndex) {
            makeRoom()
            val count = minOf(endIndex - offset, CHAR_COUNT - size)
            val bufferStart = size + 1
            if (text is String) {
                text.toCharArray(buffer, bufferStart, offset, offset + count)
            } else {
                for (index in 0 until count) buffer[bufferStart + index] = text[offset + index]
            }
            size += count
            offset += count
        }
        return this
    }

    override fun append(value: Char): Appendable {
        makeRoom()
        buffer[++size] = value
        return this
    }

    fun finish() {
        emit(size)
        size = 0
        ordinal = 0
        buffer[0] = PREFIX
    }

    private fun makeRoom() {
        if (size < CHAR_COUNT) return
        // 整列开头的反向 BOM 会换序所有 UTF-16 码元。后续块沿用同一字节序绑定和划分边界。
        if (ordinal == 0 && buffer[1] == REVERSE_BOM) buffer[0] = REVERSE_BOM
        // SQLite 遇到代理项且还有下一码元时，会一起读取两个码元。
        var suffix = size
        while (suffix > 0 && isSurrogate(suffix)) suffix--
        val keepLast = (size - suffix) % 2 != 0
        emit(if (keepLast) size - 1 else size)
        if (keepLast) buffer[1] = buffer[size]
        size = if (keepLast) 1 else 0
    }

    private fun isSurrogate(index: Int): Boolean {
        val unit = buffer[index]
        return Character.isSurrogate(if (buffer[0] == REVERSE_BOM) Character.reverseBytes(unit) else unit)
    }

    private fun emit(count: Int) {
        // 首块保留 bind_text16 的原有 BOM 行为。后续块的反向 BOM 由 SQLite 去除，普通前缀由 SQL 按字节去除。
        val start = if (ordinal == 0) 1 else 0
        write(ordinal, buffer.concatToString(start, count + 1), start == 0 && buffer[0] == PREFIX)
        ordinal++
    }

    companion object {
        internal const val CHAR_COUNT = 16 * 1024
        private const val PREFIX = 'x'
        private const val REVERSE_BOM = '\uFFFE'
    }
}
