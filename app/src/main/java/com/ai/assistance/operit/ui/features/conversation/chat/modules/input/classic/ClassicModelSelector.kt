package com.ai.assistance.operit.ui.features.conversation.chat.modules.input.classic

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.config.model.ModelConfigSelection
import com.ai.assistance.operit.data.config.model.getModelList
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.ui.common.icons.rememberProviderLogoPainter
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

internal enum class ClassicPanel { Settings, Model, SettingsModel }

/** 只有旧数据没有模型 ID 时才使用索引。已失效的绑定不标选其他模型。 */
internal fun FunctionConfigMapping.classicModelIndex(models: List<String>): Int =
    modelId?.let(models::indexOf) ?: modelIndex

@Composable
internal fun ClassicPanelDialog(
    page: ClassicPanel,
    top: Dp,
    onBack: () -> Unit,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.matchParentSize().clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose,
            ))
            Surface(
                modifier = Modifier.padding(horizontal = 12.dp).padding(top = minOf(top + 6.dp, maxHeight / 5), bottom = 12.dp)
                    .widthIn(max = 430.dp).fillMaxWidth(),
                shape = RoundedCornerShape(22.dp), shadowElevation = 8.dp,
            ) {
                Column(Modifier.padding(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (page == ClassicPanel.SettingsModel) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                            }
                        }
                        Text(
                            stringResource(if (page == ClassicPanel.Settings) R.string.classic_chat_settings else R.string.classic_chat_model),
                            modifier = Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        IconButton(onClick = onClose) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
                    }
                    key(page) {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), content = content)
                    }
                }
            }
        }
    }
}

/** 目录浏览完全局限在面板中，展开配置、切换组和滚动都不会提交模型。 */
@Composable
internal fun ClassicModelSelector(
    selection: ModelConfigSelection,
    current: FunctionConfigMapping,
    modelLabel: String,
    bound: Boolean,
    onSelect: (FunctionConfigMapping) -> Unit,
    onInfo: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val active = selection.allConfigs.firstOrNull { it.id == current.configId }
    val ungrouped = stringResource(R.string.ungrouped)
    val groups: List<Pair<String?, String>> = selection.groups.map { it.id to it.name } + (null to ungrouped)
    var groupId by remember(active?.id, active?.groupId) {
        mutableStateOf(if (active == null) selection.selectedGroupId else active.groupId)
    }
    val configs = remember(selection, groupId) { selection.allConfigs.filter { it.groupId == groupId } }
    var expanded by remember(groupId, active?.id) { mutableStateOf(active?.takeIf { it.groupId == groupId }?.id) }
    val caption = listOfNotNull(
        active?.let { config -> groups.firstOrNull { it.first == config.groupId }?.second },
        active?.name, modelLabel,
    ).joinToString(" / ")
    Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.model_config_current_selection, caption), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(if (bound) R.string.character_card_chat_model_fixed_config else R.string.character_card_chat_model_follow_global),
                fontSize = 11.sp, color = colors.onSurfaceVariant,
            )
        }
        IconButton(onClick = onInfo) { Icon(Icons.Default.Info, stringResource(R.string.model_config), Modifier.size(18.dp)) }
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceContainer).horizontalScroll(rememberScrollState()).padding(4.dp),
    ) {
        groups.forEach { (id, label) ->
            val selected = groupId == id
            Text(
                label, fontSize = 13.sp, color = if (selected) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.clip(RoundedCornerShape(11.dp))
                    .background(if (selected) colors.surface else colors.surfaceContainer)
                    .selectable(selected, role = Role.Tab) { groupId = id }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
    if (configs.isEmpty()) {
        Text(
            stringResource(R.string.model_config_group_empty, groups.firstOrNull { it.first == groupId }?.second.orEmpty()),
            modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall,
        )
    }
    key(groupId) {
        val modelsByConfig = remember(configs) { configs.associate { it.id to getModelList(it.modelName) } }
        val listState = rememberLazyListState(configs.indexOfFirst { it.id == active?.id }.coerceAtLeast(0))
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 252.dp).clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainerLow),
            state = listState,
        ) {
            configs.forEach { config ->
                val models = modelsByConfig.getValue(config.id)
                val isOpen = expanded == config.id
                val isActive = current.configId == config.id
                item(key = "config:${config.id}") {
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = if (isOpen) null else config.id }
                            .padding(horizontal = 12.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rememberProviderLogoPainter(config.apiProviderTypeId, 18.dp)?.let { Image(it, null, Modifier.size(18.dp)) }
                        Text(
                            config.name, Modifier.weight(1f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold, color = if (isActive) colors.primary else colors.onSurface,
                        )
                        Text(stringResource(R.string.chat_model_count, models.size), color = colors.onSurfaceVariant, fontSize = 11.sp)
                        Icon(
                            if (isOpen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            stringResource(if (isOpen) R.string.expanded else R.string.collapsed), Modifier.size(18.dp),
                        )
                    }
                }
                if (isOpen) {
                    if (models.isEmpty()) item { Text(stringResource(R.string.no_models_found), Modifier.padding(16.dp), fontSize = 13.sp) }
                    val selectedIndex = current.classicModelIndex(models)
                    itemsIndexed(models, key = { index, _ -> "model:${config.id}:$index" }) { index, model ->
                        val selected = isActive && index == selectedIndex
                        Row(
                            Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) {
                                if (model.contains("autoglm", ignoreCase = true)) {
                                    OKToast.warning(context, context.getString(R.string.chat_autoglm_warning), OKToast.LENGTH_LONG).show()
                                } else {
                                    onSelect(FunctionConfigMapping(config.id, index, modelId = model))
                                }
                            }.padding(start = 38.dp, end = 14.dp, top = 11.dp, bottom = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                model, Modifier.weight(1f), themeTarget = "chat.modelName", fontSize = 13.sp,
                                color = if (selected) colors.primary else colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            if (selected) Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = colors.primary)
                        }
                    }
                }
            }
        }
    }
}
