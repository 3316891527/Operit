package com.ai.assistance.operit.ui.features.support.demo.state

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import com.ai.assistance.operit.core.tools.permissions.AndroidPermissionLevel
import com.ai.assistance.operit.core.tools.permissions.PermissionCapabilities
import com.ai.assistance.operit.core.tools.permissions.authorization.AccessibilityProviderInstaller
import com.ai.assistance.operit.core.tools.permissions.authorization.ShizukuAuthorizer
import com.ai.assistance.operit.core.tools.permissions.authorization.ShizukuInstaller
import com.ai.assistance.operit.core.tools.system.terminal.Terminal
import com.ai.assistance.operit.data.mcp.plugins.MCPSharedSession
import com.ai.assistance.operit.data.repository.UIHierarchyManager
import com.ai.assistance.operit.ui.features.support.demo.permissions.SystemPermissionSettings
import com.ai.assistance.operit.ui.features.support.demo.permissions.SystemPermissionStatus
import com.ai.assistance.operit.ui.features.support.demo.presentation.PermissionAbility

internal data class PackageVersionStatus(val installed: String?, val bundled: String)

internal data class DevicePermissionStatus(
    val storage: Boolean,
    val overlay: Boolean,
    val battery: Boolean,
    val location: Boolean,
    val system: SystemPermissionStatus,
    val accessibilityInstalled: Boolean,
    val accessibilityEnabled: Boolean,
    val accessibilityUpdate: PackageVersionStatus?,
    val shizukuInstalled: Boolean,
    val shizukuRunning: Boolean,
    val shizukuGranted: Boolean,
    val shizukuUpdate: PackageVersionStatus?,
    val readableTrees: List<String> = emptyList(),
)

internal data class RootPermissionStatus(val rooted: Boolean, val granted: Boolean)

internal data class TerminalEnvironmentStatus(val pnpm: Boolean = false, val pythonWithPip: Boolean = false) {
    val ready: Boolean get() = pnpm && pythonWithPip
}

internal data class PermissionGrantState(
    val device: DevicePermissionStatus? = null,
    val root: RootPermissionStatus? = null,
    val terminal: TerminalEnvironmentStatus? = null,
    val refreshing: Boolean = false,
    val refreshFailed: Boolean = false,
    val rootCheckFailed: Boolean = false,
    val terminalCheckFailed: Boolean = false,
    val requestingRoot: Boolean = false,
    val applyingMode: Boolean = false,
) {
    fun capabilities(mode: AndroidPermissionLevel) = PermissionCapabilities(
        mode = mode,
        shizukuRunning = device?.shizukuRunning == true,
        shizukuGranted = device?.shizukuGranted == true,
        accessibilityAvailable = device?.accessibilityEnabled == true,
        rootAvailable = root?.granted == true,
    )

    fun readyAbilityCount(capabilities: PermissionCapabilities): Int =
        PermissionAbility.entries.count { it.isReady(capabilities) }
}

internal suspend fun readDevicePermissionStatus(context: Context): DevicePermissionStatus {
    val shizukuInstalled = ShizukuAuthorizer.isShizukuInstalled(context)
    val shizukuRunning = shizukuInstalled && ShizukuAuthorizer.isShizukuServiceRunning()
    val accessibilityInstalled = UIHierarchyManager.isProviderAppInstalled(context)
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager

    fun hasPermission(permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    return DevicePermissionStatus(
        storage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            hasPermission(Manifest.permission.READ_EXTERNAL_STORAGE) &&
                hasPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        },
        overlay = Settings.canDrawOverlays(context),
        readableTrees = com.ai.assistance.operit.ui.features.support.demo.permissions.readableWorkspaceTrees(context),
        battery = powerManager.isIgnoringBatteryOptimizations(context.packageName),
        location = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) ||
            hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION),
        system = SystemPermissionSettings.readStatus(context),
        accessibilityInstalled = accessibilityInstalled,
        accessibilityEnabled = accessibilityInstalled && UIHierarchyManager.isAccessibilityServiceEnabled(context),
        accessibilityUpdate = if (AccessibilityProviderInstaller.isUpdateNeeded(context)) {
            PackageVersionStatus(
                AccessibilityProviderInstaller.getInstalledVersion(context),
                AccessibilityProviderInstaller.getBundledVersion(context),
            )
        } else null,
        shizukuInstalled = shizukuInstalled,
        shizukuRunning = shizukuRunning,
        shizukuGranted = shizukuRunning && ShizukuAuthorizer.hasShizukuPermission(),
        shizukuUpdate = if (ShizukuInstaller.isShizukuUpdateNeeded(context)) {
            PackageVersionStatus(
                ShizukuInstaller.getInstalledShizukuVersion(context),
                ShizukuInstaller.getBundledShizukuVersion(context),
            )
        } else null,
    )
}

internal suspend fun readTerminalEnvironmentStatus(context: Context): TerminalEnvironmentStatus {
    val sessionId = MCPSharedSession.getOrCreateSharedSession(context) ?: return TerminalEnvironmentStatus()
    val terminal = Terminal.getInstance(context)

    suspend fun hasCommand(name: String): Boolean =
        terminal.executeCommand(sessionId, "command -v $name")?.lineSequence()?.any { line ->
            line.trim().substringAfterLast('/') == name
        } == true

    val pnpm = hasCommand("pnpm")
    val python = hasCommand("python") || hasCommand("python3")
    val pip = python && (hasCommand("pip") || hasCommand("pip3"))
    return TerminalEnvironmentStatus(pnpm, pip)
}
