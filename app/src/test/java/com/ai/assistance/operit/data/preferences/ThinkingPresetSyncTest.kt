package com.ai.assistance.operit.data.preferences

import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ai.assistance.operit.api.chat.model.ThinkingQualityMappingRegistry
import com.ai.assistance.operit.data.collects.ModelThinkingConfigDefaults
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelConfigData
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ThinkingPresetSyncTest {
    private val provider = ApiProviderType.OPENAI_RESPONSES
    private val defaults = ModelThinkingConfigDefaults.forProvider(provider.name)
    private val templates = Json.parseToJsonElement(defaults).jsonArray.map { it.jsonObject }
    private val terra = templates.single { it.id() == "openai-responses-terra" }
    private val luna = templates.single { it.id() == "openai-responses-luna" }
    private val custom = Json.parseToJsonElement(
        """{"id":"mine","control":"unsupported","match":{"modelId":["other"]},"extra":42}"""
    ).jsonObject

    private fun JsonObject.id() = getValue("id").jsonPrimitive.content
    private fun JsonObject.edit(key: String, value: String) = JsonObject(this + (key to JsonPrimitive(value)))
    private fun rules(vararg entries: JsonObject) = JsonArray(entries.toList()).toString()
    private fun config(raw: String) = ModelConfigData(
        id = "responses", name = "Responses", apiProviderType = provider,
        modelName = "other,gpt-6.1-terra", thinkingConfigurations = raw, thinkingOptionId = "xhigh",
    )

    @Test
    fun oldResponsesCopiesGainMissingFamiliesAndKeepPreferenceForSecondModel() = runBlocking {
        val missing = templates.filter { it == terra || it == luna || it.id() == "openai-responses-latest-optional" }
        val original = templates.filterNot { it in missing }.reversed().mapIndexed { index, rule ->
            rule.edit("id", "custom-thinking-$index")
        }
        val old = config(JsonArray(original).toString())
        val key = stringPreferencesKey("config_responses")
        val prefs = mutablePreferencesOf(
            ModelConfigManager.CONFIG_LIST_KEY to """["responses"]""", key to Json.encodeToString(old),
        )
        assertEquals(true, ThinkingPresetSync.shouldMigrate(prefs))
        ModelConfigManager.migratePreferencesFromVersionTen(prefs)
        assertEquals(false, ThinkingPresetSync.shouldMigrate(prefs))
        val saved = Json.decodeFromString<ModelConfigData>(requireNotNull(prefs[key]))
        assertEquals(JsonArray(original + missing), Json.parseToJsonElement(saved.thinkingConfigurations))
        assertEquals("xhigh", saved.thinkingOptionId)
        for (model in listOf("gpt-5.6-sol", "gpt-5.6-terra", "gpt-5.6-luna", "gpt-6-luna", "gpt-6.1-terra")) {
            val mapping = ThinkingQualityMappingRegistry.resolve(provider.name, model, saved.thinkingConfigurations)
            assertNotNull(model, mapping.optionFor("xhigh"))
        }
        assertEquals(saved, ThinkingPresetSync.sync(saved))
    }

    @Test
    fun refreshesOnlyUntouchedSourceInPlaceAndAppendsNewIdsOnce() {
        val alias = terra.edit("id", "custom-thinking-copy")
        val first = ThinkingPresetSync.sync(config(rules(alias, custom)), rules(terra, luna))
        val edited = luna.edit("name", "自定义")
        val sorted = first.copy(thinkingConfigurations = rules(edited, custom, alias))
        val changed = terra.edit("name", "新版")
        val newRule = templates.first { it != terra && it != luna }
        val next = rules(newRule, changed, luna.edit("name", "新版"))
        val synced = ThinkingPresetSync.sync(sorted, next)
        assertEquals(rules(edited, custom, alias.edit("name", "新版"), newRule), synced.thinkingConfigurations)
        assertEquals(synced, ThinkingPresetSync.sync(synced, next))
    }

    @Test
    fun disabledAliasAndCustomOptionsDoNotGainASecondEnabledRule() {
        val disabled = JsonObject(terra.edit("id", "custom-thinking-1") + ("enabled" to JsonPrimitive(false)))
        val modified = JsonObject(luna.edit("id", "custom-thinking-2") + ("options" to JsonArray(
            luna.getValue("options").jsonArray.take(1)
        )))
        val wrapped = """{"rules":${rules(disabled, modified)},"extra":{"keep":true}}"""
        val synced = ThinkingPresetSync.sync(config(wrapped))
        val result = Json.parseToJsonElement(synced.thinkingConfigurations).jsonObject
        assertEquals(Json.parseToJsonElement(wrapped).jsonObject["extra"], result["extra"])
        assertEquals(JsonArray(listOf(disabled, modified) + templates.filterNot { it == terra || it == luna }), result["rules"])
    }

    @Test
    fun removedAndClearedRulesStayAbsentAcrossCatalogChanges() {
        val first = ThinkingPresetSync.onSave(config(defaults))
        val deleted = ThinkingPresetSync.onSave(first.copy(thinkingConfigurations = rules(custom)), first)
        val fresh = Json.parseToJsonElement("""{"id":"future","control":"toggle_only","match":{"modelId":["new"]}}""").jsonObject
        val later = JsonArray(templates + fresh).toString()
        assertEquals(rules(custom, fresh), ThinkingPresetSync.sync(deleted, later).thinkingConfigurations)
        val cleared = ThinkingPresetSync.onSave(first.copy(thinkingConfigurations = "[]"), first)
        val restored = Json.decodeFromString<ModelConfigData>(Json.encodeToString(cleared))
        assertEquals("[]", ThinkingPresetSync.sync(restored, later).thinkingConfigurations)
    }

    @Test
    fun unknownSingleObjectIsKeptFirstAndInvalidOrEmptyListsAreNeverFilled() {
        val migrated = ThinkingPresetSync.sync(config(custom.toString()), rules(terra))
        assertEquals(rules(custom, terra), migrated.thinkingConfigurations)
        for (input in listOf("[]", "", "{", "[null]", """{"rules":[],"future":1}""", """{"rules":false}""")) {
            assertEquals(config(input), ThinkingPresetSync.sync(config(input)))
        }
    }

    @Test
    fun changedCatalogResyncsVersionElevenWithoutRewritingDamagedNeighbors() = runBlocking {
        val key = stringPreferencesKey("config_responses")
        val broken = stringPreferencesKey("config_broken")
        val prefs = mutablePreferencesOf(
            ModelConfigManager.CONFIG_LIST_KEY to """["broken","responses"]""",
            stringPreferencesKey("thinking_preset_catalog") to "old",
            key to Json.encodeToString(config(rules(custom))), broken to "{",
        )
        assertEquals(true, ThinkingPresetSync.shouldMigrate(prefs))
        val after = ThinkingPresetSync.migrate(prefs)
        assertEquals(false, ThinkingPresetSync.shouldMigrate(after))
        assertEquals("{", after[broken])
        val saved = Json.decodeFromString<ModelConfigData>(requireNotNull(after[key]))
        assertEquals(JsonArray(listOf(custom) + templates), Json.parseToJsonElement(saved.thinkingConfigurations))
    }

    @Test
    fun changingProviderStartsNewHistoryAndChangingEndpointDoesNotUndoDeletions() {
        val first = ThinkingPresetSync.onSave(config(defaults))
        val deepSeek = ApiProviderType.DEEPSEEK
        val switched = first.copy(
            apiProviderType = deepSeek, apiProviderTypeId = deepSeek.name,
            thinkingConfigurations = ModelConfigManager.nextThinkingRulesForProvider(first, deepSeek.name),
        )
        val saved = ThinkingPresetSync.onSave(switched, first)
        assertEquals(ThinkingPresetSync.onSave(switched.copy(thinkingPresetHistory = null)), saved)
        val chat = Json.parseToJsonElement(saved.thinkingConfigurations).jsonArray.filterNot {
            it.jsonObject.id() == "deepseek-responses-reasoning-effort"
        }
        val changed = saved.copy(thinkingConfigurations = JsonArray(chat).toString(), apiEndpoint = "https://example.invalid/responses")
        assertEquals(changed.thinkingConfigurations, ModelConfigManager.nextThinkingRulesForProvider(changed, deepSeek.name))
        assertEquals(changed.thinkingConfigurations, ThinkingPresetSync.sync(changed).thinkingConfigurations)
    }
}
