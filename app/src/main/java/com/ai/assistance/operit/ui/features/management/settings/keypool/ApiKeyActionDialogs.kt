package com.ai.assistance.operit.ui.features.management.settings.keypool

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.keypool.ApiKeyInfo
import com.ai.assistance.operit.ui.features.management.settings.model.ModelWorkspaceDialog
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.ThemeScriptOutlinedButton as OutlinedButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeOutlinedTextField as OutlinedTextField
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import java.util.UUID

@Composable
internal fun ApiKeyMenuDialog(
    hasKeys: Boolean,
    onDismiss: () -> Unit,
    onBack: () -> Unit,
    onNavigate: (KeyScreen) -> Unit,
) {
    ModelWorkspaceDialog(title = stringResource(R.string.model_keys_manage), onDismiss = onDismiss, onBack = onBack) {
        Column {
            if (hasKeys) {
                KeyActionRow(R.string.api_key_pool_info_title, Icons.Default.Info, R.string.api_key_pool_info_subtitle) { onNavigate(KeyScreen.Info) }
                KeyDivider()
            }
            KeyActionRow(R.string.api_key_pool_import_keys, Icons.Default.FileDownload, R.string.model_keys_import_hint) { onNavigate(KeyScreen.Import) }
            if (hasKeys) {
                KeyDivider()
                KeyActionRow(R.string.export_keys, Icons.Default.FileUpload, R.string.model_keys_export_hint) {
                    onNavigate(KeyScreen.Select(ApiKeyPoolSelectionMode.EXPORT))
                }
                KeyDivider()
                KeyActionRow(R.string.model_keys_bulk_delete, Icons.Default.Delete, destructive = true) {
                    onNavigate(KeyScreen.Select(ApiKeyPoolSelectionMode.DELETE))
                }
            }
        }
    }
}

@Composable
internal fun ApiKeyActionsDialog(
    key: ApiKeyInfo,
    canReorder: Boolean,
    onDismiss: () -> Unit,
    onBack: () -> Unit,
    onNavigate: (KeyScreen) -> Unit,
    onToggle: () -> Unit,
) {
    ModelWorkspaceDialog(title = keyTitle(key), onDismiss = onDismiss, onBack = onBack) {
        Column {
            KeyActionRow(R.string.edit_api_key, Icons.Default.Edit) { onNavigate(KeyScreen.Editor(key.id)) }
            KeyDivider()
            KeyActionRow(
                label = if (key.isEnabled) R.string.api_key_pool_disable else R.string.api_key_pool_enable,
                icon = if (key.isEnabled) Icons.Default.Block else Icons.Default.Check,
                onClick = onToggle,
            )
            if (canReorder) {
                KeyDivider()
                KeyActionRow(R.string.model_keys_reorder, Icons.Default.SwapVert) { onNavigate(KeyScreen.Order(key.id)) }
            }
            KeyDivider()
            KeyActionRow(R.string.delete_api_key, Icons.Default.Delete, destructive = true) { onNavigate(KeyScreen.Delete(setOf(key.id))) }
        }
    }
}

@Composable
internal fun ApiKeyOrderDialog(
    key: ApiKeyInfo,
    index: Int,
    size: Int,
    onDismiss: () -> Unit,
    onBack: () -> Unit,
    onMove: (Int) -> Unit,
) {
    ModelWorkspaceDialog(title = stringResource(R.string.model_keys_reorder), onDismiss = onDismiss, onBack = onBack) {
        KeyNote(stringResource(R.string.model_keys_order_hint, keyTitle(key), index + 1))
        Column {
            KeyActionRow(R.string.model_keys_move_first, Icons.Default.VerticalAlignTop, enabled = index > 0, showChevron = false) { onMove(0) }
            KeyDivider()
            KeyActionRow(R.string.model_keys_move_up, Icons.Default.ArrowUpward, enabled = index > 0, showChevron = false) { onMove(index - 1) }
            KeyDivider()
            KeyActionRow(R.string.model_keys_move_down, Icons.Default.ArrowDownward, enabled = index < size - 1, showChevron = false) { onMove(index + 1) }
            KeyDivider()
            KeyActionRow(R.string.model_keys_move_last, Icons.Default.VerticalAlignBottom, enabled = index < size - 1, showChevron = false) { onMove(size - 1) }
        }
    }
}

@Composable
internal fun ApiKeyEditorDialog(
    entry: ApiKeyInfo?,
    onDismiss: () -> Unit,
    onBack: () -> Unit,
    onSave: (ApiKeyInfo) -> Unit,
) {
    var name by remember(entry?.id) { mutableStateOf(entry?.keyDisplayName().orEmpty()) }
    var replacement by remember(entry?.id) { mutableStateOf("") }
    var enabled by remember(entry?.id) { mutableStateOf(entry?.isEnabled != false) }
    val invalid = replacement.any { it == '\n' || it == '\r' }
    ModelWorkspaceDialog(
        title = stringResource(if (entry == null) R.string.add_api_key else R.string.edit_api_key),
        onDismiss = onDismiss, onBack = onBack,
    ) {
        OutlinedTextField(
            value = name, onValueChange = { name = it.take(40) }, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.model_keys_name)) }, singleLine = true, shape = RoundedCornerShape(9.dp),
        )
        if (entry != null) KeyNote(stringResource(R.string.model_keys_current, maskApiKey(entry.key)))
        OutlinedTextField(
            value = replacement, onValueChange = { replacement = it }, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(if (entry == null) R.string.model_keys_title else R.string.model_keys_replace)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation(), singleLine = true, shape = RoundedCornerShape(9.dp),
            isError = invalid,
            supportingText = {
                Text(stringResource(when {
                    invalid -> R.string.model_keys_no_linebreaks
                    entry != null -> R.string.model_keys_replace_hint
                    else -> R.string.model_keys_private_hint
                }))
            },
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.api_key_pool_enable), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(checked = enabled, onCheckedChange = { enabled = it })
        }
        KeyDialogActions(
            confirmLabel = stringResource(if (entry == null) R.string.add else R.string.save),
            onCancel = onBack, enabled = !invalid && (entry != null || replacement.isNotBlank()),
            onConfirm = { onSave(editKeyEntry(entry, replacement, name, enabled) { UUID.randomUUID().toString() }) },
        )
    }
}

@Composable
internal fun ApiKeyClearMarksDialog(onDismiss: () -> Unit, onBack: () -> Unit, onConfirm: () -> Unit) {
    ModelWorkspaceDialog(title = stringResource(R.string.api_key_pool_clear_marks), onDismiss = onDismiss, onBack = onBack) {
        KeyNote(stringResource(R.string.model_keys_clear_explanation))
        KeyDialogActions(stringResource(R.string.clear), onBack, onConfirm)
    }
}

@Composable
internal fun ApiKeyDeleteDialog(
    keys: List<ApiKeyInfo>,
    totalCount: Int,
    onDismiss: () -> Unit,
    onBack: () -> Unit,
    onConfirm: () -> Unit,
) {
    ModelWorkspaceDialog(title = stringResource(R.string.model_keys_delete_confirm), onDismiss = onDismiss, onBack = onBack) {
        val key = keys.singleOrNull()
        KeyNote(if (key != null) stringResource(R.string.model_keys_delete_one, keyTitle(key))
            else stringResource(R.string.model_keys_delete_many, keys.size))
        if (keys.size == totalCount) KeyNote(stringResource(R.string.model_keys_delete_none_left))
        KeyDialogActions(stringResource(R.string.delete), onBack, onConfirm, destructive = true)
    }
}

@Composable
internal fun ApiKeyImportDialog(
    importing: Boolean,
    onDismiss: () -> Unit,
    onBack: () -> Unit,
    onChoose: () -> Unit,
) {
    ModelWorkspaceDialog(title = stringResource(R.string.api_key_pool_import_keys), onDismiss = onDismiss, onBack = onBack) {
        KeyNote(stringResource(R.string.import_format_desc))
        if (importing) LinearProgressIndicator(Modifier.fillMaxWidth())
        KeyDialogActions(stringResource(R.string.select_txt_file), onBack, onChoose, enabled = !importing)
    }
}

@Composable
internal fun ApiKeyTransferPreview(
    keys: List<ApiKeyInfo>,
    exporting: Boolean,
    onDismiss: () -> Unit,
    onBack: () -> Unit,
    onConfirm: () -> Unit,
) {
    ModelWorkspaceDialog(
        title = stringResource(if (exporting) R.string.model_keys_export_preview else R.string.model_keys_import_preview),
        onDismiss = onDismiss, scrollable = false, onBack = onBack,
    ) {
        KeyNote(stringResource(if (exporting) R.string.model_keys_export_warning else R.string.model_keys_import_preview_hint, keys.size))
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            items(keys, key = { it.id }) { key ->
                Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Default.Key, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    KeyIdentity(key, Modifier.weight(1f))
                }
                KeyDivider()
            }
        }
        KeyDialogActions(
            if (exporting) stringResource(R.string.export_keys) else stringResource(R.string.model_keys_append, keys.size),
            onBack, onConfirm, enabled = keys.isNotEmpty(),
        )
    }
}

@Composable
internal fun KeyDialogActions(
    confirmLabel: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    enabled: Boolean = true,
    cancelEnabled: Boolean = true,
    destructive: Boolean = false,
) {
    val shape = RoundedCornerShape(9.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onCancel, modifier = Modifier.weight(0.4f), enabled = cancelEnabled, shape = shape) {
            Text(stringResource(R.string.common_cancel))
        }
        Button(
            onClick = onConfirm, modifier = Modifier.weight(0.6f), enabled = enabled, shape = shape,
            colors = if (destructive) ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError,
            ) else ButtonDefaults.buttonColors(),
        ) {
            Text(confirmLabel)
        }
    }
}

@Composable
private fun KeyActionRow(
    label: Int,
    icon: ImageVector,
    subtitle: Int? = null,
    destructive: Boolean = false,
    enabled: Boolean = true,
    showChevron: Boolean = true,
    onClick: () -> Unit,
) {
    val tint = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        destructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 46.dp).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = if (destructive || !enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, color = tint, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) KeyNote(stringResource(subtitle))
        }
        if (showChevron) Icon(Icons.Default.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
