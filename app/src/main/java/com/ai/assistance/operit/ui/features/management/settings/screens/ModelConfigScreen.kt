package com.ai.assistance.operit.ui.features.management.settings.screens

import androidx.compose.material.icons.automirrored.filled.List


import com.ai.assistance.operit.ui.theme.script.text.ThemeOutlinedTextField as OutlinedTextField
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.ThemeScriptOutlinedButton as OutlinedButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptAlertDialog as AlertDialog

import com.ai.assistance.operit.ui.common.oktoast.OKToast

import android.annotation.SuppressLint
import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import com.ai.assistance.operit.ui.components.ActionSheetItem
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.ui.features.management.settings.model.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.ai.assistance.operit.ui.features.management.settings.model.ModelWorkspaceMenu
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.api.chat.AIService
import com.ai.assistance.operit.api.chat.keypool.ApiKeyPoolAvailabilityTester
import com.ai.assistance.operit.data.collects.ModelThinkingConfigDefaults
import com.ai.assistance.operit.api.chat.model.ModelConfigConnectionTester
import com.ai.assistance.operit.api.chat.model.ModelConnectionTestOutcome
import com.ai.assistance.operit.api.chat.model.ModelConnectionTestType
import com.ai.assistance.operit.ui.features.management.settings.components.ExpandableStatusText
import com.ai.assistance.operit.api.chat.model.ThinkingQualityMappingRegistry
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.config.model.ModelConfigData
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.api.chat.model.ThinkingQualityControl
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.data.preferences.ActivePromptManager
import com.ai.assistance.operit.data.preferences.CharacterCardManager
import com.ai.assistance.operit.data.character.ActivePrompt
import com.ai.assistance.operit.data.character.CharacterCardChatModelBindingMode
import com.ai.assistance.operit.ui.features.management.settings.DebouncedModelConfigAutoSaveEffect
import com.ai.assistance.operit.ui.features.management.settings.ModelConfigSaveCoordinator
import com.ai.assistance.operit.ui.features.management.settings.contextsummary.ModelContextSummaryContent
import com.ai.assistance.operit.ui.features.management.settings.RegisterModelConfigSaveAction
import com.ai.assistance.operit.ui.features.management.settings.rememberModelConfigSaveCoordinator
import com.ai.assistance.operit.ui.features.management.settings.keypool.ApiKeyPoolSettingsSection
import com.ai.assistance.operit.ui.features.management.settings.sections.AdvancedSettingsSection
import com.ai.assistance.operit.ui.features.management.settings.model.ModelConfigPreviewDialog
import com.ai.assistance.operit.ui.features.management.settings.model.buildModelConfigPreview
import com.ai.assistance.operit.ui.features.management.settings.sections.ModelApiSettingsSection
import com.ai.assistance.operit.ui.features.management.settings.sections.ModelParametersSection
import com.ai.assistance.operit.ui.features.management.settings.sections.SettingsInfoBanner
import com.ai.assistance.operit.ui.features.management.settings.sections.SettingsSwitchRow
import com.ai.assistance.operit.ui.features.management.settings.sections.SettingsTextField
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import com.ai.assistance.operit.ui.features.management.settings.model.ModelWorkspaceDialog
import com.ai.assistance.operit.ui.features.management.settings.model.ModelWorkspaceTab
import com.ai.assistance.operit.ui.features.management.settings.model.resolveWorkspaceConfig

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import com.ai.assistance.operit.core.agent.SubagentConfiguration
import com.ai.assistance.operit.data.config.model.getModelList
import com.ai.assistance.operit.data.preferences.SubagentPreferences
import com.ai.assistance.operit.ui.features.management.settings.subagent.SubagentConfigurationContent
import com.ai.assistance.operit.ui.main.LocalTopBarActions
import com.ai.assistance.operit.ui.main.LocalTopBarTitleContent
import com.ai.assistance.operit.ui.main.TopBarTitleContent
import com.ai.assistance.operit.ui.main.components.LocalAppBarContentColor
import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import com.ai.assistance.operit.ui.main.navigation.RegisterRouteBackGuard
import com.ai.assistance.operit.ui.common.icons.ProviderLogo
import kotlin.math.roundToInt

private data class HeaderPreset(val nameResId: Int, val headers: Map<String, String>)
private val headerPresets =
    listOf(
        HeaderPreset(
            nameResId = R.string.headers_preset_android_browser,
            headers =
                mapOf(
                    "User-Agent" to
                        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Mobile Safari/537.36"
                )
        ),
        HeaderPreset(
            nameResId = R.string.headers_preset_desktop_browser_win,
            headers =
                mapOf(
                    "User-Agent" to
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Safari/537.36"
                )
        ),
        HeaderPreset(
            nameResId = R.string.headers_preset_lang_zh,
            headers = mapOf("Accept-Language" to "zh-CN,zh;q=0.9")
        ),
        HeaderPreset(
            nameResId = R.string.headers_preset_lang_en,
            headers = mapOf("Accept-Language" to "en-US,en;q=0.9")
        ),
        HeaderPreset(
            nameResId = R.string.headers_preset_cmcc_gateway,
            headers = mapOf("X-Forwarded-For" to "211.136.1.10", "Via" to "CMNET")
        ),
        HeaderPreset(
            nameResId = R.string.headers_preset_us_la,
            headers =
                mapOf(
                    "Accept-Language" to "en-US,en;q=0.9",
                    "X-Forwarded-For" to "38.107.226.5"
                )
        )
    )

private fun parseHeaderEntries(headersJson: String): List<Pair<String, String>> {
    return runCatching {
        if (headersJson.isBlank() || headersJson == "{}") {
            emptyList()
        } else {
            val jsonObject = JSONObject(headersJson)
            buildList {
                for (key in jsonObject.keys()) {
                    add(key to jsonObject.getString(key))
                }
            }
        }
    }.getOrElse { emptyList() }
}

private fun serializeHeaderEntries(headers: List<Pair<String, String>>): String {
    return JSONObject().apply {
        headers.forEach { (key, value) ->
            val normalizedKey = key.trim()
            if (normalizedKey.isNotEmpty()) {
                put(normalizedKey, value)
            }
        }
    }.toString()
}

@Composable
fun ModelConfigScreen(
    navigateToMnnModelDownload: (() -> Unit)? = null,
    initialTab: ModelWorkspaceTab = ModelWorkspaceTab.DIRECTORY,
) {
    // 工作区直接绘制在页面背景上，不由 Surface 提供文字和图标的默认前景色。
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        ModelConfigContent(navigateToMnnModelDownload, initialTab)
    }
}

@SuppressLint("LocalContextGetResourceValueCall")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ModelConfigContent(
    navigateToMnnModelDownload: (() -> Unit)?,
    initialTab: ModelWorkspaceTab,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val configManager = remember { ModelConfigManager(context) }
    val functionalConfigManager = remember { FunctionalConfigManager(context) }
    val scope = rememberCoroutineScope()
    var workspaceTab by rememberSaveable { mutableStateOf(initialTab) }
    val saveCoordinator = rememberModelConfigSaveCoordinator()
    val preferences = remember(context) { SubagentPreferences(context) }
    val agents by preferences.configuration.collectAsState(initial = SubagentConfiguration())
    val mappings by functionalConfigManager.functionConfigMappingWithIndexFlow.collectAsState(initial = emptyMap())
    val snapshot by configManager.configSelectionFlow.collectAsState(initial = null)
    val selection = snapshot ?: return
    if (mappings.isEmpty()) return
    val selectedGroupId = selection.selectedGroupId
    val groupName = selection.selectedGroup?.name ?: stringResource(R.string.ungrouped)
    var selectedId by rememberSaveable { mutableStateOf("") }
    var panel by remember { mutableStateOf<WorkspacePanel?>(null) }
    var preview by remember { mutableStateOf<String?>(null) }
    var savingSelection by remember { mutableStateOf(false) }
    var fromFunctions by rememberSaveable { mutableStateOf(false) }
    var enteredDirectly by rememberSaveable { mutableStateOf(initialTab != ModelWorkspaceTab.DIRECTORY) }
    val directoryState = key(selectedGroupId) { rememberLazyListState() }
    val activeId = mappings[FunctionType.CHAT]?.configId
    val initialOpen = selection.availableConfigs.firstOrNull { it.id == activeId }?.id
    var expanded by rememberSaveable(selectedGroupId) { mutableStateOf(listOfNotNull(initialOpen)) }
    val current = selection.availableConfigs.find { it.id == selectedId }
    val needsConfig = workspaceTab == ModelWorkspaceTab.CONNECTION || workspaceTab == ModelWorkspaceTab.PARAMETERS || workspaceTab == ModelWorkspaceTab.SUMMARY
    val config: ModelConfigData? = if (needsConfig && current != null) key(current.id) {
        val flow = remember(current.id) { configManager.getModelConfigFlow(current.id) }
        flow.collectAsState(initial = null).value
    } else null
    val names = FunctionType.values().associateWith { workspaceFunctionName(it) }
    val agentName = stringResource(R.string.mw_agents)
    val localAgents = remember(agents.models, selection.availableConfigs) {
        val models = selection.availableConfigs.associate { it.id to getModelList(it.modelName).toSet() }
        agents.models.filter { it.enabled && models[it.configId]?.contains(it.modelName) == true }
    }
    val usage = remember(selection.availableConfigs, names, mappings, localAgents, agentName) {
        selection.availableConfigs.associate { summary ->
            val labels = mutableMapOf<String, MutableList<String>>()
            names.forEach { (function, title) ->
                val binding = mappings[function]
                if (binding?.configId == summary.id) {
                    val model = binding.resolveModelId(summary.modelName)
                    if (model.isNotBlank()) labels.getOrPut(model) { mutableListOf() }.add(title)
                }
            }
            localAgents.filter { it.configId == summary.id }.forEach { agent ->
                labels.getOrPut(agent.modelName) { mutableListOf() }.add(agentName)
            }
            summary.id to labels
        }
    }

    fun showNotification(message: String, kind: OKToast.Kind) {
        if (message.isNotBlank()) OKToast.typed(context, message, kind, OKToast.LENGTH_SHORT).show()
    }

    // 旧入口能直接跳入总结；从目录进入时只使用明确点开的配置。
    LaunchedEffect(enteredDirectly, workspaceTab, selectedGroupId, selection.availableConfigs) {
        if (!needsConfig || current != null) return@LaunchedEffect
        if (enteredDirectly && selectedId.isEmpty() && selection.availableConfigs.isNotEmpty()) {
            val prompt = ActivePromptManager.getInstance(context).getActivePrompt()
            val card = (prompt as? ActivePrompt.CharacterCard)?.let { CharacterCardManager.getInstance(context).getCharacterCard(it.id) }
            val fixed = card?.takeIf {
                CharacterCardChatModelBindingMode.normalize(it.chatModelBindingMode) == CharacterCardChatModelBindingMode.FIXED_CONFIG
            }?.chatModelConfigId?.takeIf { it.isNotBlank() }
            selectedId = resolveWorkspaceConfig(selection.availableConfigs.map { it.id }, null,
                fixed ?: functionalConfigManager.getConfigIdForFunction(FunctionType.CHAT), selection.workspaceConfigId)
        } else if (selectedId.isBlank() || configManager.configSelectionFlow.first().availableConfigs.none { it.id == selectedId }) {
            workspaceTab = ModelWorkspaceTab.DIRECTORY
            enteredDirectly = false
        }
    }
    LaunchedEffect(current?.id, selectedGroupId) {
        if (current != null && selection.workspaceConfigId != current.id) configManager.setWorkspaceSelectedConfig(selectedGroupId, current.id)
    }
    DisposableEffect(lifecycleOwner, saveCoordinator) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) saveCoordinator.flushAllInBackground(showSuccess = false)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    suspend fun saveAndRun(change: suspend () -> Unit): Boolean {
        if (savingSelection) return false
        savingSelection = true
        return try {
            saveCoordinator.flushAll(showSuccess = false)
            change()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e("ModelConfigScreen", "保存配置或切换工作区失败", e)
            showNotification(context.getString(R.string.save_failed), OKToast.Kind.Error)
            false
        } finally {
            savingSelection = false
        }
    }
    fun afterSaving(change: suspend () -> Unit) { scope.launch { saveAndRun(change) } }
    fun showPage(page: ModelWorkspaceTab) {
        fromFunctions = page == ModelWorkspaceTab.SUBAGENTS && workspaceTab == ModelWorkspaceTab.FUNCTIONS
        if (page == ModelWorkspaceTab.DIRECTORY) enteredDirectly = false
        workspaceTab = page
        panel = null
    }
    fun navigate(page: ModelWorkspaceTab) { afterSaving { showPage(page) } }
    fun openProfile(id: String) { selectedId = id; enteredDirectly = false; showPage(ModelWorkspaceTab.CONNECTION) }
    val parent = when {
        workspaceTab == ModelWorkspaceTab.DIRECTORY || (enteredDirectly && workspaceTab == initialTab) -> null
        workspaceTab == ModelWorkspaceTab.SUMMARY || workspaceTab == ModelWorkspaceTab.PARAMETERS -> ModelWorkspaceTab.CONNECTION
        workspaceTab == ModelWorkspaceTab.SUBAGENTS && fromFunctions -> ModelWorkspaceTab.FUNCTIONS
        else -> ModelWorkspaceTab.DIRECTORY
    }
    val isCurrent = LocalIsCurrentScreen.current
    val appBarColor = LocalAppBarContentColor.current
    val setTitle = LocalTopBarTitleContent.current
    val setActions = LocalTopBarActions.current
    val back by rememberUpdatedState<() -> Unit>({ if (parent != null) navigate(parent) })
    BackHandler(enabled = isCurrent && parent != null, onBack = back)
    RegisterRouteBackGuard { saveAndRun {} }
    val crumb = when (parent) {
        ModelWorkspaceTab.CONNECTION -> current?.name.orEmpty()
        ModelWorkspaceTab.FUNCTIONS -> stringResource(R.string.mw_functions)
        else -> stringResource(if (workspaceTab == ModelWorkspaceTab.DIRECTORY) R.string.settings else R.string.mw_title)
    }
    val more = workspaceTab == ModelWorkspaceTab.DIRECTORY || workspaceTab == ModelWorkspaceTab.CONNECTION
    LaunchedEffect(isCurrent, crumb, parent, more, appBarColor) {
        if (isCurrent) {
            setTitle(TopBarTitleContent {
                Text(crumb, fontSize = 14.sp, color = appBarColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }.apply { onNavigateUp = if (parent != null) ({ back() }) else null })
            setActions {
                IconButton(onClick = { panel = WorkspacePanel.SEARCH }) {
                    Icon(Icons.Default.Search, stringResource(R.string.mw_search), tint = appBarColor)
                }
                if (more) IconButton(onClick = { panel = WorkspacePanel.MORE }) {
                    Icon(Icons.Default.MoreHoriz, stringResource(R.string.model_workspace_more_actions), tint = appBarColor)
                }
            }
        }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(isCurrent) { if (isCurrent) focus.requestFocus() }
    val contentModifier = Modifier.fillMaxSize().onPreviewKeyEvent {
        if ((it.isCtrlPressed || it.isMetaPressed) && it.key == Key.K && it.type == KeyEventType.KeyDown) {
            panel = WorkspacePanel.SEARCH; true
        } else false
    }.focusRequester(focus).focusable()
    val heading = when (workspaceTab) {
        ModelWorkspaceTab.DIRECTORY -> stringResource(R.string.mw_title)
        ModelWorkspaceTab.CONNECTION -> current?.name.orEmpty()
        ModelWorkspaceTab.SUMMARY -> stringResource(R.string.model_workspace_summary)
        ModelWorkspaceTab.PARAMETERS -> stringResource(R.string.mw_params)
        ModelWorkspaceTab.SUBAGENTS -> agentName
        ModelWorkspaceTab.FUNCTIONS -> stringResource(R.string.mw_functions)
    }
    val padding = if (LocalConfiguration.current.screenWidthDp <= 375) 18.dp else 23.dp
    Box(contentModifier, contentAlignment = Alignment.TopCenter) {
        val body = Modifier.widthIn(max = 570.dp).fillMaxSize()
        if (workspaceTab == ModelWorkspaceTab.DIRECTORY) {
            LazyColumn(body, state = directoryState, contentPadding = PaddingValues(start = padding, end = padding, top = 15.dp, bottom = 48.dp)) {
                item(key = "heading") {
                    WorkspaceHeading(heading) {
                        Button(onClick = { panel = WorkspacePanel.NEW }, shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp), modifier = Modifier.heightIn(min = 36.dp)) {
                            Icon(Icons.Default.Add, null, Modifier.size(16.dp)); Spacer(Modifier.width(5.dp))
                            Text(stringResource(R.string.mw_new), fontSize = 13.sp)
                        }
                    }
                }
                workspaceDirectory(selection, mappings, usage, localAgents.size, expanded,
                    onExpand = { id -> expanded = if (id in expanded) expanded - id else expanded + id },
                    onGroup = { panel = WorkspacePanel.GROUPS }, onOpen = { afterSaving { openProfile(it) } },
                    onNew = { panel = WorkspacePanel.CREATE }, onPage = ::navigate)
            }
        } else key(workspaceTab, if (needsConfig) selectedId else null) {
            // 全局页面不按分组重建，切组后继续停留在当前候选模型窗口。
            Column(body.verticalScroll(rememberScrollState()).padding(horizontal = padding).padding(top = 15.dp, bottom = 48.dp)) {
                when (workspaceTab) {
                    ModelWorkspaceTab.SUBAGENTS -> {
                        WorkspaceHeading(heading, stringResource(R.string.mw_agent_scope))
                        SubagentConfigurationContent(saveCoordinator) { panel = WorkspacePanel.GROUPS }
                    }
                    ModelWorkspaceTab.FUNCTIONS -> {
                        WorkspaceHeading(heading, stringResource(R.string.mw_function_scope))
                        ModelFunctionAssignments(selection, mappings, localAgents.size, saveCoordinator,
                            onGroup = { panel = WorkspacePanel.GROUPS }, onOpenSubagentModels = { navigate(ModelWorkspaceTab.SUBAGENTS) })
                    }
                    ModelWorkspaceTab.DIRECTORY -> Unit
                    else -> if (config != null) {
                        if (workspaceTab != ModelWorkspaceTab.CONNECTION) WorkspaceHeading(heading, config.name)
                        when (workspaceTab) {
                            ModelWorkspaceTab.CONNECTION -> {
                                val tester = remember(config.id) { ApiKeyPoolAvailabilityTester(config.id, configManager) }
                                DisposableEffect(tester) { onDispose { tester.close() } }
                                WorkspaceHeading(config.name, provider = config.apiProviderTypeId) {
                                    ConnectionAction(config.id, configManager, saveCoordinator)
                                }
                                ModelApiSettingsSection(
                                    config = config, configManager = configManager, saveCoordinator = saveCoordinator,
                                    showNotification = ::showNotification, navigateToMnnModelDownload = navigateToMnnModelDownload,
                                    groupName = groupName, onGroupClick = { panel = WorkspacePanel.EDIT },
                                    modelUsage = usage[config.id].orEmpty(),
                                    keyPoolContent = { ApiKeyPoolSettingsSection(config, configManager, saveCoordinator, tester) },
                                    modelSettingsContent = { WorkspaceSettings(config, ::navigate) { afterSaving { panel = WorkspacePanel.HEADERS } } },
                                )
                            }
                            ModelWorkspaceTab.PARAMETERS -> ModelParametersSection(
                                config = config, configManager = configManager, saveCoordinator = saveCoordinator,
                                showNotification = ::showNotification,
                                thinkingContent = {
                                    ThinkingConfigurationsSection(
                                        config, configManager, saveCoordinator, ::showNotification,
                                        activeChatBinding(mappings[FunctionType.CHAT]),
                                    )
                                },
                                requestSettingsContent = { AdvancedSettingsSection(config, configManager, saveCoordinator, ::showNotification) },
                            )
                            ModelWorkspaceTab.SUMMARY -> ModelContextSummaryContent(config, configManager, saveCoordinator, ::showNotification)
                            else -> Unit
                        }
                    }
                }
            }
        }
    }

    val dismiss: () -> Unit = { panel = null }
    when (panel) {
        WorkspacePanel.SEARCH -> WorkspaceSearch(selection, dismiss, { id -> afterSaving { openProfile(id) } }, ::navigate)
        WorkspacePanel.GROUPS, WorkspacePanel.ADD_GROUP -> WorkspaceGroups(selection, configManager, panel == WorkspacePanel.ADD_GROUP, dismiss, ::afterSaving)
        WorkspacePanel.NEW -> ModelWorkspaceDialog(stringResource(R.string.mw_new), dismiss) {
            WorkspaceOption(stringResource(R.string.mw_config), stringResource(R.string.mw_add_to, groupName), Icons.Outlined.Inventory2) { panel = WorkspacePanel.CREATE }
            WorkspaceDivider()
            WorkspaceOption(stringResource(R.string.mw_group), stringResource(R.string.mw_independent), Icons.Outlined.Folder) { panel = WorkspacePanel.ADD_GROUP }
        }
        WorkspacePanel.CREATE -> WorkspaceIdentity(selection, null, dismiss) { name, groupId, provider ->
            afterSaving { openProfile(configManager.createWorkspaceConfig(name, groupId, provider)) }
        }
        WorkspacePanel.EDIT -> if (current != null) WorkspaceIdentity(selection, current, dismiss) { name, groupId, _ ->
            afterSaving {
                configManager.updateWorkspaceIdentity(current.id, name, groupId)
                if (groupId != selectedGroupId) showPage(ModelWorkspaceTab.DIRECTORY) else dismiss()
            }
        }
        WorkspacePanel.MORE -> if (workspaceTab == ModelWorkspaceTab.DIRECTORY) {
            ModelWorkspaceDialog(heading, dismiss) {
                WorkspaceOption(stringResource(R.string.mw_switch), icon = Icons.Outlined.Folder) { panel = WorkspacePanel.GROUPS }
                WorkspaceOption(stringResource(R.string.mw_order), icon = Icons.Default.Sort) { panel = WorkspacePanel.ORDER }
            }
        } else if (current != null) {
            ModelWorkspaceDialog(current.name, dismiss) {
                WorkspaceOption(stringResource(R.string.mw_identity), icon = Icons.Outlined.Edit) { panel = WorkspacePanel.EDIT }
                WorkspaceOption(stringResource(R.string.mw_copy), icon = Icons.Outlined.ContentCopy) {
                    afterSaving {
                        val base = context.getString(R.string.mw_copy_name, current.name)
                        val existing = selection.availableConfigs.map { it.name }.toSet()
                        var name = base
                        var number = 2
                        while (name in existing) name = "$base ${number++}"
                        openProfile(configManager.copyWorkspaceConfig(current.id, name))
                    }
                }
                WorkspaceOption(stringResource(R.string.mw_others), icon = Icons.Default.SwapHoriz) { panel = WorkspacePanel.SEARCH }
                WorkspaceOption(stringResource(R.string.model_workspace_config_preview), icon = Icons.Default.Code) {
                    afterSaving { preview = buildModelConfigPreview(configManager.requireModelConfig(current.id)); dismiss() }
                }
                if (current.id != ModelConfigManager.DEFAULT_CONFIG_ID) {
                    TextButton(onClick = { panel = WorkspacePanel.DELETE }) { Text(stringResource(R.string.mw_delete), color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        WorkspacePanel.ORDER -> WorkspaceOrder(selection, dismiss) { ids -> afterSaving { configManager.reorderConfigs(ids); dismiss() } }
        WorkspacePanel.DELETE -> if (current != null) ModelWorkspaceDialog(stringResource(R.string.mw_delete), dismiss) {
            Text(stringResource(R.string.mw_delete_note, current.name))
            WorkspaceConfirm(true, dismiss, stringResource(R.string.delete_action)) {
                afterSaving {
                    val affected = configManager.deleteConfig(current.id)
                    saveCoordinator.discardConfig(current.id)
                    showPage(ModelWorkspaceTab.DIRECTORY)
                    preferences.removeModelsForConfig(current.id)
                    affected.forEach { EnhancedAIService.refreshServiceForFunction(context.applicationContext, it) }
                }
            }
        }
        WorkspacePanel.HEADERS -> if (config != null) {
            val source = remember(config.id) { config }
            HeaderEditor(source, dismiss) { headers ->
                afterSaving { configManager.updateWorkspaceHeaders(source, headers); dismiss() }
            }
        }
        null -> Unit
    }
    preview?.let { ModelConfigPreviewDialog(it) { preview = null } }
}

@Composable
private fun WorkspaceHeading(title: String, subtitle: String? = null, provider: String? = null, action: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 38.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (provider != null) ProviderLogo(provider, size = 30.dp)
            Text(title, Modifier.weight(1f), fontSize = 26.sp, lineHeight = 33.sp, fontWeight = FontWeight.SemiBold,
                letterSpacing = (-.7).sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            action()
        }
        if (subtitle != null) Text(subtitle, Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
    }
}

@Composable
private fun WorkspaceSettings(config: ModelConfigData, navigate: (ModelWorkspaceTab) -> Unit, headers: () -> Unit) {
    val params = buildList<String> {
        if (config.temperatureEnabled) add(stringResource(R.string.mw_temperature, config.temperature))
        if (config.maxTokensEnabled) add(if (config.maxTokens % 1024 == 0) "${config.maxTokens / 1024} k" else config.maxTokens.toString())
    }.joinToString(" · ").ifBlank { stringResource(R.string.mw_default) }
    WorkspaceLine(stringResource(R.string.mw_params), params, Icons.Default.Tune) { navigate(ModelWorkspaceTab.PARAMETERS) }
    WorkspaceDivider()
    val length = config.contextLength.toString().removeSuffix(".0")
    val ratio = if (config.enableSummary) "${(config.summaryTokenThreshold * 100).roundToInt()}%" else stringResource(R.string.mw_off)
    WorkspaceLine(stringResource(R.string.model_workspace_summary), "$length k · $ratio", Icons.Outlined.MenuBook) { navigate(ModelWorkspaceTab.SUMMARY) }
    WorkspaceDivider()
    val count = remember(config.customHeaders) { parseHeaderEntries(config.customHeaders).size }
    WorkspaceLine(stringResource(R.string.settings_custom_headers),
        if (count == 0) stringResource(R.string.not_configured) else stringResource(R.string.mw_items, count), Icons.AutoMirrored.Filled.List, headers)
}

@Composable
private fun ConnectionAction(id: String, manager: ModelConfigManager, coordinator: ModelConfigSaveCoordinator) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var job by remember { mutableStateOf<Job?>(null) }
    var service by remember { mutableStateOf<AIService?>(null) }
    var report by remember { mutableStateOf<List<ConnectionTestItem>?>(null) }
    DisposableEffect(id) { onDispose { service?.cancelStreaming(); job?.cancel() } }
    OutlinedButton(
        onClick = {
            if (job != null) {
                service?.cancelStreaming(); job?.cancel()
            } else {
                val test = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                    try {
                        coordinator.flushAll()
                        val result = ModelConfigConnectionTester.run(context, manager, manager.requireModelConfig(id),
                            onActiveServiceChanged = { service = it })
                        report = result.items.map { ConnectionTestItem(it.type.toLabelResId(), it.type, it.outcome, it.error) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        report = listOf(ConnectionTestItem(R.string.test_item_chat, ModelConnectionTestType.CHAT, ModelConnectionTestOutcome.FAILED, e.message))
                    } finally {
                        job = null; service = null
                    }
                }
                job = test
                test.start()
            }
        },
        shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
    ) {
        if (job != null) CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
        else Icon(Icons.Default.ShowChart, null, Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(if (job != null) R.string.cancel else R.string.test_connection_desc), fontSize = 13.sp)
    }
    report?.let { results ->
        ModelWorkspaceDialog(stringResource(R.string.test_connection_desc), { report = null }) {
            results.forEachIndexed { index, item ->
                val statusText = item.statusText(context)
                val contentColor =
                    when (item.outcome) {
                        ModelConnectionTestOutcome.PASSED ->
                            MaterialTheme.colorScheme.primary
                        ModelConnectionTestOutcome.UNVERIFIED ->
                            MaterialTheme.colorScheme.tertiary
                        ModelConnectionTestOutcome.FAILED ->
                            MaterialTheme.colorScheme.error
                    }
                val icon =
                    when (item.outcome) {
                        ModelConnectionTestOutcome.PASSED ->
                            Icons.Default.CheckCircle
                        ModelConnectionTestOutcome.UNVERIFIED ->
                            Icons.Default.Info
                        ModelConnectionTestOutcome.FAILED ->
                            Icons.Default.Warning
                    }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(item.labelResId),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    ExpandableStatusText(
                        text = statusText,
                        color = contentColor,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                if (index != results.lastIndex) {
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun HeaderEditor(config: ModelConfigData, dismiss: () -> Unit, save: (String) -> Unit) {
    var headers by remember(config.id) { mutableStateOf(parseHeaderEntries(config.customHeaders)) }
    var presets by remember { mutableStateOf(false) }
    val names = headers.map { it.first.trim().lowercase() }
    val invalid = names.any { it.isBlank() } || names.distinct().size != names.size || headers.any { (name, value) ->
        name.trim().any { it <= ' ' || it >= '\u007f' || it == ':' } || value.any { it == '\r' || it == '\n' }
    }
    ModelWorkspaceDialog(stringResource(R.string.settings_custom_headers), dismiss) {
        headers.forEachIndexed { index, (name, value) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(name, { headers = headers.toMutableList().apply { set(index, it to value) } },
                        Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.headers_key_label)) }, singleLine = true)
                    OutlinedTextField(value, { headers = headers.toMutableList().apply { set(index, name to it) } },
                        Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.headers_value_label)) }, singleLine = true)
                }
                IconButton(onClick = { headers = headers.toMutableList().apply { removeAt(index) } }) {
                    Icon(Icons.Outlined.Delete, stringResource(R.string.headers_delete_header))
                }
            }
            WorkspaceDivider()
        }
        Row(Modifier.fillMaxWidth()) {
            TextButton(onClick = { headers = headers + ("" to "") }) { Text(stringResource(R.string.headers_add_header)) }
            TextButton(onClick = { presets = true }) { Text(stringResource(R.string.headers_load_preset)) }
        }
        if (invalid) Text(stringResource(R.string.mw_header_invalid), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        WorkspaceConfirm(!invalid, dismiss) { save(serializeHeaderEntries(headers)) }
    }
    if (presets) ModelWorkspaceDialog(stringResource(R.string.headers_load_preset), { presets = false }) {
        headerPresets.forEach { preset ->
            WorkspaceOption(stringResource(preset.nameResId)) {
                headers = headers.filterNot { (name, _) -> preset.headers.keys.any { it.equals(name.trim(), true) } } + preset.headers.toList()
                presets = false
            }
        }
    }
}

private data class ConnectionTestItem(
    val labelResId: Int,
    val type: ModelConnectionTestType,
    val outcome: ModelConnectionTestOutcome,
    val error: String? = null
) {
    fun statusText(context: android.content.Context): String {
        return when (outcome) {
            ModelConnectionTestOutcome.PASSED ->
                context.getString(
                    when (type) {
                        ModelConnectionTestType.IMAGE ->
                            R.string.test_media_image_understood
                        ModelConnectionTestType.AUDIO ->
                            R.string.test_media_audio_understood
                        ModelConnectionTestType.VIDEO ->
                            R.string.test_media_video_understood
                        else -> R.string.test_connection_success
                    }
                )
            ModelConnectionTestOutcome.UNVERIFIED ->
                context.getString(
                    when (type) {
                        ModelConnectionTestType.IMAGE ->
                            R.string.test_media_image_unverified
                        ModelConnectionTestType.AUDIO ->
                            R.string.test_media_audio_unverified
                        ModelConnectionTestType.VIDEO ->
                            R.string.test_media_video_unverified
                        else -> R.string.test_media_unverified
                    }
                )
            ModelConnectionTestOutcome.FAILED ->
                context.getString(
                    R.string.test_connection_failed,
                    error ?: ""
                )
        }
    }
}

private fun ModelConnectionTestType.toLabelResId(): Int {
    return when (this) {
        ModelConnectionTestType.CHAT -> R.string.test_item_chat
        ModelConnectionTestType.TOOL_CALL -> R.string.test_item_toolcall
        ModelConnectionTestType.IMAGE -> R.string.test_item_image
        ModelConnectionTestType.AUDIO -> R.string.test_item_audio
        ModelConnectionTestType.VIDEO -> R.string.test_item_video
    }
}

// 与聊天输入栏保持一致：当前角色卡固定模型时，以角色卡的绑定为准。
@Composable
private fun activeChatBinding(global: FunctionConfigMapping?): FunctionConfigMapping? {
    val context = LocalContext.current
    val prompt by remember(context) { ActivePromptManager.getInstance(context).activePromptFlow }
        .collectAsState(initial = null)
    val active = prompt ?: return null
    if (active !is ActivePrompt.CharacterCard) return global
    val card = key(active.id) {
        remember(context, active.id) { CharacterCardManager.getInstance(context).getCharacterCardFlow(active.id) }
            .collectAsState(initial = null).value
    } ?: return null
    val fixedId = card.chatModelConfigId
    if (CharacterCardChatModelBindingMode.normalize(card.chatModelBindingMode) != CharacterCardChatModelBindingMode.FIXED_CONFIG ||
        fixedId.isNullOrBlank()) return global
    return FunctionConfigMapping(fixedId, modelIndex = card.chatModelIndex.coerceAtLeast(0), modelId = card.chatModelId)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ThinkingConfigurationsSection(
    config: ModelConfigData,
    configManager: ModelConfigManager,
    saveCoordinator: ModelConfigSaveCoordinator,
    showNotification: (String, OKToast.Kind) -> Unit,
    chatBinding: FunctionConfigMapping?,
) {
    val latestConfig by rememberUpdatedState(config)
    val parsedRules = remember(config.id, config.thinkingConfigurations) {
        runCatching { parseThinkingRuleEditors(config.thinkingConfigurations) }
    }
    var rules by remember(config.id, config.thinkingConfigurations) {
        mutableStateOf(parsedRules.getOrElse { emptyList() })
    }
    var configurationError by remember(config.id, config.thinkingConfigurations) {
        mutableStateOf(parsedRules.exceptionOrNull()?.message)
    }
    var editingRuleIndex by rememberSaveable(config.id) { mutableStateOf<Int?>(null) }
    var editingRule by remember(config.id) { mutableStateOf<ThinkingRuleEditor?>(null) }
    val saveFailedText = stringResource(R.string.save_failed)
    val invalidConfigText = stringResource(R.string.thinking_config_invalid_json)
    val saveMutex = remember(config.id) { Mutex() }
    val enabledRuleCount = rules.count { it.enabled }
    val controlSummary = rules.map { rule ->
        thinkingControlChoices.firstOrNull { it.first == rule.control }?.second ?: rule.control
    }.distinct().joinToString(" / ").ifEmpty { "未配置" }


    val latestRules by rememberUpdatedState(rules)
    var showPresets by remember(config.id, config.apiProviderTypeId) { mutableStateOf(false) }
    val presets = remember(config.apiProviderTypeId) {
        parseThinkingRuleEditors(ModelThinkingConfigDefaults.forProvider(config.apiProviderTypeId))
    }
    suspend fun persistConfiguration(value: String) {
        parsedRules.exceptionOrNull()?.let { throw IllegalArgumentException(it.message ?: invalidConfigText, it) }
        val validationMessage = try {
            ThinkingQualityMappingRegistry.validateConfigurations(value)
            null
        } catch (error: Exception) {
            error.message ?: invalidConfigText
        }
        if (validationMessage != null) {
            configurationError = validationMessage
            throw IllegalArgumentException(validationMessage)
        }
        configurationError = null
        saveMutex.withLock {
            if (value == latestConfig.thinkingConfigurations) return@withLock
            withContext(Dispatchers.IO) {
                configManager.updateThinkingConfigurations(latestConfig.id, value)
                EnhancedAIService.refreshAllServices(configManager.appContext)
            }
        }
    }

    if (parsedRules.isSuccess) {
        RegisterModelConfigSaveAction(
            coordinator = saveCoordinator,
            key = "thinking-config:${config.id}",
            action = { _ -> persistConfiguration(serializeThinkingRuleEditors(latestRules, latestConfig.thinkingConfigurations)) }
        )
        DebouncedModelConfigAutoSaveEffect(
            effectKey = config.id,
            valueProvider = { serializeThinkingRuleEditors(rules, latestConfig.thinkingConfigurations) },
            persist = { value -> persistConfiguration(value) },
            onError = { e -> showNotification(e.message ?: saveFailedText, OKToast.Kind.Error) }
        )
    }

    var showRules by rememberSaveable(config.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val chatMatch = remember(config.id, config.modelName, config.apiProviderTypeId, config.apiEndpoint,
        config.thinkingConfigurations, chatBinding) {
        runCatching { config.chatThinkingMapping(chatBinding) }
    }
    val mapping = chatMatch.getOrNull()
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.mw_thinking), Modifier.weight(1f), fontSize = 14.sp)
        TextButton(onClick = { showRules = true }) { Text(stringResource(R.string.mw_rules), fontSize = 13.sp) }
    }
    if (mapping != null && mapping.control == ThinkingQualityControl.LEVELS) {
        val active = mapping.resolveOptionId(config.thinkingOptionId)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            mapping.options.forEach { option ->
                FilterChip(selected = active == option.id, onClick = {
                    scope.launch {
                        try {
                            saveMutex.withLock { configManager.updateThinkingOptionId(config.id, option.id) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            showNotification(saveFailedText, OKToast.Kind.Error)
                        }
                    }
                }, label = { Text(option.displayLabel, fontSize = 13.sp) }, shape = RoundedCornerShape(7.dp))
            }
        }
    } else {
        val hint = when {
            chatMatch.isFailure -> invalidConfigText
            mapping == null -> stringResource(R.string.model_link_no_chat_binding)
            mapping.control == ThinkingQualityControl.TOGGLE_ONLY -> stringResource(R.string.model_link_thinking_toggle)
            else -> stringResource(R.string.thinking_config_unsupported)
        }
        Text(hint, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (showRules) ModelWorkspaceDialog(stringResource(R.string.thinking_config_title), { showRules = false }) {
        Text(
            text = "$enabledRuleCount/${rules.size} 条启用 · $controlSummary",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SettingsInfoBanner(text = stringResource(R.string.thinking_config_manual_order))
        val previewJson = runCatching { serializeThinkingRuleEditors(rules, config.thinkingConfigurations) }
        config.modelName.split(',').map(String::trim).filter(String::isNotEmpty).distinct().forEach { model ->
            val match = runCatching {
                ThinkingQualityMappingRegistry.resolveMatch(
                    config.apiProviderTypeId, model, config.apiEndpoint, previewJson.getOrThrow()
                )
            }
            Text(
                stringResource(R.string.thinking_config_preview_model, model),
                style = MaterialTheme.typography.labelMedium
            )
            val found = match.getOrNull()
            val previewText = when {
                match.isFailure -> stringResource(R.string.thinking_config_preview_invalid, match.exceptionOrNull()?.message.orEmpty())
                found == null -> stringResource(R.string.thinking_config_preview_none)
                else -> stringResource(
                    R.string.thinking_config_preview_match,
                    found.index + 1,
                    thinkingRulePreviewTitle(rules[found.index]),
                    found.mapping.options.joinToString(" / ") { it.displayLabel }.ifBlank {
                        thinkingControlChoices.firstOrNull { it.first == rules[found.index].control }?.second.orEmpty()
                    }
                )
            }
            Text(previewText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (found?.mapping?.reasoningRequired == true) {
                Text(stringResource(R.string.function_thinking_required), style = MaterialTheme.typography.bodySmall)
            }
        }
        configurationError?.let { message ->
            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (rules.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
            ) {
                Text("当前模型配置没有思考规则。", modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            rules.forEachIndexed { index, rule ->
                ThinkingRulePreviewCard(
                    index = index,
                    totalCount = rules.size,
                    rule = rule,
                    onCopy = { rules = rules + rule.duplicate() },
                    onMoveTop = { rules = rules.toMutableList().also { it.add(0, it.removeAt(index)) } },
                    onClick = {
                        editingRuleIndex = index
                        editingRule = rule
                    },
                    onMoveUp = {
                        if (index > 0) {
                            rules = rules.toMutableList().also {
                                val movedRule = it.removeAt(index)
                                it.add(index - 1, movedRule)
                            }
                        }
                    },
                    onMoveDown = {
                        if (index < rules.lastIndex) {
                            rules = rules.toMutableList().also {
                                val movedRule = it.removeAt(index)
                                it.add(index + 1, movedRule)
                            }
                        }
                    },
                )
            }
        }
        TextButton(onClick = { showPresets = true }, enabled = presets.isNotEmpty()) {
            Text(stringResource(R.string.thinking_config_add_preset))
        }
        TextButton(
            onClick = {
                editingRuleIndex = null
                editingRule = ThinkingRuleEditor(
                    id = "custom-thinking-${UUID.randomUUID()}",
                    parameterLabel = "reasoning_effort"
                )
            },
            modifier = Modifier.align(Alignment.End)
        ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("添加思考配置")
        }
    }

    if (showPresets) {
        AlertDialog(
            onDismissRequest = { showPresets = false },
            title = { Text(stringResource(R.string.thinking_config_preset_title)) },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.thinking_config_preset_hint), style = MaterialTheme.typography.bodySmall)
                    presets.forEach { preset ->
                        TextButton(onClick = {
                            rules = rules + preset.duplicate()
                            showPresets = false
                        }) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(thinkingRulePreviewTitle(preset))
                                Text(preset.parameterLabel.ifBlank { preset.control }, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    rules = rules + presets.map { it.duplicate() }
                    showPresets = false
                }) { Text(stringResource(R.string.thinking_config_add_all_presets)) }
            },
            dismissButton = {
                TextButton(onClick = { showPresets = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    val currentEditingIndex = editingRuleIndex
    val currentEditingRule = editingRule
    if (currentEditingRule != null) {
        val isNewRule = currentEditingIndex == null
        AlertDialog(
            onDismissRequest = {
                editingRuleIndex = null
                editingRule = null
            },
            title = {
                Text(
                    if (isNewRule) "新建思考配置" else thinkingRulePreviewTitle(currentEditingRule)
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    configurationError?.let { message ->
                        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    ThinkingRuleEditForm(
                        rule = currentEditingRule,
                        onRuleChange = { nextRule -> editingRule = nextRule }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        try {
                            ThinkingQualityMappingRegistry.validateConfigurations(
                                serializeThinkingRuleEditors(listOf(currentEditingRule))
                            )
                            if (currentEditingIndex == null) {
                                rules = rules + currentEditingRule
                            } else if (currentEditingIndex in rules.indices) {
                                rules = rules.toMutableList().also { it[currentEditingIndex] = currentEditingRule }
                            }
                            configurationError = null
                            editingRuleIndex = null
                            editingRule = null
                        } catch (error: Exception) {
                            configurationError = error.message ?: invalidConfigText
                        }
                    }
                ) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                if (currentEditingIndex == null) {
                    TextButton(
                        onClick = {
                            editingRuleIndex = null
                            editingRule = null
                        }
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                } else {
                    TextButton(
                        onClick = {
                            rules = rules.toMutableList().also { it.removeAt(currentEditingIndex) }
                            editingRuleIndex = null
                            editingRule = null
                        }
                    ) {
                        Text(stringResource(R.string.delete_action), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            shape = RoundedCornerShape(16.dp)
        )
    }
}

@Composable
private fun thinkingRulePreviewTitle(rule: ThinkingRuleEditor): String =
    rule.name.trim().ifBlank { stringResource(R.string.thinking_config_rule_unnamed) }

@Composable
private fun ThinkingRulePreviewCard(
    index: Int,
    totalCount: Int,
    rule: ThinkingRuleEditor,
    onClick: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onCopy: () -> Unit,
    onMoveTop: () -> Unit,
) {
    val controlText = thinkingControlChoices.firstOrNull { it.first == rule.control }?.second ?: rule.control
    var menuExpanded by remember { mutableStateOf(false) }
    val detail = when (rule.control) {
        "levels" -> "${rule.options.size} 档"
        "unsupported" -> stringResource(R.string.thinking_config_unsupported)
        else -> "开关"
    }
    val parameterText = rule.parameterLabel.trim().ifEmpty { "未设置请求路径" }
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Text(
                    text = (index + 1).toString(),
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = thinkingRulePreviewTitle(rule),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Text(
                    text = "$controlText · $detail · $parameterText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.thinking_config_rule_actions), modifier = Modifier.size(20.dp))
                }
                ModelWorkspaceMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    ActionSheetItem(
                        label = stringResource(R.string.thinking_config_copy_rule),
                        icon = Icons.Default.ContentCopy,
                        onClick = { menuExpanded = false; onCopy() }
                    )
                    ActionSheetItem(
                        label = stringResource(R.string.thinking_config_move_top),
                        icon = Icons.Default.KeyboardArrowUp,
                        enabled = index > 0,
                        onClick = { menuExpanded = false; onMoveTop() }
                    )
                }
            }
            IconButton(
                onClick = onMoveUp,
                enabled = index > 0,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowUp,
                    contentDescription = stringResource(R.string.thinking_config_rule_move_up),
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = onMoveDown,
                enabled = index < totalCount - 1,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.thinking_config_rule_move_down),
                    modifier = Modifier.size(20.dp),
                )
            }
            Icon(
                imageVector = if (rule.enabled) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = if (rule.enabled) "已启用" else "已停用",
                tint = if (rule.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = "编辑",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ThinkingRuleEditForm(rule: ThinkingRuleEditor, onRuleChange: (ThinkingRuleEditor) -> Unit) {
    SettingsTextField(
        title = stringResource(R.string.thinking_config_rule_name),
        value = rule.name,
        onValueChange = { onRuleChange(rule.copy(name = it)) },
    )
    SettingsSwitchRow(
        title = "启用此配置",
        subtitle = "匹配到模型时写入思考参数",
        checked = rule.enabled,
        onCheckedChange = { onRuleChange(rule.copy(enabled = it)) }
    )
    val alternatives = rule.matchAlternatives
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ThinkingChoiceField(value = rule.control, label = "控件", choices = thinkingControlChoices, onValueChange = { onRuleChange(rule.copy(control = it)) }, modifier = Modifier.weight(1f))
        ThinkingChoiceField(value = rule.matchField, label = "匹配方式", choices = thinkingMatchFieldChoices, onValueChange = { onRuleChange(rule.copy(matchField = it)) }, modifier = Modifier.weight(1f))
    }
    if (rule.primaryEndpointConditions.isNotEmpty()) {
        Text(rule.primaryEndpointConditions, style = MaterialTheme.typography.labelSmall)
    }
    SettingsTextField(
        title = if (alternatives.isEmpty()) "匹配模型" else stringResource(R.string.thinking_config_match_alternative, 1),
        subtitle = "多个值用逗号分隔",
        value = rule.matchValues,
        onValueChange = { onRuleChange(rule.copy(matchValues = it)) },
        singleLine = alternatives.isEmpty(),
    )
    alternatives.forEachIndexed { index, condition ->
        if (condition.endpointConditions.isNotEmpty()) {
            Text(condition.endpointConditions, style = MaterialTheme.typography.labelSmall)
        }
        SettingsTextField(
            title = stringResource(R.string.thinking_config_match_alternative, index + 2),
            subtitle = thinkingMatchFieldChoices.first { it.first == condition.field }.second,
            value = condition.values,
            singleLine = false,
            onValueChange = { value ->
                val updated = alternatives.toMutableList().apply { this[index] = condition.copy(values = value) }
                onRuleChange(rule.copy(matchAlternatives = updated))
            },
        )
    }
    SettingsTextField(title = "默认请求路径", value = rule.parameterLabel, onValueChange = { onRuleChange(rule.copy(parameterLabel = it)) }, placeholder = "reasoning_effort 或 thinking.type")
    Text(stringResource(R.string.thinking_config_advanced_preserved), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val originalRule = remember(rule.originalJson) { rule.originalJson?.let(::JSONObject) }
    if (originalRule?.let { it.optBoolean("required", it.optBoolean("reasoningRequired", false)) } == true) {
        Text(stringResource(R.string.function_thinking_required), style = MaterialTheme.typography.bodySmall)
    }
    ThinkingCollapsibleEditor(title = "开启 / 关闭时写入", subtitle = "按请求路径写入固定值", initiallyExpanded = false) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ThinkingCompactActionsEditor(title = "开启时写入", actions = rule.enabledActions, onActionsChange = { onRuleChange(rule.copy(enabledActions = it)) })
            ThinkingCompactActionsEditor(title = "关闭时写入", actions = rule.disabledActions, onActionsChange = { onRuleChange(rule.copy(disabledActions = it)) })
        }
    }
    if (rule.control == "levels") {
        ThinkingCollapsibleEditor(title = "滑块档位", subtitle = "${rule.options.size} 个档位，决定滑块长度", initiallyExpanded = false) {
            ThinkingCompactOptionsEditor(options = rule.options, defaultPath = rule.parameterLabel, onOptionsChange = { onRuleChange(rule.copy(options = it)) })
        }
    }
}

@Composable
private fun ThinkingCollapsibleEditor(title: String, subtitle: String, initiallyExpanded: Boolean, content: @Composable () -> Unit) {
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)) {
        Column {
            Row(modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = if (expanded) "收起" else "展开", modifier = Modifier.size(20.dp))
            }
            AnimatedVisibility(visible = expanded) { Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) { content() } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThinkingChoiceField(
    value: String,
    label: String,
    choices: List<Pair<String, String>>,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val displayValue = choices.firstOrNull { it.first == value }?.second ?: value

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier
    ) {
        Surface(
            modifier = Modifier
                .menuAnchor(
                    type = ExposedDropdownMenuAnchorType.PrimaryNotEditable,
                    enabled = true
                )
                .fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(displayValue, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            }
        }
        ModelWorkspaceMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            choices.forEach { (choiceValue, choiceLabel) ->
                DropdownMenuItem(
                    text = { Text(choiceLabel) },
                    onClick = {
                        onValueChange(choiceValue)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun ThinkingCompactActionsEditor(
    title: String,
    actions: List<ThinkingActionEditor>,
    onActionsChange: (List<ThinkingActionEditor>) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { onActionsChange(actions + ThinkingActionEditor()) }) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("添加")
            }
        }
        if (actions.isEmpty()) {
            Text("未配置", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        actions.forEachIndexed { index, action ->
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SettingsTextField(
                        title = "路径",
                        value = action.path,
                        onValueChange = { path -> onActionsChange(actions.toMutableList().also { it[index] = action.copy(path = path) }) },
                        placeholder = "请求参数路径"
                    )
                    SettingsTextField(
                        title = "值",
                        value = action.value,
                        onValueChange = { value -> onActionsChange(actions.toMutableList().also { it[index] = action.copy(value = value) }) },
                        placeholder = "写入值"
                    )
                }
                IconButton(onClick = { onActionsChange(actions.toMutableList().also { it.removeAt(index) }) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "删除", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun ThinkingCompactOptionsEditor(
    options: List<ThinkingOptionEditor>,
    defaultPath: String,
    onOptionsChange: (List<ThinkingOptionEditor>) -> Unit
) {
    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        onOptionsChange(
            options.toMutableList().also {
                it.add(to.index, it.removeAt(from.index))
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("滑块档位", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { onOptionsChange(options + ThinkingOptionEditor(path = defaultPath)) }) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("添加档位")
            }
        }
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(
                items = options,
                key = { _, option -> option.editorKey },
            ) { index, option ->
                ReorderableItem(
                    reorderableState,
                    key = option.editorKey,
                    animateItemModifier = Modifier.animateItem(
                        fadeInSpec = spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow),
                        placementSpec = spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow),
                        fadeOutSpec = spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow)
                    )
                ) { isDragging ->
                    var expanded by rememberSaveable(option.editorKey) {
                        mutableStateOf(index == 0)
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isDragging) {
                                    Modifier.shadow(8.dp, RoundedCornerShape(8.dp))
                                } else {
                                    Modifier
                                }
                            ),
                        shape = RoundedCornerShape(8.dp),
                        // Keep the dragged item opaque so its elevation shadow remains clean over translucent surfaces.
                        color = if (isDragging) {
                            MaterialTheme.colorScheme.surfaceVariant
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f)
                        }
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DragHandle,
                                    contentDescription = "拖动排序",
                                    modifier = Modifier
                                        .size(24.dp)
                                        .longPressDraggableHandle(),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { expanded = !expanded }
                                        .padding(vertical = 6.dp)
                                ) {
                                    Text(
                                        "档位 ${index + 1}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (!expanded && option.label.isNotBlank()) {
                                        Text(
                                            option.label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onOptionsChange(options.toMutableList().also { it.removeAt(index) }) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "删除", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                                }
                                IconButton(
                                    onClick = { expanded = !expanded },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = if (expanded) "收起" else "展开",
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            AnimatedVisibility(visible = expanded) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    SettingsTextField(
                                        title = "显示名",
                                        value = option.label,
                                        onValueChange = { value -> onOptionsChange(options.toMutableList().also { it[index] = option.copy(label = value) }) },
                                        placeholder = "例如：高"
                                    )
                                    SettingsTextField(
                                        title = "写入路径",
                                        value = option.path,
                                        onValueChange = { value -> onOptionsChange(options.toMutableList().also { it[index] = option.copy(path = value) }) },
                                        placeholder = defaultPath
                                    )
                                    SettingsTextField(
                                        title = "写入值",
                                        value = option.value,
                                        onValueChange = { value -> onOptionsChange(options.toMutableList().also { it[index] = option.copy(value = value) }) },
                                        placeholder = "例如：high"
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
