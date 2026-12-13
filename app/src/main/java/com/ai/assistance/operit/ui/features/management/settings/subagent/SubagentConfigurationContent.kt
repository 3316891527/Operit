package com.ai.assistance.operit.ui.features.management.settings.subagent

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.agent.SubagentConfiguration
import com.ai.assistance.operit.core.agent.SubagentLimits
import com.ai.assistance.operit.core.agent.SubagentModel
import com.ai.assistance.operit.core.agent.SubagentPreset
import com.ai.assistance.operit.data.config.model.ModelConfigSummary
import com.ai.assistance.operit.data.config.model.getModelList
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.data.preferences.SubagentPreferences
import com.ai.assistance.operit.ui.common.icons.rememberProviderLogoPainter
import com.ai.assistance.operit.ui.features.management.settings.ModelConfigSaveCoordinator
import com.ai.assistance.operit.ui.features.management.settings.RegisterModelConfigSaveAction
import com.ai.assistance.operit.ui.features.management.settings.model.WorkspaceGroupButton
import com.ai.assistance.operit.ui.features.management.settings.model.WorkspaceSectionLabel
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private data class ConfigurationState(val value: SubagentConfiguration? = null, val failed: Boolean = false)

private sealed interface SubagentEditor {
    data object Picker : SubagentEditor
    data class Model(val entry: SubagentModel, val existing: Boolean) : SubagentEditor
    data class Preset(val entry: SubagentPreset?) : SubagentEditor
    data class Limit(val item: SubagentLimitItem) : SubagentEditor
}

internal class ConfigurationWriter(private val scope: CoroutineScope) {
    private var pending: Job? = null
    private var error by mutableStateOf<Exception?>(null)
    var busy by mutableStateOf(false)
        private set
    val failed: Boolean get() = error != null

    fun clearError() { error = null }

    fun save(action: suspend () -> Unit, done: () -> Unit = {}) {
        if (busy) return
        clearError()
        busy = true
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                action()
                done()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure
                AppLogger.e("SubagentConfiguration", "保存子代理配置失败", failure)
            } finally {
                busy = false
            }
        }
        pending = job
        job.start()
    }

    suspend fun awaitPending() {
        pending?.join()
        error?.let { throw it }
    }
}

@Composable
internal fun SubagentConfigurationContent(
    saveCoordinator: ModelConfigSaveCoordinator,
    onGroupClick: () -> Unit,
) {
    val context = LocalContext.current
    val preferences = remember(context) { SubagentPreferences(context) }
    val manager = remember(context) { ModelConfigManager(context) }
    val selection by manager.configSelectionFlow.collectAsState(initial = null)
    val loaded by remember(preferences) {
        preferences.configuration.map { ConfigurationState(value = it) }.catch { error ->
            AppLogger.e("SubagentConfiguration", "读取子代理配置失败", error)
            emit(ConfigurationState(failed = true))
        }
    }.collectAsState(initial = ConfigurationState())
    val scope = rememberCoroutineScope()
    val writer = remember(scope) { ConfigurationWriter(scope) }
    RegisterModelConfigSaveAction(saveCoordinator, "subagent-configuration") { _ -> writer.awaitPending() }
    var editing by remember { mutableStateOf<SubagentEditor?>(null) }
    val currentSelection = selection
    val settings = loaded.value
    if (loaded.failed) {
        AgentHint(stringResource(R.string.subagent_config_read_failed), error = true)
        return
    }
    if (settings == null || currentSelection == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    val groupName = currentSelection.selectedGroup?.name ?: stringResource(R.string.ungrouped)
    val groupProfiles = remember(currentSelection) { currentSelection.availableConfigs.associateBy { it.id } }
    val profiles = remember(currentSelection) { currentSelection.allConfigs.associateBy { it.id } }
    val currentModels = remember(settings.models, groupProfiles) {
        settings.models.mapNotNull { entry -> groupProfiles[entry.configId]?.let { entry to it } }
    }
    val hidden = remember(settings.models, profiles, currentSelection.selectedGroupId) {
        settings.models.count { entry ->
            profiles[entry.configId]?.let { it.groupId != currentSelection.selectedGroupId } == true
        }
    }
    var pickerQuery by remember(currentSelection.selectedGroupId) { mutableStateOf("") }
    fun openEditor(editor: SubagentEditor) {
        if (!writer.busy) {
            writer.clearError()
            editing = editor
        }
    }
    fun closeEditor() {
        writer.clearError()
        editing = null
    }

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { WorkspaceGroupButton(name = groupName, onClick = onGroupClick) }
            AgentTextAction(
                text = stringResource(R.string.model_agent_add_model),
                icon = Icons.Outlined.Add,
                enabled = !writer.busy,
                color = MaterialTheme.colorScheme.primary,
                onClick = {
                    pickerQuery = ""
                    openEditor(SubagentEditor.Picker)
                },
            )
        }
        AgentDivider()
        Row(Modifier.fillMaxWidth().heightIn(min = 42.dp), verticalAlignment = Alignment.CenterVertically) {
            AgentHint(stringResource(R.string.subagent_model_pool), Modifier.weight(1f))
            AgentHint(
                stringResource(
                    R.string.model_agent_enabled_count,
                    currentModels.count { (entry, profile) -> entry.enabled && entry.modelName in getModelList(profile.modelName) },
                    currentModels.size,
                ),
            )
        }
        if (currentModels.isEmpty()) {
            AgentHint(stringResource(R.string.model_agent_empty_pool), Modifier.padding(bottom = 12.dp))
        }
        currentModels.forEachIndexed { index, (entry, profile) ->
            if (index > 0) AgentDivider()
            val status = when {
                entry.modelName !in getModelList(profile.modelName) -> R.string.model_agent_unavailable
                !entry.enabled -> R.string.model_agent_disabled
                entry.supplementalPrompt.isNotBlank() -> R.string.model_agent_has_supplement
                else -> R.string.model_agent_no_supplement
            }
            val statusText = stringResource(status)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 58.dp)
                    .clickable(enabled = !writer.busy, role = Role.Button) { openEditor(SubagentEditor.Model(entry, existing = true)) }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AgentProviderLogo(profile, 21.dp)
                AgentModelTitle(
                    name = entry.modelName,
                    subtitle = stringResource(R.string.model_agent_model_status, profile.name, statusText),
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (hidden > 0) {
            AgentHint(stringResource(R.string.model_agent_other_groups, hidden), Modifier.padding(top = 8.dp))
        }
        Spacer(Modifier.height(12.dp))
        AgentDivider()
        Row(Modifier.fillMaxWidth().heightIn(min = 43.dp), verticalAlignment = Alignment.CenterVertically) {
            AgentHint(stringResource(R.string.model_agent_limits), Modifier.weight(1f))
            AgentHint(stringResource(R.string.model_agent_global))
        }
        LimitsGrid(settings.limits, enabled = !writer.busy, onSelect = { openEditor(SubagentEditor.Limit(it)) })
        Spacer(Modifier.height(10.dp))
        AgentToggleRow(
            text = stringResource(R.string.subagent_auto_archive_completed),
            checked = settings.autoArchiveCompleted,
            enabled = !writer.busy,
            onChange = { enabled -> writer.save({ preferences.setAutoArchiveCompleted(enabled) }) },
        )
        Spacer(Modifier.height(16.dp))
        AgentDivider()
        Spacer(Modifier.height(10.dp))
        WorkspaceSectionLabel(
            text = stringResource(R.string.model_agent_presets),
            actionLabel = stringResource(R.string.model_agent_add_preset),
            onAction = { openEditor(SubagentEditor.Preset(null)) },
        )
        if (settings.presets.isEmpty()) {
            AgentHint(stringResource(R.string.model_agent_empty_presets), Modifier.padding(vertical = 12.dp))
        }
        val presetIcons = listOf(Icons.Outlined.SmartToy, Icons.Outlined.Code, Icons.Outlined.Description)
        settings.presets.forEachIndexed { index, preset ->
            if (index > 0) AgentDivider()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 50.dp)
                    .clickable(enabled = !writer.busy, role = Role.Button) { openEditor(SubagentEditor.Preset(preset)) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(presetIcons[index % presetIcons.size], null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(preset.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                if (!preset.enabled) AgentHint(stringResource(R.string.model_agent_disabled))
                AgentChevron()
            }
        }
        if (writer.failed && editing == null) {
            AgentHint(stringResource(R.string.save_failed), Modifier.padding(top = 8.dp), error = true)
        }
    }

    when (val editor = editing) {
        SubagentEditor.Picker -> SubagentModelPicker(
            selection = currentSelection,
            settings = settings,
            groupName = groupName,
            query = pickerQuery,
            onQueryChange = { pickerQuery = it },
            onGroupClick = onGroupClick,
            onDismiss = ::closeEditor,
            onSelect = { openEditor(SubagentEditor.Model(it, existing = false)) },
        )
        is SubagentEditor.Model -> ModelCapabilityEditor(
            model = editor.entry,
            existing = editor.existing,
            profile = profiles[editor.entry.configId],
            groupName = groupName,
            writer = writer,
            onDismiss = { if (editor.existing) closeEditor() else openEditor(SubagentEditor.Picker) },
            onSave = { value -> writer.save({ preferences.saveModel(value) }, ::closeEditor) },
            onDelete = { writer.save({ preferences.deleteModel(editor.entry.id) }, ::closeEditor) },
        )
        is SubagentEditor.Preset -> PresetEditor(
            preset = editor.entry,
            writer = writer,
            onDismiss = ::closeEditor,
            onSave = { value -> writer.save({ preferences.savePreset(value) }, ::closeEditor) },
            onDelete = { preset -> writer.save({ preferences.deletePreset(preset.id) }, ::closeEditor) },
        )
        is SubagentEditor.Limit -> LimitEditor(
            item = editor.item,
            limits = settings.limits,
            writer = writer,
            onDismiss = ::closeEditor,
            onSave = { value -> writer.save({ preferences.updateLimits { editor.item.apply(it, value) } }, ::closeEditor) },
        )
        null -> Unit
    }
}

@Composable
private fun LimitsGrid(limits: SubagentLimits, enabled: Boolean, onSelect: (SubagentLimitItem) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val lineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .65f)
    Column(Modifier.fillMaxWidth().clip(shape).border(1.dp, lineColor, shape)) {
        SubagentLimitItem.entries.chunked(2).forEachIndexed { index, items ->
            if (index > 0) HorizontalDivider(color = lineColor)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                items.forEachIndexed { column, item ->
                    if (column > 0) {
                        androidx.compose.material3.VerticalDivider(Modifier.fillMaxHeight(), color = lineColor)
                    }
                    Column(
                        Modifier.weight(1f).fillMaxHeight().heightIn(min = 86.dp)
                            .clickable(enabled = enabled, role = Role.Button) { onSelect(item) }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AgentHint(stringResource(item.title), Modifier.weight(1f))
                            AgentChevron()
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            val value = item.value(limits)
                            Text(value.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                            AgentHint(pluralStringResource(item.unit, value))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AgentProviderLogo(profile: ModelConfigSummary?, size: Dp) {
    val painter = rememberProviderLogoPainter(profile?.apiProviderTypeId, size)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (painter != null) Image(painter, null, Modifier.fillMaxSize())
    }
}

@Composable
internal fun AgentModelTitle(name: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun AgentChevron() {
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun AgentDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
}

@Composable
internal fun AgentHint(text: String, modifier: Modifier = Modifier, error: Boolean = false) {
    Text(
        text,
        modifier,
        style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
