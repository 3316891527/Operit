package com.ai.assistance.operit.api.chat.provider.opencode

import com.ai.assistance.operit.api.chat.keypool.ApiKeyProvider
import com.ai.assistance.operit.api.chat.provider.anthropic.ClaudeProvider
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelParameter
import com.ai.assistance.operit.data.config.model.ParameterValueType
import com.ai.assistance.operit.util.logging.AppLogger
import okhttp3.OkHttpClient
import org.json.JSONObject

/** OpenCode's Anthropic-compatible route. */
internal class OpenCodeClaudeProvider(
    endpoint: String,
    apiKeyProvider: ApiKeyProvider,
    modelName: String,
    client: OkHttpClient,
    customHeaders: Map<String, String>,
    enableToolCall: Boolean
) : ClaudeProvider(
    apiEndpoint = endpoint,
    apiKeyProvider = apiKeyProvider,
    modelName = modelName,
    client = client,
    customHeaders = customHeaders,
    providerType = ApiProviderType.ANTHROPIC_GENERIC,
    enableToolCall = enableToolCall,
    thinkingConfigurations = "[]",
    messagesDefaultMaxTokens = 16_384,
) {
    override fun addParameters(
        jsonObject: JSONObject,
        modelParameters: List<ModelParameter<*>>
    ) {
        super.addParameters(jsonObject, modelParameters)
        modelParameters
            .filter { it.isEnabled }
            .filter { it.apiName == "thinking" || it.apiName == "budget_tokens" || it.apiName == "output_config" }
            .forEach { parameter -> putJsonParameter(jsonObject, parameter) }
    }

    private fun putJsonParameter(jsonObject: JSONObject, parameter: ModelParameter<*>) {
        when (parameter.valueType) {
            ParameterValueType.OBJECT -> {
                val raw = parameter.currentValue.toString().trim()
                runCatching { JSONObject(raw) }
                    .onSuccess { jsonObject.put(parameter.apiName, it) }
                    .onFailure { error ->
                        AppLogger.w(
                            "OpenCodeClaudeProvider",
                            "Invalid OpenCode JSON parameter: " + parameter.apiName,
                            error
                        )
                    }
            }
            ParameterValueType.STRING -> jsonObject.put(parameter.apiName, parameter.currentValue as String)
            ParameterValueType.INT -> jsonObject.put(parameter.apiName, parameter.currentValue as Int)
            ParameterValueType.FLOAT -> jsonObject.put(parameter.apiName, parameter.currentValue as Float)
            ParameterValueType.BOOLEAN -> jsonObject.put(parameter.apiName, parameter.currentValue as Boolean)
        }
    }
}
