package com.ai.assistance.operit.api.chat.provider.codex

import org.json.JSONObject

internal object CodexModelVariant {
    private const val FAST_SUFFIX = "-fast"

    fun applyRequestParameters(requestObject: JSONObject, modelName: String) {
        val apiModelId = apiModelId(modelName)
        if (apiModelId == modelName) return

        requestObject.put("model", apiModelId)
        requestObject.put("service_tier", "priority")
    }

    fun apiModelId(modelName: String): String = modelName.removeSuffix(FAST_SUFFIX)
}
