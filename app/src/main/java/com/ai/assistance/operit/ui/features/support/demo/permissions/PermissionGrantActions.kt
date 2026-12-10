package com.ai.assistance.operit.ui.features.support.demo.permissions

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.StringRes
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.permissions.authorization.ShizukuInstaller
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.support.demo.presentation.BasicPermission
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "PermissionGrantActions"

internal fun BasicPermission.systemPermission(): SystemPermission? = when (this) {
    BasicPermission.NOTIFICATIONS -> SystemPermission.NOTIFICATIONS
    BasicPermission.APP_LIST -> SystemPermission.APP_LIST
    BasicPermission.USAGE_ACCESS -> SystemPermission.USAGE_ACCESS
    BasicPermission.WRITE_SETTINGS -> SystemPermission.WRITE_SETTINGS
    else -> null
}

internal fun openBasicPermissionSettings(context: Context, permission: BasicPermission, batteryExempt: Boolean) {
    val systemPermission = permission.systemPermission()
    if (systemPermission != null) {
        if (!SystemPermissionSettings.open(context, systemPermission)) {
            showError(context, R.string.cannot_open_permission_settings)
        }
        return
    }
    val app = Uri.fromParts("package", context.packageName, null)
    val action = when (permission) {
        BasicPermission.STORAGE -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, app)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)
        }
        BasicPermission.OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app)
        BasicPermission.BATTERY -> if (batteryExempt) {
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        } else {
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app)
        }
        BasicPermission.LOCATION -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)
        else -> error("基础权限 $permission 没有对应的系统设置入口")
    }
    openPermissionDestination(context, action, R.string.cannot_open_permission_settings)
}

internal fun openPermissionLink(context: Context, url: String) {
    openPermissionDestination(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)), R.string.cannot_open_doc_link)
}

internal fun openPermissionDestination(context: Context, intent: Intent, @StringRes errorMessage: Int) {
    try {
        context.startActivity(intent)
    } catch (error: RuntimeException) {
        AppLogger.e(TAG, "无法打开权限设置入口 ${intent.action}", error)
        showError(context, errorMessage)
    }
}

internal fun openInstalledShizuku(context: Context) {
    val intent = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
    if (intent != null) {
        openPermissionDestination(context, intent, R.string.cannot_start_shizuku_app)
    } else {
        showError(context, R.string.cannot_find_shizuku_app)
    }
}

internal suspend fun installPermissionShizuku(context: Context, update: Boolean) {
    val launched = withContext(Dispatchers.IO) { ShizukuInstaller.installBundledShizuku(context) }
    if (launched) {
        val message = if (update) R.string.shizuku_demo_update_notify else R.string.shizuku_demo_install_notify
        OKToast.info(context, context.getString(message), OKToast.LENGTH_LONG).show()
    } else {
        showError(context, R.string.permission_grant_install_failed)
    }
}

private fun showError(context: Context, @StringRes message: Int) {
    OKToast.error(context, context.getString(message), OKToast.LENGTH_SHORT).show()
}
