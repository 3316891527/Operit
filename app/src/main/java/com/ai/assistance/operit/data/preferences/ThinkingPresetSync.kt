package com.ai.assistance.operit.data.preferences

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ai.assistance.operit.api.chat.model.ThinkingQualityMappingRegistry
import com.ai.assistance.operit.data.collects.LegacyThinkingPresets
import com.ai.assistance.operit.data.collects.ModelThinkingConfigDefaults
import com.ai.assistance.operit.data.config.model.ModelConfigData
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 模板目录独立于存储格式演进；只有目录变化才需要再次扫描已存配置。 */
internal object ThinkingPresetSync : DataMigration<Preferences> {
    private val catalogKey = stringPreferencesKey("thinking_preset_catalog")
    private val catalog by lazy {
        LegacyThinkingPresets.fingerprint(Json.parseToJsonElement(ModelThinkingConfigDefaults.DEFAULT_JSON))
    }

    override suspend fun shouldMigrate(currentData: Preferences) = currentData[catalogKey] != catalog

    override suspend fun migrate(currentData: Preferences): Preferences =
        currentData.toMutablePreferences().also(::syncStored)

    override suspend fun cleanUp() = Unit

    fun syncStored(preferences: MutablePreferences) {
        val json = ModelConfigManager.json
        val ids = preferences[ModelConfigManager.CONFIG_LIST_KEY]?.let { json.decodeFromString<List<String>>(it) }
        ids.orEmpty().forEach { id ->
            val key = stringPreferencesKey("config_$id")
            val raw = preferences[key] ?: return@forEach
            // 避免重编码整份配置时丢失当前版本不认识的字段。
            val fields = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return@forEach
            val config = runCatching { json.decodeFromJsonElement<ModelConfigData>(fields) }.getOrNull()
                ?: return@forEach
            val updated = sync(config)
            if (updated == config) return@forEach
            val changes = fields.toMutableMap()
            updated.thinkingPresetHistory?.let { changes["thinkingPresetHistory"] = it }
            if (updated.thinkingConfigurations != config.thinkingConfigurations) {
                changes["thinkingConfigurations"] = JsonPrimitive(updated.thinkingConfigurations)
                changes["thinkingOptionId"] = JsonPrimitive(updated.thinkingOptionId)
            }
            preferences[key] = JsonObject(changes).toString()
        }
        preferences[catalogKey] = catalog
    }

    @Serializable
    private data class Source(val localId: String, val fingerprint: String)

    // 键是稳定的官方 ID。值为 null 表示已见过但不再托管，包括删除、禁用和本地修改。
    @Serializable
    private data class History(val provider: String, val sources: Map<String, Source?>)

    /** 编辑只记录来源变化，不把刚删掉的项目补回。复制配置时沿用来源，切换供应商时隔离。 */
    fun onSave(config: ModelConfigData, previous: ModelConfigData? = null): ModelConfigData {
        val sameProvider = previous?.apiProviderTypeId == config.apiProviderTypeId
        val history = if (sameProvider) previous?.thinkingPresetHistory else config.thinkingPresetHistory
        val saved = if (config.thinkingPresetHistory == history) config else config.copy(thinkingPresetHistory = history)
        if (sameProvider && previous?.thinkingConfigurations == config.thinkingConfigurations && history != null) {
            return saved
        }
        return sync(saved, appendAndRefresh = false)
    }

    fun sync(
        config: ModelConfigData,
        presets: String = ModelThinkingConfigDefaults.forProvider(config.apiProviderTypeId),
        appendAndRefresh: Boolean = true,
    ): ModelConfigData {
        val raw = config.thinkingConfigurations
        val root = runCatching { Json.parseToJsonElement(raw) }.getOrNull() ?: return config
        val rules = when (root) {
            is JsonArray -> root
            is JsonObject -> if ("rules" in root) root["rules"] as? JsonArray else JsonArray(listOf(root))
            else -> null
        } ?: return config
        if (rules.any { it !is JsonObject }) return config
        val history = config.thinkingPresetHistory?.let {
            runCatching { ModelConfigManager.json.decodeFromJsonElement<History>(it) }.getOrNull() ?: return config
        }?.takeIf { it.provider == config.apiProviderTypeId }
        if (rules.isEmpty() && history == null && appendAndRefresh) return config
        val templates = Json.parseToJsonElement(presets).jsonArray.map { it.jsonObject }
        val sources = history?.sources.orEmpty().toMutableMap()
        val local = rules.map { it.jsonObject }.toMutableList()
        merge(local, templates, sources, appendAndRefresh && local.isNotEmpty())

        val recorded = Json.encodeToJsonElement(History(config.apiProviderTypeId, sources)).jsonObject
        val result = config.copy(thinkingPresetHistory = recorded)
        val array = JsonArray(local)
        if (array == rules) return result
        val merged = when {
            root is JsonObject && "rules" in root -> JsonObject(root + ("rules" to array))
            root is JsonObject && local.size == 1 -> local.single()
            else -> array
        }.toString()
        // 旧备份可能包含无法解析的动作或正则，不能因此阻断整个配置库启动。
        if (runCatching { ThinkingQualityMappingRegistry.validateConfigurations(merged) }.isFailure) return config
        val updated = result.copy(thinkingConfigurations = merged)
        return updated.copy(thinkingOptionId = ModelConfigManager.resolveThinkingOptionIdForModels(updated))
    }

    private fun merge(
        local: MutableList<JsonObject>,
        templates: List<JsonObject>,
        sources: MutableMap<String, Source?>,
        canSync: Boolean,
    ) {
        val byId = local.indices.groupBy { local[it].ruleId() }
        // 目录中暂时下架的规则也保留记录，防止重新上线时复活已删除项。
        sources.entries.forEach { entry ->
            val source = entry.value ?: return@forEach
            val index = byId[source.localId]?.singleOrNull()
            if (index == null || LegacyThinkingPresets.fingerprint(local[index]) != source.fingerprint) {
                entry.setValue(null)
            }
        }
        templates.forEach { template ->
            val id = template.getValue("id").jsonPrimitive.content
            if (id in sources) {
                val source = sources[id] ?: return@forEach
                if (!canSync) return@forEach
                val index = byId.getValue(source.localId).single()
                val revised = template.withId(source.localId)
                if (local[index] != revised) {
                    local[index] = revised
                    sources[id] = revised.source()
                }
                return@forEach
            }

            // 历史副本可能只有 ID 不同。相同目标上的禁用、改名或自定义档位也不能被新增项绕过。
            val matches = local.filter { it.ruleId() == id || it.sameTarget(template) }
            val existing = matches.singleOrNull()
            sources[id] = when {
                matches.isEmpty() && canSync -> {
                    local.add(template)
                    template.source()
                }
                existing != null && existing.ruleId().isNotBlank() &&
                    byId[existing.ruleId()]?.size == 1 && existing == template.withId(existing.ruleId()) ->
                    existing.source()
                else -> null
            }
        }
    }

    private fun JsonObject.ruleId() = (get("id") as? JsonPrimitive)?.content.orEmpty()
    private fun JsonObject.withId(id: String) = JsonObject(this + ("id" to JsonPrimitive(id)))
    private fun JsonObject.source() = Source(ruleId(), LegacyThinkingPresets.fingerprint(this))

    private val displayFields = setOf("id", "name", "enabled")
    // 旧规则也可以直接在顶层限制模型或端点，不能只比较嵌套的 match。
    private val scopeFields = setOf(
        "providers", "providerTypeIds", "alternativeMatches", "endpointHost", "endpointSuffix",
        "modelId", "modelPrefix", "modelContains", "modelSuffix", "modelRegex", "firstSegment",
        "lastSegmentPrefix", "lastSegmentContains", "lastSegmentRegex",
    )

    private fun JsonObject.sameTarget(template: JsonObject): Boolean {
        val match = template["match"] as? JsonObject
        if (match.isNullOrEmpty()) return this - displayFields == template - displayFields
        return this["match"] == match && scopeFields.all { this[it] == template[it] }
    }
}
