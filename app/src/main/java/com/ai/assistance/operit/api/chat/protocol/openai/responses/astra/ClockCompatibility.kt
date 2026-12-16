package com.ai.assistance.operit.api.chat.protocol.openai.responses.astra

import org.json.JSONObject

/** 协议改写只作用于当前持久推理请求；线路选择由 ClockProtocolStore 保存。 */
internal object ClockCompatibility {
    fun isPersistent(request: JSONObject): Boolean = request.optJSONObject("reasoning")
        ?.optJSONObject("experimental")?.optJSONObject("persistent")?.optString("deadline") == "24h"

    fun hasClock(request: JSONObject): Boolean {
        val tools = request.optJSONArray("tools") ?: return false
        return (0 until tools.length()).any { tools.optJSONObject(it)?.optString("type") == "clock" }
    }

    fun rejectsDisabled(status: Int, body: String): Boolean {
        if (status != 400 && status != 422) return false
        val error = runCatching { JSONObject(body) }.getOrNull()?.optJSONObject("error")
        val message = (error?.optString("message") ?: body).lowercase()
        val effort = error?.optString("param") == "reasoning.effort" || "reasoning.effort" in message
        return effort && "disabled" in message && listOf("unsupported", "not supported", "invalid", "not allowed").any { it in message }
    }

    fun switchIfRejected(request: JSONObject, status: Int, body: String): Boolean {
        if (status != 400) return false
        val json = runCatching { JSONObject(body) }.getOrNull()
        val error = json?.optJSONObject("error") ?: json
        val message = (error?.optString("message") ?: body).trim()
        if (!unsupported.matches(message) && !required.matches(message)) return false
        return useCodex(request)
    }

    fun useCodex(request: JSONObject): Boolean {
        val reasoning = request.optJSONObject("reasoning") ?: return false
        val experimental = reasoning.optJSONObject("experimental") ?: return false
        if (experimental.optJSONObject("persistent")?.optString("deadline") != "24h") return false
        experimental.remove("persistent")
        if (experimental.length() == 0) reasoning.remove("experimental")
        reasoning.put("effort", "disabled")
        request.optJSONArray("tools")?.let { tools ->
            for (i in tools.length() - 1 downTo 0) {
                if (tools.optJSONObject(i)?.optString("type") == "clock") tools.remove(i)
            }
            if (tools.length() == 0) request.remove("tools")
        }
        return true
    }

    private val unsupported = Regex("""(?:unsupported|unsupproted) tool type\s*:\s*["'`]?clock["'`]?\.?""", RegexOption.IGNORE_CASE)
    private val required = Regex("""include a hosted clock(?:\s*\([^)]*\))? in tools when using persistent reasoning\.?""", RegexOption.IGNORE_CASE)
}
