package com.ai.assistance.operit.ui.features.conversation.workspace.links

import com.ai.assistance.operit.core.workspace.files.ArchiveTextTarget

import com.ai.assistance.operit.core.workspace.files.WorkspaceFileRoute

import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import com.ai.assistance.operit.ui.theme.script.ThemeScriptOutlinedButton as OutlinedButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptTextButton as TextButton
import com.ai.assistance.operit.ui.theme.script.ThemeScriptIconButton as IconButton

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.common.dialogs.AppFullscreenDialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.FileExistsData
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.ui.features.conversation.chat.viewmodel.ChatViewModel
import com.ai.assistance.operit.ui.features.conversation.workspace.FileBrowser
import com.ai.assistance.operit.core.workspace.files.OpenFileInfo
import com.ai.assistance.operit.ui.features.conversation.workspace.hub.LocalWorkspaceHeader
import com.ai.assistance.operit.ui.features.conversation.workspace.WorkspaceManager
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.FileBrowserOperations
import com.ai.assistance.operit.ui.features.conversation.workspace.browser.WorkspaceLocation
import com.ai.assistance.operit.ui.features.conversation.workspace.archive.*
import com.ai.assistance.operit.util.logging.AppLogger
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 打开请求属于当前聊天页面，避免全局事件同时打开多个文件窗口。 */
internal val LocalWorkspaceFileLinkOpener = staticCompositionLocalOf<(WorkspaceFileLink) -> Unit> {
    { error("文件链接需要聊天页面的工作区查看入口") }
}

/** 挂起到实际文件检查和读取成功，调用方负责在原页面展示失败。 */
internal val LocalWorkspaceCheckedFileLinkOpener = staticCompositionLocalOf<suspend (WorkspaceFileLink, String) -> Unit> {
    { _, _ -> error("文件链接需要聊天页面的工作区查看入口") }
}

@Composable
internal fun WorkspaceFileLinkHost(
    actualViewModel: ChatViewModel,
    currentChat: ChatHistory?,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val context = LocalContext.current
    var target by remember(currentChat?.id) { mutableStateOf<Pair<WorkspaceFileLink, WorkspaceFileLinkContent?>?>(null) }
    CompositionLocalProvider(
        LocalWorkspaceFileLinkOpener provides { target = it to null },
        LocalWorkspaceCheckedFileLinkOpener provides { link, backend ->
            val opened = readWorkspaceFileLink(context, link, backend)
            checkWorkspaceFileBackend(context, backend, link.environment)
            if (opened.route != WorkspaceFileRoute.SYSTEM) target = link to opened
        },
    ) {
        Box(modifier = modifier, content = content)
        val link = target
        if (link != null && currentChat != null) {
            key(link) {
                WorkspaceFileLinkDialog(actualViewModel, currentChat, link.first, onDismiss = { target = null }, prepared = link.second)
            }
        }
    }
}

/** 文件链接共用归档路由、工作区编辑器和预览器，未知类型交给系统选择应用。 */
@Composable
internal fun WorkspaceFileLinkDialog(
    actualViewModel: ChatViewModel,
    currentChat: ChatHistory,
    target: WorkspaceFileLink,
    onDismiss: () -> Unit,
    onFileOpen: ((OpenFileInfo) -> Unit)? = null,
    prepared: WorkspaceFileLinkContent? = null,
    browserFile: OpenFileInfo? = null,
    temporaryCopy: Boolean = false,
    archiveTarget: ArchiveTextTarget? = null,
    onOpenResult: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val operations = remember(context) { FileBrowserOperations(context) }
    val scope = rememberCoroutineScope()
    val browserState = rememberSaveableStateHolder()
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var file by remember { mutableStateOf<OpenFileInfo?>(null) }
    var directory by remember { mutableStateOf<String?>(null) }
    var archive by remember { mutableStateOf<WorkspaceLocation?>(null) }
    var archiveEntry by remember { mutableStateOf<Pair<WorkspaceFileLink, ArchiveTextTarget>?>(null) }
    var fileInfo by remember { mutableStateOf<FileExistsData?>(null) }

    LaunchedEffect(target, browserFile) {
        // 目录内单击已经完成读取与格式选择，不能再按原后缀重派发。
        if (browserFile != null) {
            file = browserFile
            loading = false
            return@LaunchedEffect
        }
        try {
            val (info, openedFile, route) = withContext(Dispatchers.IO) {
                prepared ?: readWorkspaceFileLink(context, target)
            }
            onOpenResult(true)
            fileInfo = info
            if (info.isDirectory) directory = target.path
            else if (route == WorkspaceFileRoute.ARCHIVE) archive = WorkspaceLocation(target.path, target.environment)
            else if (route == WorkspaceFileRoute.SYSTEM) { onDismiss(); return@LaunchedEffect }
            if (openedFile != null && archiveTarget != null) openedFile.archiveTarget = archiveTarget
            if (openedFile != null && onFileOpen != null) {
                onFileOpen(openedFile)
                onDismiss()
            } else {
                file = openedFile
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onOpenResult(false)
            AppLogger.w("WorkspaceFileLink", "打开文件链接失败", e)
            error = workspaceFileOpenMessage(context, target.path, e)
        } finally {
            loading = false
        }
    }

    val openedArchive = archive
    if (openedArchive != null) {
        WorkspaceArchiveBrowser(openedArchive, onDismiss,
            onOpen = { opened, edit -> archiveEntry = WorkspaceFileLink(opened.path, opened.environment) to edit })
        archiveEntry?.let { entry ->
            WorkspaceFileLinkDialog(actualViewModel, currentChat, entry.first, { archiveEntry = null }, archiveTarget = entry.second,
                onFileOpen = onFileOpen?.let { opener -> { info: OpenFileInfo -> opener(info); onDismiss() } })
        }
        return
    }

    AppFullscreenDialog(
        onDismissRequest = onDismiss,
        // 编辑器通过关闭标签处理未保存内容，系统返回不能直接销毁文件窗口。
        properties = DialogProperties(usePlatformDefaultWidth = false,
            dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            val openedFile = file
            val openedDirectory = directory
            when {
                openedFile != null -> CompositionLocalProvider(LocalWorkspaceHeader provides null) {
                    Column(Modifier.fillMaxSize()) {
                        if (temporaryCopy) Text(stringResource(R.string.external_file_copy),
                            modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall)
                        WorkspaceManager(
                            actualViewModel = actualViewModel,
                            currentChat = currentChat,
                            workspacePath = openedDirectory ?: File(openedFile.path).parent.orEmpty(),
                            workspaceEnv = openedFile.environment,
                            isVisible = true,
                            initialFile = openedFile,
                            onReturnToBrowser = { if (openedDirectory != null) file = null else onDismiss() },
                        )
                    }
                }
                openedDirectory != null -> browserState.SaveableStateProvider("directory") {
                    FileBrowser(
                        initialPath = openedDirectory,
                        environment = target.environment,
                        onCancel = onDismiss,
                        onFileOpen = { opened ->
                            if (onFileOpen == null) file = opened else {
                                onFileOpen(opened)
                                onDismiss()
                            }
                        },
                    )
                    BackHandler { onDismiss() }
                }
                else -> {
                    BackHandler { onDismiss() }
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.file_manager_return))
                            }
                            Text(File(target.path).name, style = MaterialTheme.typography.titleMedium)
                        }
                        if (loading) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        } else {
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(target.path)
                                val info = fileInfo
                                if (info != null) {
                                    Text("${stringResource(R.string.ffmpeg_file_size)}: ${info.size}")
                                    fun openExternal(share: Boolean) {
                                        loading = true
                                        scope.launch {
                                            try {
                                                operations.externalOpen(target.path, target.environment, share)
                                                error = null
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                AppLogger.w("WorkspaceFileLink", "打开或分享文件失败", e)
                                                error = e.message ?: context.getString(R.string.file_error_open_failed)
                                            } finally {
                                                loading = false
                                            }
                                        }
                                    }
                                    OutlinedButton(onClick = { openExternal(false) }) {
                                        Text(stringResource(R.string.workspace_open_with))
                                    }
                                    OutlinedButton(onClick = { openExternal(true) }) {
                                        Text(stringResource(R.string.file_menu_share))
                                    }
                                    TextButton(onClick = { directory = File(target.path).parent ?: "/" }) {
                                        Text(stringResource(R.string.files))
                                    }
                                }
                                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
            }
        }
    }
}