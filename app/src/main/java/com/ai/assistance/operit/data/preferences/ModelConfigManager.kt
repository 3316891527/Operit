package com.ai.assistance.operit.data.preferences
import com.ai.assistance.operit.data.config.model.RequestOverrides
import com.ai.assistance.operit.data.config.model.WalletAmount
import com.ai.assistance.operit.data.config.model.normalizeOverrides
import com.ai.assistance.operit.data.config.model.onTargetEdited
import com.ai.assistance.operit.data.config.model.toCatalogSummary
import com.ai.assistance.operit.data.config.model.overridesFor
import com.ai.assistance.operit.data.config.model.supportsModelClock
import com.ai.assistance.operit.data.config.model.walletIdentity
import com.ai.assistance.operit.data.config.model.withOverride

import com.ai.assistance.operit.core.extensions.toolpkg.ToolPkgAiProviderRegistry
import android.content.Context
import com.ai.assistance.operit.core.agent.validateBackup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import com.ai.assistance.operit.api.chat.keypool.ApiKeyCooldownRecovery
import com.ai.assistance.operit.api.chat.protocol.openai.responses.astra.ClockProtocolStore
import com.ai.assistance.operit.api.chat.model.ThinkingQualityControl
import com.ai.assistance.operit.api.chat.model.ThinkingQualityMappingRegistry
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.R
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ai.assistance.operit.data.collects.ApiProviderConfigs
import com.ai.assistance.operit.data.collects.LegacyThinkingPresets
import com.ai.assistance.operit.data.collects.ModelThinkingConfigDefaults
import com.ai.assistance.operit.data.config.model.CustomParameterData
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.config.model.getModelList
import com.ai.assistance.operit.data.stats.TokenUsageRepository
import com.ai.assistance.operit.data.config.model.ModelConfigDefaults
import com.ai.assistance.operit.data.config.model.ModelConfigExport
import com.ai.assistance.operit.data.config.model.ModelConfigGroup
import com.ai.assistance.operit.data.config.model.ModelConfigSelection
import com.ai.assistance.operit.data.config.model.ModelConfigSummary
import com.ai.assistance.operit.data.config.model.ModelParameter
import com.ai.assistance.operit.data.config.model.ParameterCategory
import com.ai.assistance.operit.data.config.model.ParameterValueType
import com.ai.assistance.operit.data.config.model.StandardModelParameters
import com.ai.assistance.operit.data.config.model.SummarySectionOverride
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.api.chat.keypool.ApiKeyInfo
import java.io.IOException
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.json.JSONArray
import org.json.JSONObject

// 为ModelConfig创建专用的DataStore
private val Context.modelConfigDataStore: DataStore<Preferences> by
        versionedPreferencesDataStore(
                name = "model_configs",
                currentVersion = 11,
                afterSchema = listOf(ThinkingPresetSync),
        ) { appContext ->
            preferenceSchemaMigration { version, preferences ->
                when (version) {
                    0 -> ModelConfigManager.migratePreferencesFromVersionZero(appContext, preferences)
                    1 -> ModelConfigManager.migratePreferencesFromVersionOne(preferences)
                    2 -> ModelConfigManager.migratePreferencesFromVersionTwo(preferences)
                    3 -> ModelConfigManager.migratePreferencesFromVersionThree(preferences)
                    4 -> ModelConfigManager.migratePreferencesFromVersionFour(preferences)
                    5 -> ModelConfigManager.migratePreferencesFromVersionFive(
                        preferences,
                        enableStreamOutput = !ApiPreferences.getInstance(appContext).readLegacyDisableStreamOutput(),
                    )
                    6 -> ModelConfigManager.migratePreferencesFromVersionSix(preferences)
                    7 -> ModelConfigManager.migratePreferencesFromVersionSeven(preferences)
                    8 -> ModelConfigManager.migratePreferencesFromVersionEight(preferences)
                    9 -> ModelConfigManager.migratePreferencesFromVersionNine(preferences)
                    10 -> ModelConfigManager.migratePreferencesFromVersionTen(preferences)
                    else -> missingPreferencesSchemaMigration(version)
                }
            }
        }

internal enum class BackupSectionOutcome { UNCHANGED, RESTORED, FAILED }

internal data class ModelBackupImportResult(
    val counts: Triple<Int, Int, Int>,
    val functions: BackupSectionOutcome,
    val subagent: BackupSectionOutcome,
)

class ModelConfigManager internal constructor(
        private val context: Context,
        configDataStore: DataStore<Preferences>,
        // 独立存储只导出显式关联的功能绑定，不能混入另一个配置库的数据。
        functionalProvider: (() -> FunctionalConfigManager)? = null,
        subagentProvider: () -> SubagentPreferences = { SubagentPreferences(context) },
        walletStoreProvider: () -> WalletReadingStore = { WalletReadingStore.local(context) },
    private val prepareModelBindings: suspend () -> Unit,
) {
    constructor(
        context: Context,
        configDataStore: DataStore<Preferences> = context.modelConfigDataStore,
    ) : this(
        context, configDataStore,
        functionalProvider = { FunctionalConfigManager(context) },
        prepareModelBindings = {
            FunctionalConfigManager(context).functionConfigMappingWithIndexFlow.first()
            context.characterCardDataStore.data.first()
        },
    )

    private val functions by lazy { functionalProvider?.invoke() }
    private val subagents by lazy(subagentProvider)
    private val walletStore by lazy(walletStoreProvider)
    private val configDataStore = configDataStore
    private val tokenUsageRepository = TokenUsageRepository.getInstance(context.applicationContext)

    // 提供context访问器
    val appContext: Context
        get() = context

    // 定义key
    companion object {
        private const val MODEL_BACKUP_VERSION = 2
        // 配置相关key
        val CONFIG_LIST_KEY = stringPreferencesKey("config_list")
        val CONFIG_GROUPS_KEY = stringPreferencesKey("config_groups")
        val SELECTED_CONFIG_GROUP_KEY = stringPreferencesKey("selected_config_group")
        private val COLLAPSED_CONFIG_GROUPS_KEY = stringSetPreferencesKey("workspace_collapsed_groups")
        private const val UNGROUPED_WORKSPACE_KEY = "__ungrouped__"

        // 默认值
        const val DEFAULT_CONFIG_ID = "default"
        const val DEFAULT_CONFIG_NAME = "model_config_default_name"

        // Default API provider type
        private val DEFAULT_API_PROVIDER_TYPE = ApiProviderType.DEEPSEEK
        private const val OPENAI_CHAT_REASONING_EFFORT_RULE_ID = "openai-chat-reasoning-effort"
        private const val DEEPSEEK_CHAT_REASONING_EFFORT_RULE_ID = "deepseek-reasoning-effort"
        private const val DEEPSEEK_RESPONSES_REASONING_EFFORT_RULE_ID = "deepseek-responses-reasoning-effort"
        private val OPENAI_CHAT_PROVIDER_TYPES =
                setOf(ApiProviderType.OPENAI.name, ApiProviderType.OPENAI_GENERIC.name)
        private val OPENAI_CHAT_MATCHER_FIELDS =
                setOf(
                        "match",
                        "modelId",
                         "modelPrefix",
                        "modelContains",
                        "modelSuffix",
                        "modelRegex",
                        "firstSegment",
                        "lastSegmentPrefix",
                        "lastSegmentContains",
                        "lastSegmentRegex",
                )

        internal val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        internal fun migratePreferencesFromVersionZero(
                context: Context,
                preferences: MutablePreferences
        ) {
            val configList = preferences[CONFIG_LIST_KEY]?.let { json.decodeFromString<List<String>>(it) }
                    ?: emptyList()
            if (configList.isNotEmpty()) return

            val defaultConfigKey = stringPreferencesKey("config_${DEFAULT_CONFIG_ID}")
            if (preferences[defaultConfigKey].isNullOrBlank()) {
                val defaultConfig = createFreshDefaultConfig(context)
                preferences[defaultConfigKey] = json.encodeToString(defaultConfig)
            }
            preferences[CONFIG_LIST_KEY] = json.encodeToString(listOf(DEFAULT_CONFIG_ID))
        }

        internal fun createFreshDefaultConfig(context: Context): ModelConfigData {
            return ModelConfigData(
                    id = DEFAULT_CONFIG_ID,
                    name = context.getString(R.string.model_config_default_name),
                    apiKey = "",
                    apiEndpoint = ApiPreferences.DEFAULT_API_ENDPOINT,
                    apiProviderType = DEFAULT_API_PROVIDER_TYPE,
                    apiProviderTypeId = DEFAULT_API_PROVIDER_TYPE.name,
                    enableToolCall = ModelConfigDefaults.DEFAULT_ENABLE_TOOL_CALL,
                    hasCustomParameters = false,
                    maxTokensEnabled = false,
                    temperatureEnabled = false,
                    topPEnabled = false,
                    topKEnabled = false,
                    presencePenaltyEnabled = false,
                    frequencyPenaltyEnabled = false,
                    repetitionPenaltyEnabled = false,
                    maxTokens = StandardModelParameters.DEFAULT_MAX_TOKENS,
                    temperature = StandardModelParameters.DEFAULT_TEMPERATURE,
                    topP = StandardModelParameters.DEFAULT_TOP_P,
                    topK = StandardModelParameters.DEFAULT_TOP_K,
                    presencePenalty = StandardModelParameters.DEFAULT_PRESENCE_PENALTY,
                    frequencyPenalty = StandardModelParameters.DEFAULT_FREQUENCY_PENALTY,
                    repetitionPenalty = StandardModelParameters.DEFAULT_REPETITION_PENALTY,
                    customParameters = "[]",
                    thinkingConfigurations = thinkingRulesForProvider(DEFAULT_API_PROVIDER_TYPE.name),
                    thinkingOptionId = firstThinkingOptionIdForProvider(DEFAULT_API_PROVIDER_TYPE.name)
            )
        }

        internal fun migratePreferencesFromVersionOne(preferences: MutablePreferences) {
            val configIds = preferences[CONFIG_LIST_KEY]?.let { json.decodeFromString<List<String>>(it) }
                    ?: emptyList()

            configIds.forEach { configId ->
                val configKey = stringPreferencesKey("config_${configId}")
                val configJson = preferences[configKey] ?: return@forEach
                val config = json.decodeFromString<ModelConfigData>(RetiredProviderMigration.rewriteConfig(configJson))
                val currentThinkingConfigurations = config.thinkingConfigurations.trim()
                val thinkingConfigurations =
                        if (currentThinkingConfigurations.isNotEmpty() && currentThinkingConfigurations != "[]") {
                            config.thinkingConfigurations
                        } else {
                            thinkingRulesForProvider(config.apiProviderTypeId)
                        }
                val thinkingOptionId =
                        if (currentThinkingConfigurations.isNotEmpty() && currentThinkingConfigurations != "[]") {
                            config.thinkingOptionId
                        } else {
                            firstThinkingOptionIdForModel(config.apiProviderTypeId, config.modelName)
                        }
                if (thinkingConfigurations == config.thinkingConfigurations &&
                                thinkingOptionId == config.thinkingOptionId) {
                    return@forEach
                }
                preferences[configKey] =
                        json.encodeToString(
                                config.copy(
                                        thinkingConfigurations = thinkingConfigurations,
                                        thinkingOptionId = thinkingOptionId
                                )
                        )
            }
        }

        internal fun migratePreferencesFromVersionTwo(preferences: MutablePreferences) {
            val configIds = preferences[CONFIG_LIST_KEY]?.let { json.decodeFromString<List<String>>(it) }
                    ?: emptyList()

            configIds.forEach { configId ->
                val configKey = stringPreferencesKey("config_${configId}")
                val configJson = preferences[configKey] ?: return@forEach
                val config = json.decodeFromString<ModelConfigData>(RetiredProviderMigration.rewriteConfig(configJson))
                val providerTypeId = config.apiProviderTypeId.trim().uppercase(Locale.US)
                if (providerTypeId !in OPENAI_CHAT_PROVIDER_TYPES) {
                    return@forEach
                }

                val migratedThinkingConfigurations =
                        migrateOpenAiChatThinkingConfigurations(
                                providerTypeId,
                                config.thinkingConfigurations
                        )
                if (migratedThinkingConfigurations == config.thinkingConfigurations) {
                    return@forEach
                }

                // Version 2 stored OpenAI Chat's built-in reasoning rule as model-agnostic.
                // Version 3 narrows the built-in rule set while leaving custom rules in place.
                val migratedMapping =
                        ThinkingQualityMappingRegistry.resolve(
                                config.apiProviderTypeId,
                                config.modelName,
                                migratedThinkingConfigurations
                        )
                val migratedThinkingOptionId =
                        if (migratedMapping.optionFor(config.thinkingOptionId) != null) {
                            config.thinkingOptionId
                        } else {
                            migratedMapping.options.firstOrNull()?.id.orEmpty()
                        }

                preferences[configKey] =
                        json.encodeToString(
                                config.copy(
                                        thinkingConfigurations = migratedThinkingConfigurations,
                                        thinkingOptionId = migratedThinkingOptionId
                                )
                        )
            }
        }

        private fun migrateOpenAiChatThinkingConfigurations(
                providerTypeId: String,
                thinkingConfigurations: String
        ): String {
            val sourceRules = thinkingRulesJsonArray(thinkingConfigurations)
            val currentRules = thinkingRulesJsonArray(thinkingRulesForProvider(providerTypeId))
            val existingCurrentRuleIds = currentRuleIds(sourceRules)
            val targetRules = JSONArray()
            var changed = false

            for (index in 0 until sourceRules.length()) {
                val sourceRule = sourceRules.optJSONObject(index)
                if (sourceRule == null) {
                    targetRules.put(sourceRules.get(index))
                    continue
                }

                if (isLegacyOpenAiChatReasoningRule(sourceRule)) {
                    for (currentIndex in 0 until currentRules.length()) {
                        val currentRule = currentRules.optJSONObject(currentIndex) ?: continue
                        val currentRuleId = currentRule.optString("id", "").trim()
                        if (currentRuleId !in existingCurrentRuleIds) {
                            targetRules.put(JSONObject(currentRule.toString()))
                        }
                    }
                    changed = true
                } else {
                    targetRules.put(JSONObject(sourceRule.toString()))
                }
            }

            return if (changed) targetRules.toString() else thinkingConfigurations
        }

        private fun currentRuleIds(rules: JSONArray): Set<String> {
            val ruleIds = mutableSetOf<String>()
            for (index in 0 until rules.length()) {
                val rule = rules.optJSONObject(index) ?: continue
                val ruleId = rule.optString("id", "").trim()
                if (ruleId.isNotEmpty() && !isLegacyOpenAiChatReasoningRule(rule)) {
                    ruleIds.add(ruleId)
                }
            }
            return ruleIds
        }

        private fun isLegacyOpenAiChatReasoningRule(rule: JSONObject): Boolean {
            val ruleId = rule.optString("id", "").trim()
            return ruleId == OPENAI_CHAT_REASONING_EFFORT_RULE_ID &&
                    OPENAI_CHAT_MATCHER_FIELDS.none(rule::has)
        }

        private fun thinkingRulesJsonArray(thinkingConfigurations: String): JSONArray {
            val text = thinkingConfigurations.trim().ifEmpty { "[]" }
            return when {
                text.startsWith("[") -> JSONArray(text)
                text.startsWith("{") -> {
                    val objectValue = JSONObject(text)
                    objectValue.optJSONArray("rules") ?: JSONArray().put(objectValue)
                }
                else -> JSONArray(text)
            }
        }

        // 升级时只迁移一次旧全局选择；迁移完成后请求只读取配置自己的值。
        internal fun migratePreferencesFromVersionFive(
            preferences: MutablePreferences,
            enableStreamOutput: Boolean,
        ) {
            val configIds = readConfigIdsForStreamMigration(preferences)
            configIds.forEach { configId ->
                val key = stringPreferencesKey("config_${configId}")
                val original = preferences[key] ?: return@forEach
                val fields = json.parseToJsonElement(original).jsonObject
                if ("enableStreamOutput" !in fields) {
                    preferences[key] = JsonObject(fields + ("enableStreamOutput" to JsonPrimitive(enableStreamOutput))).toString()
                }
            }
        }

        internal fun migratePreferencesFromVersionSix(preferences: MutablePreferences) =
            migrateThinkingPresets(preferences, LegacyThinkingPresets::replacement)

        internal fun migratePreferencesFromVersionSeven(preferences: MutablePreferences) =
            migrateThinkingPresets(preferences, LegacyThinkingPresets::replacementFromVersionSeven)

        internal fun migratePreferencesFromVersionNine(preferences: MutablePreferences) =
            migrateThinkingPresets(preferences, LegacyThinkingPresets::replacementFromVersionNine)

        internal fun migratePreferencesFromVersionTen(preferences: MutablePreferences) =
            ThinkingPresetSync.syncStored(preferences)

        private fun migrateThinkingPresets(
            preferences: MutablePreferences,
            replace: (String, String) -> String?,
        ) {
            val configIds = preferences[CONFIG_LIST_KEY]?.let { json.decodeFromString<List<String>>(it) }
                ?: emptyList()
            configIds.forEach { configId ->
                val key = stringPreferencesKey("config_$configId")
                val original = preferences[key] ?: return@forEach
                val config = json.decodeFromString<ModelConfigData>(original)
                val replacement = replace(config.apiProviderTypeId, config.thinkingConfigurations)
                    ?: return@forEach
                val updated = config.copy(thinkingConfigurations = replacement)
                val fields = json.parseToJsonElement(original).jsonObject
                preferences[key] = JsonObject(fields + mapOf(
                    "thinkingConfigurations" to JsonPrimitive(replacement),
                    "thinkingOptionId" to JsonPrimitive(resolveThinkingOptionIdForModels(updated)),
                )).toString()
            }
        }

        internal fun migratePreferencesFromVersionEight(preferences: MutablePreferences) {
            // 预览版曾把统一密钥标记为版本 8，仍需识别未经编辑的原版思考预设。
            // 已升级的预设不匹配旧指纹，不会再写入，更不会覆盖自定义规则。
            migrateThinkingPresets(preferences, LegacyThinkingPresets::replacementFromVersionSeven)
            val configIds = readConfigIdsForStreamMigration(preferences) + DEFAULT_CONFIG_ID
            configIds.distinct().forEach { configId ->
                val key = stringPreferencesKey("config_$configId")
                val original = preferences[key] ?: return@forEach
                val fields = json.parseToJsonElement(original).jsonObject
                if ("apiKeys" in fields) return@forEach
                val config = json.decodeFromString<ModelConfigData>(RetiredProviderMigration.rewriteConfig(original))
                val unified = config.withApiKeys(config.apiKeys)
                // 仅改密钥字段，保留其它字段（包括此版本无法识别的字段）。
                val keyFields = setOf("apiKey", "useMultipleApiKeys", "apiKeyPool", "apiKeys")
                val projected = json.parseToJsonElement(json.encodeToString(unified)).jsonObject
                preferences[key] = JsonObject(fields - keyFields + projected.filterKeys { it in keyFields }).toString()
            }
        }

        private fun readConfigIdsForStreamMigration(preferences: Preferences): List<String> =
            preferences[CONFIG_LIST_KEY]?.let { json.decodeFromString<List<String>>(it) } ?: emptyList()

        internal fun migratePreferencesFromVersionFour(preferences: MutablePreferences) {
            val configIds = preferences[CONFIG_LIST_KEY]?.let { json.decodeFromString<List<String>>(it) }
                ?: emptyList()
            configIds.forEach { configId ->
                val key = stringPreferencesKey("config_${configId}")
                val original = preferences[key] ?: return@forEach
                val migrated = RetiredProviderMigration.rewriteConfig(original)
                if (migrated != original) preferences[key] = migrated
            }
        }

        internal fun migratePreferencesFromVersionThree(preferences: MutablePreferences) {
            val configIds = preferences[CONFIG_LIST_KEY]?.let { json.decodeFromString<List<String>>(it) }
                    ?: emptyList()

            configIds.forEach { configId ->
                val configKey = stringPreferencesKey("config_${configId}")
                val configJson = preferences[configKey] ?: return@forEach
                val config = json.decodeFromString<ModelConfigData>(RetiredProviderMigration.rewriteConfig(configJson))
                if (!isDeepSeekProvider(config.apiProviderTypeId)) {
                    return@forEach
                }

                val thinkingConfigurations =
                        addDeepSeekResponsesThinkingRule(config.thinkingConfigurations)
                if (thinkingConfigurations == config.thinkingConfigurations) {
                    return@forEach
                }

                preferences[configKey] =
                        json.encodeToString(
                                config.copy(thinkingConfigurations = thinkingConfigurations)
                        )
            }
        }

        private fun isDeepSeekProvider(providerTypeId: String): Boolean =
                providerTypeId.equals(ApiProviderType.DEEPSEEK.name, ignoreCase = true)

        internal fun addDeepSeekResponsesThinkingRule(thinkingConfigurations: String): String {
            val sourceRules = thinkingRulesJsonArray(thinkingConfigurations)
            if (sourceRules.hasThinkingRuleId(DEEPSEEK_RESPONSES_REASONING_EFFORT_RULE_ID)) {
                return thinkingConfigurations
            }

            val defaultRules = thinkingRulesJsonArray(thinkingRulesForProvider(ApiProviderType.DEEPSEEK.name))
            val responsesRule = defaultRules.firstThinkingRuleById(DEEPSEEK_RESPONSES_REASONING_EFFORT_RULE_ID)
                    ?: return thinkingConfigurations

            val targetRules = JSONArray()
            var inserted = false
            for (index in 0 until sourceRules.length()) {
                val rule = sourceRules.optJSONObject(index)
                if (!inserted && rule?.optString("id", "") == DEEPSEEK_CHAT_REASONING_EFFORT_RULE_ID) {
                    targetRules.put(JSONObject(responsesRule.toString()))
                    inserted = true
                }
                targetRules.put(sourceRules.get(index))
            }

            return if (inserted) targetRules.toString() else thinkingConfigurations
        }

        private fun JSONArray.hasThinkingRuleId(ruleId: String): Boolean =
                firstThinkingRuleById(ruleId) != null

        private fun JSONArray.firstThinkingRuleById(ruleId: String): JSONObject? {
            for (index in 0 until length()) {
                val rule = optJSONObject(index) ?: continue
                if (rule.optString("id", "") == ruleId) {
                    return rule
                }
            }
            return null
        }

        internal fun thinkingRulesForProvider(providerTypeId: String): String =
                ModelThinkingConfigDefaults.forProvider(providerTypeId)

        internal fun firstThinkingOptionIdForProvider(providerTypeId: String): String =
                firstThinkingOptionIdForModel(providerTypeId, "")

        internal fun firstThinkingOptionIdForModel(
                providerTypeId: String,
                modelName: String,
                apiEndpoint: String = ""
        ): String {
                val rules = thinkingRulesForProvider(providerTypeId)
                return firstThinkingOptionIdForRules(providerTypeId, modelName, rules, apiEndpoint)
        }

        internal fun firstThinkingOptionIdForRules(
                providerTypeId: String,
                modelName: String,
                thinkingConfigurations: String,
                apiEndpoint: String = ""
        ): String {
                return ThinkingQualityMappingRegistry
                        .resolve(providerTypeId, modelName, apiEndpoint, thinkingConfigurations)
                        .options
                        .firstOrNull()
                        ?.id
                        .orEmpty()
        }

        // 同供应商只切换端点，不得重新插入已被主动移除的规则。
        internal fun nextThinkingRulesForProvider(
                current: ModelConfigData,
                providerTypeId: String,
        ): String = if (current.apiProviderTypeId == providerTypeId) {
            current.thinkingConfigurations
        } else {
            thinkingRulesForProvider(providerTypeId)
        }

        internal fun nextThinkingOptionIdForProvider(
                current: ModelConfigData,
                providerTypeId: String,
                modelName: String,
                apiEndpoint: String = ""
        ): String {
            val rules = nextThinkingRulesForProvider(current, providerTypeId)
            return resolveThinkingOptionIdForModels(
                current.copy(
                    apiProviderTypeId = providerTypeId,
                    modelName = modelName,
                    apiEndpoint = apiEndpoint,
                    thinkingConfigurations = rules,
                ),
                if (current.apiProviderTypeId == providerTypeId) current.thinkingOptionId else "",
            )
        }

        private fun thinkingMappingsForModels(config: ModelConfigData) =
            getModelList(config.modelName).map { model ->
                ThinkingQualityMappingRegistry.resolve(
                    config.apiProviderTypeId, model, config.apiEndpoint, config.thinkingConfigurations
                )
            }

        internal fun resolveThinkingOptionIdForModels(
            config: ModelConfigData,
            preferredOptionId: String = config.thinkingOptionId,
        ): String {
            // A config stores one preference for all its models. Checking only model zero
            // would erase a valid selection for another model when rules or ordering change.
            val mappings = thinkingMappingsForModels(config)
            if (mappings.any { it.control == ThinkingQualityControl.LEVELS && it.optionFor(preferredOptionId) != null }) {
                return preferredOptionId
            }
            return mappings.firstOrNull { it.control == ThinkingQualityControl.LEVELS }
                ?.resolveOptionId("").orEmpty()
        }

        internal fun validateThinkingOptionId(config: ModelConfigData, thinkingOptionId: String): String {
            val optionId = thinkingOptionId.trim()
            require(optionId.isEmpty() || thinkingMappingsForModels(config).any {
                it.control == ThinkingQualityControl.LEVELS && it.optionFor(optionId) != null
            }) {
                "Thinking option is not supported by the configured models: $optionId"
            }
            return resolveThinkingOptionIdForModels(config, optionId)
        }
    }

    // Json解析器，支持宽松模式
    private val json = ModelConfigManager.json

    // 获取所有配置ID列表
    val configListFlow: Flow<List<String>> =
            configDataStore.data.map { preferences ->
                val configList = preferences[CONFIG_LIST_KEY] ?: ""
                if (configList.isEmpty()) emptyList()
                else json.decodeFromString<List<String>>(configList)
            }

    // 所有配置摘要的响应式版本，保留完整列表以解析已有绑定。
    // 按分组筛选的选择器使用 configSelectionFlow 同步读取当前组与候选。
    val configSummariesFlow: Flow<List<ModelConfigSummary>> =
            configDataStore.data.map { preferences ->
                readConfigSummariesFromPrefs(preferences)
            }
    val configGroupsFlow: Flow<List<ModelConfigGroup>> =
            configDataStore.data.map { preferences ->
                preferences[CONFIG_GROUPS_KEY]
                        ?.let {
                            runCatching {
                                json.decodeFromString<List<ModelConfigGroup>>(it)
                            }.getOrNull()
                        }
                        .orEmpty()
            }

    val selectedConfigGroupFlow: Flow<String?> =
            configDataStore.data.map { preferences ->
                val validGroupIds = readGroups(preferences).mapTo(mutableSetOf()) { it.id }
                normalizeConfigGroupId(preferences[SELECTED_CONFIG_GROUP_KEY])
                        ?.takeIf { it in validGroupIds }
            }

    // Read the filter and candidates together so a group switch cannot display the previous group's list.
    val configSelectionFlow: Flow<ModelConfigSelection> =
            configDataStore.data.map { preferences ->
                val groups = readGroups(preferences)
                val selectedGroupId = normalizeConfigGroupId(preferences[SELECTED_CONFIG_GROUP_KEY])
                        ?.takeIf { id -> groups.any { it.id == id } }
                ModelConfigSelection(
                        allConfigs = readConfigSummariesFromPrefs(preferences),
                        groups = groups,
                        selectedGroupId = selectedGroupId,
                        workspaceConfigId = preferences[workspaceConfigKey(selectedGroupId)],
                )
            }

    private fun workspaceConfigKey(groupId: String?) =
        stringPreferencesKey("workspace_selected_config_${groupId.orEmpty()}")

    suspend fun setWorkspaceSelectedConfig(groupId: String?, configId: String) {
        configDataStore.edit { preferences ->
            if (readConfigSummariesFromPrefs(preferences).any { it.id == configId && it.groupId == groupId }) {
                preferences[workspaceConfigKey(groupId)] = configId
            }
        }
    }

    val collapsedConfigGroupsFlow: Flow<Set<String?>> = configDataStore.data.map { preferences ->
        preferences[COLLAPSED_CONFIG_GROUPS_KEY].orEmpty().mapTo(linkedSetOf()) {
            if (it == UNGROUPED_WORKSPACE_KEY) null else it
        }
    }

    suspend fun setConfigGroupCollapsed(groupId: String?, collapsed: Boolean) {
        configDataStore.edit { preferences ->
            val key = groupId ?: UNGROUPED_WORKSPACE_KEY
            val previous = preferences[COLLAPSED_CONFIG_GROUPS_KEY].orEmpty()
            preferences[COLLAPSED_CONFIG_GROUPS_KEY] = if (collapsed) previous + key else previous - key
        }
    }

    suspend fun setSelectedConfigGroup(groupId: String?) {
        val normalizedGroupId = normalizeConfigGroupId(groupId)
        configDataStore.edit { preferences ->
            val validGroupIds = readGroups(preferences).mapTo(mutableSetOf()) { it.id }
            require(normalizedGroupId == null || normalizedGroupId in validGroupIds) {
                "Unknown config group ID: $groupId"
            }
            if (normalizedGroupId == null) preferences.remove(SELECTED_CONFIG_GROUP_KEY)
            else preferences[SELECTED_CONFIG_GROUP_KEY] = normalizedGroupId
        }
    }

    private fun readConfigListFromPrefs(prefs: Preferences): List<String> {
        val configList = prefs[CONFIG_LIST_KEY] ?: ""
        return if (configList.isEmpty()) emptyList()
        else json.decodeFromString<List<String>>(configList)
    }

    private fun readConfigSummariesFromPrefs(prefs: Preferences): List<ModelConfigSummary> {
        val validGroupIds = readGroups(prefs).mapTo(mutableSetOf()) { it.id }
        return readConfigListFromPrefs(prefs).map { configId ->
            val configJson = prefs[stringPreferencesKey("config_${configId}")]
            val config =
                    if (configJson != null) {
                        try {
                            normalizeConfig(json.decodeFromString<ModelConfigData>(RetiredProviderMigration.rewriteConfig(configJson)))
                        } catch (_: Exception) {
                            fallbackConfigFor(configId)
                        }
                    } else {
                        fallbackConfigFor(configId)
                    }
            config.toCatalogSummary(
                    groupId = config.groupId?.takeIf { it in validGroupIds },
                    walletReadingId = prefs[walletReadingKey(configId)],
            )
        }
    }

    private fun normalizeConfigGroupId(groupId: String?): String? {
        return groupId?.trim()?.takeIf { it.isNotEmpty() }
    }

    // 先按旧列表解析已授权的 Clock，再执行编辑；写回时只保存模型级字段，不升高存储版本。
    private fun normalizeConfig(config: ModelConfigData): ModelConfigData {
        return config.withApiKeys(config.apiKeys).copy(groupId = normalizeConfigGroupId(config.groupId)).normalizeOverrides()
    }

    private fun fallbackConfigFor(configId: String): ModelConfigData {
        return if (configId == DEFAULT_CONFIG_ID) {
            createFreshDefaultConfig()
        } else {
            ModelConfigData(id = configId, name = context.getString(R.string.model_config_config_id, configId))
        }
    }

    // 从原有ApiPreferences创建默认配置
    private fun createFreshDefaultConfig(): ModelConfigData {
        return createFreshDefaultConfig(context)
    }

    // 保存配置
    private suspend fun onConnectionSaved(old: ModelConfigData, updated: ModelConfigData) {
        old.toolPkgGrantId?.takeIf { it != updated.toolPkgGrantId }?.let {
            ToolPkgAccountStore.remove(context, old.id, it)
        }
        ApiKeyCooldownRecovery.onConfigSaved(old, updated)
        if (old.apiProviderType == ApiProviderType.OPENAI_RESPONSES || old.apiProviderType == ApiProviderType.OPENAI_RESPONSES_GENERIC) {
            ClockProtocolStore.local(context)?.onSaved(old, updated)
        }
    }

    suspend fun saveModelConfig(config: ModelConfigData) {
        prepareModelBindings()
        val configKey = stringPreferencesKey("config_${config.id}")
        var previous: ModelConfigData? = null
        var normalized = normalizeConfig(config)
        var retiredWalletId: String? = null
        configDataStore.edit { preferences ->
            if (preferences[configKey] != null) {
                previous = readConfig(preferences, config.id)
                normalized = normalized.onTargetEdited(requireNotNull(previous))
            }
            normalized = ThinkingPresetSync.onSave(normalized, previous)
            retiredWalletId = preferences.detachWalletIfChanged(previous, normalized)
            preferences[configKey] = json.encodeToString(normalized)
        }
        removeRetiredWallet(retiredWalletId)
        previous?.let { onConnectionSaved(it, normalized) }
    }

    // 从DataStore加载配置
    private suspend fun loadConfigFromDataStore(configId: String): ModelConfigData? {
        val configKey = stringPreferencesKey("config_${configId}")
        return configDataStore.data.first().let { preferences ->
            val configJson = preferences[configKey]
            if (configJson != null) {
                try {
                    normalizeConfig(json.decodeFromString<ModelConfigData>(RetiredProviderMigration.rewriteConfig(configJson)))
                } catch (e: Exception) {
                    // 如果解析失败，回退到创建一个新配置
                    if (configId == DEFAULT_CONFIG_ID) {
                        createFreshDefaultConfig()
                    } else {
                        ModelConfigData(id = configId, name = context.getString(R.string.model_config_config_id, configId))
                    }
                }
            } else {
                if (configId == DEFAULT_CONFIG_ID) {
                    createFreshDefaultConfig()
                } else {
                    ModelConfigData(id = configId, name = context.getString(R.string.model_config_config_id, configId))
                }
            }
        }
    }

    private suspend fun updateConfigInternal(
            configId: String,
            writesModelList: Boolean = false,
            requireExisting: Boolean = false,
            transform: (ModelConfigData) -> ModelConfigData
    ): ModelConfigData {
        // 迁移需要读旧模型列表，须在开启配置写入事务前完成。
        if (writesModelList) prepareModelBindings()
        val configKey = stringPreferencesKey("config_${configId}")
        var updated: ModelConfigData? = null
        var previous: ModelConfigData? = null
        var retiredWalletId: String? = null
        configDataStore.edit { preferences ->
            val current = if (requireExisting) {
                requireStoredConfig(preferences, configId)
            } else {
                val configJson = preferences[configKey]
                if (configJson != null) {
                    try {
                        json.decodeFromString<ModelConfigData>(RetiredProviderMigration.rewriteConfig(configJson))
                    } catch (e: Exception) {
                        if (configId == DEFAULT_CONFIG_ID) {
                            createFreshDefaultConfig()
                        } else {
                            ModelConfigData(id = configId, name = context.getString(R.string.model_config_config_id, configId))
                        }
                    }
                } else {
                    if (configId == DEFAULT_CONFIG_ID) {
                        createFreshDefaultConfig()
                    } else {
                        ModelConfigData(id = configId, name = context.getString(R.string.model_config_config_id, configId))
                    }
                }
            }

            val edited = normalizeConfig(transform(normalizeConfig(current))).onTargetEdited(current)
            val transformed = ThinkingPresetSync.onSave(edited, current)
            val targetChanged = current.apiProviderTypeId != transformed.apiProviderTypeId ||
                current.apiEndpoint != transformed.apiEndpoint
            val thinkingChanged = targetChanged || current.modelName != transformed.modelName ||
                current.thinkingConfigurations != transformed.thinkingConfigurations
            val newConfig = if (thinkingChanged) {
                transformed.copy(
                    thinkingOptionId = resolveThinkingOptionIdForModels(transformed),
                )
            } else transformed
            retiredWalletId = preferences.detachWalletIfChanged(current, newConfig)
            preferences[configKey] = json.encodeToString(newConfig)
            previous = current
            updated = newConfig
        }
        removeRetiredWallet(retiredWalletId)
        previous?.let { old ->
            updated?.let { onConnectionSaved(old, it) }
        }
        return updated ?: ModelConfigData(id = configId, name = context.getString(R.string.model_config_config_id, configId))
    }

    // 获取指定ID的配置
    fun getModelConfigFlow(configId: String): Flow<ModelConfigData> {
        return configDataStore.data.map { preferences ->
            // 使用本次 Flow 发射的同一份快照，避免嵌套订阅读到另一次配置更新。
            readConfig(preferences, configId)
        }
    }

    // 获取指定ID的配置的非Flow版本
    /** 委派模型只接受实际存在且可解码的配置，不生成默认配置。 */
    suspend fun requireModelConfig(configId: String): ModelConfigData {
        return requireStoredConfig(configDataStore.data.first(), configId)
    }

    private fun requireStoredConfig(preferences: Preferences, configId: String): ModelConfigData {
        require(configId in readConfigListFromPrefs(preferences)) { "Model profile was deleted" }
        return decodeStoredConfig(preferences, configId)
    }

    private fun decodeStoredConfig(preferences: Preferences, configId: String): ModelConfigData {
        val raw = requireNotNull(preferences[stringPreferencesKey("config_$configId")]) { "Model profile data is missing" }
        val config = normalizeConfig(json.decodeFromString<ModelConfigData>(RetiredProviderMigration.rewriteConfig(raw)))
        require(config.id == configId) { "Model profile identity does not match" }
        return config
    }

    suspend fun getModelConfig(configId: String): ModelConfigData? {
        return loadConfigFromDataStore(configId)
    }

    // 更新API Key池的当前索引
    suspend fun updateConfigKeyIndex(configId: String, newIndex: Int) {
        updateConfigInternal(configId) { it.copy(currentKeyIndex = newIndex) }
    }

    suspend fun updateSingleApiKey(configId: String, apiKey: String): ModelConfigData {
        return updateConfigInternal(configId) { it.withLegacyApiKey(apiKey, selectSingle = true) }
    }

    // 草稿不能跨服务、端点或导入版本写回。轮转位置变化不影响编辑。
    private fun requireCredentialSource(current: ModelConfigData, source: ModelConfigData) {
        require(current.id == source.id && current.apiProviderTypeId == source.apiProviderTypeId &&
            current.apiEndpoint == source.apiEndpoint && current.customHeaders == source.customHeaders &&
            current.toolPkgAuthMethodId == source.toolPkgAuthMethodId && current.toolPkgGrantId == source.toolPkgGrantId &&
            current.apiKeys == source.apiKeys && current.modelOverrides == source.modelOverrides) { "Model connection changed during editing" }
    }

    internal suspend fun advanceKeyIndex(source: ModelConfigData, index: Int) {
        updateConfigInternal(source.id, requireExisting = true) {
            requireCredentialSource(it, source)
            it.copy(currentKeyIndex = index)
        }
    }

    internal suspend fun requireKeyEditorSource(source: ModelConfigData): ModelConfigData =
        requireModelConfig(source.id).also { requireCredentialSource(it, source) }

    internal suspend fun updateToolPkgAccount(source: ModelConfigData, methodId: String, grantId: String?): ModelConfigData =
        updateConfigInternal(source.id, requireExisting = true) { current ->
            requireCredentialSource(current, source)
            require(ApiProviderType.fromProviderTypeId(current.apiProviderTypeId) == null)
            current.copy(toolPkgAuthMethodId = methodId, toolPkgGrantId = grantId)
        }

    internal suspend fun updateApiKeys(source: ModelConfigData, apiKeys: List<ApiKeyInfo>): ModelConfigData =
        updateConfigInternal(source.id, requireExisting = true) {
            requireCredentialSource(it, source)
            it.withApiKeys(apiKeys)
        }

    // 聊天快捷操作只改命中的覆盖项；未覆盖时保持原有配置级写入行为。
    internal suspend fun editChatRequest(
        binding: FunctionConfigMapping,
        change: (ModelConfigData, String, RequestOverrides) -> ModelConfigData,
    ) = updateConfigInternal(binding.configId, requireExisting = true) { source ->
        val models = getModelList(source.modelName)
        val model = binding.modelId?.takeIf { it.isNotBlank() } ?: models.getOrNull(binding.modelIndex)
        if (model == null || model !in models) source
        else change(source, model, source.overridesFor(model))
    }

    internal suspend fun saveModelOverrides(source: ModelConfigData, model: String, draft: RequestOverrides) =
        updateConfigInternal(source.id, requireExisting = true) { current ->
            requireCredentialSource(current, source)
            require(current.thinkingConfigurations == source.thinkingConfigurations)
            require(!draft.clock || current.supportsModelClock(model))
            current.withOverride(model, draft)
        }

    private fun walletReadingKey(configId: String) = stringPreferencesKey("wallet_reading_$configId")

    internal val walletReadings: Flow<WalletReadings>
        get() = walletStore.readings

    internal suspend fun prepareWalletQuery(source: ModelConfigData): WalletQuery {
        val identity = requireNotNull(source.walletIdentity())
        val key = walletReadingKey(source.id)
        var query: WalletQuery? = null
        configDataStore.edit { preferences ->
            val current = requireStoredConfig(preferences, source.id)
            require(current.walletIdentity() == identity) { "余额查询账户已变更" }
            // 本机读数只使用随机记录 ID，不写入端点、凭据或其指纹。记录 ID 不参与配置导出。
            val readingId = preferences[key] ?: UUID.randomUUID().toString().also { preferences[key] = it }
            query = WalletQuery(current, readingId)
        }
        return checkNotNull(query)
    }

    internal suspend fun saveWalletQuery(query: WalletQuery, amount: WalletAmount?, checkedAt: Long): Boolean {
        var saved = false
        configDataStore.edit { preferences ->
            val source = query.config
            // 与账户编辑串行校验；即使更换后再选回同一密钥，旧查询也不能重新写入读数。
            if (preferences[walletReadingKey(source.id)] != query.readingId) return@edit
            val current = requireStoredConfig(preferences, source.id)
            if (current.walletIdentity() != source.walletIdentity()) return@edit
            // 在同一个配置快照下识别无索引的旧记录，清理中途退出时留下的数据。
            val activeIds = readConfigListFromPrefs(preferences).mapNotNullTo(mutableSetOf()) {
                preferences[walletReadingKey(it)]
            }
            walletStore.write(query.readingId, amount?.let { WalletReading(it, checkedAt) }, activeIds)
            saved = true
        }
        return saved
    }

    private fun MutablePreferences.detachWalletIfChanged(previous: ModelConfigData?, updated: ModelConfigData): String? {
        val key = walletReadingKey(updated.id)
        if (this[key] == null || (previous != null && previous.walletIdentity() == updated.walletIdentity())) return null
        return remove(key)
    }

    private suspend fun removeRetiredWallet(readingId: String?) {
        if (readingId == null) return
        // 仅在配置事务提交后清理，配置写入失败不应删除当前账户的读数。
        try {
            walletStore.remove(readingId)
        } catch (error: IOException) {
            // 索引已失效，清理失败不会令旧余额重新出现在界面上。
            AppLogger.w("ModelConfigManager", "本机余额记录清理失败：${error.javaClass.simpleName}")
        }
    }

    internal suspend fun saveWalletProtocol(source: ModelConfigData, protocol: String) =
        updateConfigInternal(source.id, requireExisting = true) { current ->
            requireCredentialSource(current, source)
            require(current.walletProtocol == source.walletProtocol)
            current.copy(walletProtocol = protocol)
        }

    internal suspend fun updateWorkspaceHeaders(source: ModelConfigData, headers: String): ModelConfigData =
        updateConfigInternal(source.id, requireExisting = true) {
            requireCredentialSource(it, source)
            it.copy(customHeaders = headers)
        }

    // 获取所有配置的摘要信息
    suspend fun getAllConfigSummaries(): List<ModelConfigSummary> {
        return readConfigSummariesFromPrefs(configDataStore.data.first())
    }

    // 创建新配置
    suspend fun createConfig(name: String, groupId: String? = null): String {
        val configId = UUID.randomUUID().toString()
        val normalizedGroupId = normalizeConfigGroupId(groupId)
        val newConfig =
                ModelConfigData(
                        id = configId,
                        name = name,
                        groupId = normalizedGroupId,
                        apiProviderType = ApiProviderType.OPENAI_GENERIC,
                        apiProviderTypeId = ApiProviderType.OPENAI_GENERIC.name,
                        thinkingConfigurations = thinkingRulesForProvider(ApiProviderType.OPENAI_GENERIC.name),
                        thinkingOptionId = firstThinkingOptionIdForProvider(ApiProviderType.OPENAI_GENERIC.name),
                        enableToolCall = ModelConfigDefaults.DEFAULT_ENABLE_TOOL_CALL
                )

        return insertConfig(newConfig)
    }

    // 新建和复制都只写一次，不能先写入空模板再异步修改提供商或密钥。
    internal suspend fun createWorkspaceConfig(name: String, groupId: String?, providerId: String): String {
        val provider = ApiProviderType.fromProviderTypeId(providerId)
        val endpoint = if (provider == null) ToolPkgAiProviderRegistry.active.value[providerId.trim().lowercase()]?.extras?.defaultEndpoint.orEmpty()
            else ApiProviderConfigs.getDefaultApiEndpoint(provider)
        return insertConfig(ModelConfigData(
            id = UUID.randomUUID().toString(), name = name, groupId = groupId,
            apiProviderType = provider ?: ApiProviderType.OTHER, apiProviderTypeId = providerId,
            apiEndpoint = endpoint,
            thinkingConfigurations = thinkingRulesForProvider(providerId),
            thinkingOptionId = firstThinkingOptionIdForModel(providerId, "", endpoint),
        ))
    }

    internal suspend fun copyWorkspaceConfig(sourceId: String, name: String): String {
        val source = requireModelConfig(sourceId)
        val keys = source.apiKeys.map { key ->
            key.copy(id = UUID.randomUUID().toString(), usageCount = 0, lastUsed = 0, errorCount = 0)
        }
        return insertConfig(source.copy(id = UUID.randomUUID().toString(), name = name, currentKeyIndex = 0, toolPkgGrantId = null).withApiKeys(keys))
    }

    private suspend fun insertConfig(newConfig: ModelConfigData): String {
        val configId = newConfig.id
        val normalizedGroupId = newConfig.groupId
        configDataStore.edit { preferences ->
            val validGroupIds = readGroups(preferences).mapTo(mutableSetOf()) { it.id }
            require(normalizedGroupId == null || normalizedGroupId in validGroupIds) {
                "Unknown config group ID: $normalizedGroupId"
            }
            val configList = readConfigListFromPrefs(preferences)
            preferences[stringPreferencesKey("config_${configId}")] =
                    json.encodeToString(ThinkingPresetSync.onSave(normalizeConfig(newConfig)))
            preferences[CONFIG_LIST_KEY] = json.encodeToString(configList + configId)
        }

        return configId
    }

    internal suspend fun updateWorkspaceIdentity(configId: String, name: String, groupId: String?) {
        configDataStore.edit { preferences ->
            require(configId in readConfigListFromPrefs(preferences))
            require(groupId == null || readGroups(preferences).any { it.id == groupId })
            val current = requireStoredConfig(preferences, configId)
            preferences[stringPreferencesKey("config_${configId}")] =
                json.encodeToString(current.copy(name = name, groupId = groupId))
        }
    }

    suspend fun reorderConfigs(configIds: List<String>) {
        configDataStore.edit { preferences ->
            val currentIds = readConfigListFromPrefs(preferences)
            require(configIds.size == currentIds.size && configIds.toSet() == currentIds.toSet()) {
                "Reordered config IDs must match the existing config list"
            }
            preferences[CONFIG_LIST_KEY] = json.encodeToString(configIds)
        }
    }

    suspend fun createConfigGroup(name: String): String {
        val normalizedName = name.trim()
        require(normalizedName.isNotEmpty()) { "Config group name must not be blank" }
        val group = ModelConfigGroup(UUID.randomUUID().toString(), normalizedName)
        configDataStore.edit { preferences ->
            preferences[CONFIG_GROUPS_KEY] = json.encodeToString(readGroups(preferences) + group)
        }
        return group.id
    }

    suspend fun renameConfigGroup(groupId: String, name: String) {
        val normalizedName = name.trim()
        require(normalizedName.isNotEmpty()) { "Config group name must not be blank" }
        configDataStore.edit { preferences ->
            preferences[CONFIG_GROUPS_KEY] = json.encodeToString(
                    readGroups(preferences).map {
                        if (it.id == groupId) it.copy(name = normalizedName) else it
                    }
            )
        }
    }

    suspend fun reorderConfigGroups(groupIds: List<String>) {
        configDataStore.edit { preferences ->
            val groups = readGroups(preferences)
            require(groupIds.size == groups.size && groupIds.toSet() == groups.map { it.id }.toSet()) {
                "Reordered group IDs must match the existing group list"
            }
            val groupsById = groups.associateBy { it.id }
            preferences[CONFIG_GROUPS_KEY] =
                    json.encodeToString(groupIds.mapNotNull(groupsById::get))
        }
    }

    suspend fun updateConfigOrganization(
            groups: List<ModelConfigGroup>,
            orderedConfigs: List<Pair<String, String?>>
    ) {
        configDataStore.edit { preferences ->
            val currentIds = readConfigListFromPrefs(preferences)
            val orderedIds = orderedConfigs.map { it.first }
            require(orderedIds.size == currentIds.size && orderedIds.toSet() == currentIds.toSet()) {
                "Organized config IDs must match the existing config list"
            }
            require(groups.map { it.id }.distinct().size == groups.size) {
                "Config group IDs must be unique"
            }
            val validGroupIds = groups.map { it.id }.toSet()
            orderedConfigs.forEach { (configId, groupId) ->
                val normalizedGroupId = normalizeConfigGroupId(groupId)
                require(normalizedGroupId == null || normalizedGroupId in validGroupIds) {
                    "Unknown config group ID: $groupId"
                }
                val configKey = stringPreferencesKey("config_${configId}")
                val config = readConfig(preferences, configId)
                preferences[configKey] = json.encodeToString(config.copy(groupId = normalizedGroupId))
            }
            preferences[CONFIG_GROUPS_KEY] = json.encodeToString(groups)
            preferences[CONFIG_LIST_KEY] = json.encodeToString(orderedIds)
        }
    }

    suspend fun moveConfig(configId: String, groupId: String?, targetIndex: Int) {
        configDataStore.edit { preferences ->
            val normalizedGroupId = normalizeConfigGroupId(groupId)
            val validGroupIds = readGroups(preferences).mapTo(mutableSetOf()) { it.id }
            require(normalizedGroupId == null || normalizedGroupId in validGroupIds) {
                "Unknown config group ID: $groupId"
            }
            val configIds = readConfigListFromPrefs(preferences).toMutableList()
            require(configIds.remove(configId)) { "Unknown config ID: $configId" }
            val configKey = stringPreferencesKey("config_${configId}")
            val config = readConfig(preferences, configId)
            val destinationIds =
                configIds.filter { readConfig(preferences, it).groupId == normalizedGroupId }
            val boundedIndex = targetIndex.coerceIn(0, destinationIds.size)
            val insertionIndex =
                    if (boundedIndex < destinationIds.size) {
                        configIds.indexOf(destinationIds[boundedIndex])
                    } else {
                        destinationIds.lastOrNull()?.let { configIds.indexOf(it) + 1 }
                                ?: configIds.size
                    }
            configIds.add(insertionIndex, configId)
            preferences[configKey] = json.encodeToString(config.copy(groupId = normalizedGroupId))
            preferences[CONFIG_LIST_KEY] = json.encodeToString(configIds)
        }
    }

    suspend fun deleteConfigGroup(groupId: String) {
        configDataStore.edit { preferences ->
            val occupied = readConfigSummariesFromPrefs(preferences).filter { it.groupId == null }
                .mapTo(mutableSetOf()) { it.name }
            preferences[CONFIG_GROUPS_KEY] =
                    json.encodeToString(readGroups(preferences).filterNot { it.id == groupId })
            if (preferences[SELECTED_CONFIG_GROUP_KEY] == groupId) {
                preferences.remove(SELECTED_CONFIG_GROUP_KEY)
            }
            readConfigListFromPrefs(preferences).forEach { configId ->
                val config = readConfig(preferences, configId)
                if (config.groupId == groupId) {
                    var name = config.name
                    var index = 2
                    while (!occupied.add(name)) name = "${config.name} ${index++}"
                    preferences[stringPreferencesKey("config_${configId}")] =
                            json.encodeToString(config.copy(groupId = null, name = name))
                }
            }
        }
    }

    suspend fun updateModelOrder(configId: String, modelOrder: List<String>): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(modelOrder = modelOrder.map(String::trim).filter(String::isNotEmpty).distinct())
        }
    }

    private fun decodeImportedConfigs(jsonContent: String): ModelConfigExport {
        val trimmed = RetiredProviderMigration.rewriteExport(jsonContent.trim())
        if (trimmed.startsWith("{")) {
            val root = json.parseToJsonElement(trimmed).jsonObject
            require("configs" in root || "groups" in root || "subagent" in root)
            // 只接受完整快照，不能让缺字段的对象或缺失的 ID 经默认值变成清空或新增操作。
            root["subagent"]?.jsonObject?.let { section ->
                require("autoArchiveCompleted" in section)
                val limits = section.getValue("limits").jsonObject
                require(limits.keys.containsAll(listOf("maxRunning", "maxPerChat", "maxDepth", "executionTimeoutMinutes")))
                val presets = section.getValue("presets").jsonArray
                val models = section.getValue("models").jsonArray
                require(presets.all { "id" in it.jsonObject && "enabled" in it.jsonObject })
                require(models.all {
                    val fields = it.jsonObject
                    "id" in fields && "enabled" in fields && "supplementalPrompt" in fields && "limitations" in fields
                })
            }
            val backup = json.decodeFromJsonElement<ModelConfigExport>(root)
            if (backup.formatVersion == MODEL_BACKUP_VERSION) {
                // 缺失字段与显式默认值不同。拒绝把截断的绑定当作默认配置写入。
                require(root.keys.containsAll(listOf("configs", "groups", "subagent", "functionalConfigs")))
                val required = setOf("configId", "modelId", "modelIndex", "enableThinking", "thinkingOptionId")
                require(root.getValue("functionalConfigs").jsonObject.values.all { it.jsonObject.keys.containsAll(required) })
            }
            backup.validateBackupSections()
            return backup
        }
        // 旧导出只有配置数组，不会带分组定义。
        return ModelConfigExport(configs = json.decodeFromString<List<ModelConfigData>>(trimmed))
    }

    private fun ModelConfigExport.validateBackupSections() {
        val byId = configs.filter { it.id.isNotBlank() && it.name.isNotBlank() }.groupBy { it.id.trim() }
        subagent?.let { snapshot ->
            snapshot.validateBackup()
            // 池中允许保留暂时不可用的型号，但不能引用备份外的配置。
            require(snapshot.models.all { byId[it.configId]?.size == 1 })
        }
        if (formatVersion == 1) {
            require(functionalConfigs == null)
            return
        }
        require(formatVersion == MODEL_BACKUP_VERSION && subagent != null)
        require(byId.size == configs.size)
        val bindings = requireNotNull(functionalConfigs)
        require(bindings.keys == FunctionType.values().map { it.name }.toSet())
        bindings.forEach { (function, binding) ->
            require(binding.modelIndex >= 0 && (binding.modelId == null || binding.modelId.isNotBlank()))
            if (binding.configId.isEmpty()) {
                require(function == FunctionType.MEMORY_EMBEDDING.name && binding.modelId == null)
            } else {
                require(byId[binding.configId]?.size == 1)
            }
        }
    }

    private fun mergeImportedGroups(
        existing: List<ModelConfigGroup>,
        imported: List<ModelConfigGroup>
    ): List<ModelConfigGroup> {
        val merged = existing.toMutableList()
        val ids = merged.mapTo(mutableSetOf()) { it.id }
        imported.forEach { rawGroup ->
            val id = rawGroup.id.trim()
            val name = rawGroup.name.trim()
            if (id.isEmpty() || name.isEmpty() || !ids.add(id)) return@forEach
            merged.add(ModelConfigGroup(id = id, name = name))
        }
        return merged
    }

    private fun readGroups(preferences: Preferences): List<ModelConfigGroup> {
        return preferences[CONFIG_GROUPS_KEY]
                ?.let {
                    runCatching { json.decodeFromString<List<ModelConfigGroup>>(it) }.getOrNull()
                }
                .orEmpty()
    }

    private fun readConfig(preferences: Preferences, configId: String): ModelConfigData {
        return preferences[stringPreferencesKey("config_${configId}")]
                ?.let {
                    runCatching {
                        normalizeConfig(json.decodeFromString<ModelConfigData>(RetiredProviderMigration.rewriteConfig(it)))
                    }.getOrNull()
                }
                ?: fallbackConfigFor(configId)
    }

    // 删除配置并清理所有功能对该配置的引用
    suspend fun deleteConfig(configId: String): List<FunctionType> {
        if (configId == DEFAULT_CONFIG_ID) {
            // 不允许删除默认配置
            return emptyList()
        }

        if (configId !in configListFlow.first()) return emptyList()

        val functionalConfigManager = FunctionalConfigManager(context)
        val mappingRepair = remapDeletedConfigReferences(
            mapping = functionalConfigManager.functionConfigMappingWithIndexFlow.first(),
            deletedConfigId = configId,
        )
        if (mappingRepair.affectedFunctions.isNotEmpty()) {
            functionalConfigManager.saveFunctionConfigMappingWithIndex(mappingRepair.mapping)
        }

        var retiredWalletId: String? = null
        var retiredGrant: String? = null
        configDataStore.edit { preferences ->
            retiredGrant = readConfig(preferences, configId).toolPkgGrantId
            retiredWalletId = preferences.remove(walletReadingKey(configId))
            // 删除配置记录 - 修复null赋值问题
            preferences.remove(stringPreferencesKey("config_${configId}"))
            // 更新配置列表
            preferences[CONFIG_LIST_KEY] = json.encodeToString(readConfigListFromPrefs(preferences).filterNot { it == configId })
        }
        removeRetiredWallet(retiredWalletId)
        retiredGrant?.let { ToolPkgAccountStore.remove(context, configId, it) }
        ClockProtocolStore.local(context)?.clearProfile(configId)
        // 统计库故障不能回滚模型配置删除；历史用量在下次修复后仍可处理。
        try {
            tokenUsageRepository.detachUsageFromConfig(configId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e("ModelConfigManager", "Failed to detach token usage for deleted config", e)
        }
        return mappingRepair.affectedFunctions
    }

    // 更新配置基本信息（名称等）
    suspend fun updateConfigBase(configId: String, name: String): ModelConfigData {
        return updateConfigInternal(configId) { it.copy(name = name) }
    }

    // 更新模型配置
    suspend fun updateModelConfig(
            configId: String,
            apiKey: String,
            apiEndpoint: String,
            modelName: String
    ): ModelConfigData {
        return updateConfigInternal(configId, writesModelList = true) {
            it.withLegacyApiKey(apiKey).copy(apiEndpoint = apiEndpoint, modelName = modelName)
        }
    }

    // 更新模型配置 - 包含API提供商类型
    suspend fun updateModelConfig(
            configId: String,
            apiKey: String,
            apiEndpoint: String,
            modelName: String,
            apiProviderType: com.ai.assistance.operit.data.config.model.ApiProviderType,
            apiProviderTypeId: String = apiProviderType.name
    ): ModelConfigData {
        return updateConfigInternal(configId, writesModelList = true) {
            it.withLegacyProviderKey(apiProviderTypeId, apiKey).copy(
                    apiEndpoint = apiEndpoint,
                    modelName = modelName,
                    apiProviderType = apiProviderType,
                    apiProviderTypeId = apiProviderTypeId,
                    thinkingConfigurations = nextThinkingRulesForProvider(it, apiProviderTypeId),
                    thinkingOptionId = nextThinkingOptionIdForProvider(it, apiProviderTypeId, modelName, apiEndpoint)
            )
        }
    }

    // 更新模型配置 - 包含API提供商类型和MNN配置
    suspend fun updateModelConfig(
            configId: String,
            apiKey: String,
            apiEndpoint: String,
            modelName: String,
            apiProviderType: com.ai.assistance.operit.data.config.model.ApiProviderType,
            apiProviderTypeId: String = apiProviderType.name,
            mnnForwardType: Int,
            mnnThreadCount: Int
    ): ModelConfigData {
        return updateConfigInternal(configId, writesModelList = true) {
            it.withLegacyProviderKey(apiProviderTypeId, apiKey).copy(
                    apiEndpoint = apiEndpoint,
                    modelName = modelName,
                    apiProviderType = apiProviderType,
                    apiProviderTypeId = apiProviderTypeId,
                    thinkingConfigurations = nextThinkingRulesForProvider(it, apiProviderTypeId),
                    thinkingOptionId = nextThinkingOptionIdForProvider(it, apiProviderTypeId, modelName, apiEndpoint),
                    mnnForwardType = mnnForwardType,
                    mnnThreadCount = mnnThreadCount
            )
        }
    }

    suspend fun updateApiSettingsFull(
            configId: String,
            apiKey: String,
            apiEndpoint: String,
            modelName: String,
            apiProviderType: ApiProviderType,
            apiProviderTypeId: String = apiProviderType.name,
            mnnForwardType: Int,
            mnnThreadCount: Int,
            llamaThreadCount: Int,
            llamaContextSize: Int,
            llamaGpuLayers: Int,
            enableDirectImageProcessing: Boolean,
            enableDirectAudioProcessing: Boolean,
            enableDirectVideoProcessing: Boolean,
            enableGoogleSearch: Boolean,
            enableCodexWebSearch: Boolean,
            enableClaude1hPromptCache: Boolean,
            enableToolCall: Boolean,
            enableStreamOutput: Boolean,
    ): ModelConfigData = updateApiSettingsFull(
        configId = configId,
        apiEndpoint = apiEndpoint,
        modelName = modelName,
        apiProviderType = apiProviderType,
        apiProviderTypeId = apiProviderTypeId,
        mnnForwardType = mnnForwardType,
        mnnThreadCount = mnnThreadCount,
        llamaThreadCount = llamaThreadCount,
        llamaContextSize = llamaContextSize,
        llamaGpuLayers = llamaGpuLayers,
        enableDirectImageProcessing = enableDirectImageProcessing,
        enableDirectAudioProcessing = enableDirectAudioProcessing,
        enableDirectVideoProcessing = enableDirectVideoProcessing,
        enableGoogleSearch = enableGoogleSearch,
        enableCodexWebSearch = enableCodexWebSearch,
        enableClaude1hPromptCache = enableClaude1hPromptCache,
        enableToolCall = enableToolCall,
        enableStreamOutput = enableStreamOutput,
        legacyApiKey = apiKey,
    )

    internal suspend fun updateApiSettingsFull(
            configId: String,
            apiEndpoint: String,
            modelName: String,
            apiProviderType: ApiProviderType,
            apiProviderTypeId: String = apiProviderType.name,
            mnnForwardType: Int,
            mnnThreadCount: Int,
            llamaThreadCount: Int,
            llamaContextSize: Int,
            llamaGpuLayers: Int,
            enableDirectImageProcessing: Boolean,
            enableDirectAudioProcessing: Boolean,
            enableDirectVideoProcessing: Boolean,
            enableGoogleSearch: Boolean,
            enableCodexWebSearch: Boolean,
            enableClaude1hPromptCache: Boolean,
            enableToolCall: Boolean,
            enableStreamOutput: Boolean,
            providerSwitchSource: ModelConfigData? = null,
            expectedProviderId: String? = null,
            expectedEndpoint: String? = null,
            legacyApiKey: String? = null,
            modelOrder: List<String>? = null,
    ): ModelConfigData {
        return updateConfigInternal(configId, writesModelList = true, requireExisting = expectedProviderId != null) {
            // 在同一事务内校验来源，避免导入或另一编辑器切换服务后覆盖新凭据。
            require(expectedProviderId == null || it.apiProviderTypeId == expectedProviderId)
            require(expectedEndpoint == null || it.apiEndpoint == expectedEndpoint)
            val configWithKeys = when {
                providerSwitchSource != null -> {
                    // 确认后若又导入或编辑了凭据，不允许旧选择器清掉新数据。
                    requireCredentialSource(it, providerSwitchSource)
                    it.withApiKeys(emptyList()).copy(customHeaders = "{}")
                }
                legacyApiKey != null -> it.withLegacyProviderKey(apiProviderTypeId, legacyApiKey)
                else -> it
            }
            configWithKeys.copy(
                    modelOrder = modelOrder?.map(String::trim)?.filter(String::isNotEmpty)?.distinct() ?: it.modelOrder,
                    apiEndpoint = apiEndpoint,
                    modelName = modelName,
                    apiProviderType = apiProviderType,
                    apiProviderTypeId = apiProviderTypeId,
                    thinkingConfigurations = nextThinkingRulesForProvider(it, apiProviderTypeId),
                    thinkingOptionId = nextThinkingOptionIdForProvider(it, apiProviderTypeId, modelName, apiEndpoint),
                    mnnForwardType = mnnForwardType,
                    mnnThreadCount = mnnThreadCount,
                    llamaThreadCount = llamaThreadCount.coerceAtLeast(1),
                    llamaContextSize = llamaContextSize.coerceAtLeast(1),
                    llamaGpuLayers = llamaGpuLayers.coerceAtLeast(0),
                    enableDirectImageProcessing = enableDirectImageProcessing,
                    enableDirectAudioProcessing = enableDirectAudioProcessing,
                    enableDirectVideoProcessing = enableDirectVideoProcessing,
                    enableGoogleSearch = enableGoogleSearch,
                    enableCodexWebSearch = enableCodexWebSearch,
                    enableClaude1hPromptCache = enableClaude1hPromptCache,
                    enableToolCall = enableToolCall,
                    enableStreamOutput = enableStreamOutput,
            )
        }
    }

    suspend fun updateThinkingConfigurations(configId: String, thinkingConfigurations: String): ModelConfigData {
        ThinkingQualityMappingRegistry.validateConfigurations(thinkingConfigurations)
        return updateConfigInternal(configId) {
            it.copy(thinkingConfigurations = thinkingConfigurations)
        }
    }

    suspend fun updateThinkingOptionId(configId: String, thinkingOptionId: String): ModelConfigData {
        return updateConfigInternal(configId) { config ->
            config.copy(thinkingOptionId = validateThinkingOptionId(config, thinkingOptionId))
        }
    }

    suspend fun updateCustomHeaders(configId: String, customHeaders: String): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(customHeaders = customHeaders)
        }
    }

    suspend fun updateRequestQueueSettings(
            configId: String,
            requestLimitPerMinute: Int,
            maxConcurrentRequests: Int
    ): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(
                    requestLimitPerMinute = requestLimitPerMinute.coerceAtLeast(0),
                    maxConcurrentRequests = maxConcurrentRequests.coerceAtLeast(0)
            )
        }
    }

    suspend fun updateApiKeyPoolSettings(
            configId: String,
            useMultipleApiKeys: Boolean,
            apiKeyPool: List<ApiKeyInfo>
    ): ModelConfigData {
        return updateConfigInternal(configId) {
            val legacySingle = it.apiKeys.singleOrNull()
            val oldPool = if (useMultipleApiKeys) apiKeyPool else apiKeyPool.map { key -> key.copy(isEnabled = false) }
            val single = legacySingle?.copy(isEnabled = legacySingle.isEnabled && !useMultipleApiKeys)
            val keys = if (single == null || oldPool.any { key -> key.id == single.id }) oldPool
                else listOf(single) + oldPool
            it.withApiKeys(keys)
        }
    }

    // 更新自定义参数
    suspend fun updateCustomParameters(configId: String, parametersJson: String): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(
                    customParameters = parametersJson,
                    hasCustomParameters = parametersJson.isNotBlank() && parametersJson != "[]"
            )
        }
    }

    // 更新参数 - 新增方法
    suspend fun updateParameters(configId: String, parameters: List<ModelParameter<*>>) {
        // 提取自定义参数并序列化
        val customParams = parameters.filter { it.isCustom }
        val customParamsJson = if (customParams.isNotEmpty()) {
            val customParamsData = customParams.map { it.toCustomParameterData() }
            json.encodeToString(customParamsData)
        } else {
            "[]"
        }

        updateConfigInternal(configId) { current ->
            current.copy(
                    maxTokens =
                            parameters.find { it.id == "max_tokens" }?.currentValue as Int?
                                    ?: current.maxTokens,
                    maxTokensEnabled =
                            parameters.find { it.id == "max_tokens" }?.isEnabled
                                    ?: current.maxTokensEnabled,
                    temperature =
                            parameters.find { it.id == "temperature" }?.currentValue as Float?
                                    ?: current.temperature,
                    temperatureEnabled =
                            parameters.find { it.id == "temperature" }?.isEnabled
                                    ?: current.temperatureEnabled,
                    topP =
                            parameters.find { it.id == "top_p" }?.currentValue as Float?
                                    ?: current.topP,
                    topPEnabled =
                            parameters.find { it.id == "top_p" }?.isEnabled
                                    ?: current.topPEnabled,
                    topK =
                            parameters.find { it.id == "top_k" }?.currentValue as Int?
                                    ?: current.topK,
                    topKEnabled =
                            parameters.find { it.id == "top_k" }?.isEnabled
                                    ?: current.topKEnabled,
                    presencePenalty =
                            parameters.find { it.id == "presence_penalty" }?.currentValue as Float?
                                    ?: current.presencePenalty,
                    presencePenaltyEnabled =
                            parameters.find { it.id == "presence_penalty" }?.isEnabled
                                    ?: current.presencePenaltyEnabled,
                    frequencyPenalty =
                            parameters.find { it.id == "frequency_penalty" }?.currentValue as Float?
                                    ?: current.frequencyPenalty,
                    frequencyPenaltyEnabled =
                            parameters.find { it.id == "frequency_penalty" }?.isEnabled
                                    ?: current.frequencyPenaltyEnabled,
                    repetitionPenalty =
                            parameters.find { it.id == "repetition_penalty" }?.currentValue as Float?
                                    ?: current.repetitionPenalty,
                    repetitionPenaltyEnabled =
                            parameters.find { it.id == "repetition_penalty" }?.isEnabled
                                    ?: current.repetitionPenaltyEnabled,
                    customParameters = customParamsJson,
                    hasCustomParameters = customParams.isNotEmpty()
            )
        }
    }

    // 更新图片直接处理配置
    suspend fun updateDirectImageProcessing(configId: String, enableDirectImageProcessing: Boolean): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(enableDirectImageProcessing = enableDirectImageProcessing)
        }
    }

    suspend fun updateDirectAudioProcessing(configId: String, enableDirectAudioProcessing: Boolean): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(enableDirectAudioProcessing = enableDirectAudioProcessing)
        }
    }

    suspend fun updateDirectVideoProcessing(configId: String, enableDirectVideoProcessing: Boolean): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(enableDirectVideoProcessing = enableDirectVideoProcessing)
        }
    }

    // 更新 Google Search Grounding 配置 (仅Gemini支持)
    suspend fun updateGoogleSearch(configId: String, enableGoogleSearch: Boolean): ModelConfigData {
        return updateConfigInternal(configId) { it.copy(enableGoogleSearch = enableGoogleSearch) }
    }

    suspend fun updateCodexWebSearch(configId: String, enableCodexWebSearch: Boolean): ModelConfigData {
        return updateConfigInternal(configId) { it.copy(enableCodexWebSearch = enableCodexWebSearch) }
    }

    suspend fun updateClaude1hPromptCache(configId: String, enableClaude1hPromptCache: Boolean): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(enableClaude1hPromptCache = enableClaude1hPromptCache)
        }
    }

    // 更新当前配置的流式输出选择
    suspend fun updateStreamOutput(configId: String, enableStreamOutput: Boolean): ModelConfigData =
        updateConfigInternal(configId) { it.copy(enableStreamOutput = enableStreamOutput) }

    // 更新 Tool Call 配置
    suspend fun updateToolCall(configId: String, enableToolCall: Boolean): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(enableToolCall = enableToolCall)
        }
    }

    suspend fun updateContextSettings(
            configId: String,
            contextLength: Float,
            maxContextLength: Float,
            enableMaxContextMode: Boolean
    ): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(
                    contextLength = contextLength,
                    maxContextLength = maxContextLength,
                    enableMaxContextMode = enableMaxContextMode
            )
        }
    }

    suspend fun updateSummarySettings(
            configId: String,
            enableSummary: Boolean,
            summaryTokenThreshold: Float,
            enableSummaryByMessageCount: Boolean,
            summaryMessageCountThreshold: Int,
            summaryCustomRules: String? = null,
            summarySectionOverrides: List<SummarySectionOverride>? = null
    ): ModelConfigData {
        return updateConfigInternal(configId) { current ->
            // 保留历史值以兼容已有配置；新修改的轮次必须落在界面支持的范围内。
            require(summaryMessageCountThreshold == current.summaryMessageCountThreshold ||
                summaryMessageCountThreshold in 1..ModelConfigDefaults.MAX_SUMMARY_MESSAGE_COUNT_THRESHOLD)
            current.copy(
                    enableSummary = enableSummary,
                    summaryTokenThreshold = summaryTokenThreshold,
                    enableSummaryByMessageCount = enableSummaryByMessageCount,
                    summaryMessageCountThreshold = summaryMessageCountThreshold,
                    summaryCustomRules = summaryCustomRules ?: current.summaryCustomRules,
                    summarySectionOverrides =
                        summarySectionOverrides ?: current.summarySectionOverrides
            )
        }
    }

    // 工作区将同一草稿的上下文与总结字段一次写入，避免多个保存任务相互覆盖。
    internal suspend fun updateContextSummarySettings(
            configId: String,
            contextLength: Float,
            maxContextLength: Float,
            enableSummary: Boolean,
            summaryTokenThreshold: Float?,
            enableSummaryByMessageCount: Boolean,
            summaryMessageCountThreshold: Int?,
            summaryCustomRules: String,
            summarySectionOverrides: List<SummarySectionOverride>,
            enablePreviousSummaryReview: Boolean,
            enableSummaryDialogueReview: Boolean,
            summaryDialogueReviewTitle: String,
    ): ModelConfigData = updateConfigInternal(configId) { current ->
        if (enableSummary && enableSummaryByMessageCount) {
            require(summaryMessageCountThreshold != null &&
                summaryMessageCountThreshold in 1..ModelConfigDefaults.MAX_SUMMARY_MESSAGE_COUNT_THRESHOLD)
        }
        current.copy(
            contextLength = contextLength,
            maxContextLength = maxContextLength,
            enableSummary = enableSummary,
            summaryTokenThreshold = if (enableSummary) requireNotNull(summaryTokenThreshold) else current.summaryTokenThreshold,
            enableSummaryByMessageCount = enableSummaryByMessageCount,
            summaryMessageCountThreshold = if (enableSummary && enableSummaryByMessageCount) requireNotNull(summaryMessageCountThreshold) else current.summaryMessageCountThreshold,
            summaryCustomRules = summaryCustomRules,
            summarySectionOverrides = summarySectionOverrides,
            enablePreviousSummaryReview = enablePreviousSummaryReview,
            enableSummaryDialogueReview = enableSummaryDialogueReview,
            summaryDialogueReviewTitle = summaryDialogueReviewTitle,
        )
    }

    suspend fun updatePreviousSummaryReviewSettings(
            configId: String,
            enabled: Boolean
    ): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(enablePreviousSummaryReview = enabled)
        }
    }

    suspend fun updateSummaryDialogueReviewSettings(
            configId: String,
            enabled: Boolean,
            title: String
    ): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(
                    enableSummaryDialogueReview = enabled,
                    summaryDialogueReviewTitle = title
            )
        }
    }

    /**
     * 根据配置ID获取完整的模型参数列表（包括标准和自定义参数）
     * @param configId 配置ID
     * @return 模型参数列表
     */
    suspend fun getModelParametersForConfig(configId: String): List<ModelParameter<*>> {
        return getModelParametersForSnapshot(getModelConfigFlow(configId).first())
    }

    /** 从同一份配置生成参数，避免执行期间配置变更造成服务与参数不一致。 */
    fun getModelParametersForSnapshot(config: ModelConfigData): List<ModelParameter<*>> {
        val parameters = mutableListOf<ModelParameter<*>>()

        // 映射标准参数
        StandardModelParameters.DEFINITIONS.forEach { def ->
            val (currentValue, isEnabled) =
                    when (def.id) {
                        "max_tokens" -> config.maxTokens to config.maxTokensEnabled
                        "temperature" -> config.temperature to config.temperatureEnabled
                        "top_p" -> config.topP to config.topPEnabled
                        "top_k" -> config.topK to config.topKEnabled
                        "presence_penalty" -> config.presencePenalty to config.presencePenaltyEnabled
                        "frequency_penalty" ->
                                config.frequencyPenalty to config.frequencyPenaltyEnabled
                        "repetition_penalty" ->
                                config.repetitionPenalty to config.repetitionPenaltyEnabled
                        else -> null to null
                    }

            if (currentValue != null && isEnabled != null) {
                parameters.add(
                        ModelParameter(
                                id = def.id,
                                name = def.name,
                                apiName = def.apiName,
                                description = def.description,
                                defaultValue = def.defaultValue,
                                currentValue = currentValue,
                                isEnabled = isEnabled,
                                valueType = def.valueType,
                                minValue = def.minValue,
                                maxValue = def.maxValue,
                                category = def.category
                        )
                )
            }
        }

        // 添加自定义参数
        if (config.hasCustomParameters &&
                        config.customParameters.isNotBlank() &&
                        config.customParameters != "[]"
        ) {
            try {
                val customParamsData =
                        json.decodeFromString<List<com.ai.assistance.operit.data.config.model.CustomParameterData>>(
                                config.customParameters
                        )
                customParamsData.forEach { data ->
                    val valueType = ParameterValueType.valueOf(data.valueType)
                    val category = ParameterCategory.valueOf(data.category)

                    val convertedParam =
                            when (valueType) {
                                ParameterValueType.INT ->
                                        ModelParameter(
                                                id = data.id,
                                                name = data.name,
                                                apiName = data.apiName,
                                                description = data.description,
                                                defaultValue = data.defaultValue.toInt(),
                                                currentValue = data.currentValue.toInt(),
                                                isEnabled = data.isEnabled,
                                                valueType = valueType,
                                                minValue = data.minValue?.toInt(),
                                                maxValue = data.maxValue?.toInt(),
                                                category = category,
                                                isCustom = true
                                        )
                                ParameterValueType.FLOAT ->
                                        ModelParameter(
                                                id = data.id,
                                                name = data.name,
                                                apiName = data.apiName,
                                                description = data.description,
                                                defaultValue = data.defaultValue.toFloat(),
                                                currentValue = data.currentValue.toFloat(),
                                                isEnabled = data.isEnabled,
                                                valueType = valueType,
                                                minValue = data.minValue?.toFloat(),
                                                maxValue = data.maxValue?.toFloat(),
                                                category = category,
                                                isCustom = true
                                        )
                                ParameterValueType.BOOLEAN ->
                                        ModelParameter(
                                                id = data.id,
                                                name = data.name,
                                                apiName = data.apiName,
                                                description = data.description,
                                                defaultValue = data.defaultValue.toBoolean(),
                                                currentValue = data.currentValue.toBoolean(),
                                                isEnabled = data.isEnabled,
                                                valueType = valueType,
                                                category = category,
                                                isCustom = true
                                        )
                                ParameterValueType.STRING ->
                                        ModelParameter(
                                                id = data.id,
                                                name = data.name,
                                                apiName = data.apiName,
                                                description = data.description,
                                                defaultValue = data.defaultValue,
                                                currentValue = data.currentValue,
                                                isEnabled = data.isEnabled,
                                                valueType = valueType,
                                                category = category,
                                                isCustom = true
                                        )
                                ParameterValueType.OBJECT ->
                                        ModelParameter(
                                                id = data.id,
                                                name = data.name,
                                                apiName = data.apiName,
                                                description = data.description,
                                                defaultValue = data.defaultValue,
                                                currentValue = data.currentValue,
                                                isEnabled = data.isEnabled,
                                                valueType = valueType,
                                                category = category,
                                                isCustom = true
                                        )
                            }
                    parameters.add(convertedParam)
                }
            } catch (e: Exception) {
                AppLogger.e("ModelConfigManager", "Failed to parse or convert custom parameters", e)
                throw e
            }
        }

        return parameters
    }
    
    /**
     * 导出所有模型配置为JSON字符串
     * @return JSON格式的所有配置数据
     */
    suspend fun exportAllConfigs(): String = withContext(Dispatchers.IO) {
        val preferences = configDataStore.data.first()
        val backup = ModelConfigExport(
            groups = preferences[CONFIG_GROUPS_KEY]?.let { json.decodeFromString<List<ModelConfigGroup>>(it) }.orEmpty(),
            configs = readConfigListFromPrefs(preferences).map { decodeStoredConfig(preferences, it).copy(toolPkgGrantId = null) },
            subagent = subagents.configuration.first(),
            formatVersion = if (functions == null) 1 else MODEL_BACKUP_VERSION,
            functionalConfigs = functions?.functionConfigMappingWithIndexFlow?.first()?.mapKeys { it.key.name },
        )
        backup.validateBackupSections()
        Json {
            prettyPrint = true
            encodeDefaults = true
        }.encodeToString(backup)
    }

    suspend fun importConfigs(jsonContent: String): Triple<Int, Int, Int> {
        val result = importBackup(jsonContent)
        if (result.functions == BackupSectionOutcome.FAILED || result.subagent == BackupSectionOutcome.FAILED) {
            throw IllegalStateException(context.getString(R.string.backup_model_partial_failure))
        }
        return result.counts
    }

    private suspend fun <T : Any> restoreSection(value: T?, save: suspend (T) -> Unit): BackupSectionOutcome {
        if (value == null) return BackupSectionOutcome.UNCHANGED
        return try {
            save(value)
            BackupSectionOutcome.RESTORED
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            BackupSectionOutcome.FAILED
        }
    }

    internal suspend fun importBackup(jsonContent: String): ModelBackupImportResult {
        try {
            val imported = withContext(Dispatchers.Default) { decodeImportedConfigs(jsonContent) }
            if (imported.functionalConfigs != null) requireNotNull(functions)
            prepareModelBindings()
            currentCoroutineContext().ensureActive()
            // 三份存储不共享事务。先写模型，再分别覆盖备份中存在的区段，独立报告失败。
            return withContext(NonCancellable + Dispatchers.IO) {
                val counts = saveImportedConfigs(imported)
                val bindings = restoreSection(imported.functionalConfigs) { requireNotNull(functions).replaceFromBackup(it) }
                val agents = restoreSection(imported.subagent) { subagents.replaceFromBackup(it) }
                ModelBackupImportResult(counts, bindings, agents)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 序列化异常可能带有输入片段，日志和上层提示都不传递原始消息。
            AppLogger.e("ModelConfigManager", "导入配置失败：${e.javaClass.simpleName}")
            throw IllegalArgumentException(context.getString(R.string.mw_import_error))
        }
    }

    private suspend fun saveImportedConfigs(imported: ModelConfigExport): Triple<Int, Int, Int> {
        var newCount = 0
        var updatedCount = 0
        var skippedCount = 0
        val keyChanges = mutableListOf<Pair<ModelConfigData, ModelConfigData>>()
        val retiredWalletIds = mutableListOf<String>()
        configDataStore.edit { preferences ->
            val existingConfigList = readConfigListFromPrefs(preferences).toMutableList()
            val existingConfigIds = existingConfigList.toMutableSet()
            val mergedGroups = mergeImportedGroups(readGroups(preferences), imported.groups)
            preferences[CONFIG_GROUPS_KEY] = json.encodeToString(mergedGroups)
            val validGroupIds = mergedGroups.mapTo(mutableSetOf()) { it.id }

            imported.configs.forEach { rawConfig ->
                val configId = rawConfig.id.trim()
                val configName = rawConfig.name.trim()
                if (configId.isEmpty() || configName.isEmpty()) {
                    skippedCount++
                    return@forEach
                }

                // 旧备份缺少分组，未知分组统一归入未分组。
                val groupId =
                        normalizeConfigGroupId(rawConfig.groupId)
                                ?.takeIf { it in validGroupIds }
                val config = normalizeConfig(
                        ThinkingPresetSync.sync(rawConfig).copy(
                        toolPkgGrantId = null,
                                id = configId,
                                name = configName,
                                groupId = groupId
                        )
                )
                // 新增项没有旧冷却状态，不生成虚构的默认配置参与比较。
                val previous = if (config.id in existingConfigIds) readConfig(preferences, config.id) else null
                preferences.detachWalletIfChanged(previous, config)?.let(retiredWalletIds::add)
                preferences[stringPreferencesKey("config_${config.id}")] =
                        json.encodeToString(config)
                if (previous != null) keyChanges.add(previous to config)

                if (existingConfigIds.add(config.id)) {
                    existingConfigList.add(config.id)
                    newCount++
                } else {
                    updatedCount++
                }
            }

            // 配置列表与记录在同一次事务中写入。
            preferences[CONFIG_LIST_KEY] = json.encodeToString(existingConfigList)
        }

        for (readingId in retiredWalletIds) removeRetiredWallet(readingId)
        keyChanges.forEach { (previous, config) -> onConnectionSaved(previous, config) }
        return Triple(newCount, updatedCount, skippedCount)
    }
}

// 扩展函数，用于将ModelParameter转换为CustomParameterData
private fun ModelParameter<*>.toCustomParameterData(): com.ai.assistance.operit.data.config.model.CustomParameterData {
    return com.ai.assistance.operit.data.config.model.CustomParameterData(
        id = this.id,
        name = this.name,
        apiName = this.apiName,
        description = this.description,
        defaultValue = this.defaultValue.toString(),
        currentValue = this.currentValue.toString(),
        isEnabled = this.isEnabled,
        valueType = this.valueType.name,
        minValue = this.minValue?.toString(),
        maxValue = this.maxValue?.toString(),
        category = this.category.name
    )
}
