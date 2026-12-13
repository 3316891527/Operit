package com.ai.assistance.operit.data.preferences

import android.content.Context
import com.ai.assistance.operit.api.chat.keypool.ApiKeyAvailabilityStatus
import com.ai.assistance.operit.api.chat.keypool.ApiKeyInfo
import com.ai.assistance.operit.api.chat.keypool.MultiApiKeyProvider
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.jsonObject
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.config.model.ModelConfigGroup
import com.ai.assistance.operit.data.config.model.ModelConfigSelection
import com.ai.assistance.operit.data.config.model.ModelConfigSummary
import com.ai.assistance.operit.data.model.FunctionType
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ModelConfigSummariesFlowTest {

    @Test
    fun `active config summaries subscription receives created and updated models`() = runBlocking {
        val preferences = MutableStateFlow<Preferences>(mutablePreferencesOf())
        val dataStore = TestPreferencesDataStore(preferences)
        val json = Json { ignoreUnknownKeys = true; isLenient = true }
        val firstConfigId = "first-config"
        val thinkingConfigurations = """[{"id":"think-1","label":"Low"}]"""
        val firstConfig =
            ModelConfigData(
                id = firstConfigId,
                name = "first",
                modelName = "model-a",
                apiProviderType = ApiProviderType.OPENAI_GENERIC,
                thinkingConfigurations = thinkingConfigurations,
                thinkingOptionId = "think-1",
            )
        dataStore.updateData { current ->
            current.toMutablePreferences().apply {
                set(stringPreferencesKey("config_$firstConfigId"), json.encodeToString(firstConfig))
                set(ModelConfigManager.CONFIG_LIST_KEY, json.encodeToString(listOf(firstConfigId)))
            }
        }

        val context = testContext()
        val manager = ModelConfigManager(context, dataStore)
        val emissions = Channel<List<ModelConfigSummary>>(Channel.UNLIMITED)
        val collector = launch {
            manager.configSummariesFlow.take(3).collect { emissions.send(it) }
        }

        val initialSummaries = emissions.receive()
        assertEquals(listOf(firstConfigId), initialSummaries.map { it.id })
        assertEquals("model-a", initialSummaries.single().modelName)
        assertEquals(thinkingConfigurations, initialSummaries.single().thinkingConfigurations)
        assertEquals("think-1", initialSummaries.single().thinkingOptionId)

        val secondConfigId = manager.createConfig("second")
        val afterCreateSummaries = emissions.receive()
        assertEquals(listOf(firstConfigId, secondConfigId), afterCreateSummaries.map { it.id })

        manager.updateConfigBase(firstConfigId, "renamed")
        val afterUpdateSummaries = emissions.receive()
        assertEquals("renamed", afterUpdateSummaries.first().name)
        assertEquals("second", afterUpdateSummaries.last().name)
        assertEquals(thinkingConfigurations, afterUpdateSummaries.first().thinkingConfigurations)
        assertEquals("think-1", afterUpdateSummaries.first().thinkingOptionId)
        collector.join()
    }

    @Test
    fun `legacy imports are committed once and remain visible in group summaries`() = runBlocking {
        val preferences = MutableStateFlow<Preferences>(mutablePreferencesOf())
        val dataStore = TestPreferencesDataStore(preferences)
        val json = Json { ignoreUnknownKeys = true; isLenient = true }
        val validGroup = ModelConfigGroup(id = "group-a", name = "Group A")
        val existingConfig =
            ModelConfigData(id = "existing", name = "Existing", groupId = validGroup.id)

        dataStore.updateData { current ->
            current.toMutablePreferences().apply {
                set(ModelConfigManager.CONFIG_GROUPS_KEY, json.encodeToString(listOf(validGroup)))
                set(
                    stringPreferencesKey("config_${existingConfig.id}"),
                    json.encodeToString(existingConfig),
                )
                set(
                    ModelConfigManager.CONFIG_LIST_KEY,
                    json.encodeToString(listOf(existingConfig.id)),
                )
            }
        }

        val context = testContext()
        val manager = ModelConfigManager(context, dataStore, prepareModelBindings = {})
        val updatesBeforeImport = dataStore.updateCount
        val legacyPayload =
            """
            [
              {"id":"legacy","name":"Legacy"},
              {"id":"blank","name":"Blank","groupId":"   "},
              {"id":"orphan","name":"Orphan","groupId":"missing-group"},
              {"id":"grouped","name":"Grouped","groupId":"group-a"},
              {"id":"existing","name":"Existing updated"}
            ]
            """.trimIndent()

        assertEquals(Triple(4, 1, 0), manager.importConfigs(legacyPayload))
        assertEquals(updatesBeforeImport + 1, dataStore.updateCount)

        val summaries = manager.configSummariesFlow.first()
        assertEquals(
            listOf("existing", "legacy", "blank", "orphan", "grouped"),
            summaries.map { it.id },
        )
        assertEquals(
            listOf(null, null, null, null, validGroup.id),
            summaries.map { it.groupId },
        )
        assertEquals("Existing updated", summaries.first().name)
        assertEquals(null, manager.getModelConfig("existing")?.groupId)
        assertEquals(null, manager.getModelConfig("orphan")?.groupId)
    }

    @Test
    fun `export includes groups and import recreates missing groups`() = runBlocking {
        val sourceStore = TestPreferencesDataStore(MutableStateFlow<Preferences>(mutablePreferencesOf()))
        val context = testContext()
        val source = ModelConfigManager(context, sourceStore)
        val groupId = source.createConfigGroup("Remote")
        val configId = source.createConfig("Remote model", groupId)

        val exported = source.exportAllConfigs()

        val targetStore = TestPreferencesDataStore(MutableStateFlow<Preferences>(mutablePreferencesOf()))
        val target = ModelConfigManager(context, targetStore, prepareModelBindings = {})
        assertEquals(Triple(1, 0, 0), target.importConfigs(exported))
        assertEquals(listOf(groupId), target.configGroupsFlow.first().map { it.id })
        assertEquals(groupId, target.getModelConfig(configId)?.groupId)
    }

    @Test
    fun `group candidates track selection and organization without hiding existing bindings`() = runBlocking {
        withTimeout(5_000) {
            val dataStore = TestPreferencesDataStore(MutableStateFlow<Preferences>(mutablePreferencesOf()))
            val json = Json { ignoreUnknownKeys = true; isLenient = true }
            // Duplicate names must not merge groups. An empty group must stay empty.
            val groupA = ModelConfigGroup("group-a", "Same name")
            val groupB = ModelConfigGroup("group-b", "Same name")
            val emptyGroup = ModelConfigGroup("empty", "Empty")
            val groups = listOf(groupA, groupB, emptyGroup)
            val configs = listOf(
                ModelConfigData(id = "default", name = "Default", modelName = "deepseek-flash"),
                ModelConfigData(id = "grok", name = "Grok", groupId = groupA.id, modelName = "grok-4.5"),
                ModelConfigData(id = "other", name = "Other", groupId = groupB.id),
                ModelConfigData(id = "claude", name = "Claude", groupId = groupA.id),
            )
            dataStore.updateData { current ->
                current.toMutablePreferences().apply {
                    set(ModelConfigManager.CONFIG_GROUPS_KEY, json.encodeToString(groups))
                    set(ModelConfigManager.CONFIG_LIST_KEY, json.encodeToString(configs.map { it.id }))
                    configs.forEach { config ->
                        set(stringPreferencesKey("config_${config.id}"), json.encodeToString(config))
                    }
                }
            }
            val manager = ModelConfigManager(testContext(), dataStore)
            manager.setSelectedConfigGroup(groupA.id)
            val emissions = Channel<ModelConfigSelection>(Channel.UNLIMITED)
            val collector = launch {
                manager.configSelectionFlow.take(7).collect { emissions.send(it) }
            }

            val initial = emissions.receive()
            assertEquals(groupA, initial.selectedGroup)
            assertEquals(listOf("grok", "claude"), initial.availableConfigs.map { it.id })
            assertEquals("deepseek-flash", initial.allConfigs.first { it.id == "default" }.modelName)

            manager.setSelectedConfigGroup(groupB.id)
            val otherGroup = emissions.receive()
            assertEquals(groupB.id, otherGroup.selectedGroupId)
            assertEquals(listOf("other"), otherGroup.availableConfigs.map { it.id })

            manager.setSelectedConfigGroup(emptyGroup.id)
            val empty = emissions.receive()
            assertEquals(emptyGroup, empty.selectedGroup)
            assertEquals(emptyList<String>(), empty.availableConfigs.map { it.id })
            assertEquals(configs.map { it.id }, empty.allConfigs.map { it.id })

            manager.setSelectedConfigGroup(null)
            val ungrouped = emissions.receive()
            assertEquals(null, ungrouped.selectedGroupId)
            assertEquals(listOf("default"), ungrouped.availableConfigs.map { it.id })

            manager.setSelectedConfigGroup(groupA.id)
            assertEquals(listOf("grok", "claude"), emissions.receive().availableConfigs.map { it.id })
            dataStore.updateData { current ->
                current.toMutablePreferences().apply {
                    set(ModelConfigManager.CONFIG_GROUPS_KEY, json.encodeToString(
                        listOf(groupA.copy(name = "Renamed"), groupB, emptyGroup)
                    ))
                    set(stringPreferencesKey("config_grok"), json.encodeToString(configs[1].copy(groupId = groupB.id)))
                }
            }
            val reorganized = emissions.receive()
            assertEquals("Renamed", reorganized.selectedGroup?.name)
            assertEquals(listOf("claude"), reorganized.availableConfigs.map { it.id })
            assertEquals(configs.map { it.id }, reorganized.allConfigs.map { it.id })

            // A persisted selection whose group is removed uses the same ungrouped rules as summaries.
            dataStore.updateData { current ->
                current.toMutablePreferences().apply {
                    set(ModelConfigManager.CONFIG_GROUPS_KEY, json.encodeToString(listOf(groupB, emptyGroup)))
                }
            }
            val removed = emissions.receive()
            assertEquals(null, removed.selectedGroupId)
            assertEquals(listOf("default", "claude"), removed.availableConfigs.map { it.id })
            collector.join()
        }
    }

    @Test
    fun `editing the model list migrates old selections before writing the new list`() = runBlocking {
        val config = ModelConfigData(id = "test", name = "Test", modelName = "a, b, original, expensive-fast")
        val key = stringPreferencesKey("config_test")
        val dataStore = TestPreferencesDataStore(MutableStateFlow<Preferences>(mutablePreferencesOf(
            key to Json.encodeToString(config),
            ModelConfigManager.CONFIG_LIST_KEY to Json.encodeToString(listOf(config.id)),
        )))
        val mappingKey = FunctionalConfigManager.FUNCTION_CONFIG_MAPPING
        val functionPrefs = mutablePreferencesOf(mappingKey to """{"CHAT":{"configId":"test","modelIndex":2}}""")
        val manager = ModelConfigManager(testContext(), dataStore) {
            val oldJson = requireNotNull(dataStore.data.first()[key])
            val oldConfig = Json.decodeFromString<ModelConfigData>(oldJson)
            FunctionalConfigManager.migratePreferencesFromVersionOne(functionPrefs, mapOf(config.id to oldConfig.modelName))
        }

        manager.updateModelConfig(config.id, config.apiKey, config.apiEndpoint, "original, b, expensive-fast")

        val binding = Json.decodeFromString<Map<String, FunctionConfigMapping>>(requireNotNull(functionPrefs[mappingKey]))
            .getValue(FunctionType.CHAT.name)
        val updated = requireNotNull(manager.getModelConfig(config.id))
        assertEquals("original", binding.modelId)
        assertEquals("original, b, expensive-fast", updated.modelName)
        assertEquals("original", binding.resolveModelId(updated.modelName))
    }

    @Test
    fun `v7 upgrade preserves unknown fields inactive keys and explicit deletion`() {
        val legacy = stringPreferencesKey("config_old")
        val cleared = stringPreferencesKey("config_cleared")
        val preferences = mutablePreferencesOf(
            ModelConfigManager.CONFIG_LIST_KEY to """["old","cleared"]""",
            legacy to """{"id":"old","name":"Legacy","apiKey":"fake-parked","useMultipleApiKeys":true,
                "apiKeyPool":[{"id":"existing","key":"fake-disabled","isEnabled":false,"usageCount":5}],
                "future":{"value":42}}""",
            cleared to """{"id":"cleared","name":"Cleared","apiKey":"fake-old","apiKeys":[]}""",
        )
        ModelConfigManager.migratePreferencesFromVersionSeven(preferences)
        val raw = requireNotNull(preferences[legacy])
        val json = ModelConfigManager.json
        val config = json.decodeFromString<ModelConfigData>(raw)
        assertEquals(json.parseToJsonElement("""{"value":42}"""), json.parseToJsonElement(raw).jsonObject["future"])
        assertEquals(listOf("fake-disabled", "fake-parked"), config.apiKeys.map { it.key })
        assertEquals(5L, config.apiKeys.first().usageCount)
        assertEquals(false, config.apiKeys.any { it.isEnabled })
        assertEquals("", config.apiKey)
        assertEquals(emptyList<ApiKeyInfo>(), json.decodeFromString<ModelConfigData>(requireNotNull(preferences[cleared])).apiKeys)
        ModelConfigManager.migratePreferencesFromVersionSeven(preferences)
        assertEquals(raw, preferences[legacy])
    }

    @Test
    fun `legacy list and grouped backup preserve key identity on repeated import and export`() = runBlocking {
        val store = TestPreferencesDataStore(MutableStateFlow<Preferences>(mutablePreferencesOf()))
        val manager = ModelConfigManager(testContext(), store, prepareModelBindings = {})
        val legacy = """[{"id":"old","name":"Old","apiKey":"fake-active",
            "apiKeyPool":[{"id":"parked","key":"fake-off","availabilityStatus":"UNAVAILABLE"}]}]"""
        val grouped = """{"groups":[{"id":"g","name":"Test"}],"configs":[
            {"id":"grouped","groupId":"g","name":"Grouped","apiKey":"fake-unused","useMultipleApiKeys":true,
            "apiKeyPool":[{"id":"k","key":"fake-in-pool","usageCount":8}]}]}"""
        for ((id, payload) in listOf("old" to legacy, "grouped" to grouped)) {
            assertEquals(Triple(1, 0, 0), manager.importConfigs(payload))
            val original = manager.requireModelConfig(id)
            assertEquals(listOf(true, false), original.apiKeys.map { it.isEnabled })
            assertEquals(Triple(0, 1, 0), manager.importConfigs(payload))
            assertEquals(original.apiKeys, manager.requireModelConfig(id).apiKeys)
        }
        val old = manager.requireModelConfig("old")
        val groupedConfig = manager.requireModelConfig("grouped")
        assertEquals(ApiKeyAvailabilityStatus.UNAVAILABLE, old.apiKeys.last().availabilityStatus)
        assertEquals("g", groupedConfig.groupId)
        assertEquals(8L, groupedConfig.apiKeys.first().usageCount)
        assertEquals(Triple(0, 2, 0), manager.importConfigs(manager.exportAllConfigs()))
        assertEquals(old.apiKeys, manager.requireModelConfig("old").apiKeys)
        assertEquals(groupedConfig.apiKeys, manager.requireModelConfig("grouped").apiKeys)
    }

    @Test
    fun `connection drafts cannot update an imported replacement or a deleted profile`() = runBlocking {
        val store = TestPreferencesDataStore(MutableStateFlow<Preferences>(mutablePreferencesOf()))
        val manager = ModelConfigManager(testContext(), store, prepareModelBindings = {})
        val original = ModelConfigData(id = "old", name = "Test", apiKey = "fake-original", apiEndpoint = "https://a.invalid")
        suspend fun replace(config: ModelConfigData) {
            manager.importConfigs(Json.encodeToString(listOf(config)))
        }
        replace(original)
        val source = manager.requireModelConfig(original.id)
        for (other in listOf(
            original.copy(apiEndpoint = "https://b.invalid"),
            original.copy(apiKey = "fake-imported"),
            original.copy(apiProviderTypeId = ApiProviderType.OPENAI.name),
            original.copy(customHeaders = """{"X-Test":"changed"}"""),
        )) {
            replace(other)
            val replacement = manager.requireModelConfig(original.id)
            assertEquals(true, runCatching { manager.requireKeyEditorSource(source) }.exceptionOrNull() is IllegalArgumentException)
            assertEquals(true, runCatching { manager.updateApiKeys(source, emptyList()) }.exceptionOrNull() is IllegalArgumentException)
            assertEquals(true, runCatching { manager.updateWorkspaceHeaders(source, "{}") }.exceptionOrNull() is IllegalArgumentException)
            assertEquals(replacement, manager.requireModelConfig(original.id))
        }
        store.updateData { mutablePreferencesOf(ModelConfigManager.CONFIG_LIST_KEY to "[]") }
        assertEquals(true, runCatching { manager.updateApiKeys(source, source.apiKeys) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(null, store.data.first()[stringPreferencesKey("config_old")])
    }

    @Test
    fun `copy resets statistics and key ids but preserves marks and stays independent`() = runBlocking {
        val store = TestPreferencesDataStore(MutableStateFlow<Preferences>(mutablePreferencesOf()))
        val manager = ModelConfigManager(testContext(), store, prepareModelBindings = {})
        val keys = listOf(
            ApiKeyInfo("a", "fake-a", usageCount = 8, lastUsed = 17, errorCount = 1),
            ApiKeyInfo("b", "fake-b", isEnabled = false, availabilityStatus = ApiKeyAvailabilityStatus.UNAVAILABLE),
        )
        val config = ModelConfigData(id = "src", name = "Source", currentKeyIndex = 1).withApiKeys(keys)
        manager.importConfigs(Json.encodeToString(listOf(config)))
        val copy = manager.requireModelConfig(manager.copyWorkspaceConfig(config.id, "Copy"))
        assertEquals(0, copy.currentKeyIndex)
        assertEquals(false, copy.apiKeys.any { item -> keys.any { it.id == item.id } })
        assertEquals(keys.map { it.copy(id = "", lastUsed = 0, usageCount = 0, errorCount = 0) }, copy.apiKeys.map { it.copy(id = "") })
        manager.updateApiKeys(copy, emptyList())
        assertEquals(keys, manager.requireModelConfig(config.id).apiKeys)
        assertEquals(emptyList<ApiKeyInfo>(), manager.requireModelConfig(copy.id).apiKeys)
    }

    @Test
    fun `live pool cannot pick credentials from a changed endpoint`() = runBlocking {
        val store = TestPreferencesDataStore(MutableStateFlow<Preferences>(mutablePreferencesOf()))
        val manager = ModelConfigManager(testContext(), store, prepareModelBindings = {})
        val config = ModelConfigData(id = "src", name = "Source", apiEndpoint = "https://a.invalid")
            .withApiKeys(listOf(ApiKeyInfo("a", "fake-a"), ApiKeyInfo("b", "fake-b")))
        manager.importConfigs(Json.encodeToString(listOf(config)))
        val pool = MultiApiKeyProvider(config, manager)
        assertEquals(2, pool.getCandidateKeyCount())
        val changed = config.copy(apiEndpoint = "https://b.invalid")
        manager.importConfigs(Json.encodeToString(listOf(changed)))
        assertEquals(true, runCatching { pool.getApiKey() }.exceptionOrNull() is IllegalStateException)
        assertEquals(true, runCatching { manager.advanceKeyIndex(config, 1) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(0, manager.requireModelConfig(changed.id).currentKeyIndex)
    }

    private fun testContext(): Context =
        Mockito.mock(Context::class.java).also { context ->
            Mockito.`when`(context.applicationContext).thenReturn(context)
        }

    private class TestPreferencesDataStore(
        private val preferences: MutableStateFlow<Preferences>
    ) : DataStore<Preferences> {
        var updateCount: Int = 0
            private set

        override val data = preferences.asStateFlow()

        override suspend fun updateData(
            transform: suspend (Preferences) -> Preferences
        ): Preferences {
            val updated = transform(preferences.value)
            updateCount++
            preferences.value = updated
            return updated
        }
    }
}
