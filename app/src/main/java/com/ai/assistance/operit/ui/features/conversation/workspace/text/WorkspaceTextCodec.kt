package com.ai.assistance.operit.ui.features.conversation.workspace.text

import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileOpenException
import com.ai.assistance.operit.ui.features.conversation.workspace.links.WorkspaceFileOpenReason
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** 字节序标记不属于可编辑正文。显式端序避免编码器再次自动添加标记。 */
internal enum class WorkspaceEncoding(val charsetName: String, val bom: String = "") {
    UTF8("UTF-8"), UTF8_BOM("UTF-8", "\uFEFF"),
    UTF16_LE("UTF-16LE", "\uFEFF"), UTF16_BE("UTF-16BE", "\uFEFF"),
    GBK("GBK"), GB18030("GB18030");

    val charset: Charset get() = Charset.forName(charsetName)
}

internal data class WorkspaceText(val content: String, val encoding: WorkspaceEncoding = WorkspaceEncoding.UTF8)

private fun notText(): Nothing = throw WorkspaceFileOpenException(WorkspaceFileOpenReason.NOT_TEXT)

/** 严格解码；不能将非法字节替换成可被二次保存的替换字符。按块检查正文，保留原始换行。 */
private fun decodeText(
    input: InputStream, encoding: WorkspaceEncoding, expectedBytes: Int, checkCancelled: () -> Unit,
): WorkspaceText {
    val reader = InputStreamReader(input, encoding.charset.newDecoder())
    val chars = CharArray(16 * 1024)
    // 中文与标点混排时预留半数字节对应的字符容量，减少扩容造成的瞬时副本。
    val text = StringBuilder(expectedBytes / 2)
    while (true) {
        checkCancelled()
        val count = reader.read(chars)
        if (count < 0) break
        for (i in 0 until count) {
            val c = chars[i]
            if ((c < ' ' && c != '\t' && c != '\n' && c != '\r' && c != '\u000C') || c == '\u007F') notText()
        }
        text.append(chars, 0, count)
    }
    return WorkspaceText(text.toString(), encoding)
}

/** 无标记时优先完整合法的 UTF-8。中文旧编码还必须能逐字节往返，不能靠后缀放行。 */
internal fun decodeWorkspaceBytes(bytes: ByteArray, count: Int, checkCancelled: () -> Unit): WorkspaceText {
    val encoding = workspaceBom(bytes, count)
    if (encoding != null) {
        val skip = encoding.bom.toByteArray(encoding.charset).size
        return decodeMarkedText(bytes.inputStream(skip, count - skip), encoding, count, checkCancelled)
    }
    for (candidate in listOf(WorkspaceEncoding.UTF8, WorkspaceEncoding.GBK, WorkspaceEncoding.GB18030)) {
        checkCancelled()
        if (!Charset.isSupported(candidate.charsetName)) continue
        val decoded = try {
            decodeText(bytes.inputStream(0, count), candidate, count, checkCancelled)
        } catch (_: CharacterCodingException) {
            continue
        }
        if (candidate == WorkspaceEncoding.UTF8) return decoded
        if (decoded.content.none { it in '\u3400'..'\u9FFF' || it in '\u3000'..'\u303F' || it.isHighSurrogate() }) continue
        var position = 0
        val comparison = object : OutputStream() {
            override fun write(value: Int) {
                if (position >= count || bytes[position++] != value.toByte()) throw CharacterCodingException()
            }
            override fun write(buffer: ByteArray, offset: Int, length: Int) {
                checkCancelled()
                for (i in offset until offset + length) write(buffer[i].toInt())
            }
        }
        try {
            writeEncodedText(comparison, decoded.content, candidate)
            if (position == count) return decoded
        } catch (_: CharacterCodingException) {
            // 只接受可逆映射，避免不同平台字符表造成静默改写。
        }
    }
    notText()
}

internal fun workspaceBom(bytes: ByteArray, count: Int): WorkspaceEncoding? {
    fun byte(index: Int) = if (index < count) bytes[index].toInt() and 255 else -1
    return when {
        byte(0) == 0xEF && byte(1) == 0xBB && byte(2) == 0xBF -> WorkspaceEncoding.UTF8_BOM
        byte(0) == 0xFF && byte(1) == 0xFE -> WorkspaceEncoding.UTF16_LE
        byte(0) == 0xFE && byte(1) == 0xFF -> WorkspaceEncoding.UTF16_BE
        else -> null
    }
}

internal fun decodeMarkedText(
    input: InputStream, encoding: WorkspaceEncoding, expectedBytes: Int, checkCancelled: () -> Unit,
): WorkspaceText = try {
    decodeText(input, encoding, expectedBytes, checkCancelled)
} catch (_: CharacterCodingException) {
    // 已有明确声明的文件损坏时不能再按其他编码解释。
    notText()
}

/** 严格编码在发布前完成，未配对代理项或不支持的字符必须阻止写入。 */
internal fun writeEncodedText(output: OutputStream, content: String, encoding: WorkspaceEncoding, checkCancelled: () -> Unit = {}) {
    OutputStreamWriter(output, encoding.charset.newEncoder()).use { writer ->
        writer.write(encoding.bom)
        var start = 0
        while (start < content.length) {
            checkCancelled()
            val count = minOf(16 * 1024, content.length - start)
            writer.write(content, start, count)
            start += count
        }
    }
}
