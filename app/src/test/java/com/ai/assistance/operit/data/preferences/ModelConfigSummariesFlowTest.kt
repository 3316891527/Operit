package com.ai.assistance.operit.data.preferences
import com.ai.assistance.operit.data.config.model.forModel
import com.ai.assistance.operit.data.config.model.RequestOverrides
import com.ai.assistance.operit.data.collects.ModelThinkingConfigDefaults

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.core.agent.SubagentConfiguration
import com.ai.assistance.operit.core.agent.SubagentLimits
import com.ai.assistance.operit.core.agent.SubagentModel
import com.ai.assistance.operit.core.agent.SubagentPreset
import com.ai.assistance.operit.data.config.model.ModelConfigExport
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
import org.junit.After
import org.junit.Before
import org.mockito.Mockito
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ModelConfigSummariesFlowTest {
    private var systemLog = false
    private var fileLog = false

    @Before
    fun disableAndroidLogging() {
        systemLog = AppLogger.enableSystemLog
        fileLog = AppLogger.enableFileLogging
        AppLogger.enableSystemLog = false
        AppLogger.enableFileLogging = false
    }

    @After
    fun restoreLogging() {
        AppLogger.enableSystemLog = systemLog
        AppLogger.enableFileLogging = fileLog
    }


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
    fun `legacy import repairs missing presets but copies and backups preserve later deletions`() = runBlocking {
        val manager = backupManager(emptyStore(), agentStore())
        val old = ModelConfigData(
            id = "old", name = "Responses", apiProviderType = ApiProviderType.OPENAI_RESPONSES,
            modelName = "gpt-6.1-terra", thinkingOptionId = "xhigh",
            thinkingConfigurations = """[{"id":"mine","match":{"modelId":["other"]},"control":"unsupported"}]""",
        )
        assertEquals(Triple(1, 0, 0), manager.importConfigs(Json.encodeToString(listOf(old))))
        val repaired = manager.requireModelConfig(old.id)
        assertEquals(true, "openai-responses-terra" in repaired.thinkingConfigurations)
        assertEquals("xhigh", repaired.thinkingOptionId)
        manager.updateThinkingConfigurations(old.id, old.thinkingConfigurations)
        val copyId = manager.copyWorkspaceConfig(old.id, "副本")
        val copied = manager.requireModelConfig(copyId)
        manager.saveModelConfig(copied.copy(name = "改名", thinkingPresetHistory = null))
        val target = backupManager(emptyStore(), agentStore())
        assertEquals(Triple(2, 0, 0), target.importConfigs(manager.exportAllConfigs()))
        for (id in listOf(old.id, copyId)) {
            val restored = target.requireModelConfig(id)
            assertEquals(old.thinkingConfigurations, restored.thinkingConfigurations)
            assertEquals(copied.thinkingPresetHistory, restored.thinkingPresetHistory)
        }
    }

    @Test
    fun `export includes groups and import recreates missing groups`() = runBlocking {
        val sourceStore = TestPreferencesDataStore(MutableStateFlow<Preferences>(mutablePreferencesOf()))
        val source = backupManager(sourceStore, agentStore())
        val groupId = source.createConfigGroup("Remote")
        val configId = source.createConfig("Remote model", groupId)

        val exported = source.exportAllConfigs()

        val targetStore = TestPreferencesDataStore(MutableStateFlow<Preferences>(mutablePreferencesOf()))
        val target = backupManager(targetStore, agentStore())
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
    fun `v8 upgrade preserves unknown fields inactive keys and explicit deletion`() {
        val legacy = stringPreferencesKey("config_old")
        val cleared = stringPreferencesKey("config_cleared")
        val preferences = mutablePreferencesOf(
            ModelConfigManager.CONFIG_LIST_KEY to """["old","cleared"]""",
            legacy to """{"id":"old","name":"Legacy","apiKey":"fake-parked","useMultipleApiKeys":true,
                "apiKeyPool":[{"id":"existing","key":"fake-disabled","isEnabled":false,"usageCount":5}],
                "future":{"value":42}}""",
            cleared to """{"id":"cleared","name":"Cleared","apiKey":"fake-old","apiKeys":[]}""",
        )
        ModelConfigManager.migratePreferencesFromVersionEight(preferences)
        val raw = requireNotNull(preferences[legacy])
        val json = ModelConfigManager.json
        val config = json.decodeFromString<ModelConfigData>(raw)
        assertEquals(json.parseToJsonElement("""{"value":42}"""), json.parseToJsonElement(raw).jsonObject["future"])
        assertEquals(listOf("fake-disabled", "fake-parked"), config.apiKeys.map { it.key })
        assertEquals(5L, config.apiKeys.first().usageCount)
        assertEquals(false, config.apiKeys.any { it.isEnabled })
        assertEquals("", config.apiKey)
        assertEquals(emptyList<ApiKeyInfo>(), json.decodeFromString<ModelConfigData>(requireNotNull(preferences[cleared])).apiKeys)
        ModelConfigManager.migratePreferencesFromVersionEight(preferences)
        assertEquals(raw, preferences[legacy])
    }

    @Test
    fun `legacy list and grouped backup preserve key identity on repeated import and export`() = runBlocking {
        val store = TestPreferencesDataStore(MutableStateFlow<Preferences>(mutablePreferencesOf()))
        val manager = backupManager(store, agentStore())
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
    fun legacyClockIsPersistedOnlyForModelsPresentBeforeTheEdit() = runBlocking {
        val existing = "gpt-6.3-astra"
        val added = "relay/GPT-6-3-ASTRA"
        val source = ModelConfigData(id = "legacy-clock", name = "Responses", modelName = "plain,$existing",
            apiProviderType = ApiProviderType.OPENAI_RESPONSES, enablePersistentClock = true,
            thinkingConfigurations = ModelThinkingConfigDefaults.forProvider("OPENAI_RESPONSES"))
        val key = stringPreferencesKey("config_${source.id}")
        val data = TestPreferencesDataStore(MutableStateFlow<Preferences>(mutablePreferencesOf(
            key to Json.encodeToString(source),
            ModelConfigManager.CONFIG_LIST_KEY to Json.encodeToString(listOf(source.id)),
        )))
        val manager = ModelConfigManager(testContext(), data, prepareModelBindings = {})
        manager.updateModelConfig(source.id, "", source.apiEndpoint, "$added,$existing,plain")
        val persisted = Json.decodeFromString<ModelConfigData>(requireNotNull(data.data.first()[key]))
        assertEquals(false, persisted.enablePersistentClock)
        assertEquals(setOf(existing), persisted.modelOverrides.keys)
        assertEquals(false, persisted.forModel(added).enablePersistentClock)
        assertEquals(true, persisted.forModel(existing).enablePersistentClock)
    }

    @Test
    fun `persistent clock opt in survives model edits but not connection changes`() = runBlocking {
        val store = emptyStore()
        val manager = ModelConfigManager(testContext(), store, prepareModelBindings = {})
        val original = ModelConfigData(
            id = "responses", name = "Responses", modelName = "gpt-6.3-astra",
            thinkingConfigurations = ModelThinkingConfigDefaults.forProvider("OPENAI_RESPONSES"),
            apiProviderType = ApiProviderType.OPENAI_RESPONSES, apiEndpoint = "https://a.invalid/v1/responses",
        )
        manager.importConfigs(Json.encodeToString(listOf(original)))
        assertEquals(false, manager.requireModelConfig(original.id).enablePersistentClock)
        suspend fun save(source: ModelConfigData, provider: ApiProviderType) = manager.updateApiSettingsFull(
            configId = source.id, apiEndpoint = source.apiEndpoint, modelName = source.modelName,
            apiProviderType = provider, expectedEndpoint = source.apiEndpoint, expectedProviderId = source.apiProviderTypeId,
            providerSwitchSource = source.takeIf { provider != it.apiProviderType },
            mnnForwardType = 0, mnnThreadCount = 4, llamaThreadCount = 4, llamaContextSize = 2048, llamaGpuLayers = 0,
            enableDirectImageProcessing = false, enableDirectAudioProcessing = false, enableDirectVideoProcessing = false,
            enableGoogleSearch = false, enableCodexWebSearch = false, enableClaude1hPromptCache = false,
            enableToolCall = true, enableStreamOutput = true,
        )
        manager.saveModelOverrides(manager.requireModelConfig(original.id), original.modelName, RequestOverrides(clock = true))
        assertEquals(true, manager.requireModelConfig(original.id).forModel(original.modelName).enablePersistentClock)
        val edited = manager.updateModelConfig(original.id, "", original.apiEndpoint, "gpt-6.3-astra, gpt-6.1-sol")
        assertEquals(true, edited.forModel(original.modelName).enablePersistentClock)
        assertEquals(false, edited.forModel("gpt-6.1-sol").enablePersistentClock)
        val moved = manager.updateModelConfig(original.id, "", "https://b.invalid/v1/responses", original.modelName)
        assertEquals(false, moved.forModel(original.modelName).enablePersistentClock)
        val optedIn = manager.saveModelOverrides(moved, original.modelName, RequestOverrides(clock = true))
        val withHeaders = manager.updateWorkspaceHeaders(optedIn, """{"X-Test":"sample"}""")
        val target = ApiProviderType.OPENAI_RESPONSES_GENERIC
        assertEquals(true, runCatching { save(optedIn, target) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(withHeaders, manager.requireModelConfig(original.id))
        val switched = save(withHeaders, target)
        assertEquals(false, switched.enablePersistentClock)
        assertEquals(false, switched.hasProviderCredentials)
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

    @Test
    fun `assigning other functions uses the exact chat model and preserves embedding and reasoning`() = runBlocking {
        val context = testContext()
        val chat = FunctionConfigMapping("chat-profile", modelIndex = 0, modelId = "chosen",
            enableThinking = true, thinkingOptionId = "high")
        val embedding = FunctionConfigMapping("embedding-profile", modelIndex = 2, modelId = "vector-model")
        val others = FunctionConfigMapping("old-profile", modelIndex = 3, modelId = "old-model",
            enableThinking = true, thinkingOptionId = "medium")
        val before = FunctionType.values().associateWith { others } + mapOf(
            FunctionType.CHAT to chat,
            FunctionType.MEMORY_EMBEDDING to embedding,
            FunctionType.AUDIO_RECOGNITION to others.copy(enableThinking = false),
        )
        val store = functionStore(before)
        val manager = FunctionalConfigManager(context, store)
        val models = ModelConfigManager(context, emptyStore(), prepareModelBindings = {})
        models.importConfigs(Json.encodeToString(listOf(ModelConfigData(
            id = chat.configId, name = "Chat", modelName = "first, chosen, other",
            modelOrder = listOf("chosen", "first", "other"),
        ))))

        assertEquals(true, manager.assignOtherFunctionsToChatModel(models))
        assertEquals(1, store.updateCount)
        val after = manager.functionConfigMappingWithIndexFlow.first()
        assertEquals(before.mapValues { (function, binding) ->
            if (function == FunctionType.CHAT || function == FunctionType.MEMORY_EMBEDDING) binding
            else binding.copy(configId = chat.configId, modelIndex = 1, modelId = "chosen")
        }, after)

        manager.setConfigForFunction(FunctionType.CHAT, chat.configId, 0, "first")
        assertEquals(after.getValue(FunctionType.SUMMARY), manager.getConfigMappingForFunction(FunctionType.SUMMARY))
    }

    @Test
    fun `assigning with a legacy chat index stores the selected raw model ID`() = runBlocking {
        val context = testContext()
        val chat = FunctionConfigMapping("chat-profile", modelIndex = 1)
        val store = functionStore(mapOf(FunctionType.CHAT to chat))
        val manager = FunctionalConfigManager(context, store)
        val models = ModelConfigManager(context, emptyStore(), prepareModelBindings = {})
        models.importConfigs(Json.encodeToString(listOf(ModelConfigData(
            id = chat.configId, name = "Chat", modelName = "first, second",
        ))))

        assertEquals(true, manager.assignOtherFunctionsToChatModel(models))
        assertEquals(chat, manager.getConfigMappingForFunction(FunctionType.CHAT))
        assertEquals("", manager.getConfigMappingForFunction(FunctionType.MEMORY_EMBEDDING).configId)
        assertEquals(chat.copy(modelId = "second"), manager.getConfigMappingForFunction(FunctionType.TITLE_GENERATION))
    }

    @Test
    fun `invalid chat bindings never overwrite existing function assignments`() = runBlocking {
        val context = testContext()
        val models = ModelConfigManager(context, emptyStore(), prepareModelBindings = {})
        models.importConfigs(Json.encodeToString(listOf(
            ModelConfigData(id = "chat-profile", name = "Chat", modelName = "first, replacement"),
            ModelConfigData(id = "empty-profile", name = "Empty", modelName = ""),
        )))
        val invalid = listOf(
            FunctionConfigMapping("chat-profile", modelIndex = 1, modelId = "removed"),
            FunctionConfigMapping("chat-profile", modelIndex = 2),
            FunctionConfigMapping("empty-profile"),
            FunctionConfigMapping("deleted-profile", modelId = "removed"),
            FunctionConfigMapping(""),
        )
        for (chat in invalid) {
            val store = functionStore(mapOf(
                FunctionType.CHAT to chat,
                FunctionType.SUMMARY to FunctionConfigMapping("keep", modelId = "keep-model"),
                FunctionType.MEMORY_EMBEDDING to FunctionConfigMapping("embedding", modelId = "vector-model"),
            ))
            val manager = FunctionalConfigManager(context, store)
            val before = store.data.first()
            assertEquals(false, manager.assignOtherFunctionsToChatModel(models))
            assertEquals(before, store.data.first())
        }
    }

    private fun functionStore(mapping: Map<FunctionType, FunctionConfigMapping>) = TestPreferencesDataStore(
        MutableStateFlow<Preferences>(mutablePreferencesOf(
            FunctionalConfigManager.FUNCTION_CONFIG_MAPPING to Json.encodeToString(mapping.mapKeys { it.key.name }),
        )),
    )

    private val backupJson = Json { encodeDefaults = true }

    private fun emptyStore() = TestPreferencesDataStore(MutableStateFlow<Preferences>(mutablePreferencesOf()))

    private fun agentStore(snapshot: SubagentConfiguration = SubagentConfiguration()): TestPreferencesDataStore {
        val preferences = mutablePreferencesOf(stringPreferencesKey("configuration") to backupJson.encodeToString(snapshot))
        return TestPreferencesDataStore(MutableStateFlow<Preferences>(preferences))
    }

    private fun backupManager(
        models: DataStore<Preferences>,
        agents: DataStore<Preferences>,
        functions: DataStore<Preferences>? = null,
    ): ModelConfigManager {
        val context = testContext()
        return ModelConfigManager(
            context, models,
            functionalProvider = functions?.let { store -> { FunctionalConfigManager(context, store) } },
            subagentProvider = { SubagentPreferences(context, agents) },
        ) {}
    }

    private fun sampleBackup(): ModelConfigExport = ModelConfigExport(
        groups = listOf(ModelConfigGroup("a", "First"), ModelConfigGroup("b", "Second")),
        configs = listOf(
            ModelConfigData(id = "one", name = "One", groupId = "a", modelName = "shared"),
            ModelConfigData(id = "two", name = "Two", groupId = "b", modelName = "shared"),
        ),
        subagent = SubagentConfiguration(
            presets = listOf(SubagentPreset("p", "Review", "Review changes", "预设\nIFLOW", enabled = false)),
            models = listOf(
                SubagentModel("m1", "one", "shared", "read", "limit", enabled = false, supplementalPrompt = "第一组\n提示词"),
                SubagentModel("m2", "two", "shared", "write", supplementalPrompt = "第二组"),
                SubagentModel("m3", "two", "removed", "archived", supplementalPrompt = "保留已移除型号的说明"),
            ),
            autoArchiveCompleted = false,
            limits = SubagentLimits(maxRunning = 9, maxPerChat = 5, maxDepth = 4, executionTimeoutMinutes = 30),
        ),
    )

    @Test
    fun `subagent backup keeps identities prompts flags and limits across repeated round trips`() = runBlocking {
        val sample = sampleBackup()
        val snapshot = requireNotNull(sample.subagent)
        val source = backupManager(emptyStore(), agentStore(snapshot))
        source.importConfigs(Json.encodeToString(sample.copy(subagent = null)))
        val encoded = source.exportAllConfigs()
        assertEquals(snapshot, backupJson.decodeFromString<ModelConfigExport>(encoded).subagent)
        val store = agentStore()
        val target = backupManager(emptyStore(), store)
        repeat(2) { index ->
            val result = target.importBackup(encoded)
            assertEquals(if (index == 0) Triple(2, 0, 0) else Triple(0, 2, 0), result.counts)
            assertEquals(BackupSectionOutcome.RESTORED, result.subagent)
            assertEquals(snapshot, SubagentPreferences(testContext(), store).configuration.first())
            assertEquals(snapshot, backupJson.decodeFromString<ModelConfigExport>(target.exportAllConfigs()).subagent)
        }
    }

    @Test
    fun `explicit empty subagent snapshot overwrites without prompting`() = runBlocking {
        val models = emptyStore()
        val local = requireNotNull(sampleBackup().subagent)
        val agents = agentStore(local)
        val manager = backupManager(models, agents)
        val encoded = backupJson.encodeToString(sampleBackup().copy(subagent = SubagentConfiguration()))
        val replaced = manager.importBackup(encoded)
        assertEquals(Triple(2, 0, 0), replaced.counts)
        assertEquals(BackupSectionOutcome.UNCHANGED, replaced.functions)
        assertEquals(BackupSectionOutcome.RESTORED, replaced.subagent)
        assertEquals(1, agents.updateCount)
        assertEquals(SubagentConfiguration(), SubagentPreferences(testContext(), agents).configuration.first())
    }

    @Test
    fun `old arrays and grouped objects never request a choice or access subagent storage`() = runBlocking {
        val manager = ModelConfigManager(
            testContext(), emptyStore(),
            functionalProvider = { error("Unexpected function access") },
            subagentProvider = { error("Unexpected subagent access") },
        ) {}
        val sample = sampleBackup().copy(subagent = null)
        for (content in listOf(Json.encodeToString(sample.configs), Json.encodeToString(sample))) {
            val result = manager.importBackup(content)
            assertEquals(BackupSectionOutcome.UNCHANGED, result.functions)
            assertEquals(BackupSectionOutcome.UNCHANGED, result.subagent)
        }
    }

    @Test
    fun `invalid subagent sections are rejected before any write`() = runBlocking {
        val models = emptyStore()
        val agents = agentStore()
        val manager = backupManager(models, agents)
        val sample = sampleBackup()
        val snapshot = requireNotNull(sample.subagent)
        val model = snapshot.models.first()
        val preset = snapshot.presets.first()
        val invalid = listOf(
            snapshot.copy(models = listOf(model, model.copy(id = "duplicate"))),
            snapshot.copy(models = listOf(model, model.copy(configId = "two"))),
            snapshot.copy(models = listOf(model.copy(configId = "missing"))),
            snapshot.copy(models = listOf(model.copy(supplementalPrompt = "x".repeat(16_001)))),
            snapshot.copy(presets = listOf(preset, preset)),
            snapshot.copy(presets = listOf(preset.copy(systemPrompt = ""))),
            snapshot.copy(limits = SubagentLimits(maxRunning = 1, maxPerChat = 2)),
            snapshot.copy(presets = List(33) { preset.copy(id = "p$it") }),
            snapshot.copy(models = List(65) { model.copy(id = "m$it", modelName = "name$it") }),
        ).map { backupJson.encodeToString(sample.copy(subagent = it)) } +
            listOf(
                """{"configs":[],"subagent":{}}""",
                """{"configs":[],"subagent":null}""",
                """{"other":"not a model backup"}""",
                backupJson.encodeToString(sample).replace("\"enabled\"", "\"unknownFlag\""),
            )
        for (content in invalid) {
            val failure = runCatching {
                manager.importBackup(content)
            }.exceptionOrNull()
            assertEquals(true, failure is IllegalArgumentException)
            assertEquals("Invalid model backup", failure?.message)
        }
        assertEquals(0, models.updateCount)
        assertEquals(0, agents.updateCount)
    }

    @Test
    fun `storage failures distinguish no write from models only and never clear local prompts`() = runBlocking {
        val models = emptyStore()
        val agents = agentStore(SubagentConfiguration(presets = listOf(SubagentPreset("local", "Local", "Test", "本机提示词"))))
        val original = agents.data.first()
        val manager = backupManager(models, agents)
        val encoded = backupJson.encodeToString(sampleBackup())
        models.failUpdates = true
        val failure = runCatching { manager.importBackup(encoded) }.exceptionOrNull()
        assertEquals(true, failure is IllegalArgumentException)
        assertEquals(0, agents.updateCount)
        models.failUpdates = false
        agents.failUpdates = true
        val result = manager.importBackup(encoded)
        assertEquals(Triple(2, 0, 0), result.counts)
        assertEquals(BackupSectionOutcome.FAILED, result.subagent)
        assertEquals(listOf("one", "two"), manager.configListFlow.first())
        assertEquals(original, agents.data.first())
    }

    private fun completeBackup(): ModelConfigExport {
        val original = sampleBackup()
        val bindings = FunctionType.values().associate { function ->
            function.name to when (function) {
                FunctionType.CHAT -> FunctionConfigMapping("one", 1, true, "xhigh", "shared")
                FunctionType.MEMORY_EMBEDDING -> FunctionConfigMapping("")
                else -> FunctionConfigMapping("two", 0, false, "medium", "shared")
            }
        }
        return original.copy(
            configs = listOf(original.configs.first().copy(
                modelName = "other,shared", modelOrder = listOf("shared", "other"),
            ), original.configs.last()),
            formatVersion = 2, functionalConfigs = bindings,
        )
    }

    @Test
    fun `v2 replaces both stores and keeps exact model ids order and thinking across exports`() = runBlocking {
        val expected = completeBackup()
        val functions = emptyStore()
        val agents = agentStore()
        val manager = backupManager(emptyStore(), agents, functions)
        var encoded = backupJson.encodeToString(expected)
        repeat(2) { index ->
            val result = manager.importBackup(encoded)
            assertEquals(if (index == 0) Triple(2, 0, 0) else Triple(0, 2, 0), result.counts)
            assertEquals(BackupSectionOutcome.RESTORED, result.functions)
            assertEquals(BackupSectionOutcome.RESTORED, result.subagent)
            val actual = FunctionalConfigManager(testContext(), functions).functionConfigMappingWithIndexFlow.first()
            assertEquals(expected.functionalConfigs, actual.mapKeys { it.key.name })
            assertEquals(listOf("shared", "other"), manager.requireModelConfig("one").modelOrder)
            encoded = manager.exportAllConfigs()
            val exported = backupJson.decodeFromString<ModelConfigExport>(encoded)
            assertEquals(2, exported.formatVersion)
            assertEquals(expected.functionalConfigs, exported.functionalConfigs)
            assertEquals(expected.subagent, exported.subagent)
        }
        val before = functions.data.first()
        manager.importConfigs(Json.encodeToString(expected.configs))
        assertEquals(before, functions.data.first())
    }

    @Test
    fun `v2 rejects incomplete unknown and ambiguous bindings before writing anything`() = runBlocking {
        val models = emptyStore()
        val agents = agentStore()
        val functions = emptyStore()
        val manager = backupManager(models, agents, functions)
        val sample = completeBackup()
        val all = requireNotNull(sample.functionalConfigs)
        val invalid = listOf(
            sample.copy(formatVersion = 3), sample.copy(formatVersion = 1), sample.copy(functionalConfigs = null),
            sample.copy(functionalConfigs = all - "CHAT"), sample.copy(functionalConfigs = all + ("NEW" to FunctionConfigMapping("one"))),
            sample.copy(functionalConfigs = all + ("CHAT" to FunctionConfigMapping("outside"))),
            sample.copy(functionalConfigs = all + ("CHAT" to FunctionConfigMapping(""))),
            sample.copy(functionalConfigs = all + ("CHAT" to FunctionConfigMapping("one", -1))),
            sample.copy(configs = sample.configs + sample.configs.first()),
        ).map { backupJson.encodeToString(it) } +
            backupJson.encodeToString(sample).replace("\"modelIndex\"", "\"unknownIndex\"")
        for (payload in invalid) {
            assertEquals(true, runCatching { manager.importBackup(payload) }.exceptionOrNull() is IllegalArgumentException)
        }
        assertEquals(listOf(0, 0, 0), listOf(models.updateCount, functions.updateCount, agents.updateCount))
    }

    @Test
    fun `failed function write still restores agents and retry does not duplicate models`() = runBlocking {
        val functions = emptyStore().apply { failUpdates = true }
        val agents = agentStore()
        val manager = backupManager(emptyStore(), agents, functions)
        val payload = backupJson.encodeToString(completeBackup())
        val first = manager.importBackup(payload)
        assertEquals(BackupSectionOutcome.FAILED, first.functions)
        assertEquals(BackupSectionOutcome.RESTORED, first.subagent)
        functions.failUpdates = false
        agents.failUpdates = true
        val next = manager.importBackup(payload)
        assertEquals(Triple(0, 2, 0), next.counts)
        assertEquals(BackupSectionOutcome.RESTORED, next.functions)
        assertEquals(BackupSectionOutcome.FAILED, next.subagent)
    }

    private fun testContext(): Context =
        Mockito.mock(Context::class.java).also { context ->
            Mockito.`when`(context.applicationContext).thenReturn(context)
            Mockito.`when`(context.getString(R.string.mw_import_error)).thenReturn("Invalid model backup")
        }

    private class TestPreferencesDataStore(
        private val preferences: MutableStateFlow<Preferences>
    ) : DataStore<Preferences> {
        var failUpdates: Boolean = false
        var updateCount: Int = 0
            private set

        override val data = preferences.asStateFlow()

        override suspend fun updateData(
            transform: suspend (Preferences) -> Preferences
        ): Preferences {
            val updated = transform(preferences.value)
            if (failUpdates) throw java.io.IOException("Write failed")
            updateCount++
            preferences.value = updated
            return updated
        }
    }
}
