package com.ai.assistance.operit.api.chat.protocol.openai.responses.astra

import org.json.JSONObject

/** 只记住这个服务实例上已成功的协议，不把某条线路的能力写回用户配置。 */
internal class ClockCompatibility {
    @Volatile private var preferCodex = false

    fun prepare(request: JSONObject) {
        if (preferCodex) useCodex(request)
    }

    fun rememberSuccess() {
        preferCodex = true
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

    private companion object {
        val unsupported = Regex("""(?:unsupported|unsupproted) tool type\s*:\s*["'`]?clock["'`]?\.?""", RegexOption.IGNORE_CASE)
        val required = Regex("""include a hosted clock(?:\s*\([^)]*\))? in tools when using persistent reasoning\.?""", RegexOption.IGNORE_CASE)
    }
}
