package com.ai.assistance.operit.ui.features.support.demo.presentation

import com.ai.assistance.operit.core.tools.permissions.AndroidPermissionLevel
import com.ai.assistance.operit.core.tools.permissions.PermissionCapabilities

internal enum class PermissionService { ACCESSIBILITY, SHIZUKU, ROOT }

internal fun visiblePermissionServices(mode: AndroidPermissionLevel): List<PermissionService> =
    when (mode) {
        AndroidPermissionLevel.STANDARD, AndroidPermissionLevel.ADMIN ->
            listOf(PermissionService.ACCESSIBILITY, PermissionService.SHIZUKU)
        AndroidPermissionLevel.ROOT -> listOf(PermissionService.ROOT)
    }

internal enum class PermissionAbility(val needsEnhancedMode: Boolean = false) {
    SCREEN_INPUT(true),
    ANDROID_DATA(true),
    SYSTEM_GRANTS(true),
    APP_DATA(true),
    OVERLAY,
    FILES,
    TERMINAL,
    VIRTUAL_SCREEN,
    MCP_MARKET;

    fun isReady(capabilities: PermissionCapabilities, overlayGranted: Boolean): Boolean = when (this) {
        SCREEN_INPUT -> capabilities.canUseAccessibility || capabilities.hasPrivilegedShell
        ANDROID_DATA, SYSTEM_GRANTS -> capabilities.hasPrivilegedShell
        APP_DATA -> capabilities.canUseRoot
        OVERLAY -> overlayGranted
        FILES, TERMINAL, VIRTUAL_SCREEN, MCP_MARKET -> true
    }

    fun setupTargets(capabilities: PermissionCapabilities, overlayGranted: Boolean): List<PermissionSheet> = when {
        this == OVERLAY -> listOf(PermissionSheet.Basic(BasicPermission.OVERLAY))
        this == TERMINAL -> listOf(PermissionSheet.Basic(BasicPermission.TERMINAL))
        isReady(capabilities, overlayGranted) -> emptyList()
        this == APP_DATA && capabilities.mode != AndroidPermissionLevel.ROOT -> listOf(PermissionSheet.Mode)
        capabilities.mode == AndroidPermissionLevel.STANDARD -> listOf(PermissionSheet.Mode)
        else -> visiblePermissionServices(capabilities.mode)
            .filter { it != PermissionService.ACCESSIBILITY || this == SCREEN_INPUT }
            .map { PermissionSheet.Service(it) }
    }
}

internal enum class BasicPermission {
    STORAGE, OVERLAY, BATTERY, NOTIFICATIONS, APP_LIST, USAGE_ACCESS, WRITE_SETTINGS, LOCATION, TERMINAL,
}

internal sealed interface PermissionSheet {
    data object Mode : PermissionSheet
    data class Service(val service: PermissionService) : PermissionSheet
    data class Ability(val ability: PermissionAbility) : PermissionSheet
    data class Basic(val permission: BasicPermission) : PermissionSheet
}
