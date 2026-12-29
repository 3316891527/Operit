package com.ai.assistance.operit.ui.features.management.settings.model

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.components.textfield.OKTextField
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton
import com.ai.assistance.operit.ui.common.icons.ProviderLogo
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.ai.assistance.operit.data.config.model.ApiProviderType
import com.ai.assistance.operit.data.config.model.ModelConfigGroup
import com.ai.assistance.operit.data.config.model.ModelConfigSelection
import com.ai.assistance.operit.data.config.model.ModelConfigSummary
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.ui.features.management.settings.sections.ApiProviderDialog
import com.ai.assistance.operit.data.config.model.getProviderDisplayName

internal enum class WorkspacePanel { NEW, CREATE, EDIT, DELETE, GROUPS, ADD_GROUP, MORE, SEARCH, HEADERS, ORDER }

@Composable
internal fun WorkspaceSearchBox(query: String, hint: String, onChange: (String) -> Unit) {
    OKTextField(value = query, onValueChange = onChange, singleLine = true, modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(9.dp), leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) },
        placeholder = { Text(hint, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) })
}

@Composable
internal fun WorkspaceOption(
    name: String,
    detail: String = "",
    icon: ImageVector? = null,
    provider: String? = null,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .13f) else androidx.compose.ui.graphics.Color.Transparent) {
        Row(Modifier.clickable(onClick = onClick).heightIn(min = 48.dp).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (icon != null) Icon(icon, null, Modifier.size(18.dp))
            if (provider != null) ProviderLogo(provider, size = 19.dp)
            Column(Modifier.weight(1f)) {
                Text(name, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                if (detail.isNotBlank()) Text(detail, fontSize = 12.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (selected) Icon(Icons.Default.Check, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
internal fun WorkspaceConfirm(enabled: Boolean, dismiss: () -> Unit, text: String = stringResource(R.string.save), submit: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) }
        Spacer(Modifier.width(8.dp))
        Button(onClick = submit, enabled = enabled, shape = RoundedCornerShape(8.dp)) { Text(text) }
    }
}

@Composable
internal fun WorkspaceIdentity(
    selection: ModelConfigSelection,
    current: ModelConfigSummary?,
    dismiss: () -> Unit,
    submit: (String, String?, String) -> Unit,
) {
    var name by remember { mutableStateOf(current?.name.orEmpty()) }
    var group by remember { mutableStateOf(selection.selectedGroupId) }
    var provider by remember { mutableStateOf(ApiProviderType.OPENAI_RESPONSES.name) }
    var picking by remember { mutableStateOf(false) }
    val duplicate = selection.allConfigs.any { it.id != current?.id && it.name == name.trim() && it.groupId == group }
    val ungrouped = stringResource(R.string.ungrouped)
    val groupName = selection.groups.find { it.id == group }?.name ?: ungrouped
    ModelWorkspaceDialog(stringResource(if (current == null) R.string.mw_create else R.string.mw_identity), dismiss) {
        OKTextField(value = name, onValueChange = { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            isError = duplicate, label = { Text(stringResource(R.string.model_config_name)) })
        if (duplicate) Text(stringResource(R.string.mw_duplicate), color = MaterialTheme.colorScheme.error)
        if (current == null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.Folder, null, Modifier.size(16.dp)); Text(groupName, fontSize = 13.sp)
            }
            WorkspaceProperty(
                stringResource(R.string.mw_provider), getProviderDisplayName(provider, LocalContext.current),
                pluginProvider = provider.takeIf { ApiProviderType.fromProviderTypeId(it) == null },
            ) { picking = true }
            Text(stringResource(R.string.mw_create_note), style = MaterialTheme.typography.bodySmall)
        } else WorkspaceProperty(stringResource(R.string.mw_group), groupName) { picking = true }
        WorkspaceConfirm(!duplicate && name.isNotBlank(), dismiss) { submit(name.trim(), group, provider) }
    }
    if (picking && current == null) {
        ApiProviderDialog(provider, { picking = false }) { provider = it; picking = false }
    } else if (picking) {
        ModelWorkspaceChoiceDialog(stringResource(R.string.mw_group), group.orEmpty(),
            selection.groups.map { it.id to it.name } + ("" to ungrouped), { picking = false }) {
            group = it.takeIf(String::isNotEmpty); picking = false
        }
    }
}

private enum class GroupPanel { LIST, ACTIONS, NAME, DELETE }

@Composable
internal fun WorkspaceGroups(
    selection: ModelConfigSelection,
    manager: ModelConfigManager,
    create: Boolean,
    dismiss: () -> Unit,
    save: (suspend () -> Unit) -> Unit,
) {
    var page by remember { mutableStateOf(if (create) GroupPanel.NAME else GroupPanel.LIST) }
    var target by remember { mutableStateOf<ModelConfigGroup?>(null) }
    var query by remember { mutableStateOf("") }
    val ungrouped = stringResource(R.string.ungrouped)
    val group = target
    val back = { page = GroupPanel.LIST }
    when (page) {
        GroupPanel.LIST -> ModelWorkspaceDialog(stringResource(R.string.mw_switch), dismiss, scrollable = false) {
            WorkspaceSearchBox(query, stringResource(R.string.mw_group_search)) { query = it }
            val entries = (selection.groups.map { it.id to it.name } + ("" to ungrouped)).filter { it.second.contains(query.trim(), true) }
            LazyColumn(Modifier.weight(1f, fill = false)) {
                if (entries.isEmpty()) item { Text(stringResource(R.string.mw_nothing)) }
                items(entries, key = { it.first }) { (id, name) ->
                    val groupId = id.takeIf(String::isNotEmpty)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            WorkspaceOption(name, stringResource(R.string.mw_configs, selection.allConfigs.count { it.groupId == groupId }),
                                Icons.Outlined.Folder, selected = groupId == selection.selectedGroupId) {
                                save { manager.setSelectedConfigGroup(groupId); dismiss() }
                            }
                        }
                        if (groupId != null) IconButton(onClick = {
                            target = selection.groups.first { it.id == groupId }; page = GroupPanel.ACTIONS
                        }) { Icon(Icons.Default.MoreHoriz, stringResource(R.string.model_workspace_more_actions)) }
                    }
                }
            }
            Text(stringResource(R.string.mw_group_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { target = null; page = GroupPanel.NAME }) {
                Icon(Icons.Default.Add, null, Modifier.size(16.dp)); Text(stringResource(R.string.mw_add_group))
            }
        }
        GroupPanel.ACTIONS -> if (group != null) ModelWorkspaceDialog(group.name, dismiss, onBack = back) {
            WorkspaceOption(stringResource(R.string.rename_action), icon = Icons.Outlined.Edit) { page = GroupPanel.NAME }
            WorkspaceOption(stringResource(R.string.mw_pin), icon = Icons.Default.ArrowUpward) {
                save { manager.reorderConfigGroups(listOf(group.id) + selection.groups.map { it.id }.filterNot { it == group.id }); back() }
            }
            WorkspaceOption(stringResource(R.string.mw_drop_group), stringResource(R.string.mw_drop_note), Icons.Outlined.Delete) {
                page = GroupPanel.DELETE
            }
        }
        GroupPanel.NAME -> {
            var name by remember(group) { mutableStateOf(group?.name.orEmpty()) }
            val duplicate = name.trim() == ungrouped || selection.groups.any { it.id != group?.id && it.name == name.trim() }
            ModelWorkspaceDialog(stringResource(if (group == null) R.string.mw_add_group else R.string.rename_action), dismiss,
                onBack = if (create) null else back) {
                OKTextField(value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    isError = duplicate, label = { Text(stringResource(R.string.mw_group)) })
                if (duplicate) Text(stringResource(R.string.mw_duplicate), color = MaterialTheme.colorScheme.error)
                if (group == null) Text(stringResource(R.string.mw_new_group_note), style = MaterialTheme.typography.bodySmall)
                WorkspaceConfirm(name.isNotBlank() && !duplicate, dismiss) {
                    save {
                        if (group == null) {
                            manager.setSelectedConfigGroup(manager.createConfigGroup(name.trim())); dismiss()
                        } else { manager.renameConfigGroup(group.id, name.trim()); back() }
                    }
                }
            }
        }
        GroupPanel.DELETE -> if (group != null) ModelWorkspaceDialog(stringResource(R.string.mw_drop_group), dismiss, onBack = back) {
            Text(group.name); Text(stringResource(R.string.mw_drop_note))
            WorkspaceConfirm(true, back, stringResource(R.string.delete_action)) { save { manager.deleteConfigGroup(group.id); back() } }
        }
    }
}

@Composable
internal fun WorkspaceSearch(
    selection: ModelConfigSelection,
    dismiss: () -> Unit,
    openProfile: (String) -> Unit,
    onPage: (ModelWorkspaceTab) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val term = query.trim()
    val results = selection.availableConfigs.filter { config ->
        config.name.contains(term, true) || config.modelName.contains(term, true) || config.apiProviderTypeId.contains(term, true)
    }
    ModelWorkspaceDialog(selection.selectedGroup?.name ?: stringResource(R.string.ungrouped), dismiss, scrollable = false) {
        WorkspaceSearchBox(query, stringResource(R.string.mw_search)) { query = it }
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(results, key = { it.id }) { config ->
                val models = config.workspaceModels().filter { it.contains(term, true) }
                WorkspaceOption(config.name, models.take(3).joinToString(" · "), provider = config.apiProviderTypeId) { openProfile(config.id) }
            }
            item {
                val functions = stringResource(R.string.mw_functions)
                val agents = stringResource(R.string.mw_agents)
                if (functions.contains(term, true)) WorkspaceOption(functions, icon = Icons.Outlined.AccountTree) { onPage(ModelWorkspaceTab.FUNCTIONS) }
                if (agents.contains(term, true)) WorkspaceOption(agents, icon = Icons.Outlined.DeviceHub) { onPage(ModelWorkspaceTab.SUBAGENTS) }
                if (results.isEmpty() && !functions.contains(term, true) && !agents.contains(term, true)) Text(stringResource(R.string.mw_nothing))
            }
        }
    }
}

@Composable
internal fun WorkspaceOrder(selection: ModelConfigSelection, dismiss: () -> Unit, save: (List<String>) -> Unit) {
    var configs by remember(selection.availableConfigs) { mutableStateOf(selection.availableConfigs) }
    fun move(index: Int, to: Int) {
        configs = configs.toMutableList().apply { add(to, removeAt(index)) }
    }
    ModelWorkspaceDialog(stringResource(R.string.mw_order), dismiss) {
        configs.forEachIndexed { index, config ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(config.name, Modifier.weight(1f))
                IconButton(onClick = { move(index, index - 1) }, enabled = index > 0) {
                    Icon(Icons.Default.ArrowUpward, stringResource(R.string.mw_up))
                }
                IconButton(onClick = { move(index, index + 1) }, enabled = index < configs.lastIndex) {
                    Icon(Icons.Default.ArrowDownward, stringResource(R.string.mw_down))
                }
            }
        }
        WorkspaceConfirm(true, dismiss) {
            val reordered = configs.iterator()
            save(selection.allConfigs.map { if (it.groupId == selection.selectedGroupId) reordered.next().id else it.id })
        }
    }
}
