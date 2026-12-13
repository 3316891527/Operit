package com.ai.assistance.operit.api.chat.keypool

import com.ai.assistance.operit.data.config.model.ModelConfigData

object ApiKeyFormatValidator {
    fun normalize(value: String): String = value.trim()

    fun isValid(value: String): Boolean {
        val normalized = normalize(value)
        return normalized.isNotEmpty() && normalized.all { character ->
            character.code in 0x21..0x7E
        }
    }

    internal fun usableKeys(config: ModelConfigData): List<ApiKeyInfo> =
        ApiKeyPoolSelector.availableKeys(config.apiKeys)

    fun hasUsableKey(config: ModelConfigData): Boolean {
        val keys = usableKeys(config)
        return keys.isNotEmpty() && keys.all { isValid(it.key) }
    }
}
