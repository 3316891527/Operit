package com.ai.assistance.operit.ui.features.management.settings.subagent

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.agent.MAX_SUBAGENT_SUPPLEMENTAL_PROMPT_LENGTH
import com.ai.assistance.operit.core.agent.SubagentLimits
import com.ai.assistance.operit.core.agent.SubagentModel
import com.ai.assistance.operit.core.agent.SubagentPreset
import com.ai.assistance.operit.data.config.model.ModelConfigSummary
import com.ai.assistance.operit.data.config.model.getModelList
import com.ai.assistance.operit.ui.features.management.settings.model.ModelWorkspaceDialog
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.ThemeScriptOutlinedButton as OutlinedButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeOutlinedTextField as OutlinedTextField
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import java.util.UUID

internal enum class SubagentLimitItem(@StringRes val title: Int, @PluralsRes val unit: Int, @StringRes val hint: Int) {
    Global(R.string.subagent_limits_global, R.plurals.model_agent_limit_tasks, R.string.subagent_limits_global_hint),
    PerChat(R.string.model_agent_limit_per_chat, R.plurals.model_agent_limit_tasks, R.string.subagent_limits_per_chat_hint),
    Depth(R.string.model_agent_limit_depth, R.plurals.model_agent_limit_levels, R.string.subagent_limits_depth_hint),
    Timeout(R.string.model_agent_limit_timeout, R.plurals.model_agent_limit_minutes, R.string.subagent_limits_timeout_hint);

    fun value(limits: SubagentLimits): Int = when (this) {
        Global -> limits.maxRunning
        PerChat -> limits.maxPerChat
        Depth -> limits.maxDepth
        Timeout -> limits.executionTimeoutMinutes
    }

    fun range(limits: SubagentLimits): IntRange = when (this) {
        Global -> limits.maxPerChat..64
        PerChat -> 1..limits.maxRunning
        Depth -> 1..8
        Timeout -> 1..120
    }

    fun apply(limits: SubagentLimits, value: Int): SubagentLimits = when (this) {
        Global -> limits.copy(maxRunning = value)
        PerChat -> limits.copy(maxPerChat = value)
        Depth -> limits.copy(maxDepth = value)
        Timeout -> limits.copy(executionTimeoutMinutes = value)
    }
}

@Composable
internal fun LimitEditor(
    item: SubagentLimitItem,
    limits: SubagentLimits,
    writer: ConfigurationWriter,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit,
) {
    val original = item.value(limits).toString()
    var input by remember(item) { mutableStateOf(original) }
    val value = input.toIntOrNull()
    val range = item.range(limits)
    val valid = value != null && value in range
    val title = stringResource(item.title)
    AgentEditorDialog(
        title = title,
        writer = writer,
        dirty = input != original,
        canSave = valid,
        onDismiss = onDismiss,
        onSave = { if (value != null && valid) onSave(value) },
    ) {
        AgentField(
            label = title,
            value = input,
            onChange = { if (it.all { char -> char in '0'..'9' }) input = it },
            maxLength = 3,
            enabled = !writer.busy,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        AgentHint(stringResource(R.string.model_agent_limit_range, range.first, range.last), error = !valid)
        AgentHint(stringResource(item.hint))
    }
}

@Composable
internal fun ModelCapabilityEditor(
    model: SubagentModel,
    existing: Boolean,
    profile: ModelConfigSummary?,
    groupName: String,
    writer: ConfigurationWriter,
    onDismiss: () -> Unit,
    onSave: (SubagentModel) -> Unit,
    onDelete: () -> Unit,
) {
    var enabled by remember(model.id) { mutableStateOf(model.enabled) }
    var capabilities by remember(model.id) { mutableStateOf(model.capabilities) }
    var limitations by remember(model.id) { mutableStateOf(model.limitations) }
    var supplementalPrompt by remember(model.id) { mutableStateOf(model.supplementalPrompt) }
    var confirmDelete by remember(model.id) { mutableStateOf(false) }
    val available = profile != null && model.modelName in getModelList(profile.modelName)
    val draft = model.copy(
        enabled = enabled,
        capabilities = capabilities.trim(),
        limitations = limitations.trim(),
        supplementalPrompt = supplementalPrompt.trim(),
    )
    AgentEditorDialog(
        title = stringResource(if (existing) R.string.model_agent_edit_model else R.string.model_agent_add_model_title),
        writer = writer,
        dirty = draft != model,
        canSave = available && capabilities.isNotBlank(),
        onDismiss = onDismiss,
        onSave = { onSave(draft) },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AgentProviderLogo(profile, 26.dp)
            val subtitle = if (profile != null) {
                stringResource(R.string.model_agent_model_scope, groupName, profile.name)
            } else {
                stringResource(R.string.subagent_profile_missing)
            }
            AgentModelTitle(model.modelName, subtitle)
        }
        AgentToggleRow(
            text = stringResource(R.string.model_agent_allow_model),
            checked = enabled,
            enabled = available && !writer.busy,
            onChange = { enabled = it },
        )
        if (!available) AgentHint(stringResource(R.string.subagent_model_unavailable), error = true)
        AgentField(
            label = stringResource(R.string.subagent_model_capabilities),
            value = capabilities,
            onChange = { capabilities = it },
            maxLength = 2000,
            enabled = available && !writer.busy,
            minLines = 2,
            placeholder = stringResource(R.string.model_agent_capabilities_example),
        )
        AgentField(
            label = stringResource(R.string.subagent_model_limitations),
            value = limitations,
            onChange = { limitations = it },
            maxLength = 2000,
            enabled = available && !writer.busy,
            minLines = 2,
            placeholder = stringResource(R.string.model_agent_limitations_example),
        )
        AgentField(
            label = stringResource(R.string.model_agent_supplement),
            value = supplementalPrompt,
            onChange = { supplementalPrompt = it },
            maxLength = MAX_SUBAGENT_SUPPLEMENTAL_PROMPT_LENGTH,
            enabled = available && !writer.busy,
            minLines = 4,
            placeholder = stringResource(R.string.model_agent_supplement_example),
        )
        AgentHint(stringResource(R.string.model_agent_supplement_hint))
        if (existing) {
            AgentTextAction(
                text = stringResource(R.string.model_agent_remove_model),
                icon = Icons.Outlined.DeleteOutline,
                color = MaterialTheme.colorScheme.error,
                enabled = !writer.busy,
                onClick = { writer.clearError(); confirmDelete = true },
            )
        }
    }
    if (confirmDelete) {
        AgentConfirmation(
            title = stringResource(R.string.model_agent_remove_model_title),
            description = stringResource(R.string.model_agent_remove_model_hint),
            action = stringResource(R.string.remove),
            busy = writer.busy,
            failed = writer.failed,
            onClose = { writer.clearError(); confirmDelete = false },
            onConfirm = onDelete,
        )
    }
}

@Composable
internal fun PresetEditor(
    preset: SubagentPreset?,
    writer: ConfigurationWriter,
    onDismiss: () -> Unit,
    onSave: (SubagentPreset) -> Unit,
    onDelete: (SubagentPreset) -> Unit,
) {
    val identity = remember(preset?.id) { preset?.id ?: UUID.randomUUID().toString() }
    var name by remember(identity) { mutableStateOf(preset?.name.orEmpty()) }
    var purpose by remember(identity) { mutableStateOf(preset?.description.orEmpty()) }
    var prompt by remember(identity) { mutableStateOf(preset?.systemPrompt.orEmpty()) }
    var enabled by remember(identity) { mutableStateOf(preset?.enabled ?: true) }
    var confirmDelete by remember(identity) { mutableStateOf(false) }
    val draft = SubagentPreset(identity, name.trim(), purpose.trim(), prompt.trim(), enabled)
    val dirty = if (preset == null) name.isNotBlank() || purpose.isNotBlank() || prompt.isNotBlank() || !enabled else draft != preset
    AgentEditorDialog(
        title = stringResource(if (preset == null) R.string.model_agent_new_preset else R.string.model_agent_edit_preset),
        writer = writer,
        dirty = dirty,
        canSave = name.isNotBlank() && purpose.isNotBlank() && prompt.isNotBlank(),
        onDismiss = onDismiss,
        onSave = { onSave(draft) },
    ) {
        AgentField(
            label = stringResource(R.string.model_agent_preset_name),
            value = name,
            onChange = { name = it },
            maxLength = 60,
            enabled = !writer.busy,
            singleLine = true,
            placeholder = stringResource(R.string.model_agent_preset_example),
        )
        AgentField(
            label = stringResource(R.string.model_agent_preset_purpose),
            value = purpose,
            onChange = { purpose = it },
            maxLength = 1000,
            enabled = !writer.busy,
            minLines = 2,
        )
        AgentField(
            label = stringResource(R.string.model_agent_system_prompt),
            value = prompt,
            onChange = { prompt = it },
            maxLength = 16_000,
            enabled = !writer.busy,
            minLines = 5,
        )
        AgentToggleRow(
            text = stringResource(R.string.model_agent_enable_preset),
            checked = enabled,
            enabled = !writer.busy,
            onChange = { enabled = it },
        )
        AgentHint(stringResource(R.string.model_agent_preset_independent))
        if (preset != null) {
            AgentTextAction(
                text = stringResource(R.string.model_agent_delete_preset),
                icon = Icons.Outlined.DeleteOutline,
                color = MaterialTheme.colorScheme.error,
                enabled = !writer.busy,
                onClick = { writer.clearError(); confirmDelete = true },
            )
        }
    }
    if (preset != null && confirmDelete) {
        AgentConfirmation(
            title = stringResource(R.string.model_agent_delete_preset_title),
            description = stringResource(R.string.subagent_delete_preset_hint),
            action = stringResource(R.string.delete),
            busy = writer.busy,
            failed = writer.failed,
            onClose = { writer.clearError(); confirmDelete = false },
            onConfirm = { onDelete(preset) },
        )
    }
}

@Composable
private fun AgentEditorDialog(
    title: String,
    writer: ConfigurationWriter,
    dirty: Boolean,
    canSave: Boolean,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    var confirmDiscard by remember { mutableStateOf(false) }
    // 只有显式保存提交草稿；关闭、取消及移除模型时都不把草稿写回。
    ModelWorkspaceDialog(title = title, onDismiss = {
        if (!writer.busy) {
            if (dirty) confirmDiscard = true else onDismiss()
        }
    }) {
        content()
        if (writer.failed) AgentHint(stringResource(R.string.save_failed), error = true)
        AgentDialogActions(
            action = stringResource(R.string.save),
            onCancel = onDismiss,
            onAction = onSave,
            busy = writer.busy,
            actionEnabled = canSave,
        )
    }
    if (confirmDiscard) {
        AgentConfirmation(
            title = stringResource(R.string.subagent_discard_draft),
            description = stringResource(R.string.subagent_discard_draft_hint),
            action = stringResource(R.string.subagent_discard_draft),
            onClose = { confirmDiscard = false },
            onConfirm = onDismiss,
        )
    }
}

@Composable
private fun AgentConfirmation(
    title: String,
    description: String,
    action: String,
    onClose: () -> Unit,
    onConfirm: () -> Unit,
    busy: Boolean = false,
    failed: Boolean = false,
) {
    ModelWorkspaceDialog(title = title, onDismiss = { if (!busy) onClose() }) {
        AgentHint(description)
        if (failed) AgentHint(stringResource(R.string.save_failed), error = true)
        AgentDialogActions(action, onClose, onConfirm, busy = busy, destructive = true)
    }
}

@Composable
private fun AgentDialogActions(
    action: String,
    onCancel: () -> Unit,
    onAction: () -> Unit,
    busy: Boolean,
    actionEnabled: Boolean = true,
    destructive: Boolean = false,
) {
    val shape = RoundedCornerShape(9.dp)
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = onCancel,
            enabled = !busy,
            modifier = Modifier.weight(2f),
            shape = shape,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surfaceVariant.copy(alpha = .22f), contentColor = colors.onSurface),
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) { Text(stringResource(R.string.cancel)) }
        Button(
            onClick = onAction,
            enabled = !busy && actionEnabled,
            modifier = Modifier.weight(3f),
            shape = shape,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
            colors = if (destructive) ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError) else ButtonDefaults.buttonColors(),
        ) { Text(action) }
    }
}

@Composable
private fun AgentField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    maxLength: Int,
    enabled: Boolean,
    minLines: Int = 1,
    singleLine: Boolean = false,
    placeholder: String = "",
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        AgentHint(label)
        OutlinedTextField(
            value = value,
            onValueChange = { if (it.length <= maxLength) onChange(it) },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            enabled = enabled,
            textStyle = MaterialTheme.typography.bodyMedium,
            placeholder = if (placeholder.isEmpty()) null else ({ Text(placeholder, style = MaterialTheme.typography.bodyMedium) }),
            keyboardOptions = keyboardOptions,
            singleLine = singleLine,
            minLines = minLines,
            maxLines = if (singleLine) 1 else minLines + 2,
            shape = RoundedCornerShape(8.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceVariant.copy(alpha = .25f),
                unfocusedContainerColor = colors.surfaceVariant.copy(alpha = .25f),
                unfocusedBorderColor = colors.outlineVariant,
            ),
        )
    }
}

@Composable
internal fun AgentToggleRow(text: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.scale(.78f))
    }
}

@Composable
internal fun AgentTextAction(
    text: String,
    icon: ImageVector,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier.heightIn(min = 44.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, null, Modifier.size(15.dp), tint = color)
        Text(text, style = MaterialTheme.typography.labelLarge, color = color)
    }
}
