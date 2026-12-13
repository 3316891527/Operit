package com.ai.assistance.operit.api.chat.protocol.gemini

import com.ai.assistance.operit.api.chat.model.ThinkingConfigurationApplier
import com.ai.assistance.operit.api.chat.model.ThinkingQualityMapping
import com.ai.assistance.operit.api.chat.model.ThinkingQualityMappingRegistry
import com.ai.assistance.operit.api.chat.model.ThinkingQualityWireValue
import com.ai.assistance.operit.data.config.model.ApiProviderType
import org.json.JSONObject

/** Keeps Gemini thinking mapping testable without invoking Android's JVM JSON stubs. */
internal data class GeminiThinkingConfig(
    val includeThoughts: Boolean,
    val thinkingLevel: String? = null,
    val thinkingBudget: Int? = null,
) {
    fun toJsonObject(): JSONObject = JSONObject()
        .put(INCLUDE_THOUGHTS, includeThoughts)
        .also { json ->
            thinkingLevel?.let { json.put(THINKING_LEVEL, it) }
            thinkingBudget?.let { json.put(THINKING_BUDGET, it) }
        }

    companion object {
        private const val INCLUDE_THOUGHTS = "includeThoughts"
        private const val THINKING_LEVEL = "thinkingLevel"
        private const val THINKING_BUDGET = "thinkingBudget"
        fun fromOption(
            modelName: String,
            optionId: String,
            thinkingConfigurations: String
        ): GeminiThinkingConfig {
            val mapping = ThinkingQualityMappingRegistry.resolve(
                providerTypeId = ApiProviderType.GOOGLE.name,
                modelName = modelName,
                thinkingConfigurations = thinkingConfigurations
            )
            val thinkingLevel = mapping.optionFor(optionId)
                ?: throw IllegalArgumentException("Gemini option is not supported: $optionId")
            return when (val wireValue = thinkingLevel.wireValue) {
                is ThinkingQualityWireValue.Text ->
                    GeminiThinkingConfig(includeThoughts = true, thinkingLevel = wireValue.value)
                is ThinkingQualityWireValue.Number ->
                    GeminiThinkingConfig(includeThoughts = true, thinkingBudget = wireValue.value)
                ThinkingQualityWireValue.Omitted ->
                    throw IllegalArgumentException("Gemini option has no wire value: $optionId")
            }
        }
    }
}

/**
 * Applies the Gemini thinking contract after the shared model mapping. A reasoning-required model
 * still receives its selected level when a functional caller disables thinking, but that caller
 * must not receive or persist the model's thought text.
 */
internal fun applyGeminiThinkingConfiguration(
    requestJson: JSONObject,
    providerTypeId: String,
    modelName: String,
    apiEndpoint: String,
    thinkingConfigurations: String,
    enableThinking: Boolean,
    optionId: String,
): ThinkingQualityMapping {
    val mapping =
        ThinkingConfigurationApplier.apply(
            requestJson = requestJson,
            providerTypeId = providerTypeId,
            modelName = modelName,
            apiEndpoint = apiEndpoint,
            thinkingConfigurations = thinkingConfigurations,
            enableThinking = enableThinking,
            optionId = optionId,
        )

    if (!enableThinking) {
        requestJson
            .optJSONObject("generationConfig")
            ?.optJSONObject("thinkingConfig")
            ?.put("includeThoughts", false)
    }
    return mapping
}

/** Builds one Gemini Part, using the wire field name required by the Gemini REST API. */
internal fun buildGeminiFunctionCallPart(
    functionCall: JSONObject,
    thoughtSignature: String?,
): JSONObject =
    JSONObject().apply {
        put("functionCall", functionCall)
        thoughtSignature?.let { put("thoughtSignature", it) }
    }
