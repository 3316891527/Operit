package com.ai.assistance.operit.ui.features.management.settings.model

import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.config.model.ModelConfigSelection
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.management.settings.ModelConfigSaveCoordinator
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

import com.ai.assistance.operit.ui.common.icons.ProviderLogo
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import androidx.compose.ui.unit.sp

@Composable
internal fun ModelFunctionAssignments(
    selection: ModelConfigSelection,
    mappings: Map<FunctionType, FunctionConfigMapping>,
    agentCount: Int,
    saveCoordinator: ModelConfigSaveCoordinator,
    onGroup: () -> Unit,
    onOpenSubagentModels: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val functionalManager = remember { FunctionalConfigManager(context) }
    var editingFunction by remember { mutableStateOf<FunctionType?>(null) }
    var preferences by remember { mutableStateOf(false) }
    var showReset by remember { mutableStateOf(false) }
    var savingAssignments by remember { mutableStateOf(false) }
    fun saveAssignments(action: suspend () -> Unit) {
        if (savingAssignments) return
        savingAssignments = true
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e("ModelFunctionAssignments", "保存批量功能配置失败：${e.javaClass.simpleName}")
                OKToast.error(context, R.string.save_failed, OKToast.LENGTH_SHORT).show()
            } finally {
                savingAssignments = false
            }
        }
    }
    val group = selection.selectedGroup?.name ?: stringResource(R.string.ungrouped)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { WorkspaceGroupButton(group, onGroup) }
        Text(stringResource(R.string.mw_candidates, selection.availableConfigs.sumOf { it.workspaceModels().size }),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(enabled = !savingAssignments, onClick = {
            saveAssignments {
                if (functionalManager.assignOtherFunctionsToChatModel()) {
                    OKToast.success(context, R.string.save_successful).show()
                } else {
                    OKToast.warning(context, R.string.mw_follow_chat_unavailable).show()
                }
            }
        }) {
            Icon(Icons.Default.Link, null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.mw_follow_chat))
        }
    }
    FunctionType.values().forEach { function ->
        val mapping = mappings[function]
        val config = selection.visibleBinding(mapping)
        WorkspaceDivider()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable(enabled = !savingAssignments) { preferences = false; editingFunction = function }
                .heightIn(min = 62.dp).padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(functionIcon(function), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f)) {
                    Text(workspaceFunctionName(function), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    val effort = if (config != null && mapping?.enableThinking == true && mapping.thinkingOptionId.isNotBlank()) {
                        " · ${mapping.thinkingOptionId}"
                    } else ""
                    Text(bindingText(selection, mapping) + effort, fontSize = 12.sp, lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (config != null) ProviderLogo(config.apiProviderTypeId, size = 19.dp)
                else Icon(if (mapping?.configId.isNullOrEmpty()) Icons.Default.Add else Icons.Default.Folder,
                    null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(enabled = !savingAssignments, onClick = { preferences = true; editingFunction = function }) {
                Icon(Icons.Default.MoreHoriz, stringResource(R.string.model_workspace_more_actions), Modifier.size(19.dp))
            }
        }
    }
    Text(stringResource(R.string.mw_bind_note), Modifier.padding(vertical = 16.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    WorkspaceDivider()
    WorkspaceLine(stringResource(R.string.subagent_model_pool), stringResource(R.string.mw_models, agentCount),
        Icons.Default.AccountTree, onOpenSubagentModels)
    TextButton(enabled = !savingAssignments, onClick = { showReset = true }) {
        Text(stringResource(R.string.reset_all_functions_to_default))
    }
    editingFunction?.let { function ->
        val mapping = mappings[function] ?: return@let
        ModelFunctionAssignmentDialog(function, selection, mapping, preferences, saveCoordinator, onGroup) { editingFunction = null }
    }
    if (showReset) {
        val dismiss = { if (!savingAssignments) showReset = false }
        ModelWorkspaceDialog(stringResource(R.string.reset_all_functions_to_default), dismiss) {
            Text(stringResource(R.string.mw_reset_note))
            WorkspaceConfirm(!savingAssignments, dismiss, stringResource(R.string.confirm)) {
                saveAssignments {
                    functionalManager.resetAllFunctionConfigs()
                    EnhancedAIService.refreshAllServices(context)
                    showReset = false
                }
            }
        }
    }
}

private fun functionIcon(function: FunctionType) = when (function) {
    FunctionType.CHAT -> Icons.Default.ChatBubbleOutline
    FunctionType.SUMMARY -> Icons.Default.Summarize
    FunctionType.TITLE_GENERATION -> Icons.Default.Title
    FunctionType.MEMORY -> Icons.Default.Memory
    FunctionType.MEMORY_EMBEDDING -> Icons.Default.Storage
    FunctionType.UI_CONTROLLER -> Icons.Default.TouchApp
    FunctionType.TRANSLATION -> Icons.Default.Translate
    FunctionType.GREP -> Icons.Default.Search
    FunctionType.ROLE_RESPONSE_PLANNER -> Icons.Default.People
    FunctionType.IMAGE_RECOGNITION -> Icons.Default.Image
    FunctionType.AUDIO_RECOGNITION -> Icons.Default.Mic
    FunctionType.VIDEO_RECOGNITION -> Icons.Default.Videocam
}
