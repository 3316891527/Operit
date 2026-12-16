package com.ai.assistance.operit.ui.features.management.settings.model

import com.ai.assistance.operit.api.chat.keypool.ApiKeyInfo
import com.ai.assistance.operit.api.chat.model.ThinkingQualityControl
import com.ai.assistance.operit.data.collects.ModelThinkingConfigDefaults
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRequestOptionsTest {
    private val mixed = ModelConfigData(
        id = "responses", name = "Responses", apiProviderType = ApiProviderType.OPENAI_RESPONSES,
        modelName = "gpt-6.1-sol, gpt-6.3-astra, gpt-6.1-terra, gpt-6.2-astra, gpt-6.2-sol",
        thinkingConfigurations = ModelThinkingConfigDefaults.forProvider("OPENAI_RESPONSES"),
        thinkingOptionId = "pro-max",
    )

    @Test fun activeModelIdWinsOverIndexWithoutCombiningLevels() {
        val binding = FunctionConfigMapping(mixed.id, modelIndex = 0, modelId = "gpt-6.3-astra")
        val astra = requireNotNull(mixed.chatThinkingMapping(binding))
        assertEquals(listOf("low", "medium", "high", "xhigh", "max", "persistent"), astra.options.map { it.id })
        assertEquals("low", astra.resolveOptionId(mixed.thinkingOptionId))
        assertEquals("pro-max", mixed.thinkingOptionId)
        val older = requireNotNull(mixed.chatThinkingMapping(binding.copy(modelId = null, modelIndex = 3)))
        assertEquals(10, older.options.size)
        assertNull(older.optionFor("persistent"))
        assertEquals("pro-max", older.resolveOptionId(mixed.thinkingOptionId))
    }

    @Test fun noUnrelatedChoicesForOtherProfilesEmptyModelsOrUnknownModels() {
        val binding = FunctionConfigMapping(mixed.id)
        assertNull(mixed.chatThinkingMapping(null))
        assertNull(mixed.chatThinkingMapping(binding.copy(configId = "different")))
        assertNull(mixed.copy(modelName = "").chatThinkingMapping(binding))
        val other = mixed.copy(modelName = "unknown, gpt-6.3-astra")
        assertEquals(ThinkingQualityControl.UNSUPPORTED, other.chatThinkingMapping(binding)?.control)
    }

    @Test fun onlyApplicableProviderOptionIsIncludedInThePreview() {
        assertFalse(mixed.enablePersistentClock)
        val options = mapOf(
            ApiProviderType.OPENAI_RESPONSES to "persistentClock",
            ApiProviderType.OPENAI_RESPONSES_GENERIC to "persistentClock",
            ApiProviderType.OPENAI_CODEX to "codexWebSearch",
            ApiProviderType.GOOGLE to "googleSearch",
            ApiProviderType.GEMINI_GENERIC to "googleSearch",
            ApiProviderType.ANTHROPIC to "claude1hPromptCache",
            ApiProviderType.ANTHROPIC_GENERIC to "claude1hPromptCache",
        )
        for (provider in ApiProviderType.entries) {
            val config = mixed.copy(apiProviderType = provider, apiProviderTypeId = provider.name,
                enablePersistentClock = true, enableCodexWebSearch = true,
                enableGoogleSearch = true, enableClaude1hPromptCache = true)
            val capabilities = Json.parseToJsonElement(buildModelConfigPreview(config))
                .jsonObject.getValue("capabilities").jsonObject
            val expected = options[provider]
            assertEquals(5 + if (expected == null) 0 else 1, capabilities.size)
            if (expected != null) assertTrue(capabilities.getValue(expected).jsonPrimitive.boolean)
        }
        assertNull(providerCapability(null))
    }

    @Test fun emptyProfilesSwitchDirectlyButDisabledKeysAndHeadersNeedConfirmation() {
        assertFalse(mixed.hasProviderCredentials)
        assertFalse(mixed.copy(customHeaders = " {  } ").hasProviderCredentials)
        assertTrue(mixed.copy(customHeaders = """{"X-Mode":"custom"}""").hasProviderCredentials)
        assertTrue(mixed.copy(customHeaders = "invalid").hasProviderCredentials)
        assertTrue(mixed.copy(apiKey = "example").hasProviderCredentials)
        assertTrue(mixed.withApiKeys(listOf(ApiKeyInfo("disabled", "example", isEnabled = false))).hasProviderCredentials)
    }
}
