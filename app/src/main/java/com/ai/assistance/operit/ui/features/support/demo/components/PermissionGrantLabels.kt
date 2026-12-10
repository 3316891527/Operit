package com.ai.assistance.operit.ui.features.support.demo.components

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Store
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.permissions.AndroidPermissionLevel
import com.ai.assistance.operit.core.tools.permissions.PermissionCapabilities
import com.ai.assistance.operit.ui.features.support.demo.permissions.systemPermission
import com.ai.assistance.operit.ui.features.support.demo.presentation.BasicPermission
import com.ai.assistance.operit.ui.features.support.demo.presentation.PermissionAbility
import com.ai.assistance.operit.ui.features.support.demo.presentation.PermissionService
import com.ai.assistance.operit.ui.features.support.demo.state.PermissionGrantState

internal enum class BadgeTone { NEUTRAL, READY, PENDING, SELECTED }

internal data class PermissionBadge(@StringRes val label: Int, val tone: BadgeTone = BadgeTone.NEUTRAL)

internal val PendingPermissionBadge = PermissionBadge(R.string.status_not_granted, BadgeTone.PENDING)
internal val GrantedPermissionBadge = PermissionBadge(R.string.status_granted, BadgeTone.READY)
internal val ReadyPermissionBadge = PermissionBadge(R.string.permission_grant_ready, BadgeTone.READY)
internal val CheckingPermissionBadge = PermissionBadge(R.string.permission_grant_checking)
internal val UnavailablePermissionBadge = PermissionBadge(R.string.permission_grant_unknown)

private fun pendingRead(failed: Boolean): PermissionBadge =
    if (failed) UnavailablePermissionBadge else CheckingPermissionBadge

@StringRes
internal fun AndroidPermissionLevel.modeLabel(): Int = when (this) {
    AndroidPermissionLevel.STANDARD -> R.string.permission_grant_mode_standard
    AndroidPermissionLevel.ADMIN -> R.string.permission_grant_mode_admin
    AndroidPermissionLevel.ROOT -> R.string.permission_grant_mode_root
}

@StringRes
internal fun AndroidPermissionLevel.modeDescription(): Int = when (this) {
    AndroidPermissionLevel.STANDARD -> R.string.permission_grant_standard_active
    AndroidPermissionLevel.ADMIN -> R.string.permission_grant_admin_description
    AndroidPermissionLevel.ROOT -> R.string.permission_grant_root_description
}

@StringRes
internal fun PermissionService.title(): Int = when (this) {
    PermissionService.ACCESSIBILITY -> R.string.accessibility_service
    PermissionService.SHIZUKU -> R.string.permission_grant_shizuku
    PermissionService.ROOT -> R.string.root_access_permission
}

internal fun PermissionService.badge(state: PermissionGrantState): PermissionBadge {
    val device = state.device
    return when (this) {
        PermissionService.ACCESSIBILITY -> when {
            device == null -> pendingRead(state.refreshFailed)
            !device.accessibilityInstalled -> PermissionBadge(R.string.status_not_installed, BadgeTone.PENDING)
            !device.accessibilityEnabled -> PermissionBadge(R.string.permission_grant_not_enabled, BadgeTone.PENDING)
            else -> GrantedPermissionBadge
        }
        PermissionService.SHIZUKU -> when {
            device == null -> pendingRead(state.refreshFailed)
            !device.shizukuInstalled -> PermissionBadge(R.string.status_not_installed, BadgeTone.PENDING)
            !device.shizukuRunning -> PermissionBadge(R.string.status_not_running, BadgeTone.PENDING)
            !device.shizukuGranted -> PendingPermissionBadge
            else -> GrantedPermissionBadge
        }
        PermissionService.ROOT -> when {
            state.root == null -> pendingRead(state.rootCheckFailed)
            state.root.granted -> GrantedPermissionBadge
            !state.root.rooted -> PermissionBadge(R.string.permission_grant_not_rooted, BadgeTone.PENDING)
            else -> PendingPermissionBadge
        }
    }
}

@Composable
internal fun PermissionServiceIcon(service: PermissionService, size: Dp = 40.dp) {
    when (service) {
        PermissionService.ACCESSIBILITY -> PermissionIconTile(size = size) {
            Icon(painterResource(R.drawable.ic_permission_accessibility), null, Modifier.size(26.dp))
        }
        PermissionService.SHIZUKU -> Image(
            painterResource(R.drawable.ic_permission_shizuku),
            contentDescription = null,
            modifier = Modifier.size(size),
        )
        PermissionService.ROOT -> PermissionImageVector(Icons.Default.Key, size)
    }
}

@Composable
internal fun PermissionIconTile(size: Dp = 32.dp, icon: @Composable () -> Unit) {
    Box(
        Modifier.size(size).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(9.dp)),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onPrimaryContainer,
            content = icon,
        )
    }
}

@Composable
internal fun PermissionImageVector(vector: ImageVector, size: Dp = 32.dp) {
    PermissionIconTile(size) { Icon(vector, null, Modifier.size(if (size > 32.dp) 24.dp else 19.dp)) }
}

@StringRes
internal fun BasicPermission.title(): Int = when (this) {
    BasicPermission.STORAGE -> R.string.storage_permission
    BasicPermission.OVERLAY -> R.string.overlay_permission
    BasicPermission.BATTERY -> R.string.battery_optimization
    BasicPermission.NOTIFICATIONS -> R.string.system_permission_notifications
    BasicPermission.APP_LIST -> R.string.system_permission_app_list
    BasicPermission.USAGE_ACCESS -> R.string.system_permission_usage_access
    BasicPermission.WRITE_SETTINGS -> R.string.system_permission_write_settings
    BasicPermission.LOCATION -> R.string.location_permission
    BasicPermission.TERMINAL -> R.string.operit_terminal
}

internal fun BasicPermission.icon(): ImageVector = when (this) {
    BasicPermission.STORAGE -> Icons.Outlined.Folder
    BasicPermission.OVERLAY -> Icons.Default.PictureInPicture
    BasicPermission.BATTERY -> Icons.Default.Bolt
    BasicPermission.NOTIFICATIONS -> Icons.Default.Notifications
    BasicPermission.APP_LIST -> Icons.Default.Apps
    BasicPermission.USAGE_ACCESS -> Icons.Default.DesktopWindows
    BasicPermission.WRITE_SETTINGS -> Icons.Default.Settings
    BasicPermission.LOCATION -> Icons.Default.LocationOn
    BasicPermission.TERMINAL -> Icons.Outlined.Terminal
}

internal fun BasicPermission.badge(state: PermissionGrantState): PermissionBadge {
    if (this == BasicPermission.TERMINAL) {
        return when (state.terminal?.ready) {
            true -> ReadyPermissionBadge
            false -> PermissionBadge(R.string.permission_grant_setup_required, BadgeTone.PENDING)
            null -> pendingRead(state.terminalCheckFailed)
        }
    }
    val device = state.device ?: return pendingRead(state.refreshFailed)
    val granted = when (this) {
        BasicPermission.STORAGE -> device.storage
        BasicPermission.OVERLAY -> device.overlay
        BasicPermission.BATTERY -> device.battery
        BasicPermission.LOCATION -> device.location
        else -> device.system.isAvailable(checkNotNull(systemPermission()))
    }
    return if (granted) GrantedPermissionBadge else PendingPermissionBadge
}

@Composable
internal fun PermissionAbility.title(): String = when (this) {
    PermissionAbility.SCREEN_INPUT -> stringResource(R.string.feature_screen_auto_click)
    PermissionAbility.ANDROID_DATA -> "Android/data"
    PermissionAbility.SYSTEM_GRANTS -> stringResource(R.string.feature_system_permission_modification)
    PermissionAbility.APP_DATA -> "data/data"
    PermissionAbility.OVERLAY -> stringResource(R.string.feature_overlay_window)
    PermissionAbility.FILES -> stringResource(R.string.feature_file_operations)
    PermissionAbility.TERMINAL -> stringResource(R.string.feature_termux_support)
    PermissionAbility.VIRTUAL_SCREEN -> stringResource(R.string.feature_run_js)
    PermissionAbility.MCP_MARKET -> stringResource(R.string.permission_grant_mcp_market)
}

@StringRes
internal fun PermissionAbility.description(): Int = when (this) {
    PermissionAbility.SCREEN_INPUT -> R.string.permission_grant_screen_input_description
    PermissionAbility.ANDROID_DATA -> R.string.permission_grant_android_data_description
    PermissionAbility.SYSTEM_GRANTS -> R.string.permission_grant_system_grants_description
    PermissionAbility.APP_DATA -> R.string.permission_grant_app_data_description
    PermissionAbility.OVERLAY -> R.string.permission_grant_overlay_description
    PermissionAbility.FILES -> R.string.permission_grant_files_description
    PermissionAbility.TERMINAL -> R.string.permission_grant_terminal_ability_description
    PermissionAbility.VIRTUAL_SCREEN -> R.string.permission_grant_virtual_screen_description
    PermissionAbility.MCP_MARKET -> R.string.permission_grant_mcp_market_description
}

@StringRes
internal fun BasicPermission.description(): Int = when (this) {
    BasicPermission.STORAGE -> R.string.permission_grant_storage_description
    BasicPermission.OVERLAY -> R.string.permission_grant_overlay_description
    BasicPermission.BATTERY -> R.string.permission_grant_battery_description
    BasicPermission.NOTIFICATIONS -> R.string.permission_grant_notifications_description
    BasicPermission.APP_LIST -> R.string.permission_grant_app_list_description
    BasicPermission.USAGE_ACCESS -> R.string.permission_grant_usage_access_description
    BasicPermission.WRITE_SETTINGS -> R.string.permission_grant_write_settings_description
    BasicPermission.LOCATION -> R.string.permission_grant_location_description
    BasicPermission.TERMINAL -> R.string.permission_grant_terminal_description
}

internal fun PermissionAbility.icon(): ImageVector = when (this) {
    PermissionAbility.SCREEN_INPUT -> Icons.Default.TouchApp
    PermissionAbility.ANDROID_DATA, PermissionAbility.FILES -> Icons.Outlined.Folder
    PermissionAbility.SYSTEM_GRANTS -> Icons.Default.Settings
    PermissionAbility.APP_DATA -> Icons.Default.Lock
    PermissionAbility.OVERLAY -> Icons.Default.PictureInPicture
    PermissionAbility.TERMINAL -> Icons.Outlined.Terminal
    PermissionAbility.VIRTUAL_SCREEN -> Icons.Default.DesktopWindows
    PermissionAbility.MCP_MARKET -> Icons.Default.Store
}

internal fun PermissionAbility.badge(
    capabilities: PermissionCapabilities,
    state: PermissionGrantState,
): PermissionBadge = when {
    isReady(capabilities, state.device?.overlay == true) -> ReadyPermissionBadge
    this == PermissionAbility.OVERLAY -> if (state.device == null) pendingRead(state.refreshFailed) else PendingPermissionBadge
    this == PermissionAbility.APP_DATA -> {
        if (capabilities.mode == AndroidPermissionLevel.ROOT && state.root == null) {
            pendingRead(state.rootCheckFailed)
        } else {
            PermissionBadge(R.string.permission_grant_root_required)
        }
    }
    capabilities.mode == AndroidPermissionLevel.STANDARD -> PermissionBadge(R.string.permission_grant_mode_required)
    state.device == null -> pendingRead(state.refreshFailed)
    capabilities.mode == AndroidPermissionLevel.ROOT && state.root == null -> pendingRead(state.rootCheckFailed)
    else -> PermissionBadge(R.string.permission_grant_setup_required, BadgeTone.PENDING)
}

internal val BasicPermissionsIcon: ImageVector get() = Icons.Default.Tune
