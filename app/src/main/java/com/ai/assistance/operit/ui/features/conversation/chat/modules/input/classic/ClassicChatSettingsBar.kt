package com.ai.assistance.operit.ui.features.conversation.chat.modules.input.classic
import com.ai.assistance.operit.ui.theme.script.rememberComposerMenuMotion
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import com.ai.assistance.operit.ui.features.conversation.chat.modules.sidebar.ChatControls
import com.ai.assistance.operit.ui.features.conversation.chat.modules.sidebar.ClassicHeader

import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton


import com.ai.assistance.operit.ui.features.conversation.chat.modules.usage.ChatContextUsageEntry
import com.ai.assistance.operit.ui.features.conversation.chat.modules.usage.ChatContextUsageDialog
import com.ai.assistance.operit.ui.features.conversation.chat.viewmodel.ChatViewModel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Portrait
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.api.chat.model.ThinkingQualityMapping
import com.ai.assistance.operit.api.chat.model.ThinkingQualityMappingRegistry
import com.ai.assistance.operit.core.memory.extraction.MemoryAutoSaveScheduler
import com.ai.assistance.operit.data.character.CharacterCardChatModelBindingMode
import com.ai.assistance.operit.data.character.CharacterCardMemoryProfileBindingMode
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.config.model.ModelConfigSelection
import com.ai.assistance.operit.data.memory.profile.MemorySpace
import com.ai.assistance.operit.data.preferences.CharacterCardManager
import com.ai.assistance.operit.data.preferences.ActivePromptManager
import com.ai.assistance.operit.data.character.ActivePrompt
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.preferences.MemorySearchSettingsPreferences
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.data.config.model.getModelList
import com.ai.assistance.operit.data.preferences.UserPreferencesManager
import com.ai.assistance.operit.data.repository.MemoryAutoSaveCandidateRepository
import com.ai.assistance.operit.ui.common.icons.MaterialIconNameResolver
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.InputMenuToggleHookParams
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.InputMenuToggleDefinition
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.InputMenuTogglePluginRegistry
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.InputMenuToggleSlots
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.CharacterCardMemoryBindingSwitchConfirmDialog
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.CharacterCardModelBindingSwitchConfirmDialog
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.ToolPromptManagerDialog
import com.ai.assistance.operit.ui.features.conversation.chat.modules.input.common.ThinkingQualitySlider
import com.ai.assistance.operit.ui.permissions.PermissionLevel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.ai.assistance.operit.R

@Composable
internal fun ClassicChatSettingsBar(
    characterName: String,
    prompt: ActivePrompt,
    actualViewModel: ChatViewModel,
    currentChatId: String?,
    featureStates: Map<String, Boolean>,
    onToggleFeature: (String) -> Unit,
    inputMenuRuntime: String = "main",
    permissionLevel: PermissionLevel,
    onSetPermissionLevel: (PermissionLevel) -> Unit,
    enableThinkingMode: Boolean,
    onToggleThinkingMode: () -> Unit,
    thinkingOptionId: String,
    onThinkingOptionIdChange: (String) -> Unit,
    enableMemoryAutoUpdate: Boolean,
    onToggleMemoryAutoUpdate: () -> Unit,
    onNavigateToMemoryBase: () -> Unit,
    onNavigateToModelConfig: () -> Unit,
    onNavigateToPackageManager: () -> Unit,
    enableTools: Boolean,
    onToggleTools: () -> Unit,
    toolPromptVisibility: Map<String, Boolean>,
    onSaveToolPromptVisibilityMap: (Map<String, Boolean>) -> Unit,
    toolOrder: List<String> = emptyList(),
    onSaveToolOrder: (List<String>) -> Unit = {},
    disableUserPreferenceDescription: Boolean,
    onToggleDisableUserPreferenceDescription: () -> Unit,
    onManualMemoryUpdate: () -> Unit,
    characterCardBoundChatModelConfigId: String? = null,
    characterCardBoundChatModelIndex: Int = 0,
    characterCardBoundChatModelId: String? = null,
    characterCardBoundMemoryProfileId: String? = null
) {
    val windowTokens by actualViewModel.currentWindowSize.collectAsState()
    val capacityInK by actualViewModel.maxWindowSizeInK.collectAsState()
    var panel by remember { mutableStateOf<ClassicPanel?>(null) }
    val menuMotion = rememberComposerMenuMotion(panel != null) { panel != null }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun open(next: ClassicPanel) {
        focus.clearFocus()
        keyboard?.hide()
        panel = next
    }
    var showContextUsageDialog by remember { mutableStateOf(false) }
    if (showContextUsageDialog) {
        ChatContextUsageDialog(actualViewModel) { showContextUsageDialog = false }
    }
    var infoPopupContent by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showMemorySection by remember { mutableStateOf(false) }
    var showToolsSection by remember { mutableStateOf(false) }
    var showPluginsSection by remember { mutableStateOf(false) }
    var showMemoryDropdown by remember { mutableStateOf(false) }
    var showToolPromptManagerDialog by remember { mutableStateOf(false) }
    var showCharacterCardBindingSwitchConfirm by remember { mutableStateOf(false) }
    var pendingCharacterCardModelSelection by remember { mutableStateOf<FunctionConfigMapping?>(null) }
    var showCharacterCardMemoryBindingSwitchConfirm by remember { mutableStateOf(false) }
    var pendingCharacterCardMemorySelection by remember { mutableStateOf<String?>(null) }

    // 将模型选择逻辑封装到组件内部
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val characterCardManager = remember { CharacterCardManager.getInstance(context) }
    val activePromptManager = remember { ActivePromptManager.getInstance(context) }
    val functionalConfigManager = remember { FunctionalConfigManager(context) }
    val modelConfigManager = remember { ModelConfigManager(context) }
    val configMappingWithIndex by
            functionalConfigManager.functionConfigMappingWithIndexFlow.collectAsState(initial = emptyMap())
    val configSelection by
            modelConfigManager.configSelectionFlow.collectAsState(initial = ModelConfigSelection())
    val configSummaries = configSelection.allConfigs
    val currentConfigMapping =
            configMappingWithIndex[FunctionType.CHAT] ?: FunctionConfigMapping(FunctionalConfigManager.DEFAULT_CONFIG_ID, 0)
    val isModelSelectionLockedByCharacterCard = !characterCardBoundChatModelConfigId.isNullOrBlank()
    val isMemorySelectionLockedByCharacterCard = !characterCardBoundMemoryProfileId.isNullOrBlank()
    val effectiveCurrentConfigMapping =
            if (isModelSelectionLockedByCharacterCard) {
                FunctionConfigMapping(
                        characterCardBoundChatModelConfigId
                                ?: FunctionalConfigManager.DEFAULT_CONFIG_ID,
                        modelIndex = characterCardBoundChatModelIndex.coerceAtLeast(0),
                        modelId = characterCardBoundChatModelId,
                )
            } else {
                currentConfigMapping
            }
    
    val userPreferencesManager = remember { UserPreferencesManager.getInstance(context) }
    val activeProfileId by
            userPreferencesManager.activeMemorySpaceIdFlow.collectAsState(initial = "default")
    var preferenceProfiles by remember { mutableStateOf<List<MemorySpace>>(emptyList()) }
    val effectiveCurrentProfileId =
        if (isMemorySelectionLockedByCharacterCard) {
            characterCardBoundMemoryProfileId ?: activeProfileId
        } else {
            activeProfileId
        }
    LaunchedEffect(panel) {
        if (panel != ClassicPanel.Settings) return@LaunchedEffect
        val profileIds = userPreferencesManager.memorySpaceListFlow.first()
        preferenceProfiles =
                profileIds.map { id -> userPreferencesManager.getMemorySpaceFlow(id).first() }
    }
    
    // 获取聊天设置按钮右边距设置
    val chatSettingsBarRightMargin by
            userPreferencesManager.chatSettingsButtonEndPadding.collectAsState(initial = 2f)
    val inputMenuToggles = if (panel == null) emptyList() else InputMenuTogglePluginRegistry.changeVersion.collectAsState().value.let {
        InputMenuTogglePluginRegistry.createToggles(
            params = InputMenuToggleHookParams(
                context = context,
                chatId = currentChatId,
                featureStates = featureStates,
                onToggleFeature = onToggleFeature,
                runtime = inputMenuRuntime
            )
        )
    }
    val inputMenuTogglesBySlot = inputMenuToggles.groupBy { InputMenuToggleSlots.normalize(it.slot) }
    val defaultInputMenuToggles = inputMenuTogglesBySlot[InputMenuToggleSlots.DEFAULT].orEmpty()
    val generalInputMenuToggles = inputMenuTogglesBySlot[InputMenuToggleSlots.GENERAL].orEmpty()
    val pluginToggleCount = generalInputMenuToggles.size + defaultInputMenuToggles.size
    val pluginEnabledCount = (generalInputMenuToggles + defaultInputMenuToggles).count { it.isChecked }
    val currentProfileName =
        preferenceProfiles.find { it.id == effectiveCurrentProfileId }?.name ?: stringResource(R.string.not_selected)
    val currentConfig = configSummaries.find { it.id == effectiveCurrentConfigMapping.configId }
    val currentModelName = remember(currentConfig?.modelName, effectiveCurrentConfigMapping) {
        val models = getModelList(currentConfig?.modelName.orEmpty())
        models.getOrNull(effectiveCurrentConfigMapping.classicModelIndex(models)).orEmpty()
    }
    var thinkingQualityMapping by remember(
        currentConfig?.id,
        currentConfig?.apiProviderTypeId,
        currentConfig?.apiEndpoint,
        currentConfig?.thinkingConfigurations,
        currentModelName,
    ) { mutableStateOf<ThinkingQualityMapping?>(null) }
    LaunchedEffect(
        currentConfig?.id,
        currentConfig?.apiProviderTypeId,
        currentConfig?.apiEndpoint,
        currentConfig?.thinkingConfigurations,
        currentModelName
    ) {
        if (currentModelName.isBlank()) return@LaunchedEffect
        thinkingQualityMapping = ThinkingQualityMappingRegistry.resolveForModel(
            providerTypeId = currentConfig?.apiProviderTypeId.orEmpty(),
            modelName = currentModelName,
            apiEndpoint = currentConfig?.apiEndpoint.orEmpty(),
            thinkingConfigurations = currentConfig?.thinkingConfigurations.orEmpty(),
        )
    }
    // 滑块只在交互时保存；读取配置时写回默认档位会与角色卡绑定加载发生竞态。

    val toolPermissionText =
        when (if (enableTools) permissionLevel else PermissionLevel.FORBID) {
            PermissionLevel.FORBID -> stringResource(R.string.agent_menu_permission_disabled)
            PermissionLevel.ASK -> stringResource(R.string.permission_level_ask)
            PermissionLevel.ALLOW -> stringResource(R.string.permission_level_allow)
        }

    val buildMemoryAutoSaveDetail: suspend () -> String = {
        val pendingCandidateCount =
            MemoryAutoSaveCandidateRepository(context, effectiveCurrentProfileId).countPendingAndFailedCandidates()
        val minutesUntilNextSave =
            MemoryAutoSaveScheduler.getInstance()?.getMinutesUntilNextRun(effectiveCurrentProfileId)
                ?: MemorySearchSettingsPreferences(context, effectiveCurrentProfileId).loadAutoSaveIntervalMinutes().toLong()
        context.getString(
            R.string.memory_auto_update_runtime_status,
            pendingCandidateCount,
            minutesUntilNextSave
        )
    }

    val onSelectModel: (FunctionConfigMapping) -> Unit = { selection ->
        if (selection.configId != effectiveCurrentConfigMapping.configId || selection.modelId != currentModelName) {
            if (isModelSelectionLockedByCharacterCard) {
                pendingCharacterCardModelSelection = selection
                showCharacterCardBindingSwitchConfirm = true
            } else {
                scope.launch {
                    functionalConfigManager.setConfigForFunction(
                        FunctionType.CHAT, selection.configId, selection.modelIndex, selection.modelId,
                    )
                    EnhancedAIService.refreshServiceForFunction(context, FunctionType.CHAT)
                }
            }
        }
    }
    val onSelectMemory: (String) -> Unit = { selectedId ->
        if (isMemorySelectionLockedByCharacterCard) {
            val isSameSelection = selectedId == effectiveCurrentProfileId
            if (isSameSelection) {
                showMemoryDropdown = false
            } else {
                pendingCharacterCardMemorySelection = selectedId
                showMemoryDropdown = false
                showCharacterCardMemoryBindingSwitchConfirm = true
            }
        } else {
            scope.launch {
                userPreferencesManager.setActiveMemorySpace(selectedId)
                // 用户偏好和记忆库绑定，可能影响AI行为，所以刷新服务
                EnhancedAIService.refreshServiceForFunction(context, FunctionType.CHAT)
            }
        }
    }


    val modelLabel = currentModelName.ifEmpty { stringResource(R.string.not_selected) }
    var headerHeight by remember { mutableIntStateOf(0) }
    ChatControls(
        modifier = Modifier.onSizeChanged { headerHeight = it.height }.padding(horizontal = 6.dp),
        classic = ClassicHeader(
            character = characterName, model = modelLabel,
            tokens = windowTokens, capacity = (capacityInK * 1024f).toLong(),
            settingsEndPadding = chatSettingsBarRightMargin,
            onModel = { open(ClassicPanel.Model) },
            onUsage = { focus.clearFocus(); keyboard?.hide(); showContextUsageDialog = true },
            onSettings = { if (menuMotion.isSettled && panel == null) open(ClassicPanel.Settings) },
            settingsEnabled = panel == null && menuMotion.isSettled,
            settingsProgress = { menuMotion.buttonProgress.value },
        ),
    )
    panel?.let { page ->
        val back: () -> Unit = {
            panel = if (page == ClassicPanel.SettingsModel) ClassicPanel.Settings else null
        }
        ClassicPanelDialog(
            page = page, top = with(LocalDensity.current) { headerHeight.toDp() },
            onBack = back, onClose = { panel = null },
        ) {
            if (page == ClassicPanel.Settings) {
                ChatContextUsageEntry(actualViewModel, onClick = {
                    panel = null
                    showContextUsageDialog = true
                })
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                ClassicSettingsFoldSection(
                    title = stringResource(R.string.memory),
                    value = currentProfileName,
                    icon = Icons.Outlined.Portrait,
                    expanded = showMemorySection,
                    showTopDivider = false,
                    onExpandedChange = {
                        showMemorySection = it
                        if (!it) {
                            showMemoryDropdown = false
                        }
                    }
                ) {
                    MemorySelectorItem(
                        preferenceProfiles = preferenceProfiles,
                        currentProfileId = effectiveCurrentProfileId,
                        onSelectMemory = onSelectMemory,
                        expanded = showMemoryDropdown,
                        onExpandedChange = { showMemoryDropdown = it },
                        onInfoClick = {
                            infoPopupContent = context.getString(R.string.memory) to context.getString(R.string.memory_desc)
                            panel = null
                        },
                        onManageClick = {
                            panel = null
                            onNavigateToMemoryBase()
                        },
                    )
                    inputMenuTogglesBySlot[InputMenuToggleSlots.MEMORY].orEmpty().forEach { toggle ->
                        InputMenuToggleSettingItem(
                            toggle = toggle,
                            onInfoClick = { title, description ->
                                infoPopupContent = title to description
                                panel = null
                            }
                        )
                    }
                    SettingItem(
                        title = stringResource(R.string.memory_auto_update),
                        icon = if (enableMemoryAutoUpdate) Icons.Rounded.Save else Icons.Outlined.Save,
                        iconTint = if (enableMemoryAutoUpdate) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        isChecked = enableMemoryAutoUpdate,
                        onToggle = onToggleMemoryAutoUpdate,
                        onInfoClick = {
                            scope.launch {
                                infoPopupContent =
                                    context.getString(R.string.memory_auto_update) to
                                        buildMemoryAutoSaveDetail()
                            }
                            panel = null
                        }
                    )
                    ActionSettingItem(
                        title = stringResource(R.string.manual_memory_update),
                        icon = Icons.Outlined.Save,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        onClick = {
                            onManualMemoryUpdate()
                            panel = null
                        },
                        onInfoClick = {
                            infoPopupContent =
                                context.getString(R.string.manual_memory_update) to context.getString(R.string.manual_memory_update_desc)
                            panel = null
                        }
                    )
                    SettingItem(
                        title = stringResource(R.string.disable_user_preference_description),
                        icon =
                                if (disableUserPreferenceDescription) Icons.Outlined.Block
                                else Icons.Outlined.Portrait,
                        iconTint =
                                if (disableUserPreferenceDescription) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        isChecked = disableUserPreferenceDescription,
                        onToggle = onToggleDisableUserPreferenceDescription,
                        onInfoClick = {
                            infoPopupContent =
                                context.getString(R.string.disable_user_preference_description) to
                                    context.getString(R.string.disable_user_preference_description_desc)
                            panel = null
                        }
                    )
                }
                ClassicSettingsFoldSection(
                    title = stringResource(R.string.model), value = modelLabel, valueThemeTarget = "chat.modelName",
                    icon = Icons.Outlined.DataObject, expanded = false, opensPage = true,
                    onExpandedChange = { panel = ClassicPanel.SettingsModel },
                ) {}
                ClassicSettingsFoldSection(
                    title = stringResource(R.string.agent_menu_tools),
                    value = toolPermissionText,
                    icon = Icons.Outlined.Security,
                    expanded = showToolsSection,
                    onExpandedChange = { showToolsSection = it }
                ) {
                    ToolPermissionSettingItem(
                        enableTools = enableTools,
                        permissionLevel = permissionLevel,
                        onToggleTools = onToggleTools,
                        onSetPermissionLevel = onSetPermissionLevel,
                        onManageToolsClick = {
                            showToolPromptManagerDialog = true
                            panel = null
                        }
                    )
                    inputMenuTogglesBySlot[InputMenuToggleSlots.TOOLS].orEmpty().forEach { toggle ->
                        InputMenuToggleSettingItem(
                            toggle = toggle,
                            onInfoClick = { title, description ->
                                infoPopupContent = title to description
                                panel = null
                            }
                        )
                    }
                }
                ClassicSettingsFoldSection(
                    title = stringResource(R.string.agent_menu_plugins),
                    value = "$pluginEnabledCount/$pluginToggleCount",
                    icon = Icons.Outlined.Hub,
                    expanded = showPluginsSection,
                    onExpandedChange = { showPluginsSection = it }
                ) {
                    generalInputMenuToggles.forEach { toggle ->
                        InputMenuToggleSettingItem(
                            toggle = toggle,
                            onInfoClick = { title, description ->
                                infoPopupContent = title to description
                                panel = null
                            }
                        )
                    }
                    defaultInputMenuToggles.forEach { toggle ->
                        InputMenuToggleSettingItem(
                            toggle = toggle,
                            onInfoClick = { title, description ->
                                infoPopupContent = title to description
                                panel = null
                            }
                        )
                    }
                }
            } else {
                ClassicModelSelector(
                    selection = configSelection, current = effectiveCurrentConfigMapping,
                    modelLabel = modelLabel, bound = isModelSelectionLockedByCharacterCard,
                    onSelect = onSelectModel,
                    onInfo = {
                        infoPopupContent = context.getString(R.string.model_config) to context.getString(R.string.model_config_desc)
                        panel = null
                    },
                )
                inputMenuTogglesBySlot[InputMenuToggleSlots.MODEL].orEmpty().forEach { toggle ->
                    InputMenuToggleSettingItem(
                        toggle = toggle,
                        onInfoClick = { title, description ->
                            infoPopupContent = title to description
                            panel = null
                        }
                    )
                }
                ThinkingSettingsItem(
                    enableThinkingMode = enableThinkingMode || thinkingQualityMapping?.reasoningRequired == true,
                    onToggleThinkingMode = if (thinkingQualityMapping?.reasoningRequired == true) ({}) else onToggleThinkingMode,
                    thinkingOptionId = thinkingOptionId,
                    thinkingQualityMapping = thinkingQualityMapping,
                    onThinkingOptionIdChange = onThinkingOptionIdChange,
                    thinkingSlotToggles = inputMenuTogglesBySlot[InputMenuToggleSlots.THINKING].orEmpty(),
                    onThinkingQualityInfoClick = {
                        infoPopupContent =
                            context.getString(R.string.thinking_quality) to
                                context.getString(R.string.thinking_quality_desc)
                        panel = null
                    },
                    onToggleInfoClick = { title, description ->
                        infoPopupContent = title to description
                        panel = null
                    },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { panel = null; onNavigateToModelConfig() }, modifier = Modifier.weight(1f, fill = false)) {
                        Text(stringResource(R.string.manage_config))
                    }
                    TextButton(onClick = back) { Text(stringResource(R.string.done)) }
                }
            }
        }
    }
    LaunchedEffect(panel) {
        if (panel == null) {
            showMemoryDropdown = false
            showMemorySection = false
            showToolsSection = false
            showPluginsSection = false
        }
    }
    CharacterCardModelBindingSwitchConfirmDialog(
        visible = showCharacterCardBindingSwitchConfirm,
        onConfirm = {
            val selection = pendingCharacterCardModelSelection
            if (selection == null) {
                showCharacterCardBindingSwitchConfirm = false
                return@CharacterCardModelBindingSwitchConfirmDialog
            }
            scope.launch {
                val activePrompt = activePromptManager.getActivePrompt()
                val activeCard = when (activePrompt) {
                    is ActivePrompt.CharacterCard -> characterCardManager.getCharacterCard(activePrompt.id)
                    is ActivePrompt.CharacterGroup -> null
                }
                if (activeCard != null && activePrompt == prompt) {
                    characterCardManager.updateCharacterCard(
                        activeCard.copy(
                            chatModelBindingMode = CharacterCardChatModelBindingMode.FIXED_CONFIG,
                            chatModelConfigId = selection.configId,
                            chatModelIndex = selection.modelIndex.coerceAtLeast(0),
                            chatModelId = selection.modelId,
                        )
                    )
                    EnhancedAIService.refreshServiceForFunction(context, FunctionType.CHAT)
                }
                showCharacterCardBindingSwitchConfirm = false
                pendingCharacterCardModelSelection = null
            }
        },
        onDismiss = {
            showCharacterCardBindingSwitchConfirm = false
            pendingCharacterCardModelSelection = null
        }
    )

    CharacterCardMemoryBindingSwitchConfirmDialog(
        visible = showCharacterCardMemoryBindingSwitchConfirm,
        onConfirm = {
            val profileId = pendingCharacterCardMemorySelection
            if (profileId.isNullOrBlank()) {
                showCharacterCardMemoryBindingSwitchConfirm = false
                return@CharacterCardMemoryBindingSwitchConfirmDialog
            }
            scope.launch {
                val activePrompt = activePromptManager.getActivePrompt()
                val activeCard = when (activePrompt) {
                    is ActivePrompt.CharacterCard -> characterCardManager.getCharacterCard(activePrompt.id)
                    is ActivePrompt.CharacterGroup -> null
                }
                if (activeCard != null && activePrompt == prompt) {
                    characterCardManager.updateCharacterCard(
                        activeCard.copy(
                            memoryProfileBindingMode = CharacterCardMemoryProfileBindingMode.FIXED_PROFILE,
                            memoryProfileId = profileId,
                        )
                    )
                    EnhancedAIService.refreshServiceForFunction(context, FunctionType.CHAT)
                }
                showMemoryDropdown = false
                showCharacterCardMemoryBindingSwitchConfirm = false
                pendingCharacterCardMemorySelection = null
            }
        },
        onDismiss = {
            showCharacterCardMemoryBindingSwitchConfirm = false
            pendingCharacterCardMemorySelection = null
        }
    )

    ToolPromptManagerDialog(
        visible = showToolPromptManagerDialog,
        toolPromptVisibility = toolPromptVisibility,
        toolOrder = toolOrder,
        onSaveToolPromptVisibilityMap = onSaveToolPromptVisibilityMap,
        onSaveToolOrder = onSaveToolOrder,
        onDismissRequest = { showToolPromptManagerDialog = false },
        onManagePackagesClick = {
            showToolPromptManagerDialog = false
            onNavigateToPackageManager()
        },
    )
    infoPopupContent?.let { (title, message) ->
        AlertDialog(
            onDismissRequest = { infoPopupContent = null },
            title = { Text(title) },
            text = { Text(message, modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { infoPopupContent = null }) { Text(stringResource(R.string.ok)) } },
        )
    }
}

@Composable
private fun SettingItem(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    isChecked: Boolean,
    isEnabled: Boolean = true,
    onToggle: () -> Unit,
    onInfoClick: () -> Unit
) {
    val context = LocalContext.current
    val stateDescription = if (isChecked) {
        context.getString(R.string.enabled)
    } else {
        context.getString(R.string.disabled)
    }
    
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .padding(horizontal = 12.dp)
            .semantics {
                contentDescription = title
            }
            .toggleable(
                value = isChecked,
                enabled = isEnabled,
                onValueChange = { onToggle() },
                role = Role.Switch
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 图标
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier
                .size(16.dp)
                .clearAndSetSemantics {}
        )
        // 详情按钮（左侧）
        IconButton(onClick = onInfoClick, modifier = Modifier.size(24.dp)) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = stringResource(R.string.details),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(16.dp)
            )
        }
        // 文本
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color =
                if (isEnabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
                .clearAndSetSemantics {}
        )
        // 开关
        Switch(
            checked = isChecked,
            onCheckedChange = null, // 由Row的toggleable处理
            enabled = isEnabled,
            modifier = Modifier
                .scale(0.65f)
                .clearAndSetSemantics {},
                colors =
                        SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.primary,
                checkedTrackColor = MaterialTheme.colorScheme.primaryContainer,
                uncheckedThumbColor = MaterialTheme.colorScheme.outline,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        )
    }
}

@Composable
private fun InputMenuToggleSettingItem(
    toggle: InputMenuToggleDefinition,
    onInfoClick: (String, String) -> Unit
) {
    val context = LocalContext.current
    val toggleTitle =
        if (toggle.titleRes != 0) stringResource(toggle.titleRes)
        else toggle.title.orEmpty()
    val toggleIcon = MaterialIconNameResolver.resolveOrDefault(toggle.icon, Icons.Outlined.Hub)
    SettingItem(
        title = toggleTitle,
        icon = toggleIcon,
        iconTint =
            if (!toggle.isEnabled) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
            else if (toggle.isChecked) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        isChecked = toggle.isChecked,
        isEnabled = toggle.isEnabled,
        onToggle = toggle.onToggle,
        onInfoClick = {
            val infoTitle =
                if (toggle.titleRes != 0) context.getString(toggle.titleRes)
                else toggle.title.orEmpty()
            val infoDescription =
                if (toggle.descriptionRes != 0) context.getString(toggle.descriptionRes)
                else toggle.description.orEmpty()
            onInfoClick(infoTitle, infoDescription)
        }
    )
}

@Composable
private fun ClassicSettingsFoldSection(
    title: String,
    value: String,
    icon: ImageVector,
    expanded: Boolean,
    showTopDivider: Boolean = true,
    onExpandedChange: (Boolean) -> Unit,
    valueThemeTarget: String? = null,
    opensPage: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (showTopDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(top = 2.dp),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f)
            )
        }
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .heightIn(min = 46.dp)
                    .clickable { onExpandedChange(!expanded) }
                    .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(16.dp).clearAndSetSemantics {}
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = value,
                themeTarget = valueThemeTarget,
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector =
                    if (opensPage) Icons.AutoMirrored.Filled.KeyboardArrowRight
                    else if (expanded) Icons.Filled.KeyboardArrowUp
                    else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp)
            )
        }
        if (expanded) {
            Column(
                modifier =
                    Modifier.fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                        .padding(bottom = 4.dp),
                content = content
            )
        }
    }
}

@Composable
private fun ToolPermissionSettingItem(
    enableTools: Boolean,
    permissionLevel: PermissionLevel,
    onToggleTools: () -> Unit,
    onSetPermissionLevel: (PermissionLevel) -> Unit,
    onManageToolsClick: () -> Unit
) {
    val selectedLevel = if (enableTools) permissionLevel else PermissionLevel.FORBID

    Column(
        modifier =
            Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.permission_level),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
            listOf(PermissionLevel.FORBID, PermissionLevel.ASK, PermissionLevel.ALLOW).forEach { level ->
                val isSelected = selectedLevel == level
                val label =
                    when (level) {
                        PermissionLevel.FORBID -> stringResource(R.string.agent_menu_permission_disabled)
                        PermissionLevel.ASK -> stringResource(R.string.permission_level_ask)
                        PermissionLevel.ALLOW -> stringResource(R.string.permission_level_allow)
                    }
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(28.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primary
                                else Color.Transparent
                            )
                            .border(
                                1.dp,
                                if (isSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
                                RoundedCornerShape(999.dp)
                            )
                            .padding(horizontal = 10.dp)
                            .clickable {
                                if (!enableTools && level != PermissionLevel.FORBID) {
                                    onToggleTools()
                                }
                                if (enableTools && level == PermissionLevel.FORBID) {
                                    onToggleTools()
                                }
                                if (permissionLevel != level) {
                                    onSetPermissionLevel(level)
                                }
                            },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color =
                            if (isSelected) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurface,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (level != PermissionLevel.ALLOW) {
                    Spacer(modifier = Modifier.width(6.dp))
                }
            }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clickable(onClick = onManageToolsClick),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.manage_tools),
                color = MaterialTheme.colorScheme.primary,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun ThinkingSettingsItem(
    enableThinkingMode: Boolean,
    onToggleThinkingMode: () -> Unit,
    thinkingOptionId: String,
    thinkingQualityMapping: ThinkingQualityMapping?,
    onThinkingOptionIdChange: (String) -> Unit,
    thinkingSlotToggles: List<InputMenuToggleDefinition>,
    onThinkingQualityInfoClick: () -> Unit,
    onToggleInfoClick: (String, String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
            .padding(horizontal = 12.dp),
    ) {
        thinkingQualityMapping?.let { mapping ->
            ThinkingQualitySlider(
                label = stringResource(R.string.thinking_quality),
                mapping = mapping,
                enabled = enableThinkingMode || mapping.reasoningRequired,
                onEnabledChange = if (mapping.reasoningRequired) ({}) else onToggleThinkingMode,
                value = thinkingOptionId,
                onValueChange = onThinkingOptionIdChange,
                onInfoClick = onThinkingQualityInfoClick,
            )
        }

        thinkingSlotToggles.forEach { toggle ->
            InputMenuToggleSettingItem(
                toggle = toggle,
                onInfoClick = onToggleInfoClick,
            )
        }
    }
}

@Composable
private fun MemorySelectorItem(
    preferenceProfiles: List<MemorySpace>,
    currentProfileId: String,
    onSelectMemory: (String) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onInfoClick: () -> Unit,
    onManageClick: () -> Unit
) {
    val currentProfile = preferenceProfiles.find { it.id == currentProfileId }

    val currentProfileName = currentProfile?.name ?: stringResource(R.string.not_selected)
    val expandStateDesc = if (expanded) stringResource(R.string.expanded) else stringResource(R.string.collapsed)
    val accessibilityDesc = "${stringResource(R.string.memory)}: $currentProfileName, $expandStateDesc"
    
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
                modifier =
                        Modifier.fillMaxWidth()
                .heightIn(min = 46.dp)
                .semantics {
                    contentDescription = accessibilityDesc
                }
                .clickable { onExpandedChange(!expanded) }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Portrait,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier
                    .size(16.dp)
                    .clearAndSetSemantics {}
            )
            // 详情按钮（左侧）
            IconButton(onClick = onInfoClick, modifier = Modifier.size(24.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = stringResource(R.string.details),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp)
                )
            }
            Row(
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.memory) + ":",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.clearAndSetSemantics {}
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = currentProfile?.name ?: stringResource(R.string.not_selected),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f, fill = false).clearAndSetSemantics {}
                )
            }
            Icon(
                    imageVector =
                            if (expanded) Icons.Filled.KeyboardArrowUp
                            else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            )
        }

        if (expanded) {
            Column(
                    modifier =
                            Modifier.fillMaxWidth()
                                    .background(
                                            MaterialTheme.colorScheme.surface.copy(alpha = 0.5f)
                                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                preferenceProfiles.forEach { profile ->
                    val isSelected = profile.id == currentProfileId
                    Box(
                            modifier =
                                    Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                                            .background(
                                                    if (isSelected)
                                                            MaterialTheme.colorScheme.primary.copy(
                                                                    alpha = 0.1f
                                                            )
                                                    else Color.Transparent
                                            )
                            .clickable {
                                onSelectMemory(profile.id)
                                onExpandedChange(false)
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = profile.name,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color =
                                        if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (preferenceProfiles.last() != profile) {
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .clickable(onClick = onManageClick),
                    contentAlignment = Alignment.Center
                ) {
                    Text(stringResource(R.string.manage_config), color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun ActionSettingItem(
    title: String,
    icon: ImageVector,
    iconTint: Color,
    onClick: () -> Unit,
    onInfoClick: () -> Unit
) {
    Row(
        modifier =
                Modifier.fillMaxWidth()
                        .heightIn(min = 46.dp)
                        .padding(vertical = 2.dp)
                        .padding(horizontal = 3.dp)
                        .border(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                RoundedCornerShape(8.dp)
                        )
                        .clip(RoundedCornerShape(8.dp))
                        .semantics {
                            contentDescription = title
                        }
                        .clickable(
                            onClick = onClick,
                            role = Role.Button
                        )
                        .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 图标
        Icon(
            imageVector = icon, 
            contentDescription = null, 
            tint = iconTint, 
            modifier = Modifier
                .size(16.dp)
                .clearAndSetSemantics {}
        )
        // 详情按钮（左侧）
        IconButton(onClick = onInfoClick, modifier = Modifier.size(24.dp)) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = stringResource(R.string.details),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(16.dp)
            )
        }
        // 文本
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
                .clearAndSetSemantics {}
        )
    }
}
