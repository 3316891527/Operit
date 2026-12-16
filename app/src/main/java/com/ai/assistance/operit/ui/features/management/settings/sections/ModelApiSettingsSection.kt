package com.ai.assistance.operit.ui.features.management.settings.sections

import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.ThemeScriptOutlinedButton as OutlinedButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton


import com.ai.assistance.operit.ui.common.oktoast.OKToast

import android.annotation.SuppressLint
import androidx.annotation.StringRes
import com.ai.assistance.operit.util.logging.AppLogger
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import com.ai.assistance.operit.ui.theme.script.text.ThemeBasicTextField as BasicTextField
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.window.Dialog
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.keypool.ApiKeyFormatValidator
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.api.chat.AIServiceFactory
import com.ai.assistance.operit.api.chat.provider.codex.CodexModelListFetcher
import com.ai.assistance.operit.api.chat.provider.local.LlamaProvider
import com.ai.assistance.operit.api.chat.model.ModelListFetcher
import com.ai.assistance.operit.data.api.AntigravityAuthManager
import com.ai.assistance.operit.data.api.AntigravityQuotaGroup
import com.ai.assistance.operit.data.api.CodexAuthManager
import com.ai.assistance.operit.data.api.CodexUsageSnapshot
import com.ai.assistance.operit.data.api.CodexUsageWindow
import com.ai.assistance.operit.data.collects.ApiProviderConfigs
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.config.model.getModelList
import com.ai.assistance.operit.data.config.model.ModelOption
import com.ai.assistance.operit.data.preferences.AntigravityAuthState
import com.ai.assistance.operit.data.preferences.CodexAuthState
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.plugins.toolpkg.ToolPkgAiProviderRegistry
import com.ai.assistance.operit.ui.common.input.bringIntoViewOnImeFocus
import com.ai.assistance.operit.ui.features.management.settings.DebouncedModelConfigAutoSaveEffect
import com.ai.assistance.operit.ui.features.management.settings.ModelConfigSaveCoordinator
import com.ai.assistance.operit.ui.features.management.settings.RegisterModelConfigSaveAction
import com.ai.assistance.operit.ui.features.management.settings.model.ModelRequestCapabilities
import com.ai.assistance.operit.ui.features.management.settings.model.ProviderCapability
import com.ai.assistance.operit.ui.features.management.settings.model.ProviderCapabilitySwitch
import com.ai.assistance.operit.ui.features.management.settings.model.providerCapability
import com.ai.assistance.operit.ui.features.management.settings.model.WorkspaceModelRow
import com.ai.assistance.operit.ui.features.management.settings.model.WorkspaceProperty
import com.ai.assistance.operit.ui.features.management.settings.model.WorkspaceSectionLabel
import com.ai.assistance.operit.ui.features.models.antigravity.AntigravityLoginDialog
import com.ai.assistance.operit.ui.features.models.codex.CodexLoginDialog
import com.ai.assistance.operit.util.android.LocationUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

val TAG = "ModelApiSettings"

private val modelApiSettingsSaveMutex = Mutex()

internal enum class ProviderRegionWarningType {
    OVERSEAS,
    INTERNATIONAL_PROXY
}

internal fun providerRegionWarningType(providerType: ApiProviderType?): ProviderRegionWarningType? =
    when (providerType) {
        ApiProviderType.OPENROUTER,
        ApiProviderType.FOUR_ROUTER -> ProviderRegionWarningType.INTERNATIONAL_PROXY
        ApiProviderType.OPENAI,
        ApiProviderType.OPENAI_CODEX,
        ApiProviderType.XAI,
        ApiProviderType.GOOGLE,
        ApiProviderType.ANTIGRAVITY,
        ApiProviderType.ANTHROPIC,
        ApiProviderType.MISTRAL,
        ApiProviderType.NVIDIA,
        ApiProviderType.NOUS_PORTAL -> ProviderRegionWarningType.OVERSEAS
        else -> null
    }

@StringRes
private fun ProviderRegionWarningType.messageResource(): Int =
    when (this) {
        ProviderRegionWarningType.OVERSEAS -> R.string.overseas_provider_warning
        ProviderRegionWarningType.INTERNATIONAL_PROXY -> R.string.international_proxy_provider_warning
    }

@Composable
@SuppressLint("MissingPermission")
fun ModelApiSettingsSection(
        config: ModelConfigData,
        configManager: ModelConfigManager,
        saveCoordinator: ModelConfigSaveCoordinator,
        showNotification: (String, OKToast.Kind) -> Unit,
        navigateToMnnModelDownload: (() -> Unit)? = null,
        keyPoolContent: @Composable () -> Unit = {},
        groupName: String,
        onGroupClick: () -> Unit,
        modelSettingsContent: @Composable () -> Unit,
        modelUsage: Map<String, List<String>>,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val codexAuthManager = remember { CodexAuthManager.getInstance(context) }
    val codexAuthState by codexAuthManager.authState.collectAsState()
    val persistedCodexUsage by codexAuthManager.usageSnapshotFlow.collectAsState(initial = null)
    var showCodexLoginDialog by remember(config.id) { mutableStateOf(false) }
    var codexUsageLoading by remember(config.id) { mutableStateOf(false) }
    var codexUsageError by remember(config.id) { mutableStateOf(false) }
    var codexUsageNow by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }
    val antigravityAuthManager = remember { AntigravityAuthManager.getInstance(context) }
    val antigravityAuthState by antigravityAuthManager.authState.collectAsState()
    val persistedAntigravityQuota by antigravityAuthManager.quotaSnapshotFlow.collectAsState(initial = null)
    var showAntigravityLoginDialog by remember(config.id) { mutableStateOf(false) }
    var antigravityQuotaLoading by remember(config.id) { mutableStateOf(false) }
    var antigravityQuotaError by remember(config.id) { mutableStateOf(false) }
    var antigravityQuotaNow by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // 区域告警类型；null 表示当前无需显示。
    var regionWarningType by remember(config.id) { mutableStateOf<ProviderRegionWarningType?>(null) }

    var apiEndpointInput by remember(config.id) { mutableStateOf(config.apiEndpoint) }
    var modelNameInput by remember(config.id) { mutableStateOf(config.modelName) }
    var modelOrderInput by remember(config.id) { mutableStateOf(config.modelOrder) }
    var selectedProviderTypeId by remember(config.id) { mutableStateOf(config.apiProviderTypeId) }
    val selectedApiProvider = ApiProviderType.fromProviderTypeId(selectedProviderTypeId)
    val isCodexProvider = selectedApiProvider == ApiProviderType.OPENAI_CODEX
    val isAntigravityProvider = selectedApiProvider == ApiProviderType.ANTIGRAVITY
    val codexUsage = persistedCodexUsage
        ?.takeIf { it.accountId == codexAuthState?.accountId }
        ?.usage
    val antigravityQuota = persistedAntigravityQuota
        ?.takeIf { it.projectId == antigravityAuthState?.projectId }
        ?.quota

    LaunchedEffect(codexAuthState?.accountId) {
        codexUsageError = false
    }

    LaunchedEffect(codexUsage) {
        while (isActive && codexUsage != null) {
            codexUsageNow = System.currentTimeMillis() / 1000L
            delay(60_000L)
        }
    }

    LaunchedEffect(antigravityAuthState?.projectId) {
        antigravityQuotaError = false
    }

    LaunchedEffect(antigravityQuota) {
        while (isActive && antigravityQuota != null) {
            antigravityQuotaNow = System.currentTimeMillis()
            delay(60_000L)
        }
    }

    fun refreshCodexUsage() {
        if (!isCodexProvider || codexAuthState == null || codexUsageLoading) return
        scope.launch {
            codexUsageLoading = true
            codexUsageError = false
            val result = codexAuthManager.fetchUsage()
            result.exceptionOrNull()?.let { error ->
                AppLogger.e(TAG, "获取 Codex 额度失败", error)
            }
            codexUsageError = result.isFailure
            codexUsageLoading = false
        }
    }

    fun refreshAntigravityQuota() {
        if (!isAntigravityProvider || antigravityAuthState == null || antigravityQuotaLoading) return
        scope.launch {
            antigravityQuotaLoading = true
            antigravityQuotaError = false
            val result = antigravityAuthManager.fetchQuota()
            result.exceptionOrNull()?.let { error ->
                AppLogger.e(TAG, "获取 Antigravity 额度失败", error)
            }
            antigravityQuotaError = result.isFailure
            antigravityQuotaLoading = false
        }
    }

    // MNN特定配置状态
    var mnnForwardTypeInput by remember(config.id) { mutableStateOf(config.mnnForwardType) }
    var mnnThreadCountInput by remember(config.id) { mutableStateOf(config.mnnThreadCount.toString()) }

    // llama.cpp 常用配置状态
    var llamaThreadCountInput by remember(config.id) { mutableStateOf(config.llamaThreadCount.toString()) }
    var llamaContextSizeInput by remember(config.id) { mutableStateOf(config.llamaContextSize.toString()) }
    var llamaGpuLayersInput by remember(config.id) { mutableStateOf(config.llamaGpuLayers.toString()) }

    // 图片处理配置状态
    var enableDirectImageProcessingInput by remember(config.id) { mutableStateOf(config.enableDirectImageProcessing) }

    var enableDirectAudioProcessingInput by remember(config.id) { mutableStateOf(config.enableDirectAudioProcessing) }

    var enableDirectVideoProcessingInput by remember(config.id) { mutableStateOf(config.enableDirectVideoProcessing) }

    // Google Search Grounding 配置状态 (仅Gemini)
    var enableGoogleSearchInput by remember(config.id) { mutableStateOf(config.enableGoogleSearch) }

    var enablePersistentClockInput by remember(config.id) { mutableStateOf(config.enablePersistentClock) }
    var enableCodexWebSearchInput by remember(config.id) {
        mutableStateOf(config.enableCodexWebSearch)
    }

    // Claude 1小时提示缓存配置状态 (仅Claude)
    var enableClaude1hPromptCacheInput by remember(config.id) {
        mutableStateOf(config.enableClaude1hPromptCache)
    }

    // Tool Call配置状态
    var enableToolCallInput by remember(config.id) { mutableStateOf(config.enableToolCall) }
    var enableStreamOutputInput by remember(config.id) { mutableStateOf(config.enableStreamOutput) }

    data class ApiAutoSaveState(
        val apiEndpoint: String,
        val modelName: String,
        val modelOrder: List<String>,
        val providerTypeId: String,
        val provider: ApiProviderType,
        val mnnForwardType: Int,
        val mnnThreadCount: Int,
        val llamaThreadCount: Int,
        val llamaContextSize: Int,
        val llamaGpuLayers: Int,
        val enableDirectImageProcessing: Boolean,
        val enableDirectAudioProcessing: Boolean,
        val enableDirectVideoProcessing: Boolean,
        val enableGoogleSearch: Boolean,
        val enableCodexWebSearch: Boolean,
        val enablePersistentClock: Boolean,
        val enableClaude1hPromptCache: Boolean,
        val enableToolCall: Boolean,
        val enableStreamOutput: Boolean,
    )

    fun buildAutoSaveState(): ApiAutoSaveState {
        return ApiAutoSaveState(
            apiEndpoint = apiEndpointInput,
            modelName = modelNameInput,
            modelOrder = modelOrderInput,
            providerTypeId = selectedProviderTypeId,
            provider = ApiProviderType.fromProviderTypeId(selectedProviderTypeId) ?: ApiProviderType.OTHER,
            mnnForwardType = mnnForwardTypeInput,
            mnnThreadCount = mnnThreadCountInput.toIntOrNull() ?: 4,
            llamaThreadCount = llamaThreadCountInput.toIntOrNull()?.coerceAtLeast(1) ?: 4,
            llamaContextSize = llamaContextSizeInput.toIntOrNull()?.coerceAtLeast(1) ?: 2048,
            llamaGpuLayers = llamaGpuLayersInput.toIntOrNull()?.coerceAtLeast(0) ?: 0,
            enableDirectImageProcessing = enableDirectImageProcessingInput,
            enableDirectAudioProcessing = enableDirectAudioProcessingInput,
            enableDirectVideoProcessing = enableDirectVideoProcessingInput,
            enableGoogleSearch = enableGoogleSearchInput,
            enableCodexWebSearch = enableCodexWebSearchInput,
            enablePersistentClock = enablePersistentClockInput,
            enableClaude1hPromptCache = enableClaude1hPromptCacheInput,
            enableToolCall = enableToolCallInput,
            enableStreamOutput = enableStreamOutputInput,
        )
    }

    // 退出页面、打开预览会触发保存；没有修改时不要重写配置或中断正在运行的会话。
    var lastSaved by remember(config.id) { mutableStateOf(buildAutoSaveState()) }
    var switchSource by remember(config.id) { mutableStateOf<ModelConfigData?>(null) }
    // 保存设置的通用函数
    suspend fun persist(state: ApiAutoSaveState) {
        modelApiSettingsSaveMutex.withLock {
            // 等待锁期间若已切换服务，不再将上一服务的快照写回。
            if (state != buildAutoSaveState() || state == lastSaved) return@withLock
            val source = switchSource
            withContext(Dispatchers.IO) {
                val savedProviderId = lastSaved.providerTypeId
                configManager.updateApiSettingsFull(
                    configId = config.id,
                    apiEndpoint = state.apiEndpoint,
                    modelName = state.modelName,
                    apiProviderType = state.provider,
                    apiProviderTypeId = state.providerTypeId,
                    mnnForwardType = state.mnnForwardType,
                    mnnThreadCount = state.mnnThreadCount,
                    llamaThreadCount = state.llamaThreadCount,
                    llamaContextSize = state.llamaContextSize,
                    llamaGpuLayers = state.llamaGpuLayers,
                    enableDirectImageProcessing = state.enableDirectImageProcessing,
                    enableDirectAudioProcessing = state.enableDirectAudioProcessing,
                    enableDirectVideoProcessing = state.enableDirectVideoProcessing,
                    enableGoogleSearch = state.enableGoogleSearch,
                    enableCodexWebSearch = state.enableCodexWebSearch,
                    enableClaude1hPromptCache = state.enableClaude1hPromptCache,
                    enableToolCall = state.enableToolCall,
                    enableStreamOutput = state.enableStreamOutput,
                    expectedProviderId = savedProviderId,
                    expectedEndpoint = lastSaved.apiEndpoint,
                    enablePersistentClock = state.enablePersistentClock,
                    providerSwitchSource = if (savedProviderId.equals(state.providerTypeId, ignoreCase = true)) null
                        else checkNotNull(source),
                    modelOrder = state.modelOrder,
                )

                lastSaved = state
            }
            if (switchSource === source) switchSource = null
        }
    }

    suspend fun flushSettings(showSuccess: Boolean) {
        val state = buildAutoSaveState()
        try {
            persist(state)
            AppLogger.d(TAG, "API设置保存完成")
            if (showSuccess) {
                showNotification(context.getString(R.string.api_settings_saved), OKToast.Kind.Success)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (showSuccess) {
                showNotification((e.message ?: context.getString(R.string.save_failed)), OKToast.Kind.Error)
            } else {
                AppLogger.e(TAG, "API设置自动保存失败: ${e.message}", e)
            }
            throw e
        }
    }

    RegisterModelConfigSaveAction(
        coordinator = saveCoordinator,
        key = "api:${config.id}",
        action = { showSuccess -> flushSettings(showSuccess) }
    )

    DebouncedModelConfigAutoSaveEffect(
        effectKey = config.id,
        valueProvider = { buildAutoSaveState() },
        persist = { state -> persist(state) },
        onError = { e ->
            showNotification((e.message ?: context.getString(R.string.auto_save_failed)), OKToast.Kind.Error)
        }
    )

    val endpointOptions = selectedApiProvider?.let { provider ->
        ApiProviderConfigs.getEndpointOptions(provider)?.map { it.endpoint to it.label }
            ?: listOf(ApiProviderConfigs.getDefaultApiEndpoint(provider))
                .filter(String::isNotBlank).map { it to it }
    }.orEmpty()
    fun updateEndpoint(endpoint: String) {
        if (endpoint != apiEndpointInput) enablePersistentClockInput = false
        apiEndpointInput = endpoint
        if (selectedApiProvider != ApiProviderType.MOONSHOT) return
        val defaultModel = ApiProviderConfigs.getDefaultModelName(ApiProviderType.MOONSHOT)
        if (endpoint.contains("api.kimi.com/coding/v1", ignoreCase = true)) {
            if (modelNameInput.isEmpty() || modelNameInput == defaultModel) modelNameInput = "kimi-for-coding"
        } else if (modelNameInput == "kimi-for-coding") {
            modelNameInput = defaultModel
        }
    }
    LaunchedEffect(config.id, selectedProviderTypeId) {
        val warningType = providerRegionWarningType(selectedApiProvider)
        regionWarningType = warningType?.takeIf { LocationUtils.isDeviceInMainlandChina(context) }
    }
    var showApiProviderDialog by remember(config.id) { mutableStateOf(false) }
    fun changeProvider(providerId: String) {
        switchSource = config
        enablePersistentClockInput = false
        val provider = ApiProviderType.fromProviderTypeId(providerId)
        selectedProviderTypeId = providerId
        apiEndpointInput = provider?.let(ApiProviderConfigs::getDefaultApiEndpoint).orEmpty()
        modelNameInput = provider?.let(ApiProviderConfigs::getDefaultModelName).orEmpty()
        modelOrderInput = emptyList()
        if (provider == ApiProviderType.OPENAI_CODEX || provider == ApiProviderType.ANTIGRAVITY) {
            enableDirectImageProcessingInput = true
            enableDirectAudioProcessingInput = false
            enableDirectVideoProcessingInput = false
            enableToolCallInput = true
        }
    }
    val isMnnProvider = selectedApiProvider == ApiProviderType.MNN
    val isLlamaProvider = selectedApiProvider == ApiProviderType.LLAMA_CPP
    val isEmbeddedLocalProvider = isMnnProvider || isLlamaProvider
    val isToolPkgProvider = selectedApiProvider == null
    val providerSaved = selectedProviderTypeId.equals(config.apiProviderTypeId, ignoreCase = true)
    // 目录只使用已经确认并写入的目标，避免导入新配置后将凭据带到旧表单地址。
    val targetSaved = providerSaved && apiEndpointInput == config.apiEndpoint
    val modelListKey = if (targetSaved) ApiKeyFormatValidator.usableKeys(config).firstOrNull()?.key else null
    val providerRequiresApiKey = ApiProviderConfigs.requiresApiKey(selectedProviderTypeId, apiEndpointInput)
    val canRequestModelList = targetSaved && when {
        isCodexProvider -> codexAuthState != null && apiEndpointInput.isNotBlank()
        isAntigravityProvider -> antigravityAuthState != null && apiEndpointInput.isNotBlank()
        isToolPkgProvider || isEmbeddedLocalProvider -> true
        else -> apiEndpointInput.isNotBlank() && (!providerRequiresApiKey || modelListKey != null)
    }
    var showEndpointDialog by remember(config.id) { mutableStateOf(false) }
    var showModelsDialog by remember(config.id) { mutableStateOf(false) }
    suspend fun fetchAvailableModels(): Result<List<ModelOption>> {
        check(canRequestModelList)
        configManager.requireKeyEditorSource(config)
        check(selectedProviderTypeId == config.apiProviderTypeId && apiEndpointInput == config.apiEndpoint)
        return when {
            isCodexProvider -> CodexModelListFetcher.getModelsList()
            isAntigravityProvider -> antigravityAuthManager.fetchModels()
                .map { models ->
                    models.ifEmpty {
                        com.ai.assistance.operit.data.api.AntigravityOAuthProtocol.defaultModels.map { (id, name) ->
                            ModelOption(id = id, name = name)
                        }
                    }
                }
                .recover { error ->
                    AppLogger.e(TAG, "动态获取 Antigravity 模型失败，使用静态模型目录兜底", error)
                    com.ai.assistance.operit.data.api.AntigravityOAuthProtocol.defaultModels.map { (id, name) ->
                        ModelOption(id = id, name = name)
                    }
                }
            isMnnProvider -> ModelListFetcher.getMnnLocalModels(context)
            isLlamaProvider -> ModelListFetcher.getLlamaLocalModels(context)
            isToolPkgProvider -> runCatching {
                AIServiceFactory.listToolPkgModels(
                    config =
                        config.copy(
                            apiEndpoint = config.apiEndpoint,
                            modelName = modelNameInput,
                            apiProviderType = ApiProviderType.OTHER,
                            apiProviderTypeId = selectedProviderTypeId,
                            enableDirectImageProcessing = enableDirectImageProcessingInput,
                            enableDirectAudioProcessing = enableDirectAudioProcessingInput,
                            enableDirectVideoProcessing = enableDirectVideoProcessingInput,
                            enableGoogleSearch = enableGoogleSearchInput,
                            enableCodexWebSearch = enableCodexWebSearchInput,
                            enableClaude1hPromptCache = enableClaude1hPromptCacheInput,
                            enableToolCall = enableToolCallInput
                        ),
                    context = context
                )
            }

            else ->
                ModelListFetcher.getModelsList(
                    context,
                    modelListKey.orEmpty(),
                    config.apiEndpoint,
                    checkNotNull(selectedApiProvider)
                )
        }
    }
    WorkspaceProperty(
        label = stringResource(R.string.model_link_group),
        value = groupName,
        onClick = onGroupClick,
    )
    WorkspaceProperty(
        label = stringResource(R.string.model_link_service),
        value = providerShortName(getProviderDisplayName(selectedProviderTypeId, context)),
        onClick = { showApiProviderDialog = true },
    )
    if (!isEmbeddedLocalProvider) {
        WorkspaceProperty(
            label = stringResource(R.string.model_link_endpoint),
            value = resolvedModelEndpoint(apiEndpointInput, selectedApiProvider)
                .ifBlank { stringResource(R.string.not_set) },
            trailingIcon = Icons.Outlined.Edit,
            onClick = { showEndpointDialog = true },
        )
    }
    if (providerSaved) keyPoolContent()
    regionWarningType?.let { warningType ->
        Text(
            text = stringResource(warningType.messageResource()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(vertical = 6.dp),
        )
    }
    if (isMnnProvider) {
        MnnSettingsBlock(
                mnnForwardTypeInput = mnnForwardTypeInput,
                onForwardTypeSelected = { mnnForwardTypeInput = it },
                mnnThreadCountInput = mnnThreadCountInput,
                onThreadCountChange = { input ->
                    if (input.isEmpty() || input.toIntOrNull() != null) {
                        mnnThreadCountInput = input
                    }
                },
                navigateToMnnModelDownload = navigateToMnnModelDownload
        )
    } else if (isLlamaProvider) {
        LlamaSettingsBlock(
            llamaThreadCountInput = llamaThreadCountInput,
            onThreadCountChange = { input ->
                if (input.isEmpty() || input.toIntOrNull() != null) {
                    llamaThreadCountInput = input
                }
            },
            llamaContextSizeInput = llamaContextSizeInput,
            onContextSizeChange = { input ->
                if (input.isEmpty() || input.toIntOrNull() != null) {
                    llamaContextSizeInput = input
                }
            },
            llamaGpuLayersInput = llamaGpuLayersInput,
            onGpuLayersChange = { input ->
                if (input.isEmpty() || input.toIntOrNull() != null) {
                    llamaGpuLayersInput = input
                }
            }
        )
    } else if (isAntigravityProvider) {
        AntigravityAuthSettingsBlock(
            authState = antigravityAuthState,
            groups = antigravityQuota?.groups.orEmpty(),
            planLabel = antigravityQuota?.planLabel,
            quotaLoading = antigravityQuotaLoading,
            quotaError = antigravityQuotaError,
            quotaNowMillis = antigravityQuotaNow,
            onLogin = { showAntigravityLoginDialog = true },
            onRefreshQuota = ::refreshAntigravityQuota,
            onLogout = {
                scope.launch {
                    antigravityAuthManager.logout()
                    antigravityQuotaError = false
                    EnhancedAIService.refreshAllServices(configManager.appContext)
                    showNotification(context.getString(R.string.antigravity_logout_success), OKToast.Kind.Success)
                }
            },
        )
    } else if (isCodexProvider) {
        CodexAuthSettingsBlock(
             authState = codexAuthState,
             usage = codexUsage,
             usageLoading = codexUsageLoading,
             usageError = codexUsageError,
             usageNowEpochSeconds = codexUsageNow,
             onLogin = { showCodexLoginDialog = true },
             onRefreshUsage = ::refreshCodexUsage,
             onLogout = {
                 scope.launch {
                     codexAuthManager.logout()
                     codexUsageError = false
                     EnhancedAIService.refreshAllServices(configManager.appContext)
                     showNotification(context.getString(R.string.codex_logout_success), OKToast.Kind.Success)
                 }
            },
        )
    }
    if (selectedApiProvider == ApiProviderType.DEEPSEEK) {
        Text(
            text = stringResource(R.string.deepseek_files_api_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val modelNames = com.ai.assistance.operit.data.config.model.applySavedModelOrder(getModelList(modelNameInput), modelOrderInput)
    ModelDetailDivider()
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 38.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.model_link_models), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(modelNames.size.toString(), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { showModelsDialog = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
            Icon(Icons.Outlined.Edit, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(5.dp))
            Text(stringResource(R.string.edit), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (modelNames.isEmpty()) {
        Text(stringResource(R.string.model_link_no_models), Modifier.padding(vertical = 12.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    modelNames.forEachIndexed { index, model ->
        if (index > 0) HorizontalDivider(thickness = .6.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .56f))
        WorkspaceModelRow(name = model, usage = modelUsage[model].orEmpty())
    }
    ModelDetailDivider()
    WorkspaceSectionLabel(text = stringResource(R.string.model_link_model_settings))
    if (providerSaved) modelSettingsContent()
    ModelDetailDivider()
    ModelRequestCapabilities(
        streaming = enableStreamOutputInput,
        onStreamingChange = { enableStreamOutputInput = it },
        toolCall = enableToolCallInput,
        onToolCallChange = { enableToolCallInput = it },
        images = enableDirectImageProcessingInput,
        onImagesChange = { enableDirectImageProcessingInput = it },
        audio = enableDirectAudioProcessingInput,
        onAudioChange = { enableDirectAudioProcessingInput = it },
        video = enableDirectVideoProcessingInput,
        onVideoChange = { enableDirectVideoProcessingInput = it },
        supportsAudioVideo = !isCodexProvider && !isAntigravityProvider,
        providerSwitch = when (val capability = providerCapability(selectedApiProvider)) {
            ProviderCapability.CODEX_SEARCH -> ProviderCapabilitySwitch(
                capability, stringResource(R.string.enable_codex_web_search),
                stringResource(R.string.enable_codex_web_search_desc), enableCodexWebSearchInput,
            ) { enableCodexWebSearchInput = it }
            ProviderCapability.GOOGLE_SEARCH -> ProviderCapabilitySwitch(
                capability, stringResource(R.string.enable_google_search),
                stringResource(R.string.enable_google_search_desc), enableGoogleSearchInput,
            ) { enableGoogleSearchInput = it }
            ProviderCapability.CLAUDE_CACHE -> ProviderCapabilitySwitch(
                capability, stringResource(R.string.enable_claude_1h_prompt_cache),
                stringResource(R.string.enable_claude_1h_prompt_cache_desc), enableClaude1hPromptCacheInput,
            ) { enableClaude1hPromptCacheInput = it }
            ProviderCapability.PERSISTENT_CLOCK -> if (targetSaved) ProviderCapabilitySwitch(
                capability, stringResource(R.string.model_link_persistent_clock),
                stringResource(R.string.model_link_persistent_clock_desc), enablePersistentClockInput,
            ) { enablePersistentClockInput = it } else null
            null -> null
        },
    )
    if (showApiProviderDialog) {
        key(config.apiProviderTypeId, config.apiEndpoint, config.apiKeys, config.customHeaders) {
            ApiProviderDialog(
                selectedProviderTypeId = selectedProviderTypeId,
                confirmCredentialRemoval = config.hasProviderCredentials,
                onDismissRequest = { showApiProviderDialog = false },
                onProviderSelected = { providerId ->
                    showApiProviderDialog = false
                    if (!providerId.equals(selectedProviderTypeId, ignoreCase = true)) {
                        changeProvider(providerId)
                        scope.launch {
                            try {
                                flushSettings(showSuccess = false)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                showNotification(context.getString(R.string.save_failed), OKToast.Kind.Error)
                            }
                        }
                    }
                },
            )
        }
    }
    if (showEndpointDialog) {
        ModelEndpointEditor(
            endpoint = apiEndpointInput,
            provider = selectedApiProvider,
            presets = endpointOptions,
            fixedNote = when {
                isCodexProvider -> stringResource(R.string.codex_endpoint_fixed)
                isAntigravityProvider -> stringResource(R.string.antigravity_endpoint_fixed)
                else -> null
            },
            onDismiss = { showEndpointDialog = false },
            onApply = { endpoint -> updateEndpoint(endpoint); showEndpointDialog = false },
        )
    }
    if (showAntigravityLoginDialog) {
        AntigravityLoginDialog(
            onDismissRequest = { showAntigravityLoginDialog = false },
            onLoginSuccess = {
                showAntigravityLoginDialog = false
                scope.launch {
                    EnhancedAIService.refreshAllServices(configManager.appContext)
                    showNotification(context.getString(R.string.antigravity_login_success), OKToast.Kind.Success)
                    refreshAntigravityQuota()
                }
            },
        )
    }

    if (showCodexLoginDialog) {
        CodexLoginDialog(
            onDismissRequest = { showCodexLoginDialog = false },
            onLoginSuccess = {
                showCodexLoginDialog = false
                scope.launch {
                    EnhancedAIService.refreshAllServices(configManager.appContext)
                    showNotification(context.getString(R.string.codex_login_success), OKToast.Kind.Success)
                }
            },
        )
    }

    if (showModelsDialog) {
        key(config.id, selectedProviderTypeId, apiEndpointInput) {
            ModelListEditor(
                providerId = selectedProviderTypeId,
                initialModels = modelNames,
                initialOrder = modelOrderInput,
                manualAllowed = !isEmbeddedLocalProvider,
                modelUsage = modelUsage,
                fetchBlocked = when {
                    canRequestModelList -> null
                    isCodexProvider || isAntigravityProvider -> stringResource(R.string.model_link_sign_in_to_fetch)
                    else -> stringResource(R.string.fill_endpoint_and_key)
                },
                onFetch = { fetchAvailableModels() },
                onDismiss = { showModelsDialog = false },
                onApply = { selection, order ->
                    modelNameInput = selection.joinToString(",")
                    modelOrderInput = order
                    showModelsDialog = false
                },
            )
        }
    }
}

@Composable
private fun ModelDetailDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(top = 20.dp, bottom = 10.dp),
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

@Composable
private fun AntigravityAuthSettingsBlock(
    authState: AntigravityAuthState?,
    groups: List<AntigravityQuotaGroup>,
    planLabel: String?,
    quotaLoading: Boolean,
    quotaError: Boolean,
    quotaNowMillis: Long,
    onLogin: () -> Unit,
    onRefreshQuota: () -> Unit,
    onLogout: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.antigravity_auth_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        if (authState == null) {
            Text(
                text = stringResource(R.string.antigravity_auth_not_logged_in),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onLogin, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.antigravity_login_action))
            }
        } else {
            Text(
                text = stringResource(
                    R.string.antigravity_auth_account,
                    authState.email ?: authState.projectId,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.antigravity_plan,
                        planLabel?.takeIf { it.isNotBlank() } ?: "-",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onRefreshQuota, enabled = !quotaLoading) {
                    if (quotaLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.antigravity_quota_refresh),
                        )
                    }
                }
            }
            AntigravityQuotaCapsule(
                groups = groups,
                quotaError = quotaError,
                nowMillis = quotaNowMillis,
            )
            OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.antigravity_logout_action))
            }
        }
    }
}

@Composable
private fun AntigravityQuotaCapsule(
    groups: List<AntigravityQuotaGroup>,
    quotaError: Boolean,
    nowMillis: Long,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (groups.isEmpty()) {
                Text(
                    text = stringResource(R.string.antigravity_quota_no_data),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            groups.forEachIndexed { index, group ->
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                }
                Text(
                    text = group.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                group.buckets.forEach { bucket ->
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = bucket.label,
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Text(
                                text = stringResource(
                                    R.string.antigravity_quota_remaining,
                                    bucket.remainingPercent,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { bucket.remainingPercent / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(6.dp)),
                        )
                        bucket.resetTime?.let { resetTime ->
                            Text(
                                text = formatAntigravityReset(resetTime, nowMillis),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (quotaError) {
                Text(
                    text = stringResource(R.string.antigravity_quota_unavailable),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun formatAntigravityReset(resetTime: String, nowMillis: Long): String {
    val resetAt = runCatching { java.time.Instant.parse(resetTime).toEpochMilli() }.getOrNull()
        ?: return stringResource(R.string.antigravity_quota_reset_unknown)
    val seconds = ((resetAt - nowMillis) / 1000L).coerceAtLeast(0L)
    val days = seconds / 86_400L
    if (days > 0L) {
        return stringResource(R.string.codex_reset_after_days, days)
    }
    val hours = seconds / 3_600L
    val minutes = (seconds % 3_600L) / 60L
    return stringResource(R.string.codex_reset_after_clock, hours, minutes)
}

@Composable
private fun CodexAuthSettingsBlock(
    authState: CodexAuthState?,
    usage: CodexUsageSnapshot?,
    usageLoading: Boolean,
    usageError: Boolean,
    usageNowEpochSeconds: Long,
    onLogin: () -> Unit,
    onRefreshUsage: () -> Unit,
    onLogout: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.codex_auth_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        if (authState == null) {
            Text(
                text = stringResource(R.string.codex_auth_not_logged_in),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onLogin, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.codex_login_action))
            }
        } else {
            Text(
                text = authState.email?.let { email ->
                    stringResource(R.string.codex_auth_account, email)
                } ?: stringResource(R.string.codex_auth_account, authState.accountId),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.codex_plan,
                        formatCodexPlanType(usage?.planType),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onRefreshUsage,
                    enabled = !usageLoading,
                ) {
                    if (usageLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.codex_usage_refresh),
                        )
                    }
                }
            }

            CodexQuotaCapsule(
                usage = usage,
                usageError = usageError,
                nowEpochSeconds = usageNowEpochSeconds,
            )

            OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.codex_logout_action))
            }
        }
    }
}

@Composable
private fun CodexQuotaCapsule(
    usage: CodexUsageSnapshot?,
    usageError: Boolean,
    nowEpochSeconds: Long,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CodexQuotaWindowRow(
                label = stringResource(R.string.codex_quota_five_hour),
                window = usage?.fiveHourWindow,
                nowEpochSeconds = nowEpochSeconds,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            CodexQuotaWindowRow(
                label = stringResource(R.string.codex_quota_seven_day),
                window = usage?.sevenDayWindow,
                nowEpochSeconds = nowEpochSeconds,
            )
            if (usageError) {
                Text(
                    text = stringResource(R.string.codex_usage_unavailable),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun CodexQuotaWindowRow(
    label: String,
    window: CodexUsageWindow?,
    nowEpochSeconds: Long,
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = window?.let {
                    stringResource(R.string.codex_quota_remaining, it.remainingPercent)
                }
                    ?: stringResource(R.string.codex_quota_no_data),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (window != null) {
            LinearProgressIndicator(
                progress = { window.remainingPercent / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(6.dp)),
            )
        }

        val resetAt = window?.resetsAtEpochSeconds
        if (resetAt != null) {
            Text(
                text = formatCodexResetCountdown(resetAt, nowEpochSeconds),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatCodexPlanType(planType: String?): String {
    val normalized = planType?.trim()?.takeIf { it.isNotEmpty() } ?: return "-"
    return normalized
        .lowercase()
        .split('_', '-')
        .joinToString(" ") { part -> part.replaceFirstChar { it.uppercaseChar() } }
}

@Composable
private fun formatCodexResetCountdown(resetAtEpochSeconds: Long, nowEpochSeconds: Long): String {
    val seconds = (resetAtEpochSeconds - nowEpochSeconds).coerceAtLeast(0L)
    val days = seconds / 86_400L
    if (days > 0L) {
        return stringResource(R.string.codex_reset_after_days, days)
    }

    val hours = seconds / 3_600L
    val minutes = (seconds % 3_600L) / 60L
    return stringResource(R.string.codex_reset_after_clock, hours, minutes)
}

internal fun getBuiltInProviderDisplayName(provider: ApiProviderType, context: android.content.Context): String {
    return when (provider) {
        ApiProviderType.OPENAI -> context.getString(R.string.provider_openai)
        ApiProviderType.XAI -> context.getString(R.string.provider_xai)
        ApiProviderType.OPENAI_RESPONSES -> context.getString(R.string.provider_openai_responses)
        ApiProviderType.OPENAI_CODEX -> context.getString(R.string.provider_openai_codex)
        ApiProviderType.ANTIGRAVITY -> context.getString(R.string.provider_antigravity)
        ApiProviderType.OPENAI_RESPONSES_GENERIC -> context.getString(R.string.provider_openai_responses_generic)
        ApiProviderType.OPENAI_GENERIC -> context.getString(R.string.provider_openai_generic)
        ApiProviderType.ANTHROPIC -> context.getString(R.string.provider_anthropic)
        ApiProviderType.ANTHROPIC_GENERIC -> context.getString(R.string.provider_anthropic_generic)
        ApiProviderType.GOOGLE -> context.getString(R.string.provider_google)
        ApiProviderType.GEMINI_GENERIC -> context.getString(R.string.provider_gemini_generic)
        ApiProviderType.BAIDU -> context.getString(R.string.provider_baidu)
        ApiProviderType.ALIYUN -> context.getString(R.string.provider_aliyun)
        ApiProviderType.XUNFEI -> context.getString(R.string.provider_xunfei)
        ApiProviderType.ZHIPU -> context.getString(R.string.provider_zhipu)
        ApiProviderType.BAICHUAN -> context.getString(R.string.provider_baichuan)
        ApiProviderType.MOONSHOT -> context.getString(R.string.provider_moonshot)
        ApiProviderType.MIMO -> context.getString(R.string.provider_mimo)
        ApiProviderType.DEEPSEEK -> context.getString(R.string.provider_deepseek)
        ApiProviderType.MISTRAL -> context.getString(R.string.provider_mistral)
        ApiProviderType.SILICONFLOW -> context.getString(R.string.provider_siliconflow)
        ApiProviderType.OPENROUTER -> context.getString(R.string.provider_openrouter)
        ApiProviderType.OPENCODE -> context.getString(R.string.provider_opencode)
        ApiProviderType.FOUR_ROUTER -> context.getString(R.string.provider_4router)
        ApiProviderType.NOUS_PORTAL -> context.getString(R.string.provider_nous_portal)
        ApiProviderType.INFINIAI -> context.getString(R.string.provider_infiniai)
        ApiProviderType.ALIPAY_BAILING -> context.getString(R.string.provider_alipay_bailing)
        ApiProviderType.DOUBAO -> context.getString(R.string.provider_doubao)
        ApiProviderType.NVIDIA -> context.getString(R.string.provider_nvidia)
        ApiProviderType.LMSTUDIO -> context.getString(R.string.provider_lmstudio)
        ApiProviderType.OLLAMA -> context.getString(R.string.provider_ollama)
        ApiProviderType.OPENAI_LOCAL -> context.getString(R.string.provider_openai_local)
        ApiProviderType.MNN -> context.getString(R.string.provider_mnn)
        ApiProviderType.LLAMA_CPP -> context.getString(R.string.provider_llama_cpp)
        ApiProviderType.PPINFRA -> context.getString(R.string.provider_ppinfra)
        ApiProviderType.NOVITA -> context.getString(R.string.provider_novita)
        ApiProviderType.MINIMAX -> context.getString(R.string.provider_minimax)
        ApiProviderType.OTHER -> context.getString(R.string.provider_other)
    }
}

internal fun getProviderDisplayName(providerTypeId: String, context: android.content.Context): String {
    val builtInProvider = ApiProviderType.fromProviderTypeId(providerTypeId)
    if (builtInProvider != null) {
        return getBuiltInProviderDisplayName(builtInProvider, context)
    }
    return ToolPkgAiProviderRegistry.get(providerTypeId)?.displayName ?: providerTypeId
}

@Composable
internal fun SettingsSectionHeader(
        icon: ImageVector,
        title: String,
        subtitle: String? = null
) {
    Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
            )
            subtitle?.let {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun SettingsInfoBanner(text: String) {
    Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer
    ) {
        Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
            )
        }
    }
}

@Composable
internal fun SettingsTextField(
    title: String,
    subtitle: String? = null,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    interactionSource: MutableInteractionSource? = null,
    valueFilter: ((String) -> String)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    unitText: String? = null,
    onClick: (() -> Unit)? = null
) {
    val focusManager = LocalFocusManager.current
    val backgroundColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    val resolvedInteractionSource = interactionSource ?: remember { MutableInteractionSource() }
    val inputEnabled = enabled && !readOnly

    Surface(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (onClick != null) {
                        Modifier.clickable { onClick() }
                    } else {
                        Modifier
                    }
                ),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
            )
            subtitle?.let {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(6.dp),
                        color = backgroundColor,
                        tonalElevation = 0.dp
                ) {
                    BasicTextField(
                            value = value,
                            onValueChange = { newValue ->
                                if (!inputEnabled) return@BasicTextField
                                val filtered = valueFilter?.invoke(newValue) ?: newValue
                                onValueChange(filtered)
                            },
                            singleLine = singleLine,
                            enabled = inputEnabled,
                            keyboardOptions = keyboardOptions,
                            keyboardActions = keyboardActions,
                            visualTransformation = visualTransformation,
                            interactionSource = resolvedInteractionSource,
                            modifier = Modifier.fillMaxWidth().bringIntoViewOnImeFocus(),
                            textStyle =
                                    TextStyle(
                                            color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold
                                    ),
                            decorationBox = { innerTextField ->
                                Row(
                                        modifier =
                                                Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(modifier = Modifier.weight(1f)) {
                                        if (value.isEmpty()) {
                                            Text(
                                                    text = placeholder,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        innerTextField()
                                    }
                                    unitText?.let {
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                                text = it,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                    )
                }
                trailingContent?.invoke()
            }
        }
    }
}

@Composable
private fun SettingsSelectorRow(
        title: String,
        subtitle: String,
        value: String,
        onClick: () -> Unit,
        leadingContent: (@Composable () -> Unit)? = null,
) {
    Surface(
            modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onClick() },
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
        ) {
            leadingContent?.invoke()
            Column(modifier = Modifier.weight(1f)) {
                Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                            .padding(end = 8.dp)
                            .weight(0.5f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
            )
            Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
internal fun SettingsSwitchRow(
        title: String,
        subtitle: String,
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit,
        enabled: Boolean = true
) {
    Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Row(
                modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        }
    }
}

@Composable
private fun MnnSettingsBlock(
        mnnForwardTypeInput: Int,
        onForwardTypeSelected: (Int) -> Unit,
        mnnThreadCountInput: String,
        onThreadCountChange: (String) -> Unit,
        navigateToMnnModelDownload: (() -> Unit)?
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsInfoBanner(text = stringResource(R.string.mnn_local_model_tip))

        navigateToMnnModelDownload?.let { navigate ->
            Button(
                    onClick = navigate,
                    modifier = Modifier.fillMaxWidth(),
                    colors =
                            ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
            ) {
                Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.mnn_model_download))
            }
        }

        var showForwardTypeDialog by remember { mutableStateOf(false) }

        SettingsSelectorRow(
                title = stringResource(R.string.mnn_forward_type),
                subtitle = stringResource(R.string.select),
                value = forwardTypeName(mnnForwardTypeInput),
                onClick = { showForwardTypeDialog = true }
        )

        if (showForwardTypeDialog) {
            Dialog(onDismissRequest = { showForwardTypeDialog = false }) {
                Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                                text = stringResource(R.string.mnn_forward_type),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(bottom = 12.dp)
                        )
                        listOf(
                                0 to "CPU",
                                3 to "OpenCL",
                                4 to "Auto",
                                6 to "OpenGL",
                                7 to "Vulkan"
                        ).forEach { (type, name) ->
                            Surface(
                                    modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
                                            .clickable {
                                                onForwardTypeSelected(type)
                                                showForwardTypeDialog = false
                                            },
                                    shape = RoundedCornerShape(8.dp),
                                    color =
                                            if (mnnForwardTypeInput == type)
                                                    MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surface
                            ) {
                                Text(
                                        text = name,
                                        modifier = Modifier.padding(14.dp),
                                        style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }
                }
            }
        }

        SettingsTextField(
                title = stringResource(R.string.mnn_thread_count),
                value = mnnThreadCountInput,
                onValueChange = onThreadCountChange,
                placeholder = "4",
                keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                ),
                valueFilter = { input -> input.filter { it.isDigit() } }
        )
    }
}

@Composable
private fun LlamaSettingsBlock(
        llamaThreadCountInput: String,
        onThreadCountChange: (String) -> Unit,
        llamaContextSizeInput: String,
        onContextSizeChange: (String) -> Unit,
        llamaGpuLayersInput: String,
        onGpuLayersChange: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsInfoBanner(text = stringResource(R.string.llama_local_model_tip))

        SettingsInfoBanner(
            text =
                stringResource(R.string.llama_local_model_download_tip) +
                    "\n" +
                    stringResource(
                        R.string.llama_local_model_dir,
                        LlamaProvider.getModelsDir().absolutePath
                    )
        )

        SettingsTextField(
                title = stringResource(R.string.llama_thread_count),
                value = llamaThreadCountInput,
                onValueChange = onThreadCountChange,
                placeholder = "4",
                keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                ),
                valueFilter = { input -> input.filter { it.isDigit() } }
        )

        SettingsTextField(
                title = stringResource(R.string.llama_context_size),
                subtitle = stringResource(R.string.llama_context_size_subtitle),
                value = llamaContextSizeInput,
                onValueChange = onContextSizeChange,
                placeholder = "2048",
                keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                ),
                valueFilter = { input -> input.filter { it.isDigit() } }
        )

        SettingsTextField(
                title = stringResource(R.string.llama_gpu_layers),
                subtitle = stringResource(R.string.llama_gpu_layers_subtitle),
                value = llamaGpuLayersInput,
                onValueChange = onGpuLayersChange,
                placeholder = "0",
                keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                ),
                valueFilter = { input -> input.filter { it.isDigit() } }
        )

        SettingsInfoBanner(text = stringResource(R.string.llama_auto_config_tip))
    }
}

private fun forwardTypeName(type: Int): String {
    return when (type) {
        0 -> "CPU"
        3 -> "OpenCL"
        4 -> "Auto"
        6 -> "OpenGL"
        7 -> "Vulkan"
        else -> "CPU"
    }
}
