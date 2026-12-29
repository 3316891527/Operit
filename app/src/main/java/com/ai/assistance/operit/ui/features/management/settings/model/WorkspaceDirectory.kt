package com.ai.assistance.operit.ui.features.management.settings.model

import com.ai.assistance.operit.core.extensions.toolpkg.ToolPkgAiProviderRegistry
import com.ai.assistance.operit.core.extensions.toolpkg.ai.method
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.common.icons.ProviderLogo
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import com.ai.assistance.operit.data.collects.ApiProviderConfigs
import com.ai.assistance.operit.data.config.model.ModelConfigSelection
import com.ai.assistance.operit.data.config.model.ModelConfigSummary
import com.ai.assistance.operit.data.config.model.applySavedModelOrder
import com.ai.assistance.operit.data.config.model.getModelList
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.preferences.WalletReading
import com.ai.assistance.operit.data.config.model.getProviderDisplayName

internal fun ModelConfigSummary.workspaceModels(): List<String> =
    applySavedModelOrder(getModelList(modelName), modelOrder)

internal fun ModelConfigSelection.visibleBinding(binding: FunctionConfigMapping?): ModelConfigSummary? =
    availableConfigs.firstOrNull { it.id == binding?.configId }

@Composable
internal fun workspaceFunctionName(function: FunctionType) =
    if (function == FunctionType.CHAT) stringResource(R.string.mw_chat) else getFunctionDisplayName(function)

@Composable
internal fun bindingText(selection: ModelConfigSelection, binding: FunctionConfigMapping?): String {
    if (binding == null || binding.configId.isBlank()) return stringResource(R.string.mw_free)
    val config = selection.visibleBinding(binding)
    if (config == null) return stringResource(if (selection.allConfigs.any { it.id == binding.configId }) R.string.mw_other else R.string.mw_free)
    val name = binding.resolveModelId(config.modelName)
    if (name.isBlank()) return stringResource(R.string.mw_free)
    val shared = selection.availableConfigs.any { it.id != config.id && name in getModelList(it.modelName) }
    return if (shared) "${config.name} / $name" else name
}

internal fun LazyListScope.workspaceDirectory(
    selection: ModelConfigSelection,
    mappings: Map<FunctionType, FunctionConfigMapping>,
    usage: Map<String, Map<String, List<String>>>,
    agentCount: Int,
    expanded: List<String>,
    onExpand: (String) -> Unit,
    onGroup: () -> Unit,
    onOpen: (String) -> Unit,
    editModel: (String, String) -> Unit,
    wallets: Map<String, WalletReading?>,
    onNew: () -> Unit,
    onPage: (ModelWorkspaceTab) -> Unit,
) {
    item(key = "directory") {
        val chat = mappings[FunctionType.CHAT]
        val config = selection.visibleBinding(chat)
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(9.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .36f),
            border = BorderStroke(.7.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Row(Modifier.heightIn(min = 49.dp).padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(17.dp))
                Text(stringResource(R.string.mw_chat), fontSize = 14.sp)
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    if (config != null) ProviderLogo(config.apiProviderTypeId, size = 16.dp)
                    Text(bindingText(selection, chat), Modifier.weight(1f, fill = false), fontSize = 14.sp,
                        fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { WorkspaceGroupButton(selection.selectedGroup?.name ?: stringResource(R.string.ungrouped), onGroup) }
            Text(stringResource(R.string.mw_configs, selection.availableConfigs.size), fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selection.availableConfigs.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.Folder, null, Modifier.size(28.dp))
                Text(stringResource(R.string.mw_empty), Modifier.padding(top = 12.dp), fontSize = 14.sp)
                TextButton(onClick = onNew) { Text(stringResource(R.string.mw_create)) }
            }
        }
    }
    selection.availableConfigs.forEachIndexed { index, config ->
        val open = config.id in expanded
        val models = config.workspaceModels()
        item(key = "config:${config.id}") {
            if (index > 0) WorkspaceDivider()
            val host = remember(config.apiEndpoint) { android.net.Uri.parse(config.apiEndpoint).host.orEmpty() }
            val plugins by ToolPkgAiProviderRegistry.active.collectAsState()
            val extras = plugins[config.apiProviderTypeId.trim().lowercase()]?.extras
            val requiresKey = if (extras == null || extras.authMethods.isEmpty()) {
                ApiProviderConfigs.requiresApiKey(config.apiProviderTypeId, config.apiEndpoint)
            } else extras.method(config.toolPkgAuthMethodId)?.kind == "api_key"
            val label = when {
                !config.hasSavedKeys && requiresKey -> stringResource(R.string.mw_no_key)
                host.isNotBlank() -> host
                else -> getProviderDisplayName(config.apiProviderTypeId, LocalContext.current)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable { onOpen(config.id) }.heightIn(min = 66.dp).padding(top = 10.dp, end = 6.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(29.dp), contentAlignment = Alignment.Center) { ProviderLogo(config.apiProviderTypeId, size = 24.dp) }
                    Column(Modifier.weight(1f)) {
                        Text(config.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            config.walletReadingId?.takeIf { config.walletIdentity != null }?.let(wallets::get)?.amount?.let {
                                Box(Modifier.widthIn(max = 112.dp)) { WalletBadge(it) }
                            }
                            Text(label, fontSize = 12.5.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Row(Modifier.clickable(enabled = models.isNotEmpty()) { onExpand(config.id) }.heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.mw_models, models.size), fontSize = 12.5.sp)
                    Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        stringResource(if (open) R.string.model_config_collapse else R.string.model_config_expand), Modifier.size(15.dp))
                }
            }
        }
        if (open) {
            itemsIndexed(models, key = { _, name -> "branch:${config.id}:$name" }) { position, model ->
                WorkspaceModelRow(model, usage[config.id]?.get(model).orEmpty(), branch = true, last = position == models.lastIndex,
                    capabilities = config.capabilitiesFor(model)) { editModel(config.id, model) }
            }
        }
    }
    item(key = "global") {
        Spacer(Modifier.height(16.dp))
        WorkspaceSectionLabel(stringResource(R.string.mw_global))
        WorkspaceDivider()
        val count = mappings.values.count { it.configId.isNotEmpty() }
        WorkspaceLine(stringResource(R.string.mw_functions), "$count / ${FunctionType.values().size}", Icons.Outlined.AccountTree) {
            onPage(ModelWorkspaceTab.FUNCTIONS)
        }
        WorkspaceDivider()
        WorkspaceLine(stringResource(R.string.mw_agents), stringResource(R.string.mw_models, agentCount), Icons.Outlined.DeviceHub) {
            onPage(ModelWorkspaceTab.SUBAGENTS)
        }
    }
}
