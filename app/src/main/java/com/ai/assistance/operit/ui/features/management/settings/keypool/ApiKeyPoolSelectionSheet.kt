package com.ai.assistance.operit.ui.features.management.settings.keypool

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.keypool.ApiKeyAvailabilityStatus
import com.ai.assistance.operit.api.chat.keypool.ApiKeyInfo
import com.ai.assistance.operit.ui.features.management.settings.model.ModelWorkspaceDialog
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

internal enum class ApiKeyPoolSelectionPreset {
    ALL,
    AVAILABLE,
    UNAVAILABLE,
    UNTESTED,
    DISABLED,
}

internal enum class ApiKeyPoolSelectionMode {
    EXPORT,
    DELETE,
}

internal fun ApiKeyInfo.poolSelectionPreset(): ApiKeyPoolSelectionPreset = when {
    !isEnabled -> ApiKeyPoolSelectionPreset.DISABLED
    availabilityStatus == ApiKeyAvailabilityStatus.AVAILABLE -> ApiKeyPoolSelectionPreset.AVAILABLE
    availabilityStatus == ApiKeyAvailabilityStatus.UNAVAILABLE -> ApiKeyPoolSelectionPreset.UNAVAILABLE
    else -> ApiKeyPoolSelectionPreset.UNTESTED
}

internal fun List<ApiKeyInfo>.idsForPreset(preset: ApiKeyPoolSelectionPreset): Set<String> {
    return when (preset) {
        ApiKeyPoolSelectionPreset.ALL -> map { it.id }.toSet()
        else -> filter { it.poolSelectionPreset() == preset }.map { it.id }.toSet()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ApiKeyPoolSelectionSheet(
    mode: ApiKeyPoolSelectionMode,
    keys: List<ApiKeyInfo>,
    onDismiss: () -> Unit,
    onBack: () -> Unit,
    onConfirm: (List<ApiKeyInfo>) -> Unit,
) {
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var filter by remember { mutableStateOf("") }
    val selectedKeys = remember(keys, selectedIds) { keys.filter { it.id in selectedIds } }
    val visible = remember(keys, filter) { keys.filter { it.matchesKeyFilter(filter) } }
    val targets = remember(visible) { ApiKeyPoolSelectionPreset.entries.associateWith { visible.idsForPreset(it) } }
    val destructive = mode == ApiKeyPoolSelectionMode.DELETE
    ModelWorkspaceDialog(
        title = stringResource(if (destructive) R.string.model_keys_bulk_delete else R.string.export_keys),
        onDismiss = onDismiss, scrollable = false, onBack = onBack,
    ) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            item {
                ApiKeyFilterField(filter, { filter = it }, Modifier.padding(bottom = 8.dp))
                Row(
                    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val allTargets = targets.getValue(ApiKeyPoolSelectionPreset.ALL)
                    val allSelected = allTargets.isNotEmpty() && selectedIds.containsAll(allTargets)
                    FilterChip(
                        selected = allSelected,
                        onClick = { selectedIds = if (allSelected) selectedIds - allTargets else selectedIds + allTargets },
                        enabled = allTargets.isNotEmpty(),
                        label = { Text(stringResource(if (allSelected) R.string.model_keys_unselect_all else R.string.api_key_pool_filter_all)) },
                    )
                    KeyNote(stringResource(R.string.api_key_pool_selected_count, selectedKeys.size, keys.size))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ApiKeyPoolSelectionPreset.entries.filter { it != ApiKeyPoolSelectionPreset.ALL }.forEach { preset ->
                        val ids = targets.getValue(preset)
                        val selected = ids.isNotEmpty() && selectedIds.containsAll(ids)
                        FilterChip(
                            selected = selected,
                            onClick = { selectedIds = if (selected) selectedIds - ids else selectedIds + ids },
                            enabled = ids.isNotEmpty(),
                            label = { Text(stringResource(preset.labelRes())) },
                        )
                    }
                }
            }
            if (visible.isEmpty()) item {
                KeyNote(stringResource(R.string.model_keys_no_matches), Modifier.padding(vertical = 14.dp))
            }
            items(visible, key = { it.id }) { key ->
                val checked = key.id in selectedIds
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(checked, role = Role.Checkbox) { value ->
                        selectedIds = if (value) selectedIds + key.id else selectedIds - key.id
                    }.padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Checkbox(
                        checked = checked, onCheckedChange = null,
                        colors = CheckboxDefaults.colors(checkedColor = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary),
                    )
                    KeyIdentity(key, Modifier.weight(1f))
                    KeyStatus(key)
                }
                KeyDivider()
            }
        }
        KeyNote(stringResource(if (destructive) R.string.model_keys_delete_selection_hint else R.string.model_keys_export_selection_hint))
        KeyDialogActions(
            confirmLabel = stringResource(if (destructive) R.string.model_keys_delete_selection else R.string.model_keys_export_preview),
            onCancel = onBack, onConfirm = { onConfirm(selectedKeys) }, enabled = selectedKeys.isNotEmpty(), destructive = destructive,
        )
    }
}

@Composable
internal fun ApiKeyInfo.statusColor(): Color = poolSelectionPreset().statusColor()

@Composable
internal fun ApiKeyPoolSelectionPreset.statusColor(): Color = when (this) {
    ApiKeyPoolSelectionPreset.AVAILABLE -> MaterialTheme.colorScheme.tertiary
    ApiKeyPoolSelectionPreset.UNAVAILABLE -> MaterialTheme.colorScheme.error
    ApiKeyPoolSelectionPreset.DISABLED -> MaterialTheme.colorScheme.outline
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
internal fun ApiKeyInfo.statusLabel(): String = stringResource(poolSelectionPreset().labelRes())

internal fun ApiKeyPoolSelectionPreset.labelRes(): Int = when (this) {
    ApiKeyPoolSelectionPreset.ALL -> R.string.api_key_pool_filter_all
    ApiKeyPoolSelectionPreset.AVAILABLE -> R.string.api_key_pool_status_available
    ApiKeyPoolSelectionPreset.UNAVAILABLE -> R.string.api_key_pool_status_unavailable
    ApiKeyPoolSelectionPreset.UNTESTED -> R.string.api_key_pool_status_untested
    ApiKeyPoolSelectionPreset.DISABLED -> R.string.api_key_pool_status_disabled
}
