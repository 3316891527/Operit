package com.ai.assistance.operit.api.chat.protocol.openai.responses

import com.ai.assistance.operit.api.chat.model.ThinkingQualityMapping
import com.ai.assistance.operit.api.chat.model.ThinkingQualityOption
import org.json.JSONArray
import org.json.JSONObject

internal object PersistentReasoning {
    // https://developers.openai.com/api/docs/guides/persistent-reasoning
    private const val PERSISTENT_DEADLINE = "reasoning.experimental.persistent.deadline"

    fun apply(request: JSONObject, mapping: ThinkingQualityMapping, selected: ThinkingQualityOption) {
        // 复制或重命名预设后仍按协议动作识别，不依赖规则 ID。
        if (mapping.options.none { option -> option.actions.any { it.path == PERSISTENT_DEADLINE } }) return
        val reasoning = request.optJSONObject("reasoning") ?: return
        reasoning.remove("mode")
        if (selected.actions.none { it.path == PERSISTENT_DEADLINE }) {
            reasoning.optJSONObject("experimental")?.let { experimental ->
                experimental.remove("persistent")
                if (experimental.length() == 0) reasoning.remove("experimental")
            }
            return
        }
        reasoning.remove("effort")
        request.remove("reasoning_effort")
        request.remove("truncation")
        // 保留原函数和输出项；无状态请求需要加密推理内容。
        val tools = request.optJSONArray("tools") ?: JSONArray().also { request.put("tools", it) }
        if ((0 until tools.length()).none { tools.optJSONObject(it)?.optString("type") == "clock" }) {
            tools.put(JSONObject().put("type", "clock"))
        }
        val include = request.optJSONArray("include") ?: JSONArray().also { request.put("include", it) }
        if ((0 until include.length()).none { include.optString(it) == "reasoning.encrypted_content" }) {
            include.put("reasoning.encrypted_content")
        }
    }
}
