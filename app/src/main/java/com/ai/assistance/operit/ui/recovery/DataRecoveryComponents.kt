package com.ai.assistance.operit.ui.recovery

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import com.ai.assistance.operit.ui.components.textfield.OKTextField
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R

internal val RecoveryColors = lightColorScheme(
    primary = Color(0xFF234DAC),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE7EEFF),
    onPrimaryContainer = Color(0xFF173B89),
    secondary = Color(0xFF46608F),
    secondaryContainer = Color(0xFFE7EEFF),
    onSecondaryContainer = Color(0xFF173B89),
    tertiary = Color(0xFF865422),
    background = Color(0xFFF3F5FA),
    onBackground = Color(0xFF172442),
    surface = Color.White,
    surfaceContainer = Color(0xFFF3F5FA),
    surfaceContainerLow = Color(0xFFF7F9FD),
    surfaceContainerHigh = Color(0xFFE7EDF7),
    onSurface = Color(0xFF172442),
    surfaceVariant = Color(0xFFEDF1F8),
    onSurfaceVariant = Color(0xFF495877),
    outline = Color(0xFF76839B),
    outlineVariant = Color(0xFFDCE4F2),
)

internal val RecoveryShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
)

@Composable
internal fun RecoveryHeading(busy: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(R.string.title_activity_data_recovery),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        if (!busy) {
            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primaryContainer) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Default.CheckCircle, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.data_recovery_started), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
internal fun RecoveryTabs(showDiagnostics: Boolean, onSelected: (Boolean) -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup().padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (diagnostics in listOf(false, true)) {
                val selected = diagnostics == showDiagnostics
                val shape = MaterialTheme.shapes.small
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = shape,
                    color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(selected = selected, role = Role.Tab, onClick = { onSelected(diagnostics) })
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            stringResource(if (diagnostics) R.string.data_recovery_tab_diagnostics else R.string.data_recovery_tab_backup),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RecoveryStatus(state: DataRecoveryViewModel.State, busy: Boolean) {
    val hasError = state.error != null
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        color = if (hasError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
        contentColor = if (hasError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Column(Modifier.weight(1f)) {
                Text(state.error ?: state.status ?: stringResource(R.string.backup_raw_snapshot_progress_preparing), style = MaterialTheme.typography.bodyMedium)
                state.affectedRows?.let { Text(stringResource(R.string.data_recovery_affected_rows, it), style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
}

@Composable
internal fun SnapshotExportCard(
    state: DataRecoveryViewModel.State,
    viewModel: DataRecoveryViewModel,
    busy: Boolean,
    onConfirmScope: () -> Unit,
) {
    RecoveryCard {
        RecoveryCardHeading(Icons.Default.Save, stringResource(R.string.data_recovery_create_snapshot), stringResource(R.string.data_recovery_snapshot_core_data))
        Spacer(Modifier.height(10.dp))
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium) {
            SnapshotOption(
                title = stringResource(R.string.data_recovery_include_terminal),
                description = stringResource(R.string.data_recovery_include_terminal_description),
                checked = state.includeTerminalInSnapshot,
                enabled = !busy,
                onCheckedChange = viewModel::setIncludeTerminalInSnapshot,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Default.Terminal,
            )
        }
        SnapshotOption(
            title = stringResource(R.string.data_recovery_include_logs),
            description = stringResource(R.string.data_recovery_include_logs_description),
            checked = state.includeLogsInSnapshot,
            enabled = !busy,
            onCheckedChange = viewModel::setIncludeLogsInSnapshot,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = onConfirmScope,
            enabled = !busy,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Icon(Icons.Default.Save, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.data_recovery_export_snapshot))
        }
        state.lastSnapshotPath?.let { path ->
            SelectionContainer {
                Text(path, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            }
        }
    }
}

@Composable
private fun SnapshotOption(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    Row(
        modifier = modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 58.dp).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            RecoveryHint(description)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
internal fun SnapshotRestoreCard(enabled: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Box(Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(16.dp)) {
            RecoveryCardHeading(
                Icons.Default.Restore,
                stringResource(R.string.data_recovery_import_snapshot),
                stringResource(R.string.data_recovery_snapshot_restore_hint),
                trailing = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            )
        }
    }
}

@Composable
internal fun RecoveryLaunchButton(enabled: Boolean, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, enabled = enabled, shape = MaterialTheme.shapes.small) {
        Icon(Icons.Default.RestartAlt, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.data_recovery_start_main_app))
    }
}

@Composable
internal fun RecoveryFilesCard(authority: String, expanded: Boolean, onClick: () -> Unit) {
    RecoveryDisclosure(
        icon = Icons.Default.Folder,
        title = stringResource(R.string.data_recovery_file_management),
        hint = stringResource(R.string.data_recovery_file_management_hint),
        expanded = expanded,
        onClick = onClick,
    ) {
        SelectionContainer { RecoveryHint(stringResource(R.string.data_recovery_file_management_description, authority)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecoverySqlCard(
    state: DataRecoveryViewModel.State,
    viewModel: DataRecoveryViewModel,
    expanded: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
) {
    RecoveryDisclosure(
        icon = Icons.Default.Terminal,
        title = stringResource(R.string.data_recovery_sql_executor),
        hint = stringResource(R.string.data_recovery_sql_hint),
        expanded = expanded,
        onClick = onClick,
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip({ viewModel.setSqlText(DataRecoveryViewModel.SAFE_MESSAGES_QUERY) }, { Text(stringResource(R.string.data_recovery_messages_size)) }, enabled = !busy)
            AssistChip({ viewModel.setSqlText(DataRecoveryViewModel.SAFE_VARIANTS_QUERY) }, { Text(stringResource(R.string.data_recovery_variants_size)) }, enabled = !busy)
            AssistChip({ viewModel.setSqlText(DataRecoveryViewModel.SAFE_CHATS_QUERY) }, { Text(stringResource(R.string.data_recovery_chats_fields)) }, enabled = !busy)
        }
        OKTextField(
            value = state.sqlText,
            onValueChange = viewModel::setSqlText,
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            label = { Text(stringResource(R.string.data_recovery_sql_label)) },
            minLines = 4,
            maxLines = 8,
        )
        FilledTonalButton(viewModel::runSql, enabled = !busy, shape = MaterialTheme.shapes.small) {
            Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.data_recovery_execute))
        }
        state.queryResult?.let { QueryResultTable(it) }
    }
}

@Composable
private fun QueryResultTable(result: DataRecoveryViewModel.QueryResult) {
    Text(stringResource(R.string.data_recovery_query_result, result.rows.size), style = MaterialTheme.typography.titleSmall)
    Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        SelectionContainer {
            LazyColumn(Modifier.width(164.dp * result.columns.size).heightIn(max = 320.dp)) {
                item { QueryResultRow(result.columns, header = true) }
                items(result.rows) { row ->
                    QueryResultRow(row, header = false)
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun QueryResultRow(values: List<String>, header: Boolean) {
    val color = if (header) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
    Row(Modifier.background(color).padding(vertical = 6.dp)) {
        for (value in values) {
            Text(
                value,
                modifier = Modifier.width(164.dp).padding(horizontal = 8.dp),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

@Composable
private fun RecoveryDisclosure(
    icon: ImageVector,
    title: String,
    hint: String,
    expanded: Boolean,
    onClick: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            Box(Modifier.clickable(role = Role.Button, onClick = onClick).padding(16.dp)) {
                RecoveryCardHeading(icon, title, hint, if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore)
            }
            if (expanded) {
                HorizontalDivider()
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
            }
        }
    }
}

@Composable
internal fun RecoveryCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun RecoveryCardHeading(icon: ImageVector, title: String, hint: String, trailing: ImageVector? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small) {
            Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            RecoveryHint(hint)
        }
        if (trailing != null) Icon(trailing, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RecoveryHint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SnapshotScopeSheet(
    includeTerminal: Boolean,
    includeLogs: Boolean,
    restore: DataRecoveryViewModel.PendingRestore? = null,
    onDismiss: () -> Unit,
    onChooseAnother: () -> Unit = onDismiss,
    onConfirm: () -> Unit,
) {
    val restoring = restore != null
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(if (restoring) R.string.data_recovery_import_snapshot_title else R.string.data_recovery_export_scope_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            if (restore != null) {
                restore.displayName?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                RecoveryHint(stringResource(R.string.data_recovery_import_snapshot_message))
            }
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) {
                    SnapshotScopeRow(stringResource(R.string.data_recovery_snapshot_core_data), true, restoring)
                    if (restore == null) {
                        SnapshotScopeRow(stringResource(R.string.backup_snapshot_models), true, restoring)
                    } else {
                        restore.manifest.configurationFiles?.let { paths ->
                            snapshotConfigLabels(paths).forEach { label ->
                                SnapshotScopeRow(stringResource(label), true, restoring)
                            }
                        }
                    }
                    SnapshotScopeRow(stringResource(R.string.data_recovery_snapshot_terminal_data), includeTerminal, restoring)
                    SnapshotScopeRow(stringResource(R.string.data_recovery_snapshot_log_data), includeLogs, restoring)
                }
            }
            if (!restoring && includeTerminal) RecoveryHint(stringResource(R.string.data_recovery_export_stops_terminal))
            if (restore != null && includeTerminal && !restore.manifest.hasTerminalArchive) {
                RecoveryHint(stringResource(R.string.data_recovery_legacy_terminal_warning))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.data_recovery_cancel_action)) }
                if (restoring) TextButton(onClick = onChooseAnother) { Text(stringResource(R.string.data_recovery_choose_another_snapshot)) }
                Button(
                    onClick = onConfirm,
                    shape = MaterialTheme.shapes.small,
                    colors = if (restoring) ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ) else ButtonDefaults.buttonColors(),
                ) {
                    Text(stringResource(if (restoring) R.string.data_recovery_import_action else R.string.data_recovery_export_snapshot))
                }
            }
        }
    }
}

@Composable
private fun SnapshotScopeRow(label: String, included: Boolean, restoring: Boolean) {
    val value = if (restoring) {
        if (included) R.string.data_recovery_scope_replace else R.string.data_recovery_scope_keep
    } else {
        if (included) R.string.data_recovery_scope_included else R.string.data_recovery_scope_excluded
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(value), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}
