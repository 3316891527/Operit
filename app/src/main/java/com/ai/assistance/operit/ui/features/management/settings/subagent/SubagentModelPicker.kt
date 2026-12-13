package com.ai.assistance.operit.ui.features.management.settings.subagent

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.agent.SubagentConfiguration
import com.ai.assistance.operit.core.agent.SubagentModel
import com.ai.assistance.operit.data.config.model.ModelConfigSelection
import com.ai.assistance.operit.data.config.model.getModelList
import com.ai.assistance.operit.ui.features.management.settings.model.ModelWorkspaceDialog
import com.ai.assistance.operit.ui.features.management.settings.model.WorkspaceGroupButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeOutlinedTextField as OutlinedTextField
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

/** 按当前组筛选候选项，同名型号以配置与型号共同识别。 */
@Composable
internal fun SubagentModelPicker(
    selection: ModelConfigSelection,
    settings: SubagentConfiguration,
    groupName: String,
    query: String,
    onQueryChange: (String) -> Unit,
    onGroupClick: () -> Unit,
    onDismiss: () -> Unit,
    onSelect: (SubagentModel) -> Unit,
) {
    val profiles = remember(selection, query) {
        val keyword = query.trim()
        selection.availableConfigs.mapNotNull { profile ->
            val models = getModelList(profile.modelName).distinct().filter {
                it.contains(keyword, ignoreCase = true) || profile.name.contains(keyword, ignoreCase = true)
            }
            if (models.isEmpty()) null else profile to models
        }
    }
    val selected = remember(settings.models) { settings.models.map { it.configId to it.modelName }.toSet() }
    ModelWorkspaceDialog(
        title = stringResource(R.string.model_agent_add_model_title),
        onDismiss = onDismiss,
        scrollable = false,
    ) {
        WorkspaceGroupButton(name = groupName, onClick = onGroupClick)
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            label = { Text(stringResource(R.string.model_agent_search_models)) },
            leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
            shape = RoundedCornerShape(8.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant),
        )
        if (profiles.isEmpty()) {
            AgentHint(stringResource(R.string.subagent_no_models_in_group), Modifier.padding(vertical = 8.dp))
        } else {
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                profiles.forEach { (profile, models) ->
                    item(key = "config:${profile.id}") {
                        AgentHint(profile.name, Modifier.padding(top = 8.dp, bottom = 4.dp))
                    }
                    items(models, key = { "model:${profile.id.length}:${profile.id}:$it" }) { modelName ->
                        val added = (profile.id to modelName) in selected
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 47.dp)
                                .clickable(enabled = !added, role = Role.Button) {
                                    onSelect(SubagentModel(configId = profile.id, modelName = modelName, capabilities = ""))
                                }.padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            AgentProviderLogo(profile, 18.dp)
                            Text(modelName, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            if (added) {
                                AgentHint(stringResource(R.string.model_agent_already_added))
                            } else {
                                Icon(Icons.Outlined.Add, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
