package com.ai.assistance.operit.api.chat.protocol.gemini.content

import android.util.Base64
import com.ai.assistance.operit.api.chat.protocol.gemini.logDebug
import com.ai.assistance.operit.core.chat.protocol.ChatMarkupRegex
import org.json.JSONObject

internal data class GeminiThoughtSignaturePayload(
    val contentWithoutMeta: String,
    val thoughtSignature: String?
)

internal fun encodeGeminiThoughtSignature(signature: String): String {
    return Base64.encodeToString(signature.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
}

internal fun decodeGeminiThoughtSignature(signatureBase64: String): String? {
    return try {
        String(Base64.decode(signatureBase64, Base64.DEFAULT), Charsets.UTF_8)
            .takeIf { it.isNotEmpty() }
    } catch (e: IllegalArgumentException) {
        logDebug("Gemini thoughtSignature meta base64 无法解码，已忽略")
        null
    }
}

internal fun extractGeminiThoughtSignaturePayload(content: String): GeminiThoughtSignaturePayload {
    val signatureBase64 = ChatMarkupRegex.extractGeminiThoughtSignature(content)
    val contentWithoutMeta = ChatMarkupRegex.removeGeminiThoughtSignatureMeta(content)
    val thoughtSignature = signatureBase64?.let { decodeGeminiThoughtSignature(it) }
    return GeminiThoughtSignaturePayload(
        contentWithoutMeta = contentWithoutMeta,
        thoughtSignature = thoughtSignature
    )
}

internal fun appendGeminiThoughtSignatureMeta(
    contentBuilder: StringBuilder,
    thoughtSignature: String
) {
    if (contentBuilder.isNotEmpty() && contentBuilder[contentBuilder.length - 1] != '\n') {
        contentBuilder.append('\n')
    }
    contentBuilder.append(
        ChatMarkupRegex.geminiThoughtSignatureMetaTag(
            encodeGeminiThoughtSignature(thoughtSignature)
        )
    )
}

internal fun JSONObject.optGeminiThoughtSignature(): String? {
    val camelCase = optString("thoughtSignature", "").trim()
    return camelCase.takeIf { it.isNotEmpty() }
}
