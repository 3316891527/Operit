package com.ai.assistance.operit.services.core

import com.ai.assistance.operit.core.application.OperationFeedback
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.config.model.RequestOverrides
import com.ai.assistance.operit.data.config.model.atBinding
import com.ai.assistance.operit.data.config.model.withOverride

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.data.character.ActivePrompt
import com.ai.assistance.operit.api.chat.keypool.ApiKeyFormatValidator
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.character.CharacterCardChatModelBindingMode
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.config.model.ModelConfigDefaults
import com.ai.assistance.operit.data.preferences.ActivePromptManager
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.ai.assistance.operit.data.preferences.CharacterCardManager
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ChatContextSettings(
    val configId: String,
    val baseContextLength: Float,
    val maxContextLength: Float,
    val enableMaxContextMode: Boolean,
    val effectiveContextLength: Float,
    val summaryTokenThreshold: Float,
    val enableSummary: Boolean,
    val enableSummaryByMessageCount: Boolean,
    val summaryMessageCountThreshold: Int
)

data class EffectiveChatConfigTarget(
    val configId: String,
    val isResolved: Boolean
)

/** 委托类，负责管理用户偏好配置和API密钥 */
class ApiConfigDelegate(
        private val context: Context,
        private val coroutineScope: CoroutineScope,
        private val onConfigChanged: (EnhancedAIService) -> Unit
) {
    companion object {
        private const val TAG = "ApiConfigDelegate"
    }

    // Preferences
    private val apiPreferences = ApiPreferences.getInstance(context)
    private val modelConfigManager = ModelConfigManager(context)
    private val functionalConfigManager = FunctionalConfigManager(context)
    private val characterCardManager = CharacterCardManager.getInstance(context)
    private val activePromptManager = ActivePromptManager.getInstance(context)
    private val configScope =
            CoroutineScope(SupervisorJob(coroutineScope.coroutineContext[Job]) + Dispatchers.IO)

    // State flows
    private val _isConfigured = MutableStateFlow(true) // 默认已配置
    val isConfigured: StateFlow<Boolean> = _isConfigured.asStateFlow()

    private val _featureToggles = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val featureToggles: StateFlow<Map<String, Boolean>> = _featureToggles.asStateFlow()

    private val _keepScreenOn = MutableStateFlow(ApiPreferences.DEFAULT_KEEP_SCREEN_ON)
    val keepScreenOn: StateFlow<Boolean> = _keepScreenOn.asStateFlow()

    private val _enableThinkingMode = MutableStateFlow(ApiPreferences.DEFAULT_ENABLE_THINKING_MODE)
    val enableThinkingMode: StateFlow<Boolean> = _enableThinkingMode.asStateFlow()

    private val _enableMemoryAutoUpdate =
            MutableStateFlow(ApiPreferences.DEFAULT_ENABLE_MEMORY_AUTO_UPDATE)
    val enableMemoryAutoUpdate: StateFlow<Boolean> = _enableMemoryAutoUpdate.asStateFlow()

    private val _enableAutoRead =
            MutableStateFlow(ApiPreferences.DEFAULT_ENABLE_AUTO_READ)
    val enableAutoRead: StateFlow<Boolean> = _enableAutoRead.asStateFlow()

    private val _contextLength = MutableStateFlow(ModelConfigDefaults.DEFAULT_CONTEXT_LENGTH)
    val baseContextLength: StateFlow<Float> = _contextLength.asStateFlow()
    private val _maxContextLength =
            MutableStateFlow(ModelConfigDefaults.DEFAULT_MAX_CONTEXT_LENGTH)
    val maxContextLengthSetting: StateFlow<Float> = _maxContextLength.asStateFlow()
    private val _enableMaxContextMode =
            MutableStateFlow(ModelConfigDefaults.DEFAULT_ENABLE_MAX_CONTEXT_MODE)
    val enableMaxContextMode: StateFlow<Boolean> = _enableMaxContextMode.asStateFlow()

    val contextLength: StateFlow<Float> = combine(
        _enableMaxContextMode,
        _contextLength,
        _maxContextLength
    ) { isMaxMode, normalLength, maxLength ->
        if (isMaxMode) maxLength else normalLength
    }.stateIn(
            configScope,
            kotlinx.coroutines.flow.SharingStarted.Eagerly,
            ModelConfigDefaults.DEFAULT_CONTEXT_LENGTH
    )

    private val _summaryTokenThreshold =
            MutableStateFlow(ModelConfigDefaults.DEFAULT_SUMMARY_TOKEN_THRESHOLD)
    val summaryTokenThreshold: StateFlow<Float> = _summaryTokenThreshold.asStateFlow()

    private val _enableSummary = MutableStateFlow(ModelConfigDefaults.DEFAULT_ENABLE_SUMMARY)
    val enableSummary: StateFlow<Boolean> = _enableSummary.asStateFlow()

    private val _enableSummaryByMessageCount =
            MutableStateFlow(ModelConfigDefaults.DEFAULT_ENABLE_SUMMARY_BY_MESSAGE_COUNT)
    val enableSummaryByMessageCount: StateFlow<Boolean> = _enableSummaryByMessageCount.asStateFlow()

    private val _summaryMessageCountThreshold =
            MutableStateFlow(ModelConfigDefaults.DEFAULT_SUMMARY_MESSAGE_COUNT_THRESHOLD)
    val summaryMessageCountThreshold: StateFlow<Int> = _summaryMessageCountThreshold.asStateFlow()

    private val _enableTools = MutableStateFlow(ApiPreferences.DEFAULT_ENABLE_TOOLS)
    val enableTools: StateFlow<Boolean> = _enableTools.asStateFlow()

    private val _toolPromptVisibility = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val toolPromptVisibility: StateFlow<Map<String, Boolean>> = _toolPromptVisibility.asStateFlow()

    private val _toolPromptOrder = MutableStateFlow<List<String>>(emptyList())
    val toolPromptOrder: StateFlow<List<String>> = _toolPromptOrder.asStateFlow()

    private val _disableStreamOutput = MutableStateFlow(ApiPreferences.DEFAULT_DISABLE_STREAM_OUTPUT)
    val disableStreamOutput: StateFlow<Boolean> = _disableStreamOutput.asStateFlow()

    private val _disableUserPreferenceDescription =
            MutableStateFlow(ApiPreferences.DEFAULT_DISABLE_USER_PREFERENCE_DESCRIPTION)
    val disableUserPreferenceDescription: StateFlow<Boolean> =
            _disableUserPreferenceDescription.asStateFlow()

    // 为了兼容现有代码，添加API密钥状态流
    private val _apiKey = MutableStateFlow("")
    val apiKey: StateFlow<String> = _apiKey.asStateFlow()

    private val _apiEndpoint = MutableStateFlow("")
    val apiEndpoint: StateFlow<String> = _apiEndpoint.asStateFlow()

    private val _modelName = MutableStateFlow("")
    val modelName: StateFlow<String> = _modelName.asStateFlow()

    private val _apiProviderType = MutableStateFlow(ApiProviderType.DEEPSEEK)
    val apiProviderType: StateFlow<ApiProviderType> = _apiProviderType.asStateFlow()

    private val _isInitialized = MutableStateFlow(false)
    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    private val _activeConfigId =
            MutableStateFlow(FunctionalConfigManager.DEFAULT_CONFIG_ID)
    val activeConfigId: StateFlow<String> = _activeConfigId.asStateFlow()
    private val _functionalConfigInitialized = MutableStateFlow(false)

    private val _activeChatModelConfig = MutableStateFlow<ModelConfigData?>(null)
    val activeChatModelConfig: StateFlow<ModelConfigData?> =
            _activeChatModelConfig.asStateFlow()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val effectiveBinding = activePromptManager.activePromptFlow.flatMapLatest { prompt ->
        val global = functionalConfigManager.functionConfigMappingWithIndexFlow.map { it.getValue(FunctionType.CHAT) }
        when (prompt) {
            is ActivePrompt.CharacterCard -> combine(
                characterCardManager.getCharacterCardFlow(prompt.id), global,
            ) { card, binding ->
                val fixed = card?.takeIf { CharacterCardChatModelBindingMode.normalize(it.chatModelBindingMode) ==
                    CharacterCardChatModelBindingMode.FIXED_CONFIG && !it.chatModelConfigId.isNullOrBlank() }
                if (fixed == null) binding else FunctionConfigMapping(
                    configId = fixed.chatModelConfigId.orEmpty().trim(), modelIndex = fixed.chatModelIndex, modelId = fixed.chatModelId,
                )
            }
            is ActivePrompt.CharacterGroup -> global
        }
    }
    val effectiveChatConfigTarget: StateFlow<EffectiveChatConfigTarget> =
            effectiveBinding.map { EffectiveChatConfigTarget(configId = it.configId, isResolved = true) }
                .stateIn(
                    configScope,
                    kotlinx.coroutines.flow.SharingStarted.Eagerly,
                    EffectiveChatConfigTarget(
                        configId = FunctionalConfigManager.DEFAULT_CONFIG_ID,
                        isResolved = false
                    )
                )

    private val effectiveChatConfigId: StateFlow<String> =
            effectiveChatConfigTarget
                .map { target: EffectiveChatConfigTarget -> target.configId }
                .stateIn(
                    configScope,
                    kotlinx.coroutines.flow.SharingStarted.Eagerly,
                    FunctionalConfigManager.DEFAULT_CONFIG_ID
                )

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val effectiveChatConfig: StateFlow<ModelConfigData> =
            effectiveBinding.flatMapLatest { binding ->
                modelConfigManager.getModelConfigFlow(binding.configId).map { it.atBinding(binding.modelIndex, binding.modelId) }
            }
                .stateIn(
                    configScope,
                    kotlinx.coroutines.flow.SharingStarted.Eagerly,
                    ModelConfigData(
                        id = FunctionalConfigManager.DEFAULT_CONFIG_ID,
                        name = FunctionalConfigManager.DEFAULT_CONFIG_ID
                    )
                )

    val thinkingOptionId: StateFlow<String> =
            effectiveChatConfig
                .map { config -> config.thinkingOptionId }
                .stateIn(
                    configScope,
                    kotlinx.coroutines.flow.SharingStarted.Eagerly,
                    ""
                )

    val effectiveBaseContextLength: StateFlow<Float> =
            effectiveChatConfig
                .map { config -> config.contextLength }
                .stateIn(
                    configScope,
                    kotlinx.coroutines.flow.SharingStarted.Eagerly,
                    ModelConfigDefaults.DEFAULT_CONTEXT_LENGTH
                )

    val effectiveMaxContextLengthSetting: StateFlow<Float> =
            effectiveChatConfig
                .map { config -> config.maxContextLength }
                .stateIn(
                    configScope,
                    kotlinx.coroutines.flow.SharingStarted.Eagerly,
                    ModelConfigDefaults.DEFAULT_MAX_CONTEXT_LENGTH
                )

    val effectiveEnableMaxContextMode: StateFlow<Boolean> =
            effectiveChatConfig
                .map { config -> config.enableMaxContextMode }
                .stateIn(
                    configScope,
                    kotlinx.coroutines.flow.SharingStarted.Eagerly,
                    ModelConfigDefaults.DEFAULT_ENABLE_MAX_CONTEXT_MODE
                )

    val effectiveContextLength: StateFlow<Float> =
            combine(
                effectiveEnableMaxContextMode,
                effectiveBaseContextLength,
                effectiveMaxContextLengthSetting
            ) { isMaxMode, normalLength, maxLength ->
                if (isMaxMode) maxLength else normalLength
            }
                .stateIn(
                    configScope,
                    kotlinx.coroutines.flow.SharingStarted.Eagerly,
                    ModelConfigDefaults.DEFAULT_CONTEXT_LENGTH
                )

    val effectiveSummaryTokenThreshold: StateFlow<Float> =
            effectiveChatConfig
                .map { config -> config.summaryTokenThreshold }
                .stateIn(
                    configScope,
                    kotlinx.coroutines.flow.SharingStarted.Eagerly,
                    ModelConfigDefaults.DEFAULT_SUMMARY_TOKEN_THRESHOLD
                )

    val effectiveEnableSummary: StateFlow<Boolean> =
            effectiveChatConfig
                .map { config -> config.enableSummary }
                .stateIn(
                    configScope,
                    kotlinx.coroutines.flow.SharingStarted.Eagerly,
                    ModelConfigDefaults.DEFAULT_ENABLE_SUMMARY
                )

    val effectiveEnableSummaryByMessageCount: StateFlow<Boolean> =
            effectiveChatConfig
                .map { config -> config.enableSummaryByMessageCount }
                .stateIn(
                    configScope,
                    kotlinx.coroutines.flow.SharingStarted.Eagerly,
                    ModelConfigDefaults.DEFAULT_ENABLE_SUMMARY_BY_MESSAGE_COUNT
                )

    val effectiveSummaryMessageCountThreshold: StateFlow<Int> =
            effectiveChatConfig
                .map { config -> config.summaryMessageCountThreshold }
                .stateIn(
                    configScope,
                    kotlinx.coroutines.flow.SharingStarted.Eagerly,
                    ModelConfigDefaults.DEFAULT_SUMMARY_MESSAGE_COUNT_THRESHOLD
                )

    init {
        configScope.launch {
            try {
                functionalConfigManager.functionConfigMappingFlow.collect { mapping ->
                    val chatConfigId =
                            mapping[FunctionType.CHAT] ?: FunctionalConfigManager.DEFAULT_CONFIG_ID
                    if (_activeConfigId.value != chatConfigId) {
                        _isInitialized.value = false
                    }
                    _activeConfigId.value = chatConfigId
                    _functionalConfigInitialized.value = true

                    _activeChatModelConfig.value
                        ?.takeIf { config -> config.id == chatConfigId }
                        ?.let { config ->
                            updateStateFromConfig(config)
                            _isInitialized.value = true
                        }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                AppLogger.d(TAG, "初始化功能配置映射监听已取消")
            } catch (e: Exception) {
                AppLogger.e(TAG, "初始化功能配置映射时出错", e)
            }
        }

        configScope.launch {
            try {
                @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
                _activeConfigId
                    .flatMapLatest { configId -> modelConfigManager.getModelConfigFlow(configId) }
                    .collect { config ->
                        _activeChatModelConfig.value = config
                        if (
                            _functionalConfigInitialized.value &&
                                config.id == _activeConfigId.value
                        ) {
                            updateStateFromConfig(config)
                            _isInitialized.value = true
                        }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                AppLogger.d(TAG, "模型配置收集监听已取消")
                _isInitialized.value = true
            } catch (e: Exception) {
                AppLogger.e(TAG, "收集模型配置时出错", e)
                _isInitialized.value = true
            }
        }

        // 加载用户偏好设置
        initializeSettingsCollection()

        // 异步创建AI服务实例，避免在主线程上执行阻塞操作
        configScope.launch {
            AppLogger.d(TAG, "开始在后台线程创建EnhancedAIService")
            val enhancedAiService = EnhancedAIService.getInstance(context)
            AppLogger.d(TAG, "EnhancedAIService创建完成")
            withContext(Dispatchers.Main) {
                onConfigChanged(enhancedAiService)
            }
        }
    }

    private fun updateStateFromConfig(config: ModelConfigData) {
        _apiKey.value = config.apiKey
        _apiEndpoint.value = config.apiEndpoint
        _modelName.value = config.modelName
        _apiProviderType.value = config.apiProviderType
        _contextLength.value = config.contextLength
        _maxContextLength.value = config.maxContextLength
        _enableMaxContextMode.value = config.enableMaxContextMode
        _summaryTokenThreshold.value = config.summaryTokenThreshold
        _enableSummary.value = config.enableSummary
        _enableSummaryByMessageCount.value = config.enableSummaryByMessageCount
        _summaryMessageCountThreshold.value = config.summaryMessageCountThreshold
    }

    private fun buildChatContextSettings(configId: String, config: ModelConfigData): ChatContextSettings {
        val effectiveContextLength =
            if (config.enableMaxContextMode) config.maxContextLength else config.contextLength
        return ChatContextSettings(
            configId = configId,
            baseContextLength = config.contextLength,
            maxContextLength = config.maxContextLength,
            enableMaxContextMode = config.enableMaxContextMode,
            effectiveContextLength = effectiveContextLength,
            summaryTokenThreshold = config.summaryTokenThreshold,
            enableSummary = config.enableSummary,
            enableSummaryByMessageCount = config.enableSummaryByMessageCount,
            summaryMessageCountThreshold = config.summaryMessageCountThreshold
        )
    }

    // 请求可能来自后台对话或群成员；无固定绑定时必须与实际服务一样读取全局主对话。
    internal suspend fun resolveRequestContext(binding: FunctionConfigMapping?): ChatContextSettings {
        val target = binding ?: functionalConfigManager.getConfigMappingForFunction(FunctionType.CHAT)
        val config = modelConfigManager.requireModelConfig(target.configId)
        return buildChatContextSettings(target.configId, config.atBinding(target.modelIndex, target.modelId))
    }

    suspend fun resolveChatContextSettings(configIdOverride: String? = null): ChatContextSettings {
        val binding = effectiveBinding.first()
        val id = configIdOverride?.trim()?.takeIf { it.isNotEmpty() } ?: binding.configId
        return resolveRequestContext(if (id == binding.configId) binding else FunctionConfigMapping(configId = id))
    }

    private suspend fun resolveEditableChatConfigId(): String {
        return effectiveChatConfigId.value
    }

    private fun initializeSettingsCollection() {
        // Collect feature toggle settings
        configScope.launch {
            apiPreferences.featureTogglesFlow.collect { toggles ->
                _featureToggles.value = toggles
            }
        }

        // Collect thinking mode setting
        configScope.launch {
            apiPreferences.enableThinkingModeFlow.collect { enabled ->
                _enableThinkingMode.value = enabled
            }
        }

        // Collect memory auto update setting
        configScope.launch {
            apiPreferences.enableMemoryAutoUpdateFlow.collect { enabled ->
                _enableMemoryAutoUpdate.value = enabled
            }
        }

        // Collect auto read setting
        configScope.launch {
            apiPreferences.enableAutoReadFlow.collect { enabled ->
                _enableAutoRead.value = enabled
            }
        }

        // Collect keep screen on setting
        configScope.launch {
            apiPreferences.keepScreenOnFlow.collect { enabled ->
                _keepScreenOn.value = enabled
            }
        }

        // Collect enable tools setting
        configScope.launch {
            apiPreferences.enableToolsFlow.collect { enabled ->
                _enableTools.value = enabled
            }
        }

        // Collect tool prompt visibility setting
        configScope.launch {
            apiPreferences.toolPromptVisibilityFlow.collect { visibility ->
                _toolPromptVisibility.value = visibility
            }
        }

        // Collect tool prompt order setting
        configScope.launch {
            apiPreferences.toolPromptOrderFlow.collect { order ->
                _toolPromptOrder.value = order
            }
        }

        // Collect disable stream output setting
        configScope.launch {
            effectiveChatConfig.collect { selected ->
                _disableStreamOutput.value = !selected.enableStreamOutput
            }
        }

        // Collect disable user preference description setting
        configScope.launch {
            apiPreferences.disableUserPreferenceDescriptionFlow.collect { disabled ->
                _disableUserPreferenceDescription.value = disabled
            }
        }

    }

    /**
     * 使用默认配置继续
     * @return 总是返回true，因为无需特定配置
     */
    fun useDefaultConfig(): Boolean {
        // 异步创建服务，避免阻塞
        configScope.launch {
            AppLogger.d(TAG, "使用默认配置初始化服务")
            val enhancedAiService = EnhancedAIService.getInstance(context)
            withContext(Dispatchers.Main) {
                // 通知ViewModel配置已更改
                onConfigChanged(enhancedAiService)
            }
        }
        return true
    }

    /** 更新API密钥 */
    fun updateApiKey(key: String) {
        _apiKey.value = key
    }

    /** 更新API端点 */
    fun updateApiEndpoint(endpoint: String) {
        _apiEndpoint.value = endpoint
    }

    /** 更新模型名称 */
    fun updateModelName(modelName: String) {
        _modelName.value = modelName
    }

    /** 更新API提供商类型 */
    fun updateApiProviderType(providerType: ApiProviderType) {
        _apiProviderType.value = providerType
    }

    /** 保存API设置 */
    fun saveApiSettings() {
        configScope.launch {
            try {
                persistApiSettings(
                    apiKey = _apiKey.value,
                    apiEndpoint = _apiEndpoint.value,
                    modelName = _modelName.value,
                    providerType = _apiProviderType.value
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "保存API密钥失败: ${e.message}", e)
            }
        }
    }


    private suspend fun persistApiSettings(
        apiKey: String,
        apiEndpoint: String,
        modelName: String,
        providerType: ApiProviderType
    ) {
        val configId = _activeConfigId.value
        modelConfigManager.updateModelConfig(
            configId,
            apiKey,
            apiEndpoint,
            modelName,
            providerType
        )
        AppLogger.d(TAG, "API配置已保存到ModelConfigManager")

        val enhancedAiService =
            withContext(Dispatchers.IO) { EnhancedAIService.getInstance(context) }
        withContext(Dispatchers.Main) { onConfigChanged(enhancedAiService) }
        _isConfigured.value = true
    }

    fun toggleFeature(featureKey: String) {
        configScope.launch {
            val normalizedKey = featureKey.trim()
            if (normalizedKey.isEmpty()) {
                return@launch
            }
            val currentValue =
                _featureToggles.value[normalizedKey] ?: ApiPreferences.DEFAULT_FEATURE_TOGGLE_STATE
            val newValue = !currentValue
            apiPreferences.saveFeatureToggle(normalizedKey, newValue)
            _featureToggles.value = _featureToggles.value + (normalizedKey to newValue)
        }
    }

    /** 切换思考模式 */
    fun toggleThinkingMode() {
        configScope.launch {
            val newValue = !_enableThinkingMode.value
            apiPreferences.updateThinkingSettings(enableThinkingMode = newValue)
        }
    }

    fun updateThinkingOptionId(optionId: String) {
        configScope.launchThinkingOptionUpdate(
            // 事件排队后角色卡或模型可能切换，保存目标必须在派发时固定。
            configId = effectiveChatConfigTarget.value.configId,
            optionId = optionId,
            save = { configId, requestedOptionId ->
                modelConfigManager.updateThinkingOptionId(configId, requestedOptionId)
            },
            onSaved = {
                val enhancedAiService =
                    withContext(Dispatchers.IO) {
                        EnhancedAIService.refreshServiceForFunction(context, FunctionType.CHAT)
                        EnhancedAIService.getInstance(context)
                    }
                withContext(Dispatchers.Main) { onConfigChanged(enhancedAiService) }
            },
            onFailure = { error ->
                // 不支持的选择仍由事务拒绝；处理异常不能替换档位或清空配置。
                AppLogger.e(TAG, "更新思考档位失败", error)
                withContext(Dispatchers.Main) {
                    if (error is IllegalArgumentException) {
                        OperationFeedback.post(OperationFeedback.Kind.Warning, context.getText(R.string.thinking_option_not_supported), extended = true)
                    } else {
                        OperationFeedback.post(OperationFeedback.Kind.Error, context.getText(R.string.thinking_option_update_failed), extended = true)
                    }
                }
            },
        )
    }

    /** 切换记忆自动更新 */
    fun toggleMemoryAutoUpdate() {
        configScope.launch {
            val newValue = !_enableMemoryAutoUpdate.value
            apiPreferences.saveEnableMemoryAutoUpdate(newValue)
            _enableMemoryAutoUpdate.value = newValue
        }
    }

    /** 切换自动朗读 */
    fun toggleAutoRead() {
        configScope.launch {
            val newValue = !_enableAutoRead.value
            apiPreferences.saveEnableAutoRead(newValue)
            _enableAutoRead.value = newValue
        }
    }

    /** 切换禁用流式输出 */
    fun toggleDisableStreamOutput() {
        configScope.launch {
            val newValue = !_disableStreamOutput.value
            modelConfigManager.editChatRequest(effectiveBinding.first()) { source, model, d ->
                if (d.stream == null) source.copy(enableStreamOutput = !newValue)
                else source.withOverride(model, d.copy(stream = !newValue))
            }
            com.ai.assistance.operit.api.chat.EnhancedAIService.refreshAllServices(context)
        }
    }

    /** 切换禁用用户偏好描述 */
    fun toggleDisableUserPreferenceDescription() {
        configScope.launch {
            val newValue = !_disableUserPreferenceDescription.value
            apiPreferences.saveDisableUserPreferenceDescription(newValue)
            _disableUserPreferenceDescription.value = newValue
        }
    }

    private fun editBoundRequest(change: (ModelConfigData, String, RequestOverrides) -> ModelConfigData) {
        configScope.launch { modelConfigManager.editChatRequest(effectiveBinding.first(), change) }
    }
    fun updateContextLength(length: Float) = editBoundRequest { source, model, d ->
        if (d.context == null) source.copy(contextLength = length)
        else source.withOverride(model, d.copy(context = length))
    }
    fun updateSummaryTokenThreshold(threshold: Float) = editBoundRequest { source, model, d ->
        if (d.threshold == null) source.copy(summaryTokenThreshold = threshold)
        else source.withOverride(model, d.copy(threshold = threshold))
    }
    fun updateMaxContextLength(length: Float) = editBoundRequest { source, model, d ->
        if (d.maximum == null) source.copy(maxContextLength = length)
        else source.withOverride(model, d.copy(maximum = length))
    }
    fun toggleEnableMaxContextMode() {
        configScope.launch {
            val configId = resolveEditableChatConfigId()
            val current = modelConfigManager.getModelConfig(configId) ?: return@launch
            val newValue = !current.enableMaxContextMode
            modelConfigManager.updateContextSettings(
                    configId = configId,
                    contextLength = current.contextLength,
                    maxContextLength = current.maxContextLength,
                    enableMaxContextMode = newValue
            )
        }
    }
    fun toggleEnableSummary() = editBoundRequest { source, model, d ->
        if (d.summary == null) source.copy(enableSummary = !source.enableSummary)
        else source.withOverride(model, d.copy(summary = !d.summary))
    }
    fun toggleEnableSummaryByMessageCount() = editBoundRequest { source, model, d ->
        if (d.byCount == null) source.copy(enableSummaryByMessageCount = !source.enableSummaryByMessageCount)
        else source.withOverride(model, d.copy(byCount = !d.byCount))
    }
    fun updateSummaryMessageCountThreshold(threshold: Int) = editBoundRequest { source, model, d ->
        val n = threshold.coerceIn(1, ModelConfigDefaults.MAX_SUMMARY_MESSAGE_COUNT_THRESHOLD)
        if (d.messages == null) source.copy(summaryMessageCountThreshold = n)
        else source.withOverride(model, d.copy(messages = n))
    }
    /** 切换工具启用/禁用 */
    fun toggleTools() {
        configScope.launch {
            val newValue = !_enableTools.value
            apiPreferences.saveEnableTools(newValue)
            _enableTools.value = newValue
        }
    }

    fun saveToolPromptVisibility(toolName: String, isVisible: Boolean) {
        configScope.launch {
            apiPreferences.saveToolPromptVisibility(toolName, isVisible)
            _toolPromptVisibility.value = _toolPromptVisibility.value + (toolName to isVisible)
        }
    }

    fun saveToolPromptVisibilityMap(visibilityMap: Map<String, Boolean>) {
        configScope.launch {
            apiPreferences.saveToolPromptVisibilityMap(visibilityMap)
            _toolPromptVisibility.value = visibilityMap
        }
    }

    fun saveToolPromptOrder(order: List<String>) {
        configScope.launch {
            apiPreferences.saveToolPromptOrder(order)
            _toolPromptOrder.value = order
        }
    }
}
