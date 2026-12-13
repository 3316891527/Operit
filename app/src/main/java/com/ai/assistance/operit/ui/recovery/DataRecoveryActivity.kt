package com.ai.assistance.operit.ui.recovery

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.withResumed
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.recovery.MainProcessController
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.main.MainActivity
import com.ai.assistance.operit.util.android.LocaleUtils
import kotlinx.coroutines.launch

open class DataRecoveryActivity : ComponentActivity() {
    private val recoveryViewModel by viewModels<DataRecoveryViewModel> {
        DataRecoveryViewModel.Factory(this)
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleUtils.getLocalizedContext(newBase))
    }

    internal open fun snapshotFromSettings(): Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val systemBarColor = RecoveryColors.background.toArgb()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(systemBarColor, systemBarColor),
            navigationBarStyle = SystemBarStyle.light(systemBarColor, systemBarColor),
        )
        val selectedSnapshot = snapshotFromSettings()
        if (savedInstanceState == null && selectedSnapshot != null) {
            recoveryViewModel.prepareRawSnapshotRestore(selectedSnapshot)
        }
        setContent {
            MaterialTheme(colorScheme = RecoveryColors, shapes = RecoveryShapes) {
                DataRecoveryScreen(
                    viewModel = recoveryViewModel,
                    returnToMainAfterRestore = selectedSnapshot != null,
                    onCancelRestore = { if (selectedSnapshot != null) finish() },
                    launchMainApp = ::restartMainApp,
                )
            }
        }
    }

    private suspend fun restartMainApp(restoreNotice: String?) {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        if (launchIntent == null) {
            OKToast.error(this, getString(R.string.data_recovery_launch_failed), OKToast.LENGTH_LONG).show()
            return
        }
        if (!MainProcessController.stopAndWait(this)) {
            OKToast.error(this, getString(R.string.data_recovery_main_process_stop_failed), OKToast.LENGTH_LONG).show()
            return
        }
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (restoreNotice != null) launchIntent.putExtra(MainActivity.EXTRA_RESTORE_COMPLETED_NOTICE, restoreNotice)
        // 设置页确认后若切到后台，等救援页面重新可见再启动主界面。
        lifecycle.withResumed {
            startActivity(launchIntent)
            finish()
            Process.killProcess(Process.myPid())
        }
    }
}

/** 从设置页接收本应用用户选中的文档。此入口不对外导出。 */
class SnapshotRestoreActivity : DataRecoveryActivity() {
    internal override fun snapshotFromSettings(): Uri? = intent.data
}

@Composable
private fun DataRecoveryScreen(
    viewModel: DataRecoveryViewModel,
    returnToMainAfterRestore: Boolean,
    onCancelRestore: () -> Unit,
    launchMainApp: suspend (String?) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.state.collectAsState()
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    var showFiles by rememberSaveable { mutableStateOf(false) }
    var showSql by rememberSaveable { mutableStateOf(false) }
    var showExportScope by rememberSaveable { mutableStateOf(false) }
    var launchingMain by remember { mutableStateOf(false) }
    val backupListState = rememberLazyListState()
    val diagnosticsListState = rememberLazyListState()
    val busy = state.isRunning || launchingMain

    BackHandler(enabled = busy) { /* 保持救援进程的操作页，直到当前文件操作结束。 */ }
    val snapshotPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.prepareRawSnapshotRestore(uri)
    }
    val chooseSnapshot = { snapshotPicker.launch(arrayOf("application/zip", "application/octet-stream")) }
    val launchMain: () -> Unit = {
        launchingMain = true
        scope.launch {
            try {
                launchMainApp(state.restoreNotice)
            } finally {
                launchingMain = false
            }
        }
    }

    LaunchedEffect(state.restoreNotice, returnToMainAfterRestore) {
        if (state.restoreNotice != null && returnToMainAfterRestore) launchMain()
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { insets ->
        Box(
            modifier = Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 536.dp).fillMaxSize().padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                RecoveryHeading(busy = busy)
                RecoveryTabs(showDiagnostics = showDiagnostics, onSelected = { showDiagnostics = it })
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    state = if (showDiagnostics) diagnosticsListState else backupListState,
                    contentPadding = PaddingValues(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (busy || state.status != null || state.error != null) {
                        item("status") { RecoveryStatus(state, busy) }
                    }
                    if (showDiagnostics) {
                        item("health") {
                            RecoveryHealthCard(state, viewModel, busy, launchMain)
                        }
                        item("files") {
                            RecoveryFilesCard("${context.packageName}.documents.data", showFiles) { showFiles = !showFiles }
                        }
                        item("sql") {
                            RecoverySqlCard(state, viewModel, showSql, busy) { showSql = !showSql }
                        }
                    } else {
                        item("export") {
                            SnapshotExportCard(state, viewModel, busy) { showExportScope = true }
                        }
                        item("restore") {
                            SnapshotRestoreCard(enabled = !busy, onClick = chooseSnapshot)
                        }
                        if (state.restoreNotice != null) {
                            item("launch") { RecoveryLaunchButton(enabled = !busy, onClick = launchMain) }
                        }
                    }
                }
            }
        }
    }

    if (showExportScope) {
        SnapshotScopeSheet(
            includeTerminal = state.includeTerminalInSnapshot,
            includeLogs = state.includeLogsInSnapshot,
            onDismiss = { showExportScope = false },
            onConfirm = {
                showExportScope = false
                viewModel.exportRawSnapshot()
            },
        )
    }
    state.pendingRestore?.let { pending ->
        SnapshotScopeSheet(
            includeTerminal = pending.manifest.includeTerminalData,
            includeLogs = pending.manifest.includeLogs,
            restore = pending,
            onDismiss = {
                viewModel.dismissRestoreConfirmation()
                onCancelRestore()
            },
            onChooseAnother = {
                viewModel.dismissRestoreConfirmation()
                chooseSnapshot()
            },
            onConfirm = viewModel::restoreRawSnapshot,
        )
    }
}
