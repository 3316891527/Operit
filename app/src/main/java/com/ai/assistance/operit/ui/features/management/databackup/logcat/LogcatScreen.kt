package com.ai.assistance.operit.ui.features.management.databackup.logcat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.management.databackup.components.*
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogcatScreen(navController: NavController? = null, onRecording: (Boolean) -> Unit = {}, header: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    val viewModel: LogcatViewModel = viewModel(factory = LogcatViewModel.Factory(context))
    val isSaving by viewModel.isSaving.collectAsState()
    val saveResult by viewModel.saveResult.collectAsState()
    val exportOptions by viewModel.exportOptions.collectAsState()
    val logWritingEnabled by viewModel.logWritingEnabled.collectAsState()

    LaunchedEffect(logWritingEnabled) { onRecording(logWritingEnabled) }
    var showPreview by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    val filterCount = listOf(exportOptions.excludeDebug, exportOptions.excludeSystem, exportOptions.errorContextOnly, exportOptions.hideSensitive, exportOptions.stripTimestamp).count { it }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        header()
        BackupHeading(stringResource(R.string.data_backup_tab_logs)) {
            Button(onClick = viewModel::saveLogsToFile, enabled = !isSaving, shape = RoundedCornerShape(9.dp)) {
                if (isSaving) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Save, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.data_backup_export_logs))
            }
        }
        DataBackupCard {
            Column(Modifier.padding(14.dp)) {
                LogExportFilterToggle(
                    title = stringResource(R.string.logcat_write_enabled),
                    subtitle = stringResource(R.string.logcat_write_enabled_description),
                    checked = logWritingEnabled, enabled = true,
                    onCheckedChange = viewModel::setLogWritingEnabled,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BackupCaption(stringResource(R.string.data_backup_log_format), Modifier.weight(1f))
            TextButton(onClick = { showClearConfirm = true }, enabled = !isSaving,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(stringResource(R.string.data_backup_clear_logs))
            }
        }
        saveResult?.let { BackupCaption(it) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackupCaption(stringResource(R.string.data_backup_log_filters), Modifier.weight(1f))
            TextButton(enabled = !isSaving && filterCount > 0,
                onClick = { viewModel.updateExportOptions { LogExportOptions() } }) {
                Text(stringResource(R.string.bw_reset))
            }
        }
        BackupRule()
        LogExportFilterToggle(
            title = stringResource(R.string.logcat_filter_exclude_debug),
            subtitle = stringResource(R.string.logcat_filter_exclude_debug_desc),
            checked = exportOptions.excludeDebug,
            enabled = !isSaving,
            onCheckedChange = { checked ->
                viewModel.updateExportOptions { it.copy(excludeDebug = checked) }
            }
        )
        BackupRule()
        LogExportFilterToggle(
            title = stringResource(R.string.logcat_filter_exclude_system),
            subtitle = stringResource(R.string.logcat_filter_exclude_system_desc),
            checked = exportOptions.excludeSystem,
            enabled = !isSaving,
            onCheckedChange = { checked ->
                viewModel.updateExportOptions { it.copy(excludeSystem = checked) }
            }
        )
        BackupRule()
        LogExportFilterToggle(
            title = stringResource(R.string.logcat_filter_error_context),
            subtitle = stringResource(R.string.logcat_filter_error_context_desc),
            checked = exportOptions.errorContextOnly,
            enabled = !isSaving,
            onCheckedChange = { checked ->
                viewModel.updateExportOptions { it.copy(errorContextOnly = checked) }
            }
        )
        BackupRule()
        LogExportFilterToggle(
            title = stringResource(R.string.logcat_filter_hide_sensitive),
            subtitle = stringResource(R.string.logcat_filter_hide_sensitive_desc),
            checked = exportOptions.hideSensitive,
            enabled = !isSaving,
            onCheckedChange = { checked ->
                viewModel.updateExportOptions { it.copy(hideSensitive = checked) }
            }
        )
        BackupRule()
        LogExportFilterToggle(
            title = stringResource(R.string.logcat_filter_strip_timestamp),
            subtitle = stringResource(R.string.logcat_filter_strip_timestamp_desc),
            checked = exportOptions.stripTimestamp,
            enabled = !isSaving,
            onCheckedChange = { checked ->
                viewModel.updateExportOptions { it.copy(stripTimestamp = checked) }
            }
        )
        BackupCaption(stringResource(R.string.logcat_export_filters_subtitle))
        BackupRule()
        WorkspaceLink(stringResource(R.string.bw_preview), Icons.Default.Description,
            subtitle = stringResource(R.string.data_backup_filters_count, filterCount)) { showPreview = true }
        BackupRule()
        BackupCaption(stringResource(R.string.data_backup_log_directory))
    }
    if (showPreview) {
        var preview by remember(exportOptions) { mutableStateOf<String?>(null) }
        LaunchedEffect(exportOptions) {
            preview = try {
                LogcatExportHelper.preview(context, exportOptions)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                context.getString(R.string.bw_preview_error)
            }
        }
        DataBackupDialog(onDismissRequest = { showPreview = false }, title = { Text(stringResource(R.string.bw_preview)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    BackupCaption(stringResource(R.string.bw_preview_hint))
                    val body = preview
                    if (body == null) CircularProgressIndicator(Modifier.size(20.dp))
                    else Text(body, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            }, confirmButton = { TextButton(onClick = { showPreview = false }) { Text(stringResource(R.string.data_backup_done)) } })
    }
    if (showClearConfirm) {
        DataBackupDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.data_backup_clear_logs)) },
            text = { Text(stringResource(R.string.data_backup_clear_logs_confirm)) },
            dismissButton = { TextButton(onClick = { showClearConfirm = false }) { Text(stringResource(R.string.cancel)) } },
            confirmButton = {
                Button(onClick = { showClearConfirm = false; viewModel.clearLogs() }, enabled = !isSaving, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.data_backup_clear_logs)) }
            },
        )
    }
}

@Composable
private fun LogExportFilterToggle(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange
        )
    }
}
