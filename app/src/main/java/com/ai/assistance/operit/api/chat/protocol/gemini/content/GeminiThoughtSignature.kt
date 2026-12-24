package com.ai.assistance.operit.api.chat.protocol.gemini.content

import java.util.Base64
import com.ai.assistance.operit.api.chat.protocol.gemini.logDebug
import com.ai.assistance.operit.core.chat.protocol.ChatMarkupRegex
import com.ai.assistance.operit.core.chat.protocol.MessageSectionCodec
import com.ai.assistance.operit.data.model.MessageSection
import org.json.JSONObject

internal fun encodeGeminiThoughtSignature(signature: String): String {
    return Base64.getEncoder().encodeToString(signature.toByteArray(Charsets.UTF_8))
}

internal fun decodeGeminiThoughtSignature(signatureBase64: String): String? {
    return try {
        String(Base64.getDecoder().decode(signatureBase64.filterNot { it.isWhitespace() }), Charsets.UTF_8)
            .takeIf { it.isNotEmpty() }
    } catch (e: IllegalArgumentException) {
        logDebug("Gemini thoughtSignature meta base64 无法解码，已忽略")
        null
    }
}

/**
 * 新记录把签名紧接在对应工具后。旧记录把同一响应里的签名集中写在末尾，
 * 并行调用只有一个尾签名时属于首项。工具结果由上层划分轮次，不能跨轮借用签名。
 */
internal fun geminiCallSignatures(content: String, calls: List<MatchResult>): List<String?> {
    val result = MutableList<String?>(calls.size) { null }
    var groupStart = 0
    for ((index, call) in calls.withIndex()) {
        val end = calls.getOrNull(index + 1)?.range?.first ?: content.length
        val between = content.substring(call.range.last + 1, end)
        if (!between.contains("<meta", ignoreCase = true)) continue
        val signatures = MessageSectionCodec.parse(between).filterIsInstance<MessageSection.Protocol>()
            .filter { it.provider.equals("gemini:thought_signature", ignoreCase = true) }
        if (signatures.isEmpty()) continue
        val bound = signatures.filter { ChatMarkupRegex.extractOpeningTagAttribute(it.raw, "call") != null }
        if (bound.isNotEmpty()) {
            val matched = bound.singleOrNull {
                ChatMarkupRegex.extractOpeningTagAttribute(it.raw, "call") == call.groupValues[1]
            }
            result[index] = matched?.payload?.let(::decodeGeminiThoughtSignature)
        } else {
            // 旧记录没有关联字段。只在同组内按旧的尾部排列顺序读取，不跨轮次借位。
            for ((offset, part) in signatures.withIndex()) {
                if (groupStart + offset > index) break
                result[groupStart + offset] = decodeGeminiThoughtSignature(part.payload)
            }
        }
        groupStart = index + 1
    }
    return result
}

internal fun appendGeminiThoughtSignatureMeta(
    contentBuilder: StringBuilder,
    thoughtSignature: String,
    toolTag: String,
) {
    if (contentBuilder.isNotEmpty() && contentBuilder[contentBuilder.length - 1] != '\n') {
        contentBuilder.append('\n')
    }
    contentBuilder.append(
        ChatMarkupRegex.geminiThoughtSignatureMetaTag(
            encodeGeminiThoughtSignature(thoughtSignature), toolTag,
        )
    )
}

internal fun JSONObject.optGeminiThoughtSignature(): String? {
    // 兼容两种 JSON 字段拼写，载荷保持不透明，不能把 JSON null 转成字符串。
    return (opt("thoughtSignature") as? String)?.takeIf { it.isNotBlank() }
        ?: (opt("thought_signature") as? String)?.takeIf { it.isNotBlank() }
}
