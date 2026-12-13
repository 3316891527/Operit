package com.ai.assistance.operit.ui.features.management.settings.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.backup.*
import com.ai.assistance.operit.data.converter.ChatFormat
import com.ai.assistance.operit.data.converter.ExportFormat
import com.ai.assistance.operit.data.memory.export.ImportStrategy
import com.ai.assistance.operit.data.memory.profile.MemorySpace
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.data.preferences.CharacterCardManager
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.data.preferences.SubagentImportChoice
import com.ai.assistance.operit.data.preferences.SubagentImportOutcome
import com.ai.assistance.operit.data.preferences.UserPreferencesManager
import com.ai.assistance.operit.data.repository.ChatHistoryManager
import com.ai.assistance.operit.data.repository.MemoryRepository
import com.ai.assistance.operit.ui.common.oktoast.OKToast
import com.ai.assistance.operit.ui.features.management.databackup.BackupPage
import com.ai.assistance.operit.ui.features.management.databackup.DataBackupOverview
import com.ai.assistance.operit.ui.features.management.databackup.DataOverviewCard
import com.ai.assistance.operit.ui.features.management.databackup.components.*
import com.ai.assistance.operit.ui.features.management.databackup.themes.ThemeTransferEntry
import com.ai.assistance.operit.ui.features.management.settings.components.CharacterCardManagementCard
import com.ai.assistance.operit.ui.features.management.settings.components.CharacterCardOperation
import com.ai.assistance.operit.ui.features.management.settings.components.ChatHistoryExportSelectionDialog
import com.ai.assistance.operit.ui.features.management.settings.components.ChatHistoryOperation
import com.ai.assistance.operit.ui.features.management.settings.components.ChatTransferRow
import com.ai.assistance.operit.ui.features.management.settings.components.ChatTransferState
import com.ai.assistance.operit.ui.features.management.settings.components.ExportFormatDialog
import com.ai.assistance.operit.ui.features.management.settings.components.FaqCard
import com.ai.assistance.operit.ui.features.management.settings.components.ImportFormatDialog
import com.ai.assistance.operit.ui.features.management.settings.components.MemoryImportStrategyDialog
import com.ai.assistance.operit.ui.features.management.settings.components.MemoryManagementCard
import com.ai.assistance.operit.ui.features.management.settings.components.MemoryOperation
import com.ai.assistance.operit.ui.features.management.settings.components.ModelConfigExportWarningDialog
import com.ai.assistance.operit.ui.features.management.settings.components.ModelConfigManagementCard
import com.ai.assistance.operit.ui.features.management.settings.components.ModelConfigOperation
import com.ai.assistance.operit.ui.features.management.settings.components.OperationProgressView
import com.ai.assistance.operit.ui.features.management.settings.components.OperationResultCard
import com.ai.assistance.operit.ui.features.management.settings.components.ProfileSelectionDialog
import com.ai.assistance.operit.ui.features.management.settings.model.ModelWorkspaceDialog
import com.ai.assistance.operit.ui.main.MainActivity
import com.ai.assistance.operit.ui.recovery.SnapshotRestoreActivity
import com.ai.assistance.operit.ui.theme.script.ThemeScriptButton as Button
import com.ai.assistance.operit.ui.theme.script.ThemeScriptOutlinedButton as OutlinedButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.system.exitProcess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class RoomDatabaseBackupOperation {
    IDLE,
    BACKING_UP,
    FAILED
}

enum class RoomDatabaseRestoreOperation {
    IDLE,
    RESTORING,
    SUCCESS,
    FAILED
}

enum class RawSnapshotOperation {
    IDLE,
    BACKING_UP,
    FAILED
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatBackupSettingsScreen(
    page: BackupPage,
    navigate: (BackupPage) -> Unit,
    refresh: Int,
    showOverview: Boolean,
    dismissOverview: () -> Unit,
    exportRequest: Int,
    transfer: ChatTransferState,
    messages: Int?,
    recording: Boolean?,
    onNavigateToTokens: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val chatHistoryManager = remember { ChatHistoryManager.getInstance(context) }
    val userPreferencesManager = remember { UserPreferencesManager.getInstance(context) }
    val characterCardManager = remember { CharacterCardManager.getInstance(context) }
    val modelConfigManager = remember { ModelConfigManager(context) }
    val activeProfileId by userPreferencesManager.activeMemorySpaceIdFlow.collectAsState(initial = "default")
    var memoryRepo by remember { mutableStateOf<MemoryRepository?>(null) }

    var totalChatCount by remember { mutableStateOf(0) }
    var chatHistories by remember { mutableStateOf<List<ChatHistory>>(emptyList()) }
    var totalCharacterCardCount by remember { mutableStateOf(0) }
    var totalMemoryCount by remember { mutableStateOf(0) }
    var totalMemoryLinkCount by remember { mutableStateOf(0) }
    var totalModelConfigCount by remember { mutableStateOf(0) }
    var characterCardOperationState by remember { mutableStateOf(CharacterCardOperation.IDLE) }
    var characterCardOperationMessage by remember { mutableStateOf("") }
    var memoryOperationState by remember { mutableStateOf(MemoryOperation.IDLE) }
    var memoryOperationMessage by remember { mutableStateOf("") }
    var pendingSubagentImport by remember { mutableStateOf<PendingSubagentImport?>(null) }
    var modelConfigOperationState by remember { mutableStateOf(ModelConfigOperation.IDLE) }
    var modelConfigOperationMessage by remember { mutableStateOf("") }
    var roomDbBackupOperationState by remember { mutableStateOf(RoomDatabaseBackupOperation.IDLE) }
    var roomDbBackupOperationMessage by remember { mutableStateOf("") }
    var roomDbRestoreOperationState by remember { mutableStateOf(RoomDatabaseRestoreOperation.IDLE) }
    var roomDbRestoreOperationMessage by remember { mutableStateOf("") }
    var rawSnapshotOperationState by remember { mutableStateOf(RawSnapshotOperation.IDLE) }
    var rawSnapshotOperationMessage by remember { mutableStateOf("") }
    var includeRawSnapshotLogs by remember { mutableStateOf(false) }
    var showSnapshotExportSheet by remember { mutableStateOf(false) }
    var showBackupHelpSheet by remember { mutableStateOf(false) }
    var showMemoryImportStrategyDialog by remember { mutableStateOf(false) }
    var pendingMemoryImportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingRoomDbRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var pendingRoomDbRestoreFile by remember { mutableStateOf<BackupArchive?>(null) }
    var showRoomDbRestoreConfirmDialog by remember { mutableStateOf(false) }
    var showRoomDbRestoreRestartDialog by remember { mutableStateOf(false) }

    // 模型配置导出安全警告
    var showModelConfigExportWarning by remember { mutableStateOf(false) }
    var exportedModelConfigPath by remember { mutableStateOf("") }

    var archives by remember { mutableStateOf(ArchiveIndex(emptyList(), false)) }
    var isScanning by remember { mutableStateOf(true) }
    var revision by remember { mutableStateOf(0) }
    var snapshotKey by rememberSaveable { mutableStateOf<String?>(null) }
    var details by remember { mutableStateOf<BackupArchive?>(null) }
    val snapshots = remember(archives) { archives.files.filter { it.kind == ArchiveKind.SNAPSHOT } }
    val databases = remember(archives) { archives.files.filter { it.kind == ArchiveKind.DATABASE } }
    val selected = selectedSnapshot(snapshots, snapshotKey)
    val homeScroll = rememberScrollState()
    val databaseScroll = rememberScrollState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) revision++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val roomDbBackupPreferences = remember { RoomDatabaseBackupPreferences.getInstance(context) }
    val isRoomDbDailyBackupEnabled by roomDbBackupPreferences.enableDailyBackupFlow.collectAsState(initial = true)
    val roomDbLastSuccessTime by roomDbBackupPreferences.lastSuccessTimeFlow.collectAsState(initial = 0L)
    val roomDbLastError by roomDbBackupPreferences.lastErrorFlow.collectAsState(initial = "")
    val roomDbMaxBackupCount by roomDbBackupPreferences.maxBackupCountFlow.collectAsState(
        initial = RoomDatabaseBackupPreferences.DEFAULT_MAX_BACKUP_COUNT
    )

    val profileIds by userPreferencesManager.memorySpaceListFlow.collectAsState(initial = listOf("default"))
    var allProfiles by remember { mutableStateOf<List<MemorySpace>>(emptyList()) }
    var selectedExportProfileId by remember { mutableStateOf(activeProfileId) }
    var selectedImportProfileId by remember { mutableStateOf(activeProfileId) }
    var showExportProfileDialog by remember { mutableStateOf(false) }
    var showImportProfileDialog by remember { mutableStateOf(false) }

    // 导出格式选择
    var showChatExportSelectionDialog by remember { mutableStateOf(false) }
    var selectedExportChatIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showExportFormatDialog by remember { mutableStateOf(false) }
    var selectedExportFormat by remember { mutableStateOf(ExportFormat.JSON) }

    // 导入格式选择
    var showImportFormatDialog by remember { mutableStateOf(false) }
    var selectedImportFormat by remember { mutableStateOf(ChatFormat.OPERIT) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }

    LaunchedEffect(activeProfileId) {
        memoryRepo = MemoryRepository(context, activeProfileId)
        selectedExportProfileId = activeProfileId
        selectedImportProfileId = activeProfileId
    }

    LaunchedEffect(profileIds) {
        val profiles = profileIds.mapNotNull { profileId ->
            try {
                userPreferencesManager.getMemorySpaceFlow(profileId).first()
            } catch (_: Exception) {
                null
            }
        }
        allProfiles = profiles
    }

    LaunchedEffect(Unit) {
        chatHistoryManager.chatHistoriesFlow.collect { histories ->
            totalChatCount = histories.size
            chatHistories = histories
            selectedExportChatIds = selectedExportChatIds.intersect(histories.map { it.id }.toSet())
        }
    }

    LaunchedEffect(Unit) {
        characterCardManager.characterCardListFlow.collect { cardIds ->
            totalCharacterCardCount = cardIds.size
        }
    }

    LaunchedEffect(memoryRepo) {
        memoryRepo?.let { repo ->
            val memories = repo.searchMemories("*")
            totalMemoryCount = memories.count { !it.isDocumentNode }
            val graph = repo.getMemoryGraph()
            totalMemoryLinkCount = graph.edges.size
        }
    }

    LaunchedEffect(Unit) {
        modelConfigManager.configListFlow.collect { configList ->
            totalModelConfigCount = configList.size
        }
    }


    LaunchedEffect(exportRequest) {
        if (exportRequest > 0 && !transfer.busy) {
            selectedExportChatIds = emptySet()
            showChatExportSelectionDialog = true
        }
    }
    val browsing = page == BackupPage.FILES || page == BackupPage.DATABASE_FILES
    LaunchedEffect(revision, refresh, browsing) {
        isScanning = true
        archives = withContext(Dispatchers.IO) {
            try {
                loadArchiveIndex()
            } catch (_: SecurityException) {
                ArchiveIndex(emptyList(), true)
            }
        }
        if (snapshotKey == null) snapshotKey = selectedSnapshot(archives.files, null)?.key
        isScanning = false
    }

    val characterCardFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { uri ->
                scope.launch {
                    characterCardOperationState = CharacterCardOperation.IMPORTING
                    try {
                        showImportResult(context) {
                            val jsonContent = readBackupText(context, uri)
                                ?: return@showImportResult OKToast.error(context, R.string.backup_import_failed_unreadable_file)
                            val cards = characterCardManager.importAllCharacterCardsFromBackupContent(jsonContent)
                            if (cards.total <= 0) {
                                return@showImportResult OKToast.error(context, R.string.backup_character_cards_import_result_failed)
                            }
                            val message = context.getString(
                                R.string.backup_character_cards_import_result_success,
                                cards.new, cards.updated,
                                context.getString(R.string.backup_character_cards_import_result_skipped, cards.skipped),
                            )
                            OKToast.success(context, message, OKToast.LENGTH_LONG)
                        }
                    } finally {
                        characterCardOperationState = CharacterCardOperation.IDLE
                    }
                }
            }
        }
    }

    val chatFilePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.data?.let { uri ->
                    // 保存URI，显示格式选择对话框
                    pendingImportUri = uri
                    showImportFormatDialog = true
                }
            }
        }

    val roomDbRestoreFilePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.data?.let { uri ->
                    pendingRoomDbRestoreUri = uri
                    pendingRoomDbRestoreFile = null
                    showRoomDbRestoreConfirmDialog = true
                }
            }
        }

    fun openRescue(uri: Uri) {
        context.startActivity(Intent(context, SnapshotRestoreActivity::class.java)
            .setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
    val rawSnapshotRestoreFilePickerLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) openRescue(uri)
        }

    val memoryFilePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.data?.let { uri ->
                    pendingMemoryImportUri = uri
                    showImportProfileDialog = true
                }
            }
        }

    val modelConfigFilePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.data?.let { uri ->
                    scope.launch {
                        if (modelConfigOperationState == ModelConfigOperation.IMPORTING ||
                            modelConfigOperationState == ModelConfigOperation.EXPORTING
                        ) return@launch
                        modelConfigOperationState = ModelConfigOperation.IMPORTING
                        try {
                            showImportResult(context, R.string.mw_import_error) {
                                val jsonContent = readBackupText(context, uri)
                                    ?: return@showImportResult OKToast.error(context, R.string.backup_import_failed_unreadable_file)
                                val imported = modelConfigManager.importBackup(jsonContent) { snapshot ->
                                    val request = PendingSubagentImport(snapshot.presets.size, snapshot.models.size)
                                    pendingSubagentImport = request
                                    try {
                                        request.choice.await()
                                    } finally {
                                        pendingSubagentImport = null
                                    }
                                } ?: return@showImportResult null
                                val (added, updated, skipped) = imported.counts
                                val message = context.getString(
                                    R.string.backup_model_config_import_result_success,
                                    added, updated, context.getString(R.string.backup_model_config_import_result_skipped, skipped),
                                )
                                when (imported.subagent) {
                                    SubagentImportOutcome.UNCHANGED -> if (added + updated == 0) {
                                        OKToast.warning(context, message, OKToast.LENGTH_LONG)
                                    } else {
                                        OKToast.success(context, message, OKToast.LENGTH_LONG)
                                    }
                                    SubagentImportOutcome.RESTORED -> OKToast.success(
                                        context, context.getString(R.string.backup_subagent_restored, message), OKToast.LENGTH_LONG,
                                    )
                                    SubagentImportOutcome.FAILED -> OKToast.error(
                                        context, R.string.backup_subagent_save_failed, OKToast.LENGTH_LONG,
                                    )
                                }
                            }
                        } finally {
                            modelConfigOperationState = ModelConfigOperation.IDLE
                        }
                    }
                }
            }
        }

    val activeProfileName =
        allProfiles.find { it.id == activeProfileId }?.name
            ?: stringResource(R.string.default_profile_name)

    if (showOverview) {
        DataBackupDialog(onDismissRequest = dismissOverview, title = { Text(stringResource(R.string.data_backup_title)) },
            text = {
                DataOverviewCard(DataBackupOverview(totalChatCount, totalCharacterCardCount, totalMemoryCount,
                    totalMemoryLinkCount, activeProfileName)) { dismissOverview(); onNavigateToTokens() }
            }, confirmButton = { TextButton(onClick = dismissOverview) { Text(stringResource(R.string.data_backup_done)) } })
    }
    val databaseBusy = roomDbBackupOperationState == RoomDatabaseBackupOperation.BACKING_UP ||
        roomDbRestoreOperationState == RoomDatabaseRestoreOperation.RESTORING
    val snapshotBusy = rawSnapshotOperationState == RawSnapshotOperation.BACKING_UP
    var validating by remember { mutableStateOf(false) }
    var adjustingLimit by remember { mutableStateOf(false) }
    val busy = databaseBusy || snapshotBusy || validating || adjustingLimit
    fun requestRestore(archive: BackupArchive) {
        if (busy) return
        details = null
        when (archive.kind) {
            ArchiveKind.SNAPSHOT -> scope.launch {
                validating = true
                try {
                    val uri = withContext(Dispatchers.IO) {
                        check(archive.isCurrent())
                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", archive.file)
                    }
                    openRescue(uri)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    revision++
                    OKToast.error(context, R.string.bw_changed, OKToast.LENGTH_LONG).show()
                } finally {
                    validating = false
                }
            }
            ArchiveKind.DATABASE -> {
                pendingRoomDbRestoreFile = archive
                pendingRoomDbRestoreUri = null
                showRoomDbRestoreConfirmDialog = true
            }
            else -> Unit
        }
    }
    details?.let { file ->
        ArchiveDetails(file, busy, { details = null }) { requestRestore(file) }
    }
    val exportSnapshot: () -> Unit = {
        scope.launch {
            rawSnapshotOperationState = RawSnapshotOperation.BACKING_UP
            rawSnapshotOperationMessage = context.getString(R.string.backup_raw_snapshot_progress_preparing)
            try {
                val outFile = RawSnapshotBackupManager.exportToBackupDir(
                    context = context,
                    options = RawSnapshotBackupManager.SnapshotOptions(
                        includeLogs = includeRawSnapshotLogs,
                    ),
                    onProgress = { progress ->
                        val suffix = progress.percent?.let { " ${it}%" } ?: ""
                        rawSnapshotOperationMessage = when (progress.stage) {
                            RawSnapshotBackupManager.ExportProgress.PREPARING ->
                                context.getString(R.string.backup_raw_snapshot_progress_preparing)

                            RawSnapshotBackupManager.ExportProgress.SCANNING_FILES ->
                                progress.scannedFiles?.let { scanned ->
                                    context.getString(
                                        R.string.backup_raw_snapshot_progress_scanning_files_with_count,
                                        scanned
                                    )
                                } ?: context.getString(R.string.backup_raw_snapshot_progress_scanning_files)

                            RawSnapshotBackupManager.ExportProgress.ZIPPING_FILES ->
                                context.getString(R.string.backup_raw_snapshot_progress_zipping_files) + suffix

                            RawSnapshotBackupManager.ExportProgress.ZIPPING_EXTERNAL_FILES ->
                                context.getString(R.string.backup_raw_snapshot_progress_zipping_external_files) + suffix

                            RawSnapshotBackupManager.ExportProgress.ZIPPING_SHARED_PREFS ->
                                context.getString(R.string.backup_raw_snapshot_progress_zipping_shared_prefs)

                            RawSnapshotBackupManager.ExportProgress.ZIPPING_DATASTORE ->
                                context.getString(R.string.backup_raw_snapshot_progress_zipping_datastore)

                            RawSnapshotBackupManager.ExportProgress.ZIPPING_DATABASES ->
                                context.getString(R.string.backup_raw_snapshot_progress_zipping_databases)

                            RawSnapshotBackupManager.ExportProgress.ZIPPING_TERMINAL ->
                                context.getString(R.string.backup_raw_snapshot_progress_zipping_terminal)

                            RawSnapshotBackupManager.ExportProgress.FINALIZING ->
                                context.getString(R.string.backup_raw_snapshot_progress_finalizing)
                        }
                    }
                )
                rawSnapshotOperationState = RawSnapshotOperation.IDLE
                rawSnapshotOperationMessage = ""
                // 选择本次刚生成的文件，不按列表顺序猜测新版本。
                snapshotKey = withContext(Dispatchers.IO) {
                    BackupArchive(outFile, ArchiveKind.SNAPSHOT, outFile.lastModified(), outFile.length()).key
                }
                revision++
                OKToast.success(
                    context,
                    context.getString(R.string.backup_export_result_success, outFile.absolutePath),
                    OKToast.LENGTH_LONG,
                ).show()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                rawSnapshotOperationState = RawSnapshotOperation.FAILED
                rawSnapshotOperationMessage = e.localizedMessage ?: e.toString()
            }
        }
    }

    val lastDatabase = databases.firstOrNull()
    val backupTime = if (lastDatabase != null) archiveDate(lastDatabase.modified, "MM.dd HH:mm")
        else stringResource(R.string.data_backup_never)
    when {
        browsing -> ArchivePage(archives, isScanning, page == BackupPage.DATABASE_FILES) { details = it }
        page == BackupPage.DATABASE -> {
            Column(Modifier.fillMaxSize().verticalScroll(databaseScroll).padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BackupHeading(stringResource(R.string.bw_db_title)) {
                    TextButton(onClick = { showBackupHelpSheet = true }) { Text(stringResource(R.string.data_backup_help)) }
                }
                DataBackupCard {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BackupCaption(stringResource(R.string.bw_last), Modifier.weight(1f))
                            BackupCaption("${stringResource(R.string.data_backup_file_count, databases.size)} · ${archiveSize(databases.sumOf { it.bytes })}")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(backupTime, Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Medium)
                            if (lastDatabase != null) BackupCaption(archiveSize(lastDatabase.bytes))
                        }
                        ArchiveActions(stringResource(R.string.bw_now), stringResource(R.string.bw_from_file),
                            onPrimary = {
                                scope.launch {
                                    roomDbBackupOperationState = RoomDatabaseBackupOperation.BACKING_UP
                                    try {
                                        val result = withContext(Dispatchers.IO) {
                                            RoomDatabaseBackupManager.backupIfNeeded(context, force = true)
                                        }
                                        val backupFile = result.backupFile
                                        check(result.performed && backupFile != null) { context.getString(R.string.backup_operation_failed) }
                                        roomDbBackupOperationState = RoomDatabaseBackupOperation.IDLE
                                        roomDbBackupOperationMessage = ""
                                        revision++
                                        OKToast.success(context, context.getString(R.string.backup_export_result_success,
                                            backupFile.absolutePath), OKToast.LENGTH_LONG).show()
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (error: Exception) {
                                        roomDbBackupOperationState = RoomDatabaseBackupOperation.FAILED
                                        roomDbBackupOperationMessage = error.localizedMessage ?: error.toString()
                                        try {
                                            roomDbBackupPreferences.markFailure(roomDbBackupOperationMessage)
                                        } catch (_: java.io.IOException) {
                                            OKToast.error(context, R.string.backup_operation_failed, OKToast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            }, onSecondary = {
                                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    type = "*/*"
                                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip"))
                                }
                                roomDbRestoreFilePickerLauncher.launch(intent)
                            }, enabled = !busy)
                    }
                }
                AnimatedVisibility(visible = roomDbBackupOperationState != RoomDatabaseBackupOperation.IDLE) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (roomDbBackupOperationState) {
                            RoomDatabaseBackupOperation.BACKING_UP ->
                                OperationProgressView(message = stringResource(R.string.backup_room_db_backing_up))
                            RoomDatabaseBackupOperation.FAILED ->
                                OperationResultCard(
                                    title = stringResource(R.string.backup_operation_failed),
                                    message = roomDbBackupOperationMessage,
                                    icon = Icons.Default.Info,
                                    isError = true
                                )
                            else -> {}
                        }
                    }
                }

                AnimatedVisibility(visible = roomDbRestoreOperationState != RoomDatabaseRestoreOperation.IDLE) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (roomDbRestoreOperationState) {
                            RoomDatabaseRestoreOperation.RESTORING ->
                                OperationProgressView(message = stringResource(R.string.backup_room_db_restoring))
                            RoomDatabaseRestoreOperation.SUCCESS ->
                                OperationResultCard(
                                    title = stringResource(R.string.backup_room_db_restore_success),
                                    message = roomDbRestoreOperationMessage,
                                    icon = Icons.Default.Restore
                                )
                            RoomDatabaseRestoreOperation.FAILED ->
                                OperationResultCard(
                                    title = stringResource(R.string.backup_room_db_restore_failed),
                                    message = roomDbRestoreOperationMessage,
                                    icon = Icons.Default.Info,
                                    isError = true
                                )
                            else -> {}
                        }
                    }
                }
                BackupCaption(stringResource(R.string.bw_policy), Modifier.padding(top = 10.dp))
                BackupRule()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.backup_room_db_enable_daily),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = stringResource(R.string.backup_room_db_enable_daily_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = isRoomDbDailyBackupEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                roomDbBackupPreferences.setDailyBackupEnabled(enabled)
                                if (enabled) {
                                    RoomDatabaseBackupScheduler.ensureScheduled(context)
                                } else {
                                    RoomDatabaseBackupScheduler.cancelScheduled(context)
                                }
                            }
                        }
                    )
                }
                BackupRule()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.bw_limit), style = MaterialTheme.typography.bodyMedium)
                        BackupCaption(stringResource(R.string.bw_limit_hint))
                    }
                    fun adjust(next: Int) {
                        scope.launch {
                            if (adjustingLimit) return@launch
                            adjustingLimit = true
                            try {
                                val pruning = next < roomDbMaxBackupCount
                                roomDbBackupPreferences.setMaxBackupCount(next)
                                if (pruning) {
                                    withContext(Dispatchers.IO) { RoomDatabaseBackupManager.pruneExcessBackups(context) }
                                    revision++
                                }
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (_: Exception) {
                                revision++
                                OKToast.error(context, R.string.backup_operation_failed, OKToast.LENGTH_LONG).show()
                            } finally {
                                adjustingLimit = false
                            }
                        }
                    }
                    TextButton(onClick = { adjust(roomDbMaxBackupCount - 1) }, enabled = !busy && roomDbMaxBackupCount > 1,
                        modifier = Modifier.width(48.dp)) { Text("−") }
                    Text(roomDbMaxBackupCount.toString())
                    TextButton(onClick = { adjust(roomDbMaxBackupCount + 1) }, enabled = !busy && roomDbMaxBackupCount < 100,
                        modifier = Modifier.width(48.dp)) { Text("+") }
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BackupCaption(stringResource(R.string.bw_recent), Modifier.weight(1f))
                        TextButton(onClick = { navigate(BackupPage.DATABASE_FILES) }) { Text(stringResource(R.string.bw_view_all)) }
                    }
                    BackupRule()
                    databases.take(3).forEach { file -> ArchiveListRow(file) { details = file } }
                }
                BackupCaption(stringResource(R.string.backup_room_db_low_level_desc))
                val timeText = remember(roomDbLastSuccessTime) {
                    if (roomDbLastSuccessTime <= 0L) {
                        "-"
                    } else {
                        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(roomDbLastSuccessTime))
                    }
                }
                Text(
                    text = stringResource(R.string.backup_room_db_last_success, timeText),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (roomDbLastError.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.backup_room_db_last_error, roomDbLastError),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
        else -> Column(Modifier.fillMaxSize().verticalScroll(homeScroll).padding(horizontal = 20.dp, vertical = 14.dp)) {
            BackupHeading(stringResource(R.string.data_backup_title)) {
                OutlinedButton(onClick = { navigate(BackupPage.FILES) }, shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp)) {
                    Icon(Icons.Default.FolderOpen, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.data_backup_files), fontSize = 13.sp)
                }
            }
            SnapshotPanel(snapshots, selected, isScanning, busy,
                onSelect = { snapshotKey = it.key }, onDetails = { details = it },
                onCreate = { showSnapshotExportSheet = true },
                onPick = { rawSnapshotRestoreFilePickerLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                onRestore = ::requestRestore) {
                when (rawSnapshotOperationState) {
                    RawSnapshotOperation.BACKING_UP -> OperationProgressView(rawSnapshotOperationMessage)
                    RawSnapshotOperation.FAILED -> OperationResultCard(stringResource(R.string.backup_operation_failed),
                        rawSnapshotOperationMessage, Icons.Default.Info, isError = true)
                    else -> Unit
                }
                if (archives.incomplete) BackupCaption(stringResource(R.string.bw_incomplete))
            }
            WorkspaceLink(stringResource(R.string.bw_db_title), Icons.Default.Storage,
                stringResource(if (isRoomDbDailyBackupEnabled) R.string.bw_daily else R.string.bw_manual_only),
                stringResource(R.string.bw_db_summary, backupTime, roomDbMaxBackupCount)) { navigate(BackupPage.DATABASE) }
            TransferHeading(activeProfileName)
            ChatTransferRow(
                totalChatCount = totalChatCount,
                state = transfer,
                onExport = {
                    selectedExportChatIds = emptySet()
                    showChatExportSelectionDialog = true
                },
                onImport = {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"  // 接受所有类型
                        putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                            "application/json",
                            "text/markdown",
                            "text/plain",
                            "text/csv"
                        ))
                    }
                    chatFilePickerLauncher.launch(intent)
                },
            )
            BackupRule()
            CharacterCardManagementCard(
                totalCharacterCardCount = totalCharacterCardCount,
                operationState = characterCardOperationState,
                operationMessage = characterCardOperationMessage,
                onExport = {
                    scope.launch {
                        characterCardOperationState = CharacterCardOperation.EXPORTING
                        characterCardOperationMessage = ""
                        try {
                            val filePath = characterCardManager.exportAllCharacterCardsToBackupFile()
                            if (filePath != null) {
                                revision++
                                characterCardOperationState = CharacterCardOperation.IDLE
                                OKToast.success(
                                    context,
                                    context.getString(
                                        R.string.backup_character_cards_export_result_success,
                                        totalCharacterCardCount,
                                        filePath,
                                    ),
                                    OKToast.LENGTH_LONG,
                                ).show()
                            } else {
                                characterCardOperationState = CharacterCardOperation.FAILED
                                characterCardOperationMessage =
                                    context.getString(R.string.backup_export_failed_create_file)
                            }
                        } catch (e: Exception) {
                            e.printStackTrace()
                            characterCardOperationState = CharacterCardOperation.FAILED
                            characterCardOperationMessage = context.getString(
                                R.string.backup_export_failed_with_reason,
                                e.localizedMessage ?: e.toString()
                            )
                        }
                    }
                },
                onImport = {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/json"
                    }
                    characterCardFilePickerLauncher.launch(intent)
                }
            )
            BackupRule()
            MemoryManagementCard(
                totalMemoryCount = totalMemoryCount,
                totalLinkCount = totalMemoryLinkCount,
                operationState = memoryOperationState,
                operationMessage = memoryOperationMessage,
                onExport = { showExportProfileDialog = true },
                onImport = {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/json"
                    }
                    memoryFilePickerLauncher.launch(intent)
                }
            )
            BackupRule()
            ModelConfigManagementCard(
                totalConfigCount = totalModelConfigCount,
                operationState = modelConfigOperationState,
                operationMessage = modelConfigOperationMessage,
                onExport = {
                    scope.launch {
                        if (modelConfigOperationState == ModelConfigOperation.IMPORTING ||
                            modelConfigOperationState == ModelConfigOperation.EXPORTING
                        ) return@launch
                        modelConfigOperationState = ModelConfigOperation.EXPORTING
                        try {
                            exportedModelConfigPath = withContext(Dispatchers.IO) {
                                val jsonContent = modelConfigManager.exportAllConfigs()
                                val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault()).format(Date())
                                val file = File(OperitBackupDirs.modelConfigDir(), "model_config_backup_$timestamp.json")
                                file.writeText(jsonContent)
                                file.absolutePath
                            }
                            showModelConfigExportWarning = true
                            revision++
                            modelConfigOperationState = ModelConfigOperation.IDLE
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            modelConfigOperationState = ModelConfigOperation.FAILED
                            modelConfigOperationMessage = context.getString(R.string.backup_model_config_export_failed)
                        }
                    }
                },
                onImport = {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/json"
                    }
                    modelConfigFilePickerLauncher.launch(intent)
                }
            )
            BackupRule()
            ThemeTransferEntry()
            BackupCaption(stringResource(R.string.bw_manage), Modifier.padding(top = 18.dp, bottom = 9.dp))
            BackupRule()
            WorkspaceLink(stringResource(R.string.data_backup_tab_chats), Icons.Default.ChatBubbleOutline,
                messages?.let { stringResource(R.string.bw_messages, it) }.orEmpty()) { navigate(BackupPage.CHATS) }
            BackupRule()
            WorkspaceLink(
                stringResource(R.string.data_backup_tab_logs), Icons.Default.Terminal,
                detail = recording?.let { stringResource(if (it) R.string.bw_on else R.string.bw_off) }.orEmpty(),
                showStatusDot = recording == true,
            ) { navigate(BackupPage.LOGS) }
            BackupRule()
            WorkspaceLink(stringResource(R.string.settings_token_usage_stats), Icons.Default.Analytics, onClick = onNavigateToTokens)
            BackupRule()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.data_backup_export_directory), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { showBackupHelpSheet = true }) { Text(stringResource(R.string.data_backup_help)) }
            }
        }
    }
    if (showSnapshotExportSheet) {
        DataBackupDialog(
            onDismissRequest = { showSnapshotExportSheet = false },
            title = { Text(stringResource(R.string.data_backup_snapshot_export_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stringResource(R.string.backup_raw_snapshot_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.backup_raw_snapshot_include_logs))
                            Text(stringResource(R.string.backup_raw_snapshot_include_logs_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = includeRawSnapshotLogs, onCheckedChange = { includeRawSnapshotLogs = it })
                    }
                }
            },
            dismissButton = { TextButton(onClick = { showSnapshotExportSheet = false }) { Text(stringResource(R.string.cancel)) } },
            confirmButton = { Button(onClick = { showSnapshotExportSheet = false; exportSnapshot() }) { Text(stringResource(R.string.data_backup_start_export)) } },
        )
    }
    if (showBackupHelpSheet) {
        DataBackupDialog(onDismissRequest = { showBackupHelpSheet = false }, title = { Text(stringResource(R.string.data_backup_help)) }, text = { FaqCard() }, confirmButton = { TextButton(onClick = { showBackupHelpSheet = false }) { Text(stringResource(R.string.data_backup_done)) } })
    }




    if (showMemoryImportStrategyDialog) {
        MemoryImportStrategyDialog(
            onDismiss = {
                showMemoryImportStrategyDialog = false
                pendingMemoryImportUri = null
            },
            onConfirm = { strategy ->
                showMemoryImportStrategyDialog = false
                val uri = pendingMemoryImportUri
                pendingMemoryImportUri = null

                if (uri != null) {
                    scope.launch {
                        memoryOperationState = MemoryOperation.IMPORTING
                        try {
                            showImportResult(context) {
                                val profileId = selectedImportProfileId
                                val importRepo = MemoryRepository(context, profileId)
                                val result = importMemoriesFromUri(context, importRepo, uri, strategy)
                                val profileName = allProfiles.find { it.id == profileId }?.name ?: profileId
                                val message = context.getString(
                                    R.string.backup_memory_import_result_success,
                                    profileName, result.newMemories, result.updatedMemories,
                                    result.skippedMemories, result.newLinks,
                                )
                                if (profileId == activeProfileId) {
                                    try {
                                        val count = importRepo.searchMemories("*").count { !it.isDocumentNode }
                                        val links = importRepo.getMemoryGraph().edges.size
                                        if (profileId == activeProfileId) {
                                            totalMemoryCount = count
                                            totalMemoryLinkCount = links
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        return@showImportResult OKToast.warning(
                                            context, R.string.backup_memory_refresh_failed, OKToast.LENGTH_LONG,
                                        )
                                    }
                                }
                                OKToast.success(context, message, OKToast.LENGTH_LONG)
                            }
                        } finally {
                            memoryOperationState = MemoryOperation.IDLE
                        }
                    }
                }
            }
        )
    }

    if (showExportProfileDialog) {
        ProfileSelectionDialog(
            title = stringResource(R.string.select_export_profile),
            profiles = allProfiles,
            selectedProfileId = selectedExportProfileId,
            onProfileSelected = { selectedExportProfileId = it },
            onDismiss = { showExportProfileDialog = false },
            onConfirm = {
                showExportProfileDialog = false
                scope.launch {
                    memoryOperationState = MemoryOperation.EXPORTING
                    try {
                        val exportRepo = MemoryRepository(context, selectedExportProfileId)
                        val filePath = exportMemories(context, exportRepo)
                        if (filePath != null) {
                            revision++
                            val profileName = allProfiles.find { it.id == selectedExportProfileId }?.name
                                ?: selectedExportProfileId
                            val memories = exportRepo.searchMemories("")
                            val memoryCount = memories.count { !it.isDocumentNode }
                            val graph = exportRepo.getMemoryGraph()
                            val linkCount = graph.edges.size
                            memoryOperationState = MemoryOperation.IDLE
                            OKToast.success(
                                context,
                                context.getString(
                                    R.string.backup_memory_export_result_success,
                                    profileName,
                                    memoryCount,
                                    linkCount,
                                    filePath,
                                ),
                                OKToast.LENGTH_LONG,
                            ).show()
                        } else {
                            memoryOperationState = MemoryOperation.FAILED
                            memoryOperationMessage =
                                context.getString(R.string.backup_export_failed_create_file)
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                        memoryOperationState = MemoryOperation.FAILED
                        memoryOperationMessage = context.getString(
                            R.string.backup_export_failed_with_reason,
                            e.localizedMessage ?: e.toString()
                        )
                    }
                }
            }
        )
    }

    if (showImportProfileDialog) {
        ProfileSelectionDialog(
            title = stringResource(R.string.select_import_profile),
            profiles = allProfiles,
            selectedProfileId = selectedImportProfileId,
            onProfileSelected = { selectedImportProfileId = it },
            onDismiss = {
                showImportProfileDialog = false
                pendingMemoryImportUri = null
            },
            onConfirm = {
                showImportProfileDialog = false
                showMemoryImportStrategyDialog = true
            }
        )
    }

    if (showChatExportSelectionDialog) {
        ChatHistoryExportSelectionDialog(
            chatHistories = chatHistories,
            selectedChatIds = selectedExportChatIds,
            onSelectionChanged = { selectedExportChatIds = it },
            onDismiss = {
                showChatExportSelectionDialog = false
                selectedExportChatIds = emptySet()
            },
            onConfirm = {
                showChatExportSelectionDialog = false
                showExportFormatDialog = true
            },
        )
    }

    if (showExportFormatDialog) {
        ExportFormatDialog(
            selectedFormat = selectedExportFormat,
            onFormatSelected = { selectedExportFormat = it },
            onDismiss = { showExportFormatDialog = false },
            onConfirm = {
                showExportFormatDialog = false
                scope.launch {
                    transfer.operation = ChatHistoryOperation.EXPORTING
                    transfer.longText = false
                    transfer.progress = 0f
                    transfer.processed = 0L
                    transfer.total = 0L
                    try {
                        val exportResult = chatHistoryManager.exportChatHistoriesToDownloads(
                            selectedChatIds = selectedExportChatIds,
                            format = selectedExportFormat,
                            onProgress = { progress ->
                                transfer.longText = progress.isLongText
                                transfer.progress = progress.progress
                                transfer.processed = progress.processedCharacters
                                transfer.total = progress.totalCharacters
                            },
                        )
                        if (exportResult != null) {
                            revision++
                            val formatName = when (selectedExportFormat) {
                                ExportFormat.JSON -> context.getString(R.string.backup_format_json)
                                ExportFormat.MARKDOWN -> context.getString(R.string.backup_format_markdown)
                                ExportFormat.HTML -> context.getString(R.string.backup_format_html)
                                ExportFormat.TXT -> context.getString(R.string.backup_format_txt)
                                ExportFormat.CSV -> context.getString(R.string.backup_format_csv)
                            }
                            transfer.operation = ChatHistoryOperation.IDLE
                            OKToast.success(
                                context,
                                context.getString(
                                    R.string.backup_chat_export_result_success,
                                    exportResult.chatCount,
                                    formatName,
                                    exportResult.filePath,
                                ),
                                OKToast.LENGTH_LONG,
                            ).show()
                        } else {
                            transfer.operation = ChatHistoryOperation.FAILED
                            transfer.message =
                                context.getString(R.string.backup_export_failed_create_file)
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                        transfer.operation = ChatHistoryOperation.FAILED
                        transfer.message = context.getString(
                            R.string.backup_export_failed_with_reason,
                            e.localizedMessage ?: e.toString()
                        )
                    }
                }
            }
        )
    }

    if (showImportFormatDialog) {
        ImportFormatDialog(
            selectedFormat = selectedImportFormat,
            onFormatSelected = { selectedImportFormat = it },
            onDismiss = {
                showImportFormatDialog = false
                pendingImportUri = null
            },
            onConfirm = {
                showImportFormatDialog = false
                pendingImportUri?.let { uri ->
                    scope.launch {
                        transfer.operation = ChatHistoryOperation.IMPORTING
                        try {
                            showImportResult(context) {
                                val format = selectedImportFormat
                                val result = chatHistoryManager.importChatHistoriesFromUri(uri, format)
                                if (result.total <= 0) {
                                    return@showImportResult OKToast.error(context, R.string.backup_import_result_failed)
                                }
                                val formatName = when (format) {
                                    ChatFormat.OPERIT -> context.getString(R.string.backup_format_operit)
                                    ChatFormat.MARKDOWN -> context.getString(R.string.backup_format_markdown)
                                    ChatFormat.CSV -> context.getString(R.string.backup_format_csv)
                                    ChatFormat.GENERIC_JSON -> context.getString(R.string.backup_format_generic_json)
                                    ChatFormat.CLAUDE -> context.getString(R.string.backup_format_claude)
                                    else -> context.getString(R.string.backup_format_unknown)
                                }
                                val message = context.getString(
                                    R.string.backup_import_result_success,
                                    formatName, result.new, result.updated,
                                    context.getString(R.string.backup_import_result_skipped, result.skipped),
                                )
                                OKToast.success(context, message, OKToast.LENGTH_LONG)
                            }
                        } finally {
                            transfer.operation = ChatHistoryOperation.IDLE
                            pendingImportUri = null
                        }
                    }
                }
            }
        )
    }

    pendingSubagentImport?.let { request ->
        ModelWorkspaceDialog(
            title = stringResource(R.string.backup_subagent_import_title),
            onDismiss = { request.choice.complete(SubagentImportChoice.CANCEL) },
        ) {
            Text(
                stringResource(R.string.backup_subagent_import_detail, request.presetCount, request.modelCount),
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(
                onClick = { request.choice.complete(SubagentImportChoice.KEEP) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.backup_subagent_keep)) }
            OutlinedButton(
                onClick = { request.choice.complete(SubagentImportChoice.REPLACE) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.backup_subagent_replace), color = MaterialTheme.colorScheme.error) }
            TextButton(
                onClick = { request.choice.complete(SubagentImportChoice.CANCEL) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.cancel)) }
        }
    }

    // 模型配置导出安全警告对话框
    if (showModelConfigExportWarning) {
        ModelConfigExportWarningDialog(
            exportPath = exportedModelConfigPath,
            onDismiss = {
                showModelConfigExportWarning = false
                OKToast.success(
                    context,
                    context.getString(R.string.backup_export_result_success, exportedModelConfigPath),
                    OKToast.LENGTH_LONG,
                ).show()
            }
        )
    }

    if (showRoomDbRestoreConfirmDialog) {
        val targetName = pendingRoomDbRestoreFile?.file?.absolutePath
            ?: pendingRoomDbRestoreUri?.lastPathSegment
            ?: "-"

        DataBackupDialog(
            onDismissRequest = {
                showRoomDbRestoreConfirmDialog = false
                pendingRoomDbRestoreUri = null
                pendingRoomDbRestoreFile = null
            },
            title = { Text(stringResource(R.string.backup_room_db_restore_confirm_title)) },
            text = { Text(stringResource(R.string.backup_room_db_restore_confirm_message, targetName)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRoomDbRestoreConfirmDialog = false
                        val uri = pendingRoomDbRestoreUri
                        val file = pendingRoomDbRestoreFile
                        pendingRoomDbRestoreUri = null
                        pendingRoomDbRestoreFile = null

                        navigate(BackupPage.DATABASE)
                        scope.launch {
                            roomDbRestoreOperationState = RoomDatabaseRestoreOperation.RESTORING
                            roomDbRestoreOperationMessage = ""
                            try {
                                withContext(Dispatchers.IO) {
                                    if (file != null) {
                                        check(file.isCurrent()) { context.getString(R.string.bw_changed) }
                                        RoomDatabaseRestoreManager.restoreFromBackupFile(context, file.file)
                                    } else if (uri != null) {
                                        try {
                                            context.contentResolver.takePersistableUriPermission(
                                                uri,
                                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                                            )
                                        } catch (_: Exception) {
                                        }
                                        RoomDatabaseRestoreManager.restoreFromBackupUri(context, uri)
                                    } else {
                                        throw IllegalStateException("No restore target")
                                    }
                                }

                                roomDbRestoreOperationState = RoomDatabaseRestoreOperation.SUCCESS
                                roomDbRestoreOperationMessage = targetName
                                showRoomDbRestoreRestartDialog = true
                            } catch (e: Exception) {
                                roomDbRestoreOperationState = RoomDatabaseRestoreOperation.FAILED
                                roomDbRestoreOperationMessage = e.localizedMessage ?: e.toString()
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.backup_room_db_restore_confirm_action))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showRoomDbRestoreConfirmDialog = false
                        pendingRoomDbRestoreUri = null
                        pendingRoomDbRestoreFile = null
                    }
                ) {
                    Text(stringResource(R.string.backup_room_db_restore_cancel_action))
                }
            }
        )
    }

    if (showRoomDbRestoreRestartDialog) {
        DataBackupDialog(
            onDismissRequest = { showRoomDbRestoreRestartDialog = false },
            title = { Text(stringResource(R.string.backup_room_db_restart_title)) },
            text = { Text(stringResource(R.string.backup_room_db_restart_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRoomDbRestoreRestartDialog = false
                        val intent = Intent(context, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        }
                        context.startActivity(intent)
                        exitProcess(0)
                    }
                ) {
                    Text(stringResource(R.string.backup_room_db_restart_now))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRoomDbRestoreRestartDialog = false }) {
                    Text(stringResource(R.string.backup_room_db_restart_later))
                }
            }
        )
    }

}

// 选择弹窗只持有数量，不把带有密钥和提示词的备份内容写进可保存的界面状态。
private class PendingSubagentImport(val presetCount: Int, val modelCount: Int) {
    val choice = CompletableDeferred<SubagentImportChoice>()
}

private suspend fun readBackupText(context: Context, uri: Uri): String? =
    withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
    }

private suspend fun showImportResult(
    context: Context,
    errorMessage: Int = R.string.backup_import_failed_generic,
    importBackup: suspend () -> OKToast.Notice?,
) {
    val notice = try {
        importBackup()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // 解析异常可能包含密钥或提示词原文，不直接展示或输出异常内容。
        OKToast.error(context, errorMessage, OKToast.LENGTH_LONG)
    }
    notice?.show()
}

private suspend fun exportMemories(_context: Context, memoryRepository: MemoryRepository): String? =
    withContext(Dispatchers.IO) {
        try {
            val jsonString = memoryRepository.exportMemoriesToJson()

            val exportDir = OperitBackupDirs.memoryDir()

            val dateFormat = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault())
            val timestamp = dateFormat.format(Date())
            val exportFile = File(exportDir, "memory_backup_$timestamp.json")

            exportFile.writeText(jsonString)

            return@withContext exportFile.absolutePath
        } catch (e: Exception) {
            e.printStackTrace()
            return@withContext null
        }
    }

private suspend fun importMemoriesFromUri(
    context: Context,
    memoryRepository: MemoryRepository,
    uri: Uri,
    strategy: ImportStrategy
) = withContext(Dispatchers.IO) {
    val inputStream = context.contentResolver.openInputStream(uri)
        ?: throw Exception(context.getString(R.string.backup_open_file_failed))
    val jsonString = inputStream.bufferedReader().use { it.readText() }
    inputStream.close()

    if (jsonString.isBlank()) {
        throw Exception(context.getString(R.string.backup_import_file_empty))
    }

    memoryRepository.importMemoriesFromJson(jsonString, strategy)
}
