package com.ai.assistance.operit.data.preferences

import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ai.assistance.operit.data.collects.ModelThinkingConfigDefaults
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelConfigData
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelThinkingPresetMigrationTest {
    private val oldRules = """
        [
          {
            "control": "levels",
            "id": "xai-grok-reasoning-effort",
            "match": {"modelContains": ["grok"]},
            "required": true,
            "parameterLabel": "reasoning_effort",
            "options": [
              {"id": "low", "label": "low", "path": "reasoning_effort", "value": "low"},
              {"id": "medium", "label": "medium", "path": "reasoning_effort", "value": "medium"},
              {"id": "high", "label": "high", "path": "reasoning_effort", "value": "high"},
              {"id": "xhigh", "label": "xhigh", "path": "reasoning_effort", "value": "xhigh"}
            ]
          }
        ]
    """.trimIndent()

    @Test
    fun upgradesUntouchedDefaultsKeepsValidPreferenceAndPreservesUnknownConfigFields() {
        val migrated = migrate(storedConfig(oldRules))
        assertEquals(ModelThinkingConfigDefaults.forProvider("XAI"), migrated.getValue("thinkingConfigurations").jsonPrimitive.content)
        assertEquals("medium", migrated.getValue("thinkingOptionId").jsonPrimitive.content)
        assertEquals(JsonPrimitive(42), migrated["futureMetadata"])
    }

    @Test
    fun preservesAnyUserEditedOrExplicitlyDisabledRuleList() {
        val customRules = oldRules.replace("\"value\": \"xhigh\"", "\"value\": \"custom\"")
        val wrappedRules = """{"rules":$oldRules,"marker":true}"""
        for (rules in listOf(customRules, "[]", wrappedRules)) {
            val original = storedConfig(rules)
            assertEquals(original, migrate(original))
        }
    }

    @Test
    fun preservesConfigWithOmittedDefaultRuleList() {
        val original = storedConfig()
        assertEquals(null, original["thinkingConfigurations"])
        assertEquals(original, migrate(original))
    }

    @Test
    fun versionTenAppendsToAllNonEmptyListsWithoutReplacingEarlierRules() {
        val cases = listOf(
            Triple(ApiProviderType.GOOGLE, "gemini-4-neon", "XHIGH"),
            Triple(ApiProviderType.GEMINI_GENERIC, "gemini-4-hydrogen", "MEDIUM"),
            Triple(ApiProviderType.MISTRAL, "mistral-large-4", "medium"),
        )
        for ((provider, model, level) in cases) {
            val current = ModelThinkingConfigDefaults.forProvider(provider.name)
            val previous = JSONArray(current).apply { remove(0) }
            val custom = JSONArray(previous.toString()).apply { getJSONObject(0).put("name", "自定义") }
            val reordered = JSONArray(previous.toString()).apply { put(remove(0)) }
            for (rules in listOf(previous.toString(), custom.toString(), reordered.toString(), "[]", current)) {
                val config = ModelConfigData(
                    id = "provider", name = "预设", apiProviderType = provider, apiProviderTypeId = provider.name,
                    modelName = model, thinkingOptionId = level, thinkingConfigurations = rules,
                )
                val json = ModelConfigManager.json
                val fields = json.parseToJsonElement(json.encodeToString(config)).jsonObject
                val stored = JsonObject(fields + mapOf(
                    "thinkingConfigurations" to JsonPrimitive(rules), "futureMetadata" to JsonPrimitive(42),
                ))
                val key = stringPreferencesKey("config_provider")
                val preferences = mutablePreferencesOf(
                    ModelConfigManager.CONFIG_LIST_KEY to """["provider"]""", key to stored.toString(),
                )
                ModelConfigManager.migratePreferencesFromVersionTen(preferences)
                val updated = json.parseToJsonElement(requireNotNull(preferences[key])).jsonObject
                val before = json.parseToJsonElement(rules).jsonArray
                val expected = if (rules == current || before.isEmpty()) before else {
                    JsonArray(before + json.parseToJsonElement(current).jsonArray.first())
                }
                val saved = updated.getValue("thinkingConfigurations").jsonPrimitive.content
                assertEquals(provider.name, expected, json.parseToJsonElement(saved))
                assertEquals(level, updated.getValue("thinkingOptionId").jsonPrimitive.content)
                assertEquals(JsonPrimitive(42), updated["futureMetadata"])
                assertEquals(before.isNotEmpty(), "thinkingPresetHistory" in updated)
                ModelConfigManager.migratePreferencesFromVersionTen(preferences)
                assertEquals(updated, json.parseToJsonElement(requireNotNull(preferences[key])).jsonObject)
            }
        }
    }

    private fun storedConfig(rules: String? = null): JsonObject {
        val json = ModelConfigManager.json
        val config = ModelConfigData(
            id = "grok", name = "Grok", apiProviderType = ApiProviderType.XAI,
            apiEndpoint = "https://api.x.ai/v1/chat/completions", modelName = "grok-4.7",
            thinkingOptionId = "medium",
        )
        val fields = json.parseToJsonElement(json.encodeToString(config)).jsonObject.toMutableMap()
        fields["futureMetadata"] = JsonPrimitive(42)
        if (rules != null) {
            // 测试显式保存的空列表时，需要写入序列化器会省略的默认字段。
            fields["thinkingConfigurations"] = JsonPrimitive(rules)
        }
        return JsonObject(fields)
    }

    private fun migrate(original: JsonObject): JsonObject {
        val json = ModelConfigManager.json
        val key = stringPreferencesKey("config_grok")
        val preferences = mutablePreferencesOf(
            ModelConfigManager.CONFIG_LIST_KEY to "[\"grok\"]",
            key to original.toString(),
        )
        ModelConfigManager.migratePreferencesFromVersionSix(preferences)
        val first = preferences[key]!!
        ModelConfigManager.migratePreferencesFromVersionSix(preferences)
        assertEquals(first, preferences[key])
        return json.parseToJsonElement(first).jsonObject
    }
}