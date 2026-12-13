package com.ai.assistance.operit.ui.recovery

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.recovery.PreferencesHealthManager
import com.ai.assistance.operit.data.recovery.RoomDatabaseHealthManager

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecoveryHealthCard(
    state: DataRecoveryViewModel.State,
    viewModel: DataRecoveryViewModel,
    busy: Boolean,
    launchMain: () -> Unit,
) {
    val configuration = state.configurationHealthReport
    val database = state.databaseHealthReport
    val canRepair = configuration?.canRepair == true || database?.canRepair == true
    val upgradeFrom = database?.takeIf { it.canRunRoomMigrations }?.databaseVersion
    var confirmRepair by rememberSaveable { mutableStateOf(false) }
    var confirmUpgrade by rememberSaveable { mutableStateOf(false) }

    RecoveryCard {
        RecoveryCardHeading(
            Icons.Default.Storage,
            stringResource(R.string.data_recovery_database_health_section),
            stringResource(R.string.data_recovery_database_health_description),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = viewModel::inspectStorage, enabled = !busy) {
                Text(stringResource(R.string.data_recovery_database_check_action))
            }
            OutlinedButton(onClick = viewModel::stopMainProcess, enabled = !busy) {
                Text(stringResource(R.string.data_recovery_stop_main_process_action))
            }
            if (upgradeFrom != null) {
                OutlinedButton(onClick = { confirmUpgrade = true }, enabled = !busy) {
                    Text(stringResource(R.string.data_recovery_database_upgrade_action))
                }
            }
            if (canRepair) {
                Button(onClick = { confirmRepair = true }, enabled = !busy) {
                    Text(stringResource(R.string.data_recovery_database_repair_action))
                }
            }
        }
        if (configuration != null || database != null) {
            RecoveryHealthReport(configuration, database)
        }
        if (canRepair || upgradeFrom != null) {
            Text(stringResource(R.string.data_recovery_database_repair_plan), style = MaterialTheme.typography.labelLarge)
            if (configuration?.canRepair == true) {
                Text(
                    stringResource(R.string.data_recovery_configuration_repair_reset_files, configuration.repairableFileNames.size),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            val actions = database?.repairActions.orEmpty().toMutableSet()
            if (upgradeFrom != null) actions.add(RoomDatabaseHealthManager.RepairAction.RUN_ROOM_MIGRATIONS)
            for (action in actions) {
                Text(
                    stringResource(
                        when (action) {
                            RoomDatabaseHealthManager.RepairAction.REBUILD_INDEXES -> R.string.data_recovery_database_repair_rebuild_indexes
                            RoomDatabaseHealthManager.RepairAction.RUN_ROOM_MIGRATIONS -> R.string.data_recovery_database_repair_run_migrations
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        state.lastConfigurationRepairArchivePath?.let { path ->
            RecoveryArchivePath(stringResource(R.string.data_recovery_configuration_repair_archive), path)
        }
        state.lastDatabaseRepairArchivePath?.let { path ->
            RecoveryArchivePath(stringResource(R.string.data_recovery_database_repair_archive), path)
        }
        if (state.healthRepairCompleted || state.databaseUpgradeCompleted) {
            RecoveryLaunchButton(enabled = !busy, onClick = launchMain)
        }
    }

    if (confirmRepair && canRepair) {
        RecoveryHealthConfirmation(
            title = stringResource(R.string.data_recovery_database_repair_confirm_title),
            message = stringResource(R.string.data_recovery_database_repair_confirm_message),
            action = stringResource(R.string.data_recovery_database_repair_confirm_action),
            onDismiss = { confirmRepair = false },
            onConfirm = viewModel::repairStorage,
        )
    }
    if (confirmUpgrade && upgradeFrom != null) {
        RecoveryHealthConfirmation(
            title = stringResource(R.string.data_recovery_database_upgrade_confirm_title),
            message = stringResource(R.string.data_recovery_database_upgrade_confirm_message, upgradeFrom, AppDatabase.DATABASE_VERSION),
            action = stringResource(R.string.data_recovery_database_upgrade_confirm_action),
            onDismiss = { confirmUpgrade = false },
            onConfirm = viewModel::migrateDatabase,
        )
    }
}

@Composable
private fun RecoveryHealthConfirmation(
    title: String,
    message: String,
    action: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(action) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.data_recovery_cancel_action)) }
        },
    )
}

@Composable
private fun RecoveryHealthReport(
    configuration: PreferencesHealthManager.Report?,
    database: RoomDatabaseHealthManager.Report?,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val requiresManualRecovery = configuration?.status == PreferencesHealthManager.Status.MANUAL_RECOVERY_REQUIRED ||
        database?.status == RoomDatabaseHealthManager.Status.MANUAL_RECOVERY_REQUIRED
    val needsRepair = configuration?.status == PreferencesHealthManager.Status.NEEDS_REPAIR ||
        database?.status == RoomDatabaseHealthManager.Status.NEEDS_REPAIR
    val checkIncomplete = configuration?.status == PreferencesHealthManager.Status.CHECK_INCOMPLETE ||
        database?.status == RoomDatabaseHealthManager.Status.CHECK_INCOMPLETE
    val colors = MaterialTheme.colorScheme
    val summaryColor = when {
        requiresManualRecovery -> colors.error
        checkIncomplete || needsRepair -> colors.tertiary
        else -> colors.primary
    }
    val summary = when {
        requiresManualRecovery -> R.string.data_recovery_database_summary_manual
        checkIncomplete -> R.string.data_recovery_database_summary_incomplete
        needsRepair -> R.string.data_recovery_database_summary_repairable
        configuration == null -> R.string.data_recovery_database_details
        else -> R.string.data_recovery_database_summary_healthy
    }
    val configurationChecks = configuration?.checks.orEmpty()
    val databaseChecks = database?.checks.orEmpty()
    val passed = configurationChecks.count { it.status == PreferencesHealthManager.ItemStatus.PASS } +
        databaseChecks.count { it.status == RoomDatabaseHealthManager.ItemStatus.PASS }
    val firstProblem = configurationChecks.firstOrNull { it.status == PreferencesHealthManager.ItemStatus.FAILURE }?.detail
        ?: databaseChecks.firstOrNull { it.status == RoomDatabaseHealthManager.ItemStatus.FAILURE }?.detail
        ?: configurationChecks.firstOrNull { it.status == PreferencesHealthManager.ItemStatus.WARNING }?.detail
        ?: databaseChecks.firstOrNull { it.status == RoomDatabaseHealthManager.ItemStatus.WARNING }?.detail

    Surface(color = summaryColor.copy(alpha = 0.08f), shape = MaterialTheme.shapes.small) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(summary), color = summaryColor, style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(R.string.data_recovery_database_checks_passed, passed, configurationChecks.size + databaseChecks.size),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (firstProblem != null) {
                        Text(
                            stringResource(R.string.data_recovery_database_problem_summary, firstProblem),
                            color = summaryColor,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
            }
            if (expanded) {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (configuration != null) {
                        Text(stringResource(R.string.data_recovery_configuration_details), style = MaterialTheme.typography.labelLarge)
                        for (item in configurationChecks) {
                            val color = when (item.status) {
                                PreferencesHealthManager.ItemStatus.PASS -> colors.primary
                                PreferencesHealthManager.ItemStatus.WARNING -> colors.tertiary
                                PreferencesHealthManager.ItemStatus.FAILURE -> colors.error
                            }
                            RecoveryHealthDetail(item.title, item.detail, color)
                        }
                    }
                    if (database != null) {
                        RecoveryArchivePath(stringResource(R.string.data_recovery_database_details), database.databasePath)
                        for (item in databaseChecks) {
                            val color = when (item.status) {
                                RoomDatabaseHealthManager.ItemStatus.PASS -> colors.primary
                                RoomDatabaseHealthManager.ItemStatus.WARNING -> colors.tertiary
                                RoomDatabaseHealthManager.ItemStatus.FAILURE -> colors.error
                            }
                            RecoveryHealthDetail(item.title, item.detail, color)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecoveryHealthDetail(title: String, detail: String, color: Color) {
    Surface(color = color.copy(alpha = 0.08f), shape = MaterialTheme.shapes.small) {
        Column(Modifier.fillMaxWidth().padding(8.dp)) {
            Text(title, color = color, style = MaterialTheme.typography.labelLarge)
            SelectionContainer { Text(detail, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun RecoveryArchivePath(label: String, path: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        SelectionContainer {
            Text(path, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
        }
    }
}
