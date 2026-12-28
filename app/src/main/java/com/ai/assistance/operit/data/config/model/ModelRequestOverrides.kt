package com.ai.assistance.operit.data.config.model

import com.ai.assistance.operit.api.chat.protocol.openai.responses.astra.PersistentReasoning
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

// 空值只表示继承；显式 false 即使与当前默认值相同也必须保留。
@Serializable
internal data class RequestOverrides(
    val stream: Boolean? = null,
    val tools: Boolean? = null,
    val images: Boolean? = null,
    val audio: Boolean? = null,
    val video: Boolean? = null,
    val context: Float? = null,
    val maximum: Float? = null,
    val summary: Boolean? = null,
    val threshold: Float? = null,
    val byCount: Boolean? = null,
    val messages: Int? = null,
    val clock: Boolean = false,
    // 缺少键表示继承，显式 null 只在此模型上停用。
    val headers: Map<String, String?> = emptyMap(),
) {
    init {
        require(listOfNotNull(context, maximum).all { it.isFinite() && it > 0f })
        require(threshold == null || (threshold > 0f && threshold < 1f))
        require(messages == null || messages in 1..ModelConfigDefaults.MAX_SUMMARY_MESSAGE_COUNT_THRESHOLD)
        require(headers.keys.distinctBy { it.lowercase() }.size == headers.size)
        require(headers.all { (name, value) -> validModelHeader(name, value.orEmpty()) })
    }
    fun encoded(): JsonObject = Json.encodeToJsonElement(serializer(), this).jsonObject

    fun resolvedHeaders(defaults: String): String {
        if (headers.isEmpty()) return defaults
        val entries = parseRequestHeaders(defaults).toMutableMap()
        headers.forEach { (name, value) ->
            entries.keys.removeAll { it.equals(name, ignoreCase = true) }
            if (value != null) entries[name] = value
        }
        return buildJsonObject { entries.forEach { (key, value) -> put(key, value) } }.toString()
    }
}

private val headerName = Regex("[a-zA-Z0-9!#%&'*+.^_`|~$-]+")
internal fun validModelHeader(name: String, value: String) =
    headerName.matches(name) && value.all { it == '\t' || it.code in 32..126 }

internal fun parseRequestHeaders(text: String): Map<String, String> =
    if (text.isBlank()) emptyMap() else Json.parseToJsonElement(text).jsonObject.mapValues { it.value.jsonPrimitive.content }

internal fun ModelConfigData.overridesFor(model: String): RequestOverrides =
    modelOverrides[model]?.let { Json.decodeFromJsonElement(RequestOverrides.serializer(), it) } ?: RequestOverrides()

internal fun ModelConfigData.supportsModelClock(model: String): Boolean =
    PersistentReasoning.supportsClock(apiProviderTypeId, model, apiEndpoint, thinkingConfigurations)

internal fun ModelConfigData.withOverride(model: String, value: RequestOverrides): ModelConfigData {
    require(model in getModelList(modelName))
    val encoded = value.encoded()
    return copy(modelOverrides = if (encoded.isEmpty()) modelOverrides - model else modelOverrides + (model to encoded))
}

// 仅用于列表显示的瞬时位集，不写入模型配置、备份或请求。目录不携带请求头或密钥。
internal object RequestCapability {
    const val STREAM = 1
    const val TOOLS = 1 shl 1
    const val IMAGE = 1 shl 2
    const val AUDIO = 1 shl 3
    const val VIDEO = 1 shl 4
    const val CLOCK = 1 shl 5
    const val GOOGLE_SEARCH = 1 shl 6
    const val CODEX_SEARCH = 1 shl 7
    const val CLAUDE_CACHE = 1 shl 8
}

internal fun ModelConfigData.capabilityMask(): Int {
    var mask = 0
    if (enableStreamOutput) mask = mask or RequestCapability.STREAM
    if (enableToolCall) mask = mask or RequestCapability.TOOLS
    if (enableDirectImageProcessing) mask = mask or RequestCapability.IMAGE
    if (apiProviderType != ApiProviderType.OPENAI_CODEX && apiProviderType != ApiProviderType.ANTIGRAVITY) {
        if (enableDirectAudioProcessing) mask = mask or RequestCapability.AUDIO
        if (enableDirectVideoProcessing) mask = mask or RequestCapability.VIDEO
    }
    when (apiProviderType) {
        ApiProviderType.OPENAI_RESPONSES, ApiProviderType.OPENAI_RESPONSES_GENERIC ->
            if (enablePersistentClock) mask = mask or RequestCapability.CLOCK
        ApiProviderType.GOOGLE, ApiProviderType.GEMINI_GENERIC ->
            if (enableGoogleSearch) mask = mask or RequestCapability.GOOGLE_SEARCH
        ApiProviderType.OPENAI_CODEX -> if (enableCodexWebSearch) mask = mask or RequestCapability.CODEX_SEARCH
        ApiProviderType.ANTHROPIC, ApiProviderType.ANTHROPIC_GENERIC ->
            if (enableClaude1hPromptCache) mask = mask or RequestCapability.CLAUDE_CACHE
        else -> Unit
    }
    return mask
}

// 只解析确有覆盖的型号，其他数百个型号共用默认值。全关的 0 也是有效覆盖。
internal fun ModelConfigData.modelCapabilityMasks(): Map<String, Int> =
    modelOverrides.keys.associateWith { model -> forModel(model).capabilityMask() }

// 旧开关只迁移到保存时已存在且实际含持久动作的模型，绝不传播给后来添加的模型。
internal fun ModelConfigData.normalizeOverrides(): ModelConfigData {
    if (!enablePersistentClock && modelOverrides.isEmpty()) return this
    val names = getModelList(modelName).toSet()
    val updated = mutableMapOf<String, JsonObject>()
    var needsHeaders = false
    for (model in if (enablePersistentClock) names else modelOverrides.keys) {
        if (model !in names) continue
        val draft = overridesFor(model)
        needsHeaders = needsHeaders || draft.headers.isNotEmpty()
        val clock = (enablePersistentClock || draft.clock) && supportsModelClock(model)
        val encoded = draft.copy(clock = clock).encoded()
        if (encoded.isNotEmpty()) updated[model] = encoded
    }
    if (needsHeaders) parseRequestHeaders(customHeaders)
    return copy(modelOverrides = updated, enablePersistentClock = false)
}

internal fun ModelConfigData.onTargetEdited(previous: ModelConfigData): ModelConfigData {
    if (apiProviderTypeId != previous.apiProviderTypeId) return copy(
        modelOverrides = emptyMap(), enablePersistentClock = false, walletProtocol = "",
        toolPkgAuthMethodId = null, toolPkgGrantId = null,
    )
    if (apiEndpoint == previous.apiEndpoint) return this
    val kept = modelOverrides.mapValues { (model, _) ->
        overridesFor(model).copy(clock = false, headers = emptyMap()).encoded()
    }.filterValues { it.isNotEmpty() }
    return copy(modelOverrides = kept, walletProtocol = "", toolPkgGrantId = null)
}

// 仅生成一次请求的有效视图；存储、轮转和缓存比较仍使用原始配置。
internal fun ModelConfigData.forModel(model: String): ModelConfigData {
    // 请求视图不携带其它型号的差异和请求头。重复交给服务工厂时也不再应用第二次。
    if (modelOverrides.isEmpty()) return if (model == modelName) this else copy(modelName = model)
    if (model !in modelOverrides) return copy(modelName = model, modelOverrides = emptyMap(), enablePersistentClock = false)
    val d = overridesFor(model)
    val max = d.maximum ?: maxContextLength
    return copy(
        modelName = model,
        modelOverrides = emptyMap(),
        enableStreamOutput = d.stream ?: enableStreamOutput,
        enableToolCall = d.tools ?: enableToolCall,
        enableDirectImageProcessing = d.images ?: enableDirectImageProcessing,
        enableDirectAudioProcessing = d.audio ?: enableDirectAudioProcessing,
        enableDirectVideoProcessing = d.video ?: enableDirectVideoProcessing,
        contextLength = (d.context ?: contextLength).coerceAtMost(max),
        maxContextLength = max,
        enableSummary = d.summary ?: enableSummary,
        summaryTokenThreshold = d.threshold ?: summaryTokenThreshold,
        enableSummaryByMessageCount = d.byCount ?: enableSummaryByMessageCount,
        summaryMessageCountThreshold = d.messages ?: summaryMessageCountThreshold,
        enablePersistentClock = d.clock && supportsModelClock(model),
        customHeaders = d.resolvedHeaders(customHeaders),
    )
}

internal fun ModelConfigData.atBinding(index: Int, modelId: String? = null): ModelConfigData =
    getModelList(modelName).let { models ->
        forModel(models.getOrNull(getValidModelIndex(models, index, modelId)).orEmpty())
    }
