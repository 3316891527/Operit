package com.ai.assistance.operit.ui.features.extensions.packages.management


import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape

internal data class HubCounts(val total: Int, val enabled: Int, val builtIn: Int? = null, val suspended: Int? = null)

@Composable
internal fun HubFilter(counts: HubCounts, filter: PluginFilter, onSelect: (PluginFilter) -> Unit) {
    var open by remember { mutableStateOf(false) }
    HubButton(stringResource(filterLabel(filter)), "list-filter", active = filter != PluginFilter.ALL, dropdown = true) { open = true }
    if (open) HubDialog(stringResource(R.string.plugin_filter_action), { open = false }) {
        PluginFilter.entries.forEach { option ->
            val count = when (option) {
                PluginFilter.ALL -> counts.total
                PluginFilter.ENABLED -> counts.enabled
                PluginFilter.DISABLED -> counts.total - counts.enabled
                PluginFilter.SUSPENDED -> counts.suspended ?: return@forEach
                PluginFilter.BUILT_IN -> counts.builtIn ?: return@forEach
            }
            val icon = when (option) {
                PluginFilter.ALL -> hubIcon("layout-grid")
                PluginFilter.ENABLED -> Icons.Default.ToggleOn
                PluginFilter.DISABLED -> Icons.Default.ToggleOff
                PluginFilter.SUSPENDED -> Icons.Default.Warning
                PluginFilter.BUILT_IN -> hubIcon("package")
            }
            HubChoice("${stringResource(filterLabel(option))} · $count", icon, filter == option) {
                onSelect(option)
                open = false
            }
        }
    }
}

private fun filterLabel(filter: PluginFilter): Int = when (filter) {
    PluginFilter.ALL -> R.string.hub_all
    PluginFilter.ENABLED -> R.string.extension_detail_enabled
    PluginFilter.DISABLED -> R.string.model_v51_disabled
    PluginFilter.SUSPENDED -> R.string.extension_detail_suspended
    PluginFilter.BUILT_IN -> R.string.hub_filter_builtin
}

@Composable
internal fun PluginListToolbar(
    counts: HubCounts,
    sort: PluginSortSelection,
    filter: PluginFilter,
    onSortChanged: (PluginSortSelection) -> Unit,
    onFilterChanged: (PluginFilter) -> Unit,
    onGroup: (() -> Unit)? = null,
    onReorder: () -> Unit = {},
    updateControls: @Composable () -> Unit,
) {
    var showSort by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HubFilter(counts, filter, onFilterChanged)
            if (onGroup != null) {
                HubButton(stringResource(R.string.html_export_group), "layers", dropdown = true, onClick = onGroup)
            } else {
                val label = if (sort.mode == PluginSortMode.CUSTOM) R.string.custom else sortLabel(sort.mode)
                HubButton(stringResource(label), "arrow-up-down", dropdown = true) { showSort = true }
            }
        }
        Box(Modifier.widthIn(max = 158.dp), contentAlignment = Alignment.CenterEnd) { updateControls() }
    }
    HubDivider()
    if (showSort) {
        var draft by remember { mutableStateOf(sort) }
        HubDialog(stringResource(R.string.hub_plugin_sort), { showSort = false }, footer = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showSort = false }) { Text(stringResource(R.string.cancel)) }
                Button(onClick = { onSortChanged(draft); showSort = false }, shape = RoundedCornerShape(9.dp)) {
                    Text(stringResource(R.string.colorpicker_apply))
                }
            }
        }) {
            PluginSortMode.entries.forEach { mode ->
                HubChoice(stringResource(sortLabel(mode)), sortIcon(mode), draft.mode == mode) {
                    if (draft.mode != mode) draft = PluginSortSelection(mode,
                        mode == PluginSortMode.INSTALLED || mode == PluginSortMode.LAST_USED)
                }
            }
            Text(stringResource(R.string.workspace_sqlite_direction), Modifier.padding(8.dp),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(false, true).forEach { reverse ->
                    HubChoice(stringResource(if (reverse) R.string.plugin_sort_reverse else R.string.plugin_sort_forward),
                        if (reverse) Icons.Default.South else Icons.Default.North,
                        checked = reverse == draft.descending, modifier = Modifier.weight(1f)) {
                        draft = draft.copy(descending = reverse)
                    }
                }
            }
            TextButton(onClick = { showSort = false; onReorder() }) {
                Icon(hubIcon("grip-vertical"), null, Modifier.size(16.dp))
                Text(stringResource(R.string.model_keys_reorder))
            }
        }
    }
}

private fun sortIcon(mode: PluginSortMode): ImageVector = when (mode) {
    PluginSortMode.CUSTOM -> Icons.Default.DragIndicator
    PluginSortMode.NAME -> Icons.Default.SortByAlpha
    PluginSortMode.SIZE -> Icons.Default.Storage
    PluginSortMode.INSTALLED -> Icons.Default.Event
    PluginSortMode.LAST_USED -> Icons.Default.History
    PluginSortMode.ENABLED -> Icons.Default.PowerSettingsNew
}

private fun sortLabel(mode: PluginSortMode): Int = when (mode) {
    PluginSortMode.CUSTOM -> R.string.plugin_sort_custom
    PluginSortMode.NAME -> R.string.plugin_sort_name
    PluginSortMode.SIZE -> R.string.plugin_sort_size
    PluginSortMode.INSTALLED -> R.string.plugin_sort_installed
    PluginSortMode.LAST_USED -> R.string.plugin_sort_last_used
    PluginSortMode.ENABLED -> R.string.plugin_sort_enabled
}
