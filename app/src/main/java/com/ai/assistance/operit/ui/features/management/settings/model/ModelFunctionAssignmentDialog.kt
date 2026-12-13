package com.ai.assistance.operit.ui.features.management.settings.model

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.config.model.ModelConfigSelection
import com.ai.assistance.operit.data.config.model.ModelConfigSummary
import com.ai.assistance.operit.data.config.model.getModelList
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.management.settings.ModelConfigSaveCoordinator
import com.ai.assistance.operit.ui.features.management.settings.RegisterModelConfigSaveAction
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal data class WorkspaceCandidate(val config: ModelConfigSummary, val model: String, val index: Int)

// 展示顺序不等于原始模型下标；同名模型按配置 ID 区分。
internal fun ModelConfigSelection.workspaceCandidates(query: String): List<WorkspaceCandidate> = buildList {
    val term = query.trim()
    availableConfigs.forEach { config ->
        val models = getModelList(config.modelName)
        val indices = models.withIndex().associate { it.value to it.index }
        config.workspaceModels().forEach { model ->
            if (model.contains(term, true) || config.name.contains(term, true)) {
                add(WorkspaceCandidate(config, model, indices.getValue(model)))
            }
        }
    }
}

@Composable
internal fun ModelFunctionAssignmentDialog(
    functionType: FunctionType,
    selection: ModelConfigSelection,
    mapping: FunctionConfigMapping,
    preferences: Boolean,
    saveCoordinator: ModelConfigSaveCoordinator,
    onGroup: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { FunctionalConfigManager(context) }
    var pending by remember { mutableStateOf<Job?>(null) }
    RegisterModelConfigSaveAction(saveCoordinator, "function-assignment:${functionType.name}") { pending?.join() }
    fun update(close: Boolean = true, action: suspend () -> Unit) {
        if (pending != null) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                action()
                if (close) onDismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e("ModelFunctionAssignmentDialog", "保存功能分配失败", e)
                OKToast.error(context, R.string.save_failed, OKToast.LENGTH_SHORT).show()
            } finally { pending = null }
        }
        pending = job
        job.start()
    }
    val dismiss = { if (pending == null) onDismiss() }
    val name = workspaceFunctionName(functionType)
    val current = selection.visibleBinding(mapping)
    val otherGroup = current == null && mapping.configId.isNotBlank()
    val group = selection.selectedGroup?.name ?: stringResource(R.string.ungrouped)
    if (preferences) {
        ModelWorkspaceDialog(name, dismiss) {
            if (current == null) {
                Text(bindingText(selection, mapping))
                WorkspaceGroupButton(group, onGroup)
            } else {
                ModelFunctionEditor(functionType, current, mapping.resolveModelIndex(current.modelName), mapping) { enabled, option ->
                    update(close = false) { manager.setThinkingForFunction(functionType, enabled, option) }
                }
            }
        }
        return
    }
    var query by remember(selection.selectedGroupId) { mutableStateOf("") }
    val candidates = remember(selection.availableConfigs, query) { selection.workspaceCandidates(query) }
    ModelWorkspaceDialog(stringResource(R.string.mw_bind, name), dismiss, scrollable = false) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { WorkspaceGroupButton(group, onGroup) }
            if (mapping.configId.isNotBlank()) {
                TextButton(enabled = pending == null, onClick = {
                    update {
                        manager.resetFunctionConfig(functionType)
                        if (functionType != FunctionType.MEMORY_EMBEDDING) EnhancedAIService.refreshServiceForFunction(context, functionType)
                    }
                }) {
                    Text(stringResource(if (functionType == FunctionType.MEMORY_EMBEDDING) R.string.memory_embedding_unbind else R.string.mw_reset))
                }
            }
        }
        if (otherGroup) Text(stringResource(R.string.mw_foreign_note), style = MaterialTheme.typography.bodySmall)
        WorkspaceSearchBox(query, stringResource(R.string.mw_search)) { query = it }
        LazyColumn(Modifier.weight(1f, fill = false)) {
            if (candidates.isEmpty()) item { Text(stringResource(R.string.mw_nothing)) }
            items(candidates, key = { "${it.config.id}:${it.index}" }) { (config, model, index) ->
                WorkspaceOption(model, config.name, provider = config.apiProviderTypeId,
                    selected = current?.id == config.id && mapping.resolveModelId(config.modelName) == model) {
                    if (functionType == FunctionType.CHAT && model.contains("autoglm", ignoreCase = true)) {
                        OKToast.warning(context, context.getString(R.string.chat_autoglm_warning), OKToast.LENGTH_LONG).show()
                    } else update {
                        manager.setConfigForFunction(functionType, config.id, index, model)
                        if (functionType != FunctionType.MEMORY_EMBEDDING) EnhancedAIService.refreshServiceForFunction(context, functionType)
                    }
                }
            }
        }
        if (pending != null) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}
