package com.ai.assistance.operit.ui.features.support.demo.components

import com.ai.assistance.operit.ui.common.oktoast.OKToast

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import com.ai.assistance.operit.ui.components.textfield.OKTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.repository.UIHierarchyManager
import com.ai.assistance.operit.ui.features.support.demo.permissions.installPermissionShizuku
import com.ai.assistance.operit.ui.features.support.demo.permissions.openInstalledShizuku
import com.ai.assistance.operit.ui.features.support.demo.permissions.openPermissionDestination
import com.ai.assistance.operit.ui.features.support.demo.permissions.openPermissionLink
import com.ai.assistance.operit.ui.features.support.demo.presentation.PermissionService
import com.ai.assistance.operit.ui.features.support.demo.state.PackageVersionStatus
import com.ai.assistance.operit.ui.features.support.demo.state.PermissionGrantState
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import kotlinx.coroutines.launch

internal fun PermissionService.availableUpdate(state: PermissionGrantState): PackageVersionStatus? = when (this) {
    PermissionService.ACCESSIBILITY -> state.device?.accessibilityUpdate
    PermissionService.SHIZUKU -> state.device?.shizukuUpdate
    PermissionService.ROOT -> null
}

@Composable
internal fun PermissionServiceDetails(
    service: PermissionService,
    state: PermissionGrantState,
    onRequestShizuku: () -> Unit,
    onRequestRoot: () -> Unit,
) {
    when (service) {
        PermissionService.ACCESSIBILITY -> AccessibilityDetails(state)
        PermissionService.SHIZUKU -> ShizukuDetails(state, onRequestShizuku)
        PermissionService.ROOT -> RootDetails(state, onRequestRoot)
    }
}

@Composable
private fun AccessibilityDetails(state: PermissionGrantState) {
    val context = LocalContext.current
    fun install() {
        UIHierarchyManager.launchProviderInstall(context) { message ->
            OKToast.error(context, message, OKToast.LENGTH_SHORT).show()
        }
    }
    var showConfirmation by rememberSaveable { mutableStateOf(false) }
    PermissionDetailCopy(stringResource(R.string.permission_grant_accessibility_description))
    val device = state.device ?: return
    if (!device.accessibilityInstalled) {
        PermissionDetailCopy(stringResource(R.string.accessibility_wizard_install_message))
        PermissionSheetAction(stringResource(R.string.accessibility_wizard_install_provider)) { showConfirmation = true }
    } else {
        if (!device.accessibilityEnabled) {
            PermissionDetailCopy(stringResource(R.string.accessibility_wizard_enable_note_details))
        }
        PermissionSheetAction(stringResource(R.string.accessibility_wizard_open_settings)) {
            openPermissionDestination(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), R.string.cannot_open_accessibility_settings)
        }
        device.accessibilityUpdate?.let { update ->
            PermissionUpdateDetails(update)
            PermissionSheetAction(stringResource(R.string.permission_grant_update_provider), primary = false) {
                install()
            }
        }
    }
    if (showConfirmation) {
        AccessibilityInstallConfirmation(
            onDismiss = { showConfirmation = false },
            onConfirm = {
                showConfirmation = false
                install()
            },
        )
    }
}

@Composable
private fun AccessibilityInstallConfirmation(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var invalid by rememberSaveable { mutableStateOf(false) }
    val expected = stringResource(R.string.a11y_wizard_risk_acknowledgment)
    val english = "I understand and acknowledge the risks of account bans and restricted account functions caused by accessibility permissions, and I bear the consequences myself"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.accessibility_risk_warning_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PermissionDetailCopy(stringResource(R.string.accessibility_risk_warning_message))
                PermissionDetailCopy(stringResource(R.string.permission_grant_accessibility_risk_usage))
                PermissionDetailCopy(stringResource(R.string.accessibility_risk_warning_input))
                OKTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        invalid = false
                    },
                    label = { Text(stringResource(R.string.permission_grant_acknowledgment)) },
                    modifier = Modifier.fillMaxWidth(),
                    isError = invalid,
                    maxLines = 3,
                )
                if (invalid) {
                    Text(stringResource(R.string.accessibility_risk_warning_input_error), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val input = text.trim()
                if (input.equals(expected, ignoreCase = true) || input.equals(english, ignoreCase = true)) {
                    onConfirm()
                } else {
                    invalid = true
                }
            }) { Text(stringResource(R.string.accessibility_risk_warning_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.accessibility_risk_warning_cancel)) }
        },
    )
}

@Composable
private fun ShizukuDetails(state: PermissionGrantState, onRequest: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var installing by remember { mutableStateOf(false) }
    val host = if (context.resources.configuration.locales[0].language == "zh") {
        "https://shizuku.rikka.app/zh-hans"
    } else {
        "https://shizuku.rikka.app"
    }
    val install: (Boolean) -> Unit = { update ->
        if (!installing) {
            installing = true
            scope.launch {
                try {
                    installPermissionShizuku(context, update)
                } finally {
                    installing = false
                }
            }
        }
    }
    PermissionDetailCopy(stringResource(R.string.permission_grant_shizuku_description))
    val device = state.device ?: return
    when {
        !device.shizukuInstalled -> {
            PermissionSheetAction(stringResource(R.string.permission_grant_install_shizuku), enabled = !installing) { install(false) }
            PermissionSheetAction(stringResource(R.string.permission_grant_shizuku_download), primary = false) {
                openPermissionLink(context, "$host/download/")
            }
        }
        !device.shizukuRunning -> {
            PermissionDetailCopy(stringResource(R.string.permission_grant_shizuku_start_hint))
            PermissionSheetAction(stringResource(R.string.open_shizuku)) { openInstalledShizuku(context) }
            PermissionSheetAction(stringResource(R.string.permission_grant_shizuku_start_guide), primary = false) {
                openPermissionLink(context, "$host/guide/setup/")
            }
        }
        !device.shizukuGranted -> {
            PermissionDetailCopy(stringResource(R.string.permission_grant_shizuku_auth_hint))
            PermissionSheetAction(stringResource(R.string.permission_grant_request_shizuku), onClick = onRequest)
        }
    }
    device.shizukuUpdate?.let { update ->
        PermissionUpdateDetails(update)
        PermissionSheetAction(
            stringResource(R.string.permission_grant_update_shizuku),
            primary = device.shizukuGranted,
            enabled = !installing,
        ) { install(true) }
    }
}

@Composable
private fun RootDetails(state: PermissionGrantState, onRequest: () -> Unit) {
    val context = LocalContext.current
    PermissionDetailCopy(stringResource(R.string.permission_grant_root_description))
    val root = state.root ?: return
    when {
        root.granted -> PermissionDetailCopy(stringResource(R.string.root_access_granted))
        root.rooted -> {
            PermissionDetailCopy(stringResource(R.string.root_wizard_device_rooted_message))
            PermissionSheetAction(
                stringResource(R.string.root_wizard_request_permission),
                enabled = !state.requestingRoot,
                onClick = onRequest,
            )
        }
        else -> {
            PermissionDetailCopy(stringResource(R.string.root_wizard_risk_details))
            PermissionSheetAction(stringResource(R.string.root_wizard_view_tutorial)) {
                openPermissionLink(context, "https://topjohnwu.github.io/Magisk/")
            }
        }
    }
}

@Composable
private fun PermissionUpdateDetails(update: PackageVersionStatus) {
    val installed = update.installed
    PermissionDetailCopy(
        if (installed != null) {
            stringResource(R.string.permission_grant_update_versions, installed, update.bundled)
        } else {
            stringResource(R.string.permission_grant_update_available)
        },
    )
}
