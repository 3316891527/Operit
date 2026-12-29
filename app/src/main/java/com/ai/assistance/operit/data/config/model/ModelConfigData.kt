package com.ai.assistance.operit.data.config.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import com.ai.assistance.operit.core.agent.SubagentConfiguration
import com.ai.assistance.operit.api.chat.keypool.ApiKeyAvailabilityStatus
import com.ai.assistance.operit.api.chat.keypool.ApiKeyInfo
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping

// 无法确认为空对象的请求头也需要在切换前提示，不能按空配置处理。
private val emptyHeaders = Regex("""\s*\{\s*\}\s*""")

/** API提供商类型枚举 */
@kotlinx.serialization.SerialName("com.ai.assistance.operit.data.model.ApiProviderType")
@Serializable
enum class ApiProviderType {
        OPENAI, // ChatGPT（OpenAI）
        XAI, // Grok（SpaceXAI）
        OPENAI_RESPONSES, // ChatGPT Responses（OpenAI）
        OPENAI_CODEX, // Codex（OpenAI）
        ANTIGRAVITY, // Antigravity（Google）
        OPENAI_RESPONSES_GENERIC, // OpenAI Responses（通用）
        OPENAI_GENERIC, // OpenAI（通用）
        ANTHROPIC, // Claude（Anthropic）
        ANTHROPIC_GENERIC, // Claude（通用）
        GOOGLE, // Gemini（Google）
        GEMINI_GENERIC, // Gemini（通用）
        BAIDU, // 文心一言（百度）
        ALIYUN, // 千问（阿里云）
        XUNFEI, // 星火（科大讯飞）
        ZHIPU, // GLM（智谱）
        BAICHUAN, // 百川（百川智能）
        MOONSHOT, // Kimi（月之暗面）
        MIMO, // MiMo（小米）
        DEEPSEEK, // DeepSeek（深度求索）
        MISTRAL, // Mistral（Mistral AI）
        SILICONFLOW, // 硅基流动（硅基流动）
        OPENROUTER, // OpenRouter（OpenRouter）
        OPENCODE, // OpenCode（Anomaly Innovations）
        FOUR_ROUTER, // 4Router
        NOUS_PORTAL, // Nous Portal（Nous Research）
        INFINIAI, // 无问芯穹（无问芯穹）
        ALIPAY_BAILING, // 百灵（支付宝）
        DOUBAO, // 豆包（火山引擎）
        NVIDIA, // NIM（NVIDIA）
        LMSTUDIO, // LM Studio（本地模型）
        OLLAMA, // Ollama（本地模型）
        OPENAI_LOCAL, // OpenAI（本地模型）
        MNN, // MNN（本地推理）
        LLAMA_CPP, // llama.cpp（本地推理）
        PPINFRA, // 派欧云（PPIO）
        NOVITA, // Novita（Novita AI）
        MINIMAX, // MiniMax（MiniMax）
        STEPFUN, // 阶跃星辰
        LONGCAT, // 美团 LongCat
        GROQ, // GroqCloud
        OLLAMA_CLOUD, // Ollama 云端服务
        OTHER; // 其他（自定义）

        companion object {
                fun fromProviderTypeId(providerTypeId: String): ApiProviderType? {
                        val normalized = providerTypeId.trim()
                        if (normalized.isEmpty()) {
                                return null
                        }
                        return values().firstOrNull {
                                it.name.equals(normalized, ignoreCase = true)
                        }
                }
        }

        // 在调用时判断能力，避免枚举实例构造期间读取尚未初始化的其他枚举项。
        fun supportsApiKeyPool(): Boolean = when (this) {
                OPENAI,
                XAI,
                OPENAI_RESPONSES,
                OPENAI_RESPONSES_GENERIC,
                OPENAI_GENERIC,
                ANTHROPIC,
                ANTHROPIC_GENERIC,
                GOOGLE,
                GEMINI_GENERIC,
                BAIDU,
                ALIYUN,
                XUNFEI,
                ZHIPU,
                BAICHUAN,
                MOONSHOT,
                MIMO,
                DEEPSEEK,
                MISTRAL,
                SILICONFLOW,
                OPENROUTER,
                OPENCODE,
                FOUR_ROUTER,
                NOUS_PORTAL,
                INFINIAI,
                ALIPAY_BAILING,
                DOUBAO,
                NVIDIA,
                PPINFRA,
                NOVITA,
                STEPFUN,
                LONGCAT,
                GROQ,
                OLLAMA_CLOUD,
                MINIMAX,
                OTHER,
                -> true
                else -> false
        }
}

object ModelConfigDefaults {
        const val DEFAULT_CONTEXT_LENGTH = 500.0f
        const val DEFAULT_MAX_CONTEXT_LENGTH = 1000.0f
        const val DEFAULT_ENABLE_MAX_CONTEXT_MODE = false
        const val DEFAULT_ENABLE_TOOL_CALL = true
        const val DEFAULT_ENABLE_STREAM_OUTPUT = true
        const val DEFAULT_SUMMARY_TOKEN_THRESHOLD = 0.70f
        const val DEFAULT_ENABLE_SUMMARY = true
        const val DEFAULT_ENABLE_SUMMARY_BY_MESSAGE_COUNT = false
        const val DEFAULT_SUMMARY_MESSAGE_COUNT_THRESHOLD = 16
        const val MAX_SUMMARY_MESSAGE_COUNT_THRESHOLD = 50
}

data class SummarySectionConfig(
        val id: String,
        val enabled: Boolean = true,
        val title: String = "",
        val instruction: String = ""
)

@kotlinx.serialization.SerialName("com.ai.assistance.operit.data.model.SummarySectionOverride")
@Serializable
data class SummarySectionOverride(
        val id: String,
        val enabled: Boolean? = null,
        val title: String? = null,
        val instruction: String? = null
)

data class ConversationSummaryConfig(
        val globalRules: String? = null,
        val sectionOverrides: List<SummarySectionOverride> = emptyList(),
        val dialogueReviewEnabled: Boolean = true,
        val dialogueReviewTitle: String = "",
        val previousSummaryReviewEnabled: Boolean = false
)


@kotlinx.serialization.SerialName("com.ai.assistance.operit.data.model.ModelConfigGroup")
@Serializable
data class ModelConfigGroup(
        val id: String,
        val name: String
)

@kotlinx.serialization.SerialName("com.ai.assistance.operit.data.model.ModelConfigExport")
@Serializable
data class ModelConfigExport(
        val groups: List<ModelConfigGroup> = emptyList(),
        val configs: List<ModelConfigData> = emptyList(),
        // 旧备份没有此字段，不等于导出时主动清空了预设和模型池。
        val subagent: SubagentConfiguration? = null,
        // 单项 JSON 自有版本，不等于应用快照版本或任一 DataStore 的迁移版本。
        internal val formatVersion: Int = 1,
        internal val functionalConfigs: Map<String, FunctionConfigMapping>? = null,
)

/** 表示完整的模型配置，包括API设置和模型参数 */
@kotlinx.serialization.SerialName("com.ai.assistance.operit.data.model.ModelConfigData")
@Serializable
data class ModelConfigData(
        val id: String,
        val name: String,
        val groupId: String? = null,
        val modelOrder: List<String> = emptyList(),

        // API设置
        val apiKey: String = "",
        val apiEndpoint: String = "",
        val modelName: String = "",
        val apiProviderType: ApiProviderType = ApiProviderType.DEEPSEEK,
        val apiProviderTypeId: String = apiProviderType.name,

        // 多API Key支持
        val useMultipleApiKeys: Boolean = false, // 是否启用多API Key模式
        val apiKeyPool: List<ApiKeyInfo> = emptyList(), // API Key池
        val currentKeyIndex: Int = 0, // 当前使用的Key索引
        val keyRotationMode: String = "ROUND_ROBIN", // 轮询模式: ROUND_ROBIN / RANDOM

        // 是否包含自定义参数
        val hasCustomParameters: Boolean = false,

        // 模型参数的enabled状态
        val maxTokensEnabled: Boolean = false,
        val temperatureEnabled: Boolean = false,
        val topPEnabled: Boolean = false,
        val topKEnabled: Boolean = false,
        val presencePenaltyEnabled: Boolean = false,
        val frequencyPenaltyEnabled: Boolean = false,
        val repetitionPenaltyEnabled: Boolean = false,

        // 模型参数值
        val maxTokens: Int = 16384,
        val temperature: Float = 1.0f,
        val topP: Float = 1.0f,
        val topK: Int = 0,
        val presencePenalty: Float = 0.0f,
        val frequencyPenalty: Float = 0.0f,
        val repetitionPenalty: Float = 1.0f,

        // 自定义参数JSON字符串
        val customParameters: String = "[]",

        // 当前配置独立保存的思考规则，按列表顺序匹配
        val thinkingConfigurations: String = "[]",

        // 当前模型配置选中的思考档位
        val thinkingOptionId: String = "",

        // 自定义请求头JSON字符串
        val customHeaders: String = "{}",

        // 上下文/总结配置
        val contextLength: Float = ModelConfigDefaults.DEFAULT_CONTEXT_LENGTH,
        val maxContextLength: Float = ModelConfigDefaults.DEFAULT_MAX_CONTEXT_LENGTH,
        val enableMaxContextMode: Boolean = ModelConfigDefaults.DEFAULT_ENABLE_MAX_CONTEXT_MODE,
        val summaryTokenThreshold: Float = ModelConfigDefaults.DEFAULT_SUMMARY_TOKEN_THRESHOLD,
        val enableSummary: Boolean = ModelConfigDefaults.DEFAULT_ENABLE_SUMMARY,
        val enableSummaryByMessageCount: Boolean =
                ModelConfigDefaults.DEFAULT_ENABLE_SUMMARY_BY_MESSAGE_COUNT,
        val summaryMessageCountThreshold: Int =
                ModelConfigDefaults.DEFAULT_SUMMARY_MESSAGE_COUNT_THRESHOLD,
        // 自定义总结规则
        val summaryCustomRules: String = "",
        val summarySectionOverrides: List<SummarySectionOverride> = emptyList(),
        val enableSummaryDialogueReview: Boolean = true,
        val summaryDialogueReviewTitle: String = "",
        val enablePreviousSummaryReview: Boolean = false,

        // MNN特定配置
        // 注意：MNN模型路径会根据modelName自动构建，不需要单独存储
        val mnnForwardType: Int = 0, // 前向计算类型 (CPU/GPU等)
        val mnnThreadCount: Int = 4, // 推理线程数

        // llama.cpp 特定配置
        val llamaThreadCount: Int = 4, // 推理线程数
        val llamaContextSize: Int = 2048, // n_ctx
        val llamaBatchSize: Int = 512, // n_batch
        val llamaUBatchSize: Int = 512, // n_ubatch
        val llamaGpuLayers: Int = 0, // n_gpu_layers
        val llamaUseMmap: Boolean = false, // Android上默认关闭，减少mmap导致的兼容性问题
        val llamaFlashAttention: Boolean = false, // Android上默认关闭，更接近PocketPal安全值
        val llamaKvUnified: Boolean = true, // 单并发聊天默认开启统一KV缓存
        val llamaOffloadKqv: Boolean = false, // 仅在启用GPU层时有意义

        // 图片处理配置
        val enableDirectImageProcessing: Boolean = false, // 是否启用直接图片处理

        // 音频/视频处理配置
        val enableDirectAudioProcessing: Boolean = false, // 是否启用直接音频处理
        val enableDirectVideoProcessing: Boolean = false, // 是否启用直接视频处理

        // Gemini特定配置
        val enableGoogleSearch: Boolean = false, // 是否启用Google Search Grounding (仅Gemini支持)


        // Codex特定配置
        val enableCodexWebSearch: Boolean = false, // 是否启用Codex认证登录下的服务端网络搜索

        // Claude特定配置
        val enableClaude1hPromptCache: Boolean = false, // 是否启用1小时提示缓存TTL (仅Claude支持)

        // 每份配置独立控制流式输出，调用方仍可明确请求非流式。
        val enableStreamOutput: Boolean = ModelConfigDefaults.DEFAULT_ENABLE_STREAM_OUTPUT,

        // Tool Call配置
        val enableToolCall: Boolean = ModelConfigDefaults.DEFAULT_ENABLE_TOOL_CALL, // 是否启用Tool Call接口调用工具（使用模型原生工具调用而非XML格式）

        // 请求频率限制配置
        val requestLimitPerMinute: Int = 0, // 每分钟最大请求次数，0表示不限流
        val maxConcurrentRequests: Int = 0, // 最大并发请求数，0表示不限制
        // null 表示旧格式；显式空列表不会重新读取旧字段。
        @kotlinx.serialization.SerialName("apiKeys")
        internal val storedApiKeys: List<ApiKeyInfo>? = null,

        // 持久推理和服务端时钟是两项能力，旧配置不主动声明时钟工具。
        internal val enablePersistentClock: Boolean = false,
        // 只随配置保存和备份，不参与请求参数或规则编辑器的 JSON。
        internal val thinkingPresetHistory: JsonObject? = null,
        // 用原始模型 ID 保留差异，不以列表索引或名称别名作为持久化键。
        internal val modelOverrides: Map<String, kotlinx.serialization.json.JsonObject> = emptyMap(),
        internal val walletProtocol: String = "",
        // 此处不保存插件的访问令牌、刷新令牌或自定义账号信息。
        internal val toolPkgAuthMethodId: String? = null,
        internal val toolPkgGrantId: String? = null,
) {
    internal val apiKeys: List<ApiKeyInfo>
        get() = storedApiKeys ?: migrateLegacyApiKeys()

    internal val hasProviderCredentials: Boolean
        get() = toolPkgGrantId != null || apiKeys.isNotEmpty() || (customHeaders.isNotBlank() && !emptyHeaders.matches(customHeaders)) ||
            modelOverrides.values.any { "headers" in it }

    internal val usesApiKeyPool: Boolean
        get() = apiKeys.size > 1

    internal fun withApiKeys(apiKeys: List<ApiKeyInfo>): ModelConfigData {
        val saved = apiKeys.toList()
        val single = saved.singleOrNull()
        val legacySingle = single?.takeIf { it.isEnabled && it.availabilityStatus != ApiKeyAvailabilityStatus.UNAVAILABLE }
        return copy(
            storedApiKeys = saved,
            // 旧字段仅作兼容投影。池模式绝不留下可被旧客户端误用的备用单密钥。
            apiKey = legacySingle?.key.orEmpty(),
            useMultipleApiKeys = saved.size > 1,
            apiKeyPool = if (legacySingle == null) saved else emptyList(),
        )
    }

    private fun migrateLegacyApiKeys(): List<ApiKeyInfo> {
        val legacyPool = apiKeyPool.filter { it.key.isNotBlank() }
        // 旧版不支持池的供应商始终只走单密钥；不复刻旧池耗尽时的隐式回退。
        val poolWasActive = useMultipleApiKeys &&
            ApiProviderType.fromProviderTypeId(apiProviderTypeId)?.supportsApiKeyPool() == true
        val pool = if (poolWasActive) legacyPool else legacyPool.map { it.copy(isEnabled = false) }
        if (apiKey.isBlank() || (poolWasActive && pool.any { it.key == apiKey })) return pool
        val single = ApiKeyInfo(id = newLegacySingleKeyId(pool), key = apiKey, isEnabled = !poolWasActive)
        // 活动单密钥先显示，旧池内部顺序不变；停用的旧单密钥放在池末尾。
        return if (poolWasActive) pool + single else listOf(single) + pool
    }

    internal fun withLegacyProviderKey(providerId: String, value: String): ModelConfigData {
        if (providerId.equals(apiProviderTypeId, ignoreCase = true)) return withLegacyApiKey(value)
        // 旧编辑器会把原单密钥和其他表单字段一起传回，不能视作新服务的凭据。
        val changed = withApiKeys(emptyList()).copy(customHeaders = "{}")
        return if (apiKeys.any { it.key == value }) changed else changed.withLegacyApiKey(value)
    }

    internal fun withLegacyApiKey(value: String, selectSingle: Boolean = false): ModelConfigData {
        val keys = apiKeys
        if (!selectSingle && keys.size > 1) {
            // 旧 API 在轮换模式只修改非活动单密钥，不能借此覆盖或打开现有池条目。
            if (value.isBlank() || keys.any { it.key == value }) return this
            return withApiKeys(keys + ApiKeyInfo(id = newLegacySingleKeyId(keys), key = value, isEnabled = false))
        }
        if (!selectSingle && value == withApiKeys(keys).apiKey) return this
        if (keys.size <= 1) {
            if (value.isBlank()) return withApiKeys(emptyList())
            val previous = keys.singleOrNull()
            val single = if (previous?.key == value) previous.copy(isEnabled = true)
                else ApiKeyInfo(id = previous?.id ?: newLegacySingleKeyId(keys), key = value)
            return withApiKeys(listOf(single))
        }
        val index = if (value.isBlank()) -1 else keys.indexOfFirst { it.key == value }
        val selected = keys.mapIndexed { position, entry -> entry.copy(isEnabled = position == index) }
        return if (value.isBlank() || index >= 0) withApiKeys(selected)
            else withApiKeys(listOf(ApiKeyInfo(id = newLegacySingleKeyId(keys), key = value)) + selected)
    }

    private fun newLegacySingleKeyId(keys: List<ApiKeyInfo>): String {
        val used = keys.mapTo(mutableSetOf()) { it.id }
        return generateSequence(0) { it + 1 }
            .map { if (it == 0) "legacy-single" else "legacy-single-$it" }
            .first { it !in used }
    }
}

/** 简化版的模型配置数据，用于列表显示 */
@kotlinx.serialization.SerialName("com.ai.assistance.operit.data.model.ModelConfigSummary")
@Serializable
data class ModelConfigSummary(
        val id: String,
        val name: String,
        val groupId: String? = null,
        val modelName: String = "",
        val apiEndpoint: String = "",
        val apiProviderType: ApiProviderType = ApiProviderType.DEEPSEEK,
        val apiProviderTypeId: String = apiProviderType.name,
        val thinkingConfigurations: String = "[]",
        val thinkingOptionId: String = "",
        val modelIndex: Int = 0,
        // 目录只保留展示所需的状态，不携带任何密钥或请求头内容。
        @kotlinx.serialization.Transient internal val walletIdentity: String? = null,
        @kotlinx.serialization.Transient internal val walletReadingId: String? = null,
        @kotlinx.serialization.Transient internal val defaultCapabilities: Int = 0,
        @kotlinx.serialization.Transient internal val modelCapabilities: Map<String, Int> = emptyMap(),
        @kotlinx.serialization.Transient internal val hasSavedKeys: Boolean = false,
        @kotlinx.serialization.Transient internal val toolPkgAuthMethodId: String? = null,
        @kotlinx.serialization.Transient internal val modelOrder: List<String> = emptyList(),
        @kotlinx.serialization.Transient internal val defaultContextK: Float = ModelConfigDefaults.DEFAULT_CONTEXT_LENGTH,
        @kotlinx.serialization.Transient internal val modelContextsK: Map<String, Float> = emptyMap(),
) {
    internal fun capabilitiesFor(model: String): Int = modelCapabilities[model] ?: defaultCapabilities
    internal fun contextKFor(model: String): Float = modelContextsK[model] ?: defaultContextK
}

private val ModelConfigData.activeContextK: Float
    get() = if (enableMaxContextMode) maxContextLength else contextLength

/** 只解析有覆盖的型号，每个型号的能力和窗口来自同一次解析，不把请求内容带进列表。 */
internal fun ModelConfigData.toCatalogSummary(groupId: String?, walletReadingId: String?): ModelConfigSummary {
    val contexts = mutableMapOf<String, Float>()
    val masks = modelOverrides.keys.associateWith { model ->
        val effective = forModel(model)
        if (effective.activeContextK != activeContextK) contexts[model] = effective.activeContextK
        effective.capabilityMask()
    }
    return ModelConfigSummary(
        id = id,
        name = name,
        groupId = groupId,
        modelName = modelName,
        apiEndpoint = apiEndpoint,
        apiProviderType = apiProviderType,
        apiProviderTypeId = apiProviderTypeId,
        thinkingConfigurations = thinkingConfigurations,
        thinkingOptionId = thinkingOptionId,
        hasSavedKeys = apiKeys.isNotEmpty(),
        toolPkgAuthMethodId = toolPkgAuthMethodId,
        defaultCapabilities = capabilityMask(),
        modelCapabilities = masks,
        defaultContextK = activeContextK,
        modelContextsK = contexts,
        walletIdentity = walletIdentity(),
        walletReadingId = walletReadingId,
        modelOrder = modelOrder,
    )
}

data class ModelConfigSelection(
        val allConfigs: List<ModelConfigSummary> = emptyList(),
        val groups: List<ModelConfigGroup> = emptyList(),
        val selectedGroupId: String? = null,
        val workspaceConfigId: String? = null,
) {
    val selectedGroup: ModelConfigGroup? = groups.firstOrNull { it.id == selectedGroupId }
    val availableConfigs: List<ModelConfigSummary> =
            allConfigs.filter { it.groupId == selectedGroupId }
}

/** 从逗号分隔的模型名称字符串中根据索引获取具体模型 */
fun getModelByIndex(modelName: String, index: Int): String {
    if (modelName.isEmpty()) return ""
    val models = modelName.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    return if (index >= 0 && index < models.size) models[index] else models.getOrNull(0) ?: ""
}

/** 获取模型列表 */
fun getModelList(modelName: String): List<String> {
    if (modelName.isEmpty()) return emptyList()
    return modelName.split(",").map { it.trim() }.filter { it.isNotEmpty() }
}


fun applySavedModelOrder(models: List<String>, savedOrder: List<String>): List<String> {
    val availableModels = models.distinct()
    val availableSet = availableModels.toSet()
    return buildList {
        savedOrder.distinct().forEach { model ->
            if (model in availableSet) add(model)
        }
        availableModels.forEach { model ->
            if (model !in this) add(model)
        }
    }
}

/**
 * 计算有效的模型索引（处理越界情况）
 * 如果索引超出范围，自动返回0（第一个模型）
 * @param modelName 逗号分隔的模型名称字符串
 * @param requestedIndex 请求的索引
 * @return 有效的索引值（0到模型数量-1之间）
 */
fun getValidModelIndex(modelName: String, requestedIndex: Int): Int {
    return getValidModelIndex(getModelList(modelName), requestedIndex)
}

internal fun getValidModelIndex(modelName: String, requestedIndex: Int, modelId: String?): Int =
    getValidModelIndex(getModelList(modelName), requestedIndex, modelId)

internal fun getValidModelIndex(models: List<String>, requestedIndex: Int, modelId: String? = null): Int {
    val index = getPreferredModelIndex(models, requestedIndex, modelId)
    return if (index in models.indices) index else 0
}

internal fun getPreferredModelIndex(models: List<String>, requestedIndex: Int, modelId: String?): Int =
    modelId?.let(models::indexOf)?.takeIf { it >= 0 } ?: requestedIndex
