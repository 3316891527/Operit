package com.ai.assistance.operit.api.chat.protocol.openai

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.error.ProviderResponseErrors
import com.ai.assistance.operit.util.logging.AppLogger
import org.json.JSONObject

internal fun buildOpenAiErrorDetail(error: JSONObject, fallback: String): String {
    val message = error.optString("message", "").trim().ifEmpty { fallback }
    val type = error.optString("type", "").trim()
    val code = error.opt("code")?.toString()?.trim().orEmpty()

    if (type.isEmpty() && code.isEmpty()) {
        return message
    }

    return buildString {
        append(message)
        append(" [")
        if (type.isNotEmpty()) {
            append("type=").append(type)
        }
        if (type.isNotEmpty() && code.isNotEmpty()) {
            append(", ")
        }
        if (code.isNotEmpty()) {
            append("code=").append(code)
        }
        append("]")
    }
}

internal fun throwIfOpenAiErrorPayload(context: Context, jsonResponse: JSONObject) {
    val error = jsonResponse.optJSONObject("error") ?: return
    val detail = buildOpenAiErrorDetail(
        error,
        context.getString(R.string.openai_error_no_error_details)
    )
    val exceptionMessage = context.getString(R.string.openai_error_response_failed, detail)

    AppLogger.e("AIService", "【发送消息】响应中包含错误对象: $detail")
    throw ProviderResponseErrors.exception("openai", error, exceptionMessage)
}
