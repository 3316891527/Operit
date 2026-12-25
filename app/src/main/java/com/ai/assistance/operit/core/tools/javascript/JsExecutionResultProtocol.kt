package com.ai.assistance.operit.core.tools.javascript

import org.json.JSONObject
import org.json.JSONTokener

/** JS 序列化后再次区分源码与媒体标记。真实媒体由调用上下文交付，不解释源码中的标签。 */
internal fun packageResultText(toolName: String, value: String): String {
    if (toolName != "operit_editor:operit_editor" || '<' !in value || !value.startsWith('{')) return value
    val body = runCatching { JSONObject(value) }.getOrNull() ?: return value
    if (body.optInt("api_version") != 1 || !body.has("action") || !body.has("diagnostics")) return value
    return value.replace("<", "\\u003c")
}

internal data class JsExecutionFailure(
    val message: String,
    val dataText: String
)

internal fun buildJsExecutionErrorPayload(message: String): String =
    JSONObject()
        .put("success", false)
        .put("message", message.trim())
        .toString()

internal fun extractJsExecutionFailure(raw: Any?): JsExecutionFailure? {
    val text = raw?.toString()?.trim().orEmpty()
    if (text.isEmpty()) {
        return null
    }
    val value = runCatching { JSONTokener(text).nextValue() }.getOrNull()
    val parsed = jsExecutionFailureObject(value) ?: return null

    val message = parsed.optString("message").trim()
    val dataText =
        if (parsed.has("data") && !parsed.isNull("data")) {
            parsed.get("data").toString()
        } else {
            ""
        }

    return JsExecutionFailure(
        message = message,
        dataText = dataText
    )
}

internal fun extractJsExecutionErrorMessage(raw: Any?): String? {
    return extractJsExecutionFailure(raw)?.message?.ifEmpty { null }
}

internal fun buildJsIpcResultPayload(raw: Any?): String {
    val value: Any?
    val errorMessage: String?
    if (raw is String) {
        // IPC 的错误判断和成功返回共用同一次解码。
        val text = raw.trim()
        value = if (text.isEmpty()) JSONObject.NULL else JSONTokener(text).nextValue()
        errorMessage = jsExecutionFailureObject(value)?.optString("message")?.trim()?.ifEmpty { null }
    } else {
        value = raw
        errorMessage = extractJsExecutionErrorMessage(raw)
    }

    if (errorMessage != null) {
        return buildJsExecutionErrorPayload(errorMessage)
    }
    return JSONObject()
        .put("success", true)
        .put("value", value ?: JSONObject.NULL)
        .toString()
}

private fun jsExecutionFailureObject(value: Any?): JSONObject? =
    (value as? JSONObject)?.takeIf { it.has("success") && !it.optBoolean("success", true) }
