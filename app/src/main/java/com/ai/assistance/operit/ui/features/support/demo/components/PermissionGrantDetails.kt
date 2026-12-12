package com.ai.assistance.operit.ui.features.support.demo.components

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.permissions.AndroidPermissionLevel
import com.ai.assistance.operit.ui.features.support.demo.permissions.openBasicPermissionSettings
import com.ai.assistance.operit.ui.features.support.demo.presentation.BasicPermission
import com.ai.assistance.operit.ui.features.support.demo.presentation.PermissionAbility
import com.ai.assistance.operit.ui.features.support.demo.presentation.PermissionSheet
import com.ai.assistance.operit.ui.features.support.demo.state.PermissionGrantState
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PermissionDetailSheet(
    sheet: PermissionSheet,
    currentMode: AndroidPermissionLevel,
    state: PermissionGrantState,
    onOpen: (PermissionSheet) -> Unit,
    onDismiss: () -> Unit,
    onApply: (AndroidPermissionLevel) -> Unit,
    onRequestShizuku: () -> Unit,
    onRequestRoot: () -> Unit,
    onRequestDirectory: () -> Unit,
    onRequestLocation: () -> Unit,
    onOpenTerminalSetup: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = colors.surface,
        contentColor = colors.onSurface,
    ) {
        key(sheet) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 18.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val capabilities = state.capabilities(currentMode)
                val title = when (sheet) {
                    PermissionSheet.Mode -> stringResource(R.string.permission_grant_switch_mode)
                    is PermissionSheet.Service -> stringResource(sheet.service.title())
                    is PermissionSheet.Ability -> sheet.ability.title()
                    is PermissionSheet.Basic -> stringResource(sheet.permission.title())
                }
                val badge = when (sheet) {
                    PermissionSheet.Mode -> null
                    is PermissionSheet.Service -> sheet.service.badge(state)
                    is PermissionSheet.Ability -> sheet.ability.badge(capabilities, state)
                    is PermissionSheet.Basic -> sheet.permission.badge(state)
                }
                PermissionSheetHeader(title, badge, onDismiss) {
                    when (sheet) {
                        PermissionSheet.Mode -> PermissionImageVector(BasicPermissionsIcon, 40.dp)
                        is PermissionSheet.Service -> PermissionServiceIcon(sheet.service)
                        is PermissionSheet.Ability -> PermissionImageVector(sheet.ability.icon(), 40.dp)
                        is PermissionSheet.Basic -> PermissionImageVector(sheet.permission.icon(), 40.dp)
                    }
                }
                when (sheet) {
                    PermissionSheet.Mode -> PermissionModeDetails(currentMode, state, onApply)
                    is PermissionSheet.Service -> PermissionServiceDetails(
                        service = sheet.service,
                        state = state,
                        onRequestShizuku = onRequestShizuku,
                        onRequestRoot = onRequestRoot,
                    )
                    is PermissionSheet.Ability -> {
                        PermissionDetailCopy(stringResource(sheet.ability.description()))
                        val targets = sheet.ability.setupTargets(capabilities)
                        if (sheet.ability == PermissionAbility.ANDROID_DATA) {
                            PermissionSheetAction(stringResource(R.string.permission_tree_title), primary = false) {
                                onOpen(PermissionSheet.Basic(BasicPermission.DIRECTORY))
                            }
                        }
                        targets.forEachIndexed { index, target ->
                            val label = when (target) {
                                PermissionSheet.Mode -> stringResource(R.string.permission_grant_switch_mode)
                                is PermissionSheet.Service -> stringResource(
                                    R.string.permission_grant_view_service, stringResource(target.service.title()),
                                )
                                is PermissionSheet.Basic -> stringResource(
                                    R.string.permission_grant_view_service, stringResource(target.permission.title()),
                                )
                                is PermissionSheet.Ability -> target.ability.title()
                            }
                            PermissionSheetAction(label, primary = index == 0) { onOpen(target) }
                        }
                    }
                    is PermissionSheet.Basic -> PermissionBasicDetails(
                        permission = sheet.permission,
                        state = state,
                        onRequestDirectory = onRequestDirectory,
                        onRequestLocation = onRequestLocation,
                        onOpenTerminalSetup = onOpenTerminalSetup,
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionSheetHeader(title: String, badge: PermissionBadge?, onDismiss: () -> Unit, icon: @Composable () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                title,
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            if (badge != null) PermissionStatusBadge(badge)
        }
        IconButton(onClick = onDismiss) {
            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close))
        }
    }
}

@Composable
private fun PermissionModeDetails(
    currentMode: AndroidPermissionLevel,
    state: PermissionGrantState,
    onApply: (AndroidPermissionLevel) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var preview by rememberSaveable { mutableStateOf(currentMode) }
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AndroidPermissionLevel.entries.forEach { option ->
            val selected = option == preview
            val shape = RoundedCornerShape(14.dp)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = shape,
                color = if (selected) colors.primaryContainer else colors.surface,
                contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
                border = BorderStroke(1.dp, if (selected) colors.primary else colors.outlineVariant),
            ) {
                Row(
                    modifier = Modifier.selectable(
                        selected = selected,
                        enabled = !state.applyingMode,
                        role = Role.RadioButton,
                        onClick = { preview = option },
                    ).padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected, onClick = null)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(option.modeLabel()), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(option.modeDescription()), style = MaterialTheme.typography.bodySmall)
                    }
                    if (option == currentMode) {
                        PermissionStatusBadge(PermissionBadge(R.string.permission_grant_current, BadgeTone.SELECTED))
                    }
                }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(
                R.string.permission_grant_mode_preview,
                state.readyAbilityCount(state.capabilities(preview)),
                PermissionAbility.entries.size,
            ),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
        when {
            preview == AndroidPermissionLevel.ROOT && state.root?.rooted == false ->
                PermissionDetailCopy(stringResource(R.string.permission_grant_not_rooted))
            preview == AndroidPermissionLevel.ROOT && state.root?.granted == false ->
                PermissionDetailCopy(stringResource(R.string.permission_grant_root_required))
        }
    }
    PermissionSheetAction(
        label = stringResource(R.string.permission_grant_apply_mode),
        enabled = preview != currentMode && !state.applyingMode,
        onClick = { onApply(preview) },
    )
}

@Composable
private fun PermissionBasicDetails(
    permission: BasicPermission,
    state: PermissionGrantState,
    onRequestDirectory: () -> Unit,
    onRequestLocation: () -> Unit,
    onOpenTerminalSetup: () -> Unit,
) {
    val context = LocalContext.current
    PermissionDetailCopy(stringResource(permission.description()))
    if (permission == BasicPermission.DIRECTORY) {
        state.device?.readableTrees?.forEach { name -> PermissionDetailCopy(name) }
        PermissionSheetAction(stringResource(R.string.permission_tree_choose), onClick = onRequestDirectory)
        return
    }
    val path = permission.settingsPath()
    if (path != null) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.permission_grant_settings_path), style = MaterialTheme.typography.labelLarge)
                PermissionDetailCopy(stringResource(path))
            }
        }
    }
    if (permission == BasicPermission.TERMINAL) {
        state.terminal?.let { terminal ->
            PermissionDetailCopy(
                stringResource(R.string.permission_grant_environment_summary,
                    stringResource(if (terminal.pnpm) R.string.permission_grant_ready else R.string.status_not_installed),
                    stringResource(if (terminal.pythonWithPip) R.string.permission_grant_ready else R.string.status_not_installed),
                ),
            )
        }
        PermissionSheetAction(stringResource(R.string.permission_grant_terminal_settings), onClick = onOpenTerminalSetup)
        return
    }
    val canRequestLocation = permission == BasicPermission.LOCATION && state.device?.location == false
    if (canRequestLocation) {
        PermissionSheetAction(stringResource(R.string.permission_grant_request_location), onClick = onRequestLocation)
    }
    val settingsLabel = if (permission == BasicPermission.APP_LIST) {
        R.string.permission_grant_view_app_list
    } else R.string.open_settings
    PermissionSheetAction(stringResource(settingsLabel), primary = !canRequestLocation) {
        openBasicPermissionSettings(context, permission, batteryExempt = state.device?.battery == true)
    }
}

@StringRes
private fun BasicPermission.settingsPath(): Int? = when (this) {
    BasicPermission.STORAGE -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        R.string.permission_grant_storage_path
    } else R.string.permission_grant_storage_legacy_path
    BasicPermission.OVERLAY -> R.string.permission_grant_overlay_path
    BasicPermission.BATTERY -> R.string.permission_grant_battery_path
    BasicPermission.NOTIFICATIONS -> R.string.permission_grant_notifications_path
    BasicPermission.APP_LIST -> R.string.permission_grant_app_list_path
    BasicPermission.USAGE_ACCESS -> R.string.permission_grant_usage_access_path
    BasicPermission.WRITE_SETTINGS -> R.string.permission_grant_write_settings_path
    BasicPermission.LOCATION -> R.string.permission_grant_location_path
    BasicPermission.DIRECTORY, BasicPermission.TERMINAL -> null
}

@Composable
internal fun PermissionDetailCopy(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun PermissionSheetAction(label: String, primary: Boolean = true, enabled: Boolean = true, onClick: () -> Unit) {
    if (primary) {
        Button(onClick = onClick, modifier = Modifier.fillMaxWidth(), enabled = enabled) { Text(label) }
    } else {
        OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth(), enabled = enabled) { Text(label) }
    }
}
