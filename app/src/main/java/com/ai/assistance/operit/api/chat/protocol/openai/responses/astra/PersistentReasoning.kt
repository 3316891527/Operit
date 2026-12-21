package com.ai.assistance.operit.api.chat.protocol.openai.responses.astra
import com.ai.assistance.operit.api.chat.model.ThinkingQualityControl
import com.ai.assistance.operit.api.chat.model.ThinkingQualityMappingRegistry

import com.ai.assistance.operit.api.chat.model.ThinkingQualityMapping
import com.ai.assistance.operit.api.chat.model.ThinkingQualityOption
import org.json.JSONArray
import org.json.JSONObject

internal object PersistentReasoning {
    // https://developers.openai.com/api/docs/guides/persistent-reasoning
    private const val PERSISTENT_DEADLINE = "reasoning.experimental.persistent.deadline"

    private val providers = setOf("OPENAI_RESPONSES", "OPENAI_RESPONSES_GENERIC")

    fun acceptsProvider(provider: String): Boolean = provider.trim().uppercase() in providers

    // 只认实际胜出的档位规则。自定义的模型或档位别名无需登记到媒体型号表。
    fun supportsClock(provider: String, model: String, endpoint: String, rules: String): Boolean {
        if (model.isBlank() || !acceptsProvider(provider)) return false
        return hasPersistentOption(ThinkingQualityMappingRegistry.resolve(provider, model, endpoint, rules))
    }

    private fun ThinkingQualityOption.isPersistent(): Boolean = actions.any {
        it.path == PERSISTENT_DEADLINE && (it.value as? String)?.isNotBlank() == true
    }

    private fun hasPersistentOption(mapping: ThinkingQualityMapping): Boolean =
        mapping.control == ThinkingQualityControl.LEVELS && mapping.options.any { it.isPersistent() }

    fun apply(
        request: JSONObject,
        mapping: ThinkingQualityMapping,
        selected: ThinkingQualityOption,
        enableClock: Boolean,
    ) {
        if (!hasPersistentOption(mapping)) return
        val reasoning = request.optJSONObject("reasoning") ?: return
        reasoning.remove("mode")
        if (!selected.isPersistent()) {
            reasoning.optJSONObject("experimental")?.let { experimental ->
                experimental.remove("persistent")
                if (experimental.length() == 0) reasoning.remove("experimental")
            }
            return
        }
        val deadline = reasoning.optJSONObject("experimental")?.optJSONObject("persistent")?.opt("deadline")
        if (deadline !is String || deadline.isBlank()) return
        reasoning.remove("effort")
        request.remove("reasoning_effort")
        request.remove("truncation")
        // 禁用时不创建 tools，也不改动调用方显式提供的工具。
        if (enableClock) {
            val tools = request.optJSONArray("tools") ?: JSONArray().also { request.put("tools", it) }
            if ((0 until tools.length()).none { tools.optJSONObject(it)?.optString("type") == "clock" }) {
                tools.put(JSONObject().put("type", "clock"))
            }
        }
        val include = request.optJSONArray("include") ?: JSONArray().also { request.put("include", it) }
        if ((0 until include.length()).none { include.optString(it) == "reasoning.encrypted_content" }) {
            include.put("reasoning.encrypted_content")
        }
    }
}
